package engine

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"slices"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"tailscale.com/client/local"
	"tailscale.com/envknob"
	"tailscale.com/ipn/ipnstate"
	"tailscale.com/tsnet"
	"tailscale.com/types/logger"
)

// Config is what the app passes in on start.
type Config struct {
	Dir        string // private app directory, holds the node key
	Hostname   string // name of the phone in the tailnet
	ControlURL string // empty: Tailscale's own; otherwise e.g. Headscale
	Logf       logger.Logf
}

// Peer is another device of the tailnet.
type Peer struct {
	Name   string `json:"name"`
	DNS    string `json:"dns"`
	IP     string `json:"ip"`
	OS     string `json:"os"`
	Online bool   `json:"online"`
	Direct bool   `json:"direct"` // currently connected without a relay server
}

// Status is the state shown in the app.
type Status struct {
	State   string `json:"state"` // Stopped, Starting, NeedsLogin, NeedsMachineAuth, Running
	AuthURL string `json:"authUrl,omitempty"`
	Tailnet string `json:"tailnet,omitempty"`
	IP      string `json:"ip,omitempty"`
	Error   string `json:"error,omitempty"`
	Peers   []Peer `json:"peers"`
}

// Engine is one Tailscale node with its relays. The zero value is stopped and ready for Start.
type Engine struct {
	mu     sync.Mutex
	cfg    Config
	srv    *tsnet.Server
	lc     *local.Client
	ctx    context.Context
	cancel context.CancelFunc
	open   map[string]func() // "tcp 127.x.y.z:port" -> close
}

func init() {
	// Private app: no log upload to Tailscale.
	envknob.SetNoLogsNoSupport()
}

// Start brings the node up. It returns before the node is connected; calling it again is a no-op.
func (e *Engine) Start(cfg Config) error {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.srv != nil {
		return nil
	}
	if cfg.Logf == nil {
		cfg.Logf = logger.Discard
	}
	if err := os.MkdirAll(cfg.Dir, 0o700); err != nil {
		return err
	}
	srv := &tsnet.Server{
		Dir:        cfg.Dir,
		Hostname:   cfg.Hostname,
		ControlURL: cfg.ControlURL,
		Logf:       cfg.Logf,
		UserLogf:   func(string, ...any) {}, // would log the login link
	}
	if err := srv.Start(); err != nil {
		srv.Close()
		return err
	}
	lc, err := srv.LocalClient()
	if err != nil {
		srv.Close()
		return err
	}
	e.cfg, e.srv, e.lc = cfg, srv, lc
	e.ctx, e.cancel = context.WithCancel(context.Background())
	e.open = map[string]func(){}
	return nil
}

// Stop closes all relays and disconnects. The login stays valid.
func (e *Engine) Stop() {
	e.mu.Lock()
	defer e.mu.Unlock()
	e.stopLocked()
}

func (e *Engine) stopLocked() {
	if e.srv == nil {
		return
	}
	e.cancel()
	for _, c := range e.open {
		c()
	}
	e.srv.Close()
	e.srv, e.lc, e.open = nil, nil, nil
}

// Logout removes this phone from the tailnet and forgets its key.
func (e *Engine) Logout() error {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.srv == nil {
		return errNotRunning
	}
	ctx, cancel := context.WithTimeout(e.ctx, 10*time.Second)
	err := e.lc.Logout(ctx)
	cancel()
	dir := e.cfg.Dir
	e.stopLocked()
	if err != nil {
		// Offline: the key is deleted here, the entry in the admin console stays.
		err = fmt.Errorf("logout not confirmed by the server: %w", err)
	}
	return errors.Join(err, os.Remove(filepath.Join(dir, "tailscaled.state")))
}

func (e *Engine) client() (*local.Client, context.Context) {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.lc, e.ctx
}

// Status reports the connection state and the other devices, online ones first.
func (e *Engine) Status() Status {
	lc, ctx := e.client()
	if lc == nil {
		return Status{State: "Stopped", Peers: []Peer{}}
	}
	ctx, cancel := context.WithTimeout(ctx, 3*time.Second)
	defer cancel()
	st, err := lc.Status(ctx)
	if err != nil {
		return Status{State: "Starting", Error: err.Error(), Peers: []Peer{}}
	}
	out := Status{State: st.BackendState, AuthURL: st.AuthURL, Peers: []Peer{}}
	if out.State == "NoState" {
		out.State = "Starting"
	}
	if st.CurrentTailnet != nil {
		out.Tailnet = st.CurrentTailnet.Name
	}
	if ip, ok := ipv4(st.TailscaleIPs); ok {
		out.IP = ip.String()
	}
	for _, p := range st.Peer {
		ip, ok := ipv4(p.TailscaleIPs)
		if !ok {
			continue
		}
		out.Peers = append(out.Peers, Peer{
			Name:   peerName(p),
			DNS:    strings.TrimSuffix(p.DNSName, "."),
			IP:     ip.String(),
			OS:     p.OS,
			Online: p.Online,
			Direct: p.CurAddr != "",
		})
	}
	sort.Slice(out.Peers, func(i, j int) bool {
		a, b := out.Peers[i], out.Peers[j]
		if a.Online != b.Online {
			return a.Online
		}
		return strings.ToLower(a.Name) < strings.ToLower(b.Name)
	})
	return out
}

func peerName(p *ipnstate.PeerStatus) string {
	if n, _, _ := strings.Cut(p.DNSName, "."); n != "" {
		return n
	}
	return p.HostName
}

func ipv4(ips []netip.Addr) (netip.Addr, bool) {
	for _, ip := range ips {
		if ip.Is4() {
			return ip, true
		}
	}
	return netip.Addr{}, false
}

// Route makes the streaming ports of a tailnet host available on a loopback address and
// returns that address. host is a Tailscale IP or a MagicDNS name.
func (e *Engine) Route(host string, httpPort int) (string, error) {
	ip, err := e.resolve(host)
	if err != nil {
		return "", err
	}
	lo, ok := loopbackFor(ip)
	if !ok {
		return "", fmt.Errorf("%s is not a Tailscale address", ip)
	}

	e.mu.Lock()
	defer e.mu.Unlock()
	if e.srv == nil {
		return "", errNotRunning
	}
	tcp, udp := streamPorts(httpPort)
	for _, p := range tcp {
		if err := e.openLocked("tcp", lo, ip, p); err != nil {
			return "", err
		}
	}
	for _, p := range udp {
		if err := e.openLocked("udp", lo, ip, p); err != nil {
			return "", err
		}
	}
	return lo.String(), nil
}

func (e *Engine) openLocked(network string, lo, dst netip.Addr, port int) error {
	if port < 1 || port > 65535 {
		return nil
	}
	p := strconv.Itoa(port)
	laddr, raddr := net.JoinHostPort(lo.String(), p), net.JoinHostPort(dst.String(), p)
	key := network + " " + laddr
	if e.open[key] != nil {
		return nil
	}
	if network == "tcp" {
		ln, err := net.Listen("tcp4", laddr)
		if err != nil {
			return err
		}
		e.open[key] = func() { ln.Close() }
		go relayTCP(e.ctx, ln, raddr, e.dial)
		return nil
	}
	pc, err := net.ListenUDP("udp4", net.UDPAddrFromAddrPort(netip.AddrPortFrom(lo, uint16(port))))
	if err != nil {
		return err
	}
	e.open[key] = func() { pc.Close() }
	go relayUDP(e.ctx, pc, raddr, e.dial, udpIdleTimeout)
	return nil
}

// dial connects to a tailnet device only. tsnet itself would send an address it does not know
// (yet) out over the normal network, where 100.64.0.0/10 may be somebody else's.
func (e *Engine) dial(ctx context.Context, network, addr string) (net.Conn, error) {
	e.mu.Lock()
	srv, lc := e.srv, e.lc
	e.mu.Unlock()
	ap, err := netip.ParseAddrPort(addr)
	if err != nil {
		return nil, err
	}
	if srv == nil {
		return nil, errNotRunning
	}
	if _, err := waitPeer(ctx, lc, func(p *ipnstate.PeerStatus) bool {
		return slices.Contains(p.TailscaleIPs, ap.Addr())
	}); err != nil {
		return nil, err
	}
	return srv.Dial(ctx, network, addr)
}

// resolve finds the Tailscale IPv4 address of host. Names and IPv6 addresses need the device
// list, so right after the start this waits a moment for the connection.
func (e *Engine) resolve(host string) (netip.Addr, error) {
	ip, ipErr := netip.ParseAddr(strings.Trim(host, "[]"))
	if ipErr == nil && ip.Unmap().Is4() {
		return ip.Unmap(), nil
	}
	name := strings.TrimSuffix(host, ".")
	lc, ctx := e.client()
	if lc == nil {
		return netip.Addr{}, errNotRunning
	}
	ctx, cancel := context.WithTimeout(ctx, dialTimeout)
	defer cancel()
	p, err := waitPeer(ctx, lc, func(p *ipnstate.PeerStatus) bool {
		if ipErr == nil {
			return slices.Contains(p.TailscaleIPs, ip)
		}
		return strings.EqualFold(strings.TrimSuffix(p.DNSName, "."), name)
	})
	if err != nil {
		return netip.Addr{}, fmt.Errorf("%s: %w", host, err)
	}
	v4, ok := ipv4(p.TailscaleIPs)
	if !ok {
		return netip.Addr{}, fmt.Errorf("%s has no IPv4 address in the tailnet", host)
	}
	return v4, nil
}

// waitPeer returns the matching device, waiting for the node to connect if necessary.
func waitPeer(ctx context.Context, lc *local.Client, match func(*ipnstate.PeerStatus) bool) (*ipnstate.PeerStatus, error) {
	for {
		if st, err := lc.Status(ctx); err == nil {
			for _, p := range st.Peer {
				if match(p) {
					return p, nil
				}
			}
			if st.BackendState == "Running" && len(st.Peer) > 0 {
				return nil, errors.New("no such device in the tailnet")
			}
		}
		select {
		case <-ctx.Done():
			return nil, fmt.Errorf("Tailscale is not connected: %w", ctx.Err())
		case <-time.After(200 * time.Millisecond):
		}
	}
}

var errNotRunning = errors.New("Tailscale is not running")

func isClosed(err error) bool { return errors.Is(err, net.ErrClosed) }

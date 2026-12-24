package engine

import (
	"bufio"
	"context"
	"encoding/binary"
	"fmt"
	"io"
	"net"
	"net/http/httptest"
	"net/netip"
	"testing"
	"time"

	"tailscale.com/net/netns"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/logger"
)

func TestLoopbackFor(t *testing.T) {
	for in, want := range map[string]string{
		"100.64.0.1":        "127.64.0.1",
		"100.101.102.103":   "127.101.102.103",
		"100.127.255.254":   "127.127.255.254",
		"100.128.0.1":       "",
		"192.168.1.5":       "",
		"fd7a:115c:a1e0::1": "",
	} {
		got, ok := loopbackFor(netip.MustParseAddr(in))
		if ok != (want != "") || (ok && got.String() != want) {
			t.Errorf("%s -> %v %v, want %q", in, got, ok, want)
		}
	}
}

func TestParseNetwork(t *testing.T) {
	info, list, err := parseNetwork(`{"default":"wlan0","gateway":"192.168.1.1","interfaces":[
		{"name":"wlan0","index":7,"mtu":1500,"up":true,"multicast":true,"addrs":["192.168.1.5/24","fe80::1/64","kaputt"]}]}`)
	if err != nil || info.Default != "wlan0" || len(list) != 1 {
		t.Fatal(info, list, err)
	}
	addrs, err := list[0].Addrs()
	if err != nil || len(addrs) != 2 || addrs[0].String() != "192.168.1.5/24" {
		t.Fatal(addrs, err)
	}
	if list[0].Flags&net.FlagUp == 0 || list[0].Flags&net.FlagLoopback != 0 {
		t.Fatal(list[0].Flags)
	}
}

// fakeTailnet starts a control server, a relay and one node that plays the gaming PC.
func fakeTailnet(t *testing.T) (*testcontrol.Server, *tsnet.Server, string) {
	netns.SetEnabled(false)
	t.Cleanup(func() { netns.SetEnabled(true) })
	control := &testcontrol.Server{
		DERPMap:        integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1"),
		DNSConfig:      &tailcfg.DNSConfig{Proxied: true},
		MagicDNSDomain: "tail-scale.ts.net",
		Logf:           logger.Discard,
	}
	control.HTTPTestServer = httptest.NewServer(control)
	t.Cleanup(control.HTTPTestServer.Close)

	pc := &tsnet.Server{Dir: t.TempDir(), Hostname: "gaming-pc", ControlURL: control.HTTPTestServer.URL,
		Logf: logger.Discard, UserLogf: logger.Discard}
	t.Cleanup(func() { pc.Close() })
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	if _, err := pc.Up(ctx); err != nil {
		t.Fatal(err)
	}
	ip, _ := pc.TailscaleIPs()
	return control, pc, ip.String()
}

func waitState(t *testing.T, e *Engine, want string, ok func(Status) bool) Status {
	t.Helper()
	var st Status
	for end := time.Now().Add(20 * time.Second); time.Now().Before(end); time.Sleep(50 * time.Millisecond) {
		if st = e.Status(); st.State == want && ok(st) {
			return st
		}
	}
	t.Fatalf("state %+v, want %s", st, want)
	return st
}

func TestStreamThroughTailnet(t *testing.T) {
	control, pc, pcIP := fakeTailnet(t)
	control.RequireAuth = true // the phone logs in through the browser

	cfg := Config{Dir: t.TempDir(), Hostname: "fold", ControlURL: control.HTTPTestServer.URL}
	e := &Engine{}
	if got := e.Status().State; got != "Stopped" {
		t.Fatal(got)
	}
	if err := e.Start(cfg); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(e.Stop)

	st := waitState(t, e, "NeedsLogin", func(s Status) bool { return s.AuthURL != "" })
	if !control.CompleteAuth(st.AuthURL) {
		t.Fatal("login link rejected: ", st.AuthURL)
	}
	st = waitState(t, e, "Running", func(s Status) bool { return len(s.Peers) == 1 })
	if p := st.Peers[0]; p.Name != "gaming-pc" || p.IP != pcIP {
		t.Fatalf("peer %+v", p)
	}

	// TCP: HTTP port, addressed by name
	const base = 47989
	ln, err := pc.Listen("tcp", fmt.Sprintf(":%d", base))
	if err != nil {
		t.Fatal(err)
	}
	go func() {
		for {
			c, err := ln.Accept()
			if err != nil {
				return
			}
			go func() {
				defer c.Close()
				line, _ := bufio.NewReader(c).ReadString('\n')
				fmt.Fprintf(c, "pc:%s", line)
			}()
		}
	}()
	lo, err := e.Route(st.Peers[0].DNS, base)
	if err != nil {
		t.Fatal(err)
	}
	if again, err := e.Route(pcIP, base); err != nil || again != lo {
		t.Fatal(again, err)
	}
	ask := func() string {
		c, err := net.DialTimeout("tcp", net.JoinHostPort(lo, fmt.Sprint(base)), time.Second)
		if err != nil {
			t.Fatal(err)
		}
		defer c.Close()
		c.SetDeadline(time.Now().Add(15 * time.Second))
		fmt.Fprint(c, "serverinfo\n")
		b, _ := io.ReadAll(c)
		return string(b)
	}
	if got := ask(); got != "pc:serverinfo\n" {
		t.Fatalf("TCP answer %q", got)
	}

	// A port nobody listens on: the connection must end, not hang
	c, err := net.Dial("tcp", net.JoinHostPort(lo, fmt.Sprint(base+21)))
	if err != nil {
		t.Fatal(err)
	}
	c.SetDeadline(time.Now().Add(dialTimeout + 3*time.Second))
	if _, err := c.Read(make([]byte, 1)); err == nil {
		t.Fatal("data from a closed port")
	} else if ne, ok := err.(net.Error); ok && ne.Timeout() {
		t.Fatal("closed port hangs")
	}
	c.Close()

	// UDP: the app pings the video port, the PC answers with 60 fps of video
	pc4, _ := pc.TailscaleIPs()
	video, err := pc.ListenPacket("udp", fmt.Sprintf("%s:%d", pc4, base+9))
	if err != nil {
		t.Fatal(err)
	}
	const frames, perFrame = 180, 100 // about 50 Mbit/s
	const keyFrame = 600              // one frame of 600 KB, sent at once
	go func() {
		buf := make([]byte, 64)
		_, app, err := video.ReadFrom(buf)
		if err != nil {
			return
		}
		pkt := make([]byte, 1040)
		seq := uint32(0)
		tick := time.NewTicker(time.Second / 60)
		defer tick.Stop()
		for f := 0; f < frames; f++ {
			<-tick.C
			n := perFrame
			if f == frames/2 {
				n = keyFrame
			}
			for i := 0; i < n; i++ {
				binary.BigEndian.PutUint32(pkt, seq)
				seq++
				video.WriteTo(pkt, app)
			}
		}
	}()
	raddr := net.UDPAddrFromAddrPort(netip.MustParseAddrPort(fmt.Sprintf("%s:%d", lo, base+9)))
	app, err := net.DialUDP("udp4", nil, raddr)
	if err != nil {
		t.Fatal(err)
	}
	defer app.Close()
	app.SetReadBuffer(4 << 20)
	app.Write([]byte("PING"))
	total := (frames-1)*perFrame + keyFrame
	got, buf := 0, make([]byte, 2048)
	for got < total {
		app.SetReadDeadline(time.Now().Add(2 * time.Second))
		n, err := app.Read(buf)
		if err != nil {
			break
		}
		if n != 1040 {
			t.Fatalf("datagram of %d bytes", n)
		}
		got++
	}
	t.Logf("video: %d of %d packets", got, total)
	if got < total*99/100 {
		t.Errorf("too much loss: %d of %d packets", got, total)
	}

	// App in the background and back: no new login, same address
	e.Stop()
	if err := e.Start(cfg); err != nil {
		t.Fatal(err)
	}
	if again, err := e.Route(pcIP, base); err != nil || again != lo {
		t.Fatal(again, err)
	}
	if got := ask(); got != "pc:serverinfo\n" { // dial waits for the connection
		t.Fatalf("after restart: %q", got)
	}

	if err := e.Logout(); err != nil {
		t.Fatal(err)
	}
	if err := e.Start(cfg); err != nil {
		t.Fatal(err)
	}
	waitState(t, e, "NeedsLogin", func(s Status) bool { return true })
}

func TestUDPFlowsAreSeparateAndExpire(t *testing.T) {
	host, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer host.Close()
	go func() { // answers with the port it saw
		buf := make([]byte, 100)
		for {
			_, a, err := host.ReadFrom(buf)
			if err != nil {
				return
			}
			host.WriteTo([]byte(a.String()), a)
		}
	}()
	pc, _ := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1)})
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	defer pc.Close()
	go relayUDP(ctx, pc, host.LocalAddr().String(), (&net.Dialer{}).DialContext, 200*time.Millisecond)

	ask := func(c net.Conn) string {
		c.Write([]byte("x"))
		buf := make([]byte, 100)
		c.SetReadDeadline(time.Now().Add(2 * time.Second))
		n, err := c.Read(buf)
		if err != nil {
			t.Fatal(err)
		}
		return string(buf[:n])
	}
	a, _ := net.Dial("udp4", pc.LocalAddr().String())
	b, _ := net.Dial("udp4", pc.LocalAddr().String())
	defer a.Close()
	defer b.Close()
	a1, b1 := ask(a), ask(b)
	if a1 == b1 || ask(a) != a1 {
		t.Fatal("flows mixed up", a1, b1)
	}
	time.Sleep(500 * time.Millisecond)
	if ask(a) == a1 {
		t.Fatal("idle flow was not closed")
	}
}

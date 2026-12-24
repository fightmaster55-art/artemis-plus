package engine

import (
	"context"
	"io"
	"net"
	"net/netip"
	"sync"
	"sync/atomic"
	"time"
)

const (
	dialTimeout    = 6 * time.Second // below Artemis' 7 s read timeout
	udpIdleTimeout = 60 * time.Second
	udpSockBuf     = 4 << 20 // absorbs key frame bursts; the kernel caps it if needed
	maxDatagram    = 65535
)

type dialFunc func(ctx context.Context, network, addr string) (net.Conn, error)

// relayTCP forwards every connection accepted on ln to dst until ln is closed.
func relayTCP(ctx context.Context, ln net.Listener, dst string, dial dialFunc) {
	for {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		go func() {
			defer c.Close()
			dctx, cancel := context.WithTimeout(ctx, dialTimeout)
			r, err := dial(dctx, "tcp", dst)
			cancel()
			if err != nil {
				return
			}
			defer r.Close()
			stop := context.AfterFunc(ctx, func() { c.Close(); r.Close() })
			defer stop()
			if t, ok := c.(*net.TCPConn); ok {
				t.SetNoDelay(true)
			}
			done := make(chan struct{}, 2)
			go pipe(r, c, done)
			go pipe(c, r, done)
			<-done
			<-done
		}()
	}
}

// pipe copies src to dst and passes the end of the stream on, so half-closed connections work.
func pipe(dst, src net.Conn, done chan<- struct{}) {
	_, err := io.Copy(dst, src)
	if cw, ok := dst.(interface{ CloseWrite() error }); ok && err == nil {
		cw.CloseWrite()
	} else {
		dst.Close()
		src.Close()
	}
	done <- struct{}{}
}

// relayUDP forwards datagrams between pc and dst until pc is closed. Every local sender gets
// its own tailnet socket, because the PC answers to the port the pings came from.
func relayUDP(ctx context.Context, pc *net.UDPConn, dst string, dial dialFunc, idle time.Duration) {
	pc.SetReadBuffer(udpSockBuf)
	pc.SetWriteBuffer(udpSockBuf)
	var mu sync.Mutex
	flows := map[netip.AddrPort]*udpFlow{}
	defer func() {
		mu.Lock()
		defer mu.Unlock()
		for _, f := range flows {
			f.close()
		}
	}()

	buf := make([]byte, maxDatagram)
	for {
		n, from, err := pc.ReadFromUDPAddrPort(buf)
		if err != nil {
			if ctx.Err() != nil || isClosed(err) {
				return
			}
			continue // e.g. ECONNREFUSED from a client socket that is already gone
		}
		mu.Lock()
		f := flows[from]
		if f == nil {
			f = &udpFlow{out: make(chan []byte, 256), gone: make(chan struct{})}
			flows[from] = f
			go func() {
				f.run(ctx, pc, from, dst, dial, idle)
				mu.Lock()
				delete(flows, from)
				mu.Unlock()
			}()
		}
		mu.Unlock()
		select {
		case f.out <- append([]byte(nil), buf[:n]...):
		default: // still dialing or congested: drop, as UDP would
		}
	}
}

type udpFlow struct {
	out  chan []byte
	gone chan struct{}
	once sync.Once
}

func (f *udpFlow) close() { f.once.Do(func() { close(f.gone) }) }

func (f *udpFlow) run(ctx context.Context, pc *net.UDPConn, client netip.AddrPort, dst string, dial dialFunc, idle time.Duration) {
	defer f.close()
	dctx, cancel := context.WithTimeout(ctx, dialTimeout)
	r, err := dial(dctx, "udp", dst)
	cancel()
	if err != nil {
		return
	}
	defer r.Close()

	var last atomic.Int64 // time of the last packet in either direction
	touch := func() { last.Store(time.Now().UnixNano()) }
	touch()

	go func() { // PC -> app: video and audio, the hot path
		defer f.close()
		buf := make([]byte, maxDatagram)
		for {
			n, err := r.Read(buf)
			if err != nil {
				return
			}
			touch()
			if _, err := pc.WriteToUDPAddrPort(buf[:n], client); err != nil && isClosed(err) {
				return
			}
		}
	}()

	tick := time.NewTicker(idle / 4)
	defer tick.Stop()
	for {
		select {
		case p := <-f.out:
			touch()
			r.Write(p)
		case <-tick.C:
			if time.Since(time.Unix(0, last.Load())) > idle {
				return
			}
		case <-f.gone:
			return
		case <-ctx.Done():
			return
		}
	}
}

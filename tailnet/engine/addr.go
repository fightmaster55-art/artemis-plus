// Package engine runs a Tailscale node inside the app process (tsnet, no VpnService) and
// makes tailnet hosts reachable for Artemis through loopback relays.
package engine

import "net/netip"

var cgnat = netip.MustParsePrefix("100.64.0.0/10")

// loopbackFor maps a Tailscale IPv4 address to its own loopback address: 100.64.0.0/10 and
// 127.64.0.0/10 have the same size, so every tailnet host keeps its original port numbers
// and two hosts never collide.
func loopbackFor(ip netip.Addr) (netip.Addr, bool) {
	ip = ip.Unmap()
	if !ip.Is4() || !cgnat.Contains(ip) {
		return netip.Addr{}, false
	}
	b := ip.As4()
	b[0] = 127
	return netip.AddrFrom4(b), true
}

// streamPorts lists the ports of a Sunshine/Apollo/GFE host, all fixed offsets from its HTTP port.
func streamPorts(httpPort int) (tcp, udp []int) {
	return []int{httpPort - 5, httpPort, httpPort + 21}, // HTTPS, HTTP, RTSP
		[]int{httpPort + 9, httpPort + 10, httpPort + 11, httpPort + 13, httpPort + 21} // video, control, audio, mic, RTSP over ENet
}

package engine

import (
	"encoding/json"
	"net"
	"net/netip"
	"sync"

	"tailscale.com/net/netmon"
)

// Android does not let apps list network interfaces the way Go does it, so the app reports
// them through ConnectivityManager and NetworkInterface.
type iface struct {
	Name  string   `json:"name"`
	Index int      `json:"index"`
	MTU   int      `json:"mtu"`
	Up    bool     `json:"up"`
	Loop  bool     `json:"loopback"`
	P2P   bool     `json:"p2p"`
	Multi bool     `json:"multicast"`
	Addrs []string `json:"addrs"` // "192.168.1.5/24"
}

type networkInfo struct {
	Default    string  `json:"default"` // interface of the active network, empty when offline
	Gateway    string  `json:"gateway"`
	Interfaces []iface `json:"interfaces"`
}

var (
	netMu  sync.Mutex
	netNow []netmon.Interface
)

func parseNetwork(js string) (networkInfo, []netmon.Interface, error) {
	var info networkInfo
	if err := json.Unmarshal([]byte(js), &info); err != nil {
		return info, nil, err
	}
	list := make([]netmon.Interface, 0, len(info.Interfaces))
	for _, in := range info.Interfaces {
		var fl net.Flags
		for f, on := range map[net.Flags]bool{
			net.FlagUp: in.Up, net.FlagRunning: in.Up, net.FlagLoopback: in.Loop,
			net.FlagPointToPoint: in.P2P, net.FlagMulticast: in.Multi,
		} {
			if on {
				fl |= f
			}
		}
		addrs := []net.Addr{} // non-nil: netmon must not ask the system
		for _, a := range in.Addrs {
			if p, err := netip.ParsePrefix(a); err == nil {
				addrs = append(addrs, &net.IPNet{IP: p.Addr().AsSlice(), Mask: net.CIDRMask(p.Bits(), p.Addr().BitLen())})
			}
		}
		list = append(list, netmon.Interface{
			Interface: &net.Interface{Index: in.Index, MTU: in.MTU, Name: in.Name, Flags: fl},
			AltAddrs:  addrs,
		})
	}
	return info, list, nil
}

func currentInterfaces() ([]netmon.Interface, error) {
	netMu.Lock()
	defer netMu.Unlock()
	return netNow, nil
}

// SetNetwork takes over the phone's network state and lets a running node react to it
// (Wi-Fi to mobile data and back).
func (e *Engine) SetNetwork(js string) error {
	info, list, err := parseNetwork(js)
	if err != nil {
		return err
	}
	netMu.Lock()
	netNow = list
	netMu.Unlock()
	setDefaultRoute(info.Default, info.Gateway)

	e.mu.Lock()
	srv := e.srv
	e.mu.Unlock()
	if srv != nil {
		if nm, ok := srv.Sys().NetMon.GetOK(); ok {
			nm.InjectEvent()
		}
	}
	return nil
}

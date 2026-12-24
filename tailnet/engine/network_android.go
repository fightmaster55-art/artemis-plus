package engine

import "tailscale.com/net/netmon"

func init() { netmon.RegisterInterfaceGetter(currentInterfaces) }

func setDefaultRoute(ifName, gateway string) {
	netmon.UpdateLastKnownDefaultRouteInterface(ifName)
	netmon.UpdateLastKnownDefaultGateway(gateway)
}

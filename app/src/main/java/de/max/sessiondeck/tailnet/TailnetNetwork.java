package de.max.sessiondeck.tailnet;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.RouteInfo;
import android.os.Build;

import com.limelight.LimeLog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;

/** Reports the phone's network state to the engine: Android hides it from native code. */
final class TailnetNetwork {
    private TailnetNetwork() { }

    static void watch(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            @Override public void onLinkPropertiesChanged(Network n, LinkProperties lp) { TailnetNative.setNetwork(describe(lp)); }
            @Override public void onLost(Network n) { TailnetNative.setNetwork(describe(null)); }
        });
    }

    static String current(Context ctx) {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network n = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? cm.getActiveNetwork() : null;
        return describe(n == null ? null : cm.getLinkProperties(n));
    }

    private static String describe(LinkProperties lp) {
        try {
            JSONArray list = new JSONArray();
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                try {
                    list.put(toJson(ni));
                } catch (SocketException e) {
                    // vanished in the meantime
                }
            }
            String gateway = "";
            if (lp != null) {
                for (RouteInfo r : lp.getRoutes()) {
                    if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address && !r.getGateway().isAnyLocalAddress())
                        gateway = r.getGateway().getHostAddress();
                }
            }
            return new JSONObject()
                    .put("default", lp == null || lp.getInterfaceName() == null ? "" : lp.getInterfaceName())
                    .put("gateway", gateway)
                    .put("interfaces", list).toString();
        } catch (SocketException | JSONException | NullPointerException e) { // some devices throw NPEs in getNetworkInterfaces()
            LimeLog.warning("Tailnet: network state unavailable: " + e);
            return "{}";
        }
    }

    private static JSONObject toJson(NetworkInterface ni) throws SocketException, JSONException {
        JSONArray addrs = new JSONArray();
        for (InterfaceAddress a : ni.getInterfaceAddresses()) {
            if (a == null || a.getAddress() == null) continue;
            String ip = a.getAddress().getHostAddress();
            int zone = ip.indexOf('%'); // fe80::1%wlan0
            addrs.put((zone < 0 ? ip : ip.substring(0, zone)) + "/" + a.getNetworkPrefixLength());
        }
        return new JSONObject()
                .put("name", ni.getName()).put("index", ni.getIndex()).put("mtu", ni.getMTU())
                .put("up", ni.isUp()).put("loopback", ni.isLoopback())
                .put("p2p", ni.isPointToPoint()).put("multicast", ni.supportsMulticast())
                .put("addrs", addrs);
    }
}

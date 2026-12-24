package de.max.sessiondeck.tailnet;

import java.util.Locale;

/** Which addresses belong to a tailnet. No Android types, no lookups. */
public final class TailnetHosts {
    private TailnetHosts() { }

    /** Tailscale IPs (100.64.0.0/10, fd7a:115c:a1e0::/48) and full MagicDNS names. */
    public static boolean isTailnet(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
        if (h.startsWith("fd7a:115c:a1e0:")) return true;
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.endsWith(".ts.net")) return true;
        int[] ip = ipv4(h);
        return ip != null && ip[0] == 100 && ip[1] >= 64 && ip[1] < 128;
    }

    /** The loopback addresses the engine uses, one per tailnet host (127.64.0.0/10). */
    public static boolean isRelay(String host) {
        int[] ip = host == null ? null : ipv4(host);
        return ip != null && ip[0] == 127 && ip[1] >= 64 && ip[1] < 128;
    }

    /** Name of the phone in the tailnet: letters, digits and dashes only. */
    static String deviceName(String model) {
        String m = model == null ? "" : model.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (m.length() > 40) m = m.substring(0, 40);
        return m.isEmpty() ? "artemis" : "artemis-" + m;
    }

    private static int[] ipv4(String s) {
        String[] p = s.split("\\.", -1);
        if (p.length != 4) return null;
        int[] ip = new int[4];
        for (int i = 0; i < 4; i++) {
            if (!p[i].matches("[0-9]{1,3}")) return null;
            ip[i] = Integer.parseInt(p[i]);
            if (ip[i] > 255) return null;
        }
        return ip;
    }
}

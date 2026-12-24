package de.max.sessiondeck.files;

import java.util.Locale;

/**
 * File names the PC accepts. The host refuses a bad name instead of rewriting it
 * (Rubylight docs/native-api.md, "Files"), so the phone cleans it before sending.
 */
public final class FileNames {
    private FileNames() { }

    static final int MAX = 200;   // UTF-16 units

    public static String clean(String raw) {
        StringBuilder b = new StringBuilder();
        String in = raw == null ? "" : raw;
        for (int i = 0; i < in.length(); ) {
            int c = in.codePointAt(i);
            i += Character.charCount(c);
            int type = Character.getType(c);
            if (type == Character.FORMAT || type == Character.SURROGATE) continue;   // invisible or half an emoji
            if (type == Character.CONTROL || "\\/:*?\"<>|".indexOf(c) >= 0) b.append('_');
            else b.appendCodePoint(c);
        }
        String name = trimEnd(b.toString().trim());
        if (name.isEmpty()) return "Datei";
        if (isDevice(name)) name = "_" + name;
        if (name.toLowerCase(Locale.ROOT).endsWith(".part")) name += "_";   // the host's own ending for unfinished uploads
        if (name.length() <= MAX) return name;
        int dot = name.lastIndexOf('.');
        String ext = dot > 0 && name.length() - dot <= 20 ? name.substring(dot) : "";
        int cut = MAX - ext.length();
        if (Character.isHighSurrogate(name.charAt(cut - 1))) cut--;
        return trimEnd(name.substring(0, cut)) + ext;
    }

    // Windows drops dots and spaces at the end, the host refuses them
    static String trimEnd(String s) {
        int n = s.length();
        while (n > 0 && (s.charAt(n - 1) == '.' || s.charAt(n - 1) == ' ')) n--;
        return s.substring(0, n);
    }

    // CON, NUL.txt, "com1 .log": Windows reads them as devices
    static boolean isDevice(String name) {
        int dot = name.indexOf('.');
        String stem = trimEnd(dot < 0 ? name : name.substring(0, dot)).toUpperCase(Locale.ROOT);
        return stem.matches("CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|(COM|LPT)[0-9¹²³]");
    }

    /** "3,4 MB" */
    public static String size(long bytes) {
        if (bytes < 1000) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes / 1000.0;
        int u = 0;
        while (v >= 999.5 && u < units.length - 1) { v /= 1000; u++; }
        return String.format(Locale.GERMANY, v < 10 ? "%.1f %s" : "%.0f %s", v, units[u]);
    }
}

package de.max.sessiondeck.pairing;

import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.Map;

/**
 * The link in Rubylight's pairing QR code: rubylight://pair?v=1&host=&port=&otp=&pass=&id=&fp=&name=
 * Same rules as Rubylight's client/protocol/core/src/pairing_uri.rs. fp is the SHA-256 of the PC's certificate.
 */
public final class PairLink {
    private static final String PREFIX = "rubylight://pair?", SLASH_PREFIX = "rubylight://pair/?";

    public final String host, otp, passphrase, id, name;
    public final int port;
    private final byte[] fingerprint;

    private PairLink(Map<String, String> v) {
        host = v.get("host");
        port = Integer.parseInt(v.get("port"));
        otp = v.get("otp");
        passphrase = or(v.get("pass"));
        id = or(v.get("id"));
        name = shown(or(v.get("name")));
        fingerprint = new byte[32];
        for (int i = 0; i < 32; i++) fingerprint[i] = (byte) Integer.parseInt(v.get("fp").substring(2 * i, 2 * i + 2), 16);
    }

    private static String or(@Nullable String s) { return s == null ? "" : s; }

    static boolean isLink(String s) { return s.trim().startsWith(PREFIX) || s.trim().startsWith(SLASH_PREFIX); }

    /** null: not a pairing link, or one that is broken or of another version. */
    @Nullable public static PairLink parse(@Nullable String text) {
        if (text == null || text.length() > 4096 || !isLink(text)) return null;
        text = text.trim();
        Map<String, String> v = new HashMap<>();
        for (String part : text.substring(text.indexOf('?') + 1).split("&", -1)) {
            int eq = part.indexOf('=');
            String value = eq < 0 ? null : decode(part.substring(eq + 1));
            if (value == null || v.put(part.substring(0, eq), value) != null) return null;
        }
        if (!"1".equals(v.get("v")) || or(v.get("otp")).isEmpty() || !or(v.get("fp")).matches("[0-9A-Fa-f]{64}")
                || !or(v.get("port")).matches("[0-9]{1,5}") || !isAddress(or(v.get("host")))) return null;
        int port = Integer.parseInt(v.get("port"));
        return port < 1 || port > 65535 ? null : new PairLink(v);
    }

    /** Host name, IPv4 or IPv6. A % may only start an IPv6 zone: elsewhere the connection could go to another host than the one shown. */
    private static boolean isAddress(String h) {
        return h.length() <= 255 && (h.matches("[A-Za-z0-9._-]+")
                || h.matches("(\\[(?=.*:)[0-9A-Fa-f:.]+(%[A-Za-z0-9._-]+)?]|(?=.*:)[0-9A-Fa-f:.]+(%[A-Za-z0-9._-]+)?)"));
    }

    @Nullable private static String decode(String s) {
        byte[] in = s.getBytes(StandardCharsets.UTF_8);
        ByteBuffer out = ByteBuffer.allocate(in.length);
        for (int i = 0; i < in.length; i++) {
            if (in[i] != '%') { out.put(in[i]); continue; }
            int hi = i + 2 < in.length ? Character.digit(in[i + 1], 16) : -1, lo = i + 2 < in.length ? Character.digit(in[i + 2], 16) : -1;
            if (hi < 0 || lo < 0) return null;
            out.put((byte) (hi << 4 | lo));
            i += 2;
        }
        out.flip();
        try { return StandardCharsets.UTF_8.newDecoder().decode(out).toString(); }
        catch (CharacterCodingException e) { return null; }
    }

    /** The name is the link's own claim: no control or invisible characters, one line, at most 64 characters. */
    private static String shown(String s) {
        String t = s.replaceAll("\\s+", " ").replaceAll("[\\p{C}\\p{Zl}\\p{Zp}]", "").trim();
        return t.length() > 64 ? t.substring(0, 64) : t;
    }

    public String address() { return (host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host) + ":" + port; }

    public boolean matches(X509Certificate cert) {
        try { return MessageDigest.isEqual(fingerprint, MessageDigest.getInstance("SHA-256").digest(cert.getEncoded())); }
        catch (GeneralSecurityException e) { return false; }
    }
}

package de.max.sessiondeck.tailnet;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** JNI side of libtailnet.so (Go sources in /tailnet). Results are UTF-8 JSON. */
final class TailnetNative {
    private TailnetNative() { }

    static native byte[] start(String dir, String hostname);
    static native void stop();
    static native byte[] logout();
    static native byte[] status();
    static native byte[] route(String host, int httpPort);
    static native void setNetwork(String state);

    /** Unwraps {"value": ...} or throws the text of {"error": ...}. */
    static String value(byte[] result) throws IOException {
        try {
            JSONObject o = new JSONObject(new String(result, StandardCharsets.UTF_8));
            if (o.has("error")) throw new IOException(o.getString("error"));
            return o.getString("value");
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }
}

package de.max.sessiondeck.tailnet;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.limelight.LimeLog;
import com.limelight.nvstream.http.ComputerDetails;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tailscale inside the app: only Artemis+ is in the tailnet, the phone needs no VPN.
 * The engine gives every tailnet host a loopback address with the usual streaming ports;
 * {@link #route} swaps the address right before connecting, stored addresses stay the Tailscale ones.
 * It runs while a screen of the app is visible and starts on first use.
 */
public final class Tailnet {
    private static final long STOP_AFTER_MS = 3 * 60 * 1000; // long enough for the login in the browser

    private static Context app;             // null until init (and in tests)
    private static boolean loaded, started; // guarded by the class
    private static int visible;             // main thread only
    private static final ExecutorService background = Executors.newSingleThreadExecutor();

    private Tailnet() { }

    public static void init(Application a) {
        app = a;
        Handler main = new Handler(Looper.getMainLooper());
        Runnable stop = () -> background.execute(Tailnet::stop);
        a.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity x) { visible++; main.removeCallbacks(stop); }
            @Override public void onActivityStopped(Activity x) { if (--visible == 0) main.postDelayed(stop, STOP_AFTER_MS); }
            @Override public void onActivityCreated(Activity x, Bundle b) { }
            @Override public void onActivityResumed(Activity x) { }
            @Override public void onActivityPaused(Activity x) { }
            @Override public void onActivitySaveInstanceState(Activity x, Bundle b) { }
            @Override public void onActivityDestroyed(Activity x) { }
        });
    }

    private static SharedPreferences prefs() { return app.getSharedPreferences("tailnet", Context.MODE_PRIVATE); }

    public static boolean isEnabled() { return app != null && prefs().getBoolean("enabled", false); }

    static void setEnabled(boolean on) { prefs().edit().putBoolean("enabled", on).apply(); }

    /** True for Tailscale addresses while the built-in Tailscale is on. */
    public static boolean handles(String host) { return isEnabled() && TailnetHosts.isTailnet(host); }

    /** The address to connect to for streaming; anything outside the tailnet is returned unchanged. */
    public static ComputerDetails.AddressTuple route(ComputerDetails.AddressTuple a) throws IOException {
        if (a == null || !handles(a.address)) return a;
        start();
        return new ComputerDetails.AddressTuple(TailnetNative.value(TailnetNative.route(a.address, a.port)), a.port);
    }

    static synchronized void start() throws IOException {
        if (started) return;
        try {
            if (!loaded) {
                System.loadLibrary("tailnet");
                TailnetNative.setNetwork(TailnetNetwork.current(app));
                TailnetNetwork.watch(app);
                loaded = true;
            }
        } catch (UnsatisfiedLinkError e) {
            throw new IOException("libtailnet.so fehlt oder passt nicht zu diesem Gerät", e);
        }
        File dir = new File(app.getNoBackupFilesDir(), "tailnet");
        TailnetNative.value(TailnetNative.start(dir.getPath(), TailnetHosts.deviceName(Build.MODEL)));
        started = true;
        LimeLog.info("Tailnet: started");
    }

    static synchronized void stop() {
        if (!started) return;
        TailnetNative.stop();
        started = false;
        LimeLog.info("Tailnet: stopped");
    }

    /** Leaves the tailnet; the device entry disappears there as well if the phone is online. */
    static synchronized void logout() throws IOException {
        setEnabled(false);
        start();
        started = false; // the engine stops itself, also when the server did not answer
        TailnetNative.value(TailnetNative.logout());
    }

    /** Blocks briefly, not for the main thread. Does not start anything. */
    static TailnetStatus status() {
        synchronized (Tailnet.class) {
            if (!started) return new TailnetStatus();
        }
        return TailnetStatus.parse(new String(TailnetNative.status(), StandardCharsets.UTF_8));
    }
}

package de.max.sessiondeck.power;

import android.content.Context;

import androidx.annotation.Nullable;

import com.limelight.LimeLog;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.wol.WakeOnLanSender;

import java.io.IOException;

/**
 * Gets a PC running: wakes it over the network, from the phone and from Home Assistant, and switches its plug on
 * if that is off. The plug is never switched off, that would cut the power of a sleeping PC.
 * Whoever starts this watches for the PC to come online and calls {@link #stop}.
 */
public final class PowerOn {
    /** Called on the worker thread. */
    public interface Listener { void status(String text); void failed(String text); }
    interface Sender { void send() throws IOException; }

    static final long WAKE_MS = 90_000, BOOT_MS = 180_000;

    private final Sender phone;           // null: the PC never told us its network card
    private final String mac, plug;
    private final HomeAssistant ha;       // null: not set up
    private final Listener listener;
    long pause = 5_000;                   // between two rounds; the tests shorten both
    long wakeMs = WAKE_MS, bootMs = BOOT_MS;
    private Thread thread;
    private volatile boolean stopped;

    PowerOn(@Nullable Sender phone, @Nullable String mac, @Nullable HomeAssistant ha, @Nullable String plug, Listener listener) {
        this.phone = phone; this.mac = mac; this.ha = ha; this.plug = ha == null ? null : plug; this.listener = listener;
    }

    public static PowerOn start(Context c, ComputerDetails pc, Listener l) {
        PowerConfig cfg = new PowerConfig(c);
        PowerOn p = new PowerOn(pc.macAddress == null ? null : () -> WakeOnLanSender.sendWolPacket(pc), pc.macAddress, cfg.homeAssistant(), cfg.plug(pc.uuid), l);
        p.thread = new Thread(p::run, "deck-power-on");
        p.thread.start();
        return p;
    }

    public void stop() { stopped = true; if (thread != null) thread.interrupt(); }

    void run() {
        if (mac == null && plug == null) {
            fail("Artemis+ kennt die Netzwerkkarte des PCs noch nicht. Verbinde dich einmal, während er an ist, oder richte eine Steckdose ein.");
            return;
        }
        listener.status("PC wird geweckt …");
        wakeFromPhone();   // first, Home Assistant may take a while to answer
        boolean switched = false, wasOn = false;
        String problem = null;
        if (plug != null) {
            try {
                HomeAssistant.Entity e = ha.state(plug);
                if (stopped) return;
                if (e.state.equals("off")) {
                    listener.status("Steckdose wird eingeschaltet …");
                    ha.turnOn(plug);
                    switched = true;
                    listener.status("Steckdose ist an, PC startet …");
                } else if (e.state.equals("on")) wasOn = true;
                else problem = "Die Steckdose meldet sich nicht in Home Assistant.";
            } catch (IOException e) { problem = e.getMessage(); }
        }
        long end = System.nanoTime() + (switched ? bootMs : wakeMs) * 1_000_000;
        for (int round = 0; !stopped && System.nanoTime() < end; round++) {
            if (round > 0) wakeFromPhone();
            if (ha != null && mac != null && round % 3 == 0) {
                try { ha.wake(mac); } catch (IOException e) { LimeLog.info("deck power: wake through Home Assistant: " + e.getMessage()); }   // the integration is optional
            }
            try { Thread.sleep(pause); } catch (InterruptedException e) { return; }
        }
        if (switched) fail("Die Steckdose ist an, aber der PC meldet sich nicht.");
        else if (problem != null) fail("Der PC ist nicht aufgewacht. " + problem);
        else if (wasOn) fail("Der PC ist nicht aufgewacht. Seine Steckdose war schon an, vermutlich ist er heruntergefahren.");
        else fail("Der PC ist nicht aufgewacht.");
    }

    private void fail(String s) { if (!stopped) listener.failed(s); }

    private void wakeFromPhone() {
        if (phone == null) return;
        try { phone.send(); } catch (IOException e) { LimeLog.info("deck power: wake: " + e.getMessage()); }
    }

    /** For Artemis' shortcuts, which wake the PC themselves: true if the plug was off and is on now. Blocks. */
    public static boolean plugOn(Context c, String pc) {
        PowerConfig cfg = new PowerConfig(c);
        HomeAssistant ha = cfg.homeAssistant();
        String plug = cfg.plug(pc);
        if (ha == null || plug == null) return false;
        try {
            if (!ha.state(plug).state.equals("off")) return false;
            ha.turnOn(plug);
            return true;
        } catch (IOException e) { LimeLog.info("deck power: plug: " + e.getMessage()); return false; }
    }
}

package de.max.sessiondeck.files;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.limelight.nvstream.http.ComputerDetails;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** The transfers of this app run, shared by the service that works them off and the screen that shows them. */
public final class Transfers {
    public enum State { WAITING, RUNNING, DONE, FAILED, CANCELLED }

    public static final class Item {
        public final boolean isUpload;
        public final String pc;                        // uuid
        final ComputerDetails.AddressTuple address;    // where the PC answered last, may be null
        final String place, dir;                       // where on the PC; place null: the first folder that takes files
        final Uri source;                              // upload: the file on the phone
        public volatile String name;
        public volatile State state = State.WAITING;
        public volatile long done, size;               // size -1: not known yet
        public volatile String error;
        public volatile Uri result;                    // download: the file on the phone
        volatile PcFiles.Stop stop = new PcFiles.Stop();

        Item(boolean isUpload, String pc, ComputerDetails.AddressTuple address, String place, String dir, Uri source, String name, long size) {
            this.isUpload = isUpload; this.pc = pc; this.address = address; this.place = place; this.dir = dir; this.source = source; this.name = name; this.size = size;
        }
        public boolean isOpen() { return state == State.WAITING || state == State.RUNNING; }
        public int percent() { return size <= 0 ? 0 : (int) Math.min(100, done * 100 / size); }
    }

    private static final List<Item> items = new ArrayList<>();
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static Runnable listener;
    private static boolean posted;

    private Transfers() { }

    static synchronized void add(Item i) { items.add(i); changed(); }

    /** Newest first. */
    public static synchronized List<Item> all() { List<Item> l = new ArrayList<>(items); Collections.reverse(l); return l; }

    /** One direction, what matters now first: running, failed, waiting (next one first), then the finished, newest first. */
    static List<Item> sorted(boolean isUpload) {
        List<List<Item>> groups = new ArrayList<>();
        for (int i = 0; i < 4; i++) groups.add(new ArrayList<>());
        for (Item i : all()) {
            if (i.isUpload != isUpload) continue;
            State s = i.state;   // may change meanwhile
            if (s == State.WAITING) groups.get(2).add(0, i);
            else groups.get(s == State.RUNNING ? 0 : s == State.FAILED ? 1 : 3).add(i);
        }
        List<Item> l = new ArrayList<>();
        for (List<Item> g : groups) l.addAll(g);
        return l;
    }

    /** Takes the oldest waiting transfer, or null. */
    static synchronized Item next() {
        for (Item i : items) if (i.state == State.WAITING) { i.state = State.RUNNING; changed(); return i; }
        return null;
    }

    static synchronized void finish(Item i, State state, String error) { i.state = state; i.error = error; changed(); }

    public static synchronized void cancel(Item i) {
        if (i.state == State.WAITING) i.state = State.CANCELLED;
        i.stop.stop();
        changed();
    }

    /** The service could not start: nothing would ever pick these up. */
    static synchronized void failWaiting(String error) { for (Item i : items) if (i.state == State.WAITING) finish(i, State.FAILED, error); }

    static synchronized void cancelAll() { for (Item i : items) if (i.isOpen()) cancel(i); }

    static synchronized boolean retry(Item i) {
        if (i.state != State.FAILED && i.state != State.CANCELLED) return false;
        i.stop = new PcFiles.Stop();
        i.done = 0; i.error = null; i.state = State.WAITING;
        changed();
        return true;
    }

    public static synchronized void clearFinished() {
        for (Iterator<Item> it = items.iterator(); it.hasNext(); ) if (!it.next().isOpen()) it.remove();
        changed();
    }

    /** One listener (the visible screen), called on the UI thread at most every 150 ms. */
    public static synchronized void listen(Runnable r) { listener = r; }

    /** Leaves the listener alone if another screen has taken over already. */
    public static synchronized void unlisten(Runnable r) { if (listener == r) listener = null; }

    static synchronized void changed() {
        if (posted || listener == null) return;
        posted = true;
        ui.postDelayed(() -> {
            Runnable r;
            synchronized (Transfers.class) { posted = false; r = listener; }
            if (r != null) r.run();
        }, 150);
    }
}

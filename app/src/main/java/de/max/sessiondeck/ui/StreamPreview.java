package de.max.sessiondeck.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.view.PixelCopy;
import android.view.SurfaceView;

import androidx.preference.PreferenceManager;

import com.limelight.Game;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The last picture of a stream, kept in the app's private storage (one JPEG per PC and app) for the home screen.
 * Taken when the stream goes to the background and once more right before the connection is stopped.
 */
public final class StreamPreview {
    public static final String PREF = "deck_stream_preview";
    static final int MAX_SIDE = 1280;
    static final long WAIT_MS = 300;       // the surface must live until the copy is done; more would be a visible hang

    private static Handler worker;
    /** Set by the home screen while it is visible: a picture was just written. Runs on the main thread. */
    static Runnable onSaved;

    private StreamPreview() { }

    public static boolean enabled(Context c) { return PreferenceManager.getDefaultSharedPreferences(c).getBoolean(PREF, true); }

    static File dir(Context c) { return new File(c.getFilesDir(), "stream-preview"); }

    static String name(String pc, int appId) { return pc.replaceAll("[^A-Za-z0-9-]", "") + "_" + appId + ".jpg"; }

    public static File file(Context c, String pc, int appId) { return new File(dir(c), name(pc, appId)); }

    /** Notes the running stream for "Zuletzt gestreamt". */
    public static void record(Game game) {
        Intent i = game.getIntent();
        String pc = i.getStringExtra(Game.EXTRA_PC_UUID), app = i.getStringExtra(Game.EXTRA_APP_NAME), uuid = i.getStringExtra(Game.EXTRA_APP_UUID);
        int id = i.getIntExtra(Game.EXTRA_APP_ID, 0);
        if (pc == null || id == 0) return;
        if (app == null || app.equals("app")) {   // resumed from the PC list, which does not know the name
            app = null;
            for (Recents.Entry e : Recents.of(game, pc)) if (e.appId == id) { app = e.app; uuid = e.appUuid; }
            if (app == null) return;
        }
        Recents.add(game, new Recents.Entry(pc, id, uuid == null ? "" : uuid, app, i.getBooleanExtra(Game.EXTRA_APP_HDR, false), System.currentTimeMillis()));
    }

    /** Main thread. last: the surface goes away right after, so wait (briefly) for the copy. */
    public static void capture(Game game, SurfaceView view, boolean last) {
        if (last) record(game);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !enabled(game) || view == null || !view.getHolder().getSurface().isValid()) return;
        String pc = game.getIntent().getStringExtra(Game.EXTRA_PC_UUID);
        int id = game.getIntent().getIntExtra(Game.EXTRA_APP_ID, 0);
        Rect r = view.getHolder().getSurfaceFrame();
        if (pc == null || id == 0 || r.width() <= 0 || r.height() <= 0) return;
        int[] size = fit(r.width(), r.height());
        File target = file(game, pc, id);
        CountDownLatch copied = new CountDownLatch(1);
        try {
            Bitmap b = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
            PixelCopy.request(view, b, result -> {
                copied.countDown();
                if (result != PixelCopy.SUCCESS) Log.w("DeckPreview", "PixelCopy " + result);
                else if (!isBlack(b)) save(b, target);   // black: nothing decoded yet, keep the older picture
            }, worker());
            if (last && !copied.await(WAIT_MS, TimeUnit.MILLISECONDS)) Log.w("DeckPreview", "PixelCopy too slow");
        } catch (IllegalArgumentException e) {
            Log.w("DeckPreview", "no picture", e);       // surface already gone
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static int[] fit(int w, int h) {
        float f = Math.min(1f, (float) MAX_SIDE / Math.max(w, h));
        return new int[]{Math.max(1, Math.round(w * f)), Math.max(1, Math.round(h * f))};
    }

    static boolean isBlack(Bitmap b) {
        for (int y = 1; y < 12; y++) for (int x = 1; x < 12; x++) {
            int p = b.getPixel(b.getWidth() * x / 12, b.getHeight() * y / 12);
            if (Color.red(p) + Color.green(p) + Color.blue(p) > 24) return false;
        }
        return true;
    }

    static void save(Bitmap b, File target) {
        File dir = target.getParentFile(), tmp = new File(dir, target.getName() + ".tmp");
        if (!dir.isDirectory() && !dir.mkdirs()) { Log.w("DeckPreview", "mkdirs " + dir); return; }
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            b.compress(Bitmap.CompressFormat.JPEG, 86, out);
        } catch (Exception e) { Log.w("DeckPreview", "save", e); tmp.delete(); return; }
        if (!tmp.renameTo(target)) { Log.w("DeckPreview", "rename " + target); tmp.delete(); return; }
        new Handler(Looper.getMainLooper()).post(() -> { if (onSaved != null) onSaved.run(); });
    }

    /** Null if there is none. */
    static Bitmap load(File f) { return f.isFile() ? BitmapFactory.decodeFile(f.getPath()) : null; }

    static void delete(Context c, String pc, int appId) { file(c, pc, appId).delete(); }

    /** PC removed. */
    public static void forget(Context c, String pc) {
        for (Recents.Entry e : Recents.of(c, pc)) { Recents.remove(c, pc, e.appId); delete(c, pc, e.appId); }
    }

    /** Switched off in the settings: nothing stays behind. */
    static void clear(Context c) {
        File[] all = dir(c).listFiles();
        if (all != null) for (File f : all) f.delete();
    }

    private static synchronized Handler worker() {
        if (worker == null) { HandlerThread t = new HandlerThread("deck-preview"); t.start(); worker = new Handler(t.getLooper()); }
        return worker;
    }
}

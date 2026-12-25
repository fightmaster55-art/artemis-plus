package de.max.sessiondeck.files;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.limelight.LimeLog;
import com.limelight.nvstream.http.ComputerDetails;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Works off {@link Transfers} one after another, in the foreground so that a long transfer survives leaving the app. */
public final class TransferService extends Service {
    static final String CHANNEL = "deck_files", CANCEL = "de.max.sessiondeck.files.CANCEL";
    static final int NOTE = 7401, DONE_NOTE = 7402;
    static final String PHONE_FOLDER = "Artemis";   // in the phone's Downloads

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int lastStart;
    private int sent, fetched, failed;              // of this run, worker thread only
    private long noted;
    private volatile boolean isWorking;

    /** Queues files from the phone; asks their providers for names, so not on the UI thread. The caller must hold read access. */
    static void upload(Context ctx, String pc, ComputerDetails.AddressTuple address, String place, String dir, List<Uri> uris) {
        if (uris.isEmpty()) return;
        for (Uri u : uris) Transfers.add(new Transfers.Item(true, pc, address, place, dir, u, displayName(ctx, u), -1));
        start(ctx, uris);
    }

    static void download(Context ctx, String pc, ComputerDetails.AddressTuple address, String place, String dir, PcFiles.Entry e) {
        Transfers.add(new Transfers.Item(false, pc, address, place, dir, null, e.name, e.size));
        start(ctx, null);
    }

    static void retry(Context ctx, Transfers.Item i) {
        if (Transfers.retry(i)) start(ctx, i.source == null ? null : java.util.Collections.singletonList(i.source));
    }

    private static void start(Context ctx, List<Uri> uris) {
        Intent i = new Intent(ctx, TransferService.class);
        if (uris != null) {
            // the grant lasts until this start is stopped, also when the picking screen is long gone
            ClipData clip = ClipData.newRawUri("files", uris.get(0));
            for (Uri u : uris.subList(1, uris.size())) clip.addItem(new ClipData.Item(u));
            i.setClipData(clip);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        try { ContextCompat.startForegroundService(ctx, i); }
        catch (RuntimeException e) {   // read access is gone (old share), too many files at once, or the app is in the background
            LimeLog.warning("deck files: " + e);
            Transfers.failWaiting(uris != null ? "Kein Zugriff mehr auf die Datei. Bitte neu auswählen." : "Übertragung ließ sich nicht starten.");
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastStart = startId;
        Notification n = note(null);
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTE, n);
        if (intent != null && CANCEL.equals(intent.getAction())) Transfers.cancelAll();
        worker.execute(this::work);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (isWorking) Transfers.cancelAll();   // the system stops us early; else leave what waits for the next start
        worker.shutdown();
        super.onDestroy();
    }

    private void work() {
        PowerManager.WakeLock awake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Artemis:files");
        awake.setReferenceCounted(false);
        isWorking = true;
        try {
            Transfers.Item i;
            while ((i = Transfers.next()) != null) {
                awake.acquire(6 * 60 * 60 * 1000L);
                run(i);
            }
        } finally { isWorking = false; if (awake.isHeld()) awake.release(); }
        // read before stopping: a start that comes in meanwhile has a newer id and keeps the service alive
        int id = lastStart;
        if (!stopSelfResult(id)) return;
        summary();
    }

    private void run(Transfers.Item i) {
        try {
            PcFiles.Folder folder = new PcFiles.Folder();
            folder.place = i.place;
            folder.dir = i.dir;
            folder.isForUpload = true;   // no listing needed to fetch either
            PcFiles pc = PcFiles.connect(this, i.pc, i.address, folder);
            if (i.isUpload) { send(i, pc, folder); sent++; } else { fetch(i, pc); fetched++; }
            Transfers.finish(i, Transfers.State.DONE, null);
        } catch (Exception e) {
            if (i.stop.isStopped()) { Transfers.finish(i, Transfers.State.CANCELLED, null); return; }
            LimeLog.warning("deck files: " + i.name + ": " + e);
            failed++;
            boolean isOurs = e instanceof PcFiles.Refused || e instanceof PcFiles.Local;
            Transfers.finish(i, Transfers.State.FAILED, isOurs ? e.getMessage() : "Verbindung zum PC unterbrochen.");
        }
    }

    private void send(Transfers.Item i, PcFiles pc, PcFiles.Folder folder) throws IOException {
        if (!folder.mayUpload) throw new PcFiles.Refused("read_only", "In diesen Ordner darf das Handy nur lesen.");
        File spool = null;
        try {
            long size = length(i.source);
            if (size < 0) {   // a cloud file without a size: the PC needs one up front
                spool = File.createTempFile("upload", null, getCacheDir());
                try (InputStream in = open(i.source); OutputStream out = new FileOutputStream(spool)) {
                    byte[] buf = new byte[PcFiles.CHUNK];
                    for (int n; (n = in.read(buf)) >= 0; ) {
                        if (i.stop.isStopped()) throw new IOException("cancelled");
                        out.write(buf, 0, n);
                    }
                } catch (PcFiles.Local e) { throw e; }
                catch (IOException e) { throw new PcFiles.Local("Die Datei lässt sich nicht lesen.", e); }
                size = spool.length();
            }
            i.size = size;
            if (size > folder.max) throw new PcFiles.Refused("too_large", "Die Datei ist größer, als der PC erlaubt (" + FileNames.size(folder.max) + ").");
            if (folder.free >= 0 && size > folder.free) throw new PcFiles.Refused("insufficient_storage", PcFiles.text("insufficient_storage", 507, ""));
            try (InputStream in = spool != null ? new FileInputStream(spool) : open(i.source)) {
                i.name = pc.upload(folder.place, folder.dir, i.name, in, size, (done, total) -> progress(i, done), i.stop);
            }
        } finally { if (spool != null) spool.delete(); }
    }

    private InputStream open(Uri uri) throws PcFiles.Local {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in != null) return in;
        } catch (IOException | SecurityException e) { throw new PcFiles.Local("Die Datei lässt sich nicht öffnen.", e); }
        throw new PcFiles.Local("Die Datei lässt sich nicht öffnen.", null);
    }

    private long length(Uri uri) {
        try (AssetFileDescriptor f = getContentResolver().openAssetFileDescriptor(uri, "r")) { return f == null ? -1 : f.getLength(); }
        catch (Exception e) { return -1; }   // open() reports what is wrong
    }

    private void fetch(Transfers.Item i, PcFiles pc) throws IOException {
        String ext = i.name.contains(".") ? i.name.substring(i.name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        String known = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        String mime = known == null ? "application/octet-stream" : known;
        if (Build.VERSION.SDK_INT < 29) { fetchLegacy(i, pc); return; }
        ContentResolver r = getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, i.name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + PHONE_FOLDER);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);   // other apps see the file only once it is complete
        Uri uri;
        try { uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v); }
        catch (RuntimeException e) { throw new PcFiles.Local("Speichern auf dem Handy ging nicht.", e); }
        if (uri == null) throw new PcFiles.Local("Speichern auf dem Handy ging nicht.", null);
        boolean isComplete = false;
        try {
            try (OutputStream out = r.openOutputStream(uri)) {
                if (out == null) throw new PcFiles.Local("Speichern auf dem Handy ging nicht.", null);
                pc.download(i.place, i.dir, i.name, out, (done, total) -> { i.size = total; progress(i, done); }, i.stop);
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            r.update(uri, v, null, null);
            i.result = uri;
            isComplete = true;
        } finally { if (!isComplete) r.delete(uri, null, null); }
    }

    // before Android 10: the app's own download folder, which needs no storage permission
    private void fetchLegacy(Transfers.Item i, PcFiles pc) throws IOException {
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) throw new PcFiles.Local("Der Speicher des Handys ist nicht bereit.", null);
        String name = FileNames.clean(i.name);
        int dot = name.lastIndexOf('.');
        File f = new File(dir, name);
        for (int n = 1; f.exists(); n++) f = new File(dir, dot > 0 ? name.substring(0, dot) + " (" + n + ")" + name.substring(dot) : name + " (" + n + ")");
        boolean isComplete = false;
        try {
            try (OutputStream out = new FileOutputStream(f)) { pc.download(i.place, i.dir, i.name, out, (done, total) -> { i.size = total; progress(i, done); }, i.stop); }
            isComplete = true;
        } finally { if (!isComplete) f.delete(); }
        try { i.result = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f); }
        catch (IllegalArgumentException e) { LimeLog.warning("deck files: " + e); }   // saved, only not openable from here
    }

    static String displayName(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return FileNames.clean(c.getString(0));
        } catch (Exception e) { LimeLog.warning("deck files: no name for " + uri + ": " + e); }
        return FileNames.clean(uri.getLastPathSegment());
    }

    private void progress(Transfers.Item i, long done) {
        i.done = done;
        Transfers.changed();
        long now = SystemClock.elapsedRealtime();
        if (now - noted < 1000 || i.stop.isStopped()) return;   // Android drops notifications that update faster
        noted = now;
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTE, note(i));
    }

    private NotificationCompat.Builder builder() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "Dateitransfer", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c);
        }
        Intent open = new Intent(this, FilesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    }

    private Notification note(Transfers.Item i) {
        PendingIntent cancel = PendingIntent.getService(this, 1, new Intent(this, TransferService.class).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE);
        return builder().setOngoing(true).setOnlyAlertOnce(true)
                .setSmallIcon(i != null && !i.isUpload ? android.R.drawable.stat_sys_download : android.R.drawable.stat_sys_upload)
                .setContentTitle(i == null ? "Dateitransfer" : i.name)
                .setContentText(i == null ? null : FileNames.size(i.done) + " von " + FileNames.size(i.size))
                .setProgress(100, i == null ? 0 : i.percent(), i == null)
                .addAction(0, "Abbrechen", cancel).build();
    }

    // what remains in the notification bar once everything is through
    private void summary() {
        if (sent + fetched + failed == 0) return;
        StringBuilder b = new StringBuilder();
        if (sent > 0) b.append(sent).append(" gesendet");
        if (fetched > 0) b.append(b.length() > 0 ? ", " : "").append(fetched).append(" geholt");
        if (failed > 0) b.append(b.length() > 0 ? ", " : "").append(failed).append(" fehlgeschlagen");
        Notification n = builder().setAutoCancel(true)
                .setSmallIcon(failed > 0 ? android.R.drawable.stat_notify_error : android.R.drawable.stat_sys_download_done)
                .setContentTitle("Dateitransfer fertig").setContentText(b).build();
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(DONE_NOTE, n);
    }
}

package de.max.sessiondeck.files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.widget.ListView;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.computers.ComputerDatabaseManager;
import com.limelight.nvstream.http.ComputerDetails;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;

// Screen, queue and service together, with a paired PC in the database and the fake PC of PcFilesTest
@Config(sdk = {33}, qualifiers = "w800dp-h890dp-xhdpi", shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner.class)
public class FilesFlowTest {
    static final String UUID = "AAAAAAAA-0000-0000-0000-000000000001";
    final PcFilesTest pc = new PcFilesTest();
    Context ctx;

    @Before
    public void pair() throws Exception {
        pc.isPhoneKnown = false;   // the app makes its own certificate here
        pc.startPc();
        ctx = ApplicationProvider.getApplicationContext();
        ComputerDetails d = new ComputerDetails();
        d.uuid = UUID;
        d.name = "Max-PC";
        d.manualAddress = new ComputerDetails.AddressTuple("127.0.0.1", pc.http.getPort());
        d.serverCert = pc.pcCert.certificate();
        ComputerDatabaseManager db = new ComputerDatabaseManager(ctx);
        db.updateComputer(d);
        db.close();
        for (Transfers.Item i : Transfers.all()) Transfers.cancel(i);
        Transfers.clearFinished();
    }

    @After public void stop() throws Exception { pc.stopPc(); }

    interface Check { boolean ok(); }

    static void await(Check c) throws Exception {
        for (int i = 0; i < 400 && !c.ok(); i++) { Thread.sleep(25); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)); }
        assertTrue("timeout", c.ok());
    }

    static void work() throws Exception {
        ServiceController<TransferService> s = Robolectric.buildService(TransferService.class).create().startCommand(0, 1);
        await(() -> { for (Transfers.Item i : Transfers.all()) if (i.isOpen()) return false; return true; });
        s.destroy();
    }

    static FilesActivity open(Context ctx, Intent i) throws Exception {
        ActivityController<FilesActivity> c = Robolectric.buildActivity(FilesActivity.class, i).setup();
        await(() -> c.get().folder != null || c.get().error != null);
        return c.get();
    }

    static Intent forPc() { return new Intent().putExtra(FilesActivity.PC, UUID); }

    static ListView list(View v) {
        if (v instanceof ListView) return (ListView) v;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) { ListView l = list(((android.view.ViewGroup) v).getChildAt(i)); if (l != null) return l; }
        return null;
    }

    static void render(FilesActivity a, String name) throws Exception {
        shadowOf(Looper.getMainLooper()).idle();
        View v = a.getWindow().getDecorView();
        v.measure(View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1780, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, 1600, 1780);
        Bitmap b = Bitmap.createBitmap(1600, 1780, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        File dir = new File(System.getProperty("java.io.tmpdir"), "deck-files-render");
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    @Test
    public void sendsFromPhoneAndFetchesFromPc() throws Exception {
        byte[] photo = PcFilesTest.bytes(300_000), save = PcFilesTest.bytes(70_000);
        Uri uri = Uri.parse("content://photos/IMG_1.jpg");
        shadowOf(ctx.getContentResolver()).registerInputStreamSupplier(uri, () -> new ByteArrayInputStream(photo));
        TransferService.upload(ctx, UUID, null, null, "", Collections.singletonList(uri));
        Intent started = shadowOf((android.app.Application) ctx).getNextStartedService();
        assertEquals("the service gets read access", uri, started.getClipData().getItemAt(0).getUri());
        assertTrue((started.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        work();
        assertNull(Transfers.all().get(0).error);
        assertArrayEquals(photo, pc.onPc.get("IMG_1.jpg"));

        pc.onPc.put("Spielstand.sav", save);
        FilesActivity a = open(ctx, forPc());
        assertNull(a.error);
        assertEquals(2, a.folder.files.size());
        render(a, "liste");
        for (Object row : a.rows) if (row instanceof PcFiles.Entry && ((PcFiles.Entry) row).name.equals("Spielstand.sav")) { a.tap(row); break; }
        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        shadowOf(ctx.getContentResolver()).registerOutputStreamSupplier(Uri.parse("content://media/external/downloads/1"), () -> saved);
        work();
        Transfers.Item got = Transfers.all().get(0);
        assertEquals(got.error, Transfers.State.DONE, got.state);
        assertNotNull(got.result);
        assertArrayEquals(save, saved.toByteArray());
        a.show();
        render(a, "fertig");
    }

    @Test
    public void showsHowToSwitchItOn() throws Exception {
        pc.features = "[\"library\"]";
        FilesActivity a = open(ctx, forPc());
        assertTrue(a.error, a.error.contains("Freigegebene Ordner") && a.error.contains("einschalten"));
        assertFalse(a.sendButton.isEnabled());
        render(a, "aus");
    }

    @Test
    public void browsesASharedFolderAndSendsIntoIt() throws Exception {
        pc.features = "[\"library\",\"folders\"]";
        pc.grant = "write";
        pc.shared.put("Mods", null);
        pc.shared.put("Mods/alt.zip", PcFilesTest.bytes(5_000));
        pc.shared.put("Spielstand.sav", PcFilesTest.bytes(70_000));
        FilesActivity a = open(ctx, forPc());
        assertNull(a.error);
        assertTrue(a.sendButton.isEnabled());
        render(a, "freigegeben");
        a.tap(a.folder.files.get(0));
        await(() -> a.folder != null || a.error != null);
        assertEquals("Spiele/Mods", a.folder.path);
        byte[] photo = PcFilesTest.bytes(20_000);
        Uri uri = Uri.parse("content://photos/neu.jpg");
        shadowOf(ctx.getContentResolver()).registerInputStreamSupplier(uri, () -> new ByteArrayInputStream(photo));
        a.send(Collections.singletonList(uri));
        await(() -> !Transfers.all().isEmpty());
        work();
        assertNull(Transfers.all().get(0).error);
        assertArrayEquals(photo, pc.shared.get("Mods/neu.jpg"));
        a.onBackPressed();
        assertEquals("", a.dir);
        assertFalse(a.isFinishing());
    }

    static Transfers.Item add(boolean isUpload, String name, Transfers.State state) {
        Transfers.Item i = new Transfers.Item(isUpload, UUID, null, "", "", null, name, 1000);
        i.state = state;
        if (state == Transfers.State.RUNNING) i.done = 400;
        if (state == Transfers.State.FAILED) i.error = "Verbindung zum PC unterbrochen.";
        Transfers.add(i);
        return i;
    }

    static String shown(FilesActivity a) {
        StringBuilder b = new StringBuilder();
        for (Object o : a.rows) {
            if (o.equals("Dateien auf dem PC")) break;
            b.append(o instanceof Transfers.Item ? ((Transfers.Item) o).name : o instanceof FilesActivity.Note ? "[" + ((FilesActivity.Note) o).text + "]" : o + ":").append(' ');
        }
        return b.toString().trim();
    }

    static void tapNote(FilesActivity a, String text) {
        for (Object o : new java.util.ArrayList<>(a.rows)) if (o instanceof FilesActivity.Note && ((FilesActivity.Note) o).text.startsWith(text)) { a.tap(o); return; }
        throw new AssertionError(text + " missing in " + shown(a));
    }

    @Test
    public void historyIsSplitShortAndClearable() throws Exception {
        for (int i = 1; i <= 4; i++) add(true, "hin" + i, Transfers.State.DONE);
        add(true, "kaputt", Transfers.State.FAILED);
        add(true, "wartet1", Transfers.State.WAITING);
        add(true, "wartet2", Transfers.State.WAITING);
        Transfers.Item running = add(true, "laeuft", Transfers.State.RUNNING);
        add(false, "her", Transfers.State.DONE);
        FilesActivity a = open(ctx, forPc());
        assertEquals("Zum PC: laeuft kaputt wartet1 [Mehr anzeigen (5)] Aufs Handy: her [Verlauf löschen]", shown(a));
        render(a, "verlauf");
        tapNote(a, "Mehr anzeigen");
        assertEquals("Zum PC: laeuft kaputt wartet1 wartet2 hin4 hin3 hin2 hin1 [Weniger anzeigen] Aufs Handy: her [Verlauf löschen]", shown(a));
        tapNote(a, "Verlauf löschen");
        a.show();
        assertEquals("open transfers stay", "Zum PC: laeuft wartet1 wartet2", shown(a));
        Transfers.finish(running, Transfers.State.DONE, null);
    }

    @Test
    public void sharingAsksFirstAndIgnoresPrivateFiles() throws Exception {
        Intent share = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, Uri.parse("content://photos/2"));
        open(ctx, share);
        assertNotNull("asks before sending", ShadowDialog.getLatestDialog());
        assertTrue(Transfers.all().isEmpty());
        ShadowDialog.reset();
        for (String bad : new String[]{"file:///data/data/" + ctx.getPackageName() + "/databases/computers4.db", "content://" + ctx.getPackageName() + ".fileprovider/files/x"}) {
            open(ctx, new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, Uri.parse(bad)));
            assertNull(bad, ShadowDialog.getLatestDialog());
        }
    }
}

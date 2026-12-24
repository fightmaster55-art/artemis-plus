package de.max.sessiondeck.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.Game;
import com.limelight.PcView;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.preferences.StreamSettings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import de.max.sessiondeck.DeckMenu;

/** Screens of the Artemis+ look: behaviour, plus pictures in /tmp/deck-ui-render to look at. */
@Config(sdk = {33}, qualifiers = "w900dp-h1000dp-xhdpi", shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner.class)
public class HomeUiTest {
    static final String PC = "11111111-2222-3333-4444-555555555555";
    Context c;

    @Before
    public void setUp() {
        c = ApplicationProvider.getApplicationContext();
        com.limelight.preferences.GlPreferences gl = com.limelight.preferences.GlPreferences.readPreferences(c);
        gl.glRenderer = "test"; gl.savedFingerprint = android.os.Build.FINGERPRINT; gl.writePreferences();
    }

    static Bitmap picture(int w, int h, int from, int to) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, 0, w, h, from, to, Shader.TileMode.CLAMP));
        Canvas k = new Canvas(b);
        k.drawRect(0, 0, w, h, p);
        p.setShader(null); p.setColor(0xddffffff);
        k.drawRoundRect(w * .12f, h * .16f, w * .7f, h * .74f, 18, 18, p);
        p.setColor(0xff20242e);
        k.drawRect(0, h * .94f, w, h, p);
        return b;
    }

    static ComputerDetails pc(ComputerDetails.State s) {
        ComputerDetails d = new ComputerDetails();
        d.uuid = PC; d.name = "DESKTOP-TEST"; d.state = s; d.pairState = PairingManager.PairState.PAIRED;
        d.activeAddress = new ComputerDetails.AddressTuple("192.0.2.1", 47989);
        return d;
    }

    static void idle() {
        for (int i = 0; i < 12; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(60, TimeUnit.MILLISECONDS);
            try { Thread.sleep(25); } catch (InterruptedException e) { throw new AssertionError(e); }
        }
    }

    static void render(View v, String name) throws Exception {
        int w = v.getResources().getDisplayMetrics().widthPixels, h = v.getResources().getDisplayMetrics().heightPixels;
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        idle();
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.drawColor(0xff0b0c11);
        v.draw(k);
        File dir = new File("/tmp/deck-ui-render");
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    static List<String> texts(View v) {
        List<String> l = new ArrayList<>();
        if (v.getVisibility() != View.VISIBLE) return l;
        if (v instanceof TextView) l.add(((TextView) v).getText().toString());
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) l.addAll(texts(((ViewGroup) v).getChildAt(i)));
        return l;
    }

    static View byText(View v, String s) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof TextView && ((TextView) v).getText().toString().equals(s)) {
            while (!v.isClickable()) v = (View) v.getParent();
            return v;
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { View x = byText(((ViewGroup) v).getChildAt(i), s); if (x != null) return x; }
        return null;
    }

    HomeActivity home(ComputerDetails d) throws Exception {
        long now = System.currentTimeMillis();
        Recents.add(c, new Recents.Entry(PC, 3, "", "DayZ", false, now - 26 * 3_600_000L));
        Recents.add(c, new Recents.Entry(PC, 2, "", "Steam Big Picture", false, now - 5 * 3_600_000L));
        Recents.add(c, new Recents.Entry(PC, 1, "", "Desktop", true, now - 12 * 60_000L));
        StreamPreview.save(picture(1153, 1280, 0xff1b6fa8, 0xff3d1f6b), StreamPreview.file(c, PC, 1));
        StreamPreview.save(picture(1280, 720, 0xff2d3b4f, 0xff101722), StreamPreview.file(c, PC, 2));
        HomeActivity a = Robolectric.buildActivity(HomeActivity.class).setup().get();
        a.pcs.put(d.uuid, d);
        a.pc = d;
        a.recents = Recents.of(c, PC);
        a.running = d.runningGameId;
        String[] names = {"Desktop", "Steam Big Picture", "DayZ", "Cyberpunk 2077", "Hollow Knight: Silksong", "Virtual Display", "Forza Horizon"};
        for (int i = 0; i < names.length; i++) a.apps.add(new NvApp(names[i], "", i + 1, false));
        a.adapter.newLoader(d, "x");
        a.getClass().getDeclaredMethod("refreshHeader").setAccessible(true);
        java.lang.reflect.Method h = HomeActivity.class.getDeclaredMethod("refreshHeader"), p = HomeActivity.class.getDeclaredMethod("loadPictures");
        h.setAccessible(true); p.setAccessible(true);
        h.invoke(a); p.invoke(a);
        idle();
        return a;
    }

    @Test
    public void homeShowsLastStreamAndApps() throws Exception {
        ComputerDetails d = pc(ComputerDetails.State.ONLINE);
        d.runningGameId = 1;
        HomeActivity a = home(d);
        View root = a.findViewById(android.R.id.content);
        render(root, "start-innen");
        List<String> t = texts(root);
        assertTrue(t.toString(), t.containsAll(Arrays.asList("Läuft noch auf dem PC", "Fortsetzen", "vor 12 Min.", "Alle Apps", "DayZ", "Start", "PCs", "Einstellungen")));
        assertNotNull(a.adapter.pictures.get(1));
        assertNull(a.adapter.pictures.get(3));   // no picture taken yet
    }

    @Test
    @Config(qualifiers = "w384dp-h900dp-xhdpi")
    public void homeOnTheCoverScreen() throws Exception {
        render(home(pc(ComputerDetails.State.ONLINE)).findViewById(android.R.id.content), "start-aussen");
    }

    @Test
    public void offlinePcOffersWakeUp() throws Exception {
        View root = home(pc(ComputerDetails.State.OFFLINE)).findViewById(android.R.id.content);
        render(root, "start-offline");
        assertTrue(texts(root).contains("PC einschalten"));
    }

    @Test
    public void startingAnOfflinePcSwitchesItOnAndStreamsOnceItIsThere() throws Exception {
        HomeActivity a = home(pc(ComputerDetails.State.OFFLINE));
        View root = a.findViewById(android.R.id.content);
        render(root, "start-offline");
        byText(root, "Starten").performClick();
        android.app.Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertTrue(d.isShowing());
        for (int i = 0; i < 5; i++) idle();
        // neither a network card nor a plug is known in this test: says so instead of waiting for nothing
        assertTrue(texts(d.getWindow().getDecorView()).toString(), texts(d.getWindow().getDecorView()).toString().contains("Netzwerkkarte"));
        java.lang.reflect.Method update = HomeActivity.class.getDeclaredMethod("update", ComputerDetails.class);
        update.setAccessible(true);
        update.invoke(a, pc(ComputerDetails.State.ONLINE));
        assertFalse(d.isShowing());
    }

    @Test
    @Config(qualifiers = "w384dp-h900dp-xhdpi")
    public void powerDrawAndSleepButtonFitTheCoverScreen() throws Exception {
        HomeActivity a = home(pc(ComputerDetails.State.ONLINE));
        a.pc.name = "DESKTOP-WOHNZIMMER-OBEN";
        java.lang.reflect.Field draw = HomeActivity.class.getDeclaredField("draw");
        draw.setAccessible(true);
        draw.set(a, "1.143 W");
        java.lang.reflect.Method h = HomeActivity.class.getDeclaredMethod("refreshHeader");
        h.setAccessible(true);
        h.invoke(a);
        View root = a.findViewById(android.R.id.content);
        render(root, "start-watt");
        assertTrue(texts(root).contains("1.143 W"));
        java.util.ArrayList<View> found = new java.util.ArrayList<>();
        root.findViewsWithText(found, "PC schlafen legen", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1, found.size());
        int[] at = new int[2];
        found.get(0).getLocationInWindow(at);
        assertTrue(at[0] + found.get(0).getWidth() <= root.getWidth());
        found.get(0).performClick();
        assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
    }

    @Test
    public void recentsMoveToTheFrontAndSurviveStorage() {
        Recents.add(c, new Recents.Entry(PC, 1, "u", "A", true, 1));
        Recents.add(c, new Recents.Entry(PC, 2, "", "B", false, 2));
        Recents.add(c, new Recents.Entry(PC, 1, "u", "A", true, 3));
        List<Recents.Entry> l = Recents.load(c);
        assertEquals(2, l.size());
        assertEquals("A", l.get(0).app);
        assertEquals(3, l.get(0).at);
        assertTrue(l.get(0).hdr);
        assertEquals(0, Recents.parse("{broken").size());
        for (int i = 10; i < 40; i++) Recents.add(c, new Recents.Entry(PC, i, "", "x", false, i));
        assertEquals(Recents.MAX, Recents.load(c).size());
    }

    @Test
    public void previewFilesAreWrittenAndForgotten() {
        File f = StreamPreview.file(c, PC, 9);
        StreamPreview.save(picture(320, 180, Color.RED, Color.BLUE), f);
        assertEquals(320, StreamPreview.load(f).getWidth());
        assertFalse(StreamPreview.isBlack(StreamPreview.load(f)));
        assertTrue(StreamPreview.isBlack(Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)));
        Recents.add(c, new Recents.Entry(PC, 9, "", "A", false, 1));
        StreamPreview.forget(c, PC);
        assertFalse(f.exists());
        assertEquals(0, Recents.of(c, PC).size());
    }

    @Test
    public void settingsOpenByTopicAndGoBack() throws Exception {
        StreamSettings a = Robolectric.buildActivity(StreamSettings.class).setup().get();
        idle();
        View root = a.findViewById(android.R.id.content);
        render(root, "einstellungen");
        assertNotNull(byText(root, "Controller"));
        byText(root, "Touch und Tastatur").performClick();
        render(root, "einstellungen-touch");
        List<String> t = texts(root);
        assertTrue(t.toString(), t.contains("Tippen mit 3 Fingern öffnet"));
        assertFalse(t.toString(), t.contains("Controller"));
        a.getOnBackPressedDispatcher().onBackPressed();
        assertNotNull(byText(root, "Controller"));
        assertFalse(a.isFinishing());
    }

    @Test
    public void pcListInTheNewLook() throws Exception {
        PcView a = Robolectric.buildActivity(PcView.class).setup().get();
        idle();
        java.lang.reflect.Method m = PcView.class.getDeclaredMethod("updateComputer", ComputerDetails.class);
        m.setAccessible(true);
        m.invoke(a, pc(ComputerDetails.State.ONLINE));
        ComputerDetails off = pc(ComputerDetails.State.OFFLINE), fresh = pc(ComputerDetails.State.ONLINE);
        off.uuid = "b"; off.name = "Laptop"; fresh.uuid = "c"; fresh.name = "Wohnzimmer"; fresh.pairState = PairingManager.PairState.NOT_PAIRED;
        m.invoke(a, off); m.invoke(a, fresh);
        View root = a.findViewById(android.R.id.content);
        render(root, "pcs");
        assertTrue(texts(root).toString(), texts(root).containsAll(Arrays.asList("Online", "Offline", "Noch nicht gekoppelt")));
    }

    @Test
    public void launcherIconLeadsToTheHomeScreen() {
        PcView a = Robolectric.buildActivity(PcView.class, new Intent(Intent.ACTION_MAIN)).create().get();
        assertTrue(a.isFinishing());
        assertEquals(HomeActivity.class.getName(), Shadows.shadowOf(a).getNextStartedActivity().getComponent().getClassName());
    }

    Game game() throws Exception {
        Intent i = new Intent(c, Game.class).putExtra(Game.EXTRA_APP_NAME, "Desktop").putExtra(Game.EXTRA_PC_UUID, PC).putExtra(Game.EXTRA_APP_ID, 1);
        Game g = Robolectric.buildActivity(Game.class, i).get();   // not created: the menu only needs a window and the settings
        java.lang.reflect.Field f = Game.class.getDeclaredField("prefConfig");
        f.setAccessible(true);
        f.set(g, com.limelight.preferences.PreferenceConfiguration.readPreferences(c));
        g.setTheme(com.limelight.R.style.StreamTheme);
        android.widget.ImageView stream = new android.widget.ImageView(g);
        stream.setImageBitmap(picture(1153, 1280, 0xff1b6fa8, 0xff3d1f6b));
        stream.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        g.setContentView(stream);
        return g;
    }

    @Test
    public void streamMenuTabsAndClose() throws Exception {
        Game g = game();
        DeckMenu m = new DeckMenu(g);
        m.showMenu(null);
        View root = g.findViewById(android.R.id.content);
        render(root, "menue-schnell");
        assertTrue(texts(root).toString(), texts(root).containsAll(Arrays.asList("Desktop", "Deck-Pad", "Dateien", "Zurück zum Stream", "Trennen", "Beenden")));
        byText(root, "Bild und Ton").performClick();
        render(root, "menue-bild");
        byText(root, "Eingabe").performClick();
        render(root, "menue-eingabe");
        byText(root, "Tippen mit 3 Fingern").performClick();
        byText(root, "Android-Tastatur").performClick();
        assertEquals("android", KeyboardTap.target(c));
        byText(root, "PC").performClick();
        assertTrue(texts(root).contains("PC schlafen legen"));
        render(root, "menue-pc");
        byText(root, "Zurück zum Stream").performClick();
        assertFalse(m.isMenuOpen());
    }

    @Test
    @Config(qualifiers = "w384dp-h900dp-xhdpi")
    public void streamMenuOnTheCoverScreen() throws Exception {
        Game g = game();
        new DeckMenu(g).showMenu(null);
        render(g.findViewById(android.R.id.content), "menue-aussen");
    }

    @Test
    public void unknownThreeFingerValueFallsBack() {
        PreferenceManager.getDefaultSharedPreferences(c).edit().putString(KeyboardTap.PREF, "gone").apply();
        assertEquals("pad", KeyboardTap.target(c));
    }
}

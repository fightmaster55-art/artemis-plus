package de.max.sessiondeck;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.preference.PreferenceManager;

import com.limelight.BuildConfig;
import com.limelight.Game;
import com.limelight.GameMenu;
import com.limelight.R;
import com.limelight.binding.input.GameInputDevice;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;

import java.util.ArrayList;
import java.util.List;

import de.max.sessiondeck.files.FilesActivity;
import de.max.sessiondeck.power.PcSleep;
import de.max.sessiondeck.power.PowerConfig;
import de.max.sessiondeck.ui.DeckUi;
import de.max.sessiondeck.ui.KeyboardTap;

/**
 * The stream's Back menu, in place of Artemis' list dialog (GameMenu): a panel over the stream inside the Game window.
 * On the right on wide screens, from the bottom on narrow ones. Back again or a tap beside it closes it.
 * "Schnell" shows the entries configured per PC (DeckMenuConfig), the other tabs everything by topic.
 */
public final class DeckMenu implements Game.GameMenuCallbacks {
    static final String[] TABS = {"Schnell", "Bild und Ton", "Eingabe", "PC"};

    static final class Item {
        final int icon; final String label; final Runnable run;
        String state;         // second line
        Boolean on;           // null = action, else a switch
        boolean page;         // opens a sub page: chevron
        Item(int icon, String label, Runnable run) { this.icon = icon; this.label = label; this.run = run; }
        Item toggle(boolean v) { on = v; state = v ? "An" : "Aus"; return this; }
        Item state(String s) { state = s; return this; }
        Item page() { page = true; return this; }
    }

    final Game game;
    final GameMenu artemis;   // "Mehr": the original menu with everything else
    final DeckUi ui;
    FrameLayout overlay;
    LinearLayout panel;
    GameInputDevice device;
    int tab;
    long quitAsk, sleepAsk;   // second tap on "Beenden" or "PC schlafen legen" within 4 s confirms
    private boolean onTab;    // a tab is showing, not a sub page
    private String watts;     // power draw of the PC, null = not set up or unknown

    public DeckMenu(Game game) {
        this.game = game;
        this.artemis = new GameMenu(game);
        this.ui = new DeckUi(game);
    }

    @Override
    public void showMenu(GameInputDevice device) {
        if (isMenuOpen()) { hideMenu(); return; }   // Back again closes
        this.device = device;
        tab = 0;
        quitAsk = sleepAsk = 0;
        readWatts();
        open();
        showTab();
    }

    @Override
    public void hideMenu() {
        if (overlay != null) ((ViewGroup) overlay.getParent()).removeView(overlay);
        overlay = null;
        panel = null;
        artemis.hideMenu();
    }

    @Override
    public boolean isMenuOpen() { return overlay != null || artemis.isMenuOpen(); }

    // close first, then act: actions like PiP or the keyboard need the stream view in front again
    Runnable closing(Runnable r) { return () -> { hideMenu(); r.run(); }; }

    /** Switch that keeps the menu open and shows its new state. */
    Runnable staying(Runnable r) { return () -> { r.run(); if (panel != null) showTab(); }; }

    // ---- entries ---------------------------------------------------------------------------------------------

    /** One configurable entry (ids: DeckMenuConfig.IDS); null if it does not apply here. */
    Item item(String id, DeckMenuConfig cfg) {
        switch (id) {
            // Artemis+ has no Deck to switch to
            case "deck":     return BuildConfig.DECK_SHELL ? new Item(R.drawable.deck_ic_house, "Deck", closing(this::toDeck)) : null;
            case "split":    return BuildConfig.DECK_SHELL ? new Item(R.drawable.deck_ic_split, "Geteilt", closing(this::splitWithDeck)) : null;
            case "pip":      return new Item(R.drawable.deck_ic_pip, "Bild im Bild", closing(game::deckEnterPip));
            case "keyboard": return new Item(R.drawable.deck_ic_keyboard, "Tastatur", closing(game::toggleKeyboard));
            case "pad":      return new Item(R.drawable.deck_ic_pad, "Deck-Pad", closing(game::deckTogglePad)).toggle(game.deckPad != null && game.deckPad.padShown());
            case "legion":   return game.deckPad == null ? null : new Item(R.drawable.deck_ic_gamepad, "Legion Go 2", closing(game.deckPad::toggleLegion)).toggle(game.deckPad.legionShown());
            // the stream stays in PiP meanwhile, like for the settings
            case "files":    return new Item(R.drawable.deck_ic_files, "Dateien", closing(() -> { game.deckEnterPip(); FilesActivity.open(game, game.getIntent()); }));
            case "combos":   return new Item(R.drawable.deck_ic_combos, "Kürzel", () -> showPage("Tastenkombis", comboItems(cfg))).page();
            case "mouse":    return game.allowChangeMouseMode ? new Item(R.drawable.deck_ic_mouse, "Maus", () -> showPage("Maus-Modus", mouseItems())).page() : null;
            case "stats":    return new Item(R.drawable.deck_ic_stats, "Statistik", staying(game::toggleHUD)).toggle(game.deckHudOn());
            case "auto":     return game.deckAuto == null || game.deckAuto.label() == null ? null : autoItem();
            // settings apply from the next start; the stream stays in PiP meanwhile
            case "settings": return new Item(R.drawable.deck_ic_settings, "Einstellungen", closing(() -> { if (BuildConfig.DECK_SHELL) toDeck(); else game.deckEnterPip(); openSettings(); }));
            case "more":     return new Item(R.drawable.deck_ic_more, "Artemis-Menü", closing(() -> artemis.showMenu(device)));
            default:         return null;   // disconnect, quit: buttons at the bottom
        }
    }

    /** Automatic bitrate: a switch where the PC can change it live, else only the information. */
    private Item autoItem() {
        Item i = new Item(R.drawable.deck_ic_gauge, "Automatik", staying(game.deckAuto::toggle));
        if (game.deckAuto.canToggle()) i.toggle(game.deckAuto.isOn());
        return i.state(game.deckAuto.label());
    }

    /** per PC, else the Deck-wide default; edited in the Deck's Streamen sheet */
    DeckMenuConfig config() { return DeckMenuConfig.load(game, game.getIntent().getStringExtra(Game.EXTRA_PC_UUID)); }

    List<Item> tabItems(int t) {
        DeckMenuConfig cfg = config();
        List<Item> l = new ArrayList<>();
        switch (t) {
            case 0:
                for (String id : cfg.visible) l.add(item(id, cfg));
                break;
            case 1:
                l.add(item("auto", cfg));
                l.add(item("stats", cfg));
                l.add(new Item(R.drawable.deck_ic_zoom, "Zoom", closing(game::toggleZoomMode)).toggle(game.isZoomModeEnabled()));
                l.add(item("pip", cfg));
                l.add(new Item(R.drawable.deck_ic_rotate, "Bild drehen", closing(game::rotateScreen)));
                l.add(new Item(R.drawable.deck_ic_bulb, "Menü-Knopf im Bild", closing(game::toggleFloatingButtonVisibility)));
                break;
            case 2:
                l.add(item("keyboard", cfg));
                l.add(item("pad", cfg));
                l.add(new Item(R.drawable.deck_ic_touch, "Tippen mit 3 Fingern", () -> showPage("Tippen mit 3 Fingern öffnet", tapItems())).state(KeyboardTap.targetName(game)).page());
                l.add(item("mouse", cfg));
                l.add(new Item(R.drawable.deck_ic_keyboard, "Artemis-Tastatur", closing(game::toggleFullKeyboard)));
                l.add(new Item(R.drawable.deck_ic_gamepad, "Controller im Bild", closing(game::toggleVirtualController)));
                l.add(item("legion", cfg));
                break;
            default:
                l.add(new Item(R.drawable.deck_ic_clip_send, "Text senden", closing(() -> game.sendClipboard(true))));
                l.add(new Item(R.drawable.deck_ic_clip_get, "Text holen", closing(() -> game.getClipboard(0))));
                l.add(item("files", cfg));
                l.add(item("combos", cfg));
                l.add(new Item(R.drawable.deck_ic_gauge, "Task-Manager", closing(() -> game.sendKeys(new short[]{162, 160, 27}))));   // Ctrl, Shift, Esc
                if (game.getServerCmds() != null && !game.getServerCmds().isEmpty()) l.add(new Item(R.drawable.deck_ic_terminal, "PC-Befehle", () -> showPage("PC-Befehle", commandItems())).page());
                if (game.getIntent().getStringExtra(Game.EXTRA_PC_UUID) != null) l.add(new Item(R.drawable.deck_ic_moon, "PC schlafen legen", this::sleep));
                l.add(item("more", cfg));
        }
        l.removeAll(java.util.Collections.singleton((Item) null));
        return l;
    }

    List<Item> comboItems(DeckMenuConfig cfg) {
        List<Item> l = new ArrayList<>();
        for (DeckMenuConfig.Combo c : cfg.combos) { final short[] s = c.codes(); l.add(new Item(0, c.label, closing(() -> game.sendKeys(s)))); }
        return l;
    }

    List<Item> mouseItems() {
        List<Item> l = new ArrayList<>();
        String[] names = game.getResources().getStringArray(R.array.mouse_mode_names);
        for (int i = 0; i < names.length; i++) { final int m = i; l.add(new Item(0, names[i], closing(() -> game.deckApplyMouseMode(m)))); }
        return l;
    }

    List<Item> tapItems() {
        List<Item> l = new ArrayList<>();
        for (int i = 0; i < KeyboardTap.VALUES.length; i++) {
            final String v = KeyboardTap.VALUES[i];
            l.add(new Item(0, KeyboardTap.NAMES[i], staying(() -> PreferenceManager.getDefaultSharedPreferences(game).edit().putString(KeyboardTap.PREF, v).apply()))
                    .state(v.equals(KeyboardTap.target(game)) ? "Ausgewählt" : null));
        }
        return l;
    }

    List<Item> commandItems() {
        List<Item> l = new ArrayList<>();
        List<String> names = game.getServerCmds();
        for (int i = 0; i < names.size(); i++) { final int n = i; l.add(new Item(0, names.get(i), closing(() -> game.sendExecServerCmd(n)))); }
        return l;
    }

    // "Deck": the stream keeps running in PiP (Artemis ends it when the window disappears), the Deck comes to the front
    void toDeck() {
        game.deckEnterPip();
        game.startActivity(new Intent(game, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    // from the full-screen stream: the Deck opens next to it, the stream keeps running
    void splitWithDeck() {
        game.startActivity(new Intent(game, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT));
    }

    void openSettings() {
        game.startActivity(new Intent(game, com.limelight.preferences.StreamSettings.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    // ---- panel -----------------------------------------------------------------------------------------------

    private void open() {
        overlay = new FrameLayout(game);
        overlay.setBackgroundColor(0x73000000);
        overlay.setClickable(true);
        overlay.setOnClickListener(v -> hideMenu());
        panel = new LinearLayout(game);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);   // taps between the tiles do not close
        GradientDrawable bg = ui.shape(DeckUi.alpha(ui.crust, .95f), 30);
        bg.setStroke(ui.dp(1), DeckUi.alpha(ui.text, .10f));
        panel.setBackground(bg);
        panel.setElevation(ui.dp(16));
        View host = game.findViewById(android.R.id.content);
        int w = host.getWidth() > 0 ? host.getWidth() : game.getResources().getDisplayMetrics().widthPixels;
        int h = host.getHeight() > 0 ? host.getHeight() : game.getResources().getDisplayMetrics().heightPixels;
        boolean side = w >= ui.dp(560);
        int width = side ? ui.dp(420) : w - ui.dp(16);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, side ? Math.min(h - ui.dp(24), ui.dp(760)) : Math.min(h - ui.dp(24), ui.dp(620)),
                side ? Gravity.END | Gravity.CENTER_VERTICAL : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(ui.dp(8), ui.dp(8), side ? ui.dp(12) : ui.dp(8), ui.dp(8));
        overlay.addView(panel, lp);
        game.addContentView(overlay, new ViewGroup.LayoutParams(DeckUi.MATCH, DeckUi.MATCH));
        if (side) panel.setTranslationX(ui.dp(48)); else panel.setTranslationY(ui.dp(48));
        panel.setAlpha(0f);
        panel.animate().translationX(0).translationY(0).alpha(1f).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
    }

    void showTab() {
        onTab = true;
        panel.removeAllViews();
        panel.addView(head());
        panel.addView(tabs());
        fill(tabItems(tab), tab == 1);
        panel.addView(foot());
    }

    void showPage(String title, List<Item> items) {
        onTab = false;
        panel.removeAllViews();
        LinearLayout h = new LinearLayout(game);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(12));
        ImageView back = ui.round(R.drawable.deck_ic_left, "Zurück", ui.s0, ui.text);
        back.setOnClickListener(v -> showTab());
        h.addView(back);
        TextView t = ui.label(title, 19, ui.text, R.font.figtree_bold);
        t.setPadding(ui.dp(14), 0, 0, 0);
        h.addView(t, DeckUi.lp(0, DeckUi.WRAP, 1));
        panel.addView(h);
        fill(items, false);
        panel.addView(foot());
        back.requestFocus();
    }

    private View head() {
        LinearLayout h = new LinearLayout(game);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(ui.dp(20), ui.dp(18), ui.dp(16), ui.dp(12));
        ImageView art = new ImageView(game);
        art.setBackgroundColor(ui.s0);
        ui.clip(art, 12);
        Bitmap b = boxArt();
        if (b != null) { art.setImageBitmap(b); art.setScaleType(ImageView.ScaleType.CENTER_CROP); }
        else { art.setImageResource(R.drawable.deck_ic_monitor); art.setImageTintList(ColorStateList.valueOf(ui.sub)); art.setScaleType(ImageView.ScaleType.CENTER); }
        h.addView(art, DeckUi.lp(ui.dp(42), ui.dp(56), 0));
        LinearLayout t = new LinearLayout(game);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(ui.dp(16), 0, ui.dp(10), 0);
        String name = game.getIntent().getStringExtra(Game.EXTRA_APP_NAME);
        t.addView(ui.label(name == null || name.equals("app") ? "Stream" : name, 20, ui.text, R.font.figtree_bold));
        TextView info = ui.label(game.deckStreamInfo(), 14, ui.sub, R.font.figtree_medium);
        info.setPadding(0, ui.dp(6), 0, 0);
        t.addView(info);
        if (watts != null) {
            TextView w = ui.label("PC verbraucht " + watts, 14, ui.sub, R.font.figtree_medium);
            w.setPadding(0, ui.dp(4), 0, 0);
            t.addView(w);
        }
        if (!BuildConfig.DECK_SHELL) {   // which build is running, for testing
            TextView v = ui.label("Artemis+ " + BuildConfig.VERSION_NAME, 12, ui.sub, R.font.figtree_medium);
            v.setPadding(0, ui.dp(4), 0, 0);
            t.addView(v);
        }
        h.addView(t, DeckUi.lp(0, DeckUi.WRAP, 1));
        ImageView close = ui.round(R.drawable.deck_ic_close, "Menü schließen", ui.s0, ui.text);
        close.setOnClickListener(v -> hideMenu());
        h.addView(close);
        return h;
    }

    private Bitmap boxArt() {
        String pc = game.getIntent().getStringExtra(Game.EXTRA_PC_UUID);
        if (pc == null) return null;
        java.io.File f = new DiskAssetLoader(game).getFile(pc, game.getIntent().getIntExtra(Game.EXTRA_APP_ID, 0));
        return f.isFile() ? BitmapFactory.decodeFile(f.getPath()) : null;
    }

    private View tabs() {
        HorizontalScrollView s = new HorizontalScrollView(game);
        s.setHorizontalScrollBarEnabled(false);
        s.setFillViewport(true);
        LinearLayout row = new LinearLayout(game);
        row.setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(12));
        for (int i = 0; i < TABS.length; i++) {
            final int n = i;
            boolean on = i == tab;
            TextView t = ui.label(TABS[i], 14, on ? ui.accent : ui.sub, R.font.figtree_semibold);
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.dp(13), 0, ui.dp(13), 0);
            t.setBackground(ui.button(on ? DeckUi.alpha(ui.accent, .14f) : 0, 21));
            t.setClickable(true);
            t.setFocusable(true);
            t.setSelected(on);
            t.setOnClickListener(v -> { tab = n; showTab(); });
            row.addView(t, DeckUi.lp(DeckUi.WRAP, ui.dp(42), 1));
        }
        s.addView(row);
        return s;
    }

    private void fill(List<Item> items, boolean volume) {
        ScrollView s = new ScrollView(game);
        s.setVerticalScrollBarEnabled(false);
        s.setVerticalFadingEdgeEnabled(true);
        s.setFadingEdgeLength(ui.dp(24));
        LinearLayout col = new LinearLayout(game);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(8));
        if (volume) col.addView(volume());
        View first = null;
        for (int i = 0; i < items.size(); i += 2) {
            LinearLayout row = new LinearLayout(game);
            View a = tile(items.get(i));
            if (first == null) first = a;
            row.addView(a, cell());
            if (i + 1 < items.size()) row.addView(tile(items.get(i + 1)), cell()); else row.addView(new View(game), cell());
            col.addView(row);
        }
        s.addView(col);
        panel.addView(s, DeckUi.lp(DeckUi.MATCH, 0, 1));
        if (first != null) first.requestFocus();   // gamepad / D-pad can navigate right away
    }

    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams lp = DeckUi.lp(0, ui.dp(72), 1);
        lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        return lp;
    }

    private View tile(Item it) {
        boolean on = Boolean.TRUE.equals(it.on);
        LinearLayout t = new LinearLayout(game);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.dp(14), 0, ui.dp(10), 0);
        t.setBackground(ui.button(on ? DeckUi.alpha(ui.accent, .18f) : ui.base, 20));
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(v -> it.run.run());
        if (it.icon != 0) t.addView(ui.icon(it.icon, on ? ui.accent : ui.text, 22));
        LinearLayout x = new LinearLayout(game);
        x.setOrientation(LinearLayout.VERTICAL);
        x.setPadding(it.icon != 0 ? ui.dp(13) : 0, 0, ui.dp(4), 0);
        TextView l = ui.label(it.label, 15, ui.text, R.font.figtree_semibold);
        l.setMaxLines(it.state == null ? 2 : it.on == null ? 2 : 1);
        x.addView(l);
        if (it.state != null) {
            TextView s = ui.label(it.state, 13, on || "Ausgewählt".equals(it.state) ? ui.accent : ui.sub, R.font.figtree_medium);
            s.setPadding(0, ui.dp(4), 0, 0);
            x.addView(s);
        }
        t.addView(x, DeckUi.lp(0, DeckUi.WRAP, 1));
        if (it.page) t.addView(ui.icon(R.drawable.deck_ic_right, ui.sub, 18));
        t.setContentDescription(it.label + (it.state != null ? ", " + it.state : ""));
        return t;
    }

    /** Volume of the device; the stream plays as media. */
    private View volume() {
        AudioManager am = (AudioManager) game.getSystemService(Context.AUDIO_SERVICE);
        LinearLayout r = new LinearLayout(game);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.dp(14), 0, ui.dp(6), 0);
        r.setBackground(ui.shape(ui.base, 20));
        r.addView(ui.icon(R.drawable.deck_ic_volume, ui.text, 22));
        SeekBar b = new SeekBar(game);
        b.setMax(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        b.setProgress(am.getStreamVolume(AudioManager.STREAM_MUSIC));
        b.setProgressTintList(ColorStateList.valueOf(ui.accent));
        b.setProgressBackgroundTintList(ColorStateList.valueOf(ui.sub));
        b.setThumbTintList(ColorStateList.valueOf(ui.accent));
        b.setContentDescription("Lautstärke");
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        r.addView(b, DeckUi.lp(0, DeckUi.WRAP, 1));
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.MATCH, ui.dp(64), 0);
        lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        r.setLayoutParams(lp);
        return r;
    }

    private View foot() {
        LinearLayout f = new LinearLayout(game);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16));
        View go = ui.pill(R.drawable.deck_ic_play, "Zurück zum Stream", ui.action, 0xffffffff);
        go.setOnClickListener(v -> hideMenu());
        f.addView(go, DeckUi.lp(DeckUi.MATCH, ui.dp(52), 0));
        List<String> visible = config().visible;
        LinearLayout row = new LinearLayout(game);
        if (visible.contains("disconnect")) {
            View b = ui.pill(R.drawable.deck_ic_exit, "Trennen", ui.s0, ui.text);
            b.setOnClickListener(v -> closing(game::disconnect).run());
            row.addView(b, DeckUi.lp(0, ui.dp(50), 1));
        }
        if (visible.contains("quit")) {
            View b = ui.pill(R.drawable.deck_ic_power, "Beenden", DeckUi.alpha(ui.danger, .16f), ui.danger);
            b.setOnClickListener(v -> quit());
            LinearLayout.LayoutParams lp = DeckUi.lp(0, ui.dp(50), 1);
            if (row.getChildCount() > 0) lp.setMarginStart(ui.dp(10));
            row.addView(b, lp);
        }
        if (row.getChildCount() > 0) {
            LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.MATCH, DeckUi.WRAP, 0);
            lp.topMargin = ui.dp(10);
            f.addView(row, lp);
        }
        return f;
    }

    private void quit() {
        long now = System.currentTimeMillis();
        if (now - quitAsk > 4000) { quitAsk = now; Toast.makeText(game, "Nochmal tippen: App auf dem PC beenden", Toast.LENGTH_SHORT).show(); return; }
        hideMenu();
        game.deckQuit();
    }

    /** Ends the stream and its app first, but only once the PC said that it would go to sleep. */
    private void sleep() {
        long now = System.currentTimeMillis();
        if (now - sleepAsk > 4000) { sleepAsk = now; Toast.makeText(game, "Nochmal tippen: Stream beenden und PC schlafen legen", Toast.LENGTH_SHORT).show(); return; }
        hideMenu();
        String host = game.getIntent().getStringExtra(Game.EXTRA_HOST);
        PcSleep.start(game, game.getIntent().getStringExtra(Game.EXTRA_PC_UUID),
                host == null ? null : new ComputerDetails.AddressTuple(host, game.getIntent().getIntExtra(Game.EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT)),
                http -> game.runOnUiThread(game::deckQuit));
    }

    /** Read once each time the menu opens. */
    private void readWatts() {
        String pc = game.getIntent().getStringExtra(Game.EXTRA_PC_UUID);
        if (pc == null) return;
        new Thread(() -> {
            String w = PowerConfig.watts(game, pc);
            game.runOnUiThread(() -> {
                boolean changed = w == null ? watts != null : !w.equals(watts);
                watts = w;
                if (changed && panel != null && onTab) showTab();
            });
        }, "deck-watts").start();
    }
}

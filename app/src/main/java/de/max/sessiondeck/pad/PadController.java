package de.max.sessiondeck.pad;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.Game;

import java.io.File;

/**
 * Deck-Pad: own control panel at the bottom of the stream. Owns the profiles, the panel with its
 * toolbar, the rear display paddles and the remapping of external controller buttons.
 */
public final class PadController implements PadView.Host, PaddleView.Sink {
    private final Game game;
    private final FrameLayout root;
    private final View stream;
    private final PadStore store;
    private final PadModel.Data data;
    private final PadInput input;
    private final PadView view;
    private final LinearLayout box, bar;
    private final PadEditor editor;
    private final RearPaddles rear;
    private boolean shown, editing, paddleToast;
    private int savedGravity = -1;

    public PadController(Game game, FrameLayout root, View stream) {
        this.game = game;
        this.root = root;
        this.stream = stream;
        this.store = new PadStore(new File(game.getFilesDir(), "deck-pad.json"));
        this.data = store.load();
        this.view = new PadView(game, this);
        this.input = new PadInput(new GamePadOutput(game, view, this));
        this.editor = new PadEditor(this, game);
        this.rear = new RearPaddles(game, this);

        box = new LinearLayout(game);
        box.setOrientation(LinearLayout.VERTICAL);
        bar = new LinearLayout(game);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(4), dp(8), dp(4));
        bar.setBackgroundColor(0xd911111b);
        bar.setClickable(true);   // taps between the buttons must not reach the stream below
        box.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        box.addView(view, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        // the panel may take at most 80 % of the screen height
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int max = maxHeight(b - t);
            int fixed = fixedHeight(b - t);
            if (max != view.maxHeight || fixed != view.fixedHeight) { view.maxHeight = max; view.fixedHeight = fixed; view.requestLayout(); }
            // turned or unfolded: the picture may have to move
            if (shown && box.getVisibility() == View.VISIBLE && (r - l != or - ol || b - t != ob - ot)) root.post(() -> { if (shown) topAlign(true); });
        });
    }

    private int maxHeight(int rootH) {
        return profile().overlay ? Math.max(dp(80), rootH - (editing ? dp(44) : 0)) : Math.max(dp(80), (int) (rootH * 0.8f) - dp(44));
    }

    /** Panel height from the profile (percent of the screen, toolbar included), 0 = from the grid. */
    private int fixedHeight(int rootH) {
        int pct = profile().height;
        if (profile().overlay) return pct <= 0 || rootH <= 0 ? maxHeight(rootH) : Math.min(maxHeight(rootH), Math.max(dp(60), rootH * pct / 100));
        return pct <= 0 || rootH <= 0 ? 0 : Math.max(dp(60), rootH * pct / 100 - dp(44));
    }

    /** Panel: toolbar above the fields. Overlay: fields on the whole screen, the toolbar small at the top middle, between them. */
    private void applyMode() {
        boolean over = profile().overlay, small = over && !editing;
        LinearLayout.LayoutParams b = (LinearLayout.LayoutParams) bar.getLayoutParams();
        b.width = small ? LinearLayout.LayoutParams.WRAP_CONTENT : LinearLayout.LayoutParams.MATCH_PARENT;
        b.gravity = Gravity.CENTER_HORIZONTAL;
        bar.setLayoutParams(b);
        bar.setBackgroundColor(small ? 0 : 0xd911111b);
        bar.setAlpha(small ? 0.6f : 1f);
        LinearLayout.LayoutParams v = (LinearLayout.LayoutParams) view.getLayoutParams();
        v.topMargin = small ? -dp(44) : 0;
        view.setLayoutParams(v);
        view.setAlpha(over ? profile().alpha / 100f : 1f);
        if (root.getHeight() > 0) view.maxHeight = maxHeight(root.getHeight());
        applyHeight();
    }

    void applyHeight() {
        view.fixedHeight = fixedHeight(root.getHeight());
        view.requestLayout();
    }

    int dp(float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, game.getResources().getDisplayMetrics())); }

    PadModel.Data data() { return data; }

    PadModel.Profile profile() { return data.current(); }

    @Override public PadInput input() { return input; }

    @Override public void haptic() { if (!profile().silent) input.out().haptic(); }

    public boolean isShown() { return shown; }

    /** Shows the pad again if it was on when the last stream ended. */
    public void restore() { if (data.visible) show(); }

    /** Deck-Pad from the menu or by three fingers: on with an ordinary profile, also straight from Legion Go 2; again: off. */
    public void toggle() { if (padShown()) hide(); else showPad(); }

    public boolean padShown() { return shown && profile().device == null; }

    private void showPad() {
        PadModel.Profile p = data.ordinary();
        if (p == null) {   // all deleted: bring the keyboard back
            p = PadDefaults.desktop(true);
            p.name = data.uniqueName(p.name);
            data.profiles.add(p);
        }
        if (!shown) { data.switchTo(p.name); show(); return; }
        if (editing) setEditing(false);
        switchProfile(p.name);
    }

    public void show() {
        if (box.getParent() == null) {
            root.addView(box, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        }
        box.setVisibility(View.VISIBLE);
        box.bringToFront();
        shown = true;
        topAlign(true);
        applyMode();
        view.setProfile(profile());
        buildBar();
        startRear();
        data.visible = true;
        save();
    }

    public void hide() {
        view.releaseAll();
        editing = false;
        view.setEditing(false);
        applyMode();
        box.setVisibility(View.GONE);
        shown = false;
        topAlign(false);
        rear.stop();
        data.visible = false;
        save();
    }

    /** Legion Go 2 from the menu: on with the variant that fits the screen now; again: off. */
    public void toggleLegion() {
        if (legionShown()) { hide(); return; }
        String device = LegionGo2.forScreen(root.getWidth(), root.getHeight());
        PadModel.Profile p = data.forDevice(device);
        if (p == null) {   // deleted: bring the original back
            p = LegionGo2.original(device);
            p.name = data.uniqueName(p.name);
            data.profiles.add(p);
        }
        if (shown) switchProfile(p.name);
        else { data.switchTo(p.name); show(); }
    }

    public boolean legionShown() { return shown && profile().device != null; }

    /** Picture to the top while the pad is up, so a 16:9 stream leaves the space below for the pad. */
    private void topAlign(boolean on) {
        if (!(stream.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) stream.getLayoutParams();
        if (on && profile().overlay && LegionGo2.isWide(root.getWidth(), root.getHeight())) on = false;   // no free space below on a wide screen
        if (on) { if (savedGravity == -1) savedGravity = lp.gravity; lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; }
        else if (savedGravity != -1) { lp.gravity = savedGravity; savedGravity = -1; }
        stream.setLayoutParams(lp);
    }

    void switchProfile(String which) {
        view.releaseAll();
        data.switchTo(which);
        if (shown) topAlign(true);
        applyMode();
        view.setProfile(profile());
        buildBar();
        if (shown) startRear();
        save();
        if (!editing) Toast.makeText(game, profile().name, Toast.LENGTH_SHORT).show();
    }

    void changed() { applyMode(); view.invalidate(); buildBar(); save(); }

    void relayout() { view.setProfile(profile()); changed(); }

    void select(PadModel.Element e) { view.selected = e; view.invalidate(); }

    String rearStatus() { return rear.status(); }

    void restartRear() { rear.stop(); if (shown) startRear(); }

    /** Starts the cover display and tells once per start why it did not come up. */
    private void startRear() {
        if (data.rearOff) { rear.stop(); return; }
        rear.start(profile().paddles);
        if (profile().paddles.isEmpty()) return;
        final PadModel.Profile p = profile();
        box.postDelayed(() -> {
            if (!shown || profile() != p) return;
            buildBar();
            if (!rear.active()) Toast.makeText(game, "Außenbildschirm: " + rear.status(), Toast.LENGTH_LONG).show();
        }, 2500);
    }

    private void save() {
        try { store.save(data); } catch (Exception e) { Log.w("DeckPad", "save", e); }
    }

    @Override public void editTap(PadModel.Element e, boolean again) { if (e != null && again) editor.elementMenu(e); }

    @Override public void editChanged() { save(); }

    @Override
    public void paddle(int zone, boolean down) {
        if (!paddleToast && down) { paddleToast = true; Toast.makeText(game, "Außenbildschirm: Berührung kommt an", Toast.LENGTH_SHORT).show(); }
        java.util.List<String> p = profile().paddles;
        if (zone < p.size()) input.press(PadAction.parse(p.get(zone)), down);
    }

    /** Remapped buttons of a real controller (later the Fold-Grip); true when consumed. */
    public boolean externalKey(KeyEvent ev) {
        if (ev.getDevice() == null || ev.getDevice().isVirtual()) return false;
        String a = profile().remap.get(String.valueOf(ev.getKeyCode()));
        if (a == null) return false;
        if (ev.getRepeatCount() == 0) input.press(PadAction.parse(a), ev.getAction() == KeyEvent.ACTION_DOWN);
        return true;
    }

    /** PiP: no panel in the small window, everything back afterwards. */
    public void onPip(boolean pip) {
        if (!shown) return;
        if (pip) { view.releaseAll(); box.setVisibility(View.GONE); topAlign(false); rear.stop(); }
        else if (box.getVisibility() != View.VISIBLE) { box.setVisibility(View.VISIBLE); topAlign(true); startRear(); }
    }

    /** Stream window going away: let go of everything, close the cover display. */
    public void release() { view.releaseAll(); rear.release(); }

    void setEditing(boolean on) {
        editing = on;
        view.setEditing(on);
        applyMode();
        buildBar();
        save();
    }

    private void buildBar() {
        bar.removeAllViews();
        if (editing) {
            pill("+ Feld", editor::addElement);
            pill("Feld …", () -> editor.elementMenu(view.selected()));
            pill("Höhe", editor::height);
            pill("Profil …", editor::profileMenu);
            hint("Tippen wählt, nochmal tippen = Optionen, blaue Ecke = Größe");
            pill("Fertig", () -> setEditing(false));
        } else if (profile().overlay) {
            pill("\u2630", this::overlayMenu);   // one small button, so the picture stays free
        } else {
            pill(profile().name + "  ▾", this::profilePicker);
            hint("");
            if (!profile().paddles.isEmpty()) pill(data.rearOff ? "Hinten aus" : rear.active() ? "Hinten ✓" : "Hinten ✕", this::rearMenu);
            pill("Bearbeiten", () -> setEditing(true));
            pill("Ausblenden", this::hide);
        }
    }

    private void overlayMenu() {
        boolean legion = profile().device != null;
        String[] all = {"Zurück zum Deck-Pad", "Bearbeiten (verschieben, Größe, Belegung)", "Durchsichtigkeit \u2026", "Höhe \u2026", "Alle Einstellungen \u2026", "Profil wechseln \u2026", "Außenbildschirm \u2026", "Ausblenden"};
        int skip = legion ? 0 : 1;
        String[] items = java.util.Arrays.copyOfRange(all, skip, all.length);
        PadPicker.list(game, profile().name, items, i -> {
            switch (i + skip - 1) {
                case -1: showPad(); break;
                case 0: setEditing(true); break;
                case 1: editor.alpha(); break;
                case 2: editor.height(); break;
                case 3: editor.profileMenu(); break;
                case 4: profilePicker(); break;
                case 5: rearMenu(); break;
                default: hide();
            }
        });
    }

    /** Cover display: switch off/on, or change its buttons. */
    private void rearMenu() {
        String[] items = {data.rearOff ? "Außenbildschirm einschalten" : "Außenbildschirm ausschalten", "Tasten hinten belegen …"};
        PadPicker.list(game, "Außenbildschirm" + (data.rearOff ? "" : ": " + rear.status()), items, i -> {
            if (i == 1) { new PadRemapDialogs(this, game, java.util.Arrays.asList(names())).paddles(); return; }
            data.rearOff = !data.rearOff;
            save();
            if (data.rearOff) rear.stop(); else startRear();
            buildBar();
            box.postDelayed(this::buildBar, 1500);
        });
    }

    /** Profile list with "new profile" at the end, so a new one is always one tap away. */
    private void profilePicker() {
        String[] n = names();
        String[] items = java.util.Arrays.copyOf(n, n.length + 1);
        items[n.length] = "＋ Neues Profil …";
        PadPicker.list(game, "Profil", items, i -> {
            if (i < n.length) switchProfile(data.profiles.get(i).name);
            else editor.newProfile(() -> setEditing(true));
        });
    }

    private String[] names() {
        String[] n = new String[data.profiles.size()];
        for (int i = 0; i < n.length; i++) n[i] = data.profiles.get(i).name;
        return n;
    }

    private void hint(String s) {
        TextView t = new TextView(game);
        t.setText(s);
        t.setTextColor(PadView.SUB);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        bar.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
    }

    private void pill(String label, Runnable r) {
        TextView t = new TextView(game);
        t.setText(label);
        t.setTextColor(PadView.TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PadView.S0);
        bg.setCornerRadius(dp(18));
        t.setBackground(bg);
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        bar.addView(t, lp);
    }
}

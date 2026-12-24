package de.max.sessiondeck;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.Game;
import com.limelight.GameMenu;
import com.limelight.R;
import com.limelight.binding.input.GameInputDevice;

import java.util.ArrayList;
import java.util.List;

/**
 * The stream's Back menu in Deck style, in place of Artemis' list dialog (GameMenu).
 * A panel over the stream inside the Game window; Back again or a tap beside it closes it.
 * Everything we do not show ourselves stays reachable under "Mehr" (the original GameMenu).
 */
public final class DeckMenu implements Game.GameMenuCallbacks {
    // Deck palette (Catppuccin Mocha, same as the web Deck)
    static final int BASE = 0xff1e1e2e, S0 = 0xff313244, S1 = 0xff45475a,
            TEXT = 0xffcdd6f4, SUB = 0xffa6adc8, MAUVE = 0xffcba6f7, RED = 0xfff38ba8;

    static final class Item {
        final String label; final boolean danger; final Runnable run;
        String icon;          // one symbol above the label, main page only
        boolean footer;       // Trennen / Beenden: own row at the bottom
        Item(String label, boolean danger, Runnable run) { this.label = label; this.danger = danger; this.run = run; }
    }

    final Game game;
    final GameMenu artemis;   // "Mehr": the original menu with everything else
    FrameLayout overlay;
    GameInputDevice device;
    long quitAsk;             // second tap on "Beenden" within 4 s confirms

    public DeckMenu(Game game) {
        this.game = game;
        this.artemis = new GameMenu(game);
    }

    int dp(float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, game.getResources().getDisplayMetrics())); }

    @Override
    public void showMenu(GameInputDevice device) {
        if (isMenuOpen()) { hideMenu(); return; }   // Back again closes
        this.device = device;
        showPage("Stream", mainItems(), false);
    }

    @Override
    public void hideMenu() {
        if (overlay != null) ((ViewGroup) overlay.getParent()).removeView(overlay);
        overlay = null;
        artemis.hideMenu();
    }

    @Override
    public boolean isMenuOpen() { return overlay != null || artemis.isMenuOpen(); }

    // close first, then act: actions like PiP or the keyboard need the stream view in front again
    Runnable closing(Runnable r) { return () -> { hideMenu(); r.run(); }; }


    List<Item> mainItems() {
        // per PC, else the Deck-wide default; edited in the Deck's Streamen sheet
        DeckMenuConfig cfg = DeckMenuConfig.load(game, game.getIntent().getStringExtra(Game.EXTRA_PC_UUID));
        List<Item> l = new ArrayList<>();
        for (String id : cfg.visible) {
            int before = l.size();
            // deck: Artemis+ has no Deck to switch to
            if (!com.limelight.BuildConfig.DECK_SHELL && (id.equals("deck") || id.equals("split"))) continue;
            switch (id) {
                case "deck":       l.add(new Item("Deck", false, closing(this::toDeck))); break;
                case "pip":        l.add(new Item("Bild im Bild", false, closing(game::deckEnterPip))); break;
                case "split":      l.add(new Item("Geteilt", false, closing(this::splitWithDeck))); break;
                case "keyboard":   l.add(new Item("Tastatur", false, closing(game::toggleKeyboard))); break;
                case "pad":        l.add(new Item(game.deckPad != null && game.deckPad.isShown() ? "Deck-Pad aus" : "Deck-Pad", false, closing(game::deckTogglePad))); break;
                case "combos":     l.add(new Item("Tastenkombis", false, () -> showPage("Tastenkombis", comboItems(cfg), true))); break;
                case "mouse":      if (game.allowChangeMouseMode) l.add(new Item("Maus-Modus", false, () -> showPage("Maus-Modus", mouseItems(), true))); break;
                case "stats":      l.add(new Item("Statistik", false, closing(game::toggleHUD))); break;
                case "auto":       if (game.deckAuto != null && game.deckAuto.label() != null) l.add(new Item(game.deckAuto.label(), false, closing(game.deckAuto::toggle))); break;
                // settings apply from the next start; the stream stays in PiP meanwhile
                case "settings":   l.add(new Item("Einstellungen", false, closing(() -> { if (com.limelight.BuildConfig.DECK_SHELL) toDeck(); else game.deckEnterPip(); openSettings(); }))); break;
                case "more":       l.add(new Item("Mehr …", false, closing(() -> artemis.showMenu(device)))); break;
                case "disconnect": l.add(new Item("Trennen", false, closing(game::disconnect))); break;
                case "quit":       l.add(new Item("Beenden", true, () -> {
                    long now = System.currentTimeMillis();
                    if (now - quitAsk > 4000) { quitAsk = now; android.widget.Toast.makeText(game, "Nochmal tippen: App auf dem PC beenden", android.widget.Toast.LENGTH_SHORT).show(); return; }
                    hideMenu(); game.deckQuit();
                })); break;
            }
            if (l.size() > before) {
                Item it = l.get(l.size() - 1);
                it.icon = icon(id);
                it.footer = id.equals("disconnect") || id.equals("quit");
            }
        }
        return l;
    }

    // text symbols (no emoji: \uFE0E keeps them monochrome)
    static String icon(String id) {
        switch (id) {
            case "deck": return "⌂";
            case "pip": return "⧉";
            case "split": return "◫";
            case "keyboard": return "⌨\uFE0E";
            case "pad": return "▦";
            case "combos": return "⌘";
            case "mouse": return "➚";
            case "stats": return "▤";
            case "auto": return "↕";
            case "settings": return "⚙\uFE0E";
            case "more": return "⋯";
            case "disconnect": return "⏏\uFE0E";
            case "quit": return "⏻";
            default: return null;
        }
    }

    List<Item> comboItems(DeckMenuConfig cfg) {
        List<Item> l = new ArrayList<>();
        for (DeckMenuConfig.Combo c : cfg.combos) { final short[] s = c.codes(); l.add(new Item(c.label, false, closing(() -> game.sendKeys(s)))); }
        return l;
    }

    List<Item> mouseItems() {
        List<Item> l = new ArrayList<>();
        String[] names = game.getResources().getStringArray(R.array.mouse_mode_names);
        for (int i = 0; i < names.length; i++) { final int m = i; l.add(new Item(names[i], false, closing(() -> game.deckApplyMouseMode(m)))); }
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

    void showPage(String title, List<Item> items, boolean sub) {
        if (overlay != null) ((ViewGroup) overlay.getParent()).removeView(overlay);
        overlay = new FrameLayout(game);
        overlay.setBackgroundColor(0x80000000);
        overlay.setClickable(true);                       // touches never reach the stream below
        overlay.setOnClickListener(v -> hideMenu());

        LinearLayout panel = new LinearLayout(game);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(14), dp(18), dp(18));
        panel.setClickable(true);                         // a tap on the panel itself does not close
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(BASE);
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(1), S0);
        panel.setElevation(dp(12));
        panel.setBackground(bg);

        LinearLayout head = new LinearLayout(game);
        head.setGravity(Gravity.CENTER_VERTICAL);
        if (sub) head.addView(chip("‹", () -> showPage("Stream", mainItems(), false), dp(44)));
        TextView t = new TextView(game);
        t.setText(title);
        if (!sub && !com.limelight.BuildConfig.DECK_SHELL) t.setText(title + "  ·  " + com.limelight.BuildConfig.VERSION_NAME);
        t.setTextColor(TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(sub ? dp(10) : 0, 0, 0, 0);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(chip("✕", this::hideMenu, dp(44)));
        panel.addView(head);

        GridLayout grid = new GridLayout(game);
        int panelW = Math.min(game.getResources().getDisplayMetrics().widthPixels - dp(24), dp(720));
        int cols = Math.max(2, Math.min(6, (panelW - dp(36)) / dp(104)));
        grid.setColumnCount(cols);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(10);
        panel.addView(grid, glp);
        View first = null;
        LinearLayout foot = new LinearLayout(game);
        for (Item it : items) {
            TextView b = tile(it);
            if (it.footer && !sub) {
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, dp(50), 1);
                flp.setMargins(dp(4), 0, dp(4), 0);
                foot.addView(b, flp);
                continue;
            }
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = it.icon != null && !sub ? dp(78) : dp(52);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            grid.addView(b, lp);
            if (first == null) first = b;
        }
        if (foot.getChildCount() > 0) {
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.topMargin = dp(12);
            panel.addView(foot, flp);
        }

        // near the top: the thumbs reach it on the unfolded Fold and the Deck-Pad below stays visible
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(panelW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        plp.topMargin = dp(28);
        overlay.addView(panel, plp);
        game.addContentView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (first != null) first.requestFocus();   // gamepad / D-pad can navigate right away
        if (!sub) { panel.setTranslationY(-dp(32)); panel.setAlpha(0f); panel.animate().translationY(0).alpha(1f).setDuration(200).setInterpolator(new android.view.animation.DecelerateInterpolator()).start(); }
    }

    TextView tile(Item it) {
        TextView b = new TextView(game);
        if (it.icon != null) {
            android.text.SpannableString sp = new android.text.SpannableString(it.icon + "\n" + it.label);
            int n = it.icon.length();
            sp.setSpan(new android.text.style.RelativeSizeSpan(1.9f), 0, n, 0);
            sp.setSpan(new android.text.style.ForegroundColorSpan(it.danger ? RED : MAUVE), 0, n, 0);
            b.setText(sp);
            b.setMaxLines(2);
            b.setLineSpacing(dp(2), 1f);
        } else {
            b.setText(it.label);
        }
        b.setGravity(Gravity.CENTER);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(it.danger ? RED : TEXT);
        if (it.icon == null) b.setMaxLines(1);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setBackground(tileBg(it.danger));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(v -> it.run.run());
        return b;
    }

    android.graphics.drawable.StateListDrawable tileBg(boolean danger) {
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(S1, danger ? RED : S1));
        s.addState(new int[]{android.R.attr.state_focused}, round(S0, MAUVE));
        s.addState(new int[]{}, round(danger ? 0x22f38ba8 : S0, danger ? 0x55f38ba8 : Color.TRANSPARENT));
        return s;
    }

    GradientDrawable round(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(16));
        d.setStroke(dp(1), stroke);
        return d;
    }

    TextView chip(String label, Runnable run, int size) {
        TextView c = tile(new Item(label, false, run));
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        c.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        c.setBackground(tileBg(false));
        c.setTextColor(SUB);
        return c;
    }
}

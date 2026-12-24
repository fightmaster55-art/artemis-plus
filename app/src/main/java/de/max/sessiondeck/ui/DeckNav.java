package de.max.sessiondeck.ui;

import android.app.Activity;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.BuildConfig;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.preferences.StreamSettings;

/** Floating bar at the bottom of the three main screens. The Deck app has its own shell, so only Artemis+ shows it. */
public final class DeckNav {
    public static final int HOME = 0, PCS = 1, SETTINGS = 2;
    /** Room lists leave at the end, so nothing hides behind the bar. */
    public static final int SPACE_DP = 104;

    private static final Class<?>[] SCREENS = {HomeActivity.class, PcView.class, StreamSettings.class};
    private static final String[] NAMES = {"Start", "PCs", "Einstellungen"};
    private static final int[] ICONS = {R.drawable.deck_ic_gamepad, R.drawable.deck_ic_monitor, R.drawable.deck_ic_settings};

    private DeckNav() { }

    /** search: what the round button does here, null = no button. Call again after every setContentView. */
    public static void attach(Activity a, int current, Runnable search) {
        if (BuildConfig.DECK_SHELL) return;
        DeckUi ui = new DeckUi(a);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setPadding(ui.dp(16), 0, ui.dp(16), 0);

        LinearLayout bar = new LinearLayout(a);
        bar.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        bar.setBackground(ui.shape(ui.s0, 34));
        bar.setElevation(ui.dp(10));
        bar.setClickable(true);   // gaps between the tabs must not reach the list below
        for (int i = 0; i < NAMES.length; i++) {
            final int tab = i;
            bar.addView(tab(ui, i, i == current, v -> { if (tab != current) open(a, tab); }), DeckUi.lp(0, DeckUi.MATCH, 1));
        }
        int width = a.getResources().getDisplayMetrics().widthPixels - ui.dp(32) - (search != null ? ui.dp(78) : 0);
        row.addView(bar, DeckUi.lp(Math.min(width, ui.dp(440)), ui.dp(68), 0));
        if (search != null) {
            ImageView s = ui.round(R.drawable.deck_ic_search, "Suchen", ui.s0, ui.text);
            s.setPadding(ui.dp(22), ui.dp(22), ui.dp(22), ui.dp(22));
            s.setBackground(ui.button(ui.s0, 34));
            s.setElevation(ui.dp(10));
            s.setOnClickListener(v -> search.run());
            LinearLayout.LayoutParams lp = DeckUi.lp(ui.dp(68), ui.dp(68), 0);
            lp.setMarginStart(ui.dp(10));
            row.addView(s, lp);
        }
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(DeckUi.MATCH, DeckUi.WRAP, Gravity.BOTTOM);
        at.bottomMargin = ui.dp(16);
        row.setClipToPadding(false);
        ((ViewGroup) a.findViewById(android.R.id.content)).addView(row, at);
    }

    private static View tab(DeckUi ui, int i, boolean on, View.OnClickListener go) {
        int fg = on ? ui.accent : ui.sub;
        LinearLayout t = new LinearLayout(ui.c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(ui.button(on ? DeckUi.alpha(ui.accent, .14f) : 0, 28));
        t.addView(ui.icon(ICONS[i], fg, 23));
        TextView l = ui.label(NAMES[i], 12, on ? ui.accent : ui.text, R.font.figtree_semibold);
        l.setPadding(0, ui.dp(4), 0, 0);
        l.setGravity(Gravity.CENTER);
        t.addView(l);
        t.setClickable(true);
        t.setFocusable(true);
        t.setSelected(on);
        t.setContentDescription(NAMES[i]);
        t.setOnClickListener(go);
        return t;
    }

    static void open(Activity a, int tab) {
        a.startActivity(new Intent(a, SCREENS[tab]).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        a.overridePendingTransition(0, 0);
    }

    /** The launcher icon still belongs to PcView (a new component would drop the icon from the user's home screen). */
    public static boolean redirectLauncher(Activity a) {
        Intent i = a.getIntent();
        if (BuildConfig.DECK_SHELL || !Intent.ACTION_MAIN.equals(i.getAction()) || i.hasExtra("hostname")) return false;
        open(a, HOME);
        a.finish();
        return true;
    }
}

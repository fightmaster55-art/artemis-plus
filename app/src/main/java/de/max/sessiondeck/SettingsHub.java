package de.max.sessiondeck;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroupAdapter;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.BuildConfig;
import com.limelight.ProfilesActivity;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.max.sessiondeck.auto.AutoTune;
import de.max.sessiondeck.ui.DeckNav;
import de.max.sessiondeck.ui.DeckUi;
import de.max.sessiondeck.ui.KeyboardTap;

/**
 * Overview page in front of Artemis' long settings list: one row per topic, each opens only its categories.
 * Artemis' own fragment stays untouched below; we hide categories that do not belong to the open topic.
 */
public final class SettingsHub {
    static final class Topic {
        final int icon; final String title, about; final List<String> categories;
        Topic(int icon, String title, String about, String... categories) { this.icon = icon; this.title = title; this.about = about; this.categories = Arrays.asList(categories); }
    }

    static final Topic REST = new Topic(R.drawable.deck_ic_app, "App und Hilfe", "Sprache, Protokolle und Infos", "category_settings_misc");
    static final Topic[] TOPICS = {
            new Topic(R.drawable.deck_ic_monitor, "Bild", null, "category_video_settings", "category_advanced_settings"),
            new Topic(R.drawable.deck_ic_gamepad, "Controller", "Sticks, Vibration, Bewegung und Tasten auf dem Bildschirm", "category_gamepad_settings", "category_onscreen_controls"),
            new Topic(R.drawable.deck_ic_keyboard, "Touch und Tastatur", null, "category_input_settings", "category_special_key_layout", "category_virtual_trackpad_settings"),
            new Topic(R.drawable.deck_ic_volume, "Audio", null, "category_audio_settings"),
            new Topic(R.drawable.deck_ic_sliders, "Oberfläche", "Menüs, Vorschaubild und Bild im Bild", "category_ui_settings"),
            new Topic(R.drawable.deck_ic_stats, "Leistungsanzeige", "Bildrate, Verzögerung und Protokoll", "category_perf_monitor_settings"),
            new Topic(R.drawable.deck_ic_clip_send, "PC und Zwischenablage", "Host-Optionen und gemeinsames Kopieren", "category_host_settings", "category_general_settings"),
            REST};

    /** Categories nobody claimed (new ones from upstream) end up under the last topic, so none gets lost. */
    static Topic topicOf(String key) {
        for (Topic t : TOPICS) if (t.categories.contains(key)) return t;
        return REST;
    }

    private final AppCompatActivity act;
    private final DeckUi ui;
    private final DeckSettingsSearch filter;
    private final Set<Preference> hidden = new HashSet<>();   // by us, for the open topic
    private final LinearLayout hub;
    private final View hubPage, listPage, back;
    private final TextView title;
    private final EditText field;
    private final OnBackPressedCallback onBack;
    private Topic open;

    private SettingsHub(AppCompatActivity act) {
        this.act = act;
        ui = new DeckUi(act);
        filter = new DeckSettingsSearch(act);
        hub = act.findViewById(R.id.deck_settings_hub);
        hubPage = act.findViewById(R.id.deck_settings_hub_page);
        listPage = act.findViewById(R.id.stream_settings);
        title = act.findViewById(R.id.deck_settings_title);
        back = act.findViewById(R.id.deck_settings_back);
        field = act.findViewById(R.id.deck_settings_search);
        title.setTypeface(ui.font(R.font.figtree_bold));
        field.setTypeface(ui.font(R.font.figtree_medium));
        back.setBackground(ui.button(ui.s0, 24));
        back.setOnClickListener(v -> back());
        onBack = new OnBackPressedCallback(false) { @Override public void handleOnBackPressed() { back(); } };
        act.getOnBackPressedDispatcher().addCallback(act, onBack);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable e) { show(); }
        });
        // Artemis builds a new fragment when the display changes (folding): apply the open page to it as well
        act.getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override public void onFragmentViewCreated(@NonNull FragmentManager m, @NonNull Fragment f, @NonNull View v, Bundle s) {
                if (!(f instanceof PreferenceFragmentCompat)) return;
                hidden.clear();
                style((PreferenceFragmentCompat) f);
                v.post(SettingsHub.this::show);
            }
        }, false);
        DeckNav.attach(act, DeckNav.SETTINGS, () -> {
            field.requestFocus();
            ((InputMethodManager) act.getSystemService(AppCompatActivity.INPUT_METHOD_SERVICE)).showSoftInput(field, 0);
        });
        show();
    }

    public static SettingsHub attach(AppCompatActivity act) { return new SettingsHub(act); }

    /** True if Back was used up by leaving a topic or the search. */
    public boolean back() {
        if (open == null && field.length() == 0) return false;
        open = null;
        if (field.length() > 0) field.setText(""); else show();
        return true;
    }

    private PreferenceFragmentCompat fragment() {
        Fragment f = act.getSupportFragmentManager().findFragmentById(R.id.stream_settings);
        return f instanceof PreferenceFragmentCompat ? (PreferenceFragmentCompat) f : null;
    }

    private void show() {
        String q = field.getText().toString().trim();
        boolean searching = !q.isEmpty(), list = searching || open != null;
        PreferenceFragmentCompat f = fragment();
        if (f != null && f.getPreferenceScreen() != null) {
            for (Preference p : hidden) p.setVisible(true);
            hidden.clear();
            filter.filter(q);   // empty: restores what an earlier search changed
            if (!searching && open != null) only(f.getPreferenceScreen(), open, hidden);
            if (list && f.getListView() != null) f.getListView().scrollToPosition(0);
        }
        if (!list) rows();
        hubPage.setVisibility(list ? View.GONE : View.VISIBLE);
        listPage.setVisibility(list ? View.VISIBLE : View.GONE);
        back.setVisibility(list ? View.VISIBLE : View.GONE);
        title.setText(searching ? "Suche" : open != null ? open.title : "Einstellungen");
        onBack.setEnabled(list);
    }

    /** Hides every visible category that is not part of t and notes it in hidden. */
    static void only(PreferenceScreen s, Topic t, Set<Preference> hidden) {
        for (int i = 0; i < s.getPreferenceCount(); i++) {
            Preference p = s.getPreference(i);
            if (p.isVisible() && topicOf(p.getKey()) != t) { p.setVisible(false); hidden.add(p); }
        }
    }

    // ---- overview --------------------------------------------------------------------------------------------

    private void rows() {
        hub.removeAllViews();
        LinearLayout card = card();
        for (Topic t : TOPICS) row(card, t.icon, t.title, about(t), v -> { open = t; show(); });
        hub.addView(card);
        LinearLayout more = card();
        row(more, R.drawable.deck_ic_profiles, "Profile", "Eigene Einstellungen je Situation, zum Beispiel unterwegs", v -> act.startActivity(new Intent(act, ProfilesActivity.class)));
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.MATCH, DeckUi.WRAP, 0);
        lp.topMargin = ui.dp(14);
        hub.addView(more, lp);
        TextView v = ui.label((BuildConfig.DECK_SHELL ? "Deck Stream " : "Artemis+ ") + BuildConfig.VERSION_NAME, 13, ui.sub, R.font.figtree_medium);
        v.setGravity(Gravity.CENTER);
        v.setPadding(0, ui.dp(20), 0, 0);
        hub.addView(v, DeckUi.lp(DeckUi.MATCH, DeckUi.WRAP, 0));
    }

    /** Some rows show what is set right now. */
    private String about(Topic t) {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(act);
        if (t.categories.contains("category_video_settings")) {
            PreferenceConfiguration c = PreferenceConfiguration.readPreferences(act);
            return c.width + " × " + c.height + ", " + Math.round(c.fps) + " FPS, " + (p.getString(AutoTune.PREF, "full").equals("off") ? "" : "bis ") + Math.round(c.bitrate / 1000f) + " Mbit/s" + (c.enableHdr ? ", HDR" : "");
        }
        if (t.categories.contains("category_input_settings")) return "Tippen mit 3 Fingern: " + KeyboardTap.targetName(act);
        if (t.categories.contains("category_audio_settings")) {
            String a = p.getString("list_audio_config", "2");
            return a.equals("71") ? "7.1 Surround" : a.equals("51") ? "5.1 Surround" : "Stereo";
        }
        return t.about;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(ui.shape(ui.base, 24));
        ui.clip(c, 24);
        return c;
    }

    private void row(LinearLayout card, int icon, String name, String about, View.OnClickListener go) {
        LinearLayout r = new LinearLayout(act);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.dp(20), ui.dp(15), ui.dp(16), ui.dp(15));
        r.setBackground(ui.button(0, 24));
        r.setClickable(true);
        r.setFocusable(true);
        r.setOnClickListener(go);
        r.addView(ui.icon(icon, ui.accent, 24));
        LinearLayout t = new LinearLayout(act);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(ui.dp(20), 0, ui.dp(12), 0);
        t.addView(ui.label(name, 17, ui.text, R.font.figtree_semibold));
        TextView s = ui.label(about, 14, ui.sub, R.font.figtree_medium);
        s.setMaxLines(2);
        s.setPadding(0, ui.dp(5), 0, 0);
        t.addView(s);
        r.addView(t, DeckUi.lp(0, DeckUi.WRAP, 1));
        r.addView(ui.icon(R.drawable.deck_ic_right, ui.sub, 20));
        card.addView(r, DeckUi.lp(DeckUi.MATCH, DeckUi.WRAP, 0));
    }

    // ---- Artemis' list as cards ------------------------------------------------------------------------------

    private void style(PreferenceFragmentCompat f) {
        RecyclerView l = f.getListView();
        if (l == null) return;
        f.setDivider(null);
        l.setClipToPadding(false);
        l.addItemDecoration(new Cards(ui));
        l.addOnLayoutChangeListener((v, a, b, c, d, oa, ob, oc, od) -> {
            int side = Math.max(ui.dp(16), (c - a - ui.dp(900)) / 2);   // readable line length on the unfolded screen
            if (v.getPaddingLeft() != side) v.post(() -> v.setPadding(side, 0, side, ui.dp(DeckNav.SPACE_DP)));
        });
    }

    /** One rounded card behind the entries of each category. */
    private static final class Cards extends RecyclerView.ItemDecoration {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final float radius;

        Cards(DeckUi ui) { fill.setColor(ui.base); radius = ui.dp(24); }

        private static boolean entry(RecyclerView l, int pos) {
            RecyclerView.Adapter<?> a = l.getAdapter();
            return a instanceof PreferenceGroupAdapter && pos >= 0 && pos < a.getItemCount() && !(((PreferenceGroupAdapter) a).getItem(pos) instanceof PreferenceCategory);
        }

        @Override
        public void onDraw(@NonNull Canvas c, @NonNull RecyclerView l, @NonNull RecyclerView.State s) {
            for (int i = 0; i < l.getChildCount(); i++) {
                View v = l.getChildAt(i);
                int pos = l.getChildAdapterPosition(v);
                if (!entry(l, pos)) continue;
                float y = v.getTranslationY();
                boolean first = !entry(l, pos - 1), last = !entry(l, pos + 1);
                box.set(v.getLeft(), v.getTop() + y, v.getRight(), v.getBottom() + y);
                c.save();
                c.clipRect(box);
                // rounded only at the ends of the group: let the other corners run out of the clip
                if (!first) box.top -= 2 * radius;
                if (!last) box.bottom += 2 * radius;
                c.drawRoundRect(box, radius, radius, fill);
                c.restore();
            }
        }
    }
}

package de.max.sessiondeck;

import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;

import com.limelight.R;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Search bar for Artemis' stream settings: hides what does not match and opens collapsed sections,
 * so entries behind "Erweitert" are found too (why upstream removed its search bar). Clearing restores all.
 */
public final class DeckSettingsSearch {
    final AppCompatActivity act;
    // state before the first search, restored on clear; Artemis itself hides entries the device cannot use
    final Map<Preference, Boolean> visible = new HashMap<>();
    final Map<PreferenceGroup, Integer> expanded = new HashMap<>();
    PreferenceFragmentCompat snapped;   // the fragment the maps belong to (Artemis rebuilds it on display change)

    DeckSettingsSearch(AppCompatActivity act) { this.act = act; }

    public static void attach(AppCompatActivity act) {
        EditText field = act.findViewById(R.id.deck_settings_search);
        if (field == null) return;
        DeckSettingsSearch s = new DeckSettingsSearch(act);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable e) { s.filter(e.toString()); }
        });
    }

    void filter(String query) {
        Fragment f = act.getSupportFragmentManager().findFragmentById(R.id.stream_settings);
        if (!(f instanceof PreferenceFragmentCompat) || ((PreferenceFragmentCompat) f).getPreferenceScreen() == null) return;
        PreferenceFragmentCompat frag = (PreferenceFragmentCompat) f;
        if (snapped != frag) { visible.clear(); expanded.clear(); snapped = frag; }
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) { restore(); return; }
        if (visible.isEmpty()) snapshot(frag.getPreferenceScreen());
        apply(frag.getPreferenceScreen(), q, false);
        if (frag.getListView() != null) frag.getListView().scrollToPosition(0);
    }

    void snapshot(PreferenceGroup g) {
        expanded.put(g, g.getInitialExpandedChildrenCount());
        for (int i = 0; i < g.getPreferenceCount(); i++) {
            Preference p = g.getPreference(i);
            visible.put(p, p.isVisible());
            if (p instanceof PreferenceGroup) snapshot((PreferenceGroup) p);
        }
    }

    /** Returns whether anything in g matches. A matching section title shows the whole section. */
    boolean apply(PreferenceGroup g, String q, boolean parentMatches) {
        boolean any = false;
        g.setInitialExpandedChildrenCount(Integer.MAX_VALUE);
        for (int i = 0; i < g.getPreferenceCount(); i++) {
            Preference p = g.getPreference(i);
            if (!Boolean.TRUE.equals(visible.get(p))) continue;   // hidden by Artemis: stays hidden
            boolean self = parentMatches || matches(p, q);
            boolean show = p instanceof PreferenceGroup ? apply((PreferenceGroup) p, q, self) || self : self;
            p.setVisible(show);
            any |= show;
        }
        return any;
    }

    static boolean matches(Preference p, String q) {
        CharSequence t = p.getTitle(), s = p.getSummary();
        return (t != null && t.toString().toLowerCase(Locale.ROOT).contains(q))
                || (s != null && s.toString().toLowerCase(Locale.ROOT).contains(q));
    }

    void restore() {
        for (Map.Entry<Preference, Boolean> e : visible.entrySet()) e.getKey().setVisible(e.getValue());
        for (Map.Entry<PreferenceGroup, Integer> e : expanded.entrySet()) e.getKey().setInitialExpandedChildrenCount(e.getValue());
        visible.clear();
        expanded.clear();
    }
}

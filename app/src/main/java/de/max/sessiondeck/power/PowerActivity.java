package de.max.sessiondeck.power;

import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.max.sessiondeck.files.PcFiles;
import de.max.sessiondeck.ui.DeckUi;

/** Connect Home Assistant and choose the plug and the power sensor of each PC. */
public final class PowerActivity extends AppCompatActivity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private PowerConfig cfg;
    private DeckUi ui;
    private LinearLayout page;
    List<ComputerDetails> pcs = new ArrayList<>();
    @Nullable List<HomeAssistant.Entity> entities;   // null: not loaded
    boolean canWake;
    private String status = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        cfg = new PowerConfig(this);
        ui = new DeckUi(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
        pcs = PcFiles.pairedPcs(this);
        show();
        if (cfg.homeAssistant() != null) load();
    }

    @Override protected void onDestroy() { super.onDestroy(); io.shutdown(); }

    void show() {
        page.removeAllViews();
        text("PC ein- und ausschalten", 24, ui.text, 0);
        text("Ist der PC beim Starten nicht erreichbar, weckt Artemis+ ihn über das Netzwerk. Ist seine Steckdose in Home Assistant aus, wird sie vorher eingeschaltet. Ausgeschaltet wird sie nie.", 14, ui.sub, 8);
        text("Home Assistant", 19, ui.text, 28);
        if (cfg.homeAssistant() == null) connectForm(); else connected();
        text("Schlafen legen", 19, ui.text, 28);
        text("Der Mond oben auf der Startseite und „PC schlafen legen“ im Stream-Menü brauchen kein Home Assistant, nur eine Erlaubnis in Rubylight auf dem PC: "
                + "Geräte → dieses Handy → Eigene Berechtigungen → Sonstiges → Energiesparmodus.", 14, ui.sub, 8);
    }

    private void connectForm() {
        EditText address = field("Adresse, z. B. homeassistant.local", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(cfg.address());
        EditText token = field("Zugriffstoken", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        text("Nimm die Adresse, die auch unterwegs geht. Eine Tailscale-Adresse läuft über das Tailscale in Artemis+.\n\n"
                + "Das Token erstellst du in Home Assistant: auf deinen Namen tippen → Sicherheit → Langlebige Zugriffstoken. Es bleibt auf diesem Handy.", 13, ui.sub, 12);
        button("Verbinden", true, v -> connect(address.getText().toString(), token.getText().toString().trim()));
        if (!status.isEmpty()) text(status, 14, ui.accent, 12);
    }

    void connect(String typed, String token) {
        if (typed.trim().isEmpty() || !token.matches("[\\x21-\\x7e]+")) { say("Bitte Adresse und Token eintragen."); return; }
        say("Verbinde …");
        io.execute(() -> {
            String error = null;
            try {
                String address = HomeAssistant.normalize(typed);
                new HomeAssistant(address, token).check();
                cfg.connect(address, token);
            } catch (IOException e) { error = e.getMessage(); }
            final String s = error;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (s != null) { say(s); return; }
                status = "";
                show();
                load();
            });
        });
    }

    /** Keeps what was typed: only the line below the form changes. */
    private void say(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show(); }

    private void load() {
        HomeAssistant ha = cfg.homeAssistant();
        if (ha == null) return;
        status = "Geräte werden geladen …";
        show();
        io.execute(() -> {
            List<HomeAssistant.Entity> l = null;
            boolean wake = false;
            String s = "";
            try { l = ha.entities(); wake = ha.canWake(); }
            catch (IOException e) { s = e.getMessage(); }
            final List<HomeAssistant.Entity> found = l;
            final boolean w = wake;
            final String text = s;
            runOnUiThread(() -> { if (isDestroyed()) return; entities = found; canWake = w; status = text; show(); });
        });
    }

    private void connected() {
        text(status.isEmpty() ? "Verbunden mit " + cfg.address() : status, 14, ui.sub, 8);
        if (entities != null) {
            text(canWake ? "Home Assistant kann den PC auch unterwegs wecken." : "Damit das Wecken auch unterwegs geht, füge in Home Assistant die Integration „Wake on LAN“ hinzu.", 14, canWake ? ui.ok : ui.accent, 8);
            for (ComputerDetails pc : pcs) {
                if (pcs.size() > 1) text(pc.name, 16, ui.text, 20);
                choice(R.drawable.deck_ic_power, "Steckdose von " + pc.name, cfg.plug(pc.uuid), v -> pick(pc, true));
                choice(R.drawable.deck_ic_zap, "Watt-Anzeige", cfg.sensor(pc.uuid), v -> pick(pc, false));
            }
            if (pcs.isEmpty()) text("Kopple zuerst einen PC.", 14, ui.sub, 12);
        } else if (!status.endsWith("…")) button("Nochmal versuchen", true, v -> load());
        button("Home Assistant trennen", false, v -> { cfg.clear(); entities = null; status = ""; show(); });
    }

    private String name(String id) {
        if (id == null) return "Nicht ausgewählt";
        for (HomeAssistant.Entity e : entities) if (e.id.equals(id)) return e.name + (e.watts() != null && e.isPower() ? " · " + e.watts() : "");
        return id + " (nicht mehr da)";
    }

    private void pick(ComputerDetails pc, boolean plug) {
        List<HomeAssistant.Entity> l = new ArrayList<>();
        for (HomeAssistant.Entity e : entities) if (plug ? e.isSwitch() : e.isPower()) l.add(e);
        CharSequence[] names = new CharSequence[l.size() + 1];
        names[0] = "Keine";
        for (int i = 0; i < l.size(); i++) names[i + 1] = l.get(i).name + "\n" + l.get(i).id;
        new AlertDialog.Builder(this).setTitle(plug ? "Steckdose wählen" : "Leistungssensor wählen")
                .setItems(names, (d, i) -> { choose(pc.uuid, plug, i == 0 ? null : l.get(i - 1)); show(); })
                .setNegativeButton("Abbrechen", null).show();
    }

    void choose(String pc, boolean plug, @Nullable HomeAssistant.Entity e) {
        if (!plug) { cfg.setSensor(pc, e == null ? null : e.id); return; }
        cfg.setPlug(pc, e == null ? null : e.id);
        HomeAssistant.Entity sensor = e == null ? null : HomeAssistant.sensorFor(e, entities);
        if (sensor != null && cfg.sensor(pc) == null) cfg.setSensor(pc, sensor.id);
    }

    // --- views ---

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setTextColor(ui.text);
        e.setHintTextColor(ui.sub);
        e.setTextSize(16);
        e.setTypeface(ui.font(R.font.figtree_medium));
        e.setBackground(ui.shape(ui.s0, 18));
        e.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.MATCH, ui.dp(54), 0);
        lp.topMargin = ui.dp(12);
        page.addView(e, lp);
        return e;
    }

    private void choice(int icon, String title, String id, View.OnClickListener l) {
        LinearLayout card = new LinearLayout(this), mid = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(12));
        card.setMinimumHeight(ui.dp(68));
        card.setBackground(ui.button(ui.base, 20));
        card.addView(ui.icon(icon, id == null ? ui.sub : ui.accent, 24));
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(ui.dp(16), 0, 0, 0);
        mid.addView(ui.label(title, 16, ui.text, R.font.figtree_semibold));
        TextView line = ui.label(name(id), 13, ui.sub, R.font.figtree_medium);
        line.setPadding(0, ui.dp(5), 0, 0);
        mid.addView(line);
        card.addView(mid, DeckUi.lp(0, DeckUi.WRAP, 1));
        card.addView(ui.icon(R.drawable.deck_ic_right, ui.sub, 20));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(l);
        page.addView(card, below(10));
    }

    private void button(String s, boolean primary, View.OnClickListener l) {
        LinearLayout b = ui.pill(0, s, primary ? ui.action : ui.s0, ui.text);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.WRAP, ui.dp(52), 0);
        lp.topMargin = ui.dp(20);
        page.addView(b, lp);
    }

    private void text(String s, int sp, int color, int top) {
        TextView t = ui.label(s, sp, color, sp > 14 ? R.font.figtree_semibold : R.font.figtree_medium);
        t.setMaxLines(Integer.MAX_VALUE);
        t.setLineSpacing(0, 1.15f);
        page.addView(t, below(top));
    }

    private LinearLayout.LayoutParams below(int top) {
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.MATCH, DeckUi.WRAP, 0);
        lp.topMargin = ui.dp(top);
        return lp;
    }
}

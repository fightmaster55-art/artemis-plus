package de.max.sessiondeck.tailnet;

import android.app.Service;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.limelight.R;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;

import de.max.sessiondeck.ui.DeckUi;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Log in to Tailscale, see the state, and add a PC from the tailnet with one tap. */
public final class TailnetActivity extends AppCompatActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(); // native calls block
    private final ExecutorService adder = Executors.newSingleThreadExecutor();
    private ComputerManagerService.ComputerManagerBinder computers;
    private DeckUi ui;
    private LinearLayout page;
    private boolean visible, openLogin, busy;
    private String shown = ""; // what the page was built from, to rebuild it only on changes

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) { computers = (ComputerManagerService.ComputerManagerBinder) b; }
        @Override public void onServiceDisconnected(ComponentName n) { computers = null; }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DeckUi(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
        openLogin = state != null && state.getBoolean("openLogin");
        bindService(new Intent(this, ComputerManagerService.class), connection, Service.BIND_AUTO_CREATE);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("openLogin", openLogin);
    }

    @Override protected void onStart() { super.onStart(); visible = true; poll(); }

    @Override protected void onStop() { super.onStop(); visible = false; main.removeCallbacksAndMessages(null); }

    @Override protected void onDestroy() {
        super.onDestroy();
        unbindService(connection);
        worker.shutdown();
        adder.shutdownNow();
    }

    private void poll() {
        main.removeCallbacksAndMessages(null);
        boolean on = Tailnet.isEnabled();
        worker.execute(() -> {
            TailnetStatus s;
            try {
                if (on) Tailnet.start();
                s = Tailnet.status();
            } catch (IOException e) {
                s = TailnetStatus.failed(e.getMessage());
            }
            TailnetStatus result = s;
            main.post(() -> {
                if (!visible) return;
                show(on, result);
                main.postDelayed(this::poll, 1000);
            });
        });
    }

    void show(boolean on, TailnetStatus s) {
        if (on && openLogin && s.running()) openLogin = false;
        if (on && openLogin && !s.authUrl.isEmpty()) { openLogin = false; openBrowser(s.authUrl); }

        StringBuilder key = new StringBuilder().append(on).append(busy).append(openLogin).append(s.state).append(s.authUrl)
                .append(s.tailnet).append(s.ip).append(s.error);
        for (TailnetStatus.Peer p : s.peers) key.append('|').append(p.name).append(p.ip).append(p.os).append(p.online).append(p.direct);
        if (key.toString().equals(shown)) return;
        shown = key.toString();

        page.removeAllViews();
        text("Tailscale", 24, ui.text, 0);
        text(TailnetStatus.describe(on, s), 15, ui.sub, 4);

        if (!on) {
            button("Mit Tailscale anmelden", true, v -> login());
            text("Dein PC muss im selben Tailscale-Konto angemeldet sein. Artemis+ erscheint dort als eigenes Gerät. "
                    + "Die Tailscale-App auf dem Handy brauchst du dafür nicht.", 13, ui.sub, 12);
            return;
        }
        if ("NeedsLogin".equals(s.state)) button(s.authUrl.isEmpty() ? "Anmeldung wird vorbereitet …" : "Im Browser anmelden", true, v -> login());
        if (s.running()) {
            if (!s.ip.isEmpty()) text("Artemis+ hat hier die Adresse " + s.ip, 13, ui.sub, 4);
            text(s.peers.isEmpty() ? "Noch kein anderes Gerät in diesem Tailnet" : "Antippen, um den PC in Artemis+ hinzuzufügen",
                    15, ui.accent, 24);
            for (TailnetStatus.Peer p : s.peers) peer(p);
        }
        button("Abmelden", false, v -> confirmLogout());
    }

    private void login() {
        Tailnet.setEnabled(true);
        openLogin = true;
        poll();
    }

    private void openBrowser(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Kein Browser gefunden", Toast.LENGTH_LONG).show();
        }
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle("Von Tailscale abmelden?")
                .setMessage("Artemis+ erreicht deinen PC dann unterwegs nicht mehr. Die PCs in der Liste bleiben.")
                .setNegativeButton("Abbrechen", null)
                .setPositiveButton("Abmelden", (d, w) -> worker.execute(() -> {
                    try {
                        Tailnet.logout();
                    } catch (IOException e) {
                        toast("Hier abgemeldet. Das Gerät steht evtl. noch in der Tailscale-Verwaltung.");
                    }
                    main.post(this::poll);
                }))
                .show();
    }

    private void add(TailnetStatus.Peer p) {
        if (busy || computers == null) return;
        busy = true;
        Toast.makeText(this, "Suche " + p.name + " …", Toast.LENGTH_SHORT).show();
        ComputerManagerService.ComputerManagerBinder binder = computers;
        adder.execute(() -> {
            boolean ok = false;
            try {
                ComputerDetails d = new ComputerDetails();
                d.manualAddress = new ComputerDetails.AddressTuple(p.ip, NvHTTP.DEFAULT_HTTP_PORT);
                ok = binder.addComputerBlocking(d);
            } catch (InterruptedException e) {
                return; // screen closed
            } finally {
                main.post(() -> busy = false);
            }
            toast(ok ? p.name + " ist in der PC-Liste" : p.name + " antwortet nicht. Läuft dort Sunshine oder Apollo?");
        });
    }

    private void toast(String s) { runOnUiThread(() -> Toast.makeText(getApplicationContext(), s, Toast.LENGTH_LONG).show()); }

    // --- views ---

    private void peer(TailnetStatus.Peer p) {
        LinearLayout card = new LinearLayout(this), mid = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(12));
        card.setMinimumHeight(ui.dp(68));
        card.setBackground(ui.button(ui.base, 20));
        card.addView(ui.icon(R.drawable.deck_ic_monitor, p.online ? ui.ok : ui.sub, 24));
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(ui.dp(16), 0, 0, 0);
        mid.addView(ui.label(p.name, 16, ui.text, R.font.figtree_semibold));
        TextView line = ui.label((p.online ? "Online" : "Offline") + (p.direct ? ", direkt verbunden" : "") + " · " + p.ip
                + (p.os.isEmpty() ? "" : " · " + p.os), 13, ui.sub, R.font.figtree_medium);
        line.setPadding(0, ui.dp(5), 0, 0);
        mid.addView(line);
        card.addView(mid, DeckUi.lp(0, DeckUi.WRAP, 1));
        card.setAlpha(p.online ? 1f : 0.6f);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> add(p));
        page.addView(card, below(8));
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

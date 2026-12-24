package de.max.sessiondeck.ui;

import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.AppView;
import com.limelight.R;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.utils.CacheHelper;
import com.limelight.utils.Dialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.SpinnerDialog;
import com.limelight.utils.UiHelper;

import de.max.sessiondeck.files.FilesActivity;
import de.max.sessiondeck.power.PcSleep;
import de.max.sessiondeck.power.PowerActivity;
import de.max.sessiondeck.power.PowerConfig;
import de.max.sessiondeck.power.PowerOn;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Start screen of Artemis+: the last stream with its preview picture, earlier streams and all apps of the chosen PC.
 * Pairing and PC management stay in Artemis' PcView, the full per-app menu in AppView.
 */
public class HomeActivity extends AppCompatActivity {
    static final String PREFS = "deck_home", LAST_PC = "pc";

    DeckUi ui;
    HomeAdapter adapter;
    private RecyclerView list;
    private ImageView backdrop;
    private View dot;
    private TextView pcName, watts;
    private View sleep;
    private EditText search;
    private OnBackPressedCallback closeSearch;

    final Map<String, ComputerDetails> pcs = new LinkedHashMap<>();   // paired ones only
    ComputerDetails pc;                                               // chosen one, null = none paired
    List<NvApp> apps = new ArrayList<>();
    List<Recents.Entry> recents = new ArrayList<>();
    int running;
    private String rawApps;
    private boolean foreground, polling;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private ComputerManagerService.ComputerManagerBinder binder;
    private ComputerManagerService.ApplistPoller poller;
    private final ServiceConnection service = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            ComputerManagerService.ComputerManagerBinder local = (ComputerManagerService.ComputerManagerBinder) b;
            new Thread(() -> {
                local.waitForReady();
                runOnUiThread(() -> { if (!isDestroyed()) { binder = local; startPolling(); } });
            }).start();
        }
        @Override public void onServiceDisconnected(ComponentName n) { binder = null; polling = false; }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(null);   // everything on screen is rebuilt from the service and the files
        UiHelper.setLocale(this);
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);
        ui = new DeckUi(this);
        adapter = new HomeAdapter(this);
        build();
        fetchGlRenderer();
        closeSearch = new OnBackPressedCallback(false) { @Override public void handleOnBackPressed() { showSearch(false); } };
        getOnBackPressedDispatcher().addCallback(this, closeSearch);
        String wanted = getIntent().getStringExtra(AppView.UUID_EXTRA);
        if (wanted != null) remember(wanted);
        bindService(new Intent(this, ComputerManagerService.class), service, Service.BIND_AUTO_CREATE);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String wanted = i.getStringExtra(AppView.UUID_EXTRA);
        if (wanted == null) return;
        remember(wanted);
        if (pcs.containsKey(wanted)) choose(pcs.get(wanted));
        else { pc = null; }   // just paired: picked up by the next poll
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(ui.crust);
        FrameLayout back = new FrameLayout(this);
        backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.addView(backdrop, new FrameLayout.LayoutParams(DeckUi.MATCH, DeckUi.MATCH));
        View fade = new View(this);
        fade.setBackground(ui.fade());
        back.addView(fade, new FrameLayout.LayoutParams(DeckUi.MATCH, DeckUi.MATCH));
        root.addView(back, new FrameLayout.LayoutParams(DeckUi.MATCH, ui.dp(520)));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(header(), DeckUi.lp(DeckUi.MATCH, ui.dp(72), 0));
        list = new RecyclerView(this);
        list.setClipToPadding(false);
        list.setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(DeckNav.SPACE_DP));
        list.setItemAnimator(null);   // polling refreshes the tiles; they must not flicker
        list.setAdapter(adapter);
        page.addView(list, DeckUi.lp(DeckUi.MATCH, 0, 1));
        root.addView(page, new FrameLayout.LayoutParams(DeckUi.MATCH, DeckUi.MATCH));
        setContentView(root);
        UiHelper.notifyNewRootView(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setShouldDockBigOverlays(false);   // PiP may float above us
        DeckNav.attach(this, DeckNav.HOME, () -> showSearch(search.getVisibility() != View.VISIBLE));
        columns();
    }

    private void columns() {
        int w = widthDp(), n = Math.max(3, (w - 24) / 142);
        GridLayoutManager m = new GridLayoutManager(this, n);
        m.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int i) { return adapter.isApp(i) ? 1 : n; }
        });
        list.setLayoutManager(m);
    }

    int widthDp() { return getResources().getConfiguration().screenWidthDp; }

    @Override
    public void onConfigurationChanged(@NonNull Configuration cfg) {
        super.onConfigurationChanged(cfg);   // folding / unfolding
        String q = search.getText().toString();
        boolean open = search.getVisibility() == View.VISIBLE;
        list.setAdapter(null);
        build();
        refreshHeader();
        backdropFrom(adapter.heroPicture);
        if (open) { showSearch(true); search.setText(q); }
    }

    private View header() {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));

        LinearLayout pick = new LinearLayout(this);
        pick.setGravity(Gravity.CENTER_VERTICAL);
        pick.setPadding(ui.dp(18), 0, ui.dp(14), 0);
        pick.setBackground(ui.button(DeckUi.alpha(ui.s0, .92f), 24));
        dot = new View(this);
        pick.addView(dot, DeckUi.lp(ui.dp(10), ui.dp(10), 0));
        pcName = ui.label("", 16, ui.text, R.font.figtree_semibold);
        pcName.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        pick.addView(pcName);
        pick.addView(ui.icon(R.drawable.deck_ic_down, ui.sub, 20));
        pick.setClickable(true);
        pick.setFocusable(true);
        pick.setOnClickListener(this::pickPc);

        search = new EditText(this);
        search.setHint("Apps durchsuchen");
        search.setSingleLine(true);
        search.setTextColor(ui.text);
        search.setHintTextColor(ui.sub);
        search.setTextSize(16);
        search.setTypeface(ui.font(R.font.figtree_medium));
        search.setBackground(ui.shape(DeckUi.alpha(ui.s0, .92f), 24));
        search.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setVisibility(View.GONE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable e) { adapter.rebuild(); }
        });
        h.addView(pick, DeckUi.lp(DeckUi.WRAP, ui.dp(48), 0));
        watts = ui.label("", 15, ui.text, R.font.figtree_semibold);
        watts.setGravity(Gravity.CENTER);
        watts.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        watts.setBackground(ui.button(DeckUi.alpha(ui.s0, .92f), 24));
        watts.setOnClickListener(v -> openPower());
        LinearLayout.LayoutParams wp = DeckUi.lp(DeckUi.WRAP, ui.dp(48), 0);
        wp.setMarginStart(ui.dp(8));
        h.addView(watts, wp);
        View gap = new View(this);
        h.addView(gap, DeckUi.lp(0, 1, 1));
        sleep = ui.round(R.drawable.deck_ic_moon, "PC schlafen legen", DeckUi.alpha(ui.s0, .92f), ui.text);
        sleep.setOnClickListener(v -> askSleep());
        h.addView(sleep);
        h.addView(search, DeckUi.lp(0, ui.dp(48), 1));
        search.setTag(gap);   // both take the free width, never at once
        return h;
    }

    String query() { return search.getVisibility() == View.VISIBLE ? search.getText().toString().trim() : ""; }

    private void showSearch(boolean on) {
        ((View) pcName.getParent()).setVisibility(on ? View.GONE : View.VISIBLE);
        search.setVisibility(on ? View.VISIBLE : View.GONE);
        ((View) search.getTag()).setVisibility(on ? View.GONE : View.VISIBLE);
        refreshHeader();
        closeSearch.setEnabled(on);
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (on) { search.requestFocus(); im.showSoftInput(search, 0); }
        else { im.hideSoftInputFromWindow(search.getWindowToken(), 0); search.setText(""); }
        adapter.rebuild();
    }

    // ---- PCs -------------------------------------------------------------------------------------------------

    static boolean paired(ComputerDetails d) { return d.pairState == PairingManager.PairState.PAIRED || (d.serverCert != null && d.state != ComputerDetails.State.ONLINE); }

    boolean online() { return pc != null && pc.state == ComputerDetails.State.ONLINE && pc.activeAddress != null; }

    private void remember(String uuid) { getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(LAST_PC, uuid).apply(); }

    private void pickPc(View anchor) {
        if (pcs.isEmpty()) { DeckNav.open(this, DeckNav.PCS); return; }
        PopupMenu m = new PopupMenu(this, anchor);
        List<ComputerDetails> all = new ArrayList<>(pcs.values());
        for (int i = 0; i < all.size(); i++) m.getMenu().add(0, i, i, all.get(i).name);
        m.getMenu().add(0, all.size(), all.size(), "PCs verwalten …");
        final int files = all.size() + 1;
        if (online() && !pc.nvidiaServer) m.getMenu().add(0, files, files, "Dateien übertragen");
        m.getMenu().add(0, files + 1, files + 1, "Ein- und ausschalten …");
        m.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == all.size()) DeckNav.open(this, DeckNav.PCS);
            else if (it.getItemId() == files) { if (pc != null) FilesActivity.open(this, pc); }
            else if (it.getItemId() == files + 1) openPower();
            else choose(all.get(it.getItemId()));
            return true;
        });
        m.show();
    }

    private void choose(ComputerDetails d) {
        boolean other = pc == null || !pc.uuid.equals(d.uuid);
        pc = d;
        running = d.runningGameId;
        if (other) {
            closeWaking();
            draw = null;
            remember(d.uuid);
            rawApps = null;
            apps = new ArrayList<>();
            adapter.newLoader(d, binder == null ? "" : binder.getUniqueId());
            recents = Recents.of(this, d.uuid);
            stopPoller();
            final String uuid = d.uuid;
            io.execute(() -> {
                String raw;
                try { raw = CacheHelper.readInputStreamToString(CacheHelper.openCacheFileForInput(getCacheDir(), "applist", uuid)); }
                catch (IOException e) { return; }   // never loaded yet, the poller brings it
                runOnUiThread(() -> { if (rawApps == null && pc != null && pc.uuid.equals(uuid)) setApps(raw); });
            });
            loadPictures();
            startPoller();
        }
        refreshHeader();
        adapter.rebuild();
    }

    private void update(ComputerDetails d) {
        if (!foreground) return;
        if (paired(d)) pcs.put(d.uuid, d); else pcs.remove(d.uuid);
        if (pc != null && pc.uuid.equals(d.uuid)) {
            if (!pcs.containsKey(d.uuid)) pc = null;   // unpaired meanwhile
            else {
                boolean changed = running != d.runningGameId || pc != d || shownState != d.state;
                pc = d;
                running = d.runningGameId;
                if (d.rawAppList != null && !d.rawAppList.equals(rawApps)) setApps(d.rawAppList);
                else if (changed) adapter.rebuild();
                refreshHeader();
                if (waking != null && online()) awake();
                return;
            }
        }
        if (pc == null) {
            String last = getSharedPreferences(PREFS, MODE_PRIVATE).getString(LAST_PC, null);
            ComputerDetails next = last != null ? pcs.get(last) : null;
            if (next == null && !pcs.isEmpty() && (last == null || !waitingFor(last))) next = pcs.values().iterator().next();
            if (next != null) choose(next); else { refreshHeader(); adapter.rebuild(); }
        }
    }

    /** The chosen PC is known to Artemis but its first report is still on the way. */
    private boolean waitingFor(String uuid) {
        ComputerDetails d = binder == null ? null : binder.getComputer(uuid);
        return d != null && paired(d);
    }

    private ComputerDetails.State shownState;

    private void refreshHeader() {
        shownState = pc == null ? null : pc.state;
        pcName.setText(pc == null ? "PC verbinden" : pc.name);
        dot.setBackground(ui.shape(online() ? ui.ok : pc != null && pc.state == ComputerDetails.State.OFFLINE ? ui.danger : ui.sub, 5));
        boolean open = search.getVisibility() != View.VISIBLE;
        sleep.setVisibility(open && online() && !pc.nvidiaServer ? View.VISIBLE : View.GONE);
        watts.setVisibility(open && draw != null ? View.VISIBLE : View.GONE);
        watts.setText(draw);
        pcName.setMaxWidth(ui.dp(Math.min(360, widthDp() - 120 - (sleep.getVisibility() == View.VISIBLE ? 56 : 0) - (draw != null ? 94 : 0))));
        watts.setContentDescription("Verbrauch " + draw);
    }

    private void setApps(String raw) {
        try {
            List<NvApp> all = NvHTTP.getAppListByReader(new StringReader(raw));
            Set<String> hidden = getSharedPreferences(AppView.HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE).getStringSet(pc.uuid, new HashSet<>());
            List<NvApp> l = new ArrayList<>();
            for (NvApp a : all) if (!hidden.contains(String.valueOf(a.getAppId()))) l.add(a);
            Collections.sort(l, (a, b) -> a.getAppIndex() != b.getAppIndex() ? Integer.compare(a.getAppIndex(), b.getAppIndex()) : a.getAppName().compareToIgnoreCase(b.getAppName()));
            rawApps = raw;
            apps = l;
            adapter.rebuild();
        } catch (Exception e) { android.util.Log.w("DeckHome", "app list", e); }   // damaged cache: the next poll replaces it
    }

    private void startPolling() {
        if (binder == null || polling || !foreground) return;
        polling = true;
        binder.startPolling(d -> runOnUiThread(() -> update(d)));
        startPoller();
        refreshHeader();
        adapter.rebuild();
    }

    private void startPoller() {
        if (binder == null || pc == null || !foreground) return;
        if (poller == null) {
            ComputerDetails live = binder.getComputer(pc.uuid);
            if (live == null) return;
            poller = binder.createAppListPoller(live);
        }
        poller.start();
    }

    private void stopPoller() { if (poller != null) { poller.stop(); poller = null; } }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        UiHelper.showDecoderCrashDialog(this);
        if (!StreamPreview.enabled(this)) io.execute(() -> StreamPreview.clear(this));
        StreamPreview.onSaved = this::loadPictures;
        if (pc != null) {
            recents = Recents.of(this, pc.uuid);
            String raw = rawApps;
            if (raw != null) setApps(raw);   // hidden apps may have changed in AppView
        }
        loadPictures();
        startPolling();
        ticker.post(drawTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        foreground = false;
        ticker.removeCallbacks(drawTick);
        StreamPreview.onSaved = null;
        stopPoller();
        if (binder != null && polling) binder.stopPolling();
        polling = false;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (waking != null && wakeFailed) closeWaking();
        Dialog.closeDialogs();
        SpinnerDialog.closeDialogs(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        closeWaking();
        meter.shutdown();
        unbindService(service);
        adapter.release();
        io.shutdown();
    }

    // ---- pictures --------------------------------------------------------------------------------------------

    private void loadPictures() {
        if (pc == null || io.isShutdown()) return;
        final String uuid = pc.uuid;
        final List<Recents.Entry> l = recents;
        io.execute(() -> {
            Map<Integer, Bitmap> m = new java.util.HashMap<>();
            for (Recents.Entry e : l) { Bitmap b = StreamPreview.load(StreamPreview.file(this, e.pc, e.appId)); if (b != null) m.put(e.appId, b); }
            Bitmap first = l.isEmpty() ? null : m.get(l.get(0).appId);
            Bitmap soft = first == null ? null : DeckUi.blur(first);
            runOnUiThread(() -> {
                if (pc == null || !pc.uuid.equals(uuid)) return;
                adapter.pictures = m;
                adapter.heroPicture = soft;
                backdropFrom(soft);
                adapter.rebuild();
            });
        });
    }

    private void backdropFrom(Bitmap soft) { backdrop.setImageBitmap(soft); }

    // ---- actions ---------------------------------------------------------------------------------------------

    void launch(NvApp app) { launch(app, PreferenceConfiguration.readPreferences(this).useVirtualDisplay); }

    void launch(NvApp app, boolean vdisplay) {
        if (pc == null) return;
        if (!online()) { powerOn(() -> launch(app, vdisplay)); return; }
        if (binder == null) return;
        final ComputerDetails d = pc;
        Runnable start = () -> ServerHelper.doStart(this, app, d, binder, vdisplay);
        Runnable ask = running != 0 && running != app.getAppId() ? () -> UiHelper.displayQuitConfirmationDialog(this, start, null) : start;
        if (vdisplay && !(d.vDisplaySupported && d.vDisplayDriverReady)) UiHelper.displayVdisplayConfirmationDialog(this, d, ask, null);
        else ask.run();
    }

    void quit(NvApp app) {
        if (!online() || binder == null) return;
        UiHelper.displayQuitConfirmationDialog(this, () -> ServerHelper.doQuit(this, pc, app, binder, () -> { if (poller != null) poller.pollNow(); }), null);
    }

    // ---- power -----------------------------------------------------------------------------------------------

    private PowerOn waking;               // null = nobody is waiting for the PC
    private AlertDialog wakeDialog;
    private Runnable afterWake;           // null = only switch it on
    private boolean wakeFailed;
    private String draw;                  // power draw, null = not set up or unknown
    private final ExecutorService meter = Executors.newSingleThreadExecutor();   // may wait for a dead address, so not on io
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable drawTick = this::readDraw;

    void wake() { if (pc != null) powerOn(null); }

    /** Wakes the PC or switches its plug on and goes on as soon as polling sees it online. */
    private void powerOn(Runnable then) {
        closeWaking();
        afterWake = then;
        wakeFailed = false;
        AlertDialog d = new AlertDialog.Builder(this).setTitle(pc.name + " wird eingeschaltet").setMessage("PC wird geweckt …")
                .setNegativeButton("Abbrechen", null)
                .setNeutralButton("Einrichten", (x, w) -> openPower())
                .setPositiveButton("Nochmal", (x, w) -> powerOn(then)).create();
        d.setCanceledOnTouchOutside(false);
        d.setOnDismissListener(x -> { if (wakeDialog == d) closeWaking(); });
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.GONE);
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(View.GONE);
        wakeDialog = d;
        waking = PowerOn.start(this, pc, new PowerOn.Listener() {
            @Override public void status(String s) { runOnUiThread(() -> { if (wakeDialog == d) d.setMessage(s); }); }
            @Override public void failed(String s) {
                runOnUiThread(() -> {
                    if (wakeDialog != d) return;
                    if (!foreground) { closeWaking(); return; }
                    wakeFailed = true;   // stays open: a slow PC may still turn up
                    d.setMessage(s);
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.VISIBLE);
                    d.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void awake() {
        Runnable then = afterWake;
        closeWaking();
        if (then != null) then.run(); else toast("Der PC ist an");
    }

    private void closeWaking() {
        AlertDialog d = wakeDialog;
        if (waking != null) waking.stop();
        waking = null;
        wakeDialog = null;
        afterWake = null;
        if (d != null) d.dismiss();
    }

    private void askSleep() {
        if (!online()) return;
        final ComputerDetails d = pc;
        final boolean busy = running != 0;
        new AlertDialog.Builder(this).setTitle(d.name + " schlafen legen?")
                .setMessage(busy ? "Auf dem PC läuft noch etwas. Es wird vorher beendet, nicht Gespeichertes geht verloren." : null)
                .setNegativeButton("Abbrechen", null)
                .setPositiveButton("Schlafen", (x, w) -> PcSleep.start(this, d.uuid, d.activeAddress, busy ? NvHTTP::quitApp : null)).show();
    }

    private void openPower() { startActivity(new Intent(this, PowerActivity.class)); }

    private void readDraw() {
        ticker.removeCallbacks(drawTick);
        final String uuid = pc == null ? null : pc.uuid;
        meter.execute(() -> {
            final String w = PowerConfig.watts(this, uuid);
            runOnUiThread(() -> {
                if (!foreground || isDestroyed()) return;
                if (pc != null && pc.uuid.equals(uuid)) { draw = w; refreshHeader(); }
                ticker.removeCallbacks(drawTick);
                ticker.postDelayed(drawTick, pc != null && !pc.uuid.equals(uuid) ? 0 : 5000);   // the PC was only chosen meanwhile
            });
        });
    }

    void appMenu(View anchor, NvApp app, boolean recent) {
        PopupMenu m = new PopupMenu(this, anchor);
        boolean vd = PreferenceConfiguration.readPreferences(this).useVirtualDisplay, on = running != 0 && running == app.getAppId();
        m.getMenu().add(0, 1, 1, on ? "Fortsetzen" : "Starten");
        if (!on) m.getMenu().add(0, 2, 2, vd ? "Auf dem Hauptbildschirm starten" : "Auf virtuellem Bildschirm starten");
        if (on) m.getMenu().add(0, 3, 3, "Auf dem PC beenden");
        if (recent) m.getMenu().add(0, 4, 4, "Aus „Zuletzt gestreamt“ entfernen");
        m.getMenu().add(0, 5, 5, "Alle Optionen …");
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1: launch(app); break;
                case 2: launch(app, !vd); break;
                case 3: quit(app); break;
                case 4:
                    Recents.remove(this, pc.uuid, app.getAppId());
                    StreamPreview.delete(this, pc.uuid, app.getAppId());
                    recents = Recents.of(this, pc.uuid);
                    loadPictures();
                    break;
                case 5: allApps(); break;
            }
            return true;
        });
        m.show();
    }

    /** Artemis' own app list: hide apps, shortcuts, launcher files. */
    void allApps() {
        if (pc == null) return;
        if (!online()) { toast("Der PC ist nicht erreichbar"); return; }
        startActivity(new Intent(this, AppView.class).putExtra(AppView.NAME_EXTRA, pc.name).putExtra(AppView.UUID_EXTRA, pc.uuid).putExtra(AppView.SHOW_HIDDEN_APPS_EXTRA, true));
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    /** Artemis picks decoder workarounds by GPU name. PcView used to fetch it on the first start; now this is the first screen. */
    private void fetchGlRenderer() {
        final GlPreferences gl = GlPreferences.readPreferences(this);
        if (Build.FINGERPRINT.equals(gl.savedFingerprint) && !gl.glRenderer.isEmpty()) return;
        final GLSurfaceView v = new GLSurfaceView(this);
        v.setRenderer(new GLSurfaceView.Renderer() {
            @Override public void onSurfaceCreated(GL10 g, EGLConfig c) {
                String name = g.glGetString(GL10.GL_RENDERER);
                runOnUiThread(() -> {
                    if (name != null) { gl.glRenderer = name; gl.savedFingerprint = Build.FINGERPRINT; gl.writePreferences(); }
                    if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
                });
            }
            @Override public void onSurfaceChanged(GL10 g, int w, int h) { }
            @Override public void onDrawFrame(GL10 g) { }
        });
        addContentView(v, new ViewGroup.LayoutParams(1, 1));
    }
}

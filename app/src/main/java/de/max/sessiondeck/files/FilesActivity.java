package de.max.sessiondeck.files;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;

import de.max.sessiondeck.ui.DeckUi;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Dateien": sends files from the phone to a folder of the PC and fetches files from there.
 * Opened from the stream menu, from a PC's menu in the PC list, or by sharing files to the app.
 */
public final class FilesActivity extends Activity {
    static final int PICK = 1, SHORT = 3;          // SHORT: transfers per direction before "Mehr anzeigen"
    static final String PREFS = "deck_files", LAST_PC = "pc", PC = "deck.pc", HOST = "deck.host", PORT = "deck.port";

    /** From the PC list. */
    public static void open(Context ctx, ComputerDetails d) { open(ctx, d.uuid, d.activeAddress); }

    /** From a stream, with the Game's own start intent. */
    public static void open(Context ctx, Intent game) {
        String host = game.getStringExtra(Game.EXTRA_HOST);
        open(ctx, game.getStringExtra(Game.EXTRA_PC_UUID),
                host == null ? null : new ComputerDetails.AddressTuple(host, game.getIntExtra(Game.EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT)));
    }

    static void open(Context ctx, String uuid, ComputerDetails.AddressTuple address) {
        Intent i = new Intent(ctx, FilesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(PC, uuid);
        if (address != null) i.putExtra(HOST, address.address).putExtra(PORT, address.port);
        ctx.startActivity(i);
    }

    final ExecutorService io = Executors.newSingleThreadExecutor();
    final List<Object> rows = new ArrayList<>();   // String = heading, Transfers.Item, PcFiles.Entry, Note
    List<ComputerDetails> pcs = Collections.emptyList();
    String pc;                                     // uuid
    ComputerDetails.AddressTuple address;
    String place, dir = "";                        // where the user is, see PcFiles.Folder
    PcFiles.Folder folder;                         // null while loading or after an error
    String error;
    int loads;                                     // only the newest load may show its result
    int doneUploads = -1;                          // reload the list when a file has arrived there
    final Runnable onTransfers = this::transfersChanged;
    boolean isAllSent, isAllFetched;               // "Mehr anzeigen" tapped
    DeckUi ui;
    TextView title;
    View sendButton;
    Adapter adapter;

    static final class Note { final String text; final Runnable tap; Note(String text, Runnable tap) { this.text = text; this.tap = tap; } }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DeckUi(this);
        build();
        pcs = PcFiles.pairedPcs(this);
        String wanted = getIntent().getStringExtra(PC);
        if (wanted == null) wanted = getSharedPreferences(PREFS, MODE_PRIVATE).getString(LAST_PC, null);
        for (ComputerDetails d : pcs) if (d.uuid.equalsIgnoreCase(wanted)) pc = d.uuid;
        if (pc == null && !pcs.isEmpty()) pc = pcs.get(0).uuid;
        if (getIntent().hasExtra(HOST)) {
            try { address = new ComputerDetails.AddressTuple(getIntent().getStringExtra(HOST), getIntent().getIntExtra(PORT, NvHTTP.DEFAULT_HTTP_PORT)); }
            catch (IllegalArgumentException ignored) { }   // only a hint
        }
        load();
        boolean isFresh = state == null && (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0;
        List<Uri> shared = sharedFiles(getIntent());
        if (isFresh && !shared.isEmpty() && pc != null) askShare(shared);
    }

    @Override protected void onStart() { super.onStart(); Transfers.listen(onTransfers); transfersChanged(); }
    @Override protected void onStop() { Transfers.unlisten(onTransfers); super.onStop(); }
    @Override protected void onDestroy() { io.shutdown(); super.onDestroy(); }

    ComputerDetails current() { for (ComputerDetails d : pcs) if (d.uuid.equals(pc)) return d; return null; }

    void choose(String uuid) {
        if (!uuid.equals(pc)) { pc = uuid; address = null; place = null; dir = ""; }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(LAST_PC, uuid).apply();
        load();
    }

    void load() {
        folder = null;
        error = null;
        final int me = ++loads;
        ComputerDetails d = current();
        title.setText(d == null ? "Dateien" : d.name + (pcs.size() > 1 ? "  ▾" : ""));
        if (d == null) { error = "Noch kein PC gekoppelt. Erst in der PC-Liste einen PC koppeln."; show(); return; }
        show();
        final String uuid = pc, at = place, below = dir;
        final ComputerDetails.AddressTuple hint = address;
        io.execute(() -> {
            PcFiles.Folder f = new PcFiles.Folder();
            f.place = at;
            f.dir = below;
            String e = null;
            boolean isGone = false;
            try { PcFiles.connect(this, uuid, hint, f); }
            catch (IOException x) { e = x.getMessage(); isGone = at != null && x instanceof PcFiles.Refused; }
            final String err = e;
            final boolean lost = isGone;
            runOnUiThread(() -> {
                if (me != loads || isDestroyed()) return;
                folder = err == null ? f : null;
                error = err;
                if (err == null) place = f.place;
                else if (lost) { place = null; dir = ""; }   // "Nochmal versuchen" starts over at the first folder
                show();
            });
        });
    }

    void transfersChanged() {
        int n = 0;
        for (Transfers.Item i : Transfers.all()) if (i.isUpload && i.state == Transfers.State.DONE && i.pc.equals(pc)) n++;
        boolean hasNew = doneUploads >= 0 && n > doneUploads;
        doneUploads = n;
        if (hasNew && folder != null) refresh(); else show();
    }

    // like load(), but the old list stays visible meanwhile
    void refresh() {
        PcFiles.Folder old = folder;
        load();
        folder = old;
        show();
    }

    void show() {
        rows.clear();
        addTransfers("Zum PC", Transfers.sorted(true), isAllSent, () -> { isAllSent = !isAllSent; show(); });
        addTransfers("Aufs Handy", Transfers.sorted(false), isAllFetched, () -> { isAllFetched = !isAllFetched; show(); });
        // only the list, never the files
        for (Transfers.Item i : Transfers.all()) if (!i.isOpen()) { rows.add(new Note("Verlauf löschen", this::clearHistory)); break; }
        rows.add("Dateien auf dem PC");
        if (error != null) {
            rows.add(new Note(error, null));
            if (pc != null) rows.add(new Note("Nochmal versuchen", this::load));
        } else if (folder == null) {
            rows.add(new Note("Verbinde …", null));
        } else {
            rows.add(new Note(folder.path + (folder.free < 0 ? "" : "\n" + FileNames.size(folder.free) + " frei")
                    + (folder.mayUpload ? "" : "\nIn diesen Ordner darf das Handy nichts senden. Das stellst du in Rubylight unter Geräte um."), null));
            if (!dir.isEmpty()) rows.add(new Note("Eine Ebene höher", this::up));
            else if (folder.places.size() > 1) rows.add(new Note("Anderer Ordner …", this::choosePlace));
            if (!folder.mayDownload) rows.add(new Note("Holen ist auf dem PC für dieses Handy nicht erlaubt.", null));
            else if (folder.files.isEmpty()) rows.add(new Note("Hier liegt noch nichts. Was du auf dem PC hineinlegst, kannst du hier holen.", null));
            rows.addAll(folder.files);
        }
        boolean canSend = folder != null && folder.mayUpload;
        sendButton.setEnabled(canSend);
        sendButton.setAlpha(canSend ? 1f : 0.4f);
        adapter.notifyDataSetChanged();
    }

    void addTransfers(String heading, List<Transfers.Item> l, boolean isAll, Runnable toggle) {
        if (l.isEmpty()) return;
        rows.add(heading);
        rows.addAll(isAll ? l : l.subList(0, Math.min(SHORT, l.size())));
        if (l.size() > SHORT) rows.add(new Note(isAll ? "Weniger anzeigen" : "Mehr anzeigen (" + (l.size() - SHORT) + ")", toggle));
    }

    void clearHistory() {
        isAllSent = isAllFetched = false;
        Transfers.clearFinished();
    }

    // ---- sending ----

    void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, PICK); }
        catch (ActivityNotFoundException e) { toast("Auf diesem Gerät fehlt die Dateiauswahl."); }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK && result == RESULT_OK && data != null) send(uris(data.getClipData(), data.getData()));
    }

    void go(String newPlace, String newDir) { place = newPlace; dir = newDir; load(); }

    void up() { go(place, dir.contains("/") ? dir.substring(0, dir.lastIndexOf('/')) : ""); }

    void choosePlace() {
        List<PcFiles.Place> l = folder.places;
        String[] n = new String[l.size()];
        for (int i = 0; i < n.length; i++) n[i] = l.get(i).name + (l.get(i).mayUpload ? "" : " (nur lesen)");
        new AlertDialog.Builder(this).setTitle("Ordner auf dem PC").setItems(n, (d, w) -> go(l.get(w).id, "")).show();
    }

    @Override public void onBackPressed() { if (dir.isEmpty()) super.onBackPressed(); else up(); }

    void send(List<Uri> uris) {
        askForNotifications();
        final String uuid = pc;
        final ComputerDetails.AddressTuple hint = address;
        // shared to the app before the folder is known, or while a read-only one is open: the first that takes files
        boolean isHere = folder != null && folder.mayUpload;
        final String to = isHere ? folder.place : null, below = isHere ? folder.dir : "";
        final Context app = getApplicationContext();
        io.execute(() -> TransferService.upload(app, uuid, hint, to, below, uris));
    }

    static List<Uri> uris(ClipData clip, Uri single) {
        List<Uri> l = new ArrayList<>();
        for (int i = 0; clip != null && i < clip.getItemCount(); i++) add(l, clip.getItemAt(i).getUri());
        if (l.isEmpty()) add(l, single);
        return l;
    }

    // only content: uris; a file: path from another app could point into our own private storage
    static void add(List<Uri> l, Uri u) { if (u != null && "content".equals(u.getScheme()) && !l.contains(u)) l.add(u); }

    List<Uri> sharedFiles(Intent i) {
        List<Uri> l = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(i.getAction())) add(l, i.getParcelableExtra(Intent.EXTRA_STREAM));
        if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            ArrayList<Uri> many = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) for (Uri u : many) add(l, u);
        }
        // same reason: nobody may have our own provider hand out private files
        List<Uri> foreign = new ArrayList<>();
        for (Uri u : l) if (u.getAuthority() == null || !u.getAuthority().contains(getPackageName())) foreign.add(u);
        return foreign;
    }

    // always asks: any app can start this screen, only the user may send
    void askShare(List<Uri> files) {
        String what = files.size() == 1 ? "1 Datei" : files.size() + " Dateien";
        AlertDialog.Builder b = new AlertDialog.Builder(this).setNegativeButton("Abbrechen", (d, w) -> finish()).setOnCancelListener(d -> finish());
        if (pcs.size() == 1) b.setTitle(what + " an " + pcs.get(0).name + " senden?").setPositiveButton("Senden", (d, w) -> send(files));
        else b.setTitle(what + " senden an").setItems(names(), (d, w) -> { choose(pcs.get(w).uuid); send(files); });
        b.show();
    }

    String[] names() {
        String[] n = new String[pcs.size()];
        for (int i = 0; i < n.length; i++) n[i] = pcs.get(i).name;
        return n;
    }

    void askForNotifications() {   // for the progress in the notification bar; the transfer works without
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
            if (p.getBoolean("asked", false)) return;
            p.edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
    }

    // ---- taps ----

    void tap(Object row) {
        if (row instanceof Note && ((Note) row).tap != null) ((Note) row).tap.run();
        if (row instanceof PcFiles.Entry) {
            PcFiles.Entry e = (PcFiles.Entry) row;
            if (folder == null) return;
            if (e.isDir) { go(folder.place, PcFiles.join(folder.dir, e.name)); return; }
            for (Transfers.Item i : Transfers.all())
                if (!i.isUpload && i.isOpen() && i.name.equals(e.name) && i.pc.equals(pc) && i.dir.equals(folder.dir) && folder.place.equals(i.place)) { toast("Wird schon geholt."); return; }
            askForNotifications();
            TransferService.download(this, pc, address, folder.place, folder.dir, e);
        }
        if (row instanceof Transfers.Item) {
            Transfers.Item i = (Transfers.Item) row;
            if (i.isOpen()) Transfers.cancel(i);
            else if (i.state != Transfers.State.DONE) TransferService.retry(this, i);
            else if (i.result != null) view(i);
        }
    }

    void view(Transfers.Item i) {
        try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(i.result, getContentResolver().getType(i.result)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
        catch (ActivityNotFoundException | SecurityException e) { toast("Keine App kann diese Datei öffnen. Sie liegt in Downloads/" + TransferService.PHONE_FOLDER + "."); }
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ---- look ----

    void build() {
        getWindow().setStatusBarColor(ui.crust);
        getWindow().setNavigationBarColor(ui.crust);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.crust);
        root.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), 0);
        root.setFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(ui.dp(16) + in.getSystemWindowInsetLeft(), ui.dp(12) + in.getSystemWindowInsetTop(), ui.dp(16) + in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        View back = ui.round(R.drawable.deck_ic_left, "Zurück", ui.s0, ui.text);
        back.setOnClickListener(v -> onBackPressed());
        head.addView(back);
        title = ui.label("", 22, ui.text, R.font.figtree_semibold);
        title.setPadding(ui.dp(14), ui.dp(12), ui.dp(8), ui.dp(12));
        title.setOnClickListener(v -> { if (pcs.size() > 1) new AlertDialog.Builder(this).setTitle("PC").setItems(names(), (d, w) -> choose(pcs.get(w).uuid)).show(); });
        head.addView(title, DeckUi.lp(0, DeckUi.WRAP, 1));
        View again = ui.round(R.drawable.deck_ic_refresh, "Neu laden", ui.s0, ui.text);
        again.setOnClickListener(v -> load());
        head.addView(again);
        root.addView(head);

        sendButton = ui.pill(R.drawable.deck_ic_arrow_up, "Dateien vom Handy senden", ui.action, Color.WHITE);
        sendButton.setOnClickListener(v -> pick());
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.MATCH, ui.dp(52), 0);
        lp.setMargins(0, ui.dp(14), 0, ui.dp(6));
        root.addView(sendButton, lp);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, ui.dp(24));
        list.setSelector(android.R.color.transparent);   // the rows show focus themselves
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> { if (pos < rows.size()) tap(rows.get(pos)); });
        root.addView(list, DeckUi.lp(DeckUi.MATCH, 0, 1));
        setContentView(root);
    }

    TextView text(int sp, int color, int font) {
        TextView t = ui.label("", sp, color, font);
        t.setMaxLines(Integer.MAX_VALUE);   // errors and paths may need several lines
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    StateListDrawable tile() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, ring(ui.s1, ui.s1));
        s.addState(new int[]{android.R.attr.state_focused}, ring(ui.base, ui.text));
        s.addState(new int[]{android.R.attr.state_selected}, ring(ui.base, ui.text));
        s.addState(new int[]{}, ring(ui.base, ui.base));
        return s;
    }

    GradientDrawable ring(int fill, int stroke) {
        GradientDrawable d = ui.shape(fill, 20);
        d.setStroke(ui.dp(2), stroke);
        return d;
    }

    /** One line of a transfer: what happens, and what a tap does. */
    static String status(Transfers.Item i) {
        switch (i.state) {
            case WAITING: return "Wartet · Tippen bricht ab";
            case RUNNING: return i.size <= 0 ? "Wird vorbereitet …" : i.percent() + " % · " + FileNames.size(i.done) + " von " + FileNames.size(i.size) + " · Tippen bricht ab";
            case DONE: return i.isUpload ? "Auf dem PC · " + FileNames.size(i.size) : "In Downloads/" + TransferService.PHONE_FOLDER + (i.result == null ? "" : " · Tippen öffnet");
            case CANCELLED: return "Abgebrochen · Tippen versucht es nochmal";
            default: return i.error + " Tippen versucht es nochmal.";
        }
    }

    final class Adapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int p) { Object o = rows.get(p); return o instanceof String ? 0 : o instanceof Note ? 1 : 2; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int p) {
            Object o = rows.get(p);
            return !(o instanceof String) && !(o instanceof Note && ((Note) o).tap == null);
        }

        @Override
        public View getView(int p, View old, ViewGroup parent) {
            Object o = rows.get(p);
            if (o instanceof String) {
                TextView t = old != null ? (TextView) old : text(15, ui.text, R.font.figtree_semibold);
                t.setPadding(ui.dp(4), ui.dp(18), 0, ui.dp(6));
                t.setText((String) o);
                return t;
            }
            if (o instanceof Note) {
                TextView t = old != null ? (TextView) old : text(14, ui.sub, R.font.figtree_medium);
                t.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(10));
                t.setTextColor(((Note) o).tap != null ? ui.accent : ui.sub);
                t.setText(((Note) o).text);
                return t;
            }
            LinearLayout row = old != null ? (LinearLayout) old : row();
            LinearLayout card = (LinearLayout) row.getChildAt(0), mid = (LinearLayout) card.getChildAt(1);
            ImageView icon = (ImageView) card.getChildAt(0);
            TextView name = (TextView) mid.getChildAt(0), line = (TextView) mid.getChildAt(1);
            int color = ui.sub;
            if (o instanceof PcFiles.Entry) {
                PcFiles.Entry e = (PcFiles.Entry) o;
                icon(icon, e.isDir ? R.drawable.deck_ic_folder : R.drawable.deck_ic_arrow_down, ui.accent);
                name.setText(e.name);
                line.setText(e.isDir ? "Ordner" : FileNames.size(e.size) + " · " + DateUtils.getRelativeTimeSpanString(e.modified, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));
            } else {
                Transfers.Item i = (Transfers.Item) o;
                boolean isDone = i.state == Transfers.State.DONE, isFailed = i.state == Transfers.State.FAILED;
                icon(icon, isDone ? R.drawable.deck_ic_check : isFailed ? R.drawable.deck_ic_alert : i.isUpload ? R.drawable.deck_ic_arrow_up : R.drawable.deck_ic_arrow_down,
                        isDone ? ui.ok : isFailed ? ui.danger : ui.accent);
                name.setText(i.name);
                line.setText(status(i));
                if (isFailed) color = ui.danger;
            }
            line.setTextColor(color);
            return row;
        }

        void icon(ImageView v, int res, int color) {
            v.setImageResource(res);
            v.setImageTintList(ColorStateList.valueOf(color));
        }

        LinearLayout row() {
            LinearLayout row = new LinearLayout(FilesActivity.this), card = new LinearLayout(FilesActivity.this), mid = new LinearLayout(FilesActivity.this);
            row.setPadding(0, ui.dp(3), 0, ui.dp(3));
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(12));
            card.setMinimumHeight(ui.dp(68));
            card.setBackground(tile());
            card.addView(ui.icon(R.drawable.deck_ic_arrow_down, ui.accent, 24));
            mid.setOrientation(LinearLayout.VERTICAL);
            mid.setPadding(ui.dp(16), 0, 0, 0);
            TextView name = ui.label("", 16, ui.text, R.font.figtree_semibold);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            mid.addView(name);
            TextView line = text(13, ui.sub, R.font.figtree_medium);
            line.setPadding(0, ui.dp(4), 0, 0);
            mid.addView(line);
            card.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return row;
        }
    }
}

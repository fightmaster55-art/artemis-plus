package de.max.sessiondeck.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.R;
import com.limelight.grid.assets.CachedAppAssetLoader;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.grid.assets.MemoryAssetLoader;
import com.limelight.grid.assets.NetworkAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Rows of the home screen: notice, last stream, earlier streams, section titles, app tiles. */
final class HomeAdapter extends RecyclerView.Adapter<HomeAdapter.Row> {
    private static final int NOTICE = 0, HERO = 1, EARLIER = 2, TITLE = 3, APP = 4;

    static final class Row extends RecyclerView.ViewHolder {
        // app tiles only
        ImageView art; TextView name, run; TextView artName;
        Row(View v) { super(v); }
    }

    private static final class Item {
        final int type; final Object data;
        Item(int type, Object data) { this.type = type; this.data = data; }
    }

    private final HomeActivity a;
    private final DeckUi ui;
    private List<Item> items = new ArrayList<>();
    private CachedAppAssetLoader loader;
    Map<Integer, Bitmap> pictures = new HashMap<>();   // app id -> last picture
    Bitmap heroPicture;                                // blurred, behind the page

    HomeAdapter(HomeActivity a) { this.a = a; this.ui = new DeckUi(a); }

    void newLoader(ComputerDetails pc, String uniqueId) {
        release();
        pictures = new HashMap<>();
        double divisor = Math.max(1.0, 300.0 / ui.dp(150));   // box art is 300 px wide
        loader = new CachedAppAssetLoader(pc, divisor, new NetworkAssetLoader(a, uniqueId), new MemoryAssetLoader(), new DiskAssetLoader(a),
                noArt());
    }

    /** For apps without box art: our own dark tile instead of Artemis' grey one. */
    private Bitmap noArt() {
        Bitmap b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.drawColor(ui.s0);
        Drawable d = ContextCompat.getDrawable(a, R.drawable.deck_ic_app).mutate();
        d.setTint(ui.sub);
        d.setBounds(100, 150, 200, 250);
        d.draw(k);
        return b;
    }

    void release() {
        if (loader == null) return;
        loader.cancelForegroundLoads();
        loader.cancelBackgroundLoads();
        loader.freeCacheMemory();
    }

    void rebuild() {
        List<Item> l = new ArrayList<>();
        String q = a.query().toLowerCase(Locale.ROOT);
        if (a.pc == null) l.add(new Item(NOTICE, "none"));
        else {
            boolean offline = a.pc.state == ComputerDetails.State.OFFLINE;
            if (offline) l.add(new Item(NOTICE, "offline"));
            if (q.isEmpty() && !a.recents.isEmpty()) {
                l.add(new Item(HERO, a.recents.get(0)));
                if (a.recents.size() > 1) {
                    l.add(new Item(TITLE, "Frühere Streams"));
                    l.add(new Item(EARLIER, a.recents.subList(1, a.recents.size())));
                }
            }
            List<NvApp> hits = new ArrayList<>();
            for (NvApp x : a.apps) if (x.getAppName().toLowerCase(Locale.ROOT).contains(q)) hits.add(x);
            if (!offline || !a.apps.isEmpty()) l.add(new Item(TITLE, !q.isEmpty() && hits.isEmpty() ? "Keine App gefunden" : a.apps.isEmpty() ? "Apps werden geladen …" : "Alle Apps"));
            for (NvApp x : hits) l.add(new Item(APP, x));
        }
        items = l;
        notifyDataSetChanged();
    }

    boolean isApp(int i) { return i < items.size() && items.get(i).type == APP; }

    @Override public int getItemCount() { return items.size(); }
    @Override public int getItemViewType(int i) { return items.get(i).type; }

    @NonNull @Override
    public Row onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        if (type == APP) return tile();
        FrameLayout f = new FrameLayout(a);
        f.setLayoutParams(new RecyclerView.LayoutParams(DeckUi.MATCH, DeckUi.WRAP));
        return new Row(f);
    }

    @SuppressWarnings("unchecked")
    @Override
    public void onBindViewHolder(@NonNull Row r, int i) {
        Item it = items.get(i);
        if (it.type == APP) { bindTile(r, (NvApp) it.data); return; }
        FrameLayout f = (FrameLayout) r.itemView;
        f.removeAllViews();
        switch (it.type) {
            case NOTICE: f.addView(notice(it.data.equals("offline"))); break;
            case HERO: f.addView(hero((Recents.Entry) it.data)); break;
            case EARLIER: f.addView(earlier((List<Recents.Entry>) it.data)); break;
            case TITLE:
                TextView t = ui.label((String) it.data, 20, ui.text, R.font.figtree_bold);
                t.setPadding(ui.dp(6), ui.dp(24), ui.dp(6), ui.dp(12));
                f.addView(t);
        }
    }

    // ---- app tile --------------------------------------------------------------------------------------------

    private Row tile() {
        LinearLayout v = new LinearLayout(a);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(10));
        v.setBackground(ui.button(0, 20));
        v.setClickable(true);
        v.setFocusable(true);
        v.setLayoutParams(new RecyclerView.LayoutParams(DeckUi.MATCH, DeckUi.WRAP));
        FrameLayout cover = new FrameLayout(a) {
            @Override protected void onMeasure(int w, int h) {   // box art is 3:4
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) * 4 / 3, MeasureSpec.EXACTLY));
            }
        };
        cover.setBackgroundColor(ui.s0);
        ui.clip(cover, 16);
        Row r = new Row(v);
        r.art = new ImageView(a);
        r.art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.addView(r.art, new FrameLayout.LayoutParams(DeckUi.MATCH, DeckUi.MATCH));
        r.run = ui.label("Läuft", 12, ui.crust, R.font.figtree_bold);
        r.run.setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5));
        r.run.setBackground(ui.shape(ui.ok, 12));
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(DeckUi.WRAP, DeckUi.WRAP, Gravity.TOP | Gravity.START);
        at.setMargins(ui.dp(8), ui.dp(8), 0, 0);
        cover.addView(r.run, at);
        v.addView(cover, DeckUi.lp(DeckUi.MATCH, DeckUi.WRAP, 0));
        r.name = ui.label("", 14, ui.text, R.font.figtree_medium);
        r.name.setPadding(ui.dp(2), ui.dp(9), ui.dp(2), 0);
        v.addView(r.name);
        r.artName = new TextView(a);   // the loader insists on one; our own label is always visible
        return r;
    }

    private void bindTile(Row r, NvApp app) {
        r.name.setText(app.getAppName());
        boolean on = a.running != 0 && a.running == app.getAppId();
        r.run.setVisibility(on ? View.VISIBLE : View.GONE);
        if (loader != null) loader.populateImageView(app, r.art, r.artName);
        r.itemView.setContentDescription(app.getAppName() + (on ? ", läuft" : ""));
        r.itemView.setOnClickListener(v -> a.launch(app));
        r.itemView.setOnLongClickListener(v -> { a.appMenu(v, app, false); return true; });
    }

    // ---- last stream -----------------------------------------------------------------------------------------

    /** The current entry of the PC's list, or what we remember while the list is still loading. */
    private NvApp app(Recents.Entry e) {
        for (NvApp x : a.apps) if (x.getAppId() == e.appId) return x;
        return new NvApp(e.app, e.appUuid, e.appId, e.hdr);
    }

    private View picture(Recents.Entry e, float radius) {
        FrameLayout f = new FrameLayout(a);
        f.setBackgroundColor(ui.s1);
        ui.clip(f, radius);
        ImageView i = new ImageView(a);
        i.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap b = pictures.get(e.appId);
        if (b != null) i.setImageBitmap(b);
        else {
            FrameLayout.LayoutParams mid = new FrameLayout.LayoutParams(ui.dp(40), ui.dp(40), Gravity.CENTER);
            f.addView(ui.icon(R.drawable.deck_ic_monitor, ui.sub, 40), mid);
        }
        f.addView(i, new FrameLayout.LayoutParams(DeckUi.MATCH, DeckUi.MATCH));
        return f;
    }

    private View hero(Recents.Entry e) {
        NvApp app = app(e);
        boolean on = a.running != 0 && a.running == e.appId, wide = a.widthDp() >= 600;
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        card.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        card.setBackground(ui.shape(DeckUi.alpha(ui.base, .88f), 28));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(DeckUi.MATCH, DeckUi.WRAP);
        cp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), 0);
        card.setLayoutParams(cp);

        Bitmap b = pictures.get(e.appId);
        float aspect = b == null ? 1.6f : Math.max(1f, Math.min(1.78f, (float) b.getWidth() / b.getHeight()));
        View pic = picture(e, 18);
        pic.setForeground(ui.button(0, 18));
        pic.setClickable(true);
        pic.setContentDescription("Letztes Bild von " + e.app);
        pic.setOnClickListener(v -> a.launch(app));
        if (wide) {
            int h = ui.dp(248), w = Math.min(Math.round(h * aspect), Math.round((ui.dp(a.widthDp()) - ui.dp(64)) * .52f));
            card.addView(pic, DeckUi.lp(w, h, 0));
        } else card.addView(pic, DeckUi.lp(DeckUi.MATCH, Math.round((ui.dp(a.widthDp()) - ui.dp(56)) / Math.max(1.5f, aspect)), 0));

        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(wide ? ui.dp(24) : ui.dp(6), wide ? ui.dp(12) : ui.dp(18), ui.dp(8), ui.dp(wide ? 8 : 6));
        TextView state = ui.label(on ? "Läuft noch auf dem PC" : "Zuletzt gestreamt", 14, on ? ui.ok : ui.accent, R.font.figtree_semibold);
        info.addView(state);
        TextView name = ui.label(e.app, wide ? 32 : 26, ui.text, R.font.figtree_bold);
        name.setMaxLines(2);
        name.setPadding(0, ui.dp(8), 0, 0);
        info.addView(name);
        TextView when = ui.label(Recents.ago(e.at, System.currentTimeMillis()), 15, ui.sub, R.font.figtree_medium);
        when.setPadding(0, ui.dp(8), 0, 0);
        info.addView(when);
        View gap = new View(a);
        info.addView(gap, DeckUi.lp(1, wide ? 0 : ui.dp(18), wide ? 1 : 0));
        LinearLayout row = new LinearLayout(a);
        View go = ui.pill(R.drawable.deck_ic_play, on ? "Fortsetzen" : "Starten", ui.action, 0xffffffff);
        go.setOnClickListener(v -> a.launch(app));
        row.addView(go, DeckUi.lp(wide ? DeckUi.WRAP : 0, ui.dp(52), wide ? 0 : 1));
        ImageView more = ui.round(R.drawable.deck_ic_more, "Mehr Optionen", ui.s0, ui.text);
        more.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        more.setBackground(ui.button(ui.s0, 26));
        more.setOnClickListener(v -> a.appMenu(v, app, true));
        LinearLayout.LayoutParams mp = DeckUi.lp(ui.dp(52), ui.dp(52), 0);
        mp.setMarginStart(ui.dp(10));
        row.addView(more, mp);
        info.addView(row, DeckUi.lp(DeckUi.MATCH, DeckUi.WRAP, 0));
        card.addView(info, DeckUi.lp(wide ? 0 : DeckUi.MATCH, wide ? ui.dp(248) : DeckUi.WRAP, wide ? 1 : 0));
        return card;
    }

    private View earlier(List<Recents.Entry> l) {
        HorizontalScrollView s = new HorizontalScrollView(a);
        s.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(a);
        for (Recents.Entry e : l) {
            NvApp app = app(e);
            LinearLayout v = new LinearLayout(a);
            v.setOrientation(LinearLayout.VERTICAL);
            v.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(10));
            v.setBackground(ui.button(0, 20));
            v.addView(picture(e, 16), DeckUi.lp(ui.dp(208), ui.dp(126), 0));
            TextView n = ui.label(e.app, 14, ui.text, R.font.figtree_semibold);
            n.setPadding(ui.dp(2), ui.dp(9), 0, 0);
            v.addView(n, DeckUi.lp(ui.dp(206), DeckUi.WRAP, 0));
            TextView w = ui.label(Recents.ago(e.at, System.currentTimeMillis()), 13, ui.sub, R.font.figtree_medium);
            w.setPadding(ui.dp(2), ui.dp(4), 0, 0);
            v.addView(w);
            v.setClickable(true);
            v.setFocusable(true);
            v.setOnClickListener(x -> a.launch(app));
            v.setOnLongClickListener(x -> { a.appMenu(x, app, true); return true; });
            row.addView(v);
        }
        s.addView(row);
        return s;
    }

    // ---- nothing to stream from ------------------------------------------------------------------------------

    private View notice(boolean offline) {
        LinearLayout v = new LinearLayout(a);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(24));
        v.setBackground(ui.shape(DeckUi.alpha(ui.base, .92f), 28));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(DeckUi.MATCH, DeckUi.WRAP);
        lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(12));
        v.setLayoutParams(lp);
        v.addView(ui.label(offline ? a.pc.name + " ist offline" : "Noch kein PC verbunden", 22, ui.text, R.font.figtree_bold));
        TextView t = ui.label(offline ? "Starten schaltet den PC ein und beginnt dann den Stream." : "Sunshine oder Apollo auf dem PC starten und ihn hier koppeln.", 15, ui.sub, R.font.figtree_medium);
        t.setMaxLines(3);
        t.setPadding(0, ui.dp(10), 0, ui.dp(20));
        v.addView(t);
        View b = ui.pill(offline ? R.drawable.deck_ic_power : R.drawable.deck_ic_plus, offline ? "PC einschalten" : "PC verbinden", ui.action, 0xffffffff);
        b.setOnClickListener(x -> { if (offline) a.wake(); else DeckNav.open(a, DeckNav.PCS); });
        v.addView(b, DeckUi.lp(DeckUi.WRAP, ui.dp(52), 0));
        return v;
    }
}

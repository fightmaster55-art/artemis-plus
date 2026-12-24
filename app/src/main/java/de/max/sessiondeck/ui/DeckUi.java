package de.max.sessiondeck.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.limelight.R;

/** Building blocks of the Artemis+ look. Colours come from deck_styles.xml; the artemis flavor has its own palette. */
public final class DeckUi {
    public static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    public final Context c;
    public final int crust, base, s0, s1, text, sub, accent, action, danger, ok;

    public DeckUi(Context c) {
        this.c = c;
        crust = color(R.color.deck_crust); base = color(R.color.deck_base); s0 = color(R.color.deck_s0); s1 = color(R.color.deck_s1);
        text = color(R.color.deck_text); sub = color(R.color.deck_sub); accent = color(R.color.deck_mauve); action = color(R.color.deck_action);
        danger = color(R.color.deck_danger); ok = color(R.color.deck_ok);
    }

    int color(int id) { return ContextCompat.getColor(c, id); }

    public static int alpha(int color, float a) { return Color.argb(Math.round(255 * a), Color.red(color), Color.green(color), Color.blue(color)); }

    public int dp(float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics())); }

    public Typeface font(int id) { Typeface t = ResourcesCompat.getFont(c, id); return t != null ? t : Typeface.DEFAULT; }

    public TextView label(CharSequence s, float sp, int color, int font) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(font(font));
        t.setIncludeFontPadding(false);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxLines(1);
        return t;
    }

    public ImageView icon(int res, int color, float size) {
        ImageView i = new ImageView(c);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(color));
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return i;
    }

    public GradientDrawable shape(int fill, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        return d;
    }

    /** Filled shape with ripple and a visible ring for gamepad / D-pad focus. */
    public Drawable button(int fill, float radius) {
        GradientDrawable focus = shape(fill, radius);
        focus.setStroke(dp(2), text);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, focus);
        s.addState(new int[]{}, shape(fill, radius));
        return new RippleDrawable(ColorStateList.valueOf(alpha(text, .16f)), s, shape(Color.WHITE, radius));
    }

    /** Icon and text in a pill. */
    public LinearLayout pill(int icon, String label, int fill, int fg) {
        LinearLayout p = new LinearLayout(c);
        p.setGravity(Gravity.CENTER);
        p.setPadding(dp(20), 0, dp(22), 0);
        p.setBackground(button(fill, 26));
        p.setClickable(true);
        p.setFocusable(true);
        if (icon != 0) p.addView(icon(icon, fg, 20));
        TextView t = label(label, 15, fg, R.font.figtree_semibold);
        t.setPadding(icon != 0 ? dp(10) : 0, 0, 0, 0);
        p.addView(t);
        p.setContentDescription(label);
        return p;
    }

    public ImageView round(int icon, String what, int fill, int fg) {
        ImageView i = icon(icon, fg, 48);
        i.setScaleType(ImageView.ScaleType.CENTER);
        i.setPadding(dp(12), dp(12), dp(12), dp(12));
        i.setScaleType(ImageView.ScaleType.FIT_CENTER);
        i.setBackground(button(fill, 24));
        i.setContentDescription(what);
        i.setClickable(true);
        i.setFocusable(true);
        return i;
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }

    /** Rounds the corners of any view, pictures included. */
    public void clip(View v, float radius) {
        final int r = dp(radius);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) { o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r); }
        });
        v.setClipToOutline(true);
    }

    /** Heavily blurred, tiny copy: scaled up by the view it is a soft colour backdrop on every Android version. */
    static Bitmap blur(Bitmap b) {
        int w = 48, h = Math.max(8, Math.round(48f * b.getHeight() / b.getWidth()));
        Bitmap half = Bitmap.createScaledBitmap(b, w * 4, h * 4, true), s = Bitmap.createScaledBitmap(half, w, h, true);
        int[] in = new int[w * h], out = new int[w * h];
        s.getPixels(in, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 3; pass++) { box(in, out, w, h, 3, true); box(out, in, w, h, 3, false); }
        return Bitmap.createBitmap(in, w, h, Bitmap.Config.ARGB_8888);
    }

    private static void box(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int rs = 0, gs = 0, bs = 0;
            for (int k = -r; k <= r; k++) {
                int px = horizontal ? Math.min(w - 1, Math.max(0, x + k)) : x, py = horizontal ? y : Math.min(h - 1, Math.max(0, y + k));
                int p = in[py * w + px];
                rs += Color.red(p); gs += Color.green(p); bs += Color.blue(p);
            }
            int n = 2 * r + 1;
            out[y * w + x] = Color.rgb(rs / n, gs / n, bs / n);
        }
    }

    /** Fades from half transparent at the top to the solid page colour. */
    Drawable fade() { return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{alpha(crust, .45f), alpha(crust, .72f), crust}); }
}

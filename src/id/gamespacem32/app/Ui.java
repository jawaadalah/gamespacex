package id.gamespacem32.app;
// FEATURE_THEME_ACCENT FEATURE_PREMIUM_UI FEATURE_CHIP_SELECTOR FEATURE_PRO_UI_V220
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** GameSpaceX Pro design system v2.2.0 — one consistent visual language for
 *  every screen: deep-navy layered surfaces, blue/cyan gradient primary
 *  actions with ripple feedback, 44dp+ touch targets, generous rounded
 *  corners, soft elevation, and clear type hierarchy. Blue-dominant always;
 *  accent switchable cyan / blue / purple. */
public final class Ui {
    public static final int BG = Color.rgb(4, 9, 22);
    public static final int CARD = Color.rgb(11, 22, 44);
    public static final int CARD2 = Color.rgb(17, 34, 66);
    public static final int LINE = Color.rgb(36, 66, 118);
    public static final int INK = Color.rgb(233, 242, 255);
    public static final int MUTED = Color.rgb(150, 178, 218);
    public static final int DARKTXT = Color.rgb(3, 10, 24);
    public static int ACCENT = Color.rgb(0, 200, 255);
    public static final int BLUE = Color.rgb(37, 99, 235);
    public static final int GREEN = Color.rgb(34, 197, 130);
    public static final int RED = Color.rgb(239, 68, 68);

    public static void applyAccent(String name) {
        if ("ungu".equals(name)) ACCENT = Color.rgb(167, 139, 250);
        else if ("biru".equals(name)) ACCENT = Color.rgb(59, 130, 246);
        else ACCENT = Color.rgb(0, 200, 255);
    }
    public static int dp(Context c, int v) { return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f); }

    public static GradientDrawable bg(int color, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(radius);
        if (stroke > 0) g.setStroke(stroke, LINE); return g;
    }
    public static GradientDrawable bgStroke(int color, int radius, int strokeColor, int strokeDp, Context c) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(c, radius));
        if (strokeDp > 0) g.setStroke(dp(c, strokeDp), strokeColor); return g;
    }
    /** Layered card surface: subtle diagonal light falloff + hairline stroke. */
    public static GradientDrawable cardBg(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{ Color.rgb(16, 32, 62), Color.rgb(10, 20, 42), Color.rgb(8, 16, 36) });
        g.setCornerRadius(dp(c, 24));
        g.setStroke(1, Color.argb(150, 52, 92, 158));
        return g;
    }
    /** Hero panel: richer blue gradient with rounded corners. */
    public static GradientDrawable heroBg(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{ Color.rgb(10, 30, 72), Color.rgb(13, 52, 116), Color.rgb(8, 28, 66) });
        g.setCornerRadius(dp(c, 26));
        g.setStroke(1, Color.argb(170, 0, 170, 255));
        return g;
    }
    /** Premium header gradient: deep navy -> dark blue, diagonal. */
    public static GradientDrawable headerBg(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{ Color.rgb(6, 14, 34), Color.rgb(11, 30, 66), Color.rgb(16, 48, 100), Color.rgb(7, 18, 42) });
        g.setCornerRadius(0); return g;
    }
    /** Primary action gradient: accent -> blue. */
    public static GradientDrawable primaryBg(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{ ACCENT, BLUE });
        g.setCornerRadius(dp(c, 18));
        return g;
    }
    /** Secondary action surface. */
    public static GradientDrawable secondaryBg(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{ Color.rgb(22, 42, 80), Color.rgb(15, 30, 60) });
        g.setCornerRadius(dp(c, 18));
        g.setStroke(1, Color.argb(160, 64, 110, 180));
        return g;
    }
    /** Text input surface. */
    public static GradientDrawable inputBg(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.rgb(8, 17, 38));
        g.setCornerRadius(dp(c, 16));
        g.setStroke(1, Color.argb(150, 52, 92, 158));
        return g;
    }
    private static void ripple(Button b, Context c, int radiusDp) {
        if (Build.VERSION.SDK_INT >= 23) {
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(dp(c, radiusDp));
            b.setForeground(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(70, 255, 255, 255)), null, mask));
        }
    }

    public static TextView tv(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c); t.setText(Lang.tr(c, s)); t.setTextSize(sp); t.setTextColor(color);
        t.setLineSpacing(0, 1.16f);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); return t;
    }
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(cardBg(c));
        l.setPadding(dp(c,18), dp(c,16), dp(c,18), dp(c,16));
        if (Build.VERSION.SDK_INT >= 21) l.setElevation(dp(c, 5));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, 0, 0, dp(c,14)); l.setLayoutParams(p); return l;
    }
    public static Button btn(Context c, String s, boolean primary) {
        Button b = new Button(c); b.setText(Lang.tr(c, s)); b.setTextSize(14.5f); b.setAllCaps(false);
        b.setLetterSpacing(0.02f);
        b.setTextColor(primary ? Color.WHITE : INK);
        b.setBackground(primary ? primaryBg(c) : secondaryBg(c));
        if (primary) b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setMinHeight(dp(c, 56));
        b.setPadding(dp(c,18), dp(c,12), dp(c,18), dp(c,12));
        if (Build.VERSION.SDK_INT >= 21) b.setElevation(dp(c, primary ? 7 : 3));
        ripple(b, c, 18);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(c,5), 0, dp(c,5)); b.setLayoutParams(p); return b;
    }
    public static Button btnSmall(Context c, String s) {
        Button b = new Button(c); b.setText(Lang.tr(c, s)); b.setTextSize(13.5f); b.setAllCaps(false);
        b.setTextColor(INK); b.setBackground(secondaryBg(c));
        b.setMinHeight(dp(c, 50));
        b.setPadding(dp(c,16), dp(c,10), dp(c,16), dp(c,10));
        ripple(b, c, 18);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(c,4), 0, dp(c,4)); b.setLayoutParams(p); return b;
    }
    /** Toggle chip: active = gradient fill + white bold text; inactive =
     *  layered surface + hairline stroke. Min 46dp tall for easy tapping. */
    public static Button chip(Context c, String label, boolean active) {
        Button b = new Button(c); b.setText(Lang.tr(c, label)); b.setTextSize(13.5f); b.setAllCaps(false);
        b.setSingleLine(true); b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setMinHeight(dp(c, 46)); b.setMinimumHeight(dp(c, 46));
        b.setPadding(dp(c,16), dp(c,10), dp(c,16), dp(c,10));
        if (active) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ ACCENT, BLUE });
            g.setCornerRadius(dp(c, 23));
            b.setBackground(g); b.setTextColor(Color.WHITE);
            b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            if (Build.VERSION.SDK_INT >= 21) b.setElevation(dp(c, 5));
        } else {
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.rgb(15, 30, 60));
            g.setCornerRadius(dp(c, 23));
            g.setStroke(1, Color.argb(150, 64, 110, 180));
            b.setBackground(g); b.setTextColor(INK);
        }
        ripple(b, c, 23);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(0, 0, dp(c,8), dp(c,6)); b.setLayoutParams(p); return b;
    }
    /** Chips in equal 2-column rows so long labels never squeeze or wrap. */
    public static LinearLayout chipGrid(Context c, String[] labels, int cur, java.util.function.IntConsumer pick) {
        LinearLayout grid = new LinearLayout(c); grid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < labels.length; r += 2) {
            LinearLayout row = new LinearLayout(c); row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = r; i < Math.min(r + 2, labels.length); i++) { final int idx = i;
                Button ch = chip(c, labels[i], i == cur);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
                cp.setMargins(i % 2 == 0 ? 0 : dp(c, 5), 0, i % 2 == 0 ? dp(c, 5) : 0, dp(c, 8));
                ch.setLayoutParams(cp);
                ch.setOnClickListener(v -> pick.accept(idx));
                row.addView(ch);
            }
            if (r + 2 > labels.length && labels.length % 2 == 1) {
                View spacer = new View(c); spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f)); row.addView(spacer);
            }
            grid.addView(row);
        }
        return grid;
    }
    public static ColorStateList switchThumbTint() {
        return new ColorStateList(
            new int[][]{{android.R.attr.state_checked}, {}},
            new int[]{Color.WHITE, Color.rgb(203, 213, 225)});
    }
    public static ColorStateList switchTrackTint() {
        return new ColorStateList(
            new int[][]{{android.R.attr.state_checked}, {}},
            new int[]{ACCENT, Color.rgb(30, 52, 92)});
    }
    /** FEATURE_SWITCH_M3_V270: Material 3 switch chosen by the user from
     *  the option sheet (28 Des 2026). Track 46x28dp; ON = solid blue
     *  track + large white thumb with a blue check; OFF = dark outlined
     *  track + small muted thumb. Thumb size change is the M3 signature. */
    private static class M3Thumb extends android.graphics.drawable.Drawable {
        private final boolean on;
        private final int sizePx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        M3Thumb(boolean on, int sizePx) { this.on = on; this.sizePx = sizePx; }
        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }
        @Override public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY();
            float r = Math.min(b.width(), b.height()) / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(on ? Color.WHITE : Color.rgb(150, 180, 220));
            c.drawCircle(cx, cy, r, paint);
            if (on) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(r * 0.30f);
                paint.setColor(BLUE);
                Path check = new Path();
                check.moveTo(cx - r * 0.42f, cy + r * 0.02f);
                check.lineTo(cx - r * 0.12f, cy + r * 0.34f);
                check.lineTo(cx + r * 0.46f, cy - r * 0.36f);
                c.drawPath(check, paint);
            }
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
    public static void styleSwitch(Context c, android.widget.Switch sw) {
        int trackW = dp(c, 38), trackH = dp(c, 22);
        GradientDrawable trackOn = new GradientDrawable();
        trackOn.setColor(BLUE);
        trackOn.setCornerRadius(trackH / 2f);
        trackOn.setSize(trackW, trackH);
        GradientDrawable trackOff = new GradientDrawable();
        trackOff.setColor(Color.rgb(16, 30, 58));
        trackOff.setCornerRadius(trackH / 2f);
        trackOff.setStroke(Math.max(1, dp(c, 1)), Color.rgb(110, 150, 205));
        trackOff.setSize(trackW, trackH);
        android.graphics.drawable.StateListDrawable track =
            new android.graphics.drawable.StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, trackOn);
        track.addState(new int[]{}, trackOff);
        android.graphics.drawable.StateListDrawable thumbD =
            new android.graphics.drawable.StateListDrawable();
        thumbD.addState(new int[]{android.R.attr.state_checked},
            new M3Thumb(true, dp(c, 17)));
        thumbD.addState(new int[]{}, new M3Thumb(false, dp(c, 11)));
        sw.setTrackDrawable(track);
        sw.setThumbDrawable(thumbD);
        sw.setSwitchMinWidth(trackW);
        sw.setSwitchPadding(dp(c, 10));
        sw.setThumbTextPadding(0);
        sw.setShowText(false);
    }
    /** Small status pill (device summary, match state). */
    public static TextView pill(Context c, String s) {
        TextView t = tv(c, s, 11.5f, Color.rgb(170, 228, 255), true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(46, 0, 170, 255));
        g.setCornerRadius(dp(c, 999));
        g.setStroke(1, Color.argb(150, 0, 190, 255));
        t.setBackground(g);
        t.setPadding(dp(c,12), dp(c,6), dp(c,12), dp(c,6));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(0, dp(c,10), 0, 0); t.setLayoutParams(p); return t;
    }
    /** Section title: rounded accent bar + bold title with breathing room. */
    public static LinearLayout sectionTitle(Context c, String s) {
        LinearLayout r = new LinearLayout(c); r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        View bar = new View(c);
        GradientDrawable bgd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{ ACCENT, BLUE });
        bgd.setCornerRadius(dp(c, 3));
        bar.setBackground(bgd);
        bar.setLayoutParams(new LinearLayout.LayoutParams(dp(c,5), dp(c,24))); r.addView(bar);
        TextView t = tv(c, s, 20, INK, true);
        t.setLetterSpacing(0.01f);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.setMargins(dp(c,10), 0, 0, 0); t.setLayoutParams(tp);
        r.addView(t);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(c,6), 0, dp(c,12)); r.setLayoutParams(p); return r;
    }
    /** Card header: rounded accent bar + 15.5sp bold title. */
    public static LinearLayout cardHeader(Context c, String s) {
        LinearLayout r = new LinearLayout(c); r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        View bar = new View(c);
        GradientDrawable bgd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{ ACCENT, BLUE });
        bgd.setCornerRadius(dp(c, 3));
        bar.setBackground(bgd);
        bar.setLayoutParams(new LinearLayout.LayoutParams(dp(c,5), dp(c,19))); r.addView(bar);
        TextView t = tv(c, s, 15.5f, INK, true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.setMargins(dp(c,9), 0, 0, 0); t.setLayoutParams(tp);
        r.addView(t);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, 0, 0, dp(c,10)); r.setLayoutParams(p); return r;
    }
    /** Mini stat card. Child 0 = label, child 1 = big value. */
    public static LinearLayout statCard(Context c, String label) {
        LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(cardBg(c));
        l.setPadding(dp(c,16), dp(c,13), dp(c,16), dp(c,15));
        if (Build.VERSION.SDK_INT >= 21) l.setElevation(dp(c, 5));
        TextView lab = tv(c, label, 11, MUTED, true);
        lab.setLetterSpacing(0.08f);
        l.addView(lab);
        TextView v = tv(c, "…", 21, INK, true); l.addView(v);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
        p.setMargins(0, 0, dp(c,7), dp(c,12)); l.setLayoutParams(p); return l;
    }
    public static void gap(LinearLayout parent, Context c, int h) {
        View v = new View(c); v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(c,h))); parent.addView(v);
    }
    private Ui() {}
}

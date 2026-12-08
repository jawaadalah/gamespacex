package id.gamespacem32.app;
// FEATURE_THEME_ACCENT FEATURE_PREMIUM_UI FEATURE_CHIP_SELECTOR
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Blue-dominant premium palette. Accent switchable: blue / cyan / purple. No warm accent colors.
 *  v1.1.0 premium UI: gradient header, rounded 20dp cards, accent-bar section titles,
 *  toggle chips for direct selection, 2-column mini stat cards. */
public final class Ui {
    public static final int BG = Color.rgb(5, 11, 26);
    public static final int CARD = Color.rgb(13, 25, 48);
    public static final int CARD2 = Color.rgb(18, 36, 68);
    public static final int LINE = Color.rgb(38, 64, 110);
    public static final int INK = Color.rgb(230, 240, 255);
    public static final int MUTED = Color.rgb(148, 175, 215);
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
    /** Premium header gradient: deep navy -> dark blue, diagonal. */
    public static GradientDrawable headerBg(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{ Color.rgb(7, 16, 36), Color.rgb(13, 32, 66), Color.rgb(18, 48, 96) });
        g.setCornerRadius(0); return g;
    }
    public static TextView tv(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c); t.setText(Lang.tr(c, s)); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); return t;
    }
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(bg(CARD, dp(c, 20), 1)); l.setPadding(dp(c,16), dp(c,14), dp(c,16), dp(c,14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(0, 0, 0, dp(c,12)); l.setLayoutParams(p); return l;
    }
    public static Button btn(Context c, String s, boolean primary) {
        Button b = new Button(c); b.setText(Lang.tr(c, s)); b.setTextSize(14); b.setAllCaps(false);
        b.setTextColor(primary ? DARKTXT : INK);
        b.setBackground(bg(primary ? ACCENT : CARD2, dp(c,12), primary ? 0 : 1));
        if (primary) b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setMinHeight(dp(c, 52));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(0, dp(c,4), 0, dp(c,4)); b.setLayoutParams(p); return b;
    }
    public static Button btnSmall(Context c, String s) {
        Button b = new Button(c); b.setText(Lang.tr(c, s)); b.setTextSize(13); b.setAllCaps(false);
        b.setTextColor(INK); b.setBackground(bg(CARD2, dp(c,10), 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(0, dp(c,3), 0, dp(c,3)); b.setLayoutParams(p); return b;
    }
    /** Toggle chip for direct selection (FEATURE_CHIP_SELECTOR): active = accent fill + dark text,
     *  inactive = card fill + thin blue stroke + light text. */
    public static Button chip(Context c, String label, boolean active) {
        Button b = new Button(c); b.setText(Lang.tr(c, label)); b.setTextSize(13); b.setAllCaps(false);
        b.setSingleLine(true); b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setPadding(dp(c,14), dp(c,8), dp(c,14), dp(c,8));
        if (active) { b.setBackground(bg(ACCENT, dp(c,18), 0)); b.setTextColor(DARKTXT); b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); }
        else { b.setBackground(bg(CARD2, dp(c,18), 1)); b.setTextColor(INK); }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.setMargins(0, 0, dp(c,8), dp(c,4)); b.setLayoutParams(p); return b;
    }
    /** FEATURE_CHIP_GRID_FIX: chips laid out in rows of 2 with equal weights, so a
     *  4-chip group can never overflow the card and squeeze the last chip into
     *  vertical text wrap (the "Ultr a" / "Ling kara n" bug from user screenshots).
     *  Odd counts get a trailing spacer so the last chip keeps half-row width. */
    public static LinearLayout chipGrid(Context c, String[] labels, int cur, java.util.function.IntConsumer pick) {
        LinearLayout grid = new LinearLayout(c); grid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < labels.length; r += 2) {
            LinearLayout row = new LinearLayout(c); row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = r; i < Math.min(r + 2, labels.length); i++) { final int idx = i;
                Button ch = chip(c, labels[i], i == cur);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
                cp.setMargins(i % 2 == 0 ? 0 : dp(c, 4), 0, i % 2 == 0 ? dp(c, 4) : 0, dp(c, 6));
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
    /** State-aware switch tints: bright thumb + visible track in BOTH states
     *  (a flat accent thumb on an invisible dark track looked like a floating dot). */
    public static android.content.res.ColorStateList switchThumbTint() {
        return new android.content.res.ColorStateList(
            new int[][]{{android.R.attr.state_checked}, {}},
            new int[]{ACCENT, Color.rgb(203, 213, 225)});
    }
    public static android.content.res.ColorStateList switchTrackTint() {
        return new android.content.res.ColorStateList(
            new int[][]{{android.R.attr.state_checked}, {}},
            new int[]{Color.rgb(14, 90, 140), LINE});
    }
    /** Small status pill used in the header (e.g. device spec summary). */
    public static TextView pill(Context c, String s) {
        TextView t = tv(c, s, 11, ACCENT, true);
        t.setBackground(bgStroke(CARD2, 12, ACCENT, 1, c));
        t.setPadding(dp(c,10), dp(c,4), dp(c,10), dp(c,4));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.setMargins(0, dp(c,8), 0, 0); t.setLayoutParams(p); return t;
    }
    /** Section title: small accent bar on the left + bold title text. */
    public static LinearLayout sectionTitle(Context c, String s) {
        LinearLayout r = new LinearLayout(c); r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL);
        View bar = new View(c); bar.setBackgroundColor(ACCENT);
        bar.setLayoutParams(new LinearLayout.LayoutParams(dp(c,4), dp(c,20))); r.addView(bar);
        TextView t = tv(c, "  " + s, 18, INK, true); r.addView(t);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(0, dp(c,4), 0, dp(c,8)); r.setLayoutParams(p); return r;
    }
    /** Card header: small accent bar + 15sp bold title, for use inside cards. */
    public static LinearLayout cardHeader(Context c, String s) {
        LinearLayout r = new LinearLayout(c); r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL);
        View bar = new View(c); bar.setBackgroundColor(ACCENT);
        bar.setLayoutParams(new LinearLayout.LayoutParams(dp(c,4), dp(c,16))); r.addView(bar);
        r.addView(tv(c, "  " + s, 15, INK, true));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(0, 0, 0, dp(c,8)); r.setLayoutParams(p); return r;
    }
    /** Mini stat card for the dashboard 2-column grid. Child 0 = label, child 1 = big value. */
    public static LinearLayout statCard(Context c, String label) {
        LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(bg(CARD, dp(c,16), 1)); l.setPadding(dp(c,14), dp(c,10), dp(c,14), dp(c,12));
        l.addView(tv(c, label, 11, MUTED, true));
        TextView v = tv(c, "…", 20, INK, true); l.addView(v);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f); p.setMargins(0, 0, dp(c,6), dp(c,10)); l.setLayoutParams(p); return l;
    }
    public static void gap(LinearLayout parent, Context c, int h) { View v = new View(c); v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(c,h))); parent.addView(v); }
    private Ui() {}
}

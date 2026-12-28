package id.gamespacem32.app;
// FEATURE_PORTAL_SPLASH FEATURE_PREMIUM_LOADING_V250 FEATURE_PRO_LOADING_V220
// FEATURE_LOADING_X_RAKSASA_V280
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Loading "X Raksasa Crop" — chosen by the user 28 Des 2026 from the
 * Split Diagonal option sheet (option 4), flames removed by user order.
 * Diagonal split sweeps in, a giant gradient X slides in cropped by the
 * right edge, GAME / SPACE / X stack on the left, glass progress panel
 * with stage text. Design space 1080x1920 scaled to the real screen.
 * Tap to skip is handled in MainActivity.
 */
public class SplashView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long startMs = System.currentTimeMillis();
    private int progress = 0;
    private float displayProgress = 0f;
    private LinearGradient bgGrad, xGrad, barGrad;

    public SplashView(Context c) { super(c); }

    private boolean stopped = false;
    public void stop() { stopped = true; }
    public void setProgress(int v) {
        progress = Math.max(0, Math.min(100, v));
        invalidate();
    }

    private static float ease(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        displayProgress += (progress - displayProgress) * 0.18f;
        if (Math.abs(progress - displayProgress) < 0.4f) displayProgress = progress;
        float t = (System.currentTimeMillis() - startMs) / 1000f;
        float s = Math.min(w / 1080f, h / 1920f);
        float ox = (w - 1080f * s) / 2f, oy = (h - 1920f * s) / 2f;
        canvas.save();
        canvas.translate(ox, oy);
        canvas.scale(s, s);

        if (bgGrad == null) {
            bgGrad = new LinearGradient(0, 0, 0, 1920,
                Color.rgb(4, 10, 26), Color.rgb(8, 26, 58), Shader.TileMode.CLAMP);
            xGrad = new LinearGradient(0, 300, 0, 1300,
                new int[]{Color.rgb(205, 248, 255), Color.rgb(70, 200, 255),
                          Color.rgb(0, 110, 255)},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            barGrad = new LinearGradient(140, 0, 940, 0,
                Color.rgb(0, 140, 255), Color.rgb(120, 235, 255),
                Shader.TileMode.CLAMP);
        }
        p.setShader(bgGrad); p.setStyle(Paint.Style.FILL);
        canvas.drawRect(-200, -200, 1280, 2120, p);
        p.setShader(null);

        // Stars
        p.setColor(Color.argb(120, 160, 220, 255));
        for (int i = 0; i < 70; i++) {
            float sx = (i * 173) % 1080, sy = (i * 389) % 1450;
            float tw = 1.6f + (float) Math.sin(t * 2 + i) * 0.8f;
            canvas.drawCircle(sx, sy, tw, p);
        }

        // Diagonal split sweeping in from the top-right.
        float sweep = ease(t / 0.7f);
        float shift = (1f - sweep) * 900f;
        Path split = new Path();
        split.moveTo(-100 + shift, -100);
        split.lineTo(1180 + shift, -100);
        split.lineTo(1180 + shift, 840);
        split.lineTo(-100 + shift, 1520);
        split.close();
        p.setColor(Color.rgb(10, 40, 95));
        canvas.drawPath(split, p);
        p.setColor(Color.rgb(0, 220, 255));
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(9f);
        canvas.drawLine(-100 + shift, 1520, 1180 + shift, 840, p);
        p.setStyle(Paint.Style.FILL);
        // Echo lines under the split edge.
        for (int i = 1; i <= 3; i++) {
            p.setColor(Color.argb(90 - i * 22, 0, 170, 255));
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5f);
            canvas.drawLine(-100 + shift, 1520 + i * 52, 1180 + shift, 840 + i * 52, p);
            p.setStyle(Paint.Style.FILL);
        }

        // Speed lines.
        p.setColor(Color.argb(130, 0, 210, 255));
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(7f);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 12; i++) {
            float ly = 320 + i * 68;
            float lx = ((i * 251 + (int) (t * 620)) % 760) - 160;
            canvas.drawLine(lx, ly, lx + 150 + (i % 4) * 46, ly - 54, p);
        }
        p.setStyle(Paint.Style.FILL);

        // Giant X cropped by the right edge, sliding in with a slight tilt
        // and a gentle breathing float.
        float xIn = ease((t - 0.12f) / 0.8f);
        float cx = 940 + (1f - xIn) * 620;
        float cy = 800 + (float) Math.sin(t * 1.6) * 14f;
        float hw = 365f, hh = 520f, arm = 160f, waist = 105f;
        Path xp = new Path();
        xp.moveTo(cx - hw, cy - hh);
        xp.lineTo(cx - hw + arm, cy - hh);
        xp.lineTo(cx, cy - waist);
        xp.lineTo(cx + hw - arm, cy - hh);
        xp.lineTo(cx + hw, cy - hh);
        xp.lineTo(cx + waist, cy);
        xp.lineTo(cx + hw, cy + hh);
        xp.lineTo(cx + hw - arm, cy + hh);
        xp.lineTo(cx, cy + waist);
        xp.lineTo(cx - hw + arm, cy + hh);
        xp.lineTo(cx - hw, cy + hh);
        xp.lineTo(cx - waist, cy);
        xp.close();
        canvas.save();
        canvas.rotate(-6f, cx, cy);
        // Glow
        p.setColor(Color.argb(120, 0, 180, 255));
        p.setMaskFilter(new android.graphics.BlurMaskFilter(46f,
            android.graphics.BlurMaskFilter.Blur.NORMAL));
        canvas.drawPath(xp, p);
        p.setMaskFilter(null);
        p.setShader(xGrad);
        canvas.drawPath(xp, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(9f);
        p.setColor(Color.rgb(230, 250, 255));
        canvas.drawPath(xp, p);
        p.setStyle(Paint.Style.FILL);
        // Glass shine slash.
        p.setColor(Color.argb(90, 255, 255, 255));
        canvas.save();
        canvas.clipPath(xp);
        float shineX = cx - 420 + ((t * 420) % 980);
        Path shine = new Path();
        shine.moveTo(shineX, cy - hh - 60);
        shine.lineTo(shineX + 130, cy - hh - 60);
        shine.lineTo(shineX - 190, cy + hh + 60);
        shine.lineTo(shineX - 320, cy + hh + 60);
        shine.close();
        canvas.drawPath(shine, p);
        canvas.restore();
        // Core
        p.setColor(Color.rgb(240, 252, 255));
        canvas.drawCircle(cx, cy, 52f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(10f);
        p.setColor(Color.rgb(0, 210, 255));
        canvas.drawCircle(cx, cy, 52f, p);
        p.setStyle(Paint.Style.FILL);
        canvas.restore();

        // GAME / SPACE / X stack sliding in from the left.
        String[] lines = {"GAME", "SPACE", "X"};
        int[] cols = {Color.rgb(220, 245, 255), Color.rgb(120, 220, 255),
                      Color.WHITE};
        float[] sizes = {108f, 108f, 180f};
        float baseY = 660f;
        p.setFakeBoldText(true);
        for (int i = 0; i < 3; i++) {
            float lt = ease((t - 0.25f - i * 0.14f) / 0.55f);
            float lx = 108 - (1f - lt) * 520;
            p.setColor(cols[i]);
            p.setAlpha((int) (255 * lt));
            p.setTextSize(sizes[i]);
            canvas.drawText(lines[i], lx, baseY + i * 128 + (i == 2 ? 44 : 0), p);
        }
        p.setAlpha(255);
        p.setFakeBoldText(false);
        p.setColor(Color.rgb(170, 215, 250));
        p.setTextSize(34f);
        canvas.drawText(Lang.tr(getContext(), "Game Space untuk semua HP Android"),
            112, 1120, p);

        // Glass progress panel.
        RectF panel = new RectF(84, 1496, 996, 1776);
        p.setColor(Color.argb(216, 6, 18, 42));
        canvas.drawRoundRect(panel, 52f, 52f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3f);
        p.setColor(Color.argb(255, 70, 170, 240));
        canvas.drawRoundRect(panel, 52f, 52f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(200, 235, 255));
        p.setTextSize(46f); p.setLetterSpacing(0.28f);
        canvas.drawText("LOADING", 144, 1584, p);
        p.setLetterSpacing(0f);
        p.setColor(Color.WHITE); p.setFakeBoldText(true); p.setTextSize(64f);
        String pct = Math.round(displayProgress) + "%";
        canvas.drawText(pct, 936 - p.measureText(pct), 1590, p);
        p.setFakeBoldText(false);
        // Track + fill + glowing head.
        RectF track = new RectF(144, 1648, 936, 1672);
        p.setColor(Color.rgb(25, 55, 100));
        canvas.drawRoundRect(track, 12f, 12f, p);
        float fillW = (track.width()) * displayProgress / 100f;
        if (fillW > 4) {
            p.setShader(barGrad);
            canvas.drawRoundRect(new RectF(track.left, track.top,
                track.left + fillW, track.bottom), 12f, 12f, p);
            p.setShader(null);
            p.setColor(Color.argb(160, 140, 240, 255));
            p.setMaskFilter(new android.graphics.BlurMaskFilter(18f,
                android.graphics.BlurMaskFilter.Blur.NORMAL));
            canvas.drawCircle(track.left + fillW, track.centerY(), 17f, p);
            p.setMaskFilter(null);
            p.setColor(Color.rgb(235, 252, 255));
            canvas.drawCircle(track.left + fillW, track.centerY(), 13f, p);
        }
        // Stage text + attribution.
        String stage = displayProgress < 34 ? "Menyiapkan dashboard…"
            : displayProgress < 72 ? "Membaca sensor…"
            : displayProgress < 100 ? "Menyiapkan overlay…" : "Siap!";
        p.setColor(Color.rgb(170, 215, 250)); p.setTextSize(40f);
        String st = Lang.tr(getContext(), stage);
        canvas.drawText(st, 540 - p.measureText(st) / 2f, 1740, p);
        p.setColor(Color.argb(190, 150, 195, 235)); p.setTextSize(34f);
        String by = "by Ooblek";
        canvas.drawText(by, 540 - p.measureText(by) / 2f, 1846, p);

        canvas.restore();
        if (!stopped) postInvalidateDelayed(16);
    }
}

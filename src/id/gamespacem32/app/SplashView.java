package id.gamespacem32.app;
// FEATURE_PORTAL_SPLASH
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import java.util.Random;

/**
 * GameSpaceX 2.0.1 loading scene — "Portal Ring" (Scene 3, picked by the
 * user from five animated options). Fully native Canvas drawing, no image
 * asset: a big gradient X in front, GAME / SPACE lettering behind it, a
 * rotating blue portal ring with flame tongues, blue-black flames at the
 * bottom, orbiting embers and the loading bar. The old neural-brain splash
 * image was deleted from the app on the user's order.
 * Design space is 1080x1920, scaled to the real screen in onDraw.
 */
public class SplashView extends View {
    private static final int DEEP = Color.rgb(0, 55, 190);
    private static final int BLUE = Color.rgb(0, 110, 255);
    private static final int CYAN = Color.rgb(0, 205, 255);
    private static final int PALE = Color.rgb(185, 242, 255);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // Cached shaders/filters: design coordinates are fixed, so allocating
    // these every frame was pure GC churn during the loading animation.
    private static final LinearGradient BG_GRADIENT = new LinearGradient(0, 0, 0, 1920,
        Color.rgb(3, 10, 32), Color.rgb(0, 4, 16), Shader.TileMode.CLAMP);
    private static final RadialGradient GLOW_GRADIENT = new RadialGradient(540, 920, 620,
        Color.argb(105, 0, 80, 220), Color.TRANSPARENT, Shader.TileMode.CLAMP);
    private static final LinearGradient X_GRADIENT = new LinearGradient(0, 570, 0, 1270,
        new int[]{PALE, CYAN, DEEP}, new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP);
    private static final BlurMaskFilter BLUR_FLAME = new BlurMaskFilter(14, BlurMaskFilter.Blur.NORMAL);
    private static final BlurMaskFilter BLUR_GLOW = new BlurMaskFilter(36, BlurMaskFilter.Blur.NORMAL);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final long startMs = System.currentTimeMillis();
    private final float[][] embers = new float[85][4];
    private int progress = 0;
    private boolean stopped = false;

    public SplashView(Context c) {
        super(c);
        // BlurMaskFilter glows need a software layer to render everywhere.
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        Random rnd = new Random(33);
        for (int i = 0; i < embers.length; i++) {
            embers[i][0] = (float) (rnd.nextDouble() * Math.PI * 2); // angle
            embers[i][1] = 330f + rnd.nextFloat() * 190f;            // radius
            embers[i][2] = 0.25f + rnd.nextFloat() * 0.35f;          // orbit speed
            embers[i][3] = 2f + rnd.nextFloat() * 6f;                // size
        }
    }

    public void setProgress(int p) {
        progress = Math.max(0, Math.min(100, p));
        invalidate();
    }

    public void stop() { stopped = true; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float t = (System.currentTimeMillis() - startMs) / 1000f;
        canvas.save();
        canvas.scale(getWidth() / 1080f, getHeight() / 1920f);
        drawBackground(canvas);
        drawBehindText(canvas, t);
        drawPortalRing(canvas, t);
        drawFlames(canvas, t);
        drawBigX(canvas, t);
        drawEmbers(canvas, t);
        drawProgress(canvas);
        canvas.restore();
        if (!stopped) postInvalidateDelayed(33);
    }

    private void drawBackground(Canvas canvas) {
        paint.reset(); paint.setAntiAlias(true);
        paint.setShader(BG_GRADIENT);
        canvas.drawRect(0, 0, 1080, 1920, paint);
        paint.setShader(GLOW_GRADIENT);
        canvas.drawCircle(540, 920, 620, paint);
        paint.setShader(null);
    }

    private void drawBehindText(Canvas canvas, float t) {
        float pulse = 0.5f + 0.5f * (float) Math.sin(t * Math.PI * 2);
        int alpha = 112 + (int) (30 * pulse);
        paint.reset(); paint.setAntiAlias(true);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSkewX(-0.18f);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setLetterSpacing(0.05f);
        paint.setTextSize(205);
        // stroke pass, then translucent fill — lettering stays behind the X
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3);
        paint.setColor(Color.argb(150, 0, 95, 255));
        canvas.drawText("GAME", 540, 632, paint);
        canvas.drawText("SPACE", 540, 1412, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(alpha, 110, 215, 255));
        canvas.drawText("GAME", 540, 632, paint);
        canvas.drawText("SPACE", 540, 1412, paint);
        paint.setLetterSpacing(0f);
        paint.setTextSkewX(0f);
    }

    private void drawPortalRing(Canvas canvas, float t) {
        float cx = 540, cy = 920;
        float[][] rings = {
            {430, 34, DEEP, 150, 0.50f},
            {398, 22, BLUE, 205, -0.80f},
            {365, 13, CYAN, 235, 0.65f},
        };
        paint.reset(); paint.setAntiAlias(true);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int r = 0; r < rings.length; r++) {
            float rad = rings[r][0];
            paint.setStrokeWidth(rings[r][1]);
            paint.setColor((int) rings[r][2]);
            paint.setAlpha((int) rings[r][3]);
            float start = t * 360f * rings[r][4] + r * 47f;
            rect.set(cx - rad, cy - rad, cx + rad, cy + rad);
            for (int k = 0; k < 7; k++) {
                canvas.drawArc(rect, start + k * 51.4f, 31f, false, paint);
            }
        }
        // flame tongues licking outward around the portal
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 42; i++) {
            double ang = i / 42.0 * Math.PI * 2 + t * Math.PI * 2 * 0.28;
            float inner = 392f;
            float outer = 470f + 58f * (float) Math.sin(i * 2.7 + t * Math.PI * 2 * 1.5);
            float x1 = cx + (float) Math.cos(ang) * inner;
            float y1 = cy + (float) Math.sin(ang) * inner;
            float x2 = cx + (float) Math.cos(ang + 0.035) * (inner + 18);
            float y2 = cy + (float) Math.sin(ang + 0.035) * (inner + 18);
            float xt = cx + (float) Math.cos(ang + 0.018) * outer;
            float yt = cy + (float) Math.sin(ang + 0.018) * outer;
            paint.setColor(i % 3 == 0 ? BLUE : CYAN);
            paint.setAlpha(165);
            path.reset();
            path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(xt, yt); path.close();
            canvas.drawPath(path, paint);
        }
        paint.setAlpha(255);
    }

    private void flameBand(Canvas canvas, float baseY, float height, float phase,
                           int color, int alpha, float seed) {
        path.reset();
        path.moveTo(-80, 1960);
        int n = 34;
        for (int i = 0; i <= n; i++) {
            float x = -80 + 1240f * i / n;
            double wave = 0.52 + 0.28 * Math.sin(i * 1.73 + phase + seed)
                        + 0.20 * Math.sin(i * 3.91 - phase * 1.37 + seed * 2);
            double edge = 0.55 + 0.45 * Math.pow(Math.sin(Math.PI * i / n), 0.55);
            float y = baseY - height * (float) Math.max(0.08, wave) * (float) edge;
            path.lineTo(x, y);
        }
        path.lineTo(1160, 1960);
        path.close();
        paint.reset(); paint.setAntiAlias(true);
        paint.setColor(color); paint.setAlpha(alpha);
        paint.setMaskFilter(BLUR_FLAME);
        canvas.drawPath(path, paint);
        paint.setMaskFilter(null);
        paint.setAlpha(255);
    }

    private void drawFlames(Canvas canvas, float t) {
        float ph = t * (float) Math.PI * 2;
        flameBand(canvas, 1900, 320, ph, DEEP, 175, 1);
        flameBand(canvas, 1930, 256, ph * 1.23f + 2, BLUE, 190, 4);
        flameBand(canvas, 1960, 181, ph * 1.57f + 4, CYAN, 205, 7);
        flameBand(canvas, 1990, 107, ph * 2.03f + 1, PALE, 190, 9);
        // black-blue smoke tongues inside the fire
        flameBand(canvas, 2010, 218, ph * 0.91f + 5, Color.rgb(1, 5, 18), 118, 12);
    }

    private void drawBigX(Canvas canvas, float t) {
        float cx = 540, cy = 920;
        float pulse = 1f + 0.014f * (float) Math.sin(t * Math.PI * 2);
        float w = 590 * pulse, h = 700 * pulse;
        float x0 = cx - w / 2, x1 = cx + w / 2, y0 = cy - h / 2, y1 = cy + h / 2;
        float arm = w * 0.235f;
        float[][] pts = {
            {x0, y0}, {x0 + arm, y0}, {cx, cy - h * 0.10f}, {x1 - arm, y0}, {x1, y0},
            {cx + w * 0.155f, cy}, {x1, y1}, {x1 - arm, y1}, {cx, cy + h * 0.10f},
            {x0 + arm, y1}, {x0, y1}, {cx - w * 0.155f, cy},
        };
        path.reset();
        path.moveTo(pts[0][0], pts[0][1]);
        for (int i = 1; i < pts.length; i++) path.lineTo(pts[i][0], pts[i][1]);
        path.close();
        // outer glow
        paint.reset(); paint.setAntiAlias(true);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(46);
        paint.setColor(Color.argb(120, 0, 150, 255));
        paint.setMaskFilter(BLUR_GLOW);
        canvas.drawPath(path, paint);
        paint.setMaskFilter(null);
        // gradient body: pale ice -> cyan -> deep blue
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(X_GRADIENT);
        canvas.drawPath(path, paint);
        paint.setShader(null);
        // bright rim + inner energy seams + core
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(7);
        paint.setColor(Color.argb(235, 210, 250, 255));
        canvas.drawPath(path, paint);
        paint.setStrokeWidth(5);
        paint.setColor(Color.argb(105, 255, 255, 255));
        canvas.drawLine(cx - w * 0.36f, cy - h * 0.36f, cx + w * 0.36f, cy + h * 0.36f, paint);
        paint.setColor(Color.argb(120, 0, 35, 110));
        canvas.drawLine(cx + w * 0.36f, cy - h * 0.36f, cx - w * 0.36f, cy + h * 0.36f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(235, 235, 253, 255));
        canvas.drawCircle(cx, cy, 28, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(6);
        paint.setColor(CYAN);
        canvas.drawCircle(cx, cy, 28, paint);
    }

    private void drawEmbers(Canvas canvas, float t) {
        paint.reset(); paint.setAntiAlias(true);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < embers.length; i++) {
            double ang = embers[i][0] + t * Math.PI * 2 * embers[i][2];
            float rad = embers[i][1];
            float x = 540 + (float) Math.cos(ang) * rad;
            float y = 920 + (float) Math.sin(ang) * rad * 0.92f;
            float flick = 0.45f + 0.55f * Math.abs((float) Math.sin(t * Math.PI * 2 * 1.5 + i * 1.7));
            paint.setColor(i % 5 == 0 ? PALE : (i % 2 == 0 ? CYAN : BLUE));
            paint.setAlpha((int) (205 * flick));
            canvas.drawCircle(x, y, embers[i][3], paint);
        }
        paint.setAlpha(255);
    }

    private void drawProgress(Canvas canvas) {
        paint.reset(); paint.setAntiAlias(true);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(34);
        paint.setColor(Color.argb(190, 170, 220, 255));
        canvas.drawText("by Jawaadalah", 540, 1680, paint);
        float x0 = 110, x1 = 970, y = 1765;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(220, 10, 35, 80));
        rect.set(x0, y, x1, y + 20);
        canvas.drawRoundRect(rect, 10, 10, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        paint.setColor(Color.argb(150, 0, 150, 255));
        canvas.drawRoundRect(rect, 10, 10, paint);
        if (progress > 0) {
            float fx = x0 + (x1 - x0) * progress / 100f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(CYAN);
            rect.set(x0, y, fx, y + 20);
            canvas.drawRoundRect(rect, 10, 10, paint);
            paint.setColor(PALE);
            canvas.drawCircle(fx, y + 10, 14, paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setLetterSpacing(0.22f);
        paint.setTextSize(36);
        paint.setColor(Color.argb(230, 190, 235, 255));
        canvas.drawText("LOADING", x0, 1852, paint);
        paint.setLetterSpacing(0f);
        paint.setTextAlign(Paint.Align.RIGHT);
        paint.setTextSkewX(-0.18f);
        paint.setTextSize(48);
        paint.setColor(Color.rgb(240, 252, 255));
        canvas.drawText(progress + "%", x1, 1855, paint);
        paint.setTextSkewX(0f);
    }
}

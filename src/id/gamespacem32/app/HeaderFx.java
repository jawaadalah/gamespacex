package id.gamespacem32.app;
// FEATURE_HEADER_FIRE_FX_V260
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/** Animated header identity on user order (28 Des 2026): a red-black fire
 *  X logo, and a realistic fire strip with a rotating wheel under the
 *  GAMESPACEX name. Pure Canvas, no assets, stops when detached. */
public class HeaderFx {

    /** One smooth teardrop flame tongue with an S-curve body — curved
     *  bezier sides instead of straight triangles, so it reads as fire. */
    private static void flameTongue(Canvas c, Paint p, Path path, float x, float baseY,
                                    float w, float h, float sway, int color, int alpha) {
        p.setColor(color); p.setAlpha(alpha);
        float tipX = x + sway;
        path.reset();
        path.moveTo(x - w / 2, baseY);
        // Left side: bulge out low, taper into the tip.
        path.cubicTo(x - w * 0.58f, baseY - h * 0.34f,
                     x - w * 0.20f + sway * 0.4f, baseY - h * 0.72f,
                     tipX, baseY - h);
        // Right side back down with a soft inner curve.
        path.cubicTo(x + w * 0.24f + sway * 0.4f, baseY - h * 0.66f,
                     x + w * 0.56f, baseY - h * 0.30f,
                     x + w / 2, baseY);
        path.close();
        c.drawPath(path, p);
    }

    private static void fireBand(Canvas c, Paint p, Path path, float width, float baseY,
                                 float maxH, float t, int color, int alpha, float seed) {
        // Narrow overlapping tongues: dense, varied heights, constant sway.
        int n = Math.max(14, (int) (width / 15f));
        for (int i = 0; i < n; i++) {
            float x = (i + 0.5f) * width / n;
            float shape = 0.62f + 0.38f * (float) Math.sin(i * 2.39f + seed * 1.7f);
            float flick = shape
                + 0.20f * (float) Math.sin(t * 10f + i * 1.93f + seed)
                + 0.11f * (float) Math.sin(t * 19f + i * 3.7f + seed * 2f);
            float h = maxH * Math.max(0.22f, Math.min(1.12f, flick));
            float sway = (float) Math.sin(t * 5.2f + i * 1.7f + seed) * width / n * 0.55f;
            flameTongue(c, p, path, x, baseY, width / n * 2.1f, h, sway, color, alpha);
        }
    }

    /** Red-black fire X logo tile. */
    public static class LogoView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private final long start = System.currentTimeMillis();
        private boolean running = true;

        public LogoView(Context c) { super(c); }
        @Override protected void onDetachedFromWindow() {
            running = false;
            super.onDetachedFromWindow();
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            running = true;
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float t = (System.currentTimeMillis() - start) / 1000f;
            float r = w * 0.30f;
            rect.set(0, 0, w, h);
            c.save();
            path.reset(); path.addRoundRect(rect, r, r, Path.Direction.CW);
            c.clipPath(path);
            // Black-to-deep-red base.
            paint.reset(); paint.setAntiAlias(true);
            paint.setShader(new LinearGradient(0, 0, w, h,
                new int[]{ Color.rgb(38, 4, 6), Color.rgb(10, 2, 4), Color.rgb(70, 6, 8) },
                null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            // Layered realistic fire rising behind the X.
            fireBand(c, paint, path, w, h + 2, h * 0.78f, t, Color.rgb(120, 8, 4), 210, 1f);
            fireBand(c, paint, path, w, h + 2, h * 0.72f, t, Color.rgb(220, 38, 8), 235, 4f);
            fireBand(c, paint, path, w, h + 2, h * 0.50f, t, Color.rgb(255, 110, 20), 240, 7f);
            fireBand(c, paint, path, w, h + 2, h * 0.30f, t, Color.rgb(255, 196, 64), 245, 11f);
            // Black smoke wisps at the top.
            paint.setColor(Color.argb(90, 0, 0, 0));
            for (int i = 0; i < 4; i++) {
                float sx = w * (0.2f + 0.2f * i) + (float) Math.sin(t * 2f + i * 2.1f) * w * 0.05f;
                c.drawCircle(sx, h * 0.10f, w * 0.16f, paint);
            }
            // Embers.
            paint.setColor(Color.argb(230, 255, 170, 60));
            for (int i = 0; i < 10; i++) {
                float ex = (float) ((i * 37.7 + t * 23f * (1 + i % 3)) % w);
                float ey = h - (float) ((t * 34f * (1 + i % 4) + i * 19f) % h);
                c.drawCircle(ex, ey, 1.6f + (i % 3), paint);
            }
            // Precise polygon X: mathematically centered, symmetric arms,
            // white-hot gradient to red, glowing rim — no glyph offset.
            float xw = w * 0.56f, xh = h * 0.62f;
            float cx = w / 2f, cy = h * 0.46f;
            float x0 = cx - xw / 2, x1 = cx + xw / 2;
            float y0 = cy - xh / 2, y1 = cy + xh / 2;
            float arm = xw * 0.30f;
            float[][] pts = {
                {x0, y0}, {x0 + arm, y0}, {cx, cy - xh * 0.12f}, {x1 - arm, y0}, {x1, y0},
                {cx + xw * 0.20f, cy}, {x1, y1}, {x1 - arm, y1}, {cx, cy + xh * 0.12f},
                {x0 + arm, y1}, {x0, y1}, {cx - xw * 0.20f, cy},
            };
            path.reset();
            path.moveTo(pts[0][0], pts[0][1]);
            for (int i = 1; i < pts.length; i++) path.lineTo(pts[i][0], pts[i][1]);
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(0, y0, 0, y1,
                new int[]{ Color.WHITE, Color.rgb(255, 214, 170), Color.rgb(255, 70, 30) },
                null, Shader.TileMode.CLAMP));
            paint.setShadowLayer(h * 0.07f, 0, h * 0.02f, Color.argb(210, 255, 40, 0));
            c.drawPath(path, paint);
            paint.setShadowLayer(0, 0, 0, 0);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.2f, w * 0.018f));
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.argb(235, 255, 236, 220));
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            c.restore();
            // Rim.
            paint.reset(); paint.setAntiAlias(true);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, w * 0.025f));
            paint.setColor(Color.argb(190, 255, 90, 50));
            rect.set(1, 1, w - 1, h - 1);
            c.drawRoundRect(rect, r, r, paint);
            if (running) postInvalidateDelayed(33);
        }
    }

    /** Realistic fire strip with a rotating wheel behind it, placed
     *  directly under the GAMESPACEX name. */
    public static class FireWheelView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final long start = System.currentTimeMillis();
        private boolean running = true;

        public FireWheelView(Context c) { super(c); }
        @Override protected void onDetachedFromWindow() {
            running = false;
            super.onDetachedFromWindow();
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            running = true;
            invalidate();
        }
        private void wheel(Canvas c, float cx, float cy, float rad, float angleDeg, int alpha) {
            paint.reset(); paint.setAntiAlias(true);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            // Outer tyre ring with tread dashes.
            paint.setStrokeWidth(rad * 0.20f);
            paint.setColor(Color.argb(alpha, 30, 32, 44));
            c.drawCircle(cx, cy, rad, paint);
            paint.setStrokeWidth(rad * 0.10f);
            paint.setColor(Color.argb(alpha, 255, 80, 30));
            for (int i = 0; i < 12; i++) {
                double a = Math.toRadians(angleDeg + i * 30);
                float x1 = cx + (float) Math.cos(a) * rad * 0.92f;
                float y1 = cy + (float) Math.sin(a) * rad * 0.92f;
                float x2 = cx + (float) Math.cos(a) * rad * 1.10f;
                float y2 = cy + (float) Math.sin(a) * rad * 1.10f;
                c.drawLine(x1, y1, x2, y2, paint);
            }
            // Rim + spokes.
            paint.setStrokeWidth(rad * 0.09f);
            paint.setColor(Color.argb(alpha, 200, 225, 255));
            c.drawCircle(cx, cy, rad * 0.72f, paint);
            paint.setStrokeWidth(rad * 0.13f);
            paint.setColor(Color.argb(alpha, 120, 190, 255));
            for (int i = 0; i < 5; i++) {
                double a = Math.toRadians(angleDeg * 1.0 + i * 72);
                c.drawLine(cx, cy,
                    cx + (float) Math.cos(a) * rad * 0.72f,
                    cy + (float) Math.sin(a) * rad * 0.72f, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(alpha, 255, 120, 40));
            c.drawCircle(cx, cy, rad * 0.20f, paint);
            paint.setColor(Color.argb(alpha, 255, 240, 220));
            c.drawCircle(cx, cy, rad * 0.09f, paint);
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float t = (System.currentTimeMillis() - start) / 1000f;
            // Rotating wheels behind the fire: big right, small left.
            wheel(c, w - h * 0.58f, h * 0.44f, h * 0.44f, t * 140f, 255);
            wheel(c, h * 0.42f, h * 0.50f, h * 0.32f, -t * 190f, 220);
            // Realistic layered fire across the strip.
            paint.reset(); paint.setAntiAlias(true);
            paint.setStyle(Paint.Style.FILL);
            fireBand(c, paint, path, w, h + 2, h * 0.82f, t, Color.rgb(110, 6, 3), 195, 2f);
            fireBand(c, paint, path, w, h + 2, h * 0.64f, t, Color.rgb(215, 34, 6), 215, 5f);
            fireBand(c, paint, path, w, h + 2, h * 0.45f, t, Color.rgb(255, 105, 18), 230, 8f);
            fireBand(c, paint, path, w, h + 2, h * 0.27f, t, Color.rgb(255, 198, 70), 240, 13f);
            // Rising embers.
            paint.setColor(Color.argb(235, 255, 175, 70));
            for (int i = 0; i < 16; i++) {
                float ex = (float) ((i * 53.3 + t * 17f * (1 + i % 3)) % w);
                float ey = h - (float) ((t * 26f * (1 + i % 4) + i * 13f) % h);
                c.drawCircle(ex, ey, 1.4f + (i % 3) * 0.7f, paint);
            }
            if (running) postInvalidateDelayed(33);
        }
    }
}

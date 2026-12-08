package id.gamespacem32.app;
// FEATURE_ANIMATED_SPLASH: animated neural-network overlay for the splash screen.
// Faint node network + light pulses travelling along its edges + random lightning
// arcs that flicker and fade. Pure Canvas, ~30fps, stops when told to.
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class SparkView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random(42);
    private boolean running = true;
    private int w = 0, h = 0;
    private final List<float[]> nodes = new ArrayList<>();
    private final List<int[]> edges = new ArrayList<>();
    private final List<Pulse> pulses = new ArrayList<>();
    private Bolt bolt = null;
    private int frame = 0;

    private static final class Pulse { int edge; float t; float speed; }
    private static final class Bolt { List<float[]> pts; int life; int maxLife; }

    public SparkView(Context c) { super(c); }

    public void stop() { running = false; }

    private void build() {
        nodes.clear(); edges.clear(); pulses.clear();
        int n = 16;
        for (int i = 0; i < n; i++) nodes.add(new float[]{rnd.nextFloat() * w, rnd.nextFloat() * h * 0.82f});
        for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) {
            float dx = nodes.get(i)[0] - nodes.get(j)[0], dy = nodes.get(i)[1] - nodes.get(j)[1];
            if (dx * dx + dy * dy < (w * 0.42f) * (w * 0.42f)) edges.add(new int[]{i, j});
        }
        for (int i = 0; i < 10 && !edges.isEmpty(); i++) {
            Pulse pu = new Pulse(); pu.edge = rnd.nextInt(edges.size());
            pu.t = rnd.nextFloat(); pu.speed = 0.006f + rnd.nextFloat() * 0.014f; pulses.add(pu);
        }
    }

    private Bolt makeBolt() {
        Bolt b = new Bolt(); b.pts = new ArrayList<>(); b.maxLife = 7; b.life = b.maxLife;
        float x = w * (0.15f + rnd.nextFloat() * 0.7f), y = -10;
        b.pts.add(new float[]{x, y});
        int segs = 6 + rnd.nextInt(4);
        for (int i = 0; i < segs; i++) {
            y += h * 0.75f / segs;
            x += (rnd.nextFloat() - 0.5f) * w * 0.16f;
            b.pts.add(new float[]{x, y});
        }
        return b;
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (w != getWidth() || h != getHeight()) { w = getWidth(); h = getHeight(); if (w > 0 && h > 0) build(); }
        if (w == 0) { if (running) postInvalidateDelayed(33); return; }
        frame++;
        // FEATURE_PREMIUM_SPLASH_3D: rotating segmented aura rings around the brain
        // centre (ROG-style) — two dashed rings turning in opposite directions.
        float cx = w / 2f, cy = h * 0.40f, rr = Math.min(w, h) * 0.40f;
        p.setStyle(Paint.Style.STROKE);
        p.setPathEffect(new android.graphics.DashPathEffect(new float[]{46, 30}, 0));
        c.save(); c.rotate(frame * 0.55f, cx, cy);
        p.setStrokeWidth(3.2f); p.setColor(Color.argb(120, 0, 200, 255));
        c.drawCircle(cx, cy, rr, p); c.restore();
        c.save(); c.rotate(-frame * 0.38f, cx, cy);
        p.setStrokeWidth(2.0f); p.setColor(Color.argb(80, 90, 160, 255));
        c.drawCircle(cx, cy, rr * 0.86f, p); c.restore();
        p.setPathEffect(null);
        // light sweep: a soft glowing band travelling top-to-bottom over the brain
        float sweepY = ((frame * 7) % (h + 360)) - 180;
        android.graphics.LinearGradient grad = new android.graphics.LinearGradient(0, sweepY - 90, 0, sweepY + 90,
            new int[]{Color.argb(0, 0, 200, 255), Color.argb(42, 0, 200, 255), Color.argb(0, 0, 200, 255)},
            null, android.graphics.Shader.TileMode.CLAMP);
        p.setStyle(Paint.Style.FILL); p.setShader(grad);
        c.drawRect(0, sweepY - 90, w, sweepY + 90, p);
        p.setShader(null);
        // network edges (faint)
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.4f); p.setColor(Color.argb(46, 0, 200, 255));
        for (int[] e : edges) {
            float[] a = nodes.get(e[0]), b = nodes.get(e[1]);
            c.drawLine(a[0], a[1], b[0], b[1], p);
        }
        // nodes (soft glow dots)
        p.setStyle(Paint.Style.FILL);
        for (float[] nd : nodes) {
            p.setColor(Color.argb(60, 0, 200, 255)); c.drawCircle(nd[0], nd[1], 9, p);
            p.setColor(Color.argb(170, 160, 235, 255)); c.drawCircle(nd[0], nd[1], 2.6f, p);
        }
        // travelling light pulses along edges
        for (Pulse pu : pulses) {
            if (edges.isEmpty()) break;
            int[] e = edges.get(pu.edge % edges.size());
            float[] a = nodes.get(e[0]), b = nodes.get(e[1]);
            float x = a[0] + (b[0] - a[0]) * pu.t, y = a[1] + (b[1] - a[1]) * pu.t;
            p.setColor(Color.argb(70, 0, 200, 255)); c.drawCircle(x, y, 11, p);
            p.setColor(Color.argb(235, 190, 245, 255)); c.drawCircle(x, y, 3.4f, p);
            pu.t += pu.speed;
            if (pu.t > 1f) { pu.t = 0; pu.edge = rnd.nextInt(edges.size()); }
        }
        // lightning arcs: spawn, flicker, fade
        if (bolt == null && frame % 26 == 0 && rnd.nextFloat() < 0.6f) bolt = makeBolt();
        if (bolt != null) {
            int alpha = (int) (255 * (bolt.life / (float) bolt.maxLife));
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(7f); p.setColor(Color.argb(Math.min(90, alpha), 0, 180, 255));
            drawPolyline(c, bolt.pts, p);
            p.setStrokeWidth(2.4f); p.setColor(Color.argb(alpha, 210, 250, 255));
            drawPolyline(c, bolt.pts, p);
            if (--bolt.life <= 0) bolt = null;
        }
        if (running) postInvalidateDelayed(33);
    }
    private void drawPolyline(Canvas c, List<float[]> pts, Paint paint) {
        for (int i = 1; i < pts.size(); i++) c.drawLine(pts.get(i - 1)[0], pts.get(i - 1)[1], pts.get(i)[0], pts.get(i)[1], paint);
    }
}

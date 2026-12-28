package id.gamespacem32.app;
// FEATURE_TREND_CHART FEATURE_DASHBOARD_PRO_V230
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;
import java.util.ArrayList;

/** Pro live trend chart: the series always spans the FULL width (early
 *  samples stretch instead of hugging the right edge), drawn as a smooth
 *  curve with gradient fill and a glowing end dot. No duplicate value
 *  label — the card header row already shows the big number. */
public class TrendView extends View {
    private static final java.util.HashMap<String, ArrayList<Float>> HISTORY = new java.util.HashMap<>();
    private ArrayList<Float> data = new ArrayList<>();
    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private static final int MAX = 60;
    private int lineColor = Ui.ACCENT;
    private String label = "CPU";
    private final Paint gridP = new Paint();
    private final Paint lineP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txtP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);

    public TrendView(Context c) {
        super(c);
        gridP.setColor(Color.argb(42, 148, 175, 215)); gridP.setStrokeWidth(1);
        lineP.setStrokeWidth(5); lineP.setStyle(Paint.Style.STROKE);
        lineP.setStrokeJoin(Paint.Join.ROUND); lineP.setStrokeCap(Paint.Cap.ROUND);
        fillP.setStyle(Paint.Style.FILL);
        txtP.setTextSize(22);
        setup(Ui.ACCENT, "CPU");
    }

    public void setup(int color, String lbl) {
        lineColor = color; label = lbl;
        synchronized (HISTORY) {
            data = HISTORY.get(lbl);
            if (data == null) { data = new ArrayList<>(); HISTORY.put(lbl, data); }
        }
        lineP.setColor(color);
        invalidate();
    }

    public void addSample(float v) {
        if (v < 0 || Float.isNaN(v)) return;
        synchronized (HISTORY) {
            data.add(Math.max(0f, Math.min(100f, v)));
            while (data.size() > MAX) data.remove(0);
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        txtP.setColor(Color.argb(150, 150, 178, 218));
        for (int q = 1; q <= 3; q++) {
            float y = h * q / 4f;
            cv.drawLine(0, y, w, y, gridP);
            cv.drawText((100 - q * 25) + "", 4, y - 5, txtP);
        }
        java.util.ArrayList<Float> snap;
        synchronized (HISTORY) { snap = new java.util.ArrayList<>(data); }
        if (snap.size() >= 2) {
            // Full-width mapping at any sample count.
            float stepX = w / (float) (snap.size() - 1);
            float[] xs = new float[snap.size()];
            float[] ys = new float[snap.size()];
            for (int i = 0; i < snap.size(); i++) {
                xs[i] = i * stepX;
                ys[i] = h - (snap.get(i) / 100f) * (h - 14) - 7;
            }
            linePath.reset(); fillPath.reset();
            linePath.moveTo(xs[0], ys[0]);
            fillPath.moveTo(xs[0], h);
            fillPath.lineTo(xs[0], ys[0]);
            for (int i = 1; i < snap.size(); i++) {
                float mx = (xs[i - 1] + xs[i]) / 2f;
                float my = (ys[i - 1] + ys[i]) / 2f;
                linePath.quadTo(xs[i - 1], ys[i - 1], mx, my);
                fillPath.quadTo(xs[i - 1], ys[i - 1], mx, my);
            }
            linePath.lineTo(xs[xs.length - 1], ys[ys.length - 1]);
            fillPath.lineTo(xs[xs.length - 1], ys[ys.length - 1]);
            fillPath.lineTo(w, h);
            fillPath.close();
            fillP.setShader(new LinearGradient(0, 0, 0, h,
                Color.argb(96, Color.red(lineColor), Color.green(lineColor), Color.blue(lineColor)),
                Color.argb(6, Color.red(lineColor), Color.green(lineColor), Color.blue(lineColor)),
                Shader.TileMode.CLAMP));
            cv.drawPath(fillPath, fillP);
            fillP.setShader(null);
            cv.drawPath(linePath, lineP);
            // Glowing end dot on the latest value.
            float ex = xs[xs.length - 1], ey = ys[ys.length - 1];
            dotP.setColor(Color.argb(90, Color.red(lineColor), Color.green(lineColor), Color.blue(lineColor)));
            cv.drawCircle(ex, ey, 15, dotP);
            dotP.setColor(Color.WHITE);
            cv.drawCircle(ex, ey, 6.5f, dotP);
            dotP.setColor(lineColor);
            cv.drawCircle(ex, ey, 4f, dotP);
        }
    }
}

package id.gamespacem32.app;
// FEATURE_TREND_CHART
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import java.util.ArrayList;

/** Crypto-style live trend chart, ONE series per view (CPU and GPU got
 *  their own separate charts on user order so the lines never overlap).
 *  Scrolling 0-100% line with a soft fill, grid at 25/50/75%, and the
 *  latest value labelled in the corner. */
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
    private final Paint fillP = new Paint();
    private final Paint txtP = new Paint();

    public TrendView(Context c) {
        super(c);
        gridP.setColor(Color.argb(60, 148, 175, 215)); gridP.setStrokeWidth(1);
        lineP.setStrokeWidth(4); lineP.setStyle(Paint.Style.STROKE);
        lineP.setStrokeJoin(Paint.Join.ROUND); lineP.setStrokeCap(Paint.Cap.ROUND);
        fillP.setStyle(Paint.Style.FILL);
        txtP.setTextSize(24);
        setup(Ui.ACCENT, "CPU");
    }

    public void setup(int color, String lbl) {
        lineColor = color; label = lbl;
        synchronized (HISTORY) {
            data = HISTORY.get(lbl);
            if (data == null) { data = new ArrayList<>(); HISTORY.put(lbl, data); }
        }
        lineP.setColor(color);
        fillP.setColor(Color.argb(46, Color.red(color), Color.green(color), Color.blue(color)));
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
        txtP.setColor(Ui.MUTED);
        for (int q = 1; q <= 3; q++) {
            float y = h * q / 4f;
            cv.drawLine(0, y, w, y, gridP);
            cv.drawText((100 - q * 25) + "", 4, y - 4, txtP);
        }
        java.util.ArrayList<Float> snap;
        synchronized (HISTORY) { snap = new java.util.ArrayList<>(data); }
        if (snap.size() >= 2) {
            float stepX = w / (float) (MAX - 1);
            float x0 = w - (snap.size() - 1) * stepX;
            linePath.reset(); fillPath.reset();
            for (int i = 0; i < snap.size(); i++) {
                float x = x0 + i * stepX;
                float y = h - (snap.get(i) / 100f) * (h - 8) - 4;
                if (i == 0) { linePath.moveTo(x, y); fillPath.moveTo(x, y); }
                else { linePath.lineTo(x, y); fillPath.lineTo(x, y); }
            }
            fillPath.lineTo(w, h); fillPath.lineTo(x0, h); fillPath.close();
            cv.drawPath(fillPath, fillP);
            cv.drawPath(linePath, lineP);
            txtP.setColor(lineColor);
            txtP.setFakeBoldText(true);
            cv.drawText(label + " " + Math.round(snap.get(snap.size() - 1)) + "%", w - 130, 26, txtP);
            txtP.setFakeBoldText(false);
        }
    }
}

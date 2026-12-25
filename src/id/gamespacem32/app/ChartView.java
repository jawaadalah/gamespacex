package id.gamespacem32.app;
// FEATURE_HISTORY_CHART
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** Session history chart: RAM % (accent) and battery temperature (blue). */
public class ChartView extends View {
    // Static session buffers: the Tools tab view is rebuilt on every visit,
    // so instance lists always started empty and the chart never filled.
    private static final List<Float> RAM = new ArrayList<>();
    private static final List<Float> TEMP = new ArrayList<>();
    public final List<Float> ram = RAM;
    public final List<Float> temp = TEMP;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    public ChartView(Context c) { super(c); }
    public static void addGlobalSample(float ramPct, float tempC) {
        synchronized (RAM) {
            RAM.add(ramPct); TEMP.add(tempC);
            while (RAM.size() > 60) { RAM.remove(0); TEMP.remove(0); }
        }
    }
    public void addSample(float ramPct, float tempC) {
        addGlobalSample(ramPct, tempC);
        invalidate();
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2); p.setColor(Ui.LINE);
        for (int i = 1; i < 4; i++) { float y = getHeight() * i / 4f; c.drawLine(0, y, getWidth(), y, p); }
        drawLine(c, ram, 100f, Ui.ACCENT);
        drawLine(c, temp, 60f, Ui.BLUE);
        p.setStyle(Paint.Style.FILL); p.setTextSize(26); p.setColor(Ui.ACCENT);
        c.drawText(Lang.tr(getContext(), "— RAM %"), 12, 30, p); p.setColor(ColorHelper.BLUE_TEXT); c.drawText(Lang.tr(getContext(), "— Suhu (skala 60C)"), 150, 30, p);
    }
    private void drawLine(Canvas c, List<Float> src, float max, int color) {
        java.util.ArrayList<Float> data;
        synchronized (RAM) { data = new java.util.ArrayList<>(src); }
        if (data.size() < 2) return;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(color);
        float step = (float) getWidth() / 59f;
        for (int i = 1; i < data.size(); i++) {
            float x1 = (i - 1) * step, x2 = i * step;
            float y1 = getHeight() - (data.get(i - 1) / max) * getHeight();
            float y2 = getHeight() - (data.get(i) / max) * getHeight();
            c.drawLine(x1, y1, x2, y2, p);
        }
    }
    static final class ColorHelper { static final int BLUE_TEXT = android.graphics.Color.rgb(120, 180, 255); }
}

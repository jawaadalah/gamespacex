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
    public final List<Float> ram = new ArrayList<>();
    public final List<Float> temp = new ArrayList<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    public ChartView(Context c) { super(c); }
    public void addSample(float ramPct, float tempC) {
        ram.add(ramPct); temp.add(tempC);
        while (ram.size() > 60) { ram.remove(0); temp.remove(0); }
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
    private void drawLine(Canvas c, List<Float> data, float max, int color) {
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

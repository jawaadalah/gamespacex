package id.gamespacem32.app;
// FEATURE_PING_GRAPH
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** Mini line chart of recent ping samples (ms), drawn on Canvas.
 *  Scale tops at 300 ms; newer samples enter from the right. */
public class PingView extends View {
    private final List<Float> data = new ArrayList<>();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    public PingView(Context c) {
        super(c);
        line.setColor(Color.rgb(0, 229, 255));
        line.setStrokeWidth(3f);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        grid.setColor(Color.argb(60, 140, 163, 191));
        grid.setStrokeWidth(1f);
    }
    public void setData(List<Float> samples) {
        data.clear();
        data.addAll(samples);
        invalidate();
    }
    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        int w = getWidth(), hh = getHeight();
        if (w == 0 || hh == 0) return;
        cv.drawLine(0, hh - 2, w, hh - 2, grid);
        cv.drawLine(0, hh / 2f, w, hh / 2f, grid);
        if (data.size() < 2) return;
        float step = w / 47f;
        float prevX = -1, prevY = -1;
        for (int i = 0; i < data.size(); i++) {
            float x = w - (data.size() - 1 - i) * step;
            float v = Math.min(300f, data.get(i));
            float y = hh - 4 - (v / 300f) * (hh - 10);
            if (prevX >= 0) cv.drawLine(prevX, prevY, x, y, line);
            prevX = x; prevY = y;
        }
    }
}

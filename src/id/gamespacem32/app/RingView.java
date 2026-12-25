package id.gamespacem32.app;
// FEATURE_DASHBOARD_RING
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

public class RingView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private float pct = 0f; private String center = "0%"; private String sub = "";
    public RingView(Context c) { super(c); }
    public void setData(float p, String centerText, String subText) {
        pct = Float.isNaN(p) ? 0f : Math.max(0f, Math.min(100f, p));
        center = centerText; sub = subText; invalidate();
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float size = Math.min(getWidth(), getHeight()); float stroke = size * 0.10f; float pad = stroke / 2 + 4;
        oval.set(pad, pad, size - pad, size - pad);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(stroke); paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(Ui.LINE); c.drawArc(oval, 0, 360, false, paint);
        if (pct > 0) { paint.setColor(Ui.ACCENT); c.drawArc(oval, -90, 360f * Math.min(pct, 100f) / 100f, false, paint); }
        paint.setStyle(Paint.Style.FILL); paint.setStrokeWidth(1); paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(Ui.INK); paint.setFakeBoldText(true); paint.setTextSize(size * 0.24f);
        c.drawText(center, size / 2, size / 2 + size * 0.02f, paint);
        paint.setFakeBoldText(false); paint.setColor(Ui.MUTED); paint.setTextSize(size * 0.10f);
        c.drawText(sub, size / 2, size / 2 + size * 0.20f, paint);
    }
}

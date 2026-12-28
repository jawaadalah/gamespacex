package id.gamespacem32.app;
// FEATURE_DASHBOARD_RING FEATURE_DASHBOARD_PRO_V230
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;

/** Pro RAM ring: sweep-gradient arc (blue -> cyan -> pale), soft track,
 *  and eased animation toward each new value instead of jumping. */
public class RingView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private float pct = 0f;
    private float displayPct = 0f;
    private String center = "0%"; private String sub = "";
    public RingView(Context c) { super(c); }
    public void setData(float p, String centerText, String subText) {
        pct = Float.isNaN(p) ? 0f : Math.max(0f, Math.min(100f, p));
        center = centerText; sub = subText; invalidate();
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float size = Math.min(getWidth(), getHeight());
        float stroke = size * 0.10f; float pad = stroke / 2 + 5;
        oval.set(pad, pad, size - pad, size - pad);
        displayPct += (pct - displayPct) * 0.14f;
        if (Math.abs(pct - displayPct) < 0.15f) displayPct = pct;
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setShader(null);
        paint.setColor(Color.argb(70, 70, 120, 190));
        c.drawArc(oval, 0, 360, false, paint);
        if (displayPct > 0.2f) {
            paint.setShader(new SweepGradient(size / 2, size / 2,
                new int[]{ Ui.BLUE, Ui.ACCENT, Color.rgb(190, 245, 255), Ui.ACCENT },
                new float[]{ 0f, 0.45f, 0.8f, 1f }));
            c.drawArc(oval, -90, 360f * Math.min(displayPct, 100f) / 100f, false, paint);
            paint.setShader(null);
        }
        paint.setStyle(Paint.Style.FILL); paint.setStrokeWidth(1);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(Ui.INK); paint.setFakeBoldText(true);
        paint.setTextSize(size * 0.25f);
        c.drawText(center, size / 2, size / 2 + size * 0.02f, paint);
        paint.setFakeBoldText(false); paint.setColor(Ui.MUTED);
        paint.setTextSize(size * 0.098f);
        c.drawText(sub, size / 2, size / 2 + size * 0.20f, paint);
        if (displayPct != pct) postInvalidateDelayed(16);
    }
}

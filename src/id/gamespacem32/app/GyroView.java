package id.gamespacem32.app;
// FEATURE_GYRO_TEST
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** Gyroscope test target: concentric rings with a ball that drifts with the
 *  device rotation, so the user can feel gyro sensitivity and drift. */
public class GyroView extends View {
    private float bx = 0f, by = 0f; // -1..1
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ball = new Paint(Paint.ANTI_ALIAS_FLAG);
    public GyroView(Context c) {
        super(c);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2.5f);
        ball.setStyle(Paint.Style.FILL);
        ball.setColor(Color.rgb(0, 229, 255));
    }
    public void setBall(float x, float y) {
        bx = Math.max(-1f, Math.min(1f, x));
        by = Math.max(-1f, Math.min(1f, y));
        invalidate();
    }
    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) - 8;
        ring.setColor(Color.rgb(59, 130, 246));
        cv.drawCircle(cx, cy, r, ring);
        ring.setColor(Color.argb(140, 0, 229, 255));
        cv.drawCircle(cx, cy, r * 0.62f, ring);
        cv.drawCircle(cx, cy, r * 0.3f, ring);
        cv.drawLine(cx - r, cy, cx + r, cy, ring);
        cv.drawLine(cx, cy - r, cx, cy + r, ring);
        cv.drawCircle(cx + bx * r * 0.9f, cy + by * r * 0.9f, r * 0.14f, ball);
    }
}

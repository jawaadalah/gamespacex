package id.gamespacem32.app;
// FEATURE_COMPASS
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** PUBG compass tape: a scrolling degree strip around the current heading.
 *  Top row shows the numeric heading, bottom row the tape with cardinal
 *  labels every 45 degrees and ticks every 15 degrees. The heading follows
 *  the PHONE orientation (rotation-matrix azimuth, remapped for landscape),
 *  not the game character — an honest callout aid, nothing more. */
public class CompassView extends View {
    public volatile float heading = 0; // 0 = N, clockwise
    private final Paint bgP, tickP, txtP, cardP, centerP, numP;

    public CompassView(Context c) {
        super(c);
        bgP = new Paint(); bgP.setColor(Color.argb(150, 5, 11, 26)); bgP.setStyle(Paint.Style.FILL);
        tickP = new Paint(); tickP.setColor(Ui.MUTED); tickP.setStrokeWidth(3);
        txtP = new Paint(); txtP.setTextSize(27); txtP.setTextAlign(Paint.Align.CENTER); txtP.setFakeBoldText(true);
        cardP = new Paint(); cardP.setTextSize(27); cardP.setTextAlign(Paint.Align.CENTER); cardP.setFakeBoldText(true);
        centerP = new Paint(); centerP.setColor(Ui.ACCENT); centerP.setStrokeWidth(5);
        numP = new Paint(); numP.setColor(Ui.ACCENT); numP.setTextSize(26); numP.setTextAlign(Paint.Align.CENTER); numP.setFakeBoldText(true);
    }

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        cv.drawRoundRect(0, 0, w, h, 16, 16, bgP);
        cv.drawText(((int) heading) + "°", w / 2f, 28, numP);
        float pxPerDeg = w / 120f; // 120-degree window
        float mid = w / 2f;
        int startDeg = (int) Math.floor(heading - 60);
        for (int d = startDeg; d <= heading + 60; d++) {
            int deg = ((d % 360) + 360) % 360;
            float x = mid + (d - heading) * pxPerDeg;
            if (deg % 45 == 0) {
                cv.drawLine(x, h - 26, x, h - 10, tickP);
                String lbl = deg == 0 ? "N" : deg == 45 ? "NE" : deg == 90 ? "E" : deg == 135 ? "SE"
                    : deg == 180 ? "S" : deg == 225 ? "SW" : deg == 270 ? "W" : "NW";
                cardP.setColor(deg == 0 ? Ui.RED : Ui.INK);
                cv.drawText(lbl, x, h - 32, cardP);
            } else if (deg % 15 == 0) {
                cv.drawLine(x, h - 17, x, h - 10, tickP);
            }
        }
        cv.drawLine(mid, 34, mid, h - 4, centerP);
    }
}

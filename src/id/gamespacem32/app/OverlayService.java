package id.gamespacem32.app;
// FEATURE_OVERLAY_FLOATING FEATURE_GAME_ASSIST FEATURE_CROSSHAIR
import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.Surface;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import java.io.BufferedReader;
import java.io.FileReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.Locale;

/** Floating chip overlay: live RAM / battery / temperature, draggable.
 *  Tap opens a quick panel: window brightness slider, volume slider,
 *  DND settings shortcut, quick boost, close button. Runs as a foreground service.
 *  FEATURE_GAME_ASSIST: crosshair window (touch-through), live ping in chip,
 *  session timer in chip, wake lock, low-battery warning — all driven by
 *  "assist_" SharedPreferences, re-read every tick so changes apply live.
 *  FEATURE_UNIVERSAL_SUPPORT: NotificationChannel only on API 26+, plain
 *  Notification.Builder below that; overlay window type falls back pre-26. */
public class OverlayService extends Service {
    private WindowManager wm; private View chip; private View panel; private TextView chipText;
    private android.widget.LinearLayout ringBox;
    private WindowManager.LayoutParams chipParams; private final Handler h = new Handler(Looper.getMainLooper());
    private boolean panelOpen = false;
    private SharedPreferences sp;
    private long startMillis = 0;
    private boolean blinkPhase = false;
    // Game Assist state
    private CrosshairView crosshair; private WindowManager.LayoutParams crossParams;
    // FEATURE_GRENADE_GUIDE window
    private GrenadeGuideView grenadeGuide;
    private volatile long lastPingMs = -2; // -2 = not measured yet, -1 = failed
    private Thread pingThread; private volatile boolean pingRunning = false;
    private PowerManager.WakeLock wakeLock;
    public static volatile boolean running = false;
    // FEATURE_EDGE_SHIELD state
    private View edgeL, edgeR, edgeB;
    private WindowManager.LayoutParams edgeLp, edgeRp, edgeBp;
    // FEATURE_BREAK_REMINDER + FEATURE_SESSION_HISTORY + FEATURE_PING_GRAPH state
    private boolean breakShown = false;
    private final java.util.ArrayDeque<Float> pingSamples = new java.util.ArrayDeque<>();
    private PingView pingView;
    // FEATURE_COMPASS state
    private CompassView compass;
    private WindowManager.LayoutParams compassParams;
    private SensorManager sensorMgr;
    private SensorEventListener compassListener;
    private float[] gravArr, magArr;
    private float compassSmooth = -1;
    private long lastCompassUi = 0;
    // FEATURE_ZONE_TIMER state
    private String lastZoneKey = "";
    // FEATURE_CHIP_CPU_GPU sampler state
    private long prevCpuTotal = -1, prevCpuIdle = -1;
    private String gpuPathCache;
    private static long[] cpuMaxFreqCache;
    // FEATURE_CHIP_STYLES state
    private int lastChipStyle = -1; private int lastRingSize = -1;
    private int lastChipPos = -1;
    private int lastChipCustomX = Integer.MIN_VALUE, lastChipCustomY = Integer.MIN_VALUE;
    // FEATURE_DOUBLE_TAP_ASSIST: double-tap on the chip runs a chosen
    // GameSpaceX action. It never injects taps into other apps/games.
    private long lastTapAt = 0;
    private Runnable pendingSingleTap;
    // FEATURE_FPS_OVERLAY state: Choreographer frame counter in this service
    private Choreographer choreographer;
    private Choreographer.FrameCallback frameCb;
    private boolean fpsRunning = false;
    private int frameCount = 0;
    private long fpsWindowStart = 0;
    private volatile int currentFps = -1;
    private boolean destroyed = false;
    private int lastOpacity = -1; private int lastTextSize = -1;
    private int lastCrossStyle = -1; private int lastCrossColor = -1; private int lastCrossSize = -1;
    private volatile int pingGeneration = 0;
    private String lastForegroundGame = null;
    private long lastFgCheckAt = 0;

    @Override public IBinder onBind(Intent i) { return null; }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
    }

    @Override public void onCreate() {
        super.onCreate();
        sp = getSharedPreferences("gs", MODE_PRIVATE);
        PerformanceEngine.ensureMigrated(sp);
        startMillis = System.currentTimeMillis();
        Notification n;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("gs_overlay", "GameSpaceX Overlay", NotificationManager.IMPORTANCE_LOW));
            n = new Notification.Builder(this, "gs_overlay").setContentTitle("GameSpaceX")
                .setContentText("Overlay mode game aktif").setSmallIcon(android.R.drawable.ic_dialog_info).build();
        } else {
            n = new Notification.Builder(this).setContentTitle("GameSpaceX")
                .setContentText("Overlay mode game aktif").setSmallIcon(android.R.drawable.ic_dialog_info).build();
        }
        try { startForeground(7, n); } catch (Throwable t) { /* keep service alive; overlay still works */ }
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        float opacity = Math.max(30, Math.min(100, sp.getInt("overlay_opacity", 90))) / 100f;
        int sizeSp = Math.max(10, Math.min(20, sp.getInt("overlay_size", 12)));
        lastOpacity = sp.getInt("overlay_opacity", 90); lastTextSize = sizeSp;
        chipText = Ui.tv(this, "...", sizeSp, Ui.INK, true);
        chipText.setBackground(Ui.bg(Ui.CARD2, 30, 2)); chipText.setPadding(28, 14, 28, 14); chipText.setAlpha(opacity);
        // FEATURE_CHIP_RING_PER_ITEM_V292: Lingkaran style = one small ring
        // per stat item (user correction: not one big circle with the whole
        // line spilling out). chip root holds text chip + ring row.
        android.widget.FrameLayout chipRoot = new android.widget.FrameLayout(this);
        ringBox = new android.widget.LinearLayout(this);
        ringBox.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        ringBox.setVisibility(View.GONE);
        chipRoot.addView(chipText);
        chipRoot.addView(ringBox);
        chip = chipRoot;
        chipParams = new WindowManager.LayoutParams(-2, -2, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        chipParams.gravity = Gravity.TOP | Gravity.START; chipParams.x = 24; chipParams.y = 120;
        chip.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy; float tx, ty; long downAt;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    // Normalize to TOP|START so dragging and the saved custom
                    // position mean the same thing from every preset.
                    if (chipParams.gravity != (Gravity.TOP | Gravity.START)) {
                        int[] loc = new int[2];
                        chip.getLocationOnScreen(loc);
                        chipParams.gravity = Gravity.TOP | Gravity.START;
                        chipParams.x = loc[0]; chipParams.y = loc[1];
                        try { wm.updateViewLayout(chip, chipParams); } catch (Throwable ignored) {}
                    }
                    sx = chipParams.x; sy = chipParams.y; tx = e.getRawX(); ty = e.getRawY();
                    downAt = System.currentTimeMillis();
                    return true;
                }
                if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    chipParams.x = sx + (int) (e.getRawX() - tx); chipParams.y = sy + (int) (e.getRawY() - ty);
                    try { wm.updateViewLayout(chip, chipParams); } catch (Throwable ignored) {}
                    return true;
                }
                if (e.getAction() == MotionEvent.ACTION_UP) {
                    float moved = Math.abs(e.getRawX() - tx) + Math.abs(e.getRawY() - ty);
                    boolean tap = System.currentTimeMillis() - downAt < 300
                        && moved < Ui.dp(OverlayService.this, 12);
                    if (!tap) {
                        // Drag finished: remember this exact spot (Bebas).
                        cancelPendingSingleTap();
                        if (moved >= Ui.dp(OverlayService.this, 12)) {
                            sp.edit().putInt("chip_pos", 3)
                                .putInt("chip_custom_x", chipParams.x)
                                .putInt("chip_custom_y", chipParams.y).apply();
                            lastChipPos = 3;
                            lastChipCustomX = chipParams.x; lastChipCustomY = chipParams.y;
                        }
                        return true;
                    }
                    onChipTap();
                    return true;
                }
                if (e.getAction() == MotionEvent.ACTION_CANCEL) cancelPendingSingleTap();
                return e.getAction() == MotionEvent.ACTION_CANCEL;
            }
        });
        try {
            wm.addView(chip, chipParams);
        } catch (Throwable t) {
            // Overlay permission revoked between check and addView: stop
            // cleanly instead of crashing the service.
            stopSelf();
            return;
        }
        running = true;
        applyChipStyle();
        applyChipPos();
        applyAssist();
        h.post(tick);
    }
    /** FEATURE_CHIP_STYLES: seven chip looks — 0 Klasik, 1 Minimal,
     *  2 Neon, 3 Kaca, 4 Kotak, 5 Lingkaran (ring like the dashboard RAM
     *  ring, user order 28 Des 2026), 6 Diagonal (split-diagonal X
     *  Raksasa identity). Re-applied live when the pref changes. */
    private static class RingChipBg extends android.graphics.drawable.Drawable {
        // FEATURE_CHIP_RING_VALUE_V293: arc sweep follows the real value.
        // FEATURE_CHIP_RING_COLOR_V294: arc color = safety state —
        // green safe, yellow mid, red near max (danger 0..1).
        float fraction = 0.75f;
        float danger = 0f;
        private final android.graphics.Paint paint =
            new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY();
            float r = Math.min(b.width(), b.height()) / 2f - 4f;
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(android.graphics.Color.argb(215, 8, 22, 50));
            c.drawCircle(cx, cy, r, paint);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeWidth(7f);
            paint.setColor(android.graphics.Color.rgb(24, 52, 96));
            c.drawCircle(cx, cy, r - 5f, paint);
            int arcColor = danger >= 0.8f ? android.graphics.Color.rgb(255, 70, 60)
                : danger >= 0.5f ? android.graphics.Color.rgb(255, 200, 40)
                : android.graphics.Color.rgb(40, 220, 120);
            paint.setShader(null);
            paint.setColor(arcColor);
            float sweepDeg = Math.max(0f, Math.min(1f, fraction)) * 360f;
            c.drawArc(new android.graphics.RectF(cx - r + 5f, cy - r + 5f,
                cx + r - 5f, cy + r - 5f), -90f, sweepDeg, false, paint);
            paint.setShader(null);
        }
        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
    private static class DiagonalChipBg extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint =
            new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(new android.graphics.RectF(b), 26f, 26f,
                android.graphics.Path.Direction.CW);
            c.save(); c.clipPath(clip);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(android.graphics.Color.rgb(5, 12, 30));
            c.drawRect(b, paint);
            android.graphics.Path split = new android.graphics.Path();
            split.moveTo(b.left, b.top);
            split.lineTo(b.right, b.top);
            split.lineTo(b.right, b.top + b.height() * 0.42f);
            split.lineTo(b.left, b.bottom);
            split.close();
            paint.setColor(android.graphics.Color.rgb(12, 48, 110));
            c.drawPath(split, paint);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(5f);
            paint.setColor(android.graphics.Color.rgb(0, 220, 255));
            c.drawLine(b.left, b.bottom, b.right, b.top + b.height() * 0.42f, paint);
            c.restore();
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setColor(android.graphics.Color.argb(190, 0, 190, 255));
            c.drawRoundRect(new android.graphics.RectF(b), 26f, 26f, paint);
        }
        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
    private void applyChipStyle() {
        if (chipText == null || sp == null) return;
        int st = Math.max(0, Math.min(6, sp.getInt("chip_style", 0)));
        lastChipStyle = st;
        int bgColor = Ui.CARD2, radius = 30, stroke = 2, txt = Ui.INK, padX = 28, padY = 14;
        switch (st) {
            case 1: bgColor = Color.argb(105, 5, 11, 26); radius = 14; stroke = 0; padX = 18; padY = 8; break;
            case 2: bgColor = Color.rgb(5, 11, 26); radius = 30; stroke = 3; txt = Ui.ACCENT; break;
            case 3: bgColor = Color.argb(72, 120, 180, 255); radius = 20; stroke = 1; break;
            case 4: bgColor = Ui.CARD; radius = 8; stroke = 1; break;
            default: break;
        }
        chipText.setMinWidth(0); chipText.setMinHeight(0);
        chipText.setGravity(android.view.Gravity.CENTER);
        if (st == 5) {
            // Lingkaran per item: rings are built in updateChip().
            chipText.setBackground(Ui.bg(Ui.CARD2, radius, stroke));
        } else if (st == 6) {
            chipText.setBackground(new DiagonalChipBg());
        } else if (st == 0) {
            // Pro classic: layered blue gradient pill with hairline stroke.
            android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    new int[]{ android.graphics.Color.rgb(22, 46, 92),
                               android.graphics.Color.rgb(10, 24, 54) });
            g.setCornerRadius(radius);
            g.setStroke(2, android.graphics.Color.argb(190, 0, 190, 255));
            chipText.setBackground(g);
        } else {
            chipText.setBackground(Ui.bg(bgColor, radius, stroke));
        }
        chipText.setTextColor(txt);
        chipText.setPadding(padX, padY, padX, padY);
        chipText.setAlpha(Math.max(30, Math.min(100, sp.getInt("overlay_opacity", 90))) / 100f);
    }
    /** Chip position presets — 0 kiri atas, 1 tengah atas, 2 kanan atas,
     *  3 Bebas (exact spot from dragging the chip or the position sliders). */
    private void applyChipPos() {
        if (chipParams == null || sp == null) return;
        int pos = Math.max(0, Math.min(3, sp.getInt("chip_pos", 0)));
        lastChipPos = pos;
        if (pos == 3) {
            int cx = sp.getInt("chip_custom_x", 24);
            int cy = sp.getInt("chip_custom_y", 120);
            lastChipCustomX = cx; lastChipCustomY = cy;
            android.graphics.Point sz = new android.graphics.Point();
            try { wm.getDefaultDisplay().getSize(sz); } catch (Throwable ignored) {}
            chipParams.gravity = Gravity.TOP | Gravity.START;
            chipParams.x = Math.max(0, Math.min(Math.max(0, sz.x - 80), cx));
            chipParams.y = Math.max(0, Math.min(Math.max(0, sz.y - 60), cy));
        } else {
            chipParams.y = 120;
            if (pos == 1) { chipParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; chipParams.x = 0; }
            else if (pos == 2) { chipParams.gravity = Gravity.TOP | Gravity.END; chipParams.x = 24; }
            else { chipParams.gravity = Gravity.TOP | Gravity.START; chipParams.x = 24; }
        }
        if (chip != null && wm != null) { try { wm.updateViewLayout(chip, chipParams); } catch (Throwable ignored) {} }
    }

    private void cancelPendingSingleTap() {
        if (pendingSingleTap != null) {
            h.removeCallbacks(pendingSingleTap);
            pendingSingleTap = null;
        }
        lastTapAt = 0;
    }

    /** One tap opens the panel; with Double Tap Assist on, the single tap
     *  waits one interval so a second tap can run the chosen action. */
    private void onChipTap() {
        try {
            if (!sp.getBoolean("dtap_on", false)) { togglePanel(); return; }
            int interval = Math.max(180, Math.min(600, sp.getInt("dtap_interval", 320)));
            long now = System.currentTimeMillis();
            if (pendingSingleTap != null && now - lastTapAt <= interval) {
                h.removeCallbacks(pendingSingleTap);
                pendingSingleTap = null;
                lastTapAt = 0;
                runDoubleTapAction();
                return;
            }
            lastTapAt = now;
            pendingSingleTap = () -> {
                pendingSingleTap = null;
                lastTapAt = 0;
                if (!destroyed) togglePanel();
            };
            h.postDelayed(pendingSingleTap, interval);
        } catch (Throwable ignored) {}
    }

    private void runDoubleTapAction() {
        try {
            int action = Math.max(0, Math.min(4, sp.getInt("dtap_action", 0)));
            try {
                android.os.Vibrator vb = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (vb != null) vb.vibrate(35);
            } catch (Throwable ignored) {}
            switch (action) {
                case 1:
                    if (panelOpen) togglePanel();
                    CaptureActivity.launch(this, "shot");
                    break;
                case 2:
                    if (CaptureService.recording) {
                        Intent si = new Intent(this, CaptureService.class);
                        si.setAction(CaptureService.ACTION_STOP);
                        try { startService(si); } catch (Throwable ignored) {}
                    } else CaptureActivity.launch(this, "record");
                    if (panelOpen) togglePanel();
                    break;
                case 3:
                    CaptureService.addMarker(this, "M");
                    Toast.makeText(this, Lang.tr(this, "⚑ Momen ditandai — daftarnya di Tools > Game Assist"),
                        Toast.LENGTH_SHORT).show();
                    break;
                case 4: {
                    boolean on = !sp.getBoolean("pubg_match", false);
                    applyMatchMode(this, sp, on);
                    Toast.makeText(this, Lang.tr(this, on
                        ? "🎯 Mode Match PUBG: AKTIF" : "🎯 Mode Match PUBG: mati"),
                        Toast.LENGTH_SHORT).show();
                    break;
                }
                default:
                    quickBoost(PerformanceEngine.TRIGGER_QUICK);
                    break;
            }
        } catch (Throwable ignored) {}
    }

    // ---------- Game Assist ----------
    /** Re-reads assist_ prefs and syncs crosshair + wakelock. Called on start and every tick. */
    private void applyAssist() {
        if (wm == null || sp == null) return;
        boolean crossOn = sp.getBoolean("assist_crosshair", false);
        if (crossOn && crosshair == null) {
            crosshair = new CrosshairView(this);
            int sizePx = Ui.dp(this, Math.max(8, Math.min(40, sp.getInt("assist_cross_size", 24))));
            crossParams = new WindowManager.LayoutParams(sizePx, sizePx, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
            crossParams.gravity = Gravity.CENTER;
            try { wm.addView(crosshair, crossParams); } catch (Throwable t) { crosshair = null; }
        } else if (!crossOn && crosshair != null) {
            try { wm.removeView(crosshair); } catch (Throwable ignored) {}
            crosshair = null;
        }
        if (crosshair != null) {
            int style = Math.max(0, Math.min(3, sp.getInt("assist_cross_style", 1)));
            int color = Math.max(0, Math.min(3, sp.getInt("assist_cross_color", 0)));
            int sizeDp = Math.max(8, Math.min(40, sp.getInt("assist_cross_size", 24)));
            crosshair.style = style;
            crosshair.colorIdx = color;
            int sizePx = Ui.dp(this, sizeDp);
            int dx = Ui.dp(this, Math.max(-60, Math.min(60, sp.getInt("assist_cross_dx", 0))));
            int dy = Ui.dp(this, Math.max(-60, Math.min(60, sp.getInt("assist_cross_dy", 0))));
            if (crossParams != null && (crossParams.width != sizePx || crossParams.height != sizePx
                    || crossParams.x != dx || crossParams.y != dy)) {
                crossParams.width = sizePx; crossParams.height = sizePx;
                crossParams.x = dx; crossParams.y = dy;
                try { wm.updateViewLayout(crosshair, crossParams); } catch (Throwable ignored) {}
            }
            // Only redraw when something actually changed (was: every tick).
            if (style != lastCrossStyle || color != lastCrossColor || sizeDp != lastCrossSize) {
                lastCrossStyle = style; lastCrossColor = color; lastCrossSize = sizeDp;
                crosshair.invalidate();
            }
        }
        // FEATURE_GRENADE_GUIDE window sync (static elevation fan, touch-through)
        boolean ggOn = sp.getBoolean("pubg_grenade_guide", false);
        if (ggOn && grenadeGuide == null) {
            grenadeGuide = new GrenadeGuideView(this);
            WindowManager.LayoutParams gp = new WindowManager.LayoutParams(Ui.dp(this, 300), Ui.dp(this, 190), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
            gp.gravity = Gravity.CENTER; gp.y = -Ui.dp(this, 30);
            try { wm.addView(grenadeGuide, gp); } catch (Throwable t) { grenadeGuide = null; }
        } else if (!ggOn && grenadeGuide != null) {
            try { wm.removeView(grenadeGuide); } catch (Throwable ignored) {}
            grenadeGuide = null;
        }
        boolean wlOn = sp.getBoolean("assist_wakelock", false);
        if (wlOn && (wakeLock == null || !wakeLock.isHeld())) {
            try {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm == null) return;
                wakeLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "GameSpaceX:assist");
                wakeLock.setReferenceCounted(false);
                // Bounded hold; applyAssist re-acquires on tick while enabled,
                // so a forgotten overlay cannot pin the screen on forever.
                wakeLock.acquire(4 * 60 * 60 * 1000L);
            } catch (Throwable ignored) {}
        } else if (!wlOn && wakeLock != null && wakeLock.isHeld()) {
            try { wakeLock.release(); } catch (Throwable ignored) {}
        }
        boolean pingOn = sp.getBoolean("assist_ping", false);
        if (pingOn && !pingRunning) startPingThread();
        if (!pingOn && pingRunning) {
            pingRunning = false; pingGeneration++;
            if (pingThread != null) pingThread.interrupt();
        }
        boolean fpsOn = sp.getBoolean("assist_fps", false);
        if (fpsOn && !fpsRunning) startFpsCounter();
        if (!fpsOn && fpsRunning) stopFpsCounter();
        applyEdgeShield();
        applyCompass();
    }
    /** FEATURE_COMPASS: PUBG heading tape, top-center, touch-through. Heading
     *  comes from accelerometer + magnetometer fused through the rotation
     *  matrix, remapped for the current display rotation, lightly smoothed. */
    private void applyCompass() {
        boolean on = sp.getBoolean("pubg_compass", false);
        if (on && compass == null) {
            compass = new CompassView(this);
            android.graphics.Point sz = new android.graphics.Point();
            wm.getDefaultDisplay().getSize(sz);
            compassParams = new WindowManager.LayoutParams((int) (sz.x * 0.62), Ui.dp(this, 52), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
            compassParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            compassParams.y = Ui.dp(this, 6);
            try { wm.addView(compass, compassParams); startCompassSensors(); }
            catch (Throwable t) { compass = null; }
        } else if (on && compass != null && compassParams != null) {
            android.graphics.Point sz = new android.graphics.Point();
            try { wm.getDefaultDisplay().getSize(sz); } catch (Throwable ignored) {}
            int wantW = (int) (sz.x * 0.62);
            if (wantW > 0 && compassParams.width != wantW) {
                compassParams.width = wantW;
                try { wm.updateViewLayout(compass, compassParams); } catch (Throwable ignored) {}
            }
        } else if (!on && compass != null) {
            stopCompassSensors();
            try { wm.removeView(compass); } catch (Throwable ignored) {}
            compass = null;
        }
    }
    private void startCompassSensors() {
        if (sensorMgr != null) return;
        sensorMgr = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensorMgr == null) return;
        gravArr = new float[3]; magArr = new float[3];
        compassListener = new SensorEventListener() {
            private final float[] R = new float[9], Rr = new float[9], ori = new float[3];
            private boolean hasG, hasM;
            @Override public void onSensorChanged(SensorEvent e) {
                if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) { System.arraycopy(e.values, 0, gravArr, 0, 3); hasG = true; }
                else if (e.sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) { System.arraycopy(e.values, 0, magArr, 0, 3); hasM = true; }
                if (!hasG || !hasM || compass == null) return;
                if (!SensorManager.getRotationMatrix(R, null, gravArr, magArr)) return;
                int rot = wm.getDefaultDisplay().getRotation();
                if (rot == Surface.ROTATION_90) SensorManager.remapCoordinateSystem(R, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, Rr);
                else if (rot == Surface.ROTATION_270) SensorManager.remapCoordinateSystem(R, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, Rr);
                else if (rot == Surface.ROTATION_180) SensorManager.remapCoordinateSystem(R, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, Rr);
                else System.arraycopy(R, 0, Rr, 0, 9);
                SensorManager.getOrientation(Rr, ori);
                float az = (float) Math.toDegrees(ori[0]);
                if (az < 0) az += 360;
                if (compassSmooth < 0) compassSmooth = az;
                else {
                    float diff = az - compassSmooth;
                    if (diff > 180) diff -= 360; else if (diff < -180) diff += 360;
                    compassSmooth += diff * 0.25f;
                    if (compassSmooth < 0) compassSmooth += 360; else if (compassSmooth >= 360) compassSmooth -= 360;
                }
                long now = System.currentTimeMillis();
                if (now - lastCompassUi > 66) { lastCompassUi = now; compass.heading = compassSmooth; compass.invalidate(); }
            }
            @Override public void onAccuracyChanged(Sensor s, int a) {}
        };
        Sensor acc = sensorMgr.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        Sensor mg = sensorMgr.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        if (acc != null) sensorMgr.registerListener(compassListener, acc, SensorManager.SENSOR_DELAY_UI);
        if (mg != null) sensorMgr.registerListener(compassListener, mg, SensorManager.SENSOR_DELAY_UI);
    }
    private void stopCompassSensors() {
        if (sensorMgr != null && compassListener != null) { try { sensorMgr.unregisterListener(compassListener); } catch (Throwable ignored) {} }
        sensorMgr = null; compassListener = null;
    }
    // FEATURE_ZONE_TIMER phase tables {waitSec, shrinkSec}. Erangel/Miramar use
    // the published classic/esports 8x8 pattern (90 s initial delay, phases
    // below); Livik is a faster small-map estimate. PUBG Mobile modes and
    // updates can shift real timings — a planning reference, not a readout.
    static final int[][] ZONE_BIG = {{240,270},{90,120},{60,120},{60,120},{60,120},{60,120},{60,90},{60,60},{10,160}};
    static final int[][] ZONE_LIVIK = {{120,120},{60,90},{45,60},{45,60},{30,45},{30,30}};
    // FEATURE_ZONE_ADVICE: current phase number for advice purposes —
    // 0 during the initial delay, 1..N during phases, 99 after the last one,
    // -1 when the timer is off.
    static int zonePhaseNum(SharedPreferences prefs) {
        long start = PerformanceEngine.safeLong(prefs, "pubg_zone_start", 0);
        if (start <= 0) return -1;
        long ageSec = (System.currentTimeMillis() - start) / 1000;
        if (ageSec < 0 || ageSec > 3 * 3600) return -1; // stale/future timer
        boolean livik = prefs.getInt("pubg_zone_map", 0) == 2;
        int[][] T = livik ? ZONE_LIVIK : ZONE_BIG;
        long e = (System.currentTimeMillis() - start) / 1000;
        long delay = livik ? 60 : 90;
        if (e < delay) return 0;
        e -= delay;
        for (int i = 0; i < T.length; i++) {
            if (e < T[i][0] + T[i][1]) return i + 1;
            e -= T[i][0] + T[i][1];
        }
        return 99;
    }
    static String phaseAdvice(android.content.Context ctx, int phase) {
        String[] adv = {
            "F1 — Loot santai, tandai arah rotasi dari sekarang",
            "F2 — Mulai rotasi, jangan perang di luar zona",
            "F3 — Rotasi tepi zona, hindari perang di tengah terbuka",
            "F4 — Amankan compound / high ground di dalam zona",
            "F5 — Siapkan smoke & granat, rebut posisi akhir",
            "F6 — Pegang tepi zona, dengarkan langkah sebelum peek",
            "F7 — Zona kecil: jangan peek tanpa info, mainkan utilitas",
            "F8 — Duel akhir: boost penuh, granat dulu baru push"};
        int i = phase <= 0 ? 0 : phase >= 99 ? adv.length - 1 : Math.min(adv.length - 1, phase - 1);
        return Lang.tr(ctx, adv[i]);
    }
    private String zoneLine() {
        long start = PerformanceEngine.safeLong(sp, "pubg_zone_start", 0);
        if (start <= 0) return null;
        long ageSec = (System.currentTimeMillis() - start) / 1000;
        if (ageSec < 0 || ageSec > 3 * 3600) {
            // Forgotten timer from an old match: clear it instead of
            // showing a nonsense countdown forever.
            sp.edit().putLong("pubg_zone_start", 0).apply();
            lastZoneKey = "";
            return null;
        }
        boolean livik = sp.getInt("pubg_zone_map", 0) == 2;
        int[][] T = livik ? ZONE_LIVIK : ZONE_BIG;
        long e = (System.currentTimeMillis() - start) / 1000;
        long delay = livik ? 60 : 90;
        if (e < delay) { zoneEvent("delay"); return Lang.tr(this, "🌀 Zona: lingkaran pertama ") + fmtElapsed((delay - e) * 1000); }
        e -= delay;
        for (int i = 0; i < T.length; i++) {
            if (e < T[i][0]) { zoneEvent("wait" + i); return "🌀 Zona F" + (i + 1) + Lang.tr(this, " diam: ") + fmtElapsed((T[i][0] - e) * 1000); }
            e -= T[i][0];
            if (e < T[i][1]) { zoneEvent("shrink" + i); return "🌀 Zona F" + (i + 1) + Lang.tr(this, " BERGERAK: ") + fmtElapsed((T[i][1] - e) * 1000); }
            e -= T[i][1];
        }
        return Lang.tr(this, "🌀 Zona akhir — bertahan!");
    }
    private void zoneEvent(String key) {
        if (key.equals(lastZoneKey)) return;
        lastZoneKey = key;
        if (key.startsWith("shrink") && sp.getBoolean("pubg_zone_alert", true)) {
            try { Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE); if (v != null) v.vibrate(250); } catch (Throwable ignored) {}
        }
    }
    /** FEATURE_MATCH_MODE: one-tap PUBG match bundle. ON turns on crosshair,
     *  edge shield, wakelock, session timer and FPS-game analysis, applies
     *  DND when granted, and locks rotation when writable. OFF reverses the
     *  parts this mode owns. */
    public static void applyMatchMode(Context ctx, SharedPreferences prefs, boolean on) {
        boolean wasOn = prefs.getBoolean("pubg_match", false);
        String[] owned = {"assist_crosshair", "assist_edge", "assist_wakelock",
            "assist_timer", "assist_fps_game"};
        SharedPreferences.Editor ed = prefs.edit();
        ed.putBoolean("pubg_match", on);
        if (on) ed.putBoolean("overlay_hidden_session", false);
        if (on) {
            if (!wasOn) {
                // Remember what the user already had on, so switching Match
                // off restores their setup instead of forcing everything off.
                for (String key : owned) ed.putBoolean("pubg_match_prev_" + key, prefs.getBoolean(key, false));
            }
            for (String key : owned) ed.putBoolean(key, true);
            ed.apply();
            GameProfile.acquireDnd(ctx, prefs, "match");
            if (Settings.canDrawOverlays(ctx) && !running) {
                prefs.edit().putBoolean("overlay_on", true).apply();
                start(ctx);
            }
            if (!prefs.getBoolean("assist_rotlock", false) && Settings.System.canWrite(ctx)) {
                toggleRotationLock(ctx, prefs);
                prefs.edit().putBoolean("pubg_match_rot", prefs.getBoolean("assist_rotlock", false)).apply();
            }
            if (!CaptureService.fpsCapturing) CaptureActivity.launch(ctx, "fps");
        } else {
            boolean fpsWasOnBefore = prefs.getBoolean("pubg_match_prev_assist_fps_game", false);
            for (String key : owned) {
                ed.putBoolean(key, prefs.getBoolean("pubg_match_prev_" + key, false));
                ed.remove("pubg_match_prev_" + key);
            }
            ed.apply();
            // Shared DND ownership: restores the base filter only when no
            // game profile still wants DND.
            GameProfile.releaseDnd(ctx, prefs, "match");
            if (prefs.getBoolean("pubg_match_rot", false) && prefs.getBoolean("assist_rotlock", false)) toggleRotationLock(ctx, prefs);
            prefs.edit().putBoolean("pubg_match_rot", false).apply();
            if (!fpsWasOnBefore) {
                Intent stop = new Intent(ctx, CaptureService.class); stop.setAction(CaptureService.ACTION_STOP_FPS);
                try { ctx.startService(stop); } catch (Throwable ignored) {}
            }
        }
    }
    public static void setDnd(Context ctx, boolean on) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.isNotificationPolicyAccessGranted()) {
                nm.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_NONE : NotificationManager.INTERRUPTION_FILTER_ALL);
            }
        } catch (Throwable ignored) {}
    }
    /** FEATURE_FPS_OVERLAY: counts display frames via Choreographer while the
     *  overlay runs, so the chip can show a live FPS line inside games.
     *  Honest scope: this measures the display frame cadence delivered to the
     *  overlay (vsync-driven) — the closest no-root approximation of on-screen
     *  FPS; a game's internal render FPS is not readable without root. */
    private void startFpsCounter() {
        choreographer = Choreographer.getInstance();
        frameCount = 0; fpsWindowStart = 0; currentFps = -1;
        frameCb = new Choreographer.FrameCallback() {
            @Override public void doFrame(long frameTimeNanos) {
                frameCount++;
                long now = System.currentTimeMillis();
                if (fpsWindowStart == 0) fpsWindowStart = now;
                else if (now - fpsWindowStart >= 1000) {
                    currentFps = (int) Math.round(frameCount * 1000.0 / (now - fpsWindowStart));
                    frameCount = 0; fpsWindowStart = now;
                }
                if (fpsRunning) choreographer.postFrameCallback(this);
            }
        };
        fpsRunning = true;
        choreographer.postFrameCallback(frameCb);
    }
    private void stopFpsCounter() {
        fpsRunning = false;
        if (choreographer != null && frameCb != null) { try { choreographer.removeFrameCallback(frameCb); } catch (Throwable ignored) {} }
        currentFps = -1;
    }
    /** FEATURE_EDGE_SHIELD: thin touch-absorbing strips on the left, right and
     *  bottom screen edges so palms do not trigger accidental touches mid-game. */
    private void applyEdgeShield() {
        boolean on = sp.getBoolean("assist_edge", false);
        int ew = Ui.dp(this, Math.max(6, Math.min(32, sp.getInt("assist_edge_w", 14))));
        if (on && edgeL == null) {
            int col = Color.argb(28, 0, 229, 255);
            edgeL = new View(this); edgeL.setBackgroundColor(col);
            edgeR = new View(this); edgeR.setBackgroundColor(col);
            edgeB = new View(this); edgeB.setBackgroundColor(col);
            edgeLp = new WindowManager.LayoutParams(ew, -1, overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            edgeLp.gravity = Gravity.START | Gravity.TOP;
            edgeRp = new WindowManager.LayoutParams(ew, -1, overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            edgeRp.gravity = Gravity.END | Gravity.TOP;
            edgeBp = new WindowManager.LayoutParams(-1, ew, overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            edgeBp.gravity = Gravity.BOTTOM;
            try { wm.addView(edgeL, edgeLp); wm.addView(edgeR, edgeRp); wm.addView(edgeB, edgeBp); }
            catch (Throwable t) {
                // Partial add must not leak strips that can never be removed.
                try { wm.removeView(edgeL); } catch (Throwable ignored) {}
                try { wm.removeView(edgeR); } catch (Throwable ignored) {}
                try { wm.removeView(edgeB); } catch (Throwable ignored) {}
                edgeL = edgeR = edgeB = null;
            }
        } else if (!on && edgeL != null) {
            try { wm.removeView(edgeL); } catch (Throwable ignored) {}
            try { wm.removeView(edgeR); } catch (Throwable ignored) {}
            try { wm.removeView(edgeB); } catch (Throwable ignored) {}
            edgeL = edgeR = edgeB = null;
        } else if (on && edgeL != null && edgeLp.width != ew) {
            edgeLp.width = ew; edgeRp.width = ew; edgeBp.height = ew;
            try { wm.updateViewLayout(edgeL, edgeLp); wm.updateViewLayout(edgeR, edgeRp); wm.updateViewLayout(edgeB, edgeBp); } catch (Throwable ignored) {}
        }
    }
    /** FEATURE_ROTATION_LOCK: locks screen rotation at the current orientation
     *  (or releases it). Needs the system write-settings grant. */
    public static boolean toggleRotationLock(Context c, SharedPreferences prefs) {
        if (!Settings.System.canWrite(c)) return false;
        android.content.ContentResolver cr = c.getContentResolver();
        if (prefs.getBoolean("assist_rotlock", false)) {
            Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1);
            prefs.edit().putBoolean("assist_rotlock", false).apply();
            return false;
        }
        int rot = ((WindowManager) c.getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRotation();
        int userRot = rot == Surface.ROTATION_90 ? 1 : rot == Surface.ROTATION_180 ? 2 : rot == Surface.ROTATION_270 ? 3 : 0;
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0);
        Settings.System.putInt(cr, Settings.System.USER_ROTATION, userRot);
        prefs.edit().putBoolean("assist_rotlock", true).apply();
        return true;
    }
    private void startPingThread() {
        pingRunning = true;
        final int generation = ++pingGeneration;
        pingThread = new Thread(() -> {
            while (pingRunning && generation == pingGeneration) {
                long t0 = System.nanoTime(); boolean ok = false;
                // FEATURE_PING_ASIA: when a PUBG Asia server was chosen as the
                // fastest, the chip ping measures that host instead of 1.1.1.1.
                String ph = sp.getString("pubg_ping_host", "");
                boolean custom = ph != null && !ph.isEmpty();
                try { Socket s = new Socket(); s.connect(new InetSocketAddress(custom ? ph : "1.1.1.1", custom ? 443 : 53), 2000); s.close(); ok = true; } catch (Throwable ignored) {}
                if (generation == pingGeneration) lastPingMs = ok ? (System.nanoTime() - t0) / 1_000_000 : -1;
                try { Thread.sleep(3000); } catch (InterruptedException e) { break; }
            }
        });
        pingThread.setDaemon(true);
        pingThread.start();
    }
    // FEATURE_CHIP_CPU_GPU: same layered samplers as the dashboard —
    // /proc/stat delta first, per-core frequency ratio as fallback; GPU
    // best-effort across known sysfs nodes. -1 = not readable on this phone.
    private float cpuUsage() {
        try {
            BufferedReader r = new BufferedReader(new FileReader("/proc/stat"));
            String line = r.readLine(); r.close();
            if (line != null && line.startsWith("cpu ")) {
                String[] p = line.trim().split("\\s+");
                long idle = Long.parseLong(p[4]) + Long.parseLong(p[5]);
                long total = 0;
                for (int i = 1; i < p.length; i++) total += Long.parseLong(p[i]);
                if (prevCpuTotal < 0) { prevCpuTotal = total; prevCpuIdle = idle; }
                else {
                    long dT = total - prevCpuTotal, dI = idle - prevCpuIdle;
                    prevCpuTotal = total; prevCpuIdle = idle;
                    if (dT > 0) return Math.max(0, Math.min(100, (dT - dI) * 100f / dT));
                }
            }
        } catch (Throwable ignored) {}
        int cores = Runtime.getRuntime().availableProcessors();
        if (cpuMaxFreqCache == null || cpuMaxFreqCache.length != cores) {
            cpuMaxFreqCache = new long[cores];
            for (int i = 0; i < cores; i++) {
                cpuMaxFreqCache[i] = readLongFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            }
        }
        float sum = 0; int n = 0;
        for (int i = 0; i < cores; i++) {
            long cur = readLongFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq");
            long max = cpuMaxFreqCache[i];
            if (cur > 0 && max > 0) { sum += Math.min(100f, cur * 100f / max); n++; }
        }
        return n == 0 ? -1 : sum / n;
    }
    private long readLongFile(String path) {
        try {
            BufferedReader r = new BufferedReader(new FileReader(path));
            String s = r.readLine(); r.close();
            return s == null ? -1 : Long.parseLong(s.trim());
        } catch (Throwable t) { return -1; }
    }
    private float gpuUsage() {
        String[] paths = gpuPathCache != null ? new String[]{gpuPathCache} : new String[]{
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/misc/mali0/device/utilization",
            "/sys/class/misc/mali0/device/utilisation",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/kernel/debug/ged/hal/gpu_utilization",
            "/proc/gpu/gpu_busy",
            "/sys/devices/platform/mali0/utilization",
            "/sys/devices/platform/13000000.mali/utilization",
            "/sys/devices/platform/13040000.mali/utilization"};
        for (String path : paths) {
            try {
                BufferedReader r = new BufferedReader(new FileReader(path));
                String s = r.readLine(); r.close();
                if (s == null) continue;
                String[] nums = s.trim().split("[^0-9]+");
                java.util.ArrayList<Long> vals = new java.util.ArrayList<>();
                for (String t : nums) if (!t.isEmpty()) { try { vals.add(Long.parseLong(t)); } catch (Throwable ignored) {} }
                if (vals.isEmpty()) continue;
                long v = vals.get(0);
                if (vals.size() >= 2 && vals.get(1) > 100 && vals.get(1) > 0) v = v * 100 / vals.get(1);
                if (v >= 0 && v <= 100) { gpuPathCache = path; return v; }
            } catch (Throwable ignored) {}
        }
        return -1;
    }
    private String fmtElapsed(long ms) {
        long s = ms / 1000, hh = s / 3600, mm = (s % 3600) / 60, ss = s % 60;
        return hh > 0 ? String.format(Locale.US, "%d:%02d:%02d", hh, mm, ss) : String.format(Locale.US, "%02d:%02d", mm, ss);
    }
    /** Quick/auto boost through the shared Adaptive Performance Engine v2:
     *  protected packages, staged passes, thermal/battery guards and a
     *  measured result. Runs off the UI thread inside the engine. */
    private void quickBoost(int trigger) {
        try {
            String protect = PerformanceEngine.safeString(sp, "session_pkg", null);
            quickBoost(trigger, protect, GameProfile.effectiveMode(sp, protect));
        } catch (Throwable ignored) {}
    }
    private void quickBoost(int trigger, String protect, int level) {
        try {
            PerformanceEngine.boostAsync(this, level, trigger, protect, result -> {
                try {
                    if (destroyed) return;
                    String msg;
                    if (result.skipped) {
                        msg = Lang.tr(this, "⚡ Boost dilewati: ") + Lang.tr(this, boostReasonText(result.reason))
                            + (result.error != null ? " (" + result.error + ")" : "");
                    } else {
                        long freedMb = result.freedBytes() / (1024 * 1024);
                        long freeMb = result.afterAvail / (1024 * 1024);
                        msg = "⚡ Boost " + Lang.t(this, PerformanceEngine.modeNameKey(result.effectiveMode))
                            + ": " + result.requestedStops
                            + Lang.tr(this, " aplikasi diminta berhenti, RAM bebas ")
                            + (freedMb >= 0 ? "+" : "") + freedMb
                            + Lang.tr(this, " MB (sekarang ") + freeMb + " MB)";
                    }
                    try { Toast.makeText(OverlayService.this, msg, Toast.LENGTH_LONG).show(); }
                    catch (Throwable ignored) {}
                    updateChip();
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
    }
    private String boostReasonText(int reason) {
        switch (reason) {
            case PerformanceEngine.REASON_COOLDOWN: return "baru saja boost";
            case PerformanceEngine.REASON_BUSY: return "mesin sedang bekerja";
            case PerformanceEngine.REASON_HEALTHY: return "RAM masih sehat";
            case PerformanceEngine.REASON_THERMAL: return "perlindungan suhu";
            case PerformanceEngine.REASON_BATTERY: return "perlindungan baterai";
            default: return "tekanan RAM";
        }
    }

    private final Runnable tick = new Runnable() { @Override public void run() {
        if (destroyed) return;
        if (sp != null && sp.getInt("chip_style", 0) != lastChipStyle) applyChipStyle();
        if (sp != null && (sp.getInt("chip_pos", 0) != lastChipPos
                || (sp.getInt("chip_pos", 0) == 3
                    && (sp.getInt("chip_custom_x", 24) != lastChipCustomX
                        || sp.getInt("chip_custom_y", 120) != lastChipCustomY)))) applyChipPos();
        if (sp != null && chipText != null) {
            int opacity = sp.getInt("overlay_opacity", 90);
            int textSize = Math.max(10, Math.min(20, sp.getInt("overlay_size", 12)));
            if (opacity != lastOpacity) { lastOpacity = opacity; applyChipStyle(); }
            if (textSize != lastTextSize) { lastTextSize = textSize; chipText.setTextSize(textSize); }
        }
        applyAssist(); try { checkForegroundGame(); } catch (Throwable ignored) {}
        // Hidden session (game profile overlay off): chip/panel invisible,
        // monitoring + profile restore keep working underneath.
        if (chip != null && sp != null) {
            // Hidden only makes sense during a profile game session.
            if (sp.getBoolean("overlay_hidden_session", false)
                    && GameProfile.activePkg(sp) == null
                    && !sp.getBoolean("pubg_match", false)) {
                sp.edit().putBoolean("overlay_hidden_session", false).apply();
            }
            boolean hidden = sp.getBoolean("overlay_hidden_session", false);
            int want = hidden ? View.GONE : View.VISIBLE;
            if (chip.getVisibility() != want) chip.setVisibility(want);
            if (hidden && panelOpen) togglePanel();
        }
        updateChip();
        int refresh = sp == null ? 2000 : Math.max(1000, Math.min(5000, sp.getInt("overlay_refresh_ms", 2000)));
        if (!destroyed) h.postDelayed(this, refresh);
    } };
    // FEATURE_AUTO_BOOST_FG state
    private String lastBoostedPkg;
    private boolean isKnownGame(String fg) {
        return fg != null && !fg.equals(getPackageName())
            && (fg.startsWith("com.tencent.ig") || fg.startsWith("com.pubg.")
                || fg.equals("com.vng.pubgmobile")
                || PerformanceEngine.safeStringSet(sp, "known_games").contains(fg));
    }
    /** Foreground-game tracking while the overlay runs:
     *  - entering a known game applies its profile session (Auto-DND /
     *    explicit brightness) however the game was launched, and runs the
     *    once-per-session auto-boost with that game's profile level when
     *    the auto-boost switch is on;
     *  - leaving to a non-game app (or back to GameSpaceX) restores the
     *    profile session and re-arms the auto-boost.
     *  Needs Usage Access; without it detection returns null and nothing
     *  happens (launching from the Game tab still applies the profile). */
    private void checkForegroundGame() {
        if (sp == null) return;
        long now = System.currentTimeMillis();
        if (now - lastFgCheckAt < 2000) return;
        lastFgCheckAt = now;
        String fg = foregroundPackage();
        if (fg == null) return;
        // Transient system surfaces (shade, permission dialog, installer)
        // must not end the profile session or re-arm auto-boost.
        if (fg.equals("com.android.systemui")
                || fg.contains("permissioncontroller")
                || fg.contains("packageinstaller")) return;
        if (isKnownGame(fg)) {
            sp.edit().putBoolean("overlay_hidden_session",
                !GameProfile.overlayEnabled(sp, fg)).apply();
            if (!fg.equals(lastForegroundGame)) {
                lastForegroundGame = fg;
                String label = fg;
                try {
                    label = String.valueOf(getPackageManager().getApplicationLabel(
                        getPackageManager().getApplicationInfo(fg, 0)));
                } catch (Throwable ignored) {}
                sp.edit().putString("session_pkg", fg).putString("session_label", label).apply();
                GameProfile.applySession(this, sp, fg);
            }
            if (sp.getBoolean("auto_boost_fg", false) && !fg.equals(lastBoostedPkg)) {
                lastBoostedPkg = fg;
                quickBoost(PerformanceEngine.TRIGGER_AUTO, fg, GameProfile.effectiveMode(sp, fg));
            }
        } else {
            if (lastForegroundGame != null) {
                lastForegroundGame = null;
                GameProfile.restoreSession(this, sp);
                sp.edit().putBoolean("overlay_hidden_session", false).apply();
            } else if (fg.equals(getPackageName())) {
                // Back in GameSpaceX: never leave the chip hidden.
                GameProfile.restoreSession(this, sp);
                sp.edit().putBoolean("overlay_hidden_session", false).apply();
            }
            lastBoostedPkg = null;
        }
    }
    private String foregroundPackage() {
        return PerformanceEngine.foregroundPackage(this);
    }
    private void updateChip() {
        if (chipText == null) return;
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        int ramPct = (int) ((mi.totalMem - mi.availMem) * 100 / Math.max(1, mi.totalMem));
        Intent bi = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int lvl = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) : -1;
        int scale = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100) : 100;
        if (lvl >= 0 && scale > 0) lvl = lvl * 100 / scale;
        int temp = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) : 0;
        StringBuilder sb = new StringBuilder();
        boolean battWarn = sp.getBoolean("assist_battwarn", false) && lvl >= 0 && lvl < 20;
        blinkPhase = !blinkPhase;
        if (battWarn && blinkPhase) sb.append(Lang.tr(this, "⚠ Baterai lemah! ")).append(lvl).append("%\n");
        // FEATURE_BREAK_REMINDER: one vibration + flashing chip line once the
        // session passes the chosen break limit.
        int breakMin = sp.getInt("assist_break_min", 0);
        if (breakMin > 0 && System.currentTimeMillis() - startMillis > breakMin * 60000L) {
            if (!breakShown) {
                breakShown = true;
                try { Vibrator vb = (Vibrator) getSystemService(VIBRATOR_SERVICE); if (vb != null) vb.vibrate(400); } catch (Throwable ignored) {}
            }
            if (blinkPhase) sb.append(Lang.tr(this, "⏰ Waktunya istirahat!\n"));
        }
        // FEATURE_PING_GRAPH samples
        if (sp.getBoolean("assist_ping", false) && lastPingMs >= 0) {
            pingSamples.addLast((float) lastPingMs);
            while (pingSamples.size() > 48) pingSamples.removeFirst();
            if (pingView != null) pingView.setData(new java.util.ArrayList<>(pingSamples));
        }
        // FEATURE_ZONE_TIMER line sits above the stat items when running
        String zl = zoneLine();
        if (zl != null) sb.append(zl).append("\n");
        // FEATURE_ZONE_ADVICE line right under the countdown
        int zp = zonePhaseNum(sp);
        if (zp >= 0) sb.append("💡 ").append(phaseAdvice(this, zp)).append("\n");
        // FEATURE_CHIP_CUSTOMIZE + FEATURE_CHIP_STYLES: items are individually
        // switchable, and the layout is either Bertingkat (grouped lines) or
        // Satu Baris (everything joined on a single line).
        java.util.ArrayList<String> head = new java.util.ArrayList<>();
        if (sp.getBoolean("chip_ram", true)) head.add("RAM " + ramPct + "%");
        if (sp.getBoolean("chip_batt", true)) head.add(lvl + "%");
        if (sp.getBoolean("chip_temp", true)) head.add(temp / 10f + "°C");
        // FEATURE_CHIP_CPU_GPU items (sampled once per chip refresh)
        if (sp.getBoolean("chip_cpu", false)) { float c = cpuUsage(); head.add("CPU " + (c < 0 ? "--" : Math.round(c) + "%")); }
        if (sp.getBoolean("chip_gpu", false)) { float g = gpuUsage(); head.add("GPU " + (g < 0 ? "--" : Math.round(g) + "%")); }
        String fpsTxt = "FPS: " + (currentFps < 0 ? "..." : String.valueOf(currentFps));
        String fpsGameTxt = "FPS Game: " + (CaptureService.fpsCapturing
            ? (CaptureService.gameFps < 0 ? "..." : String.valueOf(CaptureService.gameFps)) : "--");
        String pingTxt = "Ping: " + (lastPingMs == -2 ? "..." : lastPingMs < 0 ? "--" : lastPingMs + " ms");
        String timerTxt = "⏱ " + fmtElapsed(System.currentTimeMillis() - startMillis);
        boolean oneLine = sp.getInt("chip_layout", 0) == 1;
        if (oneLine) {
            java.util.ArrayList<String> all = new java.util.ArrayList<>(head);
            if (sp.getBoolean("assist_fps", false)) all.add(fpsTxt);
            if (sp.getBoolean("assist_fps_game", false)) all.add(fpsGameTxt);
            if (sp.getBoolean("assist_ping", false)) all.add(pingTxt);
            if (sp.getBoolean("assist_timer", false)) all.add(timerTxt);
            sb.append(all.isEmpty() ? "◢ GameSpaceX" : android.text.TextUtils.join("  •  ", all));
        } else {
            sb.append(head.isEmpty() ? "◢ GameSpaceX" : android.text.TextUtils.join("  •  ", head));
            if (sp.getBoolean("assist_fps", false)) sb.append("\n").append(fpsTxt);
            if (sp.getBoolean("assist_fps_game", false)) sb.append("\n").append(fpsGameTxt);
            if (sp.getBoolean("assist_ping", false)) sb.append("\n").append(pingTxt);
            if (sp.getBoolean("assist_timer", false)) sb.append("\n").append(timerTxt);
        }
        chipText.setText(sb.toString());
        // FEATURE_CHIP_RING_PER_ITEM_V292: render each stat as its own
        // small dashboard-style ring.
        boolean ringMode = sp.getInt("chip_style", 0) == 5;
        if (ringBox != null) {
            ringBox.setVisibility(ringMode ? View.VISIBLE : View.GONE);
            chipText.setVisibility(ringMode ? View.GONE : View.VISIBLE);
            if (ringMode) {
                java.util.ArrayList<String[]> items = new java.util.ArrayList<>();
                if (battWarn && blinkPhase) items.add(new String[]{lvl + "%", "⚠", String.valueOf(lvl / 100f), "1"});
                if (zl != null) items.add(new String[]{zl.replace("⏳ ", ""), "Zona", "0.5", "0.5"});
                if (sp.getBoolean("chip_ram", true)) items.add(new String[]{ramPct + "%", "RAM", String.valueOf(ramPct / 100f), String.valueOf(ramPct / 100f)});
                if (sp.getBoolean("chip_batt", true)) items.add(new String[]{lvl + "%", "Batt", String.valueOf(Math.max(0, lvl) / 100f), String.valueOf(1f - Math.max(0, lvl) / 100f)});
                if (sp.getBoolean("chip_temp", true)) items.add(new String[]{temp / 10f + "°", "Suhu", String.valueOf(Math.min(1f, temp / 600f)), String.valueOf(Math.min(1f, temp / 600f))});
                if (sp.getBoolean("chip_cpu", false)) { float c = cpuUsage(); items.add(new String[]{c < 0 ? "--" : Math.round(c) + "%", "CPU", String.valueOf(c < 0 ? 0 : c / 100f), String.valueOf(c < 0 ? 0 : c / 100f)}); }
                if (sp.getBoolean("chip_gpu", false)) { float g = gpuUsage(); items.add(new String[]{g < 0 ? "--" : Math.round(g) + "%", "GPU", String.valueOf(g < 0 ? 0 : g / 100f), String.valueOf(g < 0 ? 0 : g / 100f)}); }
                if (sp.getBoolean("assist_fps", false)) items.add(new String[]{currentFps < 0 ? "..." : String.valueOf(currentFps), "FPS", String.valueOf(currentFps < 0 ? 0 : Math.min(1f, currentFps / 120f)), String.valueOf(currentFps < 0 ? 0.5f : 1f - Math.min(1f, currentFps / 120f))});
                if (sp.getBoolean("assist_fps_game", false)) items.add(new String[]{CaptureService.fpsCapturing && CaptureService.gameFps >= 0 ? String.valueOf(CaptureService.gameFps) : "--", "FPSG", String.valueOf(CaptureService.fpsCapturing && CaptureService.gameFps >= 0 ? Math.min(1f, CaptureService.gameFps / 120f) : 0), String.valueOf(CaptureService.fpsCapturing && CaptureService.gameFps >= 0 ? 1f - Math.min(1f, CaptureService.gameFps / 120f) : 0.5f)});
                if (sp.getBoolean("assist_ping", false)) items.add(new String[]{lastPingMs >= 0 ? lastPingMs + "" : "--", "Ping", String.valueOf(lastPingMs >= 0 ? Math.max(0f, 1f - lastPingMs / 300f) : 0), String.valueOf(lastPingMs >= 0 ? Math.min(1f, lastPingMs / 300f) : 0.5f)});
                if (sp.getBoolean("assist_timer", false)) items.add(new String[]{fmtElapsed(System.currentTimeMillis() - startMillis), "⏱", "0.75", "0"});
                if (items.isEmpty()) items.add(new String[]{"X", "GameSpaceX", "1", "0"});
                // FEATURE_CHIP_RING_SIZE_V295: editable ring size,
                // default compact 32dp (user: still too big at 38).
                int ringDp = Math.max(26, Math.min(56, sp.getInt("chip_ring_size", 32)));
                if (ringBox.getChildCount() != items.size() || ringDp != lastRingSize) {
                    lastRingSize = ringDp;
                    ringBox.removeAllViews();
                    int side = Ui.dp(this, ringDp);
                    for (int i = 0; i < items.size(); i++) {
                        TextView rv = Ui.tv(this, "", Math.max(7, Math.min(11, ringDp / 4)), Ui.INK, true);
                        rv.setSingleLine(true);
                        rv.setGravity(android.view.Gravity.CENTER);
                        rv.setBackground(new RingChipBg());
                        rv.setPadding(4, 4, 4, 4);
                        android.widget.LinearLayout.LayoutParams lp =
                            new android.widget.LinearLayout.LayoutParams(side, side);
                        if (i > 0) lp.setMargins(Ui.dp(this, 4), 0, 0, 0);
                        ringBox.addView(rv, lp);
                    }
                }
                float op = Math.max(30, Math.min(100, sp.getInt("overlay_opacity", 90))) / 100f;
                ringBox.setAlpha(op);
                for (int i = 0; i < items.size(); i++) {
                    TextView rv = (TextView) ringBox.getChildAt(i);
                    rv.setText(items.get(i)[0]); // value only, no label (user order)
                    if (rv.getBackground() instanceof RingChipBg) {
                        RingChipBg bg = (RingChipBg) rv.getBackground();
                        float fr = 0f;
                        try { fr = Float.parseFloat(items.get(i)[2]); } catch (Throwable ignored) {}
                        float dg = 0f;
                        try { dg = Float.parseFloat(items.get(i)[3]); } catch (Throwable ignored) {}
                        if (Math.abs(bg.fraction - fr) > 0.005f
                                || Math.abs(bg.danger - dg) > 0.005f) {
                            bg.fraction = fr; bg.danger = dg; bg.invalidateSelf();
                        }
                    }
                }
            }
        }
    }
    // FEATURE_PANEL_GLASS_V296: Kaca Transparan quick panel (user pick
    // option 2, 28 Des 2026) — compact glass card, circle icon actions,
    // game stays visible behind it. All previous actions preserved.
    private android.widget.LinearLayout glassCircle(String icon, String label,
            View.OnClickListener click) {
        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView circle = Ui.tv(this, icon, 19, Color.WHITE, true);
        circle.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g =
            new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(Color.argb(70, 255, 255, 255));
        g.setStroke(Ui.dp(this, 1), Color.argb(150, 255, 255, 255));
        circle.setBackground(g);
        int side = Ui.dp(this, 54);
        col.addView(circle, new android.widget.LinearLayout.LayoutParams(side, side));
        TextView lab = Ui.tv(this, label, 10, Color.WHITE, false);
        lab.setGravity(Gravity.CENTER);
        col.addView(lab);
        col.setOnClickListener(click);
        col.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        return col;
    }
    private void togglePanel() {
        if (panelOpen) {
            if (panel != null) { try { wm.removeView(panel); } catch (Throwable ignored) {} }
            panelOpen = false; panel = null; pingView = null; return;
        }
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable glass =
            new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(150, 90, 140, 210), Color.argb(140, 16, 36, 78)});
        glass.setCornerRadius(Ui.dp(this, 26));
        glass.setStroke(Ui.dp(this, 1), Color.argb(170, 255, 255, 255));
        box.setBackground(glass);
        box.setPadding(Ui.dp(this,16), Ui.dp(this,14), Ui.dp(this,16), Ui.dp(this,14));
        LinearLayout head = new LinearLayout(this); head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView ttl = Ui.tv(this, "Panel Cepat GameSpaceX", 15, Color.WHITE, true);
        head.addView(ttl, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView closeX = Ui.tv(this, "✕", 16, Color.WHITE, true);
        closeX.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable cg =
            new android.graphics.drawable.GradientDrawable();
        cg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        cg.setColor(Color.argb(70, 255, 255, 255));
        cg.setStroke(Ui.dp(this, 1), Color.argb(150, 255, 255, 255));
        closeX.setBackground(cg);
        int cs = Ui.dp(this, 34);
        closeX.setOnClickListener(v -> togglePanel());
        head.addView(closeX, new LinearLayout.LayoutParams(cs, cs));
        box.addView(head);
        // Circle action grid, two rows of four.
        boolean zoneOn = sp.getLong("pubg_zone_start", 0) > 0;
        boolean mmOn = sp.getBoolean("pubg_match", false);
        android.widget.LinearLayout[] rows = new android.widget.LinearLayout[2];
        for (int i = 0; i < 2; i++) {
            rows[i] = new android.widget.LinearLayout(this);
            rows[i].setOrientation(android.widget.LinearLayout.HORIZONTAL);
            box.addView(rows[i]);
        }
        java.util.ArrayList<View> circles = new java.util.ArrayList<>();
        circles.add(glassCircle("⚡", "Boost", v -> quickBoost(PerformanceEngine.TRIGGER_QUICK)));
        circles.add(glassCircle(CaptureService.recording ? "⏹" : "⏺",
            CaptureService.recording ? "Stop" : "Rekam", v -> {
            if (CaptureService.recording) {
                Intent si = new Intent(this, CaptureService.class); si.setAction(CaptureService.ACTION_STOP);
                try { startService(si); } catch (Throwable ignored) {}
            } else CaptureActivity.launch(this, "record");
            togglePanel();
        }));
        circles.add(glassCircle("📸", "Screenshot", v -> {
            CaptureActivity.launch(this, "shot"); togglePanel();
        }));
        circles.add(glassCircle("⚑", "Tandai", v -> {
            CaptureService.addMarker(this, "M");
            Toast.makeText(this, Lang.tr(this, "⚑ Momen ditandai — daftarnya di Tools > Game Assist"), Toast.LENGTH_SHORT).show();
            togglePanel();
        }));
        circles.add(glassCircle("🌀", zoneOn ? "Stop Zona" : "Zona", v -> {
            if (sp.getLong("pubg_zone_start", 0) > 0) sp.edit().putLong("pubg_zone_start", 0).apply();
            else sp.edit().putLong("pubg_zone_start", System.currentTimeMillis()).apply();
            togglePanel();
        }));
        circles.add(glassCircle("🎯", mmOn ? "Match OFF" : "Match", v -> {
            applyMatchMode(this, sp, !mmOn); togglePanel();
        }));
        circles.add(glassCircle(sp.getBoolean("assist_rotlock", false) ? "🔓" : "🔒", "Rotasi", v -> {
            if (!Settings.System.canWrite(this)) {
                Toast.makeText(this, Lang.tr(this, "Izinkan 'Ubah setelan sistem' dulu lewat aplikasi GameSpaceX"), Toast.LENGTH_LONG).show();
            } else {
                boolean locked = toggleRotationLock(this, sp);
                Toast.makeText(this, Lang.tr(this, locked ? "🔒 Rotasi dikunci di orientasi ini" : "🔓 Kunci rotasi dilepas"), Toast.LENGTH_SHORT).show();
            }
            togglePanel();
        }));
        circles.add(glassCircle("🔕", "DND", v -> {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i);
        }));
        for (int i = 0; i < circles.size(); i++) {
            rows[i / 4].addView(circles.get(i),
                new LinearLayout.LayoutParams(0, -2, 1f));
        }
        // Compact sliders.
        box.addView(Ui.tv(this, "Kecerahan jendela", 11, Color.WHITE, false));
        SeekBar bright = new SeekBar(this); bright.setMax(255);
        try { bright.setProgress(Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128)); } catch (Exception ignored) {}
        bright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                if (!u) return;
                if (Settings.System.canWrite(OverlayService.this)) {
                    Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                    Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Math.max(10, v));
                }
            }
            public void onStartTrackingTouch(SeekBar s) {
                if (!Settings.System.canWrite(OverlayService.this)) {
                    Toast.makeText(OverlayService.this, Lang.tr(OverlayService.this,
                        "Kecerahan perlu izin Ubah setelan sistem — ada di Setelan > Pusat Izin"),
                        Toast.LENGTH_LONG).show();
                }
            }
            public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(bright);
        box.addView(Ui.tv(this, "Volume media", 11, Color.WHITE, false));
        final AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        SeekBar vol = new SeekBar(this); vol.setMax(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        vol.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));
        vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(vol);
        if (sp.getBoolean("assist_ping", false)) {
            box.addView(Ui.tv(this, "Grafik ping (ms, maks 300)", 11, Color.WHITE, false));
            pingView = new PingView(this);
            pingView.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(this, 36)));
            pingView.setData(new java.util.ArrayList<>(pingSamples));
            box.addView(pingView);
        }
        // Small glass pill actions row.
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        TextView statsBtn = Ui.tv(this, "📊 Catat Hasil Match", 12, Color.WHITE, true);
        statsBtn.setGravity(Gravity.CENTER);
        statsBtn.setBackground(Ui.bg(Color.argb(70, 255, 255, 255), Ui.dp(this, 16), 1));
        statsBtn.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
        statsBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, MainActivity.class); i.putExtra("tab", 2);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i); togglePanel();
        });
        pills.addView(statsBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        if (CaptureService.sessionAlive) {
            TextView endSess = Ui.tv(this, "⏹ Akhiri Sesi Tangkap", 12, Color.WHITE, true);
            endSess.setGravity(Gravity.CENTER);
            endSess.setBackground(Ui.bg(Color.argb(70, 255, 255, 255), Ui.dp(this, 16), 1));
            endSess.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
            endSess.setOnClickListener(v -> {
                Intent si = new Intent(this, CaptureService.class); si.setAction(CaptureService.ACTION_END_SESSION);
                try { startService(si); } catch (Throwable ignored) {}
                togglePanel();
            });
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, -2, 1f);
            elp.setMargins(Ui.dp(this, 8), 0, 0, 0);
            pills.addView(endSess, elp);
        }
        box.addView(pills);
        // FEATURE_PANEL_SCROLL_FIX + FEATURE_PANEL_EXACT_HEIGHT: exact
        // capped window size from the start, scrollable body, close button
        // always reachable (lessons from the old panel, kept in glass).
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(box, new android.widget.FrameLayout.LayoutParams(-1, -2));
        android.graphics.Point sz = new android.graphics.Point();
        wm.getDefaultDisplay().getSize(sz);
        int panelW = Math.min((int) (sz.x * 0.92), Ui.dp(this, 430));
        int panelH = Math.min((int) (sz.y * 0.88), Ui.dp(this, 430));
        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(panelW, panelH, overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER; panel = sv; wm.addView(panel, lp); panelOpen = true;
    }
    @Override public void onDestroy() {
        destroyed = true;
        running = false;
        pingGeneration++;
        if (sp != null) GameProfile.restoreSession(this, sp);
        // FEATURE_SESSION_HISTORY: log this overlay session (game package,
        // start time, duration) so the Tools tab can show a session recap.
        try {
            long dur = System.currentTimeMillis() - startMillis;
            if (dur > 5000 && sp != null) {
                String entry = sp.getString("session_pkg", "") + "|" + sp.getString("session_label", "") + "|" + startMillis + "|" + dur;
                String log = sp.getString("session_log", "");
                String[] parts = (log.isEmpty() ? new String[0] : log.split("\n"));
                StringBuilder keep = new StringBuilder();
                int from = Math.max(0, parts.length - 39);
                for (int i = from; i < parts.length; i++) keep.append(parts[i]).append("\n");
                keep.append(entry);
                // Clear the session identity after logging so the next
                // overlay run does not re-log a stale game.
                sp.edit().putString("session_log", keep.toString())
                    .remove("session_pkg").remove("session_label").apply();
            }
        } catch (Throwable ignored) {}
        h.removeCallbacksAndMessages(null);
        stopCompassSensors();
        if (compass != null) { try { wm.removeView(compass); } catch (Throwable ignored) {} compass = null; }
        stopFpsCounter();
        pingRunning = false; if (pingThread != null) pingThread.interrupt();
        if (wakeLock != null && wakeLock.isHeld()) { try { wakeLock.release(); } catch (Throwable ignored) {} }
        try { if (chip != null) wm.removeView(chip); if (panelOpen && panel != null) wm.removeView(panel); if (crosshair != null) wm.removeView(crosshair); if (grenadeGuide != null) wm.removeView(grenadeGuide);
            if (edgeL != null) { wm.removeView(edgeL); wm.removeView(edgeR); wm.removeView(edgeB); edgeL = edgeR = edgeB = null; } } catch (Throwable ignored) {}
        pingView = null;
        super.onDestroy();
    }
    public static void start(Context c) {
        // FEATURE_UNIVERSAL_SUPPORT: startForegroundService exists only on API 26+;
        // NoSuchMethodError is an Error, so catch Throwable and fall back to startService.
        try { c.startForegroundService(new Intent(c, OverlayService.class)); }
        catch (Throwable t) { try { c.startService(new Intent(c, OverlayService.class)); } catch (Throwable ignored) {} }
    }
    public static void stop(Context c) { c.stopService(new Intent(c, OverlayService.class)); }

    /** FEATURE_CROSSHAIR: center-screen aim marker drawn on Canvas.
     *  Styles: 0 Titik, 1 Plus, 2 X, 3 Lingkaran+titik.
     *  Colors: 0 Cyan, 1 Biru, 2 Hijau, 3 Putih (no warm colors). */
    static class CrosshairView extends View {
        int style = 1; int colorIdx = 0;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        CrosshairView(Context c) { super(c); }
        private int color() {
            switch (colorIdx) {
                case 1: return Color.rgb(59, 130, 246);
                case 2: return Color.rgb(34, 197, 130);
                case 3: return Color.WHITE;
                default: return Color.rgb(0, 229, 255);
            }
        }
        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(getWidth(), getHeight()) / 2f;
            paint.setColor(color());
            paint.setStrokeWidth(Math.max(3f, r * 0.14f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            switch (style) {
                case 0: // Titik
                    paint.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx, cy, Math.max(3f, r * 0.28f), paint);
                    break;
                case 2: // X
                    paint.setStyle(Paint.Style.STROKE);
                    cv.drawLine(cx - r * 0.75f, cy - r * 0.75f, cx - r * 0.2f, cy - r * 0.2f, paint);
                    cv.drawLine(cx + r * 0.2f, cy + r * 0.2f, cx + r * 0.75f, cy + r * 0.75f, paint);
                    cv.drawLine(cx + r * 0.75f, cy - r * 0.75f, cx + r * 0.2f, cy - r * 0.2f, paint);
                    cv.drawLine(cx - r * 0.2f, cy + r * 0.2f, cx - r * 0.75f, cy + r * 0.75f, paint);
                    break;
                case 3: // Lingkaran + titik
                    paint.setStyle(Paint.Style.STROKE);
                    cv.drawCircle(cx, cy, r * 0.72f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx, cy, Math.max(2.5f, r * 0.16f), paint);
                    break;
                default: // Plus
                    paint.setStyle(Paint.Style.STROKE);
                    cv.drawLine(cx - r * 0.85f, cy, cx - r * 0.22f, cy, paint);
                    cv.drawLine(cx + r * 0.22f, cy, cx + r * 0.85f, cy, paint);
                    cv.drawLine(cx, cy - r * 0.85f, cx, cy - r * 0.22f, paint);
                    cv.drawLine(cx, cy + r * 0.22f, cx, cy + r * 0.85f, paint);
                    break;
            }
        }
    }

    /** FEATURE_GRENADE_GUIDE: static elevation fan for judging grenade and
     *  smoke throw arcs — dashed horizontal reference plus 15°/30°/45° lines
     *  fanning up from bottom-center, labels on the right ends. Purely a
     *  drawn visual guide (like the crosshair); it reads nothing from the
     *  game. Lower angle ≈ flatter/farther, higher angle ≈ lobbed/closer. */
    static class GrenadeGuideView extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        GrenadeGuideView(Context c) {
            super(c);
            line.setColor(Color.argb(200, 0, 229, 255)); line.setStrokeWidth(3.5f); line.setStrokeCap(Paint.Cap.ROUND);
            dash.setColor(Color.argb(120, 255, 255, 255)); dash.setStrokeWidth(2.5f);
            dash.setPathEffect(new android.graphics.DashPathEffect(new float[]{14, 12}, 0));
            txt.setColor(Color.argb(220, 0, 229, 255)); txt.setTextSize(26); txt.setFakeBoldText(true);
        }
        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            float ox = getWidth() / 2f, oy = getHeight() - 6;
            float len = Math.min(getWidth() / 2f - 8, getHeight() - 24);
            cv.drawLine(ox - len, oy, ox + len, oy, dash);
            int[] angles = {15, 30, 45};
            for (int a : angles) {
                double rad = Math.toRadians(a);
                float dx = (float) Math.cos(rad) * len, dy = (float) Math.sin(rad) * len;
                cv.drawLine(ox, oy, ox + dx, oy - dy, line);
                cv.drawLine(ox, oy, ox - dx, oy - dy, line);
                cv.drawText(a + "°", ox + dx + 4, oy - dy + 8, txt);
            }
            line.setStyle(Paint.Style.FILL);
            cv.drawCircle(ox, oy, 6, line);
        }
    }
}

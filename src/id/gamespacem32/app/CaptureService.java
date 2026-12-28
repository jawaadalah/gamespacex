package id.gamespacem32.app;
// FEATURE_SCREEN_RECORD FEATURE_SCREENSHOT FEATURE_FPS_GAME_ANALYSIS FEATURE_CAPTURE_SESSION FEATURE_XCAPTURE
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.media.MediaScannerConnection;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Screen capture engine with a PERSISTENT capture session: the user grants
 *  the system consent once, the MediaProjection stays alive, and record /
 *  screenshot / FPS measurement then start and stop instantly with no further
 *  consent popup. Videos land in Movies/GameSpaceX, screenshots in
 *  Pictures/GameSpaceX via MediaStore. Recording is video only (no mic). */
public class CaptureService extends Service {
    public static final String ACTION_STOP = "id.gamespacem32.app.CAPTURE_STOP";
    public static final String ACTION_STOP_FPS = "id.gamespacem32.app.CAPTURE_STOP_FPS";
    public static final String ACTION_END_SESSION = "id.gamespacem32.app.CAPTURE_END_SESSION";
    public static volatile boolean recording = false;
    public static volatile boolean fpsCapturing = false;
    public static volatile boolean sessionAlive = false;
    public static volatile int gameFps = -1;

    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaProjection session;
    private VirtualDisplay recVd, shotVd, fpsVd;
    private MediaRecorder recorder;
    private ImageReader shotReader, fpsReader;
    private Uri outUri;
    private File outFile;
    private ParcelFileDescriptor pfd;
    private boolean shotDone = false;
    private boolean shotInProgress = false;
    private int shotGeneration = 0;
    private final Runnable fpsTicker = new Runnable() {
        @Override public void run() {
            if (!fpsCapturing) return;
            long now = System.currentTimeMillis();
            // Static screens deliver no new frames: without this ticker the
            // chip would keep showing the last FPS forever instead of 0.
            if (fpsWinStart > 0 && now - fpsWinStart >= 1000) {
                gameFps = (int) Math.round(fpsChanges * 1000.0 / (now - fpsWinStart));
                fpsChanges = 0; fpsWinStart = now;
            }
            h.postDelayed(this, 500);
        }
    };
    private boolean ending = false;
    private long fpsPrevHash = 0;
    private int fpsChanges = 0;
    private long fpsWinStart = 0;
    // FEATURE_XCAPTURE state: sampled-frame comparison for scene-change spikes
    private byte[] fpsSample;
    private byte[] fpsPrevSample;
    private int fpsPrevN = 0;
    private long lastAutoMark = 0;

    /** FEATURE_XCAPTURE: moment markers in pref moment_log — entries
     *  "absMillis|M" (manual) or "absMillis|A" (auto) joined by ";", capped 100. */
    public static void addMarker(android.content.Context ctx, String type) {
        try {
            android.content.SharedPreferences sp = ctx.getSharedPreferences("gs", android.content.Context.MODE_PRIVATE);
            String old = sp.getString("moment_log", "");
            if (old == null) old = "";
            java.util.ArrayList<String> list = new java.util.ArrayList<>();
            if (!old.isEmpty()) for (String e : old.split(";")) if (!e.isEmpty()) list.add(e);
            list.add(System.currentTimeMillis() + "|" + type);
            while (list.size() > 100) list.remove(0);
            sp.edit().putString("moment_log", android.text.TextUtils.join(";", list)).apply();
        } catch (Throwable ignored) {}
    }

    /** Auto marker: a frame whose sampled bytes differ from the previous frame
     *  by 55% or more is a scene-change spike (explosion, knock screen, winner
     *  banner). Cooldown 20 s. Honest limit: this detects BIG screen changes,
     *  not game events by name — candidates, not verdicts. */
    private void maybeAutoMark(double ratio) {
        if (ratio < 0.55) return;
        long now = System.currentTimeMillis();
        if (now - lastAutoMark < 20000) return;
        try {
            android.content.SharedPreferences sp = getSharedPreferences("gs", MODE_PRIVATE);
            if (!sp.getBoolean("xcapture_auto", false)) return;
            lastAutoMark = now;
            addMarker(this, "A");
            toast("⚡ X Capture: momen intens ditandai otomatis");
        } catch (Throwable ignored) {}
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopRecording();
            afterAction();
            return START_STICKY;
        }
        if (intent != null && ACTION_STOP_FPS.equals(intent.getAction())) {
            stopFpsCapture();
            afterAction();
            return START_STICKY;
        }
        if (intent != null && ACTION_END_SESSION.equals(intent.getAction())) {
            endSession();
            return START_NOT_STICKY;
        }
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        String mode = intent.getStringExtra("mode");
        if (mode == null) mode = "shot";
        if ("record".equals(mode) && recording) { stopRecording(); afterAction(); return START_STICKY; }
        if ("fps".equals(mode) && fpsCapturing) return START_STICKY;

        if (session == null) {
            Intent data = intent.getParcelableExtra("data");
            int rc = intent.getIntExtra("resultCode", 0);
            if (data == null) {
                toast("Sesi tangkap layar belum ada — setujui izin sistem dulu");
                stopSelf();
                return START_NOT_STICKY;
            }
            startFg(Lang.tr(this, "Sesi tangkap layar aktif"));
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            try { session = mpm.getMediaProjection(rc, data); } catch (Throwable t) {
                toast("Gagal membuat sesi tangkap: " + t.getMessage());
                stopSelf();
                return START_NOT_STICKY;
            }
            try { session.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { h.post(() -> { if (!ending) endSession(); }); }
            }, h); } catch (Throwable ignored) {}
            sessionAlive = true;
        }
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        if ("record".equals(mode)) startRecording(dm);
        else if ("fps".equals(mode)) startFpsCapture(dm);
        else takeShot(dm);
        refreshNotif();
        return START_STICKY;
    }

    /** After a stop action: stay alive while the session or FPS meter runs. */
    private void afterAction() {
        if (!sessionAlive && !fpsCapturing && !recording) { stopSelf(); return; }
        refreshNotif();
    }

    private void refreshNotif() {
        String text = recording ? Lang.tr(this, "Merekam layar…")
            : fpsCapturing ? Lang.tr(this, "Sesi tangkap aktif — mengukur FPS game")
            : Lang.tr(this, "Sesi tangkap layar aktif — rekam/screenshot siap tanpa popup izin");
        startFg(text);
    }

    private void startFg(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("gs_capture", "GameSpaceX Rekam Layar", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "gs_capture");
        } else {
            b = new Notification.Builder(this);
        }
        b.setContentTitle("GameSpaceX").setContentText(text).setSmallIcon(android.R.drawable.ic_dialog_info);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        if (recording) {
            Intent stop = new Intent(this, CaptureService.class); stop.setAction(ACTION_STOP);
            b.addAction(android.R.drawable.ic_media_pause, Lang.tr(this, "Stop Rekam"), PendingIntent.getService(this, 3, stop, piFlags));
        }
        Intent end = new Intent(this, CaptureService.class); end.setAction(ACTION_END_SESSION);
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel, Lang.tr(this, "Akhiri Sesi"), PendingIntent.getService(this, 4, end, piFlags));
        Notification n = b.build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(9, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            else startForeground(9, n);
        } catch (Throwable t) {
            try { startForeground(9, n); } catch (Throwable ignored) {}
        }
    }

    private String stamp() { return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()); }

    private DisplayMetrics metrics() {
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        return dm;
    }

    private void startRecording(DisplayMetrics dm) {
        if (session == null || recording) return;
        try {
            recorder = new MediaRecorder();
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            ContentResolver cr = getContentResolver();
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Video.Media.DISPLAY_NAME, "GameSpaceX_" + stamp() + ".mp4");
                cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/GameSpaceX");
                cv.put(MediaStore.Video.Media.IS_PENDING, 1);
                outUri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                if (outUri == null) throw new IllegalStateException("MediaStore insert gagal");
                pfd = cr.openFileDescriptor(outUri, "w");
                recorder.setOutputFile(pfd.getFileDescriptor());
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "GameSpaceX");
                if (!dir.exists()) dir.mkdirs();
                outFile = new File(dir, "GameSpaceX_" + stamp() + ".mp4");
                recorder.setOutputFile(outFile.getAbsolutePath());
            }
            recorder.setVideoSize(dm.widthPixels, dm.heightPixels);
            recorder.setVideoFrameRate(30);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setVideoEncodingBitRate(8_000_000);
            recorder.prepare();
            recVd = session.createVirtualDisplay("gsx-rec", dm.widthPixels, dm.heightPixels, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, null);
            recorder.start();
            recording = true;
            toast("⏺ Merekam layar (tanpa suara)");
        } catch (Throwable t) {
            toast("Gagal mulai rekam: " + t.getMessage());
            releaseRecorder();
            deletePendingOutput(); // no orphan pending MediaStore row
        }
    }

    private void stopRecording() {
        if (!recording) { releaseRecorder(); return; }
        recording = false;
        boolean stopOk = true;
        try { if (recorder != null) recorder.stop(); }
        catch (Throwable t) { stopOk = false; } // e.g. stopped too quickly
        releaseRecorder();
        if (!stopOk) {
            deletePendingOutput();
            toast("Rekaman terlalu singkat / gagal — file dibuang");
            return;
        }
        try {
            if (outUri != null && Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(outUri, cv, null, null);
                outUri = null;
            }
            if (outFile != null) { MediaScannerConnection.scanFile(this, new String[]{outFile.getAbsolutePath()}, null, null); outFile = null; }
        } catch (Throwable ignored) {}
        toast("⏹ Rekaman tersimpan di Movies/GameSpaceX");
    }

    private void deletePendingOutput() {
        try { if (outUri != null) getContentResolver().delete(outUri, null, null); } catch (Throwable ignored) {}
        outUri = null;
        try { if (outFile != null && outFile.exists()) outFile.delete(); } catch (Throwable ignored) {}
        outFile = null;
    }

    private void releaseRecorder() {
        try { if (recVd != null) recVd.release(); } catch (Throwable ignored) {}
        recVd = null;
        try { if (recorder != null) { recorder.reset(); recorder.release(); } } catch (Throwable ignored) {}
        recorder = null;
        try { if (pfd != null) pfd.close(); } catch (Throwable ignored) {}
        pfd = null;
    }

    private void takeShot(DisplayMetrics dm) {
        if (session == null || shotInProgress) return;
        try {
            shotDone = false;
            shotInProgress = true;
            final int gen = ++shotGeneration;
            shotReader = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 2);
            shotVd = session.createVirtualDisplay("gsx-shot", dm.widthPixels, dm.heightPixels, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, shotReader.getSurface(), null, null);
            shotReader.setOnImageAvailableListener(r -> {
                if (shotDone) return;
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                    if (img == null) return;
                    shotDone = true;
                    Image.Plane plane = img.getPlanes()[0];
                    ByteBuffer buf = plane.getBuffer();
                    int ps = plane.getPixelStride(), rs = plane.getRowStride();
                    int paddedW = rs / ps;
                    Bitmap full = Bitmap.createBitmap(paddedW, dm.heightPixels, Bitmap.Config.ARGB_8888);
                    full.copyPixelsFromBuffer(buf);
                    final Bitmap bmp = Bitmap.createBitmap(full, 0, 0, dm.widthPixels, dm.heightPixels);
                    if (full != bmp) full.recycle();
                    // PNG compression of a full-res frame must not block the
                    // main thread (overlay chip would freeze).
                    new Thread(() -> {
                        try { saveShot(bmp); } finally { bmp.recycle(); }
                    }).start();
                } catch (Throwable t) {
                    toast("Screenshot gagal: " + t.getMessage());
                } finally {
                    if (img != null) img.close();
                    releaseShot();
                }
            }, h);
            h.postDelayed(() -> {
                // Only this shot's own timeout may release it — a stale
                // timeout must not kill the next screenshot.
                if (gen == shotGeneration && shotInProgress && !shotDone) {
                    toast("Screenshot timeout"); releaseShot();
                }
            }, 5000);
        } catch (Throwable t) {
            toast("Screenshot gagal: " + t.getMessage());
            releaseShot();
        }
    }

    private void releaseShot() {
        shotInProgress = false;
        try { if (shotVd != null) shotVd.release(); } catch (Throwable ignored) {}
        shotVd = null;
        try { if (shotReader != null) shotReader.close(); } catch (Throwable ignored) {}
        shotReader = null;
    }

    private void saveShot(Bitmap bmp) {
        Uri pendingUri = null;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, "GameSpaceX_" + stamp() + ".png");
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GameSpaceX");
                cv.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new IllegalStateException("MediaStore insert gagal");
                pendingUri = uri;
                OutputStream os = getContentResolver().openOutputStream(uri);
                bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                if (os != null) os.close();
                cv.clear(); cv.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(uri, cv, null, null);
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "GameSpaceX");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, "GameSpaceX_" + stamp() + ".png");
                FileOutputStream fos = new FileOutputStream(f);
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.close();
                MediaScannerConnection.scanFile(this, new String[]{f.getAbsolutePath()}, null, null);
            }
            toast("📸 Screenshot tersimpan di Pictures/GameSpaceX");
        } catch (Throwable t) {
            // No orphan pending row when saving fails halfway.
            if (pendingUri != null) {
                try { getContentResolver().delete(pendingUri, null, null); } catch (Throwable ignored) {}
            }
            toast("Simpan screenshot gagal: " + t.getMessage());
        }
    }

    /** FEATURE_FPS_GAME_ANALYSIS: counts frames that actually CHANGE each second
     *  on a downscaled capture feed. During gameplay that tracks the rendered
     *  frame rate of the game — the real no-root approximation of internal FPS.
     *  Static screens read low because identical frames carry no new image.
     *  Nothing from this feed is recorded or stored. */
    private void startFpsCapture(DisplayMetrics dm) {
        if (session == null || fpsCapturing) return;
        try {
            int w = 360;
            int hh = Math.max(2, (int) (360f * dm.heightPixels / Math.max(1, dm.widthPixels)));
            fpsReader = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2);
            fpsVd = session.createVirtualDisplay("gsx-fps", w, hh, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, fpsReader.getSurface(), null, null);
            fpsPrevHash = 0; fpsChanges = 0; fpsWinStart = System.currentTimeMillis(); gameFps = -1;
            fpsPrevSample = null; fpsPrevN = 0; lastAutoMark = 0;
            fpsReader.setOnImageAvailableListener(r -> {
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                    if (img == null) return;
                    ByteBuffer buf = img.getPlanes()[0].getBuffer();
                    int total = buf.remaining();
                    int step = Math.max(1, total / 2048);
                    if (fpsSample == null) fpsSample = new byte[2048];
                    int n = 0;
                    long hash = 1125899906842597L;
                    for (int i = 0; i < total && n < 2048; i += step) {
                        byte b = buf.get(i);
                        fpsSample[n++] = b;
                        hash = (hash ^ (b & 0xff)) * 1099511628211L;
                    }
                    if (fpsPrevSample != null && n == fpsPrevN && n > 0) {
                        int diff = 0;
                        for (int j = 0; j < n; j++) if (fpsSample[j] != fpsPrevSample[j]) diff++;
                        maybeAutoMark(diff / (double) n);
                    }
                    byte[] swap = fpsPrevSample; fpsPrevSample = fpsSample; fpsSample = swap; fpsPrevN = n;
                    if (fpsPrevHash != 0 && hash != fpsPrevHash) fpsChanges++;
                    fpsPrevHash = hash;
                    long now = System.currentTimeMillis();
                    if (now - fpsWinStart >= 1000) {
                        gameFps = (int) Math.round(fpsChanges * 1000.0 / (now - fpsWinStart));
                        fpsChanges = 0; fpsWinStart = now;
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (img != null) img.close();
                }
            }, h);
            fpsCapturing = true;
            getSharedPreferences("gs", MODE_PRIVATE).edit().putBoolean("assist_fps_game", true).apply();
            h.removeCallbacks(fpsTicker);
            h.postDelayed(fpsTicker, 500);
            toast("🎞 Pengukuran FPS game aktif — lihat chip overlay");
        } catch (Throwable t) {
            toast("Pengukuran FPS gagal: " + t.getMessage());
            getSharedPreferences("gs", MODE_PRIVATE).edit().putBoolean("assist_fps_game", false).apply();
            stopFpsCapture();
        }
    }

    private void stopFpsCapture() {
        fpsCapturing = false;
        gameFps = -1;
        h.removeCallbacks(fpsTicker);
        try { if (fpsVd != null) fpsVd.release(); } catch (Throwable ignored) {}
        fpsVd = null;
        try { if (fpsReader != null) fpsReader.close(); } catch (Throwable ignored) {}
        fpsReader = null;
    }

    private void endSession() {
        ending = true;
        getSharedPreferences("gs", MODE_PRIVATE).edit().putBoolean("assist_fps_game", false).apply();
        if (recording) stopRecording();
        stopFpsCapture();
        releaseShot();
        releaseRecorder();
        try { if (session != null) session.stop(); } catch (Throwable ignored) {}
        session = null;
        sessionAlive = false;
        gameFps = -1;
        try { stopForeground(true); } catch (Throwable ignored) {}
        stopSelf();
    }

    private void toast(final String msg) {
        h.post(() -> {
            try {
                Toast.makeText(getApplicationContext(),
                    Lang.tr(getApplicationContext(), msg), Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {}
        });
    }

    @Override public void onDestroy() {
        ending = true;
        try { getSharedPreferences("gs", MODE_PRIVATE).edit().putBoolean("assist_fps_game", false).apply(); } catch (Throwable ignored) {}
        // Finalize (or discard) the recording properly instead of leaving a
        // pending MediaStore row that never becomes visible.
        if (recording) stopRecording();
        stopFpsCapture();
        releaseShot();
        releaseRecorder();
        try { if (session != null) session.stop(); } catch (Throwable ignored) {}
        session = null;
        sessionAlive = false;
        super.onDestroy();
    }
}

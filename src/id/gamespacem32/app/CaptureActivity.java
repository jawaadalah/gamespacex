package id.gamespacem32.app;
// FEATURE_SCREEN_RECORD FEATURE_SCREENSHOT FEATURE_CAPTURE_SESSION
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Trampoline for screen capture. With the persistent capture session, the
 *  system consent is only requested when no session is alive yet; afterwards
 *  record / screenshot / FPS actions are forwarded straight to CaptureService
 *  with no popup at all. A small visible card is shown while asking, so the
 *  user can see the tap actually did something. */
public class CaptureActivity extends Activity {
    public static final String EXTRA_MODE = "mode";
    private String mode = "shot";

    public static void launch(Context c, String mode) {
        Intent i = new Intent(c, CaptureActivity.class);
        i.putExtra(EXTRA_MODE, mode);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); }
        catch (Throwable t) { Toast.makeText(c, "Tidak bisa membuka izin tangkap layar: " + t.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        mode = getIntent().getStringExtra(EXTRA_MODE);
        if (mode == null) mode = "shot";
        if ("record".equals(mode) && CaptureService.recording) {
            sendToService(CaptureService.ACTION_STOP, null, 0);
            finish();
            return;
        }
        if ("fps".equals(mode) && CaptureService.fpsCapturing) { finish(); return; }
        if (CaptureService.sessionAlive) {
            // Session already granted once: forward instantly, no consent popup.
            Intent i = new Intent(this, CaptureService.class);
            i.putExtra("mode", mode);
            startCaptureService(i);
            finish();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.rgb(5, 11, 26));
        box.setPadding(48, 48, 48, 48);
        TextView t = new TextView(this);
        t.setText(Lang.tr(this, "◢ GAMESPACEX\n\nMeminta izin tangkap layar dari sistem…\nKetuk 'Mulai sekarang' pada dialog sistem. Izin ini hanya diminta SEKALI per sesi — setelah itu rekam & screenshot jalan tanpa popup."));
        t.setTextColor(Color.rgb(230, 238, 247));
        t.setTextSize(15);
        box.addView(t);
        setContentView(box);
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        if (mpm == null) {
            try { Toast.makeText(this, "Tangkap layar tidak tersedia di HP ini", Toast.LENGTH_LONG).show(); }
            catch (Throwable ignored) {}
            finish();
            return;
        }
        try {
            startActivityForResult(mpm.createScreenCaptureIntent(), 77);
        } catch (Throwable err) {
            try { Toast.makeText(this, "Tangkap layar tidak bisa dibuka", Toast.LENGTH_LONG).show(); }
            catch (Throwable ignored) {}
            finish();
        }
    }

    private void sendToService(String action, Intent data, int rc) {
        Intent i = new Intent(this, CaptureService.class);
        i.setAction(action);
        startCaptureService(i);
    }

    private void startCaptureService(Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        } catch (Throwable t) {
            Toast.makeText(this, "Gagal memulai layanan tangkap: " + t.getMessage(), Toast.LENGTH_LONG).show();
            try { startService(i); } catch (Throwable ignored) {}
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 77) {
            if (res == RESULT_OK && data != null) {
                Intent i = new Intent(this, CaptureService.class);
                i.putExtra("resultCode", res);
                i.putExtra("data", data);
                i.putExtra("mode", mode);
                startCaptureService(i);
            } else {
                if ("fps".equals(mode)) {
                    getSharedPreferences("gs", MODE_PRIVATE).edit()
                        .putBoolean("assist_fps_game", false).apply();
                }
                Toast.makeText(this, "Izin tangkap layar ditolak", Toast.LENGTH_SHORT).show();
            }
        }
        finish();
    }
}

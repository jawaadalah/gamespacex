package id.gamespacem32.app;
// FEATURE_QS_TILE
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: toggles the GameSpaceX floating overlay straight from
 *  the notification shade, without opening the app. */
public class TileServiceX extends TileService {
    @Override public void onStartListening() {
        super.onStartListening();
        refresh();
    }
    @Override public void onClick() {
        super.onClick();
        if (!Settings.canDrawOverlays(this)) {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(PendingIntentCompat.activity(this, i));
                } else {
                    startActivityAndCollapse(i);
                }
            } catch (Throwable t) {
                try { startActivity(i); } catch (Throwable ignored) {}
            }
            return;
        }
        // Keep the global switch in sync, or the app would restart the
        // overlay on next open after the user stopped it from the tile.
        if (OverlayService.running) {
            getSharedPreferences("gs", MODE_PRIVATE).edit().putBoolean("overlay_on", false).apply();
            OverlayService.stop(this);
        } else {
            getSharedPreferences("gs", MODE_PRIVATE).edit().putBoolean("overlay_on", true).apply();
            OverlayService.start(this);
        }
        refresh();
    }
    private void refresh() {
        Tile t = getQsTile();
        if (t != null) {
            t.setLabel("GameSpaceX Overlay");
            t.setState(OverlayService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            t.updateTile();
        }
    }
    /** Helper kept tiny: wraps an intent into a PendingIntent for the API 34 collapse API. */
    static class PendingIntentCompat {
        static android.app.PendingIntent activity(android.content.Context c, Intent i) {
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0);
            return android.app.PendingIntent.getActivity(c, 5, i, flags);
        }
    }
}

package id.gamespacem32.app;
// FEATURE_TILE_MATCH
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;
import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile that toggles PUBG Mode Match straight from the
 *  notification shade — no need to open the app before a match. State is
 *  read back from the same pref the panel and the Mode tab use, so all
 *  three switches always agree. */
public class TileMatchService extends TileService {
    @Override public void onStartListening() {
        super.onStartListening();
        refresh();
    }
    private void refresh() {
        Tile t = getQsTile();
        if (t == null) return;
        SharedPreferences sp = getSharedPreferences("gs", MODE_PRIVATE);
        boolean on = sp.getBoolean("pubg_match", false);
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Mode Match");
        try { t.setIcon(Icon.createWithResource(getPackageName(), R.mipmap.ic_launcher)); } catch (Throwable ignored) {}
        t.updateTile();
    }
    @Override public void onClick() {
        super.onClick();
        SharedPreferences sp = getSharedPreferences("gs", MODE_PRIVATE);
        boolean on = !sp.getBoolean("pubg_match", false);
        if (on && !Settings.canDrawOverlays(this)) {
            // Without overlay permission Match cannot show anything; open
            // the Mode tab instead of marking the tile active on a lie.
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra("tab", 3);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(TileServiceX.PendingIntentCompat.activity(this, i));
                } else {
                    startActivityAndCollapse(i);
                }
            } catch (Throwable t) {
                try { startActivity(i); } catch (Throwable ignored) {}
            }
            refresh();
            return;
        }
        if (on) {
            sp.edit().putBoolean("overlay_on", true).apply();
            OverlayService.start(this);
        }
        OverlayService.applyMatchMode(this, sp, on);
        refresh();
    }
}

package id.gamespacem32.app;
// FEATURE_HOME_WIDGET
import android.app.ActivityManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.widget.RemoteViews;

/** Home-screen widget: RAM and battery at a glance, tap opens GameSpaceX. */
public class WidgetX extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) {
            RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget_x);
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) am.getMemoryInfo(mi);
            int ramPct = (int) ((mi.totalMem - mi.availMem) * 100 / Math.max(1, mi.totalMem));
            Intent bi = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int lvl = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) : -1;
            int scale = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100) : 100;
            if (lvl >= 0 && scale > 0) lvl = lvl * 100 / scale;
            rv.setTextViewText(R.id.widget_stats, "RAM " + ramPct + "%  •  " + Lang.tr(c, "Baterai") + " " + (lvl >= 0 ? lvl + "%" : "?"));
            Intent open = new Intent(c, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            rv.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(c, 7, open, flags));
            mgr.updateAppWidget(id, rv);
        }
    }
}

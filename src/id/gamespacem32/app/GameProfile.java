package id.gamespacem32.app;
// FEATURE_GAME_PROFILE_FIX_V203
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

/**
 * Per-game profile rules + session ownership (v2.0.3 bug-fix pass).
 *
 * Before this class the profile dialog only *stored* values and several of
 * them were never applied: Auto-DND and brightness did nothing, the overlay
 * switch defaulted ON in the dialog while launch defaulted to the global
 * switch, and the level chips showed "Gaming" even when launch actually
 * used the global boost mode. The rules now live in one place:
 *  - level: explicit per-game level, or LEVEL_GLOBAL when unset/-1;
 *  - overlay: explicit per-game switch, otherwise the global switch;
 *  - brightness: only when the user explicitly enabled it (key present),
 *    so old profiles never change brightness by surprise;
 *  - DND/brightness applied for a game session remember the previous
 *    system values and restore them when the session ends — but only if
 *    the current value is still the one this profile applied, so manual
 *    changes made during the game are never overwritten.
 */
public final class GameProfile {
    public static final int LEVEL_GLOBAL = -1;
    public static final int WARN_DND_PERMISSION = 1;
    public static final int WARN_BRIGHT_PERMISSION = 2;

    private static final String K_ACTIVE = "profile_session_pkg";
    private static final String K_DND_APPLIED = "profile_session_dnd_applied";
    private static final String K_DND_OWNERS = "dnd_owners";
    private static final String K_DND_BASE = "dnd_base_filter";
    private static final String K_BRIGHT_APPLIED = "profile_session_bright_applied";
    private static final String K_BRIGHT_PREV_MODE = "profile_session_bright_prev_mode";
    private static final String K_BRIGHT_PREV_VALUE = "profile_session_bright_prev_value";

    private GameProfile() {}

    public static int storedLevel(SharedPreferences sp, String pkg) {
        if (pkg == null || !sp.contains("profile_" + pkg + "_level")) return LEVEL_GLOBAL;
        int v = PerformanceEngine.safeInt(sp, "profile_" + pkg + "_level", LEVEL_GLOBAL);
        return v >= 0 && v <= 3 ? v : LEVEL_GLOBAL;
    }

    public static int effectiveMode(SharedPreferences sp, String pkg) {
        int level = storedLevel(sp, pkg);
        if (level != LEVEL_GLOBAL) return PerformanceEngine.clampMode(level);
        return PerformanceEngine.clampMode(PerformanceEngine.safeInt(sp, "boost_level", PerformanceEngine.MODE_STANDARD));
    }

    public static boolean overlayEnabled(SharedPreferences sp, String pkg) {
        if (pkg != null && sp.contains("profile_" + pkg + "_overlay")) {
            return PerformanceEngine.safeBool(sp, "profile_" + pkg + "_overlay", false);
        }
        return PerformanceEngine.safeBool(sp, "overlay_on", false);
    }

    public static boolean dndEnabled(SharedPreferences sp, String pkg) {
        return pkg != null && PerformanceEngine.safeBool(sp, "profile_" + pkg + "_dnd", false);
    }

    public static boolean brightnessEnabled(SharedPreferences sp, String pkg) {
        return pkg != null && sp.contains("profile_" + pkg + "_bright");
    }

    public static int brightnessValue(SharedPreferences sp, String pkg) {
        int v = pkg == null ? 180 : PerformanceEngine.safeInt(sp, "profile_" + pkg + "_bright", 180);
        return Math.max(10, Math.min(255, v));
    }

    public static boolean hasSessionSettings(SharedPreferences sp, String pkg) {
        return dndEnabled(sp, pkg) || brightnessEnabled(sp, pkg);
    }

    public static String activePkg(SharedPreferences sp) {
        String pkg = PerformanceEngine.safeString(sp, K_ACTIVE, null);
        return pkg == null || pkg.isEmpty() ? null : pkg;
    }

    public static void clearProfile(SharedPreferences sp, String pkg) {
        if (pkg == null) return;
        sp.edit()
            .remove("profile_" + pkg + "_level")
            .remove("profile_" + pkg + "_dnd")
            .remove("profile_" + pkg + "_bright")
            .remove("profile_" + pkg + "_overlay")
            .apply();
    }

    /**
     * Shared DND ownership: game profile and Mode Match can both want DND.
     * The base filter is saved by the first owner and restored by the last
     * one to release — neither can strand DND on or cancel the other.
     * Returns false when notification-policy access is not granted.
     */
    public static boolean acquireDnd(Context ctx, SharedPreferences sp, String owner) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || !nm.isNotificationPolicyAccessGranted()) return false;
            java.util.HashSet<String> owners = new java.util.HashSet<>(
                PerformanceEngine.safeStringSet(sp, K_DND_OWNERS));
            SharedPreferences.Editor ed = sp.edit();
            if (owners.isEmpty()) ed.putInt(K_DND_BASE, nm.getCurrentInterruptionFilter());
            owners.add(owner);
            ed.putStringSet(K_DND_OWNERS, owners).apply();
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void releaseDnd(Context ctx, SharedPreferences sp, String owner) {
        try {
            java.util.HashSet<String> owners = new java.util.HashSet<>(
                PerformanceEngine.safeStringSet(sp, K_DND_OWNERS));
            if (!owners.remove(owner)) return;
            SharedPreferences.Editor ed = sp.edit();
            ed.putStringSet(K_DND_OWNERS, owners);
            if (owners.isEmpty()) {
                NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null && nm.isNotificationPolicyAccessGranted()
                        && nm.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_NONE) {
                    int base = PerformanceEngine.safeInt(sp, K_DND_BASE, NotificationManager.INTERRUPTION_FILTER_ALL);
                    if (base < NotificationManager.INTERRUPTION_FILTER_ALL
                            || base > NotificationManager.INTERRUPTION_FILTER_ALARMS) {
                        base = NotificationManager.INTERRUPTION_FILTER_ALL;
                    }
                    nm.setInterruptionFilter(base);
                }
                ed.remove(K_DND_BASE);
            }
            ed.apply();
        } catch (Throwable ignored) {}
    }

    /**
     * Applies DND/brightness for this game. Returns a WARN_* bitmask for
     * settings the user enabled but Android has not granted yet.
     */
    public static int applySession(Context ctx, SharedPreferences sp, String pkg) {
        try {
            return applySessionInner(ctx, sp, pkg);
        } catch (Throwable t) {
            return 0; // profile application must never crash the app/boost
        }
    }

    private static int applySessionInner(Context ctx, SharedPreferences sp, String pkg) {
        if (pkg == null || pkg.isEmpty()) return 0;
        String active = activePkg(sp);
        if (active != null && !active.equals(pkg)) restoreSession(ctx, sp);
        if (!hasSessionSettings(sp, pkg)) {
            if (pkg.equals(active)) restoreSession(ctx, sp);
            return 0;
        }
        int warn = 0;
        SharedPreferences.Editor ed = sp.edit();
        ed.putString(K_ACTIVE, pkg);

        if (dndEnabled(sp, pkg)) {
            if (acquireDnd(ctx, sp, "profile")) ed.putBoolean(K_DND_APPLIED, true);
            else warn |= WARN_DND_PERMISSION;
        } else if (PerformanceEngine.safeBool(sp, K_DND_APPLIED, false)) {
            releaseDnd(ctx, sp, "profile");
            ed.putBoolean(K_DND_APPLIED, false);
        }

        if (brightnessEnabled(sp, pkg)) {
            if (Settings.System.canWrite(ctx)) {
                try {
                    if (!sp.contains(K_BRIGHT_APPLIED)) {
                        int prevMode = Settings.System.getInt(ctx.getContentResolver(),
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
                        int prevValue = Settings.System.getInt(ctx.getContentResolver(),
                            Settings.System.SCREEN_BRIGHTNESS, 128);
                        ed.putInt(K_BRIGHT_PREV_MODE, prevMode);
                        ed.putInt(K_BRIGHT_PREV_VALUE, Math.max(10, Math.min(255, prevValue)));
                    }
                    int value = brightnessValue(sp, pkg);
                    Settings.System.putInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                    Settings.System.putInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, value);
                    ed.putInt(K_BRIGHT_APPLIED, value);
                } catch (Throwable ignored) {
                    warn |= WARN_BRIGHT_PERMISSION;
                }
            } else {
                warn |= WARN_BRIGHT_PERMISSION;
            }
        } else if (sp.contains(K_BRIGHT_APPLIED)) {
            restoreBrightness(ctx, sp, ed);
        }
        ed.apply();
        return warn;
    }

    /** Restores whatever applySession changed, respecting manual changes. */
    public static void restoreSession(Context ctx, SharedPreferences sp) {
        try {
            restoreSessionInner(ctx, sp);
        } catch (Throwable ignored) {}
    }

    private static void restoreSessionInner(Context ctx, SharedPreferences sp) {
        if (activePkg(sp) == null
                && !PerformanceEngine.safeBool(sp, K_DND_APPLIED, false)
                && !sp.contains(K_BRIGHT_APPLIED)) return;
        SharedPreferences.Editor ed = sp.edit();
        if (PerformanceEngine.safeBool(sp, K_DND_APPLIED, false)) restoreDnd(ctx, sp, ed);
        if (sp.contains(K_BRIGHT_APPLIED)) restoreBrightness(ctx, sp, ed);
        ed.remove(K_ACTIVE);
        ed.apply();
    }

    private static void restoreDnd(Context ctx, SharedPreferences sp, SharedPreferences.Editor ed) {
        releaseDnd(ctx, sp, "profile");
        ed.putBoolean(K_DND_APPLIED, false);
    }

    private static void restoreBrightness(Context ctx, SharedPreferences sp, SharedPreferences.Editor ed) {
        try {
            if (Settings.System.canWrite(ctx)) {
                int applied = PerformanceEngine.safeInt(sp, K_BRIGHT_APPLIED, -1);
                int current = Settings.System.getInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, -1);
                int currentMode = Settings.System.getInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
                // Only restore if the user did not change brightness manually
                // during the game (value/mode still exactly what we applied).
                if (current == applied
                        && currentMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) {
                    int prevMode = PerformanceEngine.safeInt(sp, K_BRIGHT_PREV_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
                    int prevValue = Math.max(10, Math.min(255,
                        PerformanceEngine.safeInt(sp, K_BRIGHT_PREV_VALUE, 128)));
                    Settings.System.putInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, prevValue);
                    Settings.System.putInt(ctx.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE, prevMode);
                }
            }
        } catch (Throwable ignored) {}
        ed.remove(K_BRIGHT_APPLIED);
        ed.remove(K_BRIGHT_PREV_MODE);
        ed.remove(K_BRIGHT_PREV_VALUE);
    }
}

package id.gamespacem32.app;
// FEATURE_ADAPTIVE_PERF_ENGINE_V2 FEATURE_BOOST_FC_FIX_V204
import android.app.ActivityManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * GameSpaceX 2.0 Adaptive Performance Engine.
 *
 * One shared engine for the Tools boost button, launch auto-boost, the
 * foreground-game auto-boost and the overlay quick boost. It replaces the
 * old duplicated "kill everything in a loop" code with:
 *  - a real global-profile preset (monitoring, overlay refresh, boost mode),
 *  - five boost modes including a rule-based Smart Adaptive mode that reads
 *    RAM pressure, temperature, battery state and the previous boost result,
 *  - protected-package rules (foreground/session game, launcher, keyboard,
 *    accessibility services, default SMS/dialer, persistent apps and apps
 *    used very recently),
 *  - staged passes with measured RAM before/after, and
 *  - background execution so the UI never freezes while boosting.
 *
 * Honest scope: without root Android decides which background processes
 * actually stop. This engine never claims a process died; it reports how
 * many packages were asked to stop and the measured free-RAM change.
 */
public final class PerformanceEngine {
    public static final int MODE_LIGHT = 0;
    public static final int MODE_STANDARD = 1;
    public static final int MODE_GAMING = 2;
    public static final int MODE_ULTRA = 3;
    public static final int MODE_ADAPTIVE = 4;

    public static final int PROFILE_HEMAT = 0;
    public static final int PROFILE_SEIMBANG = 1;
    public static final int PROFILE_GAMING = 2;
    public static final int PROFILE_ULTRA = 3;
    public static final int PROFILE_ADAPTIVE = 4;

    public static final int TRIGGER_MANUAL = 0;
    public static final int TRIGGER_LAUNCH = 1;
    public static final int TRIGGER_AUTO = 2;
    public static final int TRIGGER_QUICK = 3;

    public static final int REASON_MANUAL = 0;
    public static final int REASON_PRESSURE = 1;
    public static final int REASON_HEALTHY = 2;
    public static final int REASON_LOW_MEMORY = 3;
    public static final int REASON_THERMAL = 4;
    public static final int REASON_BATTERY = 5;
    public static final int REASON_PROFILE_CAP = 6;
    public static final int REASON_PROFILE_FLOOR = 7;
    public static final int REASON_HISTORY = 8;
    public static final int REASON_COOLDOWN = 9;
    public static final int REASON_BUSY = 10;

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PerformanceEngine() {}

    public interface Callback { void onResult(Result result); }

    public static final class Snapshot {
        public long totalMem, availMem;
        public int availPct, batteryPct, pressureScore, recommendedMode, reason;
        public float tempC;
        public boolean lowMemory, charging;
    }

    public static final class Result {
        public int requestedMode, effectiveMode, trigger, reason;
        public long beforeAvail, afterAvail, totalMem, cacheFreed, durationMs;
        public int candidates, requestedStops, protectedCount, systemSkipped, passes;
        public boolean skipped;
        public String error;
        public long freedBytes() { return afterAvail - beforeAvail; }
    }

    private static final class Candidate {
        final String pkg; final long lastUsed; final boolean system; final int tier;
        Candidate(String pkg, long lastUsed, boolean system, int tier) {
            this.pkg = pkg; this.lastUsed = lastUsed; this.system = system; this.tier = tier;
        }
    }

    private static final class CandidateSet {
        final List<Candidate> normal = new ArrayList<>();
        final List<Candidate> recent = new ArrayList<>();
    }

    /** One-time migration: old boost_level 2 meant Ultra; v2 inserts Gaming
     *  at 2 and moves Ultra to 3, Adaptive is 4. */
    public static void ensureMigrated(SharedPreferences sp) {
        if (sp == null || safeBool(sp, "perf_engine_v2", false)) return;
        int old = safeInt(sp, "boost_level", MODE_STANDARD);
        int mapped = old == 2 ? MODE_ULTRA : old;
        if (mapped < MODE_LIGHT || mapped > MODE_ULTRA) mapped = MODE_STANDARD;
        SharedPreferences.Editor ed = sp.edit();
        ed.putInt("boost_level", mapped);
        ed.putBoolean("perf_engine_v2", true);
        if (!sp.contains("overlay_refresh_ms")) ed.putInt("overlay_refresh_ms", 2000);
        int profile = safeInt(sp, "global_profile", PROFILE_SEIMBANG);
        if (profile < 0 || profile > PROFILE_ADAPTIVE) ed.putInt("global_profile", PROFILE_SEIMBANG);
        ed.apply();
    }

    public static int clampMode(int mode) {
        return mode < MODE_LIGHT ? MODE_STANDARD : Math.min(mode, MODE_ADAPTIVE);
    }

    public static int clampProfile(int profile) {
        return profile < 0 ? PROFILE_SEIMBANG : Math.min(profile, PROFILE_ADAPTIVE);
    }

    /** Type-safe pref reads: a corrupted/wrong-type value must degrade to
     *  the default (and be removed), never ClassCastException-crash boost. */
    public static int safeInt(SharedPreferences sp, String key, int def) {
        try { return sp.getInt(key, def); }
        catch (Throwable t) { try { sp.edit().remove(key).apply(); } catch (Throwable ignored) {} return def; }
    }
    public static long safeLong(SharedPreferences sp, String key, long def) {
        try { return sp.getLong(key, def); }
        catch (Throwable t) { try { sp.edit().remove(key).apply(); } catch (Throwable ignored) {} return def; }
    }
    public static boolean safeBool(SharedPreferences sp, String key, boolean def) {
        try { return sp.getBoolean(key, def); }
        catch (Throwable t) { try { sp.edit().remove(key).apply(); } catch (Throwable ignored) {} return def; }
    }
    public static String safeString(SharedPreferences sp, String key, String def) {
        try { return sp.getString(key, def); }
        catch (Throwable t) { try { sp.edit().remove(key).apply(); } catch (Throwable ignored) {} return def; }
    }
    public static java.util.Set<String> safeStringSet(SharedPreferences sp, String key) {
        try {
            java.util.Set<String> v = sp.getStringSet(key, java.util.Collections.emptySet());
            return v == null ? java.util.Collections.emptySet() : v;
        } catch (Throwable t) {
            try { sp.edit().remove(key).apply(); } catch (Throwable ignored) {}
            return java.util.Collections.emptySet();
        }
    }

    public static String modeNameKey(int mode) {
        switch (clampMode(mode)) {
            case MODE_LIGHT: return "lvl_light";
            case MODE_GAMING: return "lvl_gaming";
            case MODE_ULTRA: return "lvl_ultra";
            case MODE_ADAPTIVE: return "lvl_adaptive";
            default: return "lvl_std";
        }
    }

    /** Indonesian source strings; callers pass them through Lang.tr. */
    public static String modeDescription(int mode) {
        switch (clampMode(mode)) {
            case MODE_LIGHT:
                return "Ringan: tanpa menutup aplikasi lain. Hanya membersihkan cache GameSpaceX — paling aman untuk baterai dan suhu.";
            case MODE_GAMING:
                return "Gaming: menutup aplikasi latar non-sistem yang tidak baru dipakai, lalu pass kedua bila tekanan RAM masih tinggi. Aplikasi penting tetap dilindungi.";
            case MODE_ULTRA:
                return "Ultra: pembersihan terdalam termasuk proses latar sistem yang aman diminta berhenti, dengan perlindungan aplikasi kritis dan yang baru dipakai. Gunakan sebelum game berat.";
            case MODE_ADAPTIVE:
                return "Adaptif Cerdas: mesin membaca tekanan RAM, suhu, baterai, profil global, dan hasil boost terakhir, lalu memilih level paling masuk akal saat itu juga.";
            default:
                return "Standar: keseimbangan aman — menutup aplikasi latar non-sistem yang sudah lama tidak dipakai, tanpa menyentuh aplikasi penting.";
        }
    }

    public static String profileDescription(int profile) {
        switch (clampProfile(profile)) {
            case PROFILE_HEMAT:
                return "Preset Hemat: monitoring 5 detik • overlay 3 detik • boost Ringan. Fokus baterai dan suhu; boost otomatis dibatasi maksimal Standar.";
            case PROFILE_GAMING:
                return "Preset Gaming: monitoring 1 detik • overlay 1 detik • boost Gaming. Respons cepat untuk sesi main serius.";
            case PROFILE_ULTRA:
                return "Preset Ultra: monitoring 1 detik • overlay 1 detik • boost Ultra. Performa maksimum dengan penjaga suhu dan baterai tetap aktif.";
            case PROFILE_ADAPTIVE:
                return "Preset Adaptif Cerdas: monitoring 2 detik • overlay 1,5 detik • boost Adaptif. Mesin menyesuaikan level dengan kondisi HP setiap kali boost berjalan.";
            default:
                return "Preset Seimbang: monitoring 2 detik • overlay 2 detik • boost Standar. Titik tengah antara performa, baterai, dan suhu.";
        }
    }

    /** Applying a global profile is a real preset now, not just a label:
     *  dashboard monitoring interval, overlay refresh and the default boost
     *  mode all move together. Manual changes afterwards stay respected
     *  until the profile is tapped again. */
    public static void applyGlobalProfile(Context ctx, int profile) {
        SharedPreferences sp = ctx.getSharedPreferences("gs", Context.MODE_PRIVATE);
        ensureMigrated(sp);
        int p = clampProfile(profile);
        int[] monitor = {5, 2, 1, 1, 2};
        int[] overlay = {3000, 2000, 1000, 1000, 1500};
        int[] boost = {MODE_LIGHT, MODE_STANDARD, MODE_GAMING, MODE_ULTRA, MODE_ADAPTIVE};
        sp.edit()
            .putInt("global_profile", p)
            .putInt("monitor_interval", monitor[p])
            .putInt("overlay_refresh_ms", overlay[p])
            .putInt("boost_level", boost[p])
            .apply();
    }

    public static Snapshot snapshot(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences("gs", Context.MODE_PRIVATE);
        ensureMigrated(sp);
        Snapshot s = new Snapshot();
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        s.totalMem = Math.max(1, mi.totalMem);
        s.availMem = Math.max(0, mi.availMem);
        s.availPct = (int) Math.round(s.availMem * 100.0 / s.totalMem);
        s.lowMemory = mi.lowMemory;
        s.batteryPct = -1; s.tempC = -1; s.charging = false;
        try {
            Intent bi = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (lvl >= 0 && scale > 0) s.batteryPct = Math.round(lvl * 100f / scale);
                int t = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (t > 0) s.tempC = t / 10f;
                int status = bi.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
                s.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            }
        } catch (Throwable ignored) {}
        s.pressureScore = pressureScore(s);
        int[] decision = decideAdaptive(sp, s);
        s.recommendedMode = decision[0];
        s.reason = decision[1];
        return s;
    }

    private static int pressureScore(Snapshot s) {
        int score;
        if (s.availPct < 10) score = 100;
        else if (s.availPct < 16) score = 86;
        else if (s.availPct < 25) score = 68;
        else if (s.availPct < 35) score = 46;
        else if (s.availPct < 45) score = 28;
        else score = 14;
        if (s.lowMemory) score = Math.min(100, score + 22);
        if (s.tempC >= 43) score = Math.min(100, score + 8);
        return score;
    }

    /** Returns {mode, reason}. Thermal and battery guards always win over
     *  profile floors; the Hemat profile caps adaptive boosts at Standard. */
    private static int[] decideAdaptive(SharedPreferences sp, Snapshot s) {
        int mode, reason;
        if (s.lowMemory) { mode = MODE_ULTRA; reason = REASON_LOW_MEMORY; }
        else if (s.availPct < 16) { mode = MODE_ULTRA; reason = REASON_PRESSURE; }
        else if (s.availPct < 25) { mode = MODE_GAMING; reason = REASON_PRESSURE; }
        else if (s.availPct < 35) { mode = MODE_STANDARD; reason = REASON_PRESSURE; }
        else { mode = MODE_LIGHT; reason = REASON_HEALTHY; }

        // Learn from the previous run: if a recent boost freed almost
        // nothing, escalating to Ultra again usually just causes restart
        // churn. Step down one level unless the system says low memory.
        long lastAt = safeLong(sp, "last_boost_at", 0);
        long lastFreedMb = safeLong(sp, "last_boost_freed_mb", Long.MAX_VALUE);
        if (mode == MODE_ULTRA && !s.lowMemory && lastAt > 0
                && System.currentTimeMillis() - lastAt < 10 * 60_000L && lastFreedMb < 30) {
            mode = MODE_GAMING; reason = REASON_HISTORY;
        }

        int profile = clampProfile(safeInt(sp, "global_profile", PROFILE_SEIMBANG));
        if (profile == PROFILE_HEMAT && mode > MODE_STANDARD) {
            mode = MODE_STANDARD; reason = REASON_PROFILE_CAP;
        } else if (profile == PROFILE_GAMING && mode < MODE_STANDARD) {
            mode = MODE_STANDARD; reason = REASON_PROFILE_FLOOR;
        } else if (profile == PROFILE_ULTRA && mode < MODE_GAMING) {
            mode = MODE_GAMING; reason = REASON_PROFILE_FLOOR;
        }

        int tempWarn = safeInt(sp, "temp_warn", 42);
        if (s.tempC >= tempWarn + 3 && mode > MODE_LIGHT) {
            mode = MODE_LIGHT; reason = REASON_THERMAL;
        } else if (s.tempC >= tempWarn && mode > MODE_STANDARD) {
            mode = MODE_STANDARD; reason = REASON_THERMAL;
        }
        if (!s.charging && s.batteryPct >= 0 && s.batteryPct <= 8 && mode > MODE_LIGHT) {
            mode = MODE_LIGHT; reason = REASON_BATTERY;
        } else if (!s.charging && s.batteryPct >= 0 && s.batteryPct <= 15 && mode > MODE_STANDARD) {
            mode = MODE_STANDARD; reason = REASON_BATTERY;
        }
        return new int[]{mode, reason};
    }

    private static int[] resolveEffective(SharedPreferences sp, Snapshot s, int requested, int trigger) {
        int req = clampMode(requested);
        if (req == MODE_ADAPTIVE) return new int[]{s.recommendedMode, s.reason};
        int mode = req, reason = REASON_MANUAL;
        int profile = clampProfile(safeInt(sp, "global_profile", PROFILE_SEIMBANG));
        // Automation respects the Hemat ceiling; a manual tap is respected.
        if (trigger == TRIGGER_AUTO && profile == PROFILE_HEMAT && mode > MODE_STANDARD) {
            mode = MODE_STANDARD; reason = REASON_PROFILE_CAP;
        }
        int tempWarn = safeInt(sp, "temp_warn", 42);
        if (mode == MODE_ULTRA && s.tempC >= tempWarn + 2) {
            mode = MODE_GAMING; reason = REASON_THERMAL;
        }
        if (mode >= MODE_GAMING && !s.charging && s.batteryPct >= 0 && s.batteryPct <= 8) {
            mode = MODE_STANDARD; reason = REASON_BATTERY;
        }
        return new int[]{mode, reason};
    }

    public static boolean isRunning() { return RUNNING.get(); }

    private static void postCallback(final Callback callback, final Result result) {
        if (callback == null) return;
        MAIN.post(() -> {
            // A crashing UI callback must never take the app down with it.
            try { callback.onResult(result); } catch (Throwable ignored) {}
        });
    }

    public static void boostAsync(final Context ctx, final int requestedMode, final int trigger,
                                  final String foregroundPkg, final Callback callback) {
        final Context app;
        try {
            app = ctx.getApplicationContext();
        } catch (Throwable t) {
            Result r = new Result();
            r.requestedMode = clampMode(requestedMode);
            r.effectiveMode = r.requestedMode;
            r.trigger = trigger;
            r.skipped = true;
            r.error = t.getClass().getSimpleName();
            postCallback(callback, r);
            return;
        }
        if (!RUNNING.compareAndSet(false, true)) {
            Result r = new Result();
            r.requestedMode = clampMode(requestedMode);
            r.effectiveMode = r.requestedMode;
            r.trigger = trigger;
            r.reason = REASON_BUSY;
            r.skipped = true;
            postCallback(callback, r);
            return;
        }
        try {
            EXEC.execute(() -> {
                Result r;
                try {
                    r = boostSync(app, requestedMode, trigger, foregroundPkg);
                } catch (Throwable t) {
                    r = new Result();
                    r.requestedMode = clampMode(requestedMode);
                    r.effectiveMode = MODE_LIGHT;
                    r.trigger = trigger;
                    r.reason = REASON_MANUAL;
                    r.skipped = true;
                    r.error = t.getClass().getSimpleName();
                } finally {
                    RUNNING.set(false);
                }
                postCallback(callback, r);
            });
        } catch (Throwable t) {
            RUNNING.set(false);
            Result r = new Result();
            r.requestedMode = clampMode(requestedMode);
            r.effectiveMode = r.requestedMode;
            r.trigger = trigger;
            r.skipped = true;
            r.error = t.getClass().getSimpleName();
            postCallback(callback, r);
        }
    }

    private static Result boostSync(Context ctx, int requestedMode, int trigger, String foregroundPkg) {
        long started = System.currentTimeMillis();
        SharedPreferences sp = ctx.getSharedPreferences("gs", Context.MODE_PRIVATE);
        ensureMigrated(sp);
        Snapshot before = snapshot(ctx);
        int[] resolved = resolveEffective(sp, before, requestedMode, trigger);
        Result r = new Result();
        r.requestedMode = clampMode(requestedMode);
        r.effectiveMode = resolved[0];
        r.reason = resolved[1];
        r.trigger = trigger;
        r.beforeAvail = before.availMem;
        r.afterAvail = before.availMem;
        r.totalMem = before.totalMem;

        long lastAt = safeLong(sp, "last_boost_at", 0);
        boolean automatic = trigger == TRIGGER_AUTO || trigger == TRIGGER_QUICK || trigger == TRIGGER_LAUNCH;
        if (automatic && lastAt > 0 && started - lastAt < 15_000L
                && before.availPct >= 18 && !before.lowMemory) {
            r.skipped = true;
            r.reason = REASON_COOLDOWN;
            r.durationMs = System.currentTimeMillis() - started;
            return r;
        }

        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (r.effectiveMode > MODE_LIGHT && am != null) {
            CandidateSet candidates = collectCandidates(ctx, sp, r, foregroundPkg);
            r.candidates = candidates.normal.size() + candidates.recent.size();
            int cap = r.effectiveMode == MODE_STANDARD ? 90
                : r.effectiveMode == MODE_GAMING ? 150 : 240;
            int firstCount = Math.min(cap, candidates.normal.size());
            r.requestedStops = killPass(am, candidates.normal, 0, firstCount);
            r.passes = r.requestedStops > 0 ? 1 : 0;
            sleepQuiet(450);
            ActivityManager.MemoryInfo mid = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mid);
            int midPct = (int) Math.round(mid.availMem * 100.0 / Math.max(1, mid.totalMem));
            if (r.effectiveMode >= MODE_GAMING && (mid.lowMemory || midPct < 18)) {
                int budget = Math.max(40, cap / 2);
                int more = killPass(am, candidates.normal, firstCount,
                    Math.min(budget, candidates.normal.size() - firstCount));
                if (r.effectiveMode == MODE_ULTRA && more < budget) {
                    more += killPass(am, candidates.recent, 0,
                        Math.min(budget - more, candidates.recent.size()));
                }
                if (more > 0) { r.requestedStops += more; r.passes = 2; }
                sleepQuiet(450);
            }
        }

        try { r.cacheFreed = deleteRecursive(ctx.getCacheDir()); } catch (Throwable ignored) {}
        sleepQuiet(250);
        if (am != null) {
            ActivityManager.MemoryInfo after = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(after);
            r.afterAvail = after.availMem;
            r.totalMem = Math.max(1, after.totalMem);
        }
        r.durationMs = System.currentTimeMillis() - started;
        sp.edit()
            .putLong("last_boost_at", System.currentTimeMillis())
            .putInt("last_boost_requested", r.requestedMode)
            .putInt("last_boost_effective", r.effectiveMode)
            .putLong("last_boost_before", r.beforeAvail)
            .putLong("last_boost_after", r.afterAvail)
            .putLong("last_boost_freed_mb", r.freedBytes() / (1024 * 1024))
            .putInt("last_boost_stops", r.requestedStops)
            .putInt("last_boost_protected", r.protectedCount)
            .apply();
        return r;
    }

    private static int killPass(ActivityManager am, List<Candidate> candidates,
                                int start, int maxCount) {
        int done = 0;
        int systemDone = 0;
        for (int i = Math.max(0, start); i < candidates.size() && done < maxCount; i++) {
            Candidate c = candidates.get(i);
            // Ultra may ask system processes to stop, but never en masse:
            // hammering ActivityManager with hundreds of system kills in a
            // tight loop can destabilise OEM system services (seen as FC /
            // UI restart). Cap system kills and pace the binder calls.
            if (c.system && systemDone >= 40) continue;
            try {
                am.killBackgroundProcesses(c.pkg);
                done++;
                if (c.system) systemDone++;
            } catch (Throwable ignored) {}
            if (done > 0 && done % 25 == 0) sleepQuiet(30);
        }
        return done;
    }

    private static CandidateSet collectCandidates(Context ctx, SharedPreferences sp,
                                                  Result r, String foregroundPkg) {
        PackageManager pm = ctx.getPackageManager();
        Set<String> critical = protectedPackages(ctx, sp, foregroundPkg);
        Map<String, Long> lastUsed = lastUsedMap(ctx);
        long now = System.currentTimeMillis();
        long recentWindow = r.effectiveMode == MODE_STANDARD ? 15 * 60_000L
            : r.effectiveMode == MODE_GAMING ? 5 * 60_000L : 2 * 60_000L;
        CandidateSet out = new CandidateSet();
        List<ApplicationInfo> apps;
        try { apps = pm.getInstalledApplications(0); }
        catch (Throwable t) { return out; }
        for (ApplicationInfo ai : apps) {
            String pkg = ai.packageName;
            if (pkg == null) continue;
            if (critical.contains(pkg)
                    || (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0
                    || !ai.enabled
                    || (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0) {
                r.protectedCount++;
                continue;
            }
            boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (system && r.effectiveMode < MODE_ULTRA) {
                r.systemSkipped++;
                continue;
            }
            long used = lastUsed.containsKey(pkg) ? lastUsed.get(pkg) : 0L;
            int tier = used > 0 && now - used < recentWindow ? 1 : 0;
            if (tier == 1 && r.effectiveMode < MODE_ULTRA) {
                r.protectedCount++;
                continue;
            }
            Candidate candidate = new Candidate(pkg, used, system, tier);
            if (tier == 0) out.normal.add(candidate); else out.recent.add(candidate);
        }
        Comparator<Candidate> order = new Comparator<Candidate>() {
            @Override public int compare(Candidate a, Candidate b) {
                if (a.tier != b.tier) return a.tier - b.tier;
                if (a.system != b.system) return a.system ? 1 : -1;
                if (a.lastUsed != b.lastUsed) return a.lastUsed < b.lastUsed ? -1 : 1;
                return a.pkg.compareTo(b.pkg);
            }
        };
        Collections.sort(out.normal, order);
        Collections.sort(out.recent, order);
        return out;
    }

    private static Set<String> protectedPackages(Context ctx, SharedPreferences sp, String foregroundPkg) {
        Set<String> keep = new HashSet<>();
        keep.add(ctx.getPackageName());
        // Core system packages Ultra must never ask to stop, even when they
        // are not flagged persistent on a given OEM build.
        Collections.addAll(keep,
            "android", "com.android.systemui", "com.android.settings",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.providers.media", "com.android.providers.media.module",
            "com.android.externalstorage", "com.android.bluetooth",
            "com.android.nfc", "com.android.phone", "com.android.server.telecom",
            "com.android.providers.telephony", "com.android.providers.contacts",
            "com.android.providers.calendar", "com.android.inputmethod.latin",
            "com.samsung.android.incallui", "com.samsung.android.app.telephonyui");
        if (foregroundPkg != null && !foregroundPkg.isEmpty()) keep.add(foregroundPkg);
        String sessionPkg = safeString(sp, "session_pkg", null);
        if (sessionPkg != null && !sessionPkg.isEmpty()) keep.add(sessionPkg);
        String fg = foregroundPackage(ctx);
        if (fg != null) keep.add(fg);
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            for (ResolveInfo ri : ctx.getPackageManager().queryIntentActivities(home, 0)) {
                if (ri.activityInfo != null) keep.add(ri.activityInfo.packageName);
            }
        } catch (Throwable ignored) {}
        try {
            String ime = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            ComponentName cn = ime == null ? null : ComponentName.unflattenFromString(ime);
            if (cn != null) keep.add(cn.getPackageName());
        } catch (Throwable ignored) {}
        try {
            String acc = Settings.Secure.getString(ctx.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (acc != null) {
                for (String part : acc.split(":")) {
                    ComponentName cn = ComponentName.unflattenFromString(part);
                    if (cn != null) keep.add(cn.getPackageName());
                }
            }
        } catch (Throwable ignored) {}
        try {
            Intent view = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"));
            ResolveInfo browser = ctx.getPackageManager().resolveActivity(view, 0);
            if (browser != null && browser.activityInfo != null) keep.add(browser.activityInfo.packageName);
        } catch (Throwable ignored) {}
        try {
            String listeners = Settings.Secure.getString(ctx.getContentResolver(),
                "enabled_notification_listeners");
            if (listeners != null) {
                for (String part : listeners.split(":")) {
                    ComponentName cn = ComponentName.unflattenFromString(part);
                    if (cn != null) keep.add(cn.getPackageName());
                }
            }
        } catch (Throwable ignored) {}
        try {
            String autofill = Settings.Secure.getString(ctx.getContentResolver(), "autofill_service");
            ComponentName cn = autofill == null ? null : ComponentName.unflattenFromString(autofill);
            if (cn != null) keep.add(cn.getPackageName());
        } catch (Throwable ignored) {}
        try {
            String sms = Telephony.Sms.getDefaultSmsPackage(ctx);
            if (sms != null) keep.add(sms);
        } catch (Throwable ignored) {}
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                TelecomManager tm = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null && tm.getDefaultDialerPackage() != null) keep.add(tm.getDefaultDialerPackage());
            }
        } catch (Throwable ignored) {}
        return keep;
    }

    private static Map<String, Long> lastUsedMap(Context ctx) {
        Map<String, Long> map = new HashMap<>();
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return map;
            long now = System.currentTimeMillis();
            List<UsageStats> stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, now - 2 * 60 * 60_000L, now);
            if (stats != null) {
                for (UsageStats u : stats) {
                    if (u.getPackageName() != null && u.getLastTimeUsed() > 0) {
                        Long old = map.get(u.getPackageName());
                        if (old == null || u.getLastTimeUsed() > old) {
                            map.put(u.getPackageName(), u.getLastTimeUsed());
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return map;
    }

    public static String foregroundPackage(Context ctx) {
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return null;
            long now = System.currentTimeMillis();
            UsageEvents events = usm.queryEvents(now - 30_000L, now);
            UsageEvents.Event e = new UsageEvents.Event();
            String last = null;
            while (events.hasNextEvent()) {
                events.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) last = e.getPackageName();
            }
            return last;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Deletes cache contents (not the cache dir itself) and counts only
     *  bytes that were actually deleted. */
    private static long deleteRecursive(File f) {
        if (f == null || !f.exists()) return 0;
        long total = 0;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) total += deleteRecursive(k);
            return total;
        }
        long len = f.length();
        try { if (f.delete()) total = len; } catch (Throwable ignored) {}
        return total;
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

package id.gamespacem32.app;
// FEATURE_DASHBOARD FEATURE_GAME_LIBRARY FEATURE_SYSTEM_BOOST FEATURE_GAME_PROFILE
// FEATURE_SETTINGS FEATURE_PING_TEST FEATURE_FPS_METER FEATURE_DEAD_PIXEL FEATURE_SENSORS FEATURE_PLAYTIME
// FEATURE_LIVE_SEARCH FEATURE_GAME_SELECT FEATURE_CHIP_SELECTOR FEATURE_PREMIUM_UI
// FEATURE_SPLASH_BRAIN FEATURE_GAME_ASSIST FEATURE_CROSSHAIR FEATURE_UNIVERSAL_SUPPORT
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.FileReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private SharedPreferences sp;
    private LinearLayout content; private LinearLayout root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int tab = 0; private boolean alive = true;
    private final Button[] navBtns = new Button[5];
    private RingView ring; private TextView dashDetail; private ChartView chart;
    private TextView statBatt, statTemp, statStorage, statNet;
    // FEATURE_TREND_CHART + FEATURE_CHARGE_SPEED dashboard state
    private TrendView trendCpu, trendGpu; private TextView cpuBig, gpuBig, chargeText;
    private long prevCpuTotal = -1, prevCpuIdle = -1;
    private String gpuPathCache;
    private TextView fpsText; private int frames = 0; private long fpsStart = 0;
    private final List<ApplicationInfo> games = new ArrayList<>();
    private String gameQuery = "";
    private String selectedPkg = null; private String selectedLabel = null;
    private LinearLayout gameListBox; private LinearLayout gameActionPanel;
    private int boostSel = 1; private LinearLayout boostChipRow; private TextView boostLog;
    // dead pixel test state
    private View deadView; private int deadIdx = 0;
    private final int[] deadColors = { Color.WHITE, Color.BLACK, Color.rgb(255,0,0), Color.rgb(0,200,0), Color.rgb(0,80,255), Color.rgb(0,200,255) };

    /** Well-known game packages: many popular games do not set CATEGORY_GAME,
     *  so category-only scanning missed them (bug fix v1.1.0). Only installed ones are used. */
    private static final String[] KNOWN_GAMES = {
        "com.mobile.legends", "com.dts.freefireth", "com.dts.freefiremax",
        "com.tencent.ig", "com.pubg.imobile", "com.pubg.krmobile",
        "com.miHoYo.GenshinImpact", "com.roblox.client",
        "com.activision.callofduty.shooter", "com.konami.pesam", "com.ea.gp.fifamobile",
        "com.mojang.minecraftpe", "com.scopely.stumbleguys",
        "com.levelinfinite.sgameGlobal", "com.HoYoverse.hkrpgoversea", "com.HoYoverse.Nap",
        "com.miHoYo.hkrpg", "com.rtsoft.growtopia", "com.garena.game.kgvn", "com.ngames.aovmobile"
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("gs", MODE_PRIVATE);
        // Android 13+: notification permission is runtime — request it so the
        // foreground-service overlay notification is not silently suppressed.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            try { requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7); } catch (Exception ignored) {}
        }
        Ui.applyAccent(sp.getString("accent", "cyan"));
        boostSel = sp.getInt("boost_level", 1);
        // FEATURE_SPLASH_BRAIN: splash only on cold start (not rotation / re-entry).
        if (!splashShown && b == null) showSplash(); else initMain();
    }
    private void initMain() {
        buildShell();
        int wantTab = getIntent() != null ? getIntent().getIntExtra("tab", -1) : -1;
        showTab(wantTab >= 0 && wantTab <= 4 ? wantTab : 0);
        startMonitor(); startFps();
        if (sp.getBoolean("overlay_on", false) && Settings.canDrawOverlays(this)) OverlayService.start(this);
    }
    // FEATURE_ANIMATED_SPLASH: animated splash — the 3D neural-brain image slowly
    // breathes (zoom + glow pulse), a SparkView draws the moving neural network
    // (travelling light pulses + flickering lightning arcs) over it, and the
    // bottom loading bar runs a ⚡ percentage count all the way to 100%.
    private static boolean splashShown = false;
    private boolean splashDone = false;
    private SparkView sparkView;
    private android.animation.ObjectAnimator splashGlowAnim, splashZoomAnim, splashTiltA, splashTiltB;
    private void showSplash() {
        FrameLayout fl = new FrameLayout(this);
        fl.setBackgroundColor(Ui.BG);
        android.graphics.Bitmap brainBmp = null;
        try { java.io.InputStream in = getAssets().open("splash_brain.jpg");
            brainBmp = android.graphics.BitmapFactory.decodeStream(in); in.close();
        } catch (Throwable ignored) {}
        // FEATURE_PREMIUM_SPLASH_3D: brain layers sit in one box that slowly tilts
        // in 3D perspective (rotationX/Y with camera distance) like a ROG boot screen.
        FrameLayout brainBox = new FrameLayout(this);
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (brainBmp != null) img.setImageBitmap(brainBmp);
        brainBox.addView(img, new FrameLayout.LayoutParams(-1, -1));
        // breathing glow copy of the same image, pulsing above the base image
        ImageView glow = new ImageView(this);
        glow.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (brainBmp != null) glow.setImageBitmap(brainBmp);
        glow.setAlpha(0.15f);
        brainBox.addView(glow, new FrameLayout.LayoutParams(-1, -1));
        fl.addView(brainBox, new FrameLayout.LayoutParams(-1, -1));
        brainBox.setCameraDistance(9000 * getResources().getDisplayMetrics().density);
        splashTiltA = android.animation.ObjectAnimator.ofFloat(brainBox, "rotationY", -7f, 7f);
        splashTiltA.setDuration(2600);
        splashTiltA.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        splashTiltA.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        splashTiltA.start();
        splashTiltB = android.animation.ObjectAnimator.ofFloat(brainBox, "rotationX", 5f, -5f);
        splashTiltB.setDuration(3300);
        splashTiltB.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        splashTiltB.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        splashTiltB.start();
        sparkView = new SparkView(this);
        fl.addView(sparkView, new FrameLayout.LayoutParams(-1, -1));
        splashZoomAnim = android.animation.ObjectAnimator.ofFloat(img, "scaleX", 1.0f, 1.13f);
        splashZoomAnim.setDuration(3400); splashZoomAnim.start();
        android.animation.ObjectAnimator zoomY = android.animation.ObjectAnimator.ofFloat(img, "scaleY", 1.0f, 1.13f);
        zoomY.setDuration(3400); zoomY.start();
        splashGlowAnim = android.animation.ObjectAnimator.ofFloat(glow, "alpha", 0.12f, 0.5f);
        splashGlowAnim.setDuration(850);
        splashGlowAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        splashGlowAnim.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        splashGlowAnim.start();
        // FEATURE_SPLASH_CLEAN: NO dark panel over the brain — the bottom block is
        // fully transparent so the 3D neural animation stays visible end to end;
        // text gets a soft shadow instead of a black backdrop. No % number either.
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.TRANSPARENT);
        panel.setPadding(Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 40));
        TextView ttl = Ui.tv(this, "◢ GAMESPACEX", 32, Ui.ACCENT, true);
        if (Build.VERSION.SDK_INT >= 21) ttl.setLetterSpacing(0.06f);
        panel.addView(ttl);
        panel.addView(Ui.tv(this, "P R E M I U M   G A M E   S P A C E", 10, Ui.MUTED, true));
        panel.addView(Ui.tv(this, "Game Space untuk semua HP Android  •  by Jawaadalah  •  v1.18.0", 11, Ui.MUTED, false));
        Ui.gap(panel, this, 12);
        // stage checklist: each stage lights up with a check as loading passes it
        final String[] stageNames = {Lang.tr(MainActivity.this, "Memuat mesin game"), Lang.tr(MainActivity.this, "Menyiapkan sistem boost"), Lang.tr(MainActivity.this, "Mengoptimalkan jaringan saraf"), Lang.tr(MainActivity.this, "Kalibrasi Game Assist")};
        final int[] stageAt = {8, 38, 68, 92};
        final TextView[] stageViews = new TextView[stageNames.length];
        for (int i = 0; i < stageNames.length; i++) {
            stageViews[i] = Ui.tv(this, "▸  " + stageNames[i], 12, Ui.MUTED, false);
            panel.addView(stageViews[i]);
        }
        Ui.gap(panel, this, 12);
        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100); bar.setProgress(0);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        panel.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 8)));
        Ui.gap(panel, this, 8);
        final TextView status = Ui.tv(this, "Memuat mesin…", 12, Ui.MUTED, false); panel.addView(status);
        applyTextShadow(panel);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(-1, -2); pp.gravity = Gravity.BOTTOM;
        fl.addView(panel, pp);
        fl.setOnClickListener(v -> finishSplash());
        setContentView(fl);
        final java.util.Random srnd = new java.util.Random();
        final int[] prog = {0};
        // longer, premium pacing (~5.5s): mostly +1 per 55ms tick, small bursts,
        // a deliberate slow tail after 85%, then a short hold on 100%.
        handler.postDelayed(new Runnable() { @Override public void run() {
            if (splashDone || !alive) return;
            int inc = prog[0] > 85 ? 1 : (srnd.nextInt(10) < 7 ? 1 : 2);
            prog[0] = Math.min(100, prog[0] + inc);
            bar.setProgress(prog[0]);
            for (int i = 0; i < stageNames.length; i++) {
                if (prog[0] >= stageAt[i]) { stageViews[i].setText("✓  " + stageNames[i]); stageViews[i].setTextColor(Ui.INK); }
            }
            status.setText(prog[0] < 38 ? "Memuat mesin…" : prog[0] < 68 ? "Menyiapkan boost…" : prog[0] < 100 ? "Mengoptimalkan…" : "Siap! ⚡");
            if (prog[0] >= 100) handler.postDelayed(() -> finishSplash(), 600);
            else handler.postDelayed(this, 55);
        }}, 55);
    }
    /** Soft shadow on every TextView inside a container — keeps splash text
     *  readable over the bright brain image without any dark backdrop panel. */
    private void applyTextShadow(android.view.ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            android.view.View ch = g.getChildAt(i);
            if (ch instanceof TextView) ((TextView) ch).setShadowLayer(7f, 0f, 2f, Color.argb(215, 0, 0, 0));
            else if (ch instanceof android.view.ViewGroup) applyTextShadow((android.view.ViewGroup) ch);
        }
    }
    private void finishSplash() {
        if (splashDone) return;
        splashDone = true; splashShown = true;
        if (sparkView != null) sparkView.stop();
        if (splashGlowAnim != null) splashGlowAnim.cancel();
        if (splashZoomAnim != null) splashZoomAnim.cancel();
        if (splashTiltA != null) splashTiltA.cancel();
        if (splashTiltB != null) splashTiltB.cancel();
        initMain();
    }
    @Override protected void onDestroy() { alive = false; handler.removeCallbacksAndMessages(null);
        if (gyroListener != null) { try { ((SensorManager) getSystemService(SENSOR_SERVICE)).unregisterListener(gyroListener); } catch (Exception ignored) {} gyroListener = null; }
        super.onDestroy(); }

    private void buildShell() {
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Ui.BG);
        LinearLayout head = new LinearLayout(this); head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(Ui.headerBg(this));
        head.setPadding(Ui.dp(this,18), Ui.dp(this,16), Ui.dp(this,18), Ui.dp(this,14));
        head.addView(Ui.tv(this, "◢ GAMESPACEX", 22, Ui.ACCENT, true));
        head.addView(Ui.tv(this, "Game Space untuk semua HP Android  •  by Jawaadalah", 11, Ui.MUTED, false));
        // FEATURE_UNIVERSAL_SUPPORT: pill shows the REAL device, not hard-coded specs.
        head.addView(Ui.pill(this, Build.MANUFACTURER + " " + Build.MODEL + "  •  Android " + Build.VERSION.RELEASE));
        root.addView(head);
        ScrollView sv = new ScrollView(this); content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this,14), Ui.dp(this,10), Ui.dp(this,14), Ui.dp(this,14)); sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout nav = new LinearLayout(this); nav.setBackgroundColor(Ui.CARD); nav.setPadding(4,4,4,4);
        String[] labels = {"Dash", Lang.t(this, "nav_game"), Lang.t(this, "nav_tools"), Lang.t(this, "nav_mode"), Lang.t(this, "nav_settings")};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i; Button nb = new Button(this); nb.setText(labels[i]); nb.setTextSize(12); nb.setAllCaps(false);
            nb.setOnClickListener(v -> showTab(idx));
            navBtns[i] = nb;
            nav.addView(nb, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        root.addView(nav); setContentView(root);
        refreshNav();
    }
    private void refreshNav() {
        for (int i = 0; i < navBtns.length; i++) {
            if (navBtns[i] == null) continue;
            if (i == tab) { navBtns[i].setBackground(Ui.bg(Ui.ACCENT, Ui.dp(this,10), 0)); navBtns[i].setTextColor(Ui.DARKTXT); navBtns[i].setTypeface(android.graphics.Typeface.DEFAULT_BOLD); }
            else { navBtns[i].setBackground(Ui.bg(Ui.CARD2, Ui.dp(this,10), 0)); navBtns[i].setTextColor(Ui.INK); navBtns[i].setTypeface(android.graphics.Typeface.DEFAULT); }
        }
    }
    private void showTab(int i) { tab = i; refreshNav(); content.removeAllViews();
        if (i == 0) tabDashboard(); else if (i == 1) tabGames(); else if (i == 2) tabTools(); else if (i == 3) tabMode(); else tabSettings();
    }
    private void title(String s) { content.addView(Ui.sectionTitle(this, s)); }
    private void line(LinearLayout card, String k, String v) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
        TextView a = Ui.tv(this, k, 13, Ui.MUTED, false); a.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1f)); r.addView(a);
        r.addView(Ui.tv(this, v, 13, Ui.INK, true)); card.addView(r);
    }
    private String fmtMB(long bytes) { return String.format(Locale.US, "%.1f GB", bytes / 1073741824f); }

    // ---------- DASHBOARD ----------
    private void tabDashboard() {
        title(Lang.t(this, "dashboard"));
        // Premium hero: gradient panel with the RAM ring + live detail
        LinearLayout hero = new LinearLayout(this); hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(Ui.headerBg(this));
        hero.setPadding(Ui.dp(this,14), Ui.dp(this,12), Ui.dp(this,14), Ui.dp(this,12));
        LinearLayout.LayoutParams herp = new LinearLayout.LayoutParams(-1, -2); herp.setMargins(0, 0, 0, Ui.dp(this,12)); hero.setLayoutParams(herp);
        LinearLayout top = new LinearLayout(this); top.setOrientation(LinearLayout.HORIZONTAL);
        ring = new RingView(this); ring.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this,150), Ui.dp(this,150))); top.addView(ring);
        dashDetail = Ui.tv(this, "...", 13, Ui.INK, false); dashDetail.setPadding(Ui.dp(this,12), Ui.dp(this,10), 0, 0);
        dashDetail.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(dashDetail); hero.addView(top);
        content.addView(hero);
        // FEATURE_TREND_CHART cards: CPU and GPU in SEPARATE live charts
        LinearLayout cpuCard = Ui.card(this); cpuCard.addView(Ui.cardHeader(this, "📈 CPU — Live"));
        cpuBig = Ui.tv(this, "…", 20, Ui.ACCENT, true); cpuCard.addView(cpuBig);
        trendCpu = new TrendView(this); trendCpu.setup(Ui.ACCENT, "CPU");
        trendCpu.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(this, 84)));
        cpuCard.addView(trendCpu);
        content.addView(cpuCard);
        LinearLayout gpuCard = Ui.card(this); gpuCard.addView(Ui.cardHeader(this, "📈 GPU — Live"));
        gpuBig = Ui.tv(this, "…", 20, Ui.GREEN, true); gpuCard.addView(gpuBig);
        trendGpu = new TrendView(this); trendGpu.setup(Ui.GREEN, "GPU");
        trendGpu.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(this, 84)));
        gpuCard.addView(trendGpu);
        content.addView(gpuCard);
        // FEATURE_CHARGE_SPEED card
        LinearLayout chargeCard = Ui.card(this); chargeCard.addView(Ui.cardHeader(this, "🔌 Kecepatan Cas Baterai"));
        chargeText = Ui.tv(this, "…", 13, Ui.INK, false); chargeCard.addView(chargeText);
        chargeCard.addView(Ui.tv(this, "Arus & watt dibaca live dari BatteryManager saat charger tercolok — tanda ± karena arah arus berbeda antar perangkat.", 11, Ui.MUTED, false));
        content.addView(chargeCard);
        Ui.gap(content, this, 4);
        // 2-column mini stat grid (premium UI)
        LinearLayout row1 = new LinearLayout(this); row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout cBatt = Ui.statCard(this, "BATERAI"); statBatt = (TextView) cBatt.getChildAt(1); row1.addView(cBatt);
        LinearLayout cTemp = Ui.statCard(this, "SUHU"); statTemp = (TextView) cTemp.getChildAt(1);
        LinearLayout.LayoutParams tp = (LinearLayout.LayoutParams) cTemp.getLayoutParams(); tp.setMargins(Ui.dp(this,6), 0, 0, Ui.dp(this,10)); row1.addView(cTemp);
        content.addView(row1);
        LinearLayout row2 = new LinearLayout(this); row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout cSto = Ui.statCard(this, "STORAGE BEBAS"); statStorage = (TextView) cSto.getChildAt(1); row2.addView(cSto);
        LinearLayout cNet = Ui.statCard(this, "JARINGAN"); statNet = (TextView) cNet.getChildAt(1);
        LinearLayout.LayoutParams np = (LinearLayout.LayoutParams) cNet.getLayoutParams(); np.setMargins(Ui.dp(this,6), 0, 0, Ui.dp(this,10)); row2.addView(cNet);
        content.addView(row2);
        LinearLayout info = Ui.card(this); info.addView(Ui.cardHeader(this, "Perangkat"));
        content.addView(info);
        line(info, "Perangkat", Build.MANUFACTURER + " " + Build.MODEL);
        line(info, "Chipset", chipsetName());
        line(info, "Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        line(info, "Inti CPU", String.valueOf(Runtime.getRuntime().availableProcessors()));
        line(info, "Freq CPU maks", readCpuFreq());
        line(info, "Refresh rate layar", displayRefreshRate());
        line(info, "Optimasi", "Dioptimalkan otomatis untuk perangkat ini");
        updateDashboard();
    }
    // FEATURE_UNIVERSAL_SUPPORT: real chipset / display values from the actual device.
    private String chipsetName() {
        if (Build.VERSION.SDK_INT >= 31) {
            try { String soc = Build.SOC_MODEL; if (soc != null && !soc.isEmpty() && !"unknown".equalsIgnoreCase(soc)) return soc + " (" + Build.HARDWARE + ")"; } catch (Throwable ignored) {}
        }
        return Build.HARDWARE;
    }
    private String displayRefreshRate() {
        try { float rr = getWindowManager().getDefaultDisplay().getRefreshRate();
            return String.format(Locale.US, "%.0f Hz (layar perangkat ini)", rr);
        } catch (Throwable t) { return "tidak terbaca"; }
    }
    private String readCpuFreq() {
        try { BufferedReader r = new BufferedReader(new FileReader("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq"));
            String s = r.readLine(); r.close(); if (s != null) return String.format(Locale.US, "%.2f GHz", Long.parseLong(s.trim()) / 1e6); } catch (Exception ignored) {}
        return "tidak terbaca (izin sistem)";
    }
    private float[] batteryInfo() {
        Intent bi = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bi == null) return new float[]{-1, 0, 0, 0};
        int lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); int scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        float pct = scale > 0 ? lvl * 100f / scale : -1;
        float temp = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
        float volt = bi.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f;
        int status = bi.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        return new float[]{pct, temp, volt, status};
    }
    private void updateDashboard() {
        if (tab != 0 || ring == null) return;
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo(); am.getMemoryInfo(mi);
        float ramPct = (mi.totalMem - mi.availMem) * 100f / Math.max(1, mi.totalMem);
        ring.setData(ramPct, String.format(Locale.US, "%.0f%%", ramPct), "RAM terpakai");
        StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
        long totalS = sf.getTotalBytes(), freeS = sf.getAvailableBytes();
        float[] bat = batteryInfo();
        String charge = bat[3] == BatteryManager.BATTERY_STATUS_CHARGING ? "mengisi" : bat[3] == BatteryManager.BATTERY_STATUS_FULL ? "penuh" : "tidak mengisi";
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm.getActiveNetworkInfo();
        String net = ni == null ? "offline" : ni.getTypeName();
        long up = SystemClock.elapsedRealtime(); String uptime = String.format(Locale.US, "%d jam %d mnt", TimeUnit.MILLISECONDS.toHours(up), TimeUnit.MILLISECONDS.toMinutes(up) % 60);
        int threshold = sp.getInt("temp_warn", 42);
        String warn = bat[1] >= threshold ? "\n⚠ " + Lang.tr(MainActivity.this, "Suhu melewati ambang") + " " + threshold + "°C!" : "";
        dashDetail.setText("RAM: " + fmtMB(mi.totalMem - mi.availMem) + " / " + fmtMB(mi.totalMem)
            + "\n" + Lang.tr(MainActivity.this, "Bebas") + ": " + fmtMB(mi.availMem)
            + "\n" + Lang.tr(MainActivity.this, "Voltase") + ": " + String.format(Locale.US, "%.2f", bat[2]) + " V (" + Lang.tr(MainActivity.this, charge) + ")"
            + "\nUptime: " + uptime + warn);
        if (statBatt != null) statBatt.setText(String.format(Locale.US, "%.0f%%", bat[0]));
        if (statTemp != null) statTemp.setText(String.format(Locale.US, "%.1f°C", bat[1]));
        if (statStorage != null) statStorage.setText(fmtMB(freeS));
        if (statNet != null) statNet.setText(net);
        if (chart != null) chart.addSample(ramPct, bat[1]);
        // FEATURE_TREND_CHART sampling (separate charts) + FEATURE_CHARGE_SPEED
        float cpuU = cpuUsage();
        float gpuU = gpuUsage();
        if (trendCpu != null && cpuU >= 0) trendCpu.addSample(cpuU);
        if (trendGpu != null && gpuU >= 0) trendGpu.addSample(gpuU);
        if (cpuBig != null) cpuBig.setText(cpuU >= 0 ? Math.round(cpuU) + "%" : "tidak terbaca di HP ini");
        if (gpuBig != null) gpuBig.setText(gpuU >= 0 ? Math.round(gpuU) + "%" : "tidak terbaca (sysfs GPU dikunci pabrikan)");
        if (chargeText != null) {
            try {
                BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
                long curUa = bm != null ? bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) : Long.MIN_VALUE;
                boolean charging = bat[3] == BatteryManager.BATTERY_STATUS_CHARGING;
                boolean full = bat[3] == BatteryManager.BATTERY_STATUS_FULL;
                if (full) chargeText.setText(Lang.tr(MainActivity.this, "🔋 Baterai penuh — charger tercolok, arus berhenti."));
                else if (charging && curUa != Long.MIN_VALUE && curUa != 0) {
                    double amps = Math.abs(curUa) / 1_000_000.0;
                    double watts = amps * bat[2];
                    chargeText.setText(String.format(Locale.US, Lang.tr(MainActivity.this, "⚡ Mengecas: ±%.1f W  •  %.0f mA  •  %.2f V"), watts, amps * 1000, bat[2]));
                } else if (charging) chargeText.setText(Lang.tr(MainActivity.this, "⚡ Mengecas… (arus belum terbaca)"));
                else chargeText.setText(Lang.tr(MainActivity.this, "Tidak mengecas — colok charger untuk melihat kecepatan cas live di sini."));
            } catch (Throwable t) { chargeText.setText(Lang.tr(MainActivity.this, "Kecepatan cas tidak terbaca di HP ini.")); }
        }
    }
    /** FEATURE_CPU_GPU_FALLBACK: CPU usage with layered sources. Primary:
     *  /proc/stat deltas (true usage) — but Android 13 on the user M32 blocks
     *  it for apps (proven by the empty v1.10.0 trend chart), so the fallback
     *  is the mean per-core frequency ratio (scaling_cur_freq / max), an
     *  honest load estimate that sysfs does expose. */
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
        return cpuFreqUsage();
    }
    private float cpuFreqUsage() {
        int cores = Runtime.getRuntime().availableProcessors();
        float sum = 0; int n = 0;
        for (int i = 0; i < cores; i++) {
            try {
                long cur = readLongFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq");
                long max = readLongFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
                if (cur > 0 && max > 0) { sum += Math.min(100f, cur * 100f / max); n++; }
            } catch (Throwable ignored) {}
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
    /** GPU usage %: best effort across an expanded sysfs list (Adreno kgsl,
     *  ARM Mali both spellings, MediaTek GED/devfreq/platform nodes). Values
     *  in "busy total" two-number form are converted to a percentage. If no
     *  node is readable the dashboard says so — never an invented number. */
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
    private void startMonitor() {
        handler.postDelayed(new Runnable() { @Override public void run() {
            if (!alive) return; updateDashboard();
            handler.postDelayed(this, Math.max(1, sp.getInt("monitor_interval", 2)) * 1000L);
        }}, 2000);
    }
    private void startFps() {
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long t) {
                if (!alive) return; frames++;
                if (fpsStart == 0) fpsStart = t;
                if (t - fpsStart >= 1_000_000_000L) {
                    if (fpsText != null) fpsText.setText(Lang.tr(MainActivity.this, "FPS render aplikasi ini: ") + frames + " fps");
                    frames = 0; fpsStart = t;
                }
                Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }

    // ---------- GAME LIBRARY ----------
    private void scanGames() {
        PackageManager pm = getPackageManager();
        LinkedHashMap<String, ApplicationInfo> byPkg = new LinkedHashMap<>();
        Set<String> manual = sp.getStringSet("manual_games", new HashSet<>());
        // FEATURE_PROFILE_DIALOG_FIX: Samsung game tools (Perf Z, Game Tools, Game Home)
        // are NOT games — never list them, even if they declare the GAME category.
        java.util.Set<String> excluded = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.samsung.android.perf_z", "com.samsung.android.game.gametools",
            "com.samsung.android.game.gamehome", getPackageName()));
        // (a) category GAME — only apps that can actually be launched count as games
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (excluded.contains(ai.packageName)) continue;
            if (ai.category == ApplicationInfo.CATEGORY_GAME && pm.getLaunchIntentForPackage(ai.packageName) != null) byPkg.put(ai.packageName, ai);
        }
        // (b) known popular game packages, only if actually installed
        for (String pkg : KNOWN_GAMES) {
            if (byPkg.containsKey(pkg) || excluded.contains(pkg)) continue;
            try { byPkg.put(pkg, pm.getApplicationInfo(pkg, 0)); } catch (Exception ignored) {}
        }
        // (c) user manual list
        for (String pkg : manual) {
            if (byPkg.containsKey(pkg)) continue;
            try { byPkg.put(pkg, pm.getApplicationInfo(pkg, 0)); } catch (Exception ignored) {}
        }
        games.clear(); games.addAll(byPkg.values());
        // FEATURE_AUTO_BOOST_FG: persist the known-game package set so the
        // overlay can recognise a game in the foreground on its own.
        Set<String> kg = new HashSet<>(); for (ApplicationInfo ai : games) kg.add(ai.packageName);
        sp.edit().putStringSet("known_games", kg).apply();
        Collections.sort(games, (a, b2) -> String.valueOf(pm.getApplicationLabel(a)).compareToIgnoreCase(String.valueOf(pm.getApplicationLabel(b2))));
    }
    private void tabGames() {
        title(Lang.t(this, "library"));
        EditText search = new EditText(this); search.setHint("Cari game... (langsung tersaring saat mengetik)"); search.setTextColor(Ui.INK); search.setHintTextColor(Ui.MUTED);
        search.setText(gameQuery);
        content.addView(search);
        gameListBox = new LinearLayout(this); gameListBox.setOrientation(LinearLayout.VERTICAL); content.addView(gameListBox);
        gameActionPanel = new LinearLayout(this); gameActionPanel.setOrientation(LinearLayout.VERTICAL); content.addView(gameActionPanel);
        // FEATURE_LIVE_SEARCH: live filter via TextWatcher, no "Cari" button anymore
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { gameQuery = s.toString().toLowerCase(Locale.US).trim(); renderGames(); }
            public void afterTextChanged(Editable s) {}
        });
        LinearLayout addCard = Ui.card(this); addCard.addView(Ui.cardHeader(this, "Tambah Manual"));
        EditText addBox = new EditText(this); addBox.setHint("Package name (cth com.contoh.game)"); addBox.setTextColor(Ui.INK); addBox.setHintTextColor(Ui.MUTED);
        addCard.addView(addBox);
        Button add = Ui.btnSmall(this, "Tambah Game Manual");
        add.setOnClickListener(v -> {
            String pkg = addBox.getText().toString().trim(); if (pkg.isEmpty()) return;
            try { getPackageManager().getApplicationInfo(pkg, 0);
                Set<String> m = new HashSet<>(sp.getStringSet("manual_games", new HashSet<>())); m.add(pkg);
                sp.edit().putStringSet("manual_games", m).apply(); scanGames(); renderGames(); toast("Ditambahkan: " + pkg);
            } catch (Exception e) { toast("Paket tidak ditemukan: " + pkg); }
        });
        addCard.addView(add); content.addView(addCard);
        scanGames(); renderGames(); renderActionPanel();
    }
    private void renderGames() {
        if (gameListBox == null) return;
        gameListBox.removeAllViews(); PackageManager pm = getPackageManager(); int shown = 0;
        for (ApplicationInfo ai : games) {
            String label = String.valueOf(pm.getApplicationLabel(ai));
            if (!gameQuery.isEmpty() && !label.toLowerCase(Locale.US).contains(gameQuery) && !ai.packageName.toLowerCase(Locale.US).contains(gameQuery)) continue;
            shown++;
            final String pkg = ai.packageName; final String lbl = label;
            boolean sel = pkg.equals(selectedPkg);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackground(sel ? Ui.bgStroke(Ui.CARD2, 16, Ui.ACCENT, 2, this) : Ui.bg(Ui.CARD, Ui.dp(this,16), 1));
            row.setPadding(Ui.dp(this,12), Ui.dp(this,10), Ui.dp(this,12), Ui.dp(this,10));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2); rp.setMargins(0, 0, 0, Ui.dp(this, 8)); row.setLayoutParams(rp);
            ImageView iv = new ImageView(this); try { iv.setImageDrawable(pm.getApplicationIcon(ai)); } catch (Exception ignored) {}
            iv.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this,44), Ui.dp(this,44))); row.addView(iv);
            TextView tv = Ui.tv(this, "  " + label + (sel ? "  ✓ terpilih" : "") + "\n  " + ai.packageName, 13, sel ? Ui.ACCENT : Ui.INK, sel); row.addView(tv);
            // FEATURE_GAME_SELECT: tap = select only (highlight + action panel), explicit MAIN button launches
            row.setOnClickListener(v -> { selectedPkg = pkg; selectedLabel = lbl; renderGames(); renderActionPanel(); });
            row.setOnLongClickListener(v -> { selectedPkg = pkg; selectedLabel = lbl; renderGames(); renderActionPanel(); showGameProfile(pkg, lbl); return true; });
            gameListBox.addView(row);
        }
        if (shown == 0) gameListBox.addView(Ui.tv(this, "Tidak ada game ditemukan. Tambahkan manual di bawah.", 13, Ui.MUTED, false));
        else gameListBox.addView(Ui.tv(this, shown + " game • ketuk = pilih • tekan lama = profil", 11, Ui.MUTED, false));
    }
    private void renderActionPanel() {
        if (gameActionPanel == null) return;
        gameActionPanel.removeAllViews();
        LinearLayout card = Ui.card(this);
        if (selectedPkg == null) {
            card.addView(Ui.tv(this, "Belum ada game dipilih. Ketuk satu game di daftar untuk memilihnya.", 13, Ui.MUTED, false));
        } else {
            card.addView(Ui.cardHeader(this, selectedLabel != null ? selectedLabel : selectedPkg));
            Button main = Ui.btn(this, "▶  MAIN", true);
            final String pkg = selectedPkg;
            main.setOnClickListener(v -> launchGame(pkg));
            card.addView(main);
            Button prof = Ui.btnSmall(this, "Profil Game Ini");
            final String lbl = selectedLabel;
            prof.setOnClickListener(v -> showGameProfile(pkg, lbl != null ? lbl : pkg));
            card.addView(prof);
        }
        gameActionPanel.addView(card);
    }
    private void launchGame(String pkg) {
        // FEATURE_SESSION_HISTORY: remember which game this overlay session is for
        String lbl = pkg;
        try { lbl = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))); } catch (Exception ignored) {}
        sp.edit().putString("session_pkg", pkg).putString("session_label", lbl).apply();
        if (sp.getBoolean("auto_boost", false)) doBoost(sp.getInt("boost_level", 1), null);
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li != null) { if (sp.getBoolean("profile_" + pkg + "_overlay", sp.getBoolean("overlay_on", false)) && Settings.canDrawOverlays(this)) OverlayService.start(this); startActivity(li); }
        else toast("Game tidak punya launcher: " + pkg);
    }
    private void showGameProfile(String pkg, String label) {
        // FEATURE_PROFILE_DIALOG_FIX: fully themed dark dialog (was stock gray Material),
        // level chips in a 2x2 weighted grid (4-in-a-row clipped the "Ultra" chip),
        // tinted switches/seekbar in the app accent, live brightness value,
        // remove-manual button only when the game is actually manual, launch button.
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.bg(Ui.CARD, Ui.dp(this, 20), 1));
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 14));
        box.addView(Ui.tv(this, "Profil Game", 11, Ui.ACCENT, true));
        box.addView(Ui.tv(this, label, 19, Ui.INK, true));
        box.addView(Ui.tv(this, pkg, 11, Ui.MUTED, false));
        Ui.gap(box, this, 10);
        box.addView(Ui.tv(this, "Level performa:", 12, Ui.MUTED, true));
        String[] levels = {"Hemat", "Seimbang", "Gaming", "Ultra"};
        LinearLayout grid = new LinearLayout(this); grid.setOrientation(LinearLayout.VERTICAL); box.addView(grid);
        final Runnable[] renderChips = new Runnable[1];
        renderChips[0] = () -> {
            grid.removeAllViews();
            int cur = sp.getInt("profile_" + pkg + "_level", 2);
            for (int r = 0; r < 2; r++) {
                LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
                for (int cc = 0; cc < 2; cc++) { final int idx = r * 2 + cc;
                    Button ch = Ui.chip(this, levels[idx], idx == cur);
                    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
                    cp.setMargins(cc == 0 ? 0 : Ui.dp(this, 4), 0, cc == 0 ? Ui.dp(this, 4) : 0, Ui.dp(this, 6));
                    ch.setLayoutParams(cp);
                    ch.setOnClickListener(v -> { sp.edit().putInt("profile_" + pkg + "_level", idx).apply(); renderChips[0].run(); });
                    row.addView(ch);
                }
                grid.addView(row);
            }
        };
        renderChips[0].run();
        Ui.gap(box, this, 4);
        Switch dnd = themedSwitch("Auto-DND saat game ini dimainkan", sp.getBoolean("profile_" + pkg + "_dnd", false));
        dnd.setOnCheckedChangeListener((bv, on) -> sp.edit().putBoolean("profile_" + pkg + "_dnd", on).apply()); box.addView(dnd);
        final TextView brightLabel = Ui.tv(this, "Kecerahan: " + sp.getInt("profile_" + pkg + "_bright", 180) + " / 255", 12, Ui.MUTED, false);
        box.addView(brightLabel);
        SeekBar bright = new SeekBar(this); bright.setMax(245); bright.setProgress(Math.max(0, sp.getInt("profile_" + pkg + "_bright", 180) - 10));
        bright.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        bright.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        bright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { int val = v + 10; brightLabel.setText(Lang.tr(MainActivity.this, "Kecerahan: ") + val + " / 255"); if (u) sp.edit().putInt("profile_" + pkg + "_bright", val).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        box.addView(bright);
        Switch ov = themedSwitch("Overlay aktif untuk game ini", sp.getBoolean("profile_" + pkg + "_overlay", true));
        ov.setOnCheckedChangeListener((bv, on) -> sp.edit().putBoolean("profile_" + pkg + "_overlay", on).apply()); box.addView(ov);
        Ui.gap(box, this, 8);
        final AlertDialog[] dlg = new AlertDialog[1];
        Button play = Ui.btn(this, "▶  Main Sekarang", true);
        play.setOnClickListener(v -> { if (dlg[0] != null) dlg[0].dismiss(); launchGame(pkg); });
        box.addView(play);
        if (sp.getStringSet("manual_games", new HashSet<>()).contains(pkg)) {
            Button rm = Ui.btn(this, "Hapus dari Daftar Manual", false);
            rm.setOnClickListener(v -> { Set<String> m = new HashSet<>(sp.getStringSet("manual_games", new HashSet<>())); m.remove(pkg); sp.edit().putStringSet("manual_games", m).apply();
                if (pkg.equals(selectedPkg)) { selectedPkg = null; selectedLabel = null; }
                scanGames(); renderGames(); renderActionPanel();
                toast("Dihapus dari daftar manual");
                if (dlg[0] != null) dlg[0].dismiss(); });
            box.addView(rm);
        }
        dlg[0] = new AlertDialog.Builder(this).setView(box).setPositiveButton("Tutup", null).show();
        if (dlg[0].getWindow() != null) {
            dlg[0].getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            dlg[0].getWindow().setLayout((int) (dm.widthPixels * 0.92), -2);
        }
        android.widget.Button closeBtn = dlg[0].getButton(AlertDialog.BUTTON_POSITIVE);
        if (closeBtn != null) closeBtn.setTextColor(Ui.ACCENT);
    }
    private Switch themedSwitch(String text, boolean checked) {
        Switch s = new Switch(this); s.setText(Lang.tr(MainActivity.this, text)); s.setTextColor(Ui.INK); s.setTextSize(13); s.setChecked(checked);
        s.setThumbTintList(Ui.switchThumbTint());
        s.setTrackTintList(Ui.switchTrackTint());
        s.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        return s;
    }

    // ---------- BOOST ----------
    /** FEATURE_BOOST_IN_TOOLS: System Boost lives as a card in the Tools tab
     *  (the separate Boost tab was removed on the user order). */
    private void buildBoostCard() {
        LinearLayout card = Ui.card(this); card.addView(Ui.cardHeader(this, "🚀 System Boost"));
        content.addView(card);
        card.addView(Ui.tv(this, "Cara resmi Android tanpa root: menutup proses latar aplikasi lain, trim memory, dan membersihkan cache aplikasi ini, dan tidak meng-overclock CPU/GPU.", 11, Ui.MUTED, false));
        card.addView(Ui.tv(this, "Pilih level boost:", 13, Ui.INK, true));
        boostChipRow = new LinearLayout(this); boostChipRow.setOrientation(LinearLayout.VERTICAL); card.addView(boostChipRow);
        renderBoostChips();
        Button go = Ui.btn(this, Lang.t(this, "boost_now"), true);
        go.setOnClickListener(v -> doBoost(boostSel, boostLog));
        card.addView(go);
        boostLog = Ui.tv(this, "Hasil boost akan tampil di sini.", 13, Ui.INK, false);
        card.addView(boostLog);
    }
    private void renderBoostChips() {
        if (boostChipRow == null) return;
        boostChipRow.removeAllViews();
        String[] names = {Lang.t(this, "lvl_light"), Lang.t(this, "lvl_std"), Lang.t(this, "lvl_ultra")};
        boostChipRow.addView(Ui.chipGrid(this, names, boostSel, idx -> { boostSel = idx; sp.edit().putInt("boost_level", idx).apply(); renderBoostChips(); }));
    }
    private void doBoost(int level, TextView log) {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo before = new ActivityManager.MemoryInfo(); am.getMemoryInfo(before);
        StringBuilder sb = new StringBuilder();
        sb.append(Lang.tr(MainActivity.this, "Level: ")).append(new String[]{Lang.t(this, "lvl_light"), Lang.t(this, "lvl_std"), Lang.t(this, "lvl_ultra")}[level]).append("\n");
        sb.append("RAM bebas sebelum: ").append(fmtMB(before.availMem)).append("\n");
        int killed = 0;
        if (level >= 1) {
            for (ApplicationInfo ai : getPackageManager().getInstalledApplications(0)) {
                if (ai.packageName.equals(getPackageName())) continue;
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && level < 2) continue;
                try { am.killBackgroundProcesses(ai.packageName); killed++; } catch (Exception ignored) {}
            }
        }
        sb.append("Paket diminta tutup latar: ").append(killed).append(" (sistem yang memutuskan proses mana benar-benar berhenti)\n");
        try { java.io.File cache = getCacheDir(); long freed = deleteRecursive(cache); sb.append("Cache aplikasi ini dibersihkan: ").append(fmtMB(freed)).append("\n"); } catch (Exception e) { sb.append("Cache: gagal dibersihkan\n"); }
        System.gc(); Runtime.getRuntime().gc();
        ActivityManager.MemoryInfo after = new ActivityManager.MemoryInfo(); am.getMemoryInfo(after);
        sb.append("RAM bebas sesudah: ").append(fmtMB(after.availMem)).append("\n");
        long diff = after.availMem - before.availMem;
        sb.append(diff >= 0 ? "Selisih: +" + fmtMB(diff) + " bebas" : "Selisih: " + fmtMB(diff) + " (sistem/Android bisa memakai RAM kembali dengan cepat — ini hasil jujur pengukuran saat ini)");
        if (log != null) log.setText(sb.toString()); toast("Boost selesai — lihat log hasil");
    }
    private long deleteRecursive(java.io.File f) {
        long total = 0; if (f == null || !f.exists()) return 0;
        if (f.isDirectory()) { java.io.File[] kids = f.listFiles(); if (kids != null) for (java.io.File k : kids) total += deleteRecursive(k); }
        else total = f.length();
        f.delete(); return total;
    }

    // ---------- TOOLS ----------
    private void tabTools() {
        title(Lang.t(this, "tools_title"));
        buildBoostCard();
        buildGameAssist();
        buildSessionHistory();
        LinearLayout pingCard = Ui.card(this); pingCard.addView(Ui.cardHeader(this, "Tes Ping Jaringan"));
        TextView pingOut = Ui.tv(this, "Belum dites.", 13, Ui.INK, false); pingCard.addView(pingOut);
        Button pingBtn = Ui.btn(this, "Tes Ping 1.1.1.1 & 8.8.8.8", true);
        pingBtn.setOnClickListener(v -> runPing(pingOut)); pingCard.addView(pingBtn); content.addView(pingCard);

        LinearLayout chartCard = Ui.card(this); chartCard.addView(Ui.cardHeader(this, "Grafik Riwayat Sesi (RAM % & Suhu)"));
        chart = new ChartView(this); chart.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(this, 140))); chartCard.addView(chart);
        chartCard.addView(Ui.tv(this, "Sampel diambil selama sesi aplikasi berjalan.", 11, Ui.MUTED, false)); content.addView(chartCard);

        LinearLayout fpsCard = Ui.card(this); fpsCard.addView(Ui.cardHeader(this, "FPS Meter"));
        fpsText = Ui.tv(this, "FPS render aplikasi ini: ...", 20, Ui.INK, true); fpsCard.addView(fpsText);
        fpsCard.addView(Ui.tv(this, "Jujur: ini FPS render UI aplikasi GameSpaceX sendiri (Choreographer), bukan FPS di dalam game lain.", 11, Ui.MUTED, false)); content.addView(fpsCard);

        Button dead = Ui.btnSmall(this, "Tes Layar / Dead Pixel (ketuk untuk ganti warna)");
        dead.setOnClickListener(v -> startDeadPixel()); content.addView(dead);

        Button wall = Ui.btnSmall(this, "Pasang Wallpaper Gaming (bawaan aplikasi)");
        wall.setOnClickListener(v -> {
            try { java.io.InputStream in = getAssets().open("gamespace_wallpaper.png");
                android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in); in.close();
                android.app.WallpaperManager.getInstance(this).setBitmap(bmp); toast("Wallpaper gaming terpasang");
            } catch (Exception e) { toast("Gagal memasang wallpaper: " + e.getMessage()); }
        }); content.addView(wall);

        Button sensors = Ui.btnSmall(this, "Info Sensor Perangkat");
        sensors.setOnClickListener(v -> showSensors()); content.addView(sensors);

        Button gyro = Ui.btnSmall(this, "Tes Gyroscope (kalibrasi bidik)");
        gyro.setOnClickListener(v -> showGyro()); content.addView(gyro);

        LinearLayout playCard = Ui.card(this); playCard.addView(Ui.cardHeader(this, "Waktu Main Hari Ini per Game"));
        TextView playOut = Ui.tv(this, "", 13, Ui.INK, false); playCard.addView(playOut);
        fillPlayTime(playOut); content.addView(playCard);
    }
    // ---------- GAME ASSIST (FEATURE_GAME_ASSIST) ----------
    // Full-system game assist: settings stored in assist_ prefs; OverlayService
    // re-reads them every tick, so changes apply live while the overlay runs.
    private Switch assistSwitch(LinearLayout parent, String label, String key, boolean def) {
        Switch s = new Switch(this); s.setText(Lang.tr(MainActivity.this, label)); s.setTextColor(Ui.INK); s.setTextSize(13);
        s.setChecked(sp.getBoolean(key, def));
        s.setThumbTintList(Ui.switchThumbTint());
        s.setTrackTintList(Ui.switchTrackTint());
        s.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
        s.setOnCheckedChangeListener((bv, on) -> sp.edit().putBoolean(key, on).apply());
        parent.addView(s); return s;
    }
    /** Crosshair controls — hosted in the Mode (game profile) tab. */
    private void buildCrosshairSection(LinearLayout card) {
        // FEATURE_CROSSHAIR: center-screen aim marker (touch passes through to the game)
        assistSwitch(card, "Crosshair — titik bidik di tengah layar", "assist_crosshair", false);
        card.addView(Ui.tv(this, "Gaya crosshair:", 12, Ui.MUTED, false));
        final LinearLayout styleRow = new LinearLayout(this); styleRow.setOrientation(LinearLayout.VERTICAL); card.addView(styleRow);
        final String[] styles = {"Titik", "Plus", "X", "Lingkaran"};
        final Runnable[] renderStyles = new Runnable[1];
        renderStyles[0] = () -> {
            styleRow.removeAllViews();
            styleRow.addView(Ui.chipGrid(this, styles, sp.getInt("assist_cross_style", 1),
                idx -> { sp.edit().putInt("assist_cross_style", idx).apply(); renderStyles[0].run(); }));
        };
        renderStyles[0].run();
        card.addView(Ui.tv(this, "Warna crosshair:", 12, Ui.MUTED, false));
        final LinearLayout colorRow = new LinearLayout(this); colorRow.setOrientation(LinearLayout.VERTICAL); card.addView(colorRow);
        final String[] colors = {"Cyan", "Biru", "Hijau", "Putih"};
        final Runnable[] renderColors = new Runnable[1];
        renderColors[0] = () -> {
            colorRow.removeAllViews();
            colorRow.addView(Ui.chipGrid(this, colors, sp.getInt("assist_cross_color", 0),
                idx -> { sp.edit().putInt("assist_cross_color", idx).apply(); renderColors[0].run(); }));
        };
        renderColors[0].run();
        final TextView sizeLabel = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(sizeLabel);
        SeekBar sizeBar = new SeekBar(this); sizeBar.setMax(32); sizeBar.setProgress(sp.getInt("assist_cross_size", 24) - 8);
        sizeLabel.setText(Lang.tr(MainActivity.this, "Ukuran crosshair: ") + sp.getInt("assist_cross_size", 24) + " dp");
        sizeBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        sizeBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        sizeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { sizeLabel.setText(Lang.tr(MainActivity.this, "Ukuran crosshair: ") + (v + 8) + " dp"); if (u) sp.edit().putInt("assist_cross_size", v + 8).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        card.addView(sizeBar);
    }

    private void buildGameAssist() {
        LinearLayout card = Ui.card(this); card.addView(Ui.cardHeader(this, Lang.t(this, "game_assist")));
        card.addView(Ui.tv(this, "Alat bantu saat main game, tampil di atas layar lewat overlay. Setelan di sini langsung diterapkan selama overlay berjalan — aktifkan overlay di tab Setelan dulu.", 11, Ui.MUTED, false));
        // FEATURE_CHIP_CUSTOMIZE: pick exactly what the overlay chip shows
        card.addView(Ui.tv(this, "Isi chip overlay — pilih yang tampil:", 12, Ui.MUTED, true));
        assistSwitch(card, "RAM di chip overlay", "chip_ram", true);
        assistSwitch(card, "Baterai di chip overlay", "chip_batt", true);
        assistSwitch(card, "Suhu di chip overlay", "chip_temp", true);
        // FEATURE_CHIP_CPU_GPU switches
        assistSwitch(card, "CPU di chip overlay", "chip_cpu", false);
        assistSwitch(card, "GPU di chip overlay", "chip_gpu", false);
        card.addView(Ui.tv(this, "FPS, FPS Game, Ping, dan Timer punya saklarnya sendiri di kartu ini — matikan semua isi chip menyisakan chip mini '◢ GameSpaceX'.", 11, Ui.MUTED, false));
        // FEATURE_CHIP_STYLES pickers: look, layout, position — applied live
        card.addView(Ui.tv(this, "Gaya tampilan chip overlay:", 12, Ui.MUTED, false));
        final LinearLayout stylePick = new LinearLayout(this); stylePick.setOrientation(LinearLayout.VERTICAL); card.addView(stylePick);
        final String[] styleNames = {"Klasik", "Minimal", "Neon", "Kaca", "Kotak"};
        final Runnable[] renderStyle = new Runnable[1];
        renderStyle[0] = () -> {
            stylePick.removeAllViews();
            stylePick.addView(Ui.chipGrid(this, styleNames, sp.getInt("chip_style", 0),
                idx -> { sp.edit().putInt("chip_style", idx).apply(); renderStyle[0].run(); }));
        };
        renderStyle[0].run();
        card.addView(Ui.tv(this, "Tata letak isi chip:", 12, Ui.MUTED, false));
        final LinearLayout layoutPick = new LinearLayout(this); layoutPick.setOrientation(LinearLayout.VERTICAL); card.addView(layoutPick);
        final String[] layoutNames = {"Bertingkat", "Satu Baris"};
        final Runnable[] renderLayout = new Runnable[1];
        renderLayout[0] = () -> {
            layoutPick.removeAllViews();
            layoutPick.addView(Ui.chipGrid(this, layoutNames, sp.getInt("chip_layout", 0),
                idx -> { sp.edit().putInt("chip_layout", idx).apply(); renderLayout[0].run(); }));
        };
        renderLayout[0].run();
        card.addView(Ui.tv(this, "Posisi awal chip:", 12, Ui.MUTED, false));
        final LinearLayout posPick = new LinearLayout(this); posPick.setOrientation(LinearLayout.VERTICAL); card.addView(posPick);
        final String[] posNames = {"Kiri Atas", "Tengah Atas", "Kanan Atas"};
        final Runnable[] renderPos = new Runnable[1];
        renderPos[0] = () -> {
            posPick.removeAllViews();
            posPick.addView(Ui.chipGrid(this, posNames, sp.getInt("chip_pos", 0),
                idx -> { sp.edit().putInt("chip_pos", idx).apply(); renderPos[0].run(); }));
        };
        renderPos[0].run();
        assistSwitch(card, "Penampil FPS di chip overlay", "assist_fps", false);
        card.addView(Ui.tv(this, "FPS di overlay = laju frame layar yang terukur dari overlay (mengikuti vsync layar, mis. ±60 di mode Standar / ±90 di mode Tinggi). Untuk FPS yang mengikuti gerak game-nya sendiri, pakai saklar analisis layar di bawah.", 11, Ui.MUTED, false));
        // FEATURE_FPS_GAME_ANALYSIS switch: starts/stops the capture-based measurer
        Switch fpsGameSw = new Switch(this); fpsGameSw.setText(Lang.tr(MainActivity.this, "FPS internal game — analisis layar (tanpa root)")); fpsGameSw.setTextColor(Ui.INK); fpsGameSw.setTextSize(13);
        fpsGameSw.setChecked(sp.getBoolean("assist_fps_game", false));
        fpsGameSw.setThumbTintList(Ui.switchThumbTint()); fpsGameSw.setTrackTintList(Ui.switchTrackTint());
        fpsGameSw.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
        fpsGameSw.setOnCheckedChangeListener((bv, on) -> {
            sp.edit().putBoolean("assist_fps_game", on).apply();
            if (on) {
                CaptureActivity.launch(this, "fps");
                toast("Setujui izin tangkap layar — FPS game diukur selama sesi ini");
            } else {
                Intent si = new Intent(this, CaptureService.class); si.setAction(CaptureService.ACTION_STOP_FPS);
                try { startService(si); } catch (Throwable ignored) {}
            }
        });
        card.addView(fpsGameSw);
        card.addView(Ui.tv(this, "Cara kerja jujur: aplikasi menonton salinan kecil layar (izin tangkap layar resmi, tidak direkam/disimpan) dan menghitung berapa frame yang BENAR-BENAR berubah tiap detik. Saat gameplay aktif, angka itu mengikuti FPS render game. Batasnya: layar diam (menu, loading, gambar statis) terbaca rendah karena frame yang sama persis tidak membawa gambar baru — itu sifat metodenya, bukan bug. Chip menampilkan 'FPS Game: --' bila pengukuran belum jalan.", 11, Ui.MUTED, false));
        assistSwitch(card, "Ping live di chip overlay (per ±3 detik)", "assist_ping", false);
        assistSwitch(card, "Timer sesi main di chip overlay", "assist_timer", false);
        assistSwitch(card, "Layar tetap nyala selama overlay aktif", "assist_wakelock", false);
        assistSwitch(card, "Peringatan baterai lemah (<20%) di chip overlay", "assist_battwarn", false);
        // FEATURE_SCREEN_RECORD + FEATURE_SCREENSHOT: capture tools (system consent each time)
        Ui.gap(card, this, 8);
        Button recBtn = Ui.btn(this, CaptureService.recording ? "⏹ Stop Rekam Layar" : "⏺ Rekam Layar", false);
        recBtn.setOnClickListener(v -> {
            if (CaptureService.recording) {
                Intent si = new Intent(this, CaptureService.class); si.setAction(CaptureService.ACTION_STOP);
                try { startService(si); } catch (Throwable ignored) {}
                recBtn.setText(Lang.tr(MainActivity.this, "⏺ Rekam Layar"));
            } else CaptureActivity.launch(this, "record");
        });
        card.addView(recBtn);
        Button shotBtn = Ui.btn(this, "📸 Screenshot Cepat", false);
        shotBtn.setOnClickListener(v -> CaptureActivity.launch(this, "shot"));
        card.addView(shotBtn);
        card.addView(Ui.tv(this, "Rekam layar = video tanpa suara ke Movies/GameSpaceX; screenshot ke Pictures/GameSpaceX. Izin tangkap layar sistem hanya diminta SEKALI saat sesi tangkap dimulai — selama sesi aktif (lihat notifikasi GameSpaceX), rekam & screenshot dari aplikasi maupun panel overlay jalan langsung tanpa popup. Akhiri sesi dari notifikasi atau panel overlay.", 11, Ui.MUTED, false));
        // FEATURE_EDGE_SHIELD
        Ui.gap(card, this, 8);
        assistSwitch(card, "Perisai tepi layar — anti sentuhan tak sengaja", "assist_edge", false);
        final TextView edgeLabel = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(edgeLabel);
        SeekBar edgeBar = new SeekBar(this); edgeBar.setMax(26); edgeBar.setProgress(sp.getInt("assist_edge_w", 14) - 6);
        edgeLabel.setText(Lang.tr(MainActivity.this, "Lebar perisai tepi: ") + sp.getInt("assist_edge_w", 14) + Lang.tr(MainActivity.this, " dp (kiri, kanan, bawah)"));
        edgeBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        edgeBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        edgeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { edgeLabel.setText(Lang.tr(MainActivity.this, "Lebar perisai tepi: ") + (v + 6) + Lang.tr(MainActivity.this, " dp (kiri, kanan, bawah)")); if (u) sp.edit().putInt("assist_edge_w", v + 6).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        card.addView(edgeBar);
        // FEATURE_ROTATION_LOCK (applies immediately, needs write-settings grant)
        Switch rotSw = new Switch(this); rotSw.setText(Lang.tr(MainActivity.this, "Kunci rotasi layar di orientasi sekarang")); rotSw.setTextColor(Ui.INK); rotSw.setTextSize(13);
        rotSw.setChecked(sp.getBoolean("assist_rotlock", false));
        rotSw.setThumbTintList(Ui.switchThumbTint()); rotSw.setTrackTintList(Ui.switchTrackTint());
        rotSw.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
        rotSw.setOnCheckedChangeListener((bv, on) -> {
            if (!Settings.System.canWrite(this)) {
                bv.setChecked(false);
                toast("Perlu izin 'Ubah setelan sistem' — membukanya sekarang");
                try { startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + getPackageName()))); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)); }
                return;
            }
            boolean now = sp.getBoolean("assist_rotlock", false);
            if (on != now) { boolean locked = OverlayService.toggleRotationLock(this, sp); toast(locked ? "🔒 Rotasi dikunci" : "🔓 Kunci rotasi dilepas"); }
        });
        card.addView(rotSw);
        // FEATURE_BREAK_REMINDER
        card.addView(Ui.tv(this, "Pengingat istirahat (getar + tulisan di chip overlay):", 12, Ui.MUTED, false));
        final LinearLayout breakRow = new LinearLayout(this); breakRow.setOrientation(LinearLayout.VERTICAL); card.addView(breakRow);
        final String[] breakNames = {"Mati", "30 mnt", "60 mnt", "90 mnt"};
        final int[] breakVals = {0, 30, 60, 90};
        final Runnable[] renderBreak = new Runnable[1];
        renderBreak[0] = () -> {
            breakRow.removeAllViews();
            int cur = sp.getInt("assist_break_min", 0), sel = 0;
            for (int i = 0; i < breakVals.length; i++) if (breakVals[i] == cur) sel = i;
            breakRow.addView(Ui.chipGrid(this, breakNames, sel,
                idx -> { sp.edit().putInt("assist_break_min", breakVals[idx]).apply(); renderBreak[0].run(); }));
        };
        renderBreak[0].run();
        card.addView(Ui.tv(this, "Panel cepat overlay juga punya tombol ⚡ Boost Cepat, grafik ping mini, dan kunci rotasi. Tips akses cepat: tambahkan tile 'GameSpaceX Overlay' di panel Quick Settings (edit panel notifikasi) dan widget GameSpaceX di layar utama.", 11, Ui.MUTED, false));
        content.addView(card);
    }
    // ---------- SESSION HISTORY (FEATURE_SESSION_HISTORY) ----------
    private android.widget.EditText numField(String hint, int value) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setHint(hint); e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        if (value > 0) e.setText(String.valueOf(value));
        e.setTextColor(Ui.INK); e.setHintTextColor(Ui.MUTED); e.setTextSize(13); e.setSingleLine(true);
        e.setBackground(Ui.bg(Ui.CARD2, Ui.dp(this, 8), 1));
        e.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        return e;
    }
    private int parseNum(android.widget.EditText e, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (Throwable t) { return def; }
    }

    /** FEATURE_PUBG_ROOM + FEATURE_MODE_TAB: the Mode tab — a game-profile
     *  space where each game gets its own profile and tools. The first
     *  profile is PUBG Mobile Flash (renamed from the PUBG tab on user order
     *  so future game profiles can live here too). */
    private void tabMode() {
        title(Lang.t(this, "mode_title"));
        LinearLayout hero = new LinearLayout(this); hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(Ui.headerBg(this));
        hero.setPadding(Ui.dp(this,16), Ui.dp(this,14), Ui.dp(this,16), Ui.dp(this,14));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2); hp.setMargins(0, 0, 0, Ui.dp(this,12)); hero.setLayoutParams(hp);
        hero.addView(Ui.tv(this, "🎮 MODE — PROFIL GAME", 19, Ui.ACCENT, true));
        hero.addView(Ui.tv(this, "Ruang profil game: setiap game punya tools khususnya sendiri di sini. Profil aktif saat ini: PUBG Mobile Flash.", 12, Ui.MUTED, false));
        boolean mmOn = sp.getBoolean("pubg_match", false);
        String[] mapNames = {"Erangel", "Miramar", "Livik"};
        String mapName = mapNames[sp.getInt("pubg_zone_map", 0)];
        String pingHost = sp.getString("pubg_ping_host", "");
        String pingLbl = pingHost.isEmpty() ? "Ping Asia: belum dites" : "Ping: " + pingHost.replace("s3.", "").replace(".amazonaws.com", "");
        hero.addView(Ui.pill(this, (mmOn ? "Mode Match AKTIF" : "Mode Match mati") + "  •  Map: " + mapName + "  •  " + pingLbl));
        content.addView(hero);
        LinearLayout cross = Ui.card(this);
        cross.addView(Ui.cardHeader(this, "🎯 Crosshair — Titik Bidik"));
        content.addView(cross);
        buildCrosshairSection(cross);
        buildPubgCard();
        LinearLayout xc = Ui.card(this);
        xc.addView(Ui.cardHeader(this, "⚡ X Capture — Tangkap Momen"));
        content.addView(xc);
        buildXCaptureSection(xc);
    }


    /** X Capture section, hosted in the PUBG room card. */
    private void buildXCaptureSection(LinearLayout card) {
        assistSwitch(card, "Penanda otomatis (lonjakan adegan di layar)", "xcapture_auto", false);
        card.addView(Ui.tv(this, "Penanda otomatis membaca analisis layar FPS Game: nyalakan FPS Game (Mode Match atau saklar FPS Game di Tools), lalu penanda jatuh sendiri saat gambar layar berubah ekstrem (ledakan, layar knock, banner kemenangan) — kandidat momen, bukan vonis. Penanda manual ⚑ bisa diketuk kapan saja dari panel overlay atau tombol di bawah.", 11, Ui.MUTED, false));
        final LinearLayout momentBox = new LinearLayout(this); momentBox.setOrientation(LinearLayout.VERTICAL); card.addView(momentBox);
        final Runnable[] renderMoments = new Runnable[1];
        renderMoments[0] = () -> {
            momentBox.removeAllViews();
            String log = sp.getString("moment_log", "");
            java.util.ArrayList<String> entries = new java.util.ArrayList<>();
            if (!log.isEmpty()) for (String e : log.split(";")) if (!e.isEmpty()) entries.add(e);
            momentBox.addView(Ui.tv(this, "Daftar Momen (" + entries.size() + "):", 12, Ui.MUTED, false));
            if (entries.isEmpty()) {
                momentBox.addView(Ui.tv(this, "Belum ada momen tertandai. Ketuk ⚑ di panel overlay saat knock atau clutch!", 12, Ui.INK, false));
            } else {
                java.text.SimpleDateFormat tf = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US);
                for (int i = entries.size() - 1, shown = 0; i >= 0 && shown < 12; i--, shown++) {
                    String[] p = entries.get(i).split("\\|");
                    long t = 0; try { t = Long.parseLong(p[0]); } catch (Throwable ignored) {}
                    boolean auto = p.length > 1 && "A".equals(p[1]);
                    momentBox.addView(Ui.tv(this, (auto ? "⚡ Otomatis" : "⚑ Manual") + "  •  " + tf.format(new java.util.Date(t)), 12, Ui.INK, false));
                }
            }
            Button markNow = Ui.btn(this, "⚑ Tandai Momen Sekarang", false);
            markNow.setOnClickListener(v -> { CaptureService.addMarker(this, "M"); renderMoments[0].run(); });
            momentBox.addView(markNow);
            if (!entries.isEmpty()) {
                Button clearM = Ui.btnSmall(this, "Bersihkan Daftar Momen");
                clearM.setOnClickListener(v -> { sp.edit().remove("moment_log").apply(); renderMoments[0].run(); });
                momentBox.addView(clearM);
            }
        };
        renderMoments[0].run();
    }

    /** FEATURE_PUBG_PACK: the PUBG Mobile Flash toolset — Mode Match, Zone
     *  Timer, Compass, Match Stats, Sensitivity Lab, Asia server ping.
     *  (Moment markers live in the X Capture section of Game Assist.) */
    private void buildPubgCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.cardHeader(this, "🧰 Tools Flash PUBG"));
        content.addView(card);

        // FEATURE_MATCH_MODE controls
        boolean mmOn = sp.getBoolean("pubg_match", false);
        card.addView(Ui.tv(this, Lang.tr(MainActivity.this, "Mode Match: ") + (mmOn ? Lang.tr(MainActivity.this, "AKTIF — crosshair, perisai tepi, layar nyala, timer, FPS Game, DND & kunci rotasi menyala") : Lang.tr(MainActivity.this, "mati")), 12, Ui.MUTED, false));
        Button mmBtn = Ui.btn(this, mmOn ? "🎯 Matikan Mode Match" : "🎯 Aktifkan Mode Match PUBG", !mmOn);
        mmBtn.setOnClickListener(v -> {
            boolean on = !sp.getBoolean("pubg_match", false);
            if (on && !Settings.canDrawOverlays(this)) {
                android.widget.Toast.makeText(this, Lang.tr(MainActivity.this, "Izinkan overlay dulu di Setelan"), android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            if (on && sp.getBoolean("overlay_on", true)) OverlayService.start(this);
            OverlayService.applyMatchMode(this, sp, on);
            showTab(3);
        });
        card.addView(mmBtn);
        // FEATURE_TILE_MATCH hint
        card.addView(Ui.tv(this, "Jalan pintas: tambahkan tile \"Mode Match\" lewat tombol edit di panel Quick Settings HP-mu — Mode Match bisa dinyalakan tanpa membuka aplikasi.", 11, Ui.MUTED, false));

        // FEATURE_ZONE_TIMER controls
        Ui.gap(card, this, 4);
        card.addView(Ui.tv(this, "Timer Zona Aman — map:", 12, Ui.MUTED, false));
        final LinearLayout zonePick = new LinearLayout(this); zonePick.setOrientation(LinearLayout.VERTICAL); card.addView(zonePick);
        final String[] mapNames = {"Erangel", "Miramar", "Livik"};
        final Runnable[] renderMaps = new Runnable[1];
        renderMaps[0] = () -> {
            zonePick.removeAllViews();
            zonePick.addView(Ui.chipGrid(this, mapNames, sp.getInt("pubg_zone_map", 0),
                idx -> { sp.edit().putInt("pubg_zone_map", idx).apply(); renderMaps[0].run(); }));
        };
        renderMaps[0].run();
        assistSwitch(card, "Getar saat zona mulai bergerak", "pubg_zone_alert", true);
        boolean zoneOn = sp.getLong("pubg_zone_start", 0) > 0;
        Button zoneBtn = Ui.btn(this, zoneOn ? "⏹ Stop Timer Zona" : "🌀 Mulai Timer Zona (saat lingkaran pertama muncul)", false);
        zoneBtn.setOnClickListener(v -> {
            if (sp.getLong("pubg_zone_start", 0) > 0) sp.edit().putLong("pubg_zone_start", 0).apply();
            else sp.edit().putLong("pubg_zone_start", System.currentTimeMillis()).apply();
            showTab(3);
        });
        card.addView(zoneBtn);
        // FEATURE_ZONE_ADVICE preview in the Mode tab
        int zpNow = OverlayService.zonePhaseNum(sp);
        card.addView(Ui.tv(this, zpNow >= 0 ? "💡 " + OverlayService.phaseAdvice(this, zpNow)
            : "💡 Saran rotasi per fase tampil di chip overlay tepat di bawah hitung mundur zona saat timer berjalan.", 12, Ui.ACCENT, false));
        card.addView(Ui.tv(this, "Hitung mundur tampil di chip overlay. Pola Erangel/Miramar mengikuti tabel klasik/esports 8×8 (jeda awal 90 dtk); Livik perkiraan map kecil yang lebih cepat. Mode & update game bisa menggeser waktu asli — ini kompas rencana rotasi, bukan pembacaan dari dalam game.", 11, Ui.MUTED, false));

        // FEATURE_GRENADE_GUIDE controls
        assistSwitch(card, "Panduan sudut lempar granat (garis elevasi 15°/30°/45°)", "pubg_grenade_guide", false);
        card.addView(Ui.tv(this, "Kipas garis statis di tengah layar untuk memperkirakan lengkung lemparan granat & smoke: sudut rendah ≈ lemparan datar/jauh, sudut tinggi ≈ melambung/dekat. Jarak asli juga ditentukan mode lempar (tinggi/rendah) dan lama menahan tombol — garis ini panduan visual, bukan pengukur dari dalam game.", 11, Ui.MUTED, false));

        // FEATURE_COMPASS controls
        assistSwitch(card, "Kompas derajat overlay (pita arah di atas layar)", "pubg_compass", false);
        card.addView(Ui.tv(this, "Kompas mengikuti arah HP (sensor magnetik), bukan arah karakter — untuk callout derajat cepat. Kalibrasi: gerakkan HP membentuk angka 8 bila arahnya meleset.", 11, Ui.MUTED, false));

        // FEATURE_MATCH_STATS
        Ui.gap(card, this, 4);
        card.addView(Ui.tv(this, "Statistik Match:", 12, Ui.MUTED, false));
        final TextView statsSummary = Ui.tv(this, "", 12, Ui.INK, false); card.addView(statsSummary);
        LinearLayout form = new LinearLayout(this); form.setOrientation(LinearLayout.HORIZONTAL);
        final android.widget.EditText rankF = numField("Peringkat #", 0);
        form.addView(rankF, new LinearLayout.LayoutParams(0, -2, 1f));
        final android.widget.EditText killF = numField("Kill", 0);
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(0, -2, 1f); kp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        form.addView(killF, kp);
        card.addView(form);
        final Switch wwcdSw = new Switch(this); wwcdSw.setText("Chicken Dinner (WWCD)"); wwcdSw.setTextColor(Ui.INK); wwcdSw.setTextSize(13);
        wwcdSw.setThumbTintList(Ui.switchThumbTint()); wwcdSw.setTrackTintList(Ui.switchTrackTint());
        card.addView(wwcdSw);
        final Runnable[] renderStats = new Runnable[1];
        renderStats[0] = () -> {
            String log = sp.getString("pubg_match_log", "");
            int n = 0, kills = 0, rankSum = 0, ww = 0;
            if (!log.isEmpty()) for (String e : log.split(";")) {
                if (e.isEmpty()) continue;
                String[] p = e.split("\\|");
                if (p.length < 4) continue;
                n++; kills += parseNumStr(p[2]); rankSum += parseNumStr(p[1]); if ("1".equals(p[3])) ww++;
            }
            statsSummary.setText(n == 0 ? "Belum ada match tercatat sesi ini."
                : "Match: " + n + "  •  Total kill: " + kills + "  •  Rata-rata peringkat: #" + (rankSum / Math.max(1, n)) + "  •  WWCD: " + ww);
        };
        renderStats[0].run();
        Button saveMatch = Ui.btn(this, "💾 Simpan Hasil Match", false);
        saveMatch.setOnClickListener(v -> {
            int rank = parseNum(rankF, 0), kills = parseNum(killF, -1);
            if (rank < 1 || rank > 100 || kills < 0 || kills > 99) {
                android.widget.Toast.makeText(this, Lang.tr(MainActivity.this, "Isi peringkat 1–100 dan kill 0–99 dulu"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            String old = sp.getString("pubg_match_log", "");
            String entry = System.currentTimeMillis() + "|" + rank + "|" + kills + "|" + (wwcdSw.isChecked() ? "1" : "0");
            sp.edit().putString("pubg_match_log", old.isEmpty() ? entry : old + ";" + entry).apply();
            rankF.setText(""); killF.setText(""); wwcdSw.setChecked(false);
            renderStats[0].run();
            android.widget.Toast.makeText(this, Lang.tr(MainActivity.this, "📊 Hasil match tersimpan"), android.widget.Toast.LENGTH_SHORT).show();
        });
        card.addView(saveMatch);
        Button clearStats = Ui.btnSmall(this, "Bersihkan Statistik Match");
        clearStats.setOnClickListener(v -> { sp.edit().remove("pubg_match_log").apply(); renderStats[0].run(); });
        card.addView(clearStats);

        // FEATURE_SENSI_LAB
        Ui.gap(card, this, 4);
        card.addView(Ui.tv(this, "Lab Sensitivitas — catatan angkamu per scope (Kamera / ADS / Gyro):", 12, Ui.MUTED, false));
        final String[] scopes = {"Red Dot", "2x", "3x", "4x", "6x", "8x"};
        final android.widget.EditText[][] sensiF = new android.widget.EditText[scopes.length][3];
        for (int i = 0; i < scopes.length; i++) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            TextView lbl = Ui.tv(this, scopes[i], 12, Ui.INK, true);
            row.addView(lbl, new LinearLayout.LayoutParams(Ui.dp(this, 64), -2));
            for (int j = 0; j < 3; j++) {
                sensiF[i][j] = numField(j == 0 ? "Kam" : j == 1 ? "ADS" : "Gyro", sp.getInt("sensi_" + i + "_" + j, 0));
                LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (j > 0) fp.setMargins(Ui.dp(this, 6), 0, 0, 0);
                row.addView(sensiF[i][j], fp);
            }
            card.addView(row);
        }
        Button saveSensi = Ui.btn(this, "💾 Simpan Sensitivitas", false);
        saveSensi.setOnClickListener(v -> {
            SharedPreferences.Editor ed = sp.edit();
            for (int i = 0; i < scopes.length; i++) for (int j = 0; j < 3; j++) ed.putInt("sensi_" + i + "_" + j, parseNum(sensiF[i][j], 0));
            ed.apply();
            android.widget.Toast.makeText(this, Lang.tr(MainActivity.this, "🎯 Sensitivitas tersimpan — salin manual ke Settings > Sensitivity di PUBG"), android.widget.Toast.LENGTH_LONG).show();
        });
        card.addView(saveSensi);
        Button gyroBtn = Ui.btnSmall(this, "Tes Gyroscope (kalibrasi bidik)");
        gyroBtn.setOnClickListener(v -> showGyro());
        card.addView(gyroBtn);
        card.addView(Ui.tv(this, "Angka di sini hanya catatan pribadimu — game tidak mengizinkan aplikasi luar mengubah sensitivitasnya, jadi salin manual ke dalam PUBG.", 11, Ui.MUTED, false));

        // FEATURE_PING_ASIA
        Ui.gap(card, this, 4);
        card.addView(Ui.tv(this, "Ping Server Asia (titik cloud terdekat server PUBG Asia):", 12, Ui.MUTED, false));
        final TextView pingOut = Ui.tv(this, "Belum dites. Hasil tercepat otomatis dipakai chip overlay (nyalakan Ping di Game Assist).", 12, Ui.INK, false);
        card.addView(pingOut);
        Button pingBtn = Ui.btn(this, "📶 Tes Ping Server Asia", false);
        pingBtn.setOnClickListener(v -> {
            pingOut.setText(Lang.tr(MainActivity.this, "Menguji 5 server…"));
            new Thread(() -> {
                final String[] names = {"Singapura", "Mumbai", "Tokyo", "Seoul", "Sydney"};
                final String[] hosts = {"s3.ap-southeast-1.amazonaws.com", "s3.ap-south-1.amazonaws.com", "s3.ap-northeast-1.amazonaws.com", "s3.ap-northeast-2.amazonaws.com", "s3.ap-southeast-2.amazonaws.com"};
                StringBuilder res = new StringBuilder();
                String bestHost = ""; long best = Long.MAX_VALUE;
                for (int i = 0; i < hosts.length; i++) {
                    long ms = tcpPing(hosts[i], 443);
                    res.append(names[i]).append(": ").append(ms < 0 ? "gagal" : ms + " ms").append(i < hosts.length - 1 ? "  •  " : "");
                    if (ms >= 0 && ms < best) { best = ms; bestHost = hosts[i]; }
                }
                final String txt = res.toString();
                final String bh = bestHost;
                runOnUiThread(() -> {
                    pingOut.setText(txt);
                    if (!bh.isEmpty()) {
                        sp.edit().putString("pubg_ping_host", bh).apply();
                        android.widget.Toast.makeText(this, Lang.tr(MainActivity.this, "📶 Server tercepat dipakai untuk ping chip overlay"), android.widget.Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        });
        card.addView(pingBtn);
        card.addView(Ui.tv(this, "Catatan jujur: ini ping TCP ke titik cloud di kota server — pendekatan terdekat ke ping server PUBG, bukan angka persis di dalam game.", 11, Ui.MUTED, false));
    }
    private int parseNumStr(String s) { try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return 0; } }
    private long tcpPing(String host, int port) {
        long t0 = System.nanoTime();
        try { java.net.Socket s = new java.net.Socket(); s.connect(new java.net.InetSocketAddress(host, port), 2500); s.close(); return (System.nanoTime() - t0) / 1_000_000; }
        catch (Throwable t) { return -1; }
    }

    private void buildSessionHistory() {
        LinearLayout card = Ui.card(this); card.addView(Ui.cardHeader(this, "Riwayat Sesi Main (overlay)"));
        String log = sp.getString("session_log", "");
        if (log.isEmpty()) {
            card.addView(Ui.tv(this, "Belum ada sesi tercatat. Sesi dicatat otomatis setiap overlay dimatikan setelah dipakai >5 detik; game terakhir yang kamu jalankan dari GameSpaceX ikut tercatat.", 12, Ui.MUTED, false));
        } else {
            String[] entries = log.split("\n");
            StringBuilder sb = new StringBuilder();
            long todayTotal = 0;
            java.util.Calendar cal = java.util.Calendar.getInstance(); cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0); cal.set(java.util.Calendar.SECOND, 0);
            long dayStart = cal.getTimeInMillis();
            java.text.SimpleDateFormat hf = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
            for (int i = entries.length - 1; i >= 0 && i >= entries.length - 8; i--) {
                String[] f = entries[i].split("\\|");
                if (f.length < 4) continue;
                long start = 0, dur = 0;
                try { start = Long.parseLong(f[2]); dur = Long.parseLong(f[3]); } catch (Exception ignored) {}
                if (start >= dayStart) todayTotal += dur;
                String name = f[1].isEmpty() ? f[0] : f[1];
                sb.append("• ").append(name.isEmpty() ? "Sesi overlay" : name).append(" — ").append(dur / 60000).append(" mnt, mulai ").append(hf.format(new java.util.Date(start))).append("\n");
            }
            card.addView(Ui.tv(this, "Total sesi hari ini: " + (todayTotal / 60000) + " menit", 13, Ui.INK, true));
            card.addView(Ui.tv(this, sb.toString().trim(), 12, Ui.MUTED, false));
        }
        content.addView(card);
    }
    private void runPing(final TextView out) {
        out.setText(Lang.tr(MainActivity.this, "Menguji..."));
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            for (String host : new String[]{"1.1.1.1", "8.8.8.8"}) {
                long t0 = System.nanoTime(); boolean ok = false;
                try { Socket s = new Socket(); s.connect(new InetSocketAddress(host, 53), 3000); s.close(); ok = true; } catch (Exception ignored) {}
                long ms = (System.nanoTime() - t0) / 1_000_000;
                sb.append(host).append(ok ? ": " + ms + " ms (TCP port 53 terhubung)" : ": gagal / timeout").append("\n");
            }
            handler.post(() -> out.setText(sb.toString().trim()));
        }).start();
    }
    private void startDeadPixel() {
        deadIdx = 0; deadView = new View(this); deadView.setBackgroundColor(deadColors[0]);
        deadView.setOnClickListener(v -> { deadIdx++; if (deadIdx >= deadColors.length) { setContentView(root); deadView = null; toast("Tes layar selesai"); } else deadView.setBackgroundColor(deadColors[deadIdx]); });
        setContentView(deadView); toast("Ketuk layar untuk mengganti warna, periksa piksel mati. Ketuk sampai selesai untuk kembali.");
    }
    // ---------- GYRO TEST (FEATURE_GYRO_TEST) ----------
    private android.hardware.SensorEventListener gyroListener;
    private void showGyro() {
        final SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor g = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Ui.BG); box.setPadding(Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 20));
        box.addView(Ui.tv(this, "Tes Gyroscope", 20, Ui.ACCENT, true));
        box.addView(Ui.tv(this, "Miringkan HP-mu — bola mengikuti putaran perangkat. Cocok untuk mengecek sensitivitas dan drift gyro sebelum main game FPS.", 12, Ui.MUTED, false));
        Ui.gap(box, this, 14);
        final GyroView gv = new GyroView(this);
        gv.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(this, 280)));
        box.addView(gv);
        final TextView vals = Ui.tv(this, g == null ? "Perangkat ini tidak punya gyroscope." : "Menunggu sensor…", 13, Ui.INK, false);
        box.addView(vals);
        Ui.gap(box, this, 14);
        Button back = Ui.btn(this, "Kembali", true);
        back.setOnClickListener(v -> { if (gyroListener != null) { sm.unregisterListener(gyroListener); gyroListener = null; } setContentView(root); });
        box.addView(back);
        setContentView(box);
        if (g != null) {
            final float[] pos = {0f, 0f};
            gyroListener = new android.hardware.SensorEventListener() {
                @Override public void onSensorChanged(android.hardware.SensorEvent e) {
                    pos[0] = Math.max(-1f, Math.min(1f, (pos[0] + e.values[1] * 0.035f) * 0.985f));
                    pos[1] = Math.max(-1f, Math.min(1f, (pos[1] + e.values[0] * 0.035f) * 0.985f));
                    gv.setBall(pos[0], pos[1]);
                    vals.setText(String.format(java.util.Locale.US, Lang.tr(MainActivity.this, "Sumbu X: %.1f °/s   •   Y: %.1f °/s   •   Z: %.1f °/s"),
                        Math.toDegrees(e.values[0]), Math.toDegrees(e.values[1]), Math.toDegrees(e.values[2])));
                }
                @Override public void onAccuracyChanged(Sensor s, int a) {}
            };
            sm.registerListener(gyroListener, g, SensorManager.SENSOR_DELAY_GAME);
        }
    }
    private void showSensors() {
        SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        StringBuilder sb = new StringBuilder();
        for (Sensor s : sm.getSensorList(Sensor.TYPE_ALL)) sb.append("• ").append(s.getName()).append(" (").append(s.getVendor()).append(")\n");
        new AlertDialog.Builder(this).setTitle("Sensor Perangkat").setMessage(sb.length() == 0 ? "Tidak ada sensor terbaca." : sb.toString()).setPositiveButton("Tutup", null).show();
    }
    private boolean hasUsageAccess() {
        try { AppOpsManager ao = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
            int mode = ao.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED; } catch (Exception e) { return false; }
    }
    private void fillPlayTime(TextView out) {
        if (!hasUsageAccess()) {
            out.setText(Lang.tr(MainActivity.this, "Izin Akses Penggunaan belum diberikan. Berikan lewat Pengaturan > Akses aplikasi khusus > Akses penggunaan, lalu kembali ke tab ini."));
            Button b = Ui.btnSmall(this, "Buka Pengaturan Akses Penggunaan");
            b.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            ((LinearLayout) out.getParent()).addView(b); return;
        }
        UsageStatsManager usm = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        java.util.Calendar cal = java.util.Calendar.getInstance(); cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0); cal.set(java.util.Calendar.SECOND, 0);
        List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, cal.getTimeInMillis(), System.currentTimeMillis());
        scanGames(); Set<String> gamePkgs = new HashSet<>(); for (ApplicationInfo ai : games) gamePkgs.add(ai.packageName);
        StringBuilder sb = new StringBuilder(); PackageManager pm = getPackageManager();
        if (stats != null) for (UsageStats u : stats) {
            if (u.getTotalTimeInForeground() > 0 && gamePkgs.contains(u.getPackageName())) {
                String label = u.getPackageName(); try { label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(u.getPackageName(), 0))); } catch (Exception ignored) {}
                sb.append(label).append(": ").append(u.getTotalTimeInForeground() / 60000).append(" menit\n");
            }
        }
        out.setText(sb.length() == 0 ? "Belum ada waktu main game tercatat hari ini." : sb.toString().trim());
    }

    // ---------- SETTINGS ----------
    private void tabSettings() {
        title(Lang.t(this, "settings_title"));
        // FEATURE_I18N: world-language picker (rebuilds the shell like the accent picker)
        LinearLayout langCard = Ui.card(this); langCard.addView(Ui.cardHeader(this, "🌐 " + Lang.t(this, "language")));
        LinearLayout langChips = new LinearLayout(this); langChips.setOrientation(LinearLayout.VERTICAL);
        int curLang = java.util.Arrays.asList(Lang.CODES).indexOf(Lang.cur(this));
        langChips.addView(Ui.chipGrid(this, Lang.NAMES, curLang < 0 ? 0 : curLang,
            idx -> { sp.edit().putString("lang", Lang.CODES[idx]).apply(); buildShell(); showTab(4); }));
        langCard.addView(langChips);
        langCard.addView(Ui.tv(this, Lang.t(this, "lang_note"), 11, Ui.MUTED, false));
        content.addView(langCard);
        // Global performance profile: direct chips (FEATURE_CHIP_SELECTOR), no blind cycling
        LinearLayout prof = Ui.card(this); prof.addView(Ui.cardHeader(this, Lang.t(this, "perf_profile")));
        final TextView profNow = Ui.tv(this, "", 13, Ui.MUTED, false); prof.addView(profNow);
        final LinearLayout profChips = new LinearLayout(this); profChips.setOrientation(LinearLayout.VERTICAL); prof.addView(profChips);
        final String[] profiles = {"Hemat", "Seimbang", "Gaming", "Ultra"};
        final Runnable[] renderProf = new Runnable[1];
        renderProf[0] = () -> {
            profChips.removeAllViews();
            int cur = sp.getInt("global_profile", 1);
            profNow.setText(Lang.t(this, "active") + ": " + profiles[cur] + Lang.tr(MainActivity.this, " — memengaruhi agresivitas boost & interval monitoring"));
            profChips.addView(Ui.chipGrid(this, profiles, cur, idx -> {
                sp.edit().putInt("global_profile", idx).apply();
                if (idx == 0) sp.edit().putInt("monitor_interval", 5).apply();
                if (idx == 3) sp.edit().putInt("monitor_interval", 1).apply();
                renderProf[0].run(); }));
        };
        renderProf[0].run();
        content.addView(prof);

        LinearLayout mon = Ui.card(this); mon.addView(Ui.cardHeader(this, Lang.t(this, "monitoring")));
        final TextView ivLabel = Ui.tv(this, "", 13, Ui.INK, false); mon.addView(ivLabel);
        SeekBar iv = new SeekBar(this); iv.setMax(9); iv.setProgress(sp.getInt("monitor_interval", 2) - 1);
        ivLabel.setText(Lang.tr(MainActivity.this, "Interval monitoring (detik): ") + sp.getInt("monitor_interval", 2));
        iv.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { ivLabel.setText(Lang.tr(MainActivity.this, "Interval monitoring (detik): ") + (v + 1)); if (u) sp.edit().putInt("monitor_interval", v + 1).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        mon.addView(iv);
        final TextView twLabel = Ui.tv(this, "", 13, Ui.INK, false); mon.addView(twLabel);
        SeekBar tw = new SeekBar(this); tw.setMax(20); tw.setProgress(sp.getInt("temp_warn", 42) - 35);
        twLabel.setText(Lang.tr(MainActivity.this, "Ambang peringatan suhu (°C): ") + sp.getInt("temp_warn", 42));
        tw.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { twLabel.setText(Lang.tr(MainActivity.this, "Ambang peringatan suhu (°C): ") + (v + 35)); if (u) sp.edit().putInt("temp_warn", v + 35).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        mon.addView(tw); content.addView(mon);

        LinearLayout ov = Ui.card(this); ov.addView(Ui.cardHeader(this, Lang.t(this, "overlay_mode")));
        Switch ovSw = new Switch(this); ovSw.setText(Lang.t(this, "overlay_on")); ovSw.setTextColor(Ui.INK); ovSw.setChecked(sp.getBoolean("overlay_on", false));
        ovSw.setThumbTintList(Ui.switchThumbTint()); ovSw.setTrackTintList(Ui.switchTrackTint());
        ovSw.setOnCheckedChangeListener((bv, on) -> { sp.edit().putBoolean("overlay_on", on).apply();
            if (on) { if (!Settings.canDrawOverlays(this)) { toast("Berikan izin tampil di atas aplikasi lain dulu"); startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); } else OverlayService.start(this); }
            else OverlayService.stop(this); }); ov.addView(ovSw);
        final TextView opLabel = Ui.tv(this, "", 13, Ui.INK, false); ov.addView(opLabel);
        SeekBar op = new SeekBar(this); op.setMax(70); op.setProgress(sp.getInt("overlay_opacity", 90) - 30);
        opLabel.setText(Lang.tr(MainActivity.this, "Opasitas overlay (%): ") + sp.getInt("overlay_opacity", 90));
        op.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { opLabel.setText(Lang.tr(MainActivity.this, "Opasitas overlay (%): ") + (v + 30)); if (u) sp.edit().putInt("overlay_opacity", v + 30).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        ov.addView(op);
        final TextView szLabel = Ui.tv(this, "", 13, Ui.INK, false); ov.addView(szLabel);
        SeekBar sz = new SeekBar(this); sz.setMax(10); sz.setProgress(sp.getInt("overlay_size", 12) - 10);
        szLabel.setText(Lang.tr(MainActivity.this, "Ukuran teks overlay: ") + sp.getInt("overlay_size", 12));
        sz.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { szLabel.setText(Lang.tr(MainActivity.this, "Ukuran teks overlay: ") + (v + 10)); if (u) sp.edit().putInt("overlay_size", v + 10).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        ov.addView(sz); content.addView(ov);

        Switch ab = new Switch(this); ab.setText(Lang.tr(MainActivity.this, "Auto-boost sebelum meluncurkan game (level mengikuti pilihan di tab Tools)")); ab.setTextColor(Ui.INK);
        ab.setThumbTintList(Ui.switchThumbTint()); ab.setTrackTintList(Ui.switchTrackTint());
        ab.setChecked(sp.getBoolean("auto_boost", false)); ab.setOnCheckedChangeListener((bv, on) -> sp.edit().putBoolean("auto_boost", on).apply()); content.addView(ab);

        // FEATURE_AUTO_BOOST_FG switch
        Switch abf = new Switch(this); abf.setText(Lang.tr(MainActivity.this, "Boost otomatis saat game terdeteksi di layar (dari ikon mana pun, sekali per sesi game — perlu overlay aktif & Akses Penggunaan)")); abf.setTextColor(Ui.INK);
        abf.setThumbTintList(Ui.switchThumbTint()); abf.setTrackTintList(Ui.switchTrackTint());
        abf.setChecked(sp.getBoolean("auto_boost_fg", false)); abf.setOnCheckedChangeListener((bv, on) -> sp.edit().putBoolean("auto_boost_fg", on).apply()); content.addView(abf);

        // Theme accent: chips; changing accent rebuilds the ENTIRE shell (header, nav, current tab)
        // so no primary button keeps a stale accent color (bug fix v1.1.0).
        LinearLayout theme = Ui.card(this); theme.addView(Ui.cardHeader(this, Lang.t(this, "theme")));
        LinearLayout themeChips = new LinearLayout(this); themeChips.setOrientation(LinearLayout.VERTICAL);
        String[] accents = {"cyan", "biru", "ungu"};
        String[] accentLabels = {"Cyan", "Biru", "Ungu"};
        themeChips.addView(Ui.chipGrid(this, accentLabels, java.util.Arrays.asList(accents).indexOf(sp.getString("accent", "cyan")),
            idx -> { sp.edit().putString("accent", accents[idx]).apply(); Ui.applyAccent(accents[idx]); buildShell(); showTab(4); }));
        theme.addView(themeChips); content.addView(theme);

        LinearLayout perm = Ui.card(this); perm.addView(Ui.cardHeader(this, Lang.t(this, "permissions")));
        perm.addView(Ui.tv(this, "Overlay: " + (Settings.canDrawOverlays(this) ? Lang.tr(MainActivity.this, "diberikan") : Lang.tr(MainActivity.this, "belum")) + Lang.tr(MainActivity.this, "  •  Akses penggunaan: ") + (hasUsageAccess() ? Lang.tr(MainActivity.this, "diberikan") : Lang.tr(MainActivity.this, "belum")), 12, Ui.MUTED, false));
        addLink(perm, "Izin Overlay (tampil di atas aplikasi)", new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        addLink(perm, "Akses Penggunaan (waktu main)", new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        addLink(perm, "Akses Kebijakan Notifikasi / DND", new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        Button bat = Ui.btnSmall(this, "Minta Pengecualian Optimasi Baterai");
        bat.setOnClickListener(v -> { PowerManager pm2 = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm2.isIgnoringBatteryOptimizations(getPackageName())) toast("Sudah dikecualikan dari optimasi baterai");
            else startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))); }); perm.addView(bat);
        content.addView(perm);

        LinearLayout links = Ui.card(this); links.addView(Ui.cardHeader(this, Lang.t(this, "links")));
        links.addView(Ui.tv(this, "Refresh rate tertinggi perangkat: Pengaturan > Tampilan, lalu pilih mode refresh rate tertinggi yang didukung perangkatmu. Tombol di bawah membuka Pengaturan Tampilan.", 12, Ui.MUTED, false));
        addLink(links, "Pengaturan Tampilan (refresh rate layar)", new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        addLink(links, "Pengaturan Baterai", new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS));
        addLink(links, "Info Aplikasi GameSpaceX", new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        content.addView(links);

        content.addView(Ui.tv(this, "GameSpaceX v1.18.0  •  by Jawaadalah  •  Android 7.0+", 11, Ui.MUTED, false));
    }
    private void addLink(LinearLayout parent, String label, Intent intent) {
        Button b = Ui.btnSmall(this, label);
        b.setOnClickListener(v -> { try { startActivity(intent); } catch (Exception e) { toast("Pengaturan tidak tersedia di perangkat ini"); } });
        parent.addView(b);
    }
    private void toast(String s) { Toast.makeText(this, Lang.tr(MainActivity.this, s), Toast.LENGTH_SHORT).show(); }
}

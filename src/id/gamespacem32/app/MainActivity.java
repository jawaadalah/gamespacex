package id.gamespacem32.app;
// FEATURE_DASHBOARD FEATURE_GAME_LIBRARY FEATURE_SYSTEM_BOOST FEATURE_GAME_PROFILE
// FEATURE_SETTINGS FEATURE_PING_TEST FEATURE_FPS_METER FEATURE_DEAD_PIXEL FEATURE_SENSORS FEATURE_PLAYTIME
// FEATURE_LIVE_SEARCH FEATURE_GAME_SELECT FEATURE_CHIP_SELECTOR FEATURE_PREMIUM_UI
// FEATURE_PORTAL_SPLASH FEATURE_PORTAL_ICON FEATURE_CHIP_GRID_FIX FEATURE_PRO_UI_V220 FEATURE_GAME_ASSIST FEATURE_CROSSHAIR FEATURE_UNIVERSAL_SUPPORT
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
import android.net.wifi.WifiManager;
import android.telephony.TelephonyManager;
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
    private boolean resumed = false; private boolean mainReady = false;
    private boolean monitorRunning = false; private boolean fpsRunning = false;
    private boolean settingsDirtyOnResume = false;
    private boolean pingRunning = false; private boolean asiaPingRunning = false;
    private final Button[] navBtns = new Button[4];
    private RingView ring; private TextView dashDetail; private ChartView chart;
    // FEATURE_DASHBOARD_PRO_V230 fields
    private TextView dashRam, dashFree, dashVolt, dashUp, dashStatus, dashBoostRec;
    private RingView ringCpu, ringGpu, ringCharge, ringTemp, ringStorage, ringSignal;
    private Button dashBoostBtn; private boolean livePulse = false;
    private TextView statBatt, statTemp, statStorage, statNet;
    // FEATURE_TREND_CHART + FEATURE_CHARGE_SPEED dashboard state
    private TrendView trendCpu, trendGpu; private TextView cpuBig, gpuBig, chargeText;
    private long prevCpuTotal = -1, prevCpuIdle = -1;
    private String gpuPathCache;
    private TextView fpsText; private int frames = 0; private long fpsStart = 0;
    private final List<ApplicationInfo> games = new ArrayList<>();
    private final java.util.HashMap<String, String> gameLabels = new java.util.HashMap<>();
    private long lastGameScanAt = 0;
    private Runnable pendingSearchRender;
    private String gameQuery = "";
    private String selectedPkg = null; private String selectedLabel = null;
    private LinearLayout gameListBox; private LinearLayout gameActionPanel;
    private int boostSel = 1; private LinearLayout boostChipRow; private TextView boostLog;
    private Button boostButton; private TextView boostDesc; private TextView boostRecommend;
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
        Ui.applyAccent(PerformanceEngine.safeString(sp, "accent", "cyan"));
        PerformanceEngine.ensureMigrated(sp);
        boostSel = PerformanceEngine.clampMode(PerformanceEngine.safeInt(sp, "boost_level", 1));
        // Portal Ring splash only on cold start (not rotation / re-entry).
        if (!splashShown && b == null) showSplash(); else initMain();
    }
    private void initMain() {
        buildShell();
        mainReady = true;
        int wantTab = getIntent() != null ? getIntent().getIntExtra("tab", -1) : -1;
        showTab(wantTab >= 0 && wantTab <= 3 ? wantTab : 0);
        startMonitor(); syncFps();
        syncOverlayFromPref();
    }
    /** Starts the overlay when the global switch says on and permission is
     *  granted — also after returning from the system permission screen. */
    private void syncOverlayFromPref() {
        if (sp != null && sp.getBoolean("overlay_on", false)
                && Settings.canDrawOverlays(this) && !OverlayService.running) {
            OverlayService.start(this);
        }
    }
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (mainReady) {
            // Back in the app with no overlay monitoring = game session over:
            // restore profile DND/brightness instead of leaving them applied.
            if (!OverlayService.running && GameProfile.activePkg(sp) != null) {
                GameProfile.restoreSession(this, sp);
                sp.edit().putBoolean("overlay_hidden_session", false).apply();
            }
            syncOverlayFromPref();
            startMonitor(); syncFps();
            if (gyroScreenActive) registerGyro();
            if (settingsDirtyOnResume && tab == 3) { settingsDirtyOnResume = false; showTab(3); }
            else settingsDirtyOnResume = false;
        }
    }
    @Override protected void onPause() {
        resumed = false;
        stopFps();
        unregisterGyro();
        super.onPause();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (mainReady && intent != null) {
            int wantTab = intent.getIntExtra("tab", -1);
            if (wantTab >= 0 && wantTab <= 3) showTab(wantTab);
        }
    }
    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
    // FEATURE_ANIMATED_SPLASH + FEATURE_PORTAL_SPLASH: loading scene
    // "Portal Ring" (Scene 3 picked by the user from five animated options):
    // big gradient X in front, GAME / SPACE behind it, rotating blue portal
    // ring with flame tongues, blue-black flames and orbiting embers — all
    // drawn natively with SplashView. The old neural-brain image is deleted.
    private static boolean splashShown = false;
    private boolean splashDone = false;
    private SplashView splashView;
    private void showSplash() {
        splashView = new SplashView(this);
        splashView.setOnClickListener(v -> finishSplash());
        setContentView(splashView);
        final java.util.Random srnd = new java.util.Random();
        final int[] prog = {0};
        // ~2.8s pacing like the approved preview: quick climb, slow tail
        // after 85%, then a short hold on 100%. Tap anywhere to skip.
        handler.postDelayed(new Runnable() { @Override public void run() {
            if (splashDone || !alive) return;
            int inc = prog[0] > 85 ? 1 : (srnd.nextInt(10) < 7 ? 3 : 4);
            prog[0] = Math.min(100, prog[0] + inc);
            if (splashView != null) splashView.setProgress(prog[0]);
            if (prog[0] >= 100) handler.postDelayed(() -> finishSplash(), 500);
            else handler.postDelayed(this, 55);
        }}, 55);
    }
    private void finishSplash() {
        if (splashDone) return;
        splashDone = true; splashShown = true;
        if (splashView != null) splashView.stop();
        initMain();
    }
    @Override public void onBackPressed() {
        if (gyroScreenActive) {
            gyroScreenActive = false; unregisterGyro();
            gyroViewRef = null; gyroVals = null;
            if (root != null) { setContentView(root); return; }
        }
        if (deadView != null) {
            deadView = null;
            if (root != null) { setContentView(root); return; }
        }
        super.onBackPressed();
    }
    @Override protected void onDestroy() { alive = false; handler.removeCallbacksAndMessages(null);
        unregisterGyro();
        super.onDestroy(); }

    private void buildShell() {
        // FEATURE_PRO_UI_V220: professional shell — logo mark + title block
        // header, airy content column, floating pill bottom navigation.
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        LinearLayout head = new LinearLayout(this); head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(Ui.headerBg(this));
        head.setPadding(Ui.dp(this,20), Ui.dp(this,20), Ui.dp(this,20), Ui.dp(this,18));
        LinearLayout titleRow = new LinearLayout(this); titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        // FEATURE_HEADER_FIRE_FX_V260: animated red-black fire X logo,
        // gaming-styled name, fire + rotating wheel strip under the name.
        HeaderFx.LogoView logo = new HeaderFx.LogoView(this);
        if (Build.VERSION.SDK_INT >= 21) logo.setElevation(Ui.dp(this, 8));
        logo.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this,58), Ui.dp(this,58)));
        titleRow.addView(logo);
        LinearLayout titleCol = new LinearLayout(this); titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tcp = new LinearLayout.LayoutParams(0, -2, 1f);
        tcp.setMargins(Ui.dp(this,14), 0, 0, 0); titleCol.setLayoutParams(tcp);
        TextView appTitle = new TextView(this);
        android.text.SpannableStringBuilder titleSb = new android.text.SpannableStringBuilder();
        titleSb.append("GAME");
        titleSb.setSpan(new android.text.style.ForegroundColorSpan(android.graphics.Color.WHITE),
            0, 4, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int sp0 = titleSb.length(); titleSb.append("SPACE");
        titleSb.setSpan(new android.text.style.ForegroundColorSpan(Ui.ACCENT),
            sp0, titleSb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int x0 = titleSb.length(); titleSb.append("X");
        titleSb.setSpan(new android.text.style.ForegroundColorSpan(android.graphics.Color.rgb(255, 64, 28)),
            x0, titleSb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        titleSb.setSpan(new android.text.style.RelativeSizeSpan(1.22f),
            x0, titleSb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        appTitle.setText(titleSb);
        appTitle.setTextSize(24);
        appTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        appTitle.setLetterSpacing(0.04f);
        appTitle.setShadowLayer(6f, 0, 2f, android.graphics.Color.argb(160, 255, 60, 10));
        titleCol.addView(appTitle);
        titleCol.addView(Ui.tv(this, "Game Space untuk semua HP Android  •  by Ooblek", 11.5f, Ui.MUTED, false));
        titleRow.addView(titleCol);
        head.addView(titleRow);
        head.addView(Ui.pill(this, Build.MANUFACTURER + " " + Build.MODEL + "  •  Android " + Build.VERSION.RELEASE));
        root.addView(head);
        View headLine = new View(this);
        headLine.setBackground(new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{ android.graphics.Color.TRANSPARENT, Ui.ACCENT, android.graphics.Color.TRANSPARENT }));
        headLine.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(this,2)));
        root.addView(headLine);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this,16), Ui.dp(this,14), Ui.dp(this,16), Ui.dp(this,22));
        sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        // Floating pill navigation
        LinearLayout navWrap = new LinearLayout(this);
        navWrap.setPadding(Ui.dp(this,14), Ui.dp(this,6), Ui.dp(this,14), Ui.dp(this,14));
        navWrap.setBackgroundColor(Ui.BG);
        LinearLayout nav = new LinearLayout(this);
        android.graphics.drawable.GradientDrawable navBg =
            new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{ android.graphics.Color.rgb(16, 32, 62), android.graphics.Color.rgb(9, 18, 40) });
        navBg.setCornerRadius(Ui.dp(this, 26));
        navBg.setStroke(1, android.graphics.Color.argb(150, 52, 92, 158));
        nav.setBackground(navBg);
        if (Build.VERSION.SDK_INT >= 21) nav.setElevation(Ui.dp(this, 10));
        nav.setPadding(Ui.dp(this,6), Ui.dp(this,6), Ui.dp(this,6), Ui.dp(this,6));
        // FEATURE_FOUR_TABS_V290: Mode tab removed by user order; PUBG
        // tools live inside Tools, settings is tab 3.
        String[] labels = {"◈ Dash", "🎮 " + Lang.t(this, "nav_game"), "🧰 " + Lang.t(this, "nav_tools"),
            "⚙ " + Lang.t(this, "nav_settings")};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i; Button nb = new Button(this);
            nb.setText(labels[i]); nb.setTextSize(11.5f); nb.setAllCaps(false);
            nb.setSingleLine(true);
            nb.setMinHeight(Ui.dp(this, 52));
            nb.setPadding(Ui.dp(this,2), Ui.dp(this,8), Ui.dp(this,2), Ui.dp(this,8));
            nb.setOnClickListener(v -> showTab(idx));
            navBtns[i] = nb;
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) np.setMargins(Ui.dp(this,4), 0, 0, 0);
            nav.addView(nb, np);
        }
        navWrap.addView(nav, new LinearLayout.LayoutParams(-1, -2));
        root.addView(navWrap);
        setContentView(root);
        refreshNav();
    }
    private void refreshNav() {
        for (int i = 0; i < navBtns.length; i++) {
            if (navBtns[i] == null) continue;
            if (i == tab) {
                android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{ Ui.ACCENT, Ui.BLUE });
                g.setCornerRadius(Ui.dp(this, 20));
                navBtns[i].setBackground(g);
                navBtns[i].setTextColor(android.graphics.Color.WHITE);
                navBtns[i].setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                if (Build.VERSION.SDK_INT >= 21) navBtns[i].setElevation(Ui.dp(this, 6));
            } else {
                navBtns[i].setBackground(Ui.bg(android.graphics.Color.TRANSPARENT, Ui.dp(this,20), 0));
                navBtns[i].setTextColor(Ui.MUTED);
                navBtns[i].setTypeface(android.graphics.Typeface.DEFAULT);
                if (Build.VERSION.SDK_INT >= 21) navBtns[i].setElevation(0);
            }
        }
    }
    private void showTab(int i) { tab = i; refreshNav(); content.removeAllViews();
        if (i == 0) tabDashboard(); else if (i == 1) tabGames(); else if (i == 2) tabTools(); else tabSettings();
        syncFps();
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
        // FEATURE_DASHBOARD_PRO_V230: hero ring + icon detail rows + RAM
        // status pill + LIVE indicator, one-tap adaptive boost card with
        // live recommendation, compact stat grid up top, then full-width
        // CPU/GPU trend cards with the big number in the header row.
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        // Reuse section title styling inside the weighted box.
        LinearLayout st = Ui.sectionTitle(this, Lang.t(this, "dashboard"));
        titleBox.addView(st);
        titleRow.addView(titleBox);
        content.addView(titleRow);

        LinearLayout hero = new LinearLayout(this); hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(Ui.heroBg(this));
        if (Build.VERSION.SDK_INT >= 21) hero.setElevation(Ui.dp(this, 8));
        hero.setPadding(Ui.dp(this,18), Ui.dp(this,16), Ui.dp(this,18), Ui.dp(this,16));
        LinearLayout.LayoutParams herp = new LinearLayout.LayoutParams(-1, -2);
        herp.setMargins(0, 0, 0, Ui.dp(this,14)); hero.setLayoutParams(herp);
        LinearLayout top = new LinearLayout(this); top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        ring = new RingView(this);
        ring.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this,148), Ui.dp(this,148)));
        top.addView(ring);
        LinearLayout detail = new LinearLayout(this); detail.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, -2, 1f);
        dlp.setMargins(Ui.dp(this,14), 0, 0, 0); detail.setLayoutParams(dlp);
        dashRam = detailRow(detail, "🧠", "RAM");
        dashFree = detailRow(detail, "🆓", "Bebas");
        dashVolt = detailRow(detail, "🔋", "Voltase");
        dashUp = detailRow(detail, "⏱", "Uptime");
        dashStatus = Ui.pill(this, "RAM …");
        detail.addView(dashStatus);
        top.addView(detail);
        hero.addView(top);
        // FEATURE_DASHBOARD_RINGS_V240: CPU + GPU + charging as professional
        // mini rings inside the RAM hero — one glance, no separate cards.
        View heroDiv = new View(this);
        heroDiv.setBackground(new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{ android.graphics.Color.TRANSPARENT,
                android.graphics.Color.argb(150, 0, 190, 255),
                android.graphics.Color.TRANSPARENT }));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(-1, Ui.dp(this,1));
        divLp.setMargins(0, Ui.dp(this,14), 0, Ui.dp(this,12));
        heroDiv.setLayoutParams(divLp);
        hero.addView(heroDiv);
        LinearLayout ringsRow = new LinearLayout(this);
        ringsRow.setOrientation(LinearLayout.HORIZONTAL);
        ringCpu = miniRing(ringsRow, "CPU");
        ringGpu = miniRing(ringsRow, "GPU");
        ringCharge = miniRing(ringsRow, "Battery");
        hero.addView(ringsRow);
        // FEATURE_DASHBOARD_RINGS2_V250: suhu + storage + sinyal also join
        // the RAM hero as rings — every live stat in one panel.
        LinearLayout ringsRow2 = new LinearLayout(this);
        ringsRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rr2 = new LinearLayout.LayoutParams(-1, -2);
        rr2.setMargins(0, Ui.dp(this,10), 0, 0); ringsRow2.setLayoutParams(rr2);
        ringTemp = miniRing(ringsRow2, "Suhu");
        ringStorage = miniRing(ringsRow2, "Storage");
        ringSignal = miniRing(ringsRow2, "Sinyal");
        hero.addView(ringsRow2);
        content.addView(hero);

        // One-tap adaptive boost straight from the dashboard.
        LinearLayout boostCard = Ui.card(this);
        boostCard.addView(Ui.cardHeader(this, "🚀 Boost Cepat — Mesin Adaptif"));
        dashBoostRec = Ui.tv(this, "…", 12.5f, Ui.ACCENT, true);
        boostCard.addView(dashBoostRec);
        dashBoostBtn = Ui.btn(this, "⚡ BOOST SEKARANG", true);
        dashBoostBtn.setOnClickListener(v -> dashBoost());
        boostCard.addView(dashBoostBtn);
        content.addView(boostCard);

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
        updateDashBoostRec();
    }
    /** Network label + ring percent for the Sinyal ring: WiFi link quality
     *  or mobile signal level when Android exposes it, else type only. */
    private String[] signalInfo() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return new String[]{"—", "0"};
            boolean wifi = false, mobile = false, connected = false;
            if (Build.VERSION.SDK_INT >= 23) {
                android.net.Network net = cm.getActiveNetwork();
                android.net.NetworkCapabilities caps =
                    net != null ? cm.getNetworkCapabilities(net) : null;
                if (caps != null) {
                    connected = caps.hasCapability(
                        android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
                    wifi = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI);
                    mobile = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR);
                }
            }
            if (!connected) {
                android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
                if (ni != null && ni.isConnected()) {
                    connected = true;
                    wifi = ni.getType() == ConnectivityManager.TYPE_WIFI;
                    mobile = ni.getType() == ConnectivityManager.TYPE_MOBILE;
                }
            }
            if (!connected && Build.VERSION.SDK_INT >= 23) {
                // Data may be off while the SIM still has signal: scan every
                // network for a cellular/wifi transport before saying Offline.
                try {
                    for (android.net.Network n : cm.getAllNetworks()) {
                        android.net.NetworkCapabilities c = cm.getNetworkCapabilities(n);
                        if (c == null) continue;
                        if (c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) {
                            connected = true; mobile = true; break;
                        }
                        if (c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) {
                            connected = true; wifi = true; break;
                        }
                    }
                } catch (Throwable ignored) {}
            }
            if (!connected) {
                // Last resort: telephony radio state (SIM signal, data off).
                try {
                    TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
                    if (tm != null && tm.getSimState() == TelephonyManager.SIM_STATE_READY) {
                        int type = tm.getDataNetworkType();
                        if (type == TelephonyManager.NETWORK_TYPE_UNKNOWN)
                            type = tm.getVoiceNetworkType();
                        if (type != TelephonyManager.NETWORK_TYPE_UNKNOWN) {
                            String lbl = type == TelephonyManager.NETWORK_TYPE_LTE ? "4G"
                                : type == TelephonyManager.NETWORK_TYPE_NR ? "5G"
                                : (type == TelephonyManager.NETWORK_TYPE_HSPAP
                                   || type == TelephonyManager.NETWORK_TYPE_HSPA
                                   || type == TelephonyManager.NETWORK_TYPE_UMTS) ? "3G"
                                : type == TelephonyManager.NETWORK_TYPE_EDGE
                                   || type == TelephonyManager.NETWORK_TYPE_GPRS ? "2G" : "Mobile";
                            int pct2 = 50;
                            if (Build.VERSION.SDK_INT >= 28) {
                                android.telephony.SignalStrength ss = tm.getSignalStrength();
                                if (ss != null) pct2 = Math.max(10, ss.getLevel() * 25);
                            }
                            return new String[]{lbl, String.valueOf(pct2)};
                        }
                    }
                } catch (Throwable ignored) {}
                return new String[]{Lang.tr(this, "Offline"), "0"};
            }
            if (wifi) {
                int pct = 75;
                try {
                    WifiManager wm = (WifiManager) getApplicationContext()
                        .getSystemService(WIFI_SERVICE);
                    int rssi = wm != null && wm.getConnectionInfo() != null
                        ? wm.getConnectionInfo().getRssi() : -100;
                    pct = Math.max(10, WifiManager.calculateSignalLevel(rssi, 5) * 25);
                } catch (Throwable ignored) {}
                return new String[]{"WiFi", String.valueOf(pct)};
            }
            String label = "Mobile";
            int pct = 60;
            try {
                TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
                if (tm != null) {
                    int type = tm.getDataNetworkType();
                    label = type == TelephonyManager.NETWORK_TYPE_LTE ? "4G"
                        : type == TelephonyManager.NETWORK_TYPE_NR ? "5G"
                        : (type == TelephonyManager.NETWORK_TYPE_HSPAP
                           || type == TelephonyManager.NETWORK_TYPE_HSPA
                           || type == TelephonyManager.NETWORK_TYPE_UMTS) ? "3G"
                        : type == TelephonyManager.NETWORK_TYPE_EDGE
                           || type == TelephonyManager.NETWORK_TYPE_GPRS ? "2G" : "Mobile";
                    if (Build.VERSION.SDK_INT >= 28) {
                        android.telephony.SignalStrength ss = tm.getSignalStrength();
                        if (ss != null) pct = Math.max(10, ss.getLevel() * 25);
                    }
                }
            } catch (Throwable ignored) {}
            return new String[]{label, String.valueOf(pct)};
        } catch (Throwable t) { return new String[]{"—", "0"}; }
    }
    /** Icon + label + value row inside the dashboard hero. Returns value view. */
    private TextView detailRow(LinearLayout parent, String icon, String label) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, Ui.dp(this,3), 0, Ui.dp(this,3)); r.setLayoutParams(rp);
        TextView ic = Ui.tv(this, icon, 14, Ui.INK, false);
        ic.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this,30), -2));
        r.addView(ic);
        TextView lab = Ui.tv(this, label, 12.5f, Ui.MUTED, false);
        lab.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this,62), -2));
        r.addView(lab);
        TextView val = Ui.tv(this, "…", 13.5f, Ui.INK, true);
        val.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(val);
        parent.addView(r);
        return val;
    }
    /** Mini ring column inside the hero: ring + caption under it. */
    private RingView miniRing(LinearLayout parent, String caption) {
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        RingView r = new RingView(this);
        r.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this,96), Ui.dp(this,96)));
        col.addView(r);
        TextView cap = Ui.tv(this, caption, 12.5f, Ui.MUTED, true);
        cap.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.setMargins(0, Ui.dp(this,4), 0, 0); cap.setLayoutParams(clp);
        col.addView(cap);
        parent.addView(col);
        return r;
    }
    private void updateDashBoostRec() {
        if (dashBoostRec == null) return;
        try {
            PerformanceEngine.Snapshot snap = PerformanceEngine.snapshot(this);
            StringBuilder sb = new StringBuilder();
            sb.append(Lang.tr(this, "Rekomendasi sekarang: "))
              .append(Lang.t(this, PerformanceEngine.modeNameKey(snap.recommendedMode)))
              .append(Lang.tr(this, " • RAM bebas ")).append(snap.availPct).append("%");
            if (snap.tempC > 0) sb.append(Lang.tr(this, " • suhu "))
                .append(String.format(Locale.US, "%.1f", snap.tempC)).append("°C");
            if (snap.batteryPct >= 0) sb.append(Lang.tr(this, " • baterai "))
                .append(snap.batteryPct).append("%");
            sb.append(" • ").append(Lang.tr(this, reasonText(snap.reason)));
            dashBoostRec.setText(sb.toString());
        } catch (Throwable ignored) {}
    }
    private void dashBoost() {
        try {
            if (dashBoostBtn != null) {
                dashBoostBtn.setEnabled(false);
                dashBoostBtn.setText(Lang.tr(this, "BOOST BERJALAN…"));
            }
            PerformanceEngine.boostAsync(this, PerformanceEngine.MODE_ADAPTIVE,
                PerformanceEngine.TRIGGER_MANUAL, null, result -> {
                    try {
                        toast(result.skipped ? "Boost dilewati — RAM masih sehat"
                            : "Boost selesai: " + result.requestedStops
                              + " aplikasi diminta berhenti");
                        updateDashBoostRec();
                        updateDashboard();
                    } catch (Throwable ignored) {
                    } finally {
                        if (dashBoostBtn != null) {
                            dashBoostBtn.setEnabled(true);
                            dashBoostBtn.setText(Lang.tr(this, "⚡ BOOST SEKARANG"));
                        }
                    }
                });
        } catch (Throwable t) {
            if (dashBoostBtn != null) {
                dashBoostBtn.setEnabled(true);
                dashBoostBtn.setText(Lang.tr(this, "⚡ BOOST SEKARANG"));
            }
            toast("Boost dilewati: " + t.getClass().getSimpleName());
        }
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
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        float ramPct = (mi.totalMem - mi.availMem) * 100f / Math.max(1, mi.totalMem);
        // Session history samples on every tab, not only while Dashboard is
        // open — otherwise the Tools chart stayed empty forever.
        float[] bat = batteryInfo();
        ChartView.addGlobalSample(ramPct, bat[1]);
        if (chart != null && tab == 2) chart.invalidate();
        if (tab != 0 || ring == null) return;
        ring.setData(ramPct, String.format(Locale.US, "%.0f%%", ramPct), "RAM terpakai");
        StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
        long totalS = sf.getTotalBytes(), freeS = sf.getAvailableBytes();
        String charge = bat[3] == BatteryManager.BATTERY_STATUS_CHARGING ? "mengisi" : bat[3] == BatteryManager.BATTERY_STATUS_FULL ? "penuh" : "tidak mengisi";
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm != null ? cm.getActiveNetworkInfo() : null;
        String net = ni == null ? "offline" : ni.getTypeName();
        long up = SystemClock.elapsedRealtime(); String uptime = String.format(Locale.US, "%d jam %d mnt", TimeUnit.MILLISECONDS.toHours(up), TimeUnit.MILLISECONDS.toMinutes(up) % 60);
        int threshold = PerformanceEngine.safeInt(sp, "temp_warn", 42);
        String warn = bat[1] >= threshold ? "\n⚠ " + Lang.tr(MainActivity.this, "Suhu melewati ambang") + " " + threshold + "°C!" : "";
        if (dashRam != null) dashRam.setText(fmtMB(mi.totalMem - mi.availMem) + " / " + fmtMB(mi.totalMem));
        if (dashFree != null) dashFree.setText(fmtMB(mi.availMem)
            + " (" + Math.round(mi.availMem * 100f / Math.max(1, mi.totalMem)) + "%)");
        if (dashVolt != null) dashVolt.setText(String.format(Locale.US, "%.2f", bat[2])
            + " V (" + Lang.tr(MainActivity.this, charge) + ")");
        if (dashUp != null) dashUp.setText(uptime + warn);
        if (dashStatus != null) {
            float freePct = mi.availMem * 100f / Math.max(1, mi.totalMem);
            String st = freePct >= 30 ? "● RAM Sehat"
                : freePct >= 18 ? "● RAM Mulai Tertekan" : "● RAM Tertekan — Boost Disarankan";
            dashStatus.setText(Lang.tr(MainActivity.this, st));
            dashStatus.setTextColor(freePct >= 30 ? Ui.GREEN
                : freePct >= 18 ? android.graphics.Color.rgb(250, 204, 21) : Ui.RED);
        }
        updateDashBoostRec();
        // FEATURE_DASHBOARD_RINGS2_V250 feed: suhu / storage / sinyal rings.
        if (ringTemp != null) {
            ringTemp.setData(Math.max(0f, Math.min(100f, bat[1] / 60f * 100f)),
                String.format(Locale.US, "%.1f°", bat[1]), Lang.tr(MainActivity.this, "Suhu"));
        }
        if (ringStorage != null) {
            ringStorage.setData(freeS * 100f / Math.max(1, totalS),
                String.format(Locale.US, "%.1fGB", freeS / 1073741824.0),
                Lang.tr(MainActivity.this, "Storage"));
        }
        if (ringSignal != null) {
            String[] sig = signalInfo();
            float pctSig = 0f;
            try { pctSig = Float.parseFloat(sig[1]); } catch (Throwable ignored) {}
            ringSignal.setData(pctSig, sig[0], Lang.tr(MainActivity.this, "Sinyal"));
        }
        // FEATURE_DASHBOARD_RINGS_V240: CPU/GPU/Cas mini rings in the hero.
        float cpuU = cpuUsage();
        float gpuU = gpuUsage();
        if (ringCpu != null) {
            if (cpuU >= 0) ringCpu.setData(cpuU, Math.round(cpuU) + "%", "CPU");
            else ringCpu.setData(0, "—", "CPU");
        }
        if (ringGpu != null) {
            if (gpuU >= 0) ringGpu.setData(gpuU, Math.round(gpuU) + "%", "GPU");
            else ringGpu.setData(0, "—", "GPU");
        }
        if (ringCharge != null) {
            try {
                BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
                // FEATURE_WATT_UNIT_FIX_V272: some Samsung firmware reports
                // CURRENT_NOW in mA instead of uA (proven 0.0W on M32 while
                // charging). Normalize by magnitude; fall back to average.
                long curRaw = bm != null ? bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) : Long.MIN_VALUE;
                if ((curRaw == Long.MIN_VALUE || curRaw == 0) && bm != null) {
                    long avg = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
                    if (avg != Long.MIN_VALUE && avg != 0) curRaw = avg;
                }
                double curA = 0;
                if (curRaw != Long.MIN_VALUE && curRaw != 0) {
                    double absRaw = Math.abs((double) curRaw);
                    curA = absRaw >= 20000 ? absRaw / 1_000_000.0 : absRaw / 1000.0;
                }
                long curUa = curA > 0 ? 1 : 0;
                boolean charging = bat[3] == BatteryManager.BATTERY_STATUS_CHARGING;
                boolean full = bat[3] == BatteryManager.BATTERY_STATUS_FULL;
                float battPct = Math.max(0f, Math.min(100f, bat[0]));
                if (full) {
                    ringCharge.setData(100, "100%", Lang.tr(MainActivity.this, "Penuh"));
                } else if (charging && curUa != 0 && curA * bat[2] >= 0.05) {
                    double watts = curA * bat[2];
                    ringCharge.setData(battPct,
                        String.format(Locale.US, "%.1fW", watts),
                        Lang.tr(MainActivity.this, "Mengecas"));
                } else if (charging) {
                    ringCharge.setData(battPct, Math.round(battPct) + "%",
                        Lang.tr(MainActivity.this, "Mengecas"));
                } else {
                    ringCharge.setData(battPct, Math.round(battPct) + "%",
                        Lang.tr(MainActivity.this, "Battery"));
                }
            } catch (Throwable t) {
                ringCharge.setData(0, "—", Lang.tr(MainActivity.this, "Battery"));
            }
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
    private static long[] cpuMaxFreqCache;
    private float cpuFreqUsage() {
        int cores = Runtime.getRuntime().availableProcessors();
        if (cpuMaxFreqCache == null || cpuMaxFreqCache.length != cores) {
            cpuMaxFreqCache = new long[cores];
            for (int i = 0; i < cores; i++) {
                cpuMaxFreqCache[i] = readLongFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            }
        }
        float sum = 0; int n = 0;
        for (int i = 0; i < cores; i++) {
            try {
                long cur = readLongFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq");
                long max = cpuMaxFreqCache[i];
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
        if (monitorRunning || !resumed) return;
        monitorRunning = true;
        handler.postDelayed(new Runnable() { @Override public void run() {
            if (!alive || !resumed) { monitorRunning = false; return; }
            updateDashboard();
            handler.postDelayed(this, clampInt(PerformanceEngine.safeInt(sp, "monitor_interval", 2), 1, 10) * 1000L);
        }}, 2000);
    }
    /** FPS counter only runs while the Tools tab (its only display) is
     *  visible and the activity is resumed — no perpetual frame callback. */
    private void syncFps() {
        if (resumed && tab == 2) startFps(); else stopFps();
    }
    private void startFps() {
        if (fpsRunning) return;
        fpsRunning = true; frames = 0; fpsStart = 0;
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long t) {
                if (!alive || !fpsRunning) return;
                frames++;
                if (fpsStart == 0) fpsStart = t;
                if (t - fpsStart >= 1_000_000_000L) {
                    if (fpsText != null && tab == 2) fpsText.setText(Lang.tr(MainActivity.this, "FPS render aplikasi ini: ") + frames + " fps");
                    frames = 0; fpsStart = t;
                }
                if (fpsRunning) Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }
    private void stopFps() { fpsRunning = false; }

    // ---------- GAME LIBRARY ----------
    private void scanGames() { scanGames(false); }
    /** Cached scan: listing every installed app + resolving labels is the
     *  most expensive thing the Game tab does, so repeat visits within
     *  30 s reuse it. Manual add/remove forces a fresh scan. Labels are
     *  resolved once here instead of inside the sort comparator and on
     *  every search keystroke. */
    private void scanGames(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && !games.isEmpty() && now - lastGameScanAt < 30_000L) return;
        lastGameScanAt = now;
        PackageManager pm = getPackageManager();
        LinkedHashMap<String, ApplicationInfo> byPkg = new LinkedHashMap<>();
        Set<String> manual = PerformanceEngine.safeStringSet(sp, "manual_games");
        // Samsung game tools (Perf Z, Game Tools, Game Home) are NOT games —
        // never list them, even if they declare the GAME category.
        java.util.Set<String> excluded = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.samsung.android.perf_z", "com.samsung.android.game.gametools",
            "com.samsung.android.game.gamehome", getPackageName()));
        // (a) category GAME — only apps that can actually be launched count
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (excluded.contains(ai.packageName)) continue;
            if (ai.category == ApplicationInfo.CATEGORY_GAME && pm.getLaunchIntentForPackage(ai.packageName) != null) byPkg.put(ai.packageName, ai);
        }
        // (b) known popular games + (c) manual list — installed AND launchable.
        // A package without a launcher entry used to enter the list and then
        // fail on MAIN; it is excluded here instead.
        java.util.ArrayList<String> extra = new java.util.ArrayList<>();
        for (String pkg : KNOWN_GAMES) extra.add(pkg);
        extra.addAll(manual);
        for (String pkg : extra) {
            if (byPkg.containsKey(pkg) || excluded.contains(pkg)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                if (pm.getLaunchIntentForPackage(pkg) != null) byPkg.put(pkg, ai);
            } catch (Exception ignored) {}
        }
        games.clear(); games.addAll(byPkg.values());
        gameLabels.clear();
        for (ApplicationInfo ai : games) {
            gameLabels.put(ai.packageName, String.valueOf(pm.getApplicationLabel(ai)));
        }
        Collections.sort(games, (a, b2) -> gameLabels.getOrDefault(a.packageName, a.packageName)
            .compareToIgnoreCase(gameLabels.getOrDefault(b2.packageName, b2.packageName)));
        // Persist the known-game set so the overlay recognises a game in
        // the foreground on its own (auto-boost + profile session).
        Set<String> kg = new HashSet<>(); for (ApplicationInfo ai : games) kg.add(ai.packageName);
        sp.edit().putStringSet("known_games", kg).apply();
        if (selectedPkg != null && !byPkg.containsKey(selectedPkg)) {
            selectedPkg = null; selectedLabel = null;
        }
    }
    private void tabGames() {
        title(Lang.t(this, "library"));
        EditText search = new EditText(this); search.setHint("🔎 Cari game... (langsung tersaring saat mengetik)"); search.setTextColor(Ui.INK); search.setHintTextColor(Ui.MUTED);
        search.setBackground(Ui.inputBg(this));
        search.setPadding(Ui.dp(this,16), Ui.dp(this,14), Ui.dp(this,16), Ui.dp(this,14));
        search.setSingleLine(true);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, -2);
        searchLp.setMargins(0, 0, 0, Ui.dp(this,12)); search.setLayoutParams(searchLp);
        search.setText(gameQuery);
        content.addView(search);
        gameListBox = new LinearLayout(this); gameListBox.setOrientation(LinearLayout.VERTICAL); content.addView(gameListBox);
        gameActionPanel = new LinearLayout(this); gameActionPanel.setOrientation(LinearLayout.VERTICAL); content.addView(gameActionPanel);
        // FEATURE_LIVE_SEARCH: live filter via TextWatcher, no "Cari" button anymore
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                gameQuery = s.toString().toLowerCase(Locale.US).trim();
                if (pendingSearchRender != null) handler.removeCallbacks(pendingSearchRender);
                pendingSearchRender = () -> renderGames();
                handler.postDelayed(pendingSearchRender, 120);
            }
            public void afterTextChanged(Editable s) {}
        });
        LinearLayout addCard = Ui.card(this); addCard.addView(Ui.cardHeader(this, "Tambah Manual"));
        EditText addBox = new EditText(this); addBox.setHint("Package name (cth com.contoh.game)"); addBox.setTextColor(Ui.INK); addBox.setHintTextColor(Ui.MUTED);
        addBox.setBackground(Ui.inputBg(this));
        addBox.setPadding(Ui.dp(this,16), Ui.dp(this,13), Ui.dp(this,16), Ui.dp(this,13));
        addBox.setSingleLine(true);
        addCard.addView(addBox);
        Button add = Ui.btnSmall(this, "Tambah Game Manual");
        add.setOnClickListener(v -> {
            String pkg = addBox.getText().toString().trim(); if (pkg.isEmpty()) return;
            try {
                getPackageManager().getApplicationInfo(pkg, 0);
                if (getPackageManager().getLaunchIntentForPackage(pkg) == null) {
                    toast("Paket itu tidak punya launcher, tidak bisa dimainkan dari sini: " + pkg);
                    return;
                }
                Set<String> m = new HashSet<>(PerformanceEngine.safeStringSet(sp, "manual_games")); m.add(pkg);
                sp.edit().putStringSet("manual_games", m).apply(); scanGames(true); renderGames(); renderActionPanel(); toast("Ditambahkan: " + pkg);
            } catch (Exception e) { toast("Paket tidak ditemukan: " + pkg); }
        });
        addCard.addView(add); content.addView(addCard);
        scanGames(); renderGames(); renderActionPanel();
    }
    private void renderGames() {
        if (gameListBox == null) return;
        gameListBox.removeAllViews(); PackageManager pm = getPackageManager(); int shown = 0;
        for (ApplicationInfo ai : games) {
            String label = gameLabels.getOrDefault(ai.packageName, ai.packageName);
            if (!gameQuery.isEmpty() && !label.toLowerCase(Locale.US).contains(gameQuery) && !ai.packageName.toLowerCase(Locale.US).contains(gameQuery)) continue;
            shown++;
            final String pkg = ai.packageName; final String lbl = label;
            boolean sel = pkg.equals(selectedPkg);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackground(sel ? Ui.bgStroke(Ui.CARD2, 22, Ui.ACCENT, 2, this) : Ui.cardBg(this));
            if (Build.VERSION.SDK_INT >= 21) row.setElevation(Ui.dp(this, sel ? 8 : 4));
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(this,14), Ui.dp(this,12), Ui.dp(this,14), Ui.dp(this,12));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2); rp.setMargins(0, 0, 0, Ui.dp(this, 10)); row.setLayoutParams(rp);
            ImageView iv = new ImageView(this); try { iv.setImageDrawable(pm.getApplicationIcon(ai)); } catch (Exception ignored) {}
            iv.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this,50), Ui.dp(this,50))); row.addView(iv);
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
        if (selectedPkg != null && getPackageManager().getLaunchIntentForPackage(selectedPkg) == null) {
            selectedPkg = null; selectedLabel = null;
        }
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
        // Validate first: a package without a launcher must not trigger
        // boost/profile side effects and then fail to open.
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null) { toast("Game tidak punya launcher: " + pkg); return; }
        String lbl = gameLabels.getOrDefault(pkg, pkg);
        if (lbl.equals(pkg)) {
            try { lbl = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))); } catch (Exception ignored) {}
        }
        sp.edit().putString("session_pkg", pkg).putString("session_label", lbl).apply();
        // Per-game profile session: Auto-DND + explicit brightness, with
        // previous system values restored when the game session ends.
        int warn = GameProfile.applySession(this, sp, pkg);
        if ((warn & GameProfile.WARN_DND_PERMISSION) != 0) {
            toast("Auto-DND profil belum punya akses — berikan di Setelan > Pusat Izin");
        } else if ((warn & GameProfile.WARN_BRIGHT_PERMISSION) != 0) {
            toast("Kecerahan khusus profil belum punya izin Ubah setelan sistem");
        }
        if (GameProfile.overlayEnabled(sp, pkg)) {
            sp.edit().putBoolean("overlay_hidden_session", false).apply();
            if (Settings.canDrawOverlays(this)) OverlayService.start(this);
            else toast("Overlay profil game nyala, tapi izin overlay belum diberikan");
        } else {
            // Profile says no visible overlay for this game: hide the chip
            // but keep the service monitoring, so Auto-DND/brightness stay
            // applied during play and restore when the game ends. Stopping
            // the service here used to restore them instantly.
            sp.edit().putBoolean("overlay_hidden_session", true).apply();
            if (!OverlayService.running && Settings.canDrawOverlays(this)
                    && (GameProfile.dndEnabled(sp, pkg) || GameProfile.brightnessEnabled(sp, pkg))) {
                OverlayService.start(this);
            }
        }
        if (sp.getBoolean("auto_boost", false)) {
            PerformanceEngine.boostAsync(this, GameProfile.effectiveMode(sp, pkg),
                PerformanceEngine.TRIGGER_LAUNCH, pkg, null);
        }
        try {
            startActivity(li);
        } catch (Exception e) {
            GameProfile.restoreSession(this, sp);
            toast("Game tidak bisa dibuka: " + pkg);
        }
    }
    private void showGameProfile(String pkg, String label) {
        // FEATURE_PROFILE_DIALOG_FIX + v2.0.3: the dialog now shows the
        // EFFECTIVE profile (global fallback included), every control is
        // really applied at launch/foreground, brightness is opt-in, and
        // the whole dialog scrolls on short/landscape screens.
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.bg(Ui.CARD, Ui.dp(this, 20), 1));
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 14));
        box.addView(Ui.tv(this, "Profil Game", 11, Ui.ACCENT, true));
        box.addView(Ui.tv(this, label, 19, Ui.INK, true));
        box.addView(Ui.tv(this, pkg, 11, Ui.MUTED, false));
        final TextView summary = Ui.tv(this, "", 12, Ui.ACCENT, false);
        box.addView(summary);
        final Runnable[] renderSummary = new Runnable[1];
        renderSummary[0] = () -> {
            int stored = GameProfile.storedLevel(sp, pkg);
            String levelName = Lang.t(this, PerformanceEngine.modeNameKey(GameProfile.effectiveMode(sp, pkg)));
            if (stored == GameProfile.LEVEL_GLOBAL) {
                levelName = Lang.tr(this, "Ikuti Global") + " (" + levelName + ")";
            }
            String bright = GameProfile.brightnessEnabled(sp, pkg)
                ? Lang.tr(this, "Kecerahan: ") + GameProfile.brightnessValue(sp, pkg) + " / 255"
                : Lang.tr(this, "kecerahan mengikuti sistem");
            summary.setText(Lang.tr(this, "Efektif saat main: ") + levelName
                + " • " + Lang.tr(this, GameProfile.overlayEnabled(sp, pkg) ? "overlay nyala" : "overlay mati")
                + " • DND " + Lang.tr(this, GameProfile.dndEnabled(sp, pkg) ? "nyala" : "mati")
                + " • " + bright);
        };
        Ui.gap(box, this, 10);
        box.addView(Ui.tv(this, "Level performa:", 12, Ui.MUTED, true));
        String[] levels = {"Ikuti Global", "Hemat", "Seimbang", "Gaming", "Ultra"};
        LinearLayout grid = new LinearLayout(this); grid.setOrientation(LinearLayout.VERTICAL); box.addView(grid);
        final Runnable[] renderChips = new Runnable[1];
        renderChips[0] = () -> {
            grid.removeAllViews();
            int cur = GameProfile.storedLevel(sp, pkg) + 1; // -1 global -> chip 0
            grid.addView(Ui.chipGrid(this, levels, cur, idx -> {
                if (idx == 0) sp.edit().remove("profile_" + pkg + "_level").apply();
                else sp.edit().putInt("profile_" + pkg + "_level", idx - 1).apply();
                renderChips[0].run(); renderSummary[0].run();
            }));
        };
        renderChips[0].run();
        box.addView(Ui.tv(this, "Level ini dipakai Auto-boost sebelum meluncurkan game dan boost otomatis saat game terdeteksi. 'Ikuti Global' memakai level boost di tab Tools / profil global.", 11, Ui.MUTED, false));
        Ui.gap(box, this, 4);
        Switch dnd = themedSwitch("Auto-DND saat game ini dimainkan", GameProfile.dndEnabled(sp, pkg));
        dnd.setOnCheckedChangeListener((bv, on) -> {
            sp.edit().putBoolean("profile_" + pkg + "_dnd", on).apply();
            if (on) {
                android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm == null || !nm.isNotificationPolicyAccessGranted()) {
                    toast("Auto-DND perlu Akses Kebijakan Notifikasi — ada di Setelan > Pusat Izin");
                }
            }
            renderSummary[0].run();
        });
        box.addView(dnd);
        final int[] brightVal = {GameProfile.brightnessValue(sp, pkg)};
        final TextView brightLabel = Ui.tv(this, "Kecerahan: " + brightVal[0] + " / 255", 12, Ui.MUTED, false);
        SeekBar bright = new SeekBar(this); bright.setMax(245);
        bright.setProgress(brightVal[0] - 10);
        bright.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        bright.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        bright.setEnabled(GameProfile.brightnessEnabled(sp, pkg));
        bright.setAlpha(bright.isEnabled() ? 1f : 0.35f);
        Switch brightSw = themedSwitch("Pakai kecerahan khusus game ini", GameProfile.brightnessEnabled(sp, pkg));
        brightSw.setOnCheckedChangeListener((bv, on) -> {
            if (on) {
                sp.edit().putInt("profile_" + pkg + "_bright", brightVal[0]).apply();
                if (!Settings.System.canWrite(this)) {
                    toast("Kecerahan khusus perlu izin Ubah setelan sistem — ada di Setelan > Pusat Izin");
                }
            } else {
                sp.edit().remove("profile_" + pkg + "_bright").apply();
            }
            bright.setEnabled(on);
            bright.setAlpha(on ? 1f : 0.35f);
            renderSummary[0].run();
        });
        box.addView(brightSw);
        box.addView(brightLabel);
        bright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                brightVal[0] = v + 10;
                brightLabel.setText(Lang.tr(MainActivity.this, "Kecerahan: ") + brightVal[0] + " / 255");
                if (u && brightSw.isChecked()) sp.edit().putInt("profile_" + pkg + "_bright", brightVal[0]).apply();
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { renderSummary[0].run(); } });
        box.addView(bright);
        Switch ov = themedSwitch("Overlay aktif untuk game ini", GameProfile.overlayEnabled(sp, pkg));
        ov.setOnCheckedChangeListener((bv, on) -> {
            sp.edit().putBoolean("profile_" + pkg + "_overlay", on).apply();
            renderSummary[0].run();
        });
        box.addView(ov);
        box.addView(Ui.tv(this, "Tanpa diubah, overlay mengikuti saklar global di Setelan. DND dan kecerahan khusus dipulihkan ke nilai sebelumnya saat sesi game berakhir.", 11, Ui.MUTED, false));
        renderSummary[0].run();
        Ui.gap(box, this, 8);
        final AlertDialog[] dlg = new AlertDialog[1];
        Button play = Ui.btn(this, "▶  Main Sekarang", true);
        play.setOnClickListener(v -> { if (dlg[0] != null) dlg[0].dismiss(); launchGame(pkg); });
        box.addView(play);
        Button reset = Ui.btnSmall(this, "Reset Profil Game");
        reset.setOnClickListener(v -> {
            GameProfile.clearProfile(sp, pkg);
            if (pkg.equals(GameProfile.activePkg(sp))) GameProfile.restoreSession(this, sp);
            toast("Profil game direset ke mengikuti global");
            if (dlg[0] != null) dlg[0].dismiss();
            showGameProfile(pkg, label);
        });
        box.addView(reset);
        if (PerformanceEngine.safeStringSet(sp, "manual_games").contains(pkg)) {
            Button rm = Ui.btn(this, "Hapus dari Daftar Manual", false);
            rm.setOnClickListener(v -> { Set<String> m = new HashSet<>(PerformanceEngine.safeStringSet(sp, "manual_games")); m.remove(pkg); sp.edit().putStringSet("manual_games", m).apply();
                if (pkg.equals(selectedPkg)) { selectedPkg = null; selectedLabel = null; }
                scanGames(true); renderGames(); renderActionPanel();
                toast("Dihapus dari daftar manual");
                if (dlg[0] != null) dlg[0].dismiss(); });
            box.addView(rm);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box, new FrameLayout.LayoutParams(-1, -2));
        dlg[0] = new AlertDialog.Builder(this).setView(scroll).setPositiveButton("Tutup", null).show();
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
        Ui.styleSwitch(this, s);
        s.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        return s;
    }

    // ---------- BOOST ----------
    /** FEATURE_BOOST_IN_TOOLS: System Boost lives as a card in the Tools tab
     *  (the separate Boost tab was removed on the user order). */
    private void buildBoostCard() {
        LinearLayout card = Ui.card(this); card.addView(Ui.cardHeader(this, "🚀 System Boost — Mesin Adaptif"));
        content.addView(card);
        card.addView(Ui.tv(this, "Cara resmi Android tanpa root: menutup proses latar aplikasi lain, trim memory, dan membersihkan cache aplikasi ini, dan tidak meng-overclock CPU/GPU.", 11, Ui.MUTED, false));
        card.addView(Ui.tv(this, "Mesin Adaptif membaca tekanan RAM, suhu, baterai, aplikasi yang baru dipakai, dan hasil boost terakhir. Keyboard, launcher, aksesibilitas, SMS/telepon bawaan, dan game yang sedang dibuka dilindungi.", 11, Ui.MUTED, false));
        boostRecommend = Ui.tv(this, "", 12, Ui.ACCENT, true); card.addView(boostRecommend);
        updateBoostRecommendation();
        card.addView(Ui.tv(this, "Pilih level boost:", 13, Ui.INK, true));
        boostChipRow = new LinearLayout(this); boostChipRow.setOrientation(LinearLayout.VERTICAL); card.addView(boostChipRow);
        boostDesc = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(boostDesc);
        renderBoostChips();
        boostButton = Ui.btn(this, Lang.t(this, "boost_now"), true);
        boostButton.setOnClickListener(v -> doBoost(boostSel, boostLog));
        card.addView(boostButton);
        String last = lastBoostSummary();
        boostLog = Ui.tv(this, last != null ? last : "Hasil boost akan tampil di sini.", 13, Ui.INK, false);
        card.addView(boostLog);
    }
    private void updateBoostRecommendation() {
        if (boostRecommend == null) return;
        try {
        PerformanceEngine.Snapshot snap = PerformanceEngine.snapshot(this);
        StringBuilder sb = new StringBuilder();
        sb.append(Lang.tr(this, "Rekomendasi sekarang: "))
          .append(Lang.t(this, PerformanceEngine.modeNameKey(snap.recommendedMode)))
          .append(Lang.tr(this, " • RAM bebas ")).append(snap.availPct).append("%");
        if (snap.tempC > 0) sb.append(Lang.tr(this, " • suhu ")).append(String.format(Locale.US, "%.1f", snap.tempC)).append("°C");
        if (snap.batteryPct >= 0) sb.append(Lang.tr(this, " • baterai ")).append(snap.batteryPct).append("%");
        sb.append(" • ").append(Lang.tr(this, reasonText(snap.reason)));
        boostRecommend.setText(sb.toString());
        } catch (Throwable ignored) {}
    }
    private void renderBoostChips() {
        if (boostChipRow == null) return;
        boostSel = PerformanceEngine.clampMode(PerformanceEngine.safeInt(sp, "boost_level", boostSel));
        boostChipRow.removeAllViews();
        String[] names = {Lang.t(this, "lvl_light"), Lang.t(this, "lvl_std"),
            Lang.t(this, "lvl_gaming"), Lang.t(this, "lvl_ultra")};
        boostChipRow.addView(Ui.chipGrid(this, names, boostSel <= 3 ? boostSel : -1,
            idx -> { boostSel = idx; sp.edit().putInt("boost_level", idx).apply(); renderBoostChips(); }));
        Button adaptive = Ui.chip(this, Lang.t(this, "lvl_adaptive") + "  ⚡", boostSel == PerformanceEngine.MODE_ADAPTIVE);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.setMargins(0, 0, 0, Ui.dp(this, 6)); adaptive.setLayoutParams(ap);
        adaptive.setOnClickListener(v -> {
            boostSel = PerformanceEngine.MODE_ADAPTIVE;
            sp.edit().putInt("boost_level", boostSel).apply(); renderBoostChips();
        });
        boostChipRow.addView(adaptive);
        if (boostDesc != null) boostDesc.setText(Lang.tr(this, PerformanceEngine.modeDescription(boostSel)));
    }
    private String reasonText(int reason) {
        switch (reason) {
            case PerformanceEngine.REASON_PRESSURE: return "tekanan RAM";
            case PerformanceEngine.REASON_HEALTHY: return "RAM masih sehat";
            case PerformanceEngine.REASON_LOW_MEMORY: return "memori rendah";
            case PerformanceEngine.REASON_THERMAL: return "perlindungan suhu";
            case PerformanceEngine.REASON_BATTERY: return "perlindungan baterai";
            case PerformanceEngine.REASON_PROFILE_CAP: return "batas profil Hemat";
            case PerformanceEngine.REASON_PROFILE_FLOOR: return "lantai profil Gaming/Ultra";
            case PerformanceEngine.REASON_HISTORY: return "hasil boost terakhir kurang efektif";
            case PerformanceEngine.REASON_COOLDOWN: return "baru saja boost";
            case PerformanceEngine.REASON_BUSY: return "mesin sedang bekerja";
            default: return "pilihan manual";
        }
    }
    private String fmtMem(long bytes) {
        long abs = Math.abs(bytes);
        if (abs < 1024L * 1024 * 1024) return Math.round(bytes / 1048576f) + " MB";
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824f);
    }
    private String lastBoostSummary() {
        long at = sp.getLong("last_boost_at", 0);
        if (at <= 0) return null;
        int req = sp.getInt("last_boost_requested", 1);
        int eff = sp.getInt("last_boost_effective", req);
        long freedMb = sp.getLong("last_boost_freed_mb", 0);
        int stops = sp.getInt("last_boost_stops", 0);
        return Lang.tr(this, "Boost terakhir: ")
            + Lang.t(this, PerformanceEngine.modeNameKey(req))
            + (eff != req ? " → " + Lang.t(this, PerformanceEngine.modeNameKey(eff)) : "")
            + " • RAM " + (freedMb >= 0 ? "+" : "") + freedMb + " MB • " + stops
            + Lang.tr(this, " aplikasi diminta berhenti");
    }
    private String formatBoostResult(PerformanceEngine.Result r) {
        StringBuilder sb = new StringBuilder();
        if (r.skipped) {
            sb.append(Lang.tr(this, "Boost dilewati: ")).append(Lang.tr(this, reasonText(r.reason)));
            if (r.error != null) sb.append(" (").append(r.error).append(")");
            return sb.toString();
        }
        sb.append(Lang.tr(this, "Mode: "))
          .append(Lang.t(this, PerformanceEngine.modeNameKey(r.requestedMode)));
        if (r.effectiveMode != r.requestedMode) {
            sb.append(" → ").append(Lang.t(this, PerformanceEngine.modeNameKey(r.effectiveMode)));
        }
        sb.append("\n").append(Lang.tr(this, "Alasan: ")).append(Lang.tr(this, reasonText(r.reason)));
        long diff = r.freedBytes();
        sb.append("\n").append(Lang.tr(this, "RAM bebas: "))
          .append(fmtMem(r.beforeAvail)).append(" → ").append(fmtMem(r.afterAvail))
          .append(" (").append(diff >= 0 ? "+" : "").append(fmtMem(diff)).append(")");
        sb.append("\n").append(Lang.tr(this, "Aplikasi diminta berhenti: ")).append(r.requestedStops)
          .append(Lang.tr(this, " • dilindungi: ")).append(r.protectedCount)
          .append(Lang.tr(this, " • sistem dilewati: ")).append(r.systemSkipped);
        sb.append("\n").append(Lang.tr(this, "Pass: ")).append(r.passes)
          .append(Lang.tr(this, " • cache GameSpaceX dibersihkan: ")).append(fmtMem(r.cacheFreed))
          .append(Lang.tr(this, " • durasi: "))
          .append(String.format(Locale.US, "%.1f", r.durationMs / 1000f))
          .append(Lang.tr(this, " dtk"));
        sb.append("\n").append(Lang.tr(this, "Android yang memutuskan proses mana benar-benar berhenti; angka RAM adalah hasil ukur sesudah boost."));
        return sb.toString();
    }
    private void doBoost(int level, TextView log) {
        try {
            if (boostButton != null) {
                boostButton.setEnabled(false);
                boostButton.setText(Lang.tr(this, "BOOST BERJALAN…"));
            }
            if (log != null) log.setText(Lang.tr(this, "Mesin Adaptif sedang bekerja…"));
            PerformanceEngine.boostAsync(this, level, PerformanceEngine.TRIGGER_MANUAL, null, result -> {
                try {
                    if (log != null) log.setText(formatBoostResult(result));
                    updateBoostRecommendation();
                    toast(result.skipped ? "Boost dilewati — lihat log hasil" : "Boost selesai — lihat log hasil");
                } catch (Throwable ignored) {
                } finally {
                    if (boostButton != null) {
                        boostButton.setEnabled(true);
                        boostButton.setText(Lang.t(this, "boost_now"));
                    }
                }
            });
        } catch (Throwable t) {
            // Boost must never FC the app, whatever the device does.
            if (boostButton != null) {
                boostButton.setEnabled(true);
                boostButton.setText(Lang.t(this, "boost_now"));
            }
            if (log != null) log.setText(Lang.tr(this, "Boost dilewati: ")
                + t.getClass().getSimpleName());
        }
    }

    // ---------- TOOLS ----------
    private void tabTools() {
        title(Lang.t(this, "tools_title"));
        // FEATURE_TOOLS_MAP_V290: Tools mapped in professional sections —
        // Performa, Game Assist, Tools PUBG, Riwayat & Jaringan.
        content.addView(Ui.sectionTitle(this, Lang.tr(this, "⚡ Performa")));
        buildBoostCard();
        content.addView(Ui.sectionTitle(this, Lang.tr(this, "🎮 Game Assist")));
        buildGameAssist();
        content.addView(Ui.sectionTitle(this, Lang.tr(this, "🎯 Tools PUBG Mobile Flash")));
        buildPubgTools();
        content.addView(Ui.sectionTitle(this, Lang.tr(this, "📊 Riwayat & Jaringan")));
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
            wall.setEnabled(false);
            new Thread(() -> {
                String msg;
                android.graphics.Bitmap bmp = null;
                try {
                    android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    try (java.io.InputStream in = getAssets().open("gamespace_wallpaper.png")) {
                        android.graphics.BitmapFactory.decodeStream(in, null, bounds);
                    }
                    android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                    int sample = 1;
                    while (bounds.outWidth / (sample * 2) >= dm.widthPixels
                            && bounds.outHeight / (sample * 2) >= dm.heightPixels) sample *= 2;
                    android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    try (java.io.InputStream in = getAssets().open("gamespace_wallpaper.png")) {
                        bmp = android.graphics.BitmapFactory.decodeStream(in, null, opts);
                    }
                    if (bmp == null) throw new IllegalStateException("bitmap kosong");
                    android.app.WallpaperManager.getInstance(this).setBitmap(bmp);
                    msg = "Wallpaper gaming terpasang";
                } catch (Exception e) {
                    msg = "Gagal memasang wallpaper";
                } finally {
                    if (bmp != null) bmp.recycle();
                }
                final String out = msg;
                handler.post(() -> { wall.setEnabled(true); if (alive) toast(out); });
            }).start();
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
        Ui.styleSwitch(this, s);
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
            styleRow.addView(Ui.chipGrid(this, styles, clampInt(sp.getInt("assist_cross_style", 1), 0, 3),
                idx -> { sp.edit().putInt("assist_cross_style", idx).apply(); renderStyles[0].run(); }));
        };
        renderStyles[0].run();
        card.addView(Ui.tv(this, "Warna crosshair:", 12, Ui.MUTED, false));
        final LinearLayout colorRow = new LinearLayout(this); colorRow.setOrientation(LinearLayout.VERTICAL); card.addView(colorRow);
        final String[] colors = {"Cyan", "Biru", "Hijau", "Putih"};
        final Runnable[] renderColors = new Runnable[1];
        renderColors[0] = () -> {
            colorRow.removeAllViews();
            colorRow.addView(Ui.chipGrid(this, colors, clampInt(sp.getInt("assist_cross_color", 0), 0, 3),
                idx -> { sp.edit().putInt("assist_cross_color", idx).apply(); renderColors[0].run(); }));
        };
        renderColors[0].run();
        final TextView sizeLabel = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(sizeLabel);
        SeekBar sizeBar = new SeekBar(this); sizeBar.setMax(32); sizeBar.setProgress(clampInt(sp.getInt("assist_cross_size", 24), 8, 40) - 8);
        sizeLabel.setText(Lang.tr(MainActivity.this, "Ukuran crosshair: ") + clampInt(sp.getInt("assist_cross_size", 24), 8, 40) + " dp");
        sizeBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        sizeBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        sizeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { sizeLabel.setText(Lang.tr(MainActivity.this, "Ukuran crosshair: ") + (v + 8) + " dp"); if (u) sp.edit().putInt("assist_cross_size", v + 8).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        card.addView(sizeBar);
        // Edit posisi crosshair: geser dari tengah layar (dp), live di overlay.
        card.addView(Ui.tv(this, "Edit posisi crosshair (geser dari tengah):", 12, Ui.MUTED, false));
        final TextView dxLabel = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(dxLabel);
        SeekBar dxBar = new SeekBar(this); dxBar.setMax(120);
        dxBar.setProgress(clampInt(sp.getInt("assist_cross_dx", 0), -60, 60) + 60);
        dxLabel.setText(Lang.tr(MainActivity.this, "Geser kiri–kanan: ")
            + clampInt(sp.getInt("assist_cross_dx", 0), -60, 60) + " dp");
        dxBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        dxBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        dxBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int v, boolean u) {
                dxLabel.setText(Lang.tr(MainActivity.this, "Geser kiri–kanan: ") + (v - 60) + " dp");
                if (u) sp.edit().putInt("assist_cross_dx", v - 60).apply();
            }
            public void onStartTrackingTouch(SeekBar sb) {} public void onStopTrackingTouch(SeekBar sb) {} });
        card.addView(dxBar);
        final TextView dyLabel = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(dyLabel);
        SeekBar dyBar = new SeekBar(this); dyBar.setMax(120);
        dyBar.setProgress(clampInt(sp.getInt("assist_cross_dy", 0), -60, 60) + 60);
        dyLabel.setText(Lang.tr(MainActivity.this, "Geser atas–bawah: ")
            + clampInt(sp.getInt("assist_cross_dy", 0), -60, 60) + " dp");
        dyBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        dyBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        dyBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int v, boolean u) {
                dyLabel.setText(Lang.tr(MainActivity.this, "Geser atas–bawah: ") + (v - 60) + " dp");
                if (u) sp.edit().putInt("assist_cross_dy", v - 60).apply();
            }
            public void onStartTrackingTouch(SeekBar sb) {} public void onStopTrackingTouch(SeekBar sb) {} });
        card.addView(dyBar);
        Button crossReset = Ui.btnSmall(this, "Reset posisi crosshair ke tengah");
        crossReset.setOnClickListener(v -> {
            sp.edit().putInt("assist_cross_dx", 0).putInt("assist_cross_dy", 0).apply();
            dxBar.setProgress(60); dyBar.setProgress(60);
            toast("Posisi crosshair direset ke tengah");
        });
        card.addView(crossReset);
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
        final String[] styleNames = {"Klasik", "Minimal", "Neon", "Kaca", "Kotak", "Lingkaran", "Diagonal"};
        final Runnable[] renderStyle = new Runnable[1];
        renderStyle[0] = () -> {
            stylePick.removeAllViews();
            stylePick.addView(Ui.chipGrid(this, styleNames, clampInt(sp.getInt("chip_style", 0), 0, 6),
                idx -> { sp.edit().putInt("chip_style", idx).apply(); renderStyle[0].run(); }));
        };
        renderStyle[0].run();
        card.addView(Ui.tv(this, "Tata letak isi chip:", 12, Ui.MUTED, false));
        final LinearLayout layoutPick = new LinearLayout(this); layoutPick.setOrientation(LinearLayout.VERTICAL); card.addView(layoutPick);
        final String[] layoutNames = {"Bertingkat", "Satu Baris"};
        final Runnable[] renderLayout = new Runnable[1];
        renderLayout[0] = () -> {
            layoutPick.removeAllViews();
            layoutPick.addView(Ui.chipGrid(this, layoutNames, clampInt(sp.getInt("chip_layout", 0), 0, 1),
                idx -> { sp.edit().putInt("chip_layout", idx).apply(); renderLayout[0].run(); }));
        };
        renderLayout[0].run();
        card.addView(Ui.tv(this, "Posisi awal chip:", 12, Ui.MUTED, false));
        final LinearLayout posPick = new LinearLayout(this); posPick.setOrientation(LinearLayout.VERTICAL); card.addView(posPick);
        final String[] posNames = {"Kiri Atas", "Tengah Atas", "Kanan Atas", "Bebas"};
        final Runnable[] renderPos = new Runnable[1];
        renderPos[0] = () -> {
            posPick.removeAllViews();
            posPick.addView(Ui.chipGrid(this, posNames, clampInt(sp.getInt("chip_pos", 0), 0, 3),
                idx -> { sp.edit().putInt("chip_pos", idx).apply(); renderPos[0].run(); }));
        };
        renderPos[0].run();
        card.addView(Ui.tv(this, "Edit posisi chip: geser chip overlay langsung di layar, atau atur persisnya di sini (otomatis jadi posisi Bebas dan tersimpan).", 11, Ui.MUTED, false));
        final android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        final TextView chipXLabel = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(chipXLabel);
        SeekBar chipXBar = new SeekBar(this); chipXBar.setMax(90);
        int curXPct = dm.widthPixels > 0 ? clampInt(Math.round(sp.getInt("chip_custom_x", 24) * 100f / dm.widthPixels), 0, 90) : 0;
        chipXBar.setProgress(curXPct);
        chipXLabel.setText(Lang.tr(MainActivity.this, "Posisi chip mendatar: ") + curXPct + "%");
        chipXBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        chipXBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        chipXBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int v, boolean u) {
                chipXLabel.setText(Lang.tr(MainActivity.this, "Posisi chip mendatar: ") + v + "%");
                if (u) {
                    sp.edit().putInt("chip_pos", 3)
                        .putInt("chip_custom_x", Math.round(dm.widthPixels * v / 100f)).apply();
                    renderPos[0].run();
                }
            }
            public void onStartTrackingTouch(SeekBar sb) {} public void onStopTrackingTouch(SeekBar sb) {} });
        card.addView(chipXBar);
        final TextView chipYLabel = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(chipYLabel);
        SeekBar chipYBar = new SeekBar(this); chipYBar.setMax(90);
        int curYPct = dm.heightPixels > 0 ? clampInt(Math.round(sp.getInt("chip_custom_y", 120) * 100f / dm.heightPixels), 0, 90) : 0;
        chipYBar.setProgress(curYPct);
        chipYLabel.setText(Lang.tr(MainActivity.this, "Posisi chip tegak: ") + curYPct + "%");
        chipYBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        chipYBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        chipYBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int v, boolean u) {
                chipYLabel.setText(Lang.tr(MainActivity.this, "Posisi chip tegak: ") + v + "%");
                if (u) {
                    sp.edit().putInt("chip_pos", 3)
                        .putInt("chip_custom_y", Math.round(dm.heightPixels * v / 100f)).apply();
                    renderPos[0].run();
                }
            }
            public void onStartTrackingTouch(SeekBar sb) {} public void onStopTrackingTouch(SeekBar sb) {} });
        card.addView(chipYBar);

        // FEATURE_DOUBLE_TAP_ASSIST: double-tap the chip = chosen action.
        Ui.gap(card, this, 8);
        card.addView(Ui.tv(this, "👆👆 Dobel Klik Chip — Double Tap Assist", 13, Ui.INK, true));
        card.addView(Ui.tv(this, "Ketuk chip dua kali untuk menjalankan aksi pilihanmu tanpa membuka panel. Satu ketuk tetap membuka panel cepat (menunggu sebentar sesuai kecepatan klik). Ini gestur untuk fitur GameSpaceX sendiri — bukan auto-click ke dalam game, jadi aman untuk akunmu.", 11, Ui.MUTED, false));
        assistSwitch(card, "Dobel klik chip overlay aktif", "dtap_on", false);
        card.addView(Ui.tv(this, "Aksi dobel klik:", 12, Ui.MUTED, false));
        final LinearLayout dtapPick = new LinearLayout(this); dtapPick.setOrientation(LinearLayout.VERTICAL); card.addView(dtapPick);
        final String[] dtapNames = {"⚡ Boost Cepat", "📸 Screenshot", "⏺ Rekam / Stop", "⚑ Tandai Momen", "🎯 Mode Match"};
        final Runnable[] renderDtap = new Runnable[1];
        renderDtap[0] = () -> {
            dtapPick.removeAllViews();
            dtapPick.addView(Ui.chipGrid(this, dtapNames, clampInt(sp.getInt("dtap_action", 0), 0, 4),
                idx -> { sp.edit().putInt("dtap_action", idx).apply(); renderDtap[0].run(); }));
        };
        renderDtap[0].run();
        final TextView dtapSpeedLabel = Ui.tv(this, "", 12, Ui.MUTED, false); card.addView(dtapSpeedLabel);
        SeekBar dtapSpeed = new SeekBar(this); dtapSpeed.setMax(42);
        int curInterval = clampInt(sp.getInt("dtap_interval", 320), 180, 600);
        dtapSpeed.setProgress((curInterval - 180) / 10);
        dtapSpeedLabel.setText(Lang.tr(MainActivity.this, "Kecepatan klik (jendela dobel klik): ") + curInterval + " ms");
        dtapSpeed.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        dtapSpeed.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        dtapSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int v, boolean u) {
                int ms = 180 + v * 10;
                dtapSpeedLabel.setText(Lang.tr(MainActivity.this, "Kecepatan klik (jendela dobel klik): ") + ms + " ms");
                if (u) sp.edit().putInt("dtap_interval", ms).apply();
            }
            public void onStartTrackingTouch(SeekBar sb) {} public void onStopTrackingTouch(SeekBar sb) {} });
        card.addView(dtapSpeed);
        card.addView(Ui.tv(this, "Makin kecil ms = harus klik makin cepat, panel makin sigap. Makin besar ms = lebih santai, panel menunggu lebih lama. 320 ms adalah titik tengah yang nyaman.", 11, Ui.MUTED, false));
        final long[] testFirstTap = {0};
        Button dtapTest = Ui.btn(this, "👆👆 Tes Dobel Klik di Sini", false);
        dtapTest.setOnClickListener(v -> {
            long now = System.currentTimeMillis();
            int interval = clampInt(sp.getInt("dtap_interval", 320), 180, 600);
            if (testFirstTap[0] > 0 && now - testFirstTap[0] <= interval) {
                toast(Lang.tr(MainActivity.this, "Dobel klik terdeteksi: ") + (now - testFirstTap[0]) + " ms ✔");
                testFirstTap[0] = 0;
            } else {
                testFirstTap[0] = now;
                toast("Satu klik… klik sekali lagi yang cepat");
            }
        });
        card.addView(dtapTest);
        assistSwitch(card, "Penampil FPS di chip overlay", "assist_fps", false);
        card.addView(Ui.tv(this, "FPS di overlay = laju frame layar yang terukur dari overlay (mengikuti vsync layar, mis. ±60 di mode Standar / ±90 di mode Tinggi). Untuk FPS yang mengikuti gerak game-nya sendiri, pakai saklar analisis layar di bawah.", 11, Ui.MUTED, false));
        // FEATURE_FPS_GAME_ANALYSIS switch: starts/stops the capture-based measurer
        Switch fpsGameSw = new Switch(this); fpsGameSw.setText(Lang.tr(MainActivity.this, "FPS internal game — analisis layar (tanpa root)")); fpsGameSw.setTextColor(Ui.INK); fpsGameSw.setTextSize(13);
        fpsGameSw.setChecked(sp.getBoolean("assist_fps_game", false));
        Ui.styleSwitch(this, fpsGameSw);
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
        SeekBar edgeBar = new SeekBar(this); edgeBar.setMax(26); edgeBar.setProgress(clampInt(sp.getInt("assist_edge_w", 14), 6, 32) - 6);
        edgeLabel.setText(Lang.tr(MainActivity.this, "Lebar perisai tepi: ") + clampInt(sp.getInt("assist_edge_w", 14), 6, 32) + Lang.tr(MainActivity.this, " dp (kiri, kanan, bawah)"));
        edgeBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        edgeBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        edgeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { edgeLabel.setText(Lang.tr(MainActivity.this, "Lebar perisai tepi: ") + (v + 6) + Lang.tr(MainActivity.this, " dp (kiri, kanan, bawah)")); if (u) sp.edit().putInt("assist_edge_w", v + 6).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        card.addView(edgeBar);
        // FEATURE_ROTATION_LOCK (applies immediately, needs write-settings grant)
        Switch rotSw = new Switch(this); rotSw.setText(Lang.tr(MainActivity.this, "Kunci rotasi layar di orientasi sekarang")); rotSw.setTextColor(Ui.INK); rotSw.setTextSize(13);
        rotSw.setChecked(sp.getBoolean("assist_rotlock", false));
        Ui.styleSwitch(this, rotSw);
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
        e.setBackground(Ui.inputBg(this));
        e.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 14), Ui.dp(this, 11));
        return e;
    }
    private int parseNum(android.widget.EditText e, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (Throwable t) { return def; }
    }

    /** FEATURE_PUBG_ROOM + FEATURE_MODE_TAB: the Mode tab — a game-profile
     *  space where each game gets its own profile and tools. The first
     *  profile is PUBG Mobile Flash (renamed from the PUBG tab on user order
     *  so future game profiles can live here too). */
    private void buildPubgTools() {
        LinearLayout hero = new LinearLayout(this); hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(Ui.heroBg(this));
        if (Build.VERSION.SDK_INT >= 21) hero.setElevation(Ui.dp(this, 8));
        hero.setPadding(Ui.dp(this,18), Ui.dp(this,16), Ui.dp(this,18), Ui.dp(this,16));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2); hp.setMargins(0, 0, 0, Ui.dp(this,14)); hero.setLayoutParams(hp);
        hero.addView(Ui.tv(this, "🎯 PUBG MOBILE FLASH", 19, Ui.ACCENT, true));
        hero.addView(Ui.tv(this, "Tools khusus PUBG Mobile Flash: crosshair, timer zona, saran rotasi, kompas, panduan granat, Mode Match, statistik, sensitivitas, ping Asia, dan X Capture.", 12, Ui.MUTED, false));
        boolean mmOn = sp.getBoolean("pubg_match", false);
        String[] mapNames = {"Erangel", "Miramar", "Livik"};
        String mapName = mapNames[clampInt(sp.getInt("pubg_zone_map", 0), 0, mapNames.length - 1)];
        String pingHost = PerformanceEngine.safeString(sp, "pubg_ping_host", "");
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
            String log = PerformanceEngine.safeString(sp, "moment_log", "");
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
            if (on) {
                // Mode Match needs the overlay: start it explicitly instead
                // of depending on the global switch state.
                sp.edit().putBoolean("overlay_on", true).apply();
                OverlayService.start(this);
            }
            OverlayService.applyMatchMode(this, sp, on);
            showTab(2);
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
            zonePick.addView(Ui.chipGrid(this, mapNames, clampInt(sp.getInt("pubg_zone_map", 0), 0, 2),
                idx -> { sp.edit().putInt("pubg_zone_map", idx).apply(); renderMaps[0].run(); }));
        };
        renderMaps[0].run();
        assistSwitch(card, "Getar saat zona mulai bergerak", "pubg_zone_alert", true);
        boolean zoneOn = sp.getLong("pubg_zone_start", 0) > 0;
        Button zoneBtn = Ui.btn(this, zoneOn ? "⏹ Stop Timer Zona" : "🌀 Mulai Timer Zona (saat lingkaran pertama muncul)", false);
        zoneBtn.setOnClickListener(v -> {
            if (sp.getLong("pubg_zone_start", 0) > 0) sp.edit().putLong("pubg_zone_start", 0).apply();
            else sp.edit().putLong("pubg_zone_start", System.currentTimeMillis()).apply();
            showTab(2);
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
        Ui.styleSwitch(this, wwcdSw);
        card.addView(wwcdSw);
        final Runnable[] renderStats = new Runnable[1];
        renderStats[0] = () -> {
            String log = PerformanceEngine.safeString(sp, "pubg_match_log", "");
            int n = 0, kills = 0, rankSum = 0, ww = 0;
            if (!log.isEmpty()) for (String e : log.split(";")) {
                if (e.isEmpty()) continue;
                String[] p = e.split("\\|");
                if (p.length < 4) continue;
                n++; kills += parseNumStr(p[2]); rankSum += parseNumStr(p[1]); if ("1".equals(p[3])) ww++;
            }
            statsSummary.setText(n == 0 ? "Belum ada match tercatat sesi ini."
                : "Match: " + n + "  •  Total kill: " + kills + "  •  Rata-rata peringkat: #" + String.format(Locale.US, "%.1f", rankSum / (double) Math.max(1, n)) + "  •  WWCD: " + ww);
        };
        renderStats[0].run();
        Button saveMatch = Ui.btn(this, "💾 Simpan Hasil Match", false);
        saveMatch.setOnClickListener(v -> {
            int rank = parseNum(rankF, 0), kills = parseNum(killF, -1);
            if (rank < 1 || rank > 100 || kills < 0 || kills > 99) {
                android.widget.Toast.makeText(this, Lang.tr(MainActivity.this, "Isi peringkat 1–100 dan kill 0–99 dulu"), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            String old = PerformanceEngine.safeString(sp, "pubg_match_log", "");
            String entry = System.currentTimeMillis() + "|" + rank + "|" + kills + "|" + (wwcdSw.isChecked() ? "1" : "0");
            String joined = old.isEmpty() ? entry : old + ";" + entry;
            String[] parts = joined.split(";");
            if (parts.length > 200) {
                StringBuilder keep = new StringBuilder();
                for (int i = parts.length - 200; i < parts.length; i++) {
                    if (keep.length() > 0) keep.append(";");
                    keep.append(parts[i]);
                }
                joined = keep.toString();
            }
            sp.edit().putString("pubg_match_log", joined).apply();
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
                sensiF[i][j] = numField(j == 0 ? "Kam" : j == 1 ? "ADS" : "Gyro", clampInt(sp.getInt("sensi_" + i + "_" + j, 0), 0, 1000));
                LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (j > 0) fp.setMargins(Ui.dp(this, 6), 0, 0, 0);
                row.addView(sensiF[i][j], fp);
            }
            card.addView(row);
        }
        Button saveSensi = Ui.btn(this, "💾 Simpan Sensitivitas", false);
        saveSensi.setOnClickListener(v -> {
            SharedPreferences.Editor ed = sp.edit();
            for (int i = 0; i < scopes.length; i++) for (int j = 0; j < 3; j++) ed.putInt("sensi_" + i + "_" + j, clampInt(parseNum(sensiF[i][j], 0), 0, 1000));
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
            if (asiaPingRunning) return;
            asiaPingRunning = true; pingBtn.setEnabled(false);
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
                    asiaPingRunning = false; pingBtn.setEnabled(true);
                    if (!alive) return;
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
        String log = PerformanceEngine.safeString(sp, "session_log", "");
        if (log.isEmpty()) {
            card.addView(Ui.tv(this, "Belum ada sesi tercatat. Sesi dicatat otomatis setiap overlay dimatikan setelah dipakai >5 detik; game terakhir yang kamu jalankan dari GameSpaceX ikut tercatat.", 12, Ui.MUTED, false));
        } else {
            String[] entries = log.split("\n");
            StringBuilder sb = new StringBuilder();
            long todayTotal = 0;
            java.util.Calendar cal = java.util.Calendar.getInstance(); cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0); cal.set(java.util.Calendar.SECOND, 0);
            long dayStart = cal.getTimeInMillis();
            java.text.SimpleDateFormat hf = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
            for (String entry : entries) {
                String[] f = entry.split("\\|");
                if (f.length < 4) continue;
                try {
                    long st = Long.parseLong(f[2]), du = Long.parseLong(f[3]);
                    if (st >= dayStart) todayTotal += du;
                } catch (Exception ignored) {}
            }
            for (int i = entries.length - 1; i >= 0 && i >= entries.length - 8; i--) {
                String[] f = entries[i].split("\\|");
                if (f.length < 4) continue;
                long start = 0, dur = 0;
                try { start = Long.parseLong(f[2]); dur = Long.parseLong(f[3]); } catch (Exception ignored) {}
                String name = f[1].isEmpty() ? f[0] : f[1];
                sb.append("• ").append(name.isEmpty() ? "Sesi overlay" : name).append(" — ").append(dur / 60000).append(" mnt, mulai ").append(hf.format(new java.util.Date(start))).append("\n");
            }
            card.addView(Ui.tv(this, "Total sesi hari ini: " + (todayTotal / 60000) + " menit", 13, Ui.INK, true));
            card.addView(Ui.tv(this, sb.toString().trim(), 12, Ui.MUTED, false));
        }
        content.addView(card);
    }
    private void runPing(final TextView out) {
        if (pingRunning) return;
        pingRunning = true;
        out.setText(Lang.tr(MainActivity.this, "Menguji..."));
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            for (String host : new String[]{"1.1.1.1", "8.8.8.8"}) {
                long t0 = System.nanoTime(); boolean ok = false;
                try { Socket s = new Socket(); s.connect(new InetSocketAddress(host, 53), 3000); s.close(); ok = true; } catch (Exception ignored) {}
                long ms = (System.nanoTime() - t0) / 1_000_000;
                sb.append(host).append(ok ? ": " + ms + " ms (TCP port 53 terhubung)" : ": gagal / timeout").append("\n");
            }
            handler.post(() -> { pingRunning = false; if (alive) out.setText(sb.toString().trim()); });
        }).start();
    }
    private void startDeadPixel() {
        deadIdx = 0; deadView = new View(this); deadView.setBackgroundColor(deadColors[0]);
        deadView.setOnClickListener(v -> { deadIdx++; if (deadIdx >= deadColors.length) { setContentView(root); deadView = null; toast("Tes layar selesai"); } else deadView.setBackgroundColor(deadColors[deadIdx]); });
        setContentView(deadView); toast("Ketuk layar untuk mengganti warna, periksa piksel mati. Ketuk sampai selesai untuk kembali.");
    }
    // ---------- GYRO TEST (FEATURE_GYRO_TEST) ----------
    private android.hardware.SensorEventListener gyroListener;
    private boolean gyroScreenActive = false;
    private GyroView gyroViewRef; private TextView gyroVals;
    private final float[] gyroPos = {0f, 0f};
    private void registerGyro() {
        if (!gyroScreenActive || gyroListener != null) return;
        SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sm == null) return;
        Sensor g = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (g == null) return;
        gyroListener = new android.hardware.SensorEventListener() {
            @Override public void onSensorChanged(android.hardware.SensorEvent e) {
                gyroPos[0] = Math.max(-1f, Math.min(1f, (gyroPos[0] + e.values[1] * 0.035f) * 0.985f));
                gyroPos[1] = Math.max(-1f, Math.min(1f, (gyroPos[1] + e.values[0] * 0.035f) * 0.985f));
                if (gyroViewRef != null) gyroViewRef.setBall(gyroPos[0], gyroPos[1]);
                if (gyroVals != null) gyroVals.setText(String.format(java.util.Locale.US, Lang.tr(MainActivity.this, "Sumbu X: %.1f °/s   •   Y: %.1f °/s   •   Z: %.1f °/s"),
                    Math.toDegrees(e.values[0]), Math.toDegrees(e.values[1]), Math.toDegrees(e.values[2])));
            }
            @Override public void onAccuracyChanged(Sensor s, int a) {}
        };
        sm.registerListener(gyroListener, g, SensorManager.SENSOR_DELAY_GAME);
    }
    private void unregisterGyro() {
        if (gyroListener == null) return;
        try {
            SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
            if (sm != null) sm.unregisterListener(gyroListener);
        } catch (Exception ignored) {}
        gyroListener = null;
    }
    private void showGyro() {
        final SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor g = sm != null ? sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) : null;
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Ui.BG); box.setPadding(Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 20));
        box.addView(Ui.tv(this, "Tes Gyroscope", 20, Ui.ACCENT, true));
        box.addView(Ui.tv(this, "Miringkan HP-mu — bola mengikuti putaran perangkat. Cocok untuk mengecek sensitivitas dan drift gyro sebelum main game FPS.", 12, Ui.MUTED, false));
        Ui.gap(box, this, 14);
        gyroViewRef = new GyroView(this);
        gyroViewRef.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(this, 280)));
        box.addView(gyroViewRef);
        gyroVals = Ui.tv(this, g == null ? "Perangkat ini tidak punya gyroscope." : "Menunggu sensor…", 13, Ui.INK, false);
        box.addView(gyroVals);
        Ui.gap(box, this, 14);
        Button back = Ui.btn(this, "Kembali", true);
        back.setOnClickListener(v -> {
            gyroScreenActive = false; unregisterGyro();
            gyroViewRef = null; gyroVals = null;
            setContentView(root);
        });
        box.addView(back);
        setContentView(box);
        gyroScreenActive = true;
        gyroPos[0] = 0f; gyroPos[1] = 0f;
        registerGyro();
    }
    private void showSensors() {
        SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        StringBuilder sb = new StringBuilder();
        if (sm != null) for (Sensor s : sm.getSensorList(Sensor.TYPE_ALL)) sb.append("• ").append(s.getName()).append(" (").append(s.getVendor()).append(")\n");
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
            b.setOnClickListener(v -> { settingsDirtyOnResume = true; startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); });
            ((LinearLayout) out.getParent()).addView(b); return;
        }
        UsageStatsManager usm = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        if (usm == null) { out.setText("Data waktu main tidak terbaca di HP ini."); return; }
        java.util.Calendar cal = java.util.Calendar.getInstance(); cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0); cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0);
        List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, cal.getTimeInMillis(), System.currentTimeMillis());
        scanGames(); // cached; no full rescan just to render Tools
        Set<String> gamePkgs = new HashSet<>(); for (ApplicationInfo ai : games) gamePkgs.add(ai.packageName);
        // UsageStats can return several buckets per package — aggregate so
        // a game never appears twice with split minutes.
        java.util.HashMap<String, Long> totals = new java.util.HashMap<>();
        if (stats != null) for (UsageStats u : stats) {
            if (u.getTotalTimeInForeground() > 0 && gamePkgs.contains(u.getPackageName())) {
                totals.merge(u.getPackageName(), u.getTotalTimeInForeground(), Long::sum);
            }
        }
        java.util.ArrayList<java.util.Map.Entry<String, Long>> rows = new java.util.ArrayList<>(totals.entrySet());
        rows.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Long> e : rows) {
            sb.append(gameLabels.getOrDefault(e.getKey(), e.getKey()))
              .append(": ").append(e.getValue() / 60000).append(" menit\n");
        }
        out.setText(sb.length() == 0 ? "Belum ada waktu main game tercatat hari ini." : sb.toString().trim());
    }

    // ---------- SETTINGS ----------
    private void tabSettings() {
        title(Lang.t(this, "settings_title"));
        // FEATURE_SETTINGS_MAP_V290: settings mapped in professional sections.
        content.addView(Ui.sectionTitle(this, Lang.tr(this, "🌐 Bahasa & Tampilan")));
        // FEATURE_I18N: world-language picker (rebuilds the shell like the accent picker)
        LinearLayout langCard = Ui.card(this); langCard.addView(Ui.cardHeader(this, "🌐 " + Lang.t(this, "language")));
        LinearLayout langChips = new LinearLayout(this); langChips.setOrientation(LinearLayout.VERTICAL);
        int curLang = java.util.Arrays.asList(Lang.CODES).indexOf(Lang.cur(this));
        langChips.addView(Ui.chipGrid(this, Lang.NAMES, curLang < 0 ? 0 : curLang,
            idx -> { Lang.setCur(this, Lang.CODES[idx]); buildShell(); showTab(3); }));
        langCard.addView(langChips);
        langCard.addView(Ui.tv(this, Lang.t(this, "lang_note"), 11, Ui.MUTED, false));
        content.addView(langCard);
        content.addView(Ui.sectionTitle(this, Lang.tr(this, "⚡ Performa & Monitoring")));
        // Global performance profile: a real preset in PerformanceEngine v2
        // (monitoring + overlay refresh + default boost mode move together).
        LinearLayout prof = Ui.card(this); prof.addView(Ui.cardHeader(this, Lang.t(this, "perf_profile")));
        final TextView profNow = Ui.tv(this, "", 13, Ui.MUTED, false); prof.addView(profNow);
        final LinearLayout profChips = new LinearLayout(this); profChips.setOrientation(LinearLayout.VERTICAL); prof.addView(profChips);
        final String[] profiles = {"Hemat", "Seimbang", "Gaming", "Ultra"};
        final Runnable[] renderProf = new Runnable[1];
        renderProf[0] = () -> {
            profChips.removeAllViews();
            int cur = PerformanceEngine.clampProfile(sp.getInt("global_profile", 1));
            String curName = cur == PerformanceEngine.PROFILE_ADAPTIVE
                ? Lang.t(this, "lvl_adaptive") : Lang.tr(this, profiles[cur]);
            profNow.setText(Lang.t(this, "active") + ": " + curName + "\n"
                + Lang.tr(this, PerformanceEngine.profileDescription(cur)));
            profChips.addView(Ui.chipGrid(this, profiles, cur <= 3 ? cur : -1, idx -> {
                PerformanceEngine.applyGlobalProfile(this, idx);
                boostSel = PerformanceEngine.clampMode(sp.getInt("boost_level", 1));
                toast(Lang.tr(this, "Profil diterapkan: ") + Lang.tr(this, profiles[idx]));
                showTab(3);
            }));
            Button adaptive = Ui.chip(this, Lang.t(this, "lvl_adaptive") + "  ⚡",
                cur == PerformanceEngine.PROFILE_ADAPTIVE);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
            ap.setMargins(0, 0, 0, Ui.dp(this, 6)); adaptive.setLayoutParams(ap);
            adaptive.setOnClickListener(v -> {
                PerformanceEngine.applyGlobalProfile(this, PerformanceEngine.PROFILE_ADAPTIVE);
                boostSel = PerformanceEngine.MODE_ADAPTIVE;
                toast(Lang.tr(this, "Profil diterapkan: ") + Lang.t(this, "lvl_adaptive"));
                showTab(3);
            });
            profChips.addView(adaptive);
        };
        renderProf[0].run();
        prof.addView(Ui.tv(this, "Preset diterapkan: monitoring, refresh overlay, dan level boost mengikuti profil ini. Kamu tetap bisa mengubahnya manual sesudahnya.", 11, Ui.MUTED, false));
        content.addView(prof);

        LinearLayout mon = Ui.card(this); mon.addView(Ui.cardHeader(this, Lang.t(this, "monitoring")));
        final TextView ivLabel = Ui.tv(this, "", 13, Ui.INK, false); mon.addView(ivLabel);
        SeekBar iv = new SeekBar(this); iv.setMax(9); iv.setProgress(clampInt(PerformanceEngine.safeInt(sp, "monitor_interval", 2), 1, 10) - 1);
        ivLabel.setText(Lang.tr(MainActivity.this, "Interval monitoring (detik): ") + clampInt(PerformanceEngine.safeInt(sp, "monitor_interval", 2), 1, 10));
        iv.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { ivLabel.setText(Lang.tr(MainActivity.this, "Interval monitoring (detik): ") + (v + 1)); if (u) sp.edit().putInt("monitor_interval", v + 1).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        mon.addView(iv);
        final TextView twLabel = Ui.tv(this, "", 13, Ui.INK, false); mon.addView(twLabel);
        SeekBar tw = new SeekBar(this); tw.setMax(20); tw.setProgress(clampInt(sp.getInt("temp_warn", 42), 35, 55) - 35);
        twLabel.setText(Lang.tr(MainActivity.this, "Ambang peringatan suhu (°C): ") + clampInt(sp.getInt("temp_warn", 42), 35, 55));
        tw.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { twLabel.setText(Lang.tr(MainActivity.this, "Ambang peringatan suhu (°C): ") + (v + 35)); if (u) sp.edit().putInt("temp_warn", v + 35).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        mon.addView(tw); content.addView(mon);

        content.addView(Ui.sectionTitle(this, Lang.tr(this, "🖥 Overlay & Auto Boost")));
        LinearLayout ov = Ui.card(this); ov.addView(Ui.cardHeader(this, Lang.t(this, "overlay_mode")));
        Switch ovSw = new Switch(this); ovSw.setText(Lang.t(this, "overlay_on")); ovSw.setTextColor(Ui.INK); ovSw.setChecked(sp.getBoolean("overlay_on", false));
        Ui.styleSwitch(this, ovSw);
        ovSw.setOnCheckedChangeListener((bv, on) -> { sp.edit().putBoolean("overlay_on", on).apply();
            if (on) { if (!Settings.canDrawOverlays(this)) { toast("Berikan izin tampil di atas aplikasi lain dulu"); settingsDirtyOnResume = true; startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); } else OverlayService.start(this); }
            else OverlayService.stop(this); }); ov.addView(ovSw);
        final TextView opLabel = Ui.tv(this, "", 13, Ui.INK, false); ov.addView(opLabel);
        SeekBar op = new SeekBar(this); op.setMax(70); op.setProgress(clampInt(sp.getInt("overlay_opacity", 90), 30, 100) - 30);
        opLabel.setText(Lang.tr(MainActivity.this, "Opasitas overlay (%): ") + clampInt(sp.getInt("overlay_opacity", 90), 30, 100));
        op.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { opLabel.setText(Lang.tr(MainActivity.this, "Opasitas overlay (%): ") + (v + 30)); if (u) sp.edit().putInt("overlay_opacity", v + 30).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        ov.addView(op);
        final TextView szLabel = Ui.tv(this, "", 13, Ui.INK, false); ov.addView(szLabel);
        SeekBar sz = new SeekBar(this); sz.setMax(10); sz.setProgress(clampInt(sp.getInt("overlay_size", 12), 10, 20) - 10);
        szLabel.setText(Lang.tr(MainActivity.this, "Ukuran teks overlay: ") + clampInt(sp.getInt("overlay_size", 12), 10, 20));
        sz.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) { szLabel.setText(Lang.tr(MainActivity.this, "Ukuran teks overlay: ") + (v + 10)); if (u) sp.edit().putInt("overlay_size", v + 10).apply(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {} });
        ov.addView(sz);
        // FEATURE_CHIP_RING_SIZE_V295 + FEATURE_RING_SIZE_SETTINGS_V297: ring
        // diameter slider moved from Tools to Settings > Overlay & Auto
        // Boost, bottom of the Overlay Mode Game card (user order).
        final TextView ringSizeLabel = Ui.tv(this, "", 13, Ui.INK, false);
        ov.addView(ringSizeLabel);
        SeekBar ringSizeBar = new SeekBar(this); ringSizeBar.setMax(30);
        ringSizeBar.setProgress(clampInt(sp.getInt("chip_ring_size", 32), 26, 56) - 26);
        Runnable ringSizeText = () -> ringSizeLabel.setText(Lang.tr(this,
            "Ukuran lingkaran chip (gaya Lingkaran): ")
            + clampInt(sp.getInt("chip_ring_size", 32), 26, 56) + " dp");
        ringSizeText.run();
        ringSizeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int v, boolean u) {
                if (!u) return;
                sp.edit().putInt("chip_ring_size", 26 + v).apply();
                ringSizeText.run();
            }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        });
        ov.addView(ringSizeBar);
        content.addView(ov);

        // FEATURE_AUTO_BOOST_CARD_V264: auto-boost switches live in their
        // own card, mapped like Overlay Mode Game / Tema Aksen / Pusat Izin.
        LinearLayout abCard = Ui.card(this);
        abCard.addView(Ui.cardHeader(this, "⚡ Auto Boost"));
        Switch ab = new Switch(this); ab.setText(Lang.tr(MainActivity.this, "Auto-boost sebelum meluncurkan game (level profil game, atau global bila Ikuti Global)")); ab.setTextColor(Ui.INK); ab.setTextSize(13);
        Ui.styleSwitch(this, ab);
        ab.setChecked(sp.getBoolean("auto_boost", false)); ab.setOnCheckedChangeListener((bv, on) -> sp.edit().putBoolean("auto_boost", on).apply()); abCard.addView(ab);
        View abDiv = new View(this);
        abDiv.setBackgroundColor(android.graphics.Color.argb(70, 80, 140, 220));
        LinearLayout.LayoutParams abDivLp = new LinearLayout.LayoutParams(-1, Ui.dp(this,1));
        abDivLp.setMargins(0, Ui.dp(this,10), 0, Ui.dp(this,10)); abDiv.setLayoutParams(abDivLp);
        abCard.addView(abDiv);
        // FEATURE_AUTO_BOOST_FG switch
        Switch abf = new Switch(this); abf.setText(Lang.tr(MainActivity.this, "Boost otomatis saat game terdeteksi di layar (dari ikon mana pun, sekali per sesi game — perlu overlay aktif & Akses Penggunaan)")); abf.setTextColor(Ui.INK); abf.setTextSize(13);
        Ui.styleSwitch(this, abf);
        abf.setChecked(sp.getBoolean("auto_boost_fg", false)); abf.setOnCheckedChangeListener((bv, on) -> sp.edit().putBoolean("auto_boost_fg", on).apply()); abCard.addView(abf);
        content.addView(abCard);

        // Theme accent: chips; changing accent rebuilds the ENTIRE shell (header, nav, current tab)
        // so no primary button keeps a stale accent color (bug fix v1.1.0).
        LinearLayout theme = Ui.card(this); theme.addView(Ui.cardHeader(this, Lang.t(this, "theme")));
        LinearLayout themeChips = new LinearLayout(this); themeChips.setOrientation(LinearLayout.VERTICAL);
        String[] accents = {"cyan", "biru", "ungu"};
        String[] accentLabels = {"Cyan", "Biru", "Ungu"};
        int accentIdx = java.util.Arrays.asList(accents).indexOf(PerformanceEngine.safeString(sp, "accent", "cyan"));
        themeChips.addView(Ui.chipGrid(this, accentLabels, accentIdx < 0 ? 0 : accentIdx,
            idx -> { sp.edit().putString("accent", accents[idx]).apply(); Ui.applyAccent(accents[idx]); buildShell(); showTab(3); }));
        theme.addView(themeChips); content.addView(theme);

        content.addView(Ui.sectionTitle(this, Lang.tr(this, "🔐 Izin & Tautan")));
        LinearLayout perm = Ui.card(this); perm.addView(Ui.cardHeader(this, Lang.t(this, "permissions")));
        perm.addView(Ui.tv(this, "Overlay: " + (Settings.canDrawOverlays(this) ? Lang.tr(MainActivity.this, "diberikan") : Lang.tr(MainActivity.this, "belum")) + Lang.tr(MainActivity.this, "  •  Akses penggunaan: ") + (hasUsageAccess() ? Lang.tr(MainActivity.this, "diberikan") : Lang.tr(MainActivity.this, "belum")), 12, Ui.MUTED, false));
        addLink(perm, "Izin Overlay (tampil di atas aplikasi)", new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        addLink(perm, "Akses Penggunaan (waktu main)", new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        addLink(perm, "Akses Kebijakan Notifikasi / DND", new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        addLink(perm, "Ubah Setelan Sistem (kecerahan profil & kunci rotasi)", new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName())));
        Button bat = Ui.btnSmall(this, "Minta Pengecualian Optimasi Baterai");
        bat.setOnClickListener(v -> { PowerManager pm2 = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm2 != null && pm2.isIgnoringBatteryOptimizations(getPackageName())) toast("Sudah dikecualikan dari optimasi baterai");
            else startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))); }); perm.addView(bat);
        content.addView(perm);

        LinearLayout links = Ui.card(this); links.addView(Ui.cardHeader(this, Lang.t(this, "links")));
        links.addView(Ui.tv(this, "Refresh rate tertinggi perangkat: Pengaturan > Tampilan, lalu pilih mode refresh rate tertinggi yang didukung perangkatmu. Tombol di bawah membuka Pengaturan Tampilan.", 12, Ui.MUTED, false));
        addLink(links, "Pengaturan Tampilan (refresh rate layar)", new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        addLink(links, "Pengaturan Baterai", new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS));
        addLink(links, "Info Aplikasi GameSpaceX", new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        content.addView(links);

        content.addView(Ui.tv(this, "GameSpaceX v2.9.8  •  by Ooblek  •  Android 7.0+", 11, Ui.MUTED, false));
    }
    private void addLink(LinearLayout parent, String label, Intent intent) {
        Button b = Ui.btnSmall(this, label);
        b.setOnClickListener(v -> { settingsDirtyOnResume = true; try { startActivity(intent); } catch (Exception e) { toast("Pengaturan tidak tersedia di perangkat ini"); } });
        parent.addView(b);
    }
    private void toast(String s) {
        try { Toast.makeText(this, Lang.tr(MainActivity.this, s), Toast.LENGTH_SHORT).show(); }
        catch (Throwable ignored) {}
    }
}

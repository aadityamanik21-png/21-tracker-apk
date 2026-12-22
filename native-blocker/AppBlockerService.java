package com.strict21.tracker;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 21 — Native App Blocker & YouTube Shorts Shield (v1.3.19).
 * Unbreakable upgrades:
 * - Zero-dropout Recents/relaunch handling: active-window priority sorting + fast 6s UsageEvents
 *   cold-start fallback (catches games & cold launches even when accessibility nodes lag).
 * - Live BroadcastReceiver for SCREEN_ON / USER_PRESENT / SCREEN_OFF / PACKAGE_ADDED/REMOVED
 *   so unlocking or reinstalling a blocked app wakes and enforces immediately.
 * - Overlay attach-state verification & detach listener so overlay state can never go stale.
 * - onTaskRemoved() + stopWithTask="false" self-healing so clearing Recents never stalls blocking.
 * - Fullscreen edge-to-edge shield with 24 rotating messages and lockscreen guard.
 */
public class AppBlockerService extends AccessibilityService {
    public static final String SERVICE_VERSION = "1.3.19";
    public static final String PREFS_NAME = "strict_21_blocker";
    public static final String KEY_CONFIG = "config_json";
    public static final String KEY_EVENTS = "blocked_events_json";
    public static final String KEY_STATS_DATE = "stats_date";
    public static final String KEY_BLOCKED_TODAY = "blocked_today";
    public static final String KEY_SHORTS_TODAY = "shorts_blocked_today";

    private static final String TEST_PREVIEW_PKG = "test_preview";
    private static final String YT_PKG = "com.google.android.youtube";
    private static final String[] YT_SHORTS_VIEW_IDS = new String[]{
            "com.google.android.youtube:id/reel_recycler",
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/reel_watch_fragment_root",
            "com.google.android.youtube:id/reel_watch_fragment_in_pager",
            "com.google.android.youtube:id/reel_watch_player",
            "com.google.android.youtube:id/reel_player_overlay_container",
            "com.google.android.youtube:id/shorts_player"
    };
    private static final String YT_LONG_PLAYER_ID = "com.google.android.youtube:id/watch_player";
    private static final String YT_SEARCH_INPUT_ID = "com.google.android.youtube:id/search_edit_text";
    private static final String[] BROWSER_URL_IDS = new String[]{
            "com.android.chrome:id/url_bar",
            "com.brave.browser:id/url_bar",
            "com.microsoft.emmx:id/url_bar"
    };

    private static final String[][] APP_BLOCK_MESSAGES = new String[][]{
            {"App block is ON", "Work on yourself.", "Every moment of focus compounds into your future."},
            {"Stay Locked In", "Don't trade your future for cheap dopamine.", "Close the distraction and keep your promise to yourself."},
            {"Not Right Now", "Your goals don't care about excuses.", "Win the hour first — everything else can wait."},
            {"Hold the Line", "Every urge you beat makes you stronger.", "Self-control is a muscle. You just did a rep."},
            {"Protect Your Focus", "Future you is watching right now.", "Make the choice you'll be proud of tonight."},
            {"Eyes on the Target", "Scroll later. Succeed first.", "Nothing inside this app will move your life forward."},
            {"Discipline > Dopamine", "You blocked this for a reason.", "Trust the version of you that set this shield."},
            {"Respect Your Time", "Don't let minutes vanish into a feed.", "Put this energy into building what actually matters."},
            {"Stay Sharp", "Comfort is the enemy of growth.", "Step back into deep work and finish strong."},
            {"Back to the Mission", "While others scroll, you build.", "Consistency on ordinary days creates extraordinary results."},
            {"Choose Progress", "5 minutes of action beats an hour of scrolling.", "Return to 21 and knock out your next task."},
            {"Guard Your Mind", "What you feed your attention becomes your life.", "Keep your headspace clean and focused."},
            {"Don't Break the Chain", "Show up for yourself today.", "Protect the streak you worked hard to build."},
            {"Pause & Breathe", "Was this a habit tap?", "Notice the impulse, let it pass, and get back on track."},
            {"Build Your Standard", "Average habits create average outcomes.", "Stay locked in and raise your bar today."},
            {"Stay Unbreakable", "Finish what you started.", "The reward feels ten times better after the work is done."}
    };

    private static final String[][] SHORTS_BLOCK_MESSAGES = new String[][]{
            {"Shorts Blocked", "Work on yourself.", "Long-form lectures & search stay completely open."},
            {"Escape the Loop", "One Short turns into forty.", "Protect your attention span and watch with intention."},
            {"No Mindless Swiping", "Stay in control of your screen.", "Regular YouTube videos remain available when you need them."},
            {"Attention Protected", "Beat the algorithm today.", "Don't let 30-second clips steal 30 minutes of your day."},
            {"Stay Intentional", "Watch what you came for.", "Endless vertical feeds are paused so you stay sharp."},
            {"Guard Your Focus", "Your time is worth more than a feed.", "Head back to long-form learning or return to 21."},
            {"Impulse Caught", "Nice catch — stay locked in.", "You're one tap away from getting back to real progress."},
            {"Deep Focus Only", "Short clips drain long focus.", "Step away from Shorts and keep your momentum."}
    };

    private static volatile AppBlockerService instance = null;
    private static volatile boolean hostAppInForeground = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private WindowManager windowManager;
    private PowerManager powerManager;
    private KeyguardManager keyguardManager;

    private View overlayView = null;
    private String overlayPkg = "";
    private boolean overlayIsShorts = false;
    private long overlayShownAtMs = 0L;
    private Runnable pendingHideRunnable = null;
    private int lastAppMsgIdx = -1;
    private int lastShortsMsgIdx = -1;

    private volatile String dismissGracePkg = "";
    private volatile long dismissGraceUntilMs = 0L;
    private volatile long boostWatchdogUntilMs = 0L;

    private String lastRawCfg = "";
    private JSONObject cachedCfg = new JSONObject();
    private final Set<String> blockedPkgs = new HashSet<>();
    private final Map<String, Integer> dailyLimitsMin = new HashMap<>();
    private final Set<String> safeSystemPkgs = new HashSet<>();
    private final Set<String> launcherPkgs = new HashSet<>();

    private long lastShortsCheckMs = 0L;
    private long lastShortsBlockMs = 0L;
    private long lastAppContentCheckMs = 0L;
    private long lastHomeBounceMs = 0L;
    private long lastAppBlockLogMs = 0L;
    private String lastAppBlockLogPkg = "";
    private long lastUsageRefreshMs = 0L;
    private final Map<String, Long> cachedUsageMs = new HashMap<>();

    private boolean receiversRegistered = false;
    private final BroadcastReceiver systemStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                stopWatchdog();
                dismissGracePkg = "";
                dismissGraceUntilMs = 0L;
                if (overlayView != null && !TEST_PREVIEW_PKG.equals(overlayPkg)) {
                    hideOverlayInternal();
                }
            } else if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                dismissGracePkg = "";
                dismissGraceUntilMs = 0L;
                boostWatchdogUntilMs = System.currentTimeMillis() + 6000L;
                reloadConfigIfNeeded(false);
                if (needsWatchdogMonitoring()) {
                    scheduleWatchdog();
                    mainHandler.post(() -> evaluateCurrentForegroundState(null, true));
                    mainHandler.postDelayed(() -> {
                        if (isScreenInteractive() && !isDeviceLocked()) {
                            evaluateCurrentForegroundState(null, true);
                        }
                    }, 450L);
                }
            }
        }
    };

    private final BroadcastReceiver packageChangeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            dismissGracePkg = "";
            dismissGraceUntilMs = 0L;
            boostWatchdogUntilMs = System.currentTimeMillis() + 5000L;
            reloadConfigIfNeeded(true);
            if (needsWatchdogMonitoring() && isScreenInteractive() && !isDeviceLocked()) {
                scheduleWatchdog();
                mainHandler.postDelayed(() -> evaluateCurrentForegroundState(null, true), 300L);
            }
        }
    };

    private boolean watchdogScheduled = false;
    private final Runnable watchdogRunnable = new Runnable() {
        @Override
        public void run() {
            watchdogScheduled = false;
            try {
                if (!isScreenInteractive() || isDeviceLocked()) {
                    if (overlayView != null && !TEST_PREVIEW_PKG.equals(overlayPkg)) {
                        hideOverlayInternal();
                    }
                    return;
                }
                reloadConfigIfNeeded(false);
                if (!needsWatchdogMonitoring() && overlayView == null) return;
                // Always verify active foreground directly (self-heals stale hostAppInForeground or missed cold-start events!)
                evaluateCurrentForegroundState(null, true);
                scheduleWatchdog();
            } catch (Throwable ignored) {
                if (needsWatchdogMonitoring() && isScreenInteractive()) {
                    scheduleWatchdog();
                }
            }
        }
    };

    public static AppBlockerService getInstance() {
        return instance;
    }

    public static void setHostAppInForeground(final boolean inForeground) {
        hostAppInForeground = inForeground;
        AppBlockerService svc = instance;
        if (svc != null) {
            if (inForeground) {
                svc.mainHandler.post(() -> {
                    if (!TEST_PREVIEW_PKG.equals(svc.overlayPkg)) {
                        svc.hideOverlayInternal();
                    }
                });
            } else {
                svc.boostWatchdogUntilMs = System.currentTimeMillis() + 5000L;
                svc.mainHandler.post(() -> {
                    svc.reloadConfigIfNeeded(false);
                    if (svc.needsWatchdogMonitoring() && svc.isScreenInteractive() && !svc.isDeviceLocked()) {
                        svc.scheduleWatchdog();
                        svc.evaluateCurrentForegroundState(null, true);
                    }
                });
            }
        }
    }

    public static void onConfigUpdated(final String configJson) {
        AppBlockerService svc = instance;
        if (svc != null && configJson != null) {
            svc.applyConfigJson(configJson);
            svc.resetThrottleState();
            svc.boostWatchdogUntilMs = System.currentTimeMillis() + 5000L;
            svc.mainHandler.post(() -> {
                if (svc.needsWatchdogMonitoring()) {
                    svc.scheduleWatchdog();
                    if (!svc.isDeviceLocked()) {
                        svc.evaluateCurrentForegroundState(null, true);
                    }
                } else if (svc.overlayView != null && !TEST_PREVIEW_PKG.equals(svc.overlayPkg)) {
                    svc.hideOverlayInternal();
                }
            });
        }
    }

    private void resetThrottleState() {
        dismissGracePkg = "";
        dismissGraceUntilMs = 0L;
        lastAppContentCheckMs = 0L;
        lastShortsCheckMs = 0L;
        lastShortsBlockMs = 0L;
        lastHomeBounceMs = 0L;
        lastAppBlockLogMs = 0L;
        lastAppBlockLogPkg = "";
    }

    private void registerSafeReceivers() {
        if (receiversRegistered) return;
        try {
            IntentFilter sysFilter = new IntentFilter();
            sysFilter.addAction(Intent.ACTION_SCREEN_ON);
            sysFilter.addAction(Intent.ACTION_SCREEN_OFF);
            sysFilter.addAction(Intent.ACTION_USER_PRESENT);

            IntentFilter pkgFilter = new IntentFilter();
            pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
            pkgFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
            pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            pkgFilter.addDataScheme("package");

            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(systemStateReceiver, sysFilter, Context.RECEIVER_NOT_EXPORTED);
                registerReceiver(packageChangeReceiver, pkgFilter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(systemStateReceiver, sysFilter);
                registerReceiver(packageChangeReceiver, pkgFilter);
            }
            receiversRegistered = true;
        } catch (Throwable ignored) {}
    }

    private void unregisterSafeReceivers() {
        if (!receiversRegistered) return;
        receiversRegistered = false;
        try { unregisterReceiver(systemStateReceiver); } catch (Throwable ignored) {}
        try { unregisterReceiver(packageChangeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        hostAppInForeground = false;
        lastRawCfg = "";
        resetThrottleState();
        boostWatchdogUntilMs = System.currentTimeMillis() + 6000L;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        keyguardManager = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        buildSafeSystemAllowlist();
        registerSafeReceivers();
        reloadConfigIfNeeded(true);
        if (needsWatchdogMonitoring()) {
            scheduleWatchdog();
            mainHandler.postDelayed(() -> {
                if (isScreenInteractive() && !isDeviceLocked()) {
                    evaluateCurrentForegroundState(null, true);
                }
            }, 300L);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        // Self-heal immediately when user swipes 21 or clears Recents
        hostAppInForeground = false;
        resetThrottleState();
        boostWatchdogUntilMs = System.currentTimeMillis() + 8000L;
        reloadConfigIfNeeded(true);
        if (overlayView != null && !TEST_PREVIEW_PKG.equals(overlayPkg)) {
            hideOverlay();
        }
        if (needsWatchdogMonitoring() && isScreenInteractive() && !isDeviceLocked()) {
            scheduleWatchdog();
            mainHandler.postDelayed(() -> evaluateCurrentForegroundState(null, true), 500L);
        }
    }

    @Override
    public void onDestroy() {
        unregisterSafeReceivers();
        stopWatchdog();
        hideOverlay();
        hostAppInForeground = false;
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        stopWatchdog();
        hideOverlay();
    }

    private boolean isScreenInteractive() {
        try {
            if (powerManager == null) powerManager = (PowerManager) getSystemService(POWER_SERVICE);
            if (powerManager == null) return true;
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH
                    ? powerManager.isInteractive()
                    : powerManager.isScreenOn();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean isDeviceLocked() {
        try {
            if (keyguardManager == null) keyguardManager = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (keyguardManager == null) return false;
            return keyguardManager.isKeyguardLocked();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean needsWatchdogMonitoring() {
        long now = System.currentTimeMillis();
        boolean masterEnabled = cachedCfg.optBoolean("enabled", true);
        boolean alwaysBlock = masterEnabled && cachedCfg.optBoolean("alwaysBlock", false);
        boolean sessionActive = masterEnabled && isAnySessionActive(now);
        boolean scheduleActive = cachedCfg.optBoolean("scheduleEnabled", false);
        boolean hasLimits = !dailyLimitsMin.isEmpty();
        boolean hasBlocked = !blockedPkgs.isEmpty();
        boolean shortsOn = cachedCfg.optBoolean("shortsBlockEnabled", true);
        return (hasBlocked && (alwaysBlock || sessionActive || scheduleActive)) || hasLimits || shortsOn;
    }

    private void scheduleWatchdog() {
        if (watchdogScheduled) return;
        watchdogScheduled = true;
        long now = System.currentTimeMillis();
        long intervalMs;
        if (now < boostWatchdogUntilMs) {
            intervalMs = 650L;
        } else if (overlayView != null || !dailyLimitsMin.isEmpty()) {
            intervalMs = 1000L;
        } else {
            intervalMs = 1400L;
        }
        mainHandler.postDelayed(watchdogRunnable, intervalMs);
    }

    private void stopWatchdog() {
        watchdogScheduled = false;
        mainHandler.removeCallbacks(watchdogRunnable);
    }

    private boolean isOverlayActuallyVisible() {
        if (overlayView == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT && !overlayView.isAttachedToWindow()) {
            return false;
        }
        return overlayView.getWindowVisibility() == View.VISIBLE;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private String[] nextShieldMessage(boolean isShortsMode) {
        String[][] pool = isShortsMode ? SHORTS_BLOCK_MESSAGES : APP_BLOCK_MESSAGES;
        int prev = isShortsMode ? lastShortsMsgIdx : lastAppMsgIdx;
        int idx = random.nextInt(pool.length);
        if (pool.length > 1 && idx == prev) {
            idx = (idx + 1 + random.nextInt(pool.length - 1)) % pool.length;
        }
        if (isShortsMode) lastShortsMsgIdx = idx;
        else lastAppMsgIdx = idx;
        return pool[idx];
    }

    private int getTotalSavesToday() {
        try {
            SharedPreferences sp = prefs();
            if (!todayKey().equals(sp.getString(KEY_STATS_DATE, ""))) return 0;
            return sp.getInt(KEY_BLOCKED_TODAY, 0) + sp.getInt(KEY_SHORTS_TODAY, 0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void buildSafeSystemAllowlist() {
        safeSystemPkgs.clear();
        launcherPkgs.clear();
        safeSystemPkgs.add(getPackageName());
        safeSystemPkgs.add("com.android.settings");
        safeSystemPkgs.add("com.android.systemui");
        safeSystemPkgs.add("com.android.phone");
        safeSystemPkgs.add("com.android.dialer");
        safeSystemPkgs.add("com.google.android.dialer");
        safeSystemPkgs.add("com.android.contacts");
        safeSystemPkgs.add("com.google.android.contacts");
        safeSystemPkgs.add("com.android.emergency");
        safeSystemPkgs.add("com.android.packageinstaller");
        safeSystemPkgs.add("com.google.android.packageinstaller");
        safeSystemPkgs.add("com.android.permissioncontroller");
        safeSystemPkgs.add("com.google.android.permissioncontroller");
        try {
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            PackageManager pm = getPackageManager();
            List<ResolveInfo> launchers = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
            for (ResolveInfo ri : launchers) {
                if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                    launcherPkgs.add(ri.activityInfo.packageName);
                    safeSystemPkgs.add(ri.activityInfo.packageName);
                }
            }
        } catch (Throwable ignored) {}
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private void reloadConfigIfNeeded(boolean force) {
        String raw = prefs().getString(KEY_CONFIG, "");
        if (raw == null || raw.isEmpty()) return;
        if (!force && raw.equals(lastRawCfg)) return;
        applyConfigJson(raw);
    }

    private synchronized void applyConfigJson(String raw) {
        if (raw == null || raw.isEmpty()) return;
        try {
            JSONObject obj = new JSONObject(raw);
            lastRawCfg = raw;
            cachedCfg = obj;
            blockedPkgs.clear();
            JSONArray arr = obj.optJSONArray("blockedPackages");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    String pkg = arr.optString(i, "").trim();
                    if (!pkg.isEmpty() && !safeSystemPkgs.contains(pkg)) blockedPkgs.add(pkg);
                }
            }
            dailyLimitsMin.clear();
            JSONObject lim = obj.optJSONObject("dailyLimits");
            if (lim != null) {
                Iterator<String> keys = lim.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    int v = lim.optInt(k, 0);
                    if (v > 0 && !safeSystemPkgs.contains(k)) dailyLimitsMin.put(k, v);
                }
            }
        } catch (Throwable ignored) {}
    }

    private boolean isKeyboardOrTransientPkg(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        String lower = pkg.toLowerCase(Locale.US);
        return "com.android.systemui".equals(pkg)
                || lower.contains("inputmethod")
                || lower.contains("keyboard")
                || lower.contains("gboard")
                || lower.contains("swiftkey")
                || lower.contains("honeyboard")
                || lower.contains("screenrecorder")
                || lower.contains("screenshot")
                || lower.contains("floatassistant")
                || lower.contains("exsystemservice")
                || lower.contains("oplus.gesture")
                || lower.contains("coloros.gesture")
                || lower.contains("oplus.safecenter")
                || lower.contains("biometrics");
    }

    /**
     * Collects visible TYPE_APPLICATION windows ordered by true user focus first
     * (isActive -> isFocused -> layer), preventing stale background windows from
     * masking a freshly cold-started app after Recents removal.
     */
    private List<String> getVisibleApplicationPackages() {
        List<String> out = new ArrayList<>();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return out;
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows == null || windows.isEmpty()) return out;
            List<AccessibilityWindowInfo> copy = new ArrayList<>(windows);
            copy.sort((a, b) -> {
                if (a == null && b == null) return 0;
                if (a == null) return 1;
                if (b == null) return -1;
                int actCmp = Boolean.compare(b.isActive(), a.isActive());
                if (actCmp != 0) return actCmp;
                int focCmp = Boolean.compare(b.isFocused(), a.isFocused());
                if (focCmp != 0) return focCmp;
                return Integer.compare(b.getLayer(), a.getLayer());
            });
            for (AccessibilityWindowInfo w : copy) {
                if (w == null) continue;
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo root = null;
                try {
                    root = w.getRoot();
                    if (root != null && root.getPackageName() != null) {
                        String p = root.getPackageName().toString();
                        if (!p.isEmpty() && !isKeyboardOrTransientPkg(p) && !out.contains(p)) {
                            out.add(p);
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    safeRecycle(root);
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private String getActiveRootPackage() {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root != null && root.getPackageName() != null) {
                return root.getPackageName().toString();
            }
        } catch (Throwable ignored) {
        } finally {
            safeRecycle(root);
        }
        return "";
    }

    /**
     * Ultra-fast (<1ms) fallback that reads only the last 6 seconds of UsageEvents
     * when Accessibility windows are temporarily empty during a cold start after
     * removing an app from Recents (especially games / SurfaceView apps).
     */
    private String getRecentForegroundUsagePkg(long now) {
        try {
            UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return "";
            UsageEvents events = usm.queryEvents(now - 6_000L, now);
            if (events == null) return "";
            UsageEvents.Event ev = new UsageEvents.Event();
            String latestResumed = "";
            long latestTs = 0L;
            Set<String> pausedAfter = new HashSet<>();
            while (events.hasNextEvent()) {
                events.getNextEvent(ev);
                String p = ev.getPackageName();
                if (p == null || p.isEmpty() || isKeyboardOrTransientPkg(p)) continue;
                int t = ev.getEventType();
                if (t == UsageEvents.Event.ACTIVITY_RESUMED) {
                    if (ev.getTimeStamp() >= latestTs) {
                        latestTs = ev.getTimeStamp();
                        latestResumed = p;
                        pausedAfter.remove(p);
                    }
                } else if (t == UsageEvents.Event.ACTIVITY_PAUSED || t == UsageEvents.Event.ACTIVITY_STOPPED) {
                    if (p.equals(latestResumed) && ev.getTimeStamp() >= latestTs) {
                        pausedAfter.add(p);
                    }
                }
            }
            if (!latestResumed.isEmpty() && !pausedAfter.contains(latestResumed)) {
                return latestResumed;
            }
        } catch (Throwable ignored) {}
        return "";
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        reloadConfigIfNeeded(false);

        if (isDeviceLocked()) {
            if (overlayView != null && !TEST_PREVIEW_PKG.equals(overlayPkg)) hideOverlay();
            return;
        }

        if (needsWatchdogMonitoring() && isScreenInteractive()) {
            scheduleWatchdog();
        }

        if (TEST_PREVIEW_PKG.equals(overlayPkg) && isOverlayActuallyVisible()) {
            return;
        }

        int evType = event.getEventType();
        String evPkg = event.getPackageName() != null ? event.getPackageName().toString() : "";
        String evCls = event.getClassName() != null ? event.getClassName().toString() : "";

        // Ignore our own overlay window events; never sticky-lock hostAppInForeground here
        if (evPkg.equals(getPackageName())) {
            boolean isMainActivityEvent = evCls.contains("MainActivity") || evCls.contains("BridgeActivity");
            if (isMainActivityEvent && overlayView != null && hostAppInForeground) {
                hideOverlay();
            }
            return;
        }

        // Entering launcher/Recents/SystemUI: boost watchdog briefly so any relaunched app is caught instantly
        if (launcherPkgs.contains(evPkg) || "com.android.systemui".equals(evPkg)) {
            if (!dismissGracePkg.isEmpty()) {
                dismissGracePkg = "";
                dismissGraceUntilMs = 0L;
            }
            boostWatchdogUntilMs = System.currentTimeMillis() + 5000L;
            if (needsWatchdogMonitoring() && isScreenInteractive()) {
                scheduleWatchdog();
            }
        }

        if (!evPkg.isEmpty() && isKeyboardOrTransientPkg(evPkg)) {
            return;
        }

        boolean isWindowSwitch = (evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || evType == AccessibilityEvent.TYPE_WINDOWS_CHANGED);
        if (isWindowSwitch && !evPkg.isEmpty() && !evPkg.equals(getPackageName())) {
            boostWatchdogUntilMs = System.currentTimeMillis() + 4000L;
        }

        evaluateCurrentForegroundState(event, isWindowSwitch);
    }

    private void evaluateCurrentForegroundState(AccessibilityEvent event, boolean isWindowSwitch) {
        long now = System.currentTimeMillis();

        // Self-heal zombie overlay reference if WM detached it externally
        if (overlayView != null && !isOverlayActuallyVisible()) {
            overlayView = null;
            overlayPkg = "";
            overlayIsShorts = false;
        }

        if (TEST_PREVIEW_PKG.equals(overlayPkg) && overlayView != null) {
            return;
        }

        if (isDeviceLocked()) {
            if (overlayView != null) hideOverlay();
            return;
        }

        List<String> appPkgs = getVisibleApplicationPackages();
        String activeRootPkg = getActiveRootPackage();
        String evPkg = (event != null && event.getPackageName() != null) ? event.getPackageName().toString() : "";
        boolean evIsOtherApp = !evPkg.isEmpty() && !evPkg.equals(getPackageName()) && !isKeyboardOrTransientPkg(evPkg);
        boolean evIsBlockedWindowSwitch = isWindowSwitch && evIsOtherApp && (getBlockReasonForPackage(evPkg, now) != null);

        // Determine if 21 itself is genuinely the active foreground app
        boolean hostIsActiveNow = false;
        if (!evIsBlockedWindowSwitch) {
            if (!activeRootPkg.isEmpty()) {
                hostIsActiveNow = getPackageName().equals(activeRootPkg);
            } else if (!appPkgs.isEmpty()) {
                hostIsActiveNow = getPackageName().equals(appPkgs.get(0));
            }
        }

        if (hostIsActiveNow) {
            if (overlayView != null) hideOverlay();
            return;
        }

        if (!appPkgs.isEmpty() || evIsOtherApp || (!activeRootPkg.isEmpty() && !getPackageName().equals(activeRootPkg))) {
            hostAppInForeground = false;
        }

        List<String> candidates = new ArrayList<>();
        if (evIsBlockedWindowSwitch) {
            candidates.add(evPkg);
        }
        if (!activeRootPkg.isEmpty() && !getPackageName().equals(activeRootPkg) && !isKeyboardOrTransientPkg(activeRootPkg) && !candidates.contains(activeRootPkg)) {
            candidates.add(activeRootPkg);
        }
        for (String p : appPkgs) {
            if (!getPackageName().equals(p) && !candidates.contains(p)) {
                candidates.add(p);
            }
        }
        if (evIsOtherApp && !candidates.contains(evPkg)) {
            candidates.add(0, evPkg);
        }

        // Cold-start / game fallback: if Accessibility returned empty or only launcher, check last 6s UsageEvents
        boolean onlyLauncherOrEmpty = candidates.isEmpty() || (candidates.size() == 1 && launcherPkgs.contains(candidates.get(0)));
        if (onlyLauncherOrEmpty && !hostAppInForeground) {
            String recentUsagePkg = getRecentForegroundUsagePkg(now);
            if (!recentUsagePkg.isEmpty() && !getPackageName().equals(recentUsagePkg) && !launcherPkgs.contains(recentUsagePkg) && !candidates.contains(recentUsagePkg)) {
                candidates.add(0, recentUsagePkg);
            }
        }

        if (candidates.isEmpty()) return;

        String topPkg = candidates.get(0);
        if (!dismissGracePkg.isEmpty() && !candidates.contains(dismissGracePkg)) {
            dismissGracePkg = "";
            dismissGraceUntilMs = 0L;
        }

        // 1. Blocked app check (covers split-screen & cold starts after Recents removal)
        String blockedHitPkg = null;
        String blockReason = null;
        for (String p : candidates) {
            if (safeSystemPkgs.contains(p)) continue;
            String r = getBlockReasonForPackage(p, now);
            if (r != null) {
                blockedHitPkg = p;
                blockReason = r;
                break;
            }
        }

        if (blockedHitPkg != null && blockReason != null) {
            if (blockedHitPkg.equals(dismissGracePkg) && now < dismissGraceUntilMs) {
                return;
            }

            if (isOverlayActuallyVisible() && blockedHitPkg.equals(overlayPkg) && !overlayIsShorts) {
                cancelPendingHide();
                return;
            }

            if (!isWindowSwitch && (now - lastAppContentCheckMs) < 180L) {
                return;
            }
            lastAppContentCheckMs = now;

            String action = cachedCfg.optString("blockAction", "overlay");
            String label = resolveAppLabel(blockedHitPkg);
            if (now - lastAppBlockLogMs > 2500L || !blockedHitPkg.equals(lastAppBlockLogPkg)) {
                lastAppBlockLogMs = now;
                lastAppBlockLogPkg = blockedHitPkg;
                recordBlockedEvent(blockedHitPkg, label, blockReason, false);
            }

            String[] msg = nextShieldMessage(false);
            if ("home".equals(action)) {
                hideOverlay();
                if (now - lastHomeBounceMs > 850L) {
                    lastHomeBounceMs = now;
                    performGlobalAction(GLOBAL_ACTION_HOME);
                    showBriefToast(msg[0] + " — " + msg[1]);
                }
            } else {
                String appPillText = "daily_limit".equals(blockReason)
                        ? (label + " · Daily limit reached")
                        : (label + " is blocked");
                String customHint = cachedCfg.optString("goalHint", "");
                if (customHint == null) customHint = "";
                customHint = customHint.trim();
                String subQuote = (!customHint.isEmpty() && !"Stay on target. Return to 21.".equals(customHint))
                        ? customHint
                        : msg[2];
                showFullscreenBlockShield(blockedHitPkg, "APP SHIELD ACTIVE", msg[0], msg[1], appPillText, subQuote, false);
            }
            return;
        }

        // 2. YouTube Shorts Shield
        if (YT_PKG.equals(topPkg) || candidates.contains(YT_PKG)) {
            boolean shortsEnabled = cachedCfg.optBoolean("shortsBlockEnabled", true);
            boolean shortsAlwaysOn = cachedCfg.optBoolean("shortsAlwaysOn", true);
            boolean anyShieldActive = shortsAlwaysOn || isAlwaysOrSessionOrScheduleActive(now);
            if (shortsEnabled && anyShieldActive) {
                if (now - lastShortsCheckMs >= 220L) {
                    lastShortsCheckMs = now;
                    if (isYouTubeShortsVisibleNow()) {
                        if (now - lastShortsBlockMs >= 1100L) {
                            lastShortsBlockMs = now;
                            recordBlockedEvent(YT_PKG, "YouTube Shorts", "youtube_shorts", true);
                            String[] msg = nextShieldMessage(true);
                            String shortsAction = cachedCfg.optString("shortsAction", "back");
                            if ("overlay".equals(shortsAction)) {
                                showFullscreenBlockShield(YT_PKG, "SHORTS SHIELD", msg[0], msg[1], "YouTube Shorts is blocked", msg[2], true);
                            } else {
                                performGlobalAction(GLOBAL_ACTION_BACK);
                                showBriefToast(msg[0] + " — " + msg[1]);
                            }
                        }
                    } else if (overlayView != null && YT_PKG.equals(overlayPkg) && overlayIsShorts) {
                        hideOverlay();
                    }
                }
                return;
            }
        }

        // 3. Browser YouTube Shorts Shield
        if ("com.android.chrome".equals(topPkg) || "com.brave.browser".equals(topPkg) || "com.microsoft.emmx".equals(topPkg)) {
            boolean shortsEnabled = cachedCfg.optBoolean("shortsBlockEnabled", true);
            boolean shortsAlwaysOn = cachedCfg.optBoolean("shortsAlwaysOn", true);
            boolean browserShorts = cachedCfg.optBoolean("blockBrowserShorts", true);
            if (shortsEnabled && browserShorts && (shortsAlwaysOn || isAlwaysOrSessionOrScheduleActive(now))) {
                if (now - lastShortsCheckMs >= 350L) {
                    lastShortsCheckMs = now;
                    if (isBrowserOnYouTubeShorts()) {
                        if (now - lastShortsBlockMs >= 1300L) {
                            lastShortsBlockMs = now;
                            recordBlockedEvent(topPkg, "YouTube Shorts (Web)", "youtube_shorts", true);
                            String[] msg = nextShieldMessage(true);
                            performGlobalAction(GLOBAL_ACTION_BACK);
                            showBriefToast(msg[0] + " — " + msg[1]);
                        }
                        return;
                    }
                }
            }
        }

        // 4. Hide any lingering overlay when blocked app is gone
        if (overlayView != null && !TEST_PREVIEW_PKG.equals(overlayPkg)) {
            boolean overlayStillPresent = !candidates.isEmpty() && candidates.contains(overlayPkg);
            if (!overlayStillPresent && (now - overlayShownAtMs) > 220L) {
                hideOverlay();
            }
        }
    }

    private String getBlockReasonForPackage(String pkg, long now) {
        if (pkg == null || pkg.isEmpty() || safeSystemPkgs.contains(pkg)) return null;

        boolean masterEnabled = cachedCfg.optBoolean("enabled", true);
        boolean alwaysBlock = cachedCfg.optBoolean("alwaysBlock", false);
        boolean focusOnlyActive = cachedCfg.has("focusSessionActive")
                ? (cachedCfg.optBoolean("focusSessionActive", false) && isSessionNotExpired(now))
                : isFocusSessionActive(now);
        boolean sessionActive = isFocusSessionActive(now);
        boolean scheduleActive = isScheduleActiveNow();

        if (blockedPkgs.contains(pkg)) {
            if (masterEnabled && (alwaysBlock || focusOnlyActive || sessionActive || scheduleActive)) {
                if (focusOnlyActive) return "focus_session";
                if (alwaysBlock) return "always_on";
                if (scheduleActive) return "schedule";
                return "always_on";
            }
            if (scheduleActive) return "schedule";
        }

        if (dailyLimitsMin.containsKey(pkg)) {
            int limitMin = dailyLimitsMin.get(pkg);
            long usedMs = getTodayUsageMs(pkg, now);
            if (usedMs >= limitMin * 60_000L) {
                return "daily_limit";
            }
        }
        return null;
    }

    private boolean isAlwaysOrSessionOrScheduleActive(long now) {
        boolean masterEnabled = cachedCfg.optBoolean("enabled", true);
        return (masterEnabled && (cachedCfg.optBoolean("alwaysBlock", false) || isAnySessionActive(now)))
                || isScheduleActiveNow();
    }

    private boolean isAnySessionActive(long now) {
        if (cachedCfg.has("focusSessionActive")) {
            return (cachedCfg.optBoolean("focusSessionActive", false) || cachedCfg.optBoolean("sessionActive", false))
                    && isSessionNotExpired(now);
        }
        return isFocusSessionActive(now);
    }

    private boolean isBrowserOnYouTubeShorts() {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) return false;
            for (String urlId : BROWSER_URL_IDS) {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(urlId);
                if (nodes == null || nodes.isEmpty()) continue;
                boolean hit = false;
                for (AccessibilityNodeInfo n : nodes) {
                    if (n != null && n.getText() != null) {
                        String u = n.getText().toString().toLowerCase(Locale.US);
                        if (u.contains("youtube.com/shorts/")) {
                            hit = true;
                            break;
                        }
                    }
                }
                recycleList(nodes);
                if (hit) return true;
            }
        } catch (Throwable ignored) {
        } finally {
            safeRecycle(root);
        }
        return false;
    }

    private boolean isSessionNotExpired(long now) {
        long endWall = cachedCfg.optLong("sessionEndWallMs", 0L);
        return endWall == 0L || now < endWall;
    }

    private boolean isFocusSessionActive(long now) {
        if (!cachedCfg.optBoolean("sessionActive", false)) return false;
        return isSessionNotExpired(now);
    }

    private boolean isScheduleActiveNow() {
        if (!cachedCfg.optBoolean("scheduleEnabled", false)) return false;
        String s = cachedCfg.optString("scheduleStart", "06:00");
        String e = cachedCfg.optString("scheduleEnd", "22:00");
        try {
            String[] sp = s.split(":");
            String[] ep = e.split(":");
            int sm = Integer.parseInt(sp[0]) * 60 + Integer.parseInt(sp[1]);
            int em = Integer.parseInt(ep[0]) * 60 + Integer.parseInt(ep[1]);
            Calendar cal = Calendar.getInstance();
            int cur = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
            if (sm == em) return false;
            return sm < em ? (cur >= sm && cur < em) : (cur >= sm || cur < em);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isYouTubeShortsVisibleNow() {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) return false;
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int screenH = dm.heightPixels;
            int screenW = dm.widthPixels;
            Rect r = new Rect();

            List<AccessibilityNodeInfo> searchNodes = root.findAccessibilityNodeInfosByViewId(YT_SEARCH_INPUT_ID);
            if (searchNodes != null && !searchNodes.isEmpty()) {
                boolean searching = false;
                for (AccessibilityNodeInfo sn : searchNodes) {
                    if (sn != null && sn.isVisibleToUser() && sn.isFocused()) { searching = true; break; }
                }
                recycleList(searchNodes);
                if (searching) return false;
            }

            List<AccessibilityNodeInfo> longNodes = root.findAccessibilityNodeInfosByViewId(YT_LONG_PLAYER_ID);
            if (longNodes != null) {
                for (AccessibilityNodeInfo ln : longNodes) {
                    if (ln != null && ln.isVisibleToUser()) {
                        ln.getBoundsInScreen(r);
                        if (r.height() >= screenH * 0.18 && r.width() >= screenW * 0.5) {
                            recycleList(longNodes);
                            return false;
                        }
                    }
                }
                recycleList(longNodes);
            }

            for (String viewId : YT_SHORTS_VIEW_IDS) {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(viewId);
                if (nodes == null || nodes.isEmpty()) continue;
                boolean found = false;
                for (AccessibilityNodeInfo n : nodes) {
                    if (n != null && n.isVisibleToUser()) {
                        n.getBoundsInScreen(r);
                        if (r.height() >= screenH * 0.45 && r.width() >= screenW * 0.55) {
                            found = true;
                            break;
                        }
                    }
                }
                recycleList(nodes);
                if (found) return true;
            }
        } catch (Throwable ignored) {
        } finally {
            safeRecycle(root);
        }
        return false;
    }

    private void recycleList(List<AccessibilityNodeInfo> list) {
        if (Build.VERSION.SDK_INT >= 34 || list == null) return;
        for (AccessibilityNodeInfo n : list) safeRecycle(n);
    }

    private void safeRecycle(AccessibilityNodeInfo n) {
        if (n != null && Build.VERSION.SDK_INT < 34) {
            try { n.recycle(); } catch (Throwable ignored) {}
        }
    }

    private long getTodayUsageMs(String targetPkg, long now) {
        if (now - lastUsageRefreshMs > 30_000L) {
            lastUsageRefreshMs = now;
            cachedUsageMs.clear();
            cachedUsageMs.putAll(getUsageSnapshot(this));
        }
        Long val = cachedUsageMs.get(targetPkg);
        return val != null ? val : 0L;
    }

    private static volatile long lastStaticUsageMs = 0L;
    private static volatile Map<String, Long> cachedStaticUsage = new HashMap<>();

    public static Map<String, Long> getUsageSnapshot(Context ctx) {
        long nowCheck = System.currentTimeMillis();
        if (nowCheck - lastStaticUsageMs < 20_000L && !cachedStaticUsage.isEmpty()) {
            return new HashMap<>(cachedStaticUsage);
        }
        Map<String, Long> totals = new HashMap<>();
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return totals;
            long now = System.currentTimeMillis();
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            UsageEvents events = usm.queryEvents(cal.getTimeInMillis(), now);
            UsageEvents.Event ev = new UsageEvents.Event();
            Map<String, Long> openTs = new HashMap<>();
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(ev);
                String p = ev.getPackageName();
                if (p == null) continue;
                int t = ev.getEventType();
                if (t == UsageEvents.Event.ACTIVITY_RESUMED) {
                    openTs.put(p, ev.getTimeStamp());
                } else if (t == UsageEvents.Event.ACTIVITY_PAUSED || t == UsageEvents.Event.ACTIVITY_STOPPED) {
                    Long st = openTs.remove(p);
                    if (st != null && ev.getTimeStamp() > st) {
                        totals.put(p, totals.getOrDefault(p, 0L) + (ev.getTimeStamp() - st));
                    }
                }
            }
            for (Map.Entry<String, Long> e : openTs.entrySet()) {
                if (now > e.getValue()) totals.put(e.getKey(), totals.getOrDefault(e.getKey(), 0L) + (now - e.getValue()));
            }
            lastStaticUsageMs = now;
            cachedStaticUsage = new HashMap<>(totals);
        } catch (Throwable ignored) {}
        return totals;
    }

    private String resolveAppLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable ignored) {
            return pkg;
        }
    }

    private String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private void recordBlockedEvent(String pkg, String label, String reason, boolean isShorts) {
        try {
            SharedPreferences sp = prefs();
            String today = todayKey();
            int blk = sp.getInt(KEY_BLOCKED_TODAY, 0);
            int sht = sp.getInt(KEY_SHORTS_TODAY, 0);
            if (!today.equals(sp.getString(KEY_STATS_DATE, ""))) {
                blk = 0;
                sht = 0;
            }
            if (isShorts) sht++; else blk++;

            JSONArray arr;
            try { arr = new JSONArray(sp.getString(KEY_EVENTS, "[]")); } catch (Throwable t) { arr = new JSONArray(); }
            JSONObject ev = new JSONObject();
            ev.put("packageName", pkg);
            ev.put("label", label);
            ev.put("reason", reason);
            ev.put("ts", System.currentTimeMillis());
            arr.put(ev);
            while (arr.length() > 60) arr.remove(0);

            sp.edit()
                    .putString(KEY_STATS_DATE, today)
                    .putInt(KEY_BLOCKED_TODAY, blk)
                    .putInt(KEY_SHORTS_TODAY, sht)
                    .putString(KEY_EVENTS, arr.toString())
                    .apply();
        } catch (Throwable ignored) {}
    }

    private void showBriefToast(final String text) {
        mainHandler.post(() -> Toast.makeText(getApplicationContext(), text, Toast.LENGTH_SHORT).show());
    }

    public void showTestOverlay() {
        String[] msg = nextShieldMessage(false);
        String hint = cachedCfg.optString("goalHint", "");
        String subQuote = (hint != null && !hint.trim().isEmpty()) ? hint.trim() : msg[2];
        showFullscreenBlockShield(TEST_PREVIEW_PKG, "SHIELD PREVIEW", msg[0], msg[1], "Preview · Distracting App", subQuote, false);
    }

    private void cancelPendingHide() {
        if (pendingHideRunnable != null) {
            mainHandler.removeCallbacks(pendingHideRunnable);
            pendingHideRunnable = null;
        }
    }

    private void scheduleSmoothHide(long delayMs) {
        cancelPendingHide();
        pendingHideRunnable = () -> {
            pendingHideRunnable = null;
            hideOverlayInternal();
        };
        mainHandler.postDelayed(pendingHideRunnable, delayMs);
    }

    private void showFullscreenBlockShield(
            final String pkg,
            final String pillTag,
            final String headline,
            final String accentLine,
            final String appLabelLine,
            final String quoteLine,
            final boolean isShortsMode) {

        mainHandler.post(() -> {
            cancelPendingHide();
            if (windowManager == null) {
                windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
            }
            if (isOverlayActuallyVisible() && pkg.equals(overlayPkg) && overlayIsShorts == isShortsMode) {
                return;
            }
            hideOverlayInternal();
            overlayPkg = pkg;
            overlayIsShorts = isShortsMode;
            overlayShownAtMs = System.currentTimeMillis();

            int savesToday = getTotalSavesToday();
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int topSafePad = dp(44);
            int botSafePad = dp(34);
            int sidePad = dp(24);
            int maxContentW = Math.min(dm.widthPixels - (sidePad * 2), dp(420));

            final FrameLayout root = new FrameLayout(this);
            GradientDrawable screenBg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    isShortsMode
                            ? new int[]{Color.parseColor("#230A14"), Color.parseColor("#0D070C"), Color.parseColor("#060508")}
                            : new int[]{Color.parseColor("#1D1036"), Color.parseColor("#0B0716"), Color.parseColor("#06050A")}
            );
            root.setBackground(screenBg);
            root.setClickable(true);
            root.setFocusable(true);
            root.setFocusableInTouchMode(true);

            // Never allow stale overlayView if Android/WM detaches the window externally
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {}

                @Override
                public void onViewDetachedFromWindow(View v) {
                    if (overlayView == v) {
                        overlayView = null;
                        overlayPkg = "";
                        overlayIsShorts = false;
                    }
                }
            });

            root.setOnKeyListener((v, keyCode, keyEvent) -> {
                if (keyCode == KeyEvent.KEYCODE_BACK && keyEvent.getAction() == KeyEvent.ACTION_UP) {
                    if (TEST_PREVIEW_PKG.equals(pkg)) {
                        hideOverlayInternal();
                    } else if (isShortsMode) {
                        lastShortsBlockMs = System.currentTimeMillis();
                        hideOverlayInternal();
                        performGlobalAction(GLOBAL_ACTION_BACK);
                    } else {
                        dismissGracePkg = pkg;
                        dismissGraceUntilMs = System.currentTimeMillis() + 450L;
                        boostWatchdogUntilMs = System.currentTimeMillis() + 5000L;
                        performGlobalAction(GLOBAL_ACTION_HOME);
                        scheduleSmoothHide(140L);
                    }
                    return true;
                }
                return false;
            });

            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setVerticalScrollBarEnabled(false);

            LinearLayout page = new LinearLayout(this);
            page.setOrientation(LinearLayout.VERTICAL);
            page.setGravity(Gravity.CENTER_HORIZONTAL);
            page.setPadding(sidePad, topSafePad, sidePad, botSafePad);

            // Top bar
            LinearLayout topBar = new LinearLayout(this);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
            page.addView(topBar, new LinearLayout.LayoutParams(maxContentW, LinearLayout.LayoutParams.WRAP_CONTENT));

            TextView badge = new TextView(this);
            badge.setText("\u25CF  " + pillTag);
            badge.setTextColor(Color.parseColor(isShortsMode ? "#FDA4AF" : "#DDD6FE"));
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            badge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            badge.setLetterSpacing(0.16f);
            badge.setPadding(dp(12), dp(6), dp(12), dp(6));
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setColor(Color.parseColor(isShortsMode ? "#33E11D48" : "#337C3AED"));
            badgeBg.setCornerRadius(dp(99));
            badgeBg.setStroke(dp(1), Color.parseColor(isShortsMode ? "#66FB7185" : "#66A78BFA"));
            badge.setBackground(badgeBg);
            topBar.addView(badge, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            topBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

            TextView savesPill = new TextView(this);
            savesPill.setText(savesToday > 0 ? (savesToday + (savesToday == 1 ? " save today" : " saves today")) : "Shield Live");
            savesPill.setTextColor(Color.parseColor("#6EE7B7"));
            savesPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            savesPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            savesPill.setPadding(dp(11), dp(6), dp(11), dp(6));
            GradientDrawable savesBg = new GradientDrawable();
            savesBg.setColor(Color.parseColor("#1F10B981"));
            savesBg.setCornerRadius(dp(99));
            savesBg.setStroke(dp(1), Color.parseColor("#4D34D399"));
            savesPill.setBackground(savesBg);
            topBar.addView(savesPill, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            // Center stage
            LinearLayout centerStage = new LinearLayout(this);
            centerStage.setOrientation(LinearLayout.VERTICAL);
            centerStage.setGravity(Gravity.CENTER);
            centerStage.setPadding(0, dp(24), 0, dp(24));
            page.addView(centerStage, new LinearLayout.LayoutParams(maxContentW, 0, 1f));

            FrameLayout halo = new FrameLayout(this);
            GradientDrawable outerHalo = new GradientDrawable();
            outerHalo.setShape(GradientDrawable.OVAL);
            outerHalo.setColor(Color.parseColor(isShortsMode ? "#1AE11D48" : "#1F7C3AED"));
            outerHalo.setStroke(dp(1), Color.parseColor(isShortsMode ? "#4DFB7185" : "#4DC4B5FD"));
            halo.setBackground(outerHalo);

            TextView emblem = new TextView(this);
            emblem.setText("21");
            emblem.setTextColor(Color.parseColor("#34D399"));
            emblem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
            emblem.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            emblem.setGravity(Gravity.CENTER);
            GradientDrawable emblemBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.parseColor("#3310B981"), Color.parseColor(isShortsMode ? "#33E11D48" : "#3D7C3AED")}
            );
            emblemBg.setShape(GradientDrawable.OVAL);
            emblemBg.setStroke(dp(2), Color.parseColor("#9934D399"));
            emblem.setBackground(emblemBg);
            halo.addView(emblem, new FrameLayout.LayoutParams(dp(74), dp(74), Gravity.CENTER));
            centerStage.addView(halo, new LinearLayout.LayoutParams(dp(100), dp(100)));

            if (appLabelLine != null && !appLabelLine.isEmpty()) {
                TextView appPill = new TextView(this);
                appPill.setText(appLabelLine);
                appPill.setTextColor(Color.parseColor("#F4F4F5"));
                appPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                appPill.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
                appPill.setPadding(dp(16), dp(7), dp(16), dp(7));
                GradientDrawable appBg = new GradientDrawable();
                appBg.setColor(Color.parseColor("#16FFFFFF"));
                appBg.setCornerRadius(dp(99));
                appBg.setStroke(dp(1), Color.parseColor("#28FFFFFF"));
                appPill.setBackground(appBg);
                LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                apLp.topMargin = dp(22);
                centerStage.addView(appPill, apLp);
            }

            TextView headTv = new TextView(this);
            headTv.setText(headline);
            headTv.setTextColor(Color.WHITE);
            headTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
            headTv.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
            headTv.setGravity(Gravity.CENTER);
            headTv.setLineSpacing(dp(2), 1.05f);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hLp.topMargin = dp(18);
            centerStage.addView(headTv, hLp);

            TextView accentTv = new TextView(this);
            accentTv.setText(accentLine);
            accentTv.setTextColor(Color.parseColor(isShortsMode ? "#FDA4AF" : "#34D399"));
            accentTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            accentTv.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
            accentTv.setGravity(Gravity.CENTER);
            accentTv.setLineSpacing(dp(2), 1.15f);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            aLp.topMargin = dp(8);
            centerStage.addView(accentTv, aLp);

            if (quoteLine != null && !quoteLine.isEmpty()) {
                TextView goalTv = new TextView(this);
                goalTv.setText(quoteLine);
                goalTv.setTextColor(Color.parseColor("#D4D4D8"));
                goalTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                goalTv.setGravity(Gravity.CENTER);
                goalTv.setLineSpacing(dp(2), 1.25f);
                goalTv.setPadding(dp(18), dp(14), dp(18), dp(14));
                GradientDrawable goalBg = new GradientDrawable();
                goalBg.setColor(Color.parseColor("#10FFFFFF"));
                goalBg.setCornerRadius(dp(18));
                goalBg.setStroke(dp(1), Color.parseColor(isShortsMode ? "#38FB7185" : "#38A78BFA"));
                goalTv.setBackground(goalBg);
                LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                gLp.topMargin = dp(22);
                centerStage.addView(goalTv, gLp);
            }

            // Bottom dock
            LinearLayout bottomDock = new LinearLayout(this);
            bottomDock.setOrientation(LinearLayout.VERTICAL);
            bottomDock.setGravity(Gravity.CENTER_HORIZONTAL);
            page.addView(bottomDock, new LinearLayout.LayoutParams(maxContentW, LinearLayout.LayoutParams.WRAP_CONTENT));

            Button primaryBtn = new Button(this);
            primaryBtn.setText(isShortsMode ? "Back to Long-Form YouTube" : TEST_PREVIEW_PKG.equals(pkg) ? "Looks Great · Close Preview" : "Back to 21");
            primaryBtn.setTextColor(Color.WHITE);
            primaryBtn.setAllCaps(false);
            primaryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            primaryBtn.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
            GradientDrawable btnBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    isShortsMode
                            ? new int[]{Color.parseColor("#E11D48"), Color.parseColor("#BE123C")}
                            : new int[]{Color.parseColor("#8B5CF6"), Color.parseColor("#6D28D9")}
            );
            btnBg.setCornerRadius(dp(18));
            primaryBtn.setBackground(btnBg);
            primaryBtn.setPadding(dp(20), dp(15), dp(20), dp(15));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                primaryBtn.setElevation(dp(8));
            }
            primaryBtn.setOnClickListener(v -> {
                if (TEST_PREVIEW_PKG.equals(pkg)) {
                    hideOverlayInternal();
                    return;
                }
                if (isShortsMode) {
                    lastShortsBlockMs = System.currentTimeMillis();
                    hideOverlayInternal();
                    performGlobalAction(GLOBAL_ACTION_BACK);
                } else {
                    dismissGracePkg = pkg;
                    dismissGraceUntilMs = System.currentTimeMillis() + 500L;
                    boostWatchdogUntilMs = System.currentTimeMillis() + 5000L;
                    boolean launched = bring21ToFront();
                    if (!launched) performGlobalAction(GLOBAL_ACTION_HOME);
                    scheduleSmoothHide(200L);
                }
            });
            bottomDock.addView(primaryBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            if (!TEST_PREVIEW_PKG.equals(pkg)) {
                Button secBtn = new Button(this);
                secBtn.setText(isShortsMode ? "Return to 21" : "Go Home");
                secBtn.setTextColor(Color.parseColor("#D4D4D8"));
                secBtn.setAllCaps(false);
                secBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                secBtn.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
                GradientDrawable secBg = new GradientDrawable();
                secBg.setColor(Color.parseColor("#12FFFFFF"));
                secBg.setCornerRadius(dp(16));
                secBg.setStroke(dp(1), Color.parseColor("#26FFFFFF"));
                secBtn.setBackground(secBg);
                secBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
                secBtn.setOnClickListener(v -> {
                    if (isShortsMode) {
                        dismissGracePkg = pkg;
                        dismissGraceUntilMs = System.currentTimeMillis() + 500L;
                        bring21ToFront();
                        scheduleSmoothHide(200L);
                    } else {
                        dismissGracePkg = pkg;
                        dismissGraceUntilMs = System.currentTimeMillis() + 450L;
                        boostWatchdogUntilMs = System.currentTimeMillis() + 5000L;
                        performGlobalAction(GLOBAL_ACTION_HOME);
                        scheduleSmoothHide(140L);
                    }
                });
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                sLp.topMargin = dp(10);
                bottomDock.addView(secBtn, sLp);
            }

            TextView footerNote = new TextView(this);
            footerNote.setText("21 · STAY FOCUSED");
            footerNote.setTextColor(Color.parseColor("#66A1A1AA"));
            footerNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            footerNote.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            footerNote.setLetterSpacing(0.24f);
            footerNote.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            fnLp.topMargin = dp(16);
            bottomDock.addView(footerNote, fnLp);

            scroll.addView(page, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            root.addView(scroll, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            root.setAlpha(0f);
            centerStage.setTranslationY(dp(18));
            centerStage.setAlpha(0f);
            halo.setScaleX(0.84f);
            halo.setScaleY(0.84f);

            boolean added = tryAddOverlayView(root, Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1
                    ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);

            if (!added && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))) {
                added = tryAddOverlayView(root, Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE);
            }

            if (added) {
                overlayView = root;
                root.requestFocus();
                root.animate().alpha(1f).setDuration(170L).start();
                centerStage.animate().alpha(1f).translationY(0f).setDuration(260L)
                        .setInterpolator(new DecelerateInterpolator()).start();
                halo.animate().scaleX(1f).scaleY(1f).setDuration(300L)
                        .setInterpolator(new OvershootInterpolator(0.85f)).start();
            } else {
                overlayView = null;
                overlayPkg = "";
                overlayIsShorts = false;
                if (!TEST_PREVIEW_PKG.equals(pkg)) {
                    performGlobalAction(GLOBAL_ACTION_HOME);
                    showBriefToast(headline + " — " + accentLine);
                }
            }
        });
    }

    private boolean tryAddOverlayView(View root, int windowType) {
        if (windowManager == null) return false;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                windowType,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.CENTER;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        try {
            windowManager.addView(root, params);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void hideOverlay() {
        mainHandler.post(this::hideOverlayInternal);
    }

    private void hideOverlayInternal() {
        cancelPendingHide();
        if (overlayView != null && windowManager != null) {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.KITKAT || overlayView.isAttachedToWindow()) {
                    windowManager.removeView(overlayView);
                }
            } catch (Throwable ignored) {}
            overlayView = null;
            overlayPkg = "";
            overlayIsShorts = false;
        }
    }

    private boolean bring21ToFront() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(launch);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }
}

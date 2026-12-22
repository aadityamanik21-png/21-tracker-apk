package com.strict21.tracker;

import android.accessibilityservice.AccessibilityService;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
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
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 21 — Native App Blocker & YouTube Shorts Shield (v1.3.14).
 * - Reliable Always-On, In-Focus, Daily Schedule, and Daily Limit blocking.
 * - Shows a sleek centered dark-glass popup ("App block is ON — Work on yourself") over blocked apps.
 * - Uses TYPE_ACCESSIBILITY_OVERLAY first (works without needing extra overlay permission),
 *   with automatic fallback to TYPE_APPLICATION_OVERLAY and GLOBAL_ACTION_HOME.
 * - Targets full-screen YouTube Shorts containers while keeping long-form videos, search, and playlists working.
 */
public class AppBlockerService extends AccessibilityService {
    public static final String SERVICE_VERSION = "1.3.14";
    public static final String PREFS_NAME = "strict_21_blocker";
    public static final String KEY_CONFIG = "config_json";
    public static final String KEY_EVENTS = "blocked_events_json";
    public static final String KEY_STATS_DATE = "stats_date";
    public static final String KEY_BLOCKED_TODAY = "blocked_today";
    public static final String KEY_SHORTS_TODAY = "shorts_blocked_today";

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

    private static volatile AppBlockerService instance = null;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private View overlayView = null;
    private String overlayPkg = "";
    private long overlayShownAtMs = 0L;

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

    public static AppBlockerService getInstance() {
        return instance;
    }

    public static void onConfigUpdated(final String configJson) {
        AppBlockerService svc = instance;
        if (svc != null && configJson != null) {
            svc.applyConfigJson(configJson);
        }
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        buildSafeSystemAllowlist();
        reloadConfigIfNeeded(true);
    }

    @Override
    public void onDestroy() {
        hideOverlay();
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        hideOverlay();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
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
                || lower.contains("oplus.gesture")
                || lower.contains("coloros.gesture");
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

    private String resolveForegroundPackage(AccessibilityEvent event) {
        String evPkg = event.getPackageName() != null ? event.getPackageName().toString() : "";
        if (!evPkg.isEmpty() && (blockedPkgs.contains(evPkg) || dailyLimitsMin.containsKey(evPkg))) {
            return evPkg;
        }
        String rootPkg = getActiveRootPackage();
        if (!rootPkg.isEmpty() && (blockedPkgs.contains(rootPkg) || dailyLimitsMin.containsKey(rootPkg))) {
            return rootPkg;
        }
        if (!evPkg.isEmpty() && !isKeyboardOrTransientPkg(evPkg)) {
            return evPkg;
        }
        return !rootPkg.isEmpty() ? rootPkg : evPkg;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        int evType = event.getEventType();
        long now = System.currentTimeMillis();

        boolean isWindowSwitch = (evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || evType == AccessibilityEvent.TYPE_WINDOWS_CHANGED);

        reloadConfigIfNeeded(false);

        String pkg = resolveForegroundPackage(event);
        if (pkg == null || pkg.isEmpty()) return;

        // Never let SystemUI / status bar / keyboard dismiss an active shield popup
        if (isKeyboardOrTransientPkg(pkg)) {
            return;
        }

        // User returned to 21 — clear overlay cleanly
        if (pkg.equals(getPackageName())) {
            hideOverlay();
            return;
        }

        // User navigated to Home launcher or another allowed system screen (Settings, Phone)
        if (safeSystemPkgs.contains(pkg)) {
            long minHold = launcherPkgs.contains(pkg) ? 350L : 650L;
            if (isWindowSwitch && overlayView != null && (now - overlayShownAtMs) > minHold) {
                hideOverlay();
            }
            return;
        }

        boolean masterEnabled = cachedCfg.optBoolean("enabled", true);
        boolean alwaysBlock = cachedCfg.optBoolean("alwaysBlock", false);
        boolean focusOnlyActive = cachedCfg.has("focusSessionActive")
                ? (cachedCfg.optBoolean("focusSessionActive", false) && isSessionNotExpired(now))
                : isFocusSessionActive(now);
        boolean sessionActive = isFocusSessionActive(now);
        boolean scheduleActive = isScheduleActiveNow();

        String blockReason = null;
        if (masterEnabled && blockedPkgs.contains(pkg) && (alwaysBlock || focusOnlyActive || sessionActive || scheduleActive)) {
            if (focusOnlyActive) blockReason = "focus_session";
            else if (alwaysBlock) blockReason = "always_on";
            else if (scheduleActive) blockReason = "schedule";
            else blockReason = "always_on";
        } else if (dailyLimitsMin.containsKey(pkg)) {
            int limitMin = dailyLimitsMin.get(pkg);
            long usedMs = getTodayUsageMs(pkg, now);
            if (usedMs >= limitMin * 60_000L) {
                blockReason = "daily_limit";
            }
        }

        if (blockReason != null) {
            if (!isWindowSwitch && overlayView != null && pkg.equals(overlayPkg)) {
                return;
            }
            if (!isWindowSwitch && (now - lastAppContentCheckMs) < 250L) {
                return;
            }
            lastAppContentCheckMs = now;

            String action = cachedCfg.optString("blockAction", "overlay");
            String label = resolveAppLabel(pkg);
            if (now - lastAppBlockLogMs > 2500L || !pkg.equals(lastAppBlockLogPkg)) {
                lastAppBlockLogMs = now;
                lastAppBlockLogPkg = pkg;
                recordBlockedEvent(pkg, label, blockReason, false);
            }

            if ("home".equals(action)) {
                hideOverlay();
                if (now - lastHomeBounceMs > 850L) {
                    lastHomeBounceMs = now;
                    performGlobalAction(GLOBAL_ACTION_HOME);
                    showBriefToast("App block is ON — Work on yourself");
                }
            } else {
                String appPillText = "daily_limit".equals(blockReason)
                        ? (label + " · Daily limit reached")
                        : (label + " is blocked");
                String hint = cachedCfg.optString("goalHint", "");
                if (hint == null) hint = "";
                showBeautifulBlockPopup(pkg, "APP SHIELD ACTIVE", "App block is ON", "Work on yourself", appPillText, hint.trim(), false);
            }
            return;
        }

        // YouTube Shorts Shield (leaves long-form watch_player, search & playlists working)
        if (YT_PKG.equals(pkg)) {
            boolean shortsEnabled = cachedCfg.optBoolean("shortsBlockEnabled", true);
            boolean shortsAlwaysOn = cachedCfg.optBoolean("shortsAlwaysOn", true);
            if (shortsEnabled && (shortsAlwaysOn || alwaysBlock || sessionActive || scheduleActive)) {
                if (now - lastShortsCheckMs >= 220L) {
                    lastShortsCheckMs = now;
                    if (isYouTubeShortsVisibleNow()) {
                        if (now - lastShortsBlockMs >= 1100L) {
                            lastShortsBlockMs = now;
                            recordBlockedEvent(YT_PKG, "YouTube Shorts", "youtube_shorts", true);
                            String shortsAction = cachedCfg.optString("shortsAction", "back");
                            if ("overlay".equals(shortsAction)) {
                                showBeautifulBlockPopup(YT_PKG, "SHORTS SHIELD", "App block is ON", "Work on yourself", "YouTube Shorts is blocked", "Long-form lectures & search stay open.", true);
                            } else {
                                performGlobalAction(GLOBAL_ACTION_BACK);
                                showBriefToast("Shorts Blocked — Work on yourself");
                            }
                        }
                    } else if (overlayView != null && YT_PKG.equals(overlayPkg)) {
                        hideOverlay();
                    }
                }
            } else if (isWindowSwitch && overlayView != null && !YT_PKG.equals(overlayPkg) && (now - overlayShownAtMs) > 650L) {
                hideOverlay();
            }
            return;
        }

        // Block youtube.com/shorts inside Chrome/Brave/Edge while keeping long-form /watch open
        if ("com.android.chrome".equals(pkg) || "com.brave.browser".equals(pkg) || "com.microsoft.emmx".equals(pkg)) {
            boolean shortsEnabled = cachedCfg.optBoolean("shortsBlockEnabled", true);
            boolean shortsAlwaysOn = cachedCfg.optBoolean("shortsAlwaysOn", true);
            boolean browserShorts = cachedCfg.optBoolean("blockBrowserShorts", true);
            if (shortsEnabled && browserShorts && (shortsAlwaysOn || alwaysBlock || sessionActive || scheduleActive)) {
                if (now - lastShortsCheckMs >= 350L) {
                    lastShortsCheckMs = now;
                    if (isBrowserOnYouTubeShorts()) {
                        if (now - lastShortsBlockMs >= 1300L) {
                            lastShortsBlockMs = now;
                            recordBlockedEvent(pkg, "YouTube Shorts (Web)", "youtube_shorts", true);
                            performGlobalAction(GLOBAL_ACTION_BACK);
                            showBriefToast("Shorts Blocked — Work on yourself");
                        }
                        return;
                    }
                }
            }
        }

        // Non-blocked regular app opened — hide any lingering overlay
        if (isWindowSwitch && overlayView != null && !pkg.equals(overlayPkg) && (now - overlayShownAtMs) > 650L) {
            hideOverlay();
        }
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

            // Negative guard 1: if user is typing in YouTube Search, never block
            List<AccessibilityNodeInfo> searchNodes = root.findAccessibilityNodeInfosByViewId(YT_SEARCH_INPUT_ID);
            if (searchNodes != null && !searchNodes.isEmpty()) {
                boolean searching = false;
                for (AccessibilityNodeInfo sn : searchNodes) {
                    if (sn != null && sn.isVisibleToUser() && sn.isFocused()) { searching = true; break; }
                }
                recycleList(searchNodes);
                if (searching) return false;
            }

            // Negative guard 2: keep regular long-form watch player unblocked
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

            // Positive check: full-screen Shorts player container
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
        if (now - lastUsageRefreshMs > 12_000L) {
            lastUsageRefreshMs = now;
            cachedUsageMs.clear();
            cachedUsageMs.putAll(getUsageSnapshot(this));
        }
        Long val = cachedUsageMs.get(targetPkg);
        return val != null ? val : 0L;
    }

    public static Map<String, Long> getUsageSnapshot(Context ctx) {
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
        String hint = cachedCfg.optString("goalHint", "Stay focused on what matters most.");
        showBeautifulBlockPopup("test_preview", "SHIELD PREVIEW", "App block is ON", "Work on yourself", "Preview · Distracting App", hint, false);
    }

    private void showBeautifulBlockPopup(
            final String pkg,
            final String pillTag,
            final String headline,
            final String accentLine,
            final String appLabelLine,
            final String goalHint,
            final boolean isShortsMode) {

        mainHandler.post(() -> {
            if (windowManager == null) {
                windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
            }
            if (overlayView != null && pkg.equals(overlayPkg)) {
                return;
            }
            hideOverlayInternal();
            overlayPkg = pkg;
            overlayShownAtMs = System.currentTimeMillis();

            // Full-screen dark scrim covering the distracting app
            FrameLayout scrim = new FrameLayout(this);
            scrim.setBackgroundColor(Color.parseColor("#EB06070B"));
            scrim.setClickable(true);
            scrim.setFocusable(true);
            scrim.setFocusableInTouchMode(true);
            scrim.setPadding(dp(22), dp(28), dp(22), dp(28));

            // Hardware/gesture Back exits to Home rather than exposing the blocked app
            scrim.setOnKeyListener((v, keyCode, keyEvent) -> {
                if (keyCode == KeyEvent.KEYCODE_BACK && keyEvent.getAction() == KeyEvent.ACTION_UP) {
                    hideOverlayInternal();
                    if (!"test_preview".equals(pkg)) {
                        if (isShortsMode) {
                            lastShortsBlockMs = System.currentTimeMillis();
                            performGlobalAction(GLOBAL_ACTION_BACK);
                        } else {
                            performGlobalAction(GLOBAL_ACTION_HOME);
                        }
                    }
                    return true;
                }
                return false;
            });

            // Centered Floating Glassmorphic Popup Card
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(dp(24), dp(28), dp(24), dp(22));
            GradientDrawable cardBg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            Color.parseColor(isShortsMode ? "#26121A" : "#1A152B"),
                            Color.parseColor("#0E0F17")
                    }
            );
            cardBg.setCornerRadius(dp(28));
            cardBg.setStroke(dp(1), Color.parseColor(isShortsMode ? "#66FB7185" : "#66A78BFA"));
            card.setBackground(cardBg);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                card.setElevation(dp(18));
            }

            // 1. Glowing Circular "21" Emblem
            TextView emblem = new TextView(this);
            emblem.setText("21");
            emblem.setTextColor(Color.parseColor("#34D399"));
            emblem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            emblem.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            emblem.setGravity(Gravity.CENTER);
            GradientDrawable emblemBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.parseColor("#2B10B981"), Color.parseColor("#2B7C3AED")}
            );
            emblemBg.setShape(GradientDrawable.OVAL);
            emblemBg.setStroke(dp(2), Color.parseColor("#8034D399"));
            emblem.setBackground(emblemBg);
            card.addView(emblem, new LinearLayout.LayoutParams(dp(60), dp(60)));

            // 2. Live Status Pill
            TextView badge = new TextView(this);
            badge.setText("●  " + pillTag);
            badge.setTextColor(Color.parseColor(isShortsMode ? "#FDA4AF" : "#C4B5FD"));
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            badge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            badge.setLetterSpacing(0.18f);
            badge.setPadding(dp(12), dp(5), dp(12), dp(5));
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setColor(Color.parseColor(isShortsMode ? "#2EE11D48" : "#2B7C3AED"));
            badgeBg.setCornerRadius(dp(99));
            badgeBg.setStroke(dp(1), Color.parseColor(isShortsMode ? "#59FB7185" : "#59A78BFA"));
            badge.setBackground(badgeBg);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bLp.topMargin = dp(16);
            card.addView(badge, bLp);

            // 3. Headline: "App block is ON"
            TextView headTv = new TextView(this);
            headTv.setText(headline);
            headTv.setTextColor(Color.WHITE);
            headTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25);
            headTv.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
            headTv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hLp.topMargin = dp(16);
            card.addView(headTv, hLp);

            // 4. Accent Line: "Work on yourself"
            TextView accentTv = new TextView(this);
            accentTv.setText(accentLine);
            accentTv.setTextColor(Color.parseColor("#34D399"));
            accentTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            accentTv.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
            accentTv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            aLp.topMargin = dp(4);
            card.addView(accentTv, aLp);

            // 5. Intercepted App Pill
            if (appLabelLine != null && !appLabelLine.isEmpty()) {
                TextView appPill = new TextView(this);
                appPill.setText(appLabelLine);
                appPill.setTextColor(Color.parseColor("#E4E4E7"));
                appPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                appPill.setTypeface(Typeface.SANS_SERIF, Typeface.NORMAL);
                appPill.setPadding(dp(14), dp(6), dp(14), dp(6));
                GradientDrawable appBg = new GradientDrawable();
                appBg.setColor(Color.parseColor("#14FFFFFF"));
                appBg.setCornerRadius(dp(99));
                appBg.setStroke(dp(1), Color.parseColor("#24FFFFFF"));
                appPill.setBackground(appBg);
                LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                apLp.topMargin = dp(16);
                card.addView(appPill, apLp);
            }

            // 6. Optional Goal / Reminder Box
            if (goalHint != null && !goalHint.isEmpty() && !"Stay on target. Return to 21.".equals(goalHint)) {
                TextView goalTv = new TextView(this);
                goalTv.setText(goalHint);
                goalTv.setTextColor(Color.parseColor("#A1A1AA"));
                goalTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                goalTv.setGravity(Gravity.CENTER);
                goalTv.setPadding(dp(14), dp(10), dp(14), dp(10));
                GradientDrawable goalBg = new GradientDrawable();
                goalBg.setColor(Color.parseColor("#0DFFFFFF"));
                goalBg.setCornerRadius(dp(14));
                goalBg.setStroke(dp(1), Color.parseColor("#1AFFFFFF"));
                goalTv.setBackground(goalBg);
                LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                gLp.topMargin = dp(14);
                card.addView(goalTv, gLp);
            }

            // 7. Primary Gradient CTA Button
            Button primaryBtn = new Button(this);
            primaryBtn.setText(isShortsMode ? "Back to Long-Form YouTube" : "test_preview".equals(pkg) ? "Looks Great · Close" : "Back to 21");
            primaryBtn.setTextColor(Color.WHITE);
            primaryBtn.setAllCaps(false);
            primaryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            primaryBtn.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
            GradientDrawable btnBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    isShortsMode
                            ? new int[]{Color.parseColor("#E11D48"), Color.parseColor("#BE123C")}
                            : new int[]{Color.parseColor("#7C3AED"), Color.parseColor("#2563EB")}
            );
            btnBg.setCornerRadius(dp(16));
            primaryBtn.setBackground(btnBg);
            primaryBtn.setPadding(dp(20), dp(14), dp(20), dp(14));
            primaryBtn.setOnClickListener(v -> {
                hideOverlayInternal();
                if ("test_preview".equals(pkg)) return;
                if (isShortsMode) {
                    lastShortsBlockMs = System.currentTimeMillis();
                    performGlobalAction(GLOBAL_ACTION_BACK);
                } else {
                    performGlobalAction(GLOBAL_ACTION_HOME);
                    mainHandler.postDelayed(this::bring21ToFront, 120L);
                }
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            pLp.topMargin = dp(22);
            card.addView(primaryBtn, pLp);

            // 8. Secondary Clean Button
            if (!"test_preview".equals(pkg)) {
                Button secBtn = new Button(this);
                secBtn.setText(isShortsMode ? "Return to 21" : "Go Home");
                secBtn.setTextColor(Color.parseColor("#A1A1AA"));
                secBtn.setAllCaps(false);
                secBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                secBtn.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
                GradientDrawable secBg = new GradientDrawable();
                secBg.setColor(Color.parseColor("#0FFFFFFF"));
                secBg.setCornerRadius(dp(14));
                secBg.setStroke(dp(1), Color.parseColor("#22FFFFFF"));
                secBtn.setBackground(secBg);
                secBtn.setPadding(dp(16), dp(11), dp(16), dp(11));
                secBtn.setOnClickListener(v -> {
                    hideOverlayInternal();
                    if (isShortsMode) {
                        bring21ToFront();
                    } else {
                        performGlobalAction(GLOBAL_ACTION_HOME);
                    }
                });
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                sLp.topMargin = dp(10);
                card.addView(secBtn, sLp);
            }

            DisplayMetrics dm = getResources().getDisplayMetrics();
            int cardWidth = Math.min(dm.widthPixels - dp(44), dp(360));
            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                    cardWidth, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            scrim.addView(card, cardLp);

            scrim.setAlpha(0f);
            card.setScaleX(0.90f);
            card.setScaleY(0.90f);

            // Primary: TYPE_ACCESSIBILITY_OVERLAY (works natively once Accessibility is enabled)
            boolean added = tryAddOverlayView(scrim, Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1
                    ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);

            // Secondary fallback: TYPE_APPLICATION_OVERLAY if granted
            if (!added && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))) {
                added = tryAddOverlayView(scrim, Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE);
            }

            if (added) {
                overlayView = scrim;
                scrim.requestFocus();
                scrim.animate().alpha(1f).setDuration(180L).start();
                card.animate().scaleX(1f).scaleY(1f).setDuration(240L)
                        .setInterpolator(new OvershootInterpolator(0.8f)).start();
            } else {
                overlayView = null;
                overlayPkg = "";
                if (!"test_preview".equals(pkg)) {
                    performGlobalAction(GLOBAL_ACTION_HOME);
                    showBriefToast("App block is ON — Work on yourself");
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
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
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
        if (overlayView != null && windowManager != null) {
            try { windowManager.removeView(overlayView); } catch (Throwable ignored) {}
            overlayView = null;
            overlayPkg = "";
        }
    }

    private void bring21ToFront() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(launch);
            }
        } catch (Throwable ignored) {}
    }
}

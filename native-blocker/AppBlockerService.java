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
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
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
 * 21 — Native App Blocker & YouTube Shorts Shield (AccessibilityService).
 * - Blocks user-selected distracting apps during active Focus sessions, scheduled windows, or after daily limits.
 * - Targets full-screen YouTube Shorts player containers while leaving long-form videos, search & playlists open.
 * - Excludes Settings, Phone/Dialer, Contacts, SystemUI, Launcher, keyboards, and 21 itself.
 */
public class AppBlockerService extends AccessibilityService {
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

    private long lastCfgUpdatedAt = -1L;
    private JSONObject cachedCfg = new JSONObject();
    private final Set<String> blockedPkgs = new HashSet<>();
    private final Map<String, Integer> dailyLimitsMin = new HashMap<>();
    private final Set<String> safeSystemPkgs = new HashSet<>();

    private long lastShortsCheckMs = 0L;
    private long lastShortsBlockMs = 0L;
    private long lastAppBlockLogMs = 0L;
    private String lastAppBlockLogPkg = "";
    private long lastUsageRefreshMs = 0L;
    private final Map<String, Long> cachedUsageMs = new HashMap<>();

    public static AppBlockerService getInstance() {
        return instance;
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

    private void buildSafeSystemAllowlist() {
        safeSystemPkgs.clear();
        safeSystemPkgs.add(getPackageName());
        safeSystemPkgs.add("com.android.settings");
        safeSystemPkgs.add("com.android.systemui");
        safeSystemPkgs.add("com.android.phone");
        safeSystemPkgs.add("com.android.dialer");
        safeSystemPkgs.add("com.google.android.dialer");
        safeSystemPkgs.add("com.android.contacts");
        safeSystemPkgs.add("com.google.android.contacts");
        safeSystemPkgs.add("com.android.emergency");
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
        try {
            JSONObject obj = new JSONObject(raw);
            long u = obj.optLong("updatedAt", 0L);
            if (!force && u == lastCfgUpdatedAt) return;
            lastCfgUpdatedAt = u;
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

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();
        if (pkg.isEmpty()) return;

        reloadConfigIfNeeded(false);

        if (pkg.equals(getPackageName())) {
            hideOverlay();
            return;
        }
        if (safeSystemPkgs.contains(pkg)) {
            if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) hideOverlay();
            return;
        }
        if (pkg.contains("inputmethod") || pkg.contains("keyboard") || pkg.contains("gboard")) return;

        boolean masterEnabled = cachedCfg.optBoolean("enabled", true);
        long now = System.currentTimeMillis();
        boolean sessionActive = isFocusSessionActive(now);
        boolean scheduleActive = isScheduleActiveNow();

        String blockReason = null;
        if (masterEnabled && blockedPkgs.contains(pkg) && (sessionActive || scheduleActive)) {
            blockReason = sessionActive ? "focus_session" : "schedule";
        } else if (dailyLimitsMin.containsKey(pkg)) {
            int limitMin = dailyLimitsMin.get(pkg);
            long usedMs = getTodayUsageMs(pkg, now);
            if (usedMs >= limitMin * 60_000L) {
                blockReason = "daily_limit";
            }
        }

        if (blockReason != null) {
            if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || overlayView == null || !pkg.equals(overlayPkg)) {
                String action = cachedCfg.optString("blockAction", "overlay");
                String label = resolveAppLabel(pkg);
                if (now - lastAppBlockLogMs > 2500L || !pkg.equals(lastAppBlockLogPkg)) {
                    lastAppBlockLogMs = now;
                    lastAppBlockLogPkg = pkg;
                    recordBlockedEvent(pkg, label, blockReason, false);
                }
                if ("home".equals(action)) {
                    hideOverlay();
                    performGlobalAction(GLOBAL_ACTION_HOME);
                    showBriefToast("Blocked by 21: " + label);
                } else {
                    String title = "LOCKED IN · 21";
                    String msg = "daily_limit".equals(blockReason)
                            ? (label + " reached its daily limit.")
                            : (label + " is blocked right now.");
                    String hint = cachedCfg.optString("goalHint", "Stay on target. Return to 21.");
                    if (hint == null || hint.trim().isEmpty()) hint = "Stay on target. Return to 21.";
                    showOverlay(pkg, title, msg, hint, false);
                }
            }
            return;
        }

        // YouTube Shorts Shield (leaves long-form watch_player, search & playlists working)
        if (YT_PKG.equals(pkg)) {
            boolean shortsEnabled = cachedCfg.optBoolean("shortsBlockEnabled", true);
            boolean shortsAlwaysOn = cachedCfg.optBoolean("shortsAlwaysOn", true);
            if (shortsEnabled && (shortsAlwaysOn || sessionActive || scheduleActive)) {
                if (now - lastShortsCheckMs >= 220L) {
                    lastShortsCheckMs = now;
                    if (isYouTubeShortsVisibleNow()) {
                        if (now - lastShortsBlockMs >= 1100L) {
                            lastShortsBlockMs = now;
                            recordBlockedEvent(YT_PKG, "YouTube Shorts", "youtube_shorts", true);
                            String shortsAction = cachedCfg.optString("shortsAction", "back");
                            if ("overlay".equals(shortsAction)) {
                                showOverlay(YT_PKG, "NO SHORTS · 21", "YouTube Shorts is blocked.", "Tap below to go back to long-form YouTube.", true);
                            } else {
                                performGlobalAction(GLOBAL_ACTION_BACK);
                                showBriefToast("Shorts Blocked — Long-Form Only");
                            }
                        }
                    } else if (overlayView != null && YT_PKG.equals(overlayPkg)) {
                        hideOverlay();
                    }
                }
            }
            return;
        }

        // Block youtube.com/shorts inside Chrome/Brave/Edge while keeping long-form /watch open
        if ("com.android.chrome".equals(pkg) || "com.brave.browser".equals(pkg) || "com.microsoft.emmx".equals(pkg)) {
            boolean shortsEnabled = cachedCfg.optBoolean("shortsBlockEnabled", true);
            boolean shortsAlwaysOn = cachedCfg.optBoolean("shortsAlwaysOn", true);
            boolean browserShorts = cachedCfg.optBoolean("blockBrowserShorts", true);
            if (shortsEnabled && browserShorts && (shortsAlwaysOn || sessionActive || scheduleActive)) {
                if (now - lastShortsCheckMs >= 350L) {
                    lastShortsCheckMs = now;
                    if (isBrowserOnYouTubeShorts()) {
                        if (now - lastShortsBlockMs >= 1300L) {
                            lastShortsBlockMs = now;
                            recordBlockedEvent(pkg, "YouTube Shorts (Web)", "youtube_shorts", true);
                            performGlobalAction(GLOBAL_ACTION_BACK);
                            showBriefToast("Shorts Blocked — Long-Form Only");
                        }
                        return;
                    }
                }
            }
        }

        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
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

    private boolean isFocusSessionActive(long now) {
        if (!cachedCfg.optBoolean("sessionActive", false)) return false;
        long endWall = cachedCfg.optLong("sessionEndWallMs", 0L);
        return endWall == 0L || now < endWall;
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
        showOverlay("test_preview", "SHIELD TEST · 21", "App Shield overlay is working!", "Tap below to close this preview.", false);
    }

    private void showOverlay(final String pkg, final String title, final String subtitle, final String hint, final boolean isShortsMode) {
        mainHandler.post(() -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                performGlobalAction(GLOBAL_ACTION_HOME);
                showBriefToast(title + " — " + subtitle);
                return;
            }
            hideOverlayInternal();
            overlayPkg = pkg;

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER);
            root.setPadding(72, 96, 72, 96);
            root.setBackgroundColor(Color.parseColor("#F509090B"));

            TextView badge = new TextView(this);
            badge.setText(title);
            badge.setTextColor(Color.parseColor(isShortsMode ? "#FB7185" : "#34D399"));
            badge.setTextSize(12);
            badge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            badge.setLetterSpacing(0.22f);
            badge.setPadding(28, 12, 28, 12);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setColor(Color.parseColor(isShortsMode ? "#33E11D48" : "#2610B981"));
            badgeBg.setCornerRadius(999f);
            badgeBg.setStroke(2, Color.parseColor(isShortsMode ? "#66FB7185" : "#6634D399"));
            badge.setBackground(badgeBg);
            root.addView(badge);

            TextView head = new TextView(this);
            head.setText(subtitle);
            head.setTextColor(Color.WHITE);
            head.setTextSize(24);
            head.setTypeface(Typeface.DEFAULT_BOLD);
            head.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hp.topMargin = 42;
            root.addView(head, hp);

            TextView sub = new TextView(this);
            sub.setText(hint);
            sub.setTextColor(Color.parseColor("#A1A1AA"));
            sub.setTextSize(13);
            sub.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sp.topMargin = 18;
            sp.bottomMargin = 56;
            root.addView(sub, sp);

            Button primaryBtn = new Button(this);
            primaryBtn.setText(isShortsMode ? "Back to Long-Form YouTube" : "test_preview".equals(pkg) ? "Close Preview" : "Return to 21");
            primaryBtn.setTextColor(Color.WHITE);
            primaryBtn.setAllCaps(true);
            primaryBtn.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable btnBg = new GradientDrawable();
            btnBg.setColor(Color.parseColor(isShortsMode ? "#E11D48" : "#2563EB"));
            btnBg.setCornerRadius(32f);
            primaryBtn.setBackground(btnBg);
            primaryBtn.setPadding(48, 28, 48, 28);
            primaryBtn.setOnClickListener(v -> {
                hideOverlay();
                if ("test_preview".equals(pkg)) return;
                if (isShortsMode) {
                    lastShortsBlockMs = System.currentTimeMillis();
                    performGlobalAction(GLOBAL_ACTION_BACK);
                } else {
                    bring21ToFront();
                }
            });
            root.addView(primaryBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            if (isShortsMode) {
                Button retBtn = new Button(this);
                retBtn.setText("Return to 21");
                retBtn.setTextColor(Color.parseColor("#D4D4D8"));
                retBtn.setBackgroundColor(Color.TRANSPARENT);
                retBtn.setPadding(32, 24, 32, 16);
                retBtn.setOnClickListener(v -> {
                    hideOverlay();
                    bring21ToFront();
                });
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rp.topMargin = 20;
                root.addView(retBtn, rp);
            }

            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    type,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.CENTER;
            try {
                windowManager.addView(root, params);
                overlayView = root;
            } catch (Throwable ignored) {
                overlayView = null;
                performGlobalAction(GLOBAL_ACTION_HOME);
            }
        });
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

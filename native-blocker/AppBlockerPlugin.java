package com.strict21.tracker;

import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Environment;
import android.provider.MediaStore;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import androidx.core.content.FileProvider;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Base64;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Capacitor Bridge Plugin for 21's Native App Blocker & YouTube Shorts Shield (v1.3.54).
 * Tracks MainActivity foreground/background lifecycle and excludes system/launcher apps
 * from the installed apps picker, plus home-screen widget snapshot & action sync.
 */
@CapacitorPlugin(name = "AppBlocker")
public class AppBlockerPlugin extends Plugin {

    private static volatile AppBlockerPlugin activeInstance = null;
    private static volatile String pendingOpenTab = "";
    private static volatile String pendingOpenAction = "";
    private static final ExecutorService apkDownloadExec = Executors.newSingleThreadExecutor();
    private final AtomicBoolean apkDownloadCancelled = new AtomicBoolean(false);
    private final AtomicBoolean apkDownloadRunning = new AtomicBoolean(false);

    private void captureIntentTab(Intent intent) {
        if (intent == null) return;
        String tab = intent.getStringExtra(Widget21Helper.EXTRA_OPEN_TAB);
        if (tab != null && !tab.isEmpty()) {
            pendingOpenTab = tab;
            intent.removeExtra(Widget21Helper.EXTRA_OPEN_TAB);
        }
        String act = intent.getStringExtra(Widget21Helper.EXTRA_OPEN_ACTION);
        if (act != null && !act.isEmpty()) {
            pendingOpenAction = act;
            intent.removeExtra(Widget21Helper.EXTRA_OPEN_ACTION);
        }
    }

    public static boolean emitFocusScheduleFired(
            String schedId, String title, String timeRange, int mins,
            String mode, String category, String music, boolean strictMode,
            String theme, String message, String vibrate, boolean escalate,
            int snoozeMin, boolean hardcore, int autoStartSec) {
        AppBlockerPlugin inst = activeInstance;
        if (inst == null) return false;
        try {
            JSObject ev = new JSObject();
            ev.put("id", schedId != null ? schedId : "");
            ev.put("schedId", schedId != null ? schedId : "");
            ev.put("title", title != null ? title : "Focus Session");
            ev.put("timeRange", timeRange != null ? timeRange : "NOW");
            ev.put("mins", mins > 0 ? mins : 45);
            ev.put("mode", mode != null ? mode : "timer");
            ev.put("category", category != null ? category : "study");
            ev.put("music", music != null ? music : "siren");
            ev.put("strictMode", strictMode);
            ev.put("theme", theme != null ? theme : "violet");
            ev.put("message", message != null ? message : "");
            ev.put("vibrate", vibrate != null ? vibrate : "urgent");
            ev.put("escalate", escalate);
            ev.put("snoozeMin", snoozeMin > 0 ? snoozeMin : 5);
            ev.put("hardcore", hardcore);
            ev.put("autoStartSec", Math.max(0, autoStartSec));
            inst.notifyListeners("focusScheduleFired", ev);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void load() {
        super.load();
        activeInstance = this;
        AppBlockerService.setHostAppInForeground(true);
        if (getActivity() != null) captureIntentTab(getActivity().getIntent());
        cleanupObsoleteCachedApk();
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        captureIntentTab(intent);
        if ((pendingOpenTab != null && !pendingOpenTab.isEmpty()) || (pendingOpenAction != null && !pendingOpenAction.isEmpty())) {
            try {
                JSObject ev = new JSObject();
                ev.put("openTab", pendingOpenTab != null ? pendingOpenTab : "");
                ev.put("openAction", pendingOpenAction != null ? pendingOpenAction : "");
                notifyListeners("widgetDeepLink", ev);
            } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void handleOnResume() {
        super.handleOnResume();
        AppBlockerService.setHostAppInForeground(true);
    }

    @Override
    protected void handleOnPause() {
        super.handleOnPause();
        AppBlockerService.setHostAppInForeground(false);
    }

    @Override
    protected void handleOnStop() {
        super.handleOnStop();
        AppBlockerService.setHostAppInForeground(false);
    }

    @Override
    protected void handleOnDestroy() {
        AppBlockerService.setHostAppInForeground(false);
        super.handleOnDestroy();
    }

    private SharedPreferences sp() {
        return getContext().getSharedPreferences(AppBlockerService.PREFS_NAME, Context.MODE_PRIVATE);
    }

    private String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private boolean isAccessibilityEnabled() {
        if (AppBlockerService.getInstance() != null) return true;
        Context ctx = getContext();
        ComponentName cn = new ComponentName(ctx, AppBlockerService.class);
        String expectedFull = cn.flattenToString();
        String expectedShort = cn.flattenToShortString();
        String enabled = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) return false;
        TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
        splitter.setString(enabled);
        while (splitter.hasNext()) {
            String next = splitter.next();
            if (next.equalsIgnoreCase(expectedFull) || next.equalsIgnoreCase(expectedShort)) return true;
        }
        return false;
    }

    private boolean isUsageStatsGranted() {
        try {
            Context ctx = getContext();
            AppOpsManager appOps = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) return false;
            int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName())
                    : appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isBatteryIgnored() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        try {
            PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getContext().getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean canUseFullScreenIntentCompat(Context ctx) {
        if (Build.VERSION.SDK_INT < 34) return true;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return true;
            Object res = nm.getClass().getMethod("canUseFullScreenIntent").invoke(nm);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean areNotificationsEnabled() {
        try {
            Context ctx = getContext();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) return nm.areNotificationsEnabled();
            }
            return true;
        } catch (Throwable ignored) {
            return true;
        }
    }

    @PluginMethod
    public void getStatus(PluginCall call) {
        Context ctx = getContext();
        SharedPreferences prefs = sp();
        String today = todayKey();
        int blockedToday = 0;
        int shortsToday = 0;
        if (today.equals(prefs.getString(AppBlockerService.KEY_STATS_DATE, ""))) {
            blockedToday = prefs.getInt(AppBlockerService.KEY_BLOCKED_TODAY, 0);
            shortsToday = prefs.getInt(AppBlockerService.KEY_SHORTS_TODAY, 0);
        }

        JSObject usageObj = new JSObject();
        if (isUsageStatsGranted()) {
            Map<String, Long> snap = AppBlockerService.getUsageSnapshot(ctx);
            for (Map.Entry<String, Long> e : snap.entrySet()) {
                usageObj.put(e.getKey(), e.getValue());
            }
        }

        boolean accEnabled = isAccessibilityEnabled();
        boolean sysOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx);

        JSObject ret = new JSObject();
        ret.put("available", true);
        ret.put("serviceVersion", AppBlockerService.SERVICE_VERSION);
        ret.put("accessibilityEnabled", accEnabled);
        ret.put("overlayEnabled", accEnabled || sysOverlay);
        ret.put("systemOverlayEnabled", sysOverlay);
        ret.put("notificationsEnabled", areNotificationsEnabled());
        ret.put("exactAlarmsAllowed", CalendarReminderManager.canScheduleExactAlarms(ctx));
        ret.put("fullScreenIntentAllowed", canUseFullScreenIntentCompat(ctx));
        ret.put("usageStatsEnabled", isUsageStatsGranted());
        ret.put("batteryIgnored", isBatteryIgnored());
        ret.put("blockedToday", blockedToday);
        ret.put("shortsBlockedToday", shortsToday);
        ret.put("usageByPkgMs", usageObj);
        call.resolve(ret);
    }

    @PluginMethod
    public void updateConfig(PluginCall call) {
        String configJson = call.getString("configJson", "{}");
        try {
            JSONObject incoming = new JSONObject(configJson == null || configJson.isEmpty() ? "{}" : configJson);
            if (!incoming.has("pausedUntilMs") && !incoming.optBoolean("clearPause", false)) {
                String prevRaw = sp().getString(AppBlockerService.KEY_CONFIG, "{}");
                JSONObject prev = new JSONObject(prevRaw == null || prevRaw.isEmpty() ? "{}" : prevRaw);
                long prevPause = prev.optLong("pausedUntilMs", 0L);
                if (prevPause > System.currentTimeMillis()) {
                    incoming.put("pausedUntilMs", prevPause);
                    configJson = incoming.toString();
                }
            }
        } catch (Throwable ignored) {}
        sp().edit().putString(AppBlockerService.KEY_CONFIG, configJson).apply();
        AppBlockerService.onConfigUpdated(configJson);
        BlockerControlReceiver.updateControlPanel(getContext());
        JSObject ret = new JSObject();
        ret.put("ok", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void getInstalledApps(PluginCall call) {
        try {
            PackageManager pm = getContext().getPackageManager();
            String selfPkg = getContext().getPackageName();

            // Exclude essential system apps & home launchers
            Set<String> excluded = new HashSet<>();
            excluded.add(selfPkg);
            excluded.add("com.android.settings");
            excluded.add("com.android.systemui");
            excluded.add("com.android.phone");
            excluded.add("com.android.dialer");
            excluded.add("com.google.android.dialer");
            excluded.add("com.android.contacts");
            excluded.add("com.google.android.contacts");
            try {
                Intent homeIntent = new Intent(Intent.ACTION_MAIN);
                homeIntent.addCategory(Intent.CATEGORY_HOME);
                List<ResolveInfo> launchers = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
                for (ResolveInfo ri : launchers) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        excluded.add(ri.activityInfo.packageName);
                    }
                }
            } catch (Throwable ignored) {}

            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
            Set<String> seen = new HashSet<>();
            JSArray apps = new JSArray();
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (pkg == null || excluded.contains(pkg) || seen.contains(pkg)) continue;
                seen.add(pkg);
                String cat = "other";
                boolean isSystem = false;
                try {
                    ApplicationInfo ai = ri.activityInfo.applicationInfo;
                    if (ai != null) {
                        isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                                && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
                        boolean legacyGame = (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
                        if (legacyGame) {
                            cat = "game";
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            int c = ai.category;
                            if (c == ApplicationInfo.CATEGORY_GAME) cat = "game";
                            else if (c == ApplicationInfo.CATEGORY_SOCIAL) cat = "social";
                            else if (c == ApplicationInfo.CATEGORY_VIDEO) cat = "video";
                            else if (c == ApplicationInfo.CATEGORY_AUDIO) cat = "audio";
                            else if (c == ApplicationInfo.CATEGORY_NEWS) cat = "news";
                            else if (c == ApplicationInfo.CATEGORY_PRODUCTIVITY) cat = "productivity";
                        }
                    }
                } catch (Throwable ignored) {}
                JSObject row = new JSObject();
                row.put("packageName", pkg);
                row.put("label", ri.loadLabel(pm).toString());
                row.put("category", cat);
                row.put("isSystem", isSystem);
                apps.put(row);
            }
            JSObject ret = new JSObject();
            ret.put("apps", apps);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Failed to list apps: " + e.getMessage());
        }
    }

    @PluginMethod
    public void consumeBlockedEvents(PluginCall call) {
        SharedPreferences prefs = sp();
        String today = todayKey();
        int blockedToday = 0;
        int shortsToday = 0;
        if (today.equals(prefs.getString(AppBlockerService.KEY_STATS_DATE, ""))) {
            blockedToday = prefs.getInt(AppBlockerService.KEY_BLOCKED_TODAY, 0);
            shortsToday = prefs.getInt(AppBlockerService.KEY_SHORTS_TODAY, 0);
        }
        String raw = prefs.getString(AppBlockerService.KEY_EVENTS, "[]");
        prefs.edit().putString(AppBlockerService.KEY_EVENTS, "[]").apply();

        JSArray outArr = new JSArray();
        try {
            JSONArray parsed = new JSONArray(raw);
            for (int i = 0; i < parsed.length(); i++) {
                outArr.put(JSObject.fromJSONObject(parsed.getJSONObject(i)));
            }
        } catch (Throwable ignored) {}

        JSObject usageObj = new JSObject();
        boolean includeUsage = Boolean.TRUE.equals(call.getBoolean("includeUsage", true));
        if (includeUsage && isUsageStatsGranted()) {
            Map<String, Long> snap = AppBlockerService.getUsageSnapshot(getContext());
            for (Map.Entry<String, Long> e : snap.entrySet()) {
                usageObj.put(e.getKey(), e.getValue());
            }
        }

        JSObject ret = new JSObject();
        ret.put("events", outArr);
        ret.put("blockedToday", blockedToday);
        ret.put("shortsBlockedToday", shortsToday);
        ret.put("usageByPkgMs", usageObj);
        call.resolve(ret);
    }

    @PluginMethod
    public void openPermissionSettings(PluginCall call) {
        String type = call.getString("type", "accessibility");
        Context ctx = getContext();
        String pkg = ctx.getPackageName();
        Intent intent;
        try {
            if ("overlay".equals(type) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + pkg));
            } else if ("usage".equals(type)) {
                intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            } else if ("battery".equals(type) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + pkg));
            } else if ("notifications".equals(type) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
            } else if ("app_info".equals(type)) {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
            } else {
                intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            call.resolve();
        } catch (Throwable e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
                call.resolve();
            } catch (Throwable e2) {
                call.reject("Could not open settings: " + e2.getMessage());
            }
        }
    }

    @PluginMethod
    public void testFocusScheduleOverlay(PluginCall call) {
        Context ctx = getContext();
        if (!FocusScheduleOverlay.canDrawDirectPopup(ctx)) {
            call.reject("Enable Display Over Other Apps or Accessibility first.");
            return;
        }
        String schedId = call.getString("schedId", "");
        String title = call.getString("title", "Focus Session");
        String timeRange = call.getString("timeRange", "NOW");
        int mins = call.getInt("mins", 45);
        String mode = call.getString("mode", "timer");
        String category = call.getString("category", "study");
        String music = call.getString("music", "ambient");
        boolean strictMode = Boolean.TRUE.equals(call.getBoolean("strictMode", true));
        String theme = call.getString("theme", "violet");
        String msg = call.getString("message", "");
        String vib = call.getString("vibrate", "urgent");
        boolean escalate = Boolean.TRUE.equals(call.getBoolean("escalate", true));
        int snoozeMin = call.getInt("snoozeMin", 5);
        boolean hardcore = Boolean.TRUE.equals(call.getBoolean("hardcore", false));
        int autoStartSec = call.getInt("autoStartSec", 0);
        boolean ok = FocusScheduleOverlay.show(ctx, 64999, schedId, title, timeRange, mins, mode, category, music, strictMode,
                theme, msg, vib, escalate, snoozeMin, hardcore, autoStartSec);
        JSObject ret = new JSObject();
        ret.put("ok", ok);
        call.resolve(ret);
    }

    @PluginMethod
    public void testOverlay(PluginCall call) {
        AppBlockerService svc = AppBlockerService.getInstance();
        if (svc == null) {
            call.reject("Enable Accessibility Service first.");
            return;
        }
        svc.showTestOverlay();
        call.resolve();
    }

    @PluginMethod
    public void updateWidgetSnapshot(PluginCall call) {
        try {
            String raw = call.getString("snapshotJson", "{}");
            Widget21Helper.writeSnapshot(getContext(), new JSONObject(raw == null || raw.isEmpty() ? "{}" : raw));
            JSObject ret = new JSObject();
            ret.put("ok", true);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Widget update failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void consumeWidgetActions(PluginCall call) {
        try {
            SharedPreferences prefs = Widget21Helper.sp(getContext());
            String raw = prefs.getString(Widget21Helper.KEY_WIDGET_ACTIONS, "[]");
            prefs.edit().putString(Widget21Helper.KEY_WIDGET_ACTIONS, "[]").apply();

            JSArray arr = new JSArray();
            try {
                JSONArray parsed = new JSONArray(raw);
                for (int i = 0; i < parsed.length(); i++) {
                    arr.put(JSObject.fromJSONObject(parsed.getJSONObject(i)));
                }
            } catch (Throwable ignored) {}

            if (getActivity() != null) captureIntentTab(getActivity().getIntent());
            String openTab = pendingOpenTab != null ? pendingOpenTab : "";
            String openAction = pendingOpenAction != null ? pendingOpenAction : "";
            pendingOpenTab = "";
            pendingOpenAction = "";

            JSObject ret = new JSObject();
            ret.put("actions", arr);
            ret.put("openTab", openTab);
            ret.put("openAction", openAction);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not read widget actions: " + e.getMessage());
        }
    }

    @PluginMethod
    public void getInstalledWidgets(PluginCall call) {
        try {
            Context ctx = getContext();
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            String pkg = ctx.getPackageName();
            JSArray list = new JSArray();
            boolean pinSupported = false;
            if (mgr != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    try { pinSupported = mgr.isRequestPinAppWidgetSupported(); } catch (Throwable ignored) {}
                }
                List<AppWidgetProviderInfo> providers = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? mgr.getInstalledProvidersForPackage(pkg, null)
                        : mgr.getInstalledProviders();
                if (providers != null) {
                    for (AppWidgetProviderInfo info : providers) {
                        if (info == null || info.provider == null) continue;
                        if (!pkg.equals(info.provider.getPackageName())) continue;
                        String shortCls = info.provider.getShortClassName();
                        String clsName = info.provider.getClassName();
                        int activeCount = 0;
                        try {
                            int[] ids = mgr.getAppWidgetIds(info.provider);
                            activeCount = ids != null ? ids.length : 0;
                        } catch (Throwable ignored) {}
                        JSObject row = new JSObject();
                        row.put("className", clsName);
                        row.put("shortName", shortCls);
                        row.put("label", info.loadLabel(ctx.getPackageManager()));
                        row.put("activeCount", activeCount);
                        list.put(row);
                    }
                }
            }
            long vCode = 0L;
            String vName = "";
            try {
                PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
                vName = pi.versionName != null ? pi.versionName : "";
                vCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? pi.getLongVersionCode() : pi.versionCode;
            } catch (Throwable ignored) {}
            JSObject ret = new JSObject();
            ret.put("count", list.length());
            ret.put("pinSupported", pinSupported);
            ret.put("versionCode", vCode);
            ret.put("versionName", vName);
            ret.put("serviceVersion", AppBlockerService.SERVICE_VERSION);
            ret.put("providers", list);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not query widgets: " + e.getMessage());
        }
    }

    @PluginMethod
    public void pinWidget(PluginCall call) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                call.reject("Direct widget pinning requires Android 8.0+.");
                return;
            }
            Context ctx = getContext();
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            if (mgr == null || !mgr.isRequestPinAppWidgetSupported()) {
                call.reject("Your launcher does not support direct widget pinning. Long-press your home screen -> Widgets -> 21.");
                return;
            }
            String shortCls = call.getString("providerClass", "");
            if (shortCls == null || shortCls.trim().isEmpty()) {
                call.reject("Missing providerClass.");
                return;
            }
            String pkg = ctx.getPackageName();
            String fullCls = shortCls.startsWith(".") ? (pkg + shortCls) : (shortCls.contains(".") ? shortCls : (pkg + "." + shortCls));
            ComponentName cn = new ComponentName(pkg, fullCls);
            boolean ok = mgr.requestPinAppWidget(cn, null, null);
            JSObject ret = new JSObject();
            ret.put("ok", ok);
            ret.put("provider", fullCls);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not pin widget: " + e.getMessage());
        }
    }

    @PluginMethod
    public void syncCalendarReminders(PluginCall call) {
        try {
            String remindersJson = call.getString("remindersJson", "[]");
            int scheduled = CalendarReminderManager.syncReminders(getContext(), remindersJson);
            JSObject ret = new JSObject();
            ret.put("ok", true);
            ret.put("scheduled", scheduled);
            ret.put("exactAlarmsAllowed", CalendarReminderManager.canScheduleExactAlarms(getContext()));
            ret.put("notificationsEnabled", areNotificationsEnabled());
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not sync calendar reminders: " + e.getMessage());
        }
    }

    @PluginMethod
    public void testCalendarNotification(PluginCall call) {
        try {
            Context ctx = getContext();
            CalendarReminderManager.ensureChannel(ctx);
            JSONObject item = new JSONObject();
            item.put("id", 39999);
            item.put("title", call.getString("title", "In 10 min · 21 Calendar Test"));
            item.put("body", call.getString("body", "Google Calendar-style heads-up alert with Snooze 10m & Mark Done is working!"));
            item.put("subText", "Calendar Test");
            item.put("kind", "event");
            item.put("priority", call.getString("priority", "normal"));
            item.put("snoozeMin", call.getInt("snoozeMin", 10));
            item.put("openTab", "schedule");
            item.put("accent", "#38BDF8");
            long delayMs = Math.max(1500L, call.getInt("delayMs", 3000));
            boolean ok = CalendarReminderManager.scheduleSingle(ctx, item, System.currentTimeMillis() + delayMs);
            JSObject ret = new JSObject();
            ret.put("ok", ok);
            ret.put("exactAlarmsAllowed", CalendarReminderManager.canScheduleExactAlarms(ctx));
            ret.put("notificationsEnabled", areNotificationsEnabled());
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not schedule test notification: " + e.getMessage());
        }
    }

    @PluginMethod
    public void updateLiveFocusNotification(PluginCall call) {
        try {
            String raw = call.getString("stateJson", "{}");
            JSONObject obj = new JSONObject(raw == null || raw.isEmpty() ? "{}" : raw);
            BlockerControlReceiver.updateLiveFocusNotification(getContext(), obj);
            JSObject ret = new JSObject();
            ret.put("ok", true);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not update live focus notification: " + e.getMessage());
        }
    }

    @PluginMethod
    public void getCalendarNotifStatus(PluginCall call) {
        Context ctx = getContext();
        JSArray upArr = new JSArray();
        try {
            JSONArray rawUp = CalendarReminderManager.getUpcomingList(ctx);
            for (int i = 0; i < rawUp.length(); i++) {
                upArr.put(JSObject.fromJSONObject(rawUp.getJSONObject(i)));
            }
        } catch (Throwable ignored) {}
        JSObject ret = new JSObject();
        ret.put("notificationsEnabled", areNotificationsEnabled());
        ret.put("exactAlarmsAllowed", CalendarReminderManager.canScheduleExactAlarms(ctx));
        ret.put("upcoming", upArr);
        call.resolve(ret);
    }

    @PluginMethod
    public void openFullScreenIntentSettings(PluginCall call) {
        Context ctx = getContext();
        String pkg = ctx.getPackageName();
        try {
            Intent intent = Build.VERSION.SDK_INT >= 34
                    ? new Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", Uri.parse("package:" + pkg))
                    : new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            call.resolve();
        } catch (Throwable e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
                call.resolve();
            } catch (Throwable e2) {
                call.reject("Could not open full-screen alert settings: " + e2.getMessage());
            }
        }
    }

    @PluginMethod
    public void scheduleTestFocusPopup(PluginCall call) {
        try {
            Context ctx = getContext();
            int delaySec = Math.max(3, Math.min(60, call.getInt("delaySec", 10)));
            JSONObject item = new JSONObject();
            item.put("id", 64998);
            item.put("title", "Time to Focus \u00B7 " + call.getString("title", "Focus Session"));
            item.put("body", call.getInt("mins", 45) + "m");
            item.put("subText", "Scheduled Focus");
            item.put("kind", "focus_schedule");
            item.put("priority", "urgent");
            item.put("snoozeMin", 5);
            item.put("openTab", "focus");
            item.put("openAction", "launch_sched_" + call.getString("schedId", ""));
            item.put("schedId", call.getString("schedId", ""));
            item.put("schedTitle", call.getString("title", "Focus Session"));
            item.put("timeRange", call.getString("timeRange", "TEST"));
            item.put("mins", call.getInt("mins", 45));
            item.put("mode", call.getString("mode", "timer"));
            item.put("category", call.getString("category", "study"));
            item.put("music", call.getString("music", "siren"));
            item.put("strictMode", Boolean.TRUE.equals(call.getBoolean("strictMode", true)));
            item.put("theme", call.getString("theme", "violet"));
            item.put("message", call.getString("message", ""));
            item.put("vibrate", call.getString("vibrate", "urgent"));
            item.put("escalate", Boolean.TRUE.equals(call.getBoolean("escalate", true)));
            item.put("snoozeMin", call.getInt("snoozeMin", 5));
            item.put("hardcore", Boolean.TRUE.equals(call.getBoolean("hardcore", false)));
            item.put("autoStartSec", call.getInt("autoStartSec", 0));
            boolean ok = CalendarReminderManager.scheduleSingle(ctx, item, System.currentTimeMillis() + (delaySec * 1000L));
            JSObject ret = new JSObject();
            ret.put("ok", ok);
            ret.put("exactAlarmsAllowed", CalendarReminderManager.canScheduleExactAlarms(ctx));
            ret.put("fullScreenIntentAllowed", canUseFullScreenIntentCompat(ctx));
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not arm test focus alarm: " + e.getMessage());
        }
    }

    @PluginMethod
    public void openExactAlarmSettings(PluginCall call) {
        Context ctx = getContext();
        String pkg = ctx.getPackageName();
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + pkg));
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            call.resolve();
        } catch (Throwable e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
                call.resolve();
            } catch (Throwable e2) {
                call.reject("Could not open exact alarm settings: " + e2.getMessage());
            }
        }
    }

    private File getApkUpdatesDir() {
        File dir = new File(getContext().getCacheDir(), "apk-updates");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File getCachedApkFile() {
        return new File(getApkUpdatesDir(), "21-update.apk");
    }

    private long getInstalledVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private String getInstalledVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "1.0";
        } catch (Throwable ignored) {
            return "1.0";
        }
    }

    private boolean canInstallPackages(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        try {
            return ctx.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private PackageInfo getArchiveInfo(Context ctx, File apkFile) {
        if (apkFile == null || !apkFile.exists() || apkFile.length() < 10000L) return null;
        try {
            return ctx.getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private long getArchiveVersionCode(PackageInfo info) {
        if (info == null) return 0L;
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
    }

    @SuppressWarnings("deprecation")
    private String extractCertSha256(PackageInfo pi) {
        if (pi == null) return "";
        try {
            Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && pi.signingInfo != null) {
                SigningInfo si = pi.signingInfo;
                sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
            }
            if ((sigs == null || sigs.length == 0) && pi.signatures != null) {
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length == 0 || sigs[0] == null) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder(dig.length * 2);
            for (byte b : dig) sb.append(String.format(Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    private String getInstalledCertSha256(Context ctx) {
        try {
            int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), flags);
            return extractCertSha256(pi);
        } catch (Throwable ignored) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    private String getArchiveCertSha256(Context ctx, File apkFile) {
        if (apkFile == null || !apkFile.exists()) return "";
        try {
            int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo pi = ctx.getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), flags);
            return extractCertSha256(pi);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private String copyApkToPublicDownloads(Context ctx, File srcFile, String displayName) {
        if (srcFile == null || !srcFile.exists()) return "";
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, displayName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (InputStream in = new FileInputStream(srcFile);
                         OutputStream out = ctx.getContentResolver().openOutputStream(uri)) {
                        if (out != null) {
                            byte[] buf = new byte[16384];
                            int n;
                            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                            out.flush();
                            return "Downloads/" + displayName;
                        }
                    }
                }
            }
            File dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (dlDir != null && (dlDir.exists() || dlDir.mkdirs())) {
                File outF = new File(dlDir, displayName);
                try (InputStream in = new FileInputStream(srcFile);
                     FileOutputStream out = new FileOutputStream(outF)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    out.flush();
                    return "Downloads/" + displayName;
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private void cleanupObsoleteCachedApk() {
        try {
            Context ctx = getContext();
            long installedCode = getInstalledVersionCode(ctx);
            File dir = getApkUpdatesDir();
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (f == null || !f.isFile()) continue;
                if (f.getName().endsWith(".part")) {
                    f.delete();
                    continue;
                }
                if (f.getName().endsWith(".apk")) {
                    PackageInfo pi = getArchiveInfo(ctx, f);
                    long archCode = getArchiveVersionCode(pi);
                    if (pi == null || archCode <= installedCode) {
                        f.delete();
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private void emitApkProgress(String phase, int percent, long downloadedBytes, long totalBytes) {
        try {
            JSObject ev = new JSObject();
            ev.put("phase", phase);
            ev.put("percent", percent);
            ev.put("downloadedBytes", downloadedBytes);
            ev.put("totalBytes", totalBytes);
            notifyListeners("apkUpdateProgress", ev);
        } catch (Throwable ignored) {}
    }

    private boolean launchApkInstallerIntent(Context ctx, File apkFile) {
        try {
            String authority = ctx.getPackageName() + ".fileprovider";
            android.net.Uri contentUri = FileProvider.getUriForFile(ctx, authority, apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ctx.startActivity(intent);
            return true;
        } catch (Throwable e1) {
            try {
                String authority = ctx.getPackageName() + ".fileprovider";
                android.net.Uri contentUri = FileProvider.getUriForFile(ctx, authority, apkFile);
                Intent fallback = new Intent(Intent.ACTION_INSTALL_PACKAGE);
                fallback.setData(contentUri);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ctx.startActivity(fallback);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    private String downloadUrlToFile(String urlStr, File destFile) throws Exception {
        String currentUrl = urlStr;
        HttpURLConnection conn = null;
        try {
            for (int hop = 0; hop < 8; hop++) {
                if (apkDownloadCancelled.get()) throw new Exception("Download cancelled");
                URL u = new URL(currentUrl);
                conn = (HttpURLConnection) u.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(18000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", "Strict21-Android-Updater/1.3.54");
                conn.setRequestProperty("Accept", "application/octet-stream, application/vnd.android.package-archive, */*");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.trim().isEmpty()) {
                        throw new Exception("Redirect without Location header (HTTP " + code + ")");
                    }
                    URL resolved = new URL(u, loc.trim());
                    currentUrl = resolved.toString();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    throw new Exception("HTTP " + code + " while downloading APK");
                }
                break;
            }
            if (conn == null) throw new Exception("Too many redirects while downloading APK");

            long totalBytes = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                    ? conn.getContentLengthLong()
                    : conn.getContentLength();

            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            long downloaded = 0L;
            long lastEmitMs = 0L;

            emitApkProgress("downloading", 2, 0L, totalBytes);

            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream out = new FileOutputStream(destFile)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (apkDownloadCancelled.get()) {
                        throw new Exception("Download cancelled");
                    }
                    out.write(buf, 0, n);
                    sha256.update(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastEmitMs >= 120L) {
                        lastEmitMs = now;
                        int pct = totalBytes > 0
                                ? Math.min(96, Math.max(3, (int) ((downloaded * 96L) / totalBytes)))
                                : Math.min(90, 5 + (int) ((downloaded / 131072L) % 85));
                        emitApkProgress("downloading", pct, downloaded, totalBytes);
                    }
                }
                out.flush();
            }

            emitApkProgress("verifying", 98, downloaded, totalBytes > 0 ? totalBytes : downloaded);

            byte[] digest = sha256.digest();
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            return hex.toString();
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    @PluginMethod
    public void getAppVersionInfo(PluginCall call) {
        Context ctx = getContext();
        long installedCode = getInstalledVersionCode(ctx);
        String installedName = getInstalledVersionName(ctx);
        File cached = getCachedApkFile();
        PackageInfo arch = getArchiveInfo(ctx, cached);
        long cachedCode = getArchiveVersionCode(arch);
        boolean validCached = arch != null
                && ctx.getPackageName().equals(arch.packageName)
                && cachedCode > installedCode;

        JSObject ret = new JSObject();
        ret.put("versionCode", installedCode);
        ret.put("versionName", installedName);
        ret.put("serviceVersion", AppBlockerService.SERVICE_VERSION);
        ret.put("packageName", ctx.getPackageName());
        ret.put("canRequestPackageInstalls", canInstallPackages(ctx));
        ret.put("hasCachedApk", validCached);
        ret.put("cachedApkVersionCode", validCached ? cachedCode : 0L);
        ret.put("signingCertSha256", getInstalledCertSha256(ctx));
        call.resolve(ret);
    }

    @PluginMethod
    public void openInstallUnknownAppsSettings(PluginCall call) {
        Context ctx = getContext();
        String pkg = ctx.getPackageName();
        try {
            Intent intent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + pkg))
                    : new Intent(Settings.ACTION_SECURITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            call.resolve();
        } catch (Throwable e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
                call.resolve();
            } catch (Throwable e2) {
                call.reject("Could not open Install Unknown Apps settings: " + e2.getMessage());
            }
        }
    }

    @PluginMethod
    public void cancelApkDownload(PluginCall call) {
        apkDownloadCancelled.set(true);
        JSObject ret = new JSObject();
        ret.put("ok", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void installCachedApk(PluginCall call) {
        Context ctx = getContext();
        File apkFile = getCachedApkFile();
        if (!apkFile.exists()) {
            call.reject("No downloaded APK update found in cache.");
            return;
        }
        PackageInfo arch = getArchiveInfo(ctx, apkFile);
        if (arch == null || !ctx.getPackageName().equals(arch.packageName)) {
            apkFile.delete();
            call.reject("Cached APK is invalid or corrupted. Please download again.");
            return;
        }
        if (!canInstallPackages(ctx)) {
            JSObject ret = new JSObject();
            ret.put("ok", true);
            ret.put("needsPermission", true);
            ret.put("launchedInstaller", false);
            call.resolve(ret);
            return;
        }
        boolean launched = launchApkInstallerIntent(ctx, apkFile);
        if (!launched) {
            call.reject("Could not open Android Package Installer.");
            return;
        }
        JSObject ret = new JSObject();
        ret.put("ok", true);
        ret.put("needsPermission", false);
        ret.put("launchedInstaller", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void downloadAndInstallApk(PluginCall call) {
        final String primaryUrl = call.getString("url", "");
        final String fallbackUrl = call.getString("fallbackUrl", "");
        final String expectedSha = call.getString("sha256", "").trim().toLowerCase(Locale.US);
        final long expectedCode = call.getInt("expectedVersionCode", 0);

        if (primaryUrl == null || primaryUrl.trim().isEmpty()) {
            call.reject("Missing APK download URL.");
            return;
        }
        if (!apkDownloadRunning.compareAndSet(false, true)) {
            call.reject("An APK update download is already in progress.");
            return;
        }

        apkDownloadCancelled.set(false);
        final Context ctx = getContext().getApplicationContext();

        apkDownloadExec.execute(() -> {
            File partFile = new File(getApkUpdatesDir(), "21-update.apk.part");
            File finalFile = getCachedApkFile();
            try {
                long installedCode = getInstalledVersionCode(ctx);

                // Reuse already-verified cached APK if it matches the requested versionCode!
                if (finalFile.exists() && expectedCode > 0) {
                    PackageInfo existingArch = getArchiveInfo(ctx, finalFile);
                    if (existingArch != null
                            && ctx.getPackageName().equals(existingArch.packageName)
                            && getArchiveVersionCode(existingArch) >= expectedCode) {
                        emitApkProgress("ready", 100, finalFile.length(), finalFile.length());
                        if (!canInstallPackages(ctx)) {
                            JSObject ret = new JSObject();
                            ret.put("ok", true);
                            ret.put("downloaded", true);
                            ret.put("needsPermission", true);
                            ret.put("launchedInstaller", false);
                            call.resolve(ret);
                            return;
                        }
                        boolean launched = launchApkInstallerIntent(ctx, finalFile);
                        if (!launched) {
                            call.reject("Could not launch Android Package Installer.");
                            return;
                        }
                        JSObject ret = new JSObject();
                        ret.put("ok", true);
                        ret.put("downloaded", true);
                        ret.put("needsPermission", false);
                        ret.put("launchedInstaller", true);
                        call.resolve(ret);
                        return;
                    }
                }

                if (partFile.exists()) partFile.delete();
                String actualSha;
                try {
                    actualSha = downloadUrlToFile(primaryUrl.trim(), partFile);
                } catch (Exception firstErr) {
                    if (apkDownloadCancelled.get() || fallbackUrl == null || fallbackUrl.trim().isEmpty() || fallbackUrl.trim().equals(primaryUrl.trim())) {
                        throw firstErr;
                    }
                    if (partFile.exists()) partFile.delete();
                    actualSha = downloadUrlToFile(fallbackUrl.trim(), partFile);
                }

                if (!expectedSha.isEmpty() && !expectedSha.equalsIgnoreCase(actualSha)) {
                    partFile.delete();
                    call.reject("APK checksum verification failed (file corrupted in transit).");
                    return;
                }

                PackageInfo arch = getArchiveInfo(ctx, partFile);
                if (arch == null) {
                    partFile.delete();
                    call.reject("Downloaded file is not a valid Android APK.");
                    return;
                }
                if (!ctx.getPackageName().equals(arch.packageName)) {
                    partFile.delete();
                    call.reject("Downloaded APK package mismatch: " + arch.packageName);
                    return;
                }
                long archCode = getArchiveVersionCode(arch);
                if (archCode > 0 && installedCode > 0 && archCode < installedCode) {
                    partFile.delete();
                    call.reject("Downloaded APK is older than the installed version.");
                    return;
                }

                if (finalFile.exists()) finalFile.delete();
                if (!partFile.renameTo(finalFile)) {
                    partFile.delete();
                    call.reject("Could not finalize downloaded APK in cache.");
                    return;
                }

                emitApkProgress("ready", 100, finalFile.length(), finalFile.length());

                if (!canInstallPackages(ctx)) {
                    JSObject ret = new JSObject();
                    ret.put("ok", true);
                    ret.put("downloaded", true);
                    ret.put("needsPermission", true);
                    ret.put("launchedInstaller", false);
                    ret.put("versionCode", archCode);
                    call.resolve(ret);
                    return;
                }

                boolean launched = launchApkInstallerIntent(ctx, finalFile);
                if (!launched) {
                    call.reject("APK verified, but Android Package Installer could not open.");
                    return;
                }

                JSObject ret = new JSObject();
                ret.put("ok", true);
                ret.put("downloaded", true);
                ret.put("needsPermission", false);
                ret.put("launchedInstaller", true);
                ret.put("versionCode", archCode);
                call.resolve(ret);
            } catch (Throwable err) {
                if (partFile.exists()) partFile.delete();
                String msg = err.getMessage() != null ? err.getMessage() : "APK download failed";
                call.reject(msg);
            } finally {
                apkDownloadRunning.set(false);
            }
        });
    }

    @PluginMethod
    public void requestSelfUninstall(PluginCall call) {
        try {
            Context ctx = getContext();
            Intent intent = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + ctx.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            JSObject ret = new JSObject();
            ret.put("ok", true);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not open uninstall prompt: " + e.getMessage());
        }
    }

    @PluginMethod
    public void saveBackupToDownloads(PluginCall call) {
        final String rawName = call.getString("fileName", "21_auto_backup.zip");
        final String b64Data = call.getString("base64Data", "");
        final String subFolder = call.getString("subFolder", "21-Backups");
        if (b64Data == null || b64Data.isEmpty()) {
            call.reject("Empty backup data.");
            return;
        }
        final String safeName = (rawName == null ? "21_auto_backup.zip" : rawName).replaceAll("[^a-zA-Z0-9._-]+", "_");
        final String safeSub = (subFolder == null ? "21-Backups" : subFolder).replaceAll("[^a-zA-Z0-9._-]+", "_");
        final Context ctx = getContext().getApplicationContext();

        apkDownloadExec.execute(() -> {
            try {
                byte[] bytes = Base64.decode(b64Data, Base64.DEFAULT);
                String savedPath = "";

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    String relDir = Environment.DIRECTORY_DOWNLOADS + "/" + safeSub;
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, safeName);
                    cv.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
                    cv.put(MediaStore.Downloads.RELATIVE_PATH, relDir);
                    Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri != null) {
                        try (OutputStream out = ctx.getContentResolver().openOutputStream(uri)) {
                            if (out != null) {
                                out.write(bytes);
                                out.flush();
                                savedPath = "Downloads/" + safeSub + "/" + safeName;
                            }
                        }
                    }
                }

                if (savedPath.isEmpty()) {
                    File baseDl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    File targetDir = new File(baseDl, safeSub);
                    if (!targetDir.exists()) targetDir.mkdirs();
                    File outFile = new File(targetDir, safeName);
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        fos.write(bytes);
                        fos.flush();
                    }
                    savedPath = "Downloads/" + safeSub + "/" + safeName;
                }

                JSObject ret = new JSObject();
                ret.put("ok", true);
                ret.put("savedPath", savedPath);
                ret.put("bytes", bytes.length);
                call.resolve(ret);
            } catch (Throwable e) {
                call.reject("Auto-backup save failed: " + (e.getMessage() != null ? e.getMessage() : "IO error"));
            }
        });
    }

    @PluginMethod
    public void startAlarmVibration(PluginCall call) {
        String mode = call.getString("mode", "urgent");
        try {
            FocusScheduleOverlay.startVibrationPublic(getContext(), mode);
        } catch (Throwable ignored) {}
        JSObject ret = new JSObject();
        ret.put("ok", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void stopAlarmVibration(PluginCall call) {
        try {
            FocusScheduleOverlay.stopVibrationPublic();
        } catch (Throwable ignored) {}
        JSObject ret = new JSObject();
        ret.put("ok", true);
        call.resolve(ret);
    }
}

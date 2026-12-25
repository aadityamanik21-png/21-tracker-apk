package com.strict21.tracker;

import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.text.TextUtils;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Capacitor Bridge Plugin for 21's Native App Blocker & YouTube Shorts Shield (v1.3.27).
 * Tracks MainActivity foreground/background lifecycle and excludes system/launcher apps
 * from the installed apps picker, plus home-screen widget snapshot & action sync.
 */
@CapacitorPlugin(name = "AppBlocker")
public class AppBlockerPlugin extends Plugin {

    private static volatile String pendingOpenTab = "";
    private static volatile String pendingOpenAction = "";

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

    @Override
    public void load() {
        super.load();
        AppBlockerService.setHostAppInForeground(true);
        if (getActivity() != null) captureIntentTab(getActivity().getIntent());
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        captureIntentTab(intent);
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
                JSObject row = new JSObject();
                row.put("packageName", pkg);
                row.put("label", ri.loadLabel(pm).toString());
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
            item.put("subText", "21 Calendar");
            item.put("kind", "event");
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
}

package com.strict21.tracker;

import android.app.Activity;
import android.app.NotificationManager;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.HapticFeedbackConstants;
import android.view.View;

import androidx.core.content.FileProvider;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Capacitor Native Bridge Plugin for 21 (v1.4.0):
 * - FocusLock Read-Only Cloud Sync (Native Credential Manager Google Sign-In + Read-Only Firestore reader)
 * - 1-Tap Launch into FocusLock (`com.focuslock.app`)
 * - 4 Minimal Home-Screen Widgets + Calendar & Task Alerts
 * - Full ZIP Auto-Backup to Downloads & In-App Self-Updating APK Installer
 */
@CapacitorPlugin(name = "AppBlocker")
public class AppBlockerPlugin extends Plugin {

    public static final String BRIDGE_VERSION = "1.4.1";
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

    @Override
    public void load() {
        super.load();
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
        if (getActivity() != null) captureIntentTab(getActivity().getIntent());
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
            NotificationManager nm = (NotificationManager) getContext().getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) return nm.areNotificationsEnabled();
            return true;
        } catch (Throwable ignored) {
            return true;
        }
    }


    // ==================== NATIVE 1MS TACTILE HAPTICS (ZERO VIBRATE PERM NEEDED) ====================

    @PluginMethod
    public void haptic(PluginCall call) {
        final String style = call.getString("style", "tick");
        final Activity act = getActivity();
        if (act == null) {
            call.resolve();
            return;
        }
        act.runOnUiThread(() -> {
            try {
                View target = (getBridge() != null && getBridge().getWebView() != null)
                        ? getBridge().getWebView()
                        : act.getWindow().getDecorView();
                if (target != null) {
                    int code = HapticFeedbackConstants.CLOCK_TICK;
                    if ("confirm".equals(style)) {
                        code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                                ? HapticFeedbackConstants.CONFIRM
                                : HapticFeedbackConstants.CONTEXT_CLICK;
                    } else if ("reject".equals(style)) {
                        code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                                ? HapticFeedbackConstants.REJECT
                                : HapticFeedbackConstants.LONG_PRESS;
                    } else if ("medium".equals(style)) {
                        code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                                ? HapticFeedbackConstants.CONTEXT_CLICK
                                : HapticFeedbackConstants.VIRTUAL_KEY;
                    } else if ("heavy".equals(style)) {
                        code = HapticFeedbackConstants.LONG_PRESS;
                    }
                    target.performHapticFeedback(code, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                }
            } catch (Throwable ignored) {}
            call.resolve();
        });
    }

    // ==================== FOCUSLOCK READ-ONLY SYNC BRIDGE ====================

    @PluginMethod
    public void getFocusLockStatus(PluginCall call) {
        Context ctx = getContext();
        FirebaseUser user = FocusLockBridge.getCurrentUser(ctx);
        JSObject ret = new JSObject();
        ret.put("available", true);
        ret.put("bridgeVersion", BRIDGE_VERSION);
        ret.put("focusLockInstalled", FocusLockBridge.isFocusLockInstalled(ctx));
        ret.put("signedIn", user != null);
        ret.put("uid", user != null ? user.getUid() : "");
        ret.put("email", (user != null && user.getEmail() != null) ? user.getEmail() : "");
        ret.put("displayName", (user != null && user.getDisplayName() != null) ? user.getDisplayName() : "");
        ret.put("packageName", ctx.getPackageName());
        ret.put("signingCertSha1", getInstalledCertDigest(ctx, "SHA-1", true));
        ret.put("signingCertSha256", getInstalledCertDigest(ctx, "SHA-256", false));
        call.resolve(ret);
    }

    @PluginMethod
    public void signInFocusLock(PluginCall call) {
        Activity act = getActivity();
        if (act == null) {
            call.reject("Activity unavailable");
            return;
        }
        FocusLockBridge.signInWithGoogle(act, new FocusLockBridge.AuthCallback() {
            @Override
            public void onSuccess(FirebaseUser user) {
                JSObject ret = new JSObject();
                ret.put("ok", true);
                ret.put("uid", user.getUid());
                ret.put("email", user.getEmail() != null ? user.getEmail() : "");
                ret.put("displayName", user.getDisplayName() != null ? user.getDisplayName() : "");
                call.resolve(ret);
            }

            @Override
            public void onError(String message) {
                call.reject(message != null ? message : "Google Sign-In failed");
            }
        });
    }

    @PluginMethod
    public void signOutFocusLock(PluginCall call) {
        FocusLockBridge.signOut(getContext(), () -> {
            JSObject ret = new JSObject();
            ret.put("ok", true);
            call.resolve(ret);
        });
    }

    @PluginMethod
    public void fetchFocusLockSnapshot(PluginCall call) {
        FocusLockBridge.fetchReadOnlySnapshot(getContext(), new FocusLockBridge.SnapshotCallback() {
            @Override
            public void onSuccess(JSONObject result) {
                try {
                    call.resolve(JSObject.fromJSONObject(result));
                } catch (Throwable e) {
                    call.reject("Snapshot serialization error: " + e.getMessage());
                }
            }

            @Override
            public void onError(String message) {
                call.reject(message != null ? message : "Could not read FocusLock snapshot");
            }
        });
    }

    @PluginMethod
    public void openFocusLockApp(PluginCall call) {
        boolean opened = FocusLockBridge.openFocusLockApp(getContext());
        JSObject ret = new JSObject();
        ret.put("ok", opened);
        ret.put("installed", FocusLockBridge.isFocusLockInstalled(getContext()));
        call.resolve(ret);
    }

    // ==================== CORE PERMISSIONS & STATUS ====================

    @PluginMethod
    public void getStatus(PluginCall call) {
        Context ctx = getContext();
        JSObject ret = new JSObject();
        ret.put("available", true);
        ret.put("serviceVersion", BRIDGE_VERSION);
        ret.put("notificationsEnabled", areNotificationsEnabled());
        ret.put("exactAlarmsAllowed", CalendarReminderManager.canScheduleExactAlarms(ctx));
        ret.put("batteryIgnored", isBatteryIgnored());
        ret.put("focusLockInstalled", FocusLockBridge.isFocusLockInstalled(ctx));
        ret.put("packageName", ctx.getPackageName());
        ret.put("signingCertSha1", getInstalledCertDigest(ctx, "SHA-1", true));
        call.resolve(ret);
    }

    @PluginMethod
    public void openPermissionSettings(PluginCall call) {
        String type = call.getString("type", "notifications");
        Context ctx = getContext();
        Intent intent;
        try {
            if ("battery".equals(type) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + ctx.getPackageName()));
            } else if ("exact_alarms".equals(type) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + ctx.getPackageName()));
            } else if ("notifications".equals(type)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    intent.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName());
                } else {
                    intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + ctx.getPackageName()));
                }
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + ctx.getPackageName()));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            call.resolve();
        } catch (Throwable e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + ctx.getPackageName()));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
                call.resolve();
            } catch (Throwable e2) {
                call.reject("Could not open settings: " + e2.getMessage());
            }
        }
    }

    // ==================== HOME SCREEN WIDGETS ====================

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
            call.reject("Widget action sync failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void getInstalledWidgets(PluginCall call) {
        try {
            Context ctx = getContext();
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            String pkg = ctx.getPackageName();
            boolean pinSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && mgr != null && mgr.isRequestPinAppWidgetSupported();

            String[][] specs = new String[][]{
                    {"align_cal", "AlignmentCalendarWidgetProvider", "21 · Alignment Calendar"},
                    {"min_focus", "MinimalFocusWidgetProvider", "21 · Focus Goal"},
                    {"min_today", "MinimalTodayWidgetProvider", "21 · Today"},
                    {"min_habits", "MinimalHabitsWidgetProvider", "21 · Habits"}
            };

            List<AppWidgetProviderInfo> allProviders = mgr != null ? mgr.getInstalledProvidersForPackage(pkg, null) : null;
            JSArray out = new JSArray();
            int registeredCount = 0;
            int placedTotal = 0;
            for (String[] s : specs) {
                String clsName = pkg + "." + s[1];
                ComponentName cn = new ComponentName(pkg, clsName);
                boolean registered = false;
                if (allProviders != null) {
                    for (AppWidgetProviderInfo pi : allProviders) {
                        if (pi != null && pi.provider != null && cn.equals(pi.provider)) {
                            registered = true;
                            break;
                        }
                    }
                }
                int[] ids = mgr != null ? mgr.getAppWidgetIds(cn) : new int[0];
                int placed = ids != null ? ids.length : 0;
                if (registered) registeredCount++;
                placedTotal += placed;
                JSObject row = new JSObject();
                row.put("key", s[0]);
                row.put("className", s[1]);
                row.put("label", s[2]);
                row.put("registered", registered);
                row.put("placedCount", placed);
                out.put(row);
            }

            JSObject ret = new JSObject();
            ret.put("pinSupported", pinSupported);
            ret.put("registeredCount", registeredCount);
            ret.put("placedTotal", placedTotal);
            ret.put("widgets", out);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not inspect widgets: " + e.getMessage());
        }
    }

    @PluginMethod
    public void pinWidget(PluginCall call) {
        String key = call.getString("key", "align_cal");
        Context ctx = getContext();
        String pkg = ctx.getPackageName();
        String simpleCls = "AlignmentCalendarWidgetProvider";
        if ("min_focus".equals(key)) simpleCls = "MinimalFocusWidgetProvider";
        else if ("min_today".equals(key)) simpleCls = "MinimalTodayWidgetProvider";
        else if ("min_habits".equals(key)) simpleCls = "MinimalHabitsWidgetProvider";

        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                call.reject("Pinning requires Android 8+. Long-press your home screen -> Widgets -> 21.");
                return;
            }
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            if (mgr == null || !mgr.isRequestPinAppWidgetSupported()) {
                call.reject("Launcher does not support 1-tap pinning. Long-press your home screen -> Widgets -> 21.");
                return;
            }
            ComponentName provider = new ComponentName(pkg, pkg + "." + simpleCls);
            boolean ok = mgr.requestPinAppWidget(provider, null, null);
            JSObject ret = new JSObject();
            ret.put("requested", ok);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Could not pin widget: " + e.getMessage());
        }
    }

    // ==================== CALENDAR & TASK ALERTS ====================

    @PluginMethod
    public void syncCalendarReminders(PluginCall call) {
        try {
            String raw = call.getString("remindersJson", "[]");
            int scheduled = CalendarReminderManager.syncReminders(getContext(), raw);
            JSObject ret = new JSObject();
            ret.put("scheduled", scheduled);
            ret.put("exactAllowed", CalendarReminderManager.canScheduleExactAlarms(getContext()));
            ret.put("notificationsEnabled", areNotificationsEnabled());
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Calendar reminder sync failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void testCalendarNotification(PluginCall call) {
        try {
            Context ctx = getContext();
            String priority = call.getString("priority", "normal");
            int snoozeMin = Math.max(1, Math.min(120, call.getInt("snoozeMin", 10)));
            boolean isUrgent = "urgent".equals(priority);
            Intent i = new Intent(ctx, CalendarAlarmReceiver.class);
            i.setAction(CalendarAlarmReceiver.ACTION_FIRE_REMINDER);
            i.putExtra("id", isUrgent ? 39998 : 39999);
            i.putExtra("title", isUrgent ? "Urgent Alert Ready" : "21 Calendar Alerts Ready");
            i.putExtra("body", isUrgent
                    ? "High-priority alarm-strength alerts & custom Snooze (" + snoozeMin + "m) are active."
                    : "Your Events, Targets & Blueprint reminders will arrive right on time.");
            i.putExtra("subText", isUrgent ? "Urgent Test" : "Calendar Test");
            i.putExtra("kind", "event");
            i.putExtra("priority", priority);
            i.putExtra("snoozeMin", snoozeMin);
            i.putExtra("openTab", "schedule");
            i.putExtra("accent", isUrgent ? "#E11D48" : "#38BDF8");
            ctx.sendBroadcast(i);
            JSObject ret = new JSObject();
            ret.put("ok", true);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Test alert failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void getCalendarNotifStatus(PluginCall call) {
        try {
            Context ctx = getContext();
            JSONArray up = CalendarReminderManager.getUpcomingList(ctx);
            JSArray out = new JSArray();
            for (int i = 0; i < up.length(); i++) {
                out.put(JSObject.fromJSONObject(up.getJSONObject(i)));
            }
            JSObject ret = new JSObject();
            ret.put("notificationsEnabled", areNotificationsEnabled());
            ret.put("exactAllowed", CalendarReminderManager.canScheduleExactAlarms(ctx));
            ret.put("upcoming", out);
            call.resolve(ret);
        } catch (Throwable e) {
            call.reject("Failed to read calendar queue: " + e.getMessage());
        }
    }

    @PluginMethod
    public void openExactAlarmSettings(PluginCall call) {
        Context ctx = getContext();
        try {
            Intent intent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.getPackageName()))
                    : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            call.resolve();
        } catch (Throwable e) {
            call.reject("Could not open Exact Alarm settings: " + e.getMessage());
        }
    }

    // ==================== IN-APP SELF-UPDATING APK ENGINE ====================

    private File getApkUpdatesDir() {
        File dir = new File(getContext().getCacheDir(), "apk-updates");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File getCachedApkFile() {
        return new File(getApkUpdatesDir(), "21-update-latest.apk");
    }

    @SuppressWarnings("deprecation")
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
            return pi.versionName != null ? pi.versionName : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    private String extractCertDigest(PackageInfo pi, String algo, boolean withColons) {
        if (pi == null) return "";
        try {
            Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                SigningInfo si = pi.signingInfo;
                if (si != null) {
                    sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
                }
            }
            if ((sigs == null || sigs.length == 0) && pi.signatures != null) {
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length == 0) return "";
            MessageDigest md = MessageDigest.getInstance(algo);
            byte[] dig = md.digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder(dig.length * 3);
            for (int i = 0; i < dig.length; i++) {
                if (withColons && i > 0) sb.append(':');
                sb.append(String.format(Locale.US, withColons ? "%02X" : "%02x", dig[i]));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    private String getInstalledCertDigest(Context ctx, String algo, boolean withColons) {
        try {
            int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), flags);
            return extractCertDigest(pi, algo, withColons);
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
            return extractCertDigest(pi, "SHA-256", false);
        } catch (Throwable ignored) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    private PackageInfo getArchiveInfo(Context ctx, File apkFile) {
        if (apkFile == null || !apkFile.exists() || apkFile.length() < 100_000L) return null;
        try {
            return ctx.getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private long getArchiveVersionCode(PackageInfo pi) {
        if (pi == null) return 0L;
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? pi.getLongVersionCode() : pi.versionCode;
    }

    private void cleanupObsoleteCachedApk() {
        try {
            Context ctx = getContext();
            File cached = getCachedApkFile();
            if (!cached.exists()) return;
            long installedCode = getInstalledVersionCode(ctx);
            PackageInfo arch = getArchiveInfo(ctx, cached);
            if (arch == null || !ctx.getPackageName().equals(arch.packageName) || getArchiveVersionCode(arch) <= installedCode) {
                cached.delete();
            }
        } catch (Throwable ignored) {}
    }

    private boolean canInstallPackages(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        try {
            return ctx.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean launchApkInstallerIntent(Context ctx, File apkFile) {
        try {
            String authority = ctx.getPackageName() + ".fileprovider";
            Uri contentUri = FileProvider.getUriForFile(ctx, authority, apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return true;
        } catch (Throwable e) {
            try {
                String authority = ctx.getPackageName() + ".fileprovider";
                Uri contentUri = FileProvider.getUriForFile(ctx, authority, apkFile);
                Intent intent = new Intent(Intent.ACTION_INSTALL_PACKAGE);
                intent.setData(contentUri);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    private void emitApkProgress(String phase, long downloaded, long total, int pct) {
        try {
            JSObject ev = new JSObject();
            ev.put("phase", phase);
            ev.put("downloadedBytes", downloaded);
            ev.put("totalBytes", total);
            ev.put("percent", pct);
            notifyListeners("apkUpdateProgress", ev);
        } catch (Throwable ignored) {}
    }

    private String downloadUrlToFileWithSha256(String urlStr, File destFile) throws Exception {
        String currentUrl = urlStr;
        HttpURLConnection conn = null;
        try {
            for (int hop = 0; hop < 8; hop++) {
                URL u = new URL(currentUrl);
                conn = (HttpURLConnection) u.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(20_000);
                conn.setReadTimeout(35_000);
                conn.setRequestProperty("User-Agent", "21-Tracker-Android-Updater");
                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == HttpURLConnection.HTTP_SEE_OTHER
                        || code == 307
                        || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (loc == null || loc.trim().isEmpty()) throw new Exception("Empty redirect");
                    URL resolved = new URL(u, loc.trim());
                    currentUrl = resolved.toExternalForm();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    throw new Exception("HTTP " + code);
                }
                break;
            }
            if (conn == null) throw new Exception("No connection");

            long total = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                    ? conn.getContentLengthLong()
                    : conn.getContentLength();

            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            long downloaded = 0L;
            long lastEmitMs = 0L;

            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 32768);
                 FileOutputStream out = new FileOutputStream(destFile)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (apkDownloadCancelled.get()) {
                        throw new Exception("Download cancelled");
                    }
                    out.write(buf, 0, n);
                    sha256.update(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastEmitMs >= 160L) {
                        lastEmitMs = now;
                        int pct = total > 0 ? (int) Math.min(96L, (downloaded * 96L) / total) : 50;
                        emitApkProgress("downloading", downloaded, total, Math.max(2, pct));
                    }
                }
                out.flush();
            }

            if (downloaded < 250_000L) {
                throw new Exception("Downloaded APK is unexpectedly small (" + downloaded + " B)");
            }
            byte[] digest = sha256.digest();
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) hex.append(String.format(Locale.US, "%02x", b));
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
        ret.put("serviceVersion", BRIDGE_VERSION);
        ret.put("packageName", ctx.getPackageName());
        ret.put("canRequestPackageInstalls", canInstallPackages(ctx));
        ret.put("hasCachedApk", validCached);
        ret.put("cachedApkVersionCode", validCached ? cachedCode : 0L);
        ret.put("signingCertSha1", getInstalledCertDigest(ctx, "SHA-1", true));
        ret.put("signingCertSha256", getInstalledCertDigest(ctx, "SHA-256", false));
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
        ret.put("cancelled", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void installCachedApk(PluginCall call) {
        Context ctx = getContext();
        File cached = getCachedApkFile();
        PackageInfo arch = getArchiveInfo(ctx, cached);
        if (arch == null || !ctx.getPackageName().equals(arch.packageName)) {
            call.reject("No verified APK ready to install.");
            return;
        }
        if (!canInstallPackages(ctx)) {
            JSObject ret = new JSObject();
            ret.put("needsPermission", true);
            ret.put("launched", false);
            call.resolve(ret);
            return;
        }
        boolean launched = launchApkInstallerIntent(ctx, cached);
        if (!launched) {
            call.reject("Could not launch Android package installer.");
            return;
        }
        JSObject ret = new JSObject();
        ret.put("needsPermission", false);
        ret.put("launched", true);
        call.resolve(ret);
    }

    @PluginMethod
    public void downloadAndInstallApk(PluginCall call) {
        final String primaryUrl = call.getString("url", "").trim();
        final String fallbackUrl = call.getString("fallbackUrl", "").trim();
        final String expectedSha = call.getString("sha256", "").trim().toLowerCase(Locale.US);
        final long expectedCode = call.getInt("expectedVersionCode", 0);
        if (primaryUrl.isEmpty()) {
            call.reject("Missing APK download URL");
            return;
        }
        if (!apkDownloadRunning.compareAndSet(false, true)) {
            call.reject("APK update already downloading");
            return;
        }
        apkDownloadCancelled.set(false);
        final Context ctx = getContext();

        apkDownloadExec.execute(() -> {
            File tmp = new File(getApkUpdatesDir(), "21-update-downloading.apk");
            File cached = getCachedApkFile();
            try {
                emitApkProgress("downloading", 0L, 0L, 4);
                String actualSha;
                try {
                    actualSha = downloadUrlToFileWithSha256(primaryUrl, tmp);
                } catch (Exception firstErr) {
                    if (apkDownloadCancelled.get() || fallbackUrl.isEmpty() || fallbackUrl.equals(primaryUrl)) {
                        throw firstErr;
                    }
                    actualSha = downloadUrlToFileWithSha256(fallbackUrl, tmp);
                }

                emitApkProgress("verifying", tmp.length(), tmp.length(), 98);
                if (!expectedSha.isEmpty() && !expectedSha.equalsIgnoreCase(actualSha)) {
                    throw new Exception("APK SHA-256 mismatch — download corrupted.");
                }

                PackageInfo arch = getArchiveInfo(ctx, tmp);
                if (arch == null) throw new Exception("Downloaded file is not a valid Android APK.");
                if (!ctx.getPackageName().equals(arch.packageName)) {
                    throw new Exception("Package ID mismatch (" + arch.packageName + ").");
                }
                long installedCode = getInstalledVersionCode(ctx);
                long archCode = getArchiveVersionCode(arch);
                if (expectedCode > 0 && archCode < expectedCode) {
                    throw new Exception("Downloaded APK versionCode (" + archCode + ") is older than expected.");
                }
                if (archCode <= installedCode) {
                    throw new Exception("APK v" + (arch.versionName != null ? arch.versionName : archCode) + " is already installed.");
                }

                String installedCert = getInstalledCertDigest(ctx, "SHA-256", false);
                String archCert = getArchiveCertSha256(ctx, tmp);
                if (!installedCert.isEmpty() && !archCert.isEmpty() && !installedCert.equalsIgnoreCase(archCert)) {
                    throw new Exception("Signing certificate mismatch — APK was signed with a different keystore.");
                }

                if (cached.exists()) cached.delete();
                if (!tmp.renameTo(cached)) {
                    try (FileInputStream fis = new FileInputStream(tmp);
                         FileOutputStream fos = new FileOutputStream(cached)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = fis.read(buf)) != -1) fos.write(buf, 0, n);
                    }
                    tmp.delete();
                }

                emitApkProgress("ready", cached.length(), cached.length(), 100);

                if (!canInstallPackages(ctx)) {
                    JSObject ret = new JSObject();
                    ret.put("ok", true);
                    ret.put("needsPermission", true);
                    ret.put("launched", false);
                    ret.put("sha256", actualSha);
                    ret.put("versionCode", archCode);
                    call.resolve(ret);
                    return;
                }

                boolean launched = launchApkInstallerIntent(ctx, cached);
                if (!launched) throw new Exception("Could not open Android Package Installer.");

                JSObject ret = new JSObject();
                ret.put("ok", true);
                ret.put("needsPermission", false);
                ret.put("launched", true);
                ret.put("sha256", actualSha);
                ret.put("versionCode", archCode);
                call.resolve(ret);
            } catch (Throwable e) {
                try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
                call.reject(e.getMessage() != null ? e.getMessage() : "APK update failed");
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
            call.resolve();
        } catch (Throwable e) {
            call.reject("Could not open uninstall prompt: " + e.getMessage());
        }
    }

    @PluginMethod
    public void saveBackupToDownloads(PluginCall call) {
        final String fileName = call.getString("fileName", "").trim();
        final String b64Data = call.getString("base64Data", "");
        final String subFolder = call.getString("subFolder", "21-Backups").trim();
        if (fileName.isEmpty() || b64Data == null || b64Data.isEmpty()) {
            call.reject("Missing backup fileName or base64Data");
            return;
        }
        final String safeName = fileName.replaceAll("[^a-zA-Z0-9._-]+", "_");
        final String safeSub = subFolder.isEmpty() ? "21-Backups" : subFolder.replaceAll("[^a-zA-Z0-9._-]+", "_");
        final Context ctx = getContext();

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
}

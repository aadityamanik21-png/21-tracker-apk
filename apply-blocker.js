/**
 * 21 — Automatic Native App Blocker, Shorts Shield & Minimalist Widgets Injector (v1.3.20)
 * Runs right AFTER `npx cap sync android` and BEFORE `./gradlew assembleDebug`
 * in GitHub Actions (or locally). Zero external dependencies.
 *
 * Automatically:
 *  1. Copies AppBlockerPlugin.java & AppBlockerService.java
 *  2. Generates 3 minimalist Android home screen widgets (Today's Plan, Quick Log, Focus & Shield)
 *  3. Patches AndroidManifest.xml, strings.xml & MainActivity.java
 *  4. Adds Google's official Maven Central mirror ahead of mavenCentral() to prevent HTTP 429 errors
 */
const fs = require('fs');
const path = require('path');

const ROOT = process.cwd();
const SRC_DIR = __dirname;
const ANDROID_DIR = path.join(ROOT, 'android');
const ANDROID_MAIN = path.join(ANDROID_DIR, 'app', 'src', 'main');

const WIDGET_JAVA_TEMPLATES = {
  "Widget21Helper.java": "package __PKG__;\n\nimport android.app.PendingIntent;\nimport android.appwidget.AppWidgetManager;\nimport android.content.ComponentName;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.content.SharedPreferences;\n\nimport org.json.JSONArray;\nimport org.json.JSONObject;\n\nimport java.text.SimpleDateFormat;\nimport java.util.Date;\nimport java.util.Locale;\n\n/**\n * Shared snapshot store, instant refresher, and offline action queue\n * for 21's minimalist Android home screen widgets (v1.3.20).\n */\npublic final class Widget21Helper {\n    public static final String PREFS = AppBlockerService.PREFS_NAME;\n    public static final String KEY_WIDGET_SNAPSHOT = \"widget_snapshot_json\";\n    public static final String KEY_WIDGET_ACTIONS = \"widget_actions_json\";\n    public static final String EXTRA_OPEN_TAB = \"strict21_open_tab\";\n\n    public static final String ACTION_TOGGLE_PRIO = \"__PKG__.WIDGET_TOGGLE_PRIO\";\n    public static final String ACTION_TOGGLE_TASK = \"__PKG__.WIDGET_TOGGLE_TASK\";\n    public static final String ACTION_ADD_STUDY = \"__PKG__.WIDGET_ADD_STUDY\";\n    public static final String ACTION_TOGGLE_EXERCISE = \"__PKG__.WIDGET_TOGGLE_EXERCISE\";\n    public static final String ACTION_TOGGLE_SHIELD = \"__PKG__.WIDGET_TOGGLE_SHIELD\";\n    public static final String ACTION_TOGGLE_SHORTS = \"__PKG__.WIDGET_TOGGLE_SHORTS\";\n\n    private Widget21Helper() {}\n\n    public static SharedPreferences sp(Context ctx) {\n        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);\n    }\n\n    public static String todayIso() {\n        return new SimpleDateFormat(\"yyyy-MM-dd\", Locale.US).format(new Date());\n    }\n\n    public static JSONObject readSnapshot(Context ctx) {\n        JSONObject snap;\n        try {\n            String raw = sp(ctx).getString(KEY_WIDGET_SNAPSHOT, \"{}\");\n            snap = new JSONObject(raw == null || raw.isEmpty() ? \"{}\" : raw);\n        } catch (Throwable ignored) {\n            snap = new JSONObject();\n        }\n        String today = todayIso();\n        String savedDate = snap.optString(\"date\", \"\");\n        if (!savedDate.isEmpty() && !today.equals(savedDate)) {\n            try {\n                snap.put(\"date\", today);\n                snap.put(\"studyHrs\", 0.0);\n                snap.put(\"exerciseDone\", false);\n                snap.put(\"doneToday\", 0);\n                snap.put(\"totalToday\", 0);\n                snap.put(\"priorities\", new JSONArray());\n                snap.put(\"tasks\", new JSONArray());\n            } catch (Throwable ignored) {}\n        }\n        return snap;\n    }\n\n    public static void writeSnapshot(Context ctx, JSONObject obj) {\n        if (obj == null) return;\n        sp(ctx).edit().putString(KEY_WIDGET_SNAPSHOT, obj.toString()).apply();\n        refreshAllWidgets(ctx);\n    }\n\n    public static void enqueueAction(Context ctx, JSONObject action) {\n        try {\n            SharedPreferences prefs = sp(ctx);\n            JSONArray q;\n            try { q = new JSONArray(prefs.getString(KEY_WIDGET_ACTIONS, \"[]\")); }\n            catch (Throwable t) { q = new JSONArray(); }\n            action.put(\"ts\", System.currentTimeMillis());\n            action.put(\"date\", todayIso());\n            q.put(action);\n            while (q.length() > 100) q.remove(0);\n            prefs.edit().putString(KEY_WIDGET_ACTIONS, q.toString()).apply();\n        } catch (Throwable ignored) {}\n    }\n\n    public static PendingIntent openAppTabIntent(Context ctx, String tab, int reqCode) {\n        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());\n        if (launch == null) launch = new Intent();\n        launch.putExtra(EXTRA_OPEN_TAB, tab);\n        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);\n        return PendingIntent.getActivity(\n                ctx, reqCode, launch,\n                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE\n        );\n    }\n\n    public static PendingIntent broadcastIntent(Context ctx, Class<?> receiver, String action, String extraKey, String extraVal, int reqCode) {\n        Intent i = new Intent(ctx, receiver);\n        i.setAction(action);\n        if (extraKey != null && extraVal != null) i.putExtra(extraKey, extraVal);\n        return PendingIntent.getBroadcast(\n                ctx, reqCode, i,\n                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE\n        );\n    }\n\n    public static void refreshAllWidgets(Context ctx) {\n        try {\n            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);\n            int[] planIds = mgr.getAppWidgetIds(new ComponentName(ctx, PlanWidgetProvider.class));\n            if (planIds != null && planIds.length > 0) PlanWidgetProvider.updateAll(ctx, mgr, planIds);\n\n            int[] logIds = mgr.getAppWidgetIds(new ComponentName(ctx, QuickLogWidgetProvider.class));\n            if (logIds != null && logIds.length > 0) QuickLogWidgetProvider.updateAll(ctx, mgr, logIds);\n\n            int[] shieldIds = mgr.getAppWidgetIds(new ComponentName(ctx, FocusShieldWidgetProvider.class));\n            if (shieldIds != null && shieldIds.length > 0) FocusShieldWidgetProvider.updateAll(ctx, mgr, shieldIds);\n        } catch (Throwable ignored) {}\n    }\n\n    public static void handleQuickBroadcast(Context ctx, Intent intent) {\n        if (intent == null || intent.getAction() == null) return;\n        String act = intent.getAction();\n        JSONObject snap = readSnapshot(ctx);\n        try {\n            if (ACTION_TOGGLE_PRIO.equals(act)) {\n                String idxRaw = intent.getStringExtra(\"idx\");\n                if (idxRaw == null) return;\n                int idx = Integer.parseInt(idxRaw);\n                JSONArray prios = snap.optJSONArray(\"priorities\");\n                if (prios != null && idx >= 0 && idx < prios.length()) {\n                    JSONObject p = prios.getJSONObject(idx);\n                    boolean next = !p.optBoolean(\"done\", false);\n                    p.put(\"done\", next);\n                    writeSnapshot(ctx, snap);\n                    int origIdx = p.optInt(\"origIdx\", idx); enqueueAction(ctx, new JSONObject().put(\"type\", \"toggle_prio\").put(\"idx\", origIdx).put(\"done\", next));\n                }\n            } else if (ACTION_TOGGLE_TASK.equals(act)) {\n                String taskId = intent.getStringExtra(\"id\");\n                JSONArray tasks = snap.optJSONArray(\"tasks\");\n                if (tasks != null && taskId != null) {\n                    for (int i = 0; i < tasks.length(); i++) {\n                        JSONObject t = tasks.getJSONObject(i);\n                        if (taskId.equals(t.optString(\"id\"))) {\n                            boolean next = !t.optBoolean(\"done\", false);\n                            t.put(\"done\", next);\n                            int d = snap.optInt(\"doneToday\", 0) + (next ? 1 : -1);\n                            snap.put(\"doneToday\", Math.max(0, d));\n                            writeSnapshot(ctx, snap);\n                            enqueueAction(ctx, new JSONObject().put(\"type\", \"toggle_task\").put(\"id\", taskId).put(\"done\", next));\n                            break;\n                        }\n                    }\n                }\n            } else if (ACTION_ADD_STUDY.equals(act)) {\n                double next = Math.round((snap.optDouble(\"studyHrs\", 0.0) + 0.5) * 10.0) / 10.0;\n                snap.put(\"studyHrs\", next);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject().put(\"type\", \"add_study\").put(\"delta\", 0.5));\n            } else if (ACTION_TOGGLE_EXERCISE.equals(act)) {\n                boolean next = !snap.optBoolean(\"exerciseDone\", false);\n                snap.put(\"exerciseDone\", next);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject().put(\"type\", \"set_exercise\").put(\"done\", next));\n            } else if (ACTION_TOGGLE_SHIELD.equals(act) || ACTION_TOGGLE_SHORTS.equals(act)) {\n                SharedPreferences prefs = sp(ctx);\n                String cfgRaw = prefs.getString(AppBlockerService.KEY_CONFIG, \"{}\");\n                JSONObject cfg = new JSONObject(cfgRaw == null || cfgRaw.isEmpty() ? \"{}\" : cfgRaw);\n                if (ACTION_TOGGLE_SHIELD.equals(act)) {\n                    boolean nextAlways = !cfg.optBoolean(\"alwaysBlock\", false);\n                    cfg.put(\"enabled\", nextAlways ? true : cfg.optBoolean(\"blockDuringFocus\", false));\n                    cfg.put(\"alwaysBlock\", nextAlways);\n                    cfg.put(\"focusSessionActive\", false);\n                    cfg.put(\"sessionActive\", nextAlways);\n                    cfg.put(\"sessionEndWallMs\", 0L);\n                    snap.put(\"shieldOn\", nextAlways);\n                } else {\n                    boolean nextShorts = !cfg.optBoolean(\"shortsBlockEnabled\", true);\n                    cfg.put(\"shortsBlockEnabled\", nextShorts);\n                    cfg.put(\"shortsAlwaysOn\", nextShorts);\n                    cfg.put(\"blockBrowserShorts\", nextShorts);\n                    snap.put(\"shortsOn\", nextShorts);\n                }\n                String raw = cfg.toString();\n                prefs.edit().putString(AppBlockerService.KEY_CONFIG, raw).apply();\n                AppBlockerService.onConfigUpdated(raw);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject()\n                        .put(\"type\", ACTION_TOGGLE_SHIELD.equals(act) ? \"set_shield\" : \"set_shorts\")\n                        .put(\"on\", ACTION_TOGGLE_SHIELD.equals(act) ? cfg.optBoolean(\"alwaysBlock\") : cfg.optBoolean(\"shortsBlockEnabled\")));\n            }\n        } catch (Throwable ignored) {}\n    }\n}\n",
  "PlanWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.view.View;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONArray;\nimport org.json.JSONObject;\n\npublic class PlanWidgetProvider extends AppWidgetProvider {\n\n    @Override\n    public void onReceive(Context context, Intent intent) {\n        String a = intent != null ? intent.getAction() : \"\";\n        if (Widget21Helper.ACTION_TOGGLE_PRIO.equals(a) || Widget21Helper.ACTION_TOGGLE_TASK.equals(a)) {\n            Widget21Helper.handleQuickBroadcast(context, intent);\n            return;\n        }\n        super.onReceive(context, intent);\n    }\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n        int done = snap.optInt(\"doneToday\", 0);\n        int total = snap.optInt(\"totalToday\", 0);\n        JSONArray prios = snap.optJSONArray(\"priorities\");\n        JSONArray tasks = snap.optJSONArray(\"tasks\");\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_plan);\n            rv.setTextViewText(R.id.w_plan_count, total > 0 ? (done + \" / \" + total) : \"Plan\");\n            rv.setOnClickPendingIntent(R.id.w_plan_header, Widget21Helper.openAppTabIntent(ctx, \"plan\", 100));\n            rv.setOnClickPendingIntent(R.id.w_plan_add, Widget21Helper.openAppTabIntent(ctx, \"plan\", 101));\n\n            bindRow(ctx, rv, prios, 0, R.id.w_p1_row, R.id.w_p1_check, R.id.w_p1_txt, true, 110);\n            bindRow(ctx, rv, prios, 1, R.id.w_p2_row, R.id.w_p2_check, R.id.w_p2_txt, true, 111);\n            bindRow(ctx, rv, tasks, 0, R.id.w_t1_row, R.id.w_t1_check, R.id.w_t1_txt, false, 120);\n            bindRow(ctx, rv, tasks, 1, R.id.w_t2_row, R.id.w_t2_check, R.id.w_t2_txt, false, 121);\n\n            boolean empty = (prios == null || prios.length() == 0) && (tasks == null || tasks.length() == 0);\n            rv.setViewVisibility(R.id.w_plan_empty, empty ? View.VISIBLE : View.GONE);\n            if (empty) {\n                rv.setOnClickPendingIntent(R.id.w_plan_empty, Widget21Helper.openAppTabIntent(ctx, \"plan\", 102));\n            }\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n\n    private static void bindRow(Context ctx, RemoteViews rv, JSONArray arr, int idx, int rowId, int chkId, int txtId, boolean isPrio, int req) {\n        if (arr == null || idx >= arr.length()) {\n            rv.setViewVisibility(rowId, View.GONE);\n            return;\n        }\n        JSONObject item = arr.optJSONObject(idx);\n        if (item == null || item.optString(\"text\", \"\").trim().isEmpty()) {\n            rv.setViewVisibility(rowId, View.GONE);\n            return;\n        }\n        boolean done = item.optBoolean(\"done\", false);\n        rv.setViewVisibility(rowId, View.VISIBLE);\n        rv.setTextViewText(chkId, done ? \"\\u25CF\" : \"\\u25CB\");\n        rv.setTextColor(chkId, Color.parseColor(done ? \"#34D399\" : (isPrio ? \"#A78BFA\" : \"#64748B\")));\n        rv.setTextViewText(txtId, item.optString(\"text\", \"\"));\n        rv.setTextColor(txtId, Color.parseColor(done ? \"#71717A\" : \"#F4F4F5\"));\n\n        String action = isPrio ? Widget21Helper.ACTION_TOGGLE_PRIO : Widget21Helper.ACTION_TOGGLE_TASK;\n        String key = isPrio ? \"idx\" : \"id\";\n        String val = isPrio ? String.valueOf(idx) : item.optString(\"id\", \"\");\n        rv.setOnClickPendingIntent(rowId, Widget21Helper.broadcastIntent(ctx, PlanWidgetProvider.class, action, key, val, req));\n    }\n}\n",
  "QuickLogWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONObject;\n\nimport java.util.Locale;\n\npublic class QuickLogWidgetProvider extends AppWidgetProvider {\n\n    @Override\n    public void onReceive(Context context, Intent intent) {\n        String a = intent != null ? intent.getAction() : \"\";\n        if (Widget21Helper.ACTION_ADD_STUDY.equals(a) || Widget21Helper.ACTION_TOGGLE_EXERCISE.equals(a)) {\n            Widget21Helper.handleQuickBroadcast(context, intent);\n            return;\n        }\n        super.onReceive(context, intent);\n    }\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n        int streak = snap.optInt(\"streak\", 0);\n        double study = snap.optDouble(\"studyHrs\", 0.0);\n        boolean exDone = snap.optBoolean(\"exerciseDone\", false);\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_quick_log);\n            rv.setTextViewText(R.id.w_ql_streak, String.valueOf(streak));\n            rv.setTextViewText(R.id.w_ql_study_val, String.format(Locale.US, \"%.1fh\", study));\n            rv.setTextViewText(R.id.w_ql_ex_btn, exDone ? \"Gym \\u2713\" : \"Gym \\u25CB\");\n            rv.setTextColor(R.id.w_ql_ex_btn, Color.parseColor(exDone ? \"#34D399\" : \"#D4D4D8\"));\n\n            rv.setOnClickPendingIntent(R.id.w_ql_streak_box, Widget21Helper.openAppTabIntent(ctx, \"stats\", 200));\n            rv.setOnClickPendingIntent(R.id.w_ql_study_btn, Widget21Helper.broadcastIntent(ctx, QuickLogWidgetProvider.class, Widget21Helper.ACTION_ADD_STUDY, null, null, 201));\n            rv.setOnClickPendingIntent(R.id.w_ql_ex_btn, Widget21Helper.broadcastIntent(ctx, QuickLogWidgetProvider.class, Widget21Helper.ACTION_TOGGLE_EXERCISE, null, null, 202));\n            rv.setOnClickPendingIntent(R.id.w_ql_open_btn, Widget21Helper.openAppTabIntent(ctx, \"log\", 203));\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n}\n",
  "FocusShieldWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONObject;\n\npublic class FocusShieldWidgetProvider extends AppWidgetProvider {\n\n    @Override\n    public void onReceive(Context context, Intent intent) {\n        String a = intent != null ? intent.getAction() : \"\";\n        if (Widget21Helper.ACTION_TOGGLE_SHIELD.equals(a) || Widget21Helper.ACTION_TOGGLE_SHORTS.equals(a)) {\n            Widget21Helper.handleQuickBroadcast(context, intent);\n            return;\n        }\n        super.onReceive(context, intent);\n    }\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n        boolean shieldOn = snap.optBoolean(\"shieldOn\", false);\n        boolean shortsOn = snap.optBoolean(\"shortsOn\", true);\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_focus_shield);\n            rv.setTextViewText(R.id.w_fs_shield_btn, shieldOn ? \"Shield ON\" : \"Shield OFF\");\n            rv.setTextColor(R.id.w_fs_shield_btn, Color.parseColor(shieldOn ? \"#34D399\" : \"#A1A1AA\"));\n\n            rv.setTextViewText(R.id.w_fs_shorts_btn, shortsOn ? \"Shorts \\u2715\" : \"Shorts \\u25CB\");\n            rv.setTextColor(R.id.w_fs_shorts_btn, Color.parseColor(shortsOn ? \"#FDA4AF\" : \"#A1A1AA\"));\n\n            rv.setOnClickPendingIntent(R.id.w_fs_focus_btn, Widget21Helper.openAppTabIntent(ctx, \"focus\", 300));\n            rv.setOnClickPendingIntent(R.id.w_fs_shield_btn, Widget21Helper.broadcastIntent(ctx, FocusShieldWidgetProvider.class, Widget21Helper.ACTION_TOGGLE_SHIELD, null, null, 301));\n            rv.setOnClickPendingIntent(R.id.w_fs_shorts_btn, Widget21Helper.broadcastIntent(ctx, FocusShieldWidgetProvider.class, Widget21Helper.ACTION_TOGGLE_SHORTS, null, null, 302));\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n}\n"
};

const WIDGET_XML_RESOURCES = {
  "drawable/widget_bg_dark.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">\n    <solid android:color=\"#F00B0A12\" />\n    <stroke android:width=\"1dp\" android:color=\"#38A78BFA\" />\n    <corners android:radius=\"22dp\" />\n</shape>\n",
  "drawable-v31/widget_bg_dark.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">\n    <solid android:color=\"#F00B0A12\" />\n    <stroke android:width=\"1dp\" android:color=\"#38A78BFA\" />\n    <corners android:radius=\"@android:dimen/system_app_widget_background_radius\" />\n</shape>\n",
  "drawable/widget_pill_btn.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">\n    <solid android:color=\"#1AFFFFFF\" />\n    <stroke android:width=\"1dp\" android:color=\"#24FFFFFF\" />\n    <corners android:radius=\"14dp\" />\n</shape>\n",
  "drawable/widget_pill_purple.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">\n    <gradient android:startColor=\"#8B5CF6\" android:endColor=\"#6D28D9\" android:angle=\"135\" />\n    <corners android:radius=\"14dp\" />\n</shape>\n",
  "layout/widget_plan.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\"\n    android:layout_height=\"match_parent\"\n    android:orientation=\"vertical\"\n    android:background=\"@drawable/widget_bg_dark\"\n    android:padding=\"14dp\">\n\n    <LinearLayout\n        android:id=\"@+id/w_plan_header\"\n        android:layout_width=\"match_parent\"\n        android:layout_height=\"wrap_content\"\n        android:gravity=\"center_vertical\"\n        android:orientation=\"horizontal\"\n        android:paddingBottom=\"8dp\">\n        <TextView\n            android:layout_width=\"wrap_content\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"21\"\n            android:textColor=\"#34D399\"\n            android:textSize=\"13sp\"\n            android:textStyle=\"bold\"\n            android:fontFamily=\"monospace\" />\n        <TextView\n            android:layout_width=\"0dp\"\n            android:layout_height=\"wrap_content\"\n            android:layout_weight=\"1\"\n            android:layout_marginStart=\"8dp\"\n            android:text=\"TODAY'S PLAN\"\n            android:textColor=\"#A78BFA\"\n            android:textSize=\"10sp\"\n            android:textStyle=\"bold\"\n            android:letterSpacing=\"0.12\"\n            android:fontFamily=\"monospace\" />\n        <TextView\n            android:id=\"@+id/w_plan_count\"\n            android:layout_width=\"wrap_content\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"0 / 0\"\n            android:textColor=\"#94A3B8\"\n            android:textSize=\"10sp\"\n            android:fontFamily=\"monospace\"\n            android:paddingEnd=\"8dp\" />\n        <TextView\n            android:id=\"@+id/w_plan_add\"\n            android:layout_width=\"28dp\"\n            android:layout_height=\"28dp\"\n            android:gravity=\"center\"\n            android:text=\"+\"\n            android:textColor=\"#FFFFFF\"\n            android:textSize=\"15sp\"\n            android:textStyle=\"bold\"\n            android:background=\"@drawable/widget_pill_purple\" />\n    </LinearLayout>\n\n    <LinearLayout\n        android:id=\"@+id/w_p1_row\"\n        android:layout_width=\"match_parent\"\n        android:layout_height=\"wrap_content\"\n        android:minHeight=\"30dp\"\n        android:gravity=\"center_vertical\"\n        android:orientation=\"horizontal\">\n        <TextView\n            android:id=\"@+id/w_p1_check\"\n            android:layout_width=\"22dp\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"&#x25CB;\"\n            android:textSize=\"14sp\"\n            android:textColor=\"#A78BFA\" />\n        <TextView\n            android:id=\"@+id/w_p1_txt\"\n            android:layout_width=\"0dp\"\n            android:layout_height=\"wrap_content\"\n            android:layout_weight=\"1\"\n            android:maxLines=\"1\"\n            android:ellipsize=\"end\"\n            android:textSize=\"13sp\"\n            android:textStyle=\"bold\"\n            android:textColor=\"#F4F4F5\" />\n    </LinearLayout>\n\n    <LinearLayout\n        android:id=\"@+id/w_p2_row\"\n        android:layout_width=\"match_parent\"\n        android:layout_height=\"wrap_content\"\n        android:minHeight=\"30dp\"\n        android:gravity=\"center_vertical\"\n        android:orientation=\"horizontal\">\n        <TextView\n            android:id=\"@+id/w_p2_check\"\n            android:layout_width=\"22dp\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"&#x25CB;\"\n            android:textSize=\"14sp\"\n            android:textColor=\"#A78BFA\" />\n        <TextView\n            android:id=\"@+id/w_p2_txt\"\n            android:layout_width=\"0dp\"\n            android:layout_height=\"wrap_content\"\n            android:layout_weight=\"1\"\n            android:maxLines=\"1\"\n            android:ellipsize=\"end\"\n            android:textSize=\"13sp\"\n            android:textStyle=\"bold\"\n            android:textColor=\"#F4F4F5\" />\n    </LinearLayout>\n\n    <LinearLayout\n        android:id=\"@+id/w_t1_row\"\n        android:layout_width=\"match_parent\"\n        android:layout_height=\"wrap_content\"\n        android:minHeight=\"28dp\"\n        android:gravity=\"center_vertical\"\n        android:orientation=\"horizontal\">\n        <TextView\n            android:id=\"@+id/w_t1_check\"\n            android:layout_width=\"22dp\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"&#x25CB;\"\n            android:textSize=\"13sp\"\n            android:textColor=\"#64748B\" />\n        <TextView\n            android:id=\"@+id/w_t1_txt\"\n            android:layout_width=\"0dp\"\n            android:layout_height=\"wrap_content\"\n            android:layout_weight=\"1\"\n            android:maxLines=\"1\"\n            android:ellipsize=\"end\"\n            android:textSize=\"12sp\"\n            android:textColor=\"#E4E4E7\" />\n    </LinearLayout>\n\n    <LinearLayout\n        android:id=\"@+id/w_t2_row\"\n        android:layout_width=\"match_parent\"\n        android:layout_height=\"wrap_content\"\n        android:minHeight=\"28dp\"\n        android:gravity=\"center_vertical\"\n        android:orientation=\"horizontal\">\n        <TextView\n            android:id=\"@+id/w_t2_check\"\n            android:layout_width=\"22dp\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"&#x25CB;\"\n            android:textSize=\"13sp\"\n            android:textColor=\"#64748B\" />\n        <TextView\n            android:id=\"@+id/w_t2_txt\"\n            android:layout_width=\"0dp\"\n            android:layout_height=\"wrap_content\"\n            android:layout_weight=\"1\"\n            android:maxLines=\"1\"\n            android:ellipsize=\"end\"\n            android:textSize=\"12sp\"\n            android:textColor=\"#E4E4E7\" />\n    </LinearLayout>\n\n    <TextView\n        android:id=\"@+id/w_plan_empty\"\n        android:layout_width=\"match_parent\"\n        android:layout_height=\"0dp\"\n        android:layout_weight=\"1\"\n        android:gravity=\"center\"\n        android:text=\"Tap to plan your top 2 priorities\"\n        android:textColor=\"#71717A\"\n        android:textSize=\"12sp\"\n        android:visibility=\"gone\" />\n</LinearLayout>\n",
  "layout/widget_quick_log.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\"\n    android:layout_height=\"match_parent\"\n    android:orientation=\"horizontal\"\n    android:gravity=\"center_vertical\"\n    android:background=\"@drawable/widget_bg_dark\"\n    android:padding=\"10dp\">\n\n    <LinearLayout\n        android:id=\"@+id/w_ql_streak_box\"\n        android:layout_width=\"56dp\"\n        android:layout_height=\"match_parent\"\n        android:gravity=\"center\"\n        android:orientation=\"vertical\"\n        android:background=\"@drawable/widget_pill_btn\">\n        <TextView\n            android:id=\"@+id/w_ql_streak\"\n            android:layout_width=\"wrap_content\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"0\"\n            android:textColor=\"#FBBF24\"\n            android:textSize=\"18sp\"\n            android:textStyle=\"bold\"\n            android:fontFamily=\"monospace\" />\n        <TextView\n            android:layout_width=\"wrap_content\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"STREAK\"\n            android:textColor=\"#71717A\"\n            android:textSize=\"8sp\"\n            android:fontFamily=\"monospace\" />\n    </LinearLayout>\n\n    <LinearLayout\n        android:id=\"@+id/w_ql_study_btn\"\n        android:layout_width=\"0dp\"\n        android:layout_height=\"match_parent\"\n        android:layout_weight=\"1\"\n        android:layout_marginStart=\"6dp\"\n        android:gravity=\"center\"\n        android:orientation=\"vertical\"\n        android:background=\"@drawable/widget_pill_purple\">\n        <TextView\n            android:id=\"@+id/w_ql_study_val\"\n            android:layout_width=\"wrap_content\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"0.0h\"\n            android:textColor=\"#FFFFFF\"\n            android:textSize=\"14sp\"\n            android:textStyle=\"bold\"\n            android:fontFamily=\"monospace\" />\n        <TextView\n            android:layout_width=\"wrap_content\"\n            android:layout_height=\"wrap_content\"\n            android:text=\"+0.5h Study\"\n            android:textColor=\"#E9D5FF\"\n            android:textSize=\"9sp\"\n            android:textStyle=\"bold\" />\n    </LinearLayout>\n\n    <TextView\n        android:id=\"@+id/w_ql_ex_btn\"\n        android:layout_width=\"0dp\"\n        android:layout_height=\"match_parent\"\n        android:layout_weight=\"0.85\"\n        android:layout_marginStart=\"6dp\"\n        android:gravity=\"center\"\n        android:maxLines=\"1\"\n        android:ellipsize=\"end\"\n        android:text=\"Gym &#x25CB;\"\n        android:textColor=\"#D4D4D8\"\n        android:textSize=\"11.5sp\"\n        android:textStyle=\"bold\"\n        android:background=\"@drawable/widget_pill_btn\" />\n\n    <TextView\n        android:id=\"@+id/w_ql_open_btn\"\n        android:layout_width=\"48dp\"\n        android:layout_height=\"match_parent\"\n        android:layout_marginStart=\"6dp\"\n        android:gravity=\"center\"\n        android:text=\"Log\"\n        android:textColor=\"#A78BFA\"\n        android:textSize=\"11sp\"\n        android:textStyle=\"bold\"\n        android:background=\"@drawable/widget_pill_btn\" />\n</LinearLayout>\n",
  "layout/widget_focus_shield.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\"\n    android:layout_height=\"match_parent\"\n    android:orientation=\"horizontal\"\n    android:gravity=\"center_vertical\"\n    android:background=\"@drawable/widget_bg_dark\"\n    android:padding=\"10dp\">\n\n    <TextView\n        android:id=\"@+id/w_fs_focus_btn\"\n        android:layout_width=\"0dp\"\n        android:layout_height=\"match_parent\"\n        android:layout_weight=\"1.15\"\n        android:gravity=\"center\"\n        android:maxLines=\"1\"\n        android:ellipsize=\"end\"\n        android:text=\"&#x25B6; Focus Now\"\n        android:textColor=\"#FFFFFF\"\n        android:textSize=\"12sp\"\n        android:textStyle=\"bold\"\n        android:background=\"@drawable/widget_pill_purple\" />\n\n    <TextView\n        android:id=\"@+id/w_fs_shield_btn\"\n        android:layout_width=\"0dp\"\n        android:layout_height=\"match_parent\"\n        android:layout_weight=\"1\"\n        android:layout_marginStart=\"6dp\"\n        android:gravity=\"center\"\n        android:maxLines=\"1\"\n        android:ellipsize=\"end\"\n        android:text=\"Shield OFF\"\n        android:textColor=\"#A1A1AA\"\n        android:textSize=\"11sp\"\n        android:textStyle=\"bold\"\n        android:background=\"@drawable/widget_pill_btn\" />\n\n    <TextView\n        android:id=\"@+id/w_fs_shorts_btn\"\n        android:layout_width=\"0dp\"\n        android:layout_height=\"match_parent\"\n        android:layout_weight=\"0.95\"\n        android:layout_marginStart=\"6dp\"\n        android:gravity=\"center\"\n        android:maxLines=\"1\"\n        android:ellipsize=\"end\"\n        android:text=\"Shorts &#x2715;\"\n        android:textColor=\"#FDA4AF\"\n        android:textSize=\"11sp\"\n        android:textStyle=\"bold\"\n        android:background=\"@drawable/widget_pill_btn\" />\n</LinearLayout>\n",
  "xml/widget_plan_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:minWidth=\"260dp\"\n    android:minHeight=\"146dp\"\n    android:targetCellWidth=\"4\"\n    android:targetCellHeight=\"2\"\n    android:minResizeWidth=\"190dp\"\n    android:minResizeHeight=\"120dp\"\n    android:resizeMode=\"horizontal|vertical\"\n    android:updatePeriodMillis=\"1800000\"\n    android:initialLayout=\"@layout/widget_plan\"\n    android:widgetCategory=\"home_screen\" />\n",
  "xml/widget_quick_log_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:minWidth=\"260dp\"\n    android:minHeight=\"62dp\"\n    android:targetCellWidth=\"4\"\n    android:targetCellHeight=\"1\"\n    android:minResizeWidth=\"220dp\"\n    android:minResizeHeight=\"56dp\"\n    android:resizeMode=\"horizontal\"\n    android:updatePeriodMillis=\"1800000\"\n    android:initialLayout=\"@layout/widget_quick_log\"\n    android:widgetCategory=\"home_screen\" />\n",
  "xml/widget_focus_shield_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:minWidth=\"260dp\"\n    android:minHeight=\"62dp\"\n    android:targetCellWidth=\"4\"\n    android:targetCellHeight=\"1\"\n    android:minResizeWidth=\"220dp\"\n    android:minResizeHeight=\"56dp\"\n    android:resizeMode=\"horizontal\"\n    android:updatePeriodMillis=\"1800000\"\n    android:initialLayout=\"@layout/widget_focus_shield\"\n    android:widgetCategory=\"home_screen\" />\n"
};

if (!fs.existsSync(ANDROID_MAIN)) {
  console.error('[AppBlocker] ERROR: android/app/src/main not found. Run npx cap add android and npx cap sync android first.');
  process.exit(1);
}

function findFile(dir, targetName) {
  if (!fs.existsSync(dir)) return null;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      const hit = findFile(full, targetName);
      if (hit) return hit;
    } else if (entry.name === targetName) {
      return full;
    }
  }
  return null;
}

// 1. Locate MainActivity.java and detect exact package name
const javaRoot = path.join(ANDROID_MAIN, 'java');
const mainActivityPath = findFile(javaRoot, 'MainActivity.java');
if (!mainActivityPath) {
  console.error('[AppBlocker] ERROR: MainActivity.java not found under', javaRoot);
  process.exit(1);
}

let mainActivity = fs.readFileSync(mainActivityPath, 'utf8');
const pkgMatch = mainActivity.match(/^\s*package\s+([a-zA-Z0-9_.]+)\s*;/m);
if (!pkgMatch) {
  console.error('[AppBlocker] ERROR: Could not read package name from', mainActivityPath);
  process.exit(1);
}
const pkgName = pkgMatch[1];
const targetJavaDir = path.dirname(mainActivityPath);
console.log('[AppBlocker] Detected package:', pkgName);

// 2. Copy Blocker Java files and match line 1 package name automatically
for (const fileName of ['AppBlockerPlugin.java', 'AppBlockerService.java']) {
  const srcPath = path.join(SRC_DIR, fileName);
  if (!fs.existsSync(srcPath)) {
    console.error('[AppBlocker] ERROR: Missing file:', srcPath);
    process.exit(1);
  }
  let code = fs.readFileSync(srcPath, 'utf8');
  code = code.replace(/^\s*package\s+[a-zA-Z0-9_.]+\s*;.*$/m, 'package ' + pkgName + ';');
  fs.writeFileSync(path.join(targetJavaDir, fileName), code, 'utf8');
  console.log('[AppBlocker] Copied:', fileName);
}

// 2b. Generate 3 Minimalist Home Screen Widget Java providers + Helper (package-matched)
for (const [fileName, tmpl] of Object.entries(WIDGET_JAVA_TEMPLATES)) {
  const code = tmpl.split('__PKG__').join(pkgName);
  fs.writeFileSync(path.join(targetJavaDir, fileName), code, 'utf8');
  console.log('[AppBlocker] Generated widget:', fileName);
}

// 3. Copy Accessibility XML config + Generate all Widget XML drawables, layouts & metadata
const resDir = path.join(ANDROID_MAIN, 'res');
const xmlDir = path.join(resDir, 'xml');
fs.mkdirSync(xmlDir, { recursive: true });
fs.copyFileSync(
  path.join(SRC_DIR, 'app_blocker_service_config.xml'),
  path.join(xmlDir, 'app_blocker_service_config.xml')
);
console.log('[AppBlocker] Copied: res/xml/app_blocker_service_config.xml');

for (const [relPath, xmlContent] of Object.entries(WIDGET_XML_RESOURCES)) {
  const destPath = path.join(resDir, relPath);
  fs.mkdirSync(path.dirname(destPath), { recursive: true });
  fs.writeFileSync(destPath, xmlContent, 'utf8');
}
console.log('[AppBlocker] Generated', Object.keys(WIDGET_XML_RESOURCES).length, 'widget XML resources');

// 4. Patch res/values/strings.xml
const stringsPath = path.join(resDir, 'values', 'strings.xml');
if (fs.existsSync(stringsPath)) {
  let stringsXml = fs.readFileSync(stringsPath, 'utf8');
  if (!stringsXml.includes('name="app_blocker_service_desc"')) {
    const descLine = '    <string name="app_blocker_service_desc">Detects user-selected distracting apps and the full-screen YouTube Shorts player to keep you focused. Data stays on your device.</string>\n';
    stringsXml = stringsXml.replace('</resources>', descLine + '</resources>');
    fs.writeFileSync(stringsPath, stringsXml, 'utf8');
    console.log('[AppBlocker] Patched: res/values/strings.xml');
  }
}

// 5. Patch AndroidManifest.xml (Permissions, Queries, AccessibilityService & 3 Widget Receivers)
const manifestPath = path.join(ANDROID_MAIN, 'AndroidManifest.xml');
let manifest = fs.readFileSync(manifestPath, 'utf8');

if (!manifest.includes('xmlns:tools=')) {
  manifest = manifest.replace(
    /<manifest\b/,
    '<manifest xmlns:tools="http://schemas.android.com/tools"'
  );
}

const permsToAdd = [
  '    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />',
  '    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />',
  '    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" tools:ignore="ProtectedPermissions" />',
  '    <uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />'
];
let permBlock = '';
for (const p of permsToAdd) {
  const permName = p.match(/android:name="([^"]+)"/)[1];
  if (!manifest.includes(permName)) permBlock += p + '\n';
}
if (permBlock) {
  manifest = manifest.replace('<application', permBlock + '\n    <application');
}

const launcherQueryIntent = [
  '        <intent>',
  '            <action android:name="android.intent.action.MAIN" />',
  '            <category android:name="android.intent.category.LAUNCHER" />',
  '        </intent>'
].join('\n');

if (!manifest.includes('<queries>')) {
  manifest = manifest.replace(
    '<application',
    '    <queries>\n' + launcherQueryIntent + '\n    </queries>\n\n    <application'
  );
} else if (!manifest.includes('android.intent.category.LAUNCHER')) {
  manifest = manifest.replace('</queries>', launcherQueryIntent + '\n    </queries>');
}

if (!manifest.includes('android:name=".AppBlockerService"')) {
  const serviceBlock = [
    '',
    '        <service',
    '            android:name=".AppBlockerService"',
    '            android:label="21 App &amp; Shorts Shield"',
    '            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"',
    '            android:stopWithTask="false"',
            '            android:exported="true">',
    '            <intent-filter>',
    '                <action android:name="android.accessibilityservice.AccessibilityService" />',
    '            </intent-filter>',
    '            <meta-data',
    '                android:name="android.accessibilityservice"',
    '                android:resource="@xml/app_blocker_service_config" />',
    '        </service>',
    '    </application>'
  ].join('\n');
  manifest = manifest.replace('</application>', serviceBlock);
}

if (!manifest.includes('android:name=".PlanWidgetProvider"')) {
  const widgetReceivers = [
    '',
    '        <receiver',
    '            android:name=".PlanWidgetProvider"',
    '            android:label="21 · Today&#39;s Plan"',
    '            android:exported="true">',
    '            <intent-filter>',
    '                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />',
    '                <action android:name="' + pkgName + '.WIDGET_TOGGLE_PRIO" />',
    '                <action android:name="' + pkgName + '.WIDGET_TOGGLE_TASK" />',
    '            </intent-filter>',
    '            <meta-data',
    '                android:name="android.appwidget.provider"',
    '                android:resource="@xml/widget_plan_info" />',
    '        </receiver>',
    '',
    '        <receiver',
    '            android:name=".QuickLogWidgetProvider"',
    '            android:label="21 · Quick Log"',
    '            android:exported="true">',
    '            <intent-filter>',
    '                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />',
    '                <action android:name="' + pkgName + '.WIDGET_ADD_STUDY" />',
    '                <action android:name="' + pkgName + '.WIDGET_TOGGLE_EXERCISE" />',
    '            </intent-filter>',
    '            <meta-data',
    '                android:name="android.appwidget.provider"',
    '                android:resource="@xml/widget_quick_log_info" />',
    '        </receiver>',
    '',
    '        <receiver',
    '            android:name=".FocusShieldWidgetProvider"',
    '            android:label="21 · Focus &amp; Shield"',
    '            android:exported="true">',
    '            <intent-filter>',
    '                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />',
    '                <action android:name="' + pkgName + '.WIDGET_TOGGLE_SHIELD" />',
    '                <action android:name="' + pkgName + '.WIDGET_TOGGLE_SHORTS" />',
    '            </intent-filter>',
    '            <meta-data',
    '                android:name="android.appwidget.provider"',
    '                android:resource="@xml/widget_focus_shield_info" />',
    '        </receiver>',
    '    </application>'
  ].join('\n');
  manifest = manifest.replace('</application>', widgetReceivers);
}
fs.writeFileSync(manifestPath, manifest, 'utf8');
console.log('[AppBlocker] Patched: AndroidManifest.xml');

// 6. Patch MainActivity.java to register AppBlockerPlugin BEFORE super.onCreate
if (!mainActivity.includes('registerPlugin(AppBlockerPlugin.class)')) {
  if (!mainActivity.includes('import android.os.Bundle;')) {
    mainActivity = mainActivity.replace(
      /(\bimport\s+com\.getcapacitor\.BridgeActivity\s*;)/,
      'import android.os.Bundle;\n$1'
    );
  }
  if (/super\.onCreate\s*\(\s*savedInstanceState\s*\)\s*;/.test(mainActivity)) {
    mainActivity = mainActivity.replace(
      /(\s*)(super\.onCreate\s*\(\s*savedInstanceState\s*\)\s*;)/,
      '$1registerPlugin(AppBlockerPlugin.class);$1$2'
    );
  } else {
    mainActivity = mainActivity.replace(
      /(public\s+class\s+MainActivity\s+extends\s+BridgeActivity\s*\{)[\s\S]*(\})/,
      '$1\n    @Override\n    public void onCreate(Bundle savedInstanceState) {\n        registerPlugin(AppBlockerPlugin.class);\n        super.onCreate(savedInstanceState);\n    }\n$2'
    );
  }
  fs.writeFileSync(mainActivityPath, mainActivity, 'utf8');
  console.log('[AppBlocker] Patched: MainActivity.java');
}

// 7. Add Google's official Maven Central mirror ahead of mavenCentral() to prevent HTTP 429 on GitHub Actions
const GOOGLE_MIRROR = 'https://maven-central.storage-download.googleapis.com/maven2/';
function patchGradleFileForMirror(filePath) {
  if (!fs.existsSync(filePath)) return false;
  let txt = fs.readFileSync(filePath, 'utf8');
  if (txt.includes('maven-central.storage-download.googleapis.com')) return false;
  if (!/\bmavenCentral\s*\(\s*\)/.test(txt)) return false;
  const isKts = filePath.endsWith('.kts');
  const replacement = isKts
    ? `maven { url = uri("${GOOGLE_MIRROR}") }\n        mavenCentral()`
    : `maven { url "${GOOGLE_MIRROR}" }\n        mavenCentral()`;
  const next = txt.replace(/\bmavenCentral\s*\(\s*\)/g, replacement);
  if (next !== txt) {
    fs.writeFileSync(filePath, next, 'utf8');
    return true;
  }
  return false;
}

const gradleTargets = [
  path.join(ANDROID_DIR, 'build.gradle'),
  path.join(ANDROID_DIR, 'settings.gradle'),
  path.join(ANDROID_DIR, 'app', 'build.gradle'),
  path.join(ANDROID_DIR, 'capacitor-cordova-android-plugins', 'build.gradle')
];

for (const scope of ['@capacitor', '@capawesome']) {
  const scopeDir = path.join(ROOT, 'node_modules', scope);
  if (fs.existsSync(scopeDir)) {
    for (const pkg of fs.readdirSync(scopeDir)) {
      gradleTargets.push(path.join(scopeDir, pkg, 'android', 'build.gradle'));
    }
  }
}

let patchedGradleCount = 0;
for (const gf of gradleTargets) {
  if (patchGradleFileForMirror(gf)) patchedGradleCount++;
}
if (patchedGradleCount > 0) {
  console.log('[AppBlocker] Added Google Maven Central mirror to', patchedGradleCount, 'Gradle file(s)');
}

console.log('[AppBlocker] Done — Zero-Lockout App Shield, Shorts Blocker & 3 Minimalist Widgets v1.3.20 injected!');

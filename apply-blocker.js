/**
 * 21 — Automatic Native App Blocker, Shorts Shield & 6-Widget Life-OS Suite Injector (v1.3.23)
 * Runs right AFTER `npx cap sync android` and BEFORE `./gradlew assembleDebug`
 * in GitHub Actions (or locally). Zero external dependencies.
 */
const fs = require('fs');
const path = require('path');

const ROOT = process.cwd();
const SRC_DIR = __dirname;
const ANDROID_DIR = path.join(ROOT, 'android');
const ANDROID_MAIN = path.join(ANDROID_DIR, 'app', 'src', 'main');

const WIDGET_JAVA_TEMPLATES = {
  "Widget21Helper.java": "package __PKG__;\n\nimport android.app.PendingIntent;\nimport android.appwidget.AppWidgetManager;\nimport android.content.ComponentName;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.content.SharedPreferences;\n\nimport org.json.JSONArray;\nimport org.json.JSONObject;\n\nimport java.text.SimpleDateFormat;\nimport java.util.Date;\nimport java.util.Locale;\n\n/**\n * Shared snapshot store, instant refresher, and offline action queue\n * for 21's 6-Widget Life-OS Home Screen Suite (v1.3.23).\n */\npublic final class Widget21Helper {\n    public static final String PREFS = AppBlockerService.PREFS_NAME;\n    public static final String KEY_WIDGET_SNAPSHOT = \"widget_snapshot_json\";\n    public static final String KEY_WIDGET_ACTIONS = \"widget_actions_json\";\n    public static final String EXTRA_OPEN_TAB = \"strict21_open_tab\";\n    public static final String EXTRA_OPEN_ACTION = \"strict21_open_action\";\n\n    public static final String ACTION_TOGGLE_PRIO = \"__PKG__.WIDGET_TOGGLE_PRIO\";\n    public static final String ACTION_TOGGLE_TASK = \"__PKG__.WIDGET_TOGGLE_TASK\";\n    public static final String ACTION_ADD_STUDY = \"__PKG__.WIDGET_ADD_STUDY\";\n    public static final String ACTION_ADD_PRACTICE = \"__PKG__.WIDGET_ADD_PRACTICE\";\n    public static final String ACTION_ADD_REVISION = \"__PKG__.WIDGET_ADD_REVISION\";\n    public static final String ACTION_TOGGLE_EXERCISE = \"__PKG__.WIDGET_TOGGLE_EXERCISE\";\n    public static final String ACTION_LOG_WAKE = \"__PKG__.WIDGET_LOG_WAKE\";\n    public static final String ACTION_TOGGLE_HABIT = \"__PKG__.WIDGET_TOGGLE_HABIT\";\n    public static final String ACTION_TOGGLE_SHIELD = \"__PKG__.WIDGET_TOGGLE_SHIELD\";\n    public static final String ACTION_TOGGLE_SHORTS = \"__PKG__.WIDGET_TOGGLE_SHORTS\";\n    public static final String ACTION_NEXT_OATH = \"__PKG__.WIDGET_NEXT_OATH\";\n\n    private Widget21Helper() {}\n\n    public static SharedPreferences sp(Context ctx) {\n        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);\n    }\n\n    public static String todayIso() {\n        return new SimpleDateFormat(\"yyyy-MM-dd\", Locale.US).format(new Date());\n    }\n\n    public static String nowHHmm() {\n        return new SimpleDateFormat(\"HH:mm\", Locale.US).format(new Date());\n    }\n\n    public static int getSavesToday(Context ctx) {\n        try {\n            SharedPreferences prefs = sp(ctx);\n            if (!todayIso().equals(prefs.getString(AppBlockerService.KEY_STATS_DATE, \"\"))) return 0;\n            return prefs.getInt(AppBlockerService.KEY_BLOCKED_TODAY, 0)\n                    + prefs.getInt(AppBlockerService.KEY_SHORTS_TODAY, 0);\n        } catch (Throwable ignored) {\n            return 0;\n        }\n    }\n\n    public static JSONObject readSnapshot(Context ctx) {\n        JSONObject snap;\n        try {\n            String raw = sp(ctx).getString(KEY_WIDGET_SNAPSHOT, \"{}\");\n            snap = new JSONObject(raw == null || raw.isEmpty() ? \"{}\" : raw);\n        } catch (Throwable ignored) {\n            snap = new JSONObject();\n        }\n        String today = todayIso();\n        String savedDate = snap.optString(\"date\", \"\");\n        if (!savedDate.isEmpty() && !today.equals(savedDate)) {\n            try {\n                snap.put(\"date\", today);\n                snap.put(\"studyHrs\", 0.0);\n                snap.put(\"practiceHrs\", 0.0);\n                snap.put(\"revisionHrs\", 0.0);\n                snap.put(\"exerciseDone\", false);\n                snap.put(\"wakeTime\", \"\");\n                snap.put(\"doneToday\", 0);\n                snap.put(\"totalToday\", 0);\n                snap.put(\"alignment\", 0);\n                snap.put(\"hasPlan\", false);\n                snap.put(\"focusMins\", 0);\n                snap.put(\"focusCount\", 0);\n                snap.put(\"priorities\", new JSONArray());\n                snap.put(\"tasks\", new JSONArray());\n                snap.put(\"blocks\", new JSONArray());\n            } catch (Throwable ignored) {}\n        }\n        return snap;\n    }\n\n    public static void writeSnapshot(Context ctx, JSONObject obj) {\n        if (obj == null) return;\n        sp(ctx).edit().putString(KEY_WIDGET_SNAPSHOT, obj.toString()).apply();\n        refreshAllWidgets(ctx);\n    }\n\n    public static void enqueueAction(Context ctx, JSONObject action) {\n        try {\n            SharedPreferences prefs = sp(ctx);\n            JSONArray q;\n            try { q = new JSONArray(prefs.getString(KEY_WIDGET_ACTIONS, \"[]\")); }\n            catch (Throwable t) { q = new JSONArray(); }\n            action.put(\"ts\", System.currentTimeMillis());\n            action.put(\"date\", todayIso());\n            q.put(action);\n            while (q.length() > 120) q.remove(0);\n            prefs.edit().putString(KEY_WIDGET_ACTIONS, q.toString()).apply();\n        } catch (Throwable ignored) {}\n    }\n\n    public static PendingIntent openAppIntent(Context ctx, String tab, String action, int reqCode) {\n        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());\n        if (launch == null) launch = new Intent(ctx, MainActivity.class);\n        if (tab != null && !tab.isEmpty()) launch.putExtra(EXTRA_OPEN_TAB, tab);\n        if (action != null && !action.isEmpty()) launch.putExtra(EXTRA_OPEN_ACTION, action);\n        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);\n        return PendingIntent.getActivity(\n                ctx, reqCode, launch,\n                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE\n        );\n    }\n\n    public static PendingIntent openAppTabIntent(Context ctx, String tab, int reqCode) {\n        return openAppIntent(ctx, tab, \"\", reqCode);\n    }\n\n    public static PendingIntent broadcastIntent(Context ctx, Class<?> receiver, String action, String extraKey, String extraVal, int reqCode) {\n        Intent i = new Intent(ctx, receiver);\n        i.setAction(action);\n        if (extraKey != null && extraVal != null) i.putExtra(extraKey, extraVal);\n        return PendingIntent.getBroadcast(\n                ctx, reqCode, i,\n                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE\n        );\n    }\n\n    public static void refreshAllWidgets(Context ctx) {\n        try {\n            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);\n            int[] nsIds = mgr.getAppWidgetIds(new ComponentName(ctx, NorthStarWidgetProvider.class));\n            if (nsIds != null && nsIds.length > 0) NorthStarWidgetProvider.updateAll(ctx, mgr, nsIds);\n\n            int[] planIds = mgr.getAppWidgetIds(new ComponentName(ctx, PlanWidgetProvider.class));\n            if (planIds != null && planIds.length > 0) PlanWidgetProvider.updateAll(ctx, mgr, planIds);\n\n            int[] hrIds = mgr.getAppWidgetIds(new ComponentName(ctx, HabitRadarWidgetProvider.class));\n            if (hrIds != null && hrIds.length > 0) HabitRadarWidgetProvider.updateAll(ctx, mgr, hrIds);\n\n            int[] fsIds = mgr.getAppWidgetIds(new ComponentName(ctx, FocusShieldWidgetProvider.class));\n            if (fsIds != null && fsIds.length > 0) FocusShieldWidgetProvider.updateAll(ctx, mgr, fsIds);\n\n            int[] qlIds = mgr.getAppWidgetIds(new ComponentName(ctx, QuickLogWidgetProvider.class));\n            if (qlIds != null && qlIds.length > 0) QuickLogWidgetProvider.updateAll(ctx, mgr, qlIds);\n\n            int[] voIds = mgr.getAppWidgetIds(new ComponentName(ctx, VaultOathWidgetProvider.class));\n            if (voIds != null && voIds.length > 0) VaultOathWidgetProvider.updateAll(ctx, mgr, voIds);\n        } catch (Throwable ignored) {}\n    }\n\n    public static void handleQuickBroadcast(Context ctx, Intent intent) {\n        if (intent == null || intent.getAction() == null) return;\n        String act = intent.getAction();\n        JSONObject snap = readSnapshot(ctx);\n        try {\n            if (ACTION_TOGGLE_PRIO.equals(act)) {\n                String idxRaw = intent.getStringExtra(\"idx\");\n                if (idxRaw == null) return;\n                int idx = Integer.parseInt(idxRaw);\n                JSONArray prios = snap.optJSONArray(\"priorities\");\n                if (prios != null && idx >= 0 && idx < prios.length()) {\n                    JSONObject p = prios.getJSONObject(idx);\n                    boolean next = !p.optBoolean(\"done\", false);\n                    p.put(\"done\", next);\n                    writeSnapshot(ctx, snap);\n                    int origIdx = p.optInt(\"origIdx\", idx);\n                    enqueueAction(ctx, new JSONObject().put(\"type\", \"toggle_prio\").put(\"idx\", origIdx).put(\"done\", next));\n                }\n            } else if (ACTION_TOGGLE_TASK.equals(act)) {\n                String taskId = intent.getStringExtra(\"id\");\n                JSONArray tasks = snap.optJSONArray(\"tasks\");\n                if (tasks != null && taskId != null) {\n                    for (int i = 0; i < tasks.length(); i++) {\n                        JSONObject t = tasks.getJSONObject(i);\n                        if (taskId.equals(t.optString(\"id\"))) {\n                            boolean next = !t.optBoolean(\"done\", false);\n                            t.put(\"done\", next);\n                            int d = snap.optInt(\"doneToday\", 0) + (next ? 1 : -1);\n                            int tot = snap.optInt(\"totalToday\", tasks.length());\n                            snap.put(\"doneToday\", Math.max(0, Math.min(Math.max(tot, 1), d)));\n                            writeSnapshot(ctx, snap);\n                            enqueueAction(ctx, new JSONObject().put(\"type\", \"toggle_task\").put(\"id\", taskId).put(\"done\", next));\n                            break;\n                        }\n                    }\n                }\n            } else if (ACTION_ADD_STUDY.equals(act)) {\n                double next = Math.round((snap.optDouble(\"studyHrs\", 0.0) + 0.5) * 10.0) / 10.0;\n                snap.put(\"studyHrs\", next);\n                if (next > 3.0) snap.put(\"studyHit\", true);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject().put(\"type\", \"add_study\").put(\"delta\", 0.5));\n            } else if (ACTION_ADD_PRACTICE.equals(act)) {\n                double next = Math.round((snap.optDouble(\"practiceHrs\", 0.0) + 0.5) * 10.0) / 10.0;\n                snap.put(\"practiceHrs\", next);\n                if (next > 1.0) snap.put(\"practiceHit\", true);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject().put(\"type\", \"add_practice\").put(\"delta\", 0.5));\n            } else if (ACTION_ADD_REVISION.equals(act)) {\n                double next = Math.round((snap.optDouble(\"revisionHrs\", 0.0) + 0.5) * 10.0) / 10.0;\n                snap.put(\"revisionHrs\", next);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject().put(\"type\", \"add_revision\").put(\"delta\", 0.5));\n            } else if (ACTION_TOGGLE_EXERCISE.equals(act)) {\n                boolean next = !snap.optBoolean(\"exerciseDone\", false);\n                snap.put(\"exerciseDone\", next);\n                snap.put(\"exerciseHit\", next);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject().put(\"type\", \"set_exercise\").put(\"done\", next));\n            } else if (ACTION_LOG_WAKE.equals(act)) {\n                String t = nowHHmm();\n                snap.put(\"wakeTime\", t);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject().put(\"type\", \"log_wake\").put(\"time\", t));\n            } else if (ACTION_TOGGLE_HABIT.equals(act)) {\n                String hid = intent.getStringExtra(\"id\");\n                JSONArray habits = snap.optJSONArray(\"habits\");\n                if (habits != null && hid != null) {\n                    for (int i = 0; i < habits.length(); i++) {\n                        JSONObject h = habits.getJSONObject(i);\n                        if (hid.equals(h.optString(\"id\"))) {\n                            String cur = h.optString(\"todayState\", \"empty\");\n                            String nextState = \"hit\".equals(cur) ? \"fail\" : \"hit\";\n                            h.put(\"todayState\", nextState);\n                            JSONArray dots = h.optJSONArray(\"dots\");\n                            if (dots != null && dots.length() > 0) {\n                                dots.put(dots.length() - 1, nextState);\n                            }\n                            writeSnapshot(ctx, snap);\n                            enqueueAction(ctx, new JSONObject().put(\"type\", \"toggle_habit\").put(\"id\", hid).put(\"state\", nextState));\n                            break;\n                        }\n                    }\n                }\n            } else if (ACTION_NEXT_OATH.equals(act)) {\n                JSONArray rules = snap.optJSONArray(\"ironRules\");\n                if (rules != null && rules.length() > 1) {\n                    int idx = snap.optInt(\"oathIdx\", 0);\n                    snap.put(\"oathIdx\", (idx + 1) % rules.length());\n                    writeSnapshot(ctx, snap);\n                }\n            } else if (ACTION_TOGGLE_SHIELD.equals(act) || ACTION_TOGGLE_SHORTS.equals(act)) {\n                SharedPreferences prefs = sp(ctx);\n                String cfgRaw = prefs.getString(AppBlockerService.KEY_CONFIG, \"{}\");\n                JSONObject cfg = new JSONObject(cfgRaw == null || cfgRaw.isEmpty() ? \"{}\" : cfgRaw);\n                if (ACTION_TOGGLE_SHIELD.equals(act)) {\n                    boolean nextAlways = !cfg.optBoolean(\"alwaysBlock\", false);\n                    cfg.put(\"enabled\", nextAlways ? true : cfg.optBoolean(\"blockDuringFocus\", false));\n                    cfg.put(\"alwaysBlock\", nextAlways);\n                    cfg.put(\"focusSessionActive\", false);\n                    cfg.put(\"sessionActive\", nextAlways);\n                    cfg.put(\"sessionEndWallMs\", 0L);\n                    snap.put(\"shieldOn\", nextAlways);\n                } else {\n                    boolean nextShorts = !cfg.optBoolean(\"shortsBlockEnabled\", true);\n                    cfg.put(\"shortsBlockEnabled\", nextShorts);\n                    cfg.put(\"shortsAlwaysOn\", nextShorts);\n                    cfg.put(\"blockBrowserShorts\", nextShorts);\n                    snap.put(\"shortsOn\", nextShorts);\n                }\n                String raw = cfg.toString();\n                prefs.edit().putString(AppBlockerService.KEY_CONFIG, raw).apply();\n                AppBlockerService.onConfigUpdated(raw);\n                writeSnapshot(ctx, snap);\n                enqueueAction(ctx, new JSONObject()\n                        .put(\"type\", ACTION_TOGGLE_SHIELD.equals(act) ? \"set_shield\" : \"set_shorts\")\n                        .put(\"on\", ACTION_TOGGLE_SHIELD.equals(act) ? cfg.optBoolean(\"alwaysBlock\") : cfg.optBoolean(\"shortsBlockEnabled\")));\n            }\n        } catch (Throwable ignored) {}\n    }\n}\n",
  "NorthStarWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.graphics.Color;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONArray;\nimport org.json.JSONObject;\n\nimport java.util.Calendar;\n\npublic class NorthStarWidgetProvider extends AppWidgetProvider {\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    private static int parseMinutes(String hhmm) {\n        if (hhmm == null || !hhmm.contains(\":\")) return -1;\n        try {\n            String[] p = hhmm.split(\":\");\n            return Integer.parseInt(p[0].trim()) * 60 + Integer.parseInt(p[1].trim());\n        } catch (Throwable ignored) {\n            return -1;\n        }\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n\n        String goalTitle = snap.optString(\"goalTitle\", \"\");\n        boolean hasGoal = !goalTitle.trim().isEmpty();\n        int goalDays = snap.optInt(\"goalDaysLeft\", -9999);\n        String goalKicker = hasGoal\n                ? (goalDays == -9999 ? \"NORTH STAR\" : goalDays < 0 ? \"NORTH STAR · DUE\" : goalDays == 0 ? \"NORTH STAR · TODAY\" : (\"NORTH STAR · \" + goalDays + \"D LEFT\"))\n                : \"NORTH STAR\";\n\n        boolean hasPlan = snap.optBoolean(\"hasPlan\", false);\n        int alignment = Math.max(0, Math.min(100, snap.optInt(\"alignment\", 0)));\n        String verdict = !hasPlan ? \"NO PLAN\" : alignment >= 80 ? \"LOCKED IN\" : alignment >= 50 ? \"DRIFTING\" : \"GAP\";\n        int alignColor = !hasPlan ? Color.parseColor(\"#94A3B8\")\n                : alignment >= 80 ? Color.parseColor(\"#34D399\")\n                : alignment >= 50 ? Color.parseColor(\"#FBBF24\")\n                : Color.parseColor(\"#FB7185\");\n\n        // Compute live current / next planned time block against device clock\n        Calendar cal = Calendar.getInstance();\n        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);\n        String blockTag = \"PLAN\";\n        String blockText = \"Tap to blueprint your hours\";\n        boolean blockActive = false;\n        JSONArray blocks = snap.optJSONArray(\"blocks\");\n        if (blocks != null && blocks.length() > 0) {\n            JSONObject curBlk = null;\n            JSONObject nextBlk = null;\n            int bestNextDiff = Integer.MAX_VALUE;\n            for (int i = 0; i < blocks.length(); i++) {\n                JSONObject b = blocks.optJSONObject(i);\n                if (b == null) continue;\n                int s = parseMinutes(b.optString(\"start\", \"\"));\n                int e = parseMinutes(b.optString(\"end\", \"\"));\n                if (s < 0 || e < 0) continue;\n                if (e < s) e += 1440;\n                int cmpNow = (nowMin < s && e > 1440) ? (nowMin + 1440) : nowMin;\n                if (cmpNow >= s && cmpNow < e) {\n                    curBlk = b;\n                    break;\n                }\n                if (s > nowMin && (s - nowMin) < bestNextDiff) {\n                    bestNextDiff = s - nowMin;\n                    nextBlk = b;\n                }\n            }\n            if (curBlk != null) {\n                blockActive = true;\n                blockTag = \"NOW · \" + curBlk.optString(\"start\", \"\") + \"-\" + curBlk.optString(\"end\", \"\");\n                String lbl = curBlk.optString(\"label\", \"\");\n                String tp = curBlk.optString(\"type\", \"Focus\");\n                blockText = lbl.isEmpty() ? tp : (tp + \" · \" + lbl);\n            } else if (nextBlk != null) {\n                blockTag = \"NEXT · \" + nextBlk.optString(\"start\", \"\");\n                String lbl = nextBlk.optString(\"label\", \"\");\n                String tp = nextBlk.optString(\"type\", \"Block\");\n                blockText = lbl.isEmpty() ? tp : (tp + \" · \" + lbl);\n            } else {\n                blockTag = \"DONE\";\n                blockText = \"All planned blocks finished · Review day\";\n            }\n        }\n\n        int sTask = snap.optInt(\"streak\", 0);\n        int sStudy = snap.optInt(\"studyStreak\", 0);\n        int sPrac = snap.optInt(\"practiceStreak\", 0);\n        int sEx = snap.optInt(\"exerciseStreak\", 0);\n        boolean hitTask = snap.optBoolean(\"taskHit\", false);\n        boolean hitStudy = snap.optBoolean(\"studyHit\", false);\n        boolean hitPrac = snap.optBoolean(\"practiceHit\", false);\n        boolean hitEx = snap.optBoolean(\"exerciseHit\", false);\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_north_star);\n            rv.setTextViewText(R.id.w_ns_goal_kicker, goalKicker);\n            rv.setTextViewText(R.id.w_ns_goal_title, hasGoal ? goalTitle : \"Pin your North Star goal\");\n            rv.setTextColor(R.id.w_ns_goal_title, Color.parseColor(hasGoal ? \"#F8FAFC\" : \"#94A3B8\"));\n\n            rv.setTextViewText(R.id.w_ns_align_pct, hasPlan ? (alignment + \"%\") : \"--\");\n            rv.setTextColor(R.id.w_ns_align_pct, alignColor);\n            rv.setTextViewText(R.id.w_ns_align_verdict, verdict);\n            rv.setTextColor(R.id.w_ns_align_verdict, alignColor);\n            rv.setProgressBar(R.id.w_ns_prog, 100, hasPlan ? alignment : 0, false);\n\n            rv.setTextViewText(R.id.w_ns_block_tag, blockTag);\n            rv.setTextColor(R.id.w_ns_block_tag, Color.parseColor(blockActive ? \"#34D399\" : \"#A78BFA\"));\n            rv.setTextViewText(R.id.w_ns_block_txt, blockText);\n\n            rv.setTextViewText(R.id.w_ns_s_task, sTask + \"d\");\n            rv.setTextColor(R.id.w_ns_s_task, Color.parseColor(hitTask ? \"#FB923C\" : \"#94A3B8\"));\n            rv.setTextViewText(R.id.w_ns_s_study, sStudy + \"d\");\n            rv.setTextColor(R.id.w_ns_s_study, Color.parseColor(hitStudy ? \"#38BDF8\" : \"#94A3B8\"));\n            rv.setTextViewText(R.id.w_ns_s_prac, sPrac + \"d\");\n            rv.setTextColor(R.id.w_ns_s_prac, Color.parseColor(hitPrac ? \"#C084FC\" : \"#94A3B8\"));\n            rv.setTextViewText(R.id.w_ns_s_ex, sEx + \"d\");\n            rv.setTextColor(R.id.w_ns_s_ex, Color.parseColor(hitEx ? \"#34D399\" : \"#94A3B8\"));\n\n            rv.setOnClickPendingIntent(R.id.w_ns_goal_box, Widget21Helper.openAppIntent(ctx, \"stats\", \"open_goals\", 400));\n            rv.setOnClickPendingIntent(R.id.w_ns_align_box, Widget21Helper.openAppTabIntent(ctx, \"stats\", 401));\n            rv.setOnClickPendingIntent(R.id.w_ns_block_box, Widget21Helper.openAppTabIntent(ctx, blockActive ? \"focus\" : \"plan\", 402));\n            rv.setOnClickPendingIntent(R.id.w_ns_streaks_row, Widget21Helper.openAppIntent(ctx, \"stats\", \"open_streaks\", 403));\n\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n}\n",
  "PlanWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.view.View;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONArray;\nimport org.json.JSONObject;\n\npublic class PlanWidgetProvider extends AppWidgetProvider {\n\n    @Override\n    public void onReceive(Context context, Intent intent) {\n        String a = intent != null ? intent.getAction() : \"\";\n        if (Widget21Helper.ACTION_TOGGLE_PRIO.equals(a) || Widget21Helper.ACTION_TOGGLE_TASK.equals(a)) {\n            Widget21Helper.handleQuickBroadcast(context, intent);\n            return;\n        }\n        super.onReceive(context, intent);\n    }\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n        JSONArray prios = snap.optJSONArray(\"priorities\");\n        JSONArray tasks = snap.optJSONArray(\"tasks\");\n\n        int pTotal = prios != null ? Math.min(2, prios.length()) : 0;\n        int pDone = 0;\n        for (int i = 0; i < pTotal; i++) {\n            JSONObject p = prios.optJSONObject(i);\n            if (p != null && p.optBoolean(\"done\", false)) pDone++;\n        }\n        int tDone = snap.optInt(\"doneToday\", 0);\n        int tTotal = snap.optInt(\"totalToday\", tasks != null ? tasks.length() : 0);\n        int allDone = pDone + tDone;\n        int allTotal = pTotal + tTotal;\n        int pct = allTotal > 0 ? Math.min(100, Math.round((allDone * 100f) / allTotal)) : 0;\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_plan);\n            rv.setTextViewText(R.id.w_plan_count, allTotal > 0 ? (allDone + \"/\" + allTotal + \" · \" + pct + \"%\") : \"0 / 0\");\n            rv.setTextColor(R.id.w_plan_count, Color.parseColor(pct >= 80 && allTotal > 0 ? \"#34D399\" : \"#94A3B8\"));\n            rv.setProgressBar(R.id.w_plan_prog, 100, pct, false);\n\n            rv.setOnClickPendingIntent(R.id.w_plan_header, Widget21Helper.openAppTabIntent(ctx, \"plan\", 100));\n            rv.setOnClickPendingIntent(R.id.w_plan_add, Widget21Helper.openAppIntent(ctx, \"schedule\", \"new_target\", 101));\n\n            bindRow(ctx, rv, prios, 0, R.id.w_p1_row, R.id.w_p1_check, R.id.w_p1_txt, 0, true, 110);\n            bindRow(ctx, rv, prios, 1, R.id.w_p2_row, R.id.w_p2_check, R.id.w_p2_txt, 0, true, 111);\n            bindRow(ctx, rv, tasks, 0, R.id.w_t1_row, R.id.w_t1_check, R.id.w_t1_txt, R.id.w_t1_tag, false, 120);\n            bindRow(ctx, rv, tasks, 1, R.id.w_t2_row, R.id.w_t2_check, R.id.w_t2_txt, R.id.w_t2_tag, false, 121);\n            bindRow(ctx, rv, tasks, 2, R.id.w_t3_row, R.id.w_t3_check, R.id.w_t3_txt, R.id.w_t3_tag, false, 122);\n            bindRow(ctx, rv, tasks, 3, R.id.w_t4_row, R.id.w_t4_check, R.id.w_t4_txt, R.id.w_t4_tag, false, 123);\n\n            boolean empty = (prios == null || prios.length() == 0) && (tasks == null || tasks.length() == 0);\n            rv.setViewVisibility(R.id.w_plan_empty, empty ? View.VISIBLE : View.GONE);\n            if (empty) {\n                rv.setOnClickPendingIntent(R.id.w_plan_empty, Widget21Helper.openAppTabIntent(ctx, \"plan\", 102));\n            }\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n\n    private static void bindRow(Context ctx, RemoteViews rv, JSONArray arr, int idx, int rowId, int chkId, int txtId, int tagId, boolean isPrio, int req) {\n        if (arr == null || idx >= arr.length()) {\n            rv.setViewVisibility(rowId, View.GONE);\n            return;\n        }\n        JSONObject item = arr.optJSONObject(idx);\n        if (item == null || item.optString(\"text\", \"\").trim().isEmpty()) {\n            rv.setViewVisibility(rowId, View.GONE);\n            return;\n        }\n        boolean done = item.optBoolean(\"done\", false);\n        rv.setViewVisibility(rowId, View.VISIBLE);\n        if (isPrio) {\n            rv.setTextViewText(chkId, done ? \"\\u2713\" : \"\\u2605\");\n            rv.setTextColor(chkId, Color.parseColor(done ? \"#34D399\" : \"#FBBF24\"));\n        } else {\n            rv.setTextViewText(chkId, done ? \"\\u25CF\" : \"\\u25CB\");\n            rv.setTextColor(chkId, Color.parseColor(done ? \"#34D399\" : \"#818CF8\"));\n        }\n        rv.setTextViewText(txtId, item.optString(\"text\", \"\"));\n        rv.setTextColor(txtId, Color.parseColor(done ? \"#71717A\" : (isPrio ? \"#FEF3C7\" : \"#F4F4F5\")));\n\n        if (!isPrio && tagId != 0) {\n            String pr = item.optString(\"prio\", \"Medium\");\n            String letter = pr.startsWith(\"H\") ? \"H\" : pr.startsWith(\"L\") ? \"L\" : \"M\";\n            int col = pr.startsWith(\"H\") ? Color.parseColor(\"#FB7185\")\n                    : pr.startsWith(\"L\") ? Color.parseColor(\"#71717A\")\n                    : Color.parseColor(\"#38BDF8\");\n            rv.setTextViewText(tagId, letter);\n            rv.setTextColor(tagId, col);\n        }\n\n        String action = isPrio ? Widget21Helper.ACTION_TOGGLE_PRIO : Widget21Helper.ACTION_TOGGLE_TASK;\n        String key = isPrio ? \"idx\" : \"id\";\n        String val = isPrio ? String.valueOf(idx) : item.optString(\"id\", \"\");\n        rv.setOnClickPendingIntent(rowId, Widget21Helper.broadcastIntent(ctx, PlanWidgetProvider.class, action, key, val, req));\n    }\n}\n",
  "HabitRadarWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.view.View;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONArray;\nimport org.json.JSONObject;\n\npublic class HabitRadarWidgetProvider extends AppWidgetProvider {\n\n    private static final int[][] ROW_DOTS = new int[][]{\n            {R.id.w_h1_d0, R.id.w_h1_d1, R.id.w_h1_d2, R.id.w_h1_d3, R.id.w_h1_d4, R.id.w_h1_d5, R.id.w_h1_d6},\n            {R.id.w_h2_d0, R.id.w_h2_d1, R.id.w_h2_d2, R.id.w_h2_d3, R.id.w_h2_d4, R.id.w_h2_d5, R.id.w_h2_d6},\n            {R.id.w_h3_d0, R.id.w_h3_d1, R.id.w_h3_d2, R.id.w_h3_d3, R.id.w_h3_d4, R.id.w_h3_d5, R.id.w_h3_d6}\n    };\n    private static final int[] ROW_IDS = new int[]{R.id.w_h1_row, R.id.w_h2_row, R.id.w_h3_row};\n    private static final int[] NAME_IDS = new int[]{R.id.w_h1_name, R.id.w_h2_name, R.id.w_h3_name};\n    private static final int[] BTN_IDS = new int[]{R.id.w_h1_btn, R.id.w_h2_btn, R.id.w_h3_btn};\n\n    @Override\n    public void onReceive(Context context, Intent intent) {\n        String a = intent != null ? intent.getAction() : \"\";\n        if (Widget21Helper.ACTION_TOGGLE_HABIT.equals(a)) {\n            Widget21Helper.handleQuickBroadcast(context, intent);\n            return;\n        }\n        super.onReceive(context, intent);\n    }\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n        JSONArray habits = snap.optJSONArray(\"habits\");\n        int count = habits != null ? Math.min(3, habits.length()) : 0;\n        int cleanCount = 0;\n        for (int i = 0; i < count; i++) {\n            JSONObject h = habits.optJSONObject(i);\n            if (h != null && \"hit\".equals(h.optString(\"todayState\", \"\"))) cleanCount++;\n        }\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_habit_radar);\n            rv.setTextViewText(R.id.w_hr_score, count > 0 ? (cleanCount + \"/\" + count + \" HIT\") : \"0 HABITS\");\n            rv.setTextColor(R.id.w_hr_score, Color.parseColor(count > 0 && cleanCount == count ? \"#34D399\" : \"#FBBF24\"));\n            rv.setOnClickPendingIntent(R.id.w_hr_header, Widget21Helper.openAppIntent(ctx, \"log\", \"open_journal\", 500));\n\n            for (int r = 0; r < 3; r++) {\n                if (r >= count || habits == null) {\n                    rv.setViewVisibility(ROW_IDS[r], View.GONE);\n                    continue;\n                }\n                JSONObject h = habits.optJSONObject(r);\n                if (h == null) {\n                    rv.setViewVisibility(ROW_IDS[r], View.GONE);\n                    continue;\n                }\n                rv.setViewVisibility(ROW_IDS[r], View.VISIBLE);\n                String hId = h.optString(\"id\", \"\");\n                String label = h.optString(\"label\", \"Habit\");\n                boolean isVice = \"bad\".equals(h.optString(\"nature\", \"good\"));\n                String todayState = h.optString(\"todayState\", \"empty\");\n                rv.setTextViewText(NAME_IDS[r], label);\n\n                JSONArray dots = h.optJSONArray(\"dots\");\n                for (int d = 0; d < 7; d++) {\n                    String st = (dots != null && d < dots.length()) ? dots.optString(d, \"empty\") : \"empty\";\n                    int col = \"hit\".equals(st) ? Color.parseColor(\"#34D399\")\n                            : \"fail\".equals(st) ? Color.parseColor(\"#FB7185\")\n                            : Color.parseColor(\"#3F3F46\");\n                    rv.setTextViewText(ROW_DOTS[r][d], \"empty\".equals(st) ? \"\\u25CB\" : \"\\u25CF\");\n                    rv.setTextColor(ROW_DOTS[r][d], col);\n                }\n\n                if (\"hit\".equals(todayState)) {\n                    rv.setTextViewText(BTN_IDS[r], isVice ? \"Clean \\u2713\" : \"Hit \\u2713\");\n                    rv.setTextColor(BTN_IDS[r], Color.parseColor(\"#34D399\"));\n                    rv.setInt(BTN_IDS[r], \"setBackgroundResource\", R.drawable.widget_pill_emerald);\n                } else if (\"fail\".equals(todayState)) {\n                    rv.setTextViewText(BTN_IDS[r], \"Slip \\u2715\");\n                    rv.setTextColor(BTN_IDS[r], Color.parseColor(\"#FDA4AF\"));\n                    rv.setInt(BTN_IDS[r], \"setBackgroundResource\", R.drawable.widget_pill_rose);\n                } else {\n                    rv.setTextViewText(BTN_IDS[r], isVice ? \"Clean?\" : \"Mark\");\n                    rv.setTextColor(BTN_IDS[r], Color.parseColor(\"#E4E4E7\"));\n                    rv.setInt(BTN_IDS[r], \"setBackgroundResource\", R.drawable.widget_pill_btn);\n                }\n                rv.setOnClickPendingIntent(BTN_IDS[r], Widget21Helper.broadcastIntent(ctx, HabitRadarWidgetProvider.class, Widget21Helper.ACTION_TOGGLE_HABIT, \"id\", hId, 510 + r));\n            }\n\n            rv.setViewVisibility(R.id.w_hr_empty, count == 0 ? View.VISIBLE : View.GONE);\n            if (count == 0) {\n                rv.setOnClickPendingIntent(R.id.w_hr_empty, Widget21Helper.openAppIntent(ctx, \"log\", \"open_journal\", 505));\n            }\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n}\n",
  "FocusShieldWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONObject;\n\npublic class FocusShieldWidgetProvider extends AppWidgetProvider {\n\n    @Override\n    public void onReceive(Context context, Intent intent) {\n        String a = intent != null ? intent.getAction() : \"\";\n        if (Widget21Helper.ACTION_TOGGLE_SHIELD.equals(a) || Widget21Helper.ACTION_TOGGLE_SHORTS.equals(a)) {\n            Widget21Helper.handleQuickBroadcast(context, intent);\n            return;\n        }\n        super.onReceive(context, intent);\n    }\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    private static String fmtMins(int mins) {\n        if (mins <= 0) return \"0m\";\n        int h = mins / 60;\n        int m = mins % 60;\n        return h > 0 ? (m > 0 ? (h + \"h \" + m + \"m\") : (h + \"h\")) : (m + \"m\");\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n        boolean shieldOn = snap.optBoolean(\"shieldOn\", false);\n        boolean shortsOn = snap.optBoolean(\"shortsOn\", true);\n        int focusMins = snap.optInt(\"focusMins\", 0);\n        int focusCount = snap.optInt(\"focusCount\", 0);\n        int saves = Widget21Helper.getSavesToday(ctx);\n        String focusStat = fmtMins(focusMins) + (focusCount > 0 ? (\" · \" + focusCount + \"x\") : \"\");\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_focus_shield);\n            rv.setTextViewText(R.id.w_fs_today, focusStat);\n            rv.setTextViewText(R.id.w_fs_saves, saves + (saves == 1 ? \" save\" : \" saves\"));\n\n            rv.setTextViewText(R.id.w_fs_shield_btn, shieldOn ? \"\\u25CF Shield ON\" : \"\\u25CB Shield OFF\");\n            rv.setTextColor(R.id.w_fs_shield_btn, Color.parseColor(shieldOn ? \"#34D399\" : \"#A1A1AA\"));\n            rv.setInt(R.id.w_fs_shield_btn, \"setBackgroundResource\", shieldOn ? R.drawable.widget_pill_emerald : R.drawable.widget_pill_btn);\n\n            rv.setTextViewText(R.id.w_fs_shorts_btn, shortsOn ? \"\\u2715 Shorts Blocked\" : \"\\u25CB Shorts Open\");\n            rv.setTextColor(R.id.w_fs_shorts_btn, Color.parseColor(shortsOn ? \"#FDA4AF\" : \"#A1A1AA\"));\n            rv.setInt(R.id.w_fs_shorts_btn, \"setBackgroundResource\", shortsOn ? R.drawable.widget_pill_rose : R.drawable.widget_pill_btn);\n\n            rv.setOnClickPendingIntent(R.id.w_fs_header, Widget21Helper.openAppTabIntent(ctx, \"focus\", 300));\n            rv.setOnClickPendingIntent(R.id.w_fs_25, Widget21Helper.openAppIntent(ctx, \"focus\", \"start_focus_25\", 301));\n            rv.setOnClickPendingIntent(R.id.w_fs_45, Widget21Helper.openAppIntent(ctx, \"focus\", \"start_focus_45\", 302));\n            rv.setOnClickPendingIntent(R.id.w_fs_60, Widget21Helper.openAppIntent(ctx, \"focus\", \"start_focus_60\", 303));\n            rv.setOnClickPendingIntent(R.id.w_fs_shield_btn, Widget21Helper.broadcastIntent(ctx, FocusShieldWidgetProvider.class, Widget21Helper.ACTION_TOGGLE_SHIELD, null, null, 304));\n            rv.setOnClickPendingIntent(R.id.w_fs_shorts_btn, Widget21Helper.broadcastIntent(ctx, FocusShieldWidgetProvider.class, Widget21Helper.ACTION_TOGGLE_SHORTS, null, null, 305));\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n}\n",
  "QuickLogWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONObject;\n\nimport java.util.Locale;\n\npublic class QuickLogWidgetProvider extends AppWidgetProvider {\n\n    @Override\n    public void onReceive(Context context, Intent intent) {\n        String a = intent != null ? intent.getAction() : \"\";\n        if (Widget21Helper.ACTION_ADD_STUDY.equals(a)\n                || Widget21Helper.ACTION_ADD_PRACTICE.equals(a)\n                || Widget21Helper.ACTION_ADD_REVISION.equals(a)\n                || Widget21Helper.ACTION_TOGGLE_EXERCISE.equals(a)\n                || Widget21Helper.ACTION_LOG_WAKE.equals(a)) {\n            Widget21Helper.handleQuickBroadcast(context, intent);\n            return;\n        }\n        super.onReceive(context, intent);\n    }\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n        int streak = snap.optInt(\"streak\", 0);\n        double study = snap.optDouble(\"studyHrs\", 0.0);\n        double prac = snap.optDouble(\"practiceHrs\", 0.0);\n        double rev = snap.optDouble(\"revisionHrs\", 0.0);\n        boolean exDone = snap.optBoolean(\"exerciseDone\", false);\n        String wakeTime = snap.optString(\"wakeTime\", \"\");\n\n        int studyPct = (int) Math.min(100, Math.round((study / 3.0) * 100.0));\n        int pracPct = (int) Math.min(100, Math.round((prac / 1.0) * 100.0));\n        int revPct = (int) Math.min(100, Math.round((rev / 1.0) * 100.0));\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_quick_log);\n            rv.setTextViewText(R.id.w_ql_streak, streak + \"d\");\n\n            rv.setTextViewText(R.id.w_ql_study_val, String.format(Locale.US, \"%.1fh\", study));\n            rv.setTextColor(R.id.w_ql_study_val, Color.parseColor(study > 3.0 ? \"#34D399\" : \"#38BDF8\"));\n            rv.setProgressBar(R.id.w_ql_study_prog, 100, studyPct, false);\n\n            rv.setTextViewText(R.id.w_ql_prac_val, String.format(Locale.US, \"%.1fh\", prac));\n            rv.setTextColor(R.id.w_ql_prac_val, Color.parseColor(prac > 1.0 ? \"#34D399\" : \"#C084FC\"));\n            rv.setProgressBar(R.id.w_ql_prac_prog, 100, pracPct, false);\n\n            rv.setTextViewText(R.id.w_ql_rev_val, String.format(Locale.US, \"%.1fh\", rev));\n            rv.setTextColor(R.id.w_ql_rev_val, Color.parseColor(rev >= 1.0 ? \"#34D399\" : \"#FBBF24\"));\n            rv.setProgressBar(R.id.w_ql_rev_prog, 100, revPct, false);\n\n            rv.setTextViewText(R.id.w_ql_ex_btn, exDone ? \"Gym \\u2713 Done\" : \"Gym \\u25CB Log\");\n            rv.setTextColor(R.id.w_ql_ex_btn, Color.parseColor(exDone ? \"#34D399\" : \"#D4D4D8\"));\n            rv.setInt(R.id.w_ql_ex_btn, \"setBackgroundResource\", exDone ? R.drawable.widget_pill_emerald : R.drawable.widget_pill_btn);\n\n            boolean hasWake = wakeTime != null && !wakeTime.trim().isEmpty();\n            rv.setTextViewText(R.id.w_ql_wake_btn, hasWake ? (\"\\u2600 Wake \" + wakeTime) : \"\\u2600 Wake Now\");\n            rv.setTextColor(R.id.w_ql_wake_btn, Color.parseColor(hasWake ? \"#FDE68A\" : \"#D4D4D8\"));\n            rv.setInt(R.id.w_ql_wake_btn, \"setBackgroundResource\", hasWake ? R.drawable.widget_pill_amber : R.drawable.widget_pill_btn);\n\n            rv.setOnClickPendingIntent(R.id.w_ql_header, Widget21Helper.openAppIntent(ctx, \"log\", \"open_journal\", 200));\n            rv.setOnClickPendingIntent(R.id.w_ql_study_btn, Widget21Helper.broadcastIntent(ctx, QuickLogWidgetProvider.class, Widget21Helper.ACTION_ADD_STUDY, null, null, 201));\n            rv.setOnClickPendingIntent(R.id.w_ql_prac_btn, Widget21Helper.broadcastIntent(ctx, QuickLogWidgetProvider.class, Widget21Helper.ACTION_ADD_PRACTICE, null, null, 202));\n            rv.setOnClickPendingIntent(R.id.w_ql_rev_btn, Widget21Helper.broadcastIntent(ctx, QuickLogWidgetProvider.class, Widget21Helper.ACTION_ADD_REVISION, null, null, 203));\n            rv.setOnClickPendingIntent(R.id.w_ql_ex_btn, Widget21Helper.broadcastIntent(ctx, QuickLogWidgetProvider.class, Widget21Helper.ACTION_TOGGLE_EXERCISE, null, null, 204));\n            rv.setOnClickPendingIntent(R.id.w_ql_wake_btn, Widget21Helper.broadcastIntent(ctx, QuickLogWidgetProvider.class, Widget21Helper.ACTION_LOG_WAKE, null, null, 205));\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n}\n",
  "VaultOathWidgetProvider.java": "package __PKG__;\n\nimport android.appwidget.AppWidgetManager;\nimport android.appwidget.AppWidgetProvider;\nimport android.content.Context;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.widget.RemoteViews;\n\nimport org.json.JSONArray;\nimport org.json.JSONObject;\n\npublic class VaultOathWidgetProvider extends AppWidgetProvider {\n\n    @Override\n    public void onReceive(Context context, Intent intent) {\n        String a = intent != null ? intent.getAction() : \"\";\n        if (Widget21Helper.ACTION_NEXT_OATH.equals(a)) {\n            Widget21Helper.handleQuickBroadcast(context, intent);\n            return;\n        }\n        super.onReceive(context, intent);\n    }\n\n    @Override\n    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {\n        updateAll(context, mgr, appWidgetIds);\n    }\n\n    public static void updateAll(Context ctx, AppWidgetManager mgr, int[] ids) {\n        JSONObject snap = Widget21Helper.readSnapshot(ctx);\n        JSONArray rules = snap.optJSONArray(\"ironRules\");\n        int ruleCount = rules != null ? rules.length() : 0;\n        int idx = ruleCount > 0 ? Math.abs(snap.optInt(\"oathIdx\", 0)) % ruleCount : 0;\n        String oathText = ruleCount > 0 ? rules.optString(idx, \"\") : \"\";\n        String oathLabel = ruleCount > 0 ? (\"IRON RULE · \" + (idx + 1) + \"/\" + ruleCount) : \"IRON RULE\";\n\n        String balText = snap.optString(\"balText\", \"₹0\");\n        String spendText = snap.optString(\"spendText\", \"Spent ₹0 this mo\");\n        int budgetPct = Math.max(0, Math.min(100, snap.optInt(\"budgetPct\", 0)));\n        boolean overBudget = snap.optBoolean(\"overBudget\", false);\n\n        for (int id : ids) {\n            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_vault_oath);\n            rv.setTextViewText(R.id.w_vo_oath_lbl, oathLabel);\n            rv.setTextViewText(R.id.w_vo_oath_txt, !oathText.isEmpty() ? oathText : \"Never pay for the same mistake twice. Add an Iron Rule in Journal.\");\n            rv.setTextColor(R.id.w_vo_oath_txt, Color.parseColor(!oathText.isEmpty() ? \"#FFF1F2\" : \"#A1A1AA\"));\n\n            rv.setTextViewText(R.id.w_vo_bal, balText);\n            rv.setTextViewText(R.id.w_vo_spend, spendText);\n            rv.setTextColor(R.id.w_vo_spend, Color.parseColor(overBudget ? \"#FB7185\" : \"#A7F3D0\"));\n            rv.setProgressBar(R.id.w_vo_budget_prog, 100, budgetPct, false);\n\n            rv.setOnClickPendingIntent(R.id.w_vo_oath_body, Widget21Helper.openAppIntent(ctx, \"log\", \"open_journal\", 600));\n            rv.setOnClickPendingIntent(R.id.w_vo_next_btn, Widget21Helper.broadcastIntent(ctx, VaultOathWidgetProvider.class, Widget21Helper.ACTION_NEXT_OATH, null, null, 601));\n            rv.setOnClickPendingIntent(R.id.w_vo_fin_box, Widget21Helper.openAppTabIntent(ctx, \"finance\", 602));\n            rv.setOnClickPendingIntent(R.id.w_vo_exp_btn, Widget21Helper.openAppIntent(ctx, \"finance\", \"new_expense\", 603));\n\n            mgr.updateAppWidget(id, rv);\n        }\n    }\n}\n"
};

const WIDGET_XML_RESOURCES = {
  "drawable/widget_bg_dark.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#F512101D\" android:endColor=\"#F809090D\" android:angle=\"135\" />
    <stroke android:width=\"1dp\" android:color=\"#36A78BFA\" />
    <corners android:radius=\"22dp\" />
</shape>
",
  "drawable-v31/widget_bg_dark.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#F512101D\" android:endColor=\"#F809090D\" android:angle=\"135\" />
    <stroke android:width=\"1dp\" android:color=\"#36A78BFA\" />
    <corners android:radius=\"@android:dimen/system_app_widget_background_radius\" />
</shape>
",
  "drawable/widget_bg_cyan.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#F50A1724\" android:endColor=\"#F8070B11\" android:angle=\"135\" />
    <stroke android:width=\"1dp\" android:color=\"#3D38BDF8\" />
    <corners android:radius=\"22dp\" />
</shape>
",
  "drawable-v31/widget_bg_cyan.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#F50A1724\" android:endColor=\"#F8070B11\" android:angle=\"135\" />
    <stroke android:width=\"1dp\" android:color=\"#3D38BDF8\" />
    <corners android:radius=\"@android:dimen/system_app_widget_background_radius\" />
</shape>
",
  "drawable/widget_bg_vault.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#F50A1B16\" android:endColor=\"#F8070B0A\" android:angle=\"135\" />
    <stroke android:width=\"1dp\" android:color=\"#40D4AF37\" />
    <corners android:radius=\"22dp\" />
</shape>
",
  "drawable-v31/widget_bg_vault.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#F50A1B16\" android:endColor=\"#F8070B0A\" android:angle=\"135\" />
    <stroke android:width=\"1dp\" android:color=\"#40D4AF37\" />
    <corners android:radius=\"@android:dimen/system_app_widget_background_radius\" />
</shape>
",
  "drawable/widget_tile_soft.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <solid android:color=\"#12FFFFFF\" />
    <stroke android:width=\"1dp\" android:color=\"#1EFFFFFF\" />
    <corners android:radius=\"14dp\" />
</shape>
",
  "drawable/widget_pill_btn.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <solid android:color=\"#18FFFFFF\" />
    <stroke android:width=\"1dp\" android:color=\"#26FFFFFF\" />
    <corners android:radius=\"13dp\" />
</shape>
",
  "drawable/widget_pill_purple.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#8B5CF6\" android:endColor=\"#6D28D9\" android:angle=\"135\" />
    <corners android:radius=\"13dp\" />
</shape>
",
  "drawable/widget_pill_emerald.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <solid android:color=\"#2610B981\" />
    <stroke android:width=\"1dp\" android:color=\"#6634D399\" />
    <corners android:radius=\"13dp\" />
</shape>
",
  "drawable/widget_pill_rose.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <solid android:color=\"#2BE11D48\" />
    <stroke android:width=\"1dp\" android:color=\"#66FB7185\" />
    <corners android:radius=\"13dp\" />
</shape>
",
  "drawable/widget_pill_rose_solid.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#E11D48\" android:endColor=\"#BE123C\" android:angle=\"135\" />
    <corners android:radius=\"13dp\" />
</shape>
",
  "drawable/widget_pill_amber.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <solid android:color=\"#24F59E0B\" />
    <stroke android:width=\"1dp\" android:color=\"#5CFBBF24\" />
    <corners android:radius=\"13dp\" />
</shape>
",
  "drawable/widget_oath_box.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">
    <gradient android:startColor=\"#29E11D48\" android:endColor=\"#140B0D12\" android:angle=\"0\" />
    <stroke android:width=\"1dp\" android:color=\"#52FB7185\" />
    <corners android:radius=\"14dp\" />
</shape>
",
  "drawable/widget_prog_emerald.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<layer-list xmlns:android=\"http://schemas.android.com/apk/res/android\">
    <item android:id=\"@android:id/background\">
        <shape android:shape=\"rectangle\">
            <solid android:color=\"#1FFFFFFF\" />
            <corners android:radius=\"99dp\" />
        </shape>
    </item>
    <item android:id=\"@android:id/progress\">
        <clip>
            <shape android:shape=\"rectangle\">
                <gradient android:startColor=\"#38BDF8\" android:endColor=\"#34D399\" android:angle=\"0\" />
                <corners android:radius=\"99dp\" />
            </shape>
        </clip>
    </item>
</layer-list>
",
  "drawable/widget_prog_violet.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<layer-list xmlns:android=\"http://schemas.android.com/apk/res/android\">
    <item android:id=\"@android:id/background\">
        <shape android:shape=\"rectangle\">
            <solid android:color=\"#1FFFFFFF\" />
            <corners android:radius=\"99dp\" />
        </shape>
    </item>
    <item android:id=\"@android:id/progress\">
        <clip>
            <shape android:shape=\"rectangle\">
                <gradient android:startColor=\"#818CF8\" android:endColor=\"#34D399\" android:angle=\"0\" />
                <corners android:radius=\"99dp\" />
            </shape>
        </clip>
    </item>
</layer-list>
",
  "drawable/widget_prog_amber.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<layer-list xmlns:android=\"http://schemas.android.com/apk/res/android\">
    <item android:id=\"@android:id/background\">
        <shape android:shape=\"rectangle\">
            <solid android:color=\"#1FFFFFFF\" />
            <corners android:radius=\"99dp\" />
        </shape>
    </item>
    <item android:id=\"@android:id/progress\">
        <clip>
            <shape android:shape=\"rectangle\">
                <gradient android:startColor=\"#F59E0B\" android:endColor=\"#34D399\" android:angle=\"0\" />
                <corners android:radius=\"99dp\" />
            </shape>
        </clip>
    </item>
</layer-list>
",
  "drawable/widget_prog_gold.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<layer-list xmlns:android=\"http://schemas.android.com/apk/res/android\">
    <item android:id=\"@android:id/background\">
        <shape android:shape=\"rectangle\">
            <solid android:color=\"#1FFFFFFF\" />
            <corners android:radius=\"99dp\" />
        </shape>
    </item>
    <item android:id=\"@android:id/progress\">
        <clip>
            <shape android:shape=\"rectangle\">
                <gradient android:startColor=\"#10B981\" android:endColor=\"#D4AF37\" android:angle=\"0\" />
                <corners android:radius=\"99dp\" />
            </shape>
        </clip>
    </item>
</layer-list>
",
  "layout/widget_north_star.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:id=\"@android:id/background\"
    android:layout_width=\"match_parent\"
    android:layout_height=\"match_parent\"
    android:orientation=\"vertical\"
    android:background=\"@drawable/widget_bg_cyan\"
    android:padding=\"13dp\">

    <LinearLayout
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\">

        <LinearLayout
            android:id=\"@+id/w_ns_goal_box\"
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:orientation=\"vertical\"
            android:paddingEnd=\"8dp\">
            <TextView
                android:id=\"@+id/w_ns_goal_kicker\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"wrap_content\"
                android:text=\"NORTH STAR · 42D LEFT\"
                android:textColor=\"#38BDF8\"
                android:textSize=\"9sp\"
                android:textStyle=\"bold\"
                android:letterSpacing=\"0.12\"
                android:maxLines=\"1\"
                android:ellipsize=\"end\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ns_goal_title\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"wrap_content\"
                android:layout_marginTop=\"2dp\"
                android:text=\"Lock in top goal\"
                android:textColor=\"#F8FAFC\"
                android:textSize=\"14sp\"
                android:textStyle=\"bold\"
                android:maxLines=\"1\"
                android:ellipsize=\"end\" />
        </LinearLayout>

        <LinearLayout
            android:id=\"@+id/w_ns_align_box\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:orientation=\"vertical\"
            android:gravity=\"center\"
            android:background=\"@drawable/widget_tile_soft\"
            android:paddingStart=\"10dp\"
            android:paddingEnd=\"10dp\"
            android:paddingTop=\"5dp\"
            android:paddingBottom=\"5dp\">
            <TextView
                android:id=\"@+id/w_ns_align_pct\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"84%\"
                android:textColor=\"#34D399\"
                android:textSize=\"16sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ns_align_verdict\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"LOCKED IN\"
                android:textColor=\"#34D399\"
                android:textSize=\"7.5sp\"
                android:textStyle=\"bold\"
                android:letterSpacing=\"0.08\"
                android:fontFamily=\"monospace\" />
        </LinearLayout>
    </LinearLayout>

    <ProgressBar
        android:id=\"@+id/w_ns_prog\"
        style=\"?android:attr/progressBarStyleHorizontal\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"5dp\"
        android:layout_marginTop=\"8dp\"
        android:max=\"100\"
        android:progress=\"84\"
        android:progressDrawable=\"@drawable/widget_prog_emerald\" />

    <LinearLayout
        android:id=\"@+id/w_ns_block_box\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1\"
        android:layout_marginTop=\"8dp\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\"
        android:background=\"@drawable/widget_tile_soft\"
        android:paddingStart=\"10dp\"
        android:paddingEnd=\"10dp\"
        android:paddingTop=\"5dp\"
        android:paddingBottom=\"5dp\">
        <TextView
            android:id=\"@+id/w_ns_block_tag\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"NOW · 06:00-08:00\"
            android:textColor=\"#34D399\"
            android:textSize=\"9sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:id=\"@+id/w_ns_block_txt\"
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"8dp\"
            android:text=\"Study · Deep Work Block\"
            android:textColor=\"#E2E8F0\"
            android:textSize=\"11.5sp\"
            android:textStyle=\"bold\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_ns_streaks_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:layout_marginTop=\"7dp\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\">

        <LinearLayout
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:orientation=\"horizontal\"
            android:gravity=\"center\"
            android:background=\"@drawable/widget_pill_btn\"
            android:paddingTop=\"5dp\"
            android:paddingBottom=\"5dp\">
            <TextView
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"TSK \"
                android:textColor=\"#71717A\"
                android:textSize=\"8.5sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ns_s_task\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"7d\"
                android:textColor=\"#FB923C\"
                android:textSize=\"10.5sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
        </LinearLayout>

        <LinearLayout
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"5dp\"
            android:orientation=\"horizontal\"
            android:gravity=\"center\"
            android:background=\"@drawable/widget_pill_btn\"
            android:paddingTop=\"5dp\"
            android:paddingBottom=\"5dp\">
            <TextView
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"STD \"
                android:textColor=\"#71717A\"
                android:textSize=\"8.5sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ns_s_study\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"5d\"
                android:textColor=\"#38BDF8\"
                android:textSize=\"10.5sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
        </LinearLayout>

        <LinearLayout
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"5dp\"
            android:orientation=\"horizontal\"
            android:gravity=\"center\"
            android:background=\"@drawable/widget_pill_btn\"
            android:paddingTop=\"5dp\"
            android:paddingBottom=\"5dp\">
            <TextView
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"PRC \"
                android:textColor=\"#71717A\"
                android:textSize=\"8.5sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ns_s_prac\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"4d\"
                android:textColor=\"#C084FC\"
                android:textSize=\"10.5sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
        </LinearLayout>

        <LinearLayout
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"5dp\"
            android:orientation=\"horizontal\"
            android:gravity=\"center\"
            android:background=\"@drawable/widget_pill_btn\"
            android:paddingTop=\"5dp\"
            android:paddingBottom=\"5dp\">
            <TextView
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"GYM \"
                android:textColor=\"#71717A\"
                android:textSize=\"8.5sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ns_s_ex\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"6d\"
                android:textColor=\"#34D399\"
                android:textSize=\"10.5sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
        </LinearLayout>
    </LinearLayout>
</LinearLayout>
",
  "layout/widget_plan.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:id=\"@android:id/background\"
    android:layout_width=\"match_parent\"
    android:layout_height=\"match_parent\"
    android:orientation=\"vertical\"
    android:background=\"@drawable/widget_bg_dark\"
    android:padding=\"13dp\">

    <LinearLayout
        android:id=\"@+id/w_plan_header\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:gravity=\"center_vertical\"
        android:orientation=\"horizontal\">
        <TextView
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"21\"
            android:textColor=\"#34D399\"
            android:textSize=\"13sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"8dp\"
            android:text=\"DAILY MISSION\"
            android:textColor=\"#A78BFA\"
            android:textSize=\"10sp\"
            android:textStyle=\"bold\"
            android:letterSpacing=\"0.14\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:id=\"@+id/w_plan_count\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"3/5 · 60%\"
            android:textColor=\"#94A3B8\"
            android:textSize=\"10sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\"
            android:paddingEnd=\"8dp\" />
        <TextView
            android:id=\"@+id/w_plan_add\"
            android:layout_width=\"30dp\"
            android:layout_height=\"30dp\"
            android:gravity=\"center\"
            android:text=\"+\"
            android:textColor=\"#FFFFFF\"
            android:textSize=\"16sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_purple\" />
    </LinearLayout>

    <ProgressBar
        android:id=\"@+id/w_plan_prog\"
        style=\"?android:attr/progressBarStyleHorizontal\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"5dp\"
        android:layout_marginTop=\"7dp\"
        android:layout_marginBottom=\"7dp\"
        android:max=\"100\"
        android:progress=\"60\"
        android:progressDrawable=\"@drawable/widget_prog_violet\" />

    <LinearLayout
        android:id=\"@+id/w_p1_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:minHeight=\"31dp\"
        android:layout_marginBottom=\"4dp\"
        android:paddingStart=\"9dp\"
        android:paddingEnd=\"9dp\"
        android:gravity=\"center_vertical\"
        android:orientation=\"horizontal\"
        android:background=\"@drawable/widget_pill_amber\">
        <TextView
            android:id=\"@+id/w_p1_check\"
            android:layout_width=\"20dp\"
            android:layout_height=\"wrap_content\"
            android:text=\"&#x2605;\"
            android:textSize=\"13sp\"
            android:textColor=\"#FBBF24\" />
        <TextView
            android:id=\"@+id/w_p1_txt\"
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"Priority #1 · Finish Chapter Practice\"
            android:textSize=\"12.5sp\"
            android:textStyle=\"bold\"
            android:textColor=\"#FEF3C7\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_p2_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:minHeight=\"31dp\"
        android:layout_marginBottom=\"5dp\"
        android:paddingStart=\"9dp\"
        android:paddingEnd=\"9dp\"
        android:gravity=\"center_vertical\"
        android:orientation=\"horizontal\"
        android:background=\"@drawable/widget_pill_amber\">
        <TextView
            android:id=\"@+id/w_p2_check\"
            android:layout_width=\"20dp\"
            android:layout_height=\"wrap_content\"
            android:text=\"&#x2605;\"
            android:textSize=\"13sp\"
            android:textColor=\"#FBBF24\" />
        <TextView
            android:id=\"@+id/w_p2_txt\"
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"Priority #2 · 1h Timed Mock Review\"
            android:textSize=\"12.5sp\"
            android:textStyle=\"bold\"
            android:textColor=\"#FEF3C7\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_t1_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:minHeight=\"28dp\"
        android:paddingStart=\"4dp\"
        android:paddingEnd=\"4dp\"
        android:gravity=\"center_vertical\"
        android:orientation=\"horizontal\">
        <TextView
            android:id=\"@+id/w_t1_check\"
            android:layout_width=\"20dp\"
            android:layout_height=\"wrap_content\"
            android:text=\"&#x25CB;\"
            android:textSize=\"13sp\"
            android:textColor=\"#818CF8\" />
        <TextView
            android:id=\"@+id/w_t1_txt\"
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"Solve 30 PYQs\"
            android:textSize=\"12sp\"
            android:textColor=\"#E4E4E7\" />
        <TextView
            android:id=\"@+id/w_t1_tag\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"H\"
            android:textColor=\"#FB7185\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_t2_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:minHeight=\"28dp\"
        android:paddingStart=\"4dp\"
        android:paddingEnd=\"4dp\"
        android:gravity=\"center_vertical\"
        android:orientation=\"horizontal\">
        <TextView
            android:id=\"@+id/w_t2_check\"
            android:layout_width=\"20dp\"
            android:layout_height=\"wrap_content\"
            android:text=\"&#x25CB;\"
            android:textSize=\"13sp\"
            android:textColor=\"#818CF8\" />
        <TextView
            android:id=\"@+id/w_t2_txt\"
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"Revise Organic Notes\"
            android:textSize=\"12sp\"
            android:textColor=\"#E4E4E7\" />
        <TextView
            android:id=\"@+id/w_t2_tag\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"M\"
            android:textColor=\"#38BDF8\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_t3_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:minHeight=\"28dp\"
        android:paddingStart=\"4dp\"
        android:paddingEnd=\"4dp\"
        android:gravity=\"center_vertical\"
        android:orientation=\"horizontal\">
        <TextView
            android:id=\"@+id/w_t3_check\"
            android:layout_width=\"20dp\"
            android:layout_height=\"wrap_content\"
            android:text=\"&#x25CB;\"
            android:textSize=\"13sp\"
            android:textColor=\"#818CF8\" />
        <TextView
            android:id=\"@+id/w_t3_txt\"
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"Evening Workout\"
            android:textSize=\"12sp\"
            android:textColor=\"#E4E4E7\" />
        <TextView
            android:id=\"@+id/w_t3_tag\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"M\"
            android:textColor=\"#38BDF8\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_t4_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:minHeight=\"28dp\"
        android:paddingStart=\"4dp\"
        android:paddingEnd=\"4dp\"
        android:gravity=\"center_vertical\"
        android:orientation=\"horizontal\">
        <TextView
            android:id=\"@+id/w_t4_check\"
            android:layout_width=\"20dp\"
            android:layout_height=\"wrap_content\"
            android:text=\"&#x25CB;\"
            android:textSize=\"13sp\"
            android:textColor=\"#818CF8\" />
        <TextView
            android:id=\"@+id/w_t4_txt\"
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"Plan Tomorrow Blueprint\"
            android:textSize=\"12sp\"
            android:textColor=\"#E4E4E7\" />
        <TextView
            android:id=\"@+id/w_t4_tag\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"L\"
            android:textColor=\"#71717A\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
    </LinearLayout>

    <TextView
        android:id=\"@+id/w_plan_empty\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1\"
        android:gravity=\"center\"
        android:text=\"Tap + to set today's priorities &amp; targets\"
        android:textColor=\"#71717A\"
        android:textSize=\"12sp\"
        android:visibility=\"gone\" />
</LinearLayout>
",
  "layout/widget_habit_radar.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:id=\"@android:id/background\"
    android:layout_width=\"match_parent\"
    android:layout_height=\"match_parent\"
    android:orientation=\"vertical\"
    android:background=\"@drawable/widget_bg_dark\"
    android:padding=\"13dp\">

    <LinearLayout
        android:id=\"@+id/w_hr_header\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\"
        android:paddingBottom=\"7dp\">
        <TextView
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"21\"
            android:textColor=\"#34D399\"
            android:textSize=\"13sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"8dp\"
            android:text=\"HABIT RADAR · 7D\"
            android:textColor=\"#FBBF24\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:letterSpacing=\"0.12\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:id=\"@+id/w_hr_score\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"2/3 HIT\"
            android:textColor=\"#34D399\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_h1_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1\"
        android:layout_marginBottom=\"4dp\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\"
        android:background=\"@drawable/widget_tile_soft\"
        android:paddingStart=\"10dp\"
        android:paddingEnd=\"6dp\">
        <LinearLayout
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:orientation=\"vertical\">
            <TextView
                android:id=\"@+id/w_h1_name\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"wrap_content\"
                android:text=\"No Junk / Sugar\"
                android:textColor=\"#F4F4F5\"
                android:textSize=\"11.5sp\"
                android:textStyle=\"bold\"
                android:maxLines=\"1\"
                android:ellipsize=\"end\" />
            <LinearLayout
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:orientation=\"horizontal\">
                <TextView android:id=\"@+id/w_h1_d0\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h1_d1\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h1_d2\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#FB7185\" />
                <TextView android:id=\"@+id/w_h1_d3\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h1_d4\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h1_d5\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h1_d6\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CB;\" android:textSize=\"9sp\" android:textColor=\"#52525B\" />
            </LinearLayout>
        </LinearLayout>
        <TextView
            android:id=\"@+id/w_h1_btn\"
            android:layout_width=\"68dp\"
            android:layout_height=\"28dp\"
            android:gravity=\"center\"
            android:text=\"Clean?\"
            android:textColor=\"#E4E4E7\"
            android:textSize=\"10sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_btn\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_h2_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1\"
        android:layout_marginBottom=\"4dp\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\"
        android:background=\"@drawable/widget_tile_soft\"
        android:paddingStart=\"10dp\"
        android:paddingEnd=\"6dp\">
        <LinearLayout
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:orientation=\"vertical\">
            <TextView
                android:id=\"@+id/w_h2_name\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"wrap_content\"
                android:text=\"Deep Work Session\"
                android:textColor=\"#F4F4F5\"
                android:textSize=\"11.5sp\"
                android:textStyle=\"bold\"
                android:maxLines=\"1\"
                android:ellipsize=\"end\" />
            <LinearLayout
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:orientation=\"horizontal\">
                <TextView android:id=\"@+id/w_h2_d0\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h2_d1\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h2_d2\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h2_d3\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h2_d4\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h2_d5\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h2_d6\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
            </LinearLayout>
        </LinearLayout>
        <TextView
            android:id=\"@+id/w_h2_btn\"
            android:layout_width=\"68dp\"
            android:layout_height=\"28dp\"
            android:gravity=\"center\"
            android:text=\"Hit &#x2713;\"
            android:textColor=\"#34D399\"
            android:textSize=\"10sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_emerald\" />
    </LinearLayout>

    <LinearLayout
        android:id=\"@+id/w_h3_row\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\"
        android:background=\"@drawable/widget_tile_soft\"
        android:paddingStart=\"10dp\"
        android:paddingEnd=\"6dp\">
        <LinearLayout
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:orientation=\"vertical\">
            <TextView
                android:id=\"@+id/w_h3_name\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"wrap_content\"
                android:text=\"Sleep On Time\"
                android:textColor=\"#F4F4F5\"
                android:textSize=\"11.5sp\"
                android:textStyle=\"bold\"
                android:maxLines=\"1\"
                android:ellipsize=\"end\" />
            <LinearLayout
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:orientation=\"horizontal\">
                <TextView android:id=\"@+id/w_h3_d0\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CB;\" android:textSize=\"9sp\" android:textColor=\"#52525B\" />
                <TextView android:id=\"@+id/w_h3_d1\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h3_d2\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h3_d3\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h3_d4\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h3_d5\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CF;\" android:textSize=\"9sp\" android:textColor=\"#34D399\" />
                <TextView android:id=\"@+id/w_h3_d6\" android:layout_width=\"13dp\" android:layout_height=\"wrap_content\" android:text=\"&#x25CB;\" android:textSize=\"9sp\" android:textColor=\"#52525B\" />
            </LinearLayout>
        </LinearLayout>
        <TextView
            android:id=\"@+id/w_h3_btn\"
            android:layout_width=\"68dp\"
            android:layout_height=\"28dp\"
            android:gravity=\"center\"
            android:text=\"Mark\"
            android:textColor=\"#E4E4E7\"
            android:textSize=\"10sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_btn\" />
    </LinearLayout>

    <TextView
        android:id=\"@+id/w_hr_empty\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1\"
        android:gravity=\"center\"
        android:text=\"Tap to add your first daily habit marker\"
        android:textColor=\"#71717A\"
        android:textSize=\"12sp\"
        android:visibility=\"gone\" />
</LinearLayout>
",
  "layout/widget_focus_shield.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:id=\"@android:id/background\"
    android:layout_width=\"match_parent\"
    android:layout_height=\"match_parent\"
    android:orientation=\"vertical\"
    android:background=\"@drawable/widget_bg_dark\"
    android:padding=\"13dp\">

    <LinearLayout
        android:id=\"@+id/w_fs_header\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\"
        android:paddingBottom=\"8dp\">
        <TextView
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"21\"
            android:textColor=\"#34D399\"
            android:textSize=\"13sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"8dp\"
            android:text=\"DEEP FOCUS\"
            android:textColor=\"#C084FC\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:letterSpacing=\"0.14\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:id=\"@+id/w_fs_today\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"1h 30m · 2x\"
            android:textColor=\"#E9D5FF\"
            android:textSize=\"10sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\"
            android:paddingEnd=\"8dp\" />
        <TextView
            android:id=\"@+id/w_fs_saves\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"4 saves\"
            android:textColor=\"#34D399\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
    </LinearLayout>

    <LinearLayout
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1.1\"
        android:orientation=\"horizontal\">
        <TextView
            android:id=\"@+id/w_fs_25\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:gravity=\"center\"
            android:text=\"&#x25B6; 25m\"
            android:textColor=\"#FFFFFF\"
            android:textSize=\"13sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\"
            android:background=\"@drawable/widget_pill_purple\" />
        <TextView
            android:id=\"@+id/w_fs_45\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"6dp\"
            android:gravity=\"center\"
            android:text=\"&#x25B6; 45m\"
            android:textColor=\"#FFFFFF\"
            android:textSize=\"13sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\"
            android:background=\"@drawable/widget_pill_purple\" />
        <TextView
            android:id=\"@+id/w_fs_60\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"6dp\"
            android:gravity=\"center\"
            android:text=\"&#x25B6; 60m\"
            android:textColor=\"#FFFFFF\"
            android:textSize=\"13sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\"
            android:background=\"@drawable/widget_pill_purple\" />
    </LinearLayout>

    <LinearLayout
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"0.95\"
        android:layout_marginTop=\"7dp\"
        android:orientation=\"horizontal\">
        <TextView
            android:id=\"@+id/w_fs_shield_btn\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:gravity=\"center\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"&#x25CF; Shield ON\"
            android:textColor=\"#34D399\"
            android:textSize=\"11.5sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_emerald\" />
        <TextView
            android:id=\"@+id/w_fs_shorts_btn\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"6dp\"
            android:gravity=\"center\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"&#x2715; Shorts Blocked\"
            android:textColor=\"#FDA4AF\"
            android:textSize=\"11.5sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_rose\" />
    </LinearLayout>
</LinearLayout>
",
  "layout/widget_quick_log.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:id=\"@android:id/background\"
    android:layout_width=\"match_parent\"
    android:layout_height=\"match_parent\"
    android:orientation=\"vertical\"
    android:background=\"@drawable/widget_bg_dark\"
    android:padding=\"13dp\">

    <LinearLayout
        android:id=\"@+id/w_ql_header\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"wrap_content\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\"
        android:paddingBottom=\"7dp\">
        <TextView
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"21\"
            android:textColor=\"#34D399\"
            android:textSize=\"13sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:layout_width=\"0dp\"
            android:layout_height=\"wrap_content\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"8dp\"
            android:text=\"DAILY OUTPUT · +0.5H\"
            android:textColor=\"#38BDF8\"
            android:textSize=\"9.5sp\"
            android:textStyle=\"bold\"
            android:letterSpacing=\"0.11\"
            android:fontFamily=\"monospace\" />
        <TextView
            android:id=\"@+id/w_ql_streak\"
            android:layout_width=\"wrap_content\"
            android:layout_height=\"wrap_content\"
            android:text=\"7d\"
            android:textColor=\"#FB923C\"
            android:textSize=\"11sp\"
            android:textStyle=\"bold\"
            android:fontFamily=\"monospace\" />
    </LinearLayout>

    <LinearLayout
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1.25\"
        android:orientation=\"horizontal\">

        <LinearLayout
            android:id=\"@+id/w_ql_study_btn\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:orientation=\"vertical\"
            android:gravity=\"center\"
            android:padding=\"7dp\"
            android:background=\"@drawable/widget_tile_soft\">
            <TextView
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"STUDY +0.5\"
                android:textColor=\"#94A3B8\"
                android:textSize=\"8sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ql_study_val\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"2.5h\"
                android:textColor=\"#38BDF8\"
                android:textSize=\"15sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <ProgressBar
                android:id=\"@+id/w_ql_study_prog\"
                style=\"?android:attr/progressBarStyleHorizontal\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"4dp\"
                android:layout_marginTop=\"4dp\"
                android:max=\"100\"
                android:progress=\"83\"
                android:progressDrawable=\"@drawable/widget_prog_emerald\" />
        </LinearLayout>

        <LinearLayout
            android:id=\"@+id/w_ql_prac_btn\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"6dp\"
            android:orientation=\"vertical\"
            android:gravity=\"center\"
            android:padding=\"7dp\"
            android:background=\"@drawable/widget_tile_soft\">
            <TextView
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"PRAC +0.5\"
                android:textColor=\"#94A3B8\"
                android:textSize=\"8sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ql_prac_val\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"1.0h\"
                android:textColor=\"#C084FC\"
                android:textSize=\"15sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <ProgressBar
                android:id=\"@+id/w_ql_prac_prog\"
                style=\"?android:attr/progressBarStyleHorizontal\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"4dp\"
                android:layout_marginTop=\"4dp\"
                android:max=\"100\"
                android:progress=\"100\"
                android:progressDrawable=\"@drawable/widget_prog_violet\" />
        </LinearLayout>

        <LinearLayout
            android:id=\"@+id/w_ql_rev_btn\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"6dp\"
            android:orientation=\"vertical\"
            android:gravity=\"center\"
            android:padding=\"7dp\"
            android:background=\"@drawable/widget_tile_soft\">
            <TextView
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"REV +0.5\"
                android:textColor=\"#94A3B8\"
                android:textSize=\"8sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_ql_rev_val\"
                android:layout_width=\"wrap_content\"
                android:layout_height=\"wrap_content\"
                android:text=\"0.5h\"
                android:textColor=\"#FBBF24\"
                android:textSize=\"15sp\"
                android:textStyle=\"bold\"
                android:fontFamily=\"monospace\" />
            <ProgressBar
                android:id=\"@+id/w_ql_rev_prog\"
                style=\"?android:attr/progressBarStyleHorizontal\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"4dp\"
                android:layout_marginTop=\"4dp\"
                android:max=\"100\"
                android:progress=\"50\"
                android:progressDrawable=\"@drawable/widget_prog_amber\" />
        </LinearLayout>
    </LinearLayout>

    <LinearLayout
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"0.82\"
        android:layout_marginTop=\"7dp\"
        android:orientation=\"horizontal\">
        <TextView
            android:id=\"@+id/w_ql_ex_btn\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:gravity=\"center\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"Gym &#x2713; Done\"
            android:textColor=\"#34D399\"
            android:textSize=\"11.5sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_emerald\" />
        <TextView
            android:id=\"@+id/w_ql_wake_btn\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:layout_marginStart=\"6dp\"
            android:gravity=\"center\"
            android:maxLines=\"1\"
            android:ellipsize=\"end\"
            android:text=\"&#x2600; Wake 06:00\"
            android:textColor=\"#FDE68A\"
            android:textSize=\"11.5sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_amber\" />
    </LinearLayout>
</LinearLayout>
",
  "layout/widget_vault_oath.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:id=\"@android:id/background\"
    android:layout_width=\"match_parent\"
    android:layout_height=\"match_parent\"
    android:orientation=\"vertical\"
    android:background=\"@drawable/widget_bg_vault\"
    android:padding=\"13dp\">

    <LinearLayout
        android:id=\"@+id/w_vo_oath_body\"
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"1.15\"
        android:orientation=\"vertical\"
        android:background=\"@drawable/widget_oath_box\"
        android:paddingStart=\"11dp\"
        android:paddingEnd=\"8dp\"
        android:paddingTop=\"7dp\"
        android:paddingBottom=\"7dp\">

        <LinearLayout
            android:layout_width=\"match_parent\"
            android:layout_height=\"wrap_content\"
            android:orientation=\"horizontal\"
            android:gravity=\"center_vertical\">
            <TextView
                android:id=\"@+id/w_vo_oath_lbl\"
                android:layout_width=\"0dp\"
                android:layout_height=\"wrap_content\"
                android:layout_weight=\"1\"
                android:text=\"IRON RULE · 1/3\"
                android:textColor=\"#FDA4AF\"
                android:textSize=\"8.5sp\"
                android:textStyle=\"bold\"
                android:letterSpacing=\"0.14\"
                android:fontFamily=\"monospace\" />
            <TextView
                android:id=\"@+id/w_vo_next_btn\"
                android:layout_width=\"28dp\"
                android:layout_height=\"22dp\"
                android:gravity=\"center\"
                android:text=\"&#x21BB;\"
                android:textColor=\"#FDA4AF\"
                android:textSize=\"12sp\"
                android:textStyle=\"bold\"
                android:background=\"@drawable/widget_pill_btn\" />
        </LinearLayout>

        <TextView
            android:id=\"@+id/w_vo_oath_txt\"
            android:layout_width=\"match_parent\"
            android:layout_height=\"0dp\"
            android:layout_weight=\"1\"
            android:gravity=\"center_vertical\"
            android:layout_marginTop=\"2dp\"
            android:text=\"No phone in bed before 06:00 — finish 1 mock block first.\"
            android:textColor=\"#FFF1F2\"
            android:textSize=\"12sp\"
            android:textStyle=\"bold\"
            android:maxLines=\"2\"
            android:ellipsize=\"end\" />
    </LinearLayout>

    <LinearLayout
        android:layout_width=\"match_parent\"
        android:layout_height=\"0dp\"
        android:layout_weight=\"0.95\"
        android:layout_marginTop=\"8dp\"
        android:orientation=\"horizontal\"
        android:gravity=\"center_vertical\">

        <LinearLayout
            android:id=\"@+id/w_vo_fin_box\"
            android:layout_width=\"0dp\"
            android:layout_height=\"match_parent\"
            android:layout_weight=\"1\"
            android:orientation=\"vertical\"
            android:gravity=\"center_vertical\"
            android:paddingEnd=\"8dp\">
            <LinearLayout
                android:layout_width=\"match_parent\"
                android:layout_height=\"wrap_content\"
                android:orientation=\"horizontal\"
                android:gravity=\"center_vertical\">
                <TextView
                    android:layout_width=\"wrap_content\"
                    android:layout_height=\"wrap_content\"
                    android:text=\"VAULT \"
                    android:textColor=\"#D4AF37\"
                    android:textSize=\"8.5sp\"
                    android:textStyle=\"bold\"
                    android:letterSpacing=\"0.12\"
                    android:fontFamily=\"monospace\" />
                <TextView
                    android:id=\"@+id/w_vo_bal\"
                    android:layout_width=\"0dp\"
                    android:layout_height=\"wrap_content\"
                    android:layout_weight=\"1\"
                    android:text=\"&#x20B9;12,400\"
                    android:textColor=\"#ECFDF5\"
                    android:textSize=\"14sp\"
                    android:textStyle=\"bold\"
                    android:maxLines=\"1\"
                    android:ellipsize=\"end\"
                    android:fontFamily=\"monospace\" />
            </LinearLayout>
            <TextView
                android:id=\"@+id/w_vo_spend\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"wrap_content\"
                android:layout_marginTop=\"2dp\"
                android:text=\"Spent &#x20B9;2,100 / &#x20B9;5,000\"
                android:textColor=\"#A7F3D0\"
                android:textSize=\"9.5sp\"
                android:maxLines=\"1\"
                android:ellipsize=\"end\"
                android:fontFamily=\"monospace\" />
            <ProgressBar
                android:id=\"@+id/w_vo_budget_prog\"
                style=\"?android:attr/progressBarStyleHorizontal\"
                android:layout_width=\"match_parent\"
                android:layout_height=\"4dp\"
                android:layout_marginTop=\"4dp\"
                android:max=\"100\"
                android:progress=\"42\"
                android:progressDrawable=\"@drawable/widget_prog_gold\" />
        </LinearLayout>

        <TextView
            android:id=\"@+id/w_vo_exp_btn\"
            android:layout_width=\"88dp\"
            android:layout_height=\"42dp\"
            android:gravity=\"center\"
            android:text=\"- Expense\"
            android:textColor=\"#FFFFFF\"
            android:textSize=\"11.5sp\"
            android:textStyle=\"bold\"
            android:background=\"@drawable/widget_pill_rose_solid\" />
    </LinearLayout>
</LinearLayout>
",
  "xml/widget_north_star_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:minWidth=\"260dp\"
    android:minHeight=\"134dp\"
    android:targetCellWidth=\"4\"
    android:targetCellHeight=\"2\"
    android:minResizeWidth=\"200dp\"
    android:minResizeHeight=\"118dp\"
    android:resizeMode=\"horizontal|vertical\"
    android:updatePeriodMillis=\"1800000\"
    android:initialLayout=\"@layout/widget_north_star\"
    android:previewLayout=\"@layout/widget_north_star\"
    android:widgetCategory=\"home_screen\" />
",
  "xml/widget_plan_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:minWidth=\"260dp\"
    android:minHeight=\"196dp\"
    android:targetCellWidth=\"4\"
    android:targetCellHeight=\"3\"
    android:minResizeWidth=\"200dp\"
    android:minResizeHeight=\"140dp\"
    android:resizeMode=\"horizontal|vertical\"
    android:updatePeriodMillis=\"1800000\"
    android:initialLayout=\"@layout/widget_plan\"
    android:previewLayout=\"@layout/widget_plan\"
    android:widgetCategory=\"home_screen\" />
",
  "xml/widget_habit_radar_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:minWidth=\"260dp\"
    android:minHeight=\"134dp\"
    android:targetCellWidth=\"4\"
    android:targetCellHeight=\"2\"
    android:minResizeWidth=\"200dp\"
    android:minResizeHeight=\"118dp\"
    android:resizeMode=\"horizontal|vertical\"
    android:updatePeriodMillis=\"1800000\"
    android:initialLayout=\"@layout/widget_habit_radar\"
    android:previewLayout=\"@layout/widget_habit_radar\"
    android:widgetCategory=\"home_screen\" />
",
  "xml/widget_focus_shield_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:minWidth=\"260dp\"
    android:minHeight=\"116dp\"
    android:targetCellWidth=\"4\"
    android:targetCellHeight=\"2\"
    android:minResizeWidth=\"200dp\"
    android:minResizeHeight=\"104dp\"
    android:resizeMode=\"horizontal|vertical\"
    android:updatePeriodMillis=\"1800000\"
    android:initialLayout=\"@layout/widget_focus_shield\"
    android:previewLayout=\"@layout/widget_focus_shield\"
    android:widgetCategory=\"home_screen\" />
",
  "xml/widget_quick_log_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:minWidth=\"260dp\"
    android:minHeight=\"126dp\"
    android:targetCellWidth=\"4\"
    android:targetCellHeight=\"2\"
    android:minResizeWidth=\"210dp\"
    android:minResizeHeight=\"110dp\"
    android:resizeMode=\"horizontal|vertical\"
    android:updatePeriodMillis=\"1800000\"
    android:initialLayout=\"@layout/widget_quick_log\"
    android:previewLayout=\"@layout/widget_quick_log\"
    android:widgetCategory=\"home_screen\" />
",
  "xml/widget_vault_oath_info.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>
<appwidget-provider xmlns:android=\"http://schemas.android.com/apk/res/android\"
    android:minWidth=\"260dp\"
    android:minHeight=\"126dp\"
    android:targetCellWidth=\"4\"
    android:targetCellHeight=\"2\"
    android:minResizeWidth=\"200dp\"
    android:minResizeHeight=\"112dp\"
    android:resizeMode=\"horizontal|vertical\"
    android:updatePeriodMillis=\"1800000\"
    android:initialLayout=\"@layout/widget_vault_oath\"
    android:previewLayout=\"@layout/widget_vault_oath\"
    android:widgetCategory=\"home_screen\" />
"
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

// 2b. Generate 6 Life-OS Home Screen Widget Java providers + Helper (package-matched)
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

// 5. Patch AndroidManifest.xml (Permissions, Queries, AccessibilityService & 6 Widget Receivers)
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

const widgetDefs = [
  {
    cls: '.NorthStarWidgetProvider',
    label: '21 · North Star',
    info: '@xml/widget_north_star_info',
    actions: []
  },
  {
    cls: '.PlanWidgetProvider',
    label: '21 · Daily Mission',
    info: '@xml/widget_plan_info',
    actions: [pkgName + '.WIDGET_TOGGLE_PRIO', pkgName + '.WIDGET_TOGGLE_TASK']
  },
  {
    cls: '.HabitRadarWidgetProvider',
    label: '21 · Habit Radar',
    info: '@xml/widget_habit_radar_info',
    actions: [pkgName + '.WIDGET_TOGGLE_HABIT']
  },
  {
    cls: '.FocusShieldWidgetProvider',
    label: '21 · Deep Focus',
    info: '@xml/widget_focus_shield_info',
    actions: [pkgName + '.WIDGET_TOGGLE_SHIELD', pkgName + '.WIDGET_TOGGLE_SHORTS']
  },
  {
    cls: '.QuickLogWidgetProvider',
    label: '21 · Output Logger',
    info: '@xml/widget_quick_log_info',
    actions: [
      pkgName + '.WIDGET_ADD_STUDY',
      pkgName + '.WIDGET_ADD_PRACTICE',
      pkgName + '.WIDGET_ADD_REVISION',
      pkgName + '.WIDGET_TOGGLE_EXERCISE',
      pkgName + '.WIDGET_LOG_WAKE'
    ]
  },
  {
    cls: '.VaultOathWidgetProvider',
    label: '21 · Oath &amp; Vault',
    info: '@xml/widget_vault_oath_info',
    actions: [pkgName + '.WIDGET_NEXT_OATH']
  }
];

let receiversXml = '';
for (const wd of widgetDefs) {
  if (manifest.includes('android:name="' + wd.cls + '"')) continue;
  const actLines = ['                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />'];
  for (const a of wd.actions) {
    actLines.push('                <action android:name="' + a + '" />');
  }
  receiversXml += [
    '',
    '        <receiver',
    '            android:name="' + wd.cls + '"',
    '            android:label="' + wd.label + '"',
    '            android:exported="true">',
    '            <intent-filter>',
    actLines.join('\n'),
    '            </intent-filter>',
    '            <meta-data',
    '                android:name="android.appwidget.provider"',
    '                android:resource="' + wd.info + '" />',
    '        </receiver>'
  ].join('\n') + '\n';
}
if (receiversXml) {
  manifest = manifest.replace('</application>', receiversXml + '    </application>');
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

console.log('[AppBlocker] Done — Zero-Lockout App Shield, Shorts Blocker & 6 Life-OS Widgets v1.3.23 injected!');

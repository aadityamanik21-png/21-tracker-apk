package com.strict21.tracker;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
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
 * 21 — Native App Blocker & YouTube Shorts Shield (v1.3.22).
 *
 * Fixes in v1.3.22 (fixing premature dismiss-to-Home on touch):
 * 1. REMOVED 1.5s AUTO-HIDE OVER LAUNCHER: Previously `overlayPinnedHomeUntilMs = now + 1500ms`
 *    caused the shield to vanish onto the Home screen after 1.5s or on touch because we kick the
 *    blocked app to Home behind the shield. Now `overlayActiveOnHome` keeps the shield rock-solid
 *    until you tap a button (Back to 21 / Go Home / X), lock the screen, or open a real system panel.
 * 2. FIXED STATUSBAR FALSE-DISMISS: `isSystemCriticalDialog()` now runs ONLY on
 *    `TYPE_WINDOW_STATE_CHANGED` (never background `TYPE_WINDOW_CONTENT_CHANGED` status bar ticks)
 *    and ignores generic StatusBar clock/icon updates.
 * 3. FIXED "BACK TO 21" ON ANDROID 14-16 & COLOROS: Keeps the visible overlay window attached for
 *    up to 220ms while explicit `MainActivity.class` launches (immediately detached when 21 resumes,
 *    with unconditional 220ms cleanup) so Android BAL always permits bringing 21 to the foreground.
 * 4. CONSUMES BACKGROUND TOUCHES: `root.setOnTouchListener((v, ev) -> true)` absorbs stray taps on
 *    empty space while keeping all pinned buttons responsive outside `ScrollView`.
 */
public class AppBlockerService extends AccessibilityService {
    public static final String SERVICE_VERSION = "1.3.55";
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
            {"App Block is ON", "Work on yourself.", "Every moment of focus compounds into your future."},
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
            {"Stay Unbreakable", "Finish what you started.", "The reward feels ten times better after the work is done."},
            {"Impulse Intercepted", "Your thumb moved before your brain did.", "Good catch. Close it and reclaim your momentum."},
            {"Zero Cheap Escapes", "Boredom is the doorway to deep focus.", "Sit with the work for 2 minutes and watch flow kick in."},
            {"Remember Your Why", "You didn't come this far to only come this far.", "One focused hour today saves ten regrets next month."},
            {"Outwork Yesterday", "Someone with the same goal is working right now.", "Don't hand away your edge to an algorithm."},
            {"Time Is Non-Refundable", "You can't earn back a wasted afternoon.", "Spend the next 30 minutes on something that lasts."},
            {"Silent Execution", "Talk less. Scroll less. Execute more.", "Let your daily alignment score do the talking."},
            {"Own Your Attention", "Billion-dollar algorithms want your focus.", "Keep it for yourself — you need it more than they do."},
            {"High-Stakes Mode", "This hour decides your trajectory.", "Treat your schedule like a contract with yourself."},
            {"Beat the Drift", "A 2-minute check always turns into 40.", "Cut it off at second zero and stay in control."},
            {"Earn Your Rest", "Rest hits different when the mission is done.", "Finish your targets first, then enjoy guilt-free downtime."},
            {"Locked On", "Hard choices now, easy life later.", "Easy scrolling now, hard regrets later. Choose wisely."},
            {"Mental Clarity", "Your brain is already loaded for work.", "One scroll resets 23 minutes of deep concentration."},
            {"Keep Your Word", "Self-trust is built in quiet moments like this.", "Walk away now and prove you mean what you say."},
            {"No Half Measures", "Either you run your phone or it runs you.", "Put the screen to work for your future, not against it."},
            {"Compound Effect", "1% sharper every day beats 0% every time.", "Stack another clean win right now."},
            {"Protect the Streak", "Don't trade a proud night for a numb 10 minutes.", "Head back and close out today's priority."},
            {"Deep Work Only", "Shallow taps destroy deep thinking.", "Give your toughest problem 25 uninterrupted minutes."},
            {"Stay Dangerous", "Discipline is doing it even when you don't feel like it.", "Mood follows action — take the first step now."},
            {"Zero Regrets Tonight", "Imagine 10 PM tonight looking at your log.", "Make sure you like the numbers you see."},
            {"Check Your Alignment", "Vision vs Reality is decided right here.", "Close the gap between who you are and who you want to be."},
            {"Brain Fog Blocked", "Endless feeds drain energy without resting you.", "Drink water, breathe, and step back into focus."},
            {"Champion's Reflex", "Saying no to distractions IS the training.", "Every blocked tap rewires your brain for mastery."},
            {"No Detours", "The shortcut to finishing is not stopping.", "Stay in the lane until the timer hits zero."},
            {"Focus Is Superpower", "Rare focus creates rare results.", "Protect yours like your future depends on it."},
            {"Step Away From Noise", "Nothing urgent is hiding in that feed.", "Your real priorities are waiting right inside 21."},
            {"Iron Discipline", "Urges peak in 90 seconds and fade.", "Outlast this wave and stay undefeated."},
            {"Master Yourself", "Conquer the small impulses and big goals follow.", "Turn back to the desk and dominate the block."},
            {"Real Progress Only", "Likes and feeds fade in seconds.", "Skills and results stay with you forever."},
            {"Refuse Average", "Most people give in on the first tap.", "You are not most people. Back to work."},
            {"Reset & Refocus", "Drop the guilt, keep the standard.", "Open your study block and win the next 25 minutes."},
            {"Stay Cold. Stay Focused.", "Emotion says scroll. Logic says build.", "Follow the plan you wrote when your head was clear."},
            {"Next Level Requires This", "You can't keep old habits and reach new heights.", "Leave the distraction behind right now."},
            {"Guard the Morning", "Win the block, win the day.", "Protect your peak hours from mindless noise."},
            {"Unbothered. Unstoppable.", "Every distraction you ignore makes you sharper.", "Return to 21 and finish your mission."},
            {"No Free Dopamine", "Make your brain earn its reward through work.", "Finish one hard task first."},
            {"Be Harder to Distract", "Your attention is your most valuable asset.", "Stop spending it where it pays zero return."},
            {"Eyes Up", "Big goals demand strict boundaries.", "This boundary is working for you — respect it."},
            {"Back in Command", "You built this shield to protect your best self.", "Step back into flow and finish strong."}
    };

    private static final String[][] SHORTS_BLOCK_MESSAGES = new String[][]{
            {"Shorts Blocked", "Work on yourself.", "Long-form lectures & search stay completely open."},
            {"Escape the Loop", "One Short turns into forty.", "Protect your attention span and watch with intention."},
            {"No Mindless Swiping", "Stay in control of your screen.", "Regular YouTube videos remain available when you need them."},
            {"Attention Protected", "Beat the algorithm today.", "Don't let 30-second clips steal 30 minutes of your day."},
            {"Stay Intentional", "Watch what you came for.", "Endless vertical feeds are paused so you stay sharp."},
            {"Guard Your Focus", "Your time is worth more than a feed.", "Head back to long-form learning or return to 21."},
            {"Impulse Caught", "Nice catch — stay locked in.", "You're one tap away from getting back to real progress."},
            {"Deep Focus Only", "Short clips drain long focus.", "Step away from Shorts and keep your momentum."},
            {"Dopamine Trap Dodged", "Vertical feeds are built to hijack your brain.", "Search what you actually need — skip the slot machine."},
            {"Attention Span Saved", "You won't remember a single Short tomorrow.", "Keep your memory clean for real study and work."},
            {"No Endless Scroll", "There is no bottom to the Shorts feed.", "Exit now and keep your mental energy intact."},
            {"Lectures Stay Open", "Learning is welcome. Brain-rot is blocked.", "Go back to full-length videos or return to 21."},
            {"Break the Swipe", "Every swipe costs focus you need later.", "You just saved yourself 25 minutes."},
            {"Stay Above the Feed", "Consumers swipe. Builders create.", "Close the loop and get back on target."},
            {"30 Seconds? Never.", "Nobody ever watches just one Short.", "Shut it down before the hour disappears."},
            {"Keep Your Edge", "Deep reading & problem solving need a calm brain.", "Don't fry your dopamine receptors mid-day."},
            {"Shield Held", "YouTube Shorts blocked cleanly.", "Your focus streak stays untouched."},
            {"Not Today, Algorithm", "You decide what enters your mind.", "Back to intentional watching or deep work."},
            {"Mental Noise Blocked", "Fast clips create restless focus.", "Stay calm, stay deep, stay dangerous."},
            {"Win This Minute", "Small victories build unstoppable discipline.", "Step back to your main mission."},
            {"Zero Brain Fog", "Your focus is too sharp to waste on random clips.", "Return to what moves the needle."},
            {"Reel Loop Broken", "Another 20 minutes saved for your real goals.", "Keep moving forward."},
            {"Stay Locked", "Your future self just thanked you.", "Back to lectures or back to 21."},
            {"Intentional Only", "Use YouTube as a tool, not a trap.", "Search with purpose — never swipe blindly."},
            {"Focus Preserved", "Quick clips shatter flow state.", "Stay in control of your next hour."},
            {"Clean Exit", "Impulse intercepted before it took root.", "Return to 21 and log a real win."}
    };

    private static volatile AppBlockerService instance = null;
    private static volatile boolean hostAppInForeground = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private WindowManager windowManager;
    private PowerManager powerManager;
    private KeyguardManager keyguardManager;

    // Track EVERY overlay View ever added so zero views can ever be orphaned in WindowManager
    private final Set<View> attachedOverlays = new HashSet<>();
    private View overlayView = null;
    private String overlayPkg = "";
    private boolean overlayIsShorts = false;
    private boolean overlayActiveOnHome = false;
    private long overlayShownAtMs = 0L;
    private long overlayGeneration = 0L;
    private final List<Integer> appMsgDeck = new ArrayList<>();
    private final List<Integer> shortsMsgDeck = new ArrayList<>();

    // Deterministic dismiss & relaunch state machine
    private volatile String dismissGracePkg = "";
    private volatile long dismissGraceUntilMs = 0L;
    private volatile long globalDismissCooldownUntilMs = 0L;
    private volatile long lastDismissAtMs = 0L;
    private volatile boolean leftDismissedPkg = false;
    private volatile long boostWatchdogUntilMs = 0L;
    private volatile long systemDialogPauseUntilMs = 0L;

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
    private final Map<String, String> appLabelCache = new HashMap<>();
    private ObjectAnimator activeGlowAnim = null;
    private int lastGlowIdx = -1;
    private int activeGlowColorIdx = 0;
    private String lastOverlayHeadline = "";
    private String lastOverlayAccent = "";
    private String lastOverlayAppLabel = "";
    private String lastOverlayQuote = "";
    private String lastOverlayPillTag = "";
    private static final int[][] GLOW_PALETTES = new int[][]{
            // {neonMain, neonSoft, glowOuter, glowInner, btnStart, btnEnd}
            {Color.parseColor("#A855F7"), Color.parseColor("#E9D5FF"), Color.parseColor("#4DA855F7"), Color.parseColor("#99A855F7"), Color.parseColor("#9333EA"), Color.parseColor("#6D28D9")}, // Electric Violet
            {Color.parseColor("#22D3EE"), Color.parseColor("#CFFAFE"), Color.parseColor("#4D22D3EE"), Color.parseColor("#9922D3EE"), Color.parseColor("#0891B2"), Color.parseColor("#0E7490")}, // Cyber Cyan
            {Color.parseColor("#34D399"), Color.parseColor("#D1FAE5"), Color.parseColor("#4D34D399"), Color.parseColor("#9934D399"), Color.parseColor("#059669"), Color.parseColor("#047857")}, // Neon Emerald
            {Color.parseColor("#FB7185"), Color.parseColor("#FFE4E6"), Color.parseColor("#4DFB7185"), Color.parseColor("#99FB7185"), Color.parseColor("#E11D48"), Color.parseColor("#BE123C")}, // Crimson Plasma
            {Color.parseColor("#FBBF24"), Color.parseColor("#FEF3C7"), Color.parseColor("#4DFBBF24"), Color.parseColor("#99FBBF24"), Color.parseColor("#D97706"), Color.parseColor("#B45309")}, // Solar Amber
            {Color.parseColor("#F472B6"), Color.parseColor("#FCE7F3"), Color.parseColor("#4DF472B6"), Color.parseColor("#99F472B6"), Color.parseColor("#DB2777"), Color.parseColor("#BE185D")}, // Hot Magenta
            {Color.parseColor("#60A5FA"), Color.parseColor("#DBEAFE"), Color.parseColor("#4D60A5FA"), Color.parseColor("#9960A5FA"), Color.parseColor("#2563EB"), Color.parseColor("#1D4ED8")}, // Electric Blue
            {Color.parseColor("#A3E635"), Color.parseColor("#ECFCCB"), Color.parseColor("#4DA3E635"), Color.parseColor("#99A3E635"), Color.parseColor("#65A30D"), Color.parseColor("#4D7C0F")}  // Acid Lime
    };

    private int pickNextGlowIdx() {
        int next = random.nextInt(GLOW_PALETTES.length);
        if (next == lastGlowIdx) next = (next + 1 + random.nextInt(GLOW_PALETTES.length - 1)) % GLOW_PALETTES.length;
        lastGlowIdx = next;
        return next;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Instantly adapt the pitch-black blocker overlay when phone rotates between Portrait & Horizontal!
        if (hasAnyOverlay() && overlayPkg != null && !overlayPkg.isEmpty()) {
            final String p = overlayPkg;
            final boolean sh = overlayIsShorts;
            final String tag = lastOverlayPillTag;
            final String hl = lastOverlayHeadline;
            final String ac = lastOverlayAccent;
            final String al = lastOverlayAppLabel;
            final String qt = lastOverlayQuote;
            final int gIdx = activeGlowColorIdx;
            runOnMain(() -> {
                if (hasAnyOverlay() && p.equals(overlayPkg)) {
                    showFullscreenBlockShieldInternal(p, tag, hl, ac, al, qt, sh, gIdx);
                }
            });
        }
    }

    private boolean receiversRegistered = false;
    private final BroadcastReceiver systemStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                stopWatchdog();
                clearDismissGrace();
                hideAllOverlays();
                FocusScheduleOverlay.dismiss(context);
            } else if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                clearDismissGrace();
                systemDialogPauseUntilMs = 0L;
                boostWatchdogUntilMs = System.currentTimeMillis() + 4500L;
                reloadConfigIfNeeded(false);
                checkDueFocusSchedulesNow();
                if (needsWatchdogMonitoring() && !isDeviceLocked()) {
                    scheduleWatchdog();
                    mainHandler.postDelayed(() -> {
                        if (isScreenInteractive() && !isDeviceLocked()) {
                            evaluateCurrentForegroundState(null, true);
                        }
                    }, 350L);
                }
            }
        }
    };

    private final BroadcastReceiver packageChangeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            clearDismissGrace();
            boostWatchdogUntilMs = System.currentTimeMillis() + 4000L;
            reloadConfigIfNeeded(true);
            if (needsWatchdogMonitoring() && isScreenInteractive() && !isDeviceLocked()) {
                scheduleWatchdog();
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
                    hideAllOverlays();
                    return;
                }
                reloadConfigIfNeeded(false);
                checkDueFocusSchedulesNow();
                if (!shouldRunWatchdog()) return;
                evaluateCurrentForegroundState(null, false);
                if (shouldRunWatchdog()) {
                    scheduleWatchdog();
                }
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

    public static boolean isHostAppInForeground() {
        return hostAppInForeground;
    }

    public static void setHostAppInForeground(final boolean inForeground) {
        hostAppInForeground = inForeground;
        AppBlockerService svc = instance;
        if (svc != null) {
            if (inForeground) {
                svc.runOnMain(() -> {
                    svc.stopWatchdog();
                    if (!TEST_PREVIEW_PKG.equals(svc.overlayPkg)) {
                        svc.hideAllOverlays();
                    }
                });
            } else {
                svc.boostWatchdogUntilMs = System.currentTimeMillis() + 4000L;
                svc.runOnMain(() -> {
                    svc.reloadConfigIfNeeded(false);
                    if (svc.needsWatchdogMonitoring() && svc.isScreenInteractive() && !svc.isDeviceLocked()) {
                        svc.scheduleWatchdog();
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
            svc.boostWatchdogUntilMs = System.currentTimeMillis() + 4000L;
            svc.runOnMain(() -> {
                BlockerControlReceiver.updateControlPanel(svc);
                if (svc.needsWatchdogMonitoring()) {
                    svc.scheduleWatchdog();
                    if (!svc.isDeviceLocked() && !hostAppInForeground) {
                        svc.evaluateCurrentForegroundState(null, true);
                    }
                } else if (!TEST_PREVIEW_PKG.equals(svc.overlayPkg)) {
                    svc.hideAllOverlays();
                }
            });
        }
    }

    private void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            mainHandler.post(r);
        }
    }

    private void clearDismissGrace() {
        dismissGracePkg = "";
        dismissGraceUntilMs = 0L;
        leftDismissedPkg = false;
    }

    private void resetThrottleState() {
        clearDismissGrace();
        globalDismissCooldownUntilMs = 0L;
        systemDialogPauseUntilMs = 0L;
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
        boostWatchdogUntilMs = System.currentTimeMillis() + 4500L;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        keyguardManager = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        buildSafeSystemAllowlist();
        registerSafeReceivers();
        reloadConfigIfNeeded(true);
        BlockerControlReceiver.updateControlPanel(this);
        if (needsWatchdogMonitoring() && isScreenInteractive() && !isDeviceLocked()) {
            scheduleWatchdog();
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        hostAppInForeground = false;
        clearDismissGrace();
        boostWatchdogUntilMs = System.currentTimeMillis() + 6000L;
        reloadConfigIfNeeded(true);
        if (!TEST_PREVIEW_PKG.equals(overlayPkg)) {
            hideAllOverlays();
        }
        if (needsWatchdogMonitoring() && isScreenInteractive() && !isDeviceLocked()) {
            scheduleWatchdog();
        }
    }

    @Override
    public void onDestroy() {
        unregisterSafeReceivers();
        stopWatchdog();
        hideAllOverlays();
        BlockerControlReceiver.cancelControlPanel(this);
        hostAppInForeground = false;
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        stopWatchdog();
        hideAllOverlays();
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

    private boolean shouldRunWatchdog() {
        if (!isScreenInteractive() || isDeviceLocked()) return false;
        if (hostAppInForeground && !hasAnyOverlay()) return false;
        long now = System.currentTimeMillis();
        if (hasAnyOverlay() && !TEST_PREVIEW_PKG.equals(overlayPkg) && !overlayActiveOnHome) return true;
        if (now < boostWatchdogUntilMs && needsWatchdogMonitoring()) return true;
        if (!dailyLimitsMin.isEmpty()) return true;
        if (cachedCfg.optBoolean("scheduleEnabled", false) && !blockedPkgs.isEmpty()) return true;
        if (hasUpcomingFocusSchedule()) return true;
        return false;
    }

    private void scheduleWatchdog() {
        if (watchdogScheduled) return;
        watchdogScheduled = true;
        long now = System.currentTimeMillis();
        long intervalMs = (now < boostWatchdogUntilMs) ? 220L : (hasAnyOverlay() ? 1400L : 2600L);
        if (intervalMs >= 2600L && !needsWatchdogMonitoring() && hasUpcomingFocusSchedule()) {
            intervalMs = 15000L;
        }
        mainHandler.postDelayed(watchdogRunnable, intervalMs);
    }

    private long lastFocusSchedCheckMs = 0L;

    private boolean hasUpcomingFocusSchedule() {
        try {
            String raw = Widget21Helper.sp(this).getString(CalendarReminderManager.KEY_REMINDERS_JSON, "");
            return raw != null && raw.contains("\"focus_schedule\"");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Dual-Engine Backup Trigger: If OEM battery/ColorOS delayed or dropped an AlarmManager broadcast
     * while 21 was closed, our persistent AccessibilityService fires the Focus Schedule popup directly!
     */
    private void checkDueFocusSchedulesNow() {
        long now = System.currentTimeMillis();
        if (now - lastFocusSchedCheckMs < 4000L) return;
        lastFocusSchedCheckMs = now;
        try {
            CalendarReminderManager.fireDueFocusSchedulesIfMissed(this, now);
        } catch (Throwable ignored) {}
    }

    private boolean isSupportedBrowser(String pkg) {
        return "com.android.chrome".equals(pkg)
                || "com.brave.browser".equals(pkg)
                || "com.microsoft.emmx".equals(pkg);
    }

    private void stopWatchdog() {
        watchdogScheduled = false;
        mainHandler.removeCallbacks(watchdogRunnable);
    }

    private boolean hasAnyOverlay() {
        return overlayView != null || !attachedOverlays.isEmpty();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private String[] nextShieldMessage(boolean isShortsMode) {
        String[][] pool = isShortsMode ? SHORTS_BLOCK_MESSAGES : APP_BLOCK_MESSAGES;
        List<Integer> deck = isShortsMode ? shortsMsgDeck : appMsgDeck;
        if (deck.isEmpty()) {
            for (int i = 0; i < pool.length; i++) deck.add(i);
            for (int i = deck.size() - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int tmp = deck.get(i);
                deck.set(i, deck.get(j));
                deck.set(j, tmp);
            }
        }
        int idx = deck.remove(deck.size() - 1);
        return pool[Math.max(0, Math.min(pool.length - 1, idx))];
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
        safeSystemPkgs.add("android");
        safeSystemPkgs.add("com.android.settings");
        safeSystemPkgs.add("com.android.systemui");
        safeSystemPkgs.add("com.android.phone");
        safeSystemPkgs.add("com.android.incallui");
        safeSystemPkgs.add("com.android.dialer");
        safeSystemPkgs.add("com.google.android.dialer");
        safeSystemPkgs.add("com.android.contacts");
        safeSystemPkgs.add("com.google.android.contacts");
        safeSystemPkgs.add("com.android.emergency");
        safeSystemPkgs.add("com.android.packageinstaller");
        safeSystemPkgs.add("com.google.android.packageinstaller");
        safeSystemPkgs.add("com.android.permissioncontroller");
        safeSystemPkgs.add("com.google.android.permissioncontroller");
        // ColorOS / Realme UI system safety packages
        safeSystemPkgs.add("com.oplus.launcher");
        safeSystemPkgs.add("com.android.launcher");
        safeSystemPkgs.add("com.coloros.recents");
        safeSystemPkgs.add("com.oplus.gesture");
        safeSystemPkgs.add("com.oplus.screenshot");
        safeSystemPkgs.add("com.oplus.safecenter");
        safeSystemPkgs.add("com.oplus.powermonitor");
        safeSystemPkgs.add("com.google.android.apps.nexuslauncher");
        launcherPkgs.add("com.oplus.launcher");
        launcherPkgs.add("com.android.launcher");
        launcherPkgs.add("com.coloros.recents");
        launcherPkgs.add("com.google.android.apps.nexuslauncher");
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
                || "android".equals(pkg)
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
     * Only matches genuine user-opened system overlays (Power menu, Notification Shade, Keyguard,
     * Recents, Volume) — NEVER routine StatusBar clock/battery/icon content updates!
     */
    private boolean isSystemCriticalDialog(String pkg, String cls) {
        if (pkg == null) return false;
        boolean isSys = "com.android.systemui".equals(pkg) || "android".equals(pkg)
                || pkg.contains("power") || pkg.contains("shutdown");
        if (!isSys) return false;
        String c = cls != null ? cls.toLowerCase(Locale.US) : "";
        return c.contains("globalactions")
                || c.contains("power")
                || c.contains("shutdown")
                || c.contains("reboot")
                || c.contains("restart")
                || c.contains("keyguard")
                || c.contains("notificationshade")
                || c.contains("shadewindow")
                || c.contains("quicksettings")
                || c.contains("recents")
                || c.contains("overview")
                || c.contains("volumedialog");
    }

    /**
     * Returns ONLY the top-most active/focused full-sized application package.
     * Never grabs hidden, closing, or background windows.
     */
    private String getTopActiveApplicationPackage() {
        String activeRoot = getActiveRootPackage();
        if (!activeRoot.isEmpty() && !isKeyboardOrTransientPkg(activeRoot)) {
            return activeRoot;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return "";
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows == null || windows.isEmpty()) return "";
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int minW = (int) (dm.widthPixels * 0.45f);
            int minH = (int) (dm.heightPixels * 0.25f);
            Rect bounds = new Rect();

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
                if (w == null || w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                w.getBoundsInScreen(bounds);
                if (bounds.width() < minW || bounds.height() < minH) continue;
                AccessibilityNodeInfo root = null;
                try {
                    root = w.getRoot();
                    if (root != null && root.getPackageName() != null) {
                        String p = root.getPackageName().toString();
                        if (!p.isEmpty() && !isKeyboardOrTransientPkg(p)) {
                            return p;
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    safeRecycle(root);
                }
            }
        } catch (Throwable ignored) {}
        return "";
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
     * Strictly-guarded fallback for fullscreen OpenGL games that temporarily emit ZERO
     * Accessibility windows during cold start.
     */
    private String getStrictColdStartUsagePkg(long now) {
        if (now < globalDismissCooldownUntilMs) return "";
        try {
            UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return "";
            long windowStart = Math.max(now - 3_000L, lastDismissAtMs + 800L);
            if (windowStart >= now) return "";
            UsageEvents events = usm.queryEvents(windowStart, now);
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
            if (!latestResumed.isEmpty()
                    && !pausedAfter.contains(latestResumed)
                    && !safeSystemPkgs.contains(latestResumed)
                    && !launcherPkgs.contains(latestResumed)) {
                return latestResumed;
            }
        } catch (Throwable ignored) {}
        return "";
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;

        int evType = event.getEventType();
        String evPkg = event.getPackageName() != null ? event.getPackageName().toString() : "";
        String evCls = event.getClassName() != null ? event.getClassName().toString() : "";
        long now = System.currentTimeMillis();

        // 1. ABSOLUTE SAFETY: Immediately hide ALL overlays ONLY when a genuine system window opens
        // (Power Menu, Shutdown, Notification Shade, Keyguard, Recents) — NEVER on silent content ticks!
        if (evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isSystemCriticalDialog(evPkg, evCls)) {
            if (hasAnyOverlay() && !TEST_PREVIEW_PKG.equals(overlayPkg)) {
                hideAllOverlays();
            }
            String lowerCls = evCls.toLowerCase(Locale.US);
            if (lowerCls.contains("globalactions") || lowerCls.contains("power") || lowerCls.contains("shutdown") || lowerCls.contains("reboot")) {
                systemDialogPauseUntilMs = now + 6000L;
            } else {
                systemDialogPauseUntilMs = now + 1800L;
            }
            if (lowerCls.contains("recents") || lowerCls.contains("overview")) {
                leftDismissedPkg = true;
                boostWatchdogUntilMs = now + 4000L;
            }
            return;
        }

        boolean isWindowSwitch = (evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || evType == AccessibilityEvent.TYPE_WINDOWS_CHANGED);

        // 2. FAST-PATH PERFORMANCE FILTER: Skip high-frequency scroll/content events for non-YouTube/non-browser apps
        if (!isWindowSwitch) {
            if (!YT_PKG.equals(evPkg) && !isSupportedBrowser(evPkg)) {
                return;
            }
            if (now - lastShortsCheckMs < 320L) {
                return;
            }
        }

        reloadConfigIfNeeded(false);

        if (isDeviceLocked()) {
            if (hasAnyOverlay() && !TEST_PREVIEW_PKG.equals(overlayPkg)) hideAllOverlays();
            return;
        }

        if (TEST_PREVIEW_PKG.equals(overlayPkg) && hasAnyOverlay()) {
            return;
        }

        // Ignore our own overlay window events; if MainActivity opens, hide any active block shield
        if (evPkg.equals(getPackageName())) {
            boolean isMainActivityEvent = evCls.contains("MainActivity") || evCls.contains("BridgeActivity");
            if (isMainActivityEvent) {
                leftDismissedPkg = true;
                if (hasAnyOverlay() && !TEST_PREVIEW_PKG.equals(overlayPkg)) {
                    hideAllOverlays();
                }
            }
            return;
        }

        // Home screen / Launcher behind our intentional App Shield: KEEP the shield visible until user taps a button!
        if (launcherPkgs.contains(evPkg)) {
            leftDismissedPkg = true;
            if (hasAnyOverlay() && !TEST_PREVIEW_PKG.equals(overlayPkg) && !overlayActiveOnHome) {
                hideAllOverlays();
            }
            return;
        }

        if (!evPkg.isEmpty() && isKeyboardOrTransientPkg(evPkg)) {
            return;
        }

        if (isWindowSwitch && !evPkg.isEmpty()) {
            if (!safeSystemPkgs.contains(evPkg)) {
                systemDialogPauseUntilMs = 0L;
            }
            boostWatchdogUntilMs = now + 3500L;
        }

        evaluateCurrentForegroundState(event, isWindowSwitch);

        checkDueFocusSchedulesNow();
        if (shouldRunWatchdog()) {
            scheduleWatchdog();
        }
    }

    private void evaluateCurrentForegroundState(AccessibilityEvent event, boolean isWindowSwitch) {
        long now = System.currentTimeMillis();

        if (TEST_PREVIEW_PKG.equals(overlayPkg) && hasAnyOverlay()) {
            return;
        }

        if (isDeviceLocked() || now < systemDialogPauseUntilMs) {
            if (hasAnyOverlay()) hideAllOverlays();
            return;
        }

        // Never re-show a shield while a user dismiss transition is settling
        if (now < globalDismissCooldownUntilMs) {
            return;
        }

        String evPkg = (event != null && event.getPackageName() != null) ? event.getPackageName().toString() : "";
        String topPkg = "";

        // ZERO-LATENCY INSTANT FAST-PATH (v1.3.54):
        // On TYPE_WINDOW_STATE_CHANGED, Android delivers `evPkg` immediately while the old Launcher window
        // is still fading out for 300-600ms. If `evPkg` is a blocked app, intercept INSTANTLY (<30ms)
        // without waiting on `getRootInActiveWindow()` / `getWindows()` IPC!
        if (isWindowSwitch
                && !evPkg.isEmpty()
                && !safeSystemPkgs.contains(evPkg)
                && !launcherPkgs.contains(evPkg)
                && !isKeyboardOrTransientPkg(evPkg)
                && getBlockReasonForPackage(evPkg, now) != null) {
            topPkg = evPkg;
        } else {
            topPkg = getTopActiveApplicationPackage();
        }

        // Launcher is behind our overlay: if shield is intentionally open over Home, KEEP it up!
        if (!topPkg.isEmpty() && launcherPkgs.contains(topPkg)) {
            leftDismissedPkg = true;
            if (hasAnyOverlay() && !overlayActiveOnHome) {
                hideAllOverlays();
            }
            return;
        }

        // Non-launcher safe system app (Settings, Phone call, 21, etc.): NEVER block and immediately hide any shield!
        if (!topPkg.isEmpty() && safeSystemPkgs.contains(topPkg)) {
            leftDismissedPkg = true;
            if (hasAnyOverlay()) {
                hideAllOverlays();
            }
            return;
        }

        // Fallback ONLY if Accessibility returned empty topPkg (fullscreen OpenGL game cold start)
        if (topPkg.isEmpty() && !hostAppInForeground) {
            if (isWindowSwitch && !evPkg.isEmpty()
                    && !safeSystemPkgs.contains(evPkg)
                    && !launcherPkgs.contains(evPkg)
                    && !isKeyboardOrTransientPkg(evPkg)) {
                topPkg = evPkg;
            } else {
                topPkg = getStrictColdStartUsagePkg(now);
            }
        }

        if (topPkg.isEmpty()) {
            if (hasAnyOverlay() && !overlayActiveOnHome) {
                hideAllOverlays();
            }
            return;
        }

        hostAppInForeground = false;

        if (!dismissGracePkg.isEmpty() && !topPkg.equals(dismissGracePkg)) {
            leftDismissedPkg = true;
        }

        // 1. Blocked app check (strictly against topPkg, never background windows)
        String blockReason = getBlockReasonForPackage(topPkg, now);
        if (blockReason != null) {
            if (topPkg.equals(dismissGracePkg)) {
                boolean explicitRelaunch = leftDismissedPkg && isWindowSwitch && now >= globalDismissCooldownUntilMs;
                if (explicitRelaunch || now >= dismissGraceUntilMs) {
                    clearDismissGrace();
                } else {
                    return;
                }
            }

            if (hasAnyOverlay() && topPkg.equals(overlayPkg) && !overlayIsShorts) {
                return;
            }

            if (!isWindowSwitch && (now - lastAppContentCheckMs) < 220L) {
                return;
            }
            lastAppContentCheckMs = now;

            String action = cachedCfg.optString("blockAction", "overlay");
            String label = resolveAppLabel(topPkg);
            String[] msg = nextShieldMessage(false);

            if ("home".equals(action)) {
                hideAllOverlays();
                if (now - lastHomeBounceMs > 850L) {
                    lastHomeBounceMs = now;
                    goHomeReliably();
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
                // INSTANT PAINT FIRST (0ms before WindowManager.addView), THEN kick app to Home behind it!
                dismissGracePkg = topPkg;
                dismissGraceUntilMs = now + 1500L;
                leftDismissedPkg = false;
                showFullscreenBlockShield(topPkg, "APP SHIELD", msg[0], msg[1], appPillText, subQuote, false);
                performGlobalAction(GLOBAL_ACTION_HOME);
            }

            // Defer stats/widget/notification IPC to next frame so the shield renders with ZERO lag!
            if (now - lastAppBlockLogMs > 2500L || !topPkg.equals(lastAppBlockLogPkg)) {
                lastAppBlockLogMs = now;
                lastAppBlockLogPkg = topPkg;
                final String logPkg = topPkg;
                final String logLbl = label;
                final String logReason = blockReason;
                mainHandler.post(() -> recordBlockedEvent(logPkg, logLbl, logReason, false));
            }
            return;
        }

        // 2. YouTube Shorts Shield
        if (YT_PKG.equals(topPkg)) {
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
                    } else if (hasAnyOverlay() && YT_PKG.equals(overlayPkg) && overlayIsShorts) {
                        hideAllOverlays();
                    }
                }
                return;
            }
        }

        // 3. Browser YouTube Shorts Shield
        if (isSupportedBrowser(topPkg)) {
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

        // 4. Hide any lingering overlay when user is in any other non-blocked app
        if (hasAnyOverlay() && !TEST_PREVIEW_PKG.equals(overlayPkg) && !topPkg.equals(overlayPkg)) {
            hideAllOverlays();
        }
    }

    private String getBlockReasonForPackage(String pkg, long now) {
        if (pkg == null || pkg.isEmpty() || safeSystemPkgs.contains(pkg)) return null;
        long pausedUntil = cachedCfg.optLong("pausedUntilMs", 0L);
        if (pausedUntil > now) return null;
        if (pausedUntil > 0L) {
            try {
                cachedCfg.put("pausedUntilMs", 0L);
                String updated = cachedCfg.toString();
                lastRawCfg = updated;
                prefs().edit().putString(KEY_CONFIG, updated).apply();
                BlockerControlReceiver.updateControlPanel(this);
                Widget21Helper.refreshAllWidgets(this);
            } catch (Throwable ignored) {}
        }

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
            Widget21Helper.refreshAllWidgets(this);
            BlockerControlReceiver.updateControlPanel(this);
        } catch (Throwable ignored) {}
    }

    private void showBriefToast(final String text) {
        runOnMain(() -> Toast.makeText(getApplicationContext(), text, Toast.LENGTH_SHORT).show());
    }

    public void showTestOverlay() {
        String[] msg = nextShieldMessage(false);
        String hint = cachedCfg.optString("goalHint", "");
        String subQuote = (hint != null && !hint.trim().isEmpty()) ? hint.trim() : msg[2];
        showFullscreenBlockShield(TEST_PREVIEW_PKG, "SHIELD PREVIEW", msg[0], msg[1], "Preview · Distracting App", subQuote, false);
    }

    private void dismissShieldAndExit(final View clickedRoot, final Button clickedBtn, final String pkg, final boolean isShortsMode, final boolean open21After) {
        runOnMain(() -> {
            long now = System.currentTimeMillis();
            final long dismissGen = ++overlayGeneration;
            overlayActiveOnHome = false;

            if (TEST_PREVIEW_PKG.equals(pkg)) {
                removeSpecificAndAllOverlays(clickedRoot);
                return;
            }

            globalDismissCooldownUntilMs = now + 700L;
            dismissGracePkg = pkg;
            dismissGraceUntilMs = now + 1800L;
            lastDismissAtMs = now;
            leftDismissedPkg = true;
            boostWatchdogUntilMs = now + 4500L;

            if (isShortsMode) {
                lastShortsBlockMs = now;
                if (open21After) {
                    if (clickedBtn != null) clickedBtn.setText("Opening 21...");
                    boolean launched = bring21ToFront();
                    if (!launched) {
                        goHomeReliably();
                        removeSpecificAndAllOverlays(clickedRoot);
                    } else {
                        mainHandler.postDelayed(() -> {
                            if (overlayGeneration == dismissGen) {
                                removeSpecificAndAllOverlays(clickedRoot);
                            }
                        }, 220L);
                    }
                } else {
                    performGlobalAction(GLOBAL_ACTION_BACK);
                    removeSpecificAndAllOverlays(clickedRoot);
                }
                return;
            }

            if (open21After) {
                // Keep overlay window visible briefly (up to 220ms) so Android 14-16 BAL sees our
                // visible window when validating startActivity(MainActivity). As soon as 21 resumes,
                // setHostAppInForeground(true) hides it immediately; 220ms fallback guarantees zero hang.
                if (clickedBtn != null) clickedBtn.setText("Opening 21...");
                boolean launched = bring21ToFront();
                if (!launched) {
                    goHomeReliably();
                    removeSpecificAndAllOverlays(clickedRoot);
                } else {
                    mainHandler.postDelayed(() -> {
                        if (overlayGeneration == dismissGen) {
                            removeSpecificAndAllOverlays(clickedRoot);
                        }
                    }, 220L);
                }
            } else {
                // "Go Home" or top-right "X": exit immediately
                goHomeReliably();
                removeSpecificAndAllOverlays(clickedRoot);
            }
        });
    }

    private void showFullscreenBlockShield(
            final String pkg,
            final String pillTag,
            final String headline,
            final String accentLine,
            final String appLabelLine,
            final String quoteLine,
            final boolean isShortsMode) {
        final int chosenGlowIdx = pickNextGlowIdx();
        runOnMain(() -> {
            if (hasAnyOverlay() && pkg.equals(overlayPkg) && overlayIsShorts == isShortsMode) {
                return;
            }
            showFullscreenBlockShieldInternal(pkg, pillTag, headline, accentLine, appLabelLine, quoteLine, isShortsMode, chosenGlowIdx);
        });
    }

    private void showFullscreenBlockShieldInternal(
            final String pkg,
            final String pillTag,
            final String headline,
            final String accentLine,
            final String appLabelLine,
            final String quoteLine,
            final boolean isShortsMode,
            final int glowIdx) {
        if (windowManager == null) {
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        }

        // ALWAYS remove every existing overlay before adding a new one (zero stacking!)
        hideAllOverlaysInternal();

        long now = System.currentTimeMillis();
        overlayGeneration++;
        overlayPkg = pkg;
        overlayIsShorts = isShortsMode;
        overlayShownAtMs = now;
        overlayActiveOnHome = (!isShortsMode && !TEST_PREVIEW_PKG.equals(pkg));
        activeGlowColorIdx = Math.max(0, glowIdx % GLOW_PALETTES.length);
        lastOverlayPillTag = pillTag != null ? pillTag : "";
        lastOverlayHeadline = headline != null ? headline : "";
        lastOverlayAccent = accentLine != null ? accentLine : "";
        lastOverlayAppLabel = appLabelLine != null ? appLabelLine : "";
        lastOverlayQuote = quoteLine != null ? quoteLine : "";

        final int[] pal = GLOW_PALETTES[activeGlowColorIdx];
        final int neonMain = pal[0];
        final int neonSoft = pal[1];
        final int glowOuter = pal[2];
        final int glowInner = pal[3];
        final int btnStart = pal[4];
        final int btnEnd = pal[5];

        DisplayMetrics dm = getResources().getDisplayMetrics();
        final boolean isLandscape = dm.widthPixels > dm.heightPixels;

        // PITCH BLACK (#000000) FULLSCREEN ROOT
        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setClickable(true);
        root.setAlpha(1f);
        root.setOnTouchListener((v, ev) -> true);

        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}

            @Override
            public void onViewDetachedFromWindow(View v) {
                attachedOverlays.remove(v);
                if (overlayView == v) {
                    if (activeGlowAnim != null) {
                        try { activeGlowAnim.cancel(); } catch (Throwable ignored) {}
                        activeGlowAnim = null;
                    }
                    overlayView = null;
                    overlayPkg = "";
                    overlayIsShorts = false;
                    overlayActiveOnHome = false;
                }
            }
        });

        // Build Naked Giant Glowing Neon "21" (NO circle, NO border — pure luminous colored number!)
        final int auraSize = dp(isLandscape ? 156 : 210);
        final int numBoxW = dp(isLandscape ? 176 : 228);
        final int numBoxH = dp(isLandscape ? 120 : 156);

        final FrameLayout glowContainer = new FrameLayout(this);

        // Soft borderless ambient neon bloom behind the naked "21" (zero outline/circle!)
        View outerBloom = new View(this);
        GradientDrawable outerGrad = new GradientDrawable();
        outerGrad.setShape(GradientDrawable.OVAL);
        outerGrad.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        outerGrad.setGradientRadius(auraSize * 0.5f);
        outerGrad.setColors(new int[]{glowOuter, Color.TRANSPARENT});
        outerBloom.setBackground(outerGrad);
        glowContainer.addView(outerBloom, new FrameLayout.LayoutParams(auraSize, auraSize, Gravity.CENTER));

        // Giant Glowing Colored "21" Typography (glow color directly on the number itself!)
        TextView big21 = new TextView(this);
        big21.setText("21");
        big21.setTextColor(neonMain);
        big21.setTextSize(TypedValue.COMPLEX_UNIT_SP, isLandscape ? 72 : 96);
        big21.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        big21.setIncludeFontPadding(false);
        big21.setGravity(Gravity.CENTER);
        big21.setShadowLayer(dp(26), 0f, 0f, neonMain);
        big21.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        glowContainer.addView(big21, new FrameLayout.LayoutParams(numBoxW, numBoxH, Gravity.CENTER));

        // Build Blocked App Subtle Pill
        TextView appPill = null;
        if (appLabelLine != null && !appLabelLine.isEmpty()) {
            appPill = new TextView(this);
            appPill.setText(appLabelLine);
            appPill.setTextColor(neonSoft);
            appPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, isLandscape ? 11 : 12);
            appPill.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            appPill.setPadding(dp(14), dp(6), dp(14), dp(6));
            GradientDrawable appBg = new GradientDrawable();
            appBg.setColor(Color.parseColor("#14FFFFFF"));
            appBg.setCornerRadius(dp(99));
            appBg.setStroke(dp(1), glowOuter);
            appPill.setBackground(appBg);
        }

        // Build Message Block (Headline + Accent + Quote)
        LinearLayout msgCol = new LinearLayout(this);
        msgCol.setOrientation(LinearLayout.VERTICAL);
        msgCol.setGravity(isLandscape ? Gravity.START : Gravity.CENTER_HORIZONTAL);

        TextView headTv = new TextView(this);
        headTv.setText(headline);
        headTv.setTextColor(Color.WHITE);
        headTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, isLandscape ? 23 : 28);
        headTv.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
        headTv.setGravity(isLandscape ? Gravity.START : Gravity.CENTER);
        headTv.setLineSpacing(dp(2), 1.06f);
        msgCol.addView(headTv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (accentLine != null && !accentLine.isEmpty()) {
            TextView accentTv = new TextView(this);
            accentTv.setText(accentLine);
            accentTv.setTextColor(neonMain);
            accentTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, isLandscape ? 14.5f : 17.5f);
            accentTv.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
            accentTv.setGravity(isLandscape ? Gravity.START : Gravity.CENTER);
            accentTv.setLineSpacing(dp(2), 1.16f);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            aLp.topMargin = dp(isLandscape ? 5 : 8);
            msgCol.addView(accentTv, aLp);
        }

        if (quoteLine != null && !quoteLine.isEmpty()) {
            TextView goalTv = new TextView(this);
            goalTv.setText(quoteLine);
            goalTv.setTextColor(Color.parseColor("#A1A1AA"));
            goalTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, isLandscape ? 12 : 13);
            goalTv.setGravity(isLandscape ? Gravity.START : Gravity.CENTER);
            goalTv.setLineSpacing(dp(2), 1.24f);
            LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            gLp.topMargin = dp(isLandscape ? 8 : 14);
            msgCol.addView(goalTv, gLp);
        }

        // Build the TWO Default Action Buttons (Primary: Back to 21 / Back to YT; Secondary: Go Home / Return to 21)
        final Button primaryBtn = new Button(this);
        primaryBtn.setText(isShortsMode ? "Back to Long-Form YouTube" : TEST_PREVIEW_PKG.equals(pkg) ? "Looks Great · Close Preview" : "Back to 21");
        primaryBtn.setTextColor(Color.WHITE);
        primaryBtn.setAllCaps(false);
        primaryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, isLandscape ? 14 : 15.5f);
        primaryBtn.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
        GradientDrawable btnBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{btnStart, btnEnd}
        );
        btnBg.setCornerRadius(dp(16));
        primaryBtn.setBackground(btnBg);
        primaryBtn.setPadding(dp(16), dp(isLandscape ? 12 : 15), dp(16), dp(isLandscape ? 12 : 15));
        primaryBtn.setOnClickListener(v -> dismissShieldAndExit(root, primaryBtn, pkg, isShortsMode, !isShortsMode));

        Button secBtn = null;
        if (!TEST_PREVIEW_PKG.equals(pkg)) {
            final Button sb = new Button(this);
            sb.setText(isShortsMode ? "Return to 21" : "Go Home");
            sb.setTextColor(Color.parseColor("#E4E4E7"));
            sb.setAllCaps(false);
            sb.setTextSize(TypedValue.COMPLEX_UNIT_SP, isLandscape ? 13.5f : 14);
            sb.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
            GradientDrawable secBg = new GradientDrawable();
            secBg.setColor(Color.parseColor("#14FFFFFF"));
            secBg.setCornerRadius(dp(16));
            secBg.setStroke(dp(1), Color.parseColor("#2AFFFFFF"));
            sb.setBackground(secBg);
            sb.setPadding(dp(16), dp(isLandscape ? 12 : 13), dp(16), dp(isLandscape ? 12 : 13));
            sb.setOnClickListener(v -> dismissShieldAndExit(root, sb, pkg, isShortsMode, isShortsMode));
            secBtn = sb;
        }

        if (isLandscape) {
            // === HORIZONTAL / LANDSCAPE 2-COLUMN LAYOUT (For Games & Horizontal Apps!) ===
            int sidePad = dp(32);
            int vertPad = dp(18);
            int maxW = Math.min(dm.widthPixels - (sidePad * 2), dp(720));

            LinearLayout hShell = new LinearLayout(this);
            hShell.setOrientation(LinearLayout.HORIZONTAL);
            hShell.setGravity(Gravity.CENTER_VERTICAL);
            hShell.setPadding(sidePad, vertPad, sidePad, vertPad);

            // LEFT COLUMN (40%): Big Glowing 21 + Blocked App Pill
            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.setGravity(Gravity.CENTER);
            leftCol.addView(glowContainer, new LinearLayout.LayoutParams(numBoxW, Math.max(auraSize, numBoxH)));
            if (appPill != null) {
                LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                apLp.topMargin = dp(6);
                leftCol.addView(appPill, apLp);
            }
            hShell.addView(leftCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.42f));

            // RIGHT COLUMN (58%): Message + Side-by-Side Two Default Buttons
            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.58f);
            rcLp.leftMargin = dp(22);

            rightCol.addView(msgCol, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            brLp.topMargin = dp(18);
            btnRow.addView(primaryBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f));
            if (secBtn != null) {
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f);
                sLp.leftMargin = dp(10);
                btnRow.addView(secBtn, sLp);
            }
            rightCol.addView(btnRow, brLp);
            hShell.addView(rightCol, rcLp);

            root.addView(hShell, new FrameLayout.LayoutParams(maxW + (sidePad * 2), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        } else {
            // === PORTRAIT LAYOUT (Pure Pitch Black + Big Glowing 21 + Message + 2 Default Buttons) ===
            int topSafePad = dp(46);
            int botSafePad = dp(32);
            int sidePad = dp(26);
            int maxContentW = Math.min(dm.widthPixels - (sidePad * 2), dp(400));

            LinearLayout vShell = new LinearLayout(this);
            vShell.setOrientation(LinearLayout.VERTICAL);
            vShell.setGravity(Gravity.CENTER_HORIZONTAL);
            vShell.setPadding(sidePad, topSafePad, sidePad, botSafePad);

            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setVerticalScrollBarEnabled(false);

            LinearLayout centerStage = new LinearLayout(this);
            centerStage.setOrientation(LinearLayout.VERTICAL);
            centerStage.setGravity(Gravity.CENTER);
            centerStage.setPadding(0, dp(12), 0, dp(12));

            centerStage.addView(glowContainer, new LinearLayout.LayoutParams(numBoxW, Math.max(auraSize, numBoxH)));

            if (appPill != null) {
                LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                apLp.topMargin = dp(8);
                centerStage.addView(appPill, apLp);
            }

            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mLp.topMargin = dp(20);
            centerStage.addView(msgCol, mLp);

            scroll.addView(centerStage, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
            vShell.addView(scroll, new LinearLayout.LayoutParams(maxContentW, 0, 1f));

            // Bottom Action Dock (Two Default Buttons)
            LinearLayout bottomDock = new LinearLayout(this);
            bottomDock.setOrientation(LinearLayout.VERTICAL);
            bottomDock.setGravity(Gravity.CENTER_HORIZONTAL);
            bottomDock.setPadding(0, dp(12), 0, 0);
            bottomDock.addView(primaryBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            if (secBtn != null) {
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                sLp.topMargin = dp(10);
                bottomDock.addView(secBtn, sLp);
            }
            vShell.addView(bottomDock, new LinearLayout.LayoutParams(maxContentW, LinearLayout.LayoutParams.WRAP_CONTENT));

            root.addView(vShell, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }

        // Subtle Breathing Neon Glow Animation on Outer Bloom
        try {
            ObjectAnimator pulse = ObjectAnimator.ofPropertyValuesHolder(
                    outerBloom,
                    PropertyValuesHolder.ofFloat("scaleX", 0.90f, 1.12f),
                    PropertyValuesHolder.ofFloat("scaleY", 0.90f, 1.12f),
                    PropertyValuesHolder.ofFloat("alpha", 0.72f, 1.0f)
            );
            pulse.setDuration(1400L);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.start();
            activeGlowAnim = pulse;
        } catch (Throwable ignored) {}

        // CRITICAL SAFETY: Prefer TYPE_APPLICATION_OVERLAY so Android ALWAYS renders Power Menu,
        // Lockscreen, Status Bar, Notification Shade & Phone Calls ABOVE our shield!
        boolean added = false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            added = tryAddOverlayView(root, Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);
        }
        if (!added && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            added = tryAddOverlayView(root, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
        }

        if (added) {
            overlayView = root;
            attachedOverlays.add(root);
        } else {
            if (activeGlowAnim != null) {
                try { activeGlowAnim.cancel(); } catch (Throwable ignored) {}
                activeGlowAnim = null;
            }
            overlayView = null;
            overlayPkg = "";
            overlayIsShorts = false;
            overlayActiveOnHome = false;
            if (!TEST_PREVIEW_PKG.equals(pkg)) {
                goHomeReliably();
                showBriefToast(headline + " — " + accentLine);
            }
        }
    }

    private boolean tryAddOverlayView(View root, int windowType) {
        if (windowManager == null) return false;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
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

    private void hideAllOverlays() {
        runOnMain(this::hideAllOverlaysInternal);
    }

    private void removeSpecificAndAllOverlays(View specificRoot) {
        if (specificRoot != null) {
            attachedOverlays.add(specificRoot);
        }
        hideAllOverlaysInternal();
    }

    private void hideAllOverlaysInternal() {
        if (windowManager == null) {
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        }
        List<View> toRemove = new ArrayList<>(attachedOverlays);
        if (overlayView != null && !toRemove.contains(overlayView)) {
            toRemove.add(overlayView);
        }
        if (activeGlowAnim != null) {
            try { activeGlowAnim.cancel(); } catch (Throwable ignored) {}
            activeGlowAnim = null;
        }
        attachedOverlays.clear();
        overlayView = null;
        overlayPkg = "";
        overlayIsShorts = false;
        overlayActiveOnHome = false;

        if (windowManager == null) return;
        for (View v : toRemove) {
            if (v == null) continue;
            try {
                windowManager.removeViewImmediate(v);
            } catch (Throwable t) {
                try {
                    windowManager.removeView(v);
                } catch (Throwable ignored) {}
            }
        }
    }

    private void goHomeReliably() {
        boolean ok = false;
        try {
            ok = performGlobalAction(GLOBAL_ACTION_HOME);
        } catch (Throwable ignored) {}
        if (!ok) {
            try {
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(home);
            } catch (Throwable ignored) {}
        }
    }

    private boolean bring21ToFront() {
        Intent launch = null;
        try {
            launch = new Intent(this, MainActivity.class);
            launch.setAction(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(launch);
            return true;
        } catch (Throwable ignored) {}

        // Fallback via PendingIntent with API 34+ BAL opt-in (reflection keeps compileSdk universal)
        try {
            if (launch == null) {
                launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
            }
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                Bundle optsBundle = null;
                if (Build.VERSION.SDK_INT >= 34) {
                    try {
                        ActivityOptions opts = ActivityOptions.makeBasic();
                        opts.getClass().getMethod("setPendingIntentCreatorBackgroundActivityStartMode", int.class).invoke(opts, 1);
                        opts.getClass().getMethod("setPendingIntentBackgroundActivityStartMode", int.class).invoke(opts, 1);
                        optsBundle = opts.toBundle();
                    } catch (Throwable ignored2) {}
                }
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
                PendingIntent pi = (optsBundle != null && Build.VERSION.SDK_INT >= 16)
                        ? PendingIntent.getActivity(this, 7721, launch, flags, optsBundle)
                        : PendingIntent.getActivity(this, 7721, launch, flags);
                if (optsBundle != null && Build.VERSION.SDK_INT >= 34) {
                    try {
                        pi.getClass().getMethod("send", Bundle.class).invoke(pi, optsBundle);
                        return true;
                    } catch (Throwable ignored3) {}
                }
                pi.send();
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }
}

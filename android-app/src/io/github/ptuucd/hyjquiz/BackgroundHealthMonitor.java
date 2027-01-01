package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Empirical background survival & connectivity monitor designed to detect OEM bottom-layer
 * background locks (Xiaomi/MIUI/HyperOS, OPPO/ColorOS, vivo/OriginOS, Samsung Sleeping Apps,
 * Huawei/Honor App Launch, ASUS PowerMaster, firewalls, and Android Data Saver) that bypass
 * standard PowerManager / ActivityManager settings checks.
 *
 * <p>Zero-false-positive design:
 * 1. Tracks real App-level foreground/background transitions via ActivityLifecycleCallbacks
 *    (ignoring internal Activity switches and configuration changes).
 * 2. Checks OS Data Saver (ConnectivityManager.getRestrictBackgroundStatus) immediately.
 * 3. On entering background while online (with standard permissions ready), arms a +90s
 *    Doze-safe AlarmManager probe (ACTION_BG_HEALTH_PROBE) and records SSE keepalive heartbeats.
 * 4. If the device was genuinely offline / rebooted, NEVER triggers a false alarm.
 * 5. If the user was in background >= 3 minutes while online and NEITHER SSE heartbeats NOR
 *    the +90s background probe could execute and reach the network (or a background network block
 *    / FGS start denial occurred), flags an empirical background block with API 30+ exit-reason
 *    diagnostics and brand-specific OEM unlock guidance.
 */
public final class BackgroundHealthMonitor {

    public static final String ACTION_BG_HEALTH_PROBE = "io.github.ptuucd.hyjquiz.ACTION_BG_HEALTH_PROBE";

    public static final String CODE_NONE = "";
    public static final String CODE_DATA_SAVER = "DATA_SAVER_BLOCKED";
    public static final String CODE_SERVICE_START_FAILED = "SERVICE_START_FAILED";
    public static final String CODE_BG_NET_BLOCKED = "BG_NET_BLOCKED";
    public static final String CODE_BG_FROZEN_OR_KILLED = "BG_FROZEN_OR_KILLED";

    private static final String PREFS_NAME = "hyj_bg_health_prefs";
    private static final String KEY_BG_ENTER_ELAPSED = "bg_enter_elapsed_ms";
    private static final String KEY_BG_ENTER_WALL = "bg_enter_wall_ms";
    private static final String KEY_BG_ENTER_BOOT = "bg_enter_boot_count";
    private static final String KEY_BG_ENTER_ONLINE = "bg_enter_online";
    private static final String KEY_BG_PROBE_OFFLINE = "bg_probe_offline";
    private static final String KEY_LAST_BG_HEARTBEAT_ELAPSED = "last_bg_heartbeat_elapsed_ms";
    private static final String KEY_LAST_BG_PROBE_OK_ELAPSED = "last_bg_probe_ok_elapsed_ms";
    private static final String KEY_SERVICE_START_FAILED = "service_start_failed";
    private static final String KEY_SERVICE_START_FAIL_REASON = "service_start_fail_reason";
    private static final String KEY_OEM_BLOCK_CODE = "oem_block_code";
    private static final String KEY_OEM_BLOCK_DETAIL = "oem_block_detail";
    private static final String KEY_OEM_SETTINGS_OPENED_MS = "oem_settings_opened_ms";
    private static final String KEY_BG_SSE_FAIL_STREAK = "bg_sse_fail_streak";

    private static final int ALARM_REQ_BG_PROBE = 900009;
    static final long BG_PROBE_DELAY_MS = 90_000L;          // +90s probe after leaving app
    static final long BG_AUDIT_MIN_DURATION_MS = 180_000L;  // >= 3 min background window required to audit
    static final long BG_AUDIT_MAX_DURATION_MS = 24L * 60L * 60L * 1000L; // ignore >24h gaps

    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);
    private static final Object LIFECYCLE_LOCK = new Object();
    private static final java.util.IdentityHashMap<Activity, Boolean> STARTED_ACTIVITIES =
            new java.util.IdentityHashMap<>();
    private static volatile boolean appInForeground = false;

    private BackgroundHealthMonitor() {
    }

    public static final class HealthState {
        public final boolean dataSaverBlocked;
        public final boolean serviceStartFailed;
        public final boolean empiricalBlockDetected;
        public final String blockCode;
        public final String blockDetail;
        public final boolean oemSettingsRecentlyOpened;

        public HealthState(boolean dataSaverBlocked,
                           boolean serviceStartFailed,
                           boolean empiricalBlockDetected,
                           String blockCode,
                           String blockDetail,
                           boolean oemSettingsRecentlyOpened) {
            this.dataSaverBlocked = dataSaverBlocked;
            this.serviceStartFailed = serviceStartFailed;
            this.empiricalBlockDetected = empiricalBlockDetected;
            this.blockCode = blockCode != null ? blockCode : CODE_NONE;
            this.blockDetail = blockDetail != null ? blockDetail : "";
            this.oemSettingsRecentlyOpened = oemSettingsRecentlyOpened;
        }

        public boolean isBackgroundChannelHealthy() {
            return !dataSaverBlocked && !serviceStartFailed && !empiricalBlockDetected;
        }
    }

    public static final class AuditDecision {
        public final boolean blocked;
        public final String code;
        public final String detail;

        public AuditDecision(boolean blocked, String code, String detail) {
            this.blocked = blocked;
            this.code = code != null ? code : CODE_NONE;
            this.detail = detail != null ? detail : "";
        }
    }

    public static final class LiveProbeResult {
        public final boolean passed;
        public final boolean serviceAlive;
        public final boolean sseConnected;
        public final boolean apiReachable;
        public final boolean deviceOnline;
        public final String message;

        public LiveProbeResult(boolean passed,
                               boolean serviceAlive,
                               boolean sseConnected,
                               boolean apiReachable,
                               boolean deviceOnline,
                               String message) {
            this.passed = passed;
            this.serviceAlive = serviceAlive;
            this.sseConnected = sseConnected;
            this.apiReachable = apiReachable;
            this.deviceOnline = deviceOnline;
            this.message = message != null ? message : "";
        }
    }

    public interface LiveProbeCallback {
        void onResult(LiveProbeResult result);
    }

    public static final class OemProfile {
        public final String brandKey;
        public final String displayName;
        public final String guideSteps;
        public final String[][] candidateComponents;

        public OemProfile(String brandKey, String displayName, String guideSteps, String[][] candidateComponents) {
            this.brandKey = brandKey;
            this.displayName = displayName;
            this.guideSteps = guideSteps;
            this.candidateComponents = candidateComponents != null ? candidateComponents : new String[0][0];
        }
    }

    /**
     * Registers Application-level ActivityLifecycleCallbacks once to detect real App
     * foreground/background transitions without false triggers during Activity switches or rotations.
     */
    public static void init(Context ctx) {
        if (ctx == null) return;
        // If called from an already-running Activity (e.g. onCreate/onResume), record it immediately
        if (ctx instanceof Activity) {
            Activity act = (Activity) ctx;
            if (!act.isFinishing() && !act.isDestroyed()) {
                synchronized (LIFECYCLE_LOCK) {
                    STARTED_ACTIVITIES.put(act, Boolean.TRUE);
                    appInForeground = true;
                }
            }
        }
        if (!INITIALIZED.compareAndSet(false, true)) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            if (!(appCtx instanceof Application)) return;
            ((Application) appCtx).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                }

                @Override
                public void onActivityStarted(Activity activity) {
                    boolean becameForeground = false;
                    synchronized (LIFECYCLE_LOCK) {
                        boolean wasEmpty = STARTED_ACTIVITIES.isEmpty();
                        if (activity != null) {
                            STARTED_ACTIVITIES.put(activity, Boolean.TRUE);
                        }
                        if (wasEmpty && !STARTED_ACTIVITIES.isEmpty()) {
                            becameForeground = true;
                        }
                        appInForeground = !STARTED_ACTIVITIES.isEmpty();
                    }
                    if (becameForeground) {
                        onAppForegrounded(appCtx);
                    }
                }

                @Override
                public void onActivityResumed(Activity activity) {
                    synchronized (LIFECYCLE_LOCK) {
                        if (activity != null) {
                            STARTED_ACTIVITIES.put(activity, Boolean.TRUE);
                        }
                        appInForeground = true;
                    }
                }

                @Override
                public void onActivityPaused(Activity activity) {
                }

                @Override
                public void onActivityStopped(Activity activity) {
                    boolean becameBackground = false;
                    synchronized (LIFECYCLE_LOCK) {
                        boolean changing = activity != null && activity.isChangingConfigurations();
                        if (activity != null) {
                            STARTED_ACTIVITIES.remove(activity);
                        }
                        if (!changing && STARTED_ACTIVITIES.isEmpty()) {
                            becameBackground = true;
                        }
                        appInForeground = !STARTED_ACTIVITIES.isEmpty();
                    }
                    if (becameBackground) {
                        onAppBackgrounded(appCtx);
                    }
                }

                @Override
                public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
                }

                @Override
                public void onActivityDestroyed(Activity activity) {
                    synchronized (LIFECYCLE_LOCK) {
                        if (activity != null) {
                            STARTED_ACTIVITIES.remove(activity);
                        }
                        appInForeground = !STARTED_ACTIVITIES.isEmpty();
                    }
                }
            });
        } catch (Throwable ignored) {
            INITIALIZED.set(false);
        }
    }

    public static boolean isAppInForeground() {
        return appInForeground;
    }

    private static void onAppBackgrounded(Context appCtx) {
        try {
            if (appCtx == null) return;
            // Only arm background survival audit if standard permissions & Data Saver are already clear.
            if (!BroadcastNoticeManager.hasNotificationPermission(appCtx)
                    || !NotificationRestrictionGate.isIgnoringBatteryOptimizations(appCtx)
                    || isDataSaverBlockingBackground(appCtx)) {
                return;
            }
            long nowElapsed = SystemClock.elapsedRealtime();
            long nowWall = System.currentTimeMillis();
            int bootCount = getBootCount(appCtx);
            boolean online = hasValidatedInternet(appCtx);

            SharedPreferences sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit()
                    .putLong(KEY_BG_ENTER_ELAPSED, nowElapsed)
                    .putLong(KEY_BG_ENTER_WALL, nowWall)
                    .putInt(KEY_BG_ENTER_BOOT, bootCount)
                    .putBoolean(KEY_BG_ENTER_ONLINE, online)
                    .putBoolean(KEY_BG_PROBE_OFFLINE, false)
                    .putLong(KEY_LAST_BG_HEARTBEAT_ELAPSED, 0L)
                    .putLong(KEY_LAST_BG_PROBE_OK_ELAPSED, 0L)
                    .putInt(KEY_BG_SSE_FAIL_STREAK, 0)
                    .apply();

            scheduleBackgroundProbe(appCtx);
        } catch (Throwable ignored) {
        }
    }

    private static void onAppForegrounded(Context appCtx) {
        try {
            if (appCtx == null) return;
            cancelBackgroundProbe(appCtx);
            auditPreviousBackgroundSession(appCtx);
        } catch (Throwable ignored) {
        }
    }

    private static void scheduleBackgroundProbe(Context appCtx) {
        try {
            AlarmManager am = (AlarmManager) appCtx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent intent = new Intent(appCtx, ReminderReceiver.class);
            intent.setAction(ACTION_BG_HEALTH_PROBE);
            PendingIntent pi = PendingIntent.getBroadcast(
                    appCtx,
                    ALARM_REQ_BG_PROBE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            long triggerAt = SystemClock.elapsedRealtime() + BG_PROBE_DELAY_MS;
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
        } catch (Throwable ignored) {
        }
    }

    private static void cancelBackgroundProbe(Context appCtx) {
        try {
            AlarmManager am = (AlarmManager) appCtx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent intent = new Intent(appCtx, ReminderReceiver.class);
            intent.setAction(ACTION_BG_HEALTH_PROBE);
            PendingIntent pi = PendingIntent.getBroadcast(
                    appCtx,
                    ALARM_REQ_BG_PROBE,
                    intent,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
            );
            if (pi != null) {
                am.cancel(pi);
                pi.cancel();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called by BroadcastPushService when SSE receives "open", "keepalive", or "message".
     * Proves the foreground service is genuinely alive and connected.
     */
    public static void recordSseAlive(Context ctx) {
        if (ctx == null) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            SharedPreferences sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor ed = sp.edit()
                    .putBoolean(KEY_SERVICE_START_FAILED, false)
                    .putString(KEY_SERVICE_START_FAIL_REASON, "")
                    .putInt(KEY_BG_SSE_FAIL_STREAK, 0);
            if (!appInForeground) {
                ed.putLong(KEY_LAST_BG_HEARTBEAT_ELAPSED, SystemClock.elapsedRealtime());
                // Real background SSE heartbeat succeeded -> clear any prior empirical block flag!
                ed.putString(KEY_OEM_BLOCK_CODE, CODE_NONE);
                ed.putString(KEY_OEM_BLOCK_DETAIL, "");
            }
            ed.apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called by BroadcastPushService when Foreground Service fails to start (e.g. OEM denied FGS).
     */
    public static void recordServiceStartFailure(Context ctx, String reason) {
        if (ctx == null) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_SERVICE_START_FAILED, true)
                    .putString(KEY_SERVICE_START_FAIL_REASON, reason != null ? reason : "背景推播服務啟動失敗")
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called by BroadcastPushService when enterForeground() succeeds, immediately clearing any stale failure flag.
     */
    public static void clearServiceStartFailure(Context ctx) {
        if (ctx == null) return;
        try {
            ctx.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_SERVICE_START_FAILED, false)
                    .putString(KEY_SERVICE_START_FAIL_REASON, "")
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called by BroadcastPushService when an SSE loop error occurs while in background.
     * Only flags BG_NET_BLOCKED after 3 consecutive online background failures with no heartbeat.
     */
    public static void recordBackgroundSseFailure(Context ctx, String errSummary) {
        if (ctx == null || appInForeground) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            if (!hasValidatedInternet(appCtx) || isDataSaverBlockingBackground(appCtx)) return;
            SharedPreferences sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int streak = sp.getInt(KEY_BG_SSE_FAIL_STREAK, 0) + 1;
            SharedPreferences.Editor ed = sp.edit().putInt(KEY_BG_SSE_FAIL_STREAK, streak);
            if (streak >= 3) {
                // Double check if GAS ping also fails in background before flagging
                boolean gasOk = pingGasSync(appCtx, 3500);
                if (gasOk) {
                    // Background network IS working (only ntfy had a hiccup) -> count as healthy
                    ed.putLong(KEY_LAST_BG_PROBE_OK_ELAPSED, SystemClock.elapsedRealtime());
                    ed.putInt(KEY_BG_SSE_FAIL_STREAK, 0);
                } else {
                    String detail = "實測 App 退到背景後無法連網（即使手機有網路），研判背景網路被手機底層省電或防火牆封鎖。";
                    if (errSummary != null && !errSummary.isEmpty()) {
                        detail += "（" + errSummary + "）";
                    }
                    ed.putString(KEY_OEM_BLOCK_CODE, CODE_BG_NET_BLOCKED);
                    ed.putString(KEY_OEM_BLOCK_DETAIL, detail);
                }
            }
            ed.apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Executed by ReminderReceiver when ACTION_BG_HEALTH_PROBE fires (+90s after backgrounding).
     * Verifies both background execution and outbound background networking.
     */
    public static void runBackgroundProbeSync(Context ctx) {
        if (ctx == null || appInForeground) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            if (isDataSaverBlockingBackground(appCtx)) return;
            SharedPreferences sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (!hasValidatedInternet(appCtx)) {
                sp.edit().putBoolean(KEY_BG_PROBE_OFFLINE, true).apply();
                return;
            }
            boolean sseLive = BroadcastPushService.isConnected();
            boolean gasOk = sseLive || pingGasSync(appCtx, 4000);
            if (gasOk) {
                sp.edit()
                        .putLong(KEY_LAST_BG_PROBE_OK_ELAPSED, SystemClock.elapsedRealtime())
                        .putBoolean(KEY_BG_PROBE_OFFLINE, false)
                        .putString(KEY_OEM_BLOCK_CODE, CODE_NONE)
                        .putString(KEY_OEM_BLOCK_DETAIL, "")
                        .apply();
                if (!sseLive) {
                    BroadcastPushService.startIfAllowed(appCtx);
                }
            } else {
                sp.edit()
                        .putString(KEY_OEM_BLOCK_CODE, CODE_BG_NET_BLOCKED)
                        .putString(KEY_OEM_BLOCK_DETAIL,
                                "實測在背景執行 90 秒後無法連上伺服器（手機當下有網路），研判背景連網被手機底層系統封鎖。")
                        .apply();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Evaluates whether the previous background session was frozen/killed by an OEM bottom-layer lock.
     */
    public static void auditPreviousBackgroundSession(Context ctx) {
        if (ctx == null) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            SharedPreferences sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            long bgEnterElapsed = sp.getLong(KEY_BG_ENTER_ELAPSED, 0L);
            if (bgEnterElapsed <= 0L) return;

            long bgEnterWall = sp.getLong(KEY_BG_ENTER_WALL, 0L);
            int bgEnterBoot = sp.getInt(KEY_BG_ENTER_BOOT, -1);
            boolean bgEnterOnline = sp.getBoolean(KEY_BG_ENTER_ONLINE, false);
            boolean bgProbeOffline = sp.getBoolean(KEY_BG_PROBE_OFFLINE, false);
            long lastHeartbeatElapsed = sp.getLong(KEY_LAST_BG_HEARTBEAT_ELAPSED, 0L);
            long lastProbeOkElapsed = sp.getLong(KEY_LAST_BG_PROBE_OK_ELAPSED, 0L);

            long nowElapsed = SystemClock.elapsedRealtime();
            int nowBoot = getBootCount(appCtx);
            boolean nowOnline = hasValidatedInternet(appCtx);
            String osExitHint = (Build.VERSION.SDK_INT >= 30)
                    ? Api30ExitInfoHelper.describeSuspiciousExitSince(appCtx, bgEnterWall)
                    : "";

            // Clear bgEnterElapsed so this session is audited exactly once
            SharedPreferences.Editor ed = sp.edit().putLong(KEY_BG_ENTER_ELAPSED, 0L);

            AuditDecision decision = evaluateBackgroundAudit(
                    bgEnterElapsed,
                    nowElapsed,
                    bgEnterBoot,
                    nowBoot,
                    bgEnterOnline,
                    nowOnline,
                    bgProbeOffline,
                    lastHeartbeatElapsed,
                    lastProbeOkElapsed,
                    osExitHint
            );
            if (decision.blocked) {
                // Keep any more specific BG_NET_BLOCKED reason if already set during this session
                String existingCode = sp.getString(KEY_OEM_BLOCK_CODE, CODE_NONE);
                if (!CODE_BG_NET_BLOCKED.equals(existingCode)) {
                    ed.putString(KEY_OEM_BLOCK_CODE, decision.code);
                    ed.putString(KEY_OEM_BLOCK_DETAIL, decision.detail);
                }
            }
            ed.apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Pure-JVM testable decision engine for background survival audit.
     */
    static AuditDecision evaluateBackgroundAudit(long bgEnterElapsed,
                                                 long nowElapsed,
                                                 int bgEnterBoot,
                                                 int nowBoot,
                                                 boolean bgEnterOnline,
                                                 boolean nowOnline,
                                                 boolean bgProbeOffline,
                                                 long lastHeartbeatElapsed,
                                                 long lastProbeOkElapsed,
                                                 String osExitHint) {
        if (bgEnterElapsed <= 0L) {
            return new AuditDecision(false, CODE_NONE, "");
        }
        // Ignore reboots (boot count changed or monotonic clock reset)
        if (bgEnterBoot >= 0 && nowBoot >= 0 && bgEnterBoot != nowBoot) {
            return new AuditDecision(false, CODE_NONE, "");
        }
        if (nowElapsed <= bgEnterElapsed) {
            return new AuditDecision(false, CODE_NONE, "");
        }
        long elapsedBgMs = nowElapsed - bgEnterElapsed;
        if (elapsedBgMs < BG_AUDIT_MIN_DURATION_MS || elapsedBgMs > BG_AUDIT_MAX_DURATION_MS) {
            return new AuditDecision(false, CODE_NONE, "");
        }
        // Never false-alarm when device was offline / airplane mode
        if (!bgEnterOnline || !nowOnline || bgProbeOffline) {
            return new AuditDecision(false, CODE_NONE, "");
        }
        // If EITHER SSE heartbeat OR +90s background probe succeeded during this session -> healthy!
        if (lastHeartbeatElapsed > bgEnterElapsed || lastProbeOkElapsed > bgEnterElapsed) {
            return new AuditDecision(false, CODE_NONE, "");
        }

        long mins = Math.max(1L, elapsedBgMs / 60_000L);
        StringBuilder sb = new StringBuilder();
        sb.append("實測發現上次退到背景停留約 ").append(mins)
                .append(" 分鐘期間，背景心跳與探測完全沒有通（手機可能從底層凍結或清除了背景執行／連網）。");
        if (osExitHint != null && !osExitHint.isEmpty()) {
            sb.append("\n系統底層紀錄：").append(osExitHint);
        }
        return new AuditDecision(true, CODE_BG_FROZEN_OR_KILLED, sb.toString());
    }

    /**
     * Reads the current combined background health state (OS Data Saver + FGS start + empirical audit).
     */
    public static HealthState checkHealth(Context ctx) {
        if (ctx == null) {
            return new HealthState(false, false, false, CODE_NONE, "", false);
        }
        Context appCtx = ctx.getApplicationContext();
        // Ensure any completed background window is audited even if Activity was recreated
        auditPreviousBackgroundSession(appCtx);

        boolean dataSaverBlocked = isDataSaverBlockingBackground(appCtx);
        SharedPreferences sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean serviceFailed = sp.getBoolean(KEY_SERVICE_START_FAILED, false)
                && !BroadcastPushService.isServiceRunning();
        String savedCode = sp.getString(KEY_OEM_BLOCK_CODE, CODE_NONE);
        String savedDetail = sp.getString(KEY_OEM_BLOCK_DETAIL, "");
        long openedMs = sp.getLong(KEY_OEM_SETTINGS_OPENED_MS, 0L);
        boolean recentlyOpened = openedMs > 0L && (System.currentTimeMillis() - openedMs) < 15L * 60L * 1000L;

        if (dataSaverBlocked) {
            return new HealthState(
                    true,
                    serviceFailed,
                    !savedCode.isEmpty(),
                    CODE_DATA_SAVER,
                    "系統「數據節省程式」正在限制 HYJ 刷題的背景網路連線，請開啟「不受數據用量限制」。",
                    recentlyOpened
            );
        }
        if (serviceFailed) {
            String reason = sp.getString(KEY_SERVICE_START_FAIL_REASON, "");
            String detail = "即時推播背景服務無法啟動，可能是手機底層封鎖了背景執行或自啟動權限。";
            if (reason != null && !reason.isEmpty()) {
                detail += "（" + reason + "）";
            }
            return new HealthState(false, true, !savedCode.isEmpty(), CODE_SERVICE_START_FAILED, detail, recentlyOpened);
        }
        if (savedCode != null && !savedCode.isEmpty()) {
            return new HealthState(false, false, true, savedCode, savedDetail, recentlyOpened);
        }
        return new HealthState(false, false, false, CODE_NONE, "", recentlyOpened);
    }

    public static void markOemSettingsOpened(Context ctx) {
        if (ctx == null) return;
        try {
            ctx.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_OEM_SETTINGS_OPENED_MS, System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    public static void clearEmpiricalBlock(Context ctx) {
        if (ctx == null) return;
        try {
            ctx.getApplicationContext()
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_SERVICE_START_FAILED, false)
                    .putString(KEY_SERVICE_START_FAIL_REASON, "")
                    .putString(KEY_OEM_BLOCK_CODE, CODE_NONE)
                    .putString(KEY_OEM_BLOCK_DETAIL, "")
                    .putInt(KEY_BG_SSE_FAIL_STREAK, 0)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Checks whether Android Data Saver (API 24+) is actively blocking background data for this app.
     */
    public static boolean isDataSaverBlockingBackground(Context ctx) {
        if (ctx == null) return false;
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            return cm.getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean hasValidatedInternet(Context ctx) {
        if (ctx == null) return false;
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network net = cm.getActiveNetwork();
            if (net == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(net);
            if (caps == null) return false;
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Runs an active live connectivity & service probe (max ~4s) off the main thread.
     * Restarts BroadcastPushService, waits briefly for SSE connect, and verifies GAS ping.
     */
    public static void runLiveProbeAsync(Context ctx, LiveProbeCallback callback) {
        if (ctx == null || callback == null) return;
        final Context appCtx = ctx.getApplicationContext();
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        Thread t = new Thread(() -> {
            LiveProbeResult res;
            try {
                boolean online = hasValidatedInternet(appCtx);
                if (!online) {
                    res = new LiveProbeResult(false, BroadcastPushService.isServiceRunning(),
                            false, false, false,
                            "目前手機沒有連線網路，請開啟 Wi-Fi 或行動網路後再實測。");
                } else if (isDataSaverBlockingBackground(appCtx)) {
                    res = new LiveProbeResult(false, BroadcastPushService.isServiceRunning(),
                            BroadcastPushService.isConnected(), false, true,
                            "系統「數據節省程式」仍限制背景連網，請先開啟不受數據用量限制。");
                } else {
                    BroadcastPushService.startIfAllowed(appCtx);
                    boolean sseOk = BroadcastPushService.isConnected();
                    long deadline = SystemClock.elapsedRealtime() + 3500L;
                    while (!sseOk && SystemClock.elapsedRealtime() < deadline) {
                        try {
                            Thread.sleep(250L);
                        } catch (InterruptedException ie) {
                            break;
                        }
                        sseOk = BroadcastPushService.isConnected();
                    }
                    boolean serviceAlive = BroadcastPushService.isServiceRunning();
                    boolean apiOk = pingGasSync(appCtx, 4000);
                    if (serviceAlive && (sseOk || apiOk)) {
                        clearEmpiricalBlock(appCtx);
                        String msg = sseOk
                                ? "✅ 實測通過：即時推播服務與伺服器連線皆暢通！"
                                : "✅ 實測通過：背景推播服務與伺服器皆可連線！";
                        res = new LiveProbeResult(true, true, sseOk, apiOk, true, msg);
                    } else if (!serviceAlive) {
                        res = new LiveProbeResult(false, false, false, apiOk, true,
                                "❌ 背景推播服務仍無法啟動，請依下方品牌步驟開啟「自啟動／允許背景活動」。");
                    } else {
                        res = new LiveProbeResult(false, true, false, false, true,
                                "❌ 實測連線失敗（無法連到推播伺服器），請檢查是否封鎖背景連網或防毒防火牆。");
                    }
                }
            } catch (Throwable e) {
                res = new LiveProbeResult(false, false, false, false, false,
                        "實測過程發生異常，請確認權限與網路後重試。");
            }
            final LiveProbeResult finalRes = res;
            mainHandler.post(() -> callback.onResult(finalRes));
        }, "hyj-bg-live-probe");
        t.setDaemon(true);
        t.start();
    }

    private static boolean pingGasSync(Context appCtx, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            String baseUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
            if (baseUrl == null || baseUrl.isEmpty()) return false;
            String pingUrl = baseUrl + (baseUrl.contains("?") ? "&" : "?") + "action=ping";
            URL url = new URL(pingUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("User-Agent", "HYJ-Quiz-Android-Probe/1.9.7");
            int code = conn.getResponseCode();
            return code >= 200 && code < 400;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static int getBootCount(Context appCtx) {
        try {
            return Settings.Global.getInt(appCtx.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /**
     * Pure-JVM testable OEM profile matcher for brand-specific bottom-layer background settings.
     */
    public static OemProfile detectOemProfile(String manufacturer, String brand) {
        String m = ((manufacturer != null ? manufacturer : "") + " " + (brand != null ? brand : ""))
                .toLowerCase(Locale.ROOT);
        if (m.contains("samsung")) {
            return new OemProfile(
                    "samsung",
                    "Samsung（One UI）",
                    "請確認：\n1. 設定 → 電池 → 背景使用限制 → 永不自動休眠的應用程式 → 加入「HYJ 刷題」\n2. App 資訊 → 行動數據 → 開啟「允許背景數據使用」與「數據節省程式開啟時允許使用數據」",
                    new String[][]{
                            {"com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"},
                            {"com.samsung.android.sm_cn", "com.samsung.android.sm.battery.ui.BatteryActivity"},
                            {"com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"}
                    }
            );
        }
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) {
            return new OemProfile(
                    "xiaomi",
                    "小米 / Redmi / POCO（HyperOS / MIUI）",
                    "請確認：\n1. 權限管理 → 開啟「自啟動」\n2. 省電策略 → 選擇「無限制」\n3. 聯網控制 → 確認 Wi-Fi 與行動數據背景連網皆已允許",
                    new String[][]{
                            {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
                            {"com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"}
                    }
            );
        }
        if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")) {
            return new OemProfile(
                    "oppo",
                    "OPPO / Realme / OnePlus（ColorOS）",
                    "請確認：\n1. 耗電管理 → 開啟「允許完全背景行為 / 允許背景活動」\n2. 權限管理 → 開啟「允許自啟動」",
                    new String[][]{
                            {"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
                            {"com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"},
                            {"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"},
                            {"com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"}
                    }
            );
        }
        if (m.contains("vivo") || m.contains("iqoo")) {
            return new OemProfile(
                    "vivo",
                    "vivo / iQOO（OriginOS / FuntouchOS）",
                    "請確認：\n1. i 管家 → 權限管理 → 開啟「自啟動」\n2. 電池 → 背景耗電管理 → 設為「允許背景高耗電」",
                    new String[][]{
                            {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"},
                            {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
                            {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"}
                    }
            );
        }
        if (m.contains("huawei") || m.contains("honor")) {
            return new OemProfile(
                    "huawei",
                    "華為 / 榮耀（EMUI / MagicOS）",
                    "請確認：\n手機管家 → 應用程式啟動管理 → 關閉「自動管理」，改為「手動管理」並全開（自動啟動、關聯啟動、背景活動）。",
                    new String[][]{
                            {"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                            {"com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"},
                            {"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"}
                    }
            );
        }
        if (m.contains("asus")) {
            return new OemProfile(
                    "asus",
                    "ASUS（ZenUI / ROG）",
                    "請確認：\n智能管家 → 自啟動管理 → 開啟「HYJ 刷題」允許背景自啟動與背景連網。",
                    new String[][]{
                            {"com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"},
                            {"com.asus.mobilemanager", "com.asus.mobilemanager.powersaver.PowerSaverSettings"}
                    }
            );
        }
        return new OemProfile(
                "generic",
                "Android 底層背景設定",
                "請在「應用程式資訊」中確認：\n1. 電池 → 設為「無限制」\n2. 行動數據與 Wi-Fi → 開啟「背景數據」與「不受數據用量限制」\n3. 若手機有「自啟動 / 休眠名單 / 遊戲或省電管家」，請將「HYJ 刷題」加入白名單。",
                new String[0][0]
        );
    }

    public static OemProfile getCurrentDeviceOemProfile() {
        return detectOemProfile(Build.MANUFACTURER, Build.BRAND);
    }

    /**
     * Opens the best available bottom-layer settings page for this device:
     * - Data Saver restriction -> OS ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS
     * - OEM bottom-layer lock -> first resolvable brand AutoStart / Battery manager Intent
     * - Fallback -> App Details Settings
     */
    public static boolean openOemBackgroundSettings(Activity activity, boolean isDataSaverIssue) {
        if (activity == null) return false;
        markOemSettingsOpened(activity);
        if (isDataSaverIssue) {
            try {
                Intent dsIntent = new Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS);
                dsIntent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(dsIntent);
                return true;
            } catch (Throwable ignored) {
            }
        }
        OemProfile profile = getCurrentDeviceOemProfile();
        PackageManager pm = activity.getPackageManager();
        for (String[] comp : profile.candidateComponents) {
            if (comp == null || comp.length < 2) continue;
            try {
                Intent intent = new Intent();
                intent.setComponent(new ComponentName(comp[0], comp[1]));
                intent.putExtra("package_name", activity.getPackageName());
                intent.putExtra("package_label", "HYJ 刷題");
                ResolveInfo ri = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri != null) {
                    activity.startActivity(intent);
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        // Fallback to App Details page
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static final class Api30ExitInfoHelper {
        static String describeSuspiciousExitSince(Context ctx, long sinceWallMs) {
            try {
                ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
                if (am == null) return "";
                List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(ctx.getPackageName(), 0, 5);
                if (list == null || list.isEmpty()) return "";
                for (ApplicationExitInfo info : list) {
                    if (info == null) continue;
                    if (sinceWallMs > 0L && info.getTimestamp() < sinceWallMs - 10_000L) continue;
                    int reason = info.getReason();
                    if (reason == ApplicationExitInfo.REASON_FREEZER) {
                        return "背景程序被系統底層凍結 (FREEZER)";
                    }
                    if (reason == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE) {
                        return "背景程序因系統省電策略被終止";
                    }
                    if (reason == ApplicationExitInfo.REASON_USER_REQUESTED) {
                        return "背景程序離開後被系統清除";
                    }
                    if (reason == ApplicationExitInfo.REASON_LOW_MEMORY || reason == ApplicationExitInfo.REASON_OTHER) {
                        return "背景程序於背景期間被系統強制回收";
                    }
                }
            } catch (Throwable ignored) {
            }
            return "";
        }
    }
}

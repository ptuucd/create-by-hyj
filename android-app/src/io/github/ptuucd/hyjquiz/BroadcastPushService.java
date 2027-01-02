package io.github.ptuucd.hyjquiz;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Always-on, ultra-lightweight persistent SSE Foreground Service (remoteMessaging) that delivers
 * real-time instant phone notifications within ~1-2 seconds whenever a broadcast is sent, even
 * while the App is closed or the screen is locked.
 *
 * UX & Security design:
 * - Always enabled automatically (no user opt-out toggle in Tools).
 * - Uses IMPORTANCE_MIN + VISIBILITY_SECRET + setOngoing(false) + serviceRunning guard so:
 *   (a) No status-bar icon at top of screen, hidden on lock screen,
 *   (b) Easily swipeable away on Android 13/14/15 and won't pop back up on App resume,
 *   (c) Includes a 1-tap "隱藏此列" action straight to this channel's system setting without
 *       affecting actual broadcast notifications.
 * - Zero-PII wake-up ping: always verifies against official GAS (script.google.com) before notifying.
 */
public class BroadcastPushService extends Service {

    public static final String CHANNEL_SERVICE_ID = "hyj_push_service_v1";
    private static final int FOREGROUND_NOTIF_ID = 909999;
    private static final int HIDE_ACTION_REQ_CODE = 909998;
    private static final long MIN_BACKOFF_MS = 3_000L;
    private static final long MAX_BACKOFF_MS = 60_000L;
    private static final long MIN_POLL_GAP_MS = 1_500L;

    private static volatile boolean serviceRunning = false;
    private static volatile boolean sseConnected = false;

    private volatile boolean running = false;
    private volatile HttpURLConnection activeConn = null;
    private volatile long lastPollMs = 0L;
    private Thread sseThread;
    private ConnectivityManager.NetworkCallback networkCallback;

    public static boolean isConnected() {
        return serviceRunning && sseConnected;
    }

    public static boolean isServiceRunning() {
        return serviceRunning;
    }

    public static void startIfAllowed(Context context) {
        if (context == null) return;
        if (!BroadcastNoticeManager.hasNotificationPermission(context)) return;
        // Already running in foreground -> skip redundant startForegroundService() so a swiped-away
        // minimal notification never pops back up on MainActivity.onResume().
        if (serviceRunning) return;
        try {
            Intent intent = new Intent(context.getApplicationContext(), BroadcastPushService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                Api26ServiceHelper.startForeground(context.getApplicationContext(), intent);
            } else {
                context.getApplicationContext().startService(intent);
            }
        } catch (Throwable e) {
            // Android 12+ may restrict background FGS start on boot; only flag failure if blocked while foreground/ready.
            if (BackgroundHealthMonitor.isAppInForeground()) {
                BackgroundHealthMonitor.recordServiceStartFailure(context, e.getClass().getSimpleName());
            }
        }
    }

    /**
     * Pure-JVM testable SSE line classifier:
     * returns "open", "message", "keepalive", or "".
     */
    static String parseSseEventType(String line) {
        if (line == null) return "";
        String trimmed = line.trim();
        if (!trimmed.startsWith("data:")) return "";
        String jsonStr = trimmed.substring(5).trim();
        if (jsonStr.isEmpty() || !jsonStr.startsWith("{")) return "";
        try {
            JSONObject obj = new JSONObject(jsonStr);
            return obj.optString("event", "").trim().toLowerCase(Locale.ROOT);
        } catch (Throwable ignored) {
            return "";
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        registerNetworkWatcher();
    }

    @SuppressWarnings("deprecation")
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!BroadcastNoticeManager.hasNotificationPermission(this)) {
            if (Build.VERSION.SDK_INT >= 26 && intent != null) {
                enterForeground();
                try {
                    stopForeground(true);
                } catch (Throwable ignored) {
                }
            }
            serviceRunning = false;
            sseConnected = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!enterForeground()) {
            serviceRunning = false;
            sseConnected = false;
            if (BackgroundHealthMonitor.isAppInForeground()) {
                BackgroundHealthMonitor.recordServiceStartFailure(this, "enterForeground_denied");
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        serviceRunning = true;
        BackgroundHealthMonitor.clearServiceStartFailure(this);
        ensureSseWorkerRunning();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = false;
        serviceRunning = false;
        sseConnected = false;
        unregisterNetworkWatcher();
        HttpURLConnection c = activeConn;
        activeConn = null;
        if (c != null) {
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
        }
        Thread t = sseThread;
        sseThread = null;
        if (t != null) {
            t.interrupt();
        }
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private boolean enterForeground() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && Build.VERSION.SDK_INT >= 26) {
                Api26ServiceChannelHelper.ensureSilentChannel(nm, CHANNEL_SERVICE_ID);
            }

            Intent openIntent = new Intent(this, MainActivity.class);
            openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(
                    this,
                    FOREGROUND_NOTIF_ID,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Notification.Builder b = (Build.VERSION.SDK_INT >= 26)
                    ? Api26ServiceChannelHelper.newBuilder(this, CHANNEL_SERVICE_ID)
                    : new Notification.Builder(this);

            b.setSmallIcon(R.drawable.ic_stat_ee)
                    .setColor(Color.parseColor("#2563EB"))
                    .setContentTitle("HYJ 刷題即時通知已連線")
                    .setContentText("左滑可收起，或點「隱藏此列」單獨關閉此提示（不影響廣播通知）")
                    .setOngoing(false)
                    .setShowWhen(false)
                    .setVisibility(Notification.VISIBILITY_SECRET)
                    .setContentIntent(pi);

            if (Build.VERSION.SDK_INT >= 26) {
                Intent hideChannelIntent = Api26ServiceChannelHelper.buildChannelSettingsIntent(
                        getPackageName(), CHANNEL_SERVICE_ID);
                PendingIntent hidePi = PendingIntent.getActivity(
                        this,
                        HIDE_ACTION_REQ_CODE,
                        hideChannelIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                );
                b.addAction(0, "🔕 隱藏此列", hidePi);
            } else {
                b.setPriority(Notification.PRIORITY_MIN);
            }

            Notification notif = b.build();
            if (Build.VERSION.SDK_INT >= 34) {
                Api34ForegroundHelper.startForegroundRemoteMessaging(this, FOREGROUND_NOTIF_ID, notif);
            } else {
                startForeground(FOREGROUND_NOTIF_ID, notif);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private synchronized void ensureSseWorkerRunning() {
        if (running && sseThread != null && sseThread.isAlive()) return;
        running = true;
        sseThread = new Thread(this::runSseLoop, "hyj-push-sse");
        sseThread.setDaemon(true);
        sseThread.start();
    }

    private void runSseLoop() {
        long backoffMs = MIN_BACKOFF_MS;
        final Context appCtx = getApplicationContext();

        while (running) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(BroadcastNoticeManager.PUSH_SSE_URL);
                conn = (HttpURLConnection) url.openConnection();
                activeConn = conn;
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(95000);
                conn.setRequestProperty("Accept", "text/event-stream");
                conn.setRequestProperty("Cache-Control", "no-cache");
                conn.setRequestProperty("User-Agent", "HYJ-Quiz-Android-Push/1.9.8");

                int code = conn.getResponseCode();
                if (code == 200) {
                    backoffMs = MIN_BACKOFF_MS;
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while (running && (line = br.readLine()) != null) {
                            String evt = parseSseEventType(line);
                            if ("open".equals(evt)) {
                                sseConnected = true;
                                BackgroundHealthMonitor.recordSseAlive(appCtx);
                                triggerVerifiedPoll(appCtx, false);
                            } else if ("message".equals(evt)) {
                                sseConnected = true;
                                BackgroundHealthMonitor.recordSseAlive(appCtx);
                                triggerVerifiedPoll(appCtx, true);
                            } else if ("keepalive".equals(evt)) {
                                sseConnected = true;
                                BackgroundHealthMonitor.recordSseAlive(appCtx);
                            }
                        }
                    }
                }
            } catch (Throwable err) {
                // Network switch / idle socket close / Doze sleep -> back off and reconnect cleanly.
                if (running) {
                    BackgroundHealthMonitor.recordBackgroundSseFailure(appCtx, err.getClass().getSimpleName());
                }
            } finally {
                sseConnected = false;
                activeConn = null;
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            }

            if (!running) break;
            try {
                Thread.sleep(backoffMs);
            } catch (InterruptedException ie) {
                backoffMs = MIN_BACKOFF_MS;
                continue;
            }
            backoffMs = Math.min(MAX_BACKOFF_MS, backoffMs * 2L);
        }
    }

    private void triggerVerifiedPoll(Context appCtx, boolean fromPushMessage) {
        long now = System.currentTimeMillis();
        if (!fromPushMessage && (now - lastPollMs < MIN_POLL_GAP_MS)) return;
        lastPollMs = now;
        try {
            int delivered = BroadcastNoticeManager.pollNowSync(appCtx);
            if (fromPushMessage) {
                BroadcastNoticeManager.notifyForegroundNewBroadcast();
                if (delivered == 0 && running) {
                    try {
                        Thread.sleep(1500L);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                    if (running) {
                        int retryDelivered = BroadcastNoticeManager.pollNowSync(appCtx);
                        if (retryDelivered > 0) {
                            BroadcastNoticeManager.notifyForegroundNewBroadcast();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private volatile Network currentActiveNetwork;

    private void disconnectActiveSocketForReconnect() {
        sseConnected = false;
        HttpURLConnection conn = activeConn;
        activeConn = null;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }
        Thread t = sseThread;
        if (t != null && running) {
            t.interrupt();
        }
    }

    private void registerNetworkWatcher() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    Network prev = currentActiveNetwork;
                    currentActiveNetwork = network;
                    if (!running) return;
                    if (activeConn == null) {
                        Thread t = sseThread;
                        if (t != null) t.interrupt();
                    } else if (prev != null && !prev.equals(network)) {
                        // Wi-Fi <-> cellular switch: close stale socket immediately instead of hanging 95s
                        disconnectActiveSocketForReconnect();
                    }
                }

                @Override
                public void onLost(Network network) {
                    if (network != null && network.equals(currentActiveNetwork)) {
                        currentActiveNetwork = null;
                    }
                    if (running) {
                        disconnectActiveSocketForReconnect();
                    }
                }
            };
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (Throwable ignored) {
        }
    }

    private void unregisterNetworkWatcher() {
        try {
            if (networkCallback != null) {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    cm.unregisterNetworkCallback(networkCallback);
                }
                networkCallback = null;
            }
        } catch (Throwable ignored) {
        }
    }

    private static final class Api26ServiceHelper {
        static void startForeground(Context ctx, Intent intent) {
            ctx.startForegroundService(intent);
        }
    }

    private static final class Api26ServiceChannelHelper {
        static void ensureSilentChannel(NotificationManager nm, String channelId) {
            NotificationChannel ch = new NotificationChannel(
                    channelId,
                    "⚡ 即時推播連線狀態",
                    NotificationManager.IMPORTANCE_MIN
            );
            ch.setDescription("維持系統公告即時連線（可單獨關閉此頻道來隱藏狀態列提示，完全不影響廣播通知送達）");
            ch.setShowBadge(false);
            ch.enableLights(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            ch.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            nm.createNotificationChannel(ch);
        }

        static Notification.Builder newBuilder(Context ctx, String channelId) {
            return new Notification.Builder(ctx, channelId);
        }

        static Intent buildChannelSettingsIntent(String packageName, String channelId) {
            Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, packageName);
            intent.putExtra(Settings.EXTRA_CHANNEL_ID, channelId);
            return intent;
        }
    }

    private static final class Api34ForegroundHelper {
        static void startForegroundRemoteMessaging(Service service, int id, Notification notification) {
            service.startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
        }
    }
}

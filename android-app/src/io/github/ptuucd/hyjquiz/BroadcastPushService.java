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

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import java.util.Locale;

/**
 * Ultra-lightweight persistent SSE Foreground Service (remoteMessaging) that delivers real-time
 * instant phone notifications within ~1-2 seconds whenever a broadcast is sent, even while the App
 * is closed or the screen is locked.
 *
 * Security model:
 * - The SSE stream carries ONLY a zero-PII wake-up ping (never user emails, tokens, or private bodies).
 * - On every wake-up ping, the service immediately queries the official GAS backend (script.google.com)
 *   with the user's synced session token before posting any notification, preventing any spoofing.
 */
public class BroadcastPushService extends Service {

    private static final String CHANNEL_SERVICE_ID = "hyj_push_service_v1";
    private static final int FOREGROUND_NOTIF_ID = 909999;
    private static final long MIN_BACKOFF_MS = 3_000L;
    private static final long MAX_BACKOFF_MS = 60_000L;
    private static final long MIN_POLL_GAP_MS = 1_500L;

    private volatile boolean running = false;
    private volatile HttpURLConnection activeConn = null;
    private volatile long lastPollMs = 0L;
    private Thread sseThread;
    private ConnectivityManager.NetworkCallback networkCallback;

    public static void startIfAllowed(Context context) {
        if (context == null) return;
        if (!BroadcastNoticeManager.isRealtimePushEnabled(context)) return;
        if (!BroadcastNoticeManager.hasNotificationPermission(context)) return;
        try {
            Intent intent = new Intent(context.getApplicationContext(), BroadcastPushService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                Api26ServiceHelper.startForeground(context.getApplicationContext(), intent);
            } else {
                context.getApplicationContext().startService(intent);
            }
        } catch (Throwable ignored) {
            // Android 12+ may restrict background FGS start on boot; AlarmManager fallback remains active.
        }
    }

    public static void stopServiceSafe(Context context) {
        if (context == null) return;
        try {
            context.getApplicationContext().stopService(
                    new Intent(context.getApplicationContext(), BroadcastPushService.class));
        } catch (Throwable ignored) {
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
        boolean allowed = BroadcastNoticeManager.isRealtimePushEnabled(this)
                && BroadcastNoticeManager.hasNotificationPermission(this);
        if (!allowed) {
            // Android 8+ requires startForeground() before stopSelf() if started via startForegroundService().
            if (Build.VERSION.SDK_INT >= 26 && intent != null) {
                enterForeground();
                try {
                    stopForeground(true);
                } catch (Throwable ignored) {
                }
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        enterForeground();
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
    private void enterForeground() {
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
                    .setContentTitle("HYJ 刷題即時通知連線中")
                    .setContentText("保持開啟即可即時接收新公告（可於系統設定隱藏此列）")
                    .setOngoing(true)
                    .setShowWhen(false)
                    .setContentIntent(pi);

            if (Build.VERSION.SDK_INT < 26) {
                b.setPriority(Notification.PRIORITY_MIN);
            }

            Notification notif = b.build();
            if (Build.VERSION.SDK_INT >= 34) {
                Api34ForegroundHelper.startForegroundRemoteMessaging(this, FOREGROUND_NOTIF_ID, notif);
            } else {
                startForeground(FOREGROUND_NOTIF_ID, notif);
            }
        } catch (Throwable ignored) {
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
            if (!BroadcastNoticeManager.isRealtimePushEnabled(appCtx)) {
                stopSelf();
                return;
            }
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
                conn.setRequestProperty("User-Agent", "HYJ-Quiz-Android-Push/1.5.6");

                int code = conn.getResponseCode();
                if (code == 200) {
                    backoffMs = MIN_BACKOFF_MS;
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while (running && (line = br.readLine()) != null) {
                            String evt = parseSseEventType(line);
                            if ("open".equals(evt)) {
                                triggerVerifiedPoll(appCtx, false);
                            } else if ("message".equals(evt)) {
                                triggerVerifiedPoll(appCtx, true);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
                // Network switch / idle socket close / Doze sleep -> back off and reconnect cleanly.
            } finally {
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
                // Woken up early by network reconnect!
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
                // Immediately nudge open WebView so the confirmation modal pops right away!
                BroadcastNoticeManager.notifyForegroundNewBroadcast();
                // Safety retry if Google Sheets had brief read-after-write lag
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

    private void registerNetworkWatcher() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    Thread t = sseThread;
                    // Only interrupt while sleeping in backoff (never disturb an active live SSE socket)
                    if (t != null && running && activeConn == null) {
                        t.interrupt();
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
            ch.setDescription("維持與系統廣播的即時連線（可於系統設定中隱藏此提示，不影響廣播通知送達）");
            ch.setShowBadge(false);
            ch.enableLights(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }

        static Notification.Builder newBuilder(Context ctx, String channelId) {
            return new Notification.Builder(ctx, channelId);
        }
    }

    private static final class Api34ForegroundHelper {
        static void startForegroundRemoteMessaging(Service service, int id, Notification notification) {
            service.startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
        }
    }
}

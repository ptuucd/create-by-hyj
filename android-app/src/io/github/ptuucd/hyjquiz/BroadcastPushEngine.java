package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Silent, zero-notification-bar real-time push listener for HYJ Quiz App.
 *
 * - Always enabled automatically (no user opt-out toggle, no persistent "連線中" status-bar card).
 * - Maintains an ultra-lightweight HTTPS SSE stream while the process is active in foreground
 *   or background RAM, delivering verified GAS broadcast notifications within ~1-2 seconds.
 * - Automatically paired with adaptive silent AlarmManager self-healing wakeups in
 *   BroadcastNoticeManager & ReminderReceiver whenever Android freezes background processes.
 * - Security: never trusts SSE payload text; always verifies against official GAS (script.google.com).
 */
public final class BroadcastPushEngine {

    private static final long MIN_BACKOFF_MS = 3_000L;
    private static final long MAX_BACKOFF_MS = 60_000L;
    private static final long MIN_POLL_GAP_MS = 1_500L;

    private static volatile boolean running = false;
    private static volatile boolean sseConnected = false;
    private static volatile HttpURLConnection activeConn = null;
    private static volatile long lastPollMs = 0L;
    private static volatile Context appContext = null;
    private static Thread sseThread = null;
    private static boolean networkWatcherRegistered = false;

    private BroadcastPushEngine() {
    }

    public static boolean isConnected() {
        return running && sseConnected;
    }

    public static synchronized void ensureRunning(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        appContext = appCtx;
        BroadcastNoticeManager.cleanupLegacyPushServiceChannel(appCtx);
        registerNetworkWatcherOnce(appCtx);

        if (running && sseThread != null && sseThread.isAlive()) {
            return;
        }
        running = true;
        sseThread = new Thread(BroadcastPushEngine::runSseLoop, "hyj-silent-push-sse");
        sseThread.setDaemon(true);
        sseThread.start();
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

    private static void runSseLoop() {
        long backoffMs = MIN_BACKOFF_MS;

        while (running) {
            Context appCtx = appContext;
            if (appCtx == null) return;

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
                conn.setRequestProperty("User-Agent", "HYJ-Quiz-Android-Push/1.5.7");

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
                                triggerVerifiedPoll(appCtx, false);
                            } else if ("message".equals(evt)) {
                                sseConnected = true;
                                triggerVerifiedPoll(appCtx, true);
                            } else if ("keepalive".equals(evt)) {
                                sseConnected = true;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
                // Network switch / idle socket close / OS background freeze -> back off cleanly.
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
                // Woken early by network availability callback
                backoffMs = MIN_BACKOFF_MS;
                continue;
            }
            backoffMs = Math.min(MAX_BACKOFF_MS, backoffMs * 2L);
        }
    }

    private static void triggerVerifiedPoll(Context appCtx, boolean fromPushMessage) {
        long now = System.currentTimeMillis();
        if (!fromPushMessage && (now - lastPollMs < MIN_POLL_GAP_MS)) return;
        lastPollMs = now;
        try {
            int delivered = BroadcastNoticeManager.pollNowSync(appCtx);
            if (fromPushMessage) {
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

    private static void registerNetworkWatcherOnce(Context appCtx) {
        if (networkWatcherRegistered) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    Thread t = sseThread;
                    // Only interrupt while sleeping in reconnect backoff (never disturb an active live socket)
                    if (t != null && running && activeConn == null) {
                        t.interrupt();
                    }
                }
            });
            networkWatcherRegistered = true;
        } catch (Throwable ignored) {
        }
    }
}

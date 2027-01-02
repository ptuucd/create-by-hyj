package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Native Android Broadcast Notification engine for HYJ Quiz App:
 * - Delivers App-targeted ([APP]) and All-platform broadcast messages as real high-priority
 *   Android system notifications (heads-up banner + expandable BigTextStyle + sound/vibration)
 * - Runs lightweight background polling every 15 minutes (survives Doze & device reboots)
 * - Automatically syncs read/dismissed receipts back to the website GAS backend when tapped or dismissed
 * - Provides Android 13+ POST_NOTIFICATIONS & system notification settings guidance helpers
 */
public final class BroadcastNoticeManager {

    public static final String CHANNEL_ID = "hyj_broadcast_notices_v1";
    public static final String PUSH_TOPIC = "hyj_quiz_push_7f3a9d2e5c1b84e6";
    public static final String PUSH_PUBLISH_URL = "https://ntfy.sh/" + PUSH_TOPIC;
    public static final String PUSH_SSE_URL = "https://ntfy.sh/" + PUSH_TOPIC + "/sse";
    public static final String ACTION_POLL_BROADCASTS = "io.github.ptuucd.hyjquiz.ACTION_POLL_BROADCASTS";
    public static final String ACTION_DISMISS_BROADCAST = "io.github.ptuucd.hyjquiz.ACTION_DISMISS_BROADCAST";

    public static final String EXTRA_NOTICE_ID = "extra_broadcast_notice_id";
    public static final String EXTRA_NOTICE_TITLE = "extra_broadcast_notice_title";
    public static final String EXTRA_NOTICE_MESSAGE = "extra_broadcast_notice_message";
    public static final String EXTRA_NOTICE_TARGET_TYPE = "extra_broadcast_target_type";
    public static final String EXTRA_FROM_ACTION_BTN = "extra_broadcast_from_action_btn";

    private static final String DEFAULT_SYNC_API_URL =
            "https://script.google.com/macros/s/AKfycbz7-YJ0PqHhZn7QBW7GVpiZwtcacUQ5qPk0GMUql5UwYOFiyoPj_LKBifTOMAMs7Yes/exec";

    private static final String PREFS_NAME = "hyj_broadcast_prefs";
    private static final String KEY_API_URL = "sync_api_url";
    private static final String KEY_USER_TOKEN = "sync_user_token";
    private static final String KEY_OWNER_JWT = "sync_owner_jwt";
    private static final String KEY_DELIVERED_IDS = "delivered_notice_ids_json";
    private static final String KEY_CONFIRMED_IDS = "confirmed_notice_ids_json";
    private static final String KEY_PERM_PROMPT_ASKED = "notif_perm_prompt_asked_v1";

    private static final int ALARM_REQ_POLL = 900001;
    private static final int NOTIFY_ID_BASE = 910000;
    static final long POLL_INTERVAL_INTERACTIVE_MS = 10L * 60L * 1000L; // 10 min fallback when SSE is disconnected & screen on
    static final long POLL_INTERVAL_IDLE_MS = 30L * 60L * 1000L;        // 30 min fallback when screen is off / Doze
    static final long POLL_INTERVAL_SSE_LIVE_MS = 30L * 60L * 1000L;    // 30 min low-power self-heal when SSE is already live
    private static final int MAX_STORED_DELIVERED = 150;
    private static final int MAX_REDIRECTS = 4;

    private static final String PERM_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

    private static volatile Runnable foregroundNewNoticeListener;

    private BroadcastNoticeManager() {
    }

    public static void setForegroundNewNoticeListener(Runnable listener) {
        foregroundNewNoticeListener = listener;
    }

    static long computeNextPollDelayMs(boolean isInteractive) {
        return computeNextPollDelayMs(isInteractive, false);
    }

    static long computeNextPollDelayMs(boolean isInteractive, boolean sseLive) {
        if (sseLive) return POLL_INTERVAL_SSE_LIVE_MS;
        return isInteractive ? POLL_INTERVAL_INTERACTIVE_MS : POLL_INTERVAL_IDLE_MS;
    }

    static final class ParsedNotice {
        final String platform; // "app", "web", or "both"
        final String cleanTitle;

        ParsedNotice(String platform, String cleanTitle) {
            this.platform = platform;
            this.cleanTitle = cleanTitle;
        }
    }

    /**
     * Pure-JVM testable parser for [APP] / [WEB] title routing tags.
     */
    static ParsedNotice parseNoticeTitle(String rawTitle) {
        String s = rawTitle != null ? rawTitle.trim() : "";
        if (s.isEmpty()) {
            return new ParsedNotice("both", "系統廣播通知");
        }
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("[app]")) {
            String clean = s.substring(5).trim();
            return new ParsedNotice("app", clean.isEmpty() ? "App 專屬通知" : clean);
        }
        if (lower.startsWith("[web]")) {
            String clean = s.substring(5).trim();
            return new ParsedNotice("web", clean.isEmpty() ? "系統公告通知" : clean);
        }
        return new ParsedNotice("both", s);
    }

    static boolean shouldDeliverToApp(String platform) {
        return "app".equalsIgnoreCase(platform) || "both".equalsIgnoreCase(platform);
    }

    static boolean isTrustedSyncApiUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            URL u = new URL(url.trim());
            if (!"https".equalsIgnoreCase(u.getProtocol())) return false;
            String h = u.getHost() != null ? u.getHost().toLowerCase(Locale.ROOT) : "";
            return h.equals("script.google.com") || h.equals("script.googleusercontent.com");
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void ensureNotificationChannel(Context context) {
        if (context == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    Api26ChannelHelper.ensureChannel(nm, CHANNEL_ID);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static boolean hasNotificationPermission(Context context) {
        if (context == null) return true;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && !nm.areNotificationsEnabled()) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= 33) {
                return context.checkSelfPermission(PERM_POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
            }
            return true;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static boolean canAskRuntimeNotificationPermission(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 33) return false;
        try {
            if (activity.checkSelfPermission(PERM_POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            SharedPreferences prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            boolean askedBefore = prefs.getBoolean(KEY_PERM_PROMPT_ASKED, false);
            return !askedBefore || activity.shouldShowRequestPermissionRationale(PERM_POST_NOTIFICATIONS);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void requestNotificationPermissionOrSettings(Activity activity, int requestCode) {
        if (activity == null) return;
        if (Build.VERSION.SDK_INT >= 33 && canAskRuntimeNotificationPermission(activity)) {
            try {
                activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_PERM_PROMPT_ASKED, true)
                        .apply();
                activity.requestPermissions(new String[]{PERM_POST_NOTIFICATIONS}, requestCode);
                return;
            } catch (Throwable ignored) {
            }
        }
        openNotificationSettings(activity);
    }

    public static void openNotificationSettings(Context context) {
        if (context == null) return;
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 26) {
                intent = Api26SettingsHelper.buildNotificationSettingsIntent(context.getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + context.getPackageName()));
            }
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
        } catch (Throwable ignored) {
            try {
                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + context.getPackageName()));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(fallback);
            } catch (Throwable ignored2) {
            }
        }
    }

    public static synchronized void saveSyncCredentials(Context context, String apiUrl, String token) {
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor ed = prefs.edit();
        if (apiUrl != null && isTrustedSyncApiUrl(apiUrl)) {
            ed.putString(KEY_API_URL, apiUrl.trim());
        }
        if (token != null) {
            ed.putString(KEY_USER_TOKEN, token.trim());
        }
        ed.apply();
    }

    static String getSyncApiUrl(Context context) {
        try {
            String saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_API_URL, "");
            if (isTrustedSyncApiUrl(saved)) {
                return saved.trim();
            }
        } catch (Throwable ignored) {
        }
        return DEFAULT_SYNC_API_URL;
    }

    static String getUserToken(Context context) {
        try {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_USER_TOKEN, "");
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static synchronized void saveOwnerJwt(Context context, String ownerJwt) {
        if (context == null) return;
        String clean = ownerJwt == null ? "" : ownerJwt.trim();
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (clean.isEmpty()) {
            prefs.edit().remove(KEY_OWNER_JWT).apply();
        } else {
            prefs.edit().putString(KEY_OWNER_JWT, clean).apply();
        }
    }

    static String getOwnerJwt(Context context) {
        try {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_OWNER_JWT, "");
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static synchronized boolean isAlreadyDelivered(Context context, String noticeId) {
        if (noticeId == null || noticeId.isEmpty()) return true;
        return loadIdSet(context, KEY_DELIVERED_IDS).contains(noticeId);
    }

    public static synchronized boolean isConfirmedLocally(Context context, String noticeId) {
        if (context == null || noticeId == null || noticeId.trim().isEmpty()) return false;
        return loadIdSet(context, KEY_CONFIRMED_IDS).contains(noticeId.trim());
    }

    private static synchronized void markDeliveredLocally(Context context, String noticeId) {
        addIdToSet(context, KEY_DELIVERED_IDS, noticeId);
    }

    private static synchronized void markConfirmedLocally(Context context, String noticeId) {
        addIdToSet(context, KEY_CONFIRMED_IDS, noticeId);
    }

    private static void addIdToSet(Context context, String prefKey, String noticeId) {
        if (context == null || noticeId == null || noticeId.trim().isEmpty()) return;
        Set<String> set = loadIdSet(context, prefKey);
        set.add(noticeId.trim());
        List<String> list = new ArrayList<>(set);
        if (list.size() > MAX_STORED_DELIVERED) {
            list = list.subList(list.size() - MAX_STORED_DELIVERED, list.size());
        }
        JSONArray arr = new JSONArray();
        for (String id : list) {
            arr.put(id);
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(prefKey, arr.toString())
                .apply();
    }

    private static Set<String> loadIdSet(Context context, String prefKey) {
        Set<String> out = new LinkedHashSet<>();
        try {
            String raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(prefKey, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "");
                if (!id.isEmpty()) out.add(id);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static int notificationIdFor(String noticeId) {
        int h = (noticeId != null ? noticeId.hashCode() : 0) & 0x7FFFFFFF;
        return NOTIFY_ID_BASE + (h % 50000);
    }

    /**
     * Posts a native Android status-bar / heads-up notification for a broadcast message.
     * Returns true if posted (or already delivered), false if OS notification permission is blocked.
     */
    @SuppressWarnings("deprecation")
    public static synchronized boolean showNotificationIfNew(Context context,
                                                             String noticeId,
                                                             String rawTitle,
                                                             String message,
                                                             String targetType,
                                                             boolean forceIfAlreadyDelivered) {
        if (context == null || noticeId == null || noticeId.trim().isEmpty()) return false;
        String cleanId = noticeId.trim();
        ParsedNotice parsed = parseNoticeTitle(rawTitle);
        if (!shouldDeliverToApp(parsed.platform)) return true;

        if (!forceIfAlreadyDelivered && isAlreadyDelivered(context, cleanId)) {
            return true;
        }
        if (!hasNotificationPermission(context)) {
            return false;
        }

        ensureNotificationChannel(context);

        int notifId = notificationIdFor(cleanId);
        String displayTitle = "📢 " + parsed.cleanTitle;
        String displayBody = (message != null && !message.trim().isEmpty())
                ? message.trim()
                : "點擊查看最新系統廣播內容";

        // Tap notification OR action button -> launch MainActivity & show mandatory "我收到了 / 我了解了" modal!
        // Swiping away the notification intentionally does NOT dismiss it on GAS, so opening the App later still shows the modal.
        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        openIntent.putExtra(EXTRA_NOTICE_ID, cleanId);
        openIntent.putExtra(EXTRA_NOTICE_TITLE, parsed.cleanTitle);
        openIntent.putExtra(EXTRA_NOTICE_MESSAGE, displayBody);
        openIntent.putExtra(EXTRA_NOTICE_TARGET_TYPE, targetType != null ? targetType : "all");
        PendingIntent contentPi = PendingIntent.getActivity(
                context,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification.Builder builder = (Build.VERSION.SDK_INT >= 26)
                ? Api26ChannelHelper.newBuilder(context, CHANNEL_ID)
                : new Notification.Builder(context);

        String subText = "specific".equalsIgnoreCase(targetType) ? "專屬系統通知"
                : ("registered".equalsIgnoreCase(targetType) ? "會員系統通知"
                : ("guest".equalsIgnoreCase(targetType) ? "訪客系統通知" : "HYJ 刷題通知"));

        CharSequence renderedNotifTitle = DiscordMarkdown.renderNotification(displayTitle);
        CharSequence renderedNotifBody = DiscordMarkdown.renderNotification(displayBody);
        builder.setSmallIcon(R.drawable.ic_stat_ee)
                .setColor(Color.parseColor("#2563EB"))
                .setContentTitle(renderedNotifTitle)
                .setContentText(renderedNotifBody)
                .setSubText(subText)
                .setStyle(new Notification.BigTextStyle().bigText(renderedNotifBody))
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .addAction(0, "👀 開啟並確認已讀", contentPi);

        if (Build.VERSION.SDK_INT < 26) {
            builder.setPriority(Notification.PRIORITY_HIGH)
                    .setDefaults(Notification.DEFAULT_ALL);
        }

        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(notifId, builder.build());
                markDeliveredLocally(context, cleanId);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static void cancelNotification(Context context, String noticeId) {
        if (context == null || noticeId == null || noticeId.isEmpty()) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(notificationIdFor(noticeId.trim()));
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called when the user confirms "我收到了 / 我了解了" inside the WebView modal,
     * clearing any status-bar notification and preventing duplicate buzzes.
     */
    public static void onNoticeConfirmedLocally(Context context, String noticeId) {
        if (context == null || noticeId == null || noticeId.trim().isEmpty()) return;
        String cleanId = noticeId.trim();
        markDeliveredLocally(context, cleanId);
        markConfirmedLocally(context, cleanId);
        cancelNotification(context, cleanId);
    }

    public static void notifyForegroundNewBroadcast() {
        Runnable listener = foregroundNewNoticeListener;
        if (listener != null) {
            try {
                listener.run();
            } catch (Throwable ignored) {
            }
        }
    }

    public static void cancelPeriodicPoll(Context context) {
        if (context == null) return;
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent intent = new Intent(context, ReminderReceiver.class);
            intent.setAction(ACTION_POLL_BROADCASTS);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    ALARM_REQ_POLL,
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
     * Schedules the next battery-friendly background self-heal wakeup via inexact AlarmManager.
     * Skips scheduling altogether if notification permission is denied (avoids pointless battery drain).
     */
    public static void schedulePeriodicPoll(Context context) {
        if (context == null) return;
        if (!hasNotificationPermission(context)) {
            cancelPeriodicPoll(context);
            return;
        }
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            boolean interactive = true;
            try {
                PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    interactive = pm.isInteractive();
                }
            } catch (Throwable ignored) {
            }
            boolean sseLive = BroadcastPushService.isConnected();
            Intent intent = new Intent(context, ReminderReceiver.class);
            intent.setAction(ACTION_POLL_BROADCASTS);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    ALARM_REQ_POLL,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            long triggerAt = System.currentTimeMillis() + computeNextPollDelayMs(interactive, sseLive);
            // Inexact setAndAllowWhileIdle preserves Doze batching & prevents OEM battery savers from throttling reminders
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Polls the official website GAS backend on a background thread for any new [APP] or all-platform notices
     * and posts native phone notifications immediately. Returns count of newly delivered notices.
     */
    public static int pollNowSync(Context context) {
        return pollNowSync(context, 10000, 12000);
    }

    public static int pollNowSync(Context context, int connectTimeoutMs, int readTimeoutMs) {
        if (context == null) return 0;

        String apiUrl = getSyncApiUrl(context);
        if (!isTrustedSyncApiUrl(apiUrl)) return 0;
        String token = getUserToken(context);

        int deliveredCount = 0;
        try {
            JSONObject req = new JSONObject();
            req.put("action", "getPlatformState");
            req.put("token", token != null ? token : "");
            req.put("hitPageId", "");
            req.put("includeProgress", false);

            String respText = postJsonToGas(apiUrl, req.toString(), connectTimeoutMs, readTimeoutMs);
            if (respText == null || respText.isEmpty()) return 0;

            JSONObject resp = new JSONObject(respText);
            if (!resp.optBoolean("ok", false)) return 0;

            JSONArray notices = resp.optJSONArray("notices");
            if (notices == null || notices.length() == 0) return 0;

            boolean hasPerm = hasNotificationPermission(context);
            for (int i = 0; i < notices.length(); i++) {
                JSONObject n = notices.optJSONObject(i);
                if (n == null) continue;
                String nid = n.optString("noticeId", "").trim();
                String title = n.optString("title", "系統廣播通知");
                String msg = n.optString("message", "");
                String targetType = n.optString("targetType", "all");
                if (nid.isEmpty() || isConfirmedLocally(context, nid)) continue;

                ParsedNotice parsed = parseNoticeTitle(title);
                if (shouldDeliverToApp(parsed.platform)) {
                    boolean wasNew = !isAlreadyDelivered(context, nid);
                    if (hasPerm) {
                        showNotificationIfNew(context, nid, title, msg, targetType, false);
                    }
                    if (wasNew) {
                        deliveredCount++;
                    }
                }
            }
            if (deliveredCount > 0) {
                notifyForegroundNewBroadcast();
            }
        } catch (Throwable ignored) {
        }
        return deliveredCount;
    }

    /**
     * Sends a read/dismissed receipt for a logged-in user back to GAS so admin.html updates ✅ 已讀.
     * Invoked ONLY after the user explicitly clicks "我收到了 / 我了解了" in the confirmation modal.
     */
    public static void dismissNoticeSync(Context context, String noticeId) {
        dismissNoticeSync(context, noticeId, 10000, 12000);
    }

    public static void dismissNoticeSync(Context context, String noticeId, int connectTimeoutMs, int readTimeoutMs) {
        if (context == null || noticeId == null || noticeId.trim().isEmpty()) return;
        String cleanId = noticeId.trim();
        markDeliveredLocally(context, cleanId);
        markConfirmedLocally(context, cleanId);
        cancelNotification(context, cleanId);

        String token = getUserToken(context);
        String apiUrl = getSyncApiUrl(context);
        if (token == null || token.isEmpty() || !isTrustedSyncApiUrl(apiUrl)) return;

        try {
            JSONObject req = new JSONObject();
            req.put("action", "dismissNotice");
            req.put("token", token);
            req.put("noticeId", cleanId);
            postJsonToGas(apiUrl, req.toString(), connectTimeoutMs, readTimeoutMs);
        } catch (Throwable ignored) {
        }
    }

    public static void dismissNoticeAsync(Context context, String noticeId) {
        if (context == null || noticeId == null || noticeId.trim().isEmpty()) return;
        final Context appCtx = context.getApplicationContext();
        final String cleanId = noticeId.trim();
        Thread t = new Thread(() -> dismissNoticeSync(appCtx, cleanId), "hyj-broadcast-dismiss");
        t.setDaemon(true);
        t.start();
    }

    public static void pollAsync(Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        Thread t = new Thread(() -> pollNowSync(appCtx), "hyj-broadcast-poll");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Publishes a zero-PII wake-up ping via native HttpURLConnection (no browser Origin header,
     * so ntfy.sh never blocks it with 403) so all listening App devices fetch from GAS within ~1-2s.
     */
    public static void publishPushWakeupAsync(String payloadJson) {
        final String body = (payloadJson != null && !payloadJson.trim().isEmpty())
                ? payloadJson.trim()
                : "{\"event\":\"broadcast\"}";
        Thread t = new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL u = new URL(PUSH_PUBLISH_URL);
                conn = (HttpURLConnection) u.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Content-Type", "text/plain;charset=utf-8");
                conn.setRequestProperty("User-Agent", "HYJ-Quiz-Android-Push/2.0.4");
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                    os.flush();
                }
                conn.getResponseCode();
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }, "hyj-broadcast-wakeup-pub");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Posts JSON to Google Apps Script Web App and safely follows GAS's 302/303 redirect to GET echo response.
     */
    static String postJsonToGas(String startUrl, String jsonBody, int connectTimeoutMs, int readTimeoutMs) {
        HttpURLConnection conn = null;
        try {
            String currentUrl = startUrl;
            boolean usePost = true;
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (!isTrustedSyncApiUrl(currentUrl)) return null;
                URL u = new URL(currentUrl);
                conn = (HttpURLConnection) u.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(Math.max(1500, connectTimeoutMs));
                conn.setReadTimeout(Math.max(1500, readTimeoutMs));
                conn.setRequestProperty("User-Agent", "HYJ-Quiz-Android-Broadcast");

                if (usePost) {
                    conn.setRequestMethod("POST");
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "text/plain;charset=utf-8");
                    byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(payload);
                        os.flush();
                    }
                } else {
                    conn.setRequestMethod("GET");
                }

                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == HttpURLConnection.HTTP_SEE_OTHER
                        || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.isEmpty()) return null;
                    currentUrl = new URL(u, loc).toString();
                    usePost = false; // GAS redirects POST -> GET echo URL
                    continue;
                }
                if (code != 200) return null;

                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line);
                    }
                }
                return sb.toString();
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return null;
    }

    private static final class Api26ChannelHelper {
        static void ensureChannel(NotificationManager nm, String channelId) {
            NotificationChannel ch = new NotificationChannel(
                    channelId,
                    "📢 系統廣播通知",
                    NotificationManager.IMPORTANCE_HIGH
            );
            ch.setDescription("接收系統重要公告與推播訊息通知");
            ch.enableLights(true);
            ch.setLightColor(Color.parseColor("#3B82F6"));
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 220, 120, 220});
            nm.createNotificationChannel(ch);
        }

        static Notification.Builder newBuilder(Context context, String channelId) {
            return new Notification.Builder(context, channelId);
        }
    }

    private static final class Api26SettingsHelper {
        static Intent buildNotificationSettingsIntent(String packageName) {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, packageName);
            return intent;
        }
    }
}

package io.github.ptuucd.hyjquiz;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Manages custom-titled study reminders with persistent repeating alerts until marked done.
 */
public final class ReminderManager {

    public static final String ACTION_REMINDER_TRIGGER = "io.github.ptuucd.hyjquiz.ACTION_REMINDER_TRIGGER";
    public static final String ACTION_MARK_DONE = "io.github.ptuucd.hyjquiz.ACTION_MARK_DONE";
    public static final String ACTION_REMINDERS_CHANGED = "io.github.ptuucd.hyjquiz.ACTION_REMINDERS_CHANGED";
    public static final String EXTRA_REMINDER_ID = "reminder_id";

    public static final String CHANNEL_ID = "hyj_study_reminders";
    private static final String PREFS_NAME = "hyj_reminders_prefs";
    private static final String KEY_ITEMS_JSON = "reminder_items_json";
    private static final String KEY_NEXT_ID = "reminder_next_id";

    private ReminderManager() {
    }

    public static final class ReminderItem {
        public int id;
        public String title;
        public int hour;
        public int minute;
        /** Repeat every N minutes while not marked complete today; 0 = once per day only */
        public int repeatIntervalMinutes;
        public boolean enabled;
        /** yyyy-MM-dd when user last marked this item completed */
        public String completedDate;
        /** True once today's reminder has fired and user has not pressed Done yet */
        public boolean naggingActive;
        /** yyyy-MM-dd when this reminder last fired */
        public String lastFireDate;
        /** Number of notifications sent today while awaiting completion */
        public int snoozeCount;

        public ReminderItem() {
            this.title = "";
            this.hour = 20;
            this.minute = 30;
            this.repeatIntervalMinutes = 15;
            this.enabled = true;
            this.completedDate = "";
            this.naggingActive = false;
            this.lastFireDate = "";
            this.snoozeCount = 0;
        }

        public boolean isCompletedToday() {
            return getTodayDateString().equals(completedDate);
        }

        public boolean isPendingToday() {
            return enabled && naggingActive && getTodayDateString().equals(lastFireDate) && !isCompletedToday();
        }

        public String formatTime() {
            return String.format(Locale.US, "%02d:%02d", hour, minute);
        }

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("title", title != null ? title : "");
                obj.put("hour", hour);
                obj.put("minute", minute);
                obj.put("repeatIntervalMinutes", repeatIntervalMinutes);
                obj.put("enabled", enabled);
                obj.put("completedDate", completedDate != null ? completedDate : "");
                obj.put("naggingActive", naggingActive);
                obj.put("lastFireDate", lastFireDate != null ? lastFireDate : "");
                obj.put("snoozeCount", snoozeCount);
            } catch (Throwable ignored) {
            }
            return obj;
        }

        public static ReminderItem fromJson(JSONObject obj) {
            ReminderItem item = new ReminderItem();
            if (obj == null) return item;
            item.id = obj.optInt("id", 100);
            item.title = obj.optString("title", "每日刷題");
            item.hour = clamp(obj.optInt("hour", 20), 0, 23);
            item.minute = clamp(obj.optInt("minute", 30), 0, 59);
            item.repeatIntervalMinutes = clamp(obj.optInt("repeatIntervalMinutes", 15), 0, 720);
            item.enabled = obj.optBoolean("enabled", true);
            item.completedDate = obj.optString("completedDate", "");
            item.naggingActive = obj.optBoolean("naggingActive", false);
            item.lastFireDate = obj.optString("lastFireDate", "");
            item.snoozeCount = Math.max(0, obj.optInt("snoozeCount", 0));
            return item;
        }
    }

    public static String getTodayDateString() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static synchronized List<ReminderItem> loadReminders(Context context) {
        List<ReminderItem> list = new ArrayList<>();
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_ITEMS_JSON, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj != null) {
                    list.add(ReminderItem.fromJson(obj));
                }
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    public static synchronized void saveReminders(Context context, List<ReminderItem> items) {
        JSONArray arr = new JSONArray();
        for (ReminderItem item : items) {
            arr.put(item.toJson());
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_ITEMS_JSON, arr.toString()).apply();
        notifyDataChanged(context);
    }

    public static synchronized int allocateId(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int next = prefs.getInt(KEY_NEXT_ID, 2001);
        prefs.edit().putInt(KEY_NEXT_ID, next + 1).apply();
        return next;
    }

    public static synchronized ReminderItem findById(Context context, int id) {
        for (ReminderItem item : loadReminders(context)) {
            if (item.id == id) return item;
        }
        return null;
    }

    public static synchronized int countPendingReminders(Context context) {
        int count = 0;
        for (ReminderItem item : loadReminders(context)) {
            if (item.isPendingToday()) {
                count++;
            }
        }
        return count;
    }

    public static synchronized void addOrUpdateReminder(Context context, ReminderItem item) {
        List<ReminderItem> items = loadReminders(context);
        if (item.id <= 0) {
            item.id = allocateId(context);
        }
        boolean replaced = false;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == item.id) {
                items.set(i, item);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            items.add(item);
        }
        saveReminders(context, items);

        if (item.enabled) {
            if (item.isPendingToday() && item.repeatIntervalMinutes > 0) {
                scheduleRepeatAlarm(context, item);
            } else {
                scheduleNextDailyAlarm(context, item);
            }
        } else {
            cancelAlarmAndNotification(context, item.id);
        }
    }

    public static synchronized void deleteReminder(Context context, int id) {
        List<ReminderItem> items = loadReminders(context);
        List<ReminderItem> remaining = new ArrayList<>();
        for (ReminderItem item : items) {
            if (item.id != id) {
                remaining.add(item);
            }
        }
        cancelAlarmAndNotification(context, id);
        saveReminders(context, remaining);
    }

    public static synchronized void setEnabled(Context context, int id, boolean enabled) {
        List<ReminderItem> items = loadReminders(context);
        for (ReminderItem item : items) {
            if (item.id == id) {
                item.enabled = enabled;
                if (!enabled) {
                    item.naggingActive = false;
                    item.snoozeCount = 0;
                    cancelAlarmAndNotification(context, id);
                } else {
                    scheduleNextDailyAlarm(context, item);
                }
                break;
            }
        }
        saveReminders(context, items);
    }

    public static synchronized ReminderItem markCompletedToday(Context context, int id) {
        List<ReminderItem> items = loadReminders(context);
        ReminderItem target = null;
        for (ReminderItem item : items) {
            if (item.id == id) {
                item.completedDate = getTodayDateString();
                item.naggingActive = false;
                item.snoozeCount = 0;
                target = item;
                break;
            }
        }
        cancelNotification(context, id);
        if (target != null) {
            saveReminders(context, items);
            if (target.enabled) {
                scheduleTomorrowDailyAlarm(context, target);
            } else {
                cancelAlarm(context, id);
            }
        }
        return target;
    }

    public static synchronized void resetTodayCompletion(Context context, int id) {
        List<ReminderItem> items = loadReminders(context);
        for (ReminderItem item : items) {
            if (item.id == id) {
                item.completedDate = "";
                item.naggingActive = false;
                item.snoozeCount = 0;
                if (item.enabled) {
                    scheduleNextDailyAlarm(context, item);
                }
                break;
            }
        }
        saveReminders(context, items);
    }

    /**
     * Called when an alarm triggers (either initial daily time or repeat-nag interval).
     */
    public static synchronized void handleAlarmTrigger(Context context, int id) {
        List<ReminderItem> items = loadReminders(context);
        ReminderItem target = null;
        for (ReminderItem item : items) {
            if (item.id == id) {
                target = item;
                break;
            }
        }
        if (target == null || !target.enabled) {
            cancelAlarm(context, id);
            return;
        }

        String today = getTodayDateString();
        if (today.equals(target.completedDate)) {
            // Already completed today -> silently advance to tomorrow
            target.naggingActive = false;
            target.snoozeCount = 0;
            saveReminders(context, items);
            scheduleTomorrowDailyAlarm(context, target);
            return;
        }

        if (!today.equals(target.lastFireDate)) {
            target.snoozeCount = 1;
        } else {
            target.snoozeCount = Math.max(1, target.snoozeCount + 1);
        }
        target.lastFireDate = today;
        target.naggingActive = true;
        saveReminders(context, items);

        // Display heads-up notification with direct "已完成" button
        showReminderNotification(context, target);

        // Schedule repeat reminder if user hasn't completed yet
        if (target.repeatIntervalMinutes > 0) {
            scheduleRepeatAlarm(context, target);
        } else {
            scheduleTomorrowDailyAlarm(context, target);
        }
    }

    public static synchronized void triggerTestReminderNow(Context context, int id) {
        handleAlarmTrigger(context, id);
    }

    public static synchronized void rescheduleAll(Context context) {
        List<ReminderItem> items = loadReminders(context);
        String today = getTodayDateString();
        boolean changed = false;
        for (ReminderItem item : items) {
            if (!item.enabled) {
                cancelAlarm(context, item.id);
                continue;
            }
            if (item.naggingActive && !today.equals(item.lastFireDate)) {
                // Previous day ended; reset nagging state for new day
                item.naggingActive = false;
                item.snoozeCount = 0;
                changed = true;
            }
            if (item.isPendingToday() && item.repeatIntervalMinutes > 0) {
                scheduleRepeatAlarm(context, item);
            } else if (item.isCompletedToday()) {
                scheduleTomorrowDailyAlarm(context, item);
            } else {
                scheduleNextDailyAlarm(context, item);
            }
        }
        if (changed) {
            saveReminders(context, items);
        }
    }

    public static boolean canScheduleExactAlarms(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return false;
        if (Build.VERSION.SDK_INT >= 31) {
            return Api31AlarmHelper.canScheduleExactAlarms(am);
        }
        return true;
    }

    public static void ensureNotificationChannel(Context context) {
        if (Build.VERSION.SDK_INT >= 26) {
            Api26NotificationHelper.ensureChannel(context);
        }
    }

    private static void scheduleNextDailyAlarm(Context context, ReminderItem item) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, item.hour);
        cal.set(Calendar.MINUTE, item.minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        if (item.isCompletedToday() || cal.getTimeInMillis() <= System.currentTimeMillis() + 1500L) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        scheduleAlarmAt(context, item.id, cal.getTimeInMillis());
    }

    private static void scheduleTomorrowDailyAlarm(Context context, ReminderItem item) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, 1);
        cal.set(Calendar.HOUR_OF_DAY, item.hour);
        cal.set(Calendar.MINUTE, item.minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        scheduleAlarmAt(context, item.id, cal.getTimeInMillis());
    }

    private static void scheduleRepeatAlarm(Context context, ReminderItem item) {
        long delayMs = Math.max(1, item.repeatIntervalMinutes) * 60_000L;
        scheduleAlarmAt(context, item.id, System.currentTimeMillis() + delayMs);
    }

    private static void scheduleAlarmAt(Context context, int id, long triggerAtMillis) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = buildTriggerPendingIntent(context, id);
        try {
            boolean exactAllowed = true;
            if (Build.VERSION.SDK_INT >= 31) {
                exactAllowed = Api31AlarmHelper.canScheduleExactAlarms(am);
            }
            if (exactAllowed) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            }
        } catch (SecurityException se) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cancelAlarm(Context context, int id) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            am.cancel(buildTriggerPendingIntent(context, id));
        } catch (Throwable ignored) {
        }
    }

    private static void cancelNotification(Context context, int id) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.cancel(id);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void cancelAlarmAndNotification(Context context, int id) {
        cancelAlarm(context, id);
        cancelNotification(context, id);
    }

    private static PendingIntent buildTriggerPendingIntent(Context context, int id) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction(ACTION_REMINDER_TRIGGER);
        intent.putExtra(EXTRA_REMINDER_ID, id);
        return PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent buildMarkDonePendingIntent(Context context, int id) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction(ACTION_MARK_DONE);
        intent.putExtra(EXTRA_REMINDER_ID, id);
        return PendingIntent.getBroadcast(
                context,
                id + 100000,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    @SuppressWarnings("deprecation")
    private static void showReminderNotification(Context context, ReminderItem item) {
        ensureNotificationChannel(context);

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        // Open MainActivity when tapping notification body
        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                context,
                item.id + 200000,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        // Open ReminderActivity when tapping "管理提醒"
        Intent manageIntent = new Intent(context, ReminderActivity.class);
        manageIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent managePi = PendingIntent.getActivity(
                context,
                item.id + 300000,
                manageIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        PendingIntent donePi = buildMarkDonePendingIntent(context, item.id);

        String displayTitle = "⚡ 刷題提醒：" + (item.title != null && !item.title.isEmpty() ? item.title : "每日刷題");
        String bodyText;
        if (item.repeatIntervalMinutes > 0) {
            if (item.snoozeCount <= 1) {
                bodyText = "該練習「" + item.title + "」囉！未按「已完成」前，每 "
                        + item.repeatIntervalMinutes + " 分鐘會再提醒一次。";
            } else {
                bodyText = "第 " + item.snoozeCount + " 次提醒：「" + item.title
                        + "」還沒完成喔！完成後請按下方「✓ 已完成」停止重複提醒。";
            }
        } else {
            bodyText = "該開始練習「" + item.title + "」囉！點此進入 HYJ 刷題。";
        }

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            builder = Api26NotificationHelper.createBuilder(context);
        } else {
            builder = new Notification.Builder(context);
            builder.setPriority(Notification.PRIORITY_HIGH);
            builder.setDefaults(Notification.DEFAULT_ALL);
        }

        builder.setSmallIcon(R.drawable.ic_stat_ee)
                .setColor(Color.parseColor("#2563EB"))
                .setContentTitle(displayTitle)
                .setContentText(bodyText)
                .setStyle(new Notification.BigTextStyle().bigText(bodyText))
                .setContentIntent(contentPi)
                .setAutoCancel(false)
                .setOnlyAlertOnce(false)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .addAction(new Notification.Action.Builder(
                        null, "✓ 已完成", donePi).build())
                .addAction(new Notification.Action.Builder(
                        null, "管理提醒", managePi).build());

        try {
            nm.notify(item.id, builder.build());
        } catch (SecurityException ignored) {
            // POST_NOTIFICATIONS not granted on Android 13+
        } catch (Throwable ignored) {
        }
    }

    private static void notifyDataChanged(Context context) {
        try {
            Intent intent = new Intent(ACTION_REMINDERS_CHANGED);
            intent.setPackage(context.getPackageName());
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {
        }
    }

    private static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    /**
     * Isolated API 26+ NotificationChannel helper.
     */
    private static final class Api26NotificationHelper {
        static void ensureChannel(Context context) {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel existing = nm.getNotificationChannel(CHANNEL_ID);
            if (existing != null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "HYJ 刷題提醒",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("自訂刷題題型排程與未完成重複提醒通知");
            channel.enableVibration(true);
            channel.enableLights(true);
            channel.setLightColor(Color.parseColor("#FACC15"));
            nm.createNotificationChannel(channel);
        }

        static Notification.Builder createBuilder(Context context) {
            return new Notification.Builder(context, CHANNEL_ID);
        }
    }

    /**
     * Isolated API 31+ AlarmManager exact-alarm check helper.
     */
    private static final class Api31AlarmHelper {
        static boolean canScheduleExactAlarms(AlarmManager am) {
            return am.canScheduleExactAlarms();
        }
    }
}

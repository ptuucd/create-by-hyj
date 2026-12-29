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
 * Manages flexible reminders (one-time date/time, custom weekdays, or daily) with custom
 * notification titles, selectable templates / custom message text, and repeating alerts until done.
 */
public final class ReminderManager {

    public static final String ACTION_REMINDER_TRIGGER = "io.github.ptuucd.hyjquiz.ACTION_REMINDER_TRIGGER";
    public static final String ACTION_MARK_DONE = "io.github.ptuucd.hyjquiz.ACTION_MARK_DONE";
    public static final String ACTION_DISMISS_TEST = "io.github.ptuucd.hyjquiz.ACTION_DISMISS_TEST";
    public static final String ACTION_REMINDERS_CHANGED = "io.github.ptuucd.hyjquiz.ACTION_REMINDERS_CHANGED";
    public static final String EXTRA_REMINDER_ID = "reminder_id";
    public static final String EXTRA_IS_REPEAT = "reminder_is_repeat";
    public static final String EXTRA_ORIGIN_DATE = "reminder_origin_date";
    private static final int TEST_NOTIFY_ID_OFFSET = 500000;

    public static final int MODE_ONCE = 0;
    public static final int MODE_DAILY = 1;
    public static final int MODE_WEEKLY = 2;

    /** All 7 days bitmask (Sun=bit0 .. Sat=bit6) */
    public static final int ALL_WEEKDAYS_MASK = 0b1111111;
    /** Mon-Fri bitmask */
    public static final int WORKDAYS_MASK = 0b0111110;

    public static final String CHANNEL_ID = "hyj_study_reminders";
    private static final String PREFS_NAME = "hyj_reminders_prefs";
    private static final String KEY_ITEMS_JSON = "reminder_items_json";
    private static final String KEY_NEXT_ID = "reminder_next_id";

    public static final String[][] MESSAGE_TEMPLATES = {
            {"quiz", "⚡ 刷題模式", "該練習「{title}」囉！未按完成前每 {interval} 分鐘再提醒一次 💪"},
            {"gentle", "📝 溫柔提醒", "記得處理「{title}」喔～完成後請點下方「✓ 已完成」"},
            {"strict", "🔥 嚴格催促", "⚠️ 第 {count} 次提醒！「{title}」還沒完成，趕快開始！"},
            {"simple", "🎯 簡潔提示", "提醒事項：{title}（尚未完成）"}
    };

    private static final String[] WEEKDAY_LABELS = {"日", "一", "二", "三", "四", "五", "六"};

    private ReminderManager() {
    }

    public static final class ReminderItem {
        public int id;
        public String title;
        /** MODE_ONCE (0), MODE_DAILY (1), or MODE_WEEKLY (2) */
        public int scheduleMode;
        /** Used when scheduleMode == MODE_ONCE (1-based month: 1..12) */
        public int year;
        public int month;
        public int dayOfMonth;
        /** Bitmask for MODE_WEEKLY: bit 0=Sun, 1=Mon, ..., 6=Sat */
        public int weekdaysMask;
        public int hour;
        public int minute;
        /** Repeat every N minutes while not marked complete; 0 = single alert only */
        public int repeatIntervalMinutes;
        /** Custom notification body text (supports {title}, {interval}, {count}) */
        public String customMessage;
        /** Selected template id for UI highlighting */
        public String templateId;
        public boolean enabled;
        /** yyyy-MM-dd when user last marked this item completed */
        public String completedDate;
        /** yyyy-MM-dd when XP reward was last granted for completing this item (anti-farming) */
        public String lastRewardedDate;
        /** True once reminder has fired and user has not pressed Done yet */
        public boolean naggingActive;
        /** yyyy-MM-dd when this reminder last fired */
        public String lastFireDate;
        /** Number of notifications sent while awaiting completion */
        public int snoozeCount;

        public ReminderItem() {
            Calendar now = Calendar.getInstance();
            now.add(Calendar.MINUTE, 10);
            this.title = "";
            this.scheduleMode = MODE_ONCE;
            this.year = now.get(Calendar.YEAR);
            this.month = now.get(Calendar.MONTH) + 1;
            this.dayOfMonth = now.get(Calendar.DAY_OF_MONTH);
            this.weekdaysMask = WORKDAYS_MASK;
            this.hour = now.get(Calendar.HOUR_OF_DAY);
            this.minute = now.get(Calendar.MINUTE);
            this.repeatIntervalMinutes = 15;
            this.customMessage = MESSAGE_TEMPLATES[1][2];
            this.templateId = MESSAGE_TEMPLATES[1][0];
            this.enabled = true;
            this.completedDate = "";
            this.lastRewardedDate = "";
            this.naggingActive = false;
            this.lastFireDate = "";
            this.snoozeCount = 0;
        }

        public boolean isCompleted() {
            if (scheduleMode == MODE_ONCE) {
                return completedDate != null && !completedDate.isEmpty() && !enabled;
            }
            return getTodayDateString().equals(completedDate);
        }

        public boolean isPendingNow() {
            if (!enabled || !naggingActive) return false;
            if (scheduleMode == MODE_ONCE) {
                return completedDate == null || completedDate.isEmpty();
            }
            return getTodayDateString().equals(lastFireDate) && !getTodayDateString().equals(completedDate);
        }

        public String formatTime() {
            return String.format(Locale.US, "%02d:%02d", hour, minute);
        }

        public String formatDate() {
            return String.format(Locale.US, "%04d/%02d/%02d", year, month, dayOfMonth);
        }

        public String formatScheduleSummary() {
            if (scheduleMode == MODE_ONCE) {
                return "單次 " + formatDate() + " " + formatTime();
            } else if (scheduleMode == MODE_WEEKLY) {
                if ((weekdaysMask & ALL_WEEKDAYS_MASK) == ALL_WEEKDAYS_MASK) {
                    return "每天 " + formatTime();
                }
                return "每週" + formatWeekdays(weekdaysMask) + " " + formatTime();
            } else {
                return "每天 " + formatTime();
            }
        }

        public long getOnceTriggerMillis() {
            Calendar cal = Calendar.getInstance();
            cal.clear();
            cal.set(year, Math.max(0, month - 1), dayOfMonth, hour, minute, 0);
            return cal.getTimeInMillis();
        }

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("title", title != null ? title : "");
                obj.put("scheduleMode", scheduleMode);
                obj.put("year", year);
                obj.put("month", month);
                obj.put("dayOfMonth", dayOfMonth);
                obj.put("weekdaysMask", weekdaysMask);
                obj.put("hour", hour);
                obj.put("minute", minute);
                obj.put("repeatIntervalMinutes", repeatIntervalMinutes);
                obj.put("customMessage", customMessage != null ? customMessage : "");
                obj.put("templateId", templateId != null ? templateId : "custom");
                obj.put("enabled", enabled);
                obj.put("completedDate", completedDate != null ? completedDate : "");
                obj.put("lastRewardedDate", lastRewardedDate != null ? lastRewardedDate : "");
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
            Calendar now = Calendar.getInstance();
            item.id = obj.optInt("id", 100);
            item.title = obj.optString("title", "提醒事項");
            // Backward compatibility: v1.1.0/v1.1.1 items did not store scheduleMode and were daily
            item.scheduleMode = obj.has("scheduleMode")
                    ? clamp(obj.optInt("scheduleMode", MODE_ONCE), MODE_ONCE, MODE_WEEKLY)
                    : MODE_DAILY;
            item.year = obj.optInt("year", now.get(Calendar.YEAR));
            item.month = clamp(obj.optInt("month", now.get(Calendar.MONTH) + 1), 1, 12);
            item.dayOfMonth = clamp(obj.optInt("dayOfMonth", now.get(Calendar.DAY_OF_MONTH)), 1, 31);
            item.weekdaysMask = obj.optInt("weekdaysMask", WORKDAYS_MASK) & ALL_WEEKDAYS_MASK;
            item.hour = clamp(obj.optInt("hour", 20), 0, 23);
            item.minute = clamp(obj.optInt("minute", 30), 0, 59);
            item.repeatIntervalMinutes = clamp(obj.optInt("repeatIntervalMinutes", 15), 0, 720);
            item.customMessage = obj.has("customMessage")
                    ? obj.optString("customMessage", "")
                    : MESSAGE_TEMPLATES[0][2];
            item.templateId = obj.optString("templateId", "custom");
            item.enabled = obj.optBoolean("enabled", true);
            item.completedDate = obj.optString("completedDate", "");
            item.lastRewardedDate = obj.optString("lastRewardedDate", "");
            item.naggingActive = obj.optBoolean("naggingActive", false);
            item.lastFireDate = obj.optString("lastFireDate", "");
            item.snoozeCount = Math.max(0, obj.optInt("snoozeCount", 0));
            return item;
        }
    }

    public static String formatWeekdays(int mask) {
        if ((mask & ALL_WEEKDAYS_MASK) == ALL_WEEKDAYS_MASK) return "每天";
        if (mask == WORKDAYS_MASK) return "一至五";
        if (mask == 0b1000001) return "六、日";
        StringBuilder sb = new StringBuilder();
        // Display Mon..Sat..Sun order (natural in Taiwan)
        int[] order = {1, 2, 3, 4, 5, 6, 0};
        for (int bit : order) {
            if ((mask & (1 << bit)) != 0) {
                if (sb.length() > 0) sb.append("、");
                sb.append(WEEKDAY_LABELS[bit]);
            }
        }
        return sb.length() > 0 ? sb.toString() : "未選擇";
    }

    public static String formatNotificationTitle(ReminderItem item) {
        String t = (item != null && item.title != null) ? item.title.trim() : "";
        return t.isEmpty() ? "提醒事項" : t;
    }

    public static String formatNotificationBody(ReminderItem item) {
        if (item == null) return "時間到了！";
        String title = formatNotificationTitle(item);
        int count = Math.max(1, item.snoozeCount);
        int interval = Math.max(0, item.repeatIntervalMinutes);

        String raw = item.customMessage != null ? item.customMessage.trim() : "";
        if (raw.isEmpty()) {
            if (interval > 0) {
                return "時間到了！未按「✓ 已完成」前，每 " + interval + " 分鐘會再提醒一次。";
            }
            return "時間到了！完成後可點擊下方「✓ 已完成」。";
        }

        // If user selected a template with {interval} but chose interval == 0, clean gracefully
        if (interval == 0 && raw.contains("每 {interval} 分鐘")) {
            return "該練習「" + title + "」囉！完成後可點擊下方「✓ 已完成」。";
        }

        return raw
                .replace("{title}", title)
                .replace("{interval}", String.valueOf(interval))
                .replace("{count}", String.valueOf(count));
    }

    public static String getTodayDateString() {
        return formatDateString(System.currentTimeMillis());
    }

    public static String formatDateString(long epochMillis) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(epochMillis));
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

    public static synchronized int countPendingReminders(Context context) {
        int count = 0;
        for (ReminderItem item : loadReminders(context)) {
            if (item.isPendingNow()) {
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
            if (item.isPendingNow() && item.repeatIntervalMinutes > 0) {
                scheduleRepeatAlarm(context, item);
            } else {
                cancelNotification(context, item.id);
                scheduleNextAlarm(context, item, false);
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
                    item.naggingActive = false;
                    item.snoozeCount = 0;
                    if (item.scheduleMode == MODE_ONCE) {
                        item.completedDate = "";
                        // If re-enabling a past one-time reminder, roll its date forward smoothly
                        if (item.getOnceTriggerMillis() <= System.currentTimeMillis() + 1500L) {
                            Calendar next = Calendar.getInstance();
                            next.set(Calendar.HOUR_OF_DAY, item.hour);
                            next.set(Calendar.MINUTE, item.minute);
                            next.set(Calendar.SECOND, 0);
                            next.set(Calendar.MILLISECOND, 0);
                            if (next.getTimeInMillis() <= System.currentTimeMillis() + 1500L) {
                                next.add(Calendar.DAY_OF_YEAR, 1);
                            }
                            item.year = next.get(Calendar.YEAR);
                            item.month = next.get(Calendar.MONTH) + 1;
                            item.dayOfMonth = next.get(Calendar.DAY_OF_MONTH);
                        }
                    }
                    scheduleNextAlarm(context, item, false);
                }
                break;
            }
        }
        saveReminders(context, items);
    }

    public static ReminderItem markCompletedToday(Context context, int id) {
        return markCompletedToday(context, id, null);
    }

    public static ReminderItem markCompletedToday(Context context, int id, String originDate) {
        ReminderItem target = null;
        boolean shouldReward = false;
        synchronized (ReminderManager.class) {
            List<ReminderItem> items = loadReminders(context);
            String today = getTodayDateString();
            boolean crossedMidnight = originDate != null && !originDate.trim().isEmpty()
                    && !today.equals(originDate.trim());
            for (ReminderItem item : items) {
                if (item.id == id) {
                    item.naggingActive = false;
                    item.snoozeCount = 0;
                    if (item.scheduleMode == MODE_ONCE) {
                        item.completedDate = today;
                        item.enabled = false;
                    } else if (crossedMidnight) {
                        // Dismissing yesterday's late-night reminder after 00:00 -> record yesterday, do NOT skip today!
                        item.completedDate = originDate.trim();
                    } else {
                        item.completedDate = today;
                    }
                    String rewardKey = crossedMidnight ? originDate.trim() : today;
                    if (!rewardKey.equals(item.lastRewardedDate)) {
                        item.lastRewardedDate = rewardKey;
                        shouldReward = true;
                    }
                    target = item;
                    break;
                }
            }
            cancelNotification(context, id);
            if (target != null) {
                saveReminders(context, items);
                if (target.enabled) {
                    scheduleNextAlarm(context, target, today.equals(target.completedDate));
                } else {
                    cancelAlarm(context, id);
                }
            }
        }
        // Award pet EXP & refresh widget strictly outside ReminderManager.class lock to prevent lock inversion
        if (target != null && shouldReward) {
            try {
                EEPetManager.rewardStudyMilestone(context, 12, 8);
                HYJHomeWidgetProvider.requestUpdate(context);
            } catch (Throwable ignored) {
            }
        }
        return target;
    }

    public static synchronized void resetCompletion(Context context, int id) {
        List<ReminderItem> items = loadReminders(context);
        for (ReminderItem item : items) {
            if (item.id == id) {
                item.completedDate = "";
                item.naggingActive = false;
                item.snoozeCount = 0;
                if (item.scheduleMode == MODE_ONCE) {
                    item.enabled = true;
                    if (item.getOnceTriggerMillis() <= System.currentTimeMillis() + 1500L) {
                        Calendar next = Calendar.getInstance();
                        next.add(Calendar.MINUTE, 5);
                        item.year = next.get(Calendar.YEAR);
                        item.month = next.get(Calendar.MONTH) + 1;
                        item.dayOfMonth = next.get(Calendar.DAY_OF_MONTH);
                        item.hour = next.get(Calendar.HOUR_OF_DAY);
                        item.minute = next.get(Calendar.MINUTE);
                    }
                }
                if (item.enabled) {
                    scheduleNextAlarm(context, item, false);
                }
                break;
            }
        }
        saveReminders(context, items);
    }

    /**
     * Called when an alarm triggers (either initial scheduled time or repeat-nag interval).
     */
    public static synchronized void handleAlarmTrigger(Context context, int id) {
        handleAlarmTrigger(context, id, false, "");
    }

    public static synchronized void handleAlarmTrigger(Context context, int id, boolean isRepeat, String originDate) {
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
        if (target.scheduleMode == MODE_ONCE) {
            if (target.completedDate != null && !target.completedDate.isEmpty()) {
                target.enabled = false;
                target.naggingActive = false;
                saveReminders(context, items);
                cancelAlarm(context, id);
                return;
            }
            target.snoozeCount = Math.max(1, target.snoozeCount + 1);
        } else {
            // Stale repeat-nag alarm from yesterday must not leak into a new day (e.g. non-scheduled weekday)
            if (isRepeat && originDate != null && !originDate.isEmpty() && !today.equals(originDate)) {
                target.naggingActive = false;
                target.snoozeCount = 0;
                saveReminders(context, items);
                scheduleNextAlarm(context, target, false);
                return;
            }
            if (today.equals(target.completedDate)) {
                target.naggingActive = false;
                target.snoozeCount = 0;
                saveReminders(context, items);
                scheduleNextAlarm(context, target, true);
                return;
            }
            if (!today.equals(target.lastFireDate)) {
                target.snoozeCount = 1;
            } else {
                target.snoozeCount = Math.max(1, target.snoozeCount + 1);
            }
        }

        target.lastFireDate = today;
        target.naggingActive = true;

        // Display heads-up notification with custom title, custom/template message, and "✓ 已完成"
        showReminderNotification(context, target, false);

        if (target.repeatIntervalMinutes > 0) {
            saveReminders(context, items);
            scheduleRepeatAlarm(context, target);
        } else {
            if (target.scheduleMode == MODE_ONCE) {
                // Keep enabled & naggingActive true so user can still tap "✓ 已完成" in ReminderActivity
                saveReminders(context, items);
                cancelAlarm(context, id);
            } else {
                saveReminders(context, items);
                scheduleNextAlarm(context, target, true);
            }
        }
    }

    /**
     * Fires a pure preview notification without mutating reminder state, completion status,
     * enabled toggle, or scheduled AlarmManager alarms.
     */
    public static synchronized void triggerTestReminderNow(Context context, int id) {
        List<ReminderItem> items = loadReminders(context);
        for (ReminderItem item : items) {
            if (item.id == id) {
                showReminderNotification(context, item, true);
                return;
            }
        }
    }

    public static void cancelTestNotification(Context context, int id) {
        cancelNotification(context, id + TEST_NOTIFY_ID_OFFSET);
    }

    public static synchronized void rescheduleAll(Context context) {
        rescheduleAll(context, false);
    }

    public static synchronized void rescheduleAll(Context context, boolean forceReschedule) {
        List<ReminderItem> items = loadReminders(context);
        String today = getTodayDateString();
        boolean changed = false;
        long now = System.currentTimeMillis();

        for (ReminderItem item : items) {
            if (!item.enabled) {
                cancelAlarm(context, item.id);
                continue;
            }

            if (item.scheduleMode == MODE_ONCE) {
                if (item.isPendingNow() && item.repeatIntervalMinutes > 0) {
                    if (forceReschedule || !hasExistingTriggerAlarm(context, item.id)) {
                        scheduleRepeatAlarm(context, item);
                    }
                } else if (item.repeatIntervalMinutes == 0
                        && item.lastFireDate != null && !item.lastFireDate.isEmpty()) {
                    // Already fired once (single-alert MODE_ONCE awaiting user completion) -> do not re-fire
                    cancelAlarm(context, item.id);
                } else {
                    long targetMs = item.getOnceTriggerMillis();
                    if (targetMs > now + 1000L) {
                        scheduleAlarmAt(context, item.id, targetMs);
                    } else if (item.completedDate == null || item.completedDate.isEmpty()) {
                        // Missed while powered off -> trigger shortly after boot
                        scheduleAlarmAt(context, item.id, now + 5000L);
                    }
                }
            } else {
                if (item.naggingActive && !today.equals(item.lastFireDate)) {
                    item.naggingActive = false;
                    item.snoozeCount = 0;
                    changed = true;
                }
                if (item.isPendingNow() && item.repeatIntervalMinutes > 0) {
                    if (forceReschedule || !hasExistingTriggerAlarm(context, item.id)) {
                        scheduleRepeatAlarm(context, item);
                    }
                } else {
                    scheduleNextAlarm(context, item, today.equals(item.completedDate));
                }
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

    /**
     * Pure-JVM testable DST-safe next alarm trigger computation for daily/weekly reminders.
     * Adds day offset BEFORE applying wall-clock hour/minute so DST transitions stay at exact local time.
     */
    static long computeNextScheduledTriggerMillis(int scheduleMode, int weekdaysMask,
                                                  int hour, int minute,
                                                  boolean skipToday, boolean isCompletedToday,
                                                  Calendar nowCal) {
        int mask = scheduleMode == MODE_DAILY ? ALL_WEEKDAYS_MASK : (weekdaysMask & ALL_WEEKDAYS_MASK);
        if (mask == 0 || nowCal == null) return -1L;

        long now = nowCal.getTimeInMillis();
        for (int offset = 0; offset <= 7; offset++) {
            Calendar candidate = (Calendar) nowCal.clone();
            candidate.add(Calendar.DAY_OF_YEAR, offset);
            candidate.set(Calendar.HOUR_OF_DAY, hour);
            candidate.set(Calendar.MINUTE, minute);
            candidate.set(Calendar.SECOND, 0);
            candidate.set(Calendar.MILLISECOND, 0);

            if (offset == 0 && (skipToday || isCompletedToday || candidate.getTimeInMillis() <= now + 1500L)) {
                continue;
            }
            int bit = candidate.get(Calendar.DAY_OF_WEEK) - 1; // Sunday=0 .. Saturday=6
            if ((mask & (1 << bit)) != 0) {
                return candidate.getTimeInMillis();
            }
        }
        return -1L;
    }

    /**
     * Pure-JVM testable guard: returns true if a repeating daily/weekly nag would spill across midnight.
     */
    static boolean repeatCrossesMidnight(int scheduleMode, String originDate, long nextTriggerMs) {
        if (scheduleMode == MODE_ONCE) return false;
        if (originDate == null || originDate.isEmpty()) return false;
        return !originDate.equals(formatDateString(nextTriggerMs));
    }

    private static void scheduleNextAlarm(Context context, ReminderItem item, boolean skipToday) {
        long now = System.currentTimeMillis();

        if (item.scheduleMode == MODE_ONCE) {
            long targetMs = item.getOnceTriggerMillis();
            if (targetMs > now + 1000L) {
                scheduleAlarmAt(context, item.id, targetMs, false, "");
            } else {
                cancelAlarm(context, item.id);
            }
            return;
        }

        long nextMs = computeNextScheduledTriggerMillis(
                item.scheduleMode,
                item.weekdaysMask,
                item.hour,
                item.minute,
                skipToday,
                item.isCompleted(),
                Calendar.getInstance()
        );
        if (nextMs > 0L) {
            scheduleAlarmAt(context, item.id, nextMs, false, "");
        } else {
            cancelAlarm(context, item.id);
        }
    }

    private static void scheduleRepeatAlarm(Context context, ReminderItem item) {
        long delayMs = Math.max(1, item.repeatIntervalMinutes) * 60_000L;
        long nextTriggerMs = System.currentTimeMillis() + delayMs;
        if (item.scheduleMode != MODE_ONCE) {
            String originDate = (item.lastFireDate != null && !item.lastFireDate.isEmpty())
                    ? item.lastFireDate : getTodayDateString();
            if (repeatCrossesMidnight(item.scheduleMode, originDate, nextTriggerMs)) {
                // Stop today's repeating nag at midnight and schedule the next valid day instead
                scheduleNextAlarm(context, item, true);
                return;
            }
            scheduleAlarmAt(context, item.id, nextTriggerMs, true, originDate);
        } else {
            scheduleAlarmAt(context, item.id, nextTriggerMs, true, "");
        }
    }

    private static void scheduleAlarmAt(Context context, int id, long triggerAtMillis) {
        scheduleAlarmAt(context, id, triggerAtMillis, false, "");
    }

    private static void scheduleAlarmAt(Context context, int id, long triggerAtMillis,
                                        boolean isRepeat, String originDate) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = buildTriggerPendingIntent(context, id, isRepeat, originDate);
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
            PendingIntent pi = buildTriggerPendingIntent(context, id, false, "");
            am.cancel(pi);
            pi.cancel();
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

    private static boolean hasExistingTriggerAlarm(Context context, int id) {
        try {
            Intent intent = new Intent(context, ReminderReceiver.class);
            intent.setAction(ACTION_REMINDER_TRIGGER);
            return PendingIntent.getBroadcast(
                    context, id, intent,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static PendingIntent buildTriggerPendingIntent(Context context, int id,
                                                           boolean isRepeat, String originDate) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction(ACTION_REMINDER_TRIGGER);
        intent.putExtra(EXTRA_REMINDER_ID, id);
        intent.putExtra(EXTRA_IS_REPEAT, isRepeat);
        intent.putExtra(EXTRA_ORIGIN_DATE, originDate != null ? originDate : "");
        return PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent buildMarkDonePendingIntent(Context context, int id, String originDate) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction(ACTION_MARK_DONE);
        intent.putExtra(EXTRA_REMINDER_ID, id);
        intent.putExtra(EXTRA_ORIGIN_DATE, originDate != null ? originDate : "");
        return PendingIntent.getBroadcast(
                context,
                id + 100000,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent buildDismissTestPendingIntent(Context context, int id) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction(ACTION_DISMISS_TEST);
        intent.putExtra(EXTRA_REMINDER_ID, id);
        return PendingIntent.getBroadcast(
                context,
                id + 400000,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    @SuppressWarnings("deprecation")
    private static void showReminderNotification(Context context, ReminderItem item, boolean isTest) {
        ensureNotificationChannel(context);

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                context,
                item.id + (isTest ? 600000 : 200000),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent manageIntent = new Intent(context, ReminderActivity.class);
        manageIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent managePi = PendingIntent.getActivity(
                context,
                item.id + (isTest ? 700000 : 300000),
                manageIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        PendingIntent primaryActionPi = isTest
                ? buildDismissTestPendingIntent(context, item.id)
                : buildMarkDonePendingIntent(context, item.id, item.lastFireDate);
        String primaryActionLabel = isTest ? "關閉測試" : "✓ 已完成";

        String displayTitle = formatNotificationTitle(item);
        String bodyText = formatNotificationBody(item);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            builder = Api26NotificationHelper.createBuilder(context);
        } else {
            builder = new Notification.Builder(context);
            builder.setPriority(Notification.PRIORITY_HIGH);
            builder.setDefaults(Notification.DEFAULT_ALL);
        }

        CharSequence renderedTitle = DiscordMarkdown.renderNotification(displayTitle);
        CharSequence renderedBody = DiscordMarkdown.renderNotification(bodyText);
        builder.setSmallIcon(R.drawable.ic_stat_ee)
                .setColor(Color.parseColor("#2563EB"))
                .setContentTitle(renderedTitle)
                .setContentText(renderedBody)
                .setStyle(new Notification.BigTextStyle().bigText(renderedBody))
                .setContentIntent(contentPi)
                .setAutoCancel(isTest)
                .setOnlyAlertOnce(false)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .addAction(new Notification.Action.Builder(
                        null, primaryActionLabel, primaryActionPi).build())
                .addAction(new Notification.Action.Builder(
                        null, "管理提醒", managePi).build());

        if (isTest) {
            builder.setSubText("測試預覽（不影響正式提醒）");
        } else if (item.snoozeCount >= 2) {
            builder.setSubText("第 " + item.snoozeCount + " 次提醒");
        }

        int notifyId = isTest ? (item.id + TEST_NOTIFY_ID_OFFSET) : item.id;
        try {
            nm.notify(notifyId, builder.build());
        } catch (SecurityException ignored) {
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
                    "HYJ 提醒通知",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("自訂日期、星期與未完成重複提醒通知");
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

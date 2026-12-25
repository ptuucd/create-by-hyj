package io.github.ptuucd.hyjquiz;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Automatic milestone notification scheduler for Exam Countdowns ("考前倒數提醒"):
 * - Automatically fires high-priority reminders at 7 days, 3 days, 1 day before exam
 *   (at user's preferred time, default 20:00) and at 07:30 on exam morning (0 days left).
 * - Uses dedicated requestCode / notificationId namespace (800000+) isolated from ReminderManager.
 * - Survives reboot, app updates, and timezone changes via BootReceiver + MainActivity startup sync.
 */
public final class CountdownAlertManager {

    public static final String ACTION_COUNTDOWN_ALERT = "io.github.ptuucd.hyjquiz.ACTION_COUNTDOWN_ALERT";
    public static final String EXTRA_COUNTDOWN_ID = "extra_countdown_id";
    public static final String EXTRA_DAYS_BEFORE = "extra_days_before";

    private static final int ALARM_REQUEST_OFFSET = 800000;
    private static final int NOTIFY_ID_OFFSET = 820000;
    private static final int CONTENT_PI_OFFSET = 840000;
    private static final int[] MILESTONE_DAYS = {7, 3, 1, 0};

    private static final String PREFS_INAPP = "hyj_countdown_alert_prefs";
    private static final String KEY_LAST_INAPP_KEY = "last_inapp_banner_key";

    private CountdownAlertManager() {
    }

    static final class NextMilestone {
        final int daysBefore;
        final long triggerMillis;

        NextMilestone(int daysBefore, long triggerMillis) {
            this.daysBefore = daysBefore;
            this.triggerMillis = triggerMillis;
        }
    }

    /**
     * Pure-JVM testable milestone scheduler: picks the earliest future milestone in [7, 3, 1, 0] days before exam.
     * - For daysBefore > 0: fires at item.alertHour : item.alertMinute on (examDate - daysBefore).
     * - For daysBefore == 0 (exam day): fires at 07:30 (or earlier if user picked an earlier morning hour).
     */
    static NextMilestone computeNextMilestone(StudyHubStore.CountdownItem item, long nowMillis) {
        if (item == null || !item.alertEnabled) return null;

        for (int daysBefore : MILESTONE_DAYS) {
            Calendar cal = Calendar.getInstance();
            cal.clear();
            cal.set(item.year, Math.max(0, item.month - 1), item.day, 0, 0, 0);
            if (daysBefore > 0) {
                cal.add(Calendar.DAY_OF_YEAR, -daysBefore);
                cal.set(Calendar.HOUR_OF_DAY, clamp(item.alertHour, 0, 23));
                cal.set(Calendar.MINUTE, clamp(item.alertMinute, 0, 59));
            } else {
                // Exam day morning pep-talk: 07:30 (or user's morning time if earlier than 07:30)
                int examH = clamp(item.alertHour, 0, 23);
                int examM = clamp(item.alertMinute, 0, 59);
                if (examH < 7 || (examH == 7 && examM < 30)) {
                    cal.set(Calendar.HOUR_OF_DAY, examH);
                    cal.set(Calendar.MINUTE, examM);
                } else {
                    cal.set(Calendar.HOUR_OF_DAY, 7);
                    cal.set(Calendar.MINUTE, 30);
                }
            }
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);

            long trigger = cal.getTimeInMillis();
            if (trigger > nowMillis + 2000L) {
                return new NextMilestone(daysBefore, trigger);
            }
        }
        return null;
    }

    static String formatAlertTitle(String examTitle, int daysBefore) {
        String name = (examTitle == null || examTitle.trim().isEmpty()) ? "段考" : examTitle.trim();
        if (daysBefore <= 0) {
            return "🔥 今天就是「" + name + "」！";
        } else if (daysBefore == 1) {
            return "🚨 明天就要考「" + name + "」啦！";
        } else if (daysBefore <= 3) {
            return "🔥 倒數 " + daysBefore + " 天！「" + name + "」最後衝刺";
        }
        return "⏳ 倒數 " + daysBefore + " 天！「" + name + "」快到了";
    }

    static String formatAlertBody(StudyHubStore.CountdownItem item, int daysBefore) {
        String motto = (item != null && item.motto != null && !item.motto.trim().isEmpty())
                ? ("\n💬 " + item.motto.trim()) : "";
        if (daysBefore <= 0) {
            return "深呼吸保持平常心，檢查准考證與文具，祝你考試順利拿高分 ⚡" + motto;
        } else if (daysBefore == 1) {
            return "最後重點快速掃過一遍，今晚記得早點睡、養足精神上考場！" + motto;
        } else if (daysBefore <= 3) {
            return "把握最後 " + daysBefore + " 天把錯題本、便利貼與考前複習清單衝完！" + motto;
        }
        return "距離考試還有一週，快打開考前衝刺中心排好複習進度與刷題計畫吧！" + motto;
    }

    public static void scheduleForItem(Context context, StudyHubStore.CountdownItem item) {
        if (context == null || item == null || item.id <= 0) return;
        if (!item.alertEnabled) {
            cancelForItem(context, item.id);
            return;
        }
        // Only replace the pending alarm; never dismiss an already-posted countdown notification!
        cancelAlarmOnly(context, item.id);

        NextMilestone next = computeNextMilestone(item, System.currentTimeMillis());
        if (next == null) return;

        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        PendingIntent pi = buildAlarmPendingIntent(context, item.id, next.daysBefore);
        try {
            boolean exactAllowed = true;
            if (Build.VERSION.SDK_INT >= 31) {
                exactAllowed = Api31AlarmHelper.canScheduleExactAlarms(am);
            }
            if (exactAllowed) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.triggerMillis, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.triggerMillis, pi);
            }
        } catch (SecurityException se) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.triggerMillis, pi);
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cancelAlarmOnly(Context context, int countdownId) {
        if (context == null || countdownId <= 0) return;
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            try {
                am.cancel(buildAlarmPendingIntent(context, countdownId, 0));
            } catch (Throwable ignored) {
            }
        }
    }

    public static void cancelForItem(Context context, int countdownId) {
        if (context == null || countdownId <= 0) return;
        cancelAlarmOnly(context, countdownId);
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.cancel(NOTIFY_ID_OFFSET + countdownId);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void rescheduleAll(Context context) {
        if (context == null) return;
        try {
            List<StudyHubStore.CountdownItem> list = StudyHubStore.loadCountdowns(context);
            for (StudyHubStore.CountdownItem item : list) {
                scheduleForItem(context, item);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void handleAlarmTrigger(Context context, int countdownId, int daysBefore) {
        if (context == null || countdownId <= 0) return;
        try {
            List<StudyHubStore.CountdownItem> list = StudyHubStore.loadCountdowns(context);
            StudyHubStore.CountdownItem target = null;
            for (StudyHubStore.CountdownItem c : list) {
                if (c.id == countdownId) {
                    target = c;
                    break;
                }
            }
            if (target == null || !target.alertEnabled) return;

            int rawActualDays = target.daysRemainingFrom(Calendar.getInstance());
            if (rawActualDays < 0) {
                // Exam date has already passed (e.g. delayed alarm after phone was powered off)
                cancelAlarmOnly(context, target.id);
                return;
            }
            int displayDays = rawActualDays;

            showCountdownNotification(context, target, displayDays);
            // Automatically chain to the next milestone (e.g. 7d -> 3d -> 1d -> 0d morning)
            scheduleForItem(context, target);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Checks whether to show a once-per-day gentle in-app proximity heads-up toast when opening the app
     * for an imminent exam (<= 3 days remaining).
     */
    public static String consumeDailyUrgentHint(Context context) {
        if (context == null) return null;
        try {
            List<StudyHubStore.CountdownItem> upcoming = StudyHubStore.getUpcomingCountdowns(context);
            if (upcoming == null || upcoming.isEmpty()) return null;

            Calendar todayCal = Calendar.getInstance();
            StudyHubStore.CountdownItem candidate = null;
            int candidateDays = -1;
            for (StudyHubStore.CountdownItem item : upcoming) {
                if (item == null || !item.alertEnabled) continue;
                int d = item.daysRemainingFrom(todayCal);
                if (d >= 0 && d <= 3) {
                    candidate = item;
                    candidateDays = d;
                    break;
                }
            }
            if (candidate == null) return null;

            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            String key = today + ":" + candidate.id + ":" + candidateDays;
            SharedPreferences prefs = context.getSharedPreferences(PREFS_INAPP, Context.MODE_PRIVATE);
            if (key.equals(prefs.getString(KEY_LAST_INAPP_KEY, ""))) {
                return null;
            }
            prefs.edit().putString(KEY_LAST_INAPP_KEY, key).apply();
            return formatAlertTitle(DiscordMarkdown.strip(candidate.title), candidateDays);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static void showCountdownNotification(Context context, StudyHubStore.CountdownItem item, int daysBefore) {
        ReminderManager.ensureNotificationChannel(context);

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent openIntent = new Intent(context, StudyHubActivity.class);
        openIntent.putExtra(StudyHubActivity.EXTRA_INITIAL_TAB, StudyHubActivity.TAB_COUNTDOWN);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                context,
                CONTENT_PI_OFFSET + item.id,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String title = formatAlertTitle(item.title, daysBefore);
        String body = formatAlertBody(item, daysBefore);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            builder = Api26NotificationHelper.createBuilder(context);
        } else {
            builder = new Notification.Builder(context);
            builder.setPriority(Notification.PRIORITY_HIGH);
            builder.setDefaults(Notification.DEFAULT_ALL);
        }

        int accentColor = daysBefore <= 1 ? Color.parseColor("#EA580C")
                : (daysBefore <= 3 ? Color.parseColor("#D97706") : Color.parseColor("#2563EB"));

        builder.setSmallIcon(R.drawable.ic_stat_ee)
                .setColor(accentColor)
                .setContentTitle(DiscordMarkdown.renderNotification(title))
                .setContentText(DiscordMarkdown.renderNotification(body))
                .setStyle(new Notification.BigTextStyle().bigText(DiscordMarkdown.renderNotification(body)))
                .setSubText("段考倒數自動提醒")
                .setContentIntent(contentPi)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true);

        try {
            nm.notify(NOTIFY_ID_OFFSET + item.id, builder.build());
        } catch (SecurityException ignored) {
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent buildAlarmPendingIntent(Context context, int countdownId, int daysBefore) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.setAction(ACTION_COUNTDOWN_ALERT);
        intent.putExtra(EXTRA_COUNTDOWN_ID, countdownId);
        intent.putExtra(EXTRA_DAYS_BEFORE, daysBefore);
        return PendingIntent.getBroadcast(
                context,
                ALARM_REQUEST_OFFSET + countdownId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static final class Api26NotificationHelper {
        static Notification.Builder createBuilder(Context context) {
            return new Notification.Builder(context, ReminderManager.CHANNEL_ID);
        }
    }

    private static final class Api31AlarmHelper {
        static boolean canScheduleExactAlarms(AlarmManager am) {
            return am.canScheduleExactAlarms();
        }
    }
}

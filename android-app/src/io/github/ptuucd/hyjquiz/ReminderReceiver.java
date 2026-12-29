package io.github.ptuucd.hyjquiz;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handles scheduled reminder triggers and notification "已完成" action clicks.
 */
public class ReminderReceiver extends BroadcastReceiver {

    private static final long RECEIVER_GO_ASYNC_TIMEOUT_MS = 8500L;

    private static void runAsyncWithAnrGuard(final PendingResult pr, String threadName, final Runnable work) {
        if (pr == null) {
            Thread fallback = new Thread(work, threadName);
            fallback.setDaemon(true);
            fallback.start();
            return;
        }
        final AtomicBoolean finished = new AtomicBoolean(false);
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final Runnable timeoutFinish = () -> {
            if (finished.compareAndSet(false, true)) {
                try {
                    pr.finish();
                } catch (Throwable ignored) {
                }
            }
        };
        mainHandler.postDelayed(timeoutFinish, RECEIVER_GO_ASYNC_TIMEOUT_MS);
        Thread t = new Thread(() -> {
            try {
                work.run();
            } catch (Throwable ignored) {
            } finally {
                mainHandler.removeCallbacks(timeoutFinish);
                if (finished.compareAndSet(false, true)) {
                    try {
                        pr.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, threadName);
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();

        if (BackgroundHealthMonitor.ACTION_BG_HEALTH_PROBE.equals(action)) {
            final Context appCtx = context.getApplicationContext();
            if (!BroadcastNoticeManager.hasNotificationPermission(appCtx)) {
                return;
            }
            runAsyncWithAnrGuard(goAsync(), "hyj-bg-health-probe",
                    () -> BackgroundHealthMonitor.runBackgroundProbeSync(appCtx));
            return;
        }

        if (BroadcastNoticeManager.ACTION_POLL_BROADCASTS.equals(action)) {
            final Context appCtx = context.getApplicationContext();
            if (!BroadcastNoticeManager.hasNotificationPermission(appCtx)) {
                BroadcastNoticeManager.cancelPeriodicPoll(appCtx);
                return;
            }
            boolean alreadyLive = BroadcastPushService.isConnected();
            if (alreadyLive) {
                BackgroundHealthMonitor.recordSseAlive(appCtx);
            }
            BroadcastPushService.startIfAllowed(appCtx);
            BroadcastNoticeManager.schedulePeriodicPoll(appCtx);
            if (alreadyLive) {
                return;
            }
            runAsyncWithAnrGuard(goAsync(), "hyj-broadcast-alarm-poll",
                    () -> BroadcastNoticeManager.pollNowSync(appCtx, 3500, 4000));
            return;
        }

        if (BroadcastNoticeManager.ACTION_DISMISS_BROADCAST.equals(action)) {
            final Context appCtx = context.getApplicationContext();
            final String noticeId = intent.getStringExtra(BroadcastNoticeManager.EXTRA_NOTICE_ID);
            final boolean fromActionBtn = intent.getBooleanExtra(BroadcastNoticeManager.EXTRA_FROM_ACTION_BTN, false);
            if (noticeId != null && !noticeId.trim().isEmpty()) {
                BroadcastNoticeManager.cancelNotification(appCtx, noticeId);
                if (fromActionBtn) {
                    Toast.makeText(appCtx, "✓ 已標記廣播訊息為已讀", Toast.LENGTH_SHORT).show();
                }
                runAsyncWithAnrGuard(goAsync(), "hyj-broadcast-alarm-dismiss",
                        () -> BroadcastNoticeManager.dismissNoticeSync(appCtx, noticeId, 3500, 4000));
            }
            return;
        }

        if (CountdownAlertManager.ACTION_COUNTDOWN_ALERT.equals(action)) {
            int countdownId = intent.getIntExtra(CountdownAlertManager.EXTRA_COUNTDOWN_ID, -1);
            int daysBefore = intent.getIntExtra(CountdownAlertManager.EXTRA_DAYS_BEFORE, -1);
            if (countdownId > 0) {
                CountdownAlertManager.handleAlarmTrigger(
                        context.getApplicationContext(), countdownId, daysBefore);
            }
            return;
        }

        int id = intent.getIntExtra(ReminderManager.EXTRA_REMINDER_ID, -1);
        if (id <= 0) return;

        if (ReminderManager.ACTION_REMINDER_TRIGGER.equals(action)) {
            boolean isRepeat = intent.getBooleanExtra(ReminderManager.EXTRA_IS_REPEAT, false);
            String originDate = intent.getStringExtra(ReminderManager.EXTRA_ORIGIN_DATE);
            ReminderManager.handleAlarmTrigger(context.getApplicationContext(), id, isRepeat, originDate);
        } else if (ReminderManager.ACTION_MARK_DONE.equals(action)) {
            String originDate = intent.getStringExtra(ReminderManager.EXTRA_ORIGIN_DATE);
            ReminderManager.ReminderItem done =
                    ReminderManager.markCompletedToday(context.getApplicationContext(), id, originDate);
            if (done != null) {
                String msg = done.scheduleMode == ReminderManager.MODE_ONCE
                        ? ("✅ 已完成「" + done.title + "」，已停止提醒！")
                        : ("✅ 已完成「" + done.title + "」，今日不再重複提醒！");
                Toast.makeText(context.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
            }
        } else if (ReminderManager.ACTION_DISMISS_TEST.equals(action)) {
            ReminderManager.cancelTestNotification(context.getApplicationContext(), id);
            Toast.makeText(context.getApplicationContext(),
                    "已關閉測試通知（正式提醒維持不變）", Toast.LENGTH_SHORT).show();
        }
    }
}

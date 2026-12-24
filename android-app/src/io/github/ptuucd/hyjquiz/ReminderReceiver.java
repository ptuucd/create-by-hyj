package io.github.ptuucd.hyjquiz;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/**
 * Handles scheduled reminder triggers and notification "已完成" action clicks.
 */
public class ReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();

        if (BroadcastNoticeManager.ACTION_POLL_BROADCASTS.equals(action)) {
            final Context appCtx = context.getApplicationContext();
            BroadcastNoticeManager.schedulePeriodicPoll(appCtx);
            boolean alreadyLive = BroadcastPushService.isConnected();
            BroadcastPushService.startIfAllowed(appCtx);
            if (alreadyLive) {
                return;
            }
            final PendingResult pr = goAsync();
            Thread t = new Thread(() -> {
                try {
                    BroadcastNoticeManager.pollNowSync(appCtx);
                } finally {
                    pr.finish();
                }
            }, "hyj-broadcast-alarm-poll");
            t.setDaemon(true);
            t.start();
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
                final PendingResult pr = goAsync();
                Thread t = new Thread(() -> {
                    try {
                        BroadcastNoticeManager.dismissNoticeSync(appCtx, noticeId);
                    } finally {
                        pr.finish();
                    }
                }, "hyj-broadcast-alarm-dismiss");
                t.setDaemon(true);
                t.start();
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
            ReminderManager.handleAlarmTrigger(context.getApplicationContext(), id);
        } else if (ReminderManager.ACTION_MARK_DONE.equals(action)) {
            ReminderManager.ReminderItem done =
                    ReminderManager.markCompletedToday(context.getApplicationContext(), id);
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

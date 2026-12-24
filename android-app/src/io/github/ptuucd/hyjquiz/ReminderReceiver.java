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

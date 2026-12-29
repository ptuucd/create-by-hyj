package io.github.ptuucd.hyjquiz;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Restores all active study reminders after device reboot, app update, or time change.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                || "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED".equals(action)) {
            ReminderManager.rescheduleAll(context.getApplicationContext(), true);
            CountdownAlertManager.rescheduleAll(context.getApplicationContext());
            BroadcastNoticeManager.schedulePeriodicPoll(context.getApplicationContext());
            BroadcastPushService.startIfAllowed(context.getApplicationContext());
            HYJHomeWidgetProvider.requestUpdate(context.getApplicationContext());
            HYJTimetableWidgetProvider.requestUpdate(context.getApplicationContext());
        }
    }
}

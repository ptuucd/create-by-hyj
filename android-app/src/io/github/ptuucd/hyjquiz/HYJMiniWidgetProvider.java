package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.RemoteViews;

import java.util.Calendar;
import java.util.List;

/**
 * #14 Compact 2x1 Mini Countdown & Study Streak Home Screen Widget.
 */
public class HYJMiniWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null) return;
        for (int id : appWidgetIds) {
            updateSingle(context, appWidgetManager, id);
        }
    }

    public static void requestUpdate(Context ctx) {
        if (ctx == null) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            AppWidgetManager mgr = AppWidgetManager.getInstance(appCtx);
            if (mgr == null) return;
            ComponentName cn = new ComponentName(appCtx, HYJMiniWidgetProvider.class);
            int[] ids = mgr.getAppWidgetIds(cn);
            if (ids == null || ids.length == 0) return;
            for (int id : ids) {
                updateSingle(appCtx, mgr, id);
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean requestPinWidget(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(activity);
            if (mgr == null || !mgr.isRequestPinAppWidgetSupported()) return false;
            ComponentName cn = new ComponentName(activity, HYJMiniWidgetProvider.class);
            return mgr.requestPinAppWidget(cn, null, null);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void updateSingle(Context ctx, AppWidgetManager mgr, int widgetId) {
        try {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_hyj_mini);

            String examTitle = "⚡ 尚無倒數";
            String daysText = "D--";
            try {
                List<StudyHubStore.CountdownItem> list = StudyHubStore.getUpcomingCountdowns(ctx);
                if (list != null && !list.isEmpty()) {
                    StudyHubStore.CountdownItem first = list.get(0);
                    String rawTitle = DiscordMarkdown.strip(first.title != null ? first.title : "段考");
                    int cpCount = rawTitle.codePointCount(0, rawTitle.length());
                    examTitle = "⚡ " + (cpCount > 10 ? rawTitle.substring(0, rawTitle.offsetByCodePoints(0, 10)) : rawTitle);
                    int days = first.daysRemainingFrom(Calendar.getInstance());
                    daysText = days <= 0 ? "今天" : ("D-" + days);
                }
            } catch (Throwable ignored) {
            }

            int streak = 0;
            int todayMin = 0;
            try {
                StudyStatsManager.StatsSnapshot snap = StudyStatsManager.getSnapshot(ctx);
                streak = snap.currentStreak;
                todayMin = snap.todayMinutes;
            } catch (Throwable ignored) {
            }

            rv.setTextViewText(R.id.mini_widget_exam_title, examTitle);
            rv.setTextViewText(R.id.mini_widget_days, daysText);
            rv.setTextViewText(R.id.mini_widget_streak,
                    "🔥 連刷 " + streak + " 天 · " + todayMin + " 分");

            Intent openIntent = new Intent(ctx, MainActivity.class);
            openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getActivity(ctx, 2410 + (widgetId & 0xFF), openIntent, flags);
            rv.setOnClickPendingIntent(R.id.mini_widget_root, pi);

            mgr.updateAppWidget(widgetId, rv);
        } catch (Throwable ignored) {
        }
    }
}

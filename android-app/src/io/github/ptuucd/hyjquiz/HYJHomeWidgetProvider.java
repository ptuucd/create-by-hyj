package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.widget.RemoteViews;

import java.util.Calendar;

/**
 * Android Home Screen Widget displaying:
 * - Nearest exam countdown (title + remaining days)
 * - Current study check-in streak & today's study minutes
 * - Equipped achievement title badge
 * - Live customized EE Pet snapshot (with Santa hat / wings / aura!)
 * Tapping left opens quiz home; tapping pet opens Study Hub Pet tab.
 */
public class HYJHomeWidgetProvider extends AppWidgetProvider {

    public static final String EXTRA_OPEN_HUB_TAB = "extra_widget_open_hub_tab";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null) return;
        for (int widgetId : appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, widgetId);
        }
    }

    /**
     * Immediately refreshes all placed HYJ Home Screen Widgets (safe to call from any thread/place).
     */
    public static void requestUpdate(Context ctx) {
        if (ctx == null) return;
        try {
            Context appCtx = ctx.getApplicationContext();
            AppWidgetManager mgr = AppWidgetManager.getInstance(appCtx);
            if (mgr == null) return;
            ComponentName cn = new ComponentName(appCtx, HYJHomeWidgetProvider.class);
            int[] ids = mgr.getAppWidgetIds(cn);
            if (ids == null || ids.length == 0) return;
            for (int id : ids) {
                updateSingleWidget(appCtx, mgr, id);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Requests the launcher to pin the HYJ Home Screen Widget directly (Android 8.0+).
     * Returns true if the system pin dialog was launched, false if user should add manually.
     */
    public static boolean requestPinWidget(Activity activity) {
        if (activity == null) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            return Api26WidgetPinHelper.requestPin(activity);
        }
        return false;
    }

    private static void updateSingleWidget(Context ctx, AppWidgetManager mgr, int appWidgetId) {
        try {
            RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget_hyj_study);

            EEPetManager.PetState pet = EEPetManager.getState(ctx);
            StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
            StudyHubStore.CountdownItem nearest = StudyHubStore.getNearestUpcomingCountdown(ctx);
            String equippedTitle = GamificationManager.getEquippedTitleLabel(ctx);

            // 1. Equipped Title Pill (fallback to pet stage or sprint pill)
            views.setTextViewText(R.id.widget_title_pill,
                    (equippedTitle != null && !equippedTitle.isEmpty())
                            ? equippedTitle
                            : ("⚡ " + pet.stageTitle));

            // 2. Nearest Exam Countdown
            if (nearest != null) {
                int remain = nearest.daysRemainingFrom(Calendar.getInstance());
                if (remain > 0) {
                    views.setTextViewText(R.id.widget_countdown_main,
                            nearest.title + " 倒數 " + remain + " 天");
                    views.setTextViewText(R.id.widget_countdown_sub,
                            "📅 " + nearest.formatDate()
                                    + (nearest.motto != null && !nearest.motto.isEmpty()
                                    ? (" · " + nearest.motto) : " · 穩定刷題衝高分！"));
                } else if (remain == 0) {
                    views.setTextViewText(R.id.widget_countdown_main,
                            "🔥 今天考「" + nearest.title + "」！");
                    views.setTextViewText(R.id.widget_countdown_sub,
                            "保持平常心，你已經準備很充分了 ⚡");
                } else {
                    views.setTextViewText(R.id.widget_countdown_main, "⏳ 點此設定下一次段考");
                    views.setTextViewText(R.id.widget_countdown_sub,
                            "上次「" + nearest.title + "」已結束，準備迎接新目標！");
                }
            } else {
                views.setTextViewText(R.id.widget_countdown_main, "⏳ 點此新增段考倒數");
                views.setTextViewText(R.id.widget_countdown_sub,
                        "在「考前衝刺中心」設定段考日期，桌面隨時提醒！");
            }

            // 3. Streak & Today Study Line
            String todayBadge = stats.todaySeconds > 0 ? "✓ 今日已打卡" : "○ 今日尚未打卡";
            views.setTextViewText(R.id.widget_streak_row,
                    "🔥 連刷 " + stats.currentStreak + " 天 · 今日 " + stats.todayMinutes + " 分 · " + todayBadge);

            // 4. Live Rendered Customized EE Pet Snapshot (compact transparent mode looks crisp on widget!)
            Bitmap petBmp = null;
            try {
                petBmp = EEPetView.renderSnapshot(ctx, pet, true, true, 168, 156);
                views.setImageViewBitmap(R.id.widget_pet_avatar, petBmp);
            } catch (Throwable ignored) {
            }
            views.setTextViewText(R.id.widget_pet_level, "Lv." + pet.level + " " + pet.name);

            // 5. Click PendingIntents
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);

            Intent homeIntent = new Intent(ctx, MainActivity.class);
            homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent homePi = PendingIntent.getActivity(ctx, 7101, homeIntent, piFlags);
            views.setOnClickPendingIntent(R.id.widget_root, homePi);
            views.setOnClickPendingIntent(R.id.widget_left_col, homePi);

            Intent petIntent = new Intent(ctx, MainActivity.class);
            petIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            petIntent.putExtra(EXTRA_OPEN_HUB_TAB, StudyHubActivity.TAB_PET);
            PendingIntent petPi = PendingIntent.getActivity(ctx, 7102, petIntent, piFlags);
            views.setOnClickPendingIntent(R.id.widget_pet_box, petPi);

            mgr.updateAppWidget(appWidgetId, views);
        } catch (Throwable ignored) {
        }
    }

    private static final class Api26WidgetPinHelper {
        static boolean requestPin(Activity activity) {
            try {
                AppWidgetManager mgr = activity.getSystemService(AppWidgetManager.class);
                if (mgr == null || !mgr.isRequestPinAppWidgetSupported()) {
                    return false;
                }
                ComponentName provider = new ComponentName(activity, HYJHomeWidgetProvider.class);
                return mgr.requestPinAppWidget(provider, null, null);
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}

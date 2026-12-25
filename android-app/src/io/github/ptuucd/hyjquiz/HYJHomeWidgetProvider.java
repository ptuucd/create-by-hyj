package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.widget.RemoteViews;

import java.util.Calendar;
import java.util.List;

/**
 * Flagship Cyber-Glass Android Home Screen Widget (v1.6.2):
 * - Frosted Glass Hero Countdown Card with color-coded big bold remaining days
 * - Current study streak, today's study minutes, and 7-day visual check-in heatmap dots
 * - 3 frosted quick-launch micro-buttons (⚡ 刷題 / 🎁 盲盒 / ⏰ 提醒)
 * - Full-height Scenic EE Pet Showcase displaying the user's actual unlocked scenic stage,
 *   customized pet gear, live battery pill, and frosted bottom nameplate
 */
public class HYJHomeWidgetProvider extends AppWidgetProvider {

    public static final String EXTRA_OPEN_HUB_TAB = "extra_widget_open_hub_tab";
    public static final String EXTRA_OPEN_BLIND_BOX = "extra_widget_open_blind_box";

    private static final int[] HEATMAP_DOT_IDS = {
            R.id.widget_dot_0,
            R.id.widget_dot_1,
            R.id.widget_dot_2,
            R.id.widget_dot_3,
            R.id.widget_dot_4,
            R.id.widget_dot_5,
            R.id.widget_dot_6
    };

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null) return;
        for (int widgetId : appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, widgetId);
        }
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager,
                                          int appWidgetId, Bundle newOptions) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions);
        if (context != null && appWidgetManager != null) {
            updateSingleWidget(context, appWidgetManager, appWidgetId);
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

            // 1. Equipped Achievement Title Pill (fallback to pet stage title)
            views.setTextViewText(R.id.widget_title_pill,
                    (equippedTitle != null && !equippedTitle.isEmpty())
                            ? equippedTitle
                            : ("⚡ " + pet.stageTitle));

            // 2. Frosted Glass Hero Countdown Card + Big Bold Day Number
            if (nearest != null) {
                int remain = nearest.daysRemainingFrom(Calendar.getInstance());
                if (remain > 0) {
                    views.setTextViewText(R.id.widget_countdown_main, nearest.title);
                    views.setTextViewText(R.id.widget_countdown_sub,
                            "📅 " + nearest.formatDate()
                                    + (nearest.motto != null && !nearest.motto.isEmpty()
                                    ? (" · " + nearest.motto) : " · 穩定刷題衝高分！"));
                    views.setTextViewText(R.id.widget_days_num, String.valueOf(remain));
                    views.setTextViewText(R.id.widget_days_unit, "天");
                    int numColor = (remain <= 7) ? Color.parseColor("#FACC15") : Color.parseColor("#38BDF8");
                    int unitColor = (remain <= 7) ? Color.parseColor("#FDE68A") : Color.parseColor("#BAE6FD");
                    views.setTextColor(R.id.widget_days_num, numColor);
                    views.setTextColor(R.id.widget_days_unit, unitColor);
                } else if (remain == 0) {
                    views.setTextViewText(R.id.widget_countdown_main, "🔥 " + nearest.title);
                    views.setTextViewText(R.id.widget_countdown_sub, "今天上戰場！保持平常心穩拿高分 ⚡");
                    views.setTextViewText(R.id.widget_days_num, "0");
                    views.setTextViewText(R.id.widget_days_unit, "今天!");
                    views.setTextColor(R.id.widget_days_num, Color.parseColor("#FB7185"));
                    views.setTextColor(R.id.widget_days_unit, Color.parseColor("#FDA4AF"));
                } else {
                    views.setTextViewText(R.id.widget_countdown_main, "設定下一次段考");
                    views.setTextViewText(R.id.widget_countdown_sub, "上次「" + nearest.title + "」已結束！");
                    views.setTextViewText(R.id.widget_days_num, "--");
                    views.setTextViewText(R.id.widget_days_unit, "天");
                    views.setTextColor(R.id.widget_days_num, Color.parseColor("#94A3B8"));
                    views.setTextColor(R.id.widget_days_unit, Color.parseColor("#94A3B8"));
                }
            } else {
                views.setTextViewText(R.id.widget_countdown_main, "點此新增段考倒數");
                views.setTextViewText(R.id.widget_countdown_sub, "設定日期隨時掌握衝刺進度");
                views.setTextViewText(R.id.widget_days_num, "--");
                views.setTextViewText(R.id.widget_days_unit, "天");
                views.setTextColor(R.id.widget_days_num, Color.parseColor("#94A3B8"));
                views.setTextColor(R.id.widget_days_unit, Color.parseColor("#94A3B8"));
            }

            // 3. Study Streak + Today Minutes + 7-Day Visual Check-In Heatmap Dots
            views.setTextViewText(R.id.widget_streak_row,
                    "🔥 連刷 " + stats.currentStreak + " 天 · 今日 " + stats.todayMinutes + " 分");

            List<StudyStatsManager.DayRecord> last7 = stats.last7Days;
            for (int i = 0; i < HEATMAP_DOT_IDS.length; i++) {
                int dotRes = R.drawable.widget_dot_off;
                if (last7 != null && i < last7.size()) {
                    StudyStatsManager.DayRecord day = last7.get(i);
                    if (day.isToday && day.checkedIn) {
                        dotRes = R.drawable.widget_dot_today;
                    } else if (day.checkedIn && day.minutes >= 15) {
                        dotRes = R.drawable.widget_dot_high;
                    } else if (day.checkedIn) {
                        dotRes = R.drawable.widget_dot_low;
                    }
                }
                views.setImageViewResource(HEATMAP_DOT_IDS[i], dotRes);
            }

            // 4. Right Full-Height Scenic EE Pet Stage Showcase (matches actual widget height & stays <300KB Binder IPC!)
            int bmpW = 224;
            int bmpH = 248;
            try {
                Bundle opts = mgr.getAppWidgetOptions(appWidgetId);
                if (opts != null) {
                    int minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
                    if (minH > 60) {
                        int boxHeightDp = Math.max(96, minH - 22);
                        bmpH = Math.max(200, Math.min(320, Math.round(bmpW * (boxHeightDp / 110f))));
                    }
                }
            } catch (Throwable ignored) {
            }

            try {
                Bitmap showcaseBmp = EEPetView.renderWidgetShowcaseSnapshot(ctx, pet, bmpW, bmpH);
                views.setImageViewBitmap(R.id.widget_pet_avatar, showcaseBmp);
            } catch (Throwable ignored) {
            }
            views.setTextViewText(R.id.widget_pet_battery, "🔋" + pet.batteryPercent + "%");
            views.setTextViewText(R.id.widget_pet_level, "Lv." + pet.level + " " + pet.name);

            // 5. Click PendingIntents (each target has a distinct requestCode & explicit action/extras)
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);

            Intent homeIntent = new Intent(ctx, MainActivity.class);
            homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent homePi = PendingIntent.getActivity(ctx, 7101, homeIntent, piFlags);
            views.setOnClickPendingIntent(R.id.widget_root, homePi);
            views.setOnClickPendingIntent(R.id.widget_btn_quiz, homePi);

            Intent petIntent = new Intent(ctx, MainActivity.class);
            petIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            petIntent.putExtra(EXTRA_OPEN_HUB_TAB, StudyHubActivity.TAB_PET);
            PendingIntent petPi = PendingIntent.getActivity(ctx, 7102, petIntent, piFlags);
            views.setOnClickPendingIntent(R.id.widget_pet_box, petPi);

            Intent countdownIntent = new Intent(ctx, MainActivity.class);
            countdownIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            countdownIntent.putExtra(EXTRA_OPEN_HUB_TAB, StudyHubActivity.TAB_COUNTDOWN);
            PendingIntent countdownPi = PendingIntent.getActivity(ctx, 7103, countdownIntent, piFlags);
            views.setOnClickPendingIntent(R.id.widget_countdown_card, countdownPi);

            Intent gachaIntent = new Intent(ctx, MainActivity.class);
            gachaIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            gachaIntent.putExtra(EXTRA_OPEN_BLIND_BOX, true);
            PendingIntent gachaPi = PendingIntent.getActivity(ctx, 7104, gachaIntent, piFlags);
            views.setOnClickPendingIntent(R.id.widget_btn_gacha, gachaPi);

            Intent reminderIntent = new Intent(ctx, ReminderActivity.class);
            reminderIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent reminderPi = PendingIntent.getActivity(ctx, 7105, reminderIntent, piFlags);
            views.setOnClickPendingIntent(R.id.widget_btn_reminder, reminderPi);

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

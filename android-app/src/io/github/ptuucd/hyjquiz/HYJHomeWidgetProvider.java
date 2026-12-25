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
import android.view.View;
import android.widget.RemoteViews;

import java.util.Calendar;
import java.util.List;

/**
 * Flagship Cyber-Glass Android Home Screen Widget (v1.7.0):
 * - 5 Unlockable Skins (Cyber Default + 4 Lucky Wheel Exclusive Skins: Daylight, Xmas, Sakura, Black-Gold)
 * - Live Animated 6-Frame EE Pet ViewFlipper (floating breathing, cloak/wing sway, lightning shimmer,
 *   natural eye blink, and equipped Secret Room Decor) with optional Static/Power-Saving toggle
 * - Optional Today's Exam Fortune Slip Quote ticker
 * - Frosted Glass Hero Countdown Card, 7-day study heatmap, and 3 quick-launch micro-buttons
 */
public class HYJHomeWidgetProvider extends AppWidgetProvider {

    public static final String EXTRA_OPEN_HUB_TAB = "extra_widget_open_hub_tab";
    public static final String EXTRA_OPEN_BLIND_BOX = "extra_widget_open_blind_box";
    public static final String EXTRA_OPEN_FORTUNE_WHEEL = "extra_widget_open_fortune_wheel";

    private static final int[] HEATMAP_DOT_IDS = {
            R.id.widget_dot_0,
            R.id.widget_dot_1,
            R.id.widget_dot_2,
            R.id.widget_dot_3,
            R.id.widget_dot_4,
            R.id.widget_dot_5,
            R.id.widget_dot_6
    };

    private static final int[] PET_FRAME_IDS = {
            R.id.widget_pet_frame_0,
            R.id.widget_pet_frame_1,
            R.id.widget_pet_frame_2,
            R.id.widget_pet_frame_3,
            R.id.widget_pet_frame_4,
            R.id.widget_pet_frame_5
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
            int skinId = FunArcadeManager.getSelectedWidgetSkin(ctx);
            boolean animEnabled = FunArcadeManager.isWidgetAnimEnabled(ctx);
            boolean showFortune = FunArcadeManager.isWidgetFortuneEnabled(ctx);
            String fortuneQuote = showFortune ? FunArcadeManager.getTodayFortuneWidgetQuote(ctx) : "";

            // 0. Apply Selected Widget Skin (5 themes)
            boolean isLightSkin = (skinId == FunArcadeManager.WIDGET_SKIN_DAYLIGHT);
            int rootBgRes = R.drawable.widget_bg_card;
            int innerBgRes = R.drawable.widget_inner_glass;
            int chipBgRes = R.drawable.widget_chip_glass;
            int titlePillBgRes = R.drawable.widget_pill_amber;
            int petFrameBgRes = R.drawable.widget_pet_frame;
            int dotOffRes = R.drawable.widget_dot_off;

            int mainTextColor = Color.parseColor("#FFFFFF");
            int subTextColor = Color.parseColor("#93C5FD");
            int streakTextColor = Color.parseColor("#E2E8F0");
            int titlePillTextColor = Color.parseColor("#FEF08A");
            int fortuneTextColor = Color.parseColor("#FDE68A");
            int btnQuizColor = Color.parseColor("#F8FAFC");
            int btnGachaColor = Color.parseColor("#FEF08A");
            int btnRemColor = Color.parseColor("#BFDBFE");

            switch (skinId) {
                case FunArcadeManager.WIDGET_SKIN_DAYLIGHT:
                    rootBgRes = R.drawable.widget_bg_daylight;
                    innerBgRes = R.drawable.widget_inner_light;
                    chipBgRes = R.drawable.widget_chip_light;
                    titlePillBgRes = R.drawable.widget_pill_light;
                    petFrameBgRes = R.drawable.widget_pet_frame_light;
                    dotOffRes = R.drawable.widget_dot_off_light;
                    mainTextColor = Color.parseColor("#0F172A");
                    subTextColor = Color.parseColor("#2563EB");
                    streakTextColor = Color.parseColor("#1E293B");
                    titlePillTextColor = Color.parseColor("#B45309");
                    fortuneTextColor = Color.parseColor("#B45309");
                    btnQuizColor = Color.parseColor("#0F172A");
                    btnGachaColor = Color.parseColor("#B45309");
                    btnRemColor = Color.parseColor("#1D4ED8");
                    break;
                case FunArcadeManager.WIDGET_SKIN_XMAS:
                    rootBgRes = R.drawable.widget_bg_xmas;
                    innerBgRes = R.drawable.widget_inner_xmas;
                    petFrameBgRes = R.drawable.widget_pet_frame_xmas;
                    subTextColor = Color.parseColor("#A7F3D0");
                    fortuneTextColor = Color.parseColor("#FEF08A");
                    btnRemColor = Color.parseColor("#A7F3D0");
                    break;
                case FunArcadeManager.WIDGET_SKIN_SAKURA:
                    rootBgRes = R.drawable.widget_bg_sakura;
                    innerBgRes = R.drawable.widget_inner_sakura;
                    petFrameBgRes = R.drawable.widget_pet_frame_sakura;
                    subTextColor = Color.parseColor("#FBCFE8");
                    fortuneTextColor = Color.parseColor("#FDE68A");
                    btnRemColor = Color.parseColor("#FBCFE8");
                    break;
                case FunArcadeManager.WIDGET_SKIN_GOLD:
                    rootBgRes = R.drawable.widget_bg_gold;
                    innerBgRes = R.drawable.widget_inner_gold;
                    petFrameBgRes = R.drawable.widget_pet_frame_gold;
                    subTextColor = Color.parseColor("#FDE68A");
                    fortuneTextColor = Color.parseColor("#FACC15");
                    btnGachaColor = Color.parseColor("#FACC15");
                    btnRemColor = Color.parseColor("#FEF08A");
                    break;
                default:
                    break;
            }

            views.setInt(R.id.widget_root, "setBackgroundResource", rootBgRes);
            views.setInt(R.id.widget_countdown_card, "setBackgroundResource", innerBgRes);
            views.setInt(R.id.widget_title_pill, "setBackgroundResource", titlePillBgRes);
            views.setInt(R.id.widget_pet_box, "setBackgroundResource", petFrameBgRes);
            views.setInt(R.id.widget_btn_quiz, "setBackgroundResource", chipBgRes);
            views.setInt(R.id.widget_btn_gacha, "setBackgroundResource", chipBgRes);
            views.setInt(R.id.widget_btn_reminder, "setBackgroundResource", chipBgRes);

            views.setTextColor(R.id.widget_title_pill, titlePillTextColor);
            views.setTextColor(R.id.widget_countdown_main, mainTextColor);
            views.setTextColor(R.id.widget_countdown_sub, subTextColor);
            views.setTextColor(R.id.widget_streak_row, streakTextColor);
            views.setTextColor(R.id.widget_fortune_line, fortuneTextColor);
            views.setTextColor(R.id.widget_btn_quiz, btnQuizColor);
            views.setTextColor(R.id.widget_btn_gacha, btnGachaColor);
            views.setTextColor(R.id.widget_btn_reminder, btnRemColor);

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
                    int numColor = isLightSkin
                            ? (remain <= 7 ? Color.parseColor("#D97706") : Color.parseColor("#0284C7"))
                            : (remain <= 7 ? Color.parseColor("#FACC15") : Color.parseColor("#38BDF8"));
                    int unitColor = isLightSkin
                            ? (remain <= 7 ? Color.parseColor("#B45309") : Color.parseColor("#0369A1"))
                            : (remain <= 7 ? Color.parseColor("#FDE68A") : Color.parseColor("#BAE6FD"));
                    views.setTextColor(R.id.widget_days_num, numColor);
                    views.setTextColor(R.id.widget_days_unit, unitColor);
                } else if (remain == 0) {
                    views.setTextViewText(R.id.widget_countdown_main, "🔥 " + nearest.title);
                    views.setTextViewText(R.id.widget_countdown_sub, "今天上戰場！保持平常心穩拿高分 ⚡");
                    views.setTextViewText(R.id.widget_days_num, "0");
                    views.setTextViewText(R.id.widget_days_unit, "今天!");
                    views.setTextColor(R.id.widget_days_num, Color.parseColor(isLightSkin ? "#E11D48" : "#FB7185"));
                    views.setTextColor(R.id.widget_days_unit, Color.parseColor(isLightSkin ? "#BE123C" : "#FDA4AF"));
                } else {
                    views.setTextViewText(R.id.widget_countdown_main, "設定下一次段考");
                    views.setTextViewText(R.id.widget_countdown_sub, "上次「" + nearest.title + "」已結束！");
                    views.setTextViewText(R.id.widget_days_num, "--");
                    views.setTextViewText(R.id.widget_days_unit, "天");
                    int muted = Color.parseColor(isLightSkin ? "#64748B" : "#94A3B8");
                    views.setTextColor(R.id.widget_days_num, muted);
                    views.setTextColor(R.id.widget_days_unit, muted);
                }
            } else {
                views.setTextViewText(R.id.widget_countdown_main, "點此新增段考倒數");
                views.setTextViewText(R.id.widget_countdown_sub, "設定日期隨時掌握衝刺進度");
                views.setTextViewText(R.id.widget_days_num, "--");
                views.setTextViewText(R.id.widget_days_unit, "天");
                int muted = Color.parseColor(isLightSkin ? "#64748B" : "#94A3B8");
                views.setTextColor(R.id.widget_days_num, muted);
                views.setTextColor(R.id.widget_days_unit, muted);
            }

            // 2.5 Optional Today's Exam Fortune Slip Quote Ticker
            if (showFortune && fortuneQuote != null && !fortuneQuote.isEmpty()) {
                views.setViewVisibility(R.id.widget_fortune_line, View.VISIBLE);
                views.setTextViewText(R.id.widget_fortune_line, "🏮 " + fortuneQuote);
            } else {
                views.setViewVisibility(R.id.widget_fortune_line, View.GONE);
            }

            // 3. Study Streak + Today Minutes + 7-Day Visual Check-In Heatmap Dots
            views.setTextViewText(R.id.widget_streak_row,
                    "🔥 連刷 " + stats.currentStreak + " 天 · 今日 " + stats.todayMinutes + " 分");

            List<StudyStatsManager.DayRecord> last7 = stats.last7Days;
            for (int i = 0; i < HEATMAP_DOT_IDS.length; i++) {
                int dotRes = dotOffRes;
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

            // 4. Right Full-Height Scenic EE Pet Stage Showcase
            //    Live mode: 6 pre-rendered ARGB_8888 frames (~550 KB total, safely <1 MB Binder IPC cap)
            //               cycled natively by <ViewFlipper> (breathing + wing/cloak sway + shimmer + blink!)
            //    Static mode: 1 crisp 224x248 bitmap for maximum battery savings
            float aspectRatio = 1.15f;
            try {
                Bundle opts = mgr.getAppWidgetOptions(appWidgetId);
                if (opts != null) {
                    int minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
                    if (minH > 60) {
                        int boxHeightDp = Math.max(96, minH - 22);
                        aspectRatio = Math.max(0.95f, Math.min(1.42f, boxHeightDp / 110f));
                    }
                }
            } catch (Throwable ignored) {
            }

            if (animEnabled) {
                views.setViewVisibility(R.id.widget_pet_flipper, View.VISIBLE);
                views.setViewVisibility(R.id.widget_pet_static, View.GONE);
                views.setImageViewResource(R.id.widget_pet_static, 0);
                int frameW = 136;
                int frameH = Math.max(132, Math.min(176, Math.round(frameW * aspectRatio)));
                try {
                    for (int i = 0; i < PET_FRAME_IDS.length; i++) {
                        float framePhase = (float) (i * (Math.PI * 2.0 / PET_FRAME_IDS.length));
                        boolean blink = (i == 4);
                        Bitmap frameBmp = EEPetView.renderWidgetShowcaseFrame(
                                ctx, pet, frameW, frameH, framePhase, blink);
                        views.setImageViewBitmap(PET_FRAME_IDS[i], frameBmp);
                    }
                } catch (Throwable ignored) {
                }
            } else {
                views.setViewVisibility(R.id.widget_pet_flipper, View.GONE);
                views.setViewVisibility(R.id.widget_pet_static, View.VISIBLE);
                for (int frameId : PET_FRAME_IDS) {
                    views.setImageViewResource(frameId, 0);
                }
                int staticW = 224;
                int staticH = Math.max(200, Math.min(310, Math.round(staticW * aspectRatio)));
                try {
                    Bitmap showcaseBmp = EEPetView.renderWidgetShowcaseSnapshot(ctx, pet, staticW, staticH);
                    views.setImageViewBitmap(R.id.widget_pet_static, showcaseBmp);
                } catch (Throwable ignored) {
                }
            }

            views.setTextViewText(R.id.widget_pet_battery, "🔋" + pet.batteryPercent + "%");
            views.setTextViewText(R.id.widget_pet_level, "Lv." + pet.level + " " + pet.name);

            // 5. Click PendingIntents (each target has a distinct requestCode & explicit extras)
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

            Intent fortuneIntent = new Intent(ctx, MainActivity.class);
            fortuneIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            fortuneIntent.putExtra(EXTRA_OPEN_FORTUNE_WHEEL, true);
            PendingIntent fortunePi = PendingIntent.getActivity(ctx, 7106, fortuneIntent, piFlags);
            views.setOnClickPendingIntent(R.id.widget_fortune_line, fortunePi);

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

package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.View;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Flagship Cyber-Glass Android Home Screen Widget (v1.7.2):
 * - Dedicated HandlerThread off-main-thread coalesced rendering (zero UI thread jank, Looper-safe)
 * - Retina HD 12-frame 8fps seamless ARGB_8888 PNG animation delivered via read-only
 *   {@link WidgetFrameProvider} + {@code RemoteViews.setImageViewUri()} (&lt; 1 KB Binder IPC,
 *   zero RGB_565 color banding, exact aspect-ratio framing, 1-Bitmap streaming peak memory,
 *   visual-signature cache to skip redundant re-renders)
 * - Separate static layout (widget_hyj_study.xml) with ZERO hidden ViewFlipper wakeups in power-saving mode
 * - Automatic graceful fallback to compact in-memory Bitmaps if internal storage I/O ever fails
 */
public class HYJHomeWidgetProvider extends AppWidgetProvider {

    public static final String EXTRA_OPEN_HUB_TAB = "extra_widget_open_hub_tab";
    public static final String EXTRA_OPEN_BLIND_BOX = "extra_widget_open_blind_box";
    public static final String EXTRA_OPEN_FORTUNE_WHEEL = "extra_widget_open_fortune_wheel";

    private static final String PREFS_FRAME_CACHE = "hyj_widget_frame_cache";
    private static final String RENDER_CACHE_VERSION = "hd2";
    private static final long DELAYED_PRUNE_MS = 6_000L;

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
            R.id.widget_pet_frame_5,
            R.id.widget_pet_frame_6,
            R.id.widget_pet_frame_7,
            R.id.widget_pet_frame_8,
            R.id.widget_pet_frame_9,
            R.id.widget_pet_frame_10,
            R.id.widget_pet_frame_11
    };

    private static final Object WORKER_LOCK = new Object();
    private static final Map<Integer, Long> ACTIVE_GEN_BY_WIDGET = new HashMap<>();
    private static HandlerThread widgetRenderThread;
    private static Handler widgetRenderHandler;
    private static Runnable pendingCoalescedUpdate;
    private static boolean pendingForceRedraw = false;

    private static Handler getRenderHandler() {
        synchronized (WORKER_LOCK) {
            if (widgetRenderThread == null || !widgetRenderThread.isAlive()) {
                widgetRenderThread = new HandlerThread("hyj-widget-render");
                widgetRenderThread.setDaemon(true);
                widgetRenderThread.start();
                widgetRenderHandler = new Handler(widgetRenderThread.getLooper());
            }
            return widgetRenderHandler;
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null || appWidgetIds.length == 0) {
            return;
        }
        final Context appCtx = context.getApplicationContext();
        final int[] idsCopy = appWidgetIds.clone();
        final PendingResult pr = goAsync();
        getRenderHandler().post(() -> {
            try {
                for (int widgetId : idsCopy) {
                    updateSingleWidget(appCtx, appWidgetManager, widgetId, false);
                }
            } catch (Throwable ignored) {
            } finally {
                if (pr != null) {
                    try {
                        pr.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager,
                                          int appWidgetId, Bundle newOptions) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions);
        if (context == null || appWidgetManager == null) return;
        final Context appCtx = context.getApplicationContext();
        final PendingResult pr = goAsync();
        getRenderHandler().post(() -> {
            try {
                updateSingleWidget(appCtx, appWidgetManager, appWidgetId, false);
            } catch (Throwable ignored) {
            } finally {
                if (pr != null) {
                    try {
                        pr.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        super.onDeleted(context, appWidgetIds);
        if (context == null || appWidgetIds == null || appWidgetIds.length == 0) return;
        final Context appCtx = context.getApplicationContext();
        final int[] idsCopy = appWidgetIds.clone();
        final PendingResult pr = goAsync();
        getRenderHandler().post(() -> {
            try {
                SharedPreferences cachePrefs = appCtx.getSharedPreferences(PREFS_FRAME_CACHE, Context.MODE_PRIVATE);
                SharedPreferences.Editor ed = cachePrefs.edit();
                for (int widgetId : idsCopy) {
                    synchronized (WORKER_LOCK) {
                        ACTIVE_GEN_BY_WIDGET.remove(widgetId);
                    }
                    ed.remove("sig_" + widgetId).remove("gen_" + widgetId);
                    WidgetFrameProvider.deleteAllFramesForWidget(appCtx, widgetId);
                }
                ed.apply();
            } catch (Throwable ignored) {
            } finally {
                if (pr != null) {
                    try {
                        pr.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    @Override
    public void onDisabled(Context context) {
        super.onDisabled(context);
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        final PendingResult pr = goAsync();
        getRenderHandler().post(() -> {
            try {
                synchronized (WORKER_LOCK) {
                    ACTIVE_GEN_BY_WIDGET.clear();
                }
                appCtx.getSharedPreferences(PREFS_FRAME_CACHE, Context.MODE_PRIVATE).edit().clear().apply();
                java.util.Set<Integer> keepIds = new java.util.HashSet<>();
                AppWidgetManager mgr = AppWidgetManager.getInstance(appCtx);
                if (mgr != null) {
                    int[] homeIds = mgr.getAppWidgetIds(new ComponentName(appCtx, HYJHomeWidgetProvider.class));
                    if (homeIds != null) for (int id : homeIds) keepIds.add(id);
                    int[] ttIds = mgr.getAppWidgetIds(new ComponentName(appCtx, HYJTimetableWidgetProvider.class));
                    if (ttIds != null) for (int id : ttIds) keepIds.add(id);
                }
                WidgetFrameProvider.deleteFramesExceptActiveWidgets(appCtx, keepIds);
            } catch (Throwable ignored) {
            } finally {
                if (pr != null) {
                    try {
                        pr.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    /**
     * Asynchronously refreshes all placed HYJ Home Screen Widgets on a dedicated Looper worker thread,
     * coalescing rapid back-to-back mutations (140ms debounce) so the UI thread never stutters.
     */
    public static void requestUpdate(Context ctx) {
        enqueueUpdateAll(ctx, false);
    }

    /**
     * Forces a fresh Retina HD frame re-render even when the visual signature matches cache.
     */
    public static void requestForceUpdate(Context ctx) {
        enqueueUpdateAll(ctx, true);
    }

    private static void enqueueUpdateAll(Context ctx, boolean forceRedraw) {
        if (ctx == null) return;
        try {
            final Context appCtx = ctx.getApplicationContext();
            if (appCtx == null) return;
            Handler h = getRenderHandler();
            synchronized (WORKER_LOCK) {
                if (pendingCoalescedUpdate != null) {
                    h.removeCallbacks(pendingCoalescedUpdate);
                }
                pendingForceRedraw = pendingForceRedraw || forceRedraw;
                pendingCoalescedUpdate = () -> {
                    final boolean doForce;
                    synchronized (WORKER_LOCK) {
                        doForce = pendingForceRedraw;
                        pendingForceRedraw = false;
                        pendingCoalescedUpdate = null;
                    }
                    updateAllWidgetsBlocking(appCtx, doForce);
                };
                h.postDelayed(pendingCoalescedUpdate, 140L);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void updateAllWidgetsBlocking(Context appCtx, boolean forceRedraw) {
        try {
            HYJMiniWidgetProvider.requestUpdate(appCtx);
            AppWidgetManager mgr = AppWidgetManager.getInstance(appCtx);
            if (mgr == null) return;
            ComponentName cn = new ComponentName(appCtx, HYJHomeWidgetProvider.class);
            int[] ids = mgr.getAppWidgetIds(cn);
            if (ids == null || ids.length == 0) return;
            for (int id : ids) {
                updateSingleWidget(appCtx, mgr, id, forceRedraw);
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

    private static int skinCornerBackgroundColor(int skinId) {
        switch (skinId) {
            case FunArcadeManager.WIDGET_SKIN_DAYLIGHT:
                return Color.parseColor("#E8F1FD");
            case FunArcadeManager.WIDGET_SKIN_XMAS:
                return Color.parseColor("#0A3D34");
            case FunArcadeManager.WIDGET_SKIN_SAKURA:
                return Color.parseColor("#471B66");
            case FunArcadeManager.WIDGET_SKIN_GOLD:
                return Color.parseColor("#181510");
            case FunArcadeManager.WIDGET_SKIN_NY27_OBSIDIAN:
                return Color.parseColor("#120F16");
            case FunArcadeManager.WIDGET_SKIN_NY27_LANTERN:
                return Color.parseColor("#2A0B12");
            default:
                return Color.parseColor("#121F44");
        }
    }

    private static void updateSingleWidget(Context ctx, AppWidgetManager mgr,
                                           int appWidgetId, boolean forceRedraw) {
        boolean animEnabled = FunArcadeManager.isWidgetAnimEnabled(ctx);
        if (animEnabled) {
            boolean ok = pushWidgetUpdate(ctx, mgr, appWidgetId, true, forceRedraw);
            if (!ok) {
                // Automatic graceful fallback to static HD layout if an OEM launcher rejects multi-frame IPC
                pushWidgetUpdate(ctx, mgr, appWidgetId, false, forceRedraw);
            }
        } else {
            pushWidgetUpdate(ctx, mgr, appWidgetId, false, forceRedraw);
        }
    }

    private static boolean pushWidgetUpdate(Context ctx, AppWidgetManager mgr,
                                            int appWidgetId, boolean useAnimatedLayout,
                                            boolean forceRedraw) {
        List<Bitmap> fallbackBitmaps = new ArrayList<>();
        try {
            RemoteViews views = new RemoteViews(ctx.getPackageName(),
                    useAnimatedLayout ? R.layout.widget_hyj_study_anim : R.layout.widget_hyj_study);

            EEPetManager.PetState pet = EEPetManager.getState(ctx);
            StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
            StudyHubStore.CountdownItem nearest = StudyHubStore.getNearestUpcomingCountdown(ctx);
            String equippedTitle = GamificationManager.getEquippedTitleLabel(ctx);
            int skinId = FunArcadeManager.getSelectedWidgetSkin(ctx);
            int roomDecorMask = FunArcadeManager.getEquippedDecorMask(ctx);
            boolean showFortune = FunArcadeManager.isWidgetFortuneEnabled(ctx);
            String fortuneQuote = showFortune ? FunArcadeManager.getTodayFortuneWidgetQuote(ctx) : "";

            // Measure orientation-aware widget height (portrait uses MAX_HEIGHT, landscape uses MIN_HEIGHT)
            int availHeightDp = 160;
            try {
                Bundle opts = mgr.getAppWidgetOptions(appWidgetId);
                if (opts != null) {
                    boolean portrait = ctx.getResources().getConfiguration().orientation
                            != Configuration.ORIENTATION_LANDSCAPE;
                    int rawH = opts.getInt(portrait
                            ? AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT
                            : AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
                    if (rawH <= 0) {
                        rawH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
                    }
                    if (rawH > 60) {
                        availHeightDp = rawH;
                    }
                }
            } catch (Throwable ignored) {
            }

            // 0. Apply Selected Widget Skin (7 themes)
            boolean isLightSkin = (skinId == FunArcadeManager.WIDGET_SKIN_DAYLIGHT);
            int rootBgRes = R.drawable.widget_bg_card;
            int innerBgRes = R.drawable.widget_inner_glass;
            int chipBgRes = R.drawable.widget_chip_glass;
            int titlePillBgRes = R.drawable.widget_pill_amber;
            int petFrameBgRes = R.drawable.widget_pet_frame;
            int dotOffRes = R.drawable.widget_dot_off;
            int dotTodayRes = R.drawable.widget_dot_today;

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
                    dotTodayRes = R.drawable.widget_dot_today_light;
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
                case FunArcadeManager.WIDGET_SKIN_NY27_OBSIDIAN:
                    rootBgRes = R.drawable.widget_bg_ny27_obsidian;
                    innerBgRes = R.drawable.widget_inner_ny27_obsidian;
                    petFrameBgRes = R.drawable.widget_pet_frame_ny27_obsidian;
                    subTextColor = Color.parseColor("#FDBA74");
                    fortuneTextColor = Color.parseColor("#FDE047");
                    btnGachaColor = Color.parseColor("#FDE047");
                    btnRemColor = Color.parseColor("#FCA5A5");
                    break;
                case FunArcadeManager.WIDGET_SKIN_NY27_LANTERN:
                    rootBgRes = R.drawable.widget_bg_ny27_lantern;
                    innerBgRes = R.drawable.widget_inner_ny27_lantern;
                    petFrameBgRes = R.drawable.widget_pet_frame_ny27_lantern;
                    subTextColor = Color.parseColor("#FECDD3");
                    fortuneTextColor = Color.parseColor("#FEF08A");
                    btnGachaColor = Color.parseColor("#FACC15");
                    btnRemColor = Color.parseColor("#FDE68A");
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

            // 1. Equipped Achievement Title Pill
            views.setTextViewText(R.id.widget_title_pill,
                    (equippedTitle != null && !equippedTitle.isEmpty())
                            ? equippedTitle
                            : ("⚡ " + pet.stageTitle));

            // 2. Frosted Glass Hero Countdown Card
            if (nearest != null) {
                int remain = nearest.daysRemainingFrom(Calendar.getInstance());
                if (remain > 0) {
                    views.setTextViewText(R.id.widget_countdown_main, DiscordMarkdown.renderNotification(nearest.title));
                    String cleanMotto = nearest.motto != null ? DiscordMarkdown.strip(nearest.motto).replace('\n', ' ').trim() : "";
                    views.setTextViewText(R.id.widget_countdown_sub,
                            "📅 " + nearest.formatDate()
                                    + (!cleanMotto.isEmpty()
                                    ? (" · " + cleanMotto) : " · 穩定刷題衝高分！"));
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
                    views.setTextViewText(R.id.widget_countdown_main, "🔥 " + DiscordMarkdown.strip(nearest.title));
                    views.setTextViewText(R.id.widget_countdown_sub, "今天上戰場！保持平常心穩拿高分 ⚡");
                    views.setTextViewText(R.id.widget_days_num, "0");
                    views.setTextViewText(R.id.widget_days_unit, "今天!");
                    views.setTextColor(R.id.widget_days_num, Color.parseColor(isLightSkin ? "#E11D48" : "#FB7185"));
                    views.setTextColor(R.id.widget_days_unit, Color.parseColor(isLightSkin ? "#BE123C" : "#FDA4AF"));
                } else {
                    views.setTextViewText(R.id.widget_countdown_main, "設定下一次段考");
                    views.setTextViewText(R.id.widget_countdown_sub, "上次「" + DiscordMarkdown.strip(nearest.title) + "」已結束！");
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

            // 2.5 Optional Today's Exam Fortune Slip Quote Ticker (auto-hide on ultra-short grids to prevent clipping)
            if (showFortune && fortuneQuote != null && !fortuneQuote.isEmpty() && availHeightDp >= 114) {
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
                        dotRes = dotTodayRes;
                    } else if (day.checkedIn && day.minutes >= 15) {
                        dotRes = R.drawable.widget_dot_high;
                    } else if (day.checkedIn) {
                        dotRes = R.drawable.widget_dot_low;
                    }
                }
                views.setImageViewResource(HEATMAP_DOT_IDS[i], dotRes);
            }

            // 4. Right Scenic EE Pet Stage Showcase — Retina HD ARGB_8888 PNG via WidgetFrameProvider URI
            //    Binder IPC stays < 1 KB (vs 508 KB limit), matching native display pixel density & exact aspect ratio!
            int boxWidthDp = 106;
            int boxHeightDp = Math.max(106, availHeightDp - 18);
            float aspectRatio = Math.max(0.95f, Math.min(1.85f, boxHeightDp / (float) boxWidthDp));
            float density = ctx.getResources().getDisplayMetrics().density;

            final int frameCount = useAnimatedLayout ? PET_FRAME_IDS.length : 1;
            final int renderW;
            final int renderH;
            if (useAnimatedLayout) {
                float scale = Math.max(2.0f, Math.min(2.85f, density));
                int w = Math.max(212, Math.min(300, Math.round(boxWidthDp * scale)));
                int h = Math.max(212, Math.min(500, Math.round(w * aspectRatio)));
                // Keep per-frame decoded ARGB_8888 <= ~540 KB (~6.3 MB max across all 12 frames in launcher RAM)
                long pixels = (long) w * (long) h;
                if (pixels > 135_000L) {
                    float down = (float) Math.sqrt(135_000.0 / (double) pixels);
                    w = Math.max(180, Math.round(w * down));
                    h = Math.max(180, Math.round(h * down));
                }
                renderW = w;
                renderH = h;
            } else {
                float scale = Math.max(2.2f, Math.min(3.2f, density));
                renderW = Math.max(232, Math.min(340, Math.round(boxWidthDp * scale)));
                renderH = Math.max(232, Math.min(600, Math.round(renderW * aspectRatio)));
            }

            int dispLv = pet.effectiveDisplayLevel();
            int bgLv = pet.effectiveBackdropLevel();
            int effHead = pet.appearance != null
                    ? pet.appearance.resolveEffectiveHead(pet.level, dispLv)
                    : EEPetManager.defaultHeadForLevel(dispLv);
            int effBack = pet.appearance != null
                    ? pet.appearance.resolveEffectiveBack(pet.level, dispLv)
                    : EEPetManager.defaultBackForLevel(dispLv);
            String visualSig = RENDER_CACHE_VERSION
                    + (useAnimatedLayout ? (":A" + frameCount) : ":S1")
                    + ":" + renderW + "x" + renderH
                    + ":lv" + pet.level + ":d" + dispLv + ":bg" + bgLv
                    + ":bat" + pet.batteryPercent
                    + ":th" + (pet.appearance != null ? pet.appearance.colorTheme : 0)
                    + ":bs" + (pet.appearance != null ? pet.appearance.bodyStyle : 0)
                    + ":es" + (pet.appearance != null ? pet.appearance.eyeStyle : 0)
                    + ":hd" + effHead + ":bk" + effBack
                    + ":dc" + roomDecorMask
                    + ":rt" + PetPowerupManager.getSelectedRoomTheme(ctx)
                    + ":do" + PetPowerupManager.getDecorOffsetsJson(ctx).hashCode();

            SharedPreferences cachePrefs = ctx.getSharedPreferences(PREFS_FRAME_CACHE, Context.MODE_PRIVATE);
            String sigKey = "sig_" + appWidgetId;
            String genKey = "gen_" + appWidgetId;
            String cachedSig = cachePrefs.getString(sigKey, "");
            long cachedGen = cachePrefs.getLong(genKey, 0L);

            boolean compatBitmapMode = FunArcadeManager.isWidgetCompatBitmapMode(ctx);
            Uri[] frameUris = null;
            long activeGen = 0L;
            long prevGenToPrune = 0L;

            if (!compatBitmapMode) {
                if (!forceRedraw && visualSig.equals(cachedSig) && cachedGen > 0L
                        && WidgetFrameProvider.allFramesPresent(ctx, appWidgetId, cachedGen, frameCount)) {
                    frameUris = new Uri[frameCount];
                    for (int i = 0; i < frameCount; i++) {
                        frameUris[i] = WidgetFrameProvider.buildFrameUri(appWidgetId, cachedGen, i);
                    }
                    activeGen = cachedGen;
                } else {
                    final long newGen = Math.max(cachedGen + 1L, System.currentTimeMillis());
                    final Uri[] built = new Uri[frameCount];
                    int written = EEPetView.renderWidgetShowcaseFramesStreaming(
                            ctx, pet, renderW, renderH, frameCount, roomDecorMask,
                            (idx, bmp) -> {
                                Uri uri = WidgetFrameProvider.writeFramePng(ctx, appWidgetId, newGen, idx, bmp);
                                if (uri == null) return false;
                                built[idx] = uri;
                                return true;
                            });
                    if (written == frameCount) {
                        frameUris = built;
                        activeGen = newGen;
                        prevGenToPrune = cachedGen;
                    } else {
                        WidgetFrameProvider.pruneWidgetFrames(ctx, appWidgetId, cachedGen, -1L);
                    }
                }
            }

            if (frameUris != null) {
                if (useAnimatedLayout) {
                    for (int i = 0; i < PET_FRAME_IDS.length && i < frameUris.length; i++) {
                        views.setImageViewUri(PET_FRAME_IDS[i], frameUris[i]);
                    }
                } else {
                    views.setImageViewUri(R.id.widget_pet_static, frameUris[0]);
                }
            } else {
                // Storage-full fallback: compact in-memory Bitmap under Binder limit
                if (useAnimatedLayout) {
                    int fbW = 96;
                    int fbH = Math.max(96, Math.min(114, Math.round(fbW * Math.min(1.30f, aspectRatio))));
                    Bitmap[] frames = EEPetView.renderWidgetShowcaseFrames(
                            ctx, pet, fbW, fbH, PET_FRAME_IDS.length,
                            skinCornerBackgroundColor(skinId), roomDecorMask);
                    for (int i = 0; i < PET_FRAME_IDS.length && i < frames.length; i++) {
                        if (frames[i] != null) {
                            fallbackBitmaps.add(frames[i]);
                            views.setImageViewBitmap(PET_FRAME_IDS[i], frames[i]);
                        }
                    }
                } else {
                    int fbW = 200;
                    int fbH = Math.max(200, Math.min(280, Math.round(fbW * Math.min(1.40f, aspectRatio))));
                    Bitmap showcaseBmp = EEPetView.renderWidgetShowcaseSnapshot(ctx, pet, fbW, fbH);
                    if (showcaseBmp != null) {
                        fallbackBitmaps.add(showcaseBmp);
                        views.setImageViewBitmap(R.id.widget_pet_static, showcaseBmp);
                    }
                }
            }

            views.setTextViewText(R.id.widget_pet_battery, "🔋" + pet.batteryPercent + "%");
            views.setTextViewText(R.id.widget_pet_level, "Lv." + pet.level + " " + pet.name);

            // 5. Click PendingIntents (distinct requestCodes & explicit extras)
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

            if (frameUris != null && activeGen > 0L) {
                cachePrefs.edit()
                        .putString(sigKey, visualSig)
                        .putLong(genKey, activeGen)
                        .apply();
                synchronized (WORKER_LOCK) {
                    ACTIVE_GEN_BY_WIDGET.put(appWidgetId, activeGen);
                }
                if (prevGenToPrune > 0L && prevGenToPrune != activeGen) {
                    // Keep activeGen + prevGenToPrune briefly while launcher finishes decoding, then drop prevGenToPrune
                    WidgetFrameProvider.pruneWidgetFrames(ctx, appWidgetId, activeGen, prevGenToPrune);
                    final Context appCtx = ctx.getApplicationContext();
                    final long keepOnlyGen = activeGen;
                    getRenderHandler().postDelayed(() -> {
                        synchronized (WORKER_LOCK) {
                            Long cur = ACTIVE_GEN_BY_WIDGET.get(appWidgetId);
                            if (cur == null || cur != keepOnlyGen) return;
                        }
                        WidgetFrameProvider.pruneWidgetFrames(appCtx, appWidgetId, keepOnlyGen, -1L);
                    }, DELAYED_PRUNE_MS);
                }
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            for (Bitmap bmp : fallbackBitmaps) {
                try {
                    if (bmp != null && !bmp.isRecycled()) {
                        bmp.recycle();
                    }
                } catch (Throwable ignored) {
                }
            }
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

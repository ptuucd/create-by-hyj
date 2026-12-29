package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.RemoteViews;

import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Native Android Home Screen Widget displaying the user's Weekly Class Timetable (Mon-Fri, Periods 1-8)
 * with live Today column highlight, active/next class status banner, Light/Dark mode sync,
 * and crisp high-DPI PNG delivery via {@link WidgetFrameProvider} (< 1 KB Binder IPC).
 */
public final class HYJTimetableWidgetProvider extends AppWidgetProvider {

    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";

    private static final int[] PERIOD_START_MIN = {
            8 * 60 + 10, 9 * 60 + 10, 10 * 60 + 10, 11 * 60 + 10,
            13 * 60 + 10, 14 * 60 + 10, 15 * 60 + 10, 16 * 60 + 10
    };
    private static final int[] PERIOD_END_MIN = {
            9 * 60, 10 * 60, 11 * 60, 12 * 60,
            14 * 60, 15 * 60, 16 * 60, 17 * 60
    };
    private static final String[] PERIOD_TIMES = {
            "08:10", "09:10", "10:10", "11:10",
            "13:10", "14:10", "15:10", "16:10"
    };

    private static final String[][] PALETTE_LIGHT = {
            {"#DBEAFE", "#93C5FD", "#1E40AF"},
            {"#FEF3C7", "#FCD34D", "#92400E"},
            {"#D1FAE5", "#6EE7B7", "#065F46"},
            {"#EDE9FE", "#C4B5FD", "#5B21B6"},
            {"#FCE7F3", "#F9A8D4", "#9D174D"},
            {"#CFFAFE", "#67E8F9", "#155E75"},
            {"#FFEDD5", "#FDBA74", "#9A3412"},
            {"#E0E7FF", "#A5B4FC", "#3730A3"}
    };

    private static final String[][] PALETTE_DARK = {
            {"#172554", "#3B82F6", "#BFDBFE"},
            {"#3B260A", "#D97706", "#FDE68A"},
            {"#0B3227", "#10B981", "#A7F3D0"},
            {"#2A1754", "#8B5CF6", "#DDD6FE"},
            {"#42122B", "#EC4899", "#FBCFE8"},
            {"#0D3342", "#06B6D4", "#A5F3FC"},
            {"#3D1D0D", "#F97316", "#FED7AA"},
            {"#1E1B4B", "#6366F1", "#C7D2FE"}
    };

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "hyj-timetable-widget");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final AtomicLong GEN_SEQ = new AtomicLong(1L);
    private static final Map<Integer, Long> ACTIVE_GEN = new HashMap<>();

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null || appWidgetIds.length == 0) {
            return;
        }
        final Context appCtx = context.getApplicationContext();
        final int[] idsCopy = appWidgetIds.clone();
        final PendingResult pending = goAsync();
        WORKER.execute(() -> {
            try {
                for (int id : idsCopy) {
                    updateSingleWidgetSync(appCtx, appWidgetManager, id);
                }
            } catch (Throwable ignored) {
            } finally {
                if (pending != null) {
                    try {
                        pending.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager,
                                          int appWidgetId, Bundle newOptions) {
        if (context == null || appWidgetManager == null) return;
        final Context appCtx = context.getApplicationContext();
        final PendingResult pending = goAsync();
        WORKER.execute(() -> {
            try {
                updateSingleWidgetSync(appCtx, appWidgetManager, appWidgetId);
            } catch (Throwable ignored) {
            } finally {
                if (pending != null) {
                    try {
                        pending.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    private static final String PREFS_TT_GEN = "hyj_timetable_widget_gen";

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        if (context == null || appWidgetIds == null) return;
        final Context appCtx = context.getApplicationContext();
        WORKER.execute(() -> {
            android.content.SharedPreferences.Editor ed =
                    appCtx.getSharedPreferences(PREFS_TT_GEN, Context.MODE_PRIVATE).edit();
            for (int id : appWidgetIds) {
                synchronized (ACTIVE_GEN) {
                    ACTIVE_GEN.remove(id);
                }
                ed.remove("gen_" + id);
                WidgetFrameProvider.deleteAllFramesForWidget(appCtx, id);
            }
            ed.apply();
        });
    }

    @Override
    public void onDisabled(Context context) {
        super.onDisabled(context);
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        final PendingResult pr = goAsync();
        WORKER.execute(() -> {
            try {
                synchronized (ACTIVE_GEN) {
                    ACTIVE_GEN.clear();
                }
                appCtx.getSharedPreferences(PREFS_TT_GEN, Context.MODE_PRIVATE).edit().clear().apply();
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
                    try { pr.finish(); } catch (Throwable ignored) {}
                }
            }
        });
    }

    public static void requestUpdate(Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        WORKER.execute(() -> {
            try {
                AppWidgetManager mgr = AppWidgetManager.getInstance(appCtx);
                if (mgr == null) return;
                ComponentName cn = new ComponentName(appCtx, HYJTimetableWidgetProvider.class);
                int[] ids = mgr.getAppWidgetIds(cn);
                if (ids == null || ids.length == 0) return;
                for (int id : ids) {
                    updateSingleWidgetSync(appCtx, mgr, id);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    public static boolean requestPinWidget(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            return Api26PinHelper.requestPin(activity);
        }
        return false;
    }

    private static void updateSingleWidgetSync(Context appCtx, AppWidgetManager mgr, int appWidgetId) {
        Bitmap bmp = null;
        try {
            Bundle opts = mgr.getAppWidgetOptions(appWidgetId);
            boolean landscape = appCtx.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            int minW = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320) : 320;
            int maxW = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minW) : minW;
            int minH = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 240) : 240;
            int maxH = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minH) : minH;
            int wDp = landscape ? (maxW > 0 ? maxW : minW) : minW;
            int hDp = landscape ? minH : (maxH > 0 ? maxH : minH);
            if (wDp < 160) wDp = 320;
            if (hDp < 100) hDp = 240;

            float aspect = Math.max(0.45f, Math.min(1.85f, (float) hDp / (float) wDp));
            int bmpW = 960;
            int bmpH = Math.max(520, Math.min(1480, Math.round(bmpW * aspect)));

            boolean darkMode = appCtx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_DARK_MODE, false);
            List<StudyHubStore.ClassSlotItem> slots = StudyHubStore.loadWeeklyTimetable(appCtx);
            bmp = renderTimetableBitmap(slots, bmpW, bmpH, darkMode);

            RemoteViews views = new RemoteViews(appCtx.getPackageName(), R.layout.widget_hyj_timetable);
            android.content.SharedPreferences genSp = appCtx.getSharedPreferences(PREFS_TT_GEN, Context.MODE_PRIVATE);
            long prevGen;
            long newGen = System.currentTimeMillis() * 100L + (GEN_SEQ.incrementAndGet() % 100L);
            synchronized (ACTIVE_GEN) {
                Long prev = ACTIVE_GEN.get(appWidgetId);
                prevGen = prev != null ? prev : genSp.getLong("gen_" + appWidgetId, -1L);
                ACTIVE_GEN.put(appWidgetId, newGen);
            }
            genSp.edit().putLong("gen_" + appWidgetId, newGen).apply();

            Uri uri = WidgetFrameProvider.writeFramePng(appCtx, appWidgetId, newGen, 0, bmp);
            if (uri != null) {
                views.setImageViewUri(R.id.timetable_widget_img, uri);
            } else {
                views.setImageViewBitmap(R.id.timetable_widget_img, bmp);
            }

            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            Intent openIntent = new Intent(appCtx, MainActivity.class);
            openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            openIntent.putExtra(HYJHomeWidgetProvider.EXTRA_OPEN_HUB_TAB, StudyHubActivity.TAB_SCHEDULE);
            openIntent.putExtra(StudyHubActivity.EXTRA_OPEN_WEEKLY_SCHEDULE, true);
            PendingIntent openPi = PendingIntent.getActivity(appCtx, 7201 + (appWidgetId & 0xFF), openIntent, piFlags);
            views.setOnClickPendingIntent(R.id.timetable_widget_root, openPi);
            views.setOnClickPendingIntent(R.id.timetable_widget_img, openPi);

            // Deliver new URI BEFORE pruning obsolete PNG frames
            mgr.updateAppWidget(appWidgetId, views);

            if (uri != null) {
                final long keepGen = newGen;
                WidgetFrameProvider.pruneWidgetFrames(appCtx, appWidgetId, keepGen, prevGen);
                MAIN_HANDLER.postDelayed(() -> WORKER.execute(() -> {
                    synchronized (ACTIVE_GEN) {
                        Long cur = ACTIVE_GEN.get(appWidgetId);
                        if (cur == null || cur != keepGen) return;
                    }
                    WidgetFrameProvider.pruneWidgetFrames(appCtx, appWidgetId, keepGen, -1L);
                }), 4000L);
            }
        } catch (Throwable ignored) {
        } finally {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    private static Bitmap renderTimetableBitmap(
            List<StudyHubStore.ClassSlotItem> slots, int W, int H, boolean darkMode) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);

        // Rounded outer widget card
        RectF outer = new RectF(4f, 4f, W - 4f, H - 4f);
        Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgP.setShader(new LinearGradient(0f, 0f, W, H,
                Color.parseColor(darkMode ? "#0B1222" : "#F8FAFC"),
                Color.parseColor(darkMode ? "#131D36" : "#EEF2FF"),
                Shader.TileMode.CLAMP));
        c.drawRoundRect(outer, 34f, 34f, bgP);

        Paint borderP = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderP.setStyle(Paint.Style.STROKE);
        borderP.setStrokeWidth(3f);
        borderP.setColor(Color.parseColor(darkMode ? "#26334D" : "#CBD5E1"));
        c.drawRoundRect(outer, 34f, 34f, borderP);

        // Determine today weekday (1=Mon..5=Fri, 0=Weekend) and active/next period
        Calendar now = Calendar.getInstance();
        int dow = now.get(Calendar.DAY_OF_WEEK);
        int todayWd = (dow >= Calendar.MONDAY && dow <= Calendar.FRIDAY) ? (dow - Calendar.MONDAY + 1) : 0;
        int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);

        Map<String, StudyHubStore.ClassSlotItem> gridMap = new HashMap<>();
        Map<String, Integer> subjColor = new HashMap<>();
        int colorIdx = 0;
        if (slots != null) {
            for (StudyHubStore.ClassSlotItem s : slots) {
                if (s == null || s.subject == null || s.subject.trim().isEmpty()) continue;
                gridMap.put(s.weekday + "_" + s.period, s);
                String k = s.subject.trim();
                if (!subjColor.containsKey(k)) subjColor.put(k, colorIdx++);
            }
        }

        int activePeriod = -1;
        StudyHubStore.ClassSlotItem activeSlot = null;
        StudyHubStore.ClassSlotItem nextSlot = null;
        if (todayWd >= 1 && todayWd <= 5) {
            for (int p = 1; p <= 8; p++) {
                StudyHubStore.ClassSlotItem cand = gridMap.get(todayWd + "_" + p);
                if (nowMin >= PERIOD_START_MIN[p - 1] && nowMin <= PERIOD_END_MIN[p - 1]) {
                    activePeriod = p;
                    if (cand != null) activeSlot = cand;
                } else if (nowMin < PERIOD_START_MIN[p - 1] && nextSlot == null && cand != null) {
                    nextSlot = cand;
                }
            }
        }

        float pad = 22f;
        float topBarH = 62f;

        // Top Header Bar
        Paint titleP = new Paint(Paint.ANTI_ALIAS_FLAG);
        titleP.setColor(Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A"));
        titleP.setTextSize(30f);
        titleP.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText("⚡ 每週課表", pad + 6f, pad + 38f, titleP);

        String statusText;
        int statusBg;
        int statusFg;
        if (activeSlot != null) {
            String rm = (activeSlot.roomOrNote != null && !activeSlot.roomOrNote.trim().isEmpty())
                    ? (" · " + activeSlot.roomOrNote.trim()) : "";
            statusText = "🟢 第" + activeSlot.period + "節 " + activeSlot.subject + rm;
            statusBg = Color.parseColor(darkMode ? "#064E3B" : "#DCFCE7");
            statusFg = Color.parseColor(darkMode ? "#6EE7B7" : "#047857");
        } else if (nextSlot != null) {
            statusText = "⏭️ 下堂 " + PERIOD_TIMES[nextSlot.period - 1] + " " + nextSlot.subject;
            statusBg = Color.parseColor(darkMode ? "#1E3A8A" : "#DBEAFE");
            statusFg = Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8");
        } else if (!gridMap.isEmpty()) {
            statusText = "📅 共 " + gridMap.size() + " 堂課・點擊編輯";
            statusBg = Color.parseColor(darkMode ? "#1E293B" : "#E2E8F0");
            statusFg = Color.parseColor(darkMode ? "#CBD5E1" : "#334155");
        } else {
            statusText = "🤖 點擊用 AI 匯入課表";
            statusBg = Color.parseColor(darkMode ? "#1E3A8A" : "#DBEAFE");
            statusFg = Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8");
        }
        if (statusText.length() > 24) statusText = statusText.substring(0, 23) + "…";

        Paint pillTp = new Paint(Paint.ANTI_ALIAS_FLAG);
        pillTp.setColor(statusFg);
        pillTp.setTextSize(22f);
        pillTp.setTypeface(Typeface.DEFAULT_BOLD);
        float sw = Math.min(W - pad * 2f - 210f, pillTp.measureText(statusText) + 32f);
        RectF pillR = new RectF(W - pad - sw, pad + 6f, W - pad, pad + 48f);
        Paint pillBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        pillBg.setColor(statusBg);
        c.drawRoundRect(pillR, 999f, 999f, pillBg);
        pillTp.setTextAlign(Paint.Align.CENTER);
        c.drawText(statusText, pillR.centerX(), pillR.centerY() + 8f, pillTp);

        // Empty state card
        if (gridMap.isEmpty()) {
            Paint emptyTitle = new Paint(Paint.ANTI_ALIAS_FLAG);
            emptyTitle.setColor(Color.parseColor(darkMode ? "#F1F5F9" : "#1E293B"));
            emptyTitle.setTextSize(34f);
            emptyTitle.setTypeface(Typeface.DEFAULT_BOLD);
            emptyTitle.setTextAlign(Paint.Align.CENTER);
            c.drawText("📅 尚未建立每週課表", W * 0.5f, H * 0.48f, emptyTitle);

            Paint emptySub = new Paint(Paint.ANTI_ALIAS_FLAG);
            emptySub.setColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
            emptySub.setTextSize(24f);
            emptySub.setTextAlign(Paint.Align.CENTER);
            c.drawText("點擊此桌面小工具 → 一鍵複製 AI 提示詞匯入 Excel／課表！", W * 0.5f, H * 0.58f, emptySub);
            return bmp;
        }

        // Compute adaptive 5x8 grid layout
        float innerLeft = pad;
        float innerRight = W - pad;
        float innerTop = pad + topBarH;
        float innerBot = H - pad;

        float leftColW = 66f;
        float headH = Math.max(36f, Math.min(48f, (innerBot - innerTop) * 0.08f));
        float colGap = 7f;
        float rowGap = 6f;
        float lunchGap = (innerBot - innerTop) >= 560f ? 14f : 6f;
        float dayColW = (innerRight - innerLeft - leftColW - colGap * 5f) / 5f;
        float rowH = (innerBot - innerTop - headH - lunchGap - rowGap * 7f) / 8f;

        String[] days = {"週一", "週二", "週三", "週四", "週五"};
        Paint headFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint headText = new Paint(Paint.ANTI_ALIAS_FLAG);
        headText.setTextSize(Math.min(24f, headH * 0.58f));
        headText.setTypeface(Typeface.DEFAULT_BOLD);
        headText.setTextAlign(Paint.Align.CENTER);

        for (int d = 0; d < 5; d++) {
            boolean isToday = (d + 1 == todayWd);
            float x = innerLeft + leftColW + colGap + d * (dayColW + colGap);
            RectF hr = new RectF(x, innerTop, x + dayColW, innerTop + headH - 5f);
            headFill.setColor(isToday
                    ? Color.parseColor("#2563EB")
                    : Color.parseColor(darkMode ? "#1E293B" : "#E2E8F0"));
            headText.setColor(isToday
                    ? Color.WHITE
                    : Color.parseColor(darkMode ? "#93C5FD" : "#1E3A8A"));
            c.drawRoundRect(hr, 12f, 12f, headFill);
            c.drawText(isToday ? ("★" + days[d]) : days[d], hr.centerX(), hr.centerY() + headText.getTextSize() * 0.36f, headText);
        }

        Paint pNumP = new Paint(Paint.ANTI_ALIAS_FLAG);
        pNumP.setColor(Color.parseColor(darkMode ? "#E2E8F0" : "#0F172A"));
        pNumP.setTextSize(Math.max(17f, Math.min(24f, rowH * 0.42f)));
        pNumP.setTypeface(Typeface.DEFAULT_BOLD);
        pNumP.setTextAlign(Paint.Align.CENTER);

        Paint pTimeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        pTimeP.setColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
        pTimeP.setTextSize(Math.max(13f, Math.min(17f, rowH * 0.28f)));
        pTimeP.setTextAlign(Paint.Align.CENTER);

        Paint emptyCellP = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint slotFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint slotStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        slotStroke.setStyle(Paint.Style.STROKE);

        Paint subjP = new Paint(Paint.ANTI_ALIAS_FLAG);
        subjP.setTypeface(Typeface.DEFAULT_BOLD);
        subjP.setTextAlign(Paint.Align.CENTER);

        Paint roomP = new Paint(Paint.ANTI_ALIAS_FLAG);
        roomP.setTextSize(Math.max(13f, Math.min(17f, rowH * 0.25f)));
        roomP.setTextAlign(Paint.Align.CENTER);

        String[][] palette = darkMode ? PALETTE_DARK : PALETTE_LIGHT;
        boolean compactRows = rowH < 66f;

        for (int p = 1; p <= 8; p++) {
            float y = innerTop + headH + (p - 1) * (rowH + rowGap) + (p >= 5 ? lunchGap : 0f);
            float lcX = innerLeft + leftColW * 0.5f;
            if (compactRows) {
                c.drawText(String.valueOf(p), lcX, y + rowH * 0.64f, pNumP);
            } else {
                c.drawText(String.valueOf(p), lcX, y + rowH * 0.46f, pNumP);
                c.drawText(PERIOD_TIMES[p - 1], lcX, y + rowH * 0.78f, pTimeP);
            }

            for (int wd = 1; wd <= 5; wd++) {
                float x = innerLeft + leftColW + colGap + (wd - 1) * (dayColW + colGap);
                RectF cell = new RectF(x, y, x + dayColW, y + rowH);
                boolean isTodayCol = (wd == todayWd);
                boolean isNowCell = isTodayCol && (p == activePeriod);

                StudyHubStore.ClassSlotItem slot = gridMap.get(wd + "_" + p);
                if (slot == null || slot.subject == null || slot.subject.trim().isEmpty()) {
                    emptyCellP.setColor(isTodayCol
                            ? Color.parseColor(darkMode ? "#17233B" : "#EFF6FF")
                            : Color.parseColor(darkMode ? "#111A2E" : "#FFFFFF"));
                    c.drawRoundRect(cell, 12f, 12f, emptyCellP);
                    continue;
                }

                String subj = slot.subject.trim();
                int ci = subjColor.containsKey(subj) ? subjColor.get(subj) : 0;
                String[] pal = palette[ci % palette.length];
                slotFill.setColor(Color.parseColor(pal[0]));
                slotStroke.setColor(isNowCell ? Color.parseColor("#F59E0B") : Color.parseColor(pal[1]));
                slotStroke.setStrokeWidth(isNowCell ? 4f : (isTodayCol ? 2.5f : 1.5f));
                int textColor = Color.parseColor(pal[2]);

                c.drawRoundRect(cell, 12f, 12f, slotFill);
                c.drawRoundRect(cell, 12f, 12f, slotStroke);

                String room = (!compactRows && slot.roomOrNote != null) ? slot.roomOrNote.trim() : "";
                boolean hasRoom = !room.isEmpty();

                float maxFont = Math.min(25f, rowH * (compactRows ? 0.44f : 0.34f));
                float fontSize = subj.length() <= 4 ? maxFont : (subj.length() <= 6 ? maxFont * 0.88f : maxFont * 0.78f);
                subjP.setTextSize(Math.max(15f, fontSize));
                subjP.setColor(textColor);

                if (compactRows || subj.length() <= 5) {
                    String display = subj.length() > 6 ? (subj.substring(0, 5) + "…") : subj;
                    float baseY = hasRoom ? (cell.centerY() - 3f) : (cell.centerY() + subjP.getTextSize() * 0.36f);
                    c.drawText(display, cell.centerX(), baseY, subjP);
                } else {
                    int split = Math.min(5, (subj.length() + 1) / 2);
                    String l1 = subj.substring(0, split);
                    String l2 = subj.substring(split);
                    if (l2.length() > 6) l2 = l2.substring(0, 5) + "…";
                    float lineStep = subjP.getTextSize() * 1.15f;
                    float topY = hasRoom ? (cell.centerY() - lineStep * 0.48f) : (cell.centerY() - lineStep * 0.14f);
                    c.drawText(l1, cell.centerX(), topY, subjP);
                    c.drawText(l2, cell.centerX(), topY + lineStep, subjP);
                }

                if (hasRoom) {
                    if (room.length() > 7) room = room.substring(0, 6) + "…";
                    roomP.setColor(Color.argb(205, Color.red(textColor), Color.green(textColor), Color.blue(textColor)));
                    c.drawText(room, cell.centerX(), cell.bottom - 10f, roomP);
                }
            }
        }
        return bmp;
    }

    private static final class Api26PinHelper {
        static boolean requestPin(Activity activity) {
            try {
                AppWidgetManager mgr = activity.getSystemService(AppWidgetManager.class);
                if (mgr == null || !mgr.isRequestPinAppWidgetSupported()) {
                    return false;
                }
                ComponentName provider = new ComponentName(activity, HYJTimetableWidgetProvider.class);
                return mgr.requestPinAppWidget(provider, null, null);
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}

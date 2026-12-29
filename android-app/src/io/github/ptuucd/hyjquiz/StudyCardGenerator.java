package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Generates a high-resolution (1080x1540) Study Battle Card PNG poster featuring:
 * - 4 selectable poster themes (Cyber Blue, Imperial Black-Gold, Sakura Neon, Minimal Editorial Light)
 * - User's actual customized EE Pet & animated backdrop snapshot
 * - Equipped Achievement Title pill & Pet Lv/Stage (with anti-overlap truncation)
 * - 4 stat tiles: Streak, Total Study Minutes, Best Quiz Combo, Unlocked Achievements
 * - Live 28-day study heatmap grid with intensity legend
 * - Dedicated frosted exam-countdown pill strictly separated from the bottom footer & optional QR badge
 * Supports 1-tap Share (with ClipData for Android 10-15) and Save to Photos (MediaStore API 29+).
 */
public final class StudyCardGenerator {

    static final int CARD_W = 1080;
    static final int CARD_H = 1540;

    public static final int THEME_CYBER_BLUE = 0;
    public static final int THEME_IMPERIAL_GOLD = 1;
    public static final int THEME_SAKURA_NEON = 2;
    public static final int THEME_MINIMAL_LIGHT = 3;
    public static final int THEME_COUNT = 4;

    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_CARD_THEME = "study_card_theme_v1";
    private static final String KEY_CARD_QR = "study_card_include_qr_v1";

    private static final String[] THEME_LABELS = {
            "⚡ 賽博藍", "👑 黑金皇", "🌸 櫻花紫", "🧾 極簡白"
    };

    // Layout geometry constants (verified zero overlap between every vertical band)
    static final float STAGE_TOP = 136f;
    static final float STAGE_BOTTOM = 540f;
    static final float HERO_INFO_Y = 602f;
    static final float GRID_TOP = 678f;
    static final float TILE_H = 148f;
    static final float TILE_GAP = 24f;
    static final float HEAT_TOP = GRID_TOP + TILE_H * 2f + TILE_GAP + 26f; // 1024
    static final float HEAT_BOTTOM = HEAT_TOP + 238f;                      // 1262
    static final float COUNTDOWN_TOP = HEAT_BOTTOM + 22f;                  // 1284
    static final float COUNTDOWN_BOTTOM = COUNTDOWN_TOP + 74f;             // 1358
    static final float FOOTER_DIVIDER_Y = COUNTDOWN_BOTTOM + 18f;          // 1376
    static final float FOOTER_QR_TOP = FOOTER_DIVIDER_Y + 12f;             // 1388
    static final float FOOTER_QR_SIZE = 114f;                              // 1388..1502 (outer rim at 1514)

    // Verified ISO/IEC 18004 Version 4-M (33x33) QR matrix for:
    // https://github.com/ptuucd/create-by-hyj/releases/latest
    static final String[] DOWNLOAD_QR_MATRIX = {
            "#######.##..###..#...##...#######",
            "#.....#...#.#...#.#.....#.#.....#",
            "#.###.#.#..###.#.#.#.#.#..#.###.#",
            "#.###.#..........##..##...#.###.#",
            "#.###.#..#.#.#.#.#...#....#.###.#",
            "#.....#.##.##..#..#..#..#.#.....#",
            "#######.#.#.#.#.#.#.#.#.#.#######",
            ".........###..###.#.#...#........",
            "#.#...##..#.#...#..#..##...#..#.#",
            "#.#.##...#..#####.###..##.#..#..#",
            "..#..##.#.##...##.###.####...##.#",
            "#..###..#..###.#..#...#...####.#.",
            "#.##.##......#.#...#....####.....",
            ".#.....#.##.##....####.##.##...##",
            "###.####..####.#.#.#...##...##..#",
            "#.####...##...#...#.....###.##...",
            "#..#.##...#..###...#....#.##...#.",
            "#.#.#...#.##.####..##..##.#..#..#",
            ".####.##.#.#...#.#.#.#.##..#.####",
            "###.#...#.##.#.#...##.#.###.##.#.",
            ".#....#.####.######.#..##.#.....#",
            ".....#.#.###..#.#..##.######..#.#",
            "##.##.#.#....##.#.###.##..###.#.#",
            "....#...#..##.###.#.#.#.###.#..##",
            "##.######..#.##.#...#..#######..#",
            "........#..#...###.#...##...#...#",
            "#######.#.####.#...#..#.#.#.###.#",
            "#.....#..#.##..###..#.###...##...",
            "#.###.#..##..#...#..#.#######...#",
            "#.###.#..#.#.......###.#.#.######",
            "#.###.#.##...###.#.#...#.#.##.###",
            "#.....#..######....##.#.#..###...",
            "#######.#....####.#.#...##.###..#"
    };

    private static final class CardPalette {
        final boolean lightMode;
        final int[] bgGrad;
        final int gridLineColor;
        final int[] borderGrad;
        final int brandColor;
        final int dateColor;
        final int stageRimColor;
        final int petNameColor;
        final int petLvColor;
        final int pillStart;
        final int pillEnd;
        final int pillTextColor;
        final int tileFill;
        final int tileLabelColor;
        final int tileSubColor;
        final int accentStreak;
        final int accentTime;
        final int accentCombo;
        final int accentBadge;
        final int heatCardFill;
        final int heatCardStroke;
        final int heatTitleColor;
        final int[] heatScale; // 0=empty, 1=low, 2=mid, 3=high
        final int heatTodayStroke;
        final int countdownBg;
        final int countdownStroke;
        final int countdownText;
        final int footerDivider;
        final int footerTitle;
        final int footerSub;

        CardPalette(boolean lightMode, int[] bgGrad, int gridLineColor, int[] borderGrad,
                    int brandColor, int dateColor, int stageRimColor,
                    int petNameColor, int petLvColor, int pillStart, int pillEnd, int pillTextColor,
                    int tileFill, int tileLabelColor, int tileSubColor,
                    int accentStreak, int accentTime, int accentCombo, int accentBadge,
                    int heatCardFill, int heatCardStroke, int heatTitleColor,
                    int[] heatScale, int heatTodayStroke,
                    int countdownBg, int countdownStroke, int countdownText,
                    int footerDivider, int footerTitle, int footerSub) {
            this.lightMode = lightMode;
            this.bgGrad = bgGrad;
            this.gridLineColor = gridLineColor;
            this.borderGrad = borderGrad;
            this.brandColor = brandColor;
            this.dateColor = dateColor;
            this.stageRimColor = stageRimColor;
            this.petNameColor = petNameColor;
            this.petLvColor = petLvColor;
            this.pillStart = pillStart;
            this.pillEnd = pillEnd;
            this.pillTextColor = pillTextColor;
            this.tileFill = tileFill;
            this.tileLabelColor = tileLabelColor;
            this.tileSubColor = tileSubColor;
            this.accentStreak = accentStreak;
            this.accentTime = accentTime;
            this.accentCombo = accentCombo;
            this.accentBadge = accentBadge;
            this.heatCardFill = heatCardFill;
            this.heatCardStroke = heatCardStroke;
            this.heatTitleColor = heatTitleColor;
            this.heatScale = heatScale;
            this.heatTodayStroke = heatTodayStroke;
            this.countdownBg = countdownBg;
            this.countdownStroke = countdownStroke;
            this.countdownText = countdownText;
            this.footerDivider = footerDivider;
            this.footerTitle = footerTitle;
            this.footerSub = footerSub;
        }
    }

    private static CardPalette resolvePalette(int theme) {
        switch (theme) {
            case THEME_IMPERIAL_GOLD:
                return new CardPalette(
                        false,
                        new int[]{0xFF09090B, 0xFF1A140B, 0xFF23190B, 0xFF0D0B08},
                        0x14FACC15,
                        new int[]{0xFFFDE047, 0xFFF59E0B, 0xFFB45309, 0xFFFDE047},
                        0xFFFDE047, 0xFFFCD34D, 0x77F59E0B,
                        0xFFFFFBEB, 0xFFFBBF24, 0xFFF59E0B, 0xFFFDE047, 0xFF181104,
                        0xCC1C160E, 0xFFE7E5E4, 0xFFA8A29E,
                        0xFFFB923C, 0xFFFACC15, 0xFF4ADE80, 0xFFFDE047,
                        0xCC1C160E, 0x55F59E0B, 0xFFFEF3C7,
                        new int[]{0xFF292524, 0xFF92400E, 0xFFD97706, 0xFFFACC15}, 0xFFFFFFFF,
                        0xCC2A1F0D, 0x77F59E0B, 0xFFFEF08A,
                        0x33F59E0B, 0xFFFEF3C7, 0xFFA8A29E
                );
            case THEME_SAKURA_NEON:
                return new CardPalette(
                        false,
                        new int[]{0xFF120824, 0xFF241142, 0xFF36164A, 0xFF150B29},
                        0x16F472B6,
                        new int[]{0xFFF472B6, 0xFFA855F7, 0xFF38BDF8, 0xFFF472B6},
                        0xFFF9A8D4, 0xFFC4B5FD, 0x77F472B6,
                        0xFFFFFFFF, 0xFFE879F9, 0xFFEC4899, 0xFFA855F7, 0xFFFFFFFF,
                        0xCC22123B, 0xFFF3E8FF, 0xFFC4B5FD,
                        0xFFFB7185, 0xFF38BDF8, 0xFF4ADE80, 0xFFFDE047,
                        0xCC22123B, 0x55F472B6, 0xFFFCE7F3,
                        new int[]{0xFF311B4F, 0xFF9D174D, 0xFFDB2777, 0xFFF472B6}, 0xFFFDE047,
                        0xCC331547, 0x77F472B6, 0xFFFCE7F3,
                        0x33F472B6, 0xFFFDF2F8, 0xFFC4B5FD
                );
            case THEME_MINIMAL_LIGHT:
                return new CardPalette(
                        true,
                        new int[]{0xFFF8FAFC, 0xFFEFF6FF, 0xFFF1F5F9, 0xFFE2E8F0},
                        0x182563EB,
                        new int[]{0xFF2563EB, 0xFF4F46E5, 0xFF0EA5E9, 0xFF2563EB},
                        0xFF1D4ED8, 0xFF475569, 0x553B82F6,
                        0xFF0F172A, 0xFF2563EB, 0xFF2563EB, 0xFF4F46E5, 0xFFFFFFFF,
                        0xF2FFFFFF, 0xFF334155, 0xFF64748B,
                        0xFFEA580C, 0xFF0284C7, 0xFF16A34A, 0xFFD97706,
                        0xF2FFFFFF, 0x443B82F6, 0xFF0F172A,
                        new int[]{0xFFE2E8F0, 0xFF93C5FD, 0xFF3B82F6, 0xFF1D4ED8}, 0xFFF59E0B,
                        0xF0EFF6FF, 0x662563EB, 0xFF1E3A8A,
                        0x3394A3B8, 0xFF0F172A, 0xFF64748B
                );
            case THEME_CYBER_BLUE:
            default:
                return new CardPalette(
                        false,
                        new int[]{0xFF070C1D, 0xFF0F1B3D, 0xFF132452, 0xFF0A1128},
                        0x1493C5FD,
                        new int[]{0xFF38BDF8, 0xFFFACC15, 0xFFA855F7, 0xFF38BDF8},
                        0xFFFACC15, 0xFF93C5FD, 0x6693C5FD,
                        0xFFFFFFFF, 0xFF60A5FA, 0xFFD97706, 0xFFEAB308, 0xFF0F172A,
                        0xCC131E38, 0xFFCBD5E1, 0xFF94A3B8,
                        0xFFFB923C, 0xFF38BDF8, 0xFF4ADE80, 0xFFFACC15,
                        0xCC131E38, 0x4493C5FD, 0xFFE2E8F0,
                        new int[]{0xFF1E293B, 0xFF1D4ED8, 0xFF2563EB, 0xFF38BDF8}, 0xFFFACC15,
                        0xCC132245, 0x66FACC15, 0xFFFDE68A,
                        0x3393C5FD, 0xFFE2E8F0, 0xFF94A3B8
                );
        }
    }

    private StudyCardGenerator() {
    }

    private static int loadSavedTheme(Context ctx) {
        try {
            int t = ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE).getInt(KEY_CARD_THEME, THEME_CYBER_BLUE);
            return Math.max(0, Math.min(THEME_COUNT - 1, t));
        } catch (Throwable ignored) {
            return THEME_CYBER_BLUE;
        }
    }

    private static void saveTheme(Context ctx, int theme) {
        try {
            ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_CARD_THEME, Math.max(0, Math.min(THEME_COUNT - 1, theme))).apply();
        } catch (Throwable ignored) {
        }
    }

    private static boolean loadSavedIncludeQr(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE).getBoolean(KEY_CARD_QR, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static void saveIncludeQr(Context ctx, boolean includeQr) {
        try {
            ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_CARD_QR, includeQr).apply();
        } catch (Throwable ignored) {
        }
    }

    public static Bitmap generateBattleCard(Context ctx) {
        return generateBattleCard(ctx, loadSavedTheme(ctx), loadSavedIncludeQr(ctx));
    }

    public static Bitmap generateBattleCard(Context ctx, int themeIndex, boolean includeQr) {
        CardPalette pal = resolvePalette(themeIndex);
        EEPetManager.PetState pet = EEPetManager.getState(ctx);
        StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
        int bestCombo = GamificationManager.getBestCombo(ctx);
        int unlockedBadges = GamificationManager.getUnlockedBadgeIds(ctx).size();
        int totalBadges = GamificationManager.BADGES.length;
        String titleLabel = GamificationManager.getEquippedTitleLabel(ctx);
        StudyHubStore.CountdownItem nearestExam = StudyHubStore.getNearestUpcomingCountdown(ctx);

        Bitmap card = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(card);

        // 1. Theme Background Gradient + Engineering Grid + Luminous Frame
        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setShader(new LinearGradient(
                0f, 0f, CARD_W, CARD_H,
                pal.bgGrad,
                new float[]{0f, 0.36f, 0.72f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, CARD_W, CARD_H, bgPaint);

        Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridPaint.setColor(pal.gridLineColor);
        gridPaint.setStrokeWidth(1.5f);
        for (int x = 60; x < CARD_W; x += 60) {
            c.drawLine(x, 0f, x, CARD_H, gridPaint);
        }
        for (int y = 60; y < CARD_H; y += 60) {
            c.drawLine(0f, y, CARD_W, y, gridPaint);
        }

        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(4.5f);
        borderPaint.setShader(new LinearGradient(
                0f, 0f, CARD_W, CARD_H,
                pal.borderGrad,
                null, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(26f, 26f, CARD_W - 26f, CARD_H - 26f), 42f, 42f, borderPaint);

        // 2. Top Brand Header
        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setColor(pal.brandColor);
        textPaint.setTextSize(34f);
        c.drawText("⚡ HYJ 刷題  ·  學習戰績圖卡", 68f, 102f, textPaint);

        String dateStr = new SimpleDateFormat("yyyy/MM/dd", Locale.US)
                .format(Calendar.getInstance().getTime());
        textPaint.setColor(pal.dateColor);
        textPaint.setTextSize(26f);
        textPaint.setTypeface(Typeface.DEFAULT);
        float dateW = textPaint.measureText(dateStr);
        c.drawText(dateStr, CARD_W - 68f - dateW, 100f, textPaint);

        // 3. Panoramic EE Pet Hero Stage Snapshot
        RectF stageRect = new RectF(68f, STAGE_TOP, CARD_W - 68f, STAGE_BOTTOM);
        Bitmap petSnap = null;
        try {
            petSnap = EEPetView.renderSnapshot(ctx, pet, !pal.lightMode, false,
                    (int) stageRect.width(), (int) stageRect.height());
            c.save();
            Path clip = new Path();
            clip.addRoundRect(stageRect, 32f, 32f, Path.Direction.CW);
            c.clipPath(clip);
            c.drawBitmap(petSnap, stageRect.left, stageRect.top, null);
            c.restore();
        } catch (Throwable ignored) {
        } finally {
            if (petSnap != null && !petSnap.isRecycled()) {
                petSnap.recycle();
            }
        }
        Paint stageRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        stageRim.setStyle(Paint.Style.STROKE);
        stageRim.setStrokeWidth(3f);
        stageRim.setColor(pal.stageRimColor);
        c.drawRoundRect(stageRect, 32f, 32f, stageRim);

        // 4. Pet Name + Level + Equipped Title Pill (with overlap truncation guard!)
        float nameMaxW = CARD_W - 140f;
        if (titleLabel != null && !titleLabel.isEmpty()) {
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextSize(25f);
            String fittedTitle = ellipsizeText(titleLabel, textPaint, 390f);
            float tw = textPaint.measureText(fittedTitle);
            float pillPadX = 26f;
            float pillRight = CARD_W - 68f;
            float pillLeft = pillRight - tw - pillPadX * 2f;
            nameMaxW = Math.max(220f, pillLeft - 72f - 22f);

            RectF pillRect = new RectF(pillLeft, HERO_INFO_Y - 40f, pillRight, HERO_INFO_Y + 14f);
            Paint pillFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillFill.setShader(new LinearGradient(pillLeft, 0f, pillRight, 0f,
                    pal.pillStart, pal.pillEnd, Shader.TileMode.CLAMP));
            c.drawRoundRect(pillRect, 999f, 999f, pillFill);

            textPaint.setColor(pal.pillTextColor);
            c.drawText(fittedTitle, pillLeft + pillPadX, HERO_INFO_Y - 4f, textPaint);
        }

        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setColor(pal.petNameColor);
        textPaint.setTextSize(46f);
        String fittedPetName = ellipsizeText(pet.name, textPaint, nameMaxW);
        c.drawText(fittedPetName, 72f, HERO_INFO_Y, textPaint);

        textPaint.setColor(pal.petLvColor);
        textPaint.setTextSize(28f);
        String lvText = "Lv." + pet.level + " " + pet.stageTitle + "  ·  " + pet.totalExp + " EXP";
        c.drawText(ellipsizeText(lvText, textPaint, CARD_W - 144f), 72f, HERO_INFO_Y + 42f, textPaint);

        // 5. 2x2 Stat Tiles
        float tileW = (CARD_W - 68f * 2f - TILE_GAP) / 2f;
        drawStatTile(c, 68f, GRID_TOP, tileW, TILE_H, pal,
                "🔥 連續刷題打卡", stats.currentStreak + " 天",
                "最高紀錄 " + stats.bestStreak + " 天", pal.accentStreak);
        drawStatTile(c, 68f + tileW + TILE_GAP, GRID_TOP, tileW, TILE_H, pal,
                "⏱️ 累積專注時間", StudyStatsManager.formatDurationLabel(stats.totalMinutes, stats.todaySeconds),
                "今日已刷 " + stats.todayMinutes + " 分鐘", pal.accentTime);
        drawStatTile(c, 68f, GRID_TOP + TILE_H + TILE_GAP, tileW, TILE_H, pal,
                "🎯 最高連勝 Combo", bestCombo + " 連擊",
                "累計作答 " + GamificationManager.getTotalQuizAnswered(ctx) + " 題", pal.accentCombo);
        drawStatTile(c, 68f + tileW + TILE_GAP, GRID_TOP + TILE_H + TILE_GAP, tileW, TILE_H, pal,
                "🏆 成就徽章收集", unlockedBadges + " / " + totalBadges,
                "盲盒圖鑑 " + GamificationManager.getUnlockedLootCount(ctx) + "/" + GamificationManager.BLIND_BOX_POOL.length,
                pal.accentBadge);

        // 6. 28-Day Study Heatmap Card + Intensity Legend
        RectF heatCard = new RectF(68f, HEAT_TOP, CARD_W - 68f, HEAT_BOTTOM);
        Paint cardFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardFill.setColor(pal.heatCardFill);
        c.drawRoundRect(heatCard, 28f, 28f, cardFill);
        Paint cardStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardStroke.setStyle(Paint.Style.STROKE);
        cardStroke.setStrokeWidth(2f);
        cardStroke.setColor(pal.heatCardStroke);
        c.drawRoundRect(heatCard, 28f, 28f, cardStroke);

        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setColor(pal.heatTitleColor);
        textPaint.setTextSize(26f);
        c.drawText("📅 近 28 天刷題能量熱力圖", heatCard.left + 28f, heatCard.top + 46f, textPaint);

        // Top-right heatmap intensity legend: 少 [][][][] 多
        Paint legText = new Paint(Paint.ANTI_ALIAS_FLAG);
        legText.setColor(pal.tileSubColor);
        legText.setTextSize(20f);
        float legRight = heatCard.right - 28f;
        float moreW = legText.measureText("多");
        float lessW = legText.measureText("少");
        c.drawText("多", legRight - moreW, heatCard.top + 43f, legText);
        float sqSize = 18f;
        float sqGap = 6f;
        float sqEndX = legRight - moreW - 10f;
        Paint legBox = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int s = 3; s >= 0; s--) {
            float sx0 = sqEndX - (4 - s) * sqSize - (3 - s) * sqGap;
            legBox.setColor(pal.heatScale[s]);
            c.drawRoundRect(new RectF(sx0, heatCard.top + 27f, sx0 + sqSize, heatCard.top + 27f + sqSize),
                    5f, 5f, legBox);
        }
        float sqStartX = sqEndX - 4 * sqSize - 3 * sqGap;
        c.drawText("少", sqStartX - lessW - 10f, heatCard.top + 43f, legText);

        List<StudyStatsManager.DayRecord> days = stats.last28Days;
        int cols = 14;
        int rows = 2;
        float cellGap = 12f;
        float innerW = heatCard.width() - 56f;
        float cellSize = (innerW - cellGap * (cols - 1)) / cols;
        float startX = heatCard.left + 28f;
        float startY = heatCard.top + 72f;
        Paint cellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < days.size() && i < cols * rows; i++) {
            int row = i / cols;
            int col = i % cols;
            StudyStatsManager.DayRecord d = days.get(i);
            int color;
            if (!d.checkedIn) {
                color = pal.heatScale[0];
            } else if (d.minutes >= 25) {
                color = pal.heatScale[3];
            } else if (d.minutes >= 10) {
                color = pal.heatScale[2];
            } else {
                color = pal.heatScale[1];
            }
            cellPaint.setColor(color);
            float cx0 = startX + col * (cellSize + cellGap);
            float cy0 = startY + row * (cellSize + cellGap + 8f);
            c.drawRoundRect(new RectF(cx0, cy0, cx0 + cellSize, cy0 + cellSize), 12f, 12f, cellPaint);
            if (d.isToday) {
                cardStroke.setColor(pal.heatTodayStroke);
                cardStroke.setStrokeWidth(3.2f);
                c.drawRoundRect(new RectF(cx0, cy0, cx0 + cellSize, cy0 + cellSize), 12f, 12f, cardStroke);
                cardStroke.setColor(pal.heatCardStroke);
                cardStroke.setStrokeWidth(2f);
            }
        }

        // 7. Dedicated Frosted Exam Countdown Pill (strictly separated from footer!)
        RectF cdRect = new RectF(68f, COUNTDOWN_TOP, CARD_W - 68f, COUNTDOWN_BOTTOM);
        cardFill.setColor(pal.countdownBg);
        c.drawRoundRect(cdRect, 22f, 22f, cardFill);
        cardStroke.setColor(pal.countdownStroke);
        cardStroke.setStrokeWidth(2f);
        c.drawRoundRect(cdRect, 22f, 22f, cardStroke);

        String examLine;
        if (nearestExam != null) {
            int remain = nearestExam.daysRemainingFrom(Calendar.getInstance());
            String cleanExamTitle = DiscordMarkdown.strip(nearestExam.title);
            examLine = remain > 0
                    ? ("⏳ 距離「" + cleanExamTitle + "」倒數 " + remain + " 天  ·  全力衝刺！")
                    : (remain == 0 ? ("🔥 今天就是「" + cleanExamTitle + "」！穩定發揮拿高分！")
                    : ("⚡ 持續刷題累積實力，迎接下一次段考挑戰！"));
        } else {
            examLine = "⚡ 每天刷題一點點，實力穩穩往上衝！";
        }
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setColor(pal.countdownText);
        textPaint.setTextSize(26f);
        String fittedExam = ellipsizeText(examLine, textPaint, cdRect.width() - 56f);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float cdCenterY = cdRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
        c.drawText(fittedExam, cdRect.left + 28f, cdCenterY, textPaint);

        // 8. Clean Bottom Brand Footer + Optional Verified Download QR Corner Badge
        Paint divPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        divPaint.setColor(pal.footerDivider);
        divPaint.setStrokeWidth(1.8f);
        c.drawLine(68f, FOOTER_DIVIDER_Y, CARD_W - 68f, FOOTER_DIVIDER_Y, divPaint);

        if (includeQr) {
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setColor(pal.footerTitle);
            textPaint.setTextSize(27f);
            c.drawText("⚡ HYJ 刷題 Android App", 72f, FOOTER_QR_TOP + 38f, textPaint);

            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setColor(pal.footerSub);
            textPaint.setTextSize(21f);
            c.drawText("ptuucd.github.io/create-by-hyj", 72f, FOOTER_QR_TOP + 70f, textPaint);
            textPaint.setTextSize(19f);
            c.drawText("掃描右側 QR 碼免費下載最新版 APK →", 72f, FOOTER_QR_TOP + 100f, textPaint);

            float qrLeft = CARD_W - 68f - FOOTER_QR_SIZE;
            drawDownloadQrBadge(c, qrLeft, FOOTER_QR_TOP, FOOTER_QR_SIZE, pal.lightMode);
        } else {
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setColor(pal.footerTitle);
            textPaint.setTextSize(24f);
            c.drawText("⚡ HYJ 刷題 Android App", 72f, FOOTER_DIVIDER_Y + 56f, textPaint);

            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setColor(pal.footerSub);
            textPaint.setTextSize(22f);
            String urlStr = "ptuucd.github.io/create-by-hyj";
            float urlW = textPaint.measureText(urlStr);
            c.drawText(urlStr, CARD_W - 72f - urlW, FOOTER_DIVIDER_Y + 56f, textPaint);
        }

        return card;
    }

    private static void drawDownloadQrBadge(Canvas c, float left, float top, float size, boolean lightMode) {
        RectF box = new RectF(left, top, left + size, top + size);
        Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
        white.setColor(Color.WHITE);
        c.drawRoundRect(box, 16f, 16f, white);

        if (lightMode) {
            Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(2f);
            rim.setColor(0xFFCBD5E1);
            c.drawRoundRect(box, 16f, 16f, rim);
        }

        int n = DOWNLOAD_QR_MATRIX.length;
        float pad = 9f;
        float mod = (size - pad * 2f) / n;
        Paint dark = new Paint();
        dark.setAntiAlias(false);
        dark.setColor(0xFF0F172A);
        for (int r = 0; r < n; r++) {
            String row = DOWNLOAD_QR_MATRIX[r];
            for (int col = 0; col < row.length(); col++) {
                if (row.charAt(col) == '#') {
                    float x0 = left + pad + col * mod;
                    float y0 = top + pad + r * mod;
                    c.drawRect(x0, y0, x0 + mod + 0.35f, y0 + mod + 0.35f, dark);
                }
            }
        }
    }

    static String ellipsizeText(String text, Paint paint, float maxWidth) {
        if (text == null) return "";
        if (paint == null || maxWidth <= 0f || paint.measureText(text) <= maxWidth) return text;
        String ellipsis = "…";
        float ellW = paint.measureText(ellipsis);
        int end = text.length();
        while (end > 0 && paint.measureText(text, 0, end) + ellW > maxWidth) {
            int cp = Character.codePointBefore(text, end);
            end -= Character.charCount(cp);
        }
        if (end <= 0) return ellipsis;
        return text.substring(0, end) + ellipsis;
    }

    private static void drawStatTile(Canvas c, float x, float y, float w, float h, CardPalette pal,
                                     String label, String value, String sub, int accentColor) {
        RectF r = new RectF(x, y, x + w, y + h);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(pal.tileFill);
        c.drawRoundRect(r, 24f, 24f, fill);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2.2f);
        stroke.setColor(Color.argb(pal.lightMode ? 75 : 95,
                Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
        c.drawRoundRect(r, 24f, 24f, stroke);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(pal.tileLabelColor);
        p.setTextSize(24f);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(label, x + 26f, y + 44f, p);

        p.setColor(accentColor);
        p.setTextSize(40f);
        c.drawText(ellipsizeText(value, p, w - 52f), x + 26f, y + 96f, p);

        p.setColor(pal.tileSubColor);
        p.setTextSize(21f);
        p.setTypeface(Typeface.DEFAULT);
        c.drawText(ellipsizeText(sub, p, w - 52f), x + 26f, y + 130f, p);
    }

    /**
     * Opens a sleek preview Bottom Sheet with live 4-theme switcher + QR corner toggle.
     */
    public static void showShareCardSheet(Activity activity, boolean darkMode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final Bitmap[] cardBmpRef = {null};
        try {
            final int[] selectedTheme = {loadSavedTheme(activity)};
            final boolean[] includeQr = {loadSavedIncludeQr(activity)};
            cardBmpRef[0] = generateBattleCard(activity, selectedTheme[0], includeQr[0]);

            Dialog sheet = new Dialog(activity,
                    darkMode ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 18));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(darkMode ? "#111827" : "#FFFFFF"));
            float r = dp(activity, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            if (darkMode) {
                bg.setStroke(dp(activity, 1), Color.argb(38, 226, 232, 240));
            }
            root.setBackground(bg);

            View handle = new View(activity);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.parseColor(darkMode ? "#475569" : "#CBD5E1"));
            hBg.setCornerRadius(dp(activity, 99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(activity, 10);
            root.addView(handle, hLp);

            LinearLayout titleRow = new LinearLayout(activity);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView title = new TextView(activity);
            title.setText("🖼️ 你的刷題戰績圖卡");
            title.setTextColor(Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final TextView qrToggleChip = new TextView(activity);
            qrToggleChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            qrToggleChip.setTypeface(Typeface.DEFAULT_BOLD);
            qrToggleChip.setPadding(dp(activity, 10), dp(activity, 5), dp(activity, 10), dp(activity, 5));
            titleRow.addView(qrToggleChip);
            root.addView(titleRow);

            // 4-Theme Horizontal Selector Chips
            HorizontalScrollView themeScroll = new HorizontalScrollView(activity);
            themeScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout themeRow = new LinearLayout(activity);
            themeRow.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] themeChips = new TextView[THEME_COUNT];

            ScrollView scroll = new ScrollView(activity);
            final ImageView preview = new ImageView(activity);
            preview.setImageBitmap(cardBmpRef[0]);
            preview.setAdjustViewBounds(true);
            preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
            scroll.addView(preview, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            final Runnable refreshPreviewAndChips = () -> {
                for (int i = 0; i < THEME_COUNT; i++) {
                    boolean sel = (i == selectedTheme[0]);
                    GradientDrawable cBg = new GradientDrawable();
                    cBg.setCornerRadius(dp(activity, 999));
                    if (sel) {
                        cBg.setColor(Color.parseColor("#2563EB"));
                        themeChips[i].setTextColor(Color.WHITE);
                    } else {
                        cBg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#F1F5F9"));
                        cBg.setStroke(dp(activity, 1), Color.parseColor(darkMode ? "#334155" : "#E2E8F0"));
                        themeChips[i].setTextColor(Color.parseColor(darkMode ? "#CBD5E1" : "#334155"));
                    }
                    themeChips[i].setBackground(cBg);
                }

                GradientDrawable qBg = new GradientDrawable();
                qBg.setCornerRadius(dp(activity, 999));
                if (includeQr[0]) {
                    qBg.setColor(darkMode ? Color.argb(56, 16, 185, 129) : Color.parseColor("#DCFCE7"));
                    qBg.setStroke(dp(activity, 1), Color.parseColor(darkMode ? "#34D399" : "#86EFAC"));
                    qrToggleChip.setText("✓ 附下載 QR 碼");
                    qrToggleChip.setTextColor(Color.parseColor(darkMode ? "#6EE7B7" : "#15803D"));
                } else {
                    qBg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#F1F5F9"));
                    qBg.setStroke(dp(activity, 1), Color.parseColor(darkMode ? "#334155" : "#CBD5E1"));
                    qrToggleChip.setText("無 QR 碼");
                    qrToggleChip.setTextColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
                }
                qrToggleChip.setBackground(qBg);
            };

            final Runnable regenerateBitmap = () -> {
                try {
                    Bitmap old = cardBmpRef[0];
                    Bitmap next = generateBattleCard(activity, selectedTheme[0], includeQr[0]);
                    cardBmpRef[0] = next;
                    preview.setImageBitmap(next);
                    if (old != null && old != next && !old.isRecycled()) {
                        old.recycle();
                    }
                } catch (Throwable ignored) {
                    Toast.makeText(activity, "記憶體不足，切換海報風格失敗，請稍後再試", Toast.LENGTH_SHORT).show();
                }
            };

            for (int i = 0; i < THEME_COUNT; i++) {
                final int idx = i;
                TextView chip = new TextView(activity);
                chip.setText(THEME_LABELS[i]);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
                chip.setOnClickListener(v -> {
                    if (selectedTheme[0] == idx) return;
                    selectedTheme[0] = idx;
                    saveTheme(activity, idx);
                    refreshPreviewAndChips.run();
                    regenerateBitmap.run();
                });
                themeChips[i] = chip;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i < THEME_COUNT - 1) lp.rightMargin = dp(activity, 7);
                themeRow.addView(chip, lp);
            }
            themeScroll.addView(themeRow);
            LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tsLp.topMargin = dp(activity, 10);
            tsLp.bottomMargin = dp(activity, 10);
            root.addView(themeScroll, tsLp);

            qrToggleChip.setOnClickListener(v -> {
                includeQr[0] = !includeQr[0];
                saveIncludeQr(activity, includeQr[0]);
                refreshPreviewAndChips.run();
                regenerateBitmap.run();
            });
            refreshPreviewAndChips.run();

            int screenH = activity.getResources().getDisplayMetrics().heightPixels;
            int maxPreviewH = Math.max(dp(activity, 130),
                    Math.min(dp(activity, 370), Math.round(screenH * 0.44f)));
            LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, maxPreviewH);
            scLp.bottomMargin = dp(activity, 12);
            root.addView(scroll, scLp);

            LinearLayout btnRow = new LinearLayout(activity);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);

            Button saveBtn = new Button(activity);
            saveBtn.setText("💾 儲存到相簿");
            saveBtn.setAllCaps(false);
            saveBtn.setTextColor(Color.parseColor(darkMode ? "#E2E8F0" : "#1E293B"));
            saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            saveBtn.setTypeface(Typeface.DEFAULT_BOLD);
            saveBtn.setMinHeight(0);
            saveBtn.setMinimumHeight(0);
            saveBtn.setStateListAnimator(null);
            saveBtn.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
            GradientDrawable svBg = new GradientDrawable();
            svBg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#F1F5F9"));
            svBg.setCornerRadius(dp(activity, 999));
            svBg.setStroke(dp(activity, 1), Color.parseColor(darkMode ? "#334155" : "#CBD5E1"));
            saveBtn.setBackground(svBg);
            final boolean[] exportBusy = {false};
            saveBtn.setOnClickListener(v -> {
                if (exportBusy[0]) return;
                Bitmap src = cardBmpRef[0];
                if (src == null || src.isRecycled()) {
                    Toast.makeText(activity, "圖片已釋放，請重新產生戰績圖卡", Toast.LENGTH_SHORT).show();
                    return;
                }
                exportBusy[0] = true;
                saveBtn.setEnabled(false);
                saveBtn.setText("⏳ 儲存中...");
                final Bitmap copy = src.copy(Bitmap.Config.ARGB_8888, false);
                final Context appCtx = activity.getApplicationContext();
                Thread t = new Thread(() -> {
                    boolean ok = false;
                    try {
                        ok = saveToGallery(appCtx, copy);
                    } finally {
                        if (copy != null && !copy.isRecycled()) copy.recycle();
                    }
                    final boolean finalOk = ok;
                    activity.runOnUiThread(() -> {
                        exportBusy[0] = false;
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        saveBtn.setEnabled(true);
                        saveBtn.setText("💾 儲存到相簿");
                        String msg;
                        if (!finalOk) {
                            msg = "儲存圖片失敗，請改用直接分享";
                        } else if (Build.VERSION.SDK_INT >= 29) {
                            msg = "✅ 戰績圖卡已儲存至手機相簿（Pictures/HYJ刷題）！";
                        } else {
                            msg = "✅ 圖卡已儲存至 App 圖片資料夾（建議點「分享給同學」傳到相簿或 LINE）";
                        }
                        Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
                    });
                }, "hyj-card-save");
                t.setDaemon(true);
                t.start();
            });
            LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            svLp.rightMargin = dp(activity, 10);
            btnRow.addView(saveBtn, svLp);

            Button shareBtn = new Button(activity);
            shareBtn.setText("📤 分享給同學");
            shareBtn.setAllCaps(false);
            shareBtn.setTextColor(Color.WHITE);
            shareBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            shareBtn.setTypeface(Typeface.DEFAULT_BOLD);
            shareBtn.setMinHeight(0);
            shareBtn.setMinimumHeight(0);
            shareBtn.setStateListAnimator(null);
            shareBtn.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
            GradientDrawable shBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
            );
            shBg.setCornerRadius(dp(activity, 999));
            shareBtn.setBackground(shBg);
            shareBtn.setOnClickListener(v -> {
                if (exportBusy[0]) return;
                Bitmap src = cardBmpRef[0];
                if (src == null || src.isRecycled()) {
                    Toast.makeText(activity, "圖片已釋放，請重新產生戰績圖卡", Toast.LENGTH_SHORT).show();
                    return;
                }
                exportBusy[0] = true;
                shareBtn.setEnabled(false);
                shareBtn.setText("⏳ 準備分享...");
                final Context appCtx = activity.getApplicationContext();
                final Bitmap copy = src.copy(Bitmap.Config.ARGB_8888, false);
                Thread t = new Thread(() -> {
                    boolean ok = false;
                    try {
                        File outFile = ApkFileProvider.getShareCardFile(appCtx);
                        File tmpFile = ApkFileProvider.createAtomicTempFile(outFile);
                        boolean compressed;
                        try (FileOutputStream fos = new FileOutputStream(tmpFile)) {
                            compressed = copy.compress(Bitmap.CompressFormat.PNG, 100, fos);
                            fos.flush();
                        } catch (Throwable ex) {
                            if (tmpFile.exists()) {
                                //noinspection ResultOfMethodCallIgnored
                                tmpFile.delete();
                            }
                            throw ex;
                        }
                        ok = compressed && ApkFileProvider.commitAtomicTempFile(tmpFile, outFile)
                                && outFile.exists() && outFile.length() > 0L;
                    } catch (Throwable ignored) {
                        ok = false;
                    } finally {
                        if (copy != null && !copy.isRecycled()) copy.recycle();
                    }
                    final boolean finalOk = ok;
                    activity.runOnUiThread(() -> {
                        exportBusy[0] = false;
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        shareBtn.setEnabled(true);
                        shareBtn.setText("📤 分享給同學");
                        if (!finalOk) {
                            Toast.makeText(activity, "分享圖卡失敗，請先點「儲存到相簿」再傳送", Toast.LENGTH_LONG).show();
                            return;
                        }
                        try {
                            Uri uri = ApkFileProvider.getShareCardUri(activity);
                            Intent share = new Intent(Intent.ACTION_SEND);
                            share.setType("image/png");
                            share.putExtra(Intent.EXTRA_STREAM, uri);
                            share.putExtra(Intent.EXTRA_TEXT, "我在 HYJ 刷題 App 的最新考前戰績與 EE 電寶！⚡");
                            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            activity.startActivity(Intent.createChooser(share, "分享戰績圖卡"));
                        } catch (Throwable e) {
                            Toast.makeText(activity, "分享圖卡失敗，請先點「儲存到相簿」再傳送", Toast.LENGTH_LONG).show();
                        }
                    });
                }, "hyj-card-share");
                t.setDaemon(true);
                t.start();
            });
            btnRow.addView(shareBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));

            root.addView(btnRow);

            sheet.setOnDismissListener(d -> {
                preview.setImageDrawable(null);
                if (cardBmpRef[0] != null && !cardBmpRef[0].isRecycled()) {
                    cardBmpRef[0].recycle();
                }
            });
            ScrollView outerScroll = new ScrollView(activity);
            outerScroll.addView(root);
            sheet.setContentView(BottomSheetDragHelper.wrap(sheet, outerScroll, false));
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
            sheet.show();
        } catch (Throwable ignored) {
            if (cardBmpRef[0] != null && !cardBmpRef[0].isRecycled()) {
                cardBmpRef[0].recycle();
            }
            Toast.makeText(activity, "產生戰績圖卡時發生錯誤，請稍後再試", Toast.LENGTH_SHORT).show();
        }
    }

    private static void shareCardBitmap(Activity activity, Bitmap bmp) {
        if (activity == null || bmp == null || bmp.isRecycled()) {
            if (activity != null) {
                Toast.makeText(activity, "圖片已釋放，請重新產生戰績圖卡", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        try {
            File outFile = ApkFileProvider.getShareCardFile(activity);
            File tmpFile = ApkFileProvider.createAtomicTempFile(outFile);
            boolean compressed;
            try (FileOutputStream fos = new FileOutputStream(tmpFile)) {
                compressed = bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
            } catch (Throwable t) {
                if (tmpFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();
                }
                throw t;
            }
            if (!compressed || !ApkFileProvider.commitAtomicTempFile(tmpFile, outFile)
                    || !outFile.exists() || outFile.length() <= 0L) {
                Toast.makeText(activity, "輸出分享圖片失敗", Toast.LENGTH_SHORT).show();
                return;
            }
            Uri uri = ApkFileProvider.getShareCardUri(activity);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/png");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_TEXT, "⚡ 我的 HYJ 刷題學習戰績圖卡！");
            intent.setClipData(ClipData.newRawUri("HYJ 刷題戰績圖卡", uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(intent, "分享我的 HYJ 刷題戰績卡");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(chooser);
        } catch (Throwable ignored) {
            Toast.makeText(activity, "開啟分享選單失敗", Toast.LENGTH_SHORT).show();
        }
    }

    private static boolean saveToGallery(Context ctx, Bitmap bmp) {
        if (ctx == null || bmp == null || bmp.isRecycled()) return false;
        String fileName = "HYJ_StudyCard_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(Calendar.getInstance().getTime()) + ".png";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return Api29MediaStoreHelper.savePngToPictures(ctx, bmp, fileName);
            }
            File dir = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (dir == null) dir = ctx.getFilesDir();
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File target = new File(dir, fileName);
            boolean compressed;
            try (FileOutputStream fos = new FileOutputStream(target)) {
                compressed = bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
            }
            if (!compressed || !target.exists() || target.length() <= 0L) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
                return false;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    private static final class Api29MediaStoreHelper {
        static boolean savePngToPictures(Context ctx, Bitmap bmp, String fileName) {
            ContentResolver resolver = ctx.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/HYJ刷題");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);

            Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) return false;
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null || !bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw new IOException("Failed to write PNG to MediaStore");
                }
                out.flush();
            } catch (Throwable t) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Throwable ignored) {
                }
                return false;
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
            return true;
        }
    }
}

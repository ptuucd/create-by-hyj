package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Generates a high-resolution (1080x1380) cyber-electric Study Battle Card PNG poster featuring:
 * - User's actual customized EE Pet & animated backdrop snapshot
 * - Equipped Achievement Title pill & Pet Lv/Stage
 * - 4 stat tiles: Streak, Total Study Minutes, Best Quiz Combo, Unlocked Achievements
 * - Live 28-day study heatmap grid & nearest exam countdown chip
 * Supports 1-tap Share (via ApkFileProvider) and Save to Photos (MediaStore API 29+ / fallback).
 */
public final class StudyCardGenerator {

    private static final int CARD_W = 1080;
    private static final int CARD_H = 1380;

    private StudyCardGenerator() {
    }

    public static Bitmap generateBattleCard(Context ctx) {
        EEPetManager.PetState pet = EEPetManager.getState(ctx);
        StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
        int bestCombo = GamificationManager.getBestCombo(ctx);
        int unlockedBadges = GamificationManager.getUnlockedBadgeIds(ctx).size();
        int totalBadges = GamificationManager.BADGES.length;
        String titleLabel = GamificationManager.getEquippedTitleLabel(ctx);
        StudyHubStore.CountdownItem nearestExam = StudyHubStore.getNearestUpcomingCountdown(ctx);

        Bitmap card = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(card);

        // 1. Cyber Midnight Background Gradient
        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setShader(new LinearGradient(
                0f, 0f, CARD_W, CARD_H,
                new int[]{0xFF070C1D, 0xFF0F1B3D, 0xFF132452, 0xFF0A1128},
                new float[]{0f, 0.38f, 0.72f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, CARD_W, CARD_H, bgPaint);

        // Subtle engineering grid overlay
        Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridPaint.setColor(0x1493C5FD);
        gridPaint.setStrokeWidth(1.5f);
        for (int x = 60; x < CARD_W; x += 60) {
            c.drawLine(x, 0f, x, CARD_H, gridPaint);
        }
        for (int y = 60; y < CARD_H; y += 60) {
            c.drawLine(0f, y, CARD_W, y, gridPaint);
        }

        // Luminous outer card frame
        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(4f);
        borderPaint.setShader(new LinearGradient(
                0f, 0f, CARD_W, CARD_H,
                new int[]{0xFF38BDF8, 0xFFFACC15, 0xFFA855F7, 0xFF38BDF8},
                null, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(26f, 26f, CARD_W - 26f, CARD_H - 26f), 42f, 42f, borderPaint);

        // 2. Top Brand Header
        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setColor(0xFFFACC15);
        textPaint.setTextSize(34f);
        c.drawText("⚡ HYJ 刷題  ·  學習戰績圖卡", 68f, 108f, textPaint);

        String dateStr = new SimpleDateFormat("yyyy/MM/dd", Locale.US)
                .format(Calendar.getInstance().getTime());
        textPaint.setColor(0xFF93C5FD);
        textPaint.setTextSize(26f);
        textPaint.setTypeface(Typeface.DEFAULT);
        float dateW = textPaint.measureText(dateStr);
        c.drawText(dateStr, CARD_W - 68f - dateW, 106f, textPaint);

        // 3. Panoramic EE Pet Hero Stage Snapshot
        RectF stageRect = new RectF(68f, 142f, CARD_W - 68f, 552f);
        Bitmap petSnap = null;
        try {
            petSnap = EEPetView.renderSnapshot(ctx, pet, true, false,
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
        stageRim.setColor(0x6693C5FD);
        c.drawRoundRect(stageRect, 32f, 32f, stageRim);

        // Pet Name + Level + Equipped Title Row
        float heroInfoY = 614f;
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(46f);
        c.drawText(pet.name, 72f, heroInfoY, textPaint);

        textPaint.setColor(0xFF60A5FA);
        textPaint.setTextSize(28f);
        String lvText = "Lv." + pet.level + " " + pet.stageTitle + "  ·  " + pet.totalExp + " EXP";
        c.drawText(lvText, 72f, heroInfoY + 42f, textPaint);

        if (titleLabel != null && !titleLabel.isEmpty()) {
            textPaint.setTextSize(26f);
            float tw = textPaint.measureText(titleLabel);
            float pillPadX = 28f;
            float pillRight = CARD_W - 68f;
            float pillLeft = pillRight - tw - pillPadX * 2f;
            RectF pillRect = new RectF(pillLeft, heroInfoY - 40f, pillRight, heroInfoY + 14f);
            Paint pillFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillFill.setShader(new LinearGradient(pillLeft, 0f, pillRight, 0f,
                    0xFFD97706, 0xFFEAB308, Shader.TileMode.CLAMP));
            c.drawRoundRect(pillRect, 999f, 999f, pillFill);

            textPaint.setColor(0xFF0F172A);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText(titleLabel, pillLeft + pillPadX, heroInfoY - 4f, textPaint);
        }

        // 4. 2x2 Stat Tiles
        float gridTop = 690f;
        float tileGap = 24f;
        float tileW = (CARD_W - 68f * 2f - tileGap) / 2f;
        float tileH = 148f;

        drawStatTile(c, 68f, gridTop, tileW, tileH,
                "🔥 連續刷題打卡", stats.currentStreak + " 天",
                "最高紀錄 " + stats.bestStreak + " 天", 0xFFFB923C);
        drawStatTile(c, 68f + tileW + tileGap, gridTop, tileW, tileH,
                "⏱️ 累積專注時間", StudyStatsManager.formatDurationLabel(stats.totalMinutes, stats.todaySeconds),
                "今日已刷 " + stats.todayMinutes + " 分鐘", 0xFF38BDF8);
        drawStatTile(c, 68f, gridTop + tileH + tileGap, tileW, tileH,
                "🎯 最高連勝 Combo", bestCombo + " 連擊",
                "累計作答 " + GamificationManager.getTotalQuizAnswered(ctx) + " 題", 0xFF4ADE80);
        drawStatTile(c, 68f + tileW + tileGap, gridTop + tileH + tileGap, tileW, tileH,
                "🏆 成就徽章收集", unlockedBadges + " / " + totalBadges,
                "盲盒圖鑑 " + GamificationManager.getUnlockedLootCount(ctx) + "/" + GamificationManager.BLIND_BOX_POOL.length,
                0xFFFACC15);

        // 5. 28-Day Study Heatmap Card
        float heatTop = gridTop + tileH * 2f + tileGap + 28f;
        RectF heatCard = new RectF(68f, heatTop, CARD_W - 68f, heatTop + 236f);
        Paint cardFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardFill.setColor(0xCC131E38);
        c.drawRoundRect(heatCard, 28f, 28f, cardFill);
        Paint cardStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        cardStroke.setStyle(Paint.Style.STROKE);
        cardStroke.setStrokeWidth(2f);
        cardStroke.setColor(0x4093C5FD);
        c.drawRoundRect(heatCard, 28f, 28f, cardStroke);

        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setColor(0xFFE2E8F0);
        textPaint.setTextSize(26f);
        c.drawText("📅 近 28 天刷題能量熱力圖", heatCard.left + 28f, heatCard.top + 46f, textPaint);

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
                color = 0xFF1E293B;
            } else if (d.minutes >= 25) {
                color = 0xFF38BDF8;
            } else if (d.minutes >= 10) {
                color = 0xFF2563EB;
            } else {
                color = 0xFF1D4ED8;
            }
            cellPaint.setColor(color);
            float cx0 = startX + col * (cellSize + cellGap);
            float cy0 = startY + row * (cellSize + cellGap + 6f);
            c.drawRoundRect(new RectF(cx0, cy0, cx0 + cellSize, cy0 + cellSize), 12f, 12f, cellPaint);
            if (d.isToday) {
                cardStroke.setColor(0xFFFACC15);
                cardStroke.setStrokeWidth(3f);
                c.drawRoundRect(new RectF(cx0, cy0, cx0 + cellSize, cy0 + cellSize), 12f, 12f, cardStroke);
                cardStroke.setColor(0x4093C5FD);
                cardStroke.setStrokeWidth(2f);
            }
        }

        // 6. Nearest Exam Countdown Footer Bar
        float footY = heatCard.bottom + 54f;
        if (nearestExam != null) {
            int remain = nearestExam.daysRemainingFrom(Calendar.getInstance());
            String examLine = remain > 0
                    ? ("⏳ 距離「" + nearestExam.title + "」倒數 " + remain + " 天  ·  全力衝刺！")
                    : (remain == 0 ? ("🔥 今天就是「" + nearestExam.title + "」！穩定發揮！")
                    : ("⚡ 持續刷題累積實力，迎接下一次挑戰！"));
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setColor(0xFFFDE68A);
            textPaint.setTextSize(26f);
            c.drawText(examLine, 72f, footY, textPaint);
        } else {
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setColor(0xFF93C5FD);
            textPaint.setTextSize(26f);
            c.drawText("⚡ 每天刷題一點點，實力穩穩往上衝！", 72f, footY, textPaint);
        }

        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setColor(0xFF64748B);
        textPaint.setTextSize(22f);
        String brandFoot = "HYJ 刷題 Android App  ·  ptuucd.github.io/create-by-hyj";
        c.drawText(brandFoot, 72f, CARD_H - 54f, textPaint);

        return card;
    }

    private static void drawStatTile(Canvas c, float x, float y, float w, float h,
                                     String label, String value, String sub, int accentColor) {
        RectF r = new RectF(x, y, x + w, y + h);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0xCC131E38);
        c.drawRoundRect(r, 24f, 24f, fill);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2.2f);
        stroke.setColor(Color.argb(95, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
        c.drawRoundRect(r, 24f, 24f, stroke);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFCBD5E1);
        p.setTextSize(24f);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(label, x + 26f, y + 44f, p);

        p.setColor(accentColor);
        p.setTextSize(42f);
        c.drawText(value, x + 26f, y + 98f, p);

        p.setColor(0xFF94A3B8);
        p.setTextSize(21f);
        p.setTypeface(Typeface.DEFAULT);
        c.drawText(sub, x + 26f, y + 130f, p);
    }

    /**
     * Opens a sleek preview Bottom Sheet allowing the user to share or save their Study Battle Card.
     */
    public static void showShareCardSheet(Activity activity, boolean darkMode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            final Bitmap cardBmp = generateBattleCard(activity);

            Dialog sheet = new Dialog(activity,
                    darkMode ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(activity, 20), dp(activity, 14), dp(activity, 20), dp(activity, 20));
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
            hLp.bottomMargin = dp(activity, 12);
            root.addView(handle, hLp);

            TextView title = new TextView(activity);
            title.setText("🖼️ 你的刷題戰績圖卡");
            title.setTextColor(Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            root.addView(title);

            TextView sub = new TextView(activity);
            sub.setText("包含你的 EE 寵物造型、配戴稱號、最高連勝與 28 天刷題熱力圖！");
            sub.setTextColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 4);
            sLp.bottomMargin = dp(activity, 12);
            root.addView(sub, sLp);

            ScrollView scroll = new ScrollView(activity);
            ImageView preview = new ImageView(activity);
            preview.setImageBitmap(cardBmp);
            preview.setAdjustViewBounds(true);
            preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
            scroll.addView(preview, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 370));
            scLp.bottomMargin = dp(activity, 14);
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
            saveBtn.setOnClickListener(v -> {
                boolean ok = saveToGallery(activity, cardBmp);
                String msg;
                if (!ok) {
                    msg = "儲存圖片失敗，請改用直接分享";
                } else if (Build.VERSION.SDK_INT >= 29) {
                    msg = "✅ 戰績圖卡已儲存至手機相簿（Pictures/HYJ刷題）！";
                } else {
                    msg = "✅ 圖卡已儲存至 App 圖片資料夾（建議點「分享給同學」傳到相簿或 LINE）";
                }
                Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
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
            shareBtn.setOnClickListener(v -> shareCardBitmap(activity, cardBmp));
            btnRow.addView(shareBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));

            root.addView(btnRow);

            sheet.setOnDismissListener(d -> {
                preview.setImageDrawable(null);
                if (!cardBmp.isRecycled()) {
                    cardBmp.recycle();
                }
            });
            sheet.setContentView(BottomSheetDragHelper.wrap(sheet, root, false));
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            sheet.show();
        } catch (Throwable ignored) {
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
            boolean compressed;
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                compressed = bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
            }
            if (!compressed || !outFile.exists() || outFile.length() <= 0L) {
                Toast.makeText(activity, "輸出分享圖片失敗", Toast.LENGTH_SHORT).show();
                return;
            }
            Uri uri = ApkFileProvider.getShareCardUri(activity);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/png");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_TEXT, "⚡ 我的 HYJ 刷題學習戰績圖卡！");
            // Attach ClipData so Android 10-15 system Sharesheet can preview the URI without SecurityException
            intent.setClipData(android.content.ClipData.newRawUri("HYJ 刷題戰績圖卡", uri));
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
                    throw new java.io.IOException("Failed to write PNG to MediaStore");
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

package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * EE Pet 15-Stage Evolution Codex (with backstory lore & stage previews)
 * and 1-Tap High-Res Secret Base Group Photo PNG Exporter.
 */
public final class PetCodexAndPhotoSheet {

    private static final AtomicBoolean PHOTO_EXPORT_IN_FLIGHT = new AtomicBoolean(false);

    private PetCodexAndPhotoSheet() {
    }

    public static void showCodexSheet(StudyHubActivity host, Runnable onApplied) {
        if (host == null || host.isFinishing() || host.isDestroyed()) return;
        final EEPetManager.PetState pet = EEPetManager.getState(host);
        final int dispLv = pet.effectiveDisplayLevel();

        Dialog sheet = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();
        root.addView(host.createSheetTitle("📖 EE 電寶 15 階進化圖鑑＆故事"));

        TextView sub = new TextView(host);
        sub.setText("已解鎖 " + pet.level + " / " + EEPetManager.MAX_LEVEL
                + " 階（總經驗 " + pet.totalExp + " EXP）• 點擊已解鎖階段可直接套用該階專屬背景與裝備！");
        sub.setTextColor(host.textSecondary());
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        sub.setLineSpacing(host.dp(3), 1f);
        root.addView(sub, host.createMarginLp(0, 0, 0, host.dp(10)));

        // Progress bar
        LinearLayout progBar = host.createProgressBar(pet.level, EEPetManager.MAX_LEVEL, "#8B5CF6");
        root.addView(progBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(8)));
        root.addView(host.createSpacer(1, host.dp(12)));

        final java.util.List<Bitmap> transientBitmaps = new java.util.ArrayList<>();
        final java.util.List<ImageView> thumbViews = new java.util.ArrayList<>();
        final Context appCtx = host.getApplicationContext();

        for (int i = 0; i < EEPetManager.MAX_LEVEL; i++) {
            final int stageLv = i + 1;
            final boolean unlocked = pet.level >= stageLv;
            final boolean isShowing = dispLv == stageLv;
            final boolean isLegendary = stageLv >= 11;

            LinearLayout card = new LinearLayout(host);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(host.dp(12), host.dp(11), host.dp(12), host.dp(11));
            GradientDrawable cBg = new GradientDrawable();
            if (isShowing) {
                cBg.setColor(host.darkMode ? Color.argb(66, 59, 130, 246) : Color.parseColor("#DBEAFE"));
                cBg.setStroke(host.dp(2), Color.parseColor("#3B82F6"));
            } else if (isLegendary && unlocked) {
                cBg.setColor(host.darkMode ? Color.argb(46, 245, 158, 11) : Color.parseColor("#FFFBEB"));
                cBg.setStroke(host.dp(1), Color.parseColor("#F59E0B"));
            } else if (isLegendary) {
                cBg.setColor(host.darkMode ? Color.argb(34, 139, 92, 246) : Color.parseColor("#F5F3FF"));
                cBg.setStroke(host.dp(1), Color.parseColor(host.darkMode ? "#7C3AED" : "#C4B5FD"));
            } else {
                cBg.setColor(host.cardBgColor());
                cBg.setStroke(host.dp(1), host.borderColor());
            }
            cBg.setCornerRadius(host.dp(16));
            card.setBackground(cBg);

            LinearLayout topRow = new LinearLayout(host);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            // Stage visual thumbnail preview
            FrameLayout thumbBox = new FrameLayout(host);
            GradientDrawable tBg = new GradientDrawable();
            tBg.setColor(Color.parseColor(host.darkMode ? "#0B0F1A" : "#E2E8F0"));
            tBg.setCornerRadius(host.dp(12));
            thumbBox.setBackground(tBg);
            thumbBox.setClipToOutline(true);

            final ImageView thumbIv = new ImageView(host);
            thumbIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (!unlocked) thumbIv.setAlpha(0.28f);
            thumbViews.add(thumbIv);
            thumbBox.addView(thumbIv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            if (!unlocked) {
                TextView lockTv = new TextView(host);
                lockTv.setText("🔒");
                lockTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                lockTv.setGravity(Gravity.CENTER);
                thumbBox.addView(lockTv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(host.dp(68), host.dp(68));
            tbLp.rightMargin = host.dp(11);
            topRow.addView(thumbBox, tbLp);

            // Render crisp miniature snapshot off UI thread
            final EEPetManager.PetAppearance previewAp = new EEPetManager.PetAppearance(
                    pet.appearance.colorTheme,
                    pet.appearance.bodyStyle,
                    pet.appearance.eyeStyle,
                    0,
                    stageLv,
                    EEPetManager.defaultBackdropForLevel(stageLv),
                    EEPetManager.defaultHeadForLevel(stageLv),
                    EEPetManager.defaultBackForLevel(stageLv));
            final EEPetManager.PetState previewState = new EEPetManager.PetState(
                    pet.name, stageLv, EEPetManager.STAGE_TITLES[i],
                    EEPetManager.LEVEL_EXP_THRESHOLDS[i], 0, 100,
                    95, pet.totalPats, 0, 0, previewAp);
            if (host.thumbExecutor != null && !host.thumbExecutor.isShutdown()) {
                host.thumbExecutor.execute(() -> {
                    Bitmap b = null;
                    try {
                        b = EEPetView.renderSnapshot(appCtx, previewState, true, false, 160, 160);
                    } catch (Throwable ignored) {
                    }
                    final Bitmap finalB = b;
                    host.runOnUiThread(() -> {
                        if (finalB == null) return;
                        if (!host.isFinishing() && !host.isDestroyed() && sheet.isShowing()) {
                            transientBitmaps.add(finalB);
                            thumbIv.setImageBitmap(finalB);
                        } else if (!finalB.isRecycled()) {
                            finalB.recycle();
                        }
                    });
                });
            }

            // Stage metadata column
            LinearLayout infoCol = new LinearLayout(host);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            LinearLayout titleRow = new LinearLayout(host);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView nameTv = new TextView(host);
            nameTv.setText(EEPetManager.STAGE_ICONS[i] + " Lv." + stageLv + " " + EEPetManager.STAGE_TITLES[i]);
            nameTv.setTextColor(unlocked ? host.textPrimary() : host.textSecondary());
            nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            nameTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleRow.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView badgeTv = new TextView(host);
            if (isShowing) {
                badgeTv.setText("⚡ 使用中");
                badgeTv.setTextColor(Color.parseColor(host.darkMode ? "#93C5FD" : "#1D4ED8"));
            } else if (unlocked) {
                badgeTv.setText(isLegendary ? "🌟 超凡已解鎖" : "✓ 已解鎖");
                badgeTv.setTextColor(Color.parseColor(isLegendary
                        ? (host.darkMode ? "#FDE68A" : "#B45309")
                        : (host.darkMode ? "#6EE7B7" : "#047857")));
            } else {
                badgeTv.setText("🔒 " + EEPetManager.LEVEL_EXP_THRESHOLDS[i] + " EXP");
                badgeTv.setTextColor(Color.parseColor(isLegendary
                        ? (host.darkMode ? "#C4B5FD" : "#6D28D9")
                        : (host.darkMode ? "#94A3B8" : "#64748B")));
            }
            badgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            badgeTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleRow.addView(badgeTv);
            infoCol.addView(titleRow);

            TextView traitTv = new TextView(host);
            traitTv.setText(EEPetManager.STAGE_TRAITS[i]);
            traitTv.setTextColor(Color.parseColor(host.darkMode ? "#93C5FD" : "#2563EB"));
            traitTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            infoCol.addView(traitTv, host.createMarginLp(0, host.dp(3), 0, 0));

            topRow.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(topRow);

            // Stage Lore Story
            TextView loreTv = new TextView(host);
            loreTv.setText(unlocked
                    ? ("「" + EEPetManager.STAGE_LORE[i] + "」")
                    : ("🔒 累積達 " + EEPetManager.LEVEL_EXP_THRESHOLDS[i] + " EXP 解鎖此階段傳說檔案…"));
            loreTv.setTextColor(host.textSecondary());
            loreTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            loreTv.setLineSpacing(host.dp(2), 1f);
            card.addView(loreTv, host.createMarginLp(0, host.dp(8), 0, 0));

            card.setOnClickListener(v -> {
                if (!unlocked) {
                    int need = Math.max(0, EEPetManager.LEVEL_EXP_THRESHOLDS[stageLv - 1] - pet.totalExp);
                    Toast.makeText(host, "還差 " + need + " EXP 就能解鎖 Lv." + stageLv + "「"
                            + EEPetManager.STAGE_TITLES[stageLv - 1] + "」⚡", Toast.LENGTH_SHORT).show();
                    return;
                }
                int targetForm = (stageLv == pet.level) ? 0 : stageLv;
                EEPetManager.PetAppearance curAp = pet.appearance;
                EEPetManager.saveAppearance(host, curAp.colorTheme, curAp.bodyStyle, curAp.eyeStyle,
                        0, targetForm, 0, 0, 0);
                sheet.dismiss();
                if (onApplied != null) onApplied.run();
                int bgIdx = EEPetManager.defaultBackdropForLevel(stageLv) - 1;
                Toast.makeText(host, targetForm == 0
                        ? "⚡ 已套用最高階專屬造型！"
                        : ("🎨 已切換為 Lv." + stageLv + "「" + EEPetManager.STAGE_BACKDROP_NAMES[bgIdx] + "」套裝"),
                        Toast.LENGTH_SHORT).show();
            });

            root.addView(card, host.createMarginLp(0, 0, 0, host.dp(9)));
        }

        Button closeBtn = host.createSmallChipButton("關閉圖鑑", false);
        closeBtn.setOnClickListener(v -> sheet.dismiss());
        root.addView(closeBtn, host.createMarginLp(0, host.dp(4), 0, 0));

        sheet.setOnDismissListener(d -> {
            for (ImageView iv : thumbViews) {
                if (iv != null) iv.setImageBitmap(null);
            }
            thumbViews.clear();
            for (Bitmap b : transientBitmaps) {
                if (b != null && !b.isRecycled()) b.recycle();
            }
            transientBitmaps.clear();
        });
        host.finishBottomSheet(sheet, root);
    }

    /**
     * Renders and shares a high-res 1080x1350 Base Group Photo postcard of the user's EE Pet,
     * equipped Secret Base decorations, Lv.1-15 title, quote bubble, and study stats.
     */
    public static void shareBasePhotoAsync(Activity activity, boolean darkMode, String quoteOverride) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (!PHOTO_EXPORT_IN_FLIGHT.compareAndSet(false, true)) {
            Toast.makeText(activity, "正在拍攝基地合照中，請稍候...", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "📸 正在拍攝 EE 電寶秘密基地合照...", Toast.LENGTH_SHORT).show();
        final Context appCtx = activity.getApplicationContext();

        new Thread(() -> {
            try {
                byte[] png = renderBasePhotoPng(appCtx, darkMode, quoteOverride);
                boolean ok = false;
                if (png != null && png.length > 0) {
                    try {
                        File out = ApkFileProvider.getPetPhotoFile(appCtx);
                        ok = ApkFileProvider.writeAtomically(out, png);
                    } catch (Throwable ignored) {
                        ok = false;
                    }
                }
                final boolean finalOk = ok;
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (!finalOk) {
                        Toast.makeText(activity, "拍攝基地合照失敗，請稍後再試", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        EEPetManager.PetState pet = EEPetManager.getState(appCtx);
                        Uri uri = ApkFileProvider.getPetPhotoUri(appCtx);
                        Intent share = new Intent(Intent.ACTION_SEND);
                        share.setType("image/png");
                        share.putExtra(Intent.EXTRA_STREAM, uri);
                        share.putExtra(Intent.EXTRA_TEXT, "📸 我的 HYJ 電寶「" + pet.name + "」Lv."
                                + pet.level + " " + pet.stageTitle + " 秘密基地合照！");
                        share.setClipData(ClipData.newRawUri("EE 電寶秘密基地合照", uri));
                        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        Intent chooser = Intent.createChooser(share, "分享／儲存電寶基地合照");
                        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        activity.startActivity(chooser);
                    } catch (Throwable t) {
                        Toast.makeText(activity, "找不到可用的分享應用程式", Toast.LENGTH_SHORT).show();
                    }
                });
            } finally {
                PHOTO_EXPORT_IN_FLIGHT.set(false);
            }
        }, "hyj-pet-photo-export").start();
    }

    private static byte[] renderBasePhotoPng(Context ctx, boolean darkMode, String quoteOverride) {
        final int W = 1080;
        final int H = 1350;
        Bitmap stageBmp = null;
        Bitmap outBmp = null;
        try {
            EEPetManager.PetState pet = EEPetManager.getState(ctx);
            StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
            int coins = FunArcadeManager.getCoins(ctx);
            int decorCount = Integer.bitCount(FunArcadeManager.getEquippedDecorMask(ctx));

            stageBmp = EEPetView.renderSnapshot(ctx, pet, true, false, 960, 620);

            outBmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(outBmp);

            // Outer collectible card backdrop
            Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgP.setShader(new LinearGradient(0, 0, W, H,
                    Color.parseColor(darkMode ? "#060B18" : "#E0E7FF"),
                    Color.parseColor(darkMode ? "#161B38" : "#F8FAFC"),
                    Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, bgP);

            // Inner polaroid frame
            RectF frame = new RectF(36f, 36f, W - 36f, H - 36f);
            Paint frameP = new Paint(Paint.ANTI_ALIAS_FLAG);
            frameP.setColor(Color.parseColor(darkMode ? "#111A2E" : "#FFFFFF"));
            c.drawRoundRect(frame, 36f, 36f, frameP);
            Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
            strokeP.setStyle(Paint.Style.STROKE);
            strokeP.setStrokeWidth(3f);
            strokeP.setColor(Color.parseColor(pet.level >= 11 ? "#F59E0B" : (darkMode ? "#334155" : "#CBD5E1")));
            c.drawRoundRect(frame, 36f, 36f, strokeP);

            // Top badge row
            int textPrimary = Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A");
            int textMuted = Color.parseColor(darkMode ? "#94A3B8" : "#64748B");

            String lvBadge = "Lv." + pet.level + " / " + EEPetManager.MAX_LEVEL;
            Paint lvTextP = new Paint(Paint.ANTI_ALIAS_FLAG);
            lvTextP.setColor(Color.WHITE);
            lvTextP.setTextSize(26f);
            lvTextP.setTypeface(Typeface.DEFAULT_BOLD);
            float lw = lvTextP.measureText(lvBadge) + 38f;
            RectF lvRect = new RectF(W - 74f - lw, 76f, W - 74f, 124f);

            Paint headP = new Paint(Paint.ANTI_ALIAS_FLAG);
            headP.setColor(textPrimary);
            headP.setTypeface(Typeface.DEFAULT_BOLD);
            String titleStr = "📸 " + pet.name + " 的秘密基地";
            float maxTitleW = Math.max(200f, lvRect.left - 74f - 20f);
            float titleSize = 42f;
            headP.setTextSize(titleSize);
            while (titleSize > 24f && headP.measureText(titleStr) > maxTitleW) {
                titleSize -= 2f;
                headP.setTextSize(titleSize);
            }
            if (headP.measureText(titleStr) > maxTitleW) {
                while (titleStr.length() > 4 && headP.measureText(titleStr + "…") > maxTitleW) {
                    titleStr = titleStr.substring(0, titleStr.length() - 1);
                }
                titleStr = titleStr + "…";
            }
            c.drawText(titleStr, 74f, 114f, headP);

            Paint lvBgP = new Paint(Paint.ANTI_ALIAS_FLAG);
            lvBgP.setShader(new LinearGradient(lvRect.left, lvRect.top, lvRect.right, lvRect.bottom,
                    Color.parseColor(pet.level >= 11 ? "#D97706" : "#2563EB"),
                    Color.parseColor(pet.level >= 11 ? "#EC4899" : "#7C3AED"),
                    Shader.TileMode.CLAMP));
            c.drawRoundRect(lvRect, 999f, 999f, lvBgP);
            c.drawText(lvBadge, lvRect.left + 19f, lvRect.top + 33f, lvTextP);

            // Panoramic Stage Screenshot (clipped rounded)
            RectF stageDst = new RectF(66f, 148f, W - 66f, 768f);
            if (stageBmp != null) {
                c.save();
                Path clip = new Path();
                clip.addRoundRect(stageDst, 28f, 28f, Path.Direction.CW);
                c.clipPath(clip);
                Paint bmpP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                c.drawBitmap(stageBmp, new Rect(0, 0, stageBmp.getWidth(), stageBmp.getHeight()), stageDst, bmpP);
                c.restore();
            }

            // Stage title + Backdrop tag
            int bgId = pet.effectiveBackdropLevel();
            String bgName = EEPetManager.STAGE_BACKDROP_NAMES[Math.max(0, Math.min(EEPetManager.STAGE_BACKDROP_NAMES.length - 1, bgId - 1))];
            Paint stageTitleP = new Paint(Paint.ANTI_ALIAS_FLAG);
            stageTitleP.setColor(textPrimary);
            stageTitleP.setTextSize(38f);
            stageTitleP.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText(EEPetManager.STAGE_ICONS[pet.level - 1] + " " + pet.stageTitle, 74f, 832f, stageTitleP);

            Paint bgTagP = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgTagP.setColor(Color.parseColor(darkMode ? "#93C5FD" : "#2563EB"));
            bgTagP.setTextSize(25f);
            bgTagP.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText(bgName + "  •  基地擺設 " + decorCount + " 件", 74f, 872f, bgTagP);

            // Contextual Quote Speech Bubble
            RectF bubble = new RectF(66f, 902f, W - 66f, 1054f);
            Paint bubBg = new Paint(Paint.ANTI_ALIAS_FLAG);
            bubBg.setColor(Color.parseColor(darkMode ? "#1A243C" : "#EFF6FF"));
            c.drawRoundRect(bubble, 22f, 22f, bubBg);

            String quote = (quoteOverride != null && !quoteOverride.trim().isEmpty())
                    ? quoteOverride.trim()
                    : EEPetManager.getContextualQuote(ctx, pet);
            TextPaint qPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            qPaint.setColor(textPrimary);
            qPaint.setTextSize(28f);
            StaticLayout qLayout = StaticLayout.Builder.obtain(quote, 0, quote.length(), qPaint, (int) (bubble.width() - 56f))
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(6f, 1.15f)
                    .setMaxLines(3)
                    .build();
            c.save();
            c.translate(bubble.left + 28f, bubble.top + Math.max(20f, (bubble.height() - qLayout.getHeight()) / 2f));
            qLayout.draw(c);
            c.restore();

            // 3 Stat Pills Row
            String[][] statItems = {
                    {"✨ 總經驗值", pet.totalExp + " EXP"},
                    {"🔥 連續打卡", stats.currentStreak + " 天"},
                    {"🪙 持有電幣", coins + " 幣"}
            };
            float pillGap = 18f;
            float pillW = (W - 132f - pillGap * 2f) / 3f;
            Paint pillBg = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillBg.setColor(Color.parseColor(darkMode ? "#162035" : "#F1F5F9"));
            Paint pillLbl = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillLbl.setColor(textMuted);
            pillLbl.setTextSize(22f);
            pillLbl.setTextAlign(Paint.Align.CENTER);
            Paint pillVal = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillVal.setColor(textPrimary);
            pillVal.setTextSize(32f);
            pillVal.setTypeface(Typeface.DEFAULT_BOLD);
            pillVal.setTextAlign(Paint.Align.CENTER);

            for (int i = 0; i < 3; i++) {
                float px = 66f + i * (pillW + pillGap);
                RectF pr = new RectF(px, 1084f, px + pillW, 1210f);
                c.drawRoundRect(pr, 22f, 22f, pillBg);
                c.drawText(statItems[i][0], pr.centerX(), pr.top + 48f, pillLbl);
                c.drawText(statItems[i][1], pr.centerX(), pr.top + 96f, pillVal);
            }

            // Footer watermark
            Paint footP = new Paint(Paint.ANTI_ALIAS_FLAG);
            footP.setColor(textMuted);
            footP.setTextSize(23f);
            String stamp = new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(new Date());
            c.drawText("⚡ HYJ 刷題 Android App・EE 電寶紀念合照", 74f, H - 64f, footP);
            float sw = footP.measureText(stamp);
            c.drawText(stamp, W - 74f - sw, H - 64f, footP);

            ByteArrayOutputStream baos = new ByteArrayOutputStream(180 * 1024);
            if (!outBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) return null;
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (stageBmp != null && !stageBmp.isRecycled()) stageBmp.recycle();
            if (outBmp != null && !outBmp.isRecycled()) outBmp.recycle();
        }
    }
}

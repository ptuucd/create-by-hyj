package io.github.ptuucd.hyjquiz;

import android.app.Activity;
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
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Exports any StickyNoteItem (with Discord Markdown styling + up to 4 attached images) as a crisp,
 * high-DPI shareable PNG study card via {@link ApkFileProvider}.
 * All bitmap decoding & PNG encoding runs off the UI thread with full bitmap recycling.
 */
public final class StickyNoteCardExporter {

    private static final int CARD_W = 1080;
    private static final int OUTER_PAD = 44;
    private static final int INNER_PAD = 48;
    private static final int MAX_CARD_H = 3800;

    private StickyNoteCardExporter() {
    }

    public static void shareNoteCardAsync(Activity activity, StudyHubStore.StickyNoteItem note, boolean darkMode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || note == null) return;
        Toast.makeText(activity, "🎨 正在產生重點分享圖卡...", Toast.LENGTH_SHORT).show();
        final Context appCtx = activity.getApplicationContext();

        new Thread(() -> {
            byte[] pngBytes = renderNoteCardPng(appCtx, note, darkMode);
            boolean ok = false;
            if (pngBytes != null && pngBytes.length > 0) {
                try {
                    File outFile = ApkFileProvider.getNoteCardFile(appCtx);
                    ok = ApkFileProvider.writeAtomically(outFile, pngBytes);
                } catch (Throwable ignored) {
                    ok = false;
                }
            }
            final boolean finalOk = ok;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (!finalOk) {
                    Toast.makeText(activity, "產生分享圖卡失敗，請稍後再試", Toast.LENGTH_SHORT).show();
                    return;
                }
                try {
                    Uri shareUri = ApkFileProvider.getNoteCardUri(appCtx);
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("image/png");
                    share.putExtra(Intent.EXTRA_STREAM, shareUri);
                    String plainTitle = note.title != null && !note.title.trim().isEmpty()
                            ? DiscordMarkdown.strip(note.title.trim())
                            : (note.subject + " 重點便利貼");
                    share.putExtra(Intent.EXTRA_TEXT, "⚡ HYJ 考前重點卡｜" + plainTitle);
                    share.setClipData(ClipData.newRawUri("HYJ 考前重點圖卡", shareUri));
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent chooser = Intent.createChooser(share, "分享考前重點圖卡");
                    chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(chooser);
                } catch (Throwable t) {
                    Toast.makeText(activity, "找不到可用的分享應用程式", Toast.LENGTH_SHORT).show();
                }
            });
        }, "hyj-note-card-export").start();
    }

    private static byte[] renderNoteCardPng(Context ctx, StudyHubStore.StickyNoteItem note, boolean darkMode) {
        List<Bitmap> loadedImages = new ArrayList<>();
        Bitmap canvasBmp = null;
        try {
            String[] theme = StudyHubStore.resolveNoteColorTheme(note.colorKey);
            int cardBgColor = Color.parseColor(darkMode ? theme[5] : theme[2]);
            int cardStrokeColor = Color.parseColor(darkMode ? theme[6] : theme[3]);
            int accentColor = Color.parseColor(darkMode ? theme[7] : theme[4]);
            int outerBgTop = Color.parseColor(darkMode ? "#070D1B" : "#E2E8F0");
            int outerBgBot = Color.parseColor(darkMode ? "#0F172A" : "#F1F5F9");
            int textPrimary = Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A");
            int textMuted = Color.parseColor(darkMode ? "#94A3B8" : "#64748B");

            int contentW = CARD_W - OUTER_PAD * 2 - INNER_PAD * 2;

            // Load up to 4 attached images downsampled
            List<String> imgFiles = note.getExistingImageFiles(ctx);
            for (String fn : imgFiles) {
                File f = StudyHubStore.resolvePhotoFile(ctx, fn);
                if (f != null && f.exists()) {
                    Bitmap b = PhotoVaultController.decodeDownsampledFromFile(f, 920);
                    if (b != null) loadedImages.add(b);
                }
            }

            // Prepare TextPaints & StaticLayouts
            TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            titlePaint.setColor(textPrimary);
            titlePaint.setTextSize(46f);
            titlePaint.setTypeface(Typeface.DEFAULT_BOLD);

            TextPaint bodyPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            bodyPaint.setColor(textPrimary);
            bodyPaint.setTextSize(34f);

            StaticLayout titleLayout = null;
            if (note.title != null && !note.title.trim().isEmpty()) {
                CharSequence renderedTitle = DiscordMarkdown.render(note.title.trim());
                titleLayout = buildStaticLayout(renderedTitle, titlePaint, contentW, 1.25f);
            }

            StaticLayout bodyLayout = null;
            if (note.content != null && !note.content.trim().isEmpty()) {
                CharSequence renderedBody = DiscordMarkdown.render(note.content.trim());
                bodyLayout = buildStaticLayout(renderedBody, bodyPaint, contentW, 1.42f);
            }

            // Compute image grid height
            int imgGridH = 0;
            int imgGap = 18;
            int singleImgH = 0;
            int cellH = 380;
            if (loadedImages.size() == 1) {
                Bitmap b0 = loadedImages.get(0);
                float ratio = (float) b0.getHeight() / Math.max(1, b0.getWidth());
                singleImgH = Math.max(300, Math.min(680, Math.round(contentW * ratio)));
                imgGridH = singleImgH;
            } else if (loadedImages.size() == 2) {
                imgGridH = cellH;
            } else if (loadedImages.size() >= 3) {
                imgGridH = cellH * 2 + imgGap;
            }

            // Measure total card height dynamically so images NEVER overlap the footer
            int headerH = 68;
            int footerH = 74;
            int fixedH = OUTER_PAD * 2 + INNER_PAD * 2 + headerH + 36 + footerH
                    + (titleLayout != null ? (26 + titleLayout.getHeight()) : 0)
                    + (imgGridH > 0 ? (30 + imgGridH) : 0);
            int maxAllowedBodyH = Math.max(240, Math.min(1900, MAX_CARD_H - fixedH - 42));
            boolean bodyTruncated = bodyLayout != null && bodyLayout.getHeight() > maxAllowedBodyH;
            int drawnBodyH = bodyLayout != null ? Math.min(bodyLayout.getHeight(), maxAllowedBodyH) : 0;
            int truncNoticeH = bodyTruncated ? 40 : 0;
            int totalH = Math.min(MAX_CARD_H, fixedH + (bodyLayout != null ? (22 + drawnBodyH + truncNoticeH) : 0));

            canvasBmp = Bitmap.createBitmap(CARD_W, totalH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(canvasBmp);

            // Outer gradient backdrop
            Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
            bgPaint.setShader(new LinearGradient(0, 0, 0, totalH, outerBgTop, outerBgBot, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, CARD_W, totalH, bgPaint);

            // Inner rounded sticky card
            RectF cardRect = new RectF(OUTER_PAD, OUTER_PAD, CARD_W - OUTER_PAD, totalH - OUTER_PAD);
            Paint cardFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            cardFill.setColor(cardBgColor);
            canvas.drawRoundRect(cardRect, 40f, 40f, cardFill);

            Paint cardStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            cardStroke.setStyle(Paint.Style.STROKE);
            cardStroke.setStrokeWidth(3.5f);
            cardStroke.setColor(cardStrokeColor);
            canvas.drawRoundRect(cardRect, 40f, 40f, cardStroke);

            float left = OUTER_PAD + INNER_PAD;
            float curY = OUTER_PAD + INNER_PAD;

            // Header row: subject pill + brand tag
            String pillText = (note.pinned ? "📌 " : "🗒️ ") + (note.subject != null ? note.subject : "重點");
            Paint pillTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillTextPaint.setColor(accentColor);
            pillTextPaint.setTextSize(28f);
            pillTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
            float pillTextW = pillTextPaint.measureText(pillText);
            RectF pillRect = new RectF(left, curY, left + pillTextW + 46f, curY + 56f);
            Paint pillBg = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillBg.setColor(Color.parseColor(darkMode ? "#0F172A" : "#FFFFFF"));
            canvas.drawRoundRect(pillRect, 28f, 28f, pillBg);
            Paint.FontMetrics fm = pillTextPaint.getFontMetrics();
            float pillBaseline = pillRect.centerY() - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(pillText, pillRect.left + 23f, pillBaseline, pillTextPaint);

            Paint brandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            brandPaint.setColor(textMuted);
            brandPaint.setTextSize(25f);
            brandPaint.setTypeface(Typeface.DEFAULT_BOLD);
            String brand = "⚡ HYJ 考前重點卡";
            float brandW = brandPaint.measureText(brand);
            canvas.drawText(brand, CARD_W - OUTER_PAD - INNER_PAD - brandW, pillBaseline, brandPaint);

            curY += headerH;

            // Title
            if (titleLayout != null) {
                curY += 26f;
                canvas.save();
                canvas.translate(left, curY);
                titleLayout.draw(canvas);
                canvas.restore();
                curY += titleLayout.getHeight();
            }

            // Body (dynamically budgeted so images and footer never overlap)
            if (bodyLayout != null) {
                curY += 22f;
                canvas.save();
                canvas.clipRect(left, curY, left + contentW, curY + drawnBodyH);
                canvas.translate(left, curY);
                bodyLayout.draw(canvas);
                canvas.restore();
                curY += drawnBodyH;
                if (bodyTruncated) {
                    Paint truncPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    truncPaint.setColor(accentColor);
                    truncPaint.setTextSize(24f);
                    truncPaint.setTypeface(Typeface.DEFAULT_BOLD);
                    canvas.drawText("…（全文較長，請於 App 便利貼內檢視完整內容）", left, curY + 30f, truncPaint);
                    curY += truncNoticeH;
                }
            }

            // Images grid
            if (!loadedImages.isEmpty()) {
                curY += 30f;
                if (loadedImages.size() == 1) {
                    drawRoundedCenterCrop(canvas, loadedImages.get(0),
                            new RectF(left, curY, left + contentW, curY + singleImgH), 24f);
                } else {
                    float halfW = (contentW - imgGap) / 2f;
                    for (int i = 0; i < loadedImages.size() && i < 4; i++) {
                        int col = i % 2;
                        int row = i / 2;
                        float rL = left + col * (halfW + imgGap);
                        float rT = curY + row * (cellH + imgGap);
                        float rW = (loadedImages.size() == 3 && i == 2) ? contentW : halfW;
                        drawRoundedCenterCrop(canvas, loadedImages.get(i),
                                new RectF(rL, rT, rL + rW, rT + cellH), 22f);
                    }
                }
            }

            // Footer divider + timestamp
            float footerY = totalH - OUTER_PAD - INNER_PAD - 34f;
            Paint divPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            divPaint.setColor(cardStrokeColor);
            divPaint.setStrokeWidth(2f);
            canvas.drawLine(left, footerY - 30f, left + contentW, footerY - 30f, divPaint);

            Paint footPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            footPaint.setColor(textMuted);
            footPaint.setTextSize(23f);
            canvas.drawText("HYJ 刷題 Android App・考前重點便利貼", left, footerY + 12f, footPaint);
            String stamp = new SimpleDateFormat("yyyy/MM/dd", Locale.US)
                    .format(new Date(note.updatedMs > 0 ? note.updatedMs : System.currentTimeMillis()));
            float sw = footPaint.measureText(stamp);
            canvas.drawText(stamp, left + contentW - sw, footerY + 12f, footPaint);

            ByteArrayOutputStream baos = new ByteArrayOutputStream(128 * 1024);
            if (!canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) {
                return null;
            }
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            for (Bitmap b : loadedImages) {
                if (b != null && !b.isRecycled()) b.recycle();
            }
            if (canvasBmp != null && !canvasBmp.isRecycled()) {
                canvasBmp.recycle();
            }
        }
    }

    private static StaticLayout buildStaticLayout(CharSequence text, TextPaint paint, int width, float spacingMult) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(6f, spacingMult)
                .setIncludePad(false)
                .build();
    }

    private static void drawRoundedCenterCrop(Canvas canvas, Bitmap bmp, RectF dst, float radius) {
        if (bmp == null || bmp.isRecycled()) return;
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0) return;

        float dstRatio = dst.width() / Math.max(1f, dst.height());
        float srcRatio = (float) bw / bh;
        Rect src;
        if (srcRatio > dstRatio) {
            int cropW = Math.max(1, Math.round(bh * dstRatio));
            int x0 = (bw - cropW) / 2;
            src = new Rect(x0, 0, x0 + cropW, bh);
        } else {
            int cropH = Math.max(1, Math.round(bw / dstRatio));
            int y0 = (bh - cropH) / 2;
            src = new Rect(0, y0, bw, y0 + cropH);
        }

        canvas.save();
        Path clip = new Path();
        clip.addRoundRect(dst, radius, radius, Path.Direction.CW);
        canvas.clipPath(clip);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(bmp, src, dst, p);
        canvas.restore();
    }
}

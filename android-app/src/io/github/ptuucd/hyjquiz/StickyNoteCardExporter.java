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
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Exports any StickyNoteItem (with Discord Markdown styling + up to 4 attached images) as a crisp,
 * high-DPI shareable PNG study card via {@link ApkFileProvider}.
 * All bitmap decoding & PNG encoding runs off the UI thread with full bitmap recycling.
 */
public final class StickyNoteCardExporter {

    private static final AtomicBoolean EXPORT_IN_FLIGHT = new AtomicBoolean(false);
    private static final int CARD_W = 1080;
    private static final int OUTER_PAD = 44;
    private static final int INNER_PAD = 48;
    private static final int MAX_CARD_H = 3800;

    private StickyNoteCardExporter() {
    }

    public static void shareNoteCardAsync(Activity activity, StudyHubStore.StickyNoteItem note, boolean darkMode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || note == null) return;
        if (!EXPORT_IN_FLIGHT.compareAndSet(false, true)) {
            Toast.makeText(activity, "正在產生圖卡中，請稍候...", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "🎨 正在產生重點分享圖卡...", Toast.LENGTH_SHORT).show();
        final Context appCtx = activity.getApplicationContext();

        new Thread(() -> {
            try {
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
            } finally {
                EXPORT_IN_FLIGHT.set(false);
            }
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

    /**
     * Exports up to 10 selected sticky notes as a single vertical "Exam Quick Review Sheet" PNG.
     */
    public static void shareBatchReviewCardsAsync(
            Activity activity, List<StudyHubStore.StickyNoteItem> notes, boolean darkMode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || notes == null || notes.isEmpty()) return;
        if (!EXPORT_IN_FLIGHT.compareAndSet(false, true)) {
            Toast.makeText(activity, "正在產生圖卡中，請稍候...", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "🎨 正在合成 " + notes.size() + " 張重點總複習圖卡...", Toast.LENGTH_SHORT).show();
        final Context appCtx = activity.getApplicationContext();
        final List<StudyHubStore.StickyNoteItem> snapshot = new ArrayList<>(notes.subList(0, Math.min(notes.size(), 10)));

        new Thread(() -> {
            try {
                byte[] png = renderBatchNotesPng(appCtx, snapshot, darkMode);
                shareExportedPng(activity, appCtx, png,
                        "⚡ HYJ 考前重點總複習卡（共 " + snapshot.size() + " 則）",
                        "分享考前重點總複習卡");
            } finally {
                EXPORT_IN_FLIGHT.set(false);
            }
        }, "hyj-batch-note-export").start();
    }

    /**
     * Exports up to 9 selected Photo Vault items as a labeled multi-column review collage PNG.
     */
    public static void sharePhotoCollageAsync(
            Activity activity, List<StudyHubStore.PhotoNoteItem> photos, boolean darkMode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || photos == null || photos.isEmpty()) return;
        if (!EXPORT_IN_FLIGHT.compareAndSet(false, true)) {
            Toast.makeText(activity, "正在產生圖卡中，請稍候...", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "🖼️ 正在合成 " + Math.min(photos.size(), 9) + " 張重點拼圖卡...", Toast.LENGTH_SHORT).show();
        final Context appCtx = activity.getApplicationContext();
        final List<StudyHubStore.PhotoNoteItem> snapshot = new ArrayList<>(photos.subList(0, Math.min(photos.size(), 9)));

        new Thread(() -> {
            try {
                byte[] png = renderPhotoCollagePng(appCtx, snapshot, darkMode);
                shareExportedPng(activity, appCtx, png,
                        "📷 HYJ 重點圖庫複習拼圖（共 " + snapshot.size() + " 張）",
                        "分享重點圖庫拼圖");
            } finally {
                EXPORT_IN_FLIGHT.set(false);
            }
        }, "hyj-photo-collage-export").start();
    }

    private static void shareExportedPng(
            Activity activity, Context appCtx, byte[] pngBytes, String shareText, String chooserTitle) {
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
                share.putExtra(Intent.EXTRA_TEXT, shareText);
                share.setClipData(ClipData.newRawUri(chooserTitle, shareUri));
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent chooser = Intent.createChooser(share, chooserTitle);
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                activity.startActivity(chooser);
            } catch (Throwable t) {
                Toast.makeText(activity, "找不到可用的分享應用程式", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static byte[] renderBatchNotesPng(
            Context ctx, List<StudyHubStore.StickyNoteItem> notes, boolean darkMode) {
        List<Bitmap> thumbs = new ArrayList<>();
        Bitmap canvasBmp = null;
        try {
            int bgTop = Color.parseColor(darkMode ? "#070D1B" : "#E2E8F0");
            int bgBot = Color.parseColor(darkMode ? "#0F172A" : "#F8FAFC");
            int textPrimary = Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A");
            int textMuted = Color.parseColor(darkMode ? "#94A3B8" : "#64748B");

            int pad = 40;
            int innerW = CARD_W - pad * 2;
            int headerH = 152;
            int footerH = 74;

            TextPaint tpTitle = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tpTitle.setColor(textPrimary);
            tpTitle.setTextSize(34f);
            tpTitle.setTypeface(Typeface.DEFAULT_BOLD);

            TextPaint tpBody = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tpBody.setColor(textPrimary);
            tpBody.setTextSize(26f);

            List<StaticLayout> titleLayouts = new ArrayList<>();
            List<StaticLayout> bodyLayouts = new ArrayList<>();
            List<Integer> blockHeights = new ArrayList<>();

            int totalH = pad + headerH;
            for (StudyHubStore.StickyNoteItem n : notes) {
                Bitmap thumb = null;
                List<String> imgs = n.getExistingImageFiles(ctx);
                if (!imgs.isEmpty()) {
                    File f = StudyHubStore.resolvePhotoFile(ctx, imgs.get(0));
                    if (f != null && f.exists()) {
                        thumb = PhotoVaultController.decodeDownsampledFromFile(f, 360);
                    }
                }
                thumbs.add(thumb);

                int textW = innerW - 60 - (thumb != null ? 186 : 0);
                String tStr = (n.title != null && !n.title.trim().isEmpty())
                        ? DiscordMarkdown.strip(n.title.trim())
                        : (n.subject + " 重點");
                String bStr = n.content != null ? DiscordMarkdown.strip(n.content.trim()) : "";
                if (bStr.length() > 260) bStr = bStr.substring(0, 260) + "…";

                StaticLayout tl = buildStaticLayout(tStr, tpTitle, textW, 1.12f);
                StaticLayout bl = bStr.isEmpty() ? null : buildStaticLayout(bStr, tpBody, textW, 1.25f);
                titleLayouts.add(tl);
                bodyLayouts.add(bl);

                int textBlockH = 44 + tl.getHeight() + (bl != null ? (10 + Math.min(bl.getHeight(), 220)) : 0);
                int cardH = Math.max(thumb != null ? 196 : 126, textBlockH + 46);
                blockHeights.add(cardH);
                totalH += cardH + 22;
            }
            totalH = Math.min(MAX_CARD_H, totalH + footerH + pad);

            canvasBmp = Bitmap.createBitmap(CARD_W, totalH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(canvasBmp);
            Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgP.setShader(new LinearGradient(0, 0, 0, totalH, bgTop, bgBot, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, CARD_W, totalH, bgP);

            // Banner header
            RectF headRect = new RectF(pad, pad, CARD_W - pad, pad + headerH - 22);
            Paint headP = new Paint(Paint.ANTI_ALIAS_FLAG);
            headP.setShader(new LinearGradient(headRect.left, headRect.top, headRect.right, headRect.bottom,
                    Color.parseColor("#0F172A"), Color.parseColor("#1D4ED8"), Shader.TileMode.CLAMP));
            canvas.drawRoundRect(headRect, 28f, 28f, headP);

            Paint hTitle = new Paint(Paint.ANTI_ALIAS_FLAG);
            hTitle.setColor(Color.WHITE);
            hTitle.setTextSize(42f);
            hTitle.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText("⚡ HYJ 考前重點總複習卡", headRect.left + 32, headRect.top + 64, hTitle);

            Paint hSub = new Paint(Paint.ANTI_ALIAS_FLAG);
            hSub.setColor(Color.parseColor("#BFDBFE"));
            hSub.setTextSize(24f);
            String stamp = new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(new Date());
            canvas.drawText("精選 " + notes.size() + " 則重點便利貼  •  " + stamp, headRect.left + 32, headRect.top + 104, hSub);

            float y = pad + headerH;
            Paint cardFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            Paint cardStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            cardStroke.setStyle(Paint.Style.STROKE);
            cardStroke.setStrokeWidth(2.5f);
            Paint pillFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            Paint pillText = new Paint(Paint.ANTI_ALIAS_FLAG);
            pillText.setTextSize(21f);
            pillText.setTypeface(Typeface.DEFAULT_BOLD);

            for (int i = 0; i < notes.size(); i++) {
                int cardH = blockHeights.get(i);
                if (y + cardH + footerH > totalH) break;
                StudyHubStore.StickyNoteItem n = notes.get(i);
                String[] theme = StudyHubStore.resolveNoteColorTheme(n.colorKey);
                cardFill.setColor(Color.parseColor(darkMode ? theme[5] : theme[2]));
                cardStroke.setColor(Color.parseColor(darkMode ? theme[6] : theme[3]));
                int accent = Color.parseColor(darkMode ? theme[7] : theme[4]);

                RectF r = new RectF(pad, y, CARD_W - pad, y + cardH);
                canvas.drawRoundRect(r, 24f, 24f, cardFill);
                canvas.drawRoundRect(r, 24f, 24f, cardStroke);

                String subjText = (n.pinned ? "📌 " : "") + (n.subject != null ? n.subject : "重點");
                float pw = pillText.measureText(subjText) + 30;
                pillFill.setColor(Color.parseColor(darkMode ? "#0F172A" : "#FFFFFF"));
                canvas.drawRoundRect(new RectF(r.left + 28, r.top + 22, r.left + 28 + pw, r.top + 56), 999f, 999f, pillFill);
                pillText.setColor(accent);
                canvas.drawText(subjText, r.left + 43, r.top + 46, pillText);

                float ty = r.top + 68;
                canvas.save();
                canvas.translate(r.left + 28, ty);
                titleLayouts.get(i).draw(canvas);
                canvas.restore();
                ty += titleLayouts.get(i).getHeight() + 10;

                StaticLayout bl = bodyLayouts.get(i);
                if (bl != null) {
                    canvas.save();
                    canvas.clipRect(r.left + 28, ty, r.right - 28, r.bottom - 18);
                    canvas.translate(r.left + 28, ty);
                    bl.draw(canvas);
                    canvas.restore();
                }

                Bitmap thumb = thumbs.get(i);
                if (thumb != null) {
                    RectF dst = new RectF(r.right - 188, r.top + 22, r.right - 26, r.top + 174);
                    drawRoundedCenterCrop(canvas, thumb, dst, 18f);
                }
                y += cardH + 22;
            }

            Paint footP = new Paint(Paint.ANTI_ALIAS_FLAG);
            footP.setColor(textMuted);
            footP.setTextSize(23f);
            canvas.drawText("HYJ 刷題 Android App・考前重點總複習卡", pad + 6, totalH - pad - 10, footP);

            ByteArrayOutputStream baos = new ByteArrayOutputStream(160 * 1024);
            if (!canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) return null;
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            for (Bitmap b : thumbs) {
                if (b != null && !b.isRecycled()) b.recycle();
            }
            if (canvasBmp != null && !canvasBmp.isRecycled()) canvasBmp.recycle();
        }
    }

    private static byte[] renderPhotoCollagePng(
            Context ctx, List<StudyHubStore.PhotoNoteItem> photos, boolean darkMode) {
        List<Bitmap> loaded = new ArrayList<>();
        Bitmap canvasBmp = null;
        try {
            int count = photos.size();
            int cols = count <= 4 ? 2 : 3;
            int rows = (count + cols - 1) / cols;
            int pad = 36;
            int gap = 20;
            int headerH = 136;
            int footerH = 66;
            int cellW = (CARD_W - pad * 2 - gap * (cols - 1)) / cols;
            int imgH = Math.round(cellW * 0.88f);
            int cellH = imgH + 78;
            int totalH = pad + headerH + rows * cellH + Math.max(0, rows - 1) * gap + footerH + pad;

            for (StudyHubStore.PhotoNoteItem p : photos) {
                File f = StudyHubStore.resolvePhotoFile(ctx, p.fileName);
                Bitmap b = (f != null && f.exists()) ? PhotoVaultController.decodeDownsampledFromFile(f, 560) : null;
                loaded.add(b);
            }

            canvasBmp = Bitmap.createBitmap(CARD_W, totalH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(canvasBmp);
            Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgP.setShader(new LinearGradient(0, 0, 0, totalH,
                    Color.parseColor(darkMode ? "#070D1B" : "#E2E8F0"),
                    Color.parseColor(darkMode ? "#0F172A" : "#F8FAFC"),
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, CARD_W, totalH, bgP);

            RectF headRect = new RectF(pad, pad, CARD_W - pad, pad + headerH - 18);
            Paint headP = new Paint(Paint.ANTI_ALIAS_FLAG);
            headP.setShader(new LinearGradient(headRect.left, headRect.top, headRect.right, headRect.bottom,
                    Color.parseColor("#0F172A"), Color.parseColor("#2563EB"), Shader.TileMode.CLAMP));
            canvas.drawRoundRect(headRect, 26f, 26f, headP);

            Paint hTitle = new Paint(Paint.ANTI_ALIAS_FLAG);
            hTitle.setColor(Color.WHITE);
            hTitle.setTextSize(40f);
            hTitle.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText("📷 HYJ 重點圖庫複習拼圖", headRect.left + 28, headRect.top + 58, hTitle);

            Paint hSub = new Paint(Paint.ANTI_ALIAS_FLAG);
            hSub.setColor(Color.parseColor("#BFDBFE"));
            hSub.setTextSize(23f);
            String stamp = new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(new Date());
            canvas.drawText("精選 " + count + " 張重點／錯題照片  •  " + stamp, headRect.left + 28, headRect.top + 96, hSub);

            Paint cardBg = new Paint(Paint.ANTI_ALIAS_FLAG);
            cardBg.setColor(Color.parseColor(darkMode ? "#131B2E" : "#FFFFFF"));
            Paint cardStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            cardStroke.setStyle(Paint.Style.STROKE);
            cardStroke.setStrokeWidth(2f);
            cardStroke.setColor(Color.parseColor(darkMode ? "#26334D" : "#CBD5E1"));

            Paint subjP = new Paint(Paint.ANTI_ALIAS_FLAG);
            subjP.setColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));
            subjP.setTextSize(cols == 2 ? 22f : 18f);
            subjP.setTypeface(Typeface.DEFAULT_BOLD);

            Paint titleP = new Paint(Paint.ANTI_ALIAS_FLAG);
            titleP.setColor(Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A"));
            titleP.setTextSize(cols == 2 ? 25f : 20f);
            titleP.setTypeface(Typeface.DEFAULT_BOLD);

            float startY = pad + headerH;
            for (int i = 0; i < count; i++) {
                int r = i / cols;
                int c = i % cols;
                float cx = pad + c * (cellW + gap);
                float cy = startY + r * (cellH + gap);
                RectF cardRect = new RectF(cx, cy, cx + cellW, cy + cellH);
                canvas.drawRoundRect(cardRect, 20f, 20f, cardBg);
                canvas.drawRoundRect(cardRect, 20f, 20f, cardStroke);

                Bitmap b = loaded.get(i);
                RectF imgRect = new RectF(cx + 8, cy + 8, cx + cellW - 8, cy + 8 + imgH);
                if (b != null) {
                    drawRoundedCenterCrop(canvas, b, imgRect, 14f);
                }

                StudyHubStore.PhotoNoteItem item = photos.get(i);
                String subj = item.subject != null ? item.subject : "重點";
                String title = item.title != null ? DiscordMarkdown.strip(item.title.trim()) : "";
                if (title.length() > (cols == 2 ? 16 : 11)) {
                    title = title.substring(0, cols == 2 ? 15 : 10) + "…";
                }
                canvas.drawText(subj, cx + 14, cy + imgH + 34, subjP);
                canvas.drawText(title, cx + 14, cy + imgH + 64, titleP);
            }

            Paint footP = new Paint(Paint.ANTI_ALIAS_FLAG);
            footP.setColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
            footP.setTextSize(22f);
            canvas.drawText("HYJ 刷題 Android App・考前重點圖庫", pad + 6, totalH - pad - 10, footP);

            ByteArrayOutputStream baos = new ByteArrayOutputStream(180 * 1024);
            if (!canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) return null;
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            for (Bitmap b : loaded) {
                if (b != null && !b.isRecycled()) b.recycle();
            }
            if (canvasBmp != null && !canvasBmp.isRecycled()) canvasBmp.recycle();
        }
    }
}

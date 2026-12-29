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
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * High-resolution schedule card & lockscreen wallpaper PNG exporter:
 * - Weekly Timetable -> 1080x1920 (9:16 lockscreen wallpaper ready!) 5x8 color-coded grid
 * - Exam Schedule -> Crisp grouped sprint schedule poster
 */
public final class ScheduleCardExporter {

    private static final AtomicBoolean EXPORT_IN_FLIGHT = new AtomicBoolean(false);

    private static final String[] PERIOD_TIMES = {
            "08:10", "09:10", "10:10", "11:10",
            "13:10", "14:10", "15:10", "16:10"
    };

    private static final String[][] SUBJECT_PALETTE_LIGHT = {
            {"#DBEAFE", "#93C5FD", "#1E40AF"},
            {"#FEF3C7", "#FCD34D", "#92400E"},
            {"#D1FAE5", "#6EE7B7", "#065F46"},
            {"#EDE9FE", "#C4B5FD", "#5B21B6"},
            {"#FCE7F3", "#F9A8D4", "#9D174D"},
            {"#CFFAFE", "#67E8F9", "#155E75"},
            {"#FFEDD5", "#FDBA74", "#9A3412"},
            {"#E0E7FF", "#A5B4FC", "#3730A3"}
    };

    private static final String[][] SUBJECT_PALETTE_DARK = {
            {"#172554", "#3B82F6", "#BFDBFE"},
            {"#3B260A", "#D97706", "#FDE68A"},
            {"#0B3227", "#10B981", "#A7F3D0"},
            {"#2A1754", "#8B5CF6", "#DDD6FE"},
            {"#42122B", "#EC4899", "#FBCFE8"},
            {"#0D3342", "#06B6D4", "#A5F3FC"},
            {"#3D1D0D", "#F97316", "#FED7AA"},
            {"#1E1B4B", "#6366F1", "#C7D2FE"}
    };

    private ScheduleCardExporter() {
    }

    public static void shareWeeklyWallpaperAsync(
            Activity activity, List<StudyHubStore.ClassSlotItem> slots, boolean darkMode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (slots == null || slots.isEmpty()) {
            Toast.makeText(activity, "課表目前是空的，先新增或用 AI 匯入課表再匯出喔！", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!EXPORT_IN_FLIGHT.compareAndSet(false, true)) {
            Toast.makeText(activity, "正在產生圖卡中，請稍候...", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "🖼️ 正在產生 1080×1920 高畫質課表桌布...", Toast.LENGTH_SHORT).show();
        final Context appCtx = activity.getApplicationContext();
        final List<StudyHubStore.ClassSlotItem> snapshot = new ArrayList<>(slots);

        new Thread(() -> {
            try {
                byte[] png = renderWeeklyWallpaperPng(snapshot, darkMode);
                sharePng(activity, appCtx, png, "📅 HYJ 每週課表高畫質桌布", "分享／儲存課表桌布");
            } finally {
                EXPORT_IN_FLIGHT.set(false);
            }
        }, "hyj-weekly-wallpaper").start();
    }

    public static void shareExamScheduleCardAsync(
            Activity activity, List<StudyHubStore.ExamSessionItem> sessions, boolean darkMode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (sessions == null || sessions.isEmpty()) {
            Toast.makeText(activity, "考程表目前是空的，先新增或用 AI 匯入考程再匯出喔！", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!EXPORT_IN_FLIGHT.compareAndSet(false, true)) {
            Toast.makeText(activity, "正在產生圖卡中，請稍候...", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "🖼️ 正在產生段考考程衝刺圖卡...", Toast.LENGTH_SHORT).show();
        final Context appCtx = activity.getApplicationContext();
        final List<StudyHubStore.ExamSessionItem> snapshot = new ArrayList<>(sessions);

        new Thread(() -> {
            try {
                byte[] png = renderExamSchedulePng(snapshot, darkMode);
                sharePng(activity, appCtx, png, "📝 HYJ 段考考程衝刺表", "分享／儲存段考考程圖卡");
            } finally {
                EXPORT_IN_FLIGHT.set(false);
            }
        }, "hyj-exam-schedule-card").start();
    }

    private static void sharePng(
            Activity activity, Context appCtx, byte[] pngBytes, String shareText, String chooserTitle) {
        boolean ok = false;
        if (pngBytes != null && pngBytes.length > 0) {
            try {
                File outFile = ApkFileProvider.getScheduleCardFile(appCtx);
                ok = ApkFileProvider.writeAtomically(outFile, pngBytes);
            } catch (Throwable ignored) {
                ok = false;
            }
        }
        final boolean finalOk = ok;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (!finalOk) {
                Toast.makeText(activity, "產生圖卡失敗，請稍後再試", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                Uri uri = ApkFileProvider.getScheduleCardUri(appCtx);
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("image/png");
                share.putExtra(Intent.EXTRA_STREAM, uri);
                share.putExtra(Intent.EXTRA_TEXT, shareText);
                share.setClipData(ClipData.newRawUri(chooserTitle, uri));
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent chooser = Intent.createChooser(share, chooserTitle);
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                activity.startActivity(chooser);
            } catch (Throwable t) {
                Toast.makeText(activity, "找不到可用的分享應用程式", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static byte[] renderWeeklyWallpaperPng(
            List<StudyHubStore.ClassSlotItem> slots, boolean darkMode) {
        final int W = 1080;
        final int H = 1920;
        Bitmap bmp = null;
        try {
            bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);

            // Background gradient (lockscreen-friendly top breathing space for clock!)
            Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgP.setShader(new LinearGradient(0, 0, W, H,
                    Color.parseColor(darkMode ? "#060B18" : "#EEF2FF"),
                    Color.parseColor(darkMode ? "#111C38" : "#F8FAFC"),
                    Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, bgP);

            // Subtle ambient glow circles
            Paint glowP = new Paint(Paint.ANTI_ALIAS_FLAG);
            glowP.setColor(darkMode ? Color.argb(38, 59, 130, 246) : Color.argb(46, 99, 102, 241));
            c.drawCircle(W * 0.86f, 220f, 260f, glowP);
            glowP.setColor(darkMode ? Color.argb(28, 139, 92, 246) : Color.argb(36, 56, 189, 248));
            c.drawCircle(W * 0.14f, H * 0.88f, 300f, glowP);

            // Lockscreen clock breathing margin at top, then sleek title banner
            float padX = 36f;
            float topY = 230f;

            Paint titleP = new Paint(Paint.ANTI_ALIAS_FLAG);
            titleP.setColor(Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A"));
            titleP.setTextSize(50f);
            titleP.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText("⚡ 我的每週課表", padX + 8f, topY, titleP);

            Paint subP = new Paint(Paint.ANTI_ALIAS_FLAG);
            subP.setColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
            subP.setTextSize(26f);
            String stamp = new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(new Date());
            c.drawText("週一 ～ 週五  •  HYJ 刷題專屬鎖屏課表  •  " + stamp, padX + 10f, topY + 42f, subP);

            // Grid outer container
            float gridTop = topY + 78f;
            float gridBottom = H - 140f;
            RectF gridCard = new RectF(padX, gridTop, W - padX, gridBottom);
            Paint cardP = new Paint(Paint.ANTI_ALIAS_FLAG);
            cardP.setColor(Color.parseColor(darkMode ? "#0F172A" : "#FFFFFF"));
            c.drawRoundRect(gridCard, 32f, 32f, cardP);
            Paint borderP = new Paint(Paint.ANTI_ALIAS_FLAG);
            borderP.setStyle(Paint.Style.STROKE);
            borderP.setStrokeWidth(2.5f);
            borderP.setColor(Color.parseColor(darkMode ? "#1E293B" : "#CBD5E1"));
            c.drawRoundRect(gridCard, 32f, 32f, borderP);

            float innerPad = 18f;
            float leftColW = 86f;
            float headH = 68f;
            float innerLeft = gridCard.left + innerPad;
            float innerRight = gridCard.right - innerPad;
            float innerTop = gridCard.top + innerPad;
            float innerBot = gridCard.bottom - innerPad;

            float colGap = 10f;
            float rowGap = 10f;
            float lunchGap = 28f;
            float dayColW = (innerRight - innerLeft - leftColW - colGap * 5f) / 5f;
            float rowH = (innerBot - innerTop - headH - lunchGap - rowGap * 7f) / 8f;

            // Weekday headers
            String[] days = {"週一", "週二", "週三", "週四", "週五"};
            Paint headFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            headFill.setColor(Color.parseColor(darkMode ? "#1E293B" : "#EFF6FF"));
            Paint headText = new Paint(Paint.ANTI_ALIAS_FLAG);
            headText.setColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));
            headText.setTextSize(28f);
            headText.setTypeface(Typeface.DEFAULT_BOLD);
            headText.setTextAlign(Paint.Align.CENTER);

            for (int d = 0; d < 5; d++) {
                float x = innerLeft + leftColW + colGap + d * (dayColW + colGap);
                RectF hr = new RectF(x, innerTop, x + dayColW, innerTop + headH - 10f);
                c.drawRoundRect(hr, 16f, 16f, headFill);
                c.drawText(days[d], hr.centerX(), hr.centerY() + 10f, headText);
            }

            // Index slots by (weekday, period)
            Map<String, StudyHubStore.ClassSlotItem> gridMap = new HashMap<>();
            Map<String, Integer> subjectColorIndex = new HashMap<>();
            int nextColorIdx = 0;
            for (StudyHubStore.ClassSlotItem s : slots) {
                gridMap.put(s.weekday + "_" + s.period, s);
                String key = s.subject != null ? s.subject.trim() : "";
                if (!key.isEmpty() && !subjectColorIndex.containsKey(key)) {
                    subjectColorIndex.put(key, nextColorIdx++);
                }
            }

            // Draw rows 1..8
            Paint periodNumP = new Paint(Paint.ANTI_ALIAS_FLAG);
            periodNumP.setColor(Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A"));
            periodNumP.setTextSize(28f);
            periodNumP.setTypeface(Typeface.DEFAULT_BOLD);
            periodNumP.setTextAlign(Paint.Align.CENTER);

            Paint periodTimeP = new Paint(Paint.ANTI_ALIAS_FLAG);
            periodTimeP.setColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
            periodTimeP.setTextSize(19f);
            periodTimeP.setTextAlign(Paint.Align.CENTER);

            Paint emptyCellP = new Paint(Paint.ANTI_ALIAS_FLAG);
            emptyCellP.setColor(Color.parseColor(darkMode ? "#131C31" : "#F8FAFC"));

            Paint slotFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            Paint slotStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            slotStroke.setStyle(Paint.Style.STROKE);
            slotStroke.setStrokeWidth(2f);

            Paint subjP = new Paint(Paint.ANTI_ALIAS_FLAG);
            subjP.setTypeface(Typeface.DEFAULT_BOLD);
            subjP.setTextAlign(Paint.Align.CENTER);

            Paint roomP = new Paint(Paint.ANTI_ALIAS_FLAG);
            roomP.setTextSize(19f);
            roomP.setTextAlign(Paint.Align.CENTER);

            String[][] palette = darkMode ? SUBJECT_PALETTE_DARK : SUBJECT_PALETTE_LIGHT;

            for (int p = 1; p <= 8; p++) {
                float y = innerTop + headH + (p - 1) * (rowH + rowGap) + (p >= 5 ? lunchGap : 0f);
                if (p == 5) {
                    // Lunch divider
                    Paint lunchP = new Paint(Paint.ANTI_ALIAS_FLAG);
                    lunchP.setColor(Color.parseColor(darkMode ? "#64748B" : "#94A3B8"));
                    lunchP.setTextSize(20f);
                    lunchP.setTextAlign(Paint.Align.CENTER);
                    c.drawText("────────  🍱 午休時間  ────────", gridCard.centerX(), y - 8f, lunchP);
                }

                // Period label on left
                float lcX = innerLeft + leftColW / 2f;
                c.drawText(String.valueOf(p), lcX, y + rowH * 0.44f, periodNumP);
                c.drawText(PERIOD_TIMES[p - 1], lcX, y + rowH * 0.74f, periodTimeP);

                for (int wd = 1; wd <= 5; wd++) {
                    float x = innerLeft + leftColW + colGap + (wd - 1) * (dayColW + colGap);
                    RectF cell = new RectF(x, y, x + dayColW, y + rowH);
                    StudyHubStore.ClassSlotItem slot = gridMap.get(wd + "_" + p);
                    if (slot == null || slot.subject == null || slot.subject.trim().isEmpty()) {
                        c.drawRoundRect(cell, 16f, 16f, emptyCellP);
                        continue;
                    }
                    int ci = subjectColorIndex.containsKey(slot.subject.trim())
                            ? subjectColorIndex.get(slot.subject.trim()) : 0;
                    String[] pal = palette[ci % palette.length];
                    slotFill.setColor(Color.parseColor(pal[0]));
                    slotStroke.setColor(Color.parseColor(pal[1]));
                    int textColor = Color.parseColor(pal[2]);

                    c.drawRoundRect(cell, 16f, 16f, slotFill);
                    c.drawRoundRect(cell, 16f, 16f, slotStroke);

                    String subj = slot.subject.trim();
                    String room = slot.roomOrNote != null ? slot.roomOrNote.trim() : "";
                    boolean hasRoom = !room.isEmpty();

                    // Wrap subject up to 2 lines cleanly inside dayColW
                    subjP.setColor(textColor);
                    subjP.setTextSize(subj.length() <= 4 ? 27f : (subj.length() <= 6 ? 24f : 21f));
                    if (subj.length() <= 5) {
                        float baseY = hasRoom ? (cell.centerY() - 6f) : (cell.centerY() + 9f);
                        c.drawText(subj, cell.centerX(), baseY, subjP);
                    } else {
                        int split = Math.min(5, (subj.length() + 1) / 2);
                        String l1 = subj.substring(0, split);
                        String l2 = subj.substring(split);
                        if (l2.length() > 6) l2 = l2.substring(0, 5) + "…";
                        float topLineY = hasRoom ? (cell.centerY() - 16f) : (cell.centerY() - 4f);
                        c.drawText(l1, cell.centerX(), topLineY, subjP);
                        c.drawText(l2, cell.centerX(), topLineY + 29f, subjP);
                    }
                    if (hasRoom) {
                        if (room.length() > 7) room = room.substring(0, 6) + "…";
                        roomP.setColor(Color.argb(200, Color.red(textColor), Color.green(textColor), Color.blue(textColor)));
                        c.drawText(room, cell.centerX(), cell.bottom - 18f, roomP);
                    }
                }
            }

            Paint footP = new Paint(Paint.ANTI_ALIAS_FLAG);
            footP.setColor(Color.parseColor(darkMode ? "#64748B" : "#94A3B8"));
            footP.setTextSize(24f);
            footP.setTextAlign(Paint.Align.CENTER);
            c.drawText("⚡ HYJ 刷題 Android App  •  長按設為鎖屏桌布隨時看課表", W / 2f, H - 64f, footP);

            ByteArrayOutputStream baos = new ByteArrayOutputStream(160 * 1024);
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) return null;
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
    }

    private static byte[] renderExamSchedulePng(
            List<StudyHubStore.ExamSessionItem> sessions, boolean darkMode) {
        final int W = 1080;
        final int pad = 42;
        int shown = Math.min(sessions.size(), 18);
        int headerH = 172;
        int rowH = 128;
        int gap = 18;
        int footerH = 84;
        int H = Math.max(960, pad + headerH + shown * (rowH + gap) + footerH + pad);
        Bitmap bmp = null;
        try {
            bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);

            Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgP.setShader(new LinearGradient(0, 0, W, H,
                    Color.parseColor(darkMode ? "#070D1B" : "#EEF2FF"),
                    Color.parseColor(darkMode ? "#111C38" : "#F8FAFC"),
                    Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, bgP);

            RectF headRect = new RectF(pad, pad, W - pad, pad + headerH - 22);
            Paint headP = new Paint(Paint.ANTI_ALIAS_FLAG);
            headP.setShader(new LinearGradient(headRect.left, headRect.top, headRect.right, headRect.bottom,
                    Color.parseColor("#0F172A"), Color.parseColor("#2563EB"), Shader.TileMode.CLAMP));
            c.drawRoundRect(headRect, 28f, 28f, headP);

            Paint hTitle = new Paint(Paint.ANTI_ALIAS_FLAG);
            hTitle.setColor(Color.WHITE);
            hTitle.setTextSize(44f);
            hTitle.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText("📝 段考考程衝刺表", headRect.left + 32, headRect.top + 68, hTitle);

            Paint hSub = new Paint(Paint.ANTI_ALIAS_FLAG);
            hSub.setColor(Color.parseColor("#BFDBFE"));
            hSub.setTextSize(25f);
            String countLabel = (shown < sessions.size())
                    ? ("顯示前 " + shown + " / 共 " + sessions.size() + " 節考試  •  HYJ 刷題考前指揮中心")
                    : ("共 " + sessions.size() + " 節考試  •  HYJ 刷題考前指揮中心");
            c.drawText(countLabel, headRect.left + 32, headRect.top + 112, hSub);

            Paint cardBg = new Paint(Paint.ANTI_ALIAS_FLAG);
            cardBg.setColor(Color.parseColor(darkMode ? "#131B2E" : "#FFFFFF"));
            Paint cardStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            cardStroke.setStyle(Paint.Style.STROKE);
            cardStroke.setStrokeWidth(2f);
            cardStroke.setColor(Color.parseColor(darkMode ? "#26334D" : "#CBD5E1"));

            Paint metaP = new Paint(Paint.ANTI_ALIAS_FLAG);
            metaP.setColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));
            metaP.setTextSize(23f);
            metaP.setTypeface(Typeface.DEFAULT_BOLD);

            Paint subjP = new Paint(Paint.ANTI_ALIAS_FLAG);
            subjP.setColor(Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A"));
            subjP.setTextSize(34f);
            subjP.setTypeface(Typeface.DEFAULT_BOLD);

            Paint scopeP = new Paint(Paint.ANTI_ALIAS_FLAG);
            scopeP.setColor(Color.parseColor(darkMode ? "#CBD5E1" : "#475569"));
            scopeP.setTextSize(23f);

            float y = pad + headerH;
            for (int i = 0; i < shown; i++) {
                StudyHubStore.ExamSessionItem s = sessions.get(i);
                RectF r = new RectF(pad, y, W - pad, y + rowH);
                c.drawRoundRect(r, 22f, 22f, cardBg);
                c.drawRoundRect(r, 22f, 22f, cardStroke);

                c.drawText("📅 " + s.dateLabel + "  •  " + s.periodLabel + "  (" + s.formatTimeRange() + ")",
                        r.left + 26, r.top + 38, metaP);
                String subjText = s.subject != null ? s.subject.trim() : "";
                float maxSubjW = r.width() - 52f;
                if (subjP.measureText(subjText) > maxSubjW) {
                    while (subjText.length() > 2 && subjP.measureText(subjText + "…") > maxSubjW) {
                        subjText = subjText.substring(0, subjText.length() - 1);
                    }
                    subjText = subjText + "…";
                }
                c.drawText(subjText, r.left + 26, r.top + 82, subjP);
                String sc = s.scope != null ? DiscordMarkdown.strip(s.scope.trim()).replace('\n', ' ') : "";
                if (!sc.isEmpty()) {
                    if (sc.length() > 36) sc = sc.substring(0, 35) + "…";
                    c.drawText("📖 " + sc, r.left + 26, r.top + 114, scopeP);
                }
                y += rowH + gap;
            }

            Paint footP = new Paint(Paint.ANTI_ALIAS_FLAG);
            footP.setColor(Color.parseColor(darkMode ? "#64748B" : "#94A3B8"));
            footP.setTextSize(23f);
            footP.setTextAlign(Paint.Align.CENTER);
            c.drawText("⚡ HYJ 刷題 Android App  •  預祝段考歐趴！", W / 2f, H - pad - 10f, footP);

            ByteArrayOutputStream baos = new ByteArrayOutputStream(140 * 1024);
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) return null;
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
    }
}

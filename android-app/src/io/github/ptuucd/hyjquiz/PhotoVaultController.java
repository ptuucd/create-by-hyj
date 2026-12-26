package io.github.ptuucd.hyjquiz;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.graphics.Insets;
import android.os.Build;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Modular controller for StudyHub Tab 5 (重點圖庫 / Photo Notes Vault) plus shared EXIF-aware
 * bitmap downsampling, thumbnail caching, and safe vault image storage utilities.
 */
final class PhotoVaultController {

    private static final AtomicInteger FILE_SEQ = new AtomicInteger(0);

    private final StudyHubActivity host;
    private String selectedPhotoSubject = "全部";

    PhotoVaultController(StudyHubActivity host) {
        this.host = host;
    }

    void renderPhotosTab() {
        HorizontalScrollView fScroll = new HorizontalScrollView(host);
        fScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout fRow = new LinearLayout(host);
        fRow.setOrientation(LinearLayout.HORIZONTAL);

        List<String> filterOpts = new ArrayList<>();
        filterOpts.add("全部");
        for (String s : StudyHubStore.SUBJECT_PRESETS) filterOpts.add(s);

        for (int i = 0; i < filterOpts.size(); i++) {
            final String subj = filterOpts.get(i);
            TextView chip = host.createSelectableChip(subj, subj.equals(selectedPhotoSubject));
            chip.setOnClickListener(v -> {
                selectedPhotoSubject = subj;
                host.renderActiveTab();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < filterOpts.size() - 1) lp.rightMargin = host.dp(6);
            fRow.addView(chip, lp);
        }
        fScroll.addView(fRow);
        host.contentContainer.addView(fScroll, host.createMarginLp(0, 0, 0, host.dp(12)));

        List<StudyHubStore.PhotoNoteItem> all = StudyHubStore.loadPhotos(host);
        List<StudyHubStore.PhotoNoteItem> visible = new ArrayList<>();
        for (StudyHubStore.PhotoNoteItem p : all) {
            if ("全部".equals(selectedPhotoSubject) || selectedPhotoSubject.equals(p.subject)) {
                visible.add(p);
            }
        }

        if (visible.isEmpty()) {
            host.contentContainer.addView(host.createEmptyStateCard(
                    "📷",
                    all.isEmpty() ? "重點圖庫還是空的" : "「" + selectedPhotoSubject + "」目前沒有重點照片",
                    "匯入老師黑板抄寫、實習電路圖或錯題截圖，依科目分好資料夾，點擊即可雙指縮放看清每個字（無須相簿權限）！",
                    "＋ 從相簿匯入照片",
                    v -> launchPhotoPicker()
            ));
            return;
        }

        for (int i = 0; i < visible.size(); i += 2) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);

            row.addView(createPhotoCard(visible.get(i)),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(host.createSpacer(host.dp(10), 1));
            if (i + 1 < visible.size()) {
                row.addView(createPhotoCard(visible.get(i + 1)),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                row.addView(new View(host),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            host.contentContainer.addView(row, host.createMarginLp(0, 0, 0, host.dp(10)));
        }
    }

    private LinearLayout createPhotoCard(StudyHubStore.PhotoNoteItem item) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(host.cardBgColor());
        cBg.setCornerRadius(host.dp(16));
        cBg.setStroke(host.dp(1), host.borderColor());
        card.setBackground(cBg);
        card.setClipToOutline(true);
        card.setOnClickListener(v -> showPhotoZoomViewer(item));

        ImageView thumb = new ImageView(host);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(Color.parseColor(host.darkMode ? "#1E293B" : "#E2E8F0"));
        bindThumbnailAsync(thumb, item.fileName);
        card.addView(thumb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(138)));

        LinearLayout meta = new LinearLayout(host);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(host.dp(10), host.dp(9), host.dp(10), host.dp(10));

        TextView subjTv = new TextView(host);
        subjTv.setText(item.subject);
        subjTv.setTextColor(Color.parseColor(host.darkMode ? "#93C5FD" : "#1D4ED8"));
        subjTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        subjTv.setTypeface(Typeface.DEFAULT_BOLD);
        meta.addView(subjTv);

        TextView titleTv = new TextView(host);
        titleTv.setText(DiscordMarkdown.render(item.title));
        titleTv.setTextColor(host.textPrimary());
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setMaxLines(1);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(titleTv, host.createMarginLp(0, host.dp(2), 0, 0));

        if (item.memo != null && !item.memo.trim().isEmpty()) {
            TextView memoTv = new TextView(host);
            memoTv.setText(DiscordMarkdown.render(item.memo.trim()));
            memoTv.setTextColor(host.textSecondary());
            memoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            memoTv.setMaxLines(1);
            memoTv.setEllipsize(TextUtils.TruncateAt.END);
            meta.addView(memoTv, host.createMarginLp(0, host.dp(2), 0, 0));
        }

        card.addView(meta);
        return card;
    }

    void launchPhotoPicker() {
        try {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            host.startActivityForResult(Intent.createChooser(pick, "選擇黑板或錯題照片"), StudyHubActivity.REQ_PICK_PHOTO);
        } catch (Throwable t) {
            Toast.makeText(host, "無法開啟相簿選擇器", Toast.LENGTH_SHORT).show();
        }
    }

    void showImportPhotoSheet(Uri sourceUri) {
        Dialog sheet = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();
        root.addView(host.createSheetTitle("📷 歸檔重點照片"));

        ImageView preview = new ImageView(host);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable pvBg = new GradientDrawable();
        pvBg.setColor(Color.parseColor(host.darkMode ? "#1E293B" : "#E2E8F0"));
        pvBg.setCornerRadius(host.dp(12));
        preview.setBackground(pvBg);
        preview.setClipToOutline(true);
        root.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, host.dp(140)));

        final Bitmap[] transientBmp = {null};
        new Thread(() -> {
            Bitmap previewBmp = decodeDownsampledFromUri(host, sourceUri, 480);
            host.runOnUiThread(() -> {
                if (!host.isFinishing() && !host.isDestroyed() && previewBmp != null && sheet.isShowing()) {
                    transientBmp[0] = previewBmp;
                    preview.setImageBitmap(previewBmp);
                } else if (previewBmp != null && !previewBmp.isRecycled()) {
                    previewBmp.recycle();
                }
            });
        }).start();
        sheet.setOnDismissListener(d -> {
            preview.setImageBitmap(null);
            if (transientBmp[0] != null && !transientBmp[0].isRecycled()) {
                transientBmp[0].recycle();
                transientBmp[0] = null;
            }
        });

        final String[] pickedSubject = {
                "全部".equals(selectedPhotoSubject) ? StudyHubStore.SUBJECT_PRESETS[0] : selectedPhotoSubject
        };

        root.addView(host.createFieldLabel("科目資料夾"), host.createMarginLp(0, host.dp(10), 0, 0));
        root.addView(host.createSubjectSelectorScroll(pickedSubject, null), host.createMarginLp(0, host.dp(4), 0, host.dp(10)));

        root.addView(host.createFieldLabel("照片標題"));
        EditText titleEt = host.createStyledInput("例如：卡諾圖化簡黑板筆記", "");
        root.addView(titleEt, host.createMarginLp(0, host.dp(4), 0, host.dp(10)));

        root.addView(host.createFieldLabel("備註（選填，支援 Discord 語法）"));
        EditText memoEt = host.createStyledInput("例如：這題必考！**注意輸出反相**", "");
        memoEt.setSingleLine(false);
        memoEt.setMinLines(2);
        memoEt.setMaxLines(5);
        memoEt.setGravity(Gravity.TOP | Gravity.START);
        memoEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        root.addView(DiscordMarkdownToolbar.wrapEditorWithToolbar(host, memoEt, host.darkMode),
                host.createMarginLp(0, host.dp(4), 0, host.dp(14)));

        final boolean[] saving = {false};
        root.addView(host.createSheetButtonRow(sheet, "儲存到重點圖庫", () -> {
            if (saving[0]) return;
            saving[0] = true;
            String title = titleEt.getText().toString().trim();
            if (title.isEmpty()) title = pickedSubject[0] + " 重點照片";
            final String finalTitle = title;
            final String finalSubject = pickedSubject[0];
            final String finalMemo = memoEt.getText().toString().trim();
            final Context appCtx = host.getApplicationContext();

            Toast.makeText(host, "📷 正在壓縮歸檔照片...", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String savedFile = saveDownsampledPhotoToVault(appCtx, sourceUri, "photo_");
                List<GamificationManager.BadgeDef> unlockedBadges = null;
                FunArcadeManager.BossAttackResult bossHit = null;
                if (savedFile != null) {
                    StudyHubStore.PhotoNoteItem item = new StudyHubStore.PhotoNoteItem();
                    item.title = finalTitle;
                    item.subject = finalSubject;
                    item.memo = finalMemo;
                    item.fileName = savedFile;
                    StudyHubStore.savePhoto(appCtx, item);
                    EEPetManager.rewardStudyMilestone(appCtx, 10, 5);
                    FunArcadeManager.addCoins(appCtx, 6);
                    bossHit = FunArcadeManager.dealMilestoneBossDamage(appCtx, 15);
                    unlockedBadges = GamificationManager.recordMistakeCaptured(appCtx);
                    HYJHomeWidgetProvider.requestUpdate(appCtx);
                }
                final List<GamificationManager.BadgeDef> finalBadges = unlockedBadges;
                final FunArcadeManager.BossAttackResult finalBossHit = bossHit;
                host.runOnUiThread(() -> {
                    saving[0] = false;
                    if (host.isFinishing() || host.isDestroyed()) return;
                    if (savedFile == null) {
                        Toast.makeText(host, "讀取照片失敗，請重新選擇圖片", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (sheet.isShowing()) sheet.dismiss();
                    host.renderActiveTab();
                    if (finalBossHit != null && finalBossHit.defeated) {
                        SoundFxManager.playLevelUp(host);
                        Toast.makeText(host, "📷 已儲存照片！" + finalBossHit.summaryText,
                                Toast.LENGTH_LONG).show();
                    } else if (finalBadges != null && !finalBadges.isEmpty()) {
                        GamificationManager.BadgeDef b = finalBadges.get(0);
                        Toast.makeText(host, "📷 已儲存重點照片並解鎖成就「" + b.icon + " " + b.name + "」！",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(host, "📷 已儲存重點照片！+6 電能幣・魔王 -15 HP ⚡", Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        }));
        host.finishBottomSheet(sheet, root);
    }

    void showPhotoZoomViewer(StudyHubStore.PhotoNoteItem item) {
        if (host.isFinishing() || host.isDestroyed() || item == null) return;
        Dialog dlg = new Dialog(host, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout frame = new FrameLayout(host);
        frame.setBackgroundColor(Color.parseColor("#050814"));

        ZoomableImageView zoomView = new ZoomableImageView(host);
        frame.addView(zoomView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView errorTv = new TextView(host);
        errorTv.setText("⚠️ 找不到圖片檔案或檔案已損毀");
        errorTv.setTextColor(Color.parseColor("#94A3B8"));
        errorTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        errorTv.setGravity(Gravity.CENTER);
        errorTv.setVisibility(View.GONE);
        frame.addView(errorTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        final Bitmap[] fullHolder = {null};
        File file = StudyHubStore.resolvePhotoFile(host, item.fileName);
        if (file != null && file.exists()) {
            new Thread(() -> {
                Bitmap full = decodeDownsampledFromFile(file, 1600);
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed() || !dlg.isShowing()) {
                        if (full != null && !full.isRecycled()) full.recycle();
                        return;
                    }
                    if (full != null) {
                        fullHolder[0] = full;
                        zoomView.setImageBitmap(full);
                    } else {
                        errorTv.setVisibility(View.VISIBLE);
                    }
                });
            }).start();
        } else {
            errorTv.setVisibility(View.VISIBLE);
        }

        LinearLayout topBar = new LinearLayout(host);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.argb(185, 11, 19, 43));
        topBar.setPadding(host.dp(14), host.dp(44), host.dp(14), host.dp(12));

        Button closeBtn = host.createFrostedButton("✕ 關閉");
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        topBar.addView(closeBtn);

        TextView subjTv = new TextView(host);
        subjTv.setText(item.subject);
        subjTv.setTextColor(Color.parseColor("#FEF08A"));
        subjTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subjTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sLp.leftMargin = host.dp(12);
        topBar.addView(subjTv, sLp);

        Button editBtn = host.createFrostedButton("✏️ 編輯");
        editBtn.setOnClickListener(v -> {
            dlg.dismiss();
            showEditPhotoMetaSheet(item);
        });
        topBar.addView(editBtn);

        Button delBtn = host.createFrostedButton("🗑️");
        delBtn.setOnClickListener(v -> host.showConfirmDeleteSheet(
                "刪除重點照片",
                "確定要永久刪除「" + DiscordMarkdown.strip(item.title) + "」嗎？",
                () -> {
                    dlg.dismiss();
                    if (host.thumbCache != null && item.fileName != null) {
                        host.thumbCache.remove(item.fileName);
                    }
                    StudyHubStore.deletePhoto(host, item.id);
                    host.renderActiveTab();
                }));
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.leftMargin = host.dp(8);
        topBar.addView(delBtn, dlLp);

        frame.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        LinearLayout botBar = new LinearLayout(host);
        botBar.setOrientation(LinearLayout.VERTICAL);
        botBar.setBackgroundColor(Color.argb(195, 11, 19, 43));
        botBar.setPadding(host.dp(18), host.dp(12), host.dp(18), host.dp(32));

        TextView titleTv = new TextView(host);
        titleTv.setText(DiscordMarkdown.render(item.title));
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        botBar.addView(titleTv);

        if (item.memo != null && !item.memo.trim().isEmpty()) {
            TextView memoTv = new TextView(host);
            memoTv.setText(DiscordMarkdown.render(item.memo.trim()));
            memoTv.setTextColor(Color.parseColor("#CBD5E1"));
            memoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            botBar.addView(memoTv, host.createMarginLp(0, host.dp(3), 0, 0));
        }

        TextView hintTv = new TextView(host);
        hintTv.setText("🔍 支援雙指縮放、拖曳平移，雙擊圖片可快速放大／還原");
        hintTv.setTextColor(Color.parseColor("#93C5FD"));
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        botBar.addView(hintTv, host.createMarginLp(0, host.dp(6), 0, 0));

        frame.addView(botBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        applyZoomViewerInsets(host, frame, topBar, botBar);
        dlg.setContentView(frame);
        dlg.setOnDismissListener(d -> {
            zoomView.setImageBitmap(null);
            if (fullHolder[0] != null && !fullHolder[0].isRecycled()) {
                fullHolder[0].recycle();
                fullHolder[0] = null;
            }
        });
        host.trackDialog(dlg);
        dlg.show();
    }

    private void showEditPhotoMetaSheet(StudyHubStore.PhotoNoteItem item) {
        Dialog sheet = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();
        root.addView(host.createSheetTitle("✏️ 編輯照片資訊"));

        final String[] pickedSubject = {item.subject};
        root.addView(host.createFieldLabel("科目資料夾"));
        root.addView(host.createSubjectSelectorScroll(pickedSubject, null), host.createMarginLp(0, host.dp(4), 0, host.dp(10)));

        root.addView(host.createFieldLabel("照片標題"));
        EditText titleEt = host.createStyledInput("輸入標題", item.title);
        root.addView(titleEt, host.createMarginLp(0, host.dp(4), 0, host.dp(10)));

        root.addView(host.createFieldLabel("備註（支援 Discord 語法）"));
        EditText memoEt = host.createStyledInput("輸入備註", item.memo);
        memoEt.setSingleLine(false);
        memoEt.setMinLines(2);
        memoEt.setMaxLines(5);
        memoEt.setGravity(Gravity.TOP | Gravity.START);
        memoEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        root.addView(DiscordMarkdownToolbar.wrapEditorWithToolbar(host, memoEt, host.darkMode),
                host.createMarginLp(0, host.dp(4), 0, host.dp(14)));

        root.addView(host.createSheetButtonRow(sheet, "更新資訊", () -> {
            String t = titleEt.getText().toString().trim();
            if (!t.isEmpty()) item.title = t;
            item.subject = pickedSubject[0];
            item.memo = memoEt.getText().toString().trim();
            StudyHubStore.savePhoto(host, item);
            sheet.dismiss();
            host.renderActiveTab();
        }));
        host.finishBottomSheet(sheet, root);
    }

    /** Edge-to-edge WindowInsets for fullscreen zoom viewers (cutout + 3-button nav safe on API 24-35). */
    static void applyZoomViewerInsets(StudyHubActivity host, View frame, View topBar, View botBar) {
        if (Build.VERSION.SDK_INT >= 30) {
            Api30ZoomInsets.attach(host, frame, topBar, botBar);
        } else {
            frame.setOnApplyWindowInsetsListener((v, insets) -> {
                @SuppressWarnings("deprecation") int top = Math.max(host.dp(24), insets.getSystemWindowInsetTop());
                @SuppressWarnings("deprecation") int bot = Math.max(host.dp(18), insets.getSystemWindowInsetBottom());
                @SuppressWarnings("deprecation") int left = insets.getSystemWindowInsetLeft();
                @SuppressWarnings("deprecation") int right = insets.getSystemWindowInsetRight();
                topBar.setPadding(host.dp(14) + left, top + host.dp(10), host.dp(14) + right, host.dp(12));
                botBar.setPadding(host.dp(18) + left, host.dp(12), host.dp(18) + right, bot + host.dp(14));
                return insets;
            });
        }
    }

    private static final class Api30ZoomInsets {
        static void attach(StudyHubActivity host, View frame, View topBar, View botBar) {
            frame.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int top = Math.max(host.dp(24), bars.top);
                int bot = Math.max(host.dp(18), bars.bottom);
                topBar.setPadding(host.dp(14) + bars.left, top + host.dp(10), host.dp(14) + bars.right, host.dp(12));
                botBar.setPadding(host.dp(18) + bars.left, host.dp(12), host.dp(18) + bars.right, bot + host.dp(14));
                return insets;
            });
        }
    }

    // ==================== Shared Thumbnail & EXIF-aware Image Helpers ====================

    void bindThumbnailAsync(ImageView view, String fileName) {
        if (view == null || fileName == null || fileName.isEmpty()) return;
        view.setTag(fileName);
        Bitmap cached = host.thumbCache != null ? host.thumbCache.get(fileName) : null;
        if (cached != null && !cached.isRecycled()) {
            view.setImageBitmap(cached);
        } else if (host.thumbExecutor != null && !host.thumbExecutor.isShutdown()) {
            final Context appCtx = host.getApplicationContext();
            try {
                host.thumbExecutor.execute(() -> {
                    Bitmap decoded = loadThumbnailOffThread(appCtx, fileName);
                    if (decoded != null) {
                        host.runOnUiThread(() -> {
                            if (!host.isFinishing() && !host.isDestroyed()
                                    && fileName.equals(view.getTag())
                                    && !decoded.isRecycled()) {
                                view.setImageBitmap(decoded);
                            }
                        });
                    }
                });
            } catch (Throwable ignored) {
            }
        }
    }

    Bitmap loadThumbnailOffThread(Context appCtx, String fileName) {
        if (appCtx == null || fileName == null || fileName.isEmpty()) return null;
        Bitmap cached = host.thumbCache != null ? host.thumbCache.get(fileName) : null;
        if (cached != null && !cached.isRecycled()) return cached;

        File f = StudyHubStore.resolvePhotoFile(appCtx, fileName);
        if (f == null || !f.exists()) return null;
        Bitmap bmp = decodeDownsampledFromFile(f, 420);
        if (bmp != null && host.thumbCache != null) {
            host.thumbCache.put(fileName, bmp);
        }
        return bmp;
    }

    static String saveDownsampledPhotoToVault(Context appCtx, Uri uri, String prefix) {
        Bitmap bmp = null;
        FileOutputStream fos = null;
        File outFile = null;
        boolean ok = false;
        try {
            bmp = decodeDownsampledFromUri(appCtx, uri, 1600);
            if (bmp == null) return null;
            String safePrefix = (prefix != null && !prefix.isEmpty()) ? prefix : "photo_";
            String fileName = safePrefix + System.currentTimeMillis() + "_" + (FILE_SEQ.incrementAndGet() & 0xFFFF) + ".jpg";
            outFile = new File(StudyHubStore.getPhotosDir(appCtx), fileName);
            fos = new FileOutputStream(outFile);
            ok = bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos);
            fos.flush();
            return (ok && outFile.exists() && outFile.length() > 0L) ? fileName : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                if (fos != null) fos.close();
            } catch (Throwable ignored) {
            }
            if ((!ok || (outFile != null && outFile.length() <= 0L)) && outFile != null && outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    /** Copies an existing Photo Vault image into an isolated note_*.jpg attachment so deleting either never breaks the other. */
    static String copyVaultPhotoToNoteAttachment(Context appCtx, String vaultFileName) {
        File src = StudyHubStore.resolvePhotoFile(appCtx, vaultFileName);
        if (src == null || !src.exists() || src.length() <= 0L) return null;
        String destName = "note_" + System.currentTimeMillis() + "_" + (FILE_SEQ.incrementAndGet() & 0xFFFF) + ".jpg";
        File dst = new File(StudyHubStore.getPhotosDir(appCtx), destName);
        FileInputStream fis = null;
        FileOutputStream fos = null;
        boolean ok = false;
        try {
            fis = new FileInputStream(src);
            fos = new FileOutputStream(dst);
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = fis.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
            fos.flush();
            ok = dst.exists() && dst.length() > 0L;
            return ok ? destName : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { if (fis != null) fis.close(); } catch (Throwable ignored) {}
            try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
            if (!ok && dst.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dst.delete();
            }
        }
    }

    static Bitmap decodeDownsampledFromUri(Context ctx, Uri uri, int maxDim) {
        if (ctx == null || uri == null) return null;
        InputStream exifStream = null;
        InputStream boundsStream = null;
        InputStream decodeStream = null;
        try {
            int exifOrientation = ExifInterface.ORIENTATION_NORMAL;
            try {
                exifStream = ctx.getContentResolver().openInputStream(uri);
                if (exifStream != null) {
                    ExifInterface exif = new ExifInterface(exifStream);
                    exifOrientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                }
            } catch (Throwable ignored) {
            } finally {
                try { if (exifStream != null) exifStream.close(); } catch (Throwable ignored) {}
                exifStream = null;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            boundsStream = ctx.getContentResolver().openInputStream(uri);
            if (boundsStream == null) return null;
            BitmapFactory.decodeStream(boundsStream, null, opts);
            boundsStream.close();
            boundsStream = null;

            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
            opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, maxDim);
            opts.inJustDecodeBounds = false;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;

            decodeStream = ctx.getContentResolver().openInputStream(uri);
            if (decodeStream == null) return null;
            Bitmap decoded = BitmapFactory.decodeStream(decodeStream, null, opts);
            Bitmap scaled = scaleDownIfNeeded(decoded, maxDim);
            return applyExifOrientation(scaled, exifOrientation);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { if (exifStream != null) exifStream.close(); } catch (Throwable ignored) {}
            try { if (boundsStream != null) boundsStream.close(); } catch (Throwable ignored) {}
            try { if (decodeStream != null) decodeStream.close(); } catch (Throwable ignored) {}
        }
    }

    static Bitmap decodeDownsampledFromFile(File file, int maxDim) {
        if (file == null || !file.exists()) return null;
        try {
            int exifOrientation = ExifInterface.ORIENTATION_NORMAL;
            try {
                ExifInterface exif = new ExifInterface(file.getAbsolutePath());
                exifOrientation = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            } catch (Throwable ignored) {
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;

            opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, maxDim);
            opts.inJustDecodeBounds = false;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            Bitmap scaled = scaleDownIfNeeded(decoded, maxDim);
            return applyExifOrientation(scaled, exifOrientation);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static Bitmap applyExifOrientation(Bitmap src, int orientation) {
        if (src == null) return null;
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.postRotate(90f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.postRotate(180f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.postRotate(270f);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.postScale(1f, -1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.postRotate(90f);
                m.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.postRotate(270f);
                m.postScale(-1f, 1f);
                break;
            default:
                return src;
        }
        try {
            Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            if (rotated != src) {
                src.recycle();
            }
            return rotated;
        } catch (Throwable ignored) {
            return src;
        }
    }

    private static int computeSampleSize(int w, int h, int maxDim) {
        int sample = 1;
        while ((w / sample) > maxDim * 2 || (h / sample) > maxDim * 2) {
            sample *= 2;
        }
        return sample;
    }

    private static Bitmap scaleDownIfNeeded(Bitmap src, int maxDim) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        int largest = Math.max(w, h);
        if (largest <= maxDim) return src;
        float ratio = (float) maxDim / largest;
        int nw = Math.max(1, Math.round(w * ratio));
        int nh = Math.max(1, Math.round(h * ratio));
        Bitmap scaled = Bitmap.createScaledBitmap(src, nw, nh, true);
        if (scaled != src) {
            src.recycle();
        }
        return scaled;
    }
}

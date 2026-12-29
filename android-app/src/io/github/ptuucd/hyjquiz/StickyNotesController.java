package io.github.ptuucd.hyjquiz;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Modular controller for StudyHub Tab 4 (考前重點便利貼):
 * - Multi-image attachments (up to 4 per note) via gallery multi-select, direct camera capture,
 *   or picking an existing Photo Vault image (isolated copy).
 * - Discord Markdown formatting toolbar + live preview.
 * - Full-text detail sheet, multi-image pinch-to-zoom pager, and one-tap PNG Study Card sharing.
 */
final class StickyNotesController {

    private interface PendingImageSink {
        void onUrisPicked(List<Uri> uris);
        void onCameraPhotoCaptured();
    }

    /** Represents one attachment slot in the note editor before saving. */
    private static final class DraftAttachment {
        final String existingNoteFile; // already saved in study_photos/note_*.jpg
        final Uri pickedUri;           // newly picked from gallery/SAF
        final File cameraTempFile;     // freshly captured camera file (will be copied on save)
        final String vaultSourceFile;  // picked from Photo Vault (copied to isolated note_*.jpg on save)

        private DraftAttachment(String existingNoteFile, Uri pickedUri, File cameraTempFile, String vaultSourceFile) {
            this.existingNoteFile = existingNoteFile;
            this.pickedUri = pickedUri;
            this.cameraTempFile = cameraTempFile;
            this.vaultSourceFile = vaultSourceFile;
        }

        static DraftAttachment fromExisting(String fn) { return new DraftAttachment(fn, null, null, null); }
        static DraftAttachment fromUri(Uri u) { return new DraftAttachment(null, u, null, null); }
        static DraftAttachment fromCameraFile(File f) { return new DraftAttachment(null, null, f, null); }
        static DraftAttachment fromVaultFile(String fn) { return new DraftAttachment(null, null, null, fn); }
    }

    private final StudyHubActivity host;
    private final PhotoVaultController photoVault;
    private LinearLayout notesListHolder;
    private LinearLayout noteBatchBarHolder;
    private String noteSearchQuery = "";
    private String selectedNoteFilter = "全部";
    private boolean batchMode = false;
    private final Set<Integer> selectedNoteIds = new HashSet<>();
    private PendingImageSink activeImageSink;

    StickyNotesController(StudyHubActivity host, PhotoVaultController photoVault) {
        this.host = host;
        this.photoVault = photoVault;
    }

    void clearTransientViews() {
        notesListHolder = null;
        noteBatchBarHolder = null;
    }

    void exitBatchMode() {
        batchMode = false;
        selectedNoteIds.clear();
    }

    void onDestroy() {
        activeImageSink = null;
        notesListHolder = null;
        noteBatchBarHolder = null;
        selectedNoteIds.clear();
        ApkFileProvider.cleanupAllCameraTempFiles(host);
    }

    void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode != android.app.Activity.RESULT_OK) {
            if (requestCode == StudyHubActivity.REQ_CAPTURE_NOTE_CAMERA) {
                ApkFileProvider.cleanupCameraCaptureFile(host);
            }
            return;
        }
        if (requestCode == StudyHubActivity.REQ_PICK_NOTE_IMAGE && data != null && activeImageSink != null) {
            List<Uri> uris = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i) != null ? clip.getItemAt(i).getUri() : null;
                    if (u != null) uris.add(u);
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (!uris.isEmpty()) {
                activeImageSink.onUrisPicked(uris);
            }
        } else if (requestCode == StudyHubActivity.REQ_CAPTURE_NOTE_CAMERA) {
            if (activeImageSink != null) {
                activeImageSink.onCameraPhotoCaptured();
            } else {
                ApkFileProvider.cleanupCameraCaptureFile(host);
            }
        }
    }

    void renderNotesTab() {
        // Search row + Batch mode toggle
        LinearLayout searchRow = new LinearLayout(host);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText searchEt = host.createStyledInput("🔍 搜尋標題、科目或公式關鍵字...", noteSearchQuery);
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                noteSearchQuery = s != null ? s.toString().trim() : "";
                populateNotesList();
            }
        });
        searchRow.addView(searchEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button batchToggle = host.createSmallChipButton(batchMode ? "完成" : "☑️ 批次", batchMode);
        batchToggle.setOnClickListener(v -> {
            batchMode = !batchMode;
            if (!batchMode) selectedNoteIds.clear();
            host.renderActiveTab();
        });
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btLp.leftMargin = host.dp(8);
        searchRow.addView(batchToggle, btLp);
        host.contentContainer.addView(searchRow, host.createMarginLp(0, 0, 0, host.dp(9)));

        // Subject + smart filter chips
        HorizontalScrollView fScroll = new HorizontalScrollView(host);
        fScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout fRow = new LinearLayout(host);
        fRow.setOrientation(LinearLayout.HORIZONTAL);

        List<String> filterOpts = new ArrayList<>();
        filterOpts.add("全部");
        filterOpts.add("📌 已置頂");
        filterOpts.add("🖼️ 含附圖");
        for (String s : StudyHubStore.SUBJECT_PRESETS) filterOpts.add(s);

        for (int i = 0; i < filterOpts.size(); i++) {
            final String f = filterOpts.get(i);
            TextView chip = host.createSelectableChip(f, f.equals(selectedNoteFilter));
            chip.setOnClickListener(v -> {
                selectedNoteFilter = f;
                host.renderActiveTab();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < filterOpts.size() - 1) lp.rightMargin = host.dp(6);
            fRow.addView(chip, lp);
        }
        fScroll.addView(fRow);
        host.contentContainer.addView(fScroll, host.createMarginLp(0, 0, 0, host.dp(10)));

        // Dynamic batch action bar container
        noteBatchBarHolder = new LinearLayout(host);
        noteBatchBarHolder.setOrientation(LinearLayout.VERTICAL);
        host.contentContainer.addView(noteBatchBarHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        notesListHolder = new LinearLayout(host);
        notesListHolder.setOrientation(LinearLayout.VERTICAL);
        host.contentContainer.addView(notesListHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        populateNotesList();
    }

    void populateNotesList() {
        if (notesListHolder == null) return;
        notesListHolder.removeAllViews();

        List<StudyHubStore.StickyNoteItem> all = StudyHubStore.loadNotes(host);
        String q = noteSearchQuery.toLowerCase(Locale.ROOT);
        List<StudyHubStore.StickyNoteItem> filtered = new ArrayList<>();
        for (StudyHubStore.StickyNoteItem n : all) {
            if ("📌 已置頂".equals(selectedNoteFilter) && !n.pinned) continue;
            if ("🖼️ 含附圖".equals(selectedNoteFilter) && n.getExistingImageFiles(host).isEmpty()) continue;
            if (!"全部".equals(selectedNoteFilter)
                    && !"📌 已置頂".equals(selectedNoteFilter)
                    && !"🖼️ 含附圖".equals(selectedNoteFilter)
                    && !selectedNoteFilter.equals(n.subject)) {
                continue;
            }
            if (q.isEmpty()
                    || (n.title != null && (n.title.toLowerCase(Locale.ROOT).contains(q)
                        || DiscordMarkdown.strip(n.title).toLowerCase(Locale.ROOT).contains(q)))
                    || (n.content != null && (n.content.toLowerCase(Locale.ROOT).contains(q)
                        || DiscordMarkdown.strip(n.content).toLowerCase(Locale.ROOT).contains(q)))
                    || (n.subject != null && n.subject.toLowerCase(Locale.ROOT).contains(q))) {
                filtered.add(n);
            }
        }

        renderNoteBatchBar(filtered);

        if (filtered.isEmpty()) {
            String emptyTitle;
            if (all.isEmpty()) {
                emptyTitle = "還沒有任何考前重點便利貼";
            } else if (!noteSearchQuery.isEmpty()) {
                emptyTitle = "找不到符合「" + noteSearchQuery + "」的便利貼";
            } else {
                emptyTitle = "「" + selectedNoteFilter + "」目前沒有便利貼";
            }
            notesListHolder.addView(host.createEmptyStateCard(
                    "🗒️",
                    emptyTitle,
                    all.isEmpty()
                            ? "把容易忘的公式、腳位表、考前重點記在這裡，支援最多 4 張附圖、直接拍照、Discord 排版、批次整理、分享重點圖卡與瞬搜！"
                            : "切換篩選條件或換個關鍵字試試，或按右下角新增便利貼。",
                    "＋ 新增重點便利貼",
                    v -> showNoteEditor(null)
            ));
            return;
        }

        for (final StudyHubStore.StickyNoteItem note : filtered) {
            final boolean isSelected = batchMode && selectedNoteIds.contains(note.id);
            String[] theme = StudyHubStore.resolveNoteColorTheme(note.colorKey);
            String bgHex = host.darkMode ? theme[5] : theme[2];
            String strokeHex = host.darkMode ? theme[6] : theme[3];
            String accentHex = host.darkMode ? theme[7] : theme[4];

            LinearLayout card = new LinearLayout(host);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(host.dp(15), host.dp(13), host.dp(15), host.dp(12));
            GradientDrawable cBg = new GradientDrawable();
            cBg.setColor(Color.parseColor(bgHex));
            cBg.setCornerRadius(host.dp(16));
            cBg.setStroke(host.dp(isSelected ? 2 : 1),
                    isSelected ? Color.parseColor("#3B82F6") : Color.parseColor(strokeHex));
            card.setBackground(cBg);
            card.setOnClickListener(v -> {
                if (batchMode) {
                    toggleNoteSelection(note.id);
                } else {
                    showNoteDetailSheet(note);
                }
            });
            card.setOnLongClickListener(v -> {
                if (!batchMode) {
                    batchMode = true;
                    selectedNoteIds.clear();
                    selectedNoteIds.add(note.id);
                    host.renderActiveTab();
                } else {
                    toggleNoteSelection(note.id);
                }
                return true;
            });

            LinearLayout headRow = new LinearLayout(host);
            headRow.setOrientation(LinearLayout.HORIZONTAL);
            headRow.setGravity(Gravity.CENTER_VERTICAL);

            if (batchMode) {
                TextView chk = new TextView(host);
                chk.setText(isSelected ? "☑️" : "⬜");
                chk.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                headRow.addView(chk, host.createMarginLp(0, 0, host.dp(8), 0));
            }

            TextView subjPill = new TextView(host);
            subjPill.setText((note.pinned ? "📌 " : "") + note.subject);
            subjPill.setTextColor(Color.parseColor(accentHex));
            subjPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            subjPill.setTypeface(Typeface.DEFAULT_BOLD);
            subjPill.setPadding(host.dp(9), host.dp(3), host.dp(9), host.dp(3));
            GradientDrawable spBg = new GradientDrawable();
            spBg.setColor(Color.parseColor(host.darkMode ? "#0F172A" : "#FFFFFF"));
            spBg.setCornerRadius(host.dp(999));
            subjPill.setBackground(spBg);
            headRow.addView(subjPill);
            headRow.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));

            if (!batchMode) {
                Button pinBtn = host.createSmallChipButton(note.pinned ? "取消置頂" : "📌 置頂", false);
                pinBtn.setOnClickListener(v -> {
                    note.pinned = !note.pinned;
                    StudyHubStore.saveNote(host, note, false);
                    populateNotesList();
                });
                headRow.addView(pinBtn);
            }
            card.addView(headRow);

            if (note.title != null && !note.title.trim().isEmpty()) {
                TextView titleTv = new TextView(host);
                titleTv.setText(DiscordMarkdown.render(note.title.trim()));
                titleTv.setTextColor(host.textPrimary());
                titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                titleTv.setTypeface(Typeface.DEFAULT_BOLD);
                card.addView(titleTv, host.createMarginLp(0, host.dp(8), 0, host.dp(3)));
            }

            if (note.content != null && !note.content.trim().isEmpty()) {
                TextView contentTv = new TextView(host);
                contentTv.setText(DiscordMarkdown.render(note.content));
                contentTv.setTextColor(host.textPrimary());
                contentTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                contentTv.setMaxLines(8);
                contentTv.setEllipsize(TextUtils.TruncateAt.END);
                contentTv.setLineSpacing(host.dp(3), 1f);
                card.addView(contentTv, host.createMarginLp(0, host.dp(3), 0, host.dp(8)));
            }

            List<String> imgs = note.getExistingImageFiles(host);
            if (!imgs.isEmpty()) {
                card.addView(buildNoteImagesPreview(note, imgs, host.dp(152), host.dp(116), null),
                        host.createMarginLp(0, host.dp(4), 0, host.dp(10)));
            }

            if (!batchMode) {
                LinearLayout footRow = new LinearLayout(host);
                footRow.setOrientation(LinearLayout.HORIZONTAL);
                footRow.setGravity(Gravity.END);

                Button shareBtn = host.createSmallChipButton("📤 圖卡", false);
                shareBtn.setOnClickListener(v -> StickyNoteCardExporter.shareNoteCardAsync(host, note, host.darkMode));
                footRow.addView(shareBtn);

                Button copyBtn = host.createSmallChipButton("📋 複製", false);
                copyBtn.setOnClickListener(v -> copyTextToClipboard(
                        (note.title != null && !note.title.isEmpty() ? note.title + "\n" : "") + note.content));
                LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cpLp.leftMargin = host.dp(6);
                footRow.addView(copyBtn, cpLp);

                Button editBtn = host.createSmallChipButton("✏️ 編輯", false);
                editBtn.setOnClickListener(v -> showNoteEditor(note));
                LinearLayout.LayoutParams edLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                edLp.leftMargin = host.dp(6);
                footRow.addView(editBtn, edLp);

                Button delBtn = host.createSmallChipButton("🗑️", true);
                delBtn.setOnClickListener(v -> host.showConfirmDeleteSheet(
                        "刪除便利貼",
                        "確定要刪除這張重點便利貼嗎？" + (!imgs.isEmpty() ? "（" + imgs.size() + " 張附圖也會一併移除）" : ""),
                        () -> {
                            if (host.thumbCache != null) {
                                for (String fn : note.getNormalizedImageFiles()) {
                                    host.thumbCache.remove(fn);
                                }
                            }
                            StudyHubStore.deleteNote(host, note.id);
                            populateNotesList();
                        }));
                LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlLp.leftMargin = host.dp(6);
                footRow.addView(delBtn, dlLp);

                card.addView(footRow);
            }
            notesListHolder.addView(card, host.createMarginLp(0, 0, 0, host.dp(11)));
        }
    }

    private void toggleNoteSelection(int id) {
        if (selectedNoteIds.contains(id)) selectedNoteIds.remove(id);
        else selectedNoteIds.add(id);
        populateNotesList();
    }

    private void renderNoteBatchBar(final List<StudyHubStore.StickyNoteItem> visible) {
        if (noteBatchBarHolder == null) return;
        noteBatchBarHolder.removeAllViews();
        if (!batchMode) return;

        LinearLayout bar = new LinearLayout(host);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(host.dp(12), host.dp(10), host.dp(12), host.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(host.darkMode ? "#162544" : "#EFF6FF"));
        bg.setCornerRadius(host.dp(14));
        bg.setStroke(host.dp(1), Color.parseColor(host.darkMode ? "#3B82F6" : "#93C5FD"));
        bar.setBackground(bg);

        // Prune hidden/filtered-out IDs so batch actions never silently delete/edit off-screen notes
        Set<Integer> visibleIds = new HashSet<>();
        for (StudyHubStore.StickyNoteItem n : visible) visibleIds.add(n.id);
        selectedNoteIds.retainAll(visibleIds);

        LinearLayout top = new LinearLayout(host);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView countTv = new TextView(host);
        countTv.setText("☑️ 批次整理：已選 " + selectedNoteIds.size() + " / " + visible.size() + " 張");
        countTv.setTextColor(host.textPrimary());
        countTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        countTv.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(countTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boolean allSelected = !visible.isEmpty() && selectedNoteIds.size() == visible.size();
        Button selAllBtn = host.createSmallChipButton(allSelected ? "取消全選" : "全選", false);
        selAllBtn.setOnClickListener(v -> {
            if (allSelected) {
                selectedNoteIds.clear();
            } else {
                for (StudyHubStore.StickyNoteItem n : visible) selectedNoteIds.add(n.id);
            }
            populateNotesList();
        });
        top.addView(selAllBtn);
        bar.addView(top);

        HorizontalScrollView actScroll = new HorizontalScrollView(host);
        actScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout actRow = new LinearLayout(host);
        actRow.setOrientation(LinearLayout.HORIZONTAL);

        Button subjBtn = host.createSmallChipButton("🏷️ 改科目", false);
        subjBtn.setOnClickListener(v -> showBatchNoteSubjectSheet());
        actRow.addView(subjBtn, host.createMarginLp(0, 0, host.dp(6), 0));

        Button colorBtn = host.createSmallChipButton("🎨 改底色", false);
        colorBtn.setOnClickListener(v -> showBatchNoteColorSheet());
        actRow.addView(colorBtn, host.createMarginLp(0, 0, host.dp(6), 0));

        Button exportBtn = host.createSmallChipButton("📤 匯出總複習卡", false);
        exportBtn.setOnClickListener(v -> {
            List<StudyHubStore.StickyNoteItem> picked = collectSelectedNotes(visible);
            if (picked.isEmpty()) {
                Toast.makeText(host, "請先勾選至少 1 張便利貼", Toast.LENGTH_SHORT).show();
                return;
            }
            StickyNoteCardExporter.shareBatchReviewCardsAsync(host, picked, host.darkMode);
        });
        actRow.addView(exportBtn, host.createMarginLp(0, 0, host.dp(6), 0));

        Button delBtn = host.createSmallChipButton("🗑️ 批次刪除", true);
        delBtn.setOnClickListener(v -> {
            if (selectedNoteIds.isEmpty()) {
                Toast.makeText(host, "請先勾選要刪除的便利貼", Toast.LENGTH_SHORT).show();
                return;
            }
            final int cnt = selectedNoteIds.size();
            host.showConfirmDeleteSheet(
                    "批次刪除便利貼",
                    "確定要刪除已勾選的 " + cnt + " 張便利貼（含所有附圖）嗎？",
                    () -> {
                        Set<Integer> toDel = new HashSet<>(selectedNoteIds);
                        if (host.thumbCache != null) {
                            for (StudyHubStore.StickyNoteItem n : visible) {
                                if (toDel.contains(n.id)) {
                                    for (String fn : n.getNormalizedImageFiles()) host.thumbCache.remove(fn);
                                }
                            }
                        }
                        int removed = StudyHubStore.batchDeleteNotes(host, toDel);
                        selectedNoteIds.clear();
                        batchMode = false;
                        Toast.makeText(host, "已刪除 " + removed + " 張便利貼", Toast.LENGTH_SHORT).show();
                        host.renderActiveTab();
                    });
        });
        actRow.addView(delBtn);
        actScroll.addView(actRow);
        bar.addView(actScroll, host.createMarginLp(0, host.dp(8), 0, 0));

        noteBatchBarHolder.addView(bar, host.createMarginLp(0, 0, 0, host.dp(10)));
    }

    private List<StudyHubStore.StickyNoteItem> collectSelectedNotes(List<StudyHubStore.StickyNoteItem> visible) {
        List<StudyHubStore.StickyNoteItem> out = new ArrayList<>();
        for (StudyHubStore.StickyNoteItem n : visible) {
            if (selectedNoteIds.contains(n.id)) out.add(n);
        }
        return out;
    }

    private void showBatchNoteSubjectSheet() {
        if (selectedNoteIds.isEmpty()) {
            Toast.makeText(host, "請先勾選至少 1 張便利貼", Toast.LENGTH_SHORT).show();
            return;
        }
        Dialog sheet = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();
        root.addView(host.createSheetTitle("🏷️ 批次修改科目（" + selectedNoteIds.size() + " 張）"));
        final String[] picked = {StudyHubStore.SUBJECT_PRESETS[0]};
        root.addView(host.createSubjectSelectorScroll(picked, null), host.createMarginLp(0, host.dp(8), 0, host.dp(14)));
        root.addView(host.createSheetButtonRow(sheet, "套用新科目", () -> {
            int n = StudyHubStore.batchUpdateNotes(host, new HashSet<>(selectedNoteIds), picked[0], null);
            selectedNoteIds.clear();
            sheet.dismiss();
            Toast.makeText(host, "已將 " + n + " 張便利貼移至「" + picked[0] + "」", Toast.LENGTH_SHORT).show();
            populateNotesList();
        }));
        host.finishBottomSheet(sheet, root);
    }

    private void showBatchNoteColorSheet() {
        if (selectedNoteIds.isEmpty()) {
            Toast.makeText(host, "請先勾選至少 1 張便利貼", Toast.LENGTH_SHORT).show();
            return;
        }
        Dialog sheet = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();
        root.addView(host.createSheetTitle("🎨 批次更換底色（" + selectedNoteIds.size() + " 張）"));
        final String[] picked = {"amber"};
        LinearLayout cRow = new LinearLayout(host);
        cRow.setOrientation(LinearLayout.HORIZONTAL);
        final List<TextView> chips = new ArrayList<>();
        for (int i = 0; i < StudyHubStore.NOTE_COLORS.length; i++) {
            final String[] c = StudyHubStore.NOTE_COLORS[i];
            TextView chip = host.createSelectableChip(c[1], c[0].equals(picked[0]));
            chips.add(chip);
            chip.setOnClickListener(v -> {
                picked[0] = c[0];
                for (int j = 0; j < chips.size(); j++) {
                    host.styleChipView(chips.get(j), StudyHubStore.NOTE_COLORS[j][0].equals(picked[0]));
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < StudyHubStore.NOTE_COLORS.length - 1) lp.rightMargin = host.dp(5);
            cRow.addView(chip, lp);
        }
        root.addView(cRow, host.createMarginLp(0, host.dp(8), 0, host.dp(14)));
        root.addView(host.createSheetButtonRow(sheet, "套用新底色", () -> {
            int n = StudyHubStore.batchUpdateNotes(host, new HashSet<>(selectedNoteIds), null, picked[0]);
            sheet.dismiss();
            Toast.makeText(host, "已更新 " + n + " 張便利貼底色", Toast.LENGTH_SHORT).show();
            populateNotesList();
        }));
        host.finishBottomSheet(sheet, root);
    }

    private View buildNoteImagesPreview(StudyHubStore.StickyNoteItem note, List<String> imgs,
                                        int singleH, int multiCellH, Dialog parentDetailSheet) {
        if (imgs.size() == 1) {
            return createSingleImageTile(imgs.get(0), singleH, "🔍 點擊放大",
                    v -> showNoteImageZoomViewer(note, imgs, 0, parentDetailSheet));
        }
        LinearLayout grid = new LinearLayout(host);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < imgs.size(); i += 2) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            final int idx0 = i;
            String badge0 = (i == 0) ? ("🖼️ " + imgs.size() + " 張") : null;
            View t0 = createSingleImageTile(imgs.get(i), multiCellH, badge0,
                    v -> showNoteImageZoomViewer(note, imgs, idx0, parentDetailSheet));
            row.addView(t0, new LinearLayout.LayoutParams(0, multiCellH, 1f));
            if (i + 1 < imgs.size()) {
                row.addView(host.createSpacer(host.dp(6), 1));
                final int idx1 = i + 1;
                View t1 = createSingleImageTile(imgs.get(i + 1), multiCellH, null,
                        v -> showNoteImageZoomViewer(note, imgs, idx1, parentDetailSheet));
                row.addView(t1, new LinearLayout.LayoutParams(0, multiCellH, 1f));
            }
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rLp.topMargin = host.dp(6);
            grid.addView(row, rLp);
        }
        return grid;
    }

    private FrameLayout createSingleImageTile(String fileName, int heightPx, String badgeText, View.OnClickListener onClick) {
        FrameLayout imgBox = new FrameLayout(host);
        GradientDrawable ibBg = new GradientDrawable();
        ibBg.setColor(Color.parseColor(host.darkMode ? "#0F172A" : "#E2E8F0"));
        ibBg.setCornerRadius(host.dp(12));
        imgBox.setBackground(ibBg);
        imgBox.setClipToOutline(true);
        imgBox.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx));

        ImageView imgView = new ImageView(host);
        imgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photoVault.bindThumbnailAsync(imgView, fileName);
        imgBox.addView(imgView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (badgeText != null && !badgeText.isEmpty()) {
            TextView zoomTag = new TextView(host);
            zoomTag.setText(badgeText);
            zoomTag.setTextColor(Color.WHITE);
            zoomTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            zoomTag.setTypeface(Typeface.DEFAULT_BOLD);
            zoomTag.setPadding(host.dp(8), host.dp(3), host.dp(8), host.dp(3));
            GradientDrawable ztBg = new GradientDrawable();
            ztBg.setColor(Color.argb(178, 15, 23, 42));
            ztBg.setCornerRadius(host.dp(999));
            zoomTag.setBackground(ztBg);
            FrameLayout.LayoutParams ztLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.END);
            ztLp.rightMargin = host.dp(7);
            ztLp.bottomMargin = host.dp(7);
            imgBox.addView(zoomTag, ztLp);
        }

        imgBox.setOnClickListener(onClick);
        return imgBox;
    }

    void showNoteDetailSheet(StudyHubStore.StickyNoteItem note) {
        if (host.isFinishing() || host.isDestroyed() || note == null) return;
        Dialog sheet = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();

        String[] theme = StudyHubStore.resolveNoteColorTheme(note.colorKey);
        String accentHex = host.darkMode ? theme[7] : theme[4];

        LinearLayout topRow = new LinearLayout(host);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView subjPill = new TextView(host);
        subjPill.setText((note.pinned ? "📌 " : "🗒️ ") + note.subject);
        subjPill.setTextColor(Color.parseColor(accentHex));
        subjPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subjPill.setTypeface(Typeface.DEFAULT_BOLD);
        subjPill.setPadding(host.dp(10), host.dp(4), host.dp(10), host.dp(4));
        GradientDrawable spBg = new GradientDrawable();
        spBg.setColor(Color.parseColor(host.darkMode ? "#1E293B" : "#F1F5F9"));
        spBg.setCornerRadius(host.dp(999));
        subjPill.setBackground(spBg);
        topRow.addView(subjPill);
        topRow.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));

        Button editTopBtn = host.createSmallChipButton("✏️ 編輯", false);
        editTopBtn.setOnClickListener(v -> {
            sheet.dismiss();
            showNoteEditor(note);
        });
        topRow.addView(editTopBtn);
        root.addView(topRow, host.createMarginLp(0, 0, 0, host.dp(10)));

        if (note.title != null && !note.title.trim().isEmpty()) {
            TextView titleTv = new TextView(host);
            titleTv.setText(DiscordMarkdown.render(note.title.trim()));
            titleTv.setTextColor(host.textPrimary());
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleTv.setTextIsSelectable(true);
            root.addView(titleTv, host.createMarginLp(0, 0, 0, host.dp(8)));
        }

        if (note.content != null && !note.content.trim().isEmpty()) {
            TextView contentTv = new TextView(host);
            contentTv.setText(DiscordMarkdown.render(note.content));
            contentTv.setTextColor(host.textPrimary());
            contentTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            contentTv.setLineSpacing(host.dp(4), 1f);
            contentTv.setTextIsSelectable(true);
            root.addView(contentTv, host.createMarginLp(0, 0, 0, host.dp(12)));
        }

        List<String> imgs = note.getExistingImageFiles(host);
        if (!imgs.isEmpty()) {
            root.addView(buildNoteImagesPreview(note, imgs, host.dp(205), host.dp(145), sheet),
                    host.createMarginLp(0, 0, 0, host.dp(14)));
        }

        LinearLayout btnRow = new LinearLayout(host);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button shareBtn = host.createSmallChipButton("📤 分享圖卡", false);
        shareBtn.setOnClickListener(v -> StickyNoteCardExporter.shareNoteCardAsync(host, note, host.darkMode));
        btnRow.addView(shareBtn);

        Button copyBtn = host.createSmallChipButton("📋 複製原文", false);
        copyBtn.setOnClickListener(v -> copyTextToClipboard(
                (note.title != null && !note.title.isEmpty() ? note.title + "\n" : "") + note.content));
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpLp.leftMargin = host.dp(6);
        btnRow.addView(copyBtn, cpLp);

        btnRow.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));
        Button closeBtn = host.createSmallChipButton("關閉", false);
        closeBtn.setOnClickListener(v -> sheet.dismiss());
        btnRow.addView(closeBtn);
        root.addView(btnRow);

        host.finishBottomSheet(sheet, root);
    }

    private void showNoteImageZoomViewer(StudyHubStore.StickyNoteItem note, List<String> imgs,
                                         int startIndex, Dialog parentDetailSheet) {
        if (host.isFinishing() || host.isDestroyed() || note == null || imgs == null || imgs.isEmpty()) return;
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

        LinearLayout topBar = new LinearLayout(host);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.argb(185, 11, 19, 43));
        topBar.setPadding(host.dp(14), host.dp(44), host.dp(14), host.dp(12));

        Button closeBtn = host.createFrostedButton("✕ 關閉");
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        topBar.addView(closeBtn);

        final TextView subjTv = new TextView(host);
        subjTv.setTextColor(Color.parseColor("#FEF08A"));
        subjTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subjTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sLp.leftMargin = host.dp(12);
        topBar.addView(subjTv, sLp);

        Button editBtn = host.createFrostedButton("✏️ 編輯");
        editBtn.setOnClickListener(v -> {
            dlg.dismiss();
            if (parentDetailSheet != null && parentDetailSheet.isShowing()) {
                parentDetailSheet.dismiss();
            }
            showNoteEditor(note);
        });
        topBar.addView(editBtn);

        frame.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        LinearLayout botBar = new LinearLayout(host);
        botBar.setOrientation(LinearLayout.VERTICAL);
        botBar.setBackgroundColor(Color.argb(195, 11, 19, 43));
        botBar.setPadding(host.dp(18), host.dp(12), host.dp(18), host.dp(32));

        final int[] curIdx = {Math.max(0, Math.min(startIndex, imgs.size() - 1))};
        final Bitmap[] activeBmp = {null};
        final int[] loadGen = {0};

        Button prevBtn = host.createFrostedButton("◀ 上一張");
        Button nextBtn = host.createFrostedButton("下一張 ▶");
        final Runnable loadCurrent = () -> {
            int gen = ++loadGen[0];
            String fn = imgs.get(curIdx[0]);
            subjTv.setText("🗒️ " + note.subject + (imgs.size() > 1 ? ("  (" + (curIdx[0] + 1) + " / " + imgs.size() + ")") : ""));
            prevBtn.setEnabled(curIdx[0] > 0);
            prevBtn.setAlpha(curIdx[0] > 0 ? 1f : 0.4f);
            nextBtn.setEnabled(curIdx[0] < imgs.size() - 1);
            nextBtn.setAlpha(curIdx[0] < imgs.size() - 1 ? 1f : 0.4f);
            errorTv.setVisibility(View.GONE);

            File file = StudyHubStore.resolvePhotoFile(host, fn);
            if (file == null || !file.exists()) {
                zoomView.setImageBitmap(null);
                errorTv.setVisibility(View.VISIBLE);
                return;
            }
            new Thread(() -> {
                Bitmap full = PhotoVaultController.decodeDownsampledFromFile(file, 1600);
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed() || !dlg.isShowing() || loadGen[0] != gen) {
                        if (full != null && !full.isRecycled()) full.recycle();
                        return;
                    }
                    Bitmap prev = activeBmp[0];
                    activeBmp[0] = full;
                    if (full != null) {
                        zoomView.setImageBitmap(full);
                    } else {
                        zoomView.setImageBitmap(null);
                        errorTv.setVisibility(View.VISIBLE);
                    }
                    if (prev != null && !prev.isRecycled() && prev != full) {
                        prev.recycle();
                    }
                });
            }).start();
        };

        if (imgs.size() > 1) {
            LinearLayout navRow = new LinearLayout(host);
            navRow.setOrientation(LinearLayout.HORIZONTAL);
            navRow.setGravity(Gravity.CENTER_VERTICAL);
            prevBtn.setOnClickListener(v -> {
                if (curIdx[0] > 0) {
                    curIdx[0]--;
                    loadCurrent.run();
                }
            });
            nextBtn.setOnClickListener(v -> {
                if (curIdx[0] < imgs.size() - 1) {
                    curIdx[0]++;
                    loadCurrent.run();
                }
            });
            navRow.addView(prevBtn);
            navRow.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));
            navRow.addView(nextBtn);
            botBar.addView(navRow, host.createMarginLp(0, 0, 0, host.dp(10)));
        }

        if (note.title != null && !note.title.trim().isEmpty()) {
            TextView titleTv = new TextView(host);
            titleTv.setText(DiscordMarkdown.render(note.title.trim()));
            titleTv.setTextColor(Color.WHITE);
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            botBar.addView(titleTv);
        }
        if (note.content != null && !note.content.trim().isEmpty()) {
            TextView memoTv = new TextView(host);
            memoTv.setText(DiscordMarkdown.render(note.content.trim()));
            memoTv.setTextColor(Color.parseColor("#CBD5E1"));
            memoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            memoTv.setMaxLines(4);
            memoTv.setEllipsize(TextUtils.TruncateAt.END);
            botBar.addView(memoTv, host.createMarginLp(0, host.dp(3), 0, 0));
        }

        TextView hintTv = new TextView(host);
        hintTv.setText("🔍 支援雙指縮放、拖曳平移，雙擊圖片可快速放大／還原");
        hintTv.setTextColor(Color.parseColor("#93C5FD"));
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        botBar.addView(hintTv, host.createMarginLp(0, host.dp(6), 0, 0));

        frame.addView(botBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        PhotoVaultController.applyZoomViewerInsets(host, frame, topBar, botBar);
        dlg.setContentView(frame);
        dlg.setOnDismissListener(d -> {
            zoomView.setImageBitmap(null);
            if (activeBmp[0] != null && !activeBmp[0].isRecycled()) {
                activeBmp[0].recycle();
                activeBmp[0] = null;
            }
        });
        host.trackDialog(dlg);
        dlg.show();
        loadCurrent.run();
    }

    void showNoteEditor(StudyHubStore.StickyNoteItem existing) {
        Dialog sheet = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();
        root.addView(host.createSheetTitle(existing == null ? "🗒️ 新增考前重點便利貼" : "🗒️ 編輯便利貼"));

        final String[] pickedSubject = {existing != null ? existing.subject : StudyHubStore.SUBJECT_PRESETS[0]};
        final String[] pickedColor = {existing != null ? existing.colorKey : "amber"};

        // Preserve ALL normalized image filenames (including not-yet-downloaded cloud images) so text edits never wipe cloud attachments
        final List<String> originalNoteImages = existing != null ? existing.getNormalizedImageFiles() : new ArrayList<>();
        final List<DraftAttachment> drafts = new ArrayList<>();
        for (String fn : originalNoteImages) drafts.add(DraftAttachment.fromExisting(fn));

        final List<Bitmap> transientBitmaps = new ArrayList<>();
        final List<File> transientCameraFiles = new ArrayList<>();
        final boolean[] saving = {false};
        final int[] stripGen = {0};

        root.addView(host.createFieldLabel("科目標籤"));
        root.addView(host.createSubjectSelectorScroll(pickedSubject, null), host.createMarginLp(0, host.dp(4), 0, host.dp(10)));

        root.addView(host.createFieldLabel("標題"));
        EditText titleEt = host.createStyledInput("例如：戴維寧等效電路步驟", existing != null ? existing.title : "");
        root.addView(titleEt, host.createMarginLp(0, host.dp(4), 0, host.dp(10)));

        root.addView(host.createFieldLabel("重點內容（點擊按鈕套用 Discord 語法或即時預覽）"));
        EditText contentEt = host.createStyledInput("輸入公式、口訣或容易搞混的重點...", existing != null ? existing.content : "");
        contentEt.setSingleLine(false);
        contentEt.setMinLines(4);
        contentEt.setMaxLines(10);
        contentEt.setGravity(Gravity.TOP | Gravity.START);
        contentEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        root.addView(DiscordMarkdownToolbar.wrapEditorWithToolbar(host, contentEt, host.darkMode),
                host.createMarginLp(0, host.dp(4), 0, host.dp(4)));

        TextView mdHint = new TextView(host);
        mdHint.setText("✨ " + DiscordMarkdown.EDITOR_HINT);
        mdHint.setTextColor(host.textSecondary());
        mdHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        mdHint.setLineSpacing(host.dp(2), 1f);
        root.addView(mdHint, host.createMarginLp(0, 0, 0, host.dp(10)));

        final TextView imgLabel = host.createFieldLabel("附加圖片（0 / " + StudyHubStore.MAX_NOTE_IMAGES + "）");
        root.addView(imgLabel);

        HorizontalScrollView imgStripScroll = new HorizontalScrollView(host);
        imgStripScroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout imgStripRow = new LinearLayout(host);
        imgStripRow.setOrientation(LinearLayout.HORIZONTAL);
        imgStripScroll.addView(imgStripRow);
        root.addView(imgStripScroll, host.createMarginLp(0, host.dp(6), 0, host.dp(6)));

        LinearLayout imgBtnRow = new LinearLayout(host);
        imgBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        imgBtnRow.setGravity(Gravity.CENTER_VERTICAL);

        final Button pickGalleryBtn = host.createSmallChipButton("🖼️ 相簿選圖", false);
        final Button takeCameraBtn = host.createSmallChipButton("📷 拍照", false);
        final Button pickVaultBtn = host.createSmallChipButton("🗂️ 從圖庫挑", false);
        LinearLayout.LayoutParams bGap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bGap.leftMargin = host.dp(6);
        imgBtnRow.addView(pickGalleryBtn);
        imgBtnRow.addView(takeCameraBtn, bGap);
        LinearLayout.LayoutParams bGap2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bGap2.leftMargin = host.dp(6);
        imgBtnRow.addView(pickVaultBtn, bGap2);
        root.addView(imgBtnRow, host.createMarginLp(0, host.dp(2), 0, host.dp(12)));

        final Runnable[] refreshStripRef = new Runnable[1];
        refreshStripRef[0] = () -> {
            final int gen = ++stripGen[0];
            imgLabel.setText("附加圖片（" + drafts.size() + " / " + StudyHubStore.MAX_NOTE_IMAGES + "，選填）");
            imgStripRow.removeAllViews();
            imgStripScroll.setVisibility(drafts.isEmpty() ? View.GONE : View.VISIBLE);
            boolean canAddMore = drafts.size() < StudyHubStore.MAX_NOTE_IMAGES;
            pickGalleryBtn.setAlpha(canAddMore ? 1f : 0.45f);
            takeCameraBtn.setAlpha(canAddMore ? 1f : 0.45f);
            pickVaultBtn.setAlpha(canAddMore ? 1f : 0.45f);

            for (int i = 0; i < drafts.size(); i++) {
                final DraftAttachment att = drafts.get(i);
                FrameLayout slot = new FrameLayout(host);
                GradientDrawable sBg = new GradientDrawable();
                sBg.setColor(Color.parseColor(host.darkMode ? "#1E293B" : "#E2E8F0"));
                sBg.setCornerRadius(host.dp(10));
                slot.setBackground(sBg);
                slot.setClipToOutline(true);

                ImageView iv = new ImageView(host);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                slot.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                if (att.existingNoteFile != null) {
                    photoVault.bindThumbnailAsync(iv, att.existingNoteFile);
                } else if (att.vaultSourceFile != null) {
                    photoVault.bindThumbnailAsync(iv, att.vaultSourceFile);
                } else if (att.pickedUri != null) {
                    final Uri u = att.pickedUri;
                    iv.setTag(u);
                    new Thread(() -> {
                        Bitmap bmp = PhotoVaultController.decodeDownsampledFromUri(host, u, 300);
                        host.runOnUiThread(() -> {
                            if (stripGen[0] != gen || host.isFinishing() || host.isDestroyed()
                                    || !sheet.isShowing() || !u.equals(iv.getTag())) {
                                if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                                return;
                            }
                            if (bmp != null) {
                                transientBitmaps.add(bmp);
                                iv.setImageBitmap(bmp);
                            }
                        });
                    }).start();
                } else if (att.cameraTempFile != null) {
                    final File cf = att.cameraTempFile;
                    iv.setTag(cf);
                    new Thread(() -> {
                        Bitmap bmp = PhotoVaultController.decodeDownsampledFromFile(cf, 300);
                        host.runOnUiThread(() -> {
                            if (stripGen[0] != gen || host.isFinishing() || host.isDestroyed()
                                    || !sheet.isShowing() || !cf.equals(iv.getTag())) {
                                if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                                return;
                            }
                            if (bmp != null) {
                                transientBitmaps.add(bmp);
                                iv.setImageBitmap(bmp);
                            }
                        });
                    }).start();
                }

                TextView delBadge = new TextView(host);
                delBadge.setText("✕");
                delBadge.setTextColor(Color.WHITE);
                delBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                delBadge.setTypeface(Typeface.DEFAULT_BOLD);
                delBadge.setGravity(Gravity.CENTER);
                GradientDrawable dBg = new GradientDrawable();
                dBg.setShape(GradientDrawable.OVAL);
                dBg.setColor(Color.argb(210, 220, 38, 38));
                delBadge.setBackground(dBg);
                FrameLayout.LayoutParams dLp = new FrameLayout.LayoutParams(host.dp(24), host.dp(24), Gravity.TOP | Gravity.END);
                dLp.topMargin = host.dp(4);
                dLp.rightMargin = host.dp(4);
                delBadge.setOnClickListener(v -> {
                    drafts.remove(att);
                    refreshStripRef[0].run();
                });
                slot.addView(delBadge, dLp);

                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(host.dp(92), host.dp(92));
                if (i < drafts.size() - 1) slp.rightMargin = host.dp(8);
                imgStripRow.addView(slot, slp);
            }
        };
        refreshStripRef[0].run();

        final PendingImageSink mySink = new PendingImageSink() {
            @Override
            public void onUrisPicked(List<Uri> uris) {
                if (host.isFinishing() || host.isDestroyed() || !sheet.isShowing()) return;
                int added = 0;
                for (Uri u : uris) {
                    if (drafts.size() >= StudyHubStore.MAX_NOTE_IMAGES) break;
                    drafts.add(DraftAttachment.fromUri(u));
                    added++;
                }
                if (uris.size() > added) {
                    Toast.makeText(host, "每張便利貼最多附加 " + StudyHubStore.MAX_NOTE_IMAGES + " 張圖片", Toast.LENGTH_SHORT).show();
                }
                refreshStripRef[0].run();
            }

            @Override
            public void onCameraPhotoCaptured() {
                if (host.isFinishing() || host.isDestroyed() || !sheet.isShowing()) {
                    ApkFileProvider.cleanupCameraCaptureFile(host);
                    return;
                }
                if (drafts.size() >= StudyHubStore.MAX_NOTE_IMAGES) {
                    ApkFileProvider.cleanupCameraCaptureFile(host);
                    return;
                }
                File captured = ApkFileProvider.getCameraCaptureFile(host);
                if (!captured.exists() || captured.length() <= 0L) {
                    Toast.makeText(host, "未取得拍攝照片", Toast.LENGTH_SHORT).show();
                    return;
                }
                // Snapshot into unique temp file in cacheDir so a second photo capture won't overwrite the first!
                File snap = new File(ApkFileProvider.getCameraTempDir(host), "camera_snap_" + System.currentTimeMillis() + ".jpg");
                boolean renamed = captured.renameTo(snap);
                if (!renamed) {
                    Toast.makeText(host, "讀取拍攝照片失敗，請重試", Toast.LENGTH_SHORT).show();
                    return;
                }
                transientCameraFiles.add(snap);
                drafts.add(DraftAttachment.fromCameraFile(snap));
                refreshStripRef[0].run();
            }
        };

        pickGalleryBtn.setOnClickListener(v -> {
            if (drafts.size() >= StudyHubStore.MAX_NOTE_IMAGES) {
                Toast.makeText(host, "最多可附加 " + StudyHubStore.MAX_NOTE_IMAGES + " 張圖片", Toast.LENGTH_SHORT).show();
                return;
            }
            activeImageSink = mySink;
            launchMultiNoteImagePicker();
        });

        takeCameraBtn.setOnClickListener(v -> {
            if (drafts.size() >= StudyHubStore.MAX_NOTE_IMAGES) {
                Toast.makeText(host, "最多可附加 " + StudyHubStore.MAX_NOTE_IMAGES + " 張圖片", Toast.LENGTH_SHORT).show();
                return;
            }
            activeImageSink = mySink;
            launchCameraCapture();
        });

        pickVaultBtn.setOnClickListener(v -> {
            if (drafts.size() >= StudyHubStore.MAX_NOTE_IMAGES) {
                Toast.makeText(host, "最多可附加 " + StudyHubStore.MAX_NOTE_IMAGES + " 張圖片", Toast.LENGTH_SHORT).show();
                return;
            }
            showPickFromPhotoVaultSheet(vaultFileName -> {
                if (!sheet.isShowing() || drafts.size() >= StudyHubStore.MAX_NOTE_IMAGES) return;
                drafts.add(DraftAttachment.fromVaultFile(vaultFileName));
                refreshStripRef[0].run();
            });
        });

        sheet.setOnDismissListener(d -> {
            if (activeImageSink == mySink) {
                activeImageSink = null;
            }
            imgStripRow.removeAllViews();
            for (Bitmap b : transientBitmaps) {
                if (b != null && !b.isRecycled()) b.recycle();
            }
            transientBitmaps.clear();
            if (!saving[0]) {
                for (File f : transientCameraFiles) {
                    if (f != null && f.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
                transientCameraFiles.clear();
            }
        });

        root.addView(host.createFieldLabel("便利貼底色"));
        root.addView(host.createColorPickerRow(pickedColor), host.createMarginLp(0, host.dp(6), 0, host.dp(14)));

        root.addView(host.createSheetButtonRow(sheet, "儲存便利貼", () -> {
            if (saving[0]) return;
            String body = contentEt.getText().toString().trim();
            String title = titleEt.getText().toString().trim();
            if (body.isEmpty() && title.isEmpty() && drafts.isEmpty()) {
                Toast.makeText(host, "請輸入標題、重點內容或附加圖片", Toast.LENGTH_SHORT).show();
                return;
            }

            boolean needsDiskWork = false;
            for (DraftAttachment d : drafts) {
                if (d.existingNoteFile == null) {
                    needsDiskWork = true;
                    break;
                }
            }

            if (needsDiskWork) {
                saving[0] = true;
                final List<DraftAttachment> draftSnapshot = new ArrayList<>(drafts);
                final List<File> camSnapToClean = new ArrayList<>(transientCameraFiles);
                final String finalSubject = pickedSubject[0];
                final String finalColor = pickedColor[0];
                final int existingId = existing != null ? existing.id : 0;
                final boolean existingPinned = existing != null && existing.pinned;
                final Context appCtx = host.getApplicationContext();
                Toast.makeText(host, "🖼️ 正在壓縮並儲存附圖...", Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    List<String> finalFiles = new ArrayList<>();
                    List<String> newlyWritten = new ArrayList<>();
                    boolean failed = false;
                    for (DraftAttachment att : draftSnapshot) {
                        if (att.existingNoteFile != null) {
                            finalFiles.add(att.existingNoteFile);
                        } else if (att.pickedUri != null) {
                            String saved = PhotoVaultController.saveDownsampledPhotoToVault(appCtx, att.pickedUri, "note_");
                            if (saved == null) { failed = true; break; }
                            finalFiles.add(saved);
                            newlyWritten.add(saved);
                        } else if (att.cameraTempFile != null) {
                            String saved = PhotoVaultController.saveDownsampledPhotoToVault(
                                    appCtx, Uri.fromFile(att.cameraTempFile), "note_");
                            if (saved == null) { failed = true; break; }
                            finalFiles.add(saved);
                            newlyWritten.add(saved);
                        } else if (att.vaultSourceFile != null) {
                            String copied = PhotoVaultController.copyVaultPhotoToNoteAttachment(appCtx, att.vaultSourceFile);
                            if (copied == null) { failed = true; break; }
                            finalFiles.add(copied);
                            newlyWritten.add(copied);
                        }
                    }

                    if (failed) {
                        for (String nw : newlyWritten) StudyHubStore.deleteStoredImage(appCtx, nw);
                    } else {
                        StudyHubStore.StickyNoteItem item = new StudyHubStore.StickyNoteItem();
                        item.id = existingId;
                        item.pinned = existingPinned;
                        item.subject = finalSubject;
                        item.title = title;
                        item.content = body;
                        item.colorKey = finalColor;
                        item.setImageFiles(finalFiles);
                        StudyHubStore.saveNote(appCtx, item);

                        Set<String> kept = new HashSet<>(finalFiles);
                        for (String oldImg : originalNoteImages) {
                            if (!kept.contains(oldImg)) {
                                StudyHubStore.deleteStoredImage(appCtx, oldImg);
                            }
                        }
                        for (File cf : camSnapToClean) {
                            if (cf != null && cf.exists()) {
                                //noinspection ResultOfMethodCallIgnored
                                cf.delete();
                            }
                        }
                        if (existingId <= 0) {
                            GamificationManager.recordNoteCreated(appCtx);
                        }
                    }

                    final boolean finalFailed = failed;
                    final Set<String> finalKept = new HashSet<>(finalFiles);
                    host.runOnUiThread(() -> {
                        saving[0] = false;
                        if (host.isFinishing() || host.isDestroyed()) {
                            if (finalFailed) {
                                for (File cf : camSnapToClean) {
                                    if (cf != null && cf.exists()) {
                                        //noinspection ResultOfMethodCallIgnored
                                        cf.delete();
                                    }
                                }
                            }
                            return;
                        }
                        if (finalFailed) {
                            if (!sheet.isShowing()) {
                                for (File cf : camSnapToClean) {
                                    if (cf != null && cf.exists()) {
                                        //noinspection ResultOfMethodCallIgnored
                                        cf.delete();
                                    }
                                }
                                transientCameraFiles.clear();
                            }
                            Toast.makeText(host, "部分圖片讀取失敗，請重新選擇後再儲存", Toast.LENGTH_LONG).show();
                            return;
                        }
                        transientCameraFiles.clear();
                        if (host.thumbCache != null) {
                            for (String oldImg : originalNoteImages) {
                                if (!finalKept.contains(oldImg)) host.thumbCache.remove(oldImg);
                            }
                        }
                        if (sheet.isShowing()) sheet.dismiss();
                        host.renderActiveTab();
                    });
                }).start();
                return;
            }

            List<String> keptFiles = new ArrayList<>();
            for (DraftAttachment att : drafts) {
                if (att.existingNoteFile != null) keptFiles.add(att.existingNoteFile);
            }
            StudyHubStore.StickyNoteItem item = existing != null ? existing : new StudyHubStore.StickyNoteItem();
            item.subject = pickedSubject[0];
            item.title = title;
            item.content = body;
            item.colorKey = pickedColor[0];
            item.setImageFiles(keptFiles);
            StudyHubStore.saveNote(host, item);

            Set<String> keptSet = new HashSet<>(keptFiles);
            for (String oldImg : originalNoteImages) {
                if (!keptSet.contains(oldImg)) {
                    if (host.thumbCache != null) host.thumbCache.remove(oldImg);
                    StudyHubStore.deleteStoredImage(host, oldImg);
                }
            }
            if (existing == null) {
                GamificationManager.recordNoteCreated(host);
            }
            sheet.dismiss();
            host.renderActiveTab();
        }));
        host.finishBottomSheet(sheet, root);
    }

    private void launchMultiNoteImagePicker() {
        try {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            host.startActivityForResult(Intent.createChooser(pick, "選擇便利貼附圖（可多選）"),
                    StudyHubActivity.REQ_PICK_NOTE_IMAGE);
        } catch (Throwable t) {
            Toast.makeText(host, "無法開啟相簿選擇器", Toast.LENGTH_SHORT).show();
        }
    }

    private void launchCameraCapture() {
        try {
            ApkFileProvider.cleanupCameraCaptureFile(host);
            Uri outUri = ApkFileProvider.getCameraCaptureUri(host);
            Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            cam.putExtra(MediaStore.EXTRA_OUTPUT, outUri);
            cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            cam.setClipData(ClipData.newRawUri("camera_capture", outUri));
            host.startActivityForResult(cam, StudyHubActivity.REQ_CAPTURE_NOTE_CAMERA);
        } catch (Throwable t) {
            Toast.makeText(host, "無法啟動相機，請改用「相簿選圖」", Toast.LENGTH_SHORT).show();
        }
    }

    private void showPickFromPhotoVaultSheet(StudyHubActivity.StringConsumer onPickedVaultFile) {
        List<StudyHubStore.PhotoNoteItem> photos = StudyHubStore.loadPhotos(host);
        if (photos.isEmpty()) {
            Toast.makeText(host, "重點圖庫目前是空的，請先從相簿匯入或直接拍照", Toast.LENGTH_SHORT).show();
            return;
        }
        Dialog dlg = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();
        root.addView(host.createSheetTitle("🗂️ 從重點圖庫挑選附圖"));

        TextView tip = new TextView(host);
        tip.setText("點擊任一張圖庫照片即可複製加入便利貼（之後刪除圖庫或便利貼互不影響）");
        tip.setTextColor(host.textSecondary());
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        root.addView(tip, host.createMarginLp(0, 0, 0, host.dp(10)));

        for (int i = 0; i < photos.size(); i += 2) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(createVaultPickerTile(photos.get(i), dlg, onPickedVaultFile),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(host.createSpacer(host.dp(8), 1));
            if (i + 1 < photos.size()) {
                row.addView(createVaultPickerTile(photos.get(i + 1), dlg, onPickedVaultFile),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                row.addView(new View(host), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            root.addView(row, host.createMarginLp(0, 0, 0, host.dp(8)));
        }
        host.finishBottomSheet(dlg, root);
    }

    private LinearLayout createVaultPickerTile(StudyHubStore.PhotoNoteItem p, Dialog dlg,
                                               StudyHubActivity.StringConsumer onPicked) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(host.cardBgColor());
        bg.setCornerRadius(host.dp(12));
        bg.setStroke(host.dp(1), host.borderColor());
        tile.setBackground(bg);
        tile.setClipToOutline(true);

        ImageView iv = new ImageView(host);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(Color.parseColor(host.darkMode ? "#1E293B" : "#E2E8F0"));
        photoVault.bindThumbnailAsync(iv, p.fileName);
        tile.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, host.dp(102)));

        TextView lbl = new TextView(host);
        lbl.setText(DiscordMarkdown.strip(p.title));
        lbl.setTextColor(host.textPrimary());
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        lbl.setMaxLines(1);
        lbl.setEllipsize(TextUtils.TruncateAt.END);
        lbl.setPadding(host.dp(8), host.dp(6), host.dp(8), host.dp(7));
        tile.addView(lbl);

        tile.setOnClickListener(v -> {
            dlg.dismiss();
            if (onPicked != null && p.fileName != null && !p.fileName.isEmpty()) {
                onPicked.accept(p.fileName);
            }
        });
        return tile;
    }

    private void copyTextToClipboard(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("HYJ 重點便利貼", text));
                Toast.makeText(host, "📋 已複製重點內容", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
        }
    }
}

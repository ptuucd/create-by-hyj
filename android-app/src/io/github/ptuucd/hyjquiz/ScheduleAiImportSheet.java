package io.github.ptuucd.hyjquiz;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Interactive Bottom Sheet for AI-assisted Timetable & Exam Schedule importing:
 * 1. One-tap copy tailored AI prompts (for ChatGPT / Gemini / Claude) so users simply attach
 *    a photo/text of their school timetable or exam schedule and get an import-ready table/Excel.
 * 2. One-tap export UTF-8 CSV template for editing in Excel / Google Sheets.
 * 3. Direct file import (.xlsx Excel workbooks, .csv, .tsv, .txt) OR direct paste of AI output
 *    (CSV / TSV / Markdown table), with live preview & Merge vs Replace confirmation.
 */
final class ScheduleAiImportSheet {

    interface FileResultCallback {
        void onUriPicked(Uri uri);
    }

    private final StudyHubActivity host;
    private FileResultCallback pendingFileCallback;

    ScheduleAiImportSheet(StudyHubActivity host) {
        this.host = host;
    }

    void onDestroy() {
        pendingFileCallback = null;
    }

    void handleFilePickerResult(int resultCode, Intent data) {
        if (resultCode != android.app.Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        if (pendingFileCallback != null) {
            pendingFileCallback.onUriPicked(data.getData());
        }
    }

    void show(boolean initialWeeklyMode, java.util.function.Consumer<Boolean> onImported) {
        if (host == null || host.isFinishing() || host.isDestroyed()) return;
        Dialog sheet = host.createBottomSheetDialog();
        LinearLayout root = host.createSheetRoot();

        final boolean[] isWeekly = {initialWeeklyMode};
        final List<StudyHubStore.ClassSlotItem> parsedWeekly = new ArrayList<>();
        final List<StudyHubStore.ExamSessionItem> parsedExams = new ArrayList<>();

        root.addView(host.createSheetTitle("🤖 AI 課表／考程智慧匯入"));

        TextView intro = new TextView(host);
        intro.setText("把下面提示詞貼給 ChatGPT / Gemini，再附上你的課表或考程照片，就能直接匯入（支援 .xlsx Excel 檔、.csv 或直接貼上表格文字）！");
        intro.setTextColor(host.textSecondary());
        intro.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        intro.setLineSpacing(host.dp(3), 1f);
        root.addView(intro, host.createMarginLp(0, 0, 0, host.dp(10)));

        // Mode switcher: Weekly Timetable vs Exam Schedule
        LinearLayout segWrap = new LinearLayout(host);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setPadding(host.dp(4), host.dp(4), host.dp(4), host.dp(4));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(Color.parseColor(host.darkMode ? "#162035" : "#E2E8F0"));
        segBg.setCornerRadius(host.dp(13));
        segWrap.setBackground(segBg);

        final TextView weekTab = createModePill("📅 每週課表", isWeekly[0]);
        final TextView examTab = createModePill("📝 段考考程", !isWeekly[0]);
        segWrap.addView(weekTab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        segWrap.addView(examTab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(segWrap, host.createMarginLp(0, 0, 0, host.dp(12)));

        // Step 1: AI Prompt Box + 1-tap Copy + CSV Template
        root.addView(host.createFieldLabel("步驟 1：複製專屬 AI 提示詞（貼給 AI＋傳課表圖）"));
        final TextView promptPreview = new TextView(host);
        promptPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        promptPreview.setTextColor(host.textPrimary());
        promptPreview.setLineSpacing(host.dp(2), 1f);
        promptPreview.setPadding(host.dp(12), host.dp(10), host.dp(12), host.dp(10));
        GradientDrawable ppBg = new GradientDrawable();
        ppBg.setColor(Color.parseColor(host.darkMode ? "#0E1525" : "#F8FAFC"));
        ppBg.setCornerRadius(host.dp(12));
        ppBg.setStroke(host.dp(1), host.borderColor());
        promptPreview.setBackground(ppBg);
        root.addView(promptPreview, host.createMarginLp(0, host.dp(4), 0, host.dp(8)));

        LinearLayout step1Btns = new LinearLayout(host);
        step1Btns.setOrientation(LinearLayout.HORIZONTAL);

        Button copyPromptBtn = host.createSmallChipButton("📋 一鍵複製 AI 提示詞", false);
        copyPromptBtn.setOnClickListener(v -> {
            String prompt = isWeekly[0]
                    ? ScheduleImporter.getWeeklyTimetableAiPrompt()
                    : ScheduleImporter.getExamScheduleAiPrompt();
            ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("HYJ AI 匯入提示詞", prompt));
                Toast.makeText(host, "✅ 已複製" + (isWeekly[0] ? "每週課表" : "段考考程") + " AI 提示詞！去貼給 AI 吧", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
        cpLp.rightMargin = host.dp(6);
        step1Btns.addView(copyPromptBtn, cpLp);

        Button tplBtn = host.createSmallChipButton("📄 匯出 Excel 範本", false);
        tplBtn.setOnClickListener(v -> exportCsvTemplate(isWeekly[0]));
        step1Btns.addView(tplBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(step1Btns, host.createMarginLp(0, 0, 0, host.dp(14)));

        // Step 2: Import via File (.xlsx/.csv) OR Paste text
        root.addView(host.createFieldLabel("步驟 2：選取 Excel 檔 (.xlsx / .csv) 或貼上 AI 產生的表格"));

        Button pickFileBtn = new Button(host);
        pickFileBtn.setText("📂 從手機匯入 Excel (.xlsx) / CSV 檔");
        pickFileBtn.setAllCaps(false);
        pickFileBtn.setTextColor(Color.WHITE);
        pickFileBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        pickFileBtn.setTypeface(Typeface.DEFAULT_BOLD);
        pickFileBtn.setPadding(host.dp(14), host.dp(11), host.dp(14), host.dp(11));
        GradientDrawable pfBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#0D9488"), Color.parseColor("#0284C7")}
        );
        pfBg.setCornerRadius(host.dp(12));
        pickFileBtn.setBackground(pfBg);
        root.addView(pickFileBtn, host.createMarginLp(0, host.dp(6), 0, host.dp(8)));

        final EditText pasteEt = host.createStyledInput("直接貼上 AI 回覆的 CSV、Excel 表格或 Markdown 表格...", "");
        pasteEt.setSingleLine(false);
        pasteEt.setMinLines(4);
        pasteEt.setMaxLines(7);
        pasteEt.setGravity(Gravity.TOP | Gravity.START);
        pasteEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        root.addView(pasteEt, host.createMarginLp(0, 0, 0, host.dp(8)));

        LinearLayout parseRow = new LinearLayout(host);
        parseRow.setOrientation(LinearLayout.HORIZONTAL);

        Button pasteClipBtn = host.createSmallChipButton("📥 貼上剪貼簿", false);
        pasteClipBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(host);
                if (cs != null && cs.length() > 0) {
                    pasteEt.setText(cs.toString());
                    Toast.makeText(host, "已貼上剪貼簿內容", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            Toast.makeText(host, "剪貼簿目前沒有文字", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pcLp.rightMargin = host.dp(6);
        parseRow.addView(pasteClipBtn, pcLp);

        Button parseBtn = host.createSmallChipButton("🔍 解析預覽表格", false);
        parseRow.addView(parseBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
        root.addView(parseRow, host.createMarginLp(0, 0, 0, host.dp(10)));

        // Step 3: Preview Container + Merge/Replace Action Row
        final LinearLayout previewBox = new LinearLayout(host);
        previewBox.setOrientation(LinearLayout.VERTICAL);
        previewBox.setPadding(host.dp(12), host.dp(10), host.dp(12), host.dp(10));
        GradientDrawable pvBg = new GradientDrawable();
        pvBg.setColor(Color.parseColor(host.darkMode ? "#162035" : "#F1F5F9"));
        pvBg.setCornerRadius(host.dp(12));
        pvBg.setStroke(host.dp(1), host.borderColor());
        previewBox.setBackground(pvBg);
        previewBox.setVisibility(View.GONE);
        root.addView(previewBox, host.createMarginLp(0, 0, 0, host.dp(12)));

        final LinearLayout confirmRow = new LinearLayout(host);
        confirmRow.setOrientation(LinearLayout.HORIZONTAL);
        confirmRow.setVisibility(View.GONE);

        Button mergeBtn = new Button(host);
        mergeBtn.setText("➕ 合併匯入");
        mergeBtn.setAllCaps(false);
        mergeBtn.setTextColor(Color.WHITE);
        mergeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        mergeBtn.setTypeface(Typeface.DEFAULT_BOLD);
        mergeBtn.setPadding(host.dp(12), host.dp(11), host.dp(12), host.dp(11));
        GradientDrawable mgBg = new GradientDrawable();
        mgBg.setColor(Color.parseColor("#2563EB"));
        mgBg.setCornerRadius(host.dp(12));
        mergeBtn.setBackground(mgBg);

        Button replaceBtn = new Button(host);
        replaceBtn.setText("🔄 覆蓋舊資料匯入");
        replaceBtn.setAllCaps(false);
        replaceBtn.setTextColor(Color.WHITE);
        replaceBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        replaceBtn.setTypeface(Typeface.DEFAULT_BOLD);
        replaceBtn.setPadding(host.dp(12), host.dp(11), host.dp(12), host.dp(11));
        GradientDrawable rpBg = new GradientDrawable();
        rpBg.setColor(Color.parseColor("#D97706"));
        rpBg.setCornerRadius(host.dp(12));
        replaceBtn.setBackground(rpBg);

        LinearLayout.LayoutParams mgLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mgLp.rightMargin = host.dp(8);
        confirmRow.addView(mergeBtn, mgLp);
        confirmRow.addView(replaceBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(confirmRow, host.createMarginLp(0, 0, 0, host.dp(8)));

        final Runnable updateModeUi = () -> {
            styleModePill(weekTab, isWeekly[0]);
            styleModePill(examTab, !isWeekly[0]);
            promptPreview.setText(isWeekly[0]
                    ? ScheduleImporter.getWeeklyTimetableAiPrompt()
                    : ScheduleImporter.getExamScheduleAiPrompt());
            parsedWeekly.clear();
            parsedExams.clear();
            previewBox.removeAllViews();
            previewBox.setVisibility(View.GONE);
            confirmRow.setVisibility(View.GONE);
        };
        updateModeUi.run();

        weekTab.setOnClickListener(v -> {
            if (!isWeekly[0]) {
                isWeekly[0] = true;
                updateModeUi.run();
            }
        });
        examTab.setOnClickListener(v -> {
            if (isWeekly[0]) {
                isWeekly[0] = false;
                updateModeUi.run();
            }
        });

        final java.util.function.Consumer<List<List<String>>> handleParsedRows = rows -> {
            parsedWeekly.clear();
            parsedExams.clear();
            previewBox.removeAllViews();
            previewBox.setVisibility(View.VISIBLE);

            if (isWeekly[0]) {
                ScheduleImporter.ParseResult<StudyHubStore.ClassSlotItem> res =
                        ScheduleImporter.parseWeeklyTimetableRows(rows);
                parsedWeekly.addAll(res.items);
                if (res.items.isEmpty()) {
                    confirmRow.setVisibility(View.GONE);
                    addPreviewLine(previewBox, "⚠️ 沒有解析到有效課程，請確認欄位包含「星期、節次、科目」（或週一～週五矩陣課表）。", true);
                    for (String w : res.warnings) addPreviewLine(previewBox, "• " + w, false);
                    return;
                }
                addPreviewLine(previewBox, "✅ 辨識為【" + res.detectedFormat + "】，共解析出 " + res.items.size() + " 堂課"
                        + (res.skippedRows > 0 ? "（略過 " + res.skippedRows + " 列）" : ""), true);
                String[] wdNames = {"週一", "週二", "週三", "週四", "週五"};
                int show = Math.min(res.items.size(), 6);
                for (int i = 0; i < show; i++) {
                    StudyHubStore.ClassSlotItem s = res.items.get(i);
                    addPreviewLine(previewBox, "• " + wdNames[s.weekday - 1] + " 第" + s.period + "節："
                            + s.subject + (s.roomOrNote != null && !s.roomOrNote.isEmpty() ? "（" + s.roomOrNote + "）" : ""), false);
                }
                if (res.items.size() > show) {
                    addPreviewLine(previewBox, "… 以及其餘 " + (res.items.size() - show) + " 堂課", false);
                }
                confirmRow.setVisibility(View.VISIBLE);
            } else {
                ScheduleImporter.ParseResult<StudyHubStore.ExamSessionItem> res =
                        ScheduleImporter.parseExamScheduleRows(rows);
                parsedExams.addAll(res.items);
                if (res.items.isEmpty()) {
                    confirmRow.setVisibility(View.GONE);
                    addPreviewLine(previewBox, "⚠️ 沒有解析到有效考程，請確認欄位包含「日期、節次、開始時間、結束時間、科目、考試範圍」。", true);
                    for (String w : res.warnings) addPreviewLine(previewBox, "• " + w, false);
                    return;
                }
                addPreviewLine(previewBox, "✅ 共解析出 " + res.items.size() + " 節段考考程"
                        + (res.skippedRows > 0 ? "（略過 " + res.skippedRows + " 列）" : ""), true);
                int show = Math.min(res.items.size(), 6);
                for (int i = 0; i < show; i++) {
                    StudyHubStore.ExamSessionItem s = res.items.get(i);
                    addPreviewLine(previewBox, "• " + s.dateLabel + " " + s.periodLabel + " (" + s.formatTimeRange() + ") "
                            + s.subject + (s.scope != null && !s.scope.isEmpty() ? "｜" + s.scope : ""), false);
                }
                if (res.items.size() > show) {
                    addPreviewLine(previewBox, "… 以及其餘 " + (res.items.size() - show) + " 節考程", false);
                }
                confirmRow.setVisibility(View.VISIBLE);
            }
        };

        parseBtn.setOnClickListener(v -> {
            String raw = pasteEt.getText() != null ? pasteEt.getText().toString().trim() : "";
            if (raw.isEmpty()) {
                Toast.makeText(host, "請先貼上 AI 產生的表格文字，或按上方按鈕匯入 Excel 檔", Toast.LENGTH_SHORT).show();
                return;
            }
            handleParsedRows.accept(ScheduleImporter.parseTextRows(raw));
        });

        pickFileBtn.setOnClickListener(v -> {
            pendingFileCallback = uri -> {
                Toast.makeText(host, "📂 正在解析 Excel / CSV 檔案...", Toast.LENGTH_SHORT).show();
                final Context appCtx = host.getApplicationContext();
                new Thread(() -> {
                    try {
                        List<List<String>> rows = ScheduleImporter.readRowsFromUri(appCtx, uri);
                        host.runOnUiThread(() -> {
                            if (host.isFinishing() || host.isDestroyed() || !sheet.isShowing()) return;
                            handleParsedRows.accept(rows);
                        });
                    } catch (Throwable err) {
                        final String msg = err.getMessage() != null ? err.getMessage() : "無法讀取該檔案";
                        host.runOnUiThread(() -> {
                            if (host.isFinishing() || host.isDestroyed()) return;
                            Toast.makeText(host, "匯入失敗：" + msg, Toast.LENGTH_LONG).show();
                        });
                    }
                }, "hyj-schedule-import").start();
            };
            try {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("*/*");
                pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "text/csv",
                        "text/comma-separated-values",
                        "text/tab-separated-values",
                        "text/plain",
                        "application/octet-stream"
                });
                host.startActivityForResult(Intent.createChooser(pick, "選擇 Excel (.xlsx) 或 CSV 檔"),
                        StudyHubActivity.REQ_IMPORT_SCHEDULE_FILE);
            } catch (Throwable t) {
                pendingFileCallback = null;
                Toast.makeText(host, "找不到檔案選擇器", Toast.LENGTH_SHORT).show();
            }
        });

        final java.util.function.Consumer<Boolean> commitImport = replaceAll -> {
            if (isWeekly[0]) {
                if (parsedWeekly.isEmpty()) return;
                int saved = StudyHubStore.replaceOrMergeWeeklyTimetable(host, parsedWeekly, replaceAll);
                Toast.makeText(host, "🎉 已成功" + (replaceAll ? "覆蓋" : "合併") + "匯入 " + saved + " 堂每週課程！",
                        Toast.LENGTH_SHORT).show();
            } else {
                if (parsedExams.isEmpty()) return;
                int saved = StudyHubStore.replaceOrMergeExamSchedule(host, parsedExams, replaceAll);
                Toast.makeText(host, "🎉 已成功" + (replaceAll ? "覆蓋" : "合併") + "匯入 " + saved + " 節段考考程！",
                        Toast.LENGTH_SHORT).show();
            }
            sheet.dismiss();
            if (onImported != null) onImported.accept(isWeekly[0]);
        };

        mergeBtn.setOnClickListener(v -> commitImport.accept(false));
        replaceBtn.setOnClickListener(v -> host.showConfirmDeleteSheet(
                "覆蓋原有" + (isWeekly[0] ? "每週課表" : "段考考程"),
                "確定要清空原本的" + (isWeekly[0] ? "每週課表" : "段考考程") + "並全部換成這次匯入的資料嗎？",
                () -> commitImport.accept(true)));

        Button closeBtn = host.createSmallChipButton("關閉", false);
        closeBtn.setOnClickListener(v -> sheet.dismiss());
        root.addView(closeBtn, host.createMarginLp(0, host.dp(4), 0, 0));

        sheet.setOnDismissListener(d -> pendingFileCallback = null);
        host.finishBottomSheet(sheet, root);
    }

    private void exportCsvTemplate(boolean weekly) {
        try {
            String csv = weekly ? ScheduleImporter.buildWeeklyTemplateCsv() : ScheduleImporter.buildExamTemplateCsv();
            File f = ApkFileProvider.getScheduleTemplateFile(host);
            boolean ok = ApkFileProvider.writeAtomically(f, csv.getBytes(StandardCharsets.UTF_8));
            if (!ok) {
                Toast.makeText(host, "產生範本失敗", Toast.LENGTH_SHORT).show();
                return;
            }
            Uri uri = ApkFileProvider.getScheduleTemplateUri(host);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/csv");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.putExtra(Intent.EXTRA_TEXT, "HYJ " + (weekly ? "每週課表" : "段考考程") + " Excel CSV 範本");
            share.setClipData(ClipData.newRawUri("HYJ 表格範本", uri));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(share, "分享／用 Excel 開啟範本");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            host.startActivity(chooser);
        } catch (Throwable t) {
            Toast.makeText(host, "無法匯出範本檔", Toast.LENGTH_SHORT).show();
        }
    }

    private void addPreviewLine(LinearLayout box, String text, boolean bold) {
        TextView tv = new TextView(host);
        tv.setText(text);
        tv.setTextColor(bold ? host.textPrimary() : host.textSecondary());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, bold ? 12.5f : 12f);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(tv, host.createMarginLp(0, host.dp(2), 0, host.dp(2)));
    }

    private TextView createModePill(String label, boolean active) {
        TextView tv = new TextView(host);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(host.dp(10), host.dp(9), host.dp(10), host.dp(9));
        styleModePill(tv, active);
        return tv;
    }

    private void styleModePill(TextView tv, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(host.dp(10));
        if (active) {
            bg.setColor(Color.parseColor("#2563EB"));
            tv.setTextColor(Color.WHITE);
        } else {
            bg.setColor(Color.TRANSPARENT);
            tv.setTextColor(host.textSecondary());
        }
        tv.setBackground(bg);
    }
}

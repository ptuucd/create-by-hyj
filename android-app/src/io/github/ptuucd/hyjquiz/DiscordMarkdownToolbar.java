package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact one-tap Discord Markdown formatting toolbar + live preview toggle for any EditText.
 * Keeps raw text untouched in EditText and lets users insert headings, bullets, quotes,
 * inline styles, code badges, and dividers without switching phone keyboards.
 */
public final class DiscordMarkdownToolbar {

    private static final int KEY_EXIT_PREVIEW_TAG = 0x5F4D4450;

    private DiscordMarkdownToolbar() {
    }

    /** Exits preview mode if active so programmatic setText/requestFocus works cleanly. */
    public static void exitPreviewIfActive(EditText editText) {
        if (editText == null) return;
        Object tag = editText.getTag(KEY_EXIT_PREVIEW_TAG);
        if (tag instanceof Runnable) {
            ((Runnable) tag).run();
        }
    }

    /**
     * Builds a vertical wrapper containing:
     *   1. Horizontal scrollable shortcut bar + "👁️ 預覽" toggle button
     *   2. The supplied {@code editText}
     *   3. A hidden live-preview box swapped in when preview mode is active
     */
    public static LinearLayout wrapEditorWithToolbar(Context ctx, EditText editText, boolean darkMode) {
        LinearLayout wrapper = new LinearLayout(ctx);
        wrapper.setOrientation(LinearLayout.VERTICAL);

        LinearLayout barOuter = new LinearLayout(ctx);
        barOuter.setOrientation(LinearLayout.HORIZONTAL);
        barOuter.setGravity(Gravity.CENTER_VERTICAL);

        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);

        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        final List<TextView> formatButtons = new ArrayList<>();

        Object[][] items = new Object[][]{
                {"H1", "line", "# "},
                {"H2", "line", "## "},
                {"H3", "line", "### "},
                {"• 清單", "line", "- "},
                {"❝ 引用", "line", "> "},
                {"B", "wrap", "**"},
                {"I", "wrap", "*"},
                {"U", "wrap", "__"},
                {"S", "wrap", "~~"},
                {"<> 公式", "wrap", "`"},
                {"— 分隔線", "hr", "-----"}
        };

        for (final Object[] def : items) {
            final String label = (String) def[0];
            final String mode = (String) def[1];
            final String token = (String) def[2];

            TextView chip = createToolChip(ctx, label, darkMode, false);
            if ("B".equals(label)) chip.setTypeface(Typeface.DEFAULT_BOLD);
            else if ("I".equals(label)) chip.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.ITALIC));
            else if ("U".equals(label)) chip.setPaintFlags(chip.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            else if ("S".equals(label)) chip.setPaintFlags(chip.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);

            chip.setOnClickListener(v -> {
                if (editText.getVisibility() != View.VISIBLE) return;
                if ("line".equals(mode)) {
                    applyLinePrefix(editText, token);
                } else if ("wrap".equals(mode)) {
                    wrapSelection(editText, token, token);
                } else if ("hr".equals(mode)) {
                    insertDivider(editText);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(ctx, 5);
            btnRow.addView(chip, lp);
            formatButtons.add(chip);
        }

        hsv.addView(btnRow);
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hsvLp.rightMargin = dp(ctx, 6);
        barOuter.addView(hsv, hsvLp);

        final TextView previewToggle = createToolChip(ctx, "👁️ 預覽", darkMode, true);
        barOuter.addView(previewToggle);

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.bottomMargin = dp(ctx, 6);
        wrapper.addView(barOuter, barLp);

        // Live preview box (hidden initially)
        final TextView previewBox = new TextView(ctx);
        previewBox.setTextColor(Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A"));
        previewBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        previewBox.setLineSpacing(dp(ctx, 3.5f), 1f);
        previewBox.setPadding(dp(ctx, 13), dp(ctx, 11), dp(ctx, 13), dp(ctx, 11));
        previewBox.setMinHeight(dp(ctx, 96));
        previewBox.setTextIsSelectable(true);
        GradientDrawable pvBg = new GradientDrawable();
        pvBg.setColor(Color.parseColor(darkMode ? "#162036" : "#F8FAFC"));
        pvBg.setCornerRadius(dp(ctx, 12));
        pvBg.setStroke(dp(ctx, 1), Color.parseColor(darkMode ? "#3B82F6" : "#93C5FD"));
        previewBox.setBackground(pvBg);
        previewBox.setVisibility(View.GONE);

        final boolean[] inPreview = {false};
        final Runnable renderPreview = () -> {
            String raw = editText.getText() != null ? editText.getText().toString() : "";
            if (raw.trim().isEmpty()) {
                previewBox.setText("（尚未輸入內容，點「✏️ 編輯」返回輸入）");
            } else {
                previewBox.setText(DiscordMarkdown.render(raw));
            }
        };
        final Runnable exitPreview = () -> {
            if (!inPreview[0]) return;
            inPreview[0] = false;
            previewBox.setVisibility(View.GONE);
            editText.setVisibility(View.VISIBLE);
            previewToggle.setText("👁️ 預覽");
            for (TextView b : formatButtons) b.setAlpha(1f);
        };
        editText.setTag(KEY_EXIT_PREVIEW_TAG, exitPreview);
        editText.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (inPreview[0]) renderPreview.run();
            }
        });
        previewToggle.setOnClickListener(v -> {
            if (!inPreview[0]) {
                inPreview[0] = true;
                renderPreview.run();
                editText.setVisibility(View.GONE);
                previewBox.setVisibility(View.VISIBLE);
                previewToggle.setText("✏️ 編輯");
                for (TextView b : formatButtons) b.setAlpha(0.38f);
            } else {
                exitPreview.run();
                editText.requestFocus();
            }
        });

        wrapper.addView(editText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrapper.addView(previewBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return wrapper;
    }

    private static TextView createToolChip(Context ctx, String label, boolean darkMode, boolean accent) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 9), dp(ctx, 5), dp(ctx, 9), dp(ctx, 5));
        GradientDrawable bg = new GradientDrawable();
        if (accent) {
            bg.setColor(Color.parseColor(darkMode ? "#1E3A8A" : "#DBEAFE"));
            bg.setStroke(dp(ctx, 1), Color.parseColor(darkMode ? "#3B82F6" : "#93C5FD"));
            tv.setTextColor(Color.parseColor(darkMode ? "#BFDBFE" : "#1D4ED8"));
        } else {
            bg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#F1F5F9"));
            bg.setStroke(dp(ctx, 1), Color.parseColor(darkMode ? "#334155" : "#CBD5E1"));
            tv.setTextColor(Color.parseColor(darkMode ? "#E2E8F0" : "#334155"));
        }
        bg.setCornerRadius(dp(ctx, 8));
        tv.setBackground(bg);
        return tv;
    }

    private static boolean isHeadingPrefix(String prefix) {
        return "# ".equals(prefix) || "## ".equals(prefix) || "### ".equals(prefix);
    }

    static String toggleLinePrefixOnString(String line, String prefix) {
        if (line.startsWith(prefix)) {
            return line.substring(prefix.length());
        }
        if (isHeadingPrefix(prefix)) {
            if (line.startsWith("### ")) return prefix + line.substring(4);
            if (line.startsWith("## ")) return prefix + line.substring(3);
            if (line.startsWith("# ")) return prefix + line.substring(2);
        }
        return prefix + line;
    }

    /** Inserts, replaces (H1/H2/H3), or toggles a line-start prefix on the current line(s). */
    static void applyLinePrefix(EditText et, String prefix) {
        Editable ed = et.getText();
        if (ed == null) return;
        int start = Math.max(0, et.getSelectionStart());
        int end = Math.max(0, et.getSelectionEnd());
        if (start > end) {
            int tmp = start;
            start = end;
            end = tmp;
        }
        String full = ed.toString();
        int lineStart = (start <= 0) ? 0 : (full.lastIndexOf('\n', start - 1) + 1);

        if (start == end) {
            int lineEnd = full.indexOf('\n', lineStart);
            if (lineEnd < 0) lineEnd = full.length();
            String oldLine = full.substring(lineStart, lineEnd);
            String newLine = toggleLinePrefixOnString(oldLine, prefix);
            int delta = newLine.length() - oldLine.length();
            ed.replace(lineStart, lineEnd, newLine);
            int newPos = Math.max(lineStart, start + delta);
            et.setSelection(Math.min(newPos, ed.length()));
        } else {
            int effEnd = (end > start && end <= full.length() && full.charAt(end - 1) == '\n') ? (end - 1) : end;
            int lineEnd = full.indexOf('\n', effEnd);
            if (lineEnd < 0) lineEnd = full.length();
            String block = full.substring(lineStart, lineEnd);
            String[] lines = block.split("\n", -1);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.length; i++) {
                if (i > 0) sb.append('\n');
                sb.append(toggleLinePrefixOnString(lines[i], prefix));
            }
            ed.replace(lineStart, lineEnd, sb.toString());
            et.setSelection(Math.min(lineStart + sb.length(), ed.length()));
        }
        et.requestFocus();
    }

    /** Wraps selection with prefix/suffix, toggles off if already wrapped, or inserts empty pair with cursor centered. */
    static void wrapSelection(EditText et, String prefix, String suffix) {
        Editable ed = et.getText();
        if (ed == null) return;
        int start = Math.max(0, et.getSelectionStart());
        int end = Math.max(0, et.getSelectionEnd());
        if (start > end) {
            int tmp = start;
            start = end;
            end = tmp;
        }
        int pLen = prefix.length();
        int sLen = suffix.length();
        if (start == end) {
            ed.insert(start, prefix + suffix);
            et.setSelection(Math.min(start + pLen, ed.length()));
        } else {
            String full = ed.toString();
            String selected = full.substring(start, end);
            // Toggle OFF if surrounding tokens match (prevents double-tap ****text****)
            if (start >= pLen && end + sLen <= full.length()
                    && full.regionMatches(start - pLen, prefix, 0, pLen)
                    && full.regionMatches(end, suffix, 0, sLen)) {
                ed.replace(start - pLen, end + sLen, selected);
                et.setSelection(Math.min(start - pLen, ed.length()), Math.min(end - pLen, ed.length()));
            } else if (selected.length() >= pLen + sLen
                    && selected.startsWith(prefix) && selected.endsWith(suffix)) {
                String inner = selected.substring(pLen, selected.length() - sLen);
                ed.replace(start, end, inner);
                et.setSelection(Math.min(start, ed.length()), Math.min(start + inner.length(), ed.length()));
            } else {
                ed.replace(start, end, prefix + selected + suffix);
                et.setSelection(
                        Math.min(start + pLen, ed.length()),
                        Math.min(start + pLen + selected.length(), ed.length()));
            }
        }
        et.requestFocus();
    }

    /** Inserts a clean horizontal divider line at the cursor. */
    static void insertDivider(EditText et) {
        Editable ed = et.getText();
        if (ed == null) return;
        int pos = Math.max(0, et.getSelectionStart());
        String full = ed.toString();
        boolean needLeadingNl = pos > 0 && full.charAt(pos - 1) != '\n';
        String insert = (needLeadingNl ? "\n" : "") + "-----\n";
        ed.insert(pos, insert);
        et.setSelection(Math.min(pos + insert.length(), ed.length()));
        et.requestFocus();
    }

    private static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}

package io.github.ptuucd.hyjquiz;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;

import java.util.ArrayList;
import java.util.List;

/**
 * Discord-flavoured mini markdown shared across every place where users enter text to save or publish.
 *
 * Supported syntax (raw text is ALWAYS stored unchanged; formatting is applied only on display):
 *   "# " / "## " / "### "  headings (a space after '#' is REQUIRED; "##title" stays literal)
 *   "- "                   bullet list (a space after '-' is REQUIRED; supports 2-space nested indent)
 *   "-----" (3+ dashes)    horizontal divider line
 *   **bold**  *italic*  ***bold italic***  __underline__  (supports nesting e.g. __**text**__)
 *   backslash escapes: \* \_ \# \- \\
 *
 * Single underscores (e.g. V_th, R_1) are intentionally left literal so EE formulas stay intact.
 * The parser core uses pure Java (no android.* classes) so it can be unit tested on a standard JVM.
 */
public final class DiscordMarkdown {

    public static final String EDITOR_HINT =
            "支援 Discord 語法：# 大標題、## 中標題、### 小標題、- 清單、**粗體**、*斜體*、"
                    + "***粗斜體***、__底線__、----- 分隔線（# 與 - 後面需加空格）";

    static final int T_NORMAL = 0;
    static final int T_H1 = 1;
    static final int T_H2 = 2;
    static final int T_H3 = 3;
    static final int T_BULLET = 4;
    static final int T_HR = 5;

    static final class Run {
        final String text;
        final boolean bold;
        final boolean italic;
        final boolean underline;

        Run(String text, boolean bold, boolean italic, boolean underline) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
        }
    }

    static final class Line {
        int type = T_NORMAL;
        int indent = 0;
        final List<Run> runs = new ArrayList<>();
    }

    private DiscordMarkdown() {
    }

    // ==================== Android rendering ====================

    /** Renders raw user text into styled Android spans. Plain text without markup is returned as-is. */
    public static CharSequence render(String raw) {
        return renderInternal(raw, true);
    }

    /**
     * Renders raw text with a literal leading prefix (e.g. "💬 " or "📖 範圍：") so line-start syntax
     * like "# " or "- " in {@code raw} still works without being blocked by the prefix.
     */
    public static CharSequence renderWithPrefix(String prefix, String raw) {
        String p = prefix != null ? prefix : "";
        if (raw == null || raw.isEmpty()) return p;
        if (!mayContainMarkup(raw)) return p + raw;
        CharSequence body = renderInternal(raw, true);
        if (p.isEmpty()) return body;
        SpannableStringBuilder sb = new SpannableStringBuilder(p);
        sb.append(body);
        return sb;
    }

    /**
     * Notification-safe rendering: keeps bold/italic/underline/bullets/dividers without large font-size
     * or hardcoded color spans so OS light & dark notification shades remain crisp.
     */
    public static CharSequence renderNotification(String raw) {
        return renderInternal(raw, false);
    }

    private static CharSequence renderInternal(String raw, boolean allowHeadingSizeAndColor) {
        if (raw == null || raw.isEmpty()) return "";
        if (!mayContainMarkup(raw)) return raw;
        List<Line> lines;
        try {
            lines = parse(raw);
        } catch (Throwable t) {
            return raw;
        }
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int li = 0; li < lines.size(); li++) {
            Line line = lines.get(li);
            if (li > 0) sb.append('\n');
            int lineStart = sb.length();
            if (line.type == T_HR) {
                sb.append("──────────────");
                if (allowHeadingSizeAndColor) {
                    sb.setSpan(new ForegroundColorSpan(Color.parseColor("#94A3B8")), lineStart, sb.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                continue;
            }
            if (line.type == T_BULLET) {
                for (int k = 0; k < line.indent; k++) sb.append("  ");
                sb.append("•  ");
            }
            int contentStart = sb.length();
            for (Run r : line.runs) {
                if (r.text.isEmpty()) continue;
                int s = sb.length();
                sb.append(r.text);
                int e = sb.length();
                if (r.bold && r.italic) {
                    sb.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (r.bold) {
                    sb.setSpan(new StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (r.italic) {
                    sb.setSpan(new StyleSpan(Typeface.ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (r.underline) {
                    sb.setSpan(new UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            int end = sb.length();
            if (line.type >= T_H1 && line.type <= T_H3 && end > contentStart) {
                if (allowHeadingSizeAndColor) {
                    float size = line.type == T_H1 ? 1.5f : (line.type == T_H2 ? 1.3f : 1.15f);
                    sb.setSpan(new RelativeSizeSpan(size), contentStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                sb.setSpan(new StyleSpan(Typeface.BOLD), contentStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return sb;
    }

    /** Plain-text version (markers removed) for plain titles, toasts, or fallback slots. */
    public static String strip(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (!mayContainMarkup(raw)) return raw;
        StringBuilder sb = new StringBuilder();
        List<Line> lines = parse(raw);
        for (int li = 0; li < lines.size(); li++) {
            Line line = lines.get(li);
            if (li > 0) sb.append('\n');
            if (line.type == T_HR) {
                sb.append("──────────────");
                continue;
            }
            if (line.type == T_BULLET) {
                for (int k = 0; k < line.indent; k++) sb.append("  ");
                sb.append("• ");
            }
            for (Run r : line.runs) sb.append(r.text);
        }
        return sb.toString();
    }

    static boolean mayContainMarkup(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '*' || c == '_' || c == '#' || c == '-' || c == '\\') return true;
        }
        return false;
    }

    // ==================== Pure-Java parser core ====================

    static List<Line> parse(String raw) {
        String text = raw.replace("\r\n", "\n").replace('\r', '\n');
        String[] rows = text.split("\n", -1);
        List<Line> out = new ArrayList<>(rows.length);
        for (String row : rows) out.add(parseLine(row));
        return out;
    }

    static Line parseLine(String row) {
        Line line = new Line();
        int ind = 0;
        while (ind < row.length() && row.charAt(ind) == ' ') ind++;
        String rest = row.substring(ind);

        if (isHorizontalRule(rest)) {
            line.type = T_HR;
            return line;
        }
        if (ind == 0) {
            int level = 0;
            String content = null;
            if (rest.startsWith("### ")) {
                level = T_H3;
                content = rest.substring(4);
            } else if (rest.startsWith("## ")) {
                level = T_H2;
                content = rest.substring(3);
            } else if (rest.startsWith("# ")) {
                level = T_H1;
                content = rest.substring(2);
            }
            if (content != null && !content.trim().isEmpty()) {
                line.type = level;
                parseInline(content.trim(), false, false, false, line.runs);
                return line;
            }
        }
        if (rest.startsWith("- ") && !rest.substring(2).trim().isEmpty()) {
            line.type = T_BULLET;
            line.indent = Math.min(3, ind / 2);
            parseInline(rest.substring(2).trim(), false, false, false, line.runs);
            return line;
        }
        line.type = T_NORMAL;
        parseInline(row, false, false, false, line.runs);
        return line;
    }

    static boolean isHorizontalRule(String rest) {
        String t = rest.trim();
        if (t.length() < 3) return false;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) != '-') return false;
        }
        return true;
    }

    static void parseInline(String s, boolean bold, boolean italic, boolean underline, List<Run> out) {
        StringBuilder buf = new StringBuilder();
        int n = s.length();
        int p = 0;
        while (p < n) {
            char c = s.charAt(p);
            if (c == '\\' && p + 1 < n && "\\*_#-".indexOf(s.charAt(p + 1)) >= 0) {
                buf.append(s.charAt(p + 1));
                p += 2;
                continue;
            }
            if (c == '*') {
                if (s.startsWith("***", p)) {
                    int start3 = p + 3;
                    if (start3 < n && !Character.isWhitespace(s.charAt(start3))) {
                        int close3 = findClose(s, "***", start3);
                        if (close3 > start3) {
                            flush(buf, bold, italic, underline, out);
                            parseInline(s.substring(start3, close3), true, true, underline, out);
                            p = close3 + 3;
                            continue;
                        }
                        // Support mixed nesting like "***bold** and italic*" or "***italic* and bold**"
                        int close2 = findClose(s, "**", start3);
                        int close1 = findClose(s, "*", start3);
                        if (close2 > start3 && close1 > close2) {
                            flush(buf, bold, italic, underline, out);
                            parseInline(s.substring(p + 1, close1), bold, true, underline, out);
                            p = close1 + 1;
                            continue;
                        }
                        if (close1 > start3 && close2 > close1) {
                            flush(buf, bold, italic, underline, out);
                            parseInline(s.substring(p + 2, close2), true, italic, underline, out);
                            p = close2 + 2;
                            continue;
                        }
                    }
                    // Unclosed triple asterisk: emit one literal '*' so trailing **...** or *...* can still match
                    buf.append('*');
                    p++;
                    continue;
                }
                if (s.startsWith("**", p)) {
                    int start2 = p + 2;
                    if (start2 < n && !Character.isWhitespace(s.charAt(start2))) {
                        int close2 = findClose(s, "**", start2);
                        if (close2 > start2) {
                            flush(buf, bold, italic, underline, out);
                            parseInline(s.substring(start2, close2), true, italic, underline, out);
                            p = close2 + 2;
                            continue;
                        }
                    }
                    buf.append('*');
                    p++;
                    continue;
                }
                int start1 = p + 1;
                if (start1 < n && !Character.isWhitespace(s.charAt(start1))) {
                    int close1 = findClose(s, "*", start1);
                    if (close1 > start1) {
                        flush(buf, bold, italic, underline, out);
                        parseInline(s.substring(start1, close1), bold, true, underline, out);
                        p = close1 + 1;
                        continue;
                    }
                }
                buf.append('*');
                p++;
                continue;
            }
            if (c == '_' && s.startsWith("__", p)) {
                int startU = p + 2;
                if (startU < n && !Character.isWhitespace(s.charAt(startU))) {
                    int closeU = findClose(s, "__", startU);
                    if (closeU > startU) {
                        flush(buf, bold, italic, underline, out);
                        parseInline(s.substring(startU, closeU), bold, italic, true, out);
                        p = closeU + 2;
                        continue;
                    }
                }
                buf.append('_');
                p++;
                continue;
            }
            buf.append(c);
            p++;
        }
        flush(buf, bold, italic, underline, out);
    }

    private static void flush(StringBuilder buf, boolean b, boolean i, boolean u, List<Run> out) {
        if (buf.length() > 0) {
            out.add(new Run(buf.toString(), b, i, u));
            buf.setLength(0);
        }
    }

    private static int findClose(String s, String d, int from) {
        int n = s.length();
        int j = from;
        while (j <= n - d.length()) {
            char c = s.charAt(j);
            if (c == '\\') {
                j += 2;
                continue;
            }
            if (s.startsWith(d, j) && j > from && !Character.isWhitespace(s.charAt(j - 1))) {
                if (d.equals("*")) {
                    // A lone '*' closer must not be part of a longer '**' run.
                    int run = 1;
                    while (j + run < n && s.charAt(j + run) == '*') run++;
                    if (run == 1) return j;
                    j += run;
                    continue;
                }
                return j;
            }
            if (c == '*' && d.equals("*")) {
                int run = 1;
                while (j + run < n && s.charAt(j + run) == '*') run++;
                j += run;
                continue;
            }
            j++;
        }
        return -1;
    }
}

package io.github.ptuucd.hyjquiz;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;

import java.util.ArrayList;
import java.util.List;

/**
 * Discord-flavoured mini markdown shared across every place where users enter text to save or publish.
 *
 * Supported syntax (raw text is ALWAYS stored unchanged; formatting is applied only on display):
 *   "# " / "## " / "### "  headings (a space after '#' is REQUIRED; "##title" stays literal)
 *   "- "                   bullet list (a space after '-' is REQUIRED; supports 2-space nested indent)
 *   "> "                   blockquote (a space after '>' is REQUIRED; accented left bar)
 *   "-----" (3+ dashes)    horizontal divider line
 *   **bold**  *italic*  ***bold italic***  __underline__  ~~strikethrough~~  `inline code/formula`
 *   backslash escapes: \* \_ \# \- \~ \` \> \\
 *
 * Single underscores (e.g. V_th, R_1) and single tildes (e.g. Ch.4~Ch.6) are intentionally left literal
 * so electrical engineering formulas and chapter ranges stay intact.
 * The parser core uses pure Java (no android.* classes) so it can be unit tested on a standard JVM.
 */
public final class DiscordMarkdown {

    public static final String EDITOR_HINT =
            "支援 Discord 語法：# / ## / ###（需加空格）、- 清單、> 引用、**粗體**、*斜體*、"
                    + "***粗斜體***、__底線__、~~刪除線~~、`公式`、----- 分隔線";

    static final int T_NORMAL = 0;
    static final int T_H1 = 1;
    static final int T_H2 = 2;
    static final int T_H3 = 3;
    static final int T_BULLET = 4;
    static final int T_HR = 5;
    static final int T_QUOTE = 6;

    static final class Run {
        final String text;
        final boolean bold;
        final boolean italic;
        final boolean underline;
        final boolean strike;
        final boolean code;

        Run(String text, boolean bold, boolean italic, boolean underline, boolean strike, boolean code) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
            this.strike = strike;
            this.code = code;
        }
    }

    static final class Line {
        int type = T_NORMAL;
        int indent = 0;
        final List<Run> runs = new ArrayList<>();
    }

    /** Crisp vertical quote bar compatible across API 24-35 (works in TextView & StaticLayout). */
    private static final class QuoteBarSpan implements LeadingMarginSpan {
        private final int barColor;
        private final int stripePx;
        private final int gapPx;

        QuoteBarSpan(int barColor, int stripePx, int gapPx) {
            this.barColor = barColor;
            this.stripePx = stripePx;
            this.gapPx = gapPx;
        }

        @Override
        public int getLeadingMargin(boolean first) {
            return stripePx + gapPx;
        }

        @Override
        public void drawLeadingMargin(Canvas c, Paint p, int x, int dir, int top, int baseline,
                                      int bottom, CharSequence text, int start, int end,
                                      boolean first, Layout layout) {
            Paint.Style oldStyle = p.getStyle();
            int oldColor = p.getColor();
            p.setStyle(Paint.Style.FILL);
            p.setColor(barColor);
            float left = dir >= 0 ? x : (x - stripePx);
            c.drawRect(left, top + 2, left + stripePx, bottom - 2, p);
            p.setStyle(oldStyle);
            p.setColor(oldColor);
        }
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
     * like "# ", "- ", or "> " in {@code raw} still works without being blocked by the prefix.
     */
    public static CharSequence renderWithPrefix(String prefix, String raw) {
        String p = prefix != null ? prefix : "";
        if (raw == null || raw.isEmpty()) return p;
        if (!mayContainMarkup(raw)) return p + raw;
        boolean inlineFirstQuote = !p.isEmpty() && !p.endsWith("\n");
        CharSequence body = renderInternal(raw, true, inlineFirstQuote);
        if (p.isEmpty()) return body;
        SpannableStringBuilder sb = new SpannableStringBuilder(p);
        sb.append(body);
        return sb;
    }

    /**
     * Notification-safe rendering: keeps bold/italic/underline/strikethrough/monospace/bullets/quotes/dividers
     * without large font-size or fixed background spans so OS light & dark notification shades stay crisp.
     */
    public static CharSequence renderNotification(String raw) {
        return renderInternal(raw, false, false);
    }

    private static CharSequence renderInternal(String raw, boolean allowRichLayoutSpans) {
        return renderInternal(raw, allowRichLayoutSpans, false);
    }

    private static CharSequence renderInternal(String raw, boolean allowRichLayoutSpans, boolean inlineFirstLineQuote) {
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
            boolean hasNextLine = (li < lines.size() - 1);
            int lineStart = sb.length();
            if (line.type == T_HR) {
                sb.append("──────────────");
                if (allowRichLayoutSpans) {
                    sb.setSpan(new ForegroundColorSpan(Color.parseColor("#94A3B8")), lineStart, sb.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (hasNextLine) sb.append('\n');
                continue;
            }
            boolean useParagraphQuoteSpan = (line.type == T_QUOTE && allowRichLayoutSpans
                    && !(li == 0 && inlineFirstLineQuote));
            if (line.type == T_BULLET) {
                for (int k = 0; k < line.indent; k++) sb.append("  ");
                sb.append("•  ");
            } else if (line.type == T_QUOTE && !useParagraphQuoteSpan) {
                sb.append("▎ ");
            }
            int contentStart = sb.length();
            for (Run r : line.runs) {
                if (r.text.isEmpty()) continue;
                int s = sb.length();
                if (r.code && allowRichLayoutSpans) {
                    sb.append(' ').append(r.text).append(' ');
                } else {
                    sb.append(r.text);
                }
                int e = sb.length();
                if (r.code) {
                    sb.setSpan(new TypefaceSpan("monospace"), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if (allowRichLayoutSpans) {
                        sb.setSpan(new BackgroundColorSpan(Color.argb(42, 100, 116, 139)), s, e,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        sb.setSpan(new RelativeSizeSpan(0.92f), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    continue;
                }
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
                if (r.strike) {
                    sb.setSpan(new StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            int end = sb.length();
            if (line.type >= T_H1 && line.type <= T_H3 && end > contentStart) {
                if (allowRichLayoutSpans) {
                    float size = line.type == T_H1 ? 1.48f : (line.type == T_H2 ? 1.28f : 1.14f);
                    sb.setSpan(new RelativeSizeSpan(size), contentStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                sb.setSpan(new StyleSpan(Typeface.BOLD), contentStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            // Append trailing '\n' BEFORE applying ParagraphStyle (QuoteBarSpan) so span ends at a legal paragraph boundary
            if (hasNextLine) {
                sb.append('\n');
            }
            int paraEnd = sb.length();
            if (useParagraphQuoteSpan && end > lineStart) {
                float density = 2.5f;
                try {
                    density = Resources.getSystem().getDisplayMetrics().density;
                } catch (Throwable ignored) {
                }
                int stripePx = Math.max(3, Math.round(3f * density));
                int gapPx = Math.max(8, Math.round(8f * density));
                sb.setSpan(new QuoteBarSpan(Color.parseColor("#3B82F6"), stripePx, gapPx),
                        lineStart, paraEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return sb;
    }

    /** Plain-text version (markers removed) for search indexing, widgets, and plain summaries. */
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
            } else if (line.type == T_QUOTE) {
                sb.append("▎ ");
            }
            for (Run r : line.runs) sb.append(r.text);
        }
        return sb.toString();
    }

    static boolean mayContainMarkup(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '*' || c == '_' || c == '#' || c == '-' || c == '\\'
                    || c == '~' || c == '`' || c == '>') {
                return true;
            }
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
                parseInline(content.trim(), false, false, false, false, line.runs);
                return line;
            }
        }
        if (rest.startsWith("> ") && !rest.substring(2).trim().isEmpty()) {
            line.type = T_QUOTE;
            parseInline(rest.substring(2).trim(), false, false, false, false, line.runs);
            return line;
        }
        if (rest.startsWith("- ") && !rest.substring(2).trim().isEmpty()) {
            line.type = T_BULLET;
            line.indent = Math.min(3, ind / 2);
            parseInline(rest.substring(2).trim(), false, false, false, false, line.runs);
            return line;
        }
        line.type = T_NORMAL;
        parseInline(row, false, false, false, false, line.runs);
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

    static void parseInline(String s, boolean bold, boolean italic, boolean underline, boolean strike, List<Run> out) {
        StringBuilder buf = new StringBuilder();
        int n = s.length();
        int p = 0;
        while (p < n) {
            char c = s.charAt(p);
            if (c == '\\' && p + 1 < n && "\\*_#-~`>".indexOf(s.charAt(p + 1)) >= 0) {
                buf.append(s.charAt(p + 1));
                p += 2;
                continue;
            }
            // Protect inline URLs (https://... / http://...) so __, ~~, *, ` inside URLs stay intact
            if ((c == 'h' || c == 'H') && (s.regionMatches(true, p, "https://", 0, 8)
                    || s.regionMatches(true, p, "http://", 0, 7))) {
                int uEnd = p;
                while (uEnd < n) {
                    char uc = s.charAt(uEnd);
                    if (Character.isWhitespace(uc) || uc == '<' || uc == '>' || uc == '"' || uc == '\''
                            || uc == '(' || uc == ')' || uc == '[' || uc == ']' || uc == '{' || uc == '}'
                            || uc >= 0x3000) {
                        break;
                    }
                    uEnd++;
                }
                while (uEnd > p && ".,;:!?".indexOf(s.charAt(uEnd - 1)) >= 0) uEnd--;
                buf.append(s, p, uEnd);
                p = uEnd;
                continue;
            }
            // Inline code/formula: `literal` (no markdown parsed inside backticks!)
            if (c == '`') {
                int closeTick = s.indexOf('`', p + 1);
                if (closeTick > p + 1) {
                    String inner = s.substring(p + 1, closeTick);
                    if (!inner.trim().isEmpty()) {
                        flush(buf, bold, italic, underline, strike, out);
                        out.add(new Run(inner, false, false, false, false, true));
                        p = closeTick + 1;
                        continue;
                    }
                }
                buf.append('`');
                p++;
                continue;
            }
            if (c == '*') {
                if (s.startsWith("***", p)) {
                    int start3 = p + 3;
                    if (start3 < n && !Character.isWhitespace(s.charAt(start3))) {
                        int close3 = findClose(s, "***", start3);
                        if (close3 > start3) {
                            flush(buf, bold, italic, underline, strike, out);
                            parseInline(s.substring(start3, close3), true, true, underline, strike, out);
                            p = close3 + 3;
                            continue;
                        }
                        int close2 = findClose(s, "**", start3);
                        int close1 = findClose(s, "*", start3);
                        if (close2 > start3 && close1 > close2) {
                            flush(buf, bold, italic, underline, strike, out);
                            parseInline(s.substring(p + 1, close1), bold, true, underline, strike, out);
                            p = close1 + 1;
                            continue;
                        }
                        if (close1 > start3 && close2 > close1) {
                            flush(buf, bold, italic, underline, strike, out);
                            parseInline(s.substring(p + 2, close2), true, italic, underline, strike, out);
                            p = close2 + 2;
                            continue;
                        }
                    }
                    buf.append('*');
                    p++;
                    continue;
                }
                if (s.startsWith("**", p)) {
                    int start2 = p + 2;
                    if (start2 < n && !Character.isWhitespace(s.charAt(start2))) {
                        int close2 = findClose(s, "**", start2);
                        if (close2 > start2) {
                            flush(buf, bold, italic, underline, strike, out);
                            parseInline(s.substring(start2, close2), true, italic, underline, strike, out);
                            p = close2 + 2;
                            continue;
                        }
                    }
                    // Unclosed '**' stays literal so the second '*' never steals a trailing *italic*
                    buf.append("**");
                    p += 2;
                    continue;
                }
                int start1 = p + 1;
                if (start1 < n && !Character.isWhitespace(s.charAt(start1))) {
                    int close1 = findClose(s, "*", start1);
                    if (close1 > start1) {
                        flush(buf, bold, italic, underline, strike, out);
                        parseInline(s.substring(start1, close1), bold, true, underline, strike, out);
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
                        flush(buf, bold, italic, underline, strike, out);
                        parseInline(s.substring(startU, closeU), bold, italic, true, strike, out);
                        p = closeU + 2;
                        continue;
                    }
                }
                buf.append('_');
                p++;
                continue;
            }
            if (c == '~' && s.startsWith("~~", p)) {
                int startS = p + 2;
                if (startS < n && !Character.isWhitespace(s.charAt(startS))) {
                    int closeS = findClose(s, "~~", startS);
                    if (closeS > startS) {
                        flush(buf, bold, italic, underline, strike, out);
                        parseInline(s.substring(startS, closeS), bold, italic, underline, true, out);
                        p = closeS + 2;
                        continue;
                    }
                }
                buf.append('~');
                p++;
                continue;
            }
            buf.append(c);
            p++;
        }
        flush(buf, bold, italic, underline, strike, out);
    }

    private static void flush(StringBuilder buf, boolean b, boolean i, boolean u, boolean st, List<Run> out) {
        if (buf.length() > 0) {
            out.add(new Run(buf.toString(), b, i, u, st, false));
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
            // Skip inline code spans so markers inside `...` never close outer formatting
            if (c == '`') {
                int endTick = s.indexOf('`', j + 1);
                if (endTick > j + 1) {
                    j = endTick + 1;
                    continue;
                }
            }
            if (s.startsWith(d, j) && j > from && !Character.isWhitespace(s.charAt(j - 1))) {
                if (d.equals("*")) {
                    int run = 1;
                    while (j + run < n && s.charAt(j + run) == '*') run++;
                    if (run == 1) return j;
                    // Support *italic **bold***: allow outer '*' to close at end of '***' if inner '**' opened
                    if (run == 3 && hasInnerOpener(s, "**", from, j)) return j + 2;
                    j += run;
                    continue;
                }
                if (d.equals("**")) {
                    int run = 2;
                    while (j + run < n && s.charAt(j + run) == '*') run++;
                    // Support **bold *italic***: let inner '*' take the first '*' and outer '**' close at j+1
                    if (run == 3 && hasInnerOpener(s, "*", from, j)) return j + 1;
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

    private static boolean hasInnerOpener(String s, String marker, int from, int to) {
        for (int k = from; k <= to - marker.length(); k++) {
            char c = s.charAt(k);
            if (c == '\\') { k++; continue; }
            if (c == '`') {
                int endTick = s.indexOf('`', k + 1);
                if (endTick > k + 1 && endTick < to) { k = endTick; continue; }
            }
            if (c == '*') {
                int run = 1;
                while (k + run < to && s.charAt(k + run) == '*') run++;
                if (run == marker.length() && k + run < to && !Character.isWhitespace(s.charAt(k + run))) {
                    return true;
                }
                k += run - 1;
            }
        }
        return false;
    }
}

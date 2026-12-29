package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.net.Uri;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Zero-dependency AI-prompt generator & universal table importer for HYJ StudyHub:
 * - Provides copy-pasteable AI prompts for ChatGPT / Gemini / Claude to turn any photo or text
 *   of a weekly class timetable or exam schedule into a clean Excel (.xlsx / .csv) or CSV block.
 * - Natively parses real Excel .xlsx workbooks (ZipInputStream + XML DOM), .csv / .tsv files,
 *   Excel copy-paste TSV, and Markdown pipe tables.
 * - Supports both 4-column list format AND 2D Mon-Fri matrix format for weekly timetables,
 *   plus Excel serial dates/times, ROC dates (e.g. 115/01/15), and combined time ranges.
 */
public final class ScheduleImporter {

    private static final int MAX_IMPORT_BYTES = 4 * 1024 * 1024; // 4 MB safety cap
    private static final int MAX_XML_ENTRY_BYTES = 4 * 1024 * 1024;

    private static final Pattern CELL_REF_PATTERN = Pattern.compile("^([A-Za-z]+)([0-9]+)$");
    private static final Pattern TIME_RANGE_PATTERN = Pattern.compile(
            "([0-2]?[0-9])\\s*[:：點時]\\s*([0-5]?[0-9])\\s*(?:分)?\\s*[-~～至到—–]\\s*([0-2]?[0-9])\\s*[:：點時]\\s*([0-5]?[0-9])");
    private static final Pattern SINGLE_TIME_PATTERN = Pattern.compile(
            "([0-2]?[0-9])\\s*[:：點時]\\s*([0-5]?[0-9])");
    private static final Pattern FULL_DATE_PATTERN = Pattern.compile(
            "([0-9]{2,4})\\s*[/\\-.年]\\s*([0-9]{1,2})\\s*[/\\-.月]\\s*([0-9]{1,2})");
    private static final Pattern SHORT_DATE_PATTERN = Pattern.compile(
            "([0-9]{1,2})\\s*[/\\-.月]\\s*([0-9]{1,2})");

    public static final class ParseResult<T> {
        public final List<T> items = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
        public int skippedRows = 0;
        public String detectedFormat = "";
    }

    private ScheduleImporter() {
    }

    // ==================== AI Prompts ====================

    public static String getWeeklyTimetableAiPrompt() {
        return "請幫我把我提供的課表（圖片或文字）轉換成「HYJ 刷題 App」可匯入的標準格式。\n"
                + "【輸出欄位（共 4 欄，請保留標題列）】：\n"
                + "星期,節次,科目,教室備註\n\n"
                + "【格式規則】：\n"
                + "1. 「星期」請填 1~5（代表週一到週五，或填 週一~週五）。\n"
                + "2. 「節次」請填 1~8（第 1 節到第 8 節）。\n"
                + "3. 「科目」必填；空堂、午休、掃地時間請直接省略不要輸出。\n"
                + "4. 「教室備註」選填（例如教室編號或老師姓名，若無請留空；內容不可含半形逗號）。\n"
                + "5. 請直接給我一段乾淨的 CSV 純文字（方便我一鍵複製貼進 App），如果你支援產生檔案，也可以順便匯出成 Excel (.xlsx 或 .csv) 檔讓我下載匯入！\n\n"
                + "【範例】：\n"
                + "星期,節次,科目,教室備註\n"
                + "1,1,基本電學,電一忠\n"
                + "1,2,數位邏輯,邏輯教室\n"
                + "2,3,工業配線,實習工廠";
    }

    public static String getExamScheduleAiPrompt() {
        return "請幫我把我提供的段考／小考考程表（圖片或文字）轉換成「HYJ 刷題 App」可匯入的標準格式。\n"
                + "【輸出欄位（共 6 欄，請保留標題列）】：\n"
                + "日期,節次,開始時間,結束時間,科目,考試範圍\n\n"
                + "【格式規則】：\n"
                + "1. 「日期」請用西元年 YYYY/MM/DD（例如 2027/01/15；若是民國年請自動加 1911 換算）。\n"
                + "2. 「節次」填 第1節、第2節…（或早自習／第3節）。\n"
                + "3. 「開始時間」與「結束時間」請用 24 小時制 HH:MM（例如 08:10 與 09:00）。\n"
                + "4. 「科目」必填；「考試範圍」選填（沒有寫就留空；內容若有逗號請改用頓號、）。\n"
                + "5. 請直接給我一段乾淨的 CSV 純文字（方便我複製貼進 App），如果你支援產生檔案，也可以順便匯出成 Excel (.xlsx 或 .csv) 檔讓我下載匯入！\n\n"
                + "【範例】：\n"
                + "日期,節次,開始時間,結束時間,科目,考試範圍\n"
                + "2027/01/15,第1節,08:10,09:00,數位邏輯,Ch.4~Ch.6 卡諾圖\n"
                + "2027/01/15,第2節,09:10,10:00,基本電學,Ch.5 串並聯電路";
    }

    public static String buildWeeklyTemplateCsv() {
        return "\uFEFF星期,節次,科目,教室備註\n"
                + "1,1,基本電學,電一忠\n"
                + "1,2,基本電學,電一忠\n"
                + "1,3,數位邏輯,邏輯教室\n"
                + "2,1,工業配線,實習工廠\n"
                + "3,2,國文,電一忠\n";
    }

    public static String buildExamTemplateCsv() {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, 7);
        String d1 = String.format(Locale.US, "%04d/%02d/%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
        c.add(Calendar.DAY_OF_MONTH, 1);
        String d2 = String.format(Locale.US, "%04d/%02d/%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
        return "\uFEFF日期,節次,開始時間,結束時間,科目,考試範圍\n"
                + d1 + ",第1節,08:10,09:00,數位邏輯,Ch.4~Ch.6\n"
                + d1 + ",第2節,09:10,10:00,基本電學,Ch.5~Ch.6\n"
                + d2 + ",第1節,08:10,09:00,工業配線,控制線路\n";
    }

    // ==================== File / Stream Readers ====================

    public static List<List<String>> readRowsFromUri(Context ctx, Uri uri) throws Exception {
        if (ctx == null || uri == null) {
            throw new IllegalArgumentException("無效的檔案來源");
        }
        byte[] bytes;
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IllegalArgumentException("無法讀取檔案內容");
            bytes = readBoundedBytes(is, MAX_IMPORT_BYTES);
        }
        if (bytes.length == 0) {
            throw new IllegalArgumentException("檔案是空的");
        }
        // Check ZIP magic bytes (PK\x03\x04) for real Excel .xlsx workbook
        if (bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K' && bytes[2] == 3 && bytes[3] == 4) {
            return readXlsxRows(new ByteArrayInputStream(bytes));
        }
        // Check legacy binary .xls (OLE2 compound file) -> clear guidance
        if (bytes.length >= 4 && (bytes[0] & 0xFF) == 0xD0 && (bytes[1] & 0xFF) == 0xCF
                && (bytes[2] & 0xFF) == 0x11 && (bytes[3] & 0xFF) == 0xE0) {
            throw new IllegalArgumentException("此為舊版 .xls 格式，請改存為 .xlsx 或 .csv（或直接貼上表格文字）");
        }
        String text = decodeTextAuto(bytes);
        return parseTextRows(text);
    }

    /**
     * Parses a standard Excel .xlsx workbook (first worksheet) without any external library.
     */
    public static List<List<String>> readXlsxRows(InputStream xlsxStream) throws Exception {
        byte[] sharedStringsXml = null;
        byte[] firstSheetXml = null;
        String firstSheetName = null;

        try (ZipInputStream zis = new ZipInputStream(xlsxStream)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName().replace('\\', '/').toLowerCase(Locale.US);
                if ("xl/sharedstrings.xml".equals(name)) {
                    sharedStringsXml = readBoundedBytes(zis, MAX_XML_ENTRY_BYTES);
                } else if (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml")) {
                    if (firstSheetXml == null || "xl/worksheets/sheet1.xml".equals(name)
                            || (firstSheetName != null && name.compareTo(firstSheetName) < 0)) {
                        firstSheetXml = readBoundedBytes(zis, MAX_XML_ENTRY_BYTES);
                        firstSheetName = name;
                    }
                }
                zis.closeEntry();
            }
        }
        if (firstSheetXml == null) {
            throw new IllegalArgumentException("找不到 Excel 工作表內容，請確認檔案為標準 .xlsx");
        }

        List<String> sharedStrings = sharedStringsXml != null
                ? parseSharedStringsXml(sharedStringsXml)
                : Collections.emptyList();
        return parseWorksheetXml(firstSheetXml, sharedStrings);
    }

    private static Document parseXmlSafely(byte[] xmlBytes) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(false);
        try {
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Throwable ignored) {
        }
        try {
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        } catch (Throwable ignored) {
        }
        DocumentBuilder db = dbf.newDocumentBuilder();
        return db.parse(new ByteArrayInputStream(xmlBytes));
    }

    private static List<String> parseSharedStringsXml(byte[] xmlBytes) throws Exception {
        List<String> out = new ArrayList<>();
        Document doc = parseXmlSafely(xmlBytes);
        NodeList sis = doc.getElementsByTagName("si");
        for (int i = 0; i < sis.getLength(); i++) {
            Element si = (Element) sis.item(i);
            NodeList ts = si.getElementsByTagName("t");
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < ts.getLength(); j++) {
                Node t = ts.item(j);
                if (t == null || t.getTextContent() == null) continue;
                // Skip CJK phonetic ruby runs (<rPh><t>...</t></rPh>) embedded by Excel
                Node parent = t.getParentNode();
                if (parent != null && "rPh".equals(parent.getNodeName())) continue;
                sb.append(t.getTextContent());
            }
            out.add(sb.toString());
        }
        return out;
    }

    private static final int MAX_XLSX_ROWS = 500;
    private static final int MAX_XLSX_COLS = 64;

    private static List<List<String>> parseWorksheetXml(byte[] xmlBytes, List<String> sharedStrings) throws Exception {
        List<List<String>> rows = new ArrayList<>();
        Document doc = parseXmlSafely(xmlBytes);
        NodeList rowNodes = doc.getElementsByTagName("row");
        int limit = Math.min(rowNodes.getLength(), MAX_XLSX_ROWS);
        for (int r = 0; r < limit; r++) {
            Element rowEl = (Element) rowNodes.item(r);
            NodeList cellNodes = rowEl.getElementsByTagName("c");
            Map<Integer, String> colValues = new HashMap<>();
            int maxCol = -1;
            int fallbackCol = 0;
            for (int c = 0; c < cellNodes.getLength(); c++) {
                Element cellEl = (Element) cellNodes.item(c);
                int colIdx = parseColIndex(cellEl.getAttribute("r"), fallbackCol);
                fallbackCol = colIdx + 1;
                if (colIdx < 0 || colIdx >= MAX_XLSX_COLS) continue;
                String type = cellEl.getAttribute("t");
                String val = extractCellValue(cellEl, type, sharedStrings);
                String trimmed = val != null ? val.trim() : "";
                if (!trimmed.isEmpty()) {
                    colValues.put(colIdx, trimmed);
                    if (colIdx > maxCol) maxCol = colIdx;
                }
            }
            if (maxCol < 0) continue;
            List<String> row = new ArrayList<>(maxCol + 1);
            boolean anyNonEmpty = false;
            for (int col = 0; col <= maxCol; col++) {
                String v = colValues.containsKey(col) ? colValues.get(col) : "";
                if (!v.isEmpty()) anyNonEmpty = true;
                row.add(v);
            }
            if (anyNonEmpty) rows.add(row);
        }
        return rows;
    }

    private static int parseColIndex(String cellRef, int fallback) {
        if (cellRef == null || cellRef.isEmpty()) return fallback;
        Matcher m = CELL_REF_PATTERN.matcher(cellRef.trim());
        if (!m.matches()) return fallback;
        String letters = m.group(1).toUpperCase(Locale.US);
        int col = 0;
        for (int i = 0; i < letters.length(); i++) {
            col = col * 26 + (letters.charAt(i) - 'A' + 1);
        }
        return Math.max(0, col - 1);
    }

    private static String extractCellValue(Element cellEl, String type, List<String> sharedStrings) {
        if ("inlineStr".equals(type)) {
            NodeList ts = cellEl.getElementsByTagName("t");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < ts.getLength(); i++) {
                if (ts.item(i) != null && ts.item(i).getTextContent() != null) {
                    sb.append(ts.item(i).getTextContent());
                }
            }
            return sb.toString();
        }
        NodeList vs = cellEl.getElementsByTagName("v");
        if (vs.getLength() == 0 || vs.item(0) == null) return "";
        String raw = vs.item(0).getTextContent();
        if (raw == null) return "";
        raw = raw.trim();
        if ("s".equals(type)) {
            try {
                int idx = Integer.parseInt(raw);
                if (idx >= 0 && idx < sharedStrings.size()) {
                    return sharedStrings.get(idx);
                }
            } catch (Throwable ignored) {
            }
        }
        return raw;
    }

    // ==================== Text Table Parser (CSV / TSV / Markdown) ====================

    public static List<List<String>> parseTextRows(String rawText) {
        List<List<String>> out = new ArrayList<>();
        if (rawText == null || rawText.trim().isEmpty()) return out;

        String cleaned = rawText.replace("\uFEFF", "").replace("\r\n", "\n").replace("\r", "\n");
        String[] lines = cleaned.split("\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            // Skip Markdown code fences (```csv / ```)
            if (line.startsWith("```")) continue;

            // Markdown pipe table row: | col1 | col2 | ... |
            if (line.contains("|") && (line.startsWith("|") || countChar(line, '|') >= 2)) {
                String stripped = line;
                if (stripped.startsWith("|")) stripped = stripped.substring(1);
                if (stripped.endsWith("|")) stripped = stripped.substring(0, stripped.length() - 1);
                String[] parts = stripped.split("\\|", -1);
                boolean isSeparator = true;
                List<String> row = new ArrayList<>(parts.length);
                for (String p : parts) {
                    String cell = p.trim();
                    if (!cell.matches("^:?-{2,}:?$")) isSeparator = false;
                    row.add(cell);
                }
                if (!isSeparator && hasNonEmptyCell(row)) {
                    out.add(row);
                }
                continue;
            }

            // Tab-separated (direct copy from Excel / Google Sheets)
            if (line.contains("\t")) {
                String[] parts = rawLine.split("\t", -1);
                List<String> row = new ArrayList<>(parts.length);
                for (String p : parts) row.add(unquoteCell(p.trim()));
                if (hasNonEmptyCell(row)) out.add(row);
                continue;
            }

            // Standard CSV (fallback to full-width comma '，' if no ASCII comma)
            char delim = line.indexOf(',') >= 0 ? ',' : (line.indexOf('，') >= 0 ? '，' : ',');
            List<String> row = parseCsvLine(line, delim);
            if (hasNonEmptyCell(row)) out.add(row);
        }
        return out;
    }

    private static List<String> parseCsvLine(String line, char delim) {
        List<String> cells = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        cur.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cur.append(ch);
                }
            } else {
                if (ch == '"' && cur.length() == 0) {
                    inQuotes = true;
                } else if (ch == delim) {
                    cells.add(cur.toString().trim());
                    cur.setLength(0);
                } else {
                    cur.append(ch);
                }
            }
        }
        cells.add(cur.toString().trim());
        return cells;
    }

    // ==================== Domain Parser 1: Weekly Timetable ====================

    public static ParseResult<StudyHubStore.ClassSlotItem> parseWeeklyTimetableRows(List<List<String>> rows) {
        ParseResult<StudyHubStore.ClassSlotItem> res = new ParseResult<>();
        if (rows == null || rows.isEmpty()) return res;

        // Check if table explicitly uses the standard 4-column list header before scanning for 2D matrix
        boolean hasStandard4ColHeader = false;
        for (int r = 0; r < Math.min(rows.size(), 10); r++) {
            List<String> row = rows.get(r);
            if (row.size() >= 3) {
                String h0 = cellAt(row, 0);
                String h1 = cellAt(row, 1);
                String h2 = cellAt(row, 2);
                if ((h0.contains("星期") || h0.equals("週") || h0.equals("週次")
                        || h0.equalsIgnoreCase("day") || h0.equalsIgnoreCase("weekday"))
                        && (h1.contains("節") || h1.equalsIgnoreCase("period")
                        || h2.contains("科目") || h2.equalsIgnoreCase("subject"))) {
                    hasStandard4ColHeader = true;
                    break;
                }
            }
        }

        // Detect 2D Matrix Timetable (header row has Mon..Fri columns; scan up to first 10 rows for school sheets with title headers)
        int matrixHeaderIdx = -1;
        int[] weekdayColMap = null; // weekday 1..5 -> col index
        if (!hasStandard4ColHeader) {
            for (int r = 0; r < Math.min(rows.size(), 10); r++) {
                int[] map = detectMatrixWeekdayCols(rows.get(r));
                if (map != null) {
                    matrixHeaderIdx = r;
                    weekdayColMap = map;
                    break;
                }
            }
        }

        if (matrixHeaderIdx >= 0 && weekdayColMap != null) {
            res.detectedFormat = "矩陣課表（週一～週五）";
            int minWeekdayCol = Integer.MAX_VALUE;
            for (int cIdx : weekdayColMap) {
                if (cIdx >= 0 && cIdx < minWeekdayCol) minWeekdayCol = cIdx;
            }
            if (minWeekdayCol == Integer.MAX_VALUE) minWeekdayCol = 1;

            int periodFallback = 1;
            for (int r = matrixHeaderIdx + 1; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                if (row.isEmpty()) continue;

                // Scan leading columns (0 .. minWeekdayCol - 1) for break keywords and period number
                boolean isBreakRow = false;
                int period = -1;
                int leadEnd = Math.min(row.size(), Math.max(1, minWeekdayCol));
                for (int lc = 0; lc < leadEnd; lc++) {
                    String cell = row.get(lc).trim();
                    if (cell.isEmpty()) continue;
                    if (cell.contains("午休") || cell.contains("打掃") || cell.contains("朝會")
                            || cell.contains("早自習") || cell.contains("早修") || cell.contains("導師")
                            || cell.contains("升旗") || cell.contains("下課")) {
                        isBreakRow = true;
                        break;
                    }
                    if (period <= 0) {
                        int p = parsePeriodNumber(cell);
                        if (p > 0) period = p;
                    }
                }
                if (isBreakRow) continue;

                // Skip rows where all weekday cells are empty without advancing periodFallback
                boolean anySubjectInRow = false;
                for (int wd = 1; wd <= 5; wd++) {
                    int col = weekdayColMap[wd - 1];
                    if (col >= 0 && col < row.size()) {
                        String s = row.get(col).trim();
                        if (!s.isEmpty() && !"-".equals(s) && !"空堂".equals(s) && !"無".equals(s)) {
                            anySubjectInRow = true;
                            break;
                        }
                    }
                }
                if (!anySubjectInRow && period <= 0) continue;

                if (period <= 0) {
                    period = periodFallback;
                }
                if (period < 1 || period > 8) {
                    res.skippedRows++;
                    continue;
                }
                periodFallback = period + 1;

                for (int wd = 1; wd <= 5; wd++) {
                    int col = weekdayColMap[wd - 1];
                    if (col < 0 || col >= row.size()) continue;
                    String rawSubj = row.get(col).trim();
                    if (rawSubj.isEmpty() || "-".equals(rawSubj) || "空堂".equals(rawSubj) || "無".equals(rawSubj)) {
                        continue;
                    }
                    StudyHubStore.ClassSlotItem slot = new StudyHubStore.ClassSlotItem();
                    slot.weekday = wd;
                    slot.period = period;
                    // Split "科目 (教室)" or "科目 / 教室" if present
                    int paren = rawSubj.indexOf('(');
                    int fparen = rawSubj.indexOf('（');
                    int cut = (paren > 0 && fparen > 0) ? Math.min(paren, fparen) : Math.max(paren, fparen);
                    if (cut > 0) {
                        slot.subject = rawSubj.substring(0, cut).trim();
                        slot.roomOrNote = rawSubj.substring(cut + 1)
                                .replace(")", "").replace("）", "").trim();
                    } else {
                        slot.subject = rawSubj;
                        slot.roomOrNote = "";
                    }
                    if (!slot.subject.isEmpty()) {
                        res.items.add(slot);
                    }
                }
            }
            return res;
        }

        // Standard 4-column list format: 星期, 節次, 科目, 教室備註
        res.detectedFormat = "標準 4 欄課表";
        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.size() < 3) {
                res.skippedRows++;
                continue;
            }
            String c0 = cellAt(row, 0);
            String c1 = cellAt(row, 1);
            String c2 = cellAt(row, 2);
            String c3 = cellAt(row, 3);

            // Skip header row even if AI included prose lines above the table
            if ((c0.contains("星期") || c0.equals("週") || c0.equals("週次") || c0.equalsIgnoreCase("day")
                    || c0.equalsIgnoreCase("weekday"))
                    && (c1.contains("節") || c1.equalsIgnoreCase("period") || c2.contains("科目")
                    || c2.equalsIgnoreCase("subject"))) {
                continue;
            }
            int wd = parseWeekday(c0);
            int period = parsePeriodNumber(c1);
            if (wd < 1 || wd > 5 || period < 1 || period > 8 || c2.isEmpty()
                    || "-".equals(c2) || "空堂".equals(c2)) {
                res.skippedRows++;
                if (res.warnings.size() < 4) {
                    res.warnings.add("第 " + (r + 1) + " 列略過：" + c0 + " / " + c1 + " / " + c2);
                }
                continue;
            }
            StudyHubStore.ClassSlotItem slot = new StudyHubStore.ClassSlotItem();
            slot.weekday = wd;
            slot.period = period;
            slot.subject = c2;
            slot.roomOrNote = c3;
            res.items.add(slot);
        }
        return res;
    }

    private static final Pattern MATRIX_WEEKDAY_HEADER_PATTERN =
            Pattern.compile("^(?:星期|禮拜|週|周)?([一二三四五])(?:\\s*[（(].*[)）])?$");

    private static int[] detectMatrixWeekdayCols(List<String> headerRow) {
        if (headerRow == null || headerRow.size() < 4) return null;
        int[] map = {-1, -1, -1, -1, -1};
        int found = 0;
        for (int c = 0; c < headerRow.size(); c++) {
            String h = headerRow.get(c).trim();
            if (h.isEmpty()) continue;
            // Strict weekday header match (prevents "第一節" or "電一忠" in 4-col list rows from false-matching!)
            int wd = -1;
            String lower = h.toLowerCase(Locale.US);
            if ("mon".equals(lower) || "monday".equals(lower)) wd = 1;
            else if ("tue".equals(lower) || "tuesday".equals(lower)) wd = 2;
            else if ("wed".equals(lower) || "wednesday".equals(lower)) wd = 3;
            else if ("thu".equals(lower) || "thursday".equals(lower)) wd = 4;
            else if ("fri".equals(lower) || "friday".equals(lower)) wd = 5;
            else {
                Matcher m = MATRIX_WEEKDAY_HEADER_PATTERN.matcher(h);
                if (m.matches()) {
                    char ch = m.group(1).charAt(0);
                    if (ch == '一') wd = 1;
                    else if (ch == '二') wd = 2;
                    else if (ch == '三') wd = 3;
                    else if (ch == '四') wd = 4;
                    else if (ch == '五') wd = 5;
                }
            }
            if (wd >= 1 && wd <= 5 && map[wd - 1] < 0) {
                map[wd - 1] = c;
                found++;
            }
        }
        return found >= 3 ? map : null;
    }

    // ==================== Domain Parser 2: Exam Schedule ====================

    public static ParseResult<StudyHubStore.ExamSessionItem> parseExamScheduleRows(List<List<String>> rows) {
        ParseResult<StudyHubStore.ExamSessionItem> res = new ParseResult<>();
        if (rows == null || rows.isEmpty()) return res;
        res.detectedFormat = "段考考程表";

        int lastYear = -1, lastMonth = -1, lastDay = -1;
        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.size() < 3) {
                res.skippedRows++;
                continue;
            }
            String c0 = cellAt(row, 0);
            String c1 = cellAt(row, 1);
            String c2 = cellAt(row, 2);
            String c3 = cellAt(row, 3);
            String c4 = cellAt(row, 4);
            String c5 = cellAt(row, 5);

            // Skip header row even if AI included prose lines above the table
            if ((c0.contains("日期") || c0.equalsIgnoreCase("date"))
                    && (c1.contains("節") || c1.contains("時間") || c2.contains("時間") || c3.contains("科目")
                    || c4.contains("科目") || c4.equalsIgnoreCase("subject"))) {
                continue;
            }

            int[] ymd = parseDateYmd(c0);
            if (ymd == null && c0.isEmpty() && lastYear > 0) {
                // Inherit date from previous row (common in merged Excel cells!)
                ymd = new int[]{lastYear, lastMonth, lastDay};
            }
            if (ymd == null) {
                res.skippedRows++;
                if (res.warnings.size() < 4) {
                    res.warnings.add("第 " + (r + 1) + " 列日期格式無法辨識：" + c0);
                }
                continue;
            }
            lastYear = ymd[0];
            lastMonth = ymd[1];
            lastDay = ymd[2];

            String periodLabel = c1.isEmpty() ? "第 1 節" : c1;
            int[] startHm;
            int[] endHm;
            String subject;
            String scope;

            int[] altRangeC1 = parseTimeRange(c1);
            int[] c1Single = parseSingleTime(c1);
            int[] c2Single = parseSingleTime(c2);
            int[] combinedRangeC2 = parseTimeRange(c2);

            if (altRangeC1 != null) {
                // Format C: 4-col without periodLabel (日期, 08:10-09:00, 科目, 範圍)
                periodLabel = "考試";
                startHm = new int[]{altRangeC1[0], altRangeC1[1]};
                endHm = new int[]{altRangeC1[2], altRangeC1[3]};
                subject = c2;
                scope = c3;
            } else if (c1Single != null && c2Single != null) {
                // Format D: 5-col without periodLabel (日期, 開始時間, 結束時間, 科目, 範圍)
                periodLabel = "考試";
                startHm = c1Single;
                endHm = c2Single;
                subject = c3;
                scope = c4;
            } else if (combinedRangeC2 != null) {
                // Format A: combined time range in column 2 (日期, 節次, 08:10-09:00, 科目, 範圍)
                startHm = new int[]{combinedRangeC2[0], combinedRangeC2[1]};
                endHm = new int[]{combinedRangeC2[2], combinedRangeC2[3]};
                subject = c3;
                scope = c4;
            } else {
                // Standard 6-column format: 日期, 節次, 開始時間, 結束時間, 科目, 考試範圍
                startHm = c2Single;
                endHm = parseSingleTime(c3);
                subject = c4;
                scope = c5;
            }

            if (subject == null || subject.trim().isEmpty()) {
                res.skippedRows++;
                if (res.warnings.size() < 4) {
                    res.warnings.add("第 " + (r + 1) + " 列缺少考試科目");
                }
                continue;
            }
            if (startHm == null) startHm = new int[]{8, 10};
            if (endHm == null || (endHm[0] * 60 + endHm[1]) <= (startHm[0] * 60 + startHm[1])) {
                int endTotal = Math.min(23 * 60 + 59, startHm[0] * 60 + startHm[1] + 50);
                endHm = new int[]{endTotal / 60, endTotal % 60};
            }

            StudyHubStore.ExamSessionItem item = new StudyHubStore.ExamSessionItem();
            item.year = ymd[0];
            item.month = ymd[1];
            item.day = ymd[2];
            item.dateLabel = String.format(Locale.US, "%04d/%02d/%02d", ymd[0], ymd[1], ymd[2]);
            item.periodLabel = periodLabel;
            item.startHour = startHm[0];
            item.startMinute = startHm[1];
            item.endHour = endHm[0];
            item.endMinute = endHm[1];
            item.subject = subject.trim();
            item.scope = scope != null ? scope.trim() : "";
            res.items.add(item);
        }
        return res;
    }

    // ==================== Field Normalization Helpers ====================

    private static String normalizeFullWidthDigits(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch >= '０' && ch <= '９') {
                sb.append((char) ('0' + (ch - '０')));
            } else if (ch == '．') {
                sb.append('.');
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    static int parseWeekday(String raw) {
        if (raw == null) return -1;
        String s = normalizeFullWidthDigits(raw).trim().toLowerCase(Locale.US)
                .replace("星期", "").replace("禮拜", "").replace("週", "").replace("周", "").trim();
        s = s.replaceFirst("\\.0+$", "");
        if (s.isEmpty()) return -1;
        if ("1".equals(s) || "一".equals(s) || s.startsWith("mon")) return 1;
        if ("2".equals(s) || "二".equals(s) || s.startsWith("tue")) return 2;
        if ("3".equals(s) || "三".equals(s) || s.startsWith("wed")) return 3;
        if ("4".equals(s) || "四".equals(s) || s.startsWith("thu")) return 4;
        if ("5".equals(s) || "五".equals(s) || s.startsWith("fri")) return 5;
        return -1;
    }

    static int parsePeriodNumber(String raw) {
        if (raw == null) return -1;
        String orig = normalizeFullWidthDigits(raw).trim();
        if (orig.isEmpty()) return -1;
        // Reject pure clock-time strings like "8:10-9:00" or "08:10~09:00" unless explicitly prefixed with 第/節
        if ((orig.contains(":") || orig.contains("：")) && !orig.contains("第") && !orig.contains("節") && !orig.contains("堂")) {
            return -1;
        }
        String s = orig.replace("第", "").replace("節", "").replace("堂", "").trim();
        s = s.replaceFirst("^([1-8])\\.0+(?:$|\\s)", "$1");
        if (s.isEmpty()) return -1;
        // Handle leading digits e.g. "1" or "1 (08:10)" — but never match digit followed by ':'/'：'
        Matcher m = Pattern.compile("^([1-8])(?:[^0-9:：]|$)").matcher(s);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        char first = s.charAt(0);
        switch (first) {
            case '一': return 1;
            case '二': return 2;
            case '三': return 3;
            case '四': return 4;
            case '五': return 5;
            case '六': return 6;
            case '七': return 7;
            case '八': return 8;
            default: return -1;
        }
    }

    static int[] parseDateYmd(String raw) {
        if (raw == null) return null;
        String s = normalizeFullWidthDigits(raw).trim();
        if (s.isEmpty()) return null;

        // Excel serial date (e.g. 46402 -> 2027/01/15)
        if (s.matches("^[0-9]{5}(?:\\.[0-9]+)?$")) {
            try {
                int serial = (int) Math.floor(Double.parseDouble(s));
                if (serial >= 36526 && serial <= 73050) { // year 2000..2099
                    Calendar cal = Calendar.getInstance();
                    cal.clear();
                    cal.set(1899, Calendar.DECEMBER, 30, 0, 0, 0);
                    cal.add(Calendar.DAY_OF_MONTH, serial);
                    return new int[]{cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)};
                }
            } catch (Throwable ignored) {
            }
        }

        Matcher fm = FULL_DATE_PATTERN.matcher(s);
        if (fm.find()) {
            int y = Integer.parseInt(fm.group(1));
            int mo = Integer.parseInt(fm.group(2));
            int d = Integer.parseInt(fm.group(3));
            if (y < 200) y += 1911; // ROC year (e.g. 115 -> 2026)
            if (y >= 2000 && y <= 2100 && mo >= 1 && mo <= 12 && d >= 1 && d <= 31) {
                return new int[]{y, mo, d};
            }
        }

        Matcher sm = SHORT_DATE_PATTERN.matcher(s);
        if (sm.find()) {
            int mo = Integer.parseInt(sm.group(1));
            int d = Integer.parseInt(sm.group(2));
            if (mo >= 1 && mo <= 12 && d >= 1 && d <= 31) {
                Calendar now = Calendar.getInstance();
                int y = now.get(Calendar.YEAR);
                // If date is > 60 days in the past, assume next year
                Calendar cand = Calendar.getInstance();
                cand.clear();
                cand.set(y, mo - 1, d);
                if (cand.getTimeInMillis() < now.getTimeInMillis() - 60L * 86_400_000L) {
                    y++;
                }
                return new int[]{y, mo, d};
            }
        }
        return null;
    }

    static int[] parseTimeRange(String raw) {
        if (raw == null) return null;
        Matcher m = TIME_RANGE_PATTERN.matcher(normalizeFullWidthDigits(raw).trim());
        if (!m.find()) return null;
        int sh = Integer.parseInt(m.group(1));
        int sm = Integer.parseInt(m.group(2));
        int eh = Integer.parseInt(m.group(3));
        int em = Integer.parseInt(m.group(4));
        if (sh < 0 || sh > 23 || sm < 0 || sm > 59 || eh < 0 || eh > 23 || em < 0 || em > 59) {
            return null;
        }
        return new int[]{sh, sm, eh, em};
    }

    static int[] parseSingleTime(String raw) {
        if (raw == null) return null;
        String s = normalizeFullWidthDigits(raw).trim();
        if (s.isEmpty()) return null;

        // Excel fractional day time (0.0 <= v < 1.0, e.g. 0.3402777 -> 08:10)
        if (s.matches("^0?\\.[0-9]+$")) {
            try {
                double frac = Double.parseDouble(s);
                if (frac >= 0.0 && frac < 1.0) {
                    int totalMins = (int) Math.round(frac * 24.0 * 60.0);
                    totalMins = Math.max(0, Math.min(23 * 60 + 59, totalMins));
                    return new int[]{totalMins / 60, totalMins % 60};
                }
            } catch (Throwable ignored) {
            }
        }

        Matcher m = SINGLE_TIME_PATTERN.matcher(s);
        if (m.find()) {
            int h = Integer.parseInt(m.group(1));
            int mi = Integer.parseInt(m.group(2));
            if (h >= 0 && h <= 23 && mi >= 0 && mi <= 59) {
                return new int[]{h, mi};
            }
        }
        return null;
    }

    // ==================== Byte & String Utilities ====================

    private static byte[] readBoundedBytes(InputStream is, int maxBytes) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int total = 0;
        while ((n = is.read(buf)) > 0) {
            total += n;
            if (total > maxBytes) {
                throw new IllegalArgumentException("檔案超過 4 MB 上限");
            }
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    private static String decodeTextAuto(byte[] bytes) {
        if (bytes.length >= 2) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            if (b0 == 0xFF && b1 == 0xFE) {
                return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
            }
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static int countChar(String s, char target) {
        int c = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == target) c++;
        }
        return c;
    }

    private static boolean hasNonEmptyCell(List<String> row) {
        for (String c : row) {
            if (c != null && !c.trim().isEmpty()) return true;
        }
        return false;
    }

    private static String unquoteCell(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1).replace("\"\"", "\"");
        }
        return s;
    }

    private static String cellAt(List<String> row, int idx) {
        return (idx >= 0 && idx < row.size() && row.get(idx) != null) ? row.get(idx).trim() : "";
    }
}

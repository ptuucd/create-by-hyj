package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Local JSON persistence & domain logic for the HYJ Exam Command Center:
 * - Multi-exam countdown cards
 * - Subject review checklist with completion ratio
 * - Exam schedule (with live next/in-progress detection) & Mon-Fri weekly class timetable
 * - Color-coded pinnable sticky notes with keyword search
 * - Categorized exam/blackboard photo vault metadata
 */
public final class StudyHubStore {

    private static final String PREFS_NAME = "hyj_study_hub_prefs";
    private static final String KEY_COUNTDOWNS = "countdowns_json";
    private static final String KEY_CHECKLIST = "checklist_json";
    private static final String KEY_EXAM_SCHEDULE = "exam_schedule_json";
    private static final String KEY_WEEKLY_TIMETABLE = "weekly_timetable_json";
    private static final String KEY_NOTES = "sticky_notes_json";
    private static final String KEY_PHOTOS = "photo_vault_json";
    private static final String KEY_NEXT_ID = "hub_next_id";

    public static final String[] SUBJECT_PRESETS = {
            "數位邏輯", "基本電學", "工業配線", "體育", "全民國防", "健康", "國英數", "其他"
    };

    public static final String[][] NOTE_COLORS = {
            {"blue", "電光藍", "#EFF6FF", "#BFDBFE", "#1D4ED8", "#162544", "#2D4B86", "#93C5FD"},
            {"amber", "琥珀金", "#FFFBEB", "#FDE68A", "#B45309", "#2D2414", "#6B4E1A", "#FCD34D"},
            {"emerald", "翡翠綠", "#ECFDF5", "#A7F3D0", "#047857", "#112922", "#1F5947", "#6EE7B7"},
            {"violet", "賽博紫", "#F5F3FF", "#DDD6FE", "#6D28D9", "#241B3E", "#4C3582", "#C4B5FD"},
            {"rose", "櫻花粉", "#FFF1F2", "#FECDD3", "#BE123C", "#301720", "#6B2639", "#FDA4AF"}
    };

    private StudyHubStore() {
    }

    // ===== 1. Exam Countdown =====
    public static final class CountdownItem {
        public int id;
        public String title;
        public String motto;
        public int year;
        public int month; // 1..12
        public int day;   // 1..31
        public String colorKey;
        public boolean alertEnabled = true;
        public int alertHour = 20;
        public int alertMinute = 0;

        public String formatDate() {
            return String.format(Locale.US, "%04d/%02d/%02d", year, month, day);
        }

        public String formatAlertTime() {
            return String.format(Locale.US, "%02d:%02d", alertHour, alertMinute);
        }

        public int daysRemainingFrom(Calendar today) {
            return computeDaysBetween(today, year, month, day);
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("title", title != null ? title : "");
                o.put("motto", motto != null ? motto : "");
                o.put("year", year);
                o.put("month", month);
                o.put("day", day);
                o.put("colorKey", colorKey != null ? colorKey : "blue");
                o.put("alertEnabled", alertEnabled);
                o.put("alertHour", alertHour);
                o.put("alertMinute", alertMinute);
            } catch (Throwable ignored) {
            }
            return o;
        }

        static CountdownItem fromJson(JSONObject o) {
            CountdownItem c = new CountdownItem();
            Calendar cal = Calendar.getInstance();
            c.id = o.optInt("id", 1);
            c.title = o.optString("title", "段考");
            c.motto = o.optString("motto", "");
            c.year = o.optInt("year", cal.get(Calendar.YEAR));
            c.month = clamp(o.optInt("month", cal.get(Calendar.MONTH) + 1), 1, 12);
            c.day = clamp(o.optInt("day", cal.get(Calendar.DAY_OF_MONTH)), 1, 31);
            c.colorKey = o.optString("colorKey", "blue");
            c.alertEnabled = o.optBoolean("alertEnabled", true);
            c.alertHour = clamp(o.optInt("alertHour", 20), 0, 23);
            c.alertMinute = clamp(o.optInt("alertMinute", 0), 0, 59);
            return c;
        }
    }

    // ===== 2. Review Checklist =====
    public static final class ChecklistItem {
        public int id;
        public String subject;
        public String task;
        public boolean done;
        public boolean rewarded;
        public long createdMs;

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("subject", subject != null ? subject : "其他");
                o.put("task", task != null ? task : "");
                o.put("done", done);
                o.put("rewarded", rewarded);
                o.put("createdMs", createdMs);
            } catch (Throwable ignored) {
            }
            return o;
        }

        static ChecklistItem fromJson(JSONObject o) {
            ChecklistItem c = new ChecklistItem();
            c.id = o.optInt("id", 1);
            c.subject = o.optString("subject", "其他");
            c.task = o.optString("task", "");
            c.done = o.optBoolean("done", false);
            c.rewarded = o.optBoolean("rewarded", c.done);
            c.createdMs = o.optLong("createdMs", 0L);
            return c;
        }
    }

    // ===== 3. Exam Session & Weekly Class Schedule =====
    public static final class ExamSessionItem {
        public int id;
        public String dateLabel;  // e.g. 2027/01/15
        public int year;
        public int month;
        public int day;
        public String periodLabel; // e.g. 第 1 節
        public int startHour;
        public int startMinute;
        public int endHour;
        public int endMinute;
        public String subject;
        public String scope;

        public String formatTimeRange() {
            return String.format(Locale.US, "%02d:%02d - %02d:%02d",
                    startHour, startMinute, endHour, endMinute);
        }

        public long getStartMillis() {
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(year, Math.max(0, month - 1), day, startHour, startMinute, 0);
            return c.getTimeInMillis();
        }

        public long getEndMillis() {
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(year, Math.max(0, month - 1), day, endHour, endMinute, 0);
            return c.getTimeInMillis();
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("year", year);
                o.put("month", month);
                o.put("day", day);
                o.put("periodLabel", periodLabel != null ? periodLabel : "第 1 節");
                o.put("startHour", startHour);
                o.put("startMinute", startMinute);
                o.put("endHour", endHour);
                o.put("endMinute", endMinute);
                o.put("subject", subject != null ? subject : "");
                o.put("scope", scope != null ? scope : "");
            } catch (Throwable ignored) {
            }
            return o;
        }

        static ExamSessionItem fromJson(JSONObject o) {
            ExamSessionItem s = new ExamSessionItem();
            Calendar cal = Calendar.getInstance();
            s.id = o.optInt("id", 1);
            s.year = o.optInt("year", cal.get(Calendar.YEAR));
            s.month = clamp(o.optInt("month", cal.get(Calendar.MONTH) + 1), 1, 12);
            s.day = clamp(o.optInt("day", cal.get(Calendar.DAY_OF_MONTH)), 1, 31);
            s.dateLabel = String.format(Locale.US, "%04d/%02d/%02d", s.year, s.month, s.day);
            s.periodLabel = o.optString("periodLabel", "第 1 節");
            s.startHour = clamp(o.optInt("startHour", 8), 0, 23);
            s.startMinute = clamp(o.optInt("startMinute", 10), 0, 59);
            s.endHour = clamp(o.optInt("endHour", 9), 0, 23);
            s.endMinute = clamp(o.optInt("endMinute", 0), 0, 59);
            s.subject = o.optString("subject", "");
            s.scope = o.optString("scope", "");
            return s;
        }
    }

    public static final class ClassSlotItem {
        public int id;
        public int weekday; // 1=Mon .. 5=Fri
        public int period;  // 1..8
        public String subject;
        public String roomOrNote;

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("weekday", weekday);
                o.put("period", period);
                o.put("subject", subject != null ? subject : "");
                o.put("roomOrNote", roomOrNote != null ? roomOrNote : "");
            } catch (Throwable ignored) {
            }
            return o;
        }

        static ClassSlotItem fromJson(JSONObject o) {
            ClassSlotItem c = new ClassSlotItem();
            c.id = o.optInt("id", 1);
            c.weekday = clamp(o.optInt("weekday", 1), 1, 5);
            c.period = clamp(o.optInt("period", 1), 1, 8);
            c.subject = o.optString("subject", "");
            c.roomOrNote = o.optString("roomOrNote", "");
            return c;
        }
    }

    // ===== 4. Sticky Notes =====
    public static final int MAX_NOTE_IMAGES = 4;

    public static final class StickyNoteItem {
        public int id;
        public String title;
        public String content;
        public String subject;
        public String colorKey;
        public boolean pinned;
        public long updatedMs;
        public String imageFile; // legacy primary image alias (kept synced with imageFiles[0])
        public List<String> imageFiles = new ArrayList<>(); // up to MAX_NOTE_IMAGES stored inside filesDir/study_photos/

        public List<String> getNormalizedImageFiles() {
            List<String> out = new ArrayList<>();
            if (imageFiles != null) {
                for (String f : imageFiles) {
                    if (isValidNoteImageFileName(f) && !out.contains(f) && out.size() < MAX_NOTE_IMAGES) {
                        out.add(f);
                    }
                }
            }
            if (out.isEmpty() && isValidNoteImageFileName(imageFile)) {
                out.add(imageFile);
            }
            return out;
        }

        public void setImageFiles(List<String> files) {
            List<String> clean = new ArrayList<>();
            if (files != null) {
                for (String f : files) {
                    if (isValidNoteImageFileName(f) && !clean.contains(f) && clean.size() < MAX_NOTE_IMAGES) {
                        clean.add(f);
                    }
                }
            }
            this.imageFiles = clean;
            this.imageFile = clean.isEmpty() ? null : clean.get(0);
        }

        public List<String> getExistingImageFiles(Context ctx) {
            List<String> existing = new ArrayList<>();
            if (ctx == null) return existing;
            for (String f : getNormalizedImageFiles()) {
                File file = resolvePhotoFile(ctx, f);
                if (file != null && file.exists() && file.length() > 0L) {
                    existing.add(f);
                }
            }
            return existing;
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                List<String> imgs = getNormalizedImageFiles();
                o.put("id", id);
                o.put("title", title != null ? title : "");
                o.put("content", content != null ? content : "");
                o.put("subject", subject != null ? subject : "其他");
                o.put("colorKey", colorKey != null ? colorKey : "amber");
                o.put("pinned", pinned);
                o.put("updatedMs", updatedMs);
                o.put("imageFile", imgs.isEmpty() ? "" : imgs.get(0));
                JSONArray imgArr = new JSONArray();
                for (String fn : imgs) imgArr.put(fn);
                o.put("imageFiles", imgArr);
            } catch (Throwable ignored) {
            }
            return o;
        }

        static StickyNoteItem fromJson(JSONObject o) {
            StickyNoteItem n = new StickyNoteItem();
            n.id = o.optInt("id", 1);
            n.title = o.optString("title", "");
            n.content = o.optString("content", "");
            n.subject = o.optString("subject", "其他");
            n.colorKey = o.optString("colorKey", "amber");
            n.pinned = o.optBoolean("pinned", false);
            n.updatedMs = o.optLong("updatedMs", 0L);
            List<String> imgs = new ArrayList<>();
            JSONArray imgArr = o.optJSONArray("imageFiles");
            if (imgArr != null) {
                for (int i = 0; i < imgArr.length(); i++) {
                    String fn = imgArr.optString(i, "");
                    if (isValidNoteImageFileName(fn) && !imgs.contains(fn) && imgs.size() < MAX_NOTE_IMAGES) {
                        imgs.add(fn);
                    }
                }
            }
            if (imgs.isEmpty()) {
                String legacy = o.optString("imageFile", "");
                if (isValidNoteImageFileName(legacy)) {
                    imgs.add(legacy);
                }
            }
            n.setImageFiles(imgs);
            return n;
        }
    }

    // ===== 5. Photo Notes Vault =====
    public static final class PhotoNoteItem {
        public int id;
        public String title;
        public String subject;
        public String memo;
        public String fileName; // Stored inside filesDir/study_photos/
        public long createdMs;

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("title", title != null ? title : "");
                o.put("subject", subject != null ? subject : "其他");
                o.put("memo", memo != null ? memo : "");
                o.put("fileName", fileName != null ? fileName : "");
                o.put("createdMs", createdMs);
            } catch (Throwable ignored) {
            }
            return o;
        }

        static PhotoNoteItem fromJson(JSONObject o) {
            PhotoNoteItem p = new PhotoNoteItem();
            p.id = o.optInt("id", 1);
            p.title = o.optString("title", "重點筆記");
            p.subject = o.optString("subject", "其他");
            p.memo = o.optString("memo", "");
            p.fileName = o.optString("fileName", "");
            p.createdMs = o.optLong("createdMs", 0L);
            return p;
        }
    }

    // ===== Shared Helpers =====
    public static synchronized int allocateId(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int id = prefs.getInt(KEY_NEXT_ID, 5001);
        prefs.edit().putInt(KEY_NEXT_ID, id + 1).apply();
        return id;
    }

    public static File getPhotosDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "study_photos");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /** Strict allowlist for sticky-note attachment filenames (isolates note_*.jpg from photo_*.jpg). */
    public static boolean isValidNoteImageFileName(String name) {
        if (name == null || name.length() < 10 || name.length() > 64) return false;
        if (!name.startsWith("note_") || !name.endsWith(".jpg")) return false;
        for (int i = 5; i < name.length() - 4; i++) {
            char c = name.charAt(i);
            if (!((c >= '0' && c <= '9') || c == '_')) return false;
        }
        return true;
    }

    /** Deletes a sticky-note attachment image previously stored in study_photos/ (never touches Photo Vault). */
    public static void deleteStoredImage(Context ctx, String fileName) {
        try {
            if (!isValidNoteImageFileName(fileName)) return;
            File f = resolvePhotoFile(ctx, fileName);
            if (f != null && f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Scans filesDir/study_photos/ for unreferenced note_*.jpg files (never touches Photo Vault photo_*.jpg)
     * and deletes orphans older than {@code minAgeMs}. Pass 0 after backup restore to purge immediately.
     */
    public static synchronized int purgeOrphanNoteImages(Context ctx, long minAgeMs) {
        if (ctx == null) return 0;
        int deleted = 0;
        try {
            List<StickyNoteItem> notes = loadNotes(ctx);
            java.util.Set<String> referenced = new java.util.HashSet<>();
            for (StickyNoteItem n : notes) {
                if (n != null) referenced.addAll(n.getNormalizedImageFiles());
            }
            File dir = getPhotosDir(ctx);
            File[] files = dir.listFiles();
            if (files == null) return 0;
            long now = System.currentTimeMillis();
            for (File f : files) {
                if (f == null || !f.isFile()) continue;
                String name = f.getName();
                if (!isValidNoteImageFileName(name)) continue;
                if (referenced.contains(name)) continue;
                if (minAgeMs > 0L && (now - f.lastModified()) < minAgeMs) continue;
                if (f.delete()) deleted++;
            }
        } catch (Throwable ignored) {
        }
        return deleted;
    }

    public static File resolvePhotoFile(Context ctx, String fileName) {
        if (fileName == null || fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) {
            return null;
        }
        return new File(getPhotosDir(ctx), fileName);
    }

    /**
     * Pure-JVM testable date delta calculation (calendar days from today to target date).
     */
    static int computeDaysBetween(Calendar todayCal, int targetYear, int targetMonth, int targetDay) {
        Calendar start = Calendar.getInstance();
        start.clear();
        start.set(todayCal.get(Calendar.YEAR), todayCal.get(Calendar.MONTH), todayCal.get(Calendar.DAY_OF_MONTH), 12, 0, 0);

        Calendar end = Calendar.getInstance();
        end.clear();
        end.set(targetYear, Math.max(0, targetMonth - 1), targetDay, 12, 0, 0);

        long diffMs = end.getTimeInMillis() - start.getTimeInMillis();
        return (int) Math.round(diffMs / 86_400_000.0);
    }

    public static String[] resolveNoteColorTheme(String colorKey) {
        for (String[] row : NOTE_COLORS) {
            if (row[0].equals(colorKey)) return row;
        }
        return NOTE_COLORS[0];
    }

    // ===== Countdowns CRUD =====
    public static synchronized List<CountdownItem> loadCountdowns(Context ctx) {
        List<CountdownItem> list = new ArrayList<>();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_COUNTDOWNS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(CountdownItem.fromJson(o));
            }
        } catch (Throwable ignored) {
        }
        sortCountdowns(list, Calendar.getInstance());
        return list;
    }

    static void sortCountdowns(List<CountdownItem> list, final Calendar today) {
        if (list == null || list.size() <= 1) return;
        Collections.sort(list, (a, b) -> {
            int da = a.daysRemainingFrom(today);
            int db = b.daysRemainingFrom(today);
            boolean aPast = da < 0;
            boolean bPast = db < 0;
            if (aPast != bPast) return aPast ? 1 : -1;
            // Upcoming: nearest first (ascending); Past: most recent first (descending)
            return aPast ? Integer.compare(db, da) : Integer.compare(da, db);
        });
    }

    public static synchronized List<CountdownItem> getUpcomingCountdowns(Context ctx) {
        List<CountdownItem> all = loadCountdowns(ctx);
        List<CountdownItem> upcoming = new ArrayList<>();
        Calendar today = Calendar.getInstance();
        for (CountdownItem item : all) {
            if (item.daysRemainingFrom(today) >= 0) {
                upcoming.add(item);
            }
        }
        return upcoming;
    }

    public static synchronized CountdownItem getNearestUpcomingCountdown(Context ctx) {
        List<CountdownItem> list = loadCountdowns(ctx);
        Calendar today = Calendar.getInstance();
        for (CountdownItem item : list) {
            if (item.daysRemainingFrom(today) >= 0) return item;
        }
        return list.isEmpty() ? null : list.get(0);
    }

    public static synchronized void saveCountdown(Context ctx, CountdownItem item) {
        List<CountdownItem> list = loadCountdowns(ctx);
        if (item.id <= 0) item.id = allocateId(ctx);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == item.id) {
                list.set(i, item);
                found = true;
                break;
            }
        }
        if (!found) list.add(item);
        JSONArray arr = new JSONArray();
        for (CountdownItem c : list) arr.put(c.toJson());
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_COUNTDOWNS, arr.toString()).apply();
        try {
            CountdownAlertManager.scheduleForItem(ctx, item);
        } catch (Throwable ignored) {
        }
    }

    public static synchronized void deleteCountdown(Context ctx, int id) {
        List<CountdownItem> list = loadCountdowns(ctx);
        JSONArray arr = new JSONArray();
        for (CountdownItem c : list) {
            if (c.id != id) arr.put(c.toJson());
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_COUNTDOWNS, arr.toString()).apply();
        try {
            CountdownAlertManager.cancelForItem(ctx, id);
        } catch (Throwable ignored) {
        }
    }

    // ===== Checklist CRUD =====
    public static synchronized List<ChecklistItem> loadChecklist(Context ctx) {
        List<ChecklistItem> list = new ArrayList<>();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_CHECKLIST, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(ChecklistItem.fromJson(o));
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(list, (a, b) -> {
            if (a.done != b.done) return a.done ? 1 : -1;
            return Long.compare(b.createdMs, a.createdMs);
        });
        return list;
    }

    public static synchronized void saveChecklist(Context ctx, List<ChecklistItem> list) {
        JSONArray arr = new JSONArray();
        for (ChecklistItem c : list) arr.put(c.toJson());
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_CHECKLIST, arr.toString()).apply();
    }

    public static synchronized void addOrUpdateChecklist(Context ctx, ChecklistItem item) {
        List<ChecklistItem> list = loadChecklist(ctx);
        if (item.id <= 0) {
            item.id = allocateId(ctx);
            item.createdMs = System.currentTimeMillis();
        }
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == item.id) {
                list.set(i, item);
                found = true;
                break;
            }
        }
        if (!found) list.add(item);
        saveChecklist(ctx, list);
    }

    public static synchronized void deleteChecklistItem(Context ctx, int id) {
        List<ChecklistItem> list = loadChecklist(ctx);
        List<ChecklistItem> out = new ArrayList<>();
        for (ChecklistItem c : list) {
            if (c.id != id) out.add(c);
        }
        saveChecklist(ctx, out);
    }

    public static synchronized void clearCompletedChecklist(Context ctx) {
        List<ChecklistItem> list = loadChecklist(ctx);
        List<ChecklistItem> out = new ArrayList<>();
        for (ChecklistItem c : list) {
            if (!c.done) out.add(c);
        }
        saveChecklist(ctx, out);
    }

    // ===== Exam Schedule CRUD =====
    public static synchronized List<ExamSessionItem> loadExamSchedule(Context ctx) {
        List<ExamSessionItem> list = new ArrayList<>();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_EXAM_SCHEDULE, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(ExamSessionItem.fromJson(o));
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(list, Comparator.comparingLong(ExamSessionItem::getStartMillis));
        return list;
    }

    public static synchronized void saveExamSession(Context ctx, ExamSessionItem item) {
        List<ExamSessionItem> list = loadExamSchedule(ctx);
        if (item.id <= 0) item.id = allocateId(ctx);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == item.id) {
                list.set(i, item);
                found = true;
                break;
            }
        }
        if (!found) list.add(item);
        JSONArray arr = new JSONArray();
        for (ExamSessionItem s : list) arr.put(s.toJson());
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_EXAM_SCHEDULE, arr.toString()).apply();
    }

    public static synchronized void deleteExamSession(Context ctx, int id) {
        List<ExamSessionItem> list = loadExamSchedule(ctx);
        JSONArray arr = new JSONArray();
        for (ExamSessionItem s : list) {
            if (s.id != id) arr.put(s.toJson());
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_EXAM_SCHEDULE, arr.toString()).apply();
    }

    // ===== Weekly Timetable CRUD =====
    public static synchronized List<ClassSlotItem> loadWeeklyTimetable(Context ctx) {
        List<ClassSlotItem> list = new ArrayList<>();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_WEEKLY_TIMETABLE, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(ClassSlotItem.fromJson(o));
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(list, (a, b) -> {
            if (a.weekday != b.weekday) return Integer.compare(a.weekday, b.weekday);
            return Integer.compare(a.period, b.period);
        });
        return list;
    }

    public static synchronized void saveClassSlot(Context ctx, ClassSlotItem item) {
        List<ClassSlotItem> list = loadWeeklyTimetable(ctx);
        if (item.id <= 0) item.id = allocateId(ctx);
        boolean found = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            ClassSlotItem ex = list.get(i);
            if (ex.id == item.id) {
                list.set(i, item);
                found = true;
            } else if (ex.weekday == item.weekday && ex.period == item.period) {
                // Prevent duplicate slots occupying the exact same (weekday, period)
                list.remove(i);
            }
        }
        if (!found) list.add(item);
        JSONArray arr = new JSONArray();
        for (ClassSlotItem c : list) arr.put(c.toJson());
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_WEEKLY_TIMETABLE, arr.toString()).apply();
        HYJTimetableWidgetProvider.requestUpdate(ctx.getApplicationContext());
    }

    public static synchronized void deleteClassSlot(Context ctx, int id) {
        List<ClassSlotItem> list = loadWeeklyTimetable(ctx);
        JSONArray arr = new JSONArray();
        for (ClassSlotItem c : list) {
            if (c.id != id) arr.put(c.toJson());
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_WEEKLY_TIMETABLE, arr.toString()).apply();
        HYJTimetableWidgetProvider.requestUpdate(ctx.getApplicationContext());
    }

    // ===== Sticky Notes CRUD =====
    public static synchronized List<StickyNoteItem> loadNotes(Context ctx) {
        List<StickyNoteItem> list = new ArrayList<>();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_NOTES, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(StickyNoteItem.fromJson(o));
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(list, (a, b) -> {
            if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
            return Long.compare(b.updatedMs, a.updatedMs);
        });
        return list;
    }

    public static synchronized void saveNote(Context ctx, StickyNoteItem item) {
        saveNote(ctx, item, true);
    }

    public static synchronized void saveNote(Context ctx, StickyNoteItem item, boolean touchUpdatedMs) {
        List<StickyNoteItem> list = loadNotes(ctx);
        if (item.id <= 0) {
            item.id = allocateId(ctx);
            item.updatedMs = System.currentTimeMillis();
        } else if (touchUpdatedMs || item.updatedMs <= 0L) {
            item.updatedMs = System.currentTimeMillis();
        }
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == item.id) {
                list.set(i, item);
                found = true;
                break;
            }
        }
        if (!found) list.add(item);
        JSONArray arr = new JSONArray();
        for (StickyNoteItem n : list) arr.put(n.toJson());
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_NOTES, arr.toString()).apply();
    }

    public static synchronized void deleteNote(Context ctx, int id) {
        List<StickyNoteItem> list = loadNotes(ctx);
        JSONArray arr = new JSONArray();
        for (StickyNoteItem n : list) {
            if (n.id != id) {
                arr.put(n.toJson());
            } else {
                for (String img : n.getNormalizedImageFiles()) {
                    deleteStoredImage(ctx, img);
                }
            }
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_NOTES, arr.toString()).apply();
    }

    // ===== Photo Vault CRUD =====
    public static synchronized List<PhotoNoteItem> loadPhotos(Context ctx) {
        List<PhotoNoteItem> list = new ArrayList<>();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_PHOTOS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(PhotoNoteItem.fromJson(o));
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(list, (a, b) -> Long.compare(b.createdMs, a.createdMs));
        return list;
    }

    public static synchronized void savePhoto(Context ctx, PhotoNoteItem item) {
        List<PhotoNoteItem> list = loadPhotos(ctx);
        if (item.id <= 0) {
            item.id = allocateId(ctx);
            item.createdMs = System.currentTimeMillis();
        }
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == item.id) {
                list.set(i, item);
                found = true;
                break;
            }
        }
        if (!found) list.add(item);
        JSONArray arr = new JSONArray();
        for (PhotoNoteItem p : list) arr.put(p.toJson());
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_PHOTOS, arr.toString()).apply();
    }

    public static synchronized void deletePhoto(Context ctx, int id) {
        List<PhotoNoteItem> list = loadPhotos(ctx);
        JSONArray arr = new JSONArray();
        for (PhotoNoteItem p : list) {
            if (p.id == id) {
                File f = resolvePhotoFile(ctx, p.fileName);
                if (f != null && f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            } else {
                arr.put(p.toJson());
            }
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_PHOTOS, arr.toString()).apply();
    }

    public static synchronized int replaceOrMergeExamSchedule(
            Context ctx, List<ExamSessionItem> incoming, boolean replaceAll) {
        if (incoming == null || incoming.isEmpty()) return 0;
        List<ExamSessionItem> base = replaceAll ? new ArrayList<>() : loadExamSchedule(ctx);
        int count = 0;
        for (ExamSessionItem item : incoming) {
            if (item == null || item.subject == null || item.subject.trim().isEmpty()) continue;
            item.subject = item.subject.trim();
            if (item.scope == null) item.scope = "";
            item.dateLabel = String.format(Locale.US, "%04d/%02d/%02d", item.year, item.month, item.day);
            if (item.periodLabel == null || item.periodLabel.trim().isEmpty()) item.periodLabel = "第 1 節";
            // Merge deduplication by same date + start time + normalized subject
            boolean replaced = false;
            if (!replaceAll) {
                String normSubj = item.subject.trim().toLowerCase(Locale.ROOT);
                for (int i = 0; i < base.size(); i++) {
                    ExamSessionItem ex = base.get(i);
                    String exSubj = ex.subject != null ? ex.subject.trim().toLowerCase(Locale.ROOT) : "";
                    if (ex.year == item.year && ex.month == item.month && ex.day == item.day
                            && ex.startHour == item.startHour && ex.startMinute == item.startMinute
                            && normSubj.equals(exSubj)) {
                        item.id = ex.id;
                        base.set(i, item);
                        replaced = true;
                        break;
                    }
                }
            }
            if (!replaced) {
                item.id = allocateId(ctx);
                base.add(item);
            }
            count++;
        }
        Collections.sort(base, Comparator.comparingLong(ExamSessionItem::getStartMillis));
        JSONArray arr = new JSONArray();
        for (ExamSessionItem s : base) arr.put(s.toJson());
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_EXAM_SCHEDULE, arr.toString()).apply();
        return count;
    }

    public static synchronized int replaceOrMergeWeeklyTimetable(
            Context ctx, List<ClassSlotItem> incoming, boolean replaceAll) {
        if (incoming == null || incoming.isEmpty()) return 0;
        List<ClassSlotItem> base = replaceAll ? new ArrayList<>() : loadWeeklyTimetable(ctx);
        int count = 0;
        for (ClassSlotItem item : incoming) {
            if (item == null || item.subject == null || item.subject.trim().isEmpty()) continue;
            item.weekday = clamp(item.weekday, 1, 5);
            item.period = clamp(item.period, 1, 8);
            item.subject = item.subject.trim();
            if (item.roomOrNote == null) item.roomOrNote = "";
            boolean replaced = false;
            for (int i = 0; i < base.size(); i++) {
                ClassSlotItem ex = base.get(i);
                if (ex.weekday == item.weekday && ex.period == item.period) {
                    item.id = ex.id > 0 ? ex.id : allocateId(ctx);
                    base.set(i, item);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                item.id = allocateId(ctx);
                base.add(item);
            }
            count++;
        }
        Collections.sort(base, (a, b) -> {
            if (a.weekday != b.weekday) return Integer.compare(a.weekday, b.weekday);
            return Integer.compare(a.period, b.period);
        });
        JSONArray arr = new JSONArray();
        for (ClassSlotItem c : base) arr.put(c.toJson());
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_WEEKLY_TIMETABLE, arr.toString()).apply();
        HYJTimetableWidgetProvider.requestUpdate(ctx.getApplicationContext());
        return count;
    }

    public static synchronized int batchDeleteNotes(Context ctx, Set<Integer> ids) {
        if (ids == null || ids.isEmpty()) return 0;
        List<StickyNoteItem> list = loadNotes(ctx);
        JSONArray arr = new JSONArray();
        int removed = 0;
        for (StickyNoteItem n : list) {
            if (ids.contains(n.id)) {
                removed++;
                for (String img : n.getNormalizedImageFiles()) {
                    deleteStoredImage(ctx, img);
                }
            } else {
                arr.put(n.toJson());
            }
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_NOTES, arr.toString()).apply();
        return removed;
    }

    public static synchronized int batchUpdateNotes(
            Context ctx, Set<Integer> ids, String newSubject, String newColorKey) {
        if (ids == null || ids.isEmpty()) return 0;
        List<StickyNoteItem> list = loadNotes(ctx);
        int updated = 0;
        JSONArray arr = new JSONArray();
        for (StickyNoteItem n : list) {
            if (ids.contains(n.id)) {
                if (newSubject != null && !newSubject.isEmpty()) n.subject = newSubject;
                if (newColorKey != null && !newColorKey.isEmpty()) n.colorKey = newColorKey;
                updated++;
            }
            arr.put(n.toJson());
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_NOTES, arr.toString()).apply();
        return updated;
    }

    public static synchronized int batchDeletePhotos(Context ctx, Set<Integer> ids) {
        if (ids == null || ids.isEmpty()) return 0;
        List<PhotoNoteItem> list = loadPhotos(ctx);
        JSONArray arr = new JSONArray();
        int removed = 0;
        for (PhotoNoteItem p : list) {
            if (ids.contains(p.id)) {
                removed++;
                File f = resolvePhotoFile(ctx, p.fileName);
                if (f != null && f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            } else {
                arr.put(p.toJson());
            }
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_PHOTOS, arr.toString()).apply();
        return removed;
    }

    public static synchronized int batchMovePhotosSubject(Context ctx, Set<Integer> ids, String newSubject) {
        if (ids == null || ids.isEmpty() || newSubject == null || newSubject.isEmpty()) return 0;
        List<PhotoNoteItem> list = loadPhotos(ctx);
        JSONArray arr = new JSONArray();
        int updated = 0;
        for (PhotoNoteItem p : list) {
            if (ids.contains(p.id)) {
                p.subject = newSubject;
                updated++;
            }
            arr.put(p.toJson());
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_PHOTOS, arr.toString()).apply();
        return updated;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}

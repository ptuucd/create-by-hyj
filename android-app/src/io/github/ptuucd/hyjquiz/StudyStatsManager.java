package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Tracks daily study check-ins, consecutive learning streaks, and active foreground
 * study minutes locally, and renders a sleek 28-day study heatmap & stats bottom sheet.
 */
public final class StudyStatsManager {

    private static final String PREFS_NAME = "hyj_study_stats_prefs";
    private static final String KEY_DAILY_SECONDS_JSON = "daily_seconds_json";
    private static final String KEY_BEST_STREAK = "best_streak";
    private static final String KEY_TOTAL_SECONDS = "total_seconds_all_time";
    private static final String KEY_TOTAL_CHECKIN_DAYS = "total_checkin_days_all_time";
    private static final String KEY_LAST_CHECKIN_DATE = "last_checkin_date";
    private static final int MAX_STORED_DAYS = 90;
    private static final long MAX_SINGLE_SESSION_SEC = 3L * 60L * 60L; // 3h cap per resume/pause chunk

    private static final String[] WEEKDAY_SHORT = {"日", "一", "二", "三", "四", "五", "六"};

    private static long activeSessionStartElapsedMs = 0L;

    private StudyStatsManager() {
    }

    public static final class DayRecord {
        public final String dateKey;
        public final String weekdayLabel;
        public final int dayOfMonth;
        public final int minutes;
        public final boolean checkedIn;
        public final boolean isToday;

        DayRecord(String dateKey, String weekdayLabel, int dayOfMonth,
                  int minutes, boolean checkedIn, boolean isToday) {
            this.dateKey = dateKey;
            this.weekdayLabel = weekdayLabel;
            this.dayOfMonth = dayOfMonth;
            this.minutes = minutes;
            this.checkedIn = checkedIn;
            this.isToday = isToday;
        }
    }

    public static final class StatsSnapshot {
        public final int currentStreak;
        public final int bestStreak;
        public final int todayMinutes;
        public final int todaySeconds;
        public final int weekMinutes;
        public final int totalMinutes;
        public final int totalCheckInDays;
        public final List<DayRecord> last7Days;
        public final List<DayRecord> last28Days;

        StatsSnapshot(int currentStreak, int bestStreak, int todayMinutes, int todaySeconds,
                      int weekMinutes, int totalMinutes, int totalCheckInDays,
                      List<DayRecord> last7Days, List<DayRecord> last28Days) {
            this.currentStreak = currentStreak;
            this.bestStreak = bestStreak;
            this.todayMinutes = todayMinutes;
            this.todaySeconds = todaySeconds;
            this.weekMinutes = weekMinutes;
            this.totalMinutes = totalMinutes;
            this.totalCheckInDays = totalCheckInDays;
            this.last7Days = last7Days;
            this.last28Days = last28Days;
        }
    }

    /**
     * Marks today as checked-in and starts the foreground active timer.
     * Returns true if this is the very first check-in for today.
     */
    public static synchronized boolean onSessionResume(Context context) {
        activeSessionStartElapsedMs = SystemClock.elapsedRealtime();
        if (context == null) return false;
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            Calendar nowCal = Calendar.getInstance();
            String today = formatDateKey(nowCal);
            String lastDate = prefs.getString(KEY_LAST_CHECKIN_DATE, "");
            boolean firstToday = !today.equals(lastDate);

            Map<String, Integer> map = loadDailySecondsMap(prefs);
            int totalCheckInDays = Math.max(prefs.getInt(KEY_TOTAL_CHECKIN_DAYS, 0), map.size());
            if (!map.containsKey(today)) {
                map.put(today, 0);
                totalCheckInDays++;
            }
            pruneOldEntries(map, nowCal);
            totalCheckInDays = Math.max(totalCheckInDays, map.size());

            int streak = computeStreakFromDates(map.keySet(), nowCal);
            int best = Math.max(streak, prefs.getInt(KEY_BEST_STREAK, 0));

            prefs.edit()
                    .putString(KEY_DAILY_SECONDS_JSON, toJsonString(map))
                    .putString(KEY_LAST_CHECKIN_DATE, today)
                    .putInt(KEY_BEST_STREAK, best)
                    .putInt(KEY_TOTAL_CHECKIN_DAYS, totalCheckInDays)
                    .apply();
            return firstToday;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Flushes elapsed foreground study seconds into today's counter.
     */
    public static synchronized void onSessionPause(Context context) {
        if (activeSessionStartElapsedMs <= 0L) return;
        long elapsedSec = (SystemClock.elapsedRealtime() - activeSessionStartElapsedMs) / 1000L;
        activeSessionStartElapsedMs = 0L;
        if (context == null || elapsedSec <= 0L) return;

        long clampedSec = Math.min(elapsedSec, MAX_SINGLE_SESSION_SEC);
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            Calendar nowCal = Calendar.getInstance();
            String today = formatDateKey(nowCal);
            Map<String, Integer> map = loadDailySecondsMap(prefs);
            int totalCheckInDays = Math.max(prefs.getInt(KEY_TOTAL_CHECKIN_DAYS, 0), map.size());
            boolean isNewDay = !map.containsKey(today);
            int prev = isNewDay ? 0 : map.get(today);
            map.put(today, prev + (int) clampedSec);
            if (isNewDay) {
                totalCheckInDays++;
            }
            pruneOldEntries(map, nowCal);
            totalCheckInDays = Math.max(totalCheckInDays, map.size());

            long totalAll = prefs.getLong(KEY_TOTAL_SECONDS, 0L) + clampedSec;
            int streak = computeStreakFromDates(map.keySet(), nowCal);
            int best = Math.max(streak, prefs.getInt(KEY_BEST_STREAK, 0));

            prefs.edit()
                    .putString(KEY_DAILY_SECONDS_JSON, toJsonString(map))
                    .putLong(KEY_TOTAL_SECONDS, totalAll)
                    .putString(KEY_LAST_CHECKIN_DATE, today)
                    .putInt(KEY_BEST_STREAK, best)
                    .putInt(KEY_TOTAL_CHECKIN_DAYS, totalCheckInDays)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Flushes elapsed foreground seconds immediately while keeping the foreground session timer active.
     */
    static synchronized void flushActiveSession(Context context) {
        if (activeSessionStartElapsedMs <= 0L) return;
        onSessionPause(context);
        activeSessionStartElapsedMs = SystemClock.elapsedRealtime();
    }

    /**
     * Re-anchors the foreground timer after a backup restore so pre-restore elapsed time is not added onto restored data.
     */
    static synchronized void resetActiveSessionTimer() {
        if (activeSessionStartElapsedMs > 0L) {
            activeSessionStartElapsedMs = SystemClock.elapsedRealtime();
        }
    }

    public static synchronized StatsSnapshot getSnapshot(Context context) {
        Calendar nowCal = Calendar.getInstance();
        String todayKey = formatDateKey(nowCal);

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Map<String, Integer> map = loadDailySecondsMap(prefs);

        long liveDeltaSec = 0L;
        if (activeSessionStartElapsedMs > 0L) {
            liveDeltaSec = Math.min(MAX_SINGLE_SESSION_SEC,
                    Math.max(0L, (SystemClock.elapsedRealtime() - activeSessionStartElapsedMs) / 1000L));
        }

        int savedTodaySec = map.containsKey(todayKey) ? map.get(todayKey) : 0;
        int liveTodaySec = savedTodaySec + (int) liveDeltaSec;
        boolean addedLiveToday = !map.containsKey(todayKey) && liveDeltaSec > 0L;
        if (map.containsKey(todayKey) || liveDeltaSec > 0L) {
            map.put(todayKey, liveTodaySec);
        }

        int currentStreak = computeStreakFromDates(map.keySet(), nowCal);
        int bestStreak = Math.max(currentStreak, prefs.getInt(KEY_BEST_STREAK, currentStreak));
        int savedCheckInDays = prefs.getInt(KEY_TOTAL_CHECKIN_DAYS, 0) + (addedLiveToday ? 1 : 0);
        int totalCheckInDays = Math.max(savedCheckInDays, map.size());
        long totalAllSec = prefs.getLong(KEY_TOTAL_SECONDS, 0L) + liveDeltaSec;
        if (totalAllSec < liveTodaySec) {
            totalAllSec = liveTodaySec;
        }

        List<DayRecord> last28 = new ArrayList<>(28);
        int weekSec = 0;
        for (int offset = 27; offset >= 0; offset--) {
            Calendar c = (Calendar) nowCal.clone();
            c.add(Calendar.DAY_OF_YEAR, -offset);
            String key = formatDateKey(c);
            boolean checked = map.containsKey(key);
            int sec = checked ? map.get(key) : 0;
            int mins = sec / 60;
            if (offset < 7) {
                weekSec += sec;
            }
            int dow = c.get(Calendar.DAY_OF_WEEK) - 1; // Sun=0..Sat=6
            String wLbl = WEEKDAY_SHORT[Math.max(0, Math.min(6, dow))];
            last28.add(new DayRecord(key, wLbl, c.get(Calendar.DAY_OF_MONTH), mins, checked, offset == 0));
        }
        List<DayRecord> last7 = new ArrayList<>(last28.subList(21, 28));

        return new StatsSnapshot(
                currentStreak,
                bestStreak,
                liveTodaySec / 60,
                liveTodaySec,
                weekSec / 60,
                (int) (totalAllSec / 60L),
                totalCheckInDays,
                last7,
                last28
        );
    }

    /**
     * Pure-JVM testable consecutive streak calculation ending at `todayCal`.
     */
    static int computeStreakFromDates(Set<String> checkedDates, Calendar todayCal) {
        if (checkedDates == null || checkedDates.isEmpty() || todayCal == null) return 0;
        Calendar cursor = (Calendar) todayCal.clone();
        int streak = 0;
        // If today isn't checked yet, allow continuing from yesterday
        if (!checkedDates.contains(formatDateKey(cursor))) {
            cursor.add(Calendar.DAY_OF_YEAR, -1);
        }
        while (checkedDates.contains(formatDateKey(cursor)) && streak < 3650) {
            streak++;
            cursor.add(Calendar.DAY_OF_YEAR, -1);
        }
        return streak;
    }

    static String formatDurationLabel(int totalMinutes, int todaySecondsIfToday) {
        if (totalMinutes <= 0) {
            if (todaySecondsIfToday > 0) {
                return todaySecondsIfToday + " 秒";
            }
            return "0 分鐘";
        }
        if (totalMinutes >= 60) {
            int hrs = totalMinutes / 60;
            int rem = totalMinutes % 60;
            return rem > 0 ? (hrs + " 小時 " + rem + " 分") : (hrs + " 小時");
        }
        return totalMinutes + " 分鐘";
    }

    public static String getMotivationText(int streak, int todayMinutes) {
        if (streak >= 14) {
            return "🔥 超強毅力！連續打卡 " + streak + " 天，考前衝刺狀態滿格！";
        }
        if (streak >= 7) {
            return "⚡ 連續學習滿一週了！保持這個節奏，段考穩拿高分！";
        }
        if (streak >= 3) {
            return "✨ 已連續學習 " + streak + " 天，習慣正在養成，繼續保持！";
        }
        if (todayMinutes >= 15) {
            return "💪 今天已經專注刷了 " + todayMinutes + " 分鐘，明天記得回來延續連續紀錄！";
        }
        return "🎯 每天打開刷幾題就能延續連續天數，積少成多考前更輕鬆！";
    }

    private static String formatDateKey(Calendar cal) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.getTime());
    }

    private static Map<String, Integer> loadDailySecondsMap(SharedPreferences prefs) {
        Map<String, Integer> map = new HashMap<>();
        String raw = prefs.getString(KEY_DAILY_SECONDS_JSON, "{}");
        try {
            JSONObject obj = new JSONObject(raw);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (k != null && k.length() == 10) {
                    map.put(k, Math.max(0, obj.optInt(k, 0)));
                }
            }
        } catch (Throwable ignored) {
        }
        return map;
    }

    private static String toJsonString(Map<String, Integer> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (Throwable ignored) {
            }
        }
        return obj.toString();
    }

    static void pruneOldEntries(Map<String, Integer> map, Calendar todayCal) {
        if (map == null || map.size() <= MAX_STORED_DAYS) return;
        Calendar baseCal = todayCal != null ? (Calendar) todayCal.clone() : Calendar.getInstance();
        Calendar cutoff = (Calendar) baseCal.clone();
        cutoff.add(Calendar.DAY_OF_YEAR, -MAX_STORED_DAYS);
        String keepFromKey = formatDateKey(cutoff);

        // Never prune dates belonging to the active consecutive streak (even if > 90 days)
        int activeStreak = computeStreakFromDates(map.keySet(), baseCal);
        if (activeStreak > MAX_STORED_DAYS) {
            Calendar streakStart = (Calendar) baseCal.clone();
            if (!map.containsKey(formatDateKey(streakStart))) {
                streakStart.add(Calendar.DAY_OF_YEAR, -1);
            }
            streakStart.add(Calendar.DAY_OF_YEAR, -(activeStreak - 1));
            String streakStartKey = formatDateKey(streakStart);
            if (streakStartKey.compareTo(keepFromKey) < 0) {
                keepFromKey = streakStartKey;
            }
        }

        Set<String> toRemove = new HashSet<>();
        for (String key : map.keySet()) {
            if (key.compareTo(keepFromKey) < 0) {
                toRemove.add(key);
            }
        }
        for (String k : toRemove) {
            map.remove(k);
        }
    }

    /**
     * Renders a sleek, theme-aware Study Streak & 28-Day Heatmap detail bottom sheet.
     */
    public static void showStudyStatsSheet(Activity activity, boolean dark) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            StatsSnapshot stats = getSnapshot(activity);
            final Dialog sheet = new Dialog(activity,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            float corner = dp(activity, 26);
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable rootBg = new GradientDrawable();
            rootBg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
            rootBg.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
            if (dark) {
                rootBg.setStroke(dp(activity, 1), Color.argb(34, 226, 232, 240));
            }
            root.setBackground(rootBg);

            // Top Flame Streak Hero Banner
            LinearLayout hero = new LinearLayout(activity);
            hero.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable heroBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    dark
                            ? new int[]{Color.parseColor("#0E1525"), Color.parseColor("#1D2D50"), Color.parseColor("#312E81")}
                            : new int[]{Color.parseColor("#0B132B"), Color.parseColor("#1E3A8A"), Color.parseColor("#4338CA")}
            );
            heroBg.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
            hero.setBackground(heroBg);
            hero.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 18));

            View handle = new View(activity);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.argb(90, 255, 255, 255));
            hBg.setCornerRadius(dp(activity, 99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(activity, 12);
            hero.addView(handle, hLp);

            LinearLayout heroRow = new LinearLayout(activity);
            heroRow.setOrientation(LinearLayout.HORIZONTAL);
            heroRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView flameCircle = new TextView(activity);
            flameCircle.setText("🔥");
            flameCircle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
            flameCircle.setGravity(Gravity.CENTER);
            GradientDrawable fcBg = new GradientDrawable();
            fcBg.setColor(Color.argb(45, 250, 204, 21));
            fcBg.setCornerRadius(dp(activity, 16));
            fcBg.setStroke(dp(activity, 1), Color.argb(110, 250, 204, 21));
            flameCircle.setBackground(fcBg);
            LinearLayout.LayoutParams fcLp = new LinearLayout.LayoutParams(dp(activity, 54), dp(activity, 54));
            fcLp.rightMargin = dp(activity, 14);
            heroRow.addView(flameCircle, fcLp);

            LinearLayout titleCol = new LinearLayout(activity);
            titleCol.setOrientation(LinearLayout.VERTICAL);

            TextView bigStreak = new TextView(activity);
            bigStreak.setText("連續打卡 " + stats.currentStreak + " 天");
            bigStreak.setTextColor(Color.WHITE);
            bigStreak.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
            bigStreak.setTypeface(Typeface.DEFAULT_BOLD);
            titleCol.addView(bigStreak);

            TextView subToday = new TextView(activity);
            subToday.setText("今日已刷 " + formatDurationLabel(stats.todayMinutes, stats.todaySeconds)
                    + "  •  最高紀錄 " + stats.bestStreak + " 天");
            subToday.setTextColor(Color.parseColor("#BFDBFE"));
            subToday.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stLp.topMargin = dp(activity, 3);
            titleCol.addView(subToday, stLp);

            heroRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hero.addView(heroRow);
            root.addView(hero);

            // Scrollable Body
            ScrollView scroll = new ScrollView(activity);
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14));

            // 2x2 Summary Stat Grid
            LinearLayout row1 = new LinearLayout(activity);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            row1.addView(createStatTile(activity, "今日學習",
                    formatDurationLabel(stats.todayMinutes, stats.todaySeconds), "#3B82F6", dark),
                    weightedLp(dp(activity, 8)));
            row1.addView(createStatTile(activity, "近 7 天累積",
                    formatDurationLabel(stats.weekMinutes, 0), "#8B5CF6", dark),
                    weightedLp(0));
            body.addView(row1);

            LinearLayout row2 = new LinearLayout(activity);
            row2.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            r2Lp.topMargin = dp(activity, 8);
            r2Lp.bottomMargin = dp(activity, 16);
            row2.addView(createStatTile(activity, "累計打卡天數",
                    stats.totalCheckInDays + " 天", "#10B981", dark),
                    weightedLp(dp(activity, 8)));
            row2.addView(createStatTile(activity, "總學習時間",
                    formatDurationLabel(stats.totalMinutes, stats.todaySeconds), "#F59E0B", dark),
                    weightedLp(0));
            body.addView(row2, r2Lp);

            // 28-Day Visual Heatmap Calendar (4 rows x 7 cols)
            TextView mapHeader = new TextView(activity);
            mapHeader.setText("📅 近 28 天學習熱力圖");
            mapHeader.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
            mapHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            mapHeader.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams mhLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mhLp.bottomMargin = dp(activity, 8);
            body.addView(mapHeader, mhLp);

            LinearLayout mapCard = new LinearLayout(activity);
            mapCard.setOrientation(LinearLayout.VERTICAL);
            mapCard.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
            GradientDrawable mcBg = new GradientDrawable();
            mcBg.setColor(Color.parseColor(dark ? "#131B2E" : "#F8FAFC"));
            mcBg.setCornerRadius(dp(activity, 16));
            mcBg.setStroke(dp(activity, 1), dark ? Color.argb(26, 255, 255, 255) : Color.parseColor("#E2E8F0"));
            mapCard.setBackground(mcBg);

            for (int r = 0; r < 4; r++) {
                LinearLayout weekRow = new LinearLayout(activity);
                weekRow.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < 7; c++) {
                    DayRecord rec = stats.last28Days.get(r * 7 + c);
                    TextView cell = new TextView(activity);
                    cell.setText(String.valueOf(rec.dayOfMonth));
                    cell.setGravity(Gravity.CENTER);
                    cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                    cell.setTypeface(rec.isToday || rec.checkedIn ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

                    GradientDrawable cellBg = new GradientDrawable();
                    cellBg.setCornerRadius(dp(activity, 8));
                    if (!rec.checkedIn) {
                        cellBg.setColor(Color.parseColor(dark ? "#1E293B" : "#E2E8F0"));
                        cell.setTextColor(Color.parseColor(dark ? "#64748B" : "#94A3B8"));
                    } else if (rec.minutes >= 30) {
                        cellBg.setColor(Color.parseColor("#2563EB"));
                        cell.setTextColor(Color.WHITE);
                    } else if (rec.minutes >= 10) {
                        cellBg.setColor(Color.parseColor(dark ? "#1D4ED8" : "#3B82F6"));
                        cell.setTextColor(Color.WHITE);
                    } else {
                        cellBg.setColor(dark ? Color.argb(95, 59, 130, 246) : Color.parseColor("#93C5FD"));
                        cell.setTextColor(dark ? Color.parseColor("#EFF6FF") : Color.parseColor("#1E3A8A"));
                    }
                    if (rec.isToday) {
                        cellBg.setStroke(dp(activity, 2), Color.parseColor("#FACC15"));
                    }
                    cell.setBackground(cellBg);

                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, dp(activity, 34), 1f);
                    if (c < 6) cellLp.rightMargin = dp(activity, 5);
                    weekRow.addView(cell, cellLp);
                }
                LinearLayout.LayoutParams wrLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (r < 3) wrLp.bottomMargin = dp(activity, 5);
                mapCard.addView(weekRow, wrLp);
            }

            // Legend row
            TextView legend = new TextView(activity);
            legend.setText("金框 = 今天  •  顏色越深代表當日專注刷題時間越長");
            legend.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            legend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            legend.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lgLp.topMargin = dp(activity, 10);
            mapCard.addView(legend, lgLp);

            body.addView(mapCard);

            // Motivation tip card
            TextView tip = new TextView(activity);
            tip.setText(getMotivationText(stats.currentStreak, stats.todayMinutes));
            tip.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#92400E"));
            tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tip.setPadding(dp(activity, 14), dp(activity, 11), dp(activity, 14), dp(activity, 11));
            GradientDrawable tipBg = new GradientDrawable();
            tipBg.setColor(dark ? Color.argb(38, 245, 158, 11) : Color.parseColor("#FFFBEB"));
            tipBg.setCornerRadius(dp(activity, 13));
            tipBg.setStroke(dp(activity, 1), dark ? Color.argb(80, 251, 191, 36) : Color.parseColor("#FDE68A"));
            tip.setBackground(tipBg);
            LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tipLp.topMargin = dp(activity, 12);
            body.addView(tip, tipLp);

            scroll.addView(body);
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            // Close Button Footer
            LinearLayout footer = new LinearLayout(activity);
            footer.setBackgroundColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
            footer.setPadding(dp(activity, 18), dp(activity, 10), dp(activity, 18), dp(activity, 16));

            Button closeBtn = new Button(activity);
            closeBtn.setText("繼續刷題 💪");
            closeBtn.setAllCaps(false);
            closeBtn.setTextColor(Color.WHITE);
            closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            closeBtn.setTypeface(Typeface.DEFAULT_BOLD);
            closeBtn.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 12));
            closeBtn.setMinHeight(0);
            closeBtn.setMinimumHeight(0);
            closeBtn.setStateListAnimator(null);
            GradientDrawable cBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
            );
            cBg.setCornerRadius(dp(activity, 999));
            closeBtn.setBackground(cBg);
            closeBtn.setOnClickListener(v -> sheet.dismiss());
            footer.addView(closeBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(footer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            sheet.setContentView(BottomSheetDragHelper.wrap(sheet, root, true));
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.80f);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxH);
            }
            BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    private static LinearLayout createStatTile(Context ctx, String label, String value,
                                               String accentHex, boolean dark) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(ctx, 13), dp(ctx, 11), dp(ctx, 13), dp(ctx, 11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#131B2E" : "#F8FAFC"));
        bg.setCornerRadius(dp(ctx, 14));
        bg.setStroke(dp(ctx, 1), dark ? Color.argb(26, 255, 255, 255) : Color.parseColor("#E2E8F0"));
        tile.setBackground(bg);

        TextView lbl = new TextView(ctx);
        lbl.setText(label);
        lbl.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tile.addView(lbl);

        TextView val = new TextView(ctx);
        val.setText(value);
        val.setTextColor(Color.parseColor(dark ? "#F1F5F9" : accentHex));
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = dp(ctx, 3);
        tile.addView(val, vLp);
        return tile;
    }

    private static LinearLayout.LayoutParams weightedLp(int rightMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = rightMargin;
        return lp;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}

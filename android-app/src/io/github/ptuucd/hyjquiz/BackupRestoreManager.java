package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Local 1-Tap Backup & Restore Manager (.hyjbackup.json):
 * - Exports & restores EE Pet level/EXP/styles, 20 blind-box cosmetics, 14 badges,
 *   study streak & heatmap history, exam countdowns, checklists, exam schedules,
 *   sticky notes, reminders, and UI preferences.
 * - Uses Android SAF (ACTION_CREATE_DOCUMENT / ACTION_OPEN_DOCUMENT) — zero storage permissions!
 * - Verifies SHA-256 integrity checksum and previews backup summary before overwriting local data.
 * - Never exports or imports admin session flags or sensitive auth tokens.
 */
public final class BackupRestoreManager {

    public static final String FORMAT_ID = "hyj_quiz_backup";
    public static final int SCHEMA_VERSION = 1;
    private static final int MAX_BACKUP_BYTES = 4 * 1024 * 1024; // 4 MB safety cap

    static final String[] BACKUP_PREF_FILES = {
            "hyj_ee_pet_prefs",
            "hyj_gamification_prefs",
            "hyj_study_stats_prefs",
            "hyj_study_hub_prefs",
            "hyj_reminders_prefs",
            "hyj_app_ui_prefs"
    };

    // Keys explicitly excluded from backup & restore for security / local binary safety
    private static final Map<String, Set<String>> EXCLUDED_KEYS = new HashMap<>();
    static {
        EXCLUDED_KEYS.put("hyj_ee_pet_prefs", new HashSet<>(Arrays.asList(
                "admin_session_active",
                "admin_session_label"
        )));
        EXCLUDED_KEYS.put("hyj_study_hub_prefs", new HashSet<>(Collections.singletonList(
                "hub_photos_json"
        )));
    }

    public interface BackupHostCallbacks {
        void onRequestSaveBackupFile(String suggestedFileName);
        void onRequestPickRestoreFile();
    }

    public static final class ParsedBackup {
        public final String appVersion;
        public final long exportedAtMs;
        public final String petName;
        public final int petLevel;
        public final int unlockedLootCount;
        public final int unlockedBadgeCount;
        public final int bestStreak;
        public final int countdownCount;
        public final int noteCount;
        public final int reminderCount;
        public final Map<String, Map<String, Object>> prefsByFile;

        ParsedBackup(String appVersion, long exportedAtMs, String petName, int petLevel,
                     int unlockedLootCount, int unlockedBadgeCount, int bestStreak,
                     int countdownCount, int noteCount, int reminderCount,
                     Map<String, Map<String, Object>> prefsByFile) {
            this.appVersion = appVersion;
            this.exportedAtMs = exportedAtMs;
            this.petName = petName;
            this.petLevel = petLevel;
            this.unlockedLootCount = unlockedLootCount;
            this.unlockedBadgeCount = unlockedBadgeCount;
            this.bestStreak = bestStreak;
            this.countdownCount = countdownCount;
            this.noteCount = noteCount;
            this.reminderCount = reminderCount;
            this.prefsByFile = prefsByFile;
        }
    }

    private BackupRestoreManager() {
    }

    public static String buildSuggestedFileName() {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        return "HYJ_Backup_" + stamp + ".hyjbackup.json";
    }

    /**
     * Collects all supported user SharedPreferences and produces a checksum-verified JSON string.
     */
    public static String exportLocalBackupJson(Context ctx) throws Exception {
        Map<String, Map<String, Object>> allPrefs = new LinkedHashMap<>();
        for (String prefName : BACKUP_PREF_FILES) {
            SharedPreferences sp = ctx.getSharedPreferences(prefName, Context.MODE_PRIVATE);
            Map<String, ?> raw = sp.getAll();
            Map<String, Object> filtered = new LinkedHashMap<>();
            Set<String> blocked = EXCLUDED_KEYS.get(prefName);
            if (raw != null) {
                for (Map.Entry<String, ?> e : raw.entrySet()) {
                    String k = e.getKey();
                    Object v = e.getValue();
                    if (k == null || v == null) continue;
                    if (blocked != null && blocked.contains(k)) continue;
                    if (v instanceof String || v instanceof Integer || v instanceof Long
                            || v instanceof Boolean || v instanceof Float) {
                        filtered.put(k, v);
                    }
                }
            }
            allPrefs.put(prefName, filtered);
        }

        EEPetManager.PetState pet = EEPetManager.getState(ctx);
        StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
        JSONObject summary = new JSONObject();
        summary.put("petName", pet.name);
        summary.put("petLevel", pet.level);
        summary.put("unlockedLootCount", GamificationManager.getUnlockedLootCount(ctx));
        summary.put("unlockedBadgeCount", GamificationManager.getUnlockedBadgeIds(ctx).size());
        summary.put("bestStreak", stats.bestStreak);
        summary.put("countdownCount", StudyHubStore.loadCountdowns(ctx).size());
        summary.put("noteCount", StudyHubStore.loadNotes(ctx).size());
        summary.put("reminderCount", ReminderManager.loadReminders(ctx).size());

        return encodeBackupJson(allPrefs, summary, UpdateChecker.getCurrentVersionName(ctx), System.currentTimeMillis());
    }

    /**
     * Pure-JVM testable backup JSON encoder with typed values and SHA-256 integrity digest.
     */
    static String encodeBackupJson(Map<String, Map<String, Object>> allPrefs,
                                   JSONObject summary,
                                   String appVersion,
                                   long exportedAtMs) throws Exception {
        JSONObject prefsObj = new JSONObject();
        StringBuilder canonical = new StringBuilder();

        // Sort file names and keys for deterministic SHA-256 digest across runtimes
        TreeMap<String, Map<String, Object>> sortedFiles = new TreeMap<>();
        if (allPrefs != null) {
            sortedFiles.putAll(allPrefs);
        }

        for (Map.Entry<String, Map<String, Object>> fileEntry : sortedFiles.entrySet()) {
            String prefName = fileEntry.getKey();
            if (!isAllowedPrefFile(prefName)) continue;
            Set<String> blocked = EXCLUDED_KEYS.get(prefName);
            JSONObject fileJson = new JSONObject();
            TreeMap<String, Object> sortedKeys = new TreeMap<>();
            if (fileEntry.getValue() != null) {
                sortedKeys.putAll(fileEntry.getValue());
            }
            canonical.append('[').append(prefName).append(']');
            for (Map.Entry<String, Object> kv : sortedKeys.entrySet()) {
                String k = kv.getKey();
                Object v = kv.getValue();
                if (k == null || v == null) continue;
                if (blocked != null && blocked.contains(k)) continue;
                JSONObject typed = new JSONObject();
                String typeTag;
                if (v instanceof String) {
                    typeTag = "s";
                    typed.put("t", typeTag);
                    typed.put("v", v);
                } else if (v instanceof Integer) {
                    typeTag = "i";
                    typed.put("t", typeTag);
                    typed.put("v", ((Integer) v).intValue());
                } else if (v instanceof Long) {
                    typeTag = "l";
                    typed.put("t", typeTag);
                    typed.put("v", ((Long) v).longValue());
                } else if (v instanceof Boolean) {
                    typeTag = "b";
                    typed.put("t", typeTag);
                    typed.put("v", ((Boolean) v).booleanValue());
                } else if (v instanceof Float) {
                    typeTag = "f";
                    typed.put("t", typeTag);
                    typed.put("v", ((Float) v).doubleValue());
                } else {
                    continue;
                }
                fileJson.put(k, typed);
                canonical.append(k).append('=').append(typeTag).append(':').append(String.valueOf(v)).append('\n');
            }
            prefsObj.put(prefName, fileJson);
        }

        String checksum = sha256Hex(canonical.toString());

        JSONObject root = new JSONObject();
        root.put("format", FORMAT_ID);
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("appVersion", appVersion != null ? appVersion : "1.6.4");
        root.put("exportedAt", exportedAtMs);
        root.put("checksum", checksum);
        root.put("summary", summary != null ? summary : new JSONObject());
        root.put("prefs", prefsObj);
        return root.toString(2);
    }

    /**
     * Pure-JVM testable backup JSON parser & SHA-256 integrity verifier.
     * Throws IllegalArgumentException with user-readable Chinese message on invalid/tampered files.
     */
    static ParsedBackup parseAndValidateBackup(String rawJson) throws Exception {
        if (rawJson == null || rawJson.trim().isEmpty()) {
            throw new IllegalArgumentException("備份檔案內容是空的");
        }
        if (rawJson.length() > MAX_BACKUP_BYTES) {
            throw new IllegalArgumentException("備份檔案超出安全大小上限");
        }

        JSONObject root;
        try {
            root = new JSONObject(rawJson);
        } catch (Throwable t) {
            throw new IllegalArgumentException("檔案格式錯誤，這不是有效的 HYJ 備份檔");
        }

        if (!FORMAT_ID.equals(root.optString("format", ""))) {
            throw new IllegalArgumentException("檔案標頭不符，請選擇 HYJ 刷題 App 匯出的備份檔");
        }
        int schema = root.optInt("schemaVersion", 0);
        if (schema < 1 || schema > SCHEMA_VERSION) {
            throw new IllegalArgumentException("此備份檔版本（v" + schema + "）較新，請先更新 App 後再還原");
        }
        JSONObject prefsObj = root.optJSONObject("prefs");
        if (prefsObj == null) {
            throw new IllegalArgumentException("備份檔缺少資料區塊");
        }

        Map<String, Map<String, Object>> parsedPrefs = new LinkedHashMap<>();
        TreeMap<String, TreeMap<String, Object>> canonicalMap = new TreeMap<>();

        Iterator<String> fileIter = prefsObj.keys();
        while (fileIter.hasNext()) {
            String prefName = fileIter.next();
            if (!isAllowedPrefFile(prefName)) continue;
            JSONObject fileJson = prefsObj.optJSONObject(prefName);
            if (fileJson == null) continue;

            Set<String> blocked = EXCLUDED_KEYS.get(prefName);
            Map<String, Object> entries = new LinkedHashMap<>();
            TreeMap<String, Object> canonEntries = new TreeMap<>();

            Iterator<String> keyIter = fileJson.keys();
            while (keyIter.hasNext()) {
                String k = keyIter.next();
                if (k == null || (blocked != null && blocked.contains(k))) continue;
                JSONObject typed = fileJson.optJSONObject(k);
                if (typed == null) continue;
                String t = typed.optString("t", "");
                Object val;
                if ("s".equals(t)) {
                    val = typed.optString("v", "");
                } else if ("i".equals(t)) {
                    val = typed.optInt("v", 0);
                } else if ("l".equals(t)) {
                    val = typed.optLong("v", 0L);
                } else if ("b".equals(t)) {
                    val = typed.optBoolean("v", false);
                } else if ("f".equals(t)) {
                    val = (float) typed.optDouble("v", 0.0);
                } else {
                    continue;
                }
                entries.put(k, val);
                canonEntries.put(k, val);
            }
            parsedPrefs.put(prefName, entries);
            canonicalMap.put(prefName, canonEntries);
        }

        // Verify SHA-256 checksum
        String expectedChecksum = root.optString("checksum", "").trim().toLowerCase(Locale.US);
        StringBuilder canonical = new StringBuilder();
        for (Map.Entry<String, TreeMap<String, Object>> fe : canonicalMap.entrySet()) {
            canonical.append('[').append(fe.getKey()).append(']');
            for (Map.Entry<String, Object> kv : fe.getValue().entrySet()) {
                Object v = kv.getValue();
                String tag = (v instanceof String) ? "s"
                        : (v instanceof Integer) ? "i"
                        : (v instanceof Long) ? "l"
                        : (v instanceof Boolean) ? "b" : "f";
                canonical.append(kv.getKey()).append('=').append(tag).append(':').append(String.valueOf(v)).append('\n');
            }
        }
        String actualChecksum = sha256Hex(canonical.toString());
        if (expectedChecksum.isEmpty() || !expectedChecksum.equals(actualChecksum)) {
            throw new IllegalArgumentException("備份檔完整性驗證失敗（檔案可能已損毀或被修改）");
        }

        JSONObject summary = root.optJSONObject("summary");
        if (summary == null) summary = new JSONObject();

        return new ParsedBackup(
                root.optString("appVersion", "未知"),
                root.optLong("exportedAt", 0L),
                summary.optString("petName", "EE 電寶"),
                summary.optInt("petLevel", 1),
                summary.optInt("unlockedLootCount", 0),
                summary.optInt("unlockedBadgeCount", 0),
                summary.optInt("bestStreak", 0),
                summary.optInt("countdownCount", 0),
                summary.optInt("noteCount", 0),
                summary.optInt("reminderCount", 0),
                parsedPrefs
        );
    }

    /**
     * Applies a validated ParsedBackup into local SharedPreferences, preserving excluded keys
     * (like current admin session or existing local photo vault files) and rescheduling alarms/widgets.
     */
    public static void applyBackup(Context ctx, ParsedBackup backup) {
        if (ctx == null || backup == null || backup.prefsByFile == null) return;
        for (String prefName : BACKUP_PREF_FILES) {
            if (!backup.prefsByFile.containsKey(prefName)) continue;
            SharedPreferences sp = ctx.getSharedPreferences(prefName, Context.MODE_PRIVATE);
            Set<String> blocked = EXCLUDED_KEYS.get(prefName);

            // Preserve excluded keys that already exist locally (e.g. photo vault refs or active admin flag)
            Map<String, Object> preserved = new HashMap<>();
            if (blocked != null) {
                Map<String, ?> existing = sp.getAll();
                if (existing != null) {
                    for (String bk : blocked) {
                        if (existing.containsKey(bk) && existing.get(bk) != null) {
                            preserved.put(bk, existing.get(bk));
                        }
                    }
                }
            }

            SharedPreferences.Editor ed = sp.edit();
            ed.clear();

            Map<String, Object> entries = backup.prefsByFile.get(prefName);
            if (entries != null) {
                for (Map.Entry<String, Object> kv : entries.entrySet()) {
                    if (blocked != null && blocked.contains(kv.getKey())) continue;
                    putTyped(ed, kv.getKey(), kv.getValue());
                }
            }
            for (Map.Entry<String, Object> kv : preserved.entrySet()) {
                putTyped(ed, kv.getKey(), kv.getValue());
            }
            ed.commit();
        }

        // Reschedule all alarms & refresh home screen widget immediately
        ReminderManager.rescheduleAll(ctx);
        CountdownAlertManager.rescheduleAll(ctx);
        HYJHomeWidgetProvider.requestUpdate(ctx);
    }

    private static void putTyped(SharedPreferences.Editor ed, String k, Object v) {
        if (v instanceof String) {
            ed.putString(k, (String) v);
        } else if (v instanceof Integer) {
            ed.putInt(k, (Integer) v);
        } else if (v instanceof Long) {
            ed.putLong(k, (Long) v);
        } else if (v instanceof Boolean) {
            ed.putBoolean(k, (Boolean) v);
        } else if (v instanceof Float) {
            ed.putFloat(k, (Float) v);
        }
    }

    public static boolean writeBackupToUri(Context ctx, Uri targetUri) {
        if (ctx == null || targetUri == null) return false;
        try {
            String json = exportLocalBackupJson(ctx);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = ctx.getContentResolver().openOutputStream(targetUri)) {
                if (out == null) return false;
                out.write(bytes);
                out.flush();
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static ParsedBackup readBackupFromUri(Context ctx, Uri sourceUri) throws Exception {
        if (ctx == null || sourceUri == null) {
            throw new IllegalArgumentException("找不到選擇的備份檔案");
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (InputStream in = ctx.getContentResolver().openInputStream(sourceUri)) {
            if (in == null) {
                throw new IllegalArgumentException("無法讀取該檔案，請重新選擇");
            }
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_BACKUP_BYTES) {
                    throw new IllegalArgumentException("備份檔案過大，請確認選擇了正確的 HYJ 備份檔");
                }
                baos.write(buf, 0, n);
            }
        }
        String raw = new String(baos.toByteArray(), StandardCharsets.UTF_8);
        return parseAndValidateBackup(raw);
    }

    public static void shareBackupFile(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            String json = exportLocalBackupJson(activity);
            File outFile = ApkFileProvider.getBackupShareFile(activity);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
            Uri uri = ApkFileProvider.getBackupShareUri(activity);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_SUBJECT, "HYJ 刷題 App 學習進度備份檔");
            intent.putExtra(Intent.EXTRA_TEXT, "💾 我的 HYJ 刷題 App 本地進度備份檔（可存在 LINE Keep 或雲端硬碟，換機時一鍵匯入還原！）");
            intent.setClipData(ClipData.newRawUri("HYJ 刷題進度備份", uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(intent, "分享備份檔（可傳至 LINE Keep / 雲端）");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(chooser);
        } catch (Throwable ignored) {
            Toast.makeText(activity, "產生分享備份檔失敗，請改用儲存到手機", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Opens the sleek theme-aware Backup & Restore Bottom Sheet.
     */
    public static void showBackupRestoreSheet(Activity activity, boolean dark, BackupHostCallbacks callbacks) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            final Dialog sheet = new Dialog(activity,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(activity, 20), dp(activity, 14), dp(activity, 20), dp(activity, 22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
            float r = dp(activity, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            if (dark) {
                bg.setStroke(dp(activity, 1), Color.argb(38, 226, 232, 240));
            }
            root.setBackground(bg);

            View handle = new View(activity);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.parseColor(dark ? "#475569" : "#CBD5E1"));
            hBg.setCornerRadius(dp(activity, 99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(activity, 12);
            root.addView(handle, hLp);

            TextView title = new TextView(activity);
            title.setText("💾 本地進度備份與還原");
            title.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            root.addView(title);

            TextView sub = new TextView(activity);
            sub.setText("換手機或重裝 App 前一鍵備份，所有寵物養成、盲盒圖鑑、成就與學習資料都能完整帶走！");
            sub.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sub.setLineSpacing(dp(activity, 3), 1f);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 4);
            sLp.bottomMargin = dp(activity, 14);
            root.addView(sub, sLp);

            // Live Current Data Summary Card
            EEPetManager.PetState pet = EEPetManager.getState(activity);
            StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(activity);
            int lootCount = GamificationManager.getUnlockedLootCount(activity);
            int badgeCount = GamificationManager.getUnlockedBadgeIds(activity).size();
            int cdCount = StudyHubStore.loadCountdowns(activity).size();
            int noteCount = StudyHubStore.loadNotes(activity).size();
            int remCount = ReminderManager.loadReminders(activity).size();

            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 14));
            GradientDrawable cBg = new GradientDrawable();
            cBg.setColor(Color.parseColor(dark ? "#162033" : "#F8FAFC"));
            cBg.setCornerRadius(dp(activity, 16));
            cBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#26334D" : "#E2E8F0"));
            card.setBackground(cBg);

            TextView cardTitle = new TextView(activity);
            cardTitle.setText("📦 目前手機內的本地資料摘要");
            cardTitle.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            cardTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            cardTitle.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(cardTitle);

            String summaryBody = "• 🐾 EE 寵物：" + pet.name + "（Lv." + pet.level + "・" + pet.totalExp + " EXP）\n"
                    + "• 🎁 盲盒圖鑑：" + lootCount + " / " + GamificationManager.BLIND_BOX_POOL.length
                    + " 款 ｜ 🏆 成就徽章：" + badgeCount + " / " + GamificationManager.BADGES.length + "\n"
                    + "• 🔥 最高連續打卡：" + stats.bestStreak + " 天（累計 " + stats.totalCheckInDays + " 天）\n"
                    + "• 📚 學習資料：倒數 " + cdCount + " 個・便利貼 " + noteCount + " 則・提醒 " + remCount + " 個";
            TextView cardInfo = new TextView(activity);
            cardInfo.setText(summaryBody);
            cardInfo.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#334155"));
            cardInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            cardInfo.setLineSpacing(dp(activity, 4), 1f);
            LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ciLp.topMargin = dp(activity, 8);
            card.addView(cardInfo, ciLp);

            TextView noteHint = new TextView(activity);
            noteHint.setText("※ 內含 SHA-256 完整性驗證碼；重點圖庫原圖體積較大保留於本機相簿不列入文字備份。");
            noteHint.setTextColor(Color.parseColor(dark ? "#64748B" : "#94A3B8"));
            noteHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            LinearLayout.LayoutParams nhLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nhLp.topMargin = dp(activity, 8);
            card.addView(noteHint, nhLp);

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = dp(activity, 14);
            root.addView(card, cLp);

            // Export Row: Save to Device + Share to LINE Keep / Drive
            Button saveFileBtn = createPrimaryButton(activity, "💾 匯出並儲存備份檔到手機", "#2563EB", "#4F46E5");
            saveFileBtn.setOnClickListener(v -> {
                sheet.dismiss();
                if (callbacks != null) {
                    callbacks.onRequestSaveBackupFile(buildSuggestedFileName());
                }
            });
            LinearLayout.LayoutParams sfLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sfLp.bottomMargin = dp(activity, 10);
            root.addView(saveFileBtn, sfLp);

            LinearLayout secondRow = new LinearLayout(activity);
            secondRow.setOrientation(LinearLayout.HORIZONTAL);

            Button shareBtn = createSecondaryButton(activity, "📤 分享存雲端 / LINE", dark);
            shareBtn.setOnClickListener(v -> {
                sheet.dismiss();
                shareBackupFile(activity);
            });
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            shLp.rightMargin = dp(activity, 8);
            secondRow.addView(shareBtn, shLp);

            Button restoreBtn = createSecondaryButton(activity, "📥 匯入備份檔還原", dark);
            restoreBtn.setOnClickListener(v -> {
                sheet.dismiss();
                if (callbacks != null) {
                    callbacks.onRequestPickRestoreFile();
                }
            });
            secondRow.addView(restoreBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            root.addView(secondRow);

            ScrollView scroll = new ScrollView(activity);
            scroll.addView(root);
            sheet.setContentView(BottomSheetDragHelper.wrap(sheet, scroll, false));
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Displays a confirmation sheet showing the validated backup's details before overwriting local state.
     */
    public static void showRestoreConfirmSheet(Activity activity, boolean dark,
                                               ParsedBackup backup, Runnable onRestored) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || backup == null) return;
        try {
            final Dialog sheet = new Dialog(activity,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(activity, 20), dp(activity, 14), dp(activity, 20), dp(activity, 22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
            float r = dp(activity, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            if (dark) {
                bg.setStroke(dp(activity, 1), Color.argb(38, 226, 232, 240));
            }
            root.setBackground(bg);

            TextView title = new TextView(activity);
            title.setText("✅ 備份檔驗證通過！確定還原？");
            title.setTextColor(Color.parseColor(dark ? "#34D399" : "#059669"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            root.addView(title);

            String exportTime = backup.exportedAtMs > 0L
                    ? new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(new Date(backup.exportedAtMs))
                    : "未知時間";
            String detail = "備份時間：" + exportTime + "（v" + backup.appVersion + "）\n"
                    + "• 🐾 EE 寵物：" + backup.petName + "（Lv." + backup.petLevel + "）\n"
                    + "• 🎁 盲盒造型：" + backup.unlockedLootCount + " 款 ｜ 🏆 成就：" + backup.unlockedBadgeCount + " 枚\n"
                    + "• 🔥 最高連續打卡：" + backup.bestStreak + " 天\n"
                    + "• 📚 倒數 " + backup.countdownCount + " 個・便利貼 " + backup.noteCount + " 則・提醒 " + backup.reminderCount + " 個\n\n"
                    + "⚠️ 還原後將以這份備份覆蓋本機目前的寵物養成、盲盒、清單與提醒紀錄。";

            TextView info = new TextView(activity);
            info.setText(detail);
            info.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#334155"));
            info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            info.setLineSpacing(dp(activity, 4), 1f);
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            iLp.topMargin = dp(activity, 10);
            iLp.bottomMargin = dp(activity, 18);
            root.addView(info, iLp);

            LinearLayout btnRow = new LinearLayout(activity);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);

            Button cancelBtn = createSecondaryButton(activity, "取消", dark);
            cancelBtn.setOnClickListener(v -> sheet.dismiss());
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f);
            clp.rightMargin = dp(activity, 10);
            btnRow.addView(cancelBtn, clp);

            Button confirmBtn = createPrimaryButton(activity, "✓ 立即還原全部資料", "#059669", "#0D9488");
            confirmBtn.setOnClickListener(v -> {
                try {
                    applyBackup(activity.getApplicationContext(), backup);
                    sheet.dismiss();
                    SoundFxManager.playLevelUp(activity);
                    Toast.makeText(activity, "✅ 已成功還原所有學習紀錄與 EE 寵物進度！", Toast.LENGTH_LONG).show();
                    if (onRestored != null) onRestored.run();
                } catch (Throwable t) {
                    Toast.makeText(activity, "還原過程發生錯誤，請稍後再試", Toast.LENGTH_LONG).show();
                }
            });
            btnRow.addView(confirmBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));
            root.addView(btnRow);

            sheet.setContentView(BottomSheetDragHelper.wrap(sheet, root, false));
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    private static Button createPrimaryButton(Context ctx, String text, String startHex, String endHex) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        b.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor(startHex), Color.parseColor(endHex)}
        );
        bg.setCornerRadius(dp(ctx, 999));
        b.setBackground(bg);
        return b;
    }

    private static Button createSecondaryButton(Context ctx, String text, boolean dark) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        b.setPadding(dp(ctx, 10), dp(ctx, 11), dp(ctx, 10), dp(ctx, 11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
        bg.setCornerRadius(dp(ctx, 999));
        bg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        b.setBackground(bg);
        return b;
    }

    private static boolean isAllowedPrefFile(String name) {
        if (name == null) return false;
        for (String allowed : BACKUP_PREF_FILES) {
            if (allowed.equals(name)) return true;
        }
        return false;
    }

    private static String sha256Hex(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}

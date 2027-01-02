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
import android.graphics.Bitmap;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Account-Bound Encrypted Local Backup & Restore Manager (Schema v2):
 * - Strictly binds every backup file to the currently logged-in HYJ website account
 *   using AES-256-GCM authenticated encryption with a salted account-derived key + AAD.
 * - Prevents save-file sharing / progress cloning between classmates: another account
 *   cannot decrypt the payload, and any manual JSON editing invalidates the GCM auth tag.
 * - Rejects legacy unbound v1 backups so nobody can bypass account binding.
 * - Cancels old reminder/countdown alarms before overwriting local prefs, then reschedules cleanly.
 */
public final class BackupRestoreManager {

    public static final String FORMAT_ID = "hyj_quiz_backup";
    public static final int SCHEMA_VERSION = 2;
    private static final int MAX_BACKUP_BYTES = 16 * 1024 * 1024; // 16 MB safety cap (supports embedded note images)
    private static final int MAX_NOTE_IMAGES_RAW_BYTES = 3 * 1024 * 1024; // 3 MB raw JPEG budget across sticky note images
    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_BACKUP_INCLUDE_NOTE_IMAGES = "backup_include_note_images";
    private static final int KDF_ROUNDS = 2048;
    private static final int GCM_TAG_BITS = 128;
    private static final String APP_KDF_PEPPER = "HYJ_QUIZ_ACCT_BIND_V2::io.github.ptuucd.hyjquiz::2026";

    private static final String PREFS_ACCOUNT = "hyj_backup_owner_prefs";
    private static final String KEY_ACTIVE_ACCOUNT_ID = "active_account_id";
    private static final String KEY_ACTIVE_ACCOUNT_LABEL = "active_account_label";

    static final String[] BACKUP_PREF_FILES = {
            "hyj_ee_pet_prefs",
            "hyj_gamification_prefs",
            "hyj_fun_arcade_prefs",
            "hyj_study_stats_prefs",
            "hyj_study_hub_prefs",
            "hyj_reminders_prefs",
            "hyj_app_ui_prefs",
            "hyj_pet_powerup_prefs"
    };

    // Keys explicitly excluded from backup & restore for security / local binary safety
    private static final Map<String, Set<String>> EXCLUDED_KEYS = new HashMap<>();
    static {
        EXCLUDED_KEYS.put("hyj_ee_pet_prefs", new HashSet<>(Arrays.asList(
                "pet_admin_session_active",
                "pet_admin_session_label",
                "pet_owner_session_active",
                "pet_owner_session_label"
        )));
        EXCLUDED_KEYS.put("hyj_study_hub_prefs", new HashSet<>(Collections.singletonList(
                "photo_vault_json"
        )));
    }

    public interface BackupHostCallbacks {
        void onRequestSaveBackupFile(String suggestedFileName);
        void onRequestPickRestoreFile();
    }

    public static final class ParsedBackup {
        public final String appVersion;
        public final long exportedAtMs;
        public final String ownerHint;
        public final String petName;
        public final int petLevel;
        public final int unlockedLootCount;
        public final int unlockedBadgeCount;
        public final int bestStreak;
        public final int countdownCount;
        public final int noteCount;
        public final int noteImageCount;
        public final int reminderCount;
        public final Map<String, Map<String, Object>> prefsByFile;
        public final Map<String, String> noteImagesBase64;

        ParsedBackup(String appVersion, long exportedAtMs, String ownerHint,
                     String petName, int petLevel,
                     int unlockedLootCount, int unlockedBadgeCount, int bestStreak,
                     int countdownCount, int noteCount, int noteImageCount, int reminderCount,
                     Map<String, Map<String, Object>> prefsByFile,
                     Map<String, String> noteImagesBase64) {
            this.appVersion = appVersion;
            this.exportedAtMs = exportedAtMs;
            this.ownerHint = ownerHint;
            this.petName = petName;
            this.petLevel = petLevel;
            this.unlockedLootCount = unlockedLootCount;
            this.unlockedBadgeCount = unlockedBadgeCount;
            this.bestStreak = bestStreak;
            this.countdownCount = countdownCount;
            this.noteCount = noteCount;
            this.noteImageCount = noteImageCount;
            this.reminderCount = reminderCount;
            this.prefsByFile = prefsByFile;
            this.noteImagesBase64 = noteImagesBase64 != null ? noteImagesBase64 : Collections.emptyMap();
        }
    }

    private BackupRestoreManager() {
    }

    /**
     * Updated live by MainActivity whenever the website HYJ_SYNC account logs in or logs out.
     */
    public static synchronized void setActiveAccountIdentity(Context ctx, String accountId, String accountLabel) {
        if (ctx == null) return;
        try {
            String cleanId = normalizeAccountId(accountId);
            String cleanLabel = accountLabel != null ? accountLabel.trim() : "";
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE);
            if (cleanId.isEmpty()) {
                sp.edit().remove(KEY_ACTIVE_ACCOUNT_ID).remove(KEY_ACTIVE_ACCOUNT_LABEL).apply();
            } else {
                sp.edit()
                        .putString(KEY_ACTIVE_ACCOUNT_ID, cleanId)
                        .putString(KEY_ACTIVE_ACCOUNT_LABEL, cleanLabel.isEmpty() ? cleanId : cleanLabel)
                        .apply();
            }
        } catch (Throwable ignored) {
        }
    }

    public static synchronized String getActiveAccountId(Context ctx) {
        if (ctx == null) return "";
        try {
            return normalizeAccountId(ctx.getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
                    .getString(KEY_ACTIVE_ACCOUNT_ID, ""));
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static synchronized String getActiveAccountLabel(Context ctx) {
        if (ctx == null) return "";
        try {
            String lbl = ctx.getSharedPreferences(PREFS_ACCOUNT, Context.MODE_PRIVATE)
                    .getString(KEY_ACTIVE_ACCOUNT_LABEL, "");
            return lbl != null ? lbl.trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    static String normalizeAccountId(String raw) {
        if (raw == null) return "";
        return raw.trim().toLowerCase(Locale.US);
    }

    static String maskAccountHint(String label) {
        if (label == null || label.trim().isEmpty()) return "已綁定帳號";
        String s = label.trim();
        int at = s.indexOf('@');
        if (at > 2) {
            return s.substring(0, 2) + "***" + s.substring(at);
        }
        if (s.length() <= 2) return s.charAt(0) + "*";
        return s.substring(0, 1) + "***" + s.substring(s.length() - 1);
    }

    public static String buildSuggestedFileName() {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        return "HYJ_Backup_" + stamp + ".hyjbackup";
    }

    /**
     * Collects all supported user SharedPreferences and encrypts them bound to the logged-in account.
     */
    public static boolean isBackupIncludeNoteImages(Context ctx) {
        if (ctx == null) return true;
        try {
            return ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_BACKUP_INCLUDE_NOTE_IMAGES, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void setBackupIncludeNoteImages(Context ctx, boolean include) {
        if (ctx == null) return;
        try {
            ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_BACKUP_INCLUDE_NOTE_IMAGES, include).apply();
        } catch (Throwable ignored) {
        }
    }

    private static volatile int lastExportSkippedImageCount = 0;

    public static int getLastExportSkippedImageCount() {
        return lastExportSkippedImageCount;
    }

    private static Map<String, String> collectCompressedNoteImagesBase64(Context ctx) {
        Map<String, String> out = new LinkedHashMap<>();
        int skipped = 0;
        if (ctx == null) {
            lastExportSkippedImageCount = 0;
            return out;
        }
        int totalRaw = 0;
        Set<String> seen = new HashSet<>();
        List<StudyHubStore.StickyNoteItem> notes = StudyHubStore.loadNotes(ctx);
        for (StudyHubStore.StickyNoteItem n : notes) {
            if (n == null) continue;
            for (String fn : n.getNormalizedImageFiles()) {
                if (!StudyHubStore.isValidNoteImageFileName(fn) || !seen.add(fn)) continue;
                File f = StudyHubStore.resolvePhotoFile(ctx, fn);
                if (f == null || !f.exists() || f.length() <= 0L) continue;
                byte[] jpegBytes = compressImageForBackup(f);
                if (jpegBytes == null || jpegBytes.length == 0) {
                    skipped++;
                    continue;
                }
                if (totalRaw + jpegBytes.length > MAX_NOTE_IMAGES_RAW_BYTES) {
                    skipped++;
                    continue;
                }
                totalRaw += jpegBytes.length;
                out.put(fn, base64Encode(jpegBytes));
            }
        }
        lastExportSkippedImageCount = skipped;
        return out;
    }

    private static byte[] compressImageForBackup(File file) {
        Bitmap bmp = null;
        try {
            bmp = PhotoVaultController.decodeDownsampledFromFile(file, 960);
            if (bmp == null) return null;
            ByteArrayOutputStream baos = new ByteArrayOutputStream(64 * 1024);
            if (!bmp.compress(Bitmap.CompressFormat.JPEG, 76, baos)) return null;
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
    }

    public static String exportLocalBackupJson(Context ctx) throws Exception {
        String accountId = getActiveAccountId(ctx);
        if (accountId.isEmpty()) {
            throw new IllegalStateException("請先在首頁登入你的 HYJ 帳號，才能匯出專屬加密備份檔");
        }
        String accountLabel = getActiveAccountLabel(ctx);

        // Flush live foreground study time & snapshot all pref files atomically under shared lock order
        StudyStatsManager.flushActiveSession(ctx);

        Map<String, Map<String, Object>> allPrefs = new LinkedHashMap<>();
        JSONObject summary = new JSONObject();
        synchronized (EEPetManager.STATE_LOCK) {
            synchronized (StudyStatsManager.class) {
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
                            if (v instanceof Float && !Float.isFinite((Float) v)) continue;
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
                summary.put("petName", pet.name);
                summary.put("petLevel", pet.level);
                summary.put("unlockedLootCount", GamificationManager.getUnlockedLootCount(ctx));
                summary.put("unlockedBadgeCount", GamificationManager.getUnlockedBadgeIds(ctx).size());
                summary.put("bestStreak", stats.bestStreak);
                summary.put("countdownCount", StudyHubStore.loadCountdowns(ctx).size());
                summary.put("noteCount", StudyHubStore.loadNotes(ctx).size());
            }
        }
        // Read ReminderManager outside STATE_LOCK to avoid lock-ordering inversion with ReminderManager.class
        summary.put("reminderCount", ReminderManager.loadReminders(ctx).size());

        lastExportSkippedImageCount = 0;
        Map<String, String> noteImagesBase64 = isBackupIncludeNoteImages(ctx)
                ? collectCompressedNoteImagesBase64(ctx)
                : Collections.emptyMap();
        summary.put("noteImageCount", noteImagesBase64.size());

        return encodeEncryptedBackup(
                allPrefs, summary, accountId, maskAccountHint(accountLabel),
                UpdateChecker.getCurrentVersionName(ctx), System.currentTimeMillis(), noteImagesBase64);
    }

    static final class CloudStateExport {
        final String encryptedState;
        final String stateHash;
        final JSONObject summaryJson;
        final long noteTextBytes;
        final boolean hasMeaningfulLocalData;

        CloudStateExport(String encryptedState, String stateHash, JSONObject summaryJson,
                         long noteTextBytes, boolean hasMeaningfulLocalData) {
            this.encryptedState = encryptedState;
            this.stateHash = stateHash;
            this.summaryJson = summaryJson;
            this.noteTextBytes = noteTextBytes;
            this.hasMeaningfulLocalData = hasMeaningfulLocalData;
        }
    }

    /**
     * Snapshots all account-bound SharedPreferences WITHOUT embedding note images (images are
     * synced individually to Drive with a 1 GB/user quota), computes a deterministic SHA-256 hash
     * so unchanged state never triggers redundant uploads, and encrypts with Schema v2 AES-256-GCM.
     */
    static CloudStateExport exportLocalStateForCloud(Context ctx, String overrideAccountId) throws Exception {
        return exportLocalStateForCloud(ctx, overrideAccountId, true);
    }

    static CloudStateExport exportLocalStateForCloud(Context ctx, String overrideAccountId,
                                                     boolean flushStudySession) throws Exception {
        if (ctx == null) throw new IllegalArgumentException("Context is null");
        String rawId = (overrideAccountId != null && !overrideAccountId.trim().isEmpty())
                ? overrideAccountId
                : getActiveAccountId(ctx);
        String accountId = normalizeAccountId(rawId);
        if (accountId.isEmpty()) {
            throw new IllegalStateException("未登入 HYJ 帳號，無法進行雲端同步");
        }
        String accountLabel = getActiveAccountLabel(ctx);

        if (flushStudySession) {
            StudyStatsManager.flushActiveSession(ctx);
        }

        Map<String, Map<String, Object>> allPrefs = new LinkedHashMap<>();
        JSONObject summary = new JSONObject();
        long noteTextBytes = 0L;
        boolean meaningful = false;

        synchronized (EEPetManager.STATE_LOCK) {
            synchronized (StudyStatsManager.class) {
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
                            if (v instanceof Float && !Float.isFinite((Float) v)) continue;
                            if (v instanceof String || v instanceof Integer || v instanceof Long
                                    || v instanceof Boolean || v instanceof Float) {
                                filtered.put(k, v);
                                if ("hyj_study_hub_prefs".equals(prefName) && v instanceof String) {
                                    String sVal = ((String) v).trim();
                                    if (k.toLowerCase(Locale.US).contains("note")) {
                                        noteTextBytes += sVal.getBytes(StandardCharsets.UTF_8).length;
                                    }
                                    if (sVal.startsWith("[") && sVal.length() > 2) {
                                        meaningful = true;
                                    }
                                }
                                if ("hyj_fun_arcade_prefs".equals(prefName)) {
                                    // Ignore fresh-install starter welcome gift (coins == 40, initialized flags, default widget skins "[0]")
                                    if ("arcade_coins".equals(k)) {
                                        if (v instanceof Integer && ((Integer) v) != 40 && ((Integer) v) > 0) meaningful = true;
                                    } else if ("arcade_initialized_v170".equals(k) || "welcome_coins_v170".equals(k)
                                            || "unlocked_widget_skins_json".equals(k)) {
                                        if ("unlocked_widget_skins_json".equals(k) && v instanceof String) {
                                            String s = ((String) v).trim();
                                            if (s.length() > 3 && !"[0]".equals(s)) meaningful = true;
                                        }
                                    } else {
                                        if (v instanceof Integer && ((Integer) v) > 0) meaningful = true;
                                        else if (v instanceof Long && ((Long) v) > 0L) meaningful = true;
                                        else if (v instanceof String && ((String) v).trim().length() > 2
                                                && !"[]".equals(((String) v).trim()) && !"{}".equals(((String) v).trim())) {
                                            meaningful = true;
                                        }
                                    }
                                }
                            }
                        }
                    }
                    allPrefs.put(prefName, filtered);
                }

                // Read arcade/gamification values passively so export never mutates prefs via ensureInitialized()
                SharedPreferences arcadeSp = ctx.getSharedPreferences("hyj_fun_arcade_prefs", Context.MODE_PRIVATE);
                int passiveCoins = arcadeSp.contains("arcade_coins") ? Math.max(0, arcadeSp.getInt("arcade_coins", 0)) : 40;
                int passiveFreeCandy = Math.max(0, arcadeSp.getInt("free_candy_count", 0));
                int passiveBossKills = Math.max(0, arcadeSp.getInt("boss_total_kills", 0));
                int passiveDecorMask = FunArcadeManager.getOwnedDecorMask(ctx);
                String passiveWidgetSkinsJson = FunArcadeManager.getUnlockedWidgetSkinsSummaryJson(ctx);

                SharedPreferences gamSp = ctx.getSharedPreferences("hyj_gamification_prefs", Context.MODE_PRIVATE);
                int passiveGachaTickets = gamSp.contains("gacha_tickets")
                        ? Math.max(0, gamSp.getInt("gacha_tickets", 0)) : 1;

                EEPetManager.PetState pet = EEPetManager.getState(ctx);
                StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
                int lootCount = GamificationManager.getUnlockedLootCount(ctx);
                int badgeCount = GamificationManager.getUnlockedBadgeIds(ctx).size();
                int countdownCount = StudyHubStore.loadCountdowns(ctx).size();
                int noteCount = StudyHubStore.loadNotes(ctx).size();

                summary.put("sheetSchemaV2", true);
                summary.put("petName", pet.name);
                summary.put("petLevel", pet.level);
                summary.put("petExp", pet.totalExp);
                summary.put("coins", passiveCoins);
                summary.put("freeCandyCount", passiveFreeCandy);
                summary.put("bossTotalKills", passiveBossKills);
                summary.put("unlockedLootCount", lootCount);
                summary.put("unlockedBadgeCount", badgeCount);
                summary.put("bestStreak", stats.bestStreak);
                summary.put("countdownCount", countdownCount);
                summary.put("noteCount", noteCount);
                summary.put("gachaTickets", passiveGachaTickets);
                summary.put("unlockedBadgesJson", GamificationManager.getUnlockedBadgesSummaryJson(ctx));
                summary.put("unlockedLootJson", GamificationManager.getUnlockedLootSummaryJson(ctx));
                summary.put("unlockedWidgetSkinsJson", passiveWidgetSkinsJson);
                summary.put("ownedDecorMask", passiveDecorMask);
                summary.put("petAppearanceJson", EEPetManager.getAppearanceSummaryJson(ctx));

                SharedPreferences hubSp = ctx.getSharedPreferences("hyj_study_hub_prefs", Context.MODE_PRIVATE);
                summary.put("countdownsJson", hubSp.getString("countdowns_json", "[]"));
                summary.put("checklistJson", hubSp.getString("checklist_json", "[]"));
                summary.put("examScheduleJson", hubSp.getString("exam_schedule_json", "[]"));
                summary.put("weeklyTimetableJson", hubSp.getString("weekly_timetable_json", "[]"));
                summary.put("stickyNotesJson", hubSp.getString("sticky_notes_json", "[]"));

                // Fresh install onSessionResume sets totalCheckInDays=1, bestStreak=1, totalExp=15 (day-1 check-in bonus).
                // Require progress genuinely beyond fresh-install launch defaults so reinstalls auto-restore cleanly!
                SharedPreferences pwSp = ctx.getSharedPreferences("hyj_pet_powerup_prefs", Context.MODE_PRIVATE);
                boolean hasPowerupData = pwSp.getInt("quantum_shards", 0) > 0
                        || pwSp.getInt("chip_lv_crit", 0) > 0
                        || pwSp.getInt("chip_lv_coin", 0) > 0
                        || pwSp.getInt("chip_lv_exp", 0) > 0
                        || (pwSp.getInt("owned_skills_mask", 1) & ~1) != 0
                        || (pwSp.getInt("owned_room_themes_mask", 1) & ~1) != 0
                        || !"{}".equals(pwSp.getString("decor_offsets_json", "{}").trim())
                        || !pwSp.getString("room_blueprint_0", "").trim().isEmpty()
                        || !pwSp.getString("room_blueprint_1", "").trim().isEmpty()
                        || !pwSp.getString("room_blueprint_2", "").trim().isEmpty();
                if (pet.level > 1 || pet.totalExp > 15 || stats.totalCheckInDays > 1 || stats.bestStreak > 1
                        || stats.totalMinutes > 0 || lootCount > 0 || badgeCount > 0
                        || countdownCount > 0 || noteCount > 0 || passiveDecorMask > 0
                        || passiveBossKills > 0 || passiveFreeCandy > 0 || passiveGachaTickets > 1
                        || hasPowerupData) {
                    meaningful = true;
                }
            }
        }
        int reminderCount = ReminderManager.loadReminders(ctx).size();
        summary.put("reminderCount", reminderCount);
        summary.put("remindersJson", ctx.getSharedPreferences("hyj_reminders_prefs", Context.MODE_PRIVATE)
                .getString("reminder_items_json", "[]"));
        summary.put("noteImageCount", 0);
        if (reminderCount > 0) meaningful = true;

        String canonicalPrefsJson = buildCanonicalPrefsJson(allPrefs).toString();
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        String stateHash = bytesToHex(sha.digest(canonicalPrefsJson.getBytes(StandardCharsets.UTF_8)));

        String encrypted = encodeEncryptedBackup(
                allPrefs, summary, accountId, maskAccountHint(accountLabel),
                UpdateChecker.getCurrentVersionName(ctx), System.currentTimeMillis(), Collections.<String, String>emptyMap());

        return new CloudStateExport(encrypted, stateHash, summary, noteTextBytes, meaningful);
    }

    private static JSONObject buildCanonicalPrefsJson(Map<String, Map<String, Object>> allPrefs) throws Exception {
        JSONObject prefsObj = new JSONObject();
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
            for (Map.Entry<String, Object> kv : sortedKeys.entrySet()) {
                String k = kv.getKey();
                Object v = kv.getValue();
                if (k == null || v == null) continue;
                if (blocked != null && blocked.contains(k)) continue;
                JSONObject typed = new JSONObject();
                if (v instanceof String) {
                    typed.put("t", "s");
                    typed.put("v", v);
                } else if (v instanceof Integer) {
                    typed.put("t", "i");
                    typed.put("v", ((Integer) v).intValue());
                } else if (v instanceof Long) {
                    typed.put("t", "l");
                    typed.put("v", ((Long) v).longValue());
                } else if (v instanceof Boolean) {
                    typed.put("t", "b");
                    typed.put("v", ((Boolean) v).booleanValue());
                } else if (v instanceof Float) {
                    if (!Float.isFinite((Float) v)) continue;
                    typed.put("t", "f");
                    typed.put("v", ((Float) v).doubleValue());
                } else {
                    continue;
                }
                fileJson.put(k, typed);
            }
            prefsObj.put(prefName, fileJson);
        }
        return prefsObj;
    }

    /**
     * Pure-JVM testable AES-256-GCM account-bound backup encoder (Schema v2).
     */
    static String encodeEncryptedBackup(Map<String, Map<String, Object>> allPrefs,
                                        JSONObject summary,
                                        String ownerAccountId,
                                        String ownerHint,
                                        String appVersion,
                                        long exportedAtMs) throws Exception {
        return encodeEncryptedBackup(allPrefs, summary, ownerAccountId, ownerHint, appVersion, exportedAtMs, null);
    }

    static String encodeEncryptedBackup(Map<String, Map<String, Object>> allPrefs,
                                        JSONObject summary,
                                        String ownerAccountId,
                                        String ownerHint,
                                        String appVersion,
                                        long exportedAtMs,
                                        Map<String, String> noteImagesBase64) throws Exception {
        String cleanOwner = normalizeAccountId(ownerAccountId);
        if (cleanOwner.isEmpty()) {
            throw new IllegalArgumentException("未登入 HYJ 帳號，無法建立加密備份");
        }

        JSONObject prefsObj = new JSONObject();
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
            for (Map.Entry<String, Object> kv : sortedKeys.entrySet()) {
                String k = kv.getKey();
                Object v = kv.getValue();
                if (k == null || v == null) continue;
                if (blocked != null && blocked.contains(k)) continue;
                JSONObject typed = new JSONObject();
                if (v instanceof String) {
                    typed.put("t", "s");
                    typed.put("v", v);
                } else if (v instanceof Integer) {
                    typed.put("t", "i");
                    typed.put("v", ((Integer) v).intValue());
                } else if (v instanceof Long) {
                    typed.put("t", "l");
                    typed.put("v", ((Long) v).longValue());
                } else if (v instanceof Boolean) {
                    typed.put("t", "b");
                    typed.put("v", ((Boolean) v).booleanValue());
                } else if (v instanceof Float) {
                    if (!Float.isFinite((Float) v)) continue;
                    typed.put("t", "f");
                    typed.put("v", ((Float) v).doubleValue());
                } else {
                    continue;
                }
                fileJson.put(k, typed);
            }
            prefsObj.put(prefName, fileJson);
        }

        JSONObject innerPayload = new JSONObject();
        innerPayload.put("summary", summary != null ? summary : new JSONObject());
        innerPayload.put("prefs", prefsObj);
        if (noteImagesBase64 != null && !noteImagesBase64.isEmpty()) {
            JSONObject imgObj = new JSONObject();
            TreeMap<String, String> sortedImgs = new TreeMap<>(noteImagesBase64);
            for (Map.Entry<String, String> ie : sortedImgs.entrySet()) {
                if (StudyHubStore.isValidNoteImageFileName(ie.getKey()) && ie.getValue() != null && !ie.getValue().isEmpty()) {
                    imgObj.put(ie.getKey(), ie.getValue());
                }
            }
            if (imgObj.length() > 0) {
                innerPayload.put("noteImages", imgObj);
            }
        }
        byte[] plainBytes = innerPayload.toString().getBytes(StandardCharsets.UTF_8);

        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        rng.nextBytes(salt);
        rng.nextBytes(iv);

        String ownerTag = computeOwnerTag(cleanOwner, salt);
        byte[] aesKey = deriveAccountAesKey(cleanOwner, salt);
        byte[] aad = buildAad(ownerTag, exportedAtMs);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
        cipher.updateAAD(aad);
        byte[] cipherBytes = cipher.doFinal(plainBytes);

        JSONObject root = new JSONObject();
        root.put("format", FORMAT_ID);
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("appVersion", appVersion != null ? appVersion : "2.0.4");
        root.put("exportedAt", exportedAtMs);
        root.put("ownerHint", ownerHint != null ? ownerHint : "已綁定帳號");
        root.put("ownerTag", ownerTag);
        root.put("salt", bytesToHex(salt));
        root.put("iv", bytesToHex(iv));
        root.put("cipher", bytesToHex(cipherBytes));
        return root.toString(2);
    }

    /**
     * Pure-JVM testable AES-256-GCM account-bound backup decoder & verifier.
     * Strictly rejects:
     * - Unlogged-in users
     * - Legacy v1 plaintext unbound backups
     * - Backups exported by a different HYJ account
     * - Corrupted or manually tampered files (GCM auth failure)
     */
    static ParsedBackup parseAndDecryptBackup(String rawJson, String currentAccountId) throws Exception {
        String cleanCurrent = normalizeAccountId(currentAccountId);
        if (cleanCurrent.isEmpty()) {
            throw new IllegalArgumentException("請先在首頁登入當初匯出備份的 HYJ 帳號，才能還原");
        }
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
            throw new IllegalArgumentException("檔案格式錯誤，這不是有效的 HYJ 加密備份檔");
        }

        if (!FORMAT_ID.equals(root.optString("format", ""))) {
            throw new IllegalArgumentException("檔案標頭不符，請選擇 HYJ 刷題 App 匯出的備份檔");
        }
        int schema = root.optInt("schemaVersion", 0);
        if (schema < SCHEMA_VERSION) {
            throw new IllegalArgumentException("此為舊版未綁定帳號的備份檔，為防止跨帳號複製進度已停用匯入，請使用新版重新匯出");
        }
        if (schema > SCHEMA_VERSION) {
            throw new IllegalArgumentException("此備份檔版本（v" + schema + "）較新，請先更新 App 後再還原");
        }

        String saltHex = root.optString("salt", "").trim();
        String ivHex = root.optString("iv", "").trim();
        String cipherHex = root.optString("cipher", "").trim();
        String expectedOwnerTag = root.optString("ownerTag", "").trim().toLowerCase(Locale.US);
        long exportedAtMs = root.optLong("exportedAt", 0L);
        String ownerHint = root.optString("ownerHint", "已綁定帳號");

        byte[] salt = hexToBytes(saltHex);
        byte[] iv = hexToBytes(ivHex);
        byte[] cipherBytes = hexToBytes(cipherHex);
        if (salt == null || salt.length != 16 || iv == null || iv.length != 12
                || cipherBytes == null || cipherBytes.length < 17 || expectedOwnerTag.isEmpty()) {
            throw new IllegalArgumentException("備份檔結構損毀，無法還原");
        }

        // Strict account ownership check BEFORE decryption
        String currentOwnerTag = computeOwnerTag(cleanCurrent, salt);
        if (!constantTimeEquals(expectedOwnerTag, currentOwnerTag)) {
            throw new IllegalArgumentException("🔒 此備份檔綁定於其他 HYJ 帳號（" + ownerHint + "），無法匯入別人的進度！");
        }

        byte[] plainBytes;
        try {
            byte[] aesKey = deriveAccountAesKey(cleanCurrent, salt);
            byte[] aad = buildAad(expectedOwnerTag, exportedAtMs);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aad);
            plainBytes = cipher.doFinal(cipherBytes);
        } catch (Throwable t) {
            throw new IllegalArgumentException("備份檔解密或完整性驗證失敗（檔案可能已損毀或被修改）");
        }

        JSONObject inner = new JSONObject(new String(plainBytes, StandardCharsets.UTF_8));
        JSONObject prefsObj = inner.optJSONObject("prefs");
        if (prefsObj == null) {
            throw new IllegalArgumentException("備份檔缺少資料區塊");
        }

        Map<String, Map<String, Object>> parsedPrefs = new LinkedHashMap<>();
        Iterator<String> fileIter = prefsObj.keys();
        while (fileIter.hasNext()) {
            String prefName = fileIter.next();
            if (!isAllowedPrefFile(prefName)) continue;
            JSONObject fileJson = prefsObj.optJSONObject(prefName);
            if (fileJson == null) continue;

            Set<String> blocked = EXCLUDED_KEYS.get(prefName);
            Map<String, Object> entries = new LinkedHashMap<>();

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
                    float f = (float) typed.optDouble("v", 0.0);
                    if (!Float.isFinite(f)) continue;
                    val = f;
                } else {
                    continue;
                }
                entries.put(k, val);
            }
            parsedPrefs.put(prefName, entries);
        }

        JSONObject summary = inner.optJSONObject("summary");
        if (summary == null) summary = new JSONObject();

        Map<String, String> parsedNoteImages = new LinkedHashMap<>();
        JSONObject imgObj = inner.optJSONObject("noteImages");
        if (imgObj != null) {
            Iterator<String> imgKeys = imgObj.keys();
            while (imgKeys.hasNext()) {
                String fn = imgKeys.next();
                if (!StudyHubStore.isValidNoteImageFileName(fn)) continue;
                String b64 = imgObj.optString(fn, "");
                if (b64 != null && !b64.isEmpty()) {
                    parsedNoteImages.put(fn, b64);
                }
            }
        }

        return new ParsedBackup(
                root.optString("appVersion", "未知"),
                exportedAtMs,
                ownerHint,
                summary.optString("petName", "EE 電寶"),
                summary.optInt("petLevel", 1),
                summary.optInt("unlockedLootCount", 0),
                summary.optInt("unlockedBadgeCount", 0),
                summary.optInt("bestStreak", 0),
                summary.optInt("countdownCount", 0),
                summary.optInt("noteCount", 0),
                parsedNoteImages.size(),
                summary.optInt("reminderCount", 0),
                parsedPrefs,
                parsedNoteImages
        );
    }

    /**
     * Cancels stale local alarms before overwriting SharedPreferences, applies the decrypted backup,
     * preserves excluded local keys, and reschedules all restored alarms & widgets.
     */
    public static void applyBackup(Context ctx, ParsedBackup backup) {
        if (ctx == null || backup == null || backup.prefsByFile == null) return;

        // 1. Always cancel existing scheduled alarms & notifications before clearing/rewriting all whitelisted prefs
        try {
            List<ReminderManager.ReminderItem> oldReminders = ReminderManager.loadReminders(ctx);
            for (ReminderManager.ReminderItem r : oldReminders) {
                if (r != null && r.id > 0) {
                    ReminderManager.deleteReminder(ctx, r.id);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            List<StudyHubStore.CountdownItem> oldCountdowns = StudyHubStore.loadCountdowns(ctx);
            for (StudyHubStore.CountdownItem c : oldCountdowns) {
                if (c != null && c.id > 0) {
                    CountdownAlertManager.cancelForItem(ctx, c.id);
                }
            }
        } catch (Throwable ignored) {
        }

        // 2. Atomically restore all whitelisted preference files (clearing files omitted in older v2 backups too!)
        synchronized (EEPetManager.STATE_LOCK) {
            synchronized (StudyStatsManager.class) {
                for (String prefName : BACKUP_PREF_FILES) {
                    SharedPreferences sp = ctx.getSharedPreferences(prefName, Context.MODE_PRIVATE);
                    Set<String> blocked = EXCLUDED_KEYS.get(prefName);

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

                // 3. Invalidate in-memory session caches under lock
                GamificationManager.resetSessionCombo();
                StudyStatsManager.resetActiveSessionTimer();
            }
        }

        // 3.5. Restore embedded sticky-note attachment images (strictly allowlisted note_*.jpg) & purge stale orphans
        if (backup.noteImagesBase64 != null && !backup.noteImagesBase64.isEmpty()) {
            File photosDir = StudyHubStore.getPhotosDir(ctx);
            int totalWritten = 0;
            for (Map.Entry<String, String> ie : backup.noteImagesBase64.entrySet()) {
                String fn = ie.getKey();
                if (!StudyHubStore.isValidNoteImageFileName(fn)) continue;
                byte[] imgBytes = base64Decode(ie.getValue());
                if (imgBytes == null || imgBytes.length == 0) continue;
                if (totalWritten + imgBytes.length > MAX_NOTE_IMAGES_RAW_BYTES * 2) break;
                try {
                    File dst = new File(photosDir, fn);
                    ApkFileProvider.writeAtomically(dst, imgBytes);
                    totalWritten += imgBytes.length;
                } catch (Throwable ignored) {
                }
            }
        }
        StudyHubStore.purgeOrphanNoteImages(ctx, 0L);

        // 4. Reschedule restored alarms & refresh widget outside STATE_LOCK
        ReminderManager.rescheduleAll(ctx);
        CountdownAlertManager.rescheduleAll(ctx);
        HYJHomeWidgetProvider.requestUpdate(ctx);
        HYJTimetableWidgetProvider.requestUpdate(ctx);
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

    public static void writeBackupToUriOrThrow(Context ctx, Uri targetUri) throws Exception {
        if (ctx == null || targetUri == null) {
            throw new IllegalArgumentException("找不到儲存路徑");
        }
        String json = exportLocalBackupJson(ctx);
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        OutputStream rawOut = null;
        try {
            rawOut = ctx.getContentResolver().openOutputStream(targetUri, "wt");
        } catch (Throwable ignored) {
            rawOut = ctx.getContentResolver().openOutputStream(targetUri);
        }
        if (rawOut == null) {
            throw new IllegalStateException("無法開啟目標檔案寫入串流");
        }
        try (OutputStream out = rawOut) {
            out.write(bytes);
            out.flush();
        }
    }

    public static boolean writeBackupToUri(Context ctx, Uri targetUri) {
        try {
            writeBackupToUriOrThrow(ctx, targetUri);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static ParsedBackup readBackupFromUri(Context ctx, Uri sourceUri) throws Exception {
        if (ctx == null || sourceUri == null) {
            throw new IllegalArgumentException("找不到選擇的備份檔案");
        }
        String currentAccountId = getActiveAccountId(ctx);
        if (currentAccountId.isEmpty()) {
            throw new IllegalArgumentException("請先在首頁登入當初匯出備份的 HYJ 帳號，才能還原");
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
        return parseAndDecryptBackup(raw, currentAccountId);
    }

    public static void shareBackupFile(final Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (getActiveAccountId(activity).isEmpty()) {
            Toast.makeText(activity, "🔒 請先在首頁登入你的 HYJ 帳號，才能匯出專屬加密備份", Toast.LENGTH_LONG).show();
            return;
        }
        final Context appCtx = activity.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                String json = exportLocalBackupJson(appCtx);
                File outFile = ApkFileProvider.getBackupShareFile(appCtx);
                if (!ApkFileProvider.writeAtomically(outFile, json.getBytes(StandardCharsets.UTF_8))) {
                    throw new IllegalStateException("寫入暫存加密備份檔失敗");
                }
                final Uri uri = ApkFileProvider.getBackupShareUri(appCtx);
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    try {
                        Intent intent = new Intent(Intent.ACTION_SEND);
                        intent.setType("application/octet-stream");
                        intent.putExtra(Intent.EXTRA_STREAM, uri);
                        intent.putExtra(Intent.EXTRA_SUBJECT, "HYJ 刷題 App 專屬加密備份檔");
                        intent.putExtra(Intent.EXTRA_TEXT, "🔒 我的 HYJ 刷題 App 專屬加密備份檔（已綁定本人 HYJ 帳號，其他帳號無法匯入）");
                        intent.setClipData(ClipData.newRawUri("HYJ 刷題加密備份", uri));
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        Intent chooser = Intent.createChooser(intent, "傳送到個人備份空間（僅本人帳號可解密）");
                        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        activity.startActivity(chooser);
                    } catch (Throwable ignored) {
                        Toast.makeText(activity, "找不到可傳送的應用程式，請改用儲存到手機", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (final Throwable err) {
                final String msg = err.getMessage() != null ? err.getMessage() : "產生加密備份檔失敗，請改用儲存到手機";
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    Toast.makeText(activity, "⚠️ " + msg, Toast.LENGTH_LONG).show();
                });
            }
        }, "hyj-backup-share");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Opens the sleek theme-aware Cloud Sync & Account-Bound Encrypted Backup Bottom Sheet.
     */
    public static void showBackupRestoreSheet(Activity activity, boolean dark, BackupHostCallbacks callbacks) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            final String activeId = getActiveAccountId(activity);
            final String activeLabel = getActiveAccountLabel(activity);
            final boolean isLoggedIn = !activeId.isEmpty();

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
            title.setText("☁️ 雲端自動同步與加密備份");
            title.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            root.addView(title);

            TextView sub = new TextView(activity);
            sub.setText("登入 HYJ 帳號後，電寶、電幣、課表、考程、便利貼與提醒將自動加密同步至雲端，重裝或換手機不遺失！（便利貼雲端空間每人限 1 GB，超過僅存本機）");
            sub.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sub.setLineSpacing(dp(activity, 3), 1f);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 4);
            sLp.bottomMargin = dp(activity, 12);
            root.addView(sub, sLp);

            // Account Binding Status Pill
            TextView acctBadge = new TextView(activity);
            acctBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            acctBadge.setTypeface(Typeface.DEFAULT_BOLD);
            acctBadge.setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 9));
            GradientDrawable abBg = new GradientDrawable();
            abBg.setCornerRadius(dp(activity, 12));
            if (isLoggedIn) {
                acctBadge.setText("🛡️ 已綁定目前登入帳號：" + (activeLabel.isEmpty() ? activeId : activeLabel));
                acctBadge.setTextColor(Color.parseColor(dark ? "#6EE7B7" : "#047857"));
                abBg.setColor(dark ? Color.argb(46, 16, 185, 129) : Color.parseColor("#ECFDF5"));
                abBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#10B981" : "#6EE7B7"));
            } else {
                acctBadge.setText("⚠️ 尚未登入 HYJ 帳號 — 請先回首頁登入即可自動啟用雲端同步");
                acctBadge.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                abBg.setColor(dark ? Color.argb(50, 245, 158, 11) : Color.parseColor("#FFFBEB"));
                abBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#F59E0B" : "#FCD34D"));
            }
            acctBadge.setBackground(abBg);
            LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            abLp.bottomMargin = dp(activity, 12);
            root.addView(acctBadge, abLp);

            // Automatic Cloud Sync Card + 1 GB Sticky-Note Quota Bar
            CloudSyncManager.CloudStatusSnapshot cs = CloudSyncManager.getStatusSnapshot(activity);
            LinearLayout cloudCard = new LinearLayout(activity);
            cloudCard.setOrientation(LinearLayout.VERTICAL);
            cloudCard.setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 14));
            GradientDrawable ccBg = new GradientDrawable();
            ccBg.setColor(dark ? Color.argb(40, 37, 99, 235) : Color.parseColor("#EFF6FF"));
            ccBg.setCornerRadius(dp(activity, 16));
            ccBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#3B82F6" : "#BFDBFE"));
            cloudCard.setBackground(ccBg);

            TextView cloudTitle = new TextView(activity);
            cloudTitle.setText("☁️ 雲端自動同步狀態");
            cloudTitle.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            cloudTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            cloudTitle.setTypeface(Typeface.DEFAULT_BOLD);
            cloudCard.addView(cloudTitle);

            String syncTimeText = cs.lastSyncMs > 0L
                    ? new SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(new Date(cs.lastSyncMs))
                    : "尚未同步";
            TextView cloudInfo = new TextView(activity);
            cloudInfo.setText("• 狀態：" + cs.statusText + "\n"
                    + "• 上次同步：" + syncTimeText + (cs.revision > 0 ? "（雲端版本 v" + cs.revision + "）" : "") + "\n"
                    + "• 便利貼雲端空間：" + CloudSyncManager.formatBytes(cs.noteUsedBytes)
                    + " / " + CloudSyncManager.formatBytes(cs.noteQuotaBytes)
                    + (cs.localOnlyImageCount > 0 ? "（⚠️ " + cs.localOnlyImageCount + " 張超出 1 GB 僅存本機）" : ""));
            cloudInfo.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
            cloudInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            cloudInfo.setLineSpacing(dp(activity, 3), 1f);
            LinearLayout.LayoutParams cliLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cliLp.topMargin = dp(activity, 6);
            cliLp.bottomMargin = dp(activity, 10);
            cloudCard.addView(cloudInfo, cliLp);

            LinearLayout cloudBtnRow = new LinearLayout(activity);
            cloudBtnRow.setOrientation(LinearLayout.HORIZONTAL);

            Button cloudSyncBtn = createPrimaryButton(activity, "☁️ 立即同步雲端", "#0284C7", "#2563EB");
            cloudSyncBtn.setAlpha(isLoggedIn ? 1f : 0.5f);
            cloudSyncBtn.setOnClickListener(v -> {
                if (!isLoggedIn) {
                    Toast.makeText(activity, "🔒 請先在首頁登入 HYJ 帳號", Toast.LENGTH_LONG).show();
                    return;
                }
                sheet.dismiss();
                CloudSyncManager.manualSyncNow(activity, null);
            });
            LinearLayout.LayoutParams csbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            csbLp.rightMargin = dp(activity, 8);
            cloudBtnRow.addView(cloudSyncBtn, csbLp);

            Button cloudRestoreBtn = createSecondaryButton(activity, "⬇️ 從雲端還原", dark);
            cloudRestoreBtn.setAlpha(isLoggedIn ? 1f : 0.5f);
            cloudRestoreBtn.setOnClickListener(v -> {
                if (!isLoggedIn) {
                    Toast.makeText(activity, "🔒 請先在首頁登入 HYJ 帳號", Toast.LENGTH_LONG).show();
                    return;
                }
                sheet.dismiss();
                CloudSyncManager.manualRestoreFromCloud(activity, dark, () -> {
                    if (activity instanceof MainActivity) {
                        ((MainActivity) activity).onCloudStateRestored();
                    }
                });
            });
            cloudBtnRow.addView(cloudRestoreBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            cloudCard.addView(cloudBtnRow);

            LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ccLp.bottomMargin = dp(activity, 12);
            root.addView(cloudCard, ccLp);

            // Live Current Data Summary Card
            EEPetManager.PetState pet = EEPetManager.getState(activity);
            StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(activity);
            int lootCount = GamificationManager.getUnlockedLootCount(activity);
            int badgeCount = GamificationManager.getUnlockedBadgeIds(activity).size();
            int cdCount = StudyHubStore.loadCountdowns(activity).size();
            List<StudyHubStore.StickyNoteItem> allNotes = StudyHubStore.loadNotes(activity);
            int noteCount = allNotes.size();
            int noteImgCount = 0;
            for (StudyHubStore.StickyNoteItem sn : allNotes) {
                if (sn != null) noteImgCount += sn.getExistingImageFiles(activity).size();
            }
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
                    + "• 📚 學習資料：倒數 " + cdCount + " 個・便利貼 " + noteCount + " 則"
                    + (noteImgCount > 0 ? "（含 " + noteImgCount + " 張附圖）" : "")
                    + "・提醒 " + remCount + " 個";
            TextView cardInfo = new TextView(activity);
            cardInfo.setText(summaryBody);
            cardInfo.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#334155"));
            cardInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            cardInfo.setLineSpacing(dp(activity, 4), 1f);
            LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ciLp.topMargin = dp(activity, 8);
            card.addView(cardInfo, ciLp);

            LinearLayout imgOptRow = new LinearLayout(activity);
            imgOptRow.setOrientation(LinearLayout.HORIZONTAL);
            imgOptRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView imgOptLbl = new TextView(activity);
            imgOptLbl.setText("🖼️ 備份同時封裝便利貼附圖（壓縮打包，換機不遺失）");
            imgOptLbl.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#334155"));
            imgOptLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            imgOptRow.addView(imgOptLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Switch imgOptSwitch = new Switch(activity);
            imgOptSwitch.setChecked(isBackupIncludeNoteImages(activity));
            imgOptSwitch.setOnCheckedChangeListener((bv, checked) -> setBackupIncludeNoteImages(activity, checked));
            imgOptRow.addView(imgOptSwitch);
            LinearLayout.LayoutParams ioLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ioLp.topMargin = dp(activity, 10);
            card.addView(imgOptRow, ioLp);

            TextView noteHint = new TextView(activity);
            noteHint.setText("※ 採用 AES-256-GCM 帳號加密，防跨帳號複製與竄改；重點圖庫原圖保留於本機相簿，還原時自動清理舊便利貼孤兒圖檔。");
            noteHint.setTextColor(Color.parseColor(dark ? "#64748B" : "#94A3B8"));
            noteHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            LinearLayout.LayoutParams nhLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nhLp.topMargin = dp(activity, 6);
            card.addView(noteHint, nhLp);

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = dp(activity, 14);
            root.addView(card, cLp);

            Button saveFileBtn = createPrimaryButton(activity, "💾 匯出加密備份檔到手機", "#2563EB", "#4F46E5");
            saveFileBtn.setAlpha(isLoggedIn ? 1f : 0.5f);
            saveFileBtn.setOnClickListener(v -> {
                if (!isLoggedIn) {
                    Toast.makeText(activity, "🔒 請先在首頁登入你的 HYJ 帳號，才能匯出專屬加密備份檔", Toast.LENGTH_LONG).show();
                    return;
                }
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

            Button shareBtn = createSecondaryButton(activity, "☁️ 傳到個人備份空間", dark);
            shareBtn.setAlpha(isLoggedIn ? 1f : 0.5f);
            shareBtn.setOnClickListener(v -> {
                if (!isLoggedIn) {
                    Toast.makeText(activity, "🔒 請先在首頁登入你的 HYJ 帳號", Toast.LENGTH_LONG).show();
                    return;
                }
                sheet.dismiss();
                shareBackupFile(activity);
            });
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            shLp.rightMargin = dp(activity, 8);
            secondRow.addView(shareBtn, shLp);

            Button restoreBtn = createSecondaryButton(activity, "📥 匯入我的備份檔", dark);
            restoreBtn.setAlpha(isLoggedIn ? 1f : 0.5f);
            restoreBtn.setOnClickListener(v -> {
                if (!isLoggedIn) {
                    Toast.makeText(activity, "🔒 請先在首頁登入原本的 HYJ 帳號，才能解密還原", Toast.LENGTH_LONG).show();
                    return;
                }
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
            BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Displays a confirmation sheet showing the decrypted backup's details before overwriting local state.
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
            title.setText("✅ 帳號解密驗證通過！確定還原？");
            title.setTextColor(Color.parseColor(dark ? "#34D399" : "#059669"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            root.addView(title);

            String exportTime = backup.exportedAtMs > 0L
                    ? new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(new Date(backup.exportedAtMs))
                    : "未知時間";
            String detail = "備份時間：" + exportTime + "（v" + backup.appVersion + "）\n"
                    + "綁定帳號：" + backup.ownerHint + "\n"
                    + "• 🐾 EE 寵物：" + backup.petName + "（Lv." + backup.petLevel + "）\n"
                    + "• 🎁 盲盒造型：" + backup.unlockedLootCount + " 款 ｜ 🏆 成就：" + backup.unlockedBadgeCount + " 枚\n"
                    + "• 🔥 最高連續打卡：" + backup.bestStreak + " 天\n"
                    + "• 📚 倒數 " + backup.countdownCount + " 個・便利貼 " + backup.noteCount + " 則"
                    + (backup.noteImageCount > 0 ? "（含 " + backup.noteImageCount + " 張附圖）" : "")
                    + "・提醒 " + backup.reminderCount + " 個\n\n"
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

            final boolean[] restoring = {false};
            Button confirmBtn = createPrimaryButton(activity, "✓ 立即還原全部資料", "#059669", "#0D9488");
            confirmBtn.setOnClickListener(v -> {
                if (restoring[0]) return;
                restoring[0] = true;
                confirmBtn.setEnabled(false);
                confirmBtn.setText("⏳ 正在安全還原...");
                final Context appCtx = activity.getApplicationContext();
                Thread worker = new Thread(() -> {
                    Throwable err = null;
                    try {
                        CloudSyncManager.applyBackupSuppressed(appCtx, backup);
                    } catch (Throwable t) {
                        err = t;
                    }
                    final Throwable finalErr = err;
                    activity.runOnUiThread(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        if (finalErr == null) {
                            if (sheet.isShowing()) sheet.dismiss();
                            SoundFxManager.playLevelUp(activity);
                            Toast.makeText(activity, "✅ 已成功還原屬於你帳號的全部學習紀錄！", Toast.LENGTH_LONG).show();
                            if (onRestored != null) onRestored.run();
                        } else {
                            restoring[0] = false;
                            confirmBtn.setEnabled(true);
                            confirmBtn.setText("✓ 立即還原全部資料");
                            Toast.makeText(activity, "還原過程發生錯誤，請稍後再試", Toast.LENGTH_LONG).show();
                        }
                    });
                }, "hyj-backup-restore");
                worker.setDaemon(true);
                worker.start();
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
            BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    // ==================== Cryptography & KDF Helpers (100% API 24-35 & Pure-JVM safe) ====================

    private static String computeOwnerTag(String normalizedAccountId, byte[] salt) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update("OWNER_TAG_V2|".getBytes(StandardCharsets.UTF_8));
        md.update(salt);
        md.update(normalizedAccountId.getBytes(StandardCharsets.UTF_8));
        md.update(APP_KDF_PEPPER.getBytes(StandardCharsets.UTF_8));
        return bytesToHex(md.digest());
    }

    private static byte[] deriveAccountAesKey(String normalizedAccountId, byte[] salt) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] acc = normalizedAccountId.getBytes(StandardCharsets.UTF_8);
        byte[] pep = APP_KDF_PEPPER.getBytes(StandardCharsets.UTF_8);
        md.update(salt);
        md.update(acc);
        md.update(pep);
        byte[] key = md.digest();
        for (int i = 0; i < KDF_ROUNDS; i++) {
            md.reset();
            md.update(key);
            md.update(salt);
            md.update((byte) (i & 0xFF));
            key = md.digest();
        }
        return key; // 32 bytes = AES-256
    }

    private static byte[] buildAad(String ownerTag, long exportedAtMs) {
        return (FORMAT_ID + "|" + SCHEMA_VERSION + "|" + ownerTag + "|" + exportedAtMs)
                .getBytes(StandardCharsets.UTF_8);
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= (a.charAt(i) ^ b.charAt(i));
        }
        return diff == 0;
    }

    private static String bytesToHex(byte[] bytes) {
        char[] hex = new char[bytes.length * 2];
        final char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            hex[i * 2] = digits[v >>> 4];
            hex[i * 2 + 1] = digits[v & 0x0F];
        }
        return new String(hex);
    }

    private static final char[] B64_ENC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] B64_DEC = new int[128];
    static {
        Arrays.fill(B64_DEC, -1);
        for (int i = 0; i < B64_ENC.length; i++) B64_DEC[B64_ENC[i]] = i;
    }

    static String base64Encode(byte[] data) {
        if (data == null || data.length == 0) return "";
        StringBuilder sb = new StringBuilder(((data.length + 2) / 3) * 4);
        int i = 0;
        while (i < data.length) {
            int b0 = data[i++] & 0xFF;
            int b1 = (i < data.length) ? (data[i++] & 0xFF) : -1;
            int b2 = (i < data.length) ? (data[i++] & 0xFF) : -1;
            sb.append(B64_ENC[b0 >>> 2]);
            sb.append(B64_ENC[((b0 & 0x03) << 4) | (b1 >= 0 ? (b1 >>> 4) : 0)]);
            sb.append(b1 >= 0 ? B64_ENC[((b1 & 0x0F) << 2) | (b2 >= 0 ? (b2 >>> 6) : 0)] : '=');
            sb.append(b2 >= 0 ? B64_ENC[b2 & 0x3F] : '=');
        }
        return sb.toString();
    }

    static byte[] base64Decode(String s) {
        if (s == null || s.isEmpty()) return null;
        int len = s.length();
        ByteArrayOutputStream out = new ByteArrayOutputStream((len * 3) / 4);
        int buf = 0, bits = 0;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c == '=' || c == '\n' || c == '\r' || c == ' ') continue;
            if (c >= 128 || B64_DEC[c] < 0) return null;
            buf = (buf << 6) | B64_DEC[c];
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buf >>> bits) & 0xFF);
            }
        }
        return out.toByteArray();
    }

    private static byte[] hexToBytes(String s) {
        if (s == null || (s.length() & 1) != 0 || s.isEmpty()) return null;
        int len = s.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16);
            int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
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

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}

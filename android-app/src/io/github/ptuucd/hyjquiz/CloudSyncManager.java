package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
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
import java.io.FileInputStream;
import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Automatic Account-Bound Cloud Sync Manager backed by HYJ's Google Apps Script + Google Drive:
 * - Zero-wipe guarantee: NEVER uploads local state until an initial pull/reconcile has completed
 *   for the active HYJ account (prevents fresh reinstalls from overwriting cloud saves).
 * - Optimistic concurrency (`baseRevision`) + server-side rolling `state.prev.json` backup.
 * - Sticky-note attachment images are synced individually to `user_<uid>/notes/` with strict
 *   per-user 1 GB cloud quota enforcement; images exceeding 1 GB safely remain local-only without
 *   blocking note saving or core App state synchronization.
 */
public final class CloudSyncManager {

    public static final long NOTE_CLOUD_QUOTA_BYTES = 1024L * 1024L * 1024L; // 1 GB per user
    private static final long MAX_SINGLE_NOTE_IMAGE_BYTES = 7L * 1024L * 1024L; // 7 MB safety cap
    private static final long UPLOAD_DEBOUNCE_MS = 3_000L;
    private static final long AUTO_PULL_COOLDOWN_MS = 10_000L;
    private static final long FOREGROUND_SYNC_POLL_MS = 30_000L;

    private static final String PREFS_CLOUD = "hyj_cloud_sync_prefs"; // Intentionally excluded from BACKUP_PREF_FILES
    private static final String KEY_SYNCED_ACCOUNT = "synced_account_id";
    private static final String KEY_CLOUD_REVISION = "cloud_revision";
    private static final String KEY_LAST_STATE_HASH = "last_state_hash";
    private static final String KEY_LAST_SYNC_MS = "last_sync_ms";
    private static final String KEY_LAST_STATUS = "last_status_msg";
    private static final String KEY_NOTE_USED_BYTES = "note_used_bytes";
    private static final String KEY_NOTE_QUOTA_BYTES = "note_quota_bytes";
    private static final String KEY_UPLOADED_IMAGES = "uploaded_note_images_json";
    private static final String KEY_LOCAL_ONLY_IMAGES = "local_only_note_images_json";

    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";

    private static final AtomicBoolean SYNC_IN_FLIGHT = new AtomicBoolean(false);
    private static final java.util.concurrent.atomic.AtomicInteger SUPPRESS_AUTO_UPLOAD_DEPTH =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private static final AtomicBoolean PENDING_UPLOAD_RETRY = new AtomicBoolean(false);
    private static final AtomicBoolean AUTO_SAVE_REGISTERED = new AtomicBoolean(false);
    private static final List<SharedPreferences> REGISTERED_PREFS = new ArrayList<>();
    private static SharedPreferences.OnSharedPreferenceChangeListener autoSaveListener = null;

    private static volatile String pulledInProcessAccount = "";
    private static volatile long lastPullAttemptMs = 0L;
    private static volatile boolean quotaToastShownInSession = false;
    private static volatile boolean backendNotDeployedYet = false;

    private static Handler mainHandler = null;
    private static volatile Runnable pendingUploadRunnable = null;
    private static WeakReference<Activity> monitoredActivityRef = new WeakReference<>(null);
    private static Runnable foregroundSyncRunnable = null;
    private static WeakReference<Dialog> conflictDialogRef = new WeakReference<>(null);

    public enum ReconcileDecision {
        NO_OP,
        UPLOAD_LOCAL,
        AUTO_RESTORE_CLOUD,
        PROMPT_CONFLICT
    }

    public static final class CloudStatusSnapshot {
        public final boolean loggedIn;
        public final String accountId;
        public final long revision;
        public final long lastSyncMs;
        public final String statusText;
        public final long noteUsedBytes;
        public final long noteQuotaBytes;
        public final int localOnlyImageCount;
        public final boolean syncInFlight;

        CloudStatusSnapshot(boolean loggedIn, String accountId, long revision, long lastSyncMs,
                            String statusText, long noteUsedBytes, long noteQuotaBytes,
                            int localOnlyImageCount, boolean syncInFlight) {
            this.loggedIn = loggedIn;
            this.accountId = accountId;
            this.revision = revision;
            this.lastSyncMs = lastSyncMs;
            this.statusText = statusText;
            this.noteUsedBytes = noteUsedBytes;
            this.noteQuotaBytes = noteQuotaBytes;
            this.localOnlyImageCount = localOnlyImageCount;
            this.syncInFlight = syncInFlight;
        }
    }

    public interface SyncResultCallback {
        void onComplete(boolean ok, String message);
    }

    private CloudSyncManager() {
    }

    private static Handler getMainHandler() {
        if (mainHandler == null) {
            mainHandler = new Handler(Looper.getMainLooper());
        }
        return mainHandler;
    }

    /**
     * Pure-JVM testable decision engine that enforces the zero-wipe cloud sync contract.
     */
    static ReconcileDecision decideReconcileAction(boolean cloudExists,
                                                   boolean sameHash,
                                                   boolean localHasMeaningfulData,
                                                   boolean wasSyncedSameAccount,
                                                   boolean localDirtySinceLastSync,
                                                   long serverRevision,
                                                   long localRevision) {
        if (!cloudExists) {
            return localHasMeaningfulData ? ReconcileDecision.UPLOAD_LOCAL : ReconcileDecision.NO_OP;
        }
        if (sameHash) {
            return ReconcileDecision.NO_OP;
        }
        if (!localHasMeaningfulData) {
            return ReconcileDecision.AUTO_RESTORE_CLOUD;
        }
        if (wasSyncedSameAccount) {
            if (!localDirtySinceLastSync && serverRevision > localRevision) {
                return ReconcileDecision.AUTO_RESTORE_CLOUD;
            }
            if (localDirtySinceLastSync && serverRevision <= localRevision) {
                return ReconcileDecision.UPLOAD_LOCAL;
            }
            if (!localDirtySinceLastSync && serverRevision <= localRevision) {
                return ReconcileDecision.NO_OP;
            }
            return ReconcileDecision.PROMPT_CONFLICT;
        }
        // First time syncing this account on a device that already has local progress AND cloud also has a save
        return ReconcileDecision.PROMPT_CONFLICT;
    }

    /**
     * Pure-JVM testable 1 GB per-user sticky-note cloud quota check.
     */
    static boolean isWithinNoteQuota(long currentUsedBytes, long newFileBytes, long quotaBytes) {
        long cap = quotaBytes > 0L ? quotaBytes : NOTE_CLOUD_QUOTA_BYTES;
        if (newFileBytes <= 0L) return false;
        long used = Math.max(0L, currentUsedBytes);
        return (cap - used) >= newFileBytes;
    }

    static String formatBytes(long bytes) {
        long b = Math.max(0L, bytes);
        if (b < 1024L) return b + " B";
        if (b < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024L * 1024L) return String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0));
        return String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0));
    }

    public static CloudStatusSnapshot getStatusSnapshot(Context ctx) {
        if (ctx == null) {
            return new CloudStatusSnapshot(false, "", 0L, 0L, "尚未初始化", 0L, NOTE_CLOUD_QUOTA_BYTES, 0, false);
        }
        String accountId = BackupRestoreManager.getActiveAccountId(ctx);
        String token = BroadcastNoticeManager.getUserToken(ctx);
        boolean loggedIn = !accountId.isEmpty() && token != null && !token.trim().isEmpty();

        SharedPreferences sp = ctx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE);
        String syncedAcct = sp.getString(KEY_SYNCED_ACCOUNT, "");
        boolean matchesAccount = loggedIn && accountId.equals(syncedAcct);
        long rev = matchesAccount ? sp.getLong(KEY_CLOUD_REVISION, 0L) : 0L;
        long lastMs = matchesAccount ? sp.getLong(KEY_LAST_SYNC_MS, 0L) : 0L;
        String status = matchesAccount ? sp.getString(KEY_LAST_STATUS, "") : "";
        if (!loggedIn) {
            status = "請先在首頁登入 HYJ 帳號，即可自動啟用雲端同步";
        } else if (status == null || status.trim().isEmpty()) {
            status = "等待初次雲端同步...";
        }
        long used = matchesAccount ? Math.max(0L, sp.getLong(KEY_NOTE_USED_BYTES, 0L)) : 0L;
        long quota = Math.max(1L, sp.getLong(KEY_NOTE_QUOTA_BYTES, NOTE_CLOUD_QUOTA_BYTES));
        int localOnlyCount = matchesAccount ? loadStringSet(sp, KEY_LOCAL_ONLY_IMAGES).size() : 0;
        return new CloudStatusSnapshot(
                loggedIn, accountId, rev, lastMs, status, used, quota, localOnlyCount, SYNC_IN_FLIGHT.get());
    }

    public static boolean isImageMarkedLocalOnly(Context ctx, String fileName) {
        if (ctx == null || fileName == null || fileName.isEmpty()) return false;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE);
        return loadStringSet(sp, KEY_LOCAL_ONLY_IMAGES).contains(fileName);
    }

    /**
     * Registers strong-referenced listeners on all synced SharedPreferences files so ANY local edit
     * (pet, coins, arcade, timetable, exams, notes, countdowns, checklists, reminders) automatically
     * schedules a 3-second debounced cloud upload without needing manual sync taps.
     */
    private static void ensureAutoSaveListenersRegistered(Context ctx) {
        if (ctx == null || !AUTO_SAVE_REGISTERED.compareAndSet(false, true)) return;
        final Context appCtx = ctx.getApplicationContext();
        autoSaveListener = (sharedPreferences, key) -> {
            if (SUPPRESS_AUTO_UPLOAD_DEPTH.get() > 0) return;
            if (key == null) return;
            // Ignore head-admin session keys, local photo vault, and high-frequency per-second study timer flushes
            if ("pet_admin_session_active".equals(key) || "pet_admin_session_label".equals(key)
                    || "pet_owner_session_active".equals(key) || "pet_owner_session_label".equals(key)
                    || "photo_vault_json".equals(key)
                    || "daily_seconds_json".equals(key) || "total_seconds_all_time".equals(key)) {
                return;
            }
            scheduleAutoUpload(appCtx);
        };
        for (String prefName : BackupRestoreManager.BACKUP_PREF_FILES) {
            try {
                SharedPreferences sp = appCtx.getSharedPreferences(prefName, Context.MODE_PRIVATE);
                sp.registerOnSharedPreferenceChangeListener(autoSaveListener);
                REGISTERED_PREFS.add(sp);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Starts automatic foreground bidirectional sync for the resumed Activity:
     * 1) Registers global SharedPreferences listeners for automatic 3s debounced cloud saves.
     * 2) Immediately checks cloud on resume (10s cooldown).
     * 3) Polls cloud every 30s with lightweight knownRevision check while screen stays open so
     *    Google Sheet edits or multi-device updates pull down and refresh the UI automatically.
     */
    public static void startForegroundSyncMonitor(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        ensureAutoSaveListenersRegistered(activity);
        triggerAutoReconcile(activity);

        Handler h = getMainHandler();
        if (foregroundSyncRunnable != null) {
            h.removeCallbacks(foregroundSyncRunnable);
            foregroundSyncRunnable = null;
        }
        monitoredActivityRef = new WeakReference<>(activity);
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (foregroundSyncRunnable != this) return;
                Activity act = monitoredActivityRef.get();
                if (act == null || act.isFinishing() || act.isDestroyed()) {
                    stopForegroundSyncMonitor(act);
                    return;
                }
                if (!SYNC_IN_FLIGHT.get() && !backendNotDeployedYet) {
                    runReconcileAsync(act, false, true, null);
                }
                if (foregroundSyncRunnable == this) {
                    getMainHandler().postDelayed(this, FOREGROUND_SYNC_POLL_MS);
                }
            }
        };
        foregroundSyncRunnable = tick;
        h.postDelayed(tick, FOREGROUND_SYNC_POLL_MS);
    }

    public static void stopForegroundSyncMonitor(Activity activity) {
        Activity current = monitoredActivityRef.get();
        if (activity != null && current != null && current != activity) {
            return;
        }
        if (mainHandler != null && foregroundSyncRunnable != null) {
            mainHandler.removeCallbacks(foregroundSyncRunnable);
        }
        foregroundSyncRunnable = null;
        monitoredActivityRef = new WeakReference<>(null);
    }

    /**
     * Triggered when WebView reports account identity / sync credentials or on Activity onResume.
     * Always pulls & reconciles before allowing any background upload for the account.
     */
    public static void triggerAutoReconcile(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Context appCtx = activity.getApplicationContext();
        ensureAutoSaveListenersRegistered(appCtx);
        String accountId = BackupRestoreManager.getActiveAccountId(appCtx);
        String token = BroadcastNoticeManager.getUserToken(appCtx);
        if (accountId.isEmpty() || token == null || token.trim().isEmpty()) return;

        long now = System.currentTimeMillis();
        boolean samePulledInProcess = accountId.equals(pulledInProcessAccount);
        if (samePulledInProcess && (now - lastPullAttemptMs) < AUTO_PULL_COOLDOWN_MS) {
            return;
        }
        if (backendNotDeployedYet && (now - lastPullAttemptMs) < 5L * 60L * 1000L) {
            return;
        }
        lastPullAttemptMs = now;
        runReconcileAsync(activity, false, false, null);
    }

    /**
     * Debounced background upload triggered after local edits (StudyHub, Reminders, Pet/Quiz progress, onPause).
     * Strictly gated on initial pull completion so a fresh install can never overwrite a cloud save.
     */
    public static void scheduleAutoUpload(Context ctx) {
        if (ctx == null || SUPPRESS_AUTO_UPLOAD_DEPTH.get() > 0) return;
        final Context appCtx = ctx.getApplicationContext();
        String accountId = BackupRestoreManager.getActiveAccountId(appCtx);
        String token = BroadcastNoticeManager.getUserToken(appCtx);
        if (accountId.isEmpty() || token == null || token.trim().isEmpty()) return;

        SharedPreferences sp = appCtx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE);
        if (!accountId.equals(sp.getString(KEY_SYNCED_ACCOUNT, ""))) {
            return; // Zero-wipe guard: never upload before initial pull for this account
        }
        if (backendNotDeployedYet) return;

        Handler h = getMainHandler();
        h.post(() -> {
            if (SUPPRESS_AUTO_UPLOAD_DEPTH.get() > 0) return;
            Runnable prev = pendingUploadRunnable;
            if (prev != null) {
                h.removeCallbacks(prev);
            }
            Runnable next = () -> runBackgroundUploadAsync(appCtx, false, false, null);
            pendingUploadRunnable = next;
            h.postDelayed(next, UPLOAD_DEBOUNCE_MS);
        });
    }

    /**
     * Manual 1-tap "立即同步到雲端" from the Backup & Cloud Sync sheet.
     */
    public static void manualSyncNow(Activity activity, SyncResultCallback callback) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        backendNotDeployedYet = false;
        quotaToastShownInSession = false;
        // Clear local-only image retry skip set on manual sync so freed quota is retried immediately
        try {
            activity.getApplicationContext().getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE)
                    .edit().remove(KEY_LOCAL_ONLY_IMAGES).apply();
        } catch (Throwable ignored) {
        }
        runReconcileAsync(activity, true, false, callback);
    }

    /**
     * Manual 1-tap "從雲端還原" from the Backup & Cloud Sync sheet.
     */
    public static void manualRestoreFromCloud(Activity activity, boolean dark, Runnable onRestored) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final Context appCtx = activity.getApplicationContext();
        final String accountId = BackupRestoreManager.getActiveAccountId(appCtx);
        final String token = BroadcastNoticeManager.getUserToken(appCtx);
        final String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
        if (accountId.isEmpty() || token == null || token.trim().isEmpty()) {
            Toast.makeText(activity, "🔒 請先在首頁登入 HYJ 帳號，才能從雲端還原", Toast.LENGTH_LONG).show();
            return;
        }
        if (!SYNC_IN_FLIGHT.compareAndSet(false, true)) {
            Toast.makeText(activity, "☁️ 雲端同步進行中，請稍候再試...", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "☁️ 正在讀取雲端存檔...", Toast.LENGTH_SHORT).show();

        final WeakReference<Activity> actRef = new WeakReference<>(activity);
        Thread worker = new Thread(() -> {
            try {
                JSONObject req = new JSONObject();
                req.put("action", "appCloudLoad");
                req.put("token", token.trim());
                String respText = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 25000);
                if (respText == null || respText.trim().isEmpty()) {
                    postToast(actRef, "⚠️ 無法連線到雲端伺服器，請確認網路狀態");
                    return;
                }
                JSONObject resp = new JSONObject(respText);
                if (!resp.optBoolean("ok", false)) {
                    String err = resp.optString("error", "讀取雲端存檔失敗");
                    postToast(actRef, "⚠️ " + err);
                    return;
                }
                if (!resp.optBoolean("exists", false)) {
                    postToast(actRef, "☁️ 你的帳號在雲端還沒有存檔，請先點「立即同步到雲端」");
                    return;
                }
                String canonicalAcct = chooseCanonicalAccount(resp.optString("accountId", ""), accountId);
                String encryptedState = resp.optString("encryptedState", "");
                long serverRev = Math.max(1L, resp.optLong("revision", 1L));
                String serverHash = resp.optString("stateHash", "");
                long usedBytes = Math.max(0L, resp.optLong("noteUsedBytes", 0L));
                long quotaBytes = Math.max(1L, resp.optLong("noteQuotaBytes", NOTE_CLOUD_QUOTA_BYTES));
                Set<String> cloudImgNames = extractNoteImageNames(resp.optJSONArray("noteImages"));
                final JSONObject serverOverrides = resp.optJSONObject("serverOverrides");
                final String pendingOvId = serverOverrides != null
                        ? serverOverrides.optString("overrideId", "").trim() : "";

                BackupRestoreManager.ParsedBackup parsed =
                        BackupRestoreManager.parseAndDecryptBackup(encryptedState, canonicalAcct);

                getMainHandler().post(() -> {
                    Activity act = actRef.get();
                    if (act == null || act.isFinishing() || act.isDestroyed()) return;
                    BackupRestoreManager.showRestoreConfirmSheet(act, dark, parsed, () -> {
                        if (serverOverrides != null && !pendingOvId.isEmpty()) {
                            Thread ackThread = new Thread(() -> {
                                boolean locked = SYNC_IN_FLIGHT.compareAndSet(false, true);
                                try {
                                    applyServerOverridesLocally(appCtx, serverOverrides);
                                    BackupRestoreManager.CloudStateExport afterOv =
                                            BackupRestoreManager.exportLocalStateForCloud(appCtx, canonicalAcct, false);
                                    boolean ackOk = uploadLocalStateBlocking(
                                            appCtx, apiUrl, token.trim(), accountId, afterOv,
                                            serverRev, true, pendingOvId, cloudImgNames, false, actRef);
                                    if (!ackOk) {
                                        PENDING_UPLOAD_RETRY.set(true);
                                    }
                                    notifyRestoredUi(actRef, "🛠️ 已還原並套用試算表修改的數據！");
                                } catch (Throwable ignored) {
                                } finally {
                                    if (locked) {
                                        SYNC_IN_FLIGHT.set(false);
                                        if (PENDING_UPLOAD_RETRY.getAndSet(false)) {
                                            scheduleAutoUpload(appCtx);
                                        }
                                    }
                                }
                            }, "hyj-cloud-restore-ack");
                            ackThread.setDaemon(true);
                            ackThread.start();
                        } else {
                            Thread metaThread = new Thread(() -> {
                                String finalHash = serverHash;
                                try {
                                    BackupRestoreManager.CloudStateExport afterRestore =
                                            BackupRestoreManager.exportLocalStateForCloud(appCtx, canonicalAcct, false);
                                    finalHash = afterRestore.stateHash;
                                } catch (Throwable ignored) {
                                }
                                updateSyncMetadata(appCtx, accountId, serverRev, finalHash,
                                        "已從雲端還原（v" + serverRev + "）", usedBytes, quotaBytes, cloudImgNames);
                            }, "hyj-cloud-restore-meta");
                            metaThread.setDaemon(true);
                            metaThread.start();
                        }
                        pulledInProcessAccount = accountId;
                        downloadMissingNoteImagesAsync(appCtx, apiUrl, token.trim(), cloudImgNames, actRef);
                        if (onRestored != null) onRestored.run();
                    });
                });
            } catch (Throwable e) {
                String msg = e.getMessage() != null ? e.getMessage() : "讀取雲端存檔失敗";
                postToast(actRef, "⚠️ " + msg);
            } finally {
                SYNC_IN_FLIGHT.set(false);
            }
        }, "hyj-cloud-manual-restore");
        worker.setDaemon(true);
        worker.start();
    }

    private static void runReconcileAsync(Activity activity, boolean manual, boolean lightweightPoll,
                                          SyncResultCallback callback) {
        final Context appCtx = activity.getApplicationContext();
        final String accountId = BackupRestoreManager.getActiveAccountId(appCtx);
        final String token = BroadcastNoticeManager.getUserToken(appCtx);
        final String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
        if (accountId.isEmpty() || token == null || token.trim().isEmpty()
                || !BroadcastNoticeManager.isTrustedSyncApiUrl(apiUrl)) {
            if (callback != null) getMainHandler().post(() -> callback.onComplete(false, "請先登入 HYJ 帳號"));
            return;
        }
        if (!SYNC_IN_FLIGHT.compareAndSet(false, true)) {
            if (manual) {
                Toast.makeText(activity, "☁️ 正在同步中，請稍候...", Toast.LENGTH_SHORT).show();
            }
            if (callback != null) getMainHandler().post(() -> callback.onComplete(false, "同步進行中"));
            return;
        }
        if (manual) {
            Toast.makeText(activity, "☁️ 正在與 Google 雲端同步...", Toast.LENGTH_SHORT).show();
        }

        final WeakReference<Activity> actRef = new WeakReference<>(activity);
        Thread worker = new Thread(() -> {
            try {
                SharedPreferences spPre = appCtx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE);
                boolean syncedBefore = accountId.equals(spPre.getString(KEY_SYNCED_ACCOUNT, ""));
                long knownRev = syncedBefore ? spPre.getLong(KEY_CLOUD_REVISION, 0L) : 0L;

                JSONObject req = new JSONObject();
                req.put("action", "appCloudLoad");
                req.put("token", token.trim());
                if (lightweightPoll && syncedBefore && knownRev > 0L) {
                    req.put("lightweight", true);
                    req.put("knownRevision", knownRev);
                }
                String respText = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 25000);
                if (respText == null || respText.trim().isEmpty()) {
                    if (manual) postToast(actRef, "⚠️ 無法連線至雲端，資料仍安全保留於本機");
                    finishCallback(callback, false, "無法連線至雲端");
                    return;
                }

                JSONObject resp = new JSONObject(respText);
                if (!resp.optBoolean("ok", false)) {
                    String err = resp.optString("error", "雲端同步失敗");
                    if (err.contains("未知的操作類型")) {
                        backendNotDeployedYet = true;
                        saveStatusOnly(appCtx, "⏳ 等待後端 GAS 更新部署（目前資料安全存於本機）");
                        if (manual) postToast(actRef, "⏳ 雲端後端尚未更新部署新版 GAS，資料目前安全保存在本機");
                    } else {
                        saveStatusOnly(appCtx, "⚠️ " + err);
                        if (manual) postToast(actRef, "⚠️ " + err);
                    }
                    finishCallback(callback, false, err);
                    return;
                }

                backendNotDeployedYet = false;
                if (resp.optBoolean("unchanged", false) && resp.optJSONObject("serverOverrides") == null) {
                    // Cloud unchanged and no pending Sheet override -> only upload if a local retry is actually pending
                    pulledInProcessAccount = accountId;
                    lastPullAttemptMs = System.currentTimeMillis();
                    finishCallback(callback, true, "雲端無變動");
                    return;
                }

                boolean cloudExists = resp.optBoolean("exists", false);
                long serverRev = Math.max(0L, resp.optLong("revision", 0L));
                long serverUpdatedAt = Math.max(0L, resp.optLong("updatedAt", 0L));
                String serverHash = resp.optString("stateHash", "");
                String encryptedState = resp.optString("encryptedState", "");
                String canonicalAcct = chooseCanonicalAccount(resp.optString("accountId", ""), accountId);
                long usedBytes = Math.max(0L, resp.optLong("noteUsedBytes", 0L));
                long quotaBytes = Math.max(1L, resp.optLong("noteQuotaBytes", NOTE_CLOUD_QUOTA_BYTES));
                Set<String> cloudImgNames = extractNoteImageNames(resp.optJSONArray("noteImages"));
                JSONObject serverOverrides = resp.optJSONObject("serverOverrides");
                String pendingOverrideId = serverOverrides != null
                        ? serverOverrides.optString("overrideId", "").trim() : "";

                BackupRestoreManager.CloudStateExport localExport =
                        BackupRestoreManager.exportLocalStateForCloud(appCtx, canonicalAcct, manual);

                SharedPreferences sp = appCtx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE);
                boolean wasSyncedSameAcct = accountId.equals(sp.getString(KEY_SYNCED_ACCOUNT, ""));
                long localRev = wasSyncedSameAcct ? sp.getLong(KEY_CLOUD_REVISION, 0L) : 0L;
                String lastSyncedHash = wasSyncedSameAcct ? sp.getString(KEY_LAST_STATE_HASH, "") : "";
                boolean localDirty = wasSyncedSameAcct && !localExport.stateHash.equals(lastSyncedHash);
                boolean sameHash = cloudExists && !serverHash.isEmpty() && serverHash.equals(localExport.stateHash);

                // If admin edited the Google Sheet, restore newer/base cloud state first when appropriate, then apply override & ACK back!
                if (!pendingOverrideId.isEmpty()) {
                    boolean shouldRestoreCloudBase = cloudExists && !encryptedState.isEmpty()
                            && (!localExport.hasMeaningfulLocalData
                            || !wasSyncedSameAcct
                            || (!localDirty && serverRev > localRev));
                    if (shouldRestoreCloudBase) {
                        try {
                            BackupRestoreManager.ParsedBackup baseBackup =
                                    BackupRestoreManager.parseAndDecryptBackup(encryptedState, canonicalAcct);
                            applyBackupSuppressed(appCtx, baseBackup);
                        } catch (Throwable ignored) {
                        }
                    }
                    applyServerOverridesLocally(appCtx, serverOverrides);
                    BackupRestoreManager.CloudStateExport afterOverride =
                            BackupRestoreManager.exportLocalStateForCloud(appCtx, canonicalAcct, false);
                    boolean ackOk = uploadLocalStateBlocking(
                            appCtx, apiUrl, token.trim(), accountId, afterOverride,
                            serverRev, true, pendingOverrideId, cloudImgNames, false, actRef);
                    if (ackOk) {
                        pulledInProcessAccount = accountId;
                        notifyRestoredUi(actRef, "🛠️ 已套用後台試算表修改的數據！");
                    } else if (manual) {
                        postToast(actRef, "⚠️ 已於本機套用試算表修改，但回寫雲端失敗，稍後會自動重試");
                    }
                    finishCallback(callback, ackOk, ackOk ? "已套用試算表修改" : "回寫失敗");
                    return;
                }

                ReconcileDecision decision = decideReconcileAction(
                        cloudExists, sameHash, localExport.hasMeaningfulLocalData,
                        wasSyncedSameAcct, localDirty, serverRev, localRev);

                if (decision == ReconcileDecision.NO_OP) {
                    if (cloudExists && resp.optBoolean("needsSheetSchemaUpgrade", false)) {
                        boolean upOk = uploadLocalStateBlocking(
                                appCtx, apiUrl, token.trim(), accountId, localExport,
                                serverRev, false, "", cloudImgNames, manual, actRef);
                        if (upOk) pulledInProcessAccount = accountId;
                        finishCallback(callback, upOk, upOk ? "已補齊試算表完整欄位" : "同步失敗");
                        return;
                    }
                    updateSyncMetadata(appCtx, accountId, serverRev, localExport.stateHash,
                            cloudExists ? ("已與雲端同步（v" + serverRev + "）") : "已連線雲端（尚無資料）",
                            usedBytes, quotaBytes, cloudImgNames);
                    pulledInProcessAccount = accountId;
                    String imgNote = syncNoteImagesBlocking(
                            appCtx, apiUrl, token.trim(), cloudImgNames, localExport.noteTextBytes,
                            usedBytes, quotaBytes, manual, actRef);
                    if (manual) {
                        postToast(actRef, imgNote.isEmpty() ? "✅ 已是最新雲端同步狀態" : imgNote);
                    }
                    finishCallback(callback, true, "已與雲端同步");
                    return;
                }

                if (decision == ReconcileDecision.UPLOAD_LOCAL) {
                    boolean savedOk = uploadLocalStateBlocking(
                            appCtx, apiUrl, token.trim(), accountId, localExport,
                            cloudExists ? serverRev : 0L, false, "", cloudImgNames, manual, actRef);
                    if (savedOk) {
                        pulledInProcessAccount = accountId;
                    }
                    finishCallback(callback, savedOk, savedOk ? "已同步到雲端" : "上傳失敗");
                    return;
                }

                // Cloud exists and differs -> parse & decrypt cloud state first
                BackupRestoreManager.ParsedBackup cloudBackup =
                        BackupRestoreManager.parseAndDecryptBackup(encryptedState, canonicalAcct);

                if (decision == ReconcileDecision.AUTO_RESTORE_CLOUD) {
                    applyBackupSuppressed(appCtx, cloudBackup);
                    BackupRestoreManager.CloudStateExport afterRestore =
                            BackupRestoreManager.exportLocalStateForCloud(appCtx, canonicalAcct, false);
                    updateSyncMetadata(appCtx, accountId, serverRev, afterRestore.stateHash,
                            "已自動從雲端還原（v" + serverRev + "）", usedBytes, quotaBytes, cloudImgNames);
                    pulledInProcessAccount = accountId;
                    syncNoteImagesBlocking(
                            appCtx, apiUrl, token.trim(), cloudImgNames, afterRestore.noteTextBytes,
                            usedBytes, quotaBytes, false, actRef);
                    notifyRestoredUi(actRef, "☁️ 已自動從雲端還原你的資料（" + cloudBackup.petName + " Lv." + cloudBackup.petLevel + "）");
                    finishCallback(callback, true, "已自動還原雲端資料");
                    return;
                }

                // PROMPT_CONFLICT: never silently overwrite non-empty local OR cloud progress
                pulledInProcessAccount = accountId;
                getMainHandler().post(() -> showConflictDialog(
                        actRef.get(), accountId, canonicalAcct, serverRev, serverUpdatedAt,
                        usedBytes, quotaBytes, cloudImgNames, cloudBackup, localExport, callback));
            } catch (Throwable e) {
                String msg = e.getMessage() != null ? e.getMessage() : "雲端同步發生錯誤";
                saveStatusOnly(appCtx, "⚠️ " + msg);
                if (manual) postToast(actRef, "⚠️ " + msg);
                finishCallback(callback, false, msg);
            } finally {
                SYNC_IN_FLIGHT.set(false);
                if (PENDING_UPLOAD_RETRY.getAndSet(false)) {
                    scheduleAutoUpload(appCtx);
                }
            }
        }, "hyj-cloud-reconcile");
        worker.setDaemon(true);
        worker.start();
    }

    private static void endAutoUploadSuppressionAsync() {
        Handler h = getMainHandler();
        h.post(() -> {
            Runnable prev = pendingUploadRunnable;
            if (prev != null) {
                h.removeCallbacks(prev);
                pendingUploadRunnable = null;
            }
            int v = SUPPRESS_AUTO_UPLOAD_DEPTH.decrementAndGet();
            if (v < 0) {
                SUPPRESS_AUTO_UPLOAD_DEPTH.set(0);
            }
        });
    }

    static void applyBackupSuppressed(Context appCtx, BackupRestoreManager.ParsedBackup backup) {
        SUPPRESS_AUTO_UPLOAD_DEPTH.incrementAndGet();
        try {
            BackupRestoreManager.applyBackup(appCtx, backup);
        } finally {
            endAutoUploadSuppressionAsync();
        }
    }

    private static void applyServerOverridesLocally(Context appCtx, JSONObject ov) {
        if (appCtx == null || ov == null) return;
        String petName = ov.optString("petName", "");
        int petLevel = ov.optInt("petLevel", 1);
        int petExp = ov.optInt("petExp", 0);
        int coins = ov.optInt("coins", 0);
        int freeCandy = ov.optInt("freeCandyCount", 0);
        int bossKills = ov.optInt("bossTotalKills", 0);
        boolean hasDiffFlags = ov.has("petLevelChanged") && ov.has("petExpChanged");
        boolean levelChanged = ov.optBoolean("petLevelChanged", false);
        boolean expChanged = ov.optBoolean("petExpChanged", false);
        int gachaTickets = ov.optInt("gachaTickets", -1);
        String unlockedBadgesJson = ov.optString("unlockedBadgesJson", "");
        String unlockedLootJson = ov.optString("unlockedLootJson", "");
        String unlockedWidgetSkinsJson = ov.optString("unlockedWidgetSkinsJson", "");
        int ownedDecorMask = ov.optInt("ownedDecorMask", -1);
        String petAppearanceJson = ov.optString("petAppearanceJson", "");

        SUPPRESS_AUTO_UPLOAD_DEPTH.incrementAndGet();
        try {
            EEPetManager.applySheetOverride(appCtx, petName, petLevel, petExp,
                    hasDiffFlags, levelChanged, expChanged, petAppearanceJson);
            FunArcadeManager.applySheetOverride(appCtx, coins, freeCandy, bossKills,
                    unlockedWidgetSkinsJson, ownedDecorMask);
            GamificationManager.applySheetOverride(appCtx, gachaTickets, unlockedBadgesJson, unlockedLootJson);
        } finally {
            endAutoUploadSuppressionAsync();
        }
        HYJHomeWidgetProvider.requestUpdate(appCtx);
    }

    private static void runBackgroundUploadAsync(Context appCtx, boolean forceOverwrite,
                                                 boolean notifyUser, SyncResultCallback callback) {
        final String accountId = BackupRestoreManager.getActiveAccountId(appCtx);
        final String token = BroadcastNoticeManager.getUserToken(appCtx);
        final String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
        if (accountId.isEmpty() || token == null || token.trim().isEmpty()
                || !BroadcastNoticeManager.isTrustedSyncApiUrl(apiUrl)) {
            finishCallback(callback, false, "未登入");
            return;
        }
        SharedPreferences sp = appCtx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE);
        if (!forceOverwrite && !accountId.equals(sp.getString(KEY_SYNCED_ACCOUNT, ""))) {
            finishCallback(callback, false, "尚未完成初次同步");
            return;
        }
        if (!SYNC_IN_FLIGHT.compareAndSet(false, true)) {
            if (!forceOverwrite) {
                PENDING_UPLOAD_RETRY.set(true);
            }
            finishCallback(callback, false, "同步進行中");
            return;
        }
        final WeakReference<Activity> actRef = monitoredActivityRef;
        Thread worker = new Thread(() -> {
            try {
                // Never flush per-second study timer during debounced auto-uploads (prevents infinite 3s upload storm)
                BackupRestoreManager.CloudStateExport localExport =
                        BackupRestoreManager.exportLocalStateForCloud(appCtx, accountId, forceOverwrite || notifyUser);
                String lastHash = sp.getString(KEY_LAST_STATE_HASH, "");
                long baseRev = sp.getLong(KEY_CLOUD_REVISION, 0L);
                Set<String> knownCloudImgs = loadStringSet(sp, KEY_UPLOADED_IMAGES);
                long knownUsed = Math.max(0L, sp.getLong(KEY_NOTE_USED_BYTES, 0L));
                long knownQuota = Math.max(1L, sp.getLong(KEY_NOTE_QUOTA_BYTES, NOTE_CLOUD_QUOTA_BYTES));

                boolean stateChanged = forceOverwrite || !localExport.stateHash.equals(lastHash);
                boolean ok = true;
                if (stateChanged) {
                    ok = uploadLocalStateBlocking(
                            appCtx, apiUrl, token.trim(), accountId, localExport,
                            baseRev, forceOverwrite, "", knownCloudImgs, notifyUser, actRef);
                } else {
                    // State unchanged: still check if any newly attached/deleted sticky-note images need sync
                    syncNoteImagesBlocking(
                            appCtx, apiUrl, token.trim(), knownCloudImgs, localExport.noteTextBytes,
                            knownUsed, knownQuota, notifyUser, actRef);
                }
                finishCallback(callback, ok, ok ? "已同步到雲端" : "同步失敗");
            } catch (Throwable e) {
                finishCallback(callback, false, e.getMessage() != null ? e.getMessage() : "同步失敗");
            } finally {
                SYNC_IN_FLIGHT.set(false);
                if (PENDING_UPLOAD_RETRY.getAndSet(false)) {
                    scheduleAutoUpload(appCtx);
                }
            }
        }, "hyj-cloud-upload");
        worker.setDaemon(true);
        worker.start();
    }

    private static boolean uploadLocalStateBlocking(Context appCtx,
                                                    String apiUrl,
                                                    String token,
                                                    String accountId,
                                                    BackupRestoreManager.CloudStateExport localExport,
                                                    long baseRevision,
                                                    boolean forceOverwrite,
                                                    String appliedOverrideId,
                                                    Set<String> knownCloudImgs,
                                                    boolean notifyUser,
                                                    WeakReference<Activity> actRef) throws Exception {
        JSONObject req = new JSONObject();
        req.put("action", "appCloudSave");
        req.put("token", token);
        req.put("baseRevision", baseRevision);
        req.put("forceOverwrite", forceOverwrite);
        if (appliedOverrideId != null && !appliedOverrideId.isEmpty()) {
            req.put("appliedOverrideId", appliedOverrideId);
        }
        req.put("stateHash", localExport.stateHash);
        req.put("appVersion", UpdateChecker.getCurrentVersionName(appCtx));
        req.put("accountLabel", BackupRestoreManager.getActiveAccountLabel(appCtx));
        req.put("noteTextBytes", localExport.noteTextBytes);
        req.put("summary", localExport.summaryJson);
        req.put("encryptedState", localExport.encryptedState);

        String respText = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 25000);
        if (respText == null || respText.trim().isEmpty()) {
            if (notifyUser) postToast(actRef, "⚠️ 雲端上傳失敗，請確認網路連線");
            return false;
        }
        JSONObject resp = new JSONObject(respText);
        if (resp.optBoolean("overridePending", false)) {
            JSONObject pendingOv = resp.optJSONObject("serverOverrides");
            String ovId = pendingOv != null ? pendingOv.optString("overrideId", "").trim() : "";
            if (pendingOv != null && !ovId.isEmpty() && (appliedOverrideId == null || appliedOverrideId.isEmpty())) {
                applyServerOverridesLocally(appCtx, pendingOv);
                BackupRestoreManager.CloudStateExport updatedExport =
                        BackupRestoreManager.exportLocalStateForCloud(appCtx, accountId);
                boolean ackOk = uploadLocalStateBlocking(
                        appCtx, apiUrl, token, accountId, updatedExport,
                        baseRevision, true, ovId, knownCloudImgs, false, actRef);
                if (ackOk) {
                    notifyRestoredUi(actRef, "🛠️ 已套用後台試算表修改的數據！");
                }
                return ackOk;
            }
            return false;
        }
        if (resp.optBoolean("conflict", false)) {
            // Another device updated the cloud while we were offline -> let next resume reconcile safely
            long srvRev = Math.max(0L, resp.optLong("revision", baseRevision));
            saveStatusOnly(appCtx, "⚠️ 雲端已有較新版本（v" + srvRev + "），請點「從雲端還原」或重新同步");
            if (notifyUser) postToast(actRef, "⚠️ 雲端已有較新存檔（v" + srvRev + "），請重新點同步以選擇保留版本");
            return false;
        }
        if (!resp.optBoolean("ok", false)) {
            String err = resp.optString("error", "上傳雲端失敗");
            if (err.contains("未知的操作類型")) {
                backendNotDeployedYet = true;
            }
            saveStatusOnly(appCtx, "⚠️ " + err);
            if (notifyUser) postToast(actRef, "⚠️ " + err);
            return false;
        }

        long newRev = Math.max(1L, resp.optLong("revision", baseRevision + 1L));
        long usedBytes = Math.max(0L, resp.optLong("noteUsedBytes", 0L));
        long quotaBytes = Math.max(1L, resp.optLong("noteQuotaBytes", NOTE_CLOUD_QUOTA_BYTES));
        updateSyncMetadata(appCtx, accountId, newRev, localExport.stateHash,
                "已同步至雲端（v" + newRev + "）", usedBytes, quotaBytes, knownCloudImgs);

        String imgMsg = syncNoteImagesBlocking(
                appCtx, apiUrl, token, knownCloudImgs, localExport.noteTextBytes,
                usedBytes, quotaBytes, notifyUser, actRef);
        if (notifyUser) {
            postToast(actRef, imgMsg.isEmpty()
                    ? ("☁️ 已成功同步到 Google 雲端（v" + newRev + "）")
                    : imgMsg);
        }
        return true;
    }

    /**
     * Synchronizes sticky-note attachment images between local filesDir/study_photos/ and
     * HYJ's Google Drive (`user_<uid>/notes/`), strictly enforcing the 1 GB per-user quota.
     * Any image that would exceed 1 GB is kept locally and marked local-only.
     */
    private static String syncNoteImagesBlocking(Context appCtx,
                                                 String apiUrl,
                                                 String token,
                                                 Set<String> cloudImgNames,
                                                 long noteTextBytes,
                                                 long initialUsedBytes,
                                                 long initialQuotaBytes,
                                                 boolean manual,
                                                 WeakReference<Activity> actRef) {
        SharedPreferences sp = appCtx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE);
        Set<String> cloudSet = new LinkedHashSet<>(cloudImgNames != null ? cloudImgNames : Collections.<String>emptySet());
        Set<String> localOnlySet = loadStringSet(sp, KEY_LOCAL_ONLY_IMAGES);
        long usedBytes = Math.max(0L, initialUsedBytes);
        long quotaBytes = initialQuotaBytes > 0L ? initialQuotaBytes : NOTE_CLOUD_QUOTA_BYTES;

        // Collect all currently referenced sticky-note image filenames
        Set<String> referenced = new LinkedHashSet<>();
        List<StudyHubStore.StickyNoteItem> notes = StudyHubStore.loadNotes(appCtx);
        for (StudyHubStore.StickyNoteItem n : notes) {
            if (n == null) continue;
            for (String fn : n.getNormalizedImageFiles()) {
                if (StudyHubStore.isValidNoteImageFileName(fn)) {
                    referenced.add(fn);
                }
            }
        }

        // 1. Delete orphan images on cloud (frees user's 1 GB quota immediately!)
        List<String> toDelete = new ArrayList<>();
        for (String cloudFn : cloudSet) {
            if (!referenced.contains(cloudFn)) {
                toDelete.add(cloudFn);
            }
        }
        if (!toDelete.isEmpty()) {
            try {
                JSONObject delReq = new JSONObject();
                delReq.put("action", "appCloudDeleteNoteImages");
                delReq.put("token", token);
                JSONArray arr = new JSONArray();
                for (String fn : toDelete) arr.put(fn);
                delReq.put("fileNames", arr);
                String respText = BroadcastNoticeManager.postJsonToGas(apiUrl, delReq.toString(), 12000, 20000);
                if (respText != null && !respText.isEmpty()) {
                    JSONObject resp = new JSONObject(respText);
                    if (resp.optBoolean("ok", false)) {
                        cloudSet.removeAll(toDelete);
                        usedBytes = Math.max(0L, resp.optLong("noteUsedBytes", usedBytes));
                        quotaBytes = Math.max(1L, resp.optLong("noteQuotaBytes", quotaBytes));
                        // Quota was freed -> allow previously local-only images to retry
                        localOnlySet.clear();
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // Prune deleted notes from localOnlySet
        localOnlySet.retainAll(referenced);

        // 2. Download missing images referenced by synced notes (e.g. after new-device restore)
        for (String fn : referenced) {
            File localFile = StudyHubStore.resolvePhotoFile(appCtx, fn);
            if (localFile != null && localFile.exists() && localFile.length() > 0L) continue;
            if (!cloudSet.contains(fn)) continue;
            downloadSingleNoteImage(appCtx, apiUrl, token, fn);
        }

        // 3. Upload local referenced images not yet on cloud, enforcing strict 1 GB per-user cap
        boolean hitQuotaLimit = false;
        int uploadedCount = 0;
        for (String fn : referenced) {
            if (cloudSet.contains(fn)) {
                localOnlySet.remove(fn);
                continue;
            }
            if (!manual && localOnlySet.contains(fn)) {
                hitQuotaLimit = true;
                continue;
            }
            File localFile = StudyHubStore.resolvePhotoFile(appCtx, fn);
            if (localFile == null || !localFile.exists() || localFile.length() <= 0L) continue;
            long fileLen = localFile.length();
            if (fileLen > MAX_SINGLE_NOTE_IMAGE_BYTES) {
                localOnlySet.add(fn);
                continue;
            }
            if (!isWithinNoteQuota(usedBytes, fileLen, quotaBytes)) {
                localOnlySet.add(fn);
                hitQuotaLimit = true;
                continue;
            }
            byte[] rawBytes = readFileBytes(localFile);
            if (rawBytes == null || rawBytes.length == 0) continue;

            try {
                JSONObject upReq = new JSONObject();
                upReq.put("action", "appCloudUploadNoteImage");
                upReq.put("token", token);
                upReq.put("fileName", fn);
                upReq.put("noteTextBytes", noteTextBytes);
                upReq.put("base64Data", BackupRestoreManager.base64Encode(rawBytes));
                String respText = BroadcastNoticeManager.postJsonToGas(apiUrl, upReq.toString(), 15000, 35000);
                if (respText == null || respText.isEmpty()) continue;
                JSONObject resp = new JSONObject(respText);
                if (resp.optBoolean("ok", false)) {
                    cloudSet.add(fn);
                    localOnlySet.remove(fn);
                    uploadedCount++;
                    usedBytes = Math.max(0L, resp.optLong("noteUsedBytes", usedBytes + rawBytes.length));
                    quotaBytes = Math.max(1L, resp.optLong("noteQuotaBytes", quotaBytes));
                } else if ("NOTE_QUOTA_EXCEEDED".equals(resp.optString("code", ""))) {
                    usedBytes = Math.max(0L, resp.optLong("usedBytes", usedBytes));
                    quotaBytes = Math.max(1L, resp.optLong("quotaBytes", quotaBytes));
                    localOnlySet.add(fn);
                    hitQuotaLimit = true;
                }
            } catch (Throwable ignored) {
            }
        }

        // Persist updated quota usage & image sets
        SharedPreferences.Editor ed = sp.edit()
                .putLong(KEY_NOTE_USED_BYTES, usedBytes)
                .putLong(KEY_NOTE_QUOTA_BYTES, quotaBytes)
                .putString(KEY_UPLOADED_IMAGES, encodeStringSet(cloudSet))
                .putString(KEY_LOCAL_ONLY_IMAGES, encodeStringSet(localOnlySet));
        if (hitQuotaLimit || !localOnlySet.isEmpty()) {
            ed.putString(KEY_LAST_STATUS,
                    "雲端已同步（便利貼空間已達 1 GB，" + localOnlySet.size() + " 張圖片僅存本機）");
        }
        ed.apply();

        if (hitQuotaLimit) {
            if (!quotaToastShownInSession || manual) {
                quotaToastShownInSession = true;
                String msg = "⚠️ 便利貼雲端空間已達 1 GB 上限，超出的圖片將僅儲存在本機";
                if (!manual) postToast(actRef, msg);
                return msg;
            }
        } else if (uploadedCount > 0 && manual) {
            return "☁️ 同步完成（已上傳 " + uploadedCount + " 張便利貼圖片，空間 "
                    + formatBytes(usedBytes) + " / " + formatBytes(quotaBytes) + "）";
        }
        return "";
    }

    private static void downloadMissingNoteImagesAsync(Context appCtx, String apiUrl, String token,
                                                       Set<String> cloudImgNames,
                                                       WeakReference<Activity> actRef) {
        if (cloudImgNames == null || cloudImgNames.isEmpty()) return;
        Thread t = new Thread(() -> {
            int downloaded = 0;
            for (String fn : cloudImgNames) {
                if (!StudyHubStore.isValidNoteImageFileName(fn)) continue;
                File localFile = StudyHubStore.resolvePhotoFile(appCtx, fn);
                if (localFile != null && localFile.exists() && localFile.length() > 0L) continue;
                if (downloadSingleNoteImage(appCtx, apiUrl, token, fn)) {
                    downloaded++;
                }
            }
            if (downloaded > 0) {
                postToast(actRef, "🖼️ 已從雲端還原 " + downloaded + " 張便利貼附圖");
            }
        }, "hyj-cloud-img-restore");
        t.setDaemon(true);
        t.start();
    }

    private static boolean downloadSingleNoteImage(Context appCtx, String apiUrl, String token, String fileName) {
        if (!StudyHubStore.isValidNoteImageFileName(fileName)) return false;
        try {
            JSONObject req = new JSONObject();
            req.put("action", "appCloudDownloadNoteImage");
            req.put("token", token);
            req.put("fileName", fileName);
            String respText = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 15000, 35000);
            if (respText == null || respText.isEmpty()) return false;
            JSONObject resp = new JSONObject(respText);
            if (!resp.optBoolean("ok", false)) return false;
            byte[] bytes = BackupRestoreManager.base64Decode(resp.optString("base64Data", ""));
            if (bytes == null || bytes.length == 0) return false;
            File dst = new File(StudyHubStore.getPhotosDir(appCtx), fileName);
            return ApkFileProvider.writeAtomically(dst, bytes);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void showConflictDialog(Activity activity,
                                           String accountId,
                                           String canonicalAcct,
                                           long serverRev,
                                           long serverUpdatedAt,
                                           long usedBytes,
                                           long quotaBytes,
                                           Set<String> cloudImgNames,
                                           BackupRestoreManager.ParsedBackup cloudBackup,
                                           BackupRestoreManager.CloudStateExport localExport,
                                           SyncResultCallback callback) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            finishCallback(callback, false, "視窗已關閉");
            return;
        }
        try {
            Dialog old = conflictDialogRef.get();
            if (old != null && old.isShowing()) {
                finishCallback(callback, false, "衝突視窗已開啟");
                return;
            }
            boolean dark = isDarkModeEnabled(activity);
            final Dialog sheet = new Dialog(activity,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
            sheet.setCancelable(false);
            sheet.setCanceledOnTouchOutside(false);

            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
            float r = dp(activity, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            if (dark) bg.setStroke(dp(activity, 1), Color.argb(38, 226, 232, 240));
            root.setBackground(bg);

            TextView title = new TextView(activity);
            title.setText("☁️ 偵測到雲端與本機資料不同");
            title.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            root.addView(title);

            TextView sub = new TextView(activity);
            sub.setText("為避免誤蓋資料，請選擇要保留哪一份進度（未選的那一份不會立刻消失，雲端仍會保留上一版快照）：");
            sub.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sub.setLineSpacing(dp(activity, 3), 1f);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 6);
            sLp.bottomMargin = dp(activity, 12);
            root.addView(sub, sLp);

            String cloudTime = serverUpdatedAt > 0L
                    ? new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(new Date(serverUpdatedAt))
                    : "未知時間";
            root.addView(buildCompareCard(activity, dark, "☁️ 雲端存檔（v" + serverRev + "・" + cloudTime + "）",
                    "• 🐾 EE 電寶：" + cloudBackup.petName + "（Lv." + cloudBackup.petLevel + "）\n"
                            + "• 🎁 盲盒 " + cloudBackup.unlockedLootCount + " 款｜🏆 徽章 " + cloudBackup.unlockedBadgeCount + " 個\n"
                            + "• 📚 倒數 " + cloudBackup.countdownCount + " 個｜便利貼 " + cloudBackup.noteCount + " 則｜提醒 " + cloudBackup.reminderCount + " 個",
                    dark ? "#60A5FA" : "#2563EB"), marginBottomLp(activity, 10));

            JSONObject localSum = localExport.summaryJson;
            root.addView(buildCompareCard(activity, dark, "📱 這支手機目前的本機資料",
                    "• 🐾 EE 電寶：" + localSum.optString("petName", "EE 電寶") + "（Lv." + localSum.optInt("petLevel", 1) + "）\n"
                            + "• 🎁 盲盒 " + localSum.optInt("unlockedLootCount", 0) + " 款｜🏆 徽章 " + localSum.optInt("unlockedBadgeCount", 0) + " 個\n"
                            + "• 📚 倒數 " + localSum.optInt("countdownCount", 0) + " 個｜便利貼 " + localSum.optInt("noteCount", 0) + " 則｜提醒 " + localSum.optInt("reminderCount", 0) + " 個",
                    dark ? "#34D399" : "#059669"), marginBottomLp(activity, 14));

            final Context appCtx = activity.getApplicationContext();
            final String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
            final String token = BroadcastNoticeManager.getUserToken(appCtx);
            final WeakReference<Activity> actRef = new WeakReference<>(activity);

            Button useCloudBtn = createButton(activity, "☁️ 還原雲端資料（建議）", "#2563EB", "#4F46E5", Color.WHITE);
            useCloudBtn.setOnClickListener(v -> {
                sheet.dismiss();
                Toast.makeText(activity, "☁️ 正在還原雲端資料...", Toast.LENGTH_SHORT).show();
                Thread restoreWorker = new Thread(() -> {
                    try {
                        applyBackupSuppressed(appCtx, cloudBackup);
                        BackupRestoreManager.CloudStateExport restored =
                                BackupRestoreManager.exportLocalStateForCloud(appCtx, canonicalAcct, false);
                        updateSyncMetadata(appCtx, accountId, serverRev, restored.stateHash,
                                "已還原雲端資料（v" + serverRev + "）", usedBytes, quotaBytes, cloudImgNames);
                    } catch (Throwable ignored) {
                    }
                    downloadMissingNoteImagesAsync(appCtx, apiUrl, token.trim(), cloudImgNames, actRef);
                    notifyRestoredUi(actRef, "☁️ 已還原雲端存檔（v" + serverRev + "）");
                    finishCallback(callback, true, "已還原雲端資料");
                }, "hyj-cloud-conflict-restore");
                restoreWorker.setDaemon(true);
                restoreWorker.start();
            });
            root.addView(useCloudBtn, marginBottomLp(activity, 10));

            Button useLocalBtn = createButton(activity, "📱 保留本機資料並上傳覆蓋雲端",
                    dark ? "#1E293B" : "#F1F5F9", dark ? "#1E293B" : "#E2E8F0",
                    Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
            useLocalBtn.setOnClickListener(v -> {
                sheet.dismiss();
                // Mark synced account and preserve known cloud image list so overwritten Drive images are cleaned up
                JSONArray imgArr = new JSONArray();
                if (cloudImgNames != null) {
                    for (String name : cloudImgNames) imgArr.put(name);
                }
                appCtx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE).edit()
                        .putString(KEY_SYNCED_ACCOUNT, accountId)
                        .putLong(KEY_CLOUD_REVISION, serverRev)
                        .putString(KEY_UPLOADED_IMAGES, imgArr.toString())
                        .apply();
                Toast.makeText(activity, "☁️ 正在上傳本機資料至雲端...", Toast.LENGTH_SHORT).show();
                runBackgroundUploadAsync(appCtx, true, true, callback);
            });
            root.addView(useLocalBtn);

            ScrollView scroll = new ScrollView(activity);
            scroll.addView(root);
            BottomSheetDragHelper.applyBottomSystemInsets(root, false);
            sheet.setContentView(scroll);
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
            conflictDialogRef = new WeakReference<>(sheet);
            sheet.show();
        } catch (Throwable ignored) {
            finishCallback(callback, false, "無法顯示衝突選擇視窗");
        }
    }

    private static void notifyRestoredUi(WeakReference<Activity> actRef, String toastMsg) {
        getMainHandler().post(() -> {
            Activity act = actRef.get();
            if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                Toast.makeText(act, toastMsg, Toast.LENGTH_LONG).show();
                if (act instanceof MainActivity) {
                    ((MainActivity) act).onCloudStateRestored();
                } else if (act instanceof StudyHubActivity) {
                    ((StudyHubActivity) act).onCloudStateRestored();
                } else if (act instanceof ReminderActivity) {
                    ((ReminderActivity) act).onCloudStateRestored();
                }
            }
        });
    }

    private static String chooseCanonicalAccount(String serverUid, String localAccountId) {
        String s = BackupRestoreManager.normalizeAccountId(serverUid);
        String l = BackupRestoreManager.normalizeAccountId(localAccountId);
        // Prefer local active account ID first because BackupRestoreManager encrypts with getActiveAccountId
        return !l.isEmpty() ? l : s;
    }

    private static void updateSyncMetadata(Context appCtx, String accountId, long revision,
                                           String stateHash, String statusText,
                                           long noteUsedBytes, long noteQuotaBytes,
                                           Set<String> uploadedImages) {
        SharedPreferences.Editor ed = appCtx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE).edit();
        ed.putString(KEY_SYNCED_ACCOUNT, accountId != null ? accountId : "");
        ed.putLong(KEY_CLOUD_REVISION, Math.max(0L, revision));
        if (stateHash != null) ed.putString(KEY_LAST_STATE_HASH, stateHash);
        ed.putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis());
        if (statusText != null) ed.putString(KEY_LAST_STATUS, statusText);
        ed.putLong(KEY_NOTE_USED_BYTES, Math.max(0L, noteUsedBytes));
        ed.putLong(KEY_NOTE_QUOTA_BYTES, noteQuotaBytes > 0L ? noteQuotaBytes : NOTE_CLOUD_QUOTA_BYTES);
        if (uploadedImages != null) {
            ed.putString(KEY_UPLOADED_IMAGES, encodeStringSet(uploadedImages));
        }
        ed.apply();
    }

    private static void saveStatusOnly(Context appCtx, String statusText) {
        try {
            appCtx.getSharedPreferences(PREFS_CLOUD, Context.MODE_PRIVATE)
                    .edit().putString(KEY_LAST_STATUS, statusText != null ? statusText : "").apply();
        } catch (Throwable ignored) {
        }
    }

    private static Set<String> extractNoteImageNames(JSONArray arr) {
        Set<String> out = new LinkedHashSet<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.optJSONObject(i);
            if (obj == null) continue;
            String name = obj.optString("name", "").trim();
            if (StudyHubStore.isValidNoteImageFileName(name)) {
                out.add(name);
            }
        }
        return out;
    }

    private static Set<String> loadStringSet(SharedPreferences sp, String key) {
        Set<String> out = new LinkedHashSet<>();
        try {
            String raw = sp.getString(key, "");
            if (raw == null || raw.isEmpty()) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "").trim();
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String encodeStringSet(Set<String> set) {
        JSONArray arr = new JSONArray();
        if (set != null) {
            for (String s : set) {
                if (s != null && !s.isEmpty()) arr.put(s);
            }
        }
        return arr.toString();
    }

    private static byte[] readFileBytes(File file) {
        if (file == null || !file.exists()) return null;
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream baos = new ByteArrayOutputStream((int) Math.min(file.length(), 1024 * 1024))) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = fis.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void postToast(WeakReference<Activity> actRef, String msg) {
        getMainHandler().post(() -> {
            Activity act = actRef != null ? actRef.get() : null;
            if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void finishCallback(SyncResultCallback cb, boolean ok, String msg) {
        if (cb == null) return;
        getMainHandler().post(() -> cb.onComplete(ok, msg));
    }

    private static boolean isDarkModeEnabled(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_DARK_MODE, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static LinearLayout buildCompareCard(Context ctx, boolean dark, String header, String body, String accentHex) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#162033" : "#F8FAFC"));
        bg.setCornerRadius(dp(ctx, 14));
        bg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#26334D" : "#E2E8F0"));
        card.setBackground(bg);

        TextView h = new TextView(ctx);
        h.setText(header);
        h.setTextColor(Color.parseColor(accentHex));
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(h);

        TextView b = new TextView(ctx);
        b.setText(body);
        b.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#334155"));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        b.setLineSpacing(dp(ctx, 3), 1f);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(ctx, 6);
        card.addView(b, bLp);
        return card;
    }

    private static Button createButton(Context ctx, String text, String startHex, String endHex, int textColor) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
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

    private static LinearLayout.LayoutParams marginBottomLp(Context ctx, int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, dpVal);
        return lp;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}

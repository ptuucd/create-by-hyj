package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks GitHub Releases (ptuucd/create-by-hyj) for newer APK versions.
 */
public final class UpdateChecker {

    private static final String RELEASES_API_URL =
            "https://api.github.com/repos/ptuucd/create-by-hyj/releases/latest";
    private static final String RELEASES_PAGE_URL =
            "https://github.com/ptuucd/create-by-hyj/releases/latest";
    private static final String PREFS_NAME = "hyj_update_prefs";
    private static final String KEY_LAST_CHECK_MS = "last_check_ms";
    private static final String KEY_SKIPPED_TAG = "skipped_tag";
    private static final long AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L; // 6 hours

    private static final Pattern APK_URL_PATTERN =
            Pattern.compile("https://[^\\s\"'()<>]+\\.apk");

    private UpdateChecker() {
    }

    public static String getCurrentVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (info != null && info.versionName != null) {
                return info.versionName;
            }
        } catch (Throwable ignored) {
        }
        return "1.1.0";
    }

    public interface UpdateStatusCallback {
        void onUpdateAvailability(boolean hasUpdate);
    }

    public static void checkForUpdate(Activity activity, boolean manual) {
        checkForUpdate(activity, manual, null);
    }

    public static void checkForUpdate(Activity activity, boolean manual, UpdateStatusCallback statusCallback) {
        if (activity == null || activity.isFinishing()) return;

        final Context appContext = activity.getApplicationContext();
        final SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        if (!manual) {
            long lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L);
            if (System.currentTimeMillis() - lastCheck < AUTO_CHECK_INTERVAL_MS) {
                return;
            }
        } else {
            Toast.makeText(activity, "正在檢查最新版本...", Toast.LENGTH_SHORT).show();
        }

        final String currentVersion = getCurrentVersionName(appContext);
        final Handler mainHandler = new Handler(Looper.getMainLooper());

        Thread worker = new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(RELEASES_API_URL);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "HYJ-Quiz-Android/" + currentVersion);

                int code = conn.getResponseCode();
                if (code != 200) {
                    if (manual) {
                        mainHandler.post(() -> showToastSafe(activity, "檢查更新失敗（HTTP " + code + "）"));
                    }
                    return;
                }

                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }

                prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply();

                JSONObject json = new JSONObject(sb.toString());
                String tagName = json.optString("tag_name", "").trim();
                String releaseTitle = json.optString("name", tagName).trim();
                String body = json.optString("body", "").trim();
                String htmlUrl = json.optString("html_url", RELEASES_PAGE_URL).trim();

                if (tagName.isEmpty()) {
                    if (manual) {
                        mainHandler.post(() -> showToastSafe(activity, "目前已是最新版本（v" + currentVersion + "）"));
                    }
                    return;
                }

                if (compareVersions(tagName, currentVersion) <= 0) {
                    if (statusCallback != null) {
                        mainHandler.post(() -> statusCallback.onUpdateAvailability(false));
                    }
                    if (manual) {
                        mainHandler.post(() -> showToastSafe(activity, "目前已是最新版本（v" + currentVersion + "）"));
                    }
                    return;
                }

                if (statusCallback != null) {
                    mainHandler.post(() -> statusCallback.onUpdateAvailability(true));
                }

                if (!manual) {
                    String skippedTag = prefs.getString(KEY_SKIPPED_TAG, "");
                    if (tagName.equalsIgnoreCase(skippedTag)) {
                        return;
                    }
                }

                String downloadUrl = resolveApkDownloadUrl(json, tagName, body, htmlUrl);
                String cleanNotes = formatReleaseNotes(body);

                mainHandler.post(() -> showUpdateDialog(
                        activity, prefs, currentVersion, tagName, releaseTitle, cleanNotes, downloadUrl, manual));
            } catch (Throwable e) {
                if (manual) {
                    mainHandler.post(() -> showToastSafe(activity, "無法連線檢查更新，請確認網路狀態"));
                }
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }, "hyj-update-checker");
        worker.setDaemon(true);
        worker.start();
    }

    private static String resolveApkDownloadUrl(JSONObject json, String tagName, String body, String htmlUrl) {
        // 1. Check Release Assets first
        JSONArray assets = json.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null) continue;
                String name = asset.optString("name", "");
                String dlUrl = asset.optString("browser_download_url", "");
                if (name.toLowerCase().endsWith(".apk") && !dlUrl.isEmpty()) {
                    return dlUrl;
                }
            }
        }
        // 2. Check direct .apk link embedded in Release notes
        if (body != null && !body.isEmpty()) {
            Matcher m = APK_URL_PATTERN.matcher(body);
            if (m.find()) {
                return m.group();
            }
        }
        // 3. Fallback to Release HTML page
        return !htmlUrl.isEmpty() ? htmlUrl : RELEASES_PAGE_URL;
    }

    private static String formatReleaseNotes(String body) {
        if (body == null || body.trim().isEmpty()) {
            return "有新的版本可供更新，建議立即下載安裝最新功能與修正！";
        }
        StringBuilder out = new StringBuilder();
        String[] lines = body.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.equals("---") || line.startsWith("👉")) continue;
            if (line.startsWith("## 📲")) continue;
            // Strip simple markdown decorations
            line = line.replace("### ", "")
                    .replace("## ", "")
                    .replace("**", "")
                    .replace("`", "");
            if (!line.isEmpty()) {
                if (out.length() > 0) out.append('\n');
                out.append(line);
            }
            if (out.length() > 500) break;
        }
        return out.length() > 0 ? out.toString() : "有新的版本可供更新！";
    }

    private static void showUpdateDialog(Activity activity,
                                         SharedPreferences prefs,
                                         String currentVersion,
                                         String tagName,
                                         String releaseTitle,
                                         String notes,
                                         String downloadUrl,
                                         boolean manual) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            String displayTag = tagName.startsWith("v") || tagName.startsWith("V") ? tagName : ("v" + tagName);
            String title = "⚡ 發現新版本 " + displayTag;
            String message = "目前版本：v" + currentVersion + "\n最新版本：" + releaseTitle + "\n\n" + notes;

            AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setMessage(message)
                    .setPositiveButton("立即下載更新", (d, which) -> {
                        try {
                            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl));
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            activity.startActivity(intent);
                        } catch (Throwable e) {
                            showToastSafe(activity, "無法開啟下載連結");
                        }
                    })
                    .setNegativeButton("稍後再說", null);

            if (!manual) {
                builder.setNeutralButton("略過此版", (d, which) ->
                        prefs.edit().putString(KEY_SKIPPED_TAG, tagName).apply());
            }

            builder.show();
        } catch (Throwable ignored) {
        }
    }

    private static void showToastSafe(Activity activity, String text) {
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Compares semantic version strings like "v1.2.0" and "1.1.0".
     * Returns > 0 if remote > current, 0 if equal, < 0 if remote < current.
     */
    static int compareVersions(String remote, String current) {
        int[] r = parseVersionParts(remote);
        int[] c = parseVersionParts(current);
        int len = Math.max(r.length, c.length);
        for (int i = 0; i < len; i++) {
            int rv = i < r.length ? r[i] : 0;
            int cv = i < c.length ? c[i] : 0;
            if (rv != cv) {
                return Integer.compare(rv, cv);
            }
        }
        return 0;
    }

    private static int[] parseVersionParts(String version) {
        if (version == null) return new int[]{0};
        String cleaned = version.trim();
        if (cleaned.startsWith("v") || cleaned.startsWith("V")) {
            cleaned = cleaned.substring(1);
        }
        int dash = cleaned.indexOf('-');
        if (dash >= 0) {
            cleaned = cleaned.substring(0, dash);
        }
        String[] rawParts = cleaned.split("\\.");
        int[] nums = new int[rawParts.length];
        for (int i = 0; i < rawParts.length; i++) {
            try {
                nums[i] = Integer.parseInt(rawParts[i].replaceAll("[^0-9]", ""));
            } catch (Throwable ignored) {
                nums[i] = 0;
            }
        }
        return nums;
    }
}

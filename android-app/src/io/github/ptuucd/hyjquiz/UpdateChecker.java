package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks GitHub Releases (ptuucd/create-by-hyj) for newer APK versions and presents
 * a sleek, theme-aware bottom sheet with parsed highlight cards (no raw Markdown walls).
 */
public final class UpdateChecker {

    private static final String RELEASES_API_URL =
            "https://api.github.com/repos/ptuucd/create-by-hyj/releases/latest";
    private static final String RELEASES_PAGE_URL =
            "https://github.com/ptuucd/create-by-hyj/releases/latest";
    private static final String PREFS_NAME = "hyj_update_prefs";
    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";
    private static final String KEY_LAST_CHECK_MS = "last_check_ms";
    private static final String KEY_SKIPPED_TAG = "skipped_tag";
    private static final long AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L; // 6 hours

    private static final Pattern APK_URL_PATTERN =
            Pattern.compile("https://[^\\s\"'()<>]+\\.apk");
    private static final Pattern MD_LINK_PATTERN =
            Pattern.compile("\\[([^\\]]+)\\]\\([^)]+\\)");
    private static final Pattern NUMBERED_ITEM_PATTERN =
            Pattern.compile("^\\d+\\.\\s+(.+)$");
    private static final Pattern BULLET_ITEM_PATTERN =
            Pattern.compile("^[-*•]\\s+(.+)$");

    private static final String[] LIGHT_ICON_BGS = {"#DBEAFE", "#DCFCE7", "#EDE9FE", "#FEF3C7"};
    private static final int[] DARK_ICON_BGS = {
            0x2E3B82F6,
            0x2E10B981,
            0x2E8B5CF6,
            0x2EF59E0B
    };

    private UpdateChecker() {
    }

    static final class ReleaseHighlight {
        final String emoji;
        final String title;
        final StringBuilder desc = new StringBuilder();

        ReleaseHighlight(String emoji, String title) {
            this.emoji = emoji;
            this.title = title;
        }
    }

    public static String getCurrentVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (info != null && info.versionName != null) {
                return info.versionName;
            }
        } catch (Throwable ignored) {
        }
        return "1.3.4";
    }

    public interface UpdateStatusCallback {
        void onUpdateAvailability(boolean hasUpdate);
    }

    public static void checkForUpdate(Activity activity, boolean manual) {
        checkForUpdate(activity, manual, null);
    }

    public static void checkForUpdate(Activity activity, boolean manual, UpdateStatusCallback statusCallback) {
        if (activity == null || activity.isFinishing()) return;

        final WeakReference<Activity> activityRef = new WeakReference<>(activity);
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
                        mainHandler.post(() -> showToastSafe(activityRef.get(), "檢查更新失敗（HTTP " + code + "）"));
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
                        mainHandler.post(() -> showToastSafe(activityRef.get(), "目前已是最新版本（v" + currentVersion + "）"));
                    }
                    return;
                }

                if (compareVersions(tagName, currentVersion) <= 0) {
                    if (statusCallback != null) {
                        mainHandler.post(() -> statusCallback.onUpdateAvailability(false));
                    }
                    if (manual) {
                        mainHandler.post(() -> showToastSafe(activityRef.get(), "目前已是最新版本（v" + currentVersion + "）"));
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
                List<ReleaseHighlight> highlights = parseReleaseHighlights(body);
                String conciseSubtitle = extractReleaseSubtitle(releaseTitle);

                mainHandler.post(() -> {
                    Activity act = activityRef.get();
                    if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                        showUpdateSheet(act, prefs, currentVersion, tagName,
                                conciseSubtitle, highlights, downloadUrl, manual);
                    }
                });
            } catch (Throwable e) {
                if (manual) {
                    mainHandler.post(() -> showToastSafe(activityRef.get(), "無法連線檢查更新，請確認網路狀態"));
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

    static boolean isTrustedDownloadUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            Uri uri = Uri.parse(url.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            String host = uri.getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            return h.equals("github.com")
                    || h.endsWith(".github.com")
                    || h.equals("githubusercontent.com")
                    || h.endsWith(".githubusercontent.com");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String resolveApkDownloadUrl(JSONObject json, String tagName, String body, String htmlUrl) {
        JSONArray assets = json.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null) continue;
                String name = asset.optString("name", "");
                String dlUrl = asset.optString("browser_download_url", "");
                if (name.toLowerCase(Locale.ROOT).endsWith(".apk") && isTrustedDownloadUrl(dlUrl)) {
                    return dlUrl;
                }
            }
        }
        if (body != null && !body.isEmpty()) {
            Matcher m = APK_URL_PATTERN.matcher(body);
            while (m.find()) {
                String candidate = m.group();
                if (isTrustedDownloadUrl(candidate)) {
                    return candidate;
                }
            }
        }
        return isTrustedDownloadUrl(htmlUrl) ? htmlUrl : RELEASES_PAGE_URL;
    }

    /**
     * Extracts clean subtitle from GitHub release titles like
     * "HYJ 刷題 Android App v1.3.1（液態玻璃導覽列＋深色模式與內頁修復）".
     */
    static String extractReleaseSubtitle(String releaseTitle) {
        if (releaseTitle == null || releaseTitle.trim().isEmpty()) {
            return "立即下載最新功能與介面優化";
        }
        String t = releaseTitle.trim();
        int openFull = t.indexOf('（');
        int closeFull = t.lastIndexOf('）');
        if (openFull >= 0 && closeFull > openFull + 1) {
            return t.substring(openFull + 1, closeFull).trim();
        }
        int openHalf = t.indexOf('(');
        int closeHalf = t.lastIndexOf(')');
        if (openHalf >= 0 && closeHalf > openHalf + 1) {
            return t.substring(openHalf + 1, closeHalf).trim();
        }
        t = t.replaceFirst("(?i)^HYJ\\s*刷題\\s*(Android\\s*App\\s*)?v?\\d+(\\.\\d+)*\\s*", "").trim();
        return t.isEmpty() ? "立即下載最新功能與介面優化" : t;
    }

    /**
     * Parses GitHub Release Markdown into clean structured cards, stripping download URLs,
     * blockquotes, and raw Markdown syntax.
     */
    static List<ReleaseHighlight> parseReleaseHighlights(String body) {
        List<ReleaseHighlight> items = new ArrayList<>();
        if (body == null || body.trim().isEmpty()) {
            ReleaseHighlight fallback = new ReleaseHighlight("✨", "全新版本已就緒");
            fallback.desc.append("包含功能強化、介面視覺優化與穩定度修正，建議立即更新。");
            items.add(fallback);
            return items;
        }

        boolean skipSection = false;
        ReleaseHighlight current = null;
        String[] lines = body.split("\\r?\\n");

        for (String raw : lines) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.equals("---")) continue;

            // Section headings
            if (trimmed.startsWith("#")) {
                String headingText = trimmed.replaceFirst("^#+\\s*", "").trim();
                if (headingText.contains("下載") || headingText.contains("安裝")
                        || headingText.contains("📥") || headingText.contains("📲")) {
                    skipSection = true;
                } else {
                    skipSection = false;
                }
                current = null;
                continue;
            }

            if (skipSection) continue;
            // Skip blockquotes, install hints, and raw URLs / APK link lines
            if (trimmed.startsWith(">") || trimmed.startsWith("👉")) continue;
            if (trimmed.contains("http://") || trimmed.contains("https://") || trimmed.contains(".apk")) continue;

            Matcher numMatcher = NUMBERED_ITEM_PATTERN.matcher(trimmed);
            if (numMatcher.matches()) {
                String clean = stripMarkdown(numMatcher.group(1));
                if (!clean.isEmpty()) {
                    String[] split = splitLeadingEmoji(clean);
                    current = new ReleaseHighlight(split[0], split[1]);
                    items.add(current);
                }
                continue;
            }

            Matcher bulletMatcher = BULLET_ITEM_PATTERN.matcher(trimmed);
            if (bulletMatcher.matches()) {
                String clean = stripMarkdown(bulletMatcher.group(1));
                if (clean.isEmpty()) continue;

                boolean isIndented = raw.startsWith("  ") || raw.startsWith("\t");
                if (current != null && (isIndented || !hasLeadingEmoji(clean))) {
                    if (current.desc.length() > 0) {
                        current.desc.append('\n');
                    }
                    current.desc.append(clean);
                } else {
                    String[] split = splitLeadingEmoji(clean);
                    int colon = split[1].indexOf('：');
                    if (colon > 1 && colon < 22) {
                        current = new ReleaseHighlight(split[0], split[1].substring(0, colon).trim());
                        current.desc.append(split[1].substring(colon + 1).trim());
                    } else {
                        current = new ReleaseHighlight(split[0], split[1]);
                    }
                    items.add(current);
                }
                continue;
            }

            // Plain text paragraph line
            String clean = stripMarkdown(trimmed);
            if (!clean.isEmpty()) {
                if (current != null) {
                    if (current.desc.length() > 0) current.desc.append('\n');
                    current.desc.append(clean);
                } else {
                    String[] split = splitLeadingEmoji(clean);
                    current = new ReleaseHighlight(split[0], split[1]);
                    items.add(current);
                }
            }
        }

        if (items.isEmpty()) {
            ReleaseHighlight fallback = new ReleaseHighlight("✨", "全新版本已就緒");
            fallback.desc.append("包含功能強化、介面視覺優化與穩定度修正，建議立即更新。");
            items.add(fallback);
        }
        return items;
    }

    private static String stripMarkdown(String text) {
        if (text == null) return "";
        String cleaned = MD_LINK_PATTERN.matcher(text).replaceAll("$1");
        cleaned = cleaned.replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .trim();
        return cleaned;
    }

    private static boolean hasLeadingEmoji(String text) {
        if (text == null || text.isEmpty()) return false;
        int cp = text.codePointAt(0);
        return isEmojiCodePoint(cp);
    }

    private static String[] splitLeadingEmoji(String text) {
        if (text == null || text.isEmpty()) {
            return new String[]{"✨", ""};
        }
        int cp = text.codePointAt(0);
        if (!isEmojiCodePoint(cp)) {
            return new String[]{"✨", text};
        }
        int idx = Character.charCount(cp);
        // Consume optional variation selector (U+FE0F) or ZWJ sequence
        while (idx < text.length()) {
            int nextCp = text.codePointAt(idx);
            if (nextCp == 0xFE0F || nextCp == 0xFE0E || nextCp == 0x200D) {
                idx += Character.charCount(nextCp);
                if (nextCp == 0x200D && idx < text.length()) {
                    idx += Character.charCount(text.codePointAt(idx));
                }
            } else {
                break;
            }
        }
        String emoji = text.substring(0, idx).trim();
        String rest = text.substring(idx).trim();
        if (rest.isEmpty()) {
            return new String[]{"✨", text};
        }
        return new String[]{emoji, rest};
    }

    private static boolean isEmojiCodePoint(int cp) {
        return (cp >= 0x1F300 && cp <= 0x1FAFF)
                || (cp >= 0x2600 && cp <= 0x27BF)
                || (cp >= 0x2300 && cp <= 0x23FF);
    }

    private static boolean isDarkModeEnabled(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_DARK_MODE, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void showUpdateSheet(Activity activity,
                                        SharedPreferences prefs,
                                        String currentVersion,
                                        String tagName,
                                        String conciseSubtitle,
                                        List<ReleaseHighlight> highlights,
                                        String downloadUrl,
                                        boolean manual) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            final boolean dark = isDarkModeEnabled(activity);
            final Dialog sheet = new Dialog(activity,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            String displayTag = tagName.startsWith("v") || tagName.startsWith("V") ? tagName : ("v" + tagName);
            float corner = dp(activity, 26);

            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable rootBg = new GradientDrawable();
            rootBg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
            rootBg.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
            if (dark) {
                rootBg.setStroke(dp(activity, 1), Color.argb(36, 226, 232, 240));
            }
            root.setBackground(rootBg);

            // Top Branded Hero Banner
            LinearLayout hero = new LinearLayout(activity);
            hero.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable heroBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    dark
                            ? new int[]{Color.parseColor("#0B1120"), Color.parseColor("#162544"), Color.parseColor("#1D366B")}
                            : new int[]{Color.parseColor("#0B132B"), Color.parseColor("#162D66"), Color.parseColor("#1D4ED8")}
            );
            heroBg.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
            hero.setBackground(heroBg);
            hero.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 18));

            // Drag handle
            View handle = new View(activity);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.argb(90, 255, 255, 255));
            hBg.setCornerRadius(dp(activity, 99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(activity, 14);
            hero.addView(handle, hLp);

            LinearLayout heroRow = new LinearLayout(activity);
            heroRow.setOrientation(LinearLayout.HORIZONTAL);
            heroRow.setGravity(Gravity.CENTER_VERTICAL);

            // App logo icon
            ImageView logo = new ImageView(activity);
            try {
                logo.setImageResource(R.drawable.splash_logo);
            } catch (Throwable ignored) {
            }
            LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(activity, 50), dp(activity, 50));
            logoLp.rightMargin = dp(activity, 14);
            heroRow.addView(logo, logoLp);

            LinearLayout titleCol = new LinearLayout(activity);
            titleCol.setOrientation(LinearLayout.VERTICAL);

            TextView mainTitle = new TextView(activity);
            mainTitle.setText("發現新版本");
            mainTitle.setTextColor(Color.WHITE);
            mainTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            mainTitle.setTypeface(Typeface.DEFAULT_BOLD);
            titleCol.addView(mainTitle);

            // Version upgrade pills: [v1.3.0] -> [v1.3.1 最新]
            LinearLayout verRow = new LinearLayout(activity);
            verRow.setOrientation(LinearLayout.HORIZONTAL);
            verRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams vrLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vrLp.topMargin = dp(activity, 6);

            TextView curPill = new TextView(activity);
            curPill.setText("v" + currentVersion);
            curPill.setTextColor(Color.parseColor("#CBD5E1"));
            curPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            curPill.setTypeface(Typeface.DEFAULT_BOLD);
            curPill.setPadding(dp(activity, 8), dp(activity, 3), dp(activity, 8), dp(activity, 3));
            GradientDrawable cpBg = new GradientDrawable();
            cpBg.setColor(Color.argb(32, 255, 255, 255));
            cpBg.setCornerRadius(dp(activity, 999));
            curPill.setBackground(cpBg);
            verRow.addView(curPill);

            TextView arrow = new TextView(activity);
            arrow.setText(" → ");
            arrow.setTextColor(Color.parseColor("#93C5FD"));
            arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            arrow.setTypeface(Typeface.DEFAULT_BOLD);
            verRow.addView(arrow);

            TextView newPill = new TextView(activity);
            newPill.setText("⚡ " + displayTag + " 最新");
            newPill.setTextColor(Color.parseColor("#FEF08A"));
            newPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            newPill.setTypeface(Typeface.DEFAULT_BOLD);
            newPill.setPadding(dp(activity, 9), dp(activity, 3), dp(activity, 9), dp(activity, 3));
            GradientDrawable npBg = new GradientDrawable();
            npBg.setColor(Color.argb(46, 250, 204, 21));
            npBg.setCornerRadius(dp(activity, 999));
            npBg.setStroke(dp(activity, 1), Color.argb(120, 250, 204, 21));
            newPill.setBackground(npBg);
            verRow.addView(newPill);

            titleCol.addView(verRow, vrLp);

            if (conciseSubtitle != null && !conciseSubtitle.isEmpty()) {
                TextView sub = new TextView(activity);
                sub.setText(conciseSubtitle);
                sub.setTextColor(Color.parseColor("#BFDBFE"));
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sLp.topMargin = dp(activity, 6);
                titleCol.addView(sub, sLp);
            }

            heroRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hero.addView(heroRow);
            root.addView(hero);

            // Scrollable Highlight Cards
            ScrollView scroll = new ScrollView(activity);
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 12));

            TextView sectionHeader = new TextView(activity);
            sectionHeader.setText("✨ 本次更新亮點");
            sectionHeader.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
            sectionHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            sectionHeader.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shLp.bottomMargin = dp(activity, 10);
            body.addView(sectionHeader, shLp);

            int idx = 0;
            for (ReleaseHighlight item : highlights) {
                body.addView(createHighlightCard(activity, item, idx, dark));
                idx++;
            }

            // Reassurance note about seamless in-place upgrade
            TextView note = new TextView(activity);
            note.setText("💡 直接覆蓋安裝即可，登入狀態、刷題紀錄與提醒設定都會完整保留。");
            note.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            note.setLineSpacing(dp(activity, 2), 1.0f);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nLp.topMargin = dp(activity, 4);
            nLp.bottomMargin = dp(activity, 4);
            body.addView(note, nLp);

            scroll.addView(body);
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            // Footer Actions
            LinearLayout footer = new LinearLayout(activity);
            footer.setOrientation(LinearLayout.VERTICAL);
            footer.setBackgroundColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
            footer.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 16));
            footer.setElevation(dp(activity, 8));

            LinearLayout btnRow = new LinearLayout(activity);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.CENTER_VERTICAL);

            Button laterBtn = new Button(activity);
            laterBtn.setText("稍後再說");
            laterBtn.setAllCaps(false);
            laterBtn.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
            laterBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            laterBtn.setTypeface(Typeface.DEFAULT_BOLD);
            laterBtn.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 12));
            laterBtn.setMinHeight(0);
            laterBtn.setMinimumHeight(0);
            laterBtn.setStateListAnimator(null);
            GradientDrawable lBg = new GradientDrawable();
            lBg.setColor(dark ? Color.parseColor("#1E293B") : Color.parseColor("#F1F5F9"));
            lBg.setCornerRadius(dp(activity, 999));
            if (dark) {
                lBg.setStroke(dp(activity, 1), Color.argb(30, 255, 255, 255));
            }
            laterBtn.setBackground(lBg);
            laterBtn.setOnClickListener(v -> sheet.dismiss());
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.rightMargin = dp(activity, 10);
            btnRow.addView(laterBtn, lLp);

            Button downloadBtn = new Button(activity);
            downloadBtn.setText("⬇ 立即下載更新");
            downloadBtn.setAllCaps(false);
            downloadBtn.setTextColor(Color.WHITE);
            downloadBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            downloadBtn.setTypeface(Typeface.DEFAULT_BOLD);
            downloadBtn.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 12));
            downloadBtn.setMinHeight(0);
            downloadBtn.setMinimumHeight(0);
            downloadBtn.setStateListAnimator(null);
            GradientDrawable dBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
            );
            dBg.setCornerRadius(dp(activity, 999));
            downloadBtn.setBackground(dBg);
            downloadBtn.setOnClickListener(v -> {
                sheet.dismiss();
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl));
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(intent);
                } catch (Throwable e) {
                    showToastSafe(activity, "無法開啟下載連結");
                }
            });
            btnRow.addView(downloadBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            footer.addView(btnRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (!manual) {
                TextView skipLink = new TextView(activity);
                skipLink.setText("略過 " + displayTag + " 更新通知");
                skipLink.setTextColor(Color.parseColor(dark ? "#64748B" : "#94A3B8"));
                skipLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                skipLink.setGravity(Gravity.CENTER);
                skipLink.setPadding(dp(activity, 8), dp(activity, 10), dp(activity, 8), dp(activity, 2));
                skipLink.setOnClickListener(v -> {
                    prefs.edit().putString(KEY_SKIPPED_TAG, tagName).apply();
                    sheet.dismiss();
                });
                footer.addView(skipLink, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            root.addView(footer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            sheet.setContentView(root);
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                int maxHeight = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.78f);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight);
            }
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    private static LinearLayout createHighlightCard(Context ctx, ReleaseHighlight item, int index, boolean dark) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.TOP);
        card.setPadding(dp(ctx, 12), dp(ctx, 11), dp(ctx, 12), dp(ctx, 11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#1A243C" : "#F8FAFC"));
        bg.setCornerRadius(dp(ctx, 14));
        bg.setStroke(dp(ctx, 1), dark ? Color.argb(26, 255, 255, 255) : Color.parseColor("#E2E8F0"));
        card.setBackground(bg);

        TextView icon = new TextView(ctx);
        icon.setText(item.emoji);
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable iBg = new GradientDrawable();
        iBg.setColor(dark
                ? DARK_ICON_BGS[index % DARK_ICON_BGS.length]
                : Color.parseColor(LIGHT_ICON_BGS[index % LIGHT_ICON_BGS.length]));
        iBg.setCornerRadius(dp(ctx, 11));
        icon.setBackground(iBg);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38));
        iLp.rightMargin = dp(ctx, 12);
        card.addView(icon, iLp);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(ctx);
        titleView.setText(item.title);
        titleView.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(titleView);

        String descText = item.desc.toString().trim();
        if (!descText.isEmpty()) {
            TextView descView = new TextView(ctx);
            descView.setText(descText);
            descView.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#475569"));
            descView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            descView.setLineSpacing(dp(ctx, 2), 1.0f);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.topMargin = dp(ctx, 3);
            col.addView(descView, dLp);
        }

        card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(ctx, 8);
        card.setLayoutParams(cLp);
        return card;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    private static void showToastSafe(Activity activity, String text) {
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Compares semantic version strings like "v1.3.2" and "1.3.1".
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

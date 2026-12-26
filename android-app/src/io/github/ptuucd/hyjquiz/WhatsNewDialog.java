package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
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

/**
 * Displays a polished Welcome / What's New bottom sheet on first install or after upgrading
 * to a newer versionCode, explaining what's new and what exclusive features the App provides.
 */
public final class WhatsNewDialog {

    private static final String PREFS_META = "hyj_app_meta_prefs";
    private static final String KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code";

    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";

    private static final String[][] UPDATE_NOTES_V120 = {
            {"🤖", "#DBEAFE", "考程＆課表 AI 提示詞一鍵複製＋Excel(.xlsx)／表格智慧匯入",
                    "一鍵複製專屬 AI 提示詞讓 ChatGPT／Gemini 把課表或考程圖轉成 Excel (.xlsx) 或 CSV 直接匯入；並新增「今日／上課中／下堂課」高亮與 1080×1920 高畫質課表鎖屏桌布匯出！"},
            {"🐾", "#EDE9FE", "EE 電寶突破開放 Lv.11～Lv.15 全新 5 階＋15 階圖鑑故事＆基地合照",
                    "全新 5 大超凡進化階段（含 5 款星域動態背景與 6 款專屬光輪／冠冕裝備）、完整 15 階背景故事圖鑑、時段／段考情境語錄，還可一鍵拍攝分享秘密基地紀念合照！"},
            {"🗂️", "#DCFCE7", "便利貼＆重點圖庫搜尋篩選＋批次整理與總複習圖卡匯出",
                    "雙雙加入科目／置頂／附圖篩選、即時搜尋與長按多選批次管理（批次改科目、換底色、刪除），一鍵合成多則「考前總複習圖卡」與「重點拼圖卡」，並徹底收尾全站深色模式與彈窗底部留白。"}
    };

    private static final String[][] APP_EXCLUSIVE_FEATURES = {
            {"⚡", "#FEF3C7", "高畫質動態桌面小工具＋15 階 EE 電寶互動遊樂場",
                    "手機桌面即時顯示段考倒數、今日考運金句與會動的高畫質專屬 EE 電寶，整合寫題浮窗陪伴、每週魔王討伐戰、補給小舖、秘密基地裝潢、15 階進化圖鑑與盲盒造型。"},
            {"✍️", "#DBEAFE", "懸浮手寫算式板＆一鍵分享／存錯題圖庫",
                    "題目上直接拉出半透明手寫草稿紙（含螢光筆、卡諾圖圈選框、橡皮擦與方格紙），寫完一鍵分享問同學或存進錯題圖庫。"},
            {"🔒", "#DCFCE7", "帳號專屬加密備份還原＋未按「已完成」重複提醒",
                    "寵物養成、遊樂場收藏、盲盒圖鑑與學習紀錄全面支援帳號綁定 AES-256 加密備份；自訂提醒在未按「✓ 已完成」前依間隔持續再提醒。"},
            {"📲", "#EDE9FE", "內建版本自動檢查與一鍵更新",
                    "發佈新版本時自動提醒，App 內直接顯示進度條下載並喚起安裝，不用每次重新找載點。"}
    };

    private WhatsNewDialog() {
    }

    private static boolean isDarkModeEnabled(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_DARK_MODE, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    public static long getCurrentVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (info != null) {
                if (Build.VERSION.SDK_INT >= 28) {
                    return Api28VersionHelper.getLongVersionCode(info);
                }
                return info.versionCode;
            }
        } catch (Throwable ignored) {
        }
        return 36L;
    }

    public static void showIfNeeded(Activity activity, Runnable onOpenReminders) {
        showIfNeeded(activity, onOpenReminders, null);
    }

    public static void showIfNeeded(Activity activity, Runnable onOpenReminders, Runnable onClosed) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            SharedPreferences prefs = activity.getSharedPreferences(PREFS_META, Context.MODE_PRIVATE);
            long currentCode = getCurrentVersionCode(activity);
            long lastSeenCode = prefs.getLong(KEY_LAST_SEEN_VERSION_CODE, 0L);
            if (lastSeenCode >= currentCode) {
                if (onClosed != null) onClosed.run();
                return;
            }

            boolean isUpgrade = lastSeenCode > 0L || detectPriorVersionInstall(activity);
            prefs.edit().putLong(KEY_LAST_SEEN_VERSION_CODE, currentCode).apply();
            showSheet(activity, isUpgrade, onOpenReminders, onClosed);
        } catch (Throwable ignored) {
            if (onClosed != null) onClosed.run();
        }
    }

    public static void showManual(Activity activity, Runnable onOpenReminders) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            showSheet(activity, true, onOpenReminders, null);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Detects upgrades from v1.1.0 / v1.1.1 before hyj_app_meta_prefs existed.
     */
    private static boolean detectPriorVersionInstall(Context context) {
        try {
            SharedPreferences upd = context.getSharedPreferences("hyj_update_prefs", Context.MODE_PRIVATE);
            if (upd.getLong("last_check_ms", 0L) > 0L) return true;
            SharedPreferences rem = context.getSharedPreferences("hyj_reminders_prefs", Context.MODE_PRIVATE);
            if (rem.contains("reminder_items_json") || rem.contains("reminder_next_id")) return true;
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void showSheet(Activity activity, boolean isUpgrade,
                                  Runnable onOpenReminders, Runnable onClosed) {
        final boolean dark = isDarkModeEnabled(activity);
        final Dialog sheet = new Dialog(activity,
                dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

        String versionName = UpdateChecker.getCurrentVersionName(activity);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
        float r = dp(activity, 24);
        rootBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        if (dark) {
            rootBg.setStroke(dp(activity, 1), Color.argb(36, 226, 232, 240));
        }
        root.setBackground(rootBg);

        // Top Hero Banner inside Sheet
        LinearLayout hero = new LinearLayout(activity);
        hero.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                dark
                        ? new int[]{Color.parseColor("#0B1120"), Color.parseColor("#182C58")}
                        : new int[]{Color.parseColor("#0B132B"), Color.parseColor("#1D3B8B")}
        );
        heroBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        hero.setBackground(heroBg);
        hero.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 18));

        // Drag Handle
        View handle = new View(activity);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor("#4DFFFFFF"));
        hBg.setCornerRadius(dp(activity, 99));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(activity, 14);
        hero.addView(handle, hLp);

        LinearLayout heroRow = new LinearLayout(activity);
        heroRow.setOrientation(LinearLayout.HORIZONTAL);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView logo = new ImageView(activity);
        try {
            logo.setImageResource(R.drawable.splash_logo);
        } catch (Throwable ignored) {
        }
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(activity, 52), dp(activity, 52));
        logoLp.rightMargin = dp(activity, 14);
        heroRow.addView(logo, logoLp);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView pill = new TextView(activity);
        pill.setText(isUpgrade ? ("🎉 已更新至 v" + versionName) : ("⚡ HYJ 刷題 App v" + versionName));
        pill.setTextColor(Color.parseColor("#FEF08A"));
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setPadding(dp(activity, 9), dp(activity, 3), dp(activity, 9), dp(activity, 3));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor("#26FACC15"));
        pillBg.setCornerRadius(dp(activity, 999));
        pillBg.setStroke(dp(activity, 1), Color.parseColor("#66FACC15"));
        pill.setBackground(pillBg);
        titleCol.addView(pill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView mainTitle = new TextView(activity);
        mainTitle.setText(isUpgrade ? "看看這次新版本多了什麼！" : "歡迎使用 HYJ 刷題專屬 App！");
        mainTitle.setTextColor(Color.WHITE);
        mainTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        mainTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams mtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mtLp.topMargin = dp(activity, 6);
        titleCol.addView(mainTitle, mtLp);

        TextView subTitle = new TextView(activity);
        subTitle.setText(isUpgrade
                ? "以下為 v" + versionName + " 更新內容與 App 版專屬強化功能"
                : "相較於網頁版，App 版額外提供以下專屬功能");
        subTitle.setTextColor(Color.parseColor("#BFDBFE"));
        subTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(activity, 2);
        titleCol.addView(subTitle, stLp);

        heroRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(heroRow);
        root.addView(hero);

        // Scrollable Feature List
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 12));

        if (isUpgrade) {
            body.addView(createGroupHeader(activity, "✨ v" + versionName + " 本次更新亮點", dark));
            for (String[] row : UPDATE_NOTES_V120) {
                body.addView(createFeatureCard(activity, row[0], row[1], row[2], row[3], dark));
            }
            TextView secondHeader = createGroupHeader(activity, "📱 App 版專屬強化特色", dark);
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shLp.topMargin = dp(activity, 8);
            shLp.bottomMargin = dp(activity, 8);
            body.addView(secondHeader, shLp);
            for (String[] row : APP_EXCLUSIVE_FEATURES) {
                body.addView(createFeatureCard(activity, row[0], row[1], row[2], row[3], dark));
            }
        } else {
            body.addView(createGroupHeader(activity, "📱 App 版比網頁版多了什麼？", dark));
            for (String[] row : APP_EXCLUSIVE_FEATURES) {
                body.addView(createFeatureCard(activity, row[0], row[1], row[2], row[3], dark));
            }
            TextView secondHeader = createGroupHeader(activity, "✨ v" + versionName + " 最新機能", dark);
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shLp.topMargin = dp(activity, 8);
            shLp.bottomMargin = dp(activity, 8);
            body.addView(secondHeader, shLp);
            for (String[] row : UPDATE_NOTES_V120) {
                body.addView(createFeatureCard(activity, row[0], row[1], row[2], row[3], dark));
            }
        }

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Footer Buttons
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setBackgroundColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
        footer.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 16));
        footer.setElevation(dp(activity, 8));

        final boolean[] jumpedToReminders = {false};
        if (onOpenReminders != null) {
            Button remBtn = new Button(activity);
            remBtn.setText("⏰ 設定提醒");
            remBtn.setAllCaps(false);
            remBtn.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            remBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            remBtn.setTypeface(Typeface.DEFAULT_BOLD);
            remBtn.setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 12));
            remBtn.setMinHeight(0);
            remBtn.setMinimumHeight(0);
            remBtn.setStateListAnimator(null);
            GradientDrawable rBg = new GradientDrawable();
            rBg.setColor(dark ? Color.argb(42, 59, 130, 246) : Color.parseColor("#EFF6FF"));
            rBg.setCornerRadius(dp(activity, 999));
            rBg.setStroke(dp(activity, 1), dark ? Color.argb(80, 96, 165, 250) : Color.parseColor("#BFDBFE"));
            remBtn.setBackground(rBg);
            remBtn.setOnClickListener(v -> {
                jumpedToReminders[0] = true;
                sheet.dismiss();
                onOpenReminders.run();
            });
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.rightMargin = dp(activity, 10);
            footer.addView(remBtn, rLp);
        }

        Button startBtn = new Button(activity);
        startBtn.setText("立即開始使用");
        startBtn.setAllCaps(false);
        startBtn.setTextColor(Color.WHITE);
        startBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        startBtn.setTypeface(Typeface.DEFAULT_BOLD);
        startBtn.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 12));
        startBtn.setMinHeight(0);
        startBtn.setMinimumHeight(0);
        startBtn.setStateListAnimator(null);
        GradientDrawable sBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
        );
        sBg.setCornerRadius(dp(activity, 999));
        startBtn.setBackground(sBg);
        startBtn.setOnClickListener(v -> sheet.dismiss());
        footer.addView(startBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final android.app.Application app = activity.getApplication();
        final android.app.Application.ActivityLifecycleCallbacks[] lcRef = {null};
        if (app != null) {
            lcRef[0] = new android.app.Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity a, android.os.Bundle b) {}
                @Override public void onActivityStarted(Activity a) {}
                @Override public void onActivityResumed(Activity a) {}
                @Override public void onActivityPaused(Activity a) {}
                @Override public void onActivityStopped(Activity a) {}
                @Override public void onActivitySaveInstanceState(Activity a, android.os.Bundle b) {}
                @Override public void onActivityDestroyed(Activity a) {
                    if (a == activity) {
                        try {
                            if (sheet.isShowing()) sheet.dismiss();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            };
            app.registerActivityLifecycleCallbacks(lcRef[0]);
        }

        sheet.setOnDismissListener(d -> {
            if (app != null && lcRef[0] != null) {
                try {
                    app.unregisterActivityLifecycleCallbacks(lcRef[0]);
                } catch (Throwable ignored) {
                }
                lcRef[0] = null;
            }
            if (onClosed != null && !jumpedToReminders[0]) {
                onClosed.run();
            }
        });

        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, root, true));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int maxHeight = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.84f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight);
        }
        sheet.show();
    }

    private static TextView createGroupHeader(Context ctx, String text, boolean dark) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static LinearLayout createFeatureCard(Context ctx, String emoji, String iconBgHex,
                                                  String titleText, String descText, boolean dark) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(ctx, 12), dp(ctx, 11), dp(ctx, 12), dp(ctx, 11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#1A243C" : "#F8FAFC"));
        bg.setCornerRadius(dp(ctx, 14));
        bg.setStroke(dp(ctx, 1), dark ? Color.argb(26, 255, 255, 255) : Color.parseColor("#E2E8F0"));
        card.setBackground(bg);

        TextView icon = new TextView(ctx);
        icon.setText(emoji);
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable iBg = new GradientDrawable();
        iBg.setColor(dark ? Color.argb(46, 96, 165, 250) : Color.parseColor(iconBgHex));
        iBg.setCornerRadius(dp(ctx, 12));
        icon.setBackground(iBg);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40));
        iLp.rightMargin = dp(ctx, 12);
        card.addView(icon, iLp);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(ctx);
        t.setText(titleText);
        t.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t);

        TextView d = new TextView(ctx);
        d.setText(descText);
        d.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#475569"));
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        d.setLineSpacing(dp(ctx, 2), 1.0f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(ctx, 2);
        col.addView(d, dLp);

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

    private static final class Api28VersionHelper {
        static long getLongVersionCode(PackageInfo info) {
            return info.getLongVersionCode();
        }
    }
}

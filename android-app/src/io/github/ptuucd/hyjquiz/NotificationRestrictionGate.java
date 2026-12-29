package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Dialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;

/**
 * Mandatory Notification & Background/Battery Restriction Gate (Option 1B).
 *
 * <p>Checks three real Android OS states on launch and resume:
 * 1. System notification permission & broadcast channel enabled
 * 2. App is NOT background-restricted (ActivityManager.isBackgroundRestricted on API 28+)
 * 3. App is exempted from battery optimization ("無限制 / Unrestricted" via PowerManager)
 *
 * <p>Blocks continuing into the app with a non-dismissible checklist bottom sheet until both
 * notifications and unrestricted background battery are granted, then automatically unlocks
 * upon returning from system settings.
 */
public final class NotificationRestrictionGate {

    public static final int REQ_CODE_POST_NOTIFICATIONS = 9401;

    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";
    private static final String PREFS_GATE = "hyj_perm_gate_prefs";
    private static final String KEY_RUNTIME_NOTIF_ASKED = "runtime_notif_asked_v1";

    private static WeakReference<Dialog> activeDialogRef = new WeakReference<>(null);
    private static WeakReference<Activity> activeActivityRef = new WeakReference<>(null);
    private static volatile String activeStatusSig = "";
    private static final java.util.concurrent.atomic.AtomicBoolean LIVE_PROBE_IN_FLIGHT =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private NotificationRestrictionGate() {
    }

    public static final class GateStatus {
        public final boolean notificationsEnabled;
        public final boolean broadcastChannelBlocked;
        public final boolean backgroundRestricted;
        public final boolean ignoringBatteryOptimizations;
        public final BackgroundHealthMonitor.HealthState bgHealth;

        public GateStatus(boolean notificationsEnabled,
                          boolean broadcastChannelBlocked,
                          boolean backgroundRestricted,
                          boolean ignoringBatteryOptimizations,
                          BackgroundHealthMonitor.HealthState bgHealth) {
            this.notificationsEnabled = notificationsEnabled;
            this.broadcastChannelBlocked = broadcastChannelBlocked;
            this.backgroundRestricted = backgroundRestricted;
            this.ignoringBatteryOptimizations = ignoringBatteryOptimizations;
            this.bgHealth = bgHealth != null
                    ? bgHealth
                    : new BackgroundHealthMonitor.HealthState(false, false, false, BackgroundHealthMonitor.CODE_NONE, "", false);
        }

        public boolean isNotificationReady() {
            return notificationsEnabled && !broadcastChannelBlocked;
        }

        public boolean isBackgroundReady() {
            return !backgroundRestricted && ignoringBatteryOptimizations;
        }

        public boolean isBackgroundChannelHealthy() {
            return bgHealth == null || bgHealth.isBackgroundChannelHealthy();
        }

        public boolean isAllReady() {
            return isNotificationReady() && isBackgroundReady() && isBackgroundChannelHealthy();
        }

        String buildSignature(boolean dark) {
            String code = bgHealth != null ? bgHealth.blockCode : "";
            return notificationsEnabled + "|" + broadcastChannelBlocked + "|" + backgroundRestricted
                    + "|" + ignoringBatteryOptimizations + "|" + code + "|" + dark;
        }
    }

    public static GateStatus checkStatus(Context ctx) {
        if (ctx == null) {
            return new GateStatus(true, false, false, true, null);
        }
        Context appCtx = ctx.getApplicationContext();
        boolean notifOk = BroadcastNoticeManager.hasNotificationPermission(appCtx);
        boolean channelBlocked = false;
        if (notifOk && Build.VERSION.SDK_INT >= 26) {
            channelBlocked = Api26ChannelCheckHelper.isChannelMuted(appCtx, BroadcastNoticeManager.CHANNEL_ID);
        }
        boolean bgRestricted = (Build.VERSION.SDK_INT >= 28) && Api28BgHelper.isBackgroundRestricted(appCtx);
        boolean ignoringOpt = isIgnoringBatteryOptimizations(appCtx);
        BackgroundHealthMonitor.HealthState health = BackgroundHealthMonitor.checkHealth(appCtx);
        return new GateStatus(notifOk, channelBlocked, bgRestricted, ignoringOpt, health);
    }

    public static boolean isIgnoringBatteryOptimizations(Context ctx) {
        if (ctx == null) return true;
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm == null) return true;
            return pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * Checks live notification + background/battery restriction + empirical background connectivity status.
     * - If Force Update is active, yields to Force Update.
     * - If all permissions and background channel health are ready, automatically dismisses any active gate dialog and restarts push/reminders.
     * - Otherwise displays (or refreshes) the non-dismissible permission gate dialog.
     * Returns true if the gate is currently blocking the activity.
     */
    public static boolean enforceIfNeeded(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        BackgroundHealthMonitor.init(activity);
        if (UpdateChecker.isForceUpdateShowing()) {
            dismissActiveDialogQuietly();
            return false;
        }

        GateStatus status = checkStatus(activity);
        if (status.isAllReady()) {
            Dialog existing = activeDialogRef.get();
            if (existing != null && existing.isShowing()) {
                dismissActiveDialogQuietly();
                Context appCtx = activity.getApplicationContext();
                BroadcastPushService.startIfAllowed(appCtx);
                ReminderManager.rescheduleAll(appCtx);
                CountdownAlertManager.rescheduleAll(appCtx);
                Toast.makeText(activity, "✅ 通知與背景連線皆已就緒，可正常接收所有廣播與提醒！", Toast.LENGTH_SHORT).show();
            }
            return false;
        }

        // Refresh or show the non-dismissible gate sheet
        showOrRefreshGateSheet(activity, status);
        return true;
    }

    static void dismissActiveDialogQuietly() {
        Dialog d = activeDialogRef.get();
        activeDialogRef = new WeakReference<>(null);
        activeActivityRef = new WeakReference<>(null);
        activeStatusSig = "";
        if (d != null && d.isShowing()) {
            try {
                d.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isDarkModeEnabled(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_DARK_MODE, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void showOrRefreshGateSheet(Activity activity, GateStatus status) {
        try {
            final boolean dark = isDarkModeEnabled(activity);
            final String nextSig = status.buildSignature(dark);
            Dialog existing = activeDialogRef.get();
            Activity existingAct = activeActivityRef.get();
            if (existing != null && existing.isShowing() && existingAct == activity
                    && nextSig.equals(activeStatusSig)) {
                return; // Avoid dialog recreate flicker or disrupting in-flight live probe
            }
            dismissActiveDialogQuietly();

            final Dialog sheet = new Dialog(activity,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
            sheet.setCancelable(false);
            sheet.setCanceledOnTouchOutside(false);
            sheet.setOnKeyListener((d, keyCode, event) -> keyCode == KeyEvent.KEYCODE_BACK);

            float corner = dp(activity, 26);
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable rootBg = new GradientDrawable();
            rootBg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
            rootBg.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
            if (dark) {
                rootBg.setStroke(dp(activity, 1), Color.argb(38, 226, 232, 240));
            }
            root.setBackground(rootBg);

            // Top Branded Hero Header
            LinearLayout hero = new LinearLayout(activity);
            hero.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable heroBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    dark
                            ? new int[]{Color.parseColor("#0B1120"), Color.parseColor("#1E1B4B"), Color.parseColor("#312E81")}
                            : new int[]{Color.parseColor("#0F172A"), Color.parseColor("#1E3A8A"), Color.parseColor("#2563EB")}
            );
            heroBg.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
            hero.setBackground(heroBg);
            hero.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 18));

            TextView badge = new TextView(activity);
            badge.setText("🛡️ 必要權限保護");
            badge.setTextColor(Color.parseColor("#FEF08A"));
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setPadding(dp(activity, 10), dp(activity, 3), dp(activity, 10), dp(activity, 3));
            GradientDrawable bBg = new GradientDrawable();
            bBg.setColor(Color.argb(46, 250, 204, 21));
            bBg.setCornerRadius(dp(activity, 999));
            bBg.setStroke(dp(activity, 1), Color.argb(130, 250, 204, 21));
            badge.setBackground(bBg);
            hero.addView(badge, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            final boolean bgChannelHealthy = status.isBackgroundChannelHealthy();
            final boolean onlyBgChannelIssue = status.isNotificationReady() && status.isBackgroundReady() && !bgChannelHealthy;

            TextView title = new TextView(activity);
            title.setText(onlyBgChannelIssue ? "偵測到手機底層封鎖背景連線" : "請先開啟通知與解除背景限制");
            title.setTextColor(Color.WHITE);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = dp(activity, 8);
            hero.addView(title, tLp);

            TextView sub = new TextView(activity);
            sub.setText(onlyBgChannelIssue
                    ? "雖然一般設定已開啟，但實測發現背景執行或背景網路不通；請依下方指引解除手機底層限制後點擊實測。"
                    : "為了確保你能準時收到即時廣播、段考倒數與刷題提醒，需完成以下系統設定後才能繼續使用。");
            sub.setTextColor(Color.parseColor("#CBD5E1"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sub.setLineSpacing(dp(activity, 2), 1.0f);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 5);
            hero.addView(sub, sLp);
            root.addView(hero);

            // Body Checklist
            ScrollView scroll = new ScrollView(activity);
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 12));

            // Card 1: Notification Permission + Broadcast Channel
            boolean notifReady = status.isNotificationReady();
            String notifDesc = notifReady
                    ? "已允許接收即時廣播與刷題提醒通知。"
                    : (status.broadcastChannelBlocked
                    ? "「即時廣播」通知頻道已被關閉，請開啟頻道通知才能收到公告。"
                    : "系統通知權限目前為關閉狀態，請開啟「允許通知」。");
            body.addView(buildCheckCard(
                    activity, dark,
                    "🔔 1. 系統通知權限",
                    notifDesc,
                    notifReady,
                    "🔔 前往開啟通知權限",
                    v -> openNotificationPermissionFlow(activity, status.broadcastChannelBlocked)
            ));

            // Card 2: Unrestricted Background / Battery
            boolean bgReady = status.isBackgroundReady();
            String bgDesc;
            if (bgReady) {
                bgDesc = "電池與背景執行已設為「無限制」，不會被系統休眠攔截通知。";
            } else if (status.backgroundRestricted) {
                bgDesc = "App 目前被設為「背景受限制」，會導致無法收到通知！請在系統頁點「電池」→ 改選「無限制」。";
            } else {
                bgDesc = "App 目前受系統省電限制，背景連線可能被中止；請點下方按鈕設為「無限制」。";
            }
            LinearLayout bgCard = buildCheckCard(
                    activity, dark,
                    "🔋 2. 解除電池／背景限制（無限制）",
                    bgDesc,
                    bgReady,
                    status.backgroundRestricted ? "⚙️ 開啟電池設定（改為無限制）" : "⚡ 一鍵設為無限制",
                    v -> openBatteryUnrestrictedFlow(activity, status.backgroundRestricted)
            );
            if (!bgReady && !status.backgroundRestricted) {
                TextView manualBgLink = new TextView(activity);
                manualBgLink.setText("若按一鍵無反應，點此手動開 App 資訊 → 電池 → 無限制");
                manualBgLink.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#2563EB"));
                manualBgLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                manualBgLink.setPadding(0, dp(activity, 8), 0, dp(activity, 2));
                manualBgLink.setOnClickListener(v -> openAppDetailsSettings(activity));
                bgCard.addView(manualBgLink);
            }
            body.addView(bgCard);

            // Card 3: Empirical Background Connectivity & OEM Bottom-Layer Lock Detection
            if (!bgChannelHealthy) {
                final BackgroundHealthMonitor.HealthState bh = status.bgHealth;
                final BackgroundHealthMonitor.OemProfile oem = BackgroundHealthMonitor.getCurrentDeviceOemProfile();
                String channelDesc = (bh.blockDetail != null && !bh.blockDetail.isEmpty())
                        ? bh.blockDetail
                        : "實測背景推播或背景連網不通，部分手機會從底層鎖住背景執行或背景網路。";
                String oemActionLabel = bh.dataSaverBlocked
                        ? "📶 開啟不受數據用量限制設定"
                        : "🛠️ 開啟底層背景／自啟動設定";
                LinearLayout probeCard = buildCheckCard(
                        activity, dark,
                        "📡 3. 背景實測連通與底層防封鎖",
                        channelDesc,
                        false,
                        oemActionLabel,
                        v -> BackgroundHealthMonitor.openOemBackgroundSettings(activity, bh.dataSaverBlocked)
                );

                // Brand-specific guide box
                LinearLayout guideBox = new LinearLayout(activity);
                guideBox.setOrientation(LinearLayout.VERTICAL);
                guideBox.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
                GradientDrawable gBg = new GradientDrawable();
                gBg.setColor(dark ? Color.argb(90, 15, 23, 42) : Color.parseColor("#FFFFFF"));
                gBg.setStroke(dp(activity, 1), dark ? Color.argb(70, 148, 163, 184) : Color.parseColor("#E2E8F0"));
                gBg.setCornerRadius(dp(activity, 12));
                guideBox.setBackground(gBg);

                TextView brandHeader = new TextView(activity);
                brandHeader.setText("📱 裝置建議設定：" + oem.displayName);
                brandHeader.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#92400E"));
                brandHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                brandHeader.setTypeface(Typeface.DEFAULT_BOLD);
                guideBox.addView(brandHeader);

                TextView stepsTv = new TextView(activity);
                stepsTv.setText(oem.guideSteps);
                stepsTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#334155"));
                stepsTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                stepsTv.setLineSpacing(dp(activity, 2), 1.0f);
                LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                stLp.topMargin = dp(activity, 4);
                guideBox.addView(stepsTv, stLp);

                LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                gLp.topMargin = dp(activity, 10);
                probeCard.addView(guideBox, gLp);

                TextView manualAppInfoLink = new TextView(activity);
                manualAppInfoLink.setText("若按鈕跳轉頁面不符，點此開啟「App 資訊」檢查電池與背景數據");
                manualAppInfoLink.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#2563EB"));
                manualAppInfoLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                manualAppInfoLink.setPadding(0, dp(activity, 8), 0, dp(activity, 2));
                manualAppInfoLink.setOnClickListener(v -> {
                    BackgroundHealthMonitor.markOemSettingsOpened(activity);
                    openAppDetailsSettings(activity);
                });
                probeCard.addView(manualAppInfoLink);

                body.addView(probeCard);
            }

            scroll.addView(body);
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            // Footer utility row
            LinearLayout footer = new LinearLayout(activity);
            footer.setOrientation(LinearLayout.VERTICAL);
            footer.setBackgroundColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
            footer.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 16));
            footer.setElevation(dp(activity, 8));

            final String defaultFooterLabel = onlyBgChannelIssue
                    ? "🧪 立即實測背景連線並驗證"
                    : "🔄 我已設定完成，重新檢查";
            Button recheckBtn = new Button(activity);
            recheckBtn.setText(defaultFooterLabel);
            recheckBtn.setAllCaps(false);
            recheckBtn.setTextColor(Color.WHITE);
            recheckBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            recheckBtn.setTypeface(Typeface.DEFAULT_BOLD);
            recheckBtn.setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 12));
            recheckBtn.setMinHeight(0);
            recheckBtn.setMinimumHeight(0);
            recheckBtn.setStateListAnimator(null);
            GradientDrawable rBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
            );
            rBg.setCornerRadius(dp(activity, 999));
            recheckBtn.setBackground(rBg);
            recheckBtn.setOnClickListener(v -> {
                if (onlyBgChannelIssue) {
                    if (!LIVE_PROBE_IN_FLIGHT.compareAndSet(false, true)) return;
                    recheckBtn.setEnabled(false);
                    recheckBtn.setText("⏳ 正在實測背景推播與網路連線…");
                    BackgroundHealthMonitor.runLiveProbeAsync(activity, result -> {
                        LIVE_PROBE_IN_FLIGHT.set(false);
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        recheckBtn.setEnabled(true);
                        recheckBtn.setText(defaultFooterLabel);
                        if (result.passed) {
                            boolean stillBlocked = enforceIfNeeded(activity);
                            if (!stillBlocked) {
                                Toast.makeText(activity, result.message + "\n系統將持續在背景自動監測", Toast.LENGTH_LONG).show();
                            } else {
                                Toast.makeText(activity, "尚有系統權限未開啟，請依上方卡片完成設定", Toast.LENGTH_SHORT).show();
                            }
                        } else {
                            Toast.makeText(activity, result.message, Toast.LENGTH_LONG).show();
                        }
                    });
                } else {
                    boolean stillBlocked = enforceIfNeeded(activity);
                    if (stillBlocked) {
                        Toast.makeText(activity, "尚有項目未完成設定，請依上方提示開啟後再試", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            footer.addView(recheckBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView exitLink = new TextView(activity);
            exitLink.setText("退出應用程式");
            exitLink.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            exitLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            exitLink.setGravity(Gravity.CENTER);
            exitLink.setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 2));
            exitLink.setOnClickListener(v -> activity.finishAffinity());
            footer.addView(exitLink, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            BottomSheetDragHelper.applyBottomSystemInsets(footer, false);
            root.addView(footer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            sheet.setOnDismissListener(d -> {
                if (activeDialogRef.get() == sheet) {
                    activeDialogRef = new WeakReference<>(null);
                    activeActivityRef = new WeakReference<>(null);
                    activeStatusSig = "";
                }
            });
            sheet.setContentView(root);
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                int maxHeight = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.84f);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight);
            }
            BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
            activeDialogRef = new WeakReference<>(sheet);
            activeActivityRef = new WeakReference<>(activity);
            activeStatusSig = nextSig;
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    private static LinearLayout buildCheckCard(Activity activity,
                                               boolean dark,
                                               String titleText,
                                               String descText,
                                               boolean ready,
                                               String actionLabel,
                                               View.OnClickListener actionListener) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 14), dp(activity, 13), dp(activity, 14), dp(activity, 13));
        GradientDrawable bg = new GradientDrawable();
        if (ready) {
            bg.setColor(dark ? Color.argb(38, 16, 185, 129) : Color.parseColor("#ECFDF5"));
            bg.setStroke(dp(activity, 1), dark ? Color.argb(100, 52, 211, 153) : Color.parseColor("#6EE7B7"));
        } else {
            bg.setColor(dark ? Color.argb(36, 245, 158, 11) : Color.parseColor("#FFFBEB"));
            bg.setStroke(dp(activity, 1), dark ? Color.argb(110, 251, 191, 36) : Color.parseColor("#FCD34D"));
        }
        bg.setCornerRadius(dp(activity, 16));
        card.setBackground(bg);

        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleTv = new TextView(activity);
        titleTv.setText(titleText);
        titleTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView statePill = new TextView(activity);
        statePill.setText(ready ? "✅ 已完成" : "⚠️ 需設定");
        statePill.setTextColor(Color.parseColor(ready
                ? (dark ? "#6EE7B7" : "#047857")
                : (dark ? "#FDE68A" : "#B45309")));
        statePill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        statePill.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(statePill);
        card.addView(topRow);

        TextView descTv = new TextView(activity);
        descTv.setText(descText);
        descTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
        descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        descTv.setLineSpacing(dp(activity, 2), 1.0f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(activity, 6);
        card.addView(descTv, dLp);

        if (!ready) {
            Button btn = new Button(activity);
            btn.setText(actionLabel);
            btn.setAllCaps(false);
            btn.setTextColor(Color.WHITE);
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10));
            btn.setMinHeight(0);
            btn.setMinimumHeight(0);
            btn.setStateListAnimator(null);
            GradientDrawable bBg = new GradientDrawable();
            bBg.setColor(Color.parseColor("#D97706"));
            bBg.setCornerRadius(dp(activity, 12));
            btn.setBackground(bBg);
            btn.setOnClickListener(actionListener);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.topMargin = dp(activity, 10);
            card.addView(btn, bLp);
        }

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(activity, 12);
        card.setLayoutParams(cLp);
        return card;
    }

    private static void openNotificationPermissionFlow(Activity activity, boolean channelBlocked) {
        try {
            if (!channelBlocked) {
                BroadcastNoticeManager.requestNotificationPermissionOrSettings(activity, REQ_CODE_POST_NOTIFICATIONS);
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                Intent intent = Api26SettingsHelper.buildNotificationSettingsIntent(activity, true);
                activity.startActivity(intent);
            } else {
                openAppDetailsSettings(activity);
            }
        } catch (Throwable ignored) {
            openAppDetailsSettings(activity);
        }
    }

    private static void openBatteryUnrestrictedFlow(Activity activity, boolean backgroundRestricted) {
        if (backgroundRestricted) {
            Toast.makeText(activity, "請點選「電池」→ 改選「無限制」後返回 App", Toast.LENGTH_LONG).show();
            openAppDetailsSettings(activity);
            return;
        }
        try {
            Intent req = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            req.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(req);
            return;
        } catch (Throwable ignored) {
        }
        Toast.makeText(activity, "請點選「電池」→ 改選「無限制」後返回 App", Toast.LENGTH_LONG).show();
        openAppDetailsSettings(activity);
    }

    private static void openAppDetailsSettings(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (Throwable ignored) {
            Toast.makeText(activity, "請手動前往手機「設定 → 應用程式 → HYJ 刷題」開啟通知並設電池為無限制", Toast.LENGTH_LONG).show();
        }
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    private static final class Api26ChannelCheckHelper {
        static boolean isChannelMuted(Context ctx, String channelId) {
            try {
                NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm == null) return false;
                NotificationChannel ch = nm.getNotificationChannel(channelId);
                return ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    private static final class Api26SettingsHelper {
        static Intent buildNotificationSettingsIntent(Activity activity, boolean channelBlocked) {
            if (channelBlocked) {
                Intent chIntent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
                chIntent.putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
                chIntent.putExtra(Settings.EXTRA_CHANNEL_ID, BroadcastNoticeManager.CHANNEL_ID);
                return chIntent;
            }
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
            return intent;
        }
    }

    private static final class Api28BgHelper {
        static boolean isBackgroundRestricted(Context ctx) {
            try {
                ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
                return am != null && am.isBackgroundRestricted();
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}

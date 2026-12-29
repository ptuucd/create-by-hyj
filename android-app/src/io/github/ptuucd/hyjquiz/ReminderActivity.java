package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Modern Material-3-inspired native screen for managing flexible reminders:
 * - Gradient deep-navy hero header with live schedule statistics
 * - Card list with colored status accent bars and notification previews
 * - Sleek rounded bottom-sheet editor with segmented schedule tabs, custom date/weekdays,
 *   selectable notification templates / custom text, and realistic live notification banner preview
 */
public class ReminderActivity extends Activity {

    private static final int REQ_POST_NOTIFICATIONS = 3001;
    private static final String PERM_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";
    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";
    private static final String[] QUICK_TITLE_PRESETS = {
            "數位邏輯", "工業配線", "體育題庫", "全民國防", "健康習作", "錯題本複習"
    };
    private static final int[] QUICK_INTERVAL_PRESETS = {5, 10, 15, 30, 60, 0};
    // Display order: Mon(1), Tue(2), Wed(3), Thu(4), Fri(5), Sat(6), Sun(0)
    private static final int[] WEEKDAY_BITS_ORDER = {1, 2, 3, 4, 5, 6, 0};
    private static final String[] WEEKDAY_NAMES_ORDER = {"一", "二", "三", "四", "五", "六", "日"};

    private boolean darkMode = false;
    private LinearLayout rootLayout;
    private View topInsetSpacer;
    private View bottomInsetSpacer;
    private TextView statTotalValue;
    private TextView statPendingValue;
    private TextView statDoneValue;
    private LinearLayout permissionBannerSlot;
    private LinearLayout cardsContainer;

    private boolean permissionRequestedInSession = false;
    private boolean lastExactAlarmAllowed = true;
    private Dialog activeDialog;
    private Dialog activePickerDialog;
    private boolean receiverRegistered = false;
    private final BroadcastReceiver changeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshUi();
        }
    };

    private boolean loadDarkModePref() {
        try {
            return getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_DARK_MODE, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            darkMode = loadDarkModePref();
            lastExactAlarmAllowed = ReminderManager.canScheduleExactAlarms(this);
            BackgroundHealthMonitor.init(this);
            ReminderManager.ensureNotificationChannel(this);
            buildUi();
            configureSystemBars();
            setupInsets();
            refreshUi();
            requestNotificationPermissionIfNeeded(false);
        } catch (Throwable t) {
            Toast.makeText(this, "開啟提醒頁面失敗：" + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    void onCloudStateRestored() {
        try {
            refreshUi();
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        UpdateChecker.startForegroundMonitor(this, null);
        NotificationRestrictionGate.enforceIfNeeded(this);
        CloudSyncManager.startForegroundSyncMonitor(this);
        registerChangeReceiver();
        boolean exactNow = ReminderManager.canScheduleExactAlarms(this);
        if (!lastExactAlarmAllowed && exactNow) {
            // User just granted exact alarm permission in system settings -> force-upgrade active alarms immediately
            ReminderManager.rescheduleAll(getApplicationContext(), true);
            CountdownAlertManager.rescheduleAll(getApplicationContext());
        }
        lastExactAlarmAllowed = exactNow;
        refreshUi();
    }

    @Override
    protected void onPause() {
        UpdateChecker.stopForegroundMonitor(this);
        CloudSyncManager.stopForegroundSyncMonitor(this);
        CloudSyncManager.scheduleAutoUpload(this);
        unregisterChangeReceiver();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        dismissDialogSafely(activePickerDialog);
        activePickerDialog = null;
        dismissDialogSafely(activeDialog);
        activeDialog = null;
        super.onDestroy();
    }

    private void dismissDialogSafely(Dialog d) {
        if (d != null) {
            try {
                if (d.isShowing()) d.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    private void registerChangeReceiver() {
        if (receiverRegistered) return;
        try {
            IntentFilter filter = new IntentFilter(ReminderManager.ACTION_REMINDERS_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) {
                Api33ReceiverHelper.registerNotExported(this, changeReceiver, filter);
            } else {
                registerReceiver(changeReceiver, filter);
            }
            receiverRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private void unregisterChangeReceiver() {
        if (!receiverRegistered) return;
        try {
            unregisterReceiver(changeReceiver);
        } catch (Throwable ignored) {
        }
        receiverRegistered = false;
    }

    private void buildUi() {
        int topColor = Color.parseColor(darkMode ? "#0E1525" : "#0B132B");
        int bodyColor = Color.parseColor(darkMode ? "#0B0F1A" : "#F1F5F9");

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(topColor);

        topInsetSpacer = new View(this);
        topInsetSpacer.setBackgroundColor(topColor);
        rootLayout.addView(topInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        // ===== Gradient Hero Header =====
        LinearLayout heroHeader = new LinearLayout(this);
        heroHeader.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                darkMode
                        ? new int[]{Color.parseColor("#0E1525"), Color.parseColor("#18294A")}
                        : new int[]{Color.parseColor("#0B132B"), Color.parseColor("#16285A")}
        );
        heroHeader.setBackground(heroBg);
        heroHeader.setPadding(dp(16), dp(12), dp(16), dp(18));

        // Top Navigation Row
        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER_VERTICAL);

        Button backBtn = createFrostedButton("← 返回");
        backBtn.setOnClickListener(v -> finish());
        navRow.addView(backBtn);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(12), 0, dp(8), 0);

        TextView titleTv = new TextView(this);
        titleTv.setText("自訂提醒與工具");
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(titleTv);

        TextView subTv = new TextView(this);
        subTv.setText("HYJ 刷題 App・v" + UpdateChecker.getCurrentVersionName(this));
        subTv.setTextColor(Color.parseColor("#93C5FD"));
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        titleCol.addView(subTv);

        navRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        Button updateBtn = createGradientButton("檢查更新", "#2563EB", "#3B82F6", "#FFFFFF", dp(999));
        updateBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        updateBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        updateBtn.setOnClickListener(v -> UpdateChecker.checkForUpdate(this, true));
        navRow.addView(updateBtn);

        heroHeader.addView(navRow);

        // Stats Summary Strip (3 Frosted Glass Cards)
        LinearLayout statsRow = new LinearLayout(this);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsLp.topMargin = dp(14);

        statTotalValue = new TextView(this);
        statPendingValue = new TextView(this);
        statDoneValue = new TextView(this);

        LinearLayout s1 = buildStatPill("全部提醒", statTotalValue, "#FFFFFF");
        LinearLayout s2 = buildStatPill("待完成", statPendingValue, "#FDE047");
        LinearLayout s3 = buildStatPill("已完成", statDoneValue, "#4ADE80");

        LinearLayout.LayoutParams sp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp1.rightMargin = dp(8);
        LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp2.rightMargin = dp(8);
        LinearLayout.LayoutParams sp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        statsRow.addView(s1, sp1);
        statsRow.addView(s2, sp2);
        statsRow.addView(s3, sp3);

        heroHeader.addView(statsRow, statsLp);
        rootLayout.addView(heroHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ===== Main Body Surface + Floating Add Button =====
        FrameLayout bodyFrame = new FrameLayout(this);
        bodyFrame.setBackgroundColor(bodyColor);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);

        LinearLayout contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(dp(16), dp(16), dp(16), dp(92));

        permissionBannerSlot = new LinearLayout(this);
        permissionBannerSlot.setOrientation(LinearLayout.VERTICAL);
        contentContainer.addView(permissionBannerSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        cardsContainer = new LinearLayout(this);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.addView(cardsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scrollView.addView(contentContainer, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bodyFrame.addView(scrollView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Sleek Elevated Gradient Floating Action Pill ("＋ 新增提醒")
        Button fabAdd = createGradientButton("＋ 新增自訂提醒", "#2563EB", "#4F46E5", "#FFFFFF", dp(999));
        fabAdd.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        fabAdd.setPadding(dp(22), dp(13), dp(22), dp(13));
        fabAdd.setElevation(dp(8));
        fabAdd.setOnClickListener(v -> {
            requestNotificationPermissionIfNeeded(true);
            showEditReminderSheet(null);
        });
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        fabLp.rightMargin = dp(18);
        fabLp.bottomMargin = dp(20);
        bodyFrame.addView(fabAdd, fabLp);

        rootLayout.addView(bodyFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        bottomInsetSpacer = new View(this);
        bottomInsetSpacer.setBackgroundColor(bodyColor);
        rootLayout.addView(bottomInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        setContentView(rootLayout);
    }

    private LinearLayout buildStatPill(String label, TextView valueTv, String valueHex) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(8), dp(10), dp(8), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1AFFFFFF"));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.parseColor("#29FFFFFF"));
        box.setBackground(bg);

        valueTv.setText("0");
        valueTv.setTextColor(Color.parseColor(valueHex));
        valueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        valueTv.setTypeface(Typeface.DEFAULT_BOLD);
        valueTv.setGravity(Gravity.CENTER);
        box.addView(valueTv);

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextColor(Color.parseColor("#CBD5E1"));
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        lbl.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblLp.topMargin = dp(2);
        box.addView(lbl, lblLp);

        return box;
    }

    private void refreshUi() {
        if (permissionBannerSlot == null || cardsContainer == null) return;
        List<ReminderManager.ReminderItem> items = ReminderManager.loadReminders(this);
        updateStats(items);
        renderPermissionBanners();
        renderReminderCards(items);
    }

    private void updateStats(List<ReminderManager.ReminderItem> items) {
        int total = items.size();
        int pending = 0;
        int done = 0;
        for (ReminderManager.ReminderItem item : items) {
            if (item.isPendingNow()) pending++;
            if (item.isCompleted()) done++;
        }
        if (statTotalValue != null) statTotalValue.setText(String.valueOf(total));
        if (statPendingValue != null) statPendingValue.setText(String.valueOf(pending));
        if (statDoneValue != null) statDoneValue.setText(String.valueOf(done));
    }

    private void renderPermissionBanners() {
        permissionBannerSlot.removeAllViews();

        if (!hasNotificationPermission()) {
            permissionBannerSlot.addView(createBannerCard(
                    darkMode ? "#262015" : "#FFFBEB",
                    darkMode ? "#B45309" : "#F59E0B",
                    "🔔 尚未開啟通知權限，提醒時間到時將無法顯示通知。",
                    "開啟通知權限", "#D97706",
                    v -> requestNotificationPermissionIfNeeded(true)));
        }

        if (Build.VERSION.SDK_INT >= 31 && !ReminderManager.canScheduleExactAlarms(this)) {
            permissionBannerSlot.addView(createBannerCard(
                    darkMode ? "#13223D" : "#EFF6FF",
                    darkMode ? "#2563EB" : "#60A5FA",
                    "⏱ 若希望每幾分鐘準時提醒（不受系統省電延遲），建議開啟「鬧鐘與提醒」權限。",
                    "前往開啟精準定時", "#2563EB",
                    v -> openExactAlarmSettings()));
        }
    }

    private LinearLayout createBannerCard(String bgHex, String borderHex, String msg,
                                          String btnLabel, String btnBgHex, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), Color.parseColor(borderHex));
        card.setBackground(bg);

        TextView tv = new TextView(this);
        tv.setText(msg);
        tv.setTextColor(Color.parseColor(darkMode ? "#E2E8F0" : "#1E293B"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        card.addView(tv);

        Button btn = createActionButton(btnLabel, btnBgHex, "#FFFFFF");
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setPadding(dp(14), dp(7), dp(14), dp(7));
        btn.setOnClickListener(onClick);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(8);
        card.addView(btn, btnLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private void renderReminderCards(List<ReminderManager.ReminderItem> items) {
        cardsContainer.removeAllViews();

        if (items.isEmpty()) {
            LinearLayout emptyBox = new LinearLayout(this);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setGravity(Gravity.CENTER);
            emptyBox.setPadding(dp(24), dp(42), dp(24), dp(42));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(darkMode ? "#131B2E" : "#FFFFFF"));
            bg.setCornerRadius(dp(20));
            bg.setStroke(dp(1), darkMode ? Color.argb(28, 255, 255, 255) : Color.parseColor("#E2E8F0"));
            emptyBox.setBackground(bg);
            emptyBox.setElevation(dp(2));

            ImageView logo = new ImageView(this);
            try {
                logo.setImageResource(R.drawable.splash_logo);
            } catch (Throwable ignored) {
            }
            LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(64), dp(64));
            logoLp.bottomMargin = dp(14);
            emptyBox.addView(logo, logoLp);

            TextView title = new TextView(this);
            title.setText("還沒有建立任何提醒");
            title.setTextColor(Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setGravity(Gravity.CENTER);
            emptyBox.addView(title);

            TextView sub = new TextView(this);
            sub.setText("點右下角「＋ 新增自訂提醒」\n自由設定日期、星期、通知標題與訊息模板，未完成會持續再提醒！");
            sub.setTextColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            sub.setLineSpacing(dp(3), 1.0f);
            sub.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(8);
            emptyBox.addView(sub, subLp);

            cardsContainer.addView(emptyBox);
            return;
        }

        for (ReminderManager.ReminderItem item : items) {
            cardsContainer.addView(buildReminderCard(item));
        }
    }

    private LinearLayout buildReminderCard(final ReminderManager.ReminderItem item) {
        boolean isPending = item.isPendingNow();
        boolean isDone = item.isCompleted();

        String accentHex;
        if (isPending) accentHex = "#F59E0B";
        else if (isDone) accentHex = "#10B981";
        else if (item.enabled) accentHex = "#3B82F6";
        else accentHex = darkMode ? "#475569" : "#CBD5E1";

        // Outer horizontal wrapper with colored vertical accent bar
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor(darkMode ? "#131B2E" : "#FFFFFF"));
        cardBg.setCornerRadius(dp(18));
        cardBg.setStroke(dp(1), isPending
                ? Color.parseColor(darkMode ? "#B45309" : "#FCD34D")
                : (darkMode ? Color.argb(26, 255, 255, 255) : Color.parseColor("#E2E8F0")));
        outer.setBackground(cardBg);
        outer.setElevation(dp(3));

        // Left Accent Bar
        View accentBar = new View(this);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.parseColor(accentHex));
        barBg.setCornerRadius(dp(99));
        accentBar.setBackground(barBg);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT);
        barLp.setMargins(dp(10), dp(14), 0, dp(14));
        outer.addView(accentBar, barLp);

        // Card Body
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(14), dp(16), dp(14));

        // Row 1: Pure user title + Enable Switch
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleTv = new TextView(this);
        titleTv.setText(DiscordMarkdown.render(ReminderManager.formatNotificationTitle(item)));
        titleTv.setTextColor(item.enabled
                ? Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A")
                : Color.parseColor(darkMode ? "#64748B" : "#94A3B8"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        Switch toggle = new Switch(new android.view.ContextThemeWrapper(
                this, darkMode ? android.R.style.Theme_Material : android.R.style.Theme_Material_Light));
        toggle.setChecked(item.enabled);
        toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                requestNotificationPermissionIfNeeded(true);
            }
            ReminderManager.setEnabled(this, item.id, isChecked);
            refreshUi();
        });
        topRow.addView(toggle);
        card.addView(topRow);

        // Row 2: Schedule & Status Pills
        HorizontalScrollView pillsScroll = new HorizontalScrollView(this);
        pillsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout pillsRow = new LinearLayout(this);
        pillsRow.setOrientation(LinearLayout.HORIZONTAL);

        if (isPending) {
            pillsRow.addView(createStatusPill("🔔 第 " + Math.max(1, item.snoozeCount) + " 次提醒中",
                    darkMode ? "#332614" : "#FEF3C7", darkMode ? "#FCD34D" : "#B45309"));
        } else if (isDone) {
            pillsRow.addView(createStatusPill(
                    item.scheduleMode == ReminderManager.MODE_ONCE ? "✅ 已完成" : "✅ 今日已完成",
                    darkMode ? "#112D24" : "#DCFCE7", darkMode ? "#6EE7B7" : "#15803D"));
        } else if (!item.enabled) {
            pillsRow.addView(createStatusPill("⏸ 已暫停",
                    darkMode ? "#1E293B" : "#F1F5F9", darkMode ? "#94A3B8" : "#64748B"));
        }

        pillsRow.addView(createStatusPill("🕒 " + item.formatScheduleSummary(),
                darkMode ? "#172542" : "#EFF6FF", darkMode ? "#93C5FD" : "#1D4ED8"));
        if (item.repeatIntervalMinutes > 0) {
            pillsRow.addView(createStatusPill("🔁 每 " + item.repeatIntervalMinutes + " 分再提醒",
                    darkMode ? "#261E42" : "#F5F3FF", darkMode ? "#C4B5FD" : "#6D28D9"));
        } else {
            pillsRow.addView(createStatusPill("單次通知",
                    darkMode ? "#1E293B" : "#F1F5F9", darkMode ? "#CBD5E1" : "#475569"));
        }

        pillsScroll.addView(pillsRow);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = dp(8);
        card.addView(pillsScroll, pLp);

        // Row 3: Soft Tinted Message Preview Box
        TextView msgPreview = new TextView(this);
        msgPreview.setText(DiscordMarkdown.render(ReminderManager.formatNotificationBody(item)));
        msgPreview.setTextColor(Color.parseColor(darkMode ? "#CBD5E1" : "#334155"));
        msgPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        msgPreview.setLineSpacing(dp(2), 1.0f);
        msgPreview.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable msgBg = new GradientDrawable();
        msgBg.setColor(Color.parseColor(darkMode ? "#0E1525" : "#F8FAFC"));
        msgBg.setCornerRadius(dp(10));
        msgBg.setStroke(dp(1), darkMode ? Color.argb(24, 255, 255, 255) : Color.parseColor("#E2E8F0"));
        msgPreview.setBackground(msgBg);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = dp(10);
        msgLp.bottomMargin = dp(12);
        card.addView(msgPreview, msgLp);

        // Row 4: Sleek Action Buttons
        LinearLayout actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.CENTER_VERTICAL);

        if (item.enabled && !isDone) {
            Button doneBtn = createGradientButton("✓ 已完成", "#16A34A", "#15803D", "#FFFFFF", dp(999));
            doneBtn.setPadding(dp(14), dp(7), dp(14), dp(7));
            doneBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            doneBtn.setOnClickListener(v -> {
                ReminderManager.markCompletedToday(this, item.id);
                Toast.makeText(this, "✅ 已完成「" + item.title + "」！", Toast.LENGTH_SHORT).show();
                refreshUi();
            });
            addWithRightMargin(actionsRow, doneBtn, dp(8));
        } else if (isDone) {
            String resetLabel = item.scheduleMode == ReminderManager.MODE_ONCE ? "重新啟用" : "重設今日";
            Button resetBtn = createPillButton(resetLabel,
                    darkMode ? "#1E293B" : "#F1F5F9",
                    darkMode ? "#CBD5E1" : "#334155",
                    darkMode ? "#334155" : "#CBD5E1");
            resetBtn.setOnClickListener(v -> {
                ReminderManager.resetCompletion(this, item.id);
                Toast.makeText(this, "已重設「" + item.title + "」狀態", Toast.LENGTH_SHORT).show();
                refreshUi();
            });
            addWithRightMargin(actionsRow, resetBtn, dp(8));
        }

        Button editBtn = createPillButton("編輯",
                darkMode ? "#172542" : "#EFF6FF",
                darkMode ? "#93C5FD" : "#1D4ED8",
                darkMode ? "#263D6B" : "#BFDBFE");
        editBtn.setOnClickListener(v -> showEditReminderSheet(item));
        addWithRightMargin(actionsRow, editBtn, dp(8));

        Button testBtn = createPillButton("測試",
                darkMode ? "#1E293B" : "#F8FAFC",
                darkMode ? "#E2E8F0" : "#334155",
                darkMode ? "#334155" : "#CBD5E1");
        testBtn.setOnClickListener(v -> {
            if (!hasNotificationPermission()) {
                requestNotificationPermissionIfNeeded(true);
                Toast.makeText(this, "請先允許通知權限再測試提醒", Toast.LENGTH_SHORT).show();
                return;
            }
            ReminderManager.triggerTestReminderNow(this, item.id);
            Toast.makeText(this, "已發送測試通知（不會影響正式提醒與排程）", Toast.LENGTH_SHORT).show();
        });
        addWithRightMargin(actionsRow, testBtn, dp(8));

        Button delBtn = createPillButton("刪除",
                darkMode ? "#2E151B" : "#FEF2F2",
                darkMode ? "#FCA5A5" : "#DC2626",
                darkMode ? "#5C212A" : "#FECACA");
        delBtn.setOnClickListener(v -> showDeleteConfirmDialog(item));
        actionsRow.addView(delBtn);

        HorizontalScrollView actionsScroll = new HorizontalScrollView(this);
        actionsScroll.setHorizontalScrollBarEnabled(false);
        actionsScroll.addView(actionsRow);
        card.addView(actionsScroll);

        outer.addView(card, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams outerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        outerLp.bottomMargin = dp(12);
        outer.setLayoutParams(outerLp);
        return outer;
    }

    private TextView createStatusPill(String text, String bgHex, String textHex) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(textHex));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(999));
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void showDeleteConfirmDialog(final ReminderManager.ReminderItem item) {
        try {
            final Dialog dialog = new Dialog(this,
                    darkMode ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(22), dp(22), dp(22), dp(18));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(darkMode ? "#131B2E" : "#FFFFFF"));
            bg.setCornerRadius(dp(22));
            if (darkMode) {
                bg.setStroke(dp(1), Color.argb(36, 226, 232, 240));
            }
            box.setBackground(bg);

            TextView title = new TextView(this);
            title.setText("刪除提醒");
            title.setTextColor(Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            box.addView(title);

            TextView msg = new TextView(this);
            msg.setText("確定要刪除「" + ReminderManager.formatNotificationTitle(item) + "」嗎？刪除後將停止所有排程提醒。");
            msg.setTextColor(Color.parseColor(darkMode ? "#94A3B8" : "#475569"));
            msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            msg.setLineSpacing(dp(3), 1.0f);
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mLp.topMargin = dp(8);
            mLp.bottomMargin = dp(20);
            box.addView(msg, mLp);

            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.END);

            Button cancelBtn = createPillButton("取消",
                    darkMode ? "#1E293B" : "#F1F5F9",
                    darkMode ? "#CBD5E1" : "#475569",
                    darkMode ? "#334155" : "#E2E8F0");
            cancelBtn.setPadding(dp(18), dp(10), dp(18), dp(10));
            cancelBtn.setOnClickListener(v -> dialog.dismiss());
            addWithRightMargin(btnRow, cancelBtn, dp(10));

            Button confirmBtn = createGradientButton("確認刪除", "#EF4444", "#DC2626", "#FFFFFF", dp(999));
            confirmBtn.setPadding(dp(18), dp(10), dp(18), dp(10));
            confirmBtn.setOnClickListener(v -> {
                dialog.dismiss();
                ReminderManager.deleteReminder(this, item.id);
                refreshUi();
            });
            btnRow.addView(confirmBtn);
            box.addView(btnRow);

            dialog.setContentView(box);
            Window w = dialog.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setLayout(Math.round(getResources().getDisplayMetrics().widthPixels * 0.86f),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            dismissDialogSafely(activeDialog);
            activeDialog = dialog;
            dialog.setOnDismissListener(d -> {
                if (activeDialog == dialog) activeDialog = null;
            });
            dialog.show();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Sleek rounded bottom-sheet editor replacing stock boxy AlertDialog.
     */
    private void showEditReminderSheet(final ReminderManager.ReminderItem existing) {
        final boolean isNew = (existing == null);
        final ReminderManager.ReminderItem draft = isNew ? new ReminderManager.ReminderItem() : existing;

        final int[] modeState = {draft.scheduleMode};
        final int[] yearState = {draft.year};
        final int[] monthState = {draft.month};
        final int[] dayState = {draft.dayOfMonth};
        final int[] hourState = {draft.hour};
        final int[] minuteState = {draft.minute};
        final int[] weekdaysState = {draft.weekdaysMask == 0 ? ReminderManager.WORKDAYS_MASK : draft.weekdaysMask};
        final String[] templateState = {draft.templateId != null ? draft.templateId : "custom"};

        final int pickerTheme = darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;

        final Dialog sheet = new Dialog(this,
                darkMode ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheetRoot = new LinearLayout(this);
        sheetRoot.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(Color.parseColor(darkMode ? "#111827" : "#FFFFFF"));
        float topR = dp(24);
        sheetBg.setCornerRadii(new float[]{topR, topR, topR, topR, 0, 0, 0, 0});
        if (darkMode) {
            sheetBg.setStroke(dp(1), Color.argb(34, 226, 232, 240));
        }
        sheetRoot.setBackground(sheetBg);

        // Drag Handle Pill
        View handle = new View(this);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(Color.parseColor(darkMode ? "#475569" : "#CBD5E1"));
        handleBg.setCornerRadius(dp(99));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.topMargin = dp(10);
        hLp.bottomMargin = dp(8);
        sheetRoot.addView(handle, hLp);

        // Sheet Title Header
        LinearLayout sheetHeader = new LinearLayout(this);
        sheetHeader.setOrientation(LinearLayout.HORIZONTAL);
        sheetHeader.setGravity(Gravity.CENTER_VERTICAL);
        sheetHeader.setPadding(dp(20), dp(4), dp(14), dp(12));

        TextView sheetTitle = new TextView(this);
        sheetTitle.setText(isNew ? "新增自訂提醒" : "編輯提醒");
        sheetTitle.setTextColor(Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A"));
        sheetTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        sheetTitle.setTypeface(Typeface.DEFAULT_BOLD);
        sheetHeader.addView(sheetTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button closeX = createPillButton("✕",
                darkMode ? "#1E293B" : "#F1F5F9",
                darkMode ? "#CBD5E1" : "#475569",
                darkMode ? "#334155" : "#E2E8F0");
        closeX.setPadding(dp(11), dp(5), dp(11), dp(5));
        closeX.setOnClickListener(v -> sheet.dismiss());
        sheetHeader.addView(closeX);
        sheetRoot.addView(sheetHeader);

        // Divider
        View div = new View(this);
        div.setBackgroundColor(Color.parseColor(darkMode ? "#1E293B" : "#F1F5F9"));
        sheetRoot.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        // Scrollable Form
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(14), dp(20), dp(16));

        // ===== 1. Custom Notification Title =====
        form.addView(createSectionLabel("通知標題（完全自訂，不強制加前綴）"));

        final EditText titleInput = createRoundedInput("輸入任意標題，例如：數位邏輯、寫報告、開會...", false);
        if (!isNew) {
            titleInput.setText(draft.title);
            titleInput.setSelection(draft.title.length());
        }
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tiLp.topMargin = dp(6);
        form.addView(titleInput, tiLp);

        HorizontalScrollView presetsScroll = new HorizontalScrollView(this);
        presetsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetsRow = new LinearLayout(this);
        presetsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final String preset : QUICK_TITLE_PRESETS) {
            Button chip = createPillButton(preset,
                    darkMode ? "#172542" : "#EFF6FF",
                    darkMode ? "#93C5FD" : "#1D4ED8",
                    darkMode ? "#263D6B" : "#DBEAFE");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            chip.setPadding(dp(11), dp(5), dp(11), dp(5));
            chip.setOnClickListener(v -> {
                titleInput.setText(preset);
                titleInput.setSelection(preset.length());
            });
            addWithRightMargin(presetsRow, chip, dp(6));
        }
        presetsScroll.addView(presetsRow);
        LinearLayout.LayoutParams preLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        preLp.topMargin = dp(8);
        preLp.bottomMargin = dp(18);
        form.addView(presetsScroll, preLp);

        // ===== 2. Schedule Mode Segmented Pill =====
        form.addView(createSectionLabel("提醒時間（可單次指定日期、自訂星期或每天）"));

        LinearLayout segWrap = new LinearLayout(this);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable segWrapBg = new GradientDrawable();
        segWrapBg.setColor(Color.parseColor(darkMode ? "#0E1525" : "#F1F5F9"));
        segWrapBg.setCornerRadius(dp(12));
        segWrap.setBackground(segWrapBg);

        final Button modeOnceBtn = createActionButton("單次日期", "#FFFFFF", "#2563EB");
        final Button modeWeeklyBtn = createActionButton("自訂星期", "#00000000", "#64748B");
        final Button modeDailyBtn = createActionButton("每天", "#00000000", "#64748B");

        LinearLayout.LayoutParams segItemLp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        segWrap.addView(modeOnceBtn, segItemLp);
        segWrap.addView(modeWeeklyBtn, new LinearLayout.LayoutParams(0, dp(36), 1f));
        segWrap.addView(modeDailyBtn, new LinearLayout.LayoutParams(0, dp(36), 1f));

        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(8);
        segLp.bottomMargin = dp(12);
        form.addView(segWrap, segLp);

        // Soft Schedule Card Container
        LinearLayout scheduleCard = new LinearLayout(this);
        scheduleCard.setOrientation(LinearLayout.VERTICAL);
        scheduleCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable schCardBg = new GradientDrawable();
        schCardBg.setColor(Color.parseColor(darkMode ? "#131B2E" : "#F8FAFC"));
        schCardBg.setCornerRadius(dp(14));
        schCardBg.setStroke(dp(1), darkMode ? Color.argb(26, 255, 255, 255) : Color.parseColor("#E2E8F0"));
        scheduleCard.setBackground(schCardBg);

        // --- 2a. One-time Date Section ---
        final LinearLayout onceDateSection = new LinearLayout(this);
        onceDateSection.setOrientation(LinearLayout.VERTICAL);

        LinearLayout dateRow = new LinearLayout(this);
        dateRow.setOrientation(LinearLayout.HORIZONTAL);
        dateRow.setGravity(Gravity.CENTER_VERTICAL);

        final TextView dateDisplay = new TextView(this);
        dateDisplay.setText("📅 " + String.format(Locale.US, "%04d/%02d/%02d", yearState[0], monthState[0], dayState[0]));
        dateDisplay.setTextColor(Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A"));
        dateDisplay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        dateDisplay.setTypeface(Typeface.DEFAULT_BOLD);
        dateRow.addView(dateDisplay, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button pickDateBtn = createPillButton("選擇日期",
                darkMode ? "#172542" : "#FFFFFF",
                darkMode ? "#93C5FD" : "#1D4ED8",
                darkMode ? "#263D6B" : "#BFDBFE");
        pickDateBtn.setOnClickListener(v -> {
            dismissDialogSafely(activePickerDialog);
            DatePickerDialog dpd = new DatePickerDialog(
                    this,
                    pickerTheme,
                    (view, y, mZero, d) -> {
                        yearState[0] = y;
                        monthState[0] = mZero + 1;
                        dayState[0] = d;
                        dateDisplay.setText("📅 " + String.format(Locale.US, "%04d/%02d/%02d", y, mZero + 1, d));
                    },
                    yearState[0],
                    Math.max(0, monthState[0] - 1),
                    dayState[0]
            );
            activePickerDialog = dpd;
            dpd.setOnDismissListener(d -> {
                if (activePickerDialog == dpd) activePickerDialog = null;
            });
            dpd.show();
        });
        dateRow.addView(pickDateBtn);
        onceDateSection.addView(dateRow);

        LinearLayout quickDateRow = new LinearLayout(this);
        quickDateRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] dayChipLabels = {"今天", "明天", "後天"};
        for (int offset = 0; offset < dayChipLabels.length; offset++) {
            final int addDays = offset;
            Button c = createPillButton(dayChipLabels[offset],
                    darkMode ? "#1E293B" : "#FFFFFF",
                    darkMode ? "#CBD5E1" : "#334155",
                    darkMode ? "#334155" : "#E2E8F0");
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            c.setPadding(dp(11), dp(4), dp(11), dp(4));
            c.setOnClickListener(v -> {
                Calendar cal = Calendar.getInstance();
                cal.add(Calendar.DAY_OF_YEAR, addDays);
                yearState[0] = cal.get(Calendar.YEAR);
                monthState[0] = cal.get(Calendar.MONTH) + 1;
                dayState[0] = cal.get(Calendar.DAY_OF_MONTH);
                dateDisplay.setText("📅 " + String.format(Locale.US, "%04d/%02d/%02d",
                        yearState[0], monthState[0], dayState[0]));
            });
            addWithRightMargin(quickDateRow, c, dp(6));
        }
        LinearLayout.LayoutParams qdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qdLp.topMargin = dp(8);
        qdLp.bottomMargin = dp(10);
        onceDateSection.addView(quickDateRow, qdLp);
        scheduleCard.addView(onceDateSection);

        // --- 2b. Weekly Weekday Selector ---
        final LinearLayout weeklySection = new LinearLayout(this);
        weeklySection.setOrientation(LinearLayout.VERTICAL);

        LinearLayout daysRow = new LinearLayout(this);
        daysRow.setOrientation(LinearLayout.HORIZONTAL);
        daysRow.setGravity(Gravity.CENTER);
        final Button[] dayButtons = new Button[7];

        final Runnable syncWeekdayButtons = () -> {
            for (int i = 0; i < 7; i++) {
                boolean selected = (weekdaysState[0] & (1 << WEEKDAY_BITS_ORDER[i])) != 0;
                styleCircleWeekday(dayButtons[i], selected);
            }
        };

        for (int i = 0; i < 7; i++) {
            final int bit = WEEKDAY_BITS_ORDER[i];
            Button dayBtn = createActionButton(WEEKDAY_NAMES_ORDER[i], "#FFFFFF", "#334155");
            dayBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            dayBtn.setPadding(0, 0, 0, 0);
            dayBtn.setOnClickListener(v -> {
                weekdaysState[0] ^= (1 << bit);
                syncWeekdayButtons.run();
            });
            dayButtons[i] = dayBtn;
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            if (i < 6) dlp.rightMargin = dp(5);
            daysRow.addView(dayBtn, dlp);
        }
        weeklySection.addView(daysRow);

        LinearLayout quickWeekRow = new LinearLayout(this);
        quickWeekRow.setOrientation(LinearLayout.HORIZONTAL);
        Button workdaysChip = createPillButton("週一至週五",
                darkMode ? "#1E293B" : "#FFFFFF",
                darkMode ? "#CBD5E1" : "#334155",
                darkMode ? "#334155" : "#E2E8F0");
        workdaysChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        workdaysChip.setPadding(dp(11), dp(4), dp(11), dp(4));
        workdaysChip.setOnClickListener(v -> {
            weekdaysState[0] = ReminderManager.WORKDAYS_MASK;
            syncWeekdayButtons.run();
        });
        addWithRightMargin(quickWeekRow, workdaysChip, dp(6));

        Button weekendChip = createPillButton("週末六日",
                darkMode ? "#1E293B" : "#FFFFFF",
                darkMode ? "#CBD5E1" : "#334155",
                darkMode ? "#334155" : "#E2E8F0");
        weekendChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        weekendChip.setPadding(dp(11), dp(4), dp(11), dp(4));
        weekendChip.setOnClickListener(v -> {
            weekdaysState[0] = 0b1000001;
            syncWeekdayButtons.run();
        });
        quickWeekRow.addView(weekendChip);

        LinearLayout.LayoutParams qwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qwLp.topMargin = dp(8);
        qwLp.bottomMargin = dp(10);
        weeklySection.addView(quickWeekRow, qwLp);
        syncWeekdayButtons.run();
        scheduleCard.addView(weeklySection);

        // --- 2c. Shared Time Row ---
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);

        final TextView timeDisplay = new TextView(this);
        timeDisplay.setText("⏰ " + String.format(Locale.US, "%02d:%02d", hourState[0], minuteState[0]));
        timeDisplay.setTextColor(Color.parseColor(darkMode ? "#60A5FA" : "#2563EB"));
        timeDisplay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        timeDisplay.setTypeface(Typeface.DEFAULT_BOLD);
        timeRow.addView(timeDisplay, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button pickTimeBtn = createPillButton("選擇時間",
                darkMode ? "#172542" : "#FFFFFF",
                darkMode ? "#93C5FD" : "#1D4ED8",
                darkMode ? "#263D6B" : "#BFDBFE");
        pickTimeBtn.setOnClickListener(v -> {
            dismissDialogSafely(activePickerDialog);
            TimePickerDialog tpd = new TimePickerDialog(
                    this,
                    pickerTheme,
                    (view, h, m) -> {
                        hourState[0] = h;
                        minuteState[0] = m;
                        timeDisplay.setText("⏰ " + String.format(Locale.US, "%02d:%02d", h, m));
                    },
                    hourState[0],
                    minuteState[0],
                    true
            );
            activePickerDialog = tpd;
            tpd.setOnDismissListener(d -> {
                if (activePickerDialog == tpd) activePickerDialog = null;
            });
            tpd.show();
        });
        timeRow.addView(pickTimeBtn);
        scheduleCard.addView(timeRow);

        // Quick relative time chips for one-time mode
        final HorizontalScrollView quickRelScroll = new HorizontalScrollView(this);
        quickRelScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout quickRelRow = new LinearLayout(this);
        quickRelRow.setOrientation(LinearLayout.HORIZONTAL);
        int[] relMins = {5, 15, 30, 60};
        String[] relLabels = {"+5 分鐘", "+15 分鐘", "+30 分鐘", "+1 小時"};
        for (int i = 0; i < relMins.length; i++) {
            final int addMin = relMins[i];
            Button rc = createPillButton(relLabels[i],
                    darkMode ? "#172542" : "#EFF6FF",
                    darkMode ? "#93C5FD" : "#1D4ED8",
                    darkMode ? "#263D6B" : "#BFDBFE");
            rc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            rc.setPadding(dp(11), dp(4), dp(11), dp(4));
            rc.setOnClickListener(v -> {
                Calendar cal = Calendar.getInstance();
                cal.add(Calendar.MINUTE, addMin);
                yearState[0] = cal.get(Calendar.YEAR);
                monthState[0] = cal.get(Calendar.MONTH) + 1;
                dayState[0] = cal.get(Calendar.DAY_OF_MONTH);
                hourState[0] = cal.get(Calendar.HOUR_OF_DAY);
                minuteState[0] = cal.get(Calendar.MINUTE);
                dateDisplay.setText("📅 " + String.format(Locale.US, "%04d/%02d/%02d",
                        yearState[0], monthState[0], dayState[0]));
                timeDisplay.setText("⏰ " + String.format(Locale.US, "%02d:%02d",
                        hourState[0], minuteState[0]));
            });
            addWithRightMargin(quickRelRow, rc, dp(6));
        }
        quickRelScroll.addView(quickRelRow);
        LinearLayout.LayoutParams qrelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qrelLp.topMargin = dp(8);
        scheduleCard.addView(quickRelScroll, qrelLp);

        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scLp.bottomMargin = dp(18);
        form.addView(scheduleCard, scLp);

        final Runnable syncModeUi = () -> {
            styleSegmentedTab(modeOnceBtn, modeState[0] == ReminderManager.MODE_ONCE);
            styleSegmentedTab(modeWeeklyBtn, modeState[0] == ReminderManager.MODE_WEEKLY);
            styleSegmentedTab(modeDailyBtn, modeState[0] == ReminderManager.MODE_DAILY);
            onceDateSection.setVisibility(modeState[0] == ReminderManager.MODE_ONCE ? View.VISIBLE : View.GONE);
            quickRelScroll.setVisibility(modeState[0] == ReminderManager.MODE_ONCE ? View.VISIBLE : View.GONE);
            weeklySection.setVisibility(modeState[0] == ReminderManager.MODE_WEEKLY ? View.VISIBLE : View.GONE);
        };
        modeOnceBtn.setOnClickListener(v -> {
            modeState[0] = ReminderManager.MODE_ONCE;
            syncModeUi.run();
        });
        modeWeeklyBtn.setOnClickListener(v -> {
            modeState[0] = ReminderManager.MODE_WEEKLY;
            syncModeUi.run();
        });
        modeDailyBtn.setOnClickListener(v -> {
            modeState[0] = ReminderManager.MODE_DAILY;
            syncModeUi.run();
        });
        syncModeUi.run();

        // ===== 3. Notification Template / Custom Text =====
        form.addView(createSectionLabel("通知文字（選擇模板或完全自訂）"));

        HorizontalScrollView tplScroll = new HorizontalScrollView(this);
        tplScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tplRow = new LinearLayout(this);
        tplRow.setOrientation(LinearLayout.HORIZONTAL);

        final EditText messageInput = createRoundedInput(
                "輸入自訂通知文字（可用 {title}、{interval}、{count}）", true);
        messageInput.setText(draft.customMessage != null ? draft.customMessage : "");

        for (final String[] tpl : ReminderManager.MESSAGE_TEMPLATES) {
            Button tBtn = createPillButton(tpl[1],
                    darkMode ? "#172542" : "#EFF6FF",
                    darkMode ? "#93C5FD" : "#1D4ED8",
                    darkMode ? "#263D6B" : "#DBEAFE");
            tBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            tBtn.setPadding(dp(11), dp(5), dp(11), dp(5));
            tBtn.setOnClickListener(v -> {
                templateState[0] = tpl[0];
                DiscordMarkdownToolbar.exitPreviewIfActive(messageInput);
                messageInput.setText(tpl[2]);
                messageInput.setSelection(tpl[2].length());
            });
            addWithRightMargin(tplRow, tBtn, dp(6));
        }

        Button clearTplBtn = createPillButton("✏️ 清空自訂",
                darkMode ? "#1E293B" : "#F1F5F9",
                darkMode ? "#CBD5E1" : "#334155",
                darkMode ? "#334155" : "#E2E8F0");
        clearTplBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        clearTplBtn.setPadding(dp(11), dp(5), dp(11), dp(5));
        clearTplBtn.setOnClickListener(v -> {
            templateState[0] = "custom";
            DiscordMarkdownToolbar.exitPreviewIfActive(messageInput);
            messageInput.setText("");
            messageInput.requestFocus();
        });
        tplRow.addView(clearTplBtn);

        tplScroll.addView(tplRow);
        LinearLayout.LayoutParams tplLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tplLp.topMargin = dp(8);
        tplLp.bottomMargin = dp(8);
        form.addView(tplScroll, tplLp);

        LinearLayout.LayoutParams miLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        miLp.bottomMargin = dp(6);
        form.addView(DiscordMarkdownToolbar.wrapEditorWithToolbar(this, messageInput, darkMode), miLp);

        TextView mdHint = new TextView(this);
        mdHint.setText("✨ " + DiscordMarkdown.EDITOR_HINT);
        mdHint.setTextColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
        mdHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        mdHint.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams mdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mdLp.bottomMargin = dp(16);
        form.addView(mdHint, mdLp);

        // ===== 4. Repeat Interval Until Completed =====
        form.addView(createSectionLabel("未按「✓ 已完成」時，每隔幾分鐘再提醒（0 = 不重複）"));

        final EditText intervalInput = createRoundedInput("分鐘數（0～720，0 代表只提醒一次）", false);
        intervalInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        intervalInput.setText(String.valueOf(draft.repeatIntervalMinutes));
        intervalInput.setSelection(intervalInput.getText().length());
        LinearLayout.LayoutParams iiLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iiLp.topMargin = dp(6);
        form.addView(intervalInput, iiLp);

        HorizontalScrollView intervalScroll = new HorizontalScrollView(this);
        intervalScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout intervalRow = new LinearLayout(this);
        intervalRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final int mins : QUICK_INTERVAL_PRESETS) {
            String label = mins == 0 ? "不重複" : (mins + " 分鐘");
            Button chip = createPillButton(label,
                    darkMode ? "#1E293B" : "#F8FAFC",
                    darkMode ? "#CBD5E1" : "#334155",
                    darkMode ? "#334155" : "#E2E8F0");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            chip.setPadding(dp(11), dp(5), dp(11), dp(5));
            chip.setOnClickListener(v -> {
                intervalInput.setText(String.valueOf(mins));
                intervalInput.setSelection(intervalInput.getText().length());
            });
            addWithRightMargin(intervalRow, chip, dp(6));
        }
        intervalScroll.addView(intervalRow);
        LinearLayout.LayoutParams intLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        intLp.topMargin = dp(8);
        intLp.bottomMargin = dp(18);
        form.addView(intervalScroll, intLp);

        // ===== 5. Realistic Dark-Glass Notification Banner Preview =====
        form.addView(createSectionLabel("實際通知預覽"));

        LinearLayout previewBox = new LinearLayout(this);
        previewBox.setOrientation(LinearLayout.HORIZONTAL);
        previewBox.setGravity(Gravity.CENTER_VERTICAL);
        previewBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable prevBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#0F172A"), Color.parseColor("#1E293B")}
        );
        prevBg.setCornerRadius(dp(16));
        prevBg.setStroke(dp(1), Color.parseColor("#334155"));
        previewBox.setBackground(prevBg);

        ImageView prevIcon = new ImageView(this);
        try {
            prevIcon.setImageResource(R.drawable.splash_logo);
        } catch (Throwable ignored) {
        }
        LinearLayout.LayoutParams piLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        piLp.rightMargin = dp(12);
        previewBox.addView(prevIcon, piLp);

        LinearLayout prevTextCol = new LinearLayout(this);
        prevTextCol.setOrientation(LinearLayout.VERTICAL);

        TextView prevMeta = new TextView(this);
        prevMeta.setText("HYJ 刷題・剛剛");
        prevMeta.setTextColor(Color.parseColor("#94A3B8"));
        prevMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        prevTextCol.addView(prevMeta);

        final TextView prevTitle = new TextView(this);
        prevTitle.setTextColor(Color.WHITE);
        prevTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        prevTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams ptLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ptLp.topMargin = dp(2);
        prevTextCol.addView(prevTitle, ptLp);

        final TextView prevBody = new TextView(this);
        prevBody.setTextColor(Color.parseColor("#CBD5E1"));
        prevBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = dp(2);
        prevTextCol.addView(prevBody, pbLp);

        TextView prevActions = new TextView(this);
        prevActions.setText("✓ 已完成     |     管理提醒");
        prevActions.setTextColor(Color.parseColor("#60A5FA"));
        prevActions.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        prevActions.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams paLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        paLp.topMargin = dp(8);
        prevTextCol.addView(prevActions, paLp);

        previewBox.addView(prevTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pvLp.topMargin = dp(8);
        form.addView(previewBox, pvLp);

        final Runnable updatePreview = () -> {
            ReminderManager.ReminderItem previewItem = new ReminderManager.ReminderItem();
            previewItem.title = titleInput.getText().toString().trim();
            if (previewItem.title.isEmpty()) previewItem.title = "（輸入你的通知標題）";
            previewItem.customMessage = messageInput.getText().toString();
            previewItem.snoozeCount = 1;
            try {
                String raw = intervalInput.getText().toString().trim();
                previewItem.repeatIntervalMinutes = raw.isEmpty() ? 0 : Integer.parseInt(raw);
            } catch (Throwable ignored) {
                previewItem.repeatIntervalMinutes = 15;
            }
            prevTitle.setText(DiscordMarkdown.renderNotification(ReminderManager.formatNotificationTitle(previewItem)));
            prevBody.setText(DiscordMarkdown.renderNotification(ReminderManager.formatNotificationBody(previewItem)));
        };

        TextWatcher liveWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updatePreview.run();
            }
        };
        titleInput.addTextChangedListener(liveWatcher);
        messageInput.addTextChangedListener(liveWatcher);
        intervalInput.addTextChangedListener(liveWatcher);
        updatePreview.run();

        scroll.addView(form);
        sheetRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Sticky Bottom CTA Bar
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setBackgroundColor(Color.parseColor(darkMode ? "#131B2E" : "#FFFFFF"));
        footer.setPadding(dp(20), dp(12), dp(20), dp(16));
        footer.setElevation(dp(8));

        Button cancelBtn = createPillButton("取消",
                darkMode ? "#1E293B" : "#F1F5F9",
                darkMode ? "#CBD5E1" : "#475569",
                darkMode ? "#334155" : "#E2E8F0");
        cancelBtn.setPadding(dp(20), dp(12), dp(20), dp(12));
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cancelBtn.setOnClickListener(v -> sheet.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.rightMargin = dp(10);
        footer.addView(cancelBtn, cLp);

        Button saveBtn = createGradientButton("儲存提醒", "#2563EB", "#4F46E5", "#FFFFFF", dp(999));
        saveBtn.setPadding(dp(20), dp(12), dp(20), dp(12));
        saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        saveBtn.setOnClickListener(v -> {
            String title = titleInput.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "請輸入通知標題", Toast.LENGTH_SHORT).show();
                return;
            }
            if (modeState[0] == ReminderManager.MODE_WEEKLY
                    && (weekdaysState[0] & ReminderManager.ALL_WEEKDAYS_MASK) == 0) {
                Toast.makeText(this, "請至少選擇一天星期", Toast.LENGTH_SHORT).show();
                return;
            }

            int intervalMins = 0;
            String rawInt = intervalInput.getText().toString().trim();
            if (!rawInt.isEmpty()) {
                try {
                    intervalMins = Integer.parseInt(rawInt);
                } catch (Throwable ignored) {
                    Toast.makeText(this, "請輸入有效的分鐘數字", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            if (intervalMins < 0 || intervalMins > 720) {
                Toast.makeText(this, "間隔請輸入 0～720 分鐘", Toast.LENGTH_SHORT).show();
                return;
            }

            if (modeState[0] == ReminderManager.MODE_ONCE) {
                Calendar checkCal = Calendar.getInstance();
                checkCal.clear();
                checkCal.set(yearState[0], Math.max(0, monthState[0] - 1), dayState[0], hourState[0], minuteState[0], 0);
                if (checkCal.getTimeInMillis() <= System.currentTimeMillis() + 1000L) {
                    Toast.makeText(this, "指定的日期時間已過，請選擇未來的時間", Toast.LENGTH_SHORT).show();
                    return;
                }
            }

            ReminderManager.ReminderItem target = isNew ? new ReminderManager.ReminderItem() : existing;
            target.title = title;
            target.scheduleMode = modeState[0];
            target.year = yearState[0];
            target.month = monthState[0];
            target.dayOfMonth = dayState[0];
            target.weekdaysMask = weekdaysState[0];
            target.hour = hourState[0];
            target.minute = minuteState[0];
            target.repeatIntervalMinutes = intervalMins;
            target.customMessage = messageInput.getText().toString().trim();
            target.templateId = templateState[0];
            target.enabled = true;
            target.completedDate = "";
            target.naggingActive = false;
            target.snoozeCount = 0;

            ReminderManager.addOrUpdateReminder(this, target);
            Toast.makeText(this, "已儲存「" + target.title + "」：" + target.formatScheduleSummary(), Toast.LENGTH_SHORT).show();
            sheet.dismiss();
            refreshUi();
        });
        footer.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sheetRoot.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, sheetRoot, true));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int maxHeight = Math.round(getResources().getDisplayMetrics().heightPixels * 0.88f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dismissDialogSafely(activeDialog);
        activeDialog = sheet;
        sheet.setOnDismissListener(d -> {
            if (activeDialog == sheet) activeDialog = null;
        });
        sheet.show();
    }

    private EditText createRoundedInput(String hint, boolean multiline) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor(darkMode ? "#64748B" : "#94A3B8"));
        et.setTextColor(Color.parseColor(darkMode ? "#F8FAFC" : "#0F172A"));
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setPadding(dp(14), dp(11), dp(14), dp(11));
        if (multiline) {
            et.setMinLines(2);
            et.setMaxLines(4);
            et.setGravity(Gravity.TOP | Gravity.START);
        } else {
            et.setSingleLine(true);
        }
        styleInputBorder(et, false);
        et.setOnFocusChangeListener((v, hasFocus) -> styleInputBorder(et, hasFocus));
        return et;
    }

    private void styleInputBorder(EditText et, boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        if (darkMode) {
            bg.setColor(Color.parseColor(focused ? "#131B2E" : "#0E1525"));
            bg.setStroke(dp(focused ? 2 : 1), Color.parseColor(focused ? "#3B82F6" : "#334155"));
        } else {
            bg.setColor(focused ? Color.WHITE : Color.parseColor("#F8FAFC"));
            bg.setStroke(dp(focused ? 2 : 1), Color.parseColor(focused ? "#2563EB" : "#CBD5E1"));
        }
        bg.setCornerRadius(dp(12));
        et.setBackground(bg);
    }

    private TextView createSectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(darkMode ? "#CBD5E1" : "#334155"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private void styleSegmentedTab(Button btn, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        if (selected) {
            bg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#FFFFFF"));
            btn.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#2563EB"));
            btn.setElevation(dp(2));
        } else {
            bg.setColor(Color.TRANSPARENT);
            btn.setTextColor(Color.parseColor(darkMode ? "#94A3B8" : "#64748B"));
            btn.setElevation(0f);
        }
        btn.setBackground(bg);
    }

    private void styleCircleWeekday(Button btn, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        if (selected) {
            bg.setColor(Color.parseColor("#2563EB"));
            btn.setTextColor(Color.WHITE);
        } else {
            bg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#FFFFFF"));
            bg.setStroke(dp(1), Color.parseColor(darkMode ? "#334155" : "#CBD5E1"));
            btn.setTextColor(Color.parseColor(darkMode ? "#CBD5E1" : "#475569"));
        }
        btn.setBackground(bg);
    }

    private void addWithRightMargin(LinearLayout parent, View child, int rightMarginPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = rightMarginPx;
        parent.addView(child, lp);
    }

    private boolean hasNotificationPermission() {
        return BroadcastNoticeManager.hasNotificationPermission(this);
    }

    private void requestNotificationPermissionIfNeeded(boolean fromUserButton) {
        if (Build.VERSION.SDK_INT >= 33 && !hasNotificationPermission()) {
            try {
                if (fromUserButton && permissionRequestedInSession
                        && !shouldShowRequestPermissionRationale(PERM_POST_NOTIFICATIONS)) {
                    openAppNotificationSettings();
                    return;
                }
                permissionRequestedInSession = true;
                requestPermissions(new String[]{PERM_POST_NOTIFICATIONS}, REQ_POST_NOTIFICATIONS);
            } catch (Throwable ignored) {
            }
        }
    }

    private void openAppNotificationSettings() {
        try {
            Intent intent = new Intent("android.settings.APP_NOTIFICATION_SETTINGS");
            intent.putExtra("android.provider.extra.APP_PACKAGE", getPackageName());
            startActivity(intent);
            return;
        } catch (Throwable ignored) {
        }
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIFICATIONS) {
            refreshUi();
        }
    }

    private void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Intent intent = new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM");
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void configureSystemBars() {
        try {
            Window window = getWindow();
            if (window == null) return;
            View decorView = window.getDecorView();
            if (decorView == null) return;

            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.parseColor(darkMode ? "#0E1525" : "#0B132B"));
            window.setNavigationBarColor(Color.parseColor(darkMode ? "#0B0F1A" : "#F1F5F9"));

            if (Build.VERSION.SDK_INT >= 30) {
                Api30Helper.configureSystemBars(window, decorView, !darkMode);
            } else if (Build.VERSION.SDK_INT >= 26) {
                int flags = decorView.getSystemUiVisibility();
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (darkMode) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                } else {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                decorView.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {
        }
    }

    private void setupInsets() {
        if (Build.VERSION.SDK_INT >= 30) {
            Api30Helper.attachRootInsets(rootLayout, topInsetSpacer, bottomInsetSpacer);
        }
    }

    private Button createActionButton(String label, String bgHex, String textHex) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(Color.parseColor(textHex));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(10));
        btn.setBackground(bg);
        btn.setStateListAnimator(null);
        return btn;
    }

    private Button createGradientButton(String label, String startHex, String endHex, String textHex, int radiusPx) {
        Button btn = createActionButton(label, startHex, textHex);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor(startHex), Color.parseColor(endHex)}
        );
        bg.setCornerRadius(radiusPx);
        btn.setBackground(bg);
        return btn;
    }

    private Button createFrostedButton(String label) {
        Button btn = createActionButton(label, "#1E293B", "#FFFFFF");
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1FFFFFFF"));
        bg.setCornerRadius(dp(999));
        bg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        btn.setBackground(bg);
        btn.setPadding(dp(14), dp(8), dp(14), dp(8));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        return btn;
    }

    private Button createPillButton(String label, String bgHex, String textHex, String strokeHex) {
        Button btn = createActionButton(label, bgHex, textHex);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(999));
        bg.setStroke(dp(1), Color.parseColor(strokeHex));
        btn.setBackground(bg);
        return btn;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private static final class Api30Helper {
        static void configureSystemBars(Window window, View decorView, boolean lightNavIcons) {
            window.setDecorFitsSystemWindows(false);
            applyAppearance(window, lightNavIcons);
            decorView.post(() -> {
                try {
                    applyAppearance(window, lightNavIcons);
                } catch (Throwable ignored) {
                }
            });
        }

        private static void applyAppearance(Window window, boolean lightNavIcons) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int appearance = lightNavIcons ? WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0;
                controller.setSystemBarsAppearance(
                        appearance,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                );
            }
        }

        static void attachRootInsets(View rootLayout, View topSpacer, View bottomSpacer) {
            rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                int top = sys.top;
                int bottom = Math.max(sys.bottom, ime.bottom);
                if (rootLayout.getPaddingLeft() != sys.left || rootLayout.getPaddingRight() != sys.right) {
                    rootLayout.setPadding(sys.left, 0, sys.right, 0);
                }

                ViewGroup.LayoutParams topLp = topSpacer.getLayoutParams();
                if (topLp != null && topLp.height != top) {
                    topLp.height = top;
                    topSpacer.setLayoutParams(topLp);
                }
                ViewGroup.LayoutParams botLp = bottomSpacer.getLayoutParams();
                if (botLp != null && botLp.height != bottom) {
                    botLp.height = bottom;
                    bottomSpacer.setLayoutParams(botLp);
                }
                return insets;
            });
            rootLayout.requestApplyInsets();
        }
    }

    private static final class Api33ReceiverHelper {
        static void registerNotExported(Context context, BroadcastReceiver receiver, IntentFilter filter) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        }
    }
}

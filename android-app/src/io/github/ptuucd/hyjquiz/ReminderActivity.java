package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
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
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * Native screen for managing custom-titled study reminders with configurable repeat intervals
 * until the user taps "已完成" (Mark Complete).
 */
public class ReminderActivity extends Activity {

    private static final int REQ_POST_NOTIFICATIONS = 3001;
    private static final String PERM_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";
    private static final String[] QUICK_TITLE_PRESETS = {
            "數位邏輯", "工業配線", "體育題庫", "全民國防", "健康習作", "錯題本複習"
    };
    private static final int[] QUICK_INTERVAL_PRESETS = {5, 10, 15, 30, 60, 0};

    private LinearLayout rootLayout;
    private View topInsetSpacer;
    private View bottomInsetSpacer;
    private LinearLayout contentContainer;
    private LinearLayout permissionBannerSlot;
    private LinearLayout cardsContainer;

    private boolean receiverRegistered = false;
    private final BroadcastReceiver changeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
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

    @Override
    protected void onResume() {
        super.onResume();
        registerChangeReceiver();
        refreshUi();
    }

    @Override
    protected void onPause() {
        unregisterChangeReceiver();
        super.onPause();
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
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(Color.parseColor("#0F172A"));

        topInsetSpacer = new View(this);
        topInsetSpacer.setBackgroundColor(Color.parseColor("#0F172A"));
        rootLayout.addView(topInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        // Top Header Bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Color.parseColor("#0F172A"));
        header.setPadding(dp(12), dp(12), dp(14), dp(14));

        Button backBtn = createPillButton("← 返回", "#1E293B", "#E2E8F0", "#334155");
        backBtn.setOnClickListener(v -> finish());
        header.addView(backBtn);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(12), 0, dp(8), 0);

        TextView titleTv = new TextView(this);
        titleTv.setText("⏰ 刷題提醒與工具");
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(titleTv);

        TextView subTv = new TextView(this);
        subTv.setText("版本 v" + UpdateChecker.getCurrentVersionName(this));
        subTv.setTextColor(Color.parseColor("#94A3B8"));
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        titleCol.addView(subTv);

        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        Button updateBtn = createPillButton("檢查更新", "#1D4ED8", "#FFFFFF", "#3B82F6");
        updateBtn.setOnClickListener(v -> UpdateChecker.checkForUpdate(this, true));
        header.addView(updateBtn);

        rootLayout.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Scrollable Body
        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(Color.parseColor("#F8FAFC"));
        scrollView.setFillViewport(true);

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(dp(16), dp(16), dp(16), dp(28));

        // Permission banners slot
        permissionBannerSlot = new LinearLayout(this);
        permissionBannerSlot.setOrientation(LinearLayout.VERTICAL);
        contentContainer.addView(permissionBannerSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Primary Add Reminder Button
        Button addBtn = createActionButton("＋ 新增自訂題型提醒", "#2563EB", "#FFFFFF");
        addBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        addBtn.setPadding(dp(18), dp(13), dp(18), dp(13));
        addBtn.setOnClickListener(v -> {
            requestNotificationPermissionIfNeeded(true);
            showEditReminderDialog(null);
        });
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.bottomMargin = dp(14);
        contentContainer.addView(addBtn, addLp);

        // Info note
        TextView tipTv = new TextView(this);
        tipTv.setText("💡 可自由新增多個題型與自訂標題；時間到時若尚未按「✓ 已完成」，系統會依你設定的分鐘間隔持續再提醒。");
        tipTv.setTextColor(Color.parseColor("#475569"));
        tipTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tipTv.setLineSpacing(dp(2), 1.0f);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.bottomMargin = dp(14);
        contentContainer.addView(tipTv, tipLp);

        // Cards list
        cardsContainer = new LinearLayout(this);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.addView(cardsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scrollView.addView(contentContainer, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        rootLayout.addView(scrollView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        bottomInsetSpacer = new View(this);
        bottomInsetSpacer.setBackgroundColor(Color.parseColor("#F8FAFC"));
        rootLayout.addView(bottomInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        setContentView(rootLayout);
    }

    private void refreshUi() {
        if (permissionBannerSlot == null || cardsContainer == null) return;
        renderPermissionBanners();
        renderReminderCards();
    }

    private void renderPermissionBanners() {
        permissionBannerSlot.removeAllViews();

        if (!hasNotificationPermission()) {
            LinearLayout banner = createBannerCard("#FEF3C7", "#F59E0B",
                    "🔔 尚未開啟通知權限，提醒時間到時將無法顯示通知。",
                    "開啟通知權限", "#D97706",
                    v -> requestNotificationPermissionIfNeeded(true));
            permissionBannerSlot.addView(banner);
        }

        if (Build.VERSION.SDK_INT >= 31 && !ReminderManager.canScheduleExactAlarms(this)) {
            LinearLayout banner = createBannerCard("#EFF6FF", "#93C5FD",
                    "⏱ 若希望每幾分鐘準時提醒（不因省電延遲），建議開啟「鬧鐘與提醒」權限。",
                    "前往開啟精準定時", "#2563EB",
                    v -> openExactAlarmSettings());
            permissionBannerSlot.addView(banner);
        }
    }

    private LinearLayout createBannerCard(String bgHex, String borderHex, String msg,
                                          String btnLabel, String btnBgHex, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.parseColor(borderHex));
        card.setBackground(bg);

        TextView tv = new TextView(this);
        tv.setText(msg);
        tv.setTextColor(Color.parseColor("#1E293B"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        card.addView(tv);

        Button btn = createActionButton(btnLabel, btnBgHex, "#FFFFFF");
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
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

    private void renderReminderCards() {
        cardsContainer.removeAllViews();
        List<ReminderManager.ReminderItem> items = ReminderManager.loadReminders(this);

        if (items.isEmpty()) {
            LinearLayout emptyBox = new LinearLayout(this);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setGravity(Gravity.CENTER);
            emptyBox.setPadding(dp(20), dp(36), dp(20), dp(36));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            bg.setCornerRadius(dp(14));
            bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
            emptyBox.setBackground(bg);

            TextView title = new TextView(this);
            title.setText("還沒有設定任何刷題提醒");
            title.setTextColor(Color.parseColor("#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setGravity(Gravity.CENTER);
            emptyBox.addView(title);

            TextView sub = new TextView(this);
            sub.setText("點上方「＋ 新增自訂題型提醒」，例如建立「數位邏輯」、「工業配線」或任意科目的定時與未完成重複提醒！");
            sub.setTextColor(Color.parseColor("#64748B"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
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
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));

        boolean isPending = item.isPendingToday();
        boolean isDone = item.isCompletedToday();

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(14));
        if (isPending) {
            bg.setStroke(dp(2), Color.parseColor("#F59E0B"));
        } else if (isDone) {
            bg.setStroke(dp(1), Color.parseColor("#86EFAC"));
        } else {
            bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
        }
        card.setBackground(bg);
        card.setElevation(dp(2));

        // Row 1: Title + Enable Switch
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleTv = new TextView(this);
        titleTv.setText("⚡ " + item.title);
        titleTv.setTextColor(item.enabled ? Color.parseColor("#0F172A") : Color.parseColor("#94A3B8"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        Switch toggle = new Switch(this);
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

        // Row 2: Status pill
        TextView badge = new TextView(this);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(999));

        if (isPending) {
            badge.setText("🔔 第 " + Math.max(1, item.snoozeCount) + " 次提醒中・尚未按完成");
            badge.setTextColor(Color.parseColor("#B45309"));
            badgeBg.setColor(Color.parseColor("#FEF3C7"));
        } else if (isDone) {
            badge.setText("✅ 今日已完成（明天 " + item.formatTime() + " 再提醒）");
            badge.setTextColor(Color.parseColor("#15803D"));
            badgeBg.setColor(Color.parseColor("#DCFCE7"));
        } else if (item.enabled) {
            badge.setText("⏳ 排程中・下次提醒 " + item.formatTime());
            badge.setTextColor(Color.parseColor("#1D4ED8"));
            badgeBg.setColor(Color.parseColor("#DBEAFE"));
        } else {
            badge.setText("⏸ 已暫停提醒");
            badge.setTextColor(Color.parseColor("#64748B"));
            badgeBg.setColor(Color.parseColor("#F1F5F9"));
        }
        badge.setBackground(badgeBg);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.topMargin = dp(6);
        card.addView(badge, badgeLp);

        // Row 3: Schedule description
        String repeatDesc = item.repeatIntervalMinutes > 0
                ? ("未完成每隔 " + item.repeatIntervalMinutes + " 分鐘再提醒一次")
                : "僅每日單次提醒（不重複）";
        TextView scheduleTv = new TextView(this);
        scheduleTv.setText("每日 " + item.formatTime() + " 開始・" + repeatDesc);
        scheduleTv.setTextColor(Color.parseColor("#475569"));
        scheduleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams schLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        schLp.topMargin = dp(8);
        schLp.bottomMargin = dp(12);
        card.addView(scheduleTv, schLp);

        // Row 4: Action buttons
        LinearLayout actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.CENTER_VERTICAL);

        if (item.enabled && !isDone) {
            Button doneBtn = createActionButton("✓ 已完成", "#16A34A", "#FFFFFF");
            doneBtn.setOnClickListener(v -> {
                ReminderManager.markCompletedToday(this, item.id);
                Toast.makeText(this, "✅ 已完成「" + item.title + "」，今日停止重複提醒！", Toast.LENGTH_SHORT).show();
                refreshUi();
            });
            LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            doneLp.rightMargin = dp(8);
            actionsRow.addView(doneBtn, doneLp);
        } else if (isDone) {
            Button resetBtn = createActionButton("重設今日", "#E2E8F0", "#334155");
            resetBtn.setOnClickListener(v -> {
                ReminderManager.resetTodayCompletion(this, item.id);
                Toast.makeText(this, "已重設「" + item.title + "」今日完成狀態", Toast.LENGTH_SHORT).show();
                refreshUi();
            });
            LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            resetLp.rightMargin = dp(8);
            actionsRow.addView(resetBtn, resetLp);
        }

        Button editBtn = createActionButton("編輯", "#EFF6FF", "#1D4ED8");
        editBtn.setOnClickListener(v -> showEditReminderDialog(item));
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        editLp.rightMargin = dp(8);
        actionsRow.addView(editBtn, editLp);

        Button testBtn = createActionButton("測試", "#F1F5F9", "#334155");
        testBtn.setOnClickListener(v -> {
            if (!hasNotificationPermission()) {
                requestNotificationPermissionIfNeeded(true);
                Toast.makeText(this, "請先允許通知權限再測試提醒", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!item.enabled) {
                ReminderManager.setEnabled(this, item.id, true);
            }
            if (item.isCompletedToday()) {
                ReminderManager.resetTodayCompletion(this, item.id);
            }
            ReminderManager.triggerTestReminderNow(this, item.id);
            Toast.makeText(this, "已發送測試通知！未按「已完成」前會持續再提醒", Toast.LENGTH_SHORT).show();
            refreshUi();
        });
        LinearLayout.LayoutParams testLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        testLp.rightMargin = dp(8);
        actionsRow.addView(testBtn, testLp);

        Button delBtn = createActionButton("刪除", "#FEE2E2", "#DC2626");
        delBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("刪除提醒")
                .setMessage("確定要刪除「" + item.title + "」這個提醒嗎？")
                .setPositiveButton("刪除", (d, w) -> {
                    ReminderManager.deleteReminder(this, item.id);
                    refreshUi();
                })
                .setNegativeButton("取消", null)
                .show());
        actionsRow.addView(delBtn);

        HorizontalScrollView actionsScroll = new HorizontalScrollView(this);
        actionsScroll.setHorizontalScrollBarEnabled(false);
        actionsScroll.addView(actionsRow);
        card.addView(actionsScroll);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = dp(12);
        card.setLayoutParams(cardLp);
        return card;
    }

    private void showEditReminderDialog(final ReminderManager.ReminderItem existing) {
        final boolean isNew = (existing == null);
        final int[] pickedHour = {isNew ? 20 : existing.hour};
        final int[] pickedMinute = {isNew ? 30 : existing.minute};

        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(16), dp(20), dp(12));

        // 1. Custom Title Input
        TextView lblTitle = new TextView(this);
        lblTitle.setText("題型 / 自訂提醒標題");
        lblTitle.setTextColor(Color.parseColor("#0F172A"));
        lblTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        lblTitle.setTypeface(Typeface.DEFAULT_BOLD);
        form.addView(lblTitle);

        final EditText titleInput = new EditText(this);
        titleInput.setHint("例如：數位邏輯、工業配線、背單字...");
        titleInput.setSingleLine(true);
        if (!isNew) {
            titleInput.setText(existing.title);
            titleInput.setSelection(existing.title.length());
        }
        form.addView(titleInput);

        // Quick preset title chips
        HorizontalScrollView presetsScroll = new HorizontalScrollView(this);
        presetsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetsRow = new LinearLayout(this);
        presetsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final String preset : QUICK_TITLE_PRESETS) {
            Button chip = createPillButton(preset, "#EFF6FF", "#1D4ED8", "#BFDBFE");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setPadding(dp(10), dp(5), dp(10), dp(5));
            chip.setOnClickListener(v -> {
                titleInput.setText(preset);
                titleInput.setSelection(preset.length());
            });
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.rightMargin = dp(6);
            presetsRow.addView(chip, chipLp);
        }
        presetsScroll.addView(presetsRow);
        LinearLayout.LayoutParams preLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        preLp.topMargin = dp(4);
        preLp.bottomMargin = dp(16);
        form.addView(presetsScroll, preLp);

        // 2. Daily Time Picker
        TextView lblTime = new TextView(this);
        lblTime.setText("每日首次提醒時間");
        lblTime.setTextColor(Color.parseColor("#0F172A"));
        lblTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        lblTime.setTypeface(Typeface.DEFAULT_BOLD);
        form.addView(lblTime);

        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams timeRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timeRowLp.topMargin = dp(6);
        timeRowLp.bottomMargin = dp(16);

        final TextView timeDisplay = new TextView(this);
        timeDisplay.setText(String.format(Locale.US, "%02d:%02d", pickedHour[0], pickedMinute[0]));
        timeDisplay.setTextColor(Color.parseColor("#2563EB"));
        timeDisplay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        timeDisplay.setTypeface(Typeface.DEFAULT_BOLD);
        timeRow.addView(timeDisplay, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        Button pickTimeBtn = createActionButton("選擇時間", "#EFF6FF", "#1D4ED8");
        pickTimeBtn.setOnClickListener(v -> new TimePickerDialog(
                this,
                (view, hourOfDay, minute) -> {
                    pickedHour[0] = hourOfDay;
                    pickedMinute[0] = minute;
                    timeDisplay.setText(String.format(Locale.US, "%02d:%02d", hourOfDay, minute));
                },
                pickedHour[0],
                pickedMinute[0],
                true
        ).show());
        timeRow.addView(pickTimeBtn);
        form.addView(timeRow, timeRowLp);

        // 3. Repeat Interval if not marked complete
        TextView lblInterval = new TextView(this);
        lblInterval.setText("未按「完成」時，每隔幾分鐘再提醒（填 0 = 不重複）");
        lblInterval.setTextColor(Color.parseColor("#0F172A"));
        lblInterval.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        lblInterval.setTypeface(Typeface.DEFAULT_BOLD);
        form.addView(lblInterval);

        final EditText intervalInput = new EditText(this);
        intervalInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        intervalInput.setHint("分鐘數（例如 10、15、30，填 0 不重複）");
        int initialInterval = isNew ? 15 : existing.repeatIntervalMinutes;
        intervalInput.setText(String.valueOf(initialInterval));
        intervalInput.setSelection(intervalInput.getText().length());
        form.addView(intervalInput);

        HorizontalScrollView intervalScroll = new HorizontalScrollView(this);
        intervalScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout intervalRow = new LinearLayout(this);
        intervalRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final int mins : QUICK_INTERVAL_PRESETS) {
            String label = mins == 0 ? "不重複" : (mins + " 分鐘");
            Button chip = createPillButton(label, "#F1F5F9", "#334155", "#CBD5E1");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setPadding(dp(10), dp(5), dp(10), dp(5));
            chip.setOnClickListener(v -> {
                intervalInput.setText(String.valueOf(mins));
                intervalInput.setSelection(intervalInput.getText().length());
            });
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.rightMargin = dp(6);
            intervalRow.addView(chip, chipLp);
        }
        intervalScroll.addView(intervalRow);
        LinearLayout.LayoutParams intLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        intLp.topMargin = dp(4);
        form.addView(intervalScroll, intLp);

        scroll.addView(form);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(isNew ? "新增自訂題型提醒" : "編輯提醒")
                .setView(scroll)
                .setPositiveButton("儲存", null)
                .setNegativeButton("取消", null)
                .create();

        dialog.setOnShowListener(d -> {
            Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            ok.setOnClickListener(v -> {
                String title = titleInput.getText().toString().trim();
                if (title.isEmpty()) {
                    Toast.makeText(this, "請輸入題型或提醒標題", Toast.LENGTH_SHORT).show();
                    return;
                }
                int intervalMins = 15;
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

                ReminderManager.ReminderItem target = isNew ? new ReminderManager.ReminderItem() : existing;
                target.title = title;
                target.hour = pickedHour[0];
                target.minute = pickedMinute[0];
                target.repeatIntervalMinutes = intervalMins;
                target.enabled = true;
                if (!isNew) {
                    // Reset pending loop cleanly when schedule is edited
                    target.naggingActive = false;
                    target.snoozeCount = 0;
                }

                ReminderManager.addOrUpdateReminder(this, target);
                String msg = intervalMins > 0
                        ? ("已設定「" + title + "」每日 " + target.formatTime() + "（未完成每 " + intervalMins + " 分再提醒）")
                        : ("已設定「" + title + "」每日 " + target.formatTime() + " 提醒");
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                refreshUi();
            });
        });

        dialog.show();
    }

    private boolean permissionRequestedInSession = false;

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(PERM_POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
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
            window.setStatusBarColor(Color.parseColor("#0F172A"));
            window.setNavigationBarColor(Color.parseColor("#F8FAFC"));

            if (Build.VERSION.SDK_INT >= 30) {
                Api30Helper.configureSystemBars(window, decorView);
            } else if (Build.VERSION.SDK_INT >= 26) {
                int flags = decorView.getSystemUiVisibility();
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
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
        bg.setCornerRadius(dp(9));
        btn.setBackground(bg);
        btn.setStateListAnimator(null);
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
        static void configureSystemBars(Window window, View decorView) {
            window.setDecorFitsSystemWindows(false);
            applyAppearance(window);
            decorView.post(() -> {
                try {
                    applyAppearance(window);
                } catch (Throwable ignored) {
                }
            });
        }

        private static void applyAppearance(Window window) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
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

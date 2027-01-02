package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Unified native Exam Command Center ("考前衝刺中心") & EE Lightning Pet activity:
 * - Tab 0: EE 閃電電子寵物 (interactive 60fps Canvas pet powered by study time & milestones)
 * - Tab 1: 多組段考／檢定倒數牌
 * - Tab 2: 考前複習進度 Checklist (checking off tasks charges EE Pet!)
 * - Tab 3: 段考考程表 & 每週課表速查卡
 * - Tab 4: 考前重點文字便利貼 (5 colors, pinnable, instant keyword search, one-tap copy)
 * - Tab 5: 考前黑板／錯題照片重點夾 (SAF picker with zero storage permissions + pinch-to-zoom viewer)
 */
public class StudyHubActivity extends Activity {

    public static final String EXTRA_INITIAL_TAB = "extra_initial_tab";
    public static final String EXTRA_OPEN_WEEKLY_SCHEDULE = "extra_open_weekly_schedule";
    public static final int TAB_PET = 0;
    public static final int TAB_COUNTDOWN = 1;
    public static final int TAB_CHECKLIST = 2;
    public static final int TAB_SCHEDULE = 3;
    public static final int TAB_NOTES = 4;
    public static final int TAB_PHOTOS = 5;

    static final int REQ_PICK_PHOTO = 4001;
    static final int REQ_PICK_NOTE_IMAGE = 4002;
    static final int REQ_CAPTURE_NOTE_CAMERA = 4003;
    static final int REQ_IMPORT_SCHEDULE_FILE = 4004;
    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";

    private static final String[] TAB_LABELS = {
            "🐾 EE寵物", "⏳ 倒數牌", "✅ 清單", "🗓️ 考程表", "🗒️ 便利貼", "📷 圖庫"
    };
    private static final String[] WEEKDAY_LABELS = {"週一", "週二", "週三", "週四", "週五"};
    private static final int[][] CLASS_PERIOD_MINS = {
            {8 * 60 + 10, 9 * 60},      // 第1節 08:10-09:00
            {9 * 60 + 10, 10 * 60},     // 第2節 09:10-10:00
            {10 * 60 + 10, 11 * 60},    // 第3節 10:10-11:00
            {11 * 60 + 10, 12 * 60},    // 第4節 11:10-12:00
            {13 * 60 + 10, 14 * 60},    // 第5節 13:10-14:00
            {14 * 60 + 10, 15 * 60},    // 第6節 14:10-15:00
            {15 * 60 + 10, 16 * 60},    // 第7節 15:10-16:00
            {16 * 60 + 10, 17 * 60}     // 第8節 16:10-17:00
    };

    boolean darkMode = false;
    private int activeTab = TAB_PET;

    // Sub-tab / filter state
    private int checklistFilter = 0; // 0=all, 1=undone, 2=done
    private boolean weeklyScheduleMode = false;
    private int selectedWeekday = 1; // 1=Mon .. 5=Fri
    private String lastPetQuote = null;

    // Root views
    private LinearLayout rootLayout;
    private View topInsetSpacer;
    private View bottomInsetSpacer;
    private TextView miniPetBadge;
    private HorizontalScrollView tabScroll;
    private LinearLayout tabStripContainer;
    private ScrollView contentScroll;
    LinearLayout contentContainer;
    private Button fabButton;

    // Modular Tab Controllers (Tab 3 Schedule AI Import, Tab 4 Sticky Notes & Tab 5 Photo Vault)
    private PhotoVaultController photoVaultController;
    private StickyNotesController stickyNotesController;
    private ScheduleAiImportSheet scheduleAiImportSheet;

    // Live Pet tab views (kept in sync on tap, customization, evolution, and onResume)
    private EEPetView petViewRef;
    private TextView petBackdropPillTv;
    private TextView petTitlePillTv;
    private TextView petGamificationSubTv;
    private TextView petStageTv;
    private TextView petBubbleTv;
    private TextView petAppearanceSummaryTv;
    private TextView petBatteryLabel;
    private LinearLayout petBatteryBar;
    private TextView petExpLabel;
    private LinearLayout petExpBar;
    private TextView petAntiSpamTv;
    private TextView petStreakValueTv;
    private TextView petMinutesValueTv;
    private TextView petPatsValueTv;
    private LinearLayout petEvoRowsContainer;
    private TextView petArcadeCoinsTv;
    private TextView petBossMiniTv;
    private LinearLayout petBossMiniBar;
    private FunArcadeSheets.ShakeDetector petShakeDetector;
    private boolean isActivityResumed = false;
    private int dizzyQuoteIndex = 0;
    private int lastKnownPetLevel = 0;

    private static final String[] DIZZY_EGG_QUOTES = {
            "😵‍💫 哇啊別搖了～我的電容都在旋轉啦！",
            "🌀 頭好暈…電寶的 60Hz 正弦波都歪掉了啦！",
            "⭐ 看到好多金色小星星…考卷滿分星正在繞圈圈！",
            "😵 救命～電感電流瞬間相位落後 90 度了啦！"
    };

    // Lightweight thumbnail cache (~6MB cap) & background decode pool for photo grid
    LruCache<String, Bitmap> thumbCache;
    ExecutorService thumbExecutor;
    private final List<Dialog> openDialogs = new ArrayList<>();

    void trackDialog(Dialog d) {
        if (d == null) return;
        Iterator<Dialog> it = openDialogs.iterator();
        while (it.hasNext()) {
            Dialog cur = it.next();
            if (cur == null || !cur.isShowing()) {
                it.remove();
            }
        }
        openDialogs.add(d);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
            darkMode = loadDarkModePref();
            activeTab = clamp(getIntent().getIntExtra(EXTRA_INITIAL_TAB, TAB_PET), TAB_PET, TAB_PHOTOS);
            if (getIntent().getBooleanExtra(EXTRA_OPEN_WEEKLY_SCHEDULE, false)) {
                weeklyScheduleMode = true;
            }
            selectedWeekday = detectTodayWeekday();

            thumbCache = new LruCache<String, Bitmap>(6 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value != null ? Math.max(1, value.getByteCount() / 1024) : 1;
                }
            };
            thumbExecutor = Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "hyj-thumb-decode");
                t.setDaemon(true);
                return t;
            });

            photoVaultController = new PhotoVaultController(this);
            stickyNotesController = new StickyNotesController(this, photoVaultController);
            scheduleAiImportSheet = new ScheduleAiImportSheet(this);
            // Quiet background cleanup of any orphan sticky-note images (>10s old)
            final Context appCtx = getApplicationContext();
            thumbExecutor.execute(() -> StudyHubStore.purgeOrphanNoteImages(appCtx, 10_000L));

            petShakeDetector = new FunArcadeSheets.ShakeDetector(this, () -> runOnUiThread(this::onPetStageShaken));

            BackgroundHealthMonitor.init(this);
            buildUi();
            configureSystemBars();
            setupInsets();
            renderActiveTab();
        } catch (Throwable t) {
            Toast.makeText(this, "開啟考前衝刺中心失敗：" + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    void onCloudStateRestored() {
        try {
            boolean latestDark = loadDarkModePref();
            if (latestDark != darkMode) {
                darkMode = latestDark;
                buildUi();
                configureSystemBars();
                setupInsets();
            }
            updateMiniPetBadge();
            if (stickyNotesController != null) stickyNotesController.exitBatchMode();
            if (photoVaultController != null) photoVaultController.exitBatchMode();
            renderActiveTab();
            HYJHomeWidgetProvider.requestUpdate(this);
            HYJTimetableWidgetProvider.requestUpdate(this);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityResumed = true;
        boolean latestDark = loadDarkModePref();
        if (latestDark != darkMode) {
            darkMode = latestDark;
            buildUi();
            configureSystemBars();
            setupInsets();
            renderActiveTab();
        }
        UpdateChecker.startForegroundMonitor(this, null);
        NotificationRestrictionGate.enforceIfNeeded(this);
        CloudSyncManager.startForegroundSyncMonitor(this);
        updateMiniPetBadge();
        if (activeTab == TAB_PET && petViewRef != null) {
            refreshPetLiveViews(false);
        }
        updatePetShakeListener();
    }

    @Override
    protected void onPause() {
        UpdateChecker.stopForegroundMonitor(this);
        CloudSyncManager.stopForegroundSyncMonitor(this);
        CloudSyncManager.scheduleAutoUpload(this);
        isActivityResumed = false;
        if (petShakeDetector != null) {
            petShakeDetector.stop();
        }
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        updatePetShakeListener();
    }

    private void updatePetShakeListener() {
        if (petShakeDetector == null) return;
        if (isActivityResumed && hasWindowFocus() && activeTab == TAB_PET) {
            petShakeDetector.start();
        } else {
            petShakeDetector.stop();
        }
    }

    private void onPetStageShaken() {
        if (!isActivityResumed || !hasWindowFocus() || activeTab != TAB_PET || petViewRef == null
                || isFinishing() || isDestroyed()) {
            return;
        }
        petViewRef.triggerReaction(EEPetView.REACTION_DIZZY);
        SoundFxManager.playQuizWrong(this);
        String q = DIZZY_EGG_QUOTES[dizzyQuoteIndex % DIZZY_EGG_QUOTES.length];
        dizzyQuoteIndex = (dizzyQuoteIndex + 1) % DIZZY_EGG_QUOTES.length;
        lastPetQuote = q;
        if (petBubbleTv != null) {
            petBubbleTv.setText(q);
        }
    }

    @Override
    protected void onDestroy() {
        if (petShakeDetector != null) {
            petShakeDetector.stop();
            petShakeDetector = null;
        }
        for (Dialog d : new ArrayList<>(openDialogs)) {
            try {
                if (d != null && d.isShowing()) {
                    d.dismiss();
                }
            } catch (Throwable ignored) {
            }
        }
        openDialogs.clear();
        if (thumbExecutor != null) {
            thumbExecutor.shutdownNow();
            thumbExecutor = null;
        }
        if (stickyNotesController != null) {
            stickyNotesController.onDestroy();
        }
        if (scheduleAiImportSheet != null) {
            scheduleAiImportSheet.onDestroy();
        }
        if (thumbCache != null) {
            thumbCache.evictAll();
        }
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_PHOTO && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null && photoVaultController != null) {
                photoVaultController.showImportPhotoSheet(uri);
            }
        } else if (requestCode == REQ_PICK_NOTE_IMAGE || requestCode == REQ_CAPTURE_NOTE_CAMERA) {
            if (stickyNotesController != null) {
                stickyNotesController.handleActivityResult(requestCode, resultCode, data);
            }
        } else if (requestCode == REQ_IMPORT_SCHEDULE_FILE) {
            if (scheduleAiImportSheet != null) {
                scheduleAiImportSheet.handleFilePickerResult(resultCode, data);
            }
        }
    }

    private boolean loadDarkModePref() {
        try {
            return getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_DARK_MODE, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private int detectTodayWeekday() {
        int dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK);
        switch (dow) {
            case Calendar.TUESDAY: return 2;
            case Calendar.WEDNESDAY: return 3;
            case Calendar.THURSDAY: return 4;
            case Calendar.FRIDAY: return 5;
            default: return 1;
        }
    }

    // ==================== Root Layout & Header ====================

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

        // Hero Header
        LinearLayout heroHeader = new LinearLayout(this);
        heroHeader.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                darkMode
                        ? new int[]{Color.parseColor("#0E1525"), Color.parseColor("#18294A")}
                        : new int[]{Color.parseColor("#0B132B"), Color.parseColor("#16285A")}
        );
        heroHeader.setBackground(heroBg);
        heroHeader.setPadding(dp(16), dp(10), dp(16), dp(14));

        // Top nav bar row
        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER_VERTICAL);

        Button backBtn = createFrostedButton("← 返回");
        backBtn.setOnClickListener(v -> finish());
        navRow.addView(backBtn);

        TextView titleTv = new TextView(this);
        titleTv.setText("考前衝刺中心");
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = dp(12);
        navRow.addView(titleTv, tLp);

        miniPetBadge = new TextView(this);
        miniPetBadge.setTextColor(Color.parseColor("#FEF08A"));
        miniPetBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        miniPetBadge.setTypeface(Typeface.DEFAULT_BOLD);
        miniPetBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable mpBg = new GradientDrawable();
        mpBg.setColor(Color.argb(42, 250, 204, 21));
        mpBg.setCornerRadius(dp(999));
        mpBg.setStroke(dp(1), Color.argb(105, 250, 204, 21));
        miniPetBadge.setBackground(mpBg);
        miniPetBadge.setOnClickListener(v -> switchTab(TAB_PET));
        navRow.addView(miniPetBadge);

        heroHeader.addView(navRow);

        // 6-Tab Horizontal Scrollable Strip
        tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tsLp.topMargin = dp(12);

        tabStripContainer = new LinearLayout(this);
        tabStripContainer.setOrientation(LinearLayout.HORIZONTAL);
        tabScroll.addView(tabStripContainer);
        heroHeader.addView(tabScroll, tsLp);

        rootLayout.addView(heroHeader);

        // Main Body Frame (ScrollView + Contextual FAB)
        FrameLayout bodyFrame = new FrameLayout(this);
        bodyFrame.setBackgroundColor(bodyColor);

        contentScroll = new ScrollView(this);
        contentScroll.setFillViewport(true);

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(dp(16), dp(16), dp(16), dp(88));
        contentScroll.addView(contentContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bodyFrame.addView(contentScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Contextual FAB
        fabButton = new Button(this);
        fabButton.setAllCaps(false);
        fabButton.setTextColor(Color.WHITE);
        fabButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        fabButton.setTypeface(Typeface.DEFAULT_BOLD);
        fabButton.setPadding(dp(20), dp(12), dp(20), dp(12));
        fabButton.setMinHeight(0);
        fabButton.setMinimumHeight(0);
        fabButton.setStateListAnimator(null);
        fabButton.setElevation(dp(8));
        GradientDrawable fabBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
        );
        fabBg.setCornerRadius(dp(999));
        fabButton.setBackground(fabBg);
        fabButton.setOnClickListener(v -> onFabClicked());

        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        fabLp.rightMargin = dp(18);
        fabLp.bottomMargin = dp(18);
        bodyFrame.addView(fabButton, fabLp);

        rootLayout.addView(bodyFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomInsetSpacer = new View(this);
        bottomInsetSpacer.setBackgroundColor(bodyColor);
        rootLayout.addView(bottomInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        setContentView(rootLayout);
        updateMiniPetBadge();
        rebuildTabStrip();
    }

    private void updateMiniPetBadge() {
        if (miniPetBadge == null) return;
        EEPetManager.PetState pet = EEPetManager.getState(this);
        miniPetBadge.setText("⚡ Lv." + pet.level + " · " + pet.batteryPercent + "%");
    }

    private void rebuildTabStrip() {
        if (tabStripContainer == null) return;
        tabStripContainer.removeAllViews();
        View selectedPill = null;
        for (int i = 0; i < TAB_LABELS.length; i++) {
            final int tabIdx = i;
            boolean selected = (i == activeTab);
            TextView pill = new TextView(this);
            pill.setText(TAB_LABELS[i]);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            pill.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            pill.setTextColor(selected ? Color.WHITE : Color.parseColor("#CBD5E1"));
            pill.setPadding(dp(13), dp(7), dp(13), dp(7));

            GradientDrawable bg = new GradientDrawable();
            if (selected) {
                bg.setColors(new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")});
                bg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                bg.setStroke(dp(1), Color.argb(120, 147, 197, 253));
                selectedPill = pill;
            } else {
                bg.setColor(Color.argb(30, 255, 255, 255));
                bg.setStroke(dp(1), Color.argb(42, 255, 255, 255));
            }
            bg.setCornerRadius(dp(999));
            pill.setBackground(bg);
            pill.setOnClickListener(v -> switchTab(tabIdx));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < TAB_LABELS.length - 1) lp.rightMargin = dp(8);
            tabStripContainer.addView(pill, lp);
        }
        if (tabScroll != null && selectedPill != null) {
            final View target = selectedPill;
            tabScroll.post(() -> {
                if (tabScroll == null) return;
                int scrollX = target.getLeft() - (tabScroll.getWidth() - target.getWidth()) / 2;
                tabScroll.smoothScrollTo(Math.max(0, scrollX), 0);
            });
        }
    }

    private void switchTab(int newTab) {
        if (activeTab == newTab) return;
        if (stickyNotesController != null) stickyNotesController.exitBatchMode();
        if (photoVaultController != null) photoVaultController.exitBatchMode();
        activeTab = newTab;
        rebuildTabStrip();
        renderActiveTab();
        updatePetShakeListener();
        if (contentScroll != null) {
            contentScroll.scrollTo(0, 0);
        }
    }

    private void updateFabForActiveTab() {
        if (fabButton == null) return;
        switch (activeTab) {
            case TAB_PET:
                fabButton.setVisibility(View.GONE);
                break;
            case TAB_COUNTDOWN:
                fabButton.setText("＋ 新增倒數");
                fabButton.setVisibility(View.VISIBLE);
                break;
            case TAB_CHECKLIST:
                fabButton.setText("＋ 新增項目");
                fabButton.setVisibility(View.VISIBLE);
                break;
            case TAB_SCHEDULE:
                fabButton.setText(weeklyScheduleMode ? "＋ 新增課程" : "＋ 新增考程");
                fabButton.setVisibility(View.VISIBLE);
                break;
            case TAB_NOTES:
                fabButton.setText("＋ 新增便利貼");
                fabButton.setVisibility(View.VISIBLE);
                break;
            case TAB_PHOTOS:
                fabButton.setText("＋ 匯入照片");
                fabButton.setVisibility(View.VISIBLE);
                break;
        }
    }

    private void onFabClicked() {
        switch (activeTab) {
            case TAB_COUNTDOWN:
                showCountdownEditor(null);
                break;
            case TAB_CHECKLIST:
                showChecklistEditor(null);
                break;
            case TAB_SCHEDULE:
                if (weeklyScheduleMode) {
                    showClassSlotEditor(null);
                } else {
                    showExamSessionEditor(null);
                }
                break;
            case TAB_NOTES:
                if (stickyNotesController != null) stickyNotesController.showNoteEditor(null);
                break;
            case TAB_PHOTOS:
                if (photoVaultController != null) photoVaultController.launchPhotoPicker();
                break;
        }
    }

    void renderActiveTab() {
        updateMiniPetBadge();
        updateFabForActiveTab();
        contentContainer.removeAllViews();
        if (stickyNotesController != null) stickyNotesController.clearTransientViews();
        if (photoVaultController != null) photoVaultController.clearTransientViews();
        petViewRef = null;
        petBackdropPillTv = null;
        petTitlePillTv = null;
        petGamificationSubTv = null;
        petArcadeCoinsTv = null;
        petBossMiniTv = null;
        petBossMiniBar = null;
        petStageTv = null;
        petBubbleTv = null;
        petAppearanceSummaryTv = null;
        petBatteryLabel = null;
        petBatteryBar = null;
        petExpLabel = null;
        petExpBar = null;
        petAntiSpamTv = null;
        petStreakValueTv = null;
        petMinutesValueTv = null;
        petPatsValueTv = null;
        petEvoRowsContainer = null;

        switch (activeTab) {
            case TAB_PET:
                renderPetTab();
                break;
            case TAB_COUNTDOWN:
                renderCountdownTab();
                break;
            case TAB_CHECKLIST:
                renderChecklistTab();
                break;
            case TAB_SCHEDULE:
                renderScheduleTab();
                break;
            case TAB_NOTES:
                if (stickyNotesController != null) stickyNotesController.renderNotesTab();
                break;
            case TAB_PHOTOS:
                if (photoVaultController != null) photoVaultController.renderPhotosTab();
                break;
        }
    }

    // ==================== TAB 0: EE 閃電電子寵物 (Lv.1~10 + 外觀自訂 + 防刷點) ====================

    private void renderPetTab() {
        EEPetManager.PetState pet = EEPetManager.getState(this);
        lastKnownPetLevel = pet.level;

        // 1. Hero Interactive Pet Stage Card
        LinearLayout stageCard = createCard(true);
        stageCard.setGravity(Gravity.CENTER_HORIZONTAL);
        stageCard.setPadding(dp(16), dp(16), dp(16), dp(18));

        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);

        TextView nameTv = new TextView(this);
        nameTv.setText(pet.name);
        nameTv.setTextColor(textPrimary());
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        nameCol.addView(nameTv);

        petStageTv = new TextView(this);
        petStageTv.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#2563EB"));
        petStageTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        petStageTv.setTypeface(Typeface.DEFAULT_BOLD);
        nameCol.addView(petStageTv);

        petTitlePillTv = new TextView(this);
        petTitlePillTv.setTextColor(Color.parseColor(darkMode ? "#FDE68A" : "#B45309"));
        petTitlePillTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        petTitlePillTv.setTypeface(Typeface.DEFAULT_BOLD);
        petTitlePillTv.setPadding(dp(8), dp(2), dp(8), dp(2));
        GradientDrawable tpBg = new GradientDrawable();
        tpBg.setColor(darkMode ? Color.argb(46, 245, 158, 11) : Color.parseColor("#FEF3C7"));
        tpBg.setCornerRadius(dp(999));
        tpBg.setStroke(dp(1), darkMode ? Color.argb(100, 251, 191, 36) : Color.parseColor("#FCD34D"));
        petTitlePillTv.setBackground(tpBg);
        petTitlePillTv.setVisibility(View.GONE);
        petTitlePillTv.setOnClickListener(v -> GamificationSheets.showQuestsAndBadgesSheet(
                this, darkMode, GamificationSheets.SECTION_BADGES, () -> refreshPetLiveViews(false)));
        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tpLp.topMargin = dp(4);
        nameCol.addView(petTitlePillTv, tpLp);

        headRow.addView(nameCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button styleBtn = createSmallChipButton("🎨 換裝", true);
        styleBtn.setOnClickListener(v -> showCustomizePetSheet());
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.rightMargin = dp(6);
        headRow.addView(styleBtn, sbLp);

        Button renameBtn = createSmallChipButton("✏️ 改名", false);
        renameBtn.setOnClickListener(v -> showRenamePetSheet(EEPetManager.getState(this).name));
        headRow.addView(renameBtn);
        stageCard.addView(headRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Speech Bubble
        petBubbleTv = new TextView(this);
        petBubbleTv.setTextColor(textPrimary());
        petBubbleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        petBubbleTv.setGravity(Gravity.CENTER);
        petBubbleTv.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bBg = new GradientDrawable();
        bBg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#EFF6FF"));
        bBg.setCornerRadius(dp(14));
        bBg.setStroke(dp(1), Color.parseColor(darkMode ? "#334155" : "#BFDBFE"));
        petBubbleTv.setBackground(bBg);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(12);
        stageCard.addView(petBubbleTv, bLp);

        // 60fps Animated Panoramic Pet Stage (Scenic Backdrop + Badass Customizable Gear!)
        FrameLayout stageFrame = new FrameLayout(this);
        petViewRef = new EEPetView(this);
        stageFrame.addView(petViewRef, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(244)));

        petBackdropPillTv = new TextView(this);
        petBackdropPillTv.setTextColor(Color.WHITE);
        petBackdropPillTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        petBackdropPillTv.setTypeface(Typeface.DEFAULT_BOLD);
        petBackdropPillTv.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable bpBg = new GradientDrawable();
        bpBg.setColor(Color.argb(150, 9, 15, 36));
        bpBg.setCornerRadius(dp(999));
        bpBg.setStroke(dp(1), Color.argb(72, 226, 232, 240));
        petBackdropPillTv.setBackground(bpBg);
        petBackdropPillTv.setOnClickListener(v -> showCustomizePetSheet());
        FrameLayout.LayoutParams bpLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        bpLp.leftMargin = dp(10);
        bpLp.topMargin = dp(10);
        stageFrame.addView(petBackdropPillTv, bpLp);

        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(244));
        pvLp.topMargin = dp(12);
        pvLp.bottomMargin = dp(6);
        stageCard.addView(stageFrame, pvLp);

        // Quick Customize Appearance Strip (tappable!)
        LinearLayout styleSummaryRow = new LinearLayout(this);
        styleSummaryRow.setOrientation(LinearLayout.HORIZONTAL);
        styleSummaryRow.setGravity(Gravity.CENTER_VERTICAL);
        styleSummaryRow.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable ssBg = new GradientDrawable();
        ssBg.setColor(Color.parseColor(darkMode ? "#162035" : "#F8FAFC"));
        ssBg.setCornerRadius(dp(12));
        ssBg.setStroke(dp(1), borderColor());
        styleSummaryRow.setBackground(ssBg);
        styleSummaryRow.setOnClickListener(v -> showCustomizePetSheet());

        petAppearanceSummaryTv = new TextView(this);
        petAppearanceSummaryTv.setTextColor(textSecondary());
        petAppearanceSummaryTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        styleSummaryRow.addView(petAppearanceSummaryTv,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView editStyleCue = new TextView(this);
        editStyleCue.setText("換裝＆背景 ›");
        editStyleCue.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#2563EB"));
        editStyleCue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        editStyleCue.setTypeface(Typeface.DEFAULT_BOLD);
        styleSummaryRow.addView(editStyleCue);
        stageCard.addView(styleSummaryRow, createMarginLp(0, dp(4), 0, dp(8)));

        TextView tapHint = new TextView(this);
        tapHint.setText("👆 點點互動・📱 搖一搖手機觸發電寶暈眩彩蛋！｜刷題、餵食與討伐魔王升最快");
        tapHint.setTextColor(textSecondary());
        tapHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tapHint.setGravity(Gravity.CENTER);
        stageCard.addView(tapHint);

        contentContainer.addView(stageCard);

        // 1.15. v1.7.0 Fun Arcade Hub Card: Energy Coins, Weekly Boss Raid, Fortune & Wheel, Snack Shop, Secret Room, Widget Skins
        contentContainer.addView(buildFunArcadeCard());

        // 1.2. Gamification Hub Card: Daily Quests + Lightning Blind Box (Christmas Limited!) + Achievement Wall & Battle Card
        contentContainer.addView(buildGamificationHubCard());

        // 1.5. Admin-Only Pet EXP Self-Service Panel (shown ONLY when logged into a website admin account!)
        if (EEPetManager.isAdminSession(this)) {
            contentContainer.addView(buildAdminPetExpCard());
        }

        // 2. Quiz-Side Floating Companion Switch Card
        LinearLayout companionCard = createCard(false);
        LinearLayout compRow = new LinearLayout(this);
        compRow.setOrientation(LinearLayout.HORIZONTAL);
        compRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout compCol = new LinearLayout(this);
        compCol.setOrientation(LinearLayout.VERTICAL);

        TextView compTitle = new TextView(this);
        compTitle.setText("🎮 寫題目時隨身陪伴");
        compTitle.setTextColor(textPrimary());
        compTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        compTitle.setTypeface(Typeface.DEFAULT_BOLD);
        compCol.addView(compTitle);

        TextView compDesc = new TextView(this);
        compDesc.setText("進入任何題庫時自動浮現在畫面旁，可拖曳移動、答對／答錯即時幫你加油並賺經驗值！");
        compDesc.setTextColor(textSecondary());
        compDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        compDesc.setLineSpacing(dp(2), 1f);
        compCol.addView(compDesc, createMarginLp(0, dp(2), dp(10), 0));
        compRow.addView(compCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch compSwitch = new Switch(this);
        compSwitch.setChecked(EEPetManager.isCompanionEnabled(this));
        compSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            EEPetManager.setCompanionEnabled(this, isChecked);
            Toast.makeText(this, isChecked
                    ? "⚡ 已開啟寫題陪伴！打開題庫就能看到小寵物喔"
                    : "已關閉寫題陪伴", Toast.LENGTH_SHORT).show();
        });
        compRow.addView(compSwitch);
        companionCard.addView(compRow);
        contentContainer.addView(companionCard);

        // 3. Status Gauges Card (Battery + EXP + Anti-Spam Daily Caps + Mini Stats)
        LinearLayout metersCard = createCard(false);

        petBatteryLabel = new TextView(this);
        petBatteryLabel.setTextColor(textPrimary());
        petBatteryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        petBatteryLabel.setTypeface(Typeface.DEFAULT_BOLD);
        metersCard.addView(petBatteryLabel);

        petBatteryBar = createProgressBar(pet.batteryPercent, 100, "#2563EB");
        LinearLayout.LayoutParams bbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        bbLp.topMargin = dp(6);
        bbLp.bottomMargin = dp(14);
        metersCard.addView(petBatteryBar, bbLp);

        petExpLabel = new TextView(this);
        petExpLabel.setTextColor(textPrimary());
        petExpLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        petExpLabel.setTypeface(Typeface.DEFAULT_BOLD);
        metersCard.addView(petExpLabel);

        petExpBar = createProgressBar(0, 100, "#6366F1");
        LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        ebLp.topMargin = dp(6);
        ebLp.bottomMargin = dp(10);
        metersCard.addView(petExpBar, ebLp);

        petAntiSpamTv = new TextView(this);
        petAntiSpamTv.setTextColor(textSecondary());
        petAntiSpamTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        petAntiSpamTv.setPadding(dp(11), dp(7), dp(11), dp(7));
        GradientDrawable asBg = new GradientDrawable();
        asBg.setColor(Color.parseColor(darkMode ? "#162035" : "#F8FAFC"));
        asBg.setCornerRadius(dp(10));
        asBg.setStroke(dp(1), borderColor());
        petAntiSpamTv.setBackground(asBg);
        metersCard.addView(petAntiSpamTv, createMarginLp(0, 0, 0, dp(12)));

        LinearLayout statRow = new LinearLayout(this);
        statRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView[] streakOut = new TextView[1];
        TextView[] minOut = new TextView[1];
        TextView[] patOut = new TextView[1];
        statRow.addView(createMiniStatBox("🔥 連續打卡", "0 天", streakOut),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statRow.addView(createSpacer(dp(8), 1));
        statRow.addView(createMiniStatBox("⏱️ 累計刷題", "0 分鐘", minOut),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statRow.addView(createSpacer(dp(8), 1));
        statRow.addView(createMiniStatBox("👋 總互動", "0 次", patOut),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        petStreakValueTv = streakOut[0];
        petMinutesValueTv = minOut[0];
        petPatsValueTv = patOut[0];
        metersCard.addView(statRow);

        contentContainer.addView(metersCard);

        // 4. Evolution Roadmap Card (All 15 Stages Lv.1 ~ Lv.15!) + Codex Story & Base Photo Bar
        LinearLayout evoCard = createCard(false);
        TextView evoTitle = new TextView(this);
        evoTitle.setText("⚡ 進化圖鑑（Lv.1 ～ Lv.15・點擊已解鎖形態可設為外觀）");
        evoTitle.setTextColor(textPrimary());
        evoTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        evoTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.bottomMargin = dp(8);
        evoCard.addView(evoTitle, etLp);

        LinearLayout codexBar = new LinearLayout(this);
        codexBar.setOrientation(LinearLayout.HORIZONTAL);

        Button codexBtn = createSmallChipButton("📖 15階圖鑑故事", true);
        codexBtn.setOnClickListener(v -> PetCodexAndPhotoSheet.showCodexSheet(this, () -> {
            if (petViewRef != null) petViewRef.triggerCelebration();
            refreshPetLiveViews(false);
        }));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        cbLp.rightMargin = dp(6);
        codexBar.addView(codexBtn, cbLp);

        Button photoBtn = createSmallChipButton("📸 基地合照", false);
        photoBtn.setOnClickListener(v -> PetCodexAndPhotoSheet.shareBasePhotoAsync(this, darkMode, lastPetQuote));
        LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        phLp.rightMargin = dp(6);
        codexBar.addView(photoBtn, phLp);

        Button quoteBtn = createSmallChipButton("💬 換語錄", false);
        quoteBtn.setOnClickListener(v -> {
            EEPetManager.PetState curP = EEPetManager.getState(this);
            lastPetQuote = EEPetManager.getContextualQuote(this, curP);
            if (petBubbleTv != null) petBubbleTv.setText(lastPetQuote);
            if (petViewRef != null) petViewRef.triggerReaction(EEPetView.REACTION_NORMAL);
            SoundFxManager.playPetPat(this);
        });
        codexBar.addView(quoteBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f));
        evoCard.addView(codexBar, createMarginLp(0, 0, 0, dp(10)));

        petEvoRowsContainer = new LinearLayout(this);
        petEvoRowsContainer.setOrientation(LinearLayout.VERTICAL);
        evoCard.addView(petEvoRowsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        contentContainer.addView(evoCard);

        // Live Pet Tap Binding with anti-spam feedback!
        petViewRef.setOnPetTapListener(() -> {
            EEPetManager.TapResult res = EEPetManager.onPetTappedDetailed(this);
            lastPetQuote = res.quote;
            if (res.spamBlocked) {
                petViewRef.triggerReaction(EEPetView.REACTION_WRONG);
                SoundFxManager.playPetPat(this);
            } else if (res.leveledUp) {
                petViewRef.triggerReaction(EEPetView.REACTION_CORRECT);
                SoundFxManager.playLevelUp(this);
                Toast.makeText(this, "🎉 進化解鎖！Lv." + res.newLevel + " "
                        + EEPetManager.STAGE_TITLES[res.newLevel - 1] + " ⚡", Toast.LENGTH_LONG).show();
            } else {
                SoundFxManager.playPetPat(this);
            }
            refreshPetLiveViews(true);
        });

        refreshPetLiveViews(false);
    }

    private void refreshPetLiveViews(boolean fromTap) {
        if (petViewRef == null) return;
        EEPetManager.PetState pet = EEPetManager.getState(this);
        StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(this);
        lastKnownPetLevel = pet.level;

        int displayLevel = pet.effectiveDisplayLevel();
        int backdropLv = pet.effectiveBackdropLevel();
        int headId = pet.effectiveHeadStyle();
        int backId = pet.effectiveBackStyle();
        boolean isCustomFormLocked = (pet.appearance.equippedFormLv >= 1
                && pet.appearance.equippedFormLv <= pet.level
                && pet.appearance.equippedFormLv != pet.level);

        petViewRef.updateState(pet, darkMode, displayLevel);
        petViewRef.setRoomDecorMask(FunArcadeManager.getEquippedDecorMask(this));

        if (petArcadeCoinsTv != null) {
            petArcadeCoinsTv.setText("⚡ " + FunArcadeManager.getCoins(this) + " 幣");
        }
        if (petBossMiniTv != null && petBossMiniBar != null) {
            FunArcadeManager.BossState bs = FunArcadeManager.getBossState(this);
            petBossMiniTv.setText("⚔️ " + bs.boss.emoji + " Lv." + bs.tier + " " + bs.boss.name
                    + " · HP " + bs.currentHp + "/" + bs.maxHp
                    + (bs.dailyUltAvailable ? "（⚡必殺技就緒）" : ""));
            updateProgressBar(petBossMiniBar, bs.currentHp, Math.max(1, bs.maxHp), "#F43F5E");
        }

        if (petBackdropPillTv != null) {
            petBackdropPillTv.setText(EEPetManager.STAGE_BACKDROP_NAMES[backdropLv - 1]);
        }
        if (petTitlePillTv != null) {
            String titleLbl = GamificationManager.getEquippedTitleLabel(this);
            if (titleLbl != null && !titleLbl.isEmpty()) {
                petTitlePillTv.setText("👑 " + titleLbl);
                petTitlePillTv.setVisibility(View.VISIBLE);
            } else {
                petTitlePillTv.setVisibility(View.GONE);
            }
        }
        if (petGamificationSubTv != null) {
            boolean isAdmin = EEPetManager.isAdminSession(this);
            int tickets = GamificationManager.getGachaTickets(this);
            int claimable = GamificationManager.countClaimableQuestRewards(this);
            int badgeCnt = GamificationManager.getUnlockedBadgeIds(this).size();
            String ticketText = isAdmin ? "👑 無限抽" : ("🎟️ " + tickets + " 抽");
            String questHint = claimable > 0 ? (" · ✨ " + claimable + " 項任務可領") : "";
            petGamificationSubTv.setText(ticketText + questHint
                    + " · 🏆 成就 " + badgeCnt + "/" + GamificationManager.BADGES.length
                    + " · 🎁 圖鑑 " + GamificationManager.getUnlockedActivePoolCount(this)
                    + "/" + GamificationManager.getActiveGachaPoolCount());
        }
        if (petStageTv != null) {
            String baseText = "Lv." + pet.level + "  " + pet.stageTitle
                    + (pet.supercharged ? " · ⚡ 超載中" : (pet.sleepy ? " · 💤 電力偏低" : " · 穩定供電"));
            petStageTv.setText(isCustomFormLocked ? (baseText + "（套裝 Lv." + displayLevel + "）") : baseText);
        }
        if (petBubbleTv != null) {
            if (!fromTap && lastPetQuote == null) {
                lastPetQuote = EEPetManager.getContextualQuote(this, pet);
            }
            petBubbleTv.setText(lastPetQuote != null ? lastPetQuote : EEPetManager.getContextualQuote(this, pet));
        }
        if (petAppearanceSummaryTv != null) {
            StringBuilder sum = new StringBuilder();
            sum.append(EEPetManager.STAGE_BACKDROP_NAMES[backdropLv - 1]);
            if (headId >= 2 && headId < EEPetManager.HEAD_STYLE_NAMES.length) {
                sum.append(" · ").append(EEPetManager.HEAD_STYLE_NAMES[headId]);
            }
            if (backId >= 2 && backId < EEPetManager.BACK_STYLE_NAMES.length) {
                sum.append(" · ").append(EEPetManager.BACK_STYLE_NAMES[backId]);
            }
            if (headId <= 1 && backId <= 1) {
                sum.append(" · ").append(EEPetManager.BODY_STYLE_NAMES[pet.appearance.bodyStyle]);
            }
            petAppearanceSummaryTv.setText(sum.toString());
        }
        if (petBatteryLabel != null) {
            petBatteryLabel.setText("🔋 電池狀態  " + pet.batteryPercent + "%");
        }
        if (petBatteryBar != null) {
            String batteryColor = pet.batteryPercent >= 80 ? "#F59E0B"
                    : (pet.batteryPercent < 30 ? "#EF4444" : "#2563EB");
            updateProgressBar(petBatteryBar, pet.batteryPercent, 100, batteryColor);
        }
        boolean maxLv = pet.level >= EEPetManager.MAX_LEVEL;
        if (petExpLabel != null) {
            petExpLabel.setText(maxLv
                    ? ("🌠 已達傳說最高階 Lv." + EEPetManager.MAX_LEVEL + "！總經驗值 " + pet.totalExp + " EXP")
                    : ("✨ 進化經驗值  " + pet.currentLevelExp + " / " + pet.nextLevelExp + " EXP（總計 " + pet.totalExp + "）"));
        }
        if (petExpBar != null) {
            updateProgressBar(petExpBar, maxLv ? 100 : pet.currentLevelExp, maxLv ? 100 : pet.nextLevelExp, "#6366F1");
        }
        if (petAntiSpamTv != null) {
            petAntiSpamTv.setText("🛡️ 防刷點統計：今日摸摸獎勵 " + pet.dailyPatRewardsUsed + "/" + pet.dailyPatRewardsMax
                    + " 次  •  今日寫題經驗 " + pet.dailyQuizExpEarned + "/" + pet.dailyQuizExpMax + " EXP");
        }
        if (petStreakValueTv != null) petStreakValueTv.setText(stats.currentStreak + " 天");
        if (petMinutesValueTv != null) petMinutesValueTv.setText(stats.totalMinutes + " 分鐘");
        if (petPatsValueTv != null) petPatsValueTv.setText(pet.totalPats + " 次");

        rebuildEvolutionRoadmap(pet, displayLevel);
        updateMiniPetBadge();
        HYJHomeWidgetProvider.requestUpdate(this);
    }

    private LinearLayout buildFunArcadeCard() {
        FunArcadeManager.ensureInitialized(this);

        LinearLayout card = createCard(false);
        GradientDrawable cBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                darkMode
                        ? new int[]{Color.parseColor("#112138"), Color.parseColor("#1E1B4B")}
                        : new int[]{Color.parseColor("#EFF6FF"), Color.parseColor("#FDF2F8")}
        );
        cBg.setCornerRadius(dp(18));
        cBg.setStroke(dp(1), Color.parseColor(darkMode ? "#3B82F6" : "#BFDBFE"));
        card.setBackground(cBg);

        // Header + Energy Coins Pill
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView head = new TextView(this);
        head.setText("🎮 電寶互動遊樂場");
        head.setTextColor(textPrimary());
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        petArcadeCoinsTv = new TextView(this);
        petArcadeCoinsTv.setTextColor(Color.parseColor(darkMode ? "#FEF08A" : "#B45309"));
        petArcadeCoinsTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        petArcadeCoinsTv.setTypeface(Typeface.DEFAULT_BOLD);
        petArcadeCoinsTv.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable coinBg = new GradientDrawable();
        coinBg.setColor(Color.parseColor(darkMode ? "#33FACC15" : "#FEF3C7"));
        coinBg.setCornerRadius(dp(999));
        coinBg.setStroke(dp(1), Color.parseColor("#F59E0B"));
        petArcadeCoinsTv.setBackground(coinBg);
        topRow.addView(petArcadeCoinsTv);
        card.addView(topRow, createMarginLp(0, 0, 0, dp(8)));

        // Tappable Weekly Boss Raid Mini HP Bar Strip
        LinearLayout bossStrip = new LinearLayout(this);
        bossStrip.setOrientation(LinearLayout.VERTICAL);
        bossStrip.setPadding(dp(12), dp(9), dp(12), dp(10));
        GradientDrawable bsBg = new GradientDrawable();
        bsBg.setColor(Color.parseColor(darkMode ? "#2631103F" : "#FFF1F2"));
        bsBg.setCornerRadius(dp(13));
        bsBg.setStroke(dp(1), Color.parseColor(darkMode ? "#9F1239" : "#FECDD3"));
        bossStrip.setBackground(bsBg);
        bossStrip.setOnClickListener(v -> FunArcadeSheets.showBossRaidSheet(
                this, darkMode, () -> refreshPetLiveViews(false)));

        petBossMiniTv = new TextView(this);
        petBossMiniTv.setTextColor(Color.parseColor(darkMode ? "#FDA4AF" : "#BE123C"));
        petBossMiniTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        petBossMiniTv.setTypeface(Typeface.DEFAULT_BOLD);
        bossStrip.addView(petBossMiniTv);

        petBossMiniBar = createProgressBar(100, 100, "#F43F5E");
        LinearLayout.LayoutParams bossBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        bossBarLp.topMargin = dp(6);
        bossStrip.addView(petBossMiniBar, bossBarLp);
        card.addView(bossStrip, createMarginLp(0, 0, 0, dp(10)));

        // Row 1: Fortune Slip & Lucky Wheel + Snack Shop
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);

        Button fortuneWheelBtn = createSmallChipButton("🏮 靈籤＆轉盤", true);
        fortuneWheelBtn.setOnClickListener(v -> FunArcadeSheets.showFortuneAndWheelSheet(
                this, darkMode, FunArcadeSheets.TAB_FORTUNE, () -> refreshPetLiveViews(false)));
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r1Lp.rightMargin = dp(6);
        row1.addView(fortuneWheelBtn, r1Lp);

        Button snackBtn = createSmallChipButton("🛍️ 商店＆返場", false);
        snackBtn.setOnClickListener(v -> FunArcadeSheets.showSnackShopSheet(
                this, darkMode, FunArcadeSheets.SHOP_TAB_SNACKS, (petQuote, leveledUp) -> {
                    lastPetQuote = petQuote;
                    if (petViewRef != null) {
                        petViewRef.triggerReaction(EEPetView.REACTION_EAT);
                    }
                    refreshPetLiveViews(true);
                }, () -> refreshPetLiveViews(false)));
        row1.addView(snackBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row1, createMarginLp(0, 0, 0, dp(7)));

        // Row 2: Secret Room Decor + Live Desktop Widget Skins
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);

        Button roomBtn = createSmallChipButton("🏠 秘密基地", false);
        roomBtn.setOnClickListener(v -> FunArcadeSheets.showRoomDecorSheet(
                this, darkMode, () -> refreshPetLiveViews(false)));
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r2Lp.rightMargin = dp(6);
        row2.addView(roomBtn, r2Lp);

        Button widgetBtn = createSmallChipButton("🎨 桌面動態＆皮膚", false);
        widgetBtn.setOnClickListener(v -> FunArcadeSheets.showWidgetCustomizerSheet(
                this, darkMode, () -> refreshPetLiveViews(false)));
        row2.addView(widgetBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row2, createMarginLp(0, 0, 0, dp(7)));

        // Row 3: Overclock Lab & Tap Skills + Global Rankings
        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);

        Button powerupBtn = createSmallChipButton("🧪 超頻＆招式", true);
        powerupBtn.setOnClickListener(v -> PowerupSheets.showOverclockAndSkillsSheet(
                this, darkMode, PowerupSheets.TAB_LAB, () -> refreshPetLiveViews(false)));
        LinearLayout.LayoutParams r3Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r3Lp.rightMargin = dp(6);
        row3.addView(powerupBtn, r3Lp);

        Button rankingsBtn = createSmallChipButton("🏟️ 全站戰力榜", false);
        rankingsBtn.setOnClickListener(v -> OnlineArcadeSheets.showRankingsSheet(this, darkMode));
        row3.addView(rankingsBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row3, createMarginLp(0, 0, 0, dp(7)));

        // Row 4: Shared World Boss Co-op + Redeem Gift Codes
        LinearLayout row4 = new LinearLayout(this);
        row4.setOrientation(LinearLayout.HORIZONTAL);

        Button worldBossBtn = createSmallChipButton("🐉 全服世界王", true);
        worldBossBtn.setOnClickListener(v -> OnlineArcadeSheets.showWorldBossSheet(
                this, darkMode, () -> refreshPetLiveViews(false)));
        LinearLayout.LayoutParams r4Lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r4Lp.rightMargin = dp(6);
        row4.addView(worldBossBtn, r4Lp);

        Button redeemBtn = createSmallChipButton("🎁 序號兌換", false);
        redeemBtn.setOnClickListener(v -> OnlineArcadeSheets.showRedeemCodeSheet(
                this, darkMode, () -> refreshPetLiveViews(false)));
        row4.addView(redeemBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row4);

        return card;
    }

    private LinearLayout buildGamificationHubCard() {
        GamificationManager.ensureInitialized(this);
        GamificationManager.evaluateAndUnlockAchievements(this);

        LinearLayout card = createCard(false);
        GradientDrawable cBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                darkMode
                        ? new int[]{Color.parseColor("#181C3A"), Color.parseColor("#2A183B")}
                        : new int[]{Color.parseColor("#FFFBEB"), Color.parseColor("#F5F3FF")}
        );
        cBg.setCornerRadius(dp(18));
        cBg.setStroke(dp(1), Color.parseColor(darkMode ? "#6D28D9" : "#FDE68A"));
        card.setBackground(cBg);

        TextView head = new TextView(this);
        head.setText("🎁 每日小任務 · 雷電盲盒 · 成就戰績");
        head.setTextColor(textPrimary());
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(head);

        petGamificationSubTv = new TextView(this);
        petGamificationSubTv.setTextColor(Color.parseColor(darkMode ? "#FDE68A" : "#B45309"));
        petGamificationSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        petGamificationSubTv.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(petGamificationSubTv, createMarginLp(0, dp(3), 0, dp(10)));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        Button gachaBtn = createSmallChipButton("⚡ 雷電盲盒", true);
        gachaBtn.setOnClickListener(v -> GamificationSheets.showBlindBoxSheet(
                this, darkMode, () -> refreshPetLiveViews(false)));
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        gLp.rightMargin = dp(6);
        btnRow.addView(gachaBtn, gLp);

        Button questBtn = createSmallChipButton("📋 每日任務", false);
        questBtn.setOnClickListener(v -> GamificationSheets.showQuestsAndBadgesSheet(
                this, darkMode, GamificationSheets.SECTION_QUESTS, () -> refreshPetLiveViews(false)));
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        qLp.rightMargin = dp(6);
        btnRow.addView(questBtn, qLp);

        Button badgeBtn = createSmallChipButton("🏆 成就＆圖卡", false);
        badgeBtn.setOnClickListener(v -> GamificationSheets.showQuestsAndBadgesSheet(
                this, darkMode, GamificationSheets.SECTION_BADGES, () -> refreshPetLiveViews(false)));
        btnRow.addView(badgeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(btnRow);
        return card;
    }

    private void rebuildEvolutionRoadmap(EEPetManager.PetState pet, int displayLevel) {
        if (petEvoRowsContainer == null) return;
        petEvoRowsContainer.removeAllViews();

        for (int i = 0; i < EEPetManager.MAX_LEVEL; i++) {
            final int stageLv = i + 1;
            boolean unlocked = pet.level >= stageLv;
            boolean isCurrent = pet.level == stageLv;
            boolean isShowing = displayLevel == stageLv;
            boolean isHighTier = stageLv >= 6;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable rBg = new GradientDrawable();
            if (isShowing) {
                rBg.setColor(darkMode ? Color.argb(62, 59, 130, 246) : Color.parseColor("#DBEAFE"));
                rBg.setStroke(dp(1), Color.parseColor("#3B82F6"));
            } else if (unlocked) {
                rBg.setColor(darkMode ? Color.argb(30, 16, 185, 129) : Color.parseColor("#ECFDF5"));
                rBg.setStroke(dp(1), darkMode ? Color.argb(72, 52, 211, 153) : Color.parseColor("#A7F3D0"));
            } else if (isHighTier) {
                rBg.setColor(darkMode ? Color.argb(28, 139, 92, 246) : Color.parseColor("#F5F3FF"));
                rBg.setStroke(dp(1), darkMode ? Color.argb(56, 167, 139, 250) : Color.parseColor("#DDD6FE"));
            } else {
                rBg.setColor(Color.parseColor(darkMode ? "#162035" : "#F8FAFC"));
                rBg.setStroke(dp(1), borderColor());
            }
            rBg.setCornerRadius(dp(13));
            row.setBackground(rBg);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);

            TextView stName = new TextView(this);
            stName.setText(EEPetManager.STAGE_ICONS[i] + "  Lv." + stageLv + " " + EEPetManager.STAGE_TITLES[i]);
            stName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            stName.setTypeface(isShowing || isCurrent || isHighTier ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            stName.setTextColor(unlocked ? textPrimary() : textSecondary());
            textCol.addView(stName);

            TextView traitTv = new TextView(this);
            traitTv.setText(EEPetManager.STAGE_TRAITS[i]);
            traitTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            traitTv.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#2563EB"));
            textCol.addView(traitTv, createMarginLp(0, dp(2), 0, 0));

            TextView loreTv = new TextView(this);
            loreTv.setText(unlocked
                    ? ("「" + EEPetManager.STAGE_LORE[i] + "」")
                    : ("📖 解鎖後可閱讀 Lv." + stageLv + " 專屬進化故事"));
            loreTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
            loreTv.setTextColor(textSecondary());
            loreTv.setLineSpacing(dp(2), 1f);
            textCol.addView(loreTv, createMarginLp(0, dp(4), 0, 0));

            row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView badge = new TextView(this);
            if (!unlocked) {
                badge.setText("🔒 " + EEPetManager.LEVEL_EXP_THRESHOLDS[i] + " EXP");
                badge.setTextColor(Color.parseColor(isHighTier
                        ? (darkMode ? "#C4B5FD" : "#6D28D9")
                        : (darkMode ? "#94A3B8" : "#64748B")));
            } else if (isCurrent && isShowing) {
                badge.setText("⚡ 使用中");
                badge.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));
            } else if (isShowing) {
                badge.setText("🎨 套裝中");
                badge.setTextColor(Color.parseColor(darkMode ? "#FEF08A" : "#B45309"));
            } else {
                badge.setText(isCurrent ? "⚡ 切回最高" : "✓ 套用套裝");
                badge.setTextColor(Color.parseColor(darkMode ? "#6EE7B7" : "#047857"));
            }
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(badge);

            row.setOnClickListener(v -> {
                if (!unlocked) {
                    int need = Math.max(0, EEPetManager.LEVEL_EXP_THRESHOLDS[stageLv - 1] - pet.totalExp);
                    Toast.makeText(this, "再累積 " + need + " EXP 即可解鎖「Lv." + stageLv + " "
                            + EEPetManager.STAGE_TITLES[stageLv - 1] + "」背景與配件 ⚡", Toast.LENGTH_SHORT).show();
                    return;
                }
                int targetForm = (stageLv == pet.level) ? 0 : stageLv;
                EEPetManager.PetAppearance curAp = pet.appearance;
                EEPetManager.saveAppearance(this, curAp.colorTheme, curAp.bodyStyle, curAp.eyeStyle,
                        0, targetForm, 0, 0, 0);
                if (petViewRef != null) {
                    petViewRef.triggerCelebration();
                }
                refreshPetLiveViews(false);
                int bgIdx = EEPetManager.defaultBackdropForLevel(stageLv) - 1;
                Toast.makeText(this, targetForm == 0
                        ? "⚡ 已切回目前最高階段背景與專屬套裝"
                        : ("🎨 已切換為 Lv." + stageLv + "「" + EEPetManager.STAGE_BACKDROP_NAMES[bgIdx] + "」套裝"),
                        Toast.LENGTH_SHORT).show();
            });

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < EEPetManager.MAX_LEVEL - 1) rowLp.bottomMargin = dp(6);
            petEvoRowsContainer.addView(row, rowLp);
        }
    }

    /**
     * Interactive 6-slot Pet Customizer Bottom Sheet:
     * Pinned panoramic live preview + independent pickers for Stage Backdrop, Headgear, Back Gear,
     * Body Silhouette, Color Theme, and Eye Style (supports live previewing locked rewards!).
     */
    private void showCustomizePetSheet() {
        if (isFinishing() || isDestroyed()) return;
        final EEPetManager.PetState pet = EEPetManager.getState(this);
        final int[] bgSel = {pet.appearance.backgroundStyle};     // 0=auto, 1..20
        final int[] headSel = {pet.appearance.headStyle};         // 0=auto, 1=none, 2..16
        final int[] backSel = {pet.appearance.backStyle};         // 0=auto, 1=none, 2..17
        final int[] bodySel = {pet.appearance.bodyStyle};         // 0..3
        final int[] colorSel = {pet.appearance.colorTheme};       // 0..8
        final int[] eyeSel = {pet.appearance.eyeStyle};           // 0..3
        final int[] bgEq = {pet.appearance.backgroundStyle};
        final int[] headEq = {pet.appearance.headStyle};
        final int[] backEq = {pet.appearance.backStyle};
        final int[] bodyEq = {pet.appearance.bodyStyle};
        final int[] colorEq = {pet.appearance.colorTheme};
        final int[] eyeEq = {pet.appearance.eyeStyle};
        final int equippedForm = pet.appearance.equippedFormLv;
        final int baseDispLv = pet.effectiveDisplayLevel();

        // 0: Backdrops
        final int bgCount = EEPetManager.MAX_BACKDROP_ID + 1;
        final String[] bgLabels = new String[bgCount];
        final boolean[] bgUnlocked = new boolean[bgCount];
        final String[] bgLockTag = new String[bgCount];
        bgLabels[0] = "⚡ 依等級自動";
        bgUnlocked[0] = true;
        bgLockTag[0] = "";
        for (int i = 1; i < bgCount; i++) {
            bgLabels[i] = EEPetManager.STAGE_BACKDROP_NAMES[i - 1];
            bgUnlocked[i] = GamificationManager.isBackdropUnlocked(this, i, pet.level);
            int reqBgLv = EEPetManager.backdropUnlockLevel(i);
            bgLockTag[i] = (reqBgLv > 0) ? ("Lv." + reqBgLv)
                    : GamificationManager.lockSourceLabelForLoot(GamificationManager.SLOT_BACKDROP, i);
        }

        // 1: Headgear
        final int headCount = EEPetManager.HEAD_STYLE_NAMES.length;
        final boolean[] headUnlocked = new boolean[headCount];
        final String[] headLockTag = new String[headCount];
        for (int i = 0; i < headCount; i++) {
            headUnlocked[i] = GamificationManager.isHeadUnlocked(this, i, pet.level);
            int req = EEPetManager.HEAD_UNLOCK_LEVELS[i];
            headLockTag[i] = (req < 0)
                    ? GamificationManager.lockSourceLabelForLoot(GamificationManager.SLOT_HEAD, i)
                    : ("Lv." + req);
        }

        // 2: Back Gear
        final int backCount = EEPetManager.BACK_STYLE_NAMES.length;
        final boolean[] backUnlocked = new boolean[backCount];
        final String[] backLockTag = new String[backCount];
        for (int i = 0; i < backCount; i++) {
            backUnlocked[i] = GamificationManager.isBackUnlocked(this, i, pet.level);
            int req = EEPetManager.BACK_UNLOCK_LEVELS[i];
            backLockTag[i] = (req < 0)
                    ? GamificationManager.lockSourceLabelForLoot(GamificationManager.SLOT_BACK, i)
                    : ("Lv." + req);
        }

        // 3: Body Style (all free)
        final int bodyCount = EEPetManager.BODY_STYLE_NAMES.length;
        final boolean[] bodyUnlocked = new boolean[bodyCount];
        final String[] bodyLockTag = new String[bodyCount];
        for (int i = 0; i < bodyCount; i++) {
            bodyUnlocked[i] = true;
            bodyLockTag[i] = "";
        }

        // 4: Color Themes (0..5 free, 6..8 blind-box/legacy)
        final int colorCount = EEPetManager.COLOR_THEME_NAMES.length;
        final boolean[] colorUnlocked = new boolean[colorCount];
        final String[] colorLockTag = new String[colorCount];
        for (int i = 0; i < colorCount; i++) {
            colorUnlocked[i] = GamificationManager.isColorThemeUnlocked(this, i);
            colorLockTag[i] = (i <= 5) ? ""
                    : GamificationManager.lockSourceLabelForLoot(GamificationManager.SLOT_COLOR, i);
        }

        // 5: Eyes (all free)
        final int eyeCount = EEPetManager.EYE_STYLE_NAMES.length;
        final boolean[] eyeUnlocked = new boolean[eyeCount];
        final String[] eyeLockTag = new String[eyeCount];
        for (int i = 0; i < eyeCount; i++) {
            eyeUnlocked[i] = true;
            eyeLockTag[i] = "";
        }

        final String[] catTitles = {
                "🌌 舞台背景", "👑 頭飾配件", "⚔️ 背飾／光武",
                "🛡️ 機體樣態", "🎨 配色主題", "👀 眼部護目鏡"
        };
        final String[][] allLabels = {bgLabels, EEPetManager.HEAD_STYLE_NAMES, EEPetManager.BACK_STYLE_NAMES,
                EEPetManager.BODY_STYLE_NAMES, EEPetManager.COLOR_THEME_NAMES, EEPetManager.EYE_STYLE_NAMES};
        final boolean[][] allUnlocked = {bgUnlocked, headUnlocked, backUnlocked, bodyUnlocked, colorUnlocked, eyeUnlocked};
        final String[][] allLockTags = {bgLockTag, headLockTag, backLockTag, bodyLockTag, colorLockTag, eyeLockTag};
        final int[][] allSel = {bgSel, headSel, backSel, bodySel, colorSel, eyeSel};
        final int[][] allEq = {bgEq, headEq, backEq, bodyEq, colorEq, eyeEq};

        final Dialog sheet = createBottomSheetDialog();
        final java.util.HashMap<String, Bitmap> thumbCache = new java.util.HashMap<>();
        final java.util.ArrayList<ImageView> boundThumbs = new java.util.ArrayList<>();
        final int[] selectedCat = {-1}; // -1 = Step 1 (category grid), 0..5 = Step 2 (items grid)
        final boolean[] onlyOwned = {false};

        LinearLayout outerRoot = new LinearLayout(this);
        outerRoot.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(darkMode ? "#111827" : "#FFFFFF"));
        float r = dp(24);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        if (darkMode) {
            bg.setStroke(dp(1), Color.argb(38, 226, 232, 240));
        }
        outerRoot.setBackground(bg);

        // Fixed Top Header + Live Animated Preview Stage
        LinearLayout topArea = new LinearLayout(this);
        topArea.setOrientation(LinearLayout.VERTICAL);
        topArea.setPadding(dp(18), dp(10), dp(18), dp(8));

        View handle = new View(this);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor(darkMode ? "#475569" : "#CBD5E1"));
        hBg.setCornerRadius(dp(99));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(8);
        topArea.addView(handle, hLp);

        topArea.addView(createSheetTitle("🎨 自訂舞台背景與專屬配件"));

        FrameLayout previewFrame = new FrameLayout(this);
        final EEPetView previewView = new EEPetView(this);
        previewView.setClickable(false);
        previewFrame.addView(previewView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(182)));

        final TextView previewBadge = new TextView(this);
        previewBadge.setTextColor(Color.WHITE);
        previewBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.8f);
        previewBadge.setTypeface(Typeface.DEFAULT_BOLD);
        previewBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        pbLp.leftMargin = dp(10);
        pbLp.topMargin = dp(10);
        previewFrame.addView(previewBadge, pbLp);

        TextView replayBtn = new TextView(this);
        replayBtn.setText("🎬 動畫預覽");
        replayBtn.setTextColor(Color.WHITE);
        replayBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.6f);
        replayBtn.setTypeface(Typeface.DEFAULT_BOLD);
        replayBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable rpBg = new GradientDrawable();
        rpBg.setCornerRadius(dp(999));
        rpBg.setColor(Color.argb(175, 37, 99, 235));
        rpBg.setStroke(dp(1), Color.argb(110, 191, 219, 254));
        replayBtn.setBackground(rpBg);
        replayBtn.setOnClickListener(v -> previewView.triggerCelebration());
        FrameLayout.LayoutParams rpLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        rpLp.rightMargin = dp(10);
        rpLp.bottomMargin = dp(10);
        previewFrame.addView(replayBtn, rpLp);

        topArea.addView(previewFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(182)));
        outerRoot.addView(topArea);

        final ScrollView scroll = new ScrollView(this);
        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(4), dp(18), dp(18));
        scroll.addView(content);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable updatePreview = () -> {
            int previewBgLv = (bgSel[0] == 0) ? EEPetManager.defaultBackdropForLevel(baseDispLv) : bgSel[0];
            int previewHead = (headSel[0] == 0) ? EEPetManager.defaultHeadForLevel(baseDispLv) : headSel[0];
            int previewBack = (backSel[0] == 0) ? EEPetManager.defaultBackForLevel(baseDispLv) : backSel[0];

            EEPetManager.PetAppearance draftAp = new EEPetManager.PetAppearance(
                    colorSel[0], bodySel[0], eyeSel[0], 0, equippedForm,
                    bgSel[0], headSel[0], backSel[0]);
            EEPetManager.PetState draftState = new EEPetManager.PetState(
                    pet.name, pet.level, pet.stageTitle, pet.totalExp,
                    pet.currentLevelExp, pet.nextLevelExp, pet.batteryPercent, pet.totalPats,
                    pet.dailyPatRewardsUsed, pet.dailyQuizExpEarned, draftAp);

            previewView.updateStateForPreview(draftState, darkMode, baseDispLv,
                    previewBgLv, previewHead, previewBack);
            previewView.triggerCelebration();

            String lockHint = "";
            if (!bgUnlocked[bgSel[0]]) {
                lockHint = "🔒 預覽：「" + bgLabels[bgSel[0]] + "」・" + bgLockTag[bgSel[0]];
            } else if (!headUnlocked[headSel[0]]) {
                lockHint = "🔒 預覽：「" + EEPetManager.HEAD_STYLE_NAMES[headSel[0]] + "」・" + headLockTag[headSel[0]];
            } else if (!backUnlocked[backSel[0]]) {
                lockHint = "🔒 預覽：「" + EEPetManager.BACK_STYLE_NAMES[backSel[0]] + "」・" + backLockTag[backSel[0]];
            } else if (!colorUnlocked[colorSel[0]]) {
                lockHint = "🔒 預覽：「" + EEPetManager.COLOR_THEME_NAMES[colorSel[0]] + "」・" + colorLockTag[colorSel[0]];
            }

            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(dp(999));
            if (!lockHint.isEmpty()) {
                badgeBg.setColor(Color.argb(215, 180, 83, 9));
                badgeBg.setStroke(dp(1), Color.argb(150, 253, 224, 71));
                previewBadge.setText(lockHint);
            } else {
                badgeBg.setColor(Color.argb(160, 9, 15, 36));
                badgeBg.setStroke(dp(1), Color.argb(80, 226, 232, 240));
                previewBadge.setText("▶ 動畫預覽中・" + EEPetManager.STAGE_BACKDROP_NAMES[previewBgLv - 1]);
            }
            previewBadge.setBackground(badgeBg);
        };

        final java.util.function.BiFunction<Integer, Integer, Bitmap> getThumb = (cat, itemIdx) -> {
            int cBg = cat == 0 ? itemIdx : bgEq[0];
            int cHd = cat == 1 ? itemIdx : headEq[0];
            int cBk = cat == 2 ? itemIdx : backEq[0];
            int cBd = cat == 3 ? itemIdx : bodyEq[0];
            int cCl = cat == 4 ? itemIdx : colorEq[0];
            int cEy = cat == 5 ? itemIdx : eyeEq[0];
            String key = cBg + "_" + cHd + "_" + cBk + "_" + cBd + "_" + cCl + "_" + cEy;
            Bitmap cached = thumbCache.get(key);
            if (cached != null && !cached.isRecycled()) return cached;
            try {
                EEPetManager.PetAppearance ap = new EEPetManager.PetAppearance(
                        cCl, cBd, cEy, 0, equippedForm, cBg, cHd, cBk);
                EEPetManager.PetState st = new EEPetManager.PetState(
                        pet.name, pet.level, pet.stageTitle, pet.totalExp,
                        pet.currentLevelExp, pet.nextLevelExp, pet.batteryPercent, pet.totalPats,
                        pet.dailyPatRewardsUsed, pet.dailyQuizExpEarned, ap);
                Bitmap bmp = EEPetView.renderSnapshot(this, st, darkMode, false, 220, 154);
                if (bmp != null) {
                    if (thumbCache.size() > 96) {
                        java.util.Iterator<java.util.Map.Entry<String, Bitmap>> it = thumbCache.entrySet().iterator();
                        if (it.hasNext()) {
                            it.next();
                            it.remove();
                        }
                    }
                    thumbCache.put(key, bmp);
                }
                return bmp;
            } catch (Throwable ignored) {
                return null;
            }
        };

        final Runnable clearBoundViews = () -> {
            for (ImageView iv : boundThumbs) {
                iv.setImageBitmap(null);
            }
            boundThumbs.clear();
            content.removeAllViews();
        };

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            clearBoundViews.run();
            int cat = selectedCat[0];

            if (cat < 0) {
                // Step 1: 2-column category chooser
                bgSel[0] = bgEq[0];
                headSel[0] = headEq[0];
                backSel[0] = backEq[0];
                bodySel[0] = bodyEq[0];
                colorSel[0] = colorEq[0];
                eyeSel[0] = eyeEq[0];
                updatePreview.run();

                TextView stepHint = new TextView(this);
                stepHint.setText("第一步：先選擇要更換的分類（點進去預覽圖片與動畫並套用）");
                stepHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                stepHint.setTextColor(textSecondary());
                content.addView(stepHint, createMarginLp(0, dp(2), 0, dp(10)));

                for (int i = 0; i < catTitles.length; i += 2) {
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    for (int j = 0; j < 2; j++) {
                        int cIdx = i + j;
                        LinearLayout card = new LinearLayout(this);
                        card.setOrientation(LinearLayout.VERTICAL);
                        card.setPadding(dp(8), dp(8), dp(8), dp(10));
                        GradientDrawable cBg = new GradientDrawable();
                        cBg.setCornerRadius(dp(16));
                        cBg.setColor(inputBgColor());
                        cBg.setStroke(dp(1), borderColor());
                        card.setBackground(cBg);

                        int unlockedCnt = 0;
                        for (boolean u : allUnlocked[cIdx]) if (u) unlockedCnt++;

                        ImageView iv = new ImageView(this);
                        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        Bitmap bmp = getThumb.apply(cIdx, allEq[cIdx][0]);
                        if (bmp != null) iv.setImageBitmap(bmp);
                        boundThumbs.add(iv);
                        FrameLayout imgWrap = new FrameLayout(this);
                        GradientDrawable iwBg = new GradientDrawable();
                        iwBg.setCornerRadius(dp(11));
                        iwBg.setColor(Color.parseColor(darkMode ? "#0B1120" : "#E2E8F0"));
                        imgWrap.setBackground(iwBg);
                        imgWrap.setClipToOutline(true);
                        imgWrap.addView(iv, new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, dp(88)));
                        TextView cntPill = new TextView(this);
                        cntPill.setText(unlockedCnt + " / " + allLabels[cIdx].length);
                        cntPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
                        cntPill.setTypeface(Typeface.DEFAULT_BOLD);
                        cntPill.setTextColor(Color.WHITE);
                        cntPill.setPadding(dp(7), dp(2), dp(7), dp(2));
                        GradientDrawable cpBg = new GradientDrawable();
                        cpBg.setCornerRadius(dp(999));
                        cpBg.setColor(Color.argb(180, 15, 23, 42));
                        cntPill.setBackground(cpBg);
                        FrameLayout.LayoutParams cpLp = new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.TOP | Gravity.END);
                        cpLp.topMargin = dp(6);
                        cpLp.rightMargin = dp(6);
                        imgWrap.addView(cntPill, cpLp);
                        card.addView(imgWrap, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, dp(88)));

                        TextView titleTv = new TextView(this);
                        titleTv.setText(catTitles[cIdx]);
                        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
                        titleTv.setTextColor(textPrimary());
                        card.addView(titleTv, createMarginLp(0, dp(7), 0, dp(2)));

                        TextView eqTv = new TextView(this);
                        String curLabel = allLabels[cIdx][Math.max(0, Math.min(allLabels[cIdx].length - 1, allEq[cIdx][0]))];
                        eqTv.setText("目前：" + curLabel + "  ›");
                        eqTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                        eqTv.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#2563EB"));
                        eqTv.setSingleLine(true);
                        eqTv.setEllipsize(TextUtils.TruncateAt.END);
                        card.addView(eqTv);

                        final int targetCat = cIdx;
                        card.setOnClickListener(v -> {
                            selectedCat[0] = targetCat;
                            scroll.scrollTo(0, 0);
                            renderRef[0].run();
                        });

                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        if (j == 0) clp.rightMargin = dp(10);
                        row.addView(card, clp);
                    }
                    content.addView(row, createMarginLp(0, 0, 0, dp(10)));
                }
                return;
            }

            // Step 2: Items inside selected category (owned sorted first; locked show exact source)
            LinearLayout navRow = new LinearLayout(this);
            navRow.setOrientation(LinearLayout.HORIZONTAL);
            navRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView backBtn = new TextView(this);
            backBtn.setText("← 返回分類");
            backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            backBtn.setTypeface(Typeface.DEFAULT_BOLD);
            backBtn.setTextColor(Color.WHITE);
            backBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
            GradientDrawable bkBg = new GradientDrawable();
            bkBg.setCornerRadius(dp(999));
            bkBg.setColor(Color.parseColor(darkMode ? "#334155" : "#475569"));
            backBtn.setBackground(bkBg);
            backBtn.setOnClickListener(v -> {
                selectedCat[0] = -1;
                scroll.scrollTo(0, 0);
                renderRef[0].run();
            });
            navRow.addView(backBtn);

            TextView catHeader = new TextView(this);
            catHeader.setText(catTitles[cat]);
            catHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            catHeader.setTypeface(Typeface.DEFAULT_BOLD);
            catHeader.setTextColor(textPrimary());
            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            chLp.leftMargin = dp(10);
            navRow.addView(catHeader, chLp);

            TextView filterBtn = new TextView(this);
            filterBtn.setText(onlyOwned[0] ? "已篩選：已擁有" : "顯示全部");
            filterBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            filterBtn.setTypeface(Typeface.DEFAULT_BOLD);
            filterBtn.setTextColor(onlyOwned[0] ? Color.WHITE : textPrimary());
            filterBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
            GradientDrawable flBg = new GradientDrawable();
            flBg.setCornerRadius(dp(999));
            flBg.setColor(onlyOwned[0] ? Color.parseColor("#059669") : inputBgColor());
            flBg.setStroke(dp(1), onlyOwned[0] ? Color.parseColor("#10B981") : borderColor());
            filterBtn.setBackground(flBg);
            filterBtn.setOnClickListener(v -> {
                onlyOwned[0] = !onlyOwned[0];
                renderRef[0].run();
            });
            navRow.addView(filterBtn);
            content.addView(navRow, createMarginLp(0, dp(2), 0, dp(6)));

            TextView hintTv = new TextView(this);
            hintTv.setText("點選已擁有物品即可直接套用並播放動畫；點選未擁有物品可預覽並查看取得方式。");
            hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
            hintTv.setTextColor(textSecondary());
            content.addView(hintTv, createMarginLp(0, 0, 0, dp(10)));

            final String[] labels = allLabels[cat];
            final boolean[] unlocked = allUnlocked[cat];
            final String[] lockTags = allLockTags[cat];
            final int[] selArr = allSel[cat];
            final int[] eqArr = allEq[cat];

            java.util.ArrayList<Integer> ownedList = new java.util.ArrayList<>();
            java.util.ArrayList<Integer> lockedList = new java.util.ArrayList<>();
            for (int i = 0; i < labels.length; i++) {
                if (unlocked[i]) ownedList.add(i);
                else if (!onlyOwned[0]) lockedList.add(i);
            }
            java.util.ArrayList<Integer> ordered = new java.util.ArrayList<>(ownedList);
            ordered.addAll(lockedList);

            for (int i = 0; i < ordered.size(); i += 2) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int j = 0; j < 2; j++) {
                    if (i + j >= ordered.size()) {
                        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                        continue;
                    }
                    final int itemIdx = ordered.get(i + j);
                    final boolean isOwned = unlocked[itemIdx];
                    final boolean isEquipped = (itemIdx == eqArr[0]);
                    final boolean isPreviewing = (itemIdx == selArr[0]);

                    LinearLayout card = new LinearLayout(this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setPadding(dp(7), dp(7), dp(7), dp(9));
                    GradientDrawable cardBg = new GradientDrawable();
                    cardBg.setCornerRadius(dp(15));
                    cardBg.setColor(inputBgColor());
                    if (isEquipped) {
                        cardBg.setStroke(dp(2), Color.parseColor("#10B981"));
                    } else if (isPreviewing) {
                        cardBg.setStroke(dp(2), Color.parseColor(isOwned ? "#3B82F6" : "#F59E0B"));
                    } else {
                        cardBg.setStroke(dp(1), borderColor());
                    }
                    card.setBackground(cardBg);

                    FrameLayout thumbWrap = new FrameLayout(this);
                    ImageView iv = new ImageView(this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    Bitmap bmp = getThumb.apply(cat, itemIdx);
                    if (bmp != null) iv.setImageBitmap(bmp);
                    if (!isOwned) iv.setAlpha(0.72f);
                    boundThumbs.add(iv);
                    GradientDrawable twBg = new GradientDrawable();
                    twBg.setCornerRadius(dp(10));
                    twBg.setColor(Color.parseColor(darkMode ? "#0B1120" : "#E2E8F0"));
                    thumbWrap.setBackground(twBg);
                    thumbWrap.setClipToOutline(true);
                    thumbWrap.addView(iv, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(96)));

                    TextView stateTag = new TextView(this);
                    GradientDrawable stBg = new GradientDrawable();
                    stBg.setCornerRadius(dp(999));
                    if (isEquipped) {
                        stateTag.setText("✅ 使用中");
                        stBg.setColor(Color.argb(220, 5, 150, 105));
                    } else if (isPreviewing) {
                        stateTag.setText("▶ 動畫預覽中");
                        stBg.setColor(Color.argb(220, isOwned ? 37 : 217, isOwned ? 99 : 119, isOwned ? 235 : 6));
                    } else if (!isOwned) {
                        stateTag.setText("🔒 未擁有");
                        stBg.setColor(Color.argb(200, 15, 23, 42));
                    } else {
                        stateTag.setText("已擁有");
                        stBg.setColor(Color.argb(165, 15, 23, 42));
                    }
                    stateTag.setTextColor(Color.WHITE);
                    stateTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.6f);
                    stateTag.setTypeface(Typeface.DEFAULT_BOLD);
                    stateTag.setPadding(dp(7), dp(2), dp(7), dp(2));
                    stateTag.setBackground(stBg);
                    FrameLayout.LayoutParams stLp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP | Gravity.END);
                    stLp.topMargin = dp(5);
                    stLp.rightMargin = dp(5);
                    thumbWrap.addView(stateTag, stLp);
                    card.addView(thumbWrap, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(96)));

                    TextView nameTv = new TextView(this);
                    nameTv.setText(labels[itemIdx]);
                    nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
                    nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                    nameTv.setTextColor(textPrimary());
                    nameTv.setMaxLines(2);
                    nameTv.setEllipsize(TextUtils.TruncateAt.END);
                    card.addView(nameTv, createMarginLp(0, dp(6), 0, dp(5)));

                    TextView actionPill = new TextView(this);
                    actionPill.setGravity(Gravity.CENTER);
                    actionPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.6f);
                    actionPill.setTypeface(Typeface.DEFAULT_BOLD);
                    actionPill.setPadding(dp(6), dp(5), dp(6), dp(5));
                    GradientDrawable apBg = new GradientDrawable();
                    apBg.setCornerRadius(dp(999));
                    if (isEquipped) {
                        actionPill.setText("✅ 已套用");
                        actionPill.setTextColor(Color.parseColor(darkMode ? "#6EE7B7" : "#065F46"));
                        apBg.setColor(Color.parseColor(darkMode ? "#064E3B" : "#D1FAE5"));
                    } else if (isOwned) {
                        actionPill.setText("✨ 點選套用");
                        actionPill.setTextColor(Color.WHITE);
                        apBg.setColors(new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")});
                        apBg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                    } else {
                        String src = (lockTags[itemIdx] == null || lockTags[itemIdx].isEmpty())
                                ? "特殊活動" : lockTags[itemIdx];
                        actionPill.setText("🔒 " + src);
                        actionPill.setTextColor(Color.parseColor(darkMode ? "#FDE68A" : "#92400E"));
                        apBg.setColor(Color.parseColor(darkMode ? "#451A03" : "#FEF3C7"));
                        apBg.setStroke(dp(1), Color.parseColor(darkMode ? "#D97706" : "#FCD34D"));
                    }
                    actionPill.setBackground(apBg);
                    card.addView(actionPill, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                    card.setOnClickListener(v -> {
                        selArr[0] = itemIdx;
                        if (isOwned) {
                            eqArr[0] = itemIdx;
                            bgSel[0] = bgEq[0];
                            headSel[0] = headEq[0];
                            backSel[0] = backEq[0];
                            bodySel[0] = bodyEq[0];
                            colorSel[0] = colorEq[0];
                            eyeSel[0] = eyeEq[0];
                            EEPetManager.saveAppearance(this, colorEq[0], bodyEq[0], eyeEq[0], 0,
                                    equippedForm, bgEq[0], headEq[0], backEq[0]);
                            refreshPetLiveViews(false);
                            if (petViewRef != null) petViewRef.triggerCelebration();
                            Toast.makeText(this, "✨ 已套用「" + labels[itemIdx] + "」", Toast.LENGTH_SHORT).show();
                        } else {
                            String src = (lockTags[itemIdx] == null || lockTags[itemIdx].isEmpty())
                                    ? "特殊活動" : lockTags[itemIdx];
                            Toast.makeText(this,
                                    "🔒 「" + labels[itemIdx] + "」取得方式：" + src + "（上方已播放動畫預覽）",
                                    Toast.LENGTH_LONG).show();
                        }
                        updatePreview.run();
                        renderRef[0].run();
                    });

                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (j == 0) clp.rightMargin = dp(9);
                    row.addView(card, clp);
                }
                content.addView(row, createMarginLp(0, 0, 0, dp(9)));
            }
        };

        renderRef[0].run();

        LinearLayout footer = new LinearLayout(this);
        footer.setPadding(dp(18), dp(8), dp(18), dp(14));
        Button doneBtn = new Button(this);
        doneBtn.setAllCaps(false);
        doneBtn.setText("完成並關閉");
        doneBtn.setTextColor(Color.WHITE);
        doneBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        doneBtn.setTypeface(Typeface.DEFAULT_BOLD);
        doneBtn.setStateListAnimator(null);
        GradientDrawable dbBg = new GradientDrawable();
        dbBg.setCornerRadius(dp(999));
        dbBg.setColor(Color.parseColor(darkMode ? "#334155" : "#475569"));
        doneBtn.setBackground(dbBg);
        doneBtn.setOnClickListener(v -> sheet.dismiss());
        footer.addView(doneBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
        outerRoot.addView(footer);

        sheet.setOnDismissListener(d -> {
            clearBoundViews.run();
            for (Bitmap b : thumbCache.values()) {
                if (b != null && !b.isRecycled()) b.recycle();
            }
            thumbCache.clear();
        });

        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, outerRoot, true));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int maxHeight = Math.round(getResources().getDisplayMetrics().heightPixels * 0.90f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight);
        }
        if (isFinishing() || isDestroyed()) return;
        trackDialog(sheet);
        sheet.show();
    }

    private HorizontalScrollView createUnlockableChipStrip(String[] labels, boolean[] unlockedFlags,
                                                           String[] lockTags, int[] selectedIdx,
                                                           Runnable onChanged) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] chips = new TextView[labels.length];

        Runnable refreshChips = () -> {
            for (int i = 0; i < chips.length; i++) {
                boolean active = (i == selectedIdx[0]);
                boolean locked = !unlockedFlags[i];
                TextView tv = chips[i];
                GradientDrawable bg = new GradientDrawable();
                if (active && locked) {
                    bg.setColors(new int[]{Color.parseColor("#B45309"), Color.parseColor("#D97706")});
                    bg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                    tv.setTextColor(Color.WHITE);
                    tv.setTypeface(Typeface.DEFAULT_BOLD);
                } else if (active) {
                    bg.setColors(new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")});
                    bg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                    tv.setTextColor(Color.WHITE);
                    tv.setTypeface(Typeface.DEFAULT_BOLD);
                } else if (locked) {
                    bg.setColor(darkMode ? Color.argb(30, 139, 92, 246) : Color.parseColor("#F5F3FF"));
                    bg.setStroke(dp(1), darkMode ? Color.argb(65, 167, 139, 250) : Color.parseColor("#DDD6FE"));
                    tv.setTextColor(Color.parseColor(darkMode ? "#C4B5FD" : "#6D28D9"));
                    tv.setTypeface(Typeface.DEFAULT);
                } else {
                    bg.setColor(inputBgColor());
                    bg.setStroke(dp(1), borderColor());
                    tv.setTextColor(textPrimary());
                    tv.setTypeface(Typeface.DEFAULT);
                }
                bg.setCornerRadius(dp(999));
                tv.setBackground(bg);
            }
        };

        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean locked = !unlockedFlags[i];
            TextView chip = new TextView(this);
            chip.setText(locked ? ("🔒 " + labels[i] + " " + lockTags[i]) : labels[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setOnClickListener(v -> {
                selectedIdx[0] = idx;
                refreshChips.run();
                onChanged.run();
            });
            chips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < labels.length - 1) lp.rightMargin = dp(8);
            row.addView(chip, lp);
        }
        refreshChips.run();
        hsv.addView(row);
        return hsv;
    }

    private HorizontalScrollView createOptionChipStrip(String[] labels, int[] selectedIdx, Runnable onChanged) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] chips = new TextView[labels.length];

        Runnable refreshChips = () -> {
            for (int i = 0; i < chips.length; i++) {
                boolean active = (i == selectedIdx[0]);
                TextView tv = chips[i];
                GradientDrawable bg = new GradientDrawable();
                if (active) {
                    bg.setColors(new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")});
                    bg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                    tv.setTextColor(Color.WHITE);
                    tv.setTypeface(Typeface.DEFAULT_BOLD);
                } else {
                    bg.setColor(inputBgColor());
                    bg.setStroke(dp(1), borderColor());
                    tv.setTextColor(textPrimary());
                    tv.setTypeface(Typeface.DEFAULT);
                }
                bg.setCornerRadius(dp(999));
                tv.setBackground(bg);
            }
        };

        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            chip.setPadding(dp(13), dp(8), dp(13), dp(8));
            chip.setOnClickListener(v -> {
                selectedIdx[0] = idx;
                refreshChips.run();
                onChanged.run();
            });
            chips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < labels.length - 1) lp.rightMargin = dp(8);
            row.addView(chip, lp);
        }
        refreshChips.run();
        hsv.addView(row);
        return hsv;
    }

    private void showRenamePetSheet(String currentName) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle("✏️ 幫你的 EE 寵物取名"));

        EditText input = createStyledInput("輸入名字（最多 14 字）", currentName);
        root.addView(input, createMarginLp(0, dp(10), 0, dp(14)));

        LinearLayout btnRow = createSheetButtonRow(sheet, "儲存名字", () -> {
            String n = input.getText().toString().trim();
            if (n.isEmpty()) {
                Toast.makeText(this, "請輸入寵物名字", Toast.LENGTH_SHORT).show();
                return;
            }
            EEPetManager.renamePet(this, n);
            sheet.dismiss();
            renderActiveTab();
            Toast.makeText(this, "⚡ 已將寵物改名為「" + n + "」", Toast.LENGTH_SHORT).show();
        });
        root.addView(btnRow);
        finishBottomSheet(sheet, root);
    }

    /**
     * Admin-only self-service Pet EXP panel (rendered ONLY when website admin login is verified).
     */
    private LinearLayout buildAdminPetExpCard() {
        LinearLayout card = createCard(false);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(Color.parseColor(darkMode ? "#12262A" : "#F0FDFA"));
        cBg.setCornerRadius(dp(18));
        cBg.setStroke(dp(1), Color.parseColor(darkMode ? "#14B8A6" : "#5EEAD4"));
        card.setBackground(cBg);

        // Header row with admin badge
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("👑 總管理員專屬・寵物經驗控制");
        title.setTextColor(Color.parseColor(darkMode ? "#99F6E4" : "#0F766E"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(this);
        badge.setText(EEPetManager.getAdminLabel(this));
        badge.setTextColor(Color.parseColor(darkMode ? "#5EEAD4" : "#0F766E"));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        GradientDrawable bBg = new GradientDrawable();
        bBg.setColor(darkMode ? Color.argb(46, 20, 184, 166) : Color.parseColor("#CCFBF1"));
        bBg.setCornerRadius(dp(999));
        badge.setBackground(bBg);
        head.addView(badge);
        card.addView(head, createMarginLp(0, 0, 0, dp(10)));

        // Quick boost chips row (+50, +100, +500, +1000, Next Level)
        HorizontalScrollView quickScroll = new HorizontalScrollView(this);
        quickScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);

        int[] quickAmounts = {50, 100, 500, 1000};
        for (int amt : quickAmounts) {
            Button qb = createSmallChipButton("＋" + amt + " EXP", false);
            qb.setOnClickListener(v -> applyAdminExpDelta(amt));
            LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qLp.rightMargin = dp(6);
            quickRow.addView(qb, qLp);
        }

        Button nextLvBtn = createSmallChipButton("⚡ 直升下一階", true);
        nextLvBtn.setOnClickListener(v -> {
            EEPetManager.PetState cur = EEPetManager.getState(this);
            if (cur.level >= EEPetManager.MAX_LEVEL) {
                Toast.makeText(this, "🌠 已達傳說最高階 Lv." + EEPetManager.MAX_LEVEL + "！", Toast.LENGTH_SHORT).show();
                return;
            }
            int needed = Math.max(1, EEPetManager.LEVEL_EXP_THRESHOLDS[cur.level] - cur.totalExp);
            applyAdminExpDelta(needed);
        });
        LinearLayout.LayoutParams nlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlLp.rightMargin = dp(6);
        quickRow.addView(nextLvBtn, nlLp);

        Button adminGachaBtn = createSmallChipButton("🎁 無限盲盒", true);
        adminGachaBtn.setOnClickListener(v -> GamificationSheets.showBlindBoxSheet(
                this, darkMode, () -> refreshPetLiveViews(false)));
        LinearLayout.LayoutParams agLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        agLp.rightMargin = dp(6);
        quickRow.addView(adminGachaBtn, agLp);

        Button adminCoinsBtn = createSmallChipButton("⚡ ＋200 幣", false);
        adminCoinsBtn.setOnClickListener(v -> applyAdminCoinDelta(200));
        LinearLayout.LayoutParams ac1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ac1Lp.rightMargin = dp(6);
        quickRow.addView(adminCoinsBtn, ac1Lp);

        Button adminCoinsBigBtn = createSmallChipButton("💰 ＋1000 幣", false);
        adminCoinsBigBtn.setOnClickListener(v -> applyAdminCoinDelta(1000));
        LinearLayout.LayoutParams ac2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ac2Lp.rightMargin = dp(6);
        quickRow.addView(adminCoinsBigBtn, ac2Lp);

        Button adminHitBossBtn = createSmallChipButton("⚔️ 打魔王 -100", true);
        adminHitBossBtn.setOnClickListener(v -> applyAdminBossStrike(100, false));
        LinearLayout.LayoutParams ab1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ab1Lp.rightMargin = dp(6);
        quickRow.addView(adminHitBossBtn, ab1Lp);

        Button adminKillBossBtn = createSmallChipButton("💥 秒殺魔王", true);
        adminKillBossBtn.setOnClickListener(v -> applyAdminBossStrike(0, true));
        quickRow.addView(adminKillBossBtn);
        quickScroll.addView(quickRow);
        card.addView(quickScroll, createMarginLp(0, 0, 0, dp(10)));

        // Custom EXP amount input + Add / Deduct buttons
        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        final EditText amountInput = createStyledInput("自訂點數 (例: 250)", "");
        amountInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        inLp.rightMargin = dp(8);
        inputRow.addView(amountInput, inLp);

        Button addBtn = new Button(this);
        addBtn.setText("＋ 增加");
        addBtn.setAllCaps(false);
        addBtn.setTextColor(Color.WHITE);
        addBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        addBtn.setTypeface(Typeface.DEFAULT_BOLD);
        addBtn.setPadding(dp(13), dp(9), dp(13), dp(9));
        addBtn.setMinHeight(0);
        addBtn.setMinimumHeight(0);
        addBtn.setStateListAnimator(null);
        GradientDrawable aBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#0D9488"), Color.parseColor("#0F766E")}
        );
        aBg.setCornerRadius(dp(999));
        addBtn.setBackground(aBg);
        addBtn.setOnClickListener(v -> {
            String raw = amountInput.getText().toString().trim();
            if (raw.isEmpty()) {
                Toast.makeText(this, "請輸入要增加的經驗點數", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                int val = Integer.parseInt(raw);
                if (val <= 0) {
                    Toast.makeText(this, "請輸入大於 0 的數字", Toast.LENGTH_SHORT).show();
                    return;
                }
                amountInput.setText("");
                applyAdminExpDelta(val);
            } catch (Throwable ignored) {
                Toast.makeText(this, "數字格式不正確", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aLp.rightMargin = dp(6);
        inputRow.addView(addBtn, aLp);

        Button subBtn = createSmallChipButton("－ 扣除", false);
        subBtn.setOnClickListener(v -> {
            String raw = amountInput.getText().toString().trim();
            if (raw.isEmpty()) {
                Toast.makeText(this, "請輸入要扣除的經驗點數", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                int val = Integer.parseInt(raw);
                if (val <= 0) {
                    Toast.makeText(this, "請輸入大於 0 的數字", Toast.LENGTH_SHORT).show();
                    return;
                }
                amountInput.setText("");
                applyAdminExpDelta(-val);
            } catch (Throwable ignored) {
                Toast.makeText(this, "數字格式不正確", Toast.LENGTH_SHORT).show();
            }
        });
        inputRow.addView(subBtn);
        card.addView(inputRow, createMarginLp(0, 0, 0, dp(8)));

        // Custom Energy Coins input + Add / Deduct buttons
        LinearLayout coinRow = new LinearLayout(this);
        coinRow.setOrientation(LinearLayout.HORIZONTAL);
        coinRow.setGravity(Gravity.CENTER_VERTICAL);

        final EditText coinInput = createStyledInput("自訂電能幣 (例: 500)", "");
        coinInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ciLp.rightMargin = dp(8);
        coinRow.addView(coinInput, ciLp);

        Button addCoinBtn = new Button(this);
        addCoinBtn.setText("＋ 加幣");
        addCoinBtn.setAllCaps(false);
        addCoinBtn.setTextColor(Color.WHITE);
        addCoinBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        addCoinBtn.setTypeface(Typeface.DEFAULT_BOLD);
        addCoinBtn.setPadding(dp(13), dp(9), dp(13), dp(9));
        addCoinBtn.setMinHeight(0);
        addCoinBtn.setMinimumHeight(0);
        addCoinBtn.setStateListAnimator(null);
        GradientDrawable cAddBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#D97706"), Color.parseColor("#B45309")}
        );
        cAddBg.setCornerRadius(dp(999));
        addCoinBtn.setBackground(cAddBg);
        addCoinBtn.setOnClickListener(v -> {
            String raw = coinInput.getText().toString().trim();
            if (raw.isEmpty()) {
                Toast.makeText(this, "請輸入要增加的電能幣數量", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                int val = Integer.parseInt(raw);
                if (val <= 0) {
                    Toast.makeText(this, "請輸入大於 0 的數字", Toast.LENGTH_SHORT).show();
                    return;
                }
                coinInput.setText("");
                applyAdminCoinDelta(val);
            } catch (Throwable ignored) {
                Toast.makeText(this, "數字格式不正確", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams caLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        caLp.rightMargin = dp(6);
        coinRow.addView(addCoinBtn, caLp);

        Button subCoinBtn = createSmallChipButton("－ 扣幣", false);
        subCoinBtn.setOnClickListener(v -> {
            String raw = coinInput.getText().toString().trim();
            if (raw.isEmpty()) {
                Toast.makeText(this, "請輸入要扣除的電能幣數量", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                int val = Integer.parseInt(raw);
                if (val <= 0) {
                    Toast.makeText(this, "請輸入大於 0 的數字", Toast.LENGTH_SHORT).show();
                    return;
                }
                coinInput.setText("");
                applyAdminCoinDelta(-val);
            } catch (Throwable ignored) {
                Toast.makeText(this, "數字格式不正確", Toast.LENGTH_SHORT).show();
            }
        });
        coinRow.addView(subCoinBtn);
        card.addView(coinRow);

        return card;
    }

    private void applyAdminCoinDelta(int delta) {
        if (!EEPetManager.isAdminSession(this)) {
            Toast.makeText(this, "僅總管理員帳號可使用此功能", Toast.LENGTH_SHORT).show();
            renderActiveTab();
            return;
        }
        int next = FunArcadeManager.adminAdjustCoins(this, delta);
        if (next < 0) return;
        SoundFxManager.playPetPat(this);
        refreshPetLiveViews(false);
        Toast.makeText(this,
                (delta >= 0 ? "⚡ 已增加 ＋" + delta : "⚡ 已扣除 " + Math.abs(delta))
                        + " 電能幣（目前餘額：" + next + " 幣）",
                Toast.LENGTH_SHORT).show();
    }

    private void applyAdminBossStrike(int damage, boolean instantKill) {
        if (!EEPetManager.isAdminSession(this)) {
            Toast.makeText(this, "僅總管理員帳號可使用此功能", Toast.LENGTH_SHORT).show();
            renderActiveTab();
            return;
        }
        FunArcadeManager.BossAttackResult res = FunArcadeManager.adminStrikeBoss(this, damage, instantKill);
        if (res == null) return;
        if (res.defeated) {
            SoundFxManager.playLevelUp(this);
            if (petViewRef != null) petViewRef.triggerReaction(EEPetView.REACTION_COMBO);
        } else {
            SoundFxManager.playQuizCorrect(this, res.critical ? 10 : 5);
            if (petViewRef != null) petViewRef.triggerReaction(EEPetView.REACTION_CORRECT);
        }
        refreshPetLiveViews(false);
        Toast.makeText(this, res.summaryText, Toast.LENGTH_LONG).show();
    }

    private void applyAdminExpDelta(int delta) {
        if (!EEPetManager.isAdminSession(this)) {
            Toast.makeText(this, "僅總管理員帳號可使用此功能", Toast.LENGTH_SHORT).show();
            renderActiveTab();
            return;
        }
        int prevLevel = EEPetManager.getState(this).level;
        int newTotal = EEPetManager.adminAdjustExp(this, delta);
        if (newTotal < 0) return;

        EEPetManager.PetState after = EEPetManager.getState(this);
        boolean leveledUp = after.level > prevLevel;
        if (delta > 0) {
            lastPetQuote = leveledUp
                    ? ("🎉 總管理員注能成功！進化為 Lv." + after.level + " " + after.stageTitle + " ⚡")
                    : ("⚡ 總管理員注能 ＋" + delta + " EXP！目前總計 " + after.totalExp + " EXP");
            if (petViewRef != null) petViewRef.triggerCelebration();
        } else {
            lastPetQuote = "👑 總管理員已調整經驗值（目前總計 " + after.totalExp + " EXP）";
            if (petViewRef != null) petViewRef.triggerReaction(EEPetView.REACTION_WRONG);
        }
        refreshPetLiveViews(true);
        Toast.makeText(this, leveledUp
                ? ("🎉 進化解鎖！Lv." + after.level + " " + after.stageTitle + " ⚡")
                : ("🛡️ 經驗值已更新為 " + after.totalExp + " EXP"), Toast.LENGTH_SHORT).show();
    }

    // ==================== TAB 1: 多組段考／檢定倒數牌 ====================

    private void renderCountdownTab() {
        List<StudyHubStore.CountdownItem> list = StudyHubStore.loadCountdowns(this);
        if (list.isEmpty()) {
            contentContainer.addView(createEmptyStateCard(
                    "⏳",
                    "還沒有設定段考或檢定倒數",
                    "新增後會自動顯示在首頁頂部，並在考前 7 天、3 天、1 天與當天早上自動發送通知提醒！",
                    "＋ 新增第一個倒數",
                    v -> showCountdownEditor(null)
            ));
            return;
        }

        // Info banner explaining homepage pinning & auto milestone reminders
        LinearLayout infoBar = new LinearLayout(this);
        infoBar.setOrientation(LinearLayout.HORIZONTAL);
        infoBar.setGravity(Gravity.CENTER_VERTICAL);
        infoBar.setPadding(dp(13), dp(10), dp(13), dp(10));
        GradientDrawable ibBg = new GradientDrawable();
        ibBg.setColor(darkMode ? Color.argb(38, 59, 130, 246) : Color.parseColor("#EFF6FF"));
        ibBg.setCornerRadius(dp(14));
        ibBg.setStroke(dp(1), darkMode ? Color.argb(72, 96, 165, 250) : Color.parseColor("#BFDBFE"));
        infoBar.setBackground(ibBg);
        TextView ibTv = new TextView(this);
        ibTv.setText("📌 最近的倒數已同步顯示在首頁頂部；開啟提醒將於考前 7／3／1 天及當天早上自動通知！");
        ibTv.setTextColor(Color.parseColor(darkMode ? "#BFDBFE" : "#1E40AF"));
        ibTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ibTv.setLineSpacing(dp(2), 1f);
        infoBar.addView(ibTv);
        contentContainer.addView(infoBar, createMarginLp(0, 0, 0, dp(12)));

        Calendar today = Calendar.getInstance();
        for (StudyHubStore.CountdownItem item : list) {
            int days = item.daysRemainingFrom(today);
            String[] theme = StudyHubStore.resolveNoteColorTheme(item.colorKey);
            String bgHex = darkMode ? theme[5] : theme[2];
            String strokeHex = darkMode ? theme[6] : theme[3];
            String accentHex = darkMode ? theme[7] : theme[4];

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            GradientDrawable cBg = new GradientDrawable();
            cBg.setColor(Color.parseColor(bgHex));
            cBg.setCornerRadius(dp(18));
            cBg.setStroke(dp(1), Color.parseColor(strokeHex));
            card.setBackground(cBg);

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout infoCol = new LinearLayout(this);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            TextView titleTv = new TextView(this);
            titleTv.setText(DiscordMarkdown.render(item.title));
            titleTv.setTextColor(textPrimary());
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            infoCol.addView(titleTv);

            TextView dateTv = new TextView(this);
            dateTv.setText("📅 目標日期：" + item.formatDate());
            dateTv.setTextColor(textSecondary());
            dateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.topMargin = dp(3);
            infoCol.addView(dateTv, dLp);

            if (item.motto != null && !item.motto.trim().isEmpty()) {
                TextView mottoTv = new TextView(this);
                mottoTv.setText(DiscordMarkdown.renderWithPrefix("💬 ", item.motto.trim()));
                mottoTv.setTextColor(Color.parseColor(accentHex));
                mottoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                mottoTv.setTypeface(Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mLp.topMargin = dp(5);
                infoCol.addView(mottoTv, mLp);
            }

            // Proximity alert status line
            TextView alertTv = new TextView(this);
            if (days < 0) {
                alertTv.setText("✓ 考試日期已過");
            } else if (item.alertEnabled) {
                alertTv.setText("🔔 考前 7/3/1 天（" + item.formatAlertTime() + "）及當天早上提醒");
            } else {
                alertTv.setText("🔕 考前自動提醒已關閉");
            }
            alertTv.setTextColor(textSecondary());
            alertTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            LinearLayout.LayoutParams alLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alLp.topMargin = dp(5);
            infoCol.addView(alertTv, alLp);

            topRow.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // Big Days Badge
            LinearLayout dayBox = new LinearLayout(this);
            dayBox.setOrientation(LinearLayout.VERTICAL);
            dayBox.setGravity(Gravity.CENTER);
            dayBox.setPadding(dp(14), dp(10), dp(14), dp(10));
            GradientDrawable dbBg = new GradientDrawable();
            dbBg.setColor(Color.parseColor(darkMode ? "#0F172A" : "#FFFFFF"));
            dbBg.setCornerRadius(dp(14));
            dbBg.setStroke(dp(1), Color.parseColor(strokeHex));
            dayBox.setBackground(dbBg);

            TextView bigNum = new TextView(this);
            TextView subLbl = new TextView(this);
            if (days > 0) {
                bigNum.setText(String.valueOf(days));
                bigNum.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
                subLbl.setText("天後登場");
            } else if (days == 0) {
                bigNum.setText("🔥");
                bigNum.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
                subLbl.setText("就是今天!");
            } else {
                bigNum.setText("+" + Math.abs(days));
                bigNum.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                subLbl.setText("天前已考");
            }
            bigNum.setTextColor(Color.parseColor(accentHex));
            bigNum.setTypeface(Typeface.DEFAULT_BOLD);
            subLbl.setTextColor(textSecondary());
            subLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            dayBox.addView(bigNum);
            dayBox.addView(subLbl);
            LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            boxLp.leftMargin = dp(12);
            topRow.addView(dayBox, boxLp);
            card.addView(topRow);

            // Action row
            LinearLayout actRow = new LinearLayout(this);
            actRow.setOrientation(LinearLayout.HORIZONTAL);
            actRow.setGravity(Gravity.END);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            aLp.topMargin = dp(12);

            Button editBtn = createSmallChipButton("✏️ 編輯", false);
            editBtn.setOnClickListener(v -> showCountdownEditor(item));
            actRow.addView(editBtn);

            Button delBtn = createSmallChipButton("🗑️ 刪除", true);
            delBtn.setOnClickListener(v -> showConfirmDeleteSheet(
                    "刪除倒數牌",
                    "確定要刪除「" + DiscordMarkdown.strip(item.title) + "」嗎？",
                    () -> {
                        StudyHubStore.deleteCountdown(this, item.id);
                        HYJHomeWidgetProvider.requestUpdate(this);
                        renderActiveTab();
                    }));
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            delLp.leftMargin = dp(8);
            actRow.addView(delBtn, delLp);

            card.addView(actRow, aLp);
            contentContainer.addView(card, createMarginLp(0, 0, 0, dp(12)));
        }
    }

    private void showCountdownEditor(StudyHubStore.CountdownItem existing) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle(existing == null ? "⏳ 新增段考／檢定倒數" : "⏳ 編輯倒數牌"));

        Calendar defaultCal = Calendar.getInstance();
        defaultCal.add(Calendar.DAY_OF_MONTH, 14);
        final int[] pickedY = {existing != null ? existing.year : defaultCal.get(Calendar.YEAR)};
        final int[] pickedM = {existing != null ? existing.month : (defaultCal.get(Calendar.MONTH) + 1)};
        final int[] pickedD = {existing != null ? existing.day : defaultCal.get(Calendar.DAY_OF_MONTH)};
        final String[] pickedColor = {existing != null ? existing.colorKey : "blue"};
        final boolean[] alertOn = {existing == null || existing.alertEnabled};
        final int[] alertH = {existing != null ? existing.alertHour : 20};
        final int[] alertMin = {existing != null ? existing.alertMinute : 0};

        int dialogTheme = darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;

        root.addView(createFieldLabel("考試名稱"));
        EditText titleEt = createStyledInput("例如：第三次段考、室內配線丙級", existing != null ? existing.title : "");
        root.addView(titleEt, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("目標日期"));
        Button dateBtn = createPickerButton(String.format(Locale.US, "📅 %04d/%02d/%02d（點此更改）",
                pickedY[0], pickedM[0], pickedD[0]));
        dateBtn.setOnClickListener(v -> {
            DatePickerDialog dpDlg = new DatePickerDialog(this, dialogTheme, (view, y, m, d) -> {
                pickedY[0] = y;
                pickedM[0] = m + 1;
                pickedD[0] = d;
                dateBtn.setText(String.format(Locale.US, "📅 %04d/%02d/%02d（點此更改）", y, m + 1, d));
            }, pickedY[0], pickedM[0] - 1, pickedD[0]);
            dpDlg.show();
        });
        root.addView(dateBtn, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("給自己的應援語（選填）"));
        EditText mottoEt = createStyledInput("例如：數位邏輯 90 分以上！", existing != null ? existing.motto : "");
        root.addView(mottoEt, createMarginLp(0, dp(4), 0, dp(10)));

        // Auto proximity reminder switch + time picker
        LinearLayout alertRow = new LinearLayout(this);
        alertRow.setOrientation(LinearLayout.HORIZONTAL);
        alertRow.setGravity(Gravity.CENTER_VERTICAL);
        alertRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable arBg = new GradientDrawable();
        arBg.setColor(inputBgColor());
        arBg.setCornerRadius(dp(12));
        arBg.setStroke(dp(1), borderColor());
        alertRow.setBackground(arBg);

        LinearLayout alertCol = new LinearLayout(this);
        alertCol.setOrientation(LinearLayout.VERTICAL);
        TextView aTitle = new TextView(this);
        aTitle.setText("🔔 倒數快到自動通知提醒");
        aTitle.setTextColor(textPrimary());
        aTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        aTitle.setTypeface(Typeface.DEFAULT_BOLD);
        alertCol.addView(aTitle);
        TextView aSub = new TextView(this);
        aSub.setText("於考前 7 天、3 天、1 天及考試當天早上提醒");
        aSub.setTextColor(textSecondary());
        aSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        alertCol.addView(aSub);
        alertRow.addView(alertCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button alertTimeBtn = createPickerButton(String.format(Locale.US,
                "⏰ 考前通知時間：%02d:%02d（當天早上 07:30）", alertH[0], alertMin[0]));
        alertTimeBtn.setVisibility(alertOn[0] ? View.VISIBLE : View.GONE);
        alertTimeBtn.setOnClickListener(v -> new TimePickerDialog(this, dialogTheme, (view, h, m) -> {
            alertH[0] = h;
            alertMin[0] = m;
            alertTimeBtn.setText(String.format(Locale.US,
                    "⏰ 考前通知時間：%02d:%02d（當天早上 07:30）", h, m));
        }, alertH[0], alertMin[0], true).show());

        Switch alertSw = new Switch(new android.view.ContextThemeWrapper(
                this, darkMode ? android.R.style.Theme_Material : android.R.style.Theme_Material_Light));
        alertSw.setChecked(alertOn[0]);
        alertSw.setOnCheckedChangeListener((bv, checked) -> {
            alertOn[0] = checked;
            alertTimeBtn.setVisibility(checked ? View.VISIBLE : View.GONE);
        });
        alertRow.addView(alertSw);
        root.addView(alertRow, createMarginLp(0, dp(2), 0, dp(8)));
        root.addView(alertTimeBtn, createMarginLp(0, 0, 0, dp(10)));

        root.addView(createFieldLabel("卡片主題色"));
        root.addView(createColorPickerRow(pickedColor), createMarginLp(0, dp(6), 0, dp(14)));

        root.addView(createSheetButtonRow(sheet, "儲存倒數", () -> {
            String title = titleEt.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "請輸入考試名稱", Toast.LENGTH_SHORT).show();
                return;
            }
            StudyHubStore.CountdownItem item = existing != null ? existing : new StudyHubStore.CountdownItem();
            item.title = title;
            item.motto = mottoEt.getText().toString().trim();
            item.year = pickedY[0];
            item.month = pickedM[0];
            item.day = pickedD[0];
            item.colorKey = pickedColor[0];
            item.alertEnabled = alertOn[0];
            item.alertHour = alertH[0];
            item.alertMinute = alertMin[0];
            StudyHubStore.saveCountdown(this, item);
            HYJHomeWidgetProvider.requestUpdate(this);
            boolean missingExact = false;
            if (item.alertEnabled) {
                requestNotificationPermissionIfNeeded();
                missingExact = !ReminderManager.canScheduleExactAlarms(this);
            }
            sheet.dismiss();
            renderActiveTab();
            if (item.alertEnabled && missingExact) {
                Toast.makeText(this, "⏳ 已儲存考前提醒！建議至「自訂提醒」開啟精準鬧鐘權限以免延遲 🔔", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, item.alertEnabled
                        ? "⏳ 已儲存並同步到首頁（已排程考前提醒 🔔）"
                        : "⏳ 已儲存並同步到首頁", Toast.LENGTH_SHORT).show();
            }
        }));
        finishBottomSheet(sheet, root);
    }

    private void requestNotificationPermissionIfNeeded() {
        if (!BroadcastNoticeManager.hasNotificationPermission(this)) {
            BroadcastNoticeManager.requestNotificationPermissionOrSettings(this, 4009);
        }
    }

    // ==================== TAB 2: 考前複習進度 Checklist ====================

    private void renderChecklistTab() {
        List<StudyHubStore.ChecklistItem> all = StudyHubStore.loadChecklist(this);
        int total = all.size();
        int doneCount = 0;
        for (StudyHubStore.ChecklistItem c : all) {
            if (c.done) doneCount++;
        }
        int pct = total == 0 ? 0 : Math.round(doneCount * 100f / total);

        // Progress Hero Card
        LinearLayout progCard = createCard(true);
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout pCol = new LinearLayout(this);
        pCol.setOrientation(LinearLayout.VERTICAL);

        TextView pTitle = new TextView(this);
        pTitle.setText("✅ 考前複習完成度  " + pct + "%");
        pTitle.setTextColor(textPrimary());
        pTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        pTitle.setTypeface(Typeface.DEFAULT_BOLD);
        pCol.addView(pTitle);

        TextView pSub = new TextView(this);
        pSub.setText("已完成 " + doneCount + " / " + total + " 項  •  打勾會自動幫 EE 電寶充電 ⚡");
        pSub.setTextColor(textSecondary());
        pSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        pCol.addView(pSub);

        topRow.addView(pCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (doneCount > 0) {
            final int completedTotal = doneCount;
            Button clearDone = createSmallChipButton("清除已完成", true);
            clearDone.setOnClickListener(v -> showConfirmDeleteSheet(
                    "清除已完成項目",
                    "確定要移除已打勾的 " + completedTotal + " 個項目嗎？",
                    () -> {
                        StudyHubStore.clearCompletedChecklist(this);
                        renderActiveTab();
                    }));
            topRow.addView(clearDone);
        }
        progCard.addView(topRow);

        View bar = createProgressBar(doneCount, Math.max(1, total), pct == 100 && total > 0 ? "#10B981" : "#2563EB");
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        bLp.topMargin = dp(10);
        progCard.addView(bar, bLp);
        contentContainer.addView(progCard);

        // Filter Chips
        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] filters = {"全部 (" + total + ")", "未完成 (" + (total - doneCount) + ")", "已完成 (" + doneCount + ")"};
        for (int i = 0; i < filters.length; i++) {
            final int idx = i;
            TextView chip = createSelectableChip(filters[i], checklistFilter == i);
            chip.setOnClickListener(v -> {
                checklistFilter = idx;
                renderActiveTab();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            filterRow.addView(chip, lp);
        }
        contentContainer.addView(filterRow, createMarginLp(0, 0, 0, dp(12)));

        // Filtered Items
        List<StudyHubStore.ChecklistItem> visible = new ArrayList<>();
        for (StudyHubStore.ChecklistItem c : all) {
            if (checklistFilter == 1 && c.done) continue;
            if (checklistFilter == 2 && !c.done) continue;
            visible.add(c);
        }

        if (visible.isEmpty()) {
            contentContainer.addView(createEmptyStateCard(
                    "✅",
                    total == 0 ? "還沒有建立複習進度項目" : "目前篩選條件下沒有項目",
                    total == 0 ? "把考前必讀章節、錯題本、實習電路圖列成清單，每打勾一項還能幫 EE 電寶充電喔！" : "點上方切換檢視其他項目，或按右下角新增。",
                    "＋ 新增複習項目",
                    v -> showChecklistEditor(null)
            ));
            return;
        }

        for (StudyHubStore.ChecklistItem item : visible) {
            LinearLayout row = createCard(false);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(11), dp(12), dp(11));

            // Tactile Checkbox
            TextView check = new TextView(this);
            check.setText(item.done ? "✓" : "");
            check.setGravity(Gravity.CENTER);
            check.setTextColor(Color.WHITE);
            check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            check.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable ckBg = new GradientDrawable();
            ckBg.setCornerRadius(dp(9));
            if (item.done) {
                ckBg.setColor(Color.parseColor("#10B981"));
            } else {
                ckBg.setColor(Color.TRANSPARENT);
                ckBg.setStroke(dp(2), Color.parseColor(darkMode ? "#475569" : "#94A3B8"));
            }
            check.setBackground(ckBg);
            LinearLayout.LayoutParams ckLp = new LinearLayout.LayoutParams(dp(26), dp(26));
            ckLp.rightMargin = dp(12);
            row.addView(check, ckLp);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);

            TextView taskTv = new TextView(this);
            taskTv.setText(DiscordMarkdown.render(item.task));
            taskTv.setTextColor(item.done ? textSecondary() : textPrimary());
            taskTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            taskTv.setTypeface(item.done ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
            if (item.done) {
                taskTv.setPaintFlags(taskTv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            }
            textCol.addView(taskTv);

            TextView subjPill = new TextView(this);
            subjPill.setText(item.subject);
            subjPill.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));
            subjPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            subjPill.setTypeface(Typeface.DEFAULT_BOLD);
            subjPill.setPadding(dp(8), dp(2), dp(8), dp(2));
            GradientDrawable spBg = new GradientDrawable();
            spBg.setColor(darkMode ? Color.argb(40, 59, 130, 246) : Color.parseColor("#EFF6FF"));
            spBg.setCornerRadius(dp(999));
            subjPill.setBackground(spBg);
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            spLp.topMargin = dp(4);
            textCol.addView(subjPill, spLp);

            row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // Toggle on tap (each item awards pet EXP/charge once to prevent toggle-farming)
            View.OnClickListener toggleAction = v -> {
                boolean wasDone = item.done;
                item.done = !wasDone;
                boolean grantReward = !wasDone && !item.rewarded;
                if (grantReward) {
                    item.rewarded = true;
                }
                StudyHubStore.addOrUpdateChecklist(this, item);
                if (grantReward) {
                    EEPetManager.rewardStudyMilestone(this, 15, 8);
                    FunArcadeManager.addCoins(this, 8);
                    FunArcadeManager.BossAttackResult bossHit = FunArcadeManager.dealMilestoneBossDamage(this, 18);
                    List<GamificationManager.BadgeDef> badges = GamificationManager.recordChecklistCompleted(this);
                    if (bossHit != null && bossHit.defeated) {
                        SoundFxManager.playLevelUp(this);
                        Toast.makeText(this, bossHit.summaryText, Toast.LENGTH_LONG).show();
                    } else if (!badges.isEmpty()) {
                        GamificationManager.BadgeDef b = badges.get(0);
                        Toast.makeText(this, "🏆 解鎖成就「" + b.icon + " " + b.name + "」！", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "✅ 完成一項！+8 電能幣・魔王 -18 HP ⚡", Toast.LENGTH_SHORT).show();
                    }
                    HYJHomeWidgetProvider.requestUpdate(this);
                }
                renderActiveTab();
            };
            check.setOnClickListener(toggleAction);
            textCol.setOnClickListener(toggleAction);

            // Edit button
            Button editBtn = createSmallChipButton("✏️", false);
            editBtn.setOnClickListener(v -> showChecklistEditor(item));
            LinearLayout.LayoutParams edLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            edLp.leftMargin = dp(8);
            row.addView(editBtn, edLp);

            // Delete button (with confirmation sheet to prevent accidental tap next to edit)
            Button delBtn = createSmallChipButton("✕", true);
            delBtn.setOnClickListener(v -> showConfirmDeleteSheet(
                    "刪除複習清單項目",
                    "確定要刪除「" + DiscordMarkdown.strip(item.task) + "」嗎？",
                    () -> {
                        StudyHubStore.deleteChecklistItem(this, item.id);
                        renderActiveTab();
                    }));
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlLp.leftMargin = dp(6);
            row.addView(delBtn, dlLp);

            contentContainer.addView(row);
        }
    }

    private void showChecklistEditor(StudyHubStore.ChecklistItem existing) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle(existing == null ? "✅ 新增考前複習項目" : "✅ 編輯複習項目"));

        final String[] pickedSubject = {existing != null ? existing.subject : StudyHubStore.SUBJECT_PRESETS[0]};

        root.addView(createFieldLabel("科目分類"));
        root.addView(createSubjectSelectorScroll(pickedSubject, null), createMarginLp(0, dp(6), 0, dp(10)));

        root.addView(createFieldLabel("待完成複習任務"));
        EditText taskEt = createStyledInput("例如：刷完第 5 章正反器題庫、重做錯題本", existing != null ? existing.task : "");
        root.addView(taskEt, createMarginLp(0, dp(4), 0, dp(14)));

        root.addView(createSheetButtonRow(sheet, existing == null ? "加入清單" : "儲存修改", () -> {
            String task = taskEt.getText().toString().trim();
            if (task.isEmpty()) {
                Toast.makeText(this, "請輸入複習任務內容", Toast.LENGTH_SHORT).show();
                return;
            }
            StudyHubStore.ChecklistItem item = existing != null ? existing : new StudyHubStore.ChecklistItem();
            item.subject = pickedSubject[0];
            item.task = task;
            StudyHubStore.addOrUpdateChecklist(this, item);
            sheet.dismiss();
            renderActiveTab();
        }));
        finishBottomSheet(sheet, root);
    }

    // ==================== TAB 3: 段考考程表 & 每週課表 ====================

    private void renderScheduleTab() {
        // Segmented Toggle
        LinearLayout segWrap = new LinearLayout(this);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(Color.parseColor(darkMode ? "#162035" : "#E2E8F0"));
        segBg.setCornerRadius(dp(14));
        segWrap.setBackground(segBg);

        TextView examSeg = createSegmentItem("📝 段考考程表", !weeklyScheduleMode);
        examSeg.setOnClickListener(v -> {
            weeklyScheduleMode = false;
            renderActiveTab();
        });
        TextView weekSeg = createSegmentItem("📅 每週課表", weeklyScheduleMode);
        weekSeg.setOnClickListener(v -> {
            weeklyScheduleMode = true;
            renderActiveTab();
        });

        segWrap.addView(examSeg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        segWrap.addView(weekSeg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        contentContainer.addView(segWrap, createMarginLp(0, 0, 0, dp(10)));

        // Quick AI Import & HD Wallpaper / Card Export Row
        LinearLayout quickBar = new LinearLayout(this);
        quickBar.setOrientation(LinearLayout.HORIZONTAL);

        Button aiImportBtn = new Button(this);
        aiImportBtn.setText("🤖 AI 提示詞＆Excel匯入");
        aiImportBtn.setAllCaps(false);
        aiImportBtn.setTextColor(Color.WHITE);
        aiImportBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        aiImportBtn.setTypeface(Typeface.DEFAULT_BOLD);
        aiImportBtn.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable aiBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#0D9488"), Color.parseColor("#2563EB")}
        );
        aiBg.setCornerRadius(dp(12));
        aiImportBtn.setBackground(aiBg);
        aiImportBtn.setOnClickListener(v -> {
            if (scheduleAiImportSheet != null) {
                scheduleAiImportSheet.show(weeklyScheduleMode, importedWeekly -> {
                    weeklyScheduleMode = importedWeekly;
                    renderActiveTab();
                });
            }
        });
        LinearLayout.LayoutParams aiLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f);
        aiLp.rightMargin = dp(8);
        quickBar.addView(aiImportBtn, aiLp);

        Button exportCardBtn = createSmallChipButton(weeklyScheduleMode ? "📌 放到桌面" : "🖼️ 考程圖卡", false);
        exportCardBtn.setPadding(dp(10), dp(9), dp(10), dp(9));
        exportCardBtn.setOnClickListener(v -> {
            if (weeklyScheduleMode) {
                HYJTimetableWidgetProvider.requestUpdate(this);
                boolean pinned = HYJTimetableWidgetProvider.requestPinWidget(this);
                if (pinned) {
                    Toast.makeText(this, "📌 請在系統彈窗按「新增」，即可把「HYJ 每週課表」小工具放到桌面！", Toast.LENGTH_LONG).show();
                } else {
                    Dialog guide = createBottomSheetDialog();
                    LinearLayout gRoot = createSheetRoot();
                    gRoot.addView(createSheetTitle("📌 新增「HYJ 每週課表」桌面小工具"));
                    TextView gText = new TextView(this);
                    gText.setText("你的手機桌面不支援一鍵釘選，請手動 3 步驟加入：\n\n"
                            + "1. 回到手機桌面，長按空白處\n"
                            + "2. 點選「小工具 / 桌面組件」→ 找到「HYJ 刷題」\n"
                            + "3. 拖曳「HYJ 每週課表」放到桌面（可自由調整大小，會自動高亮今日與上課中課程！）");
                    gText.setTextColor(textSecondary());
                    gText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    gText.setLineSpacing(dp(3), 1f);
                    gRoot.addView(gText, createMarginLp(0, 0, 0, dp(14)));

                    LinearLayout gBtns = new LinearLayout(this);
                    gBtns.setOrientation(LinearLayout.HORIZONTAL);
                    Button saveImgBtn = createSmallChipButton("🖼️ 另存課表圖卡", false);
                    saveImgBtn.setOnClickListener(bv -> {
                        guide.dismiss();
                        ScheduleCardExporter.shareWeeklyWallpaperAsync(this, StudyHubStore.loadWeeklyTimetable(this), darkMode);
                    });
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    slp.rightMargin = dp(8);
                    gBtns.addView(saveImgBtn, slp);

                    Button okBtn = createSmallChipButton("我知道了", true);
                    okBtn.setOnClickListener(bv -> guide.dismiss());
                    gBtns.addView(okBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    gRoot.addView(gBtns);
                    finishBottomSheet(guide, gRoot);
                }
            } else {
                ScheduleCardExporter.shareExamScheduleCardAsync(this, StudyHubStore.loadExamSchedule(this), darkMode);
            }
        });
        if (weeklyScheduleMode) {
            exportCardBtn.setOnLongClickListener(v -> {
                ScheduleCardExporter.shareWeeklyWallpaperAsync(this, StudyHubStore.loadWeeklyTimetable(this), darkMode);
                return true;
            });
        }
        quickBar.addView(exportCardBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f));
        contentContainer.addView(quickBar, createMarginLp(0, 0, 0, dp(12)));

        if (weeklyScheduleMode) {
            renderWeeklyTimetableContent();
        } else {
            renderExamScheduleContent();
        }
    }

    private void renderExamScheduleContent() {
        List<StudyHubStore.ExamSessionItem> sessions = StudyHubStore.loadExamSchedule(this);
        if (sessions.isEmpty()) {
            contentContainer.addView(createEmptyStateCard(
                    "📝",
                    "尚未建立段考考程表",
                    "輸入每節考試的日期、時間、科目與考試範圍，系統會自動標亮「🔥 考試進行中」與「⚡ 下一節考試」！",
                    "＋ 新增第一節考程",
                    v -> showExamSessionEditor(null)
            ));
            return;
        }

        long now = System.currentTimeMillis();
        int nextUpcomingId = -1;
        for (StudyHubStore.ExamSessionItem s : sessions) {
            if (s.getStartMillis() > now) {
                nextUpcomingId = s.id;
                break;
            }
        }

        for (StudyHubStore.ExamSessionItem s : sessions) {
            boolean inProgress = now >= s.getStartMillis() && now <= s.getEndMillis();
            boolean isNext = (s.id == nextUpcomingId);
            boolean finished = now > s.getEndMillis();

            LinearLayout card = createCard(inProgress || isNext);
            if (inProgress) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor(darkMode ? "#2E1C14" : "#FFF7ED"));
                bg.setCornerRadius(dp(16));
                bg.setStroke(dp(2), Color.parseColor("#F97316"));
                card.setBackground(bg);
            } else if (isNext) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor(darkMode ? "#162544" : "#EFF6FF"));
                bg.setCornerRadius(dp(16));
                bg.setStroke(dp(2), Color.parseColor("#3B82F6"));
                card.setBackground(bg);
            } else if (finished) {
                card.setAlpha(0.68f);
            }

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView metaTv = new TextView(this);
            metaTv.setText("📅 " + s.dateLabel + "  •  " + s.periodLabel + "  (" + s.formatTimeRange() + ")");
            metaTv.setTextColor(textSecondary());
            metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            metaTv.setTypeface(Typeface.DEFAULT_BOLD);
            topRow.addView(metaTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (inProgress || isNext || finished) {
                TextView statusBadge = new TextView(this);
                statusBadge.setText(inProgress ? "🔥 考試進行中" : (isNext ? "⚡ 下一節考試" : "已結束"));
                statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                statusBadge.setTypeface(Typeface.DEFAULT_BOLD);
                statusBadge.setTextColor(Color.WHITE);
                statusBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
                GradientDrawable sbBg = new GradientDrawable();
                sbBg.setColor(Color.parseColor(inProgress ? "#EA580C" : (isNext ? "#2563EB" : "#64748B")));
                sbBg.setCornerRadius(dp(999));
                statusBadge.setBackground(sbBg);
                topRow.addView(statusBadge);
            }
            card.addView(topRow);

            TextView subjTv = new TextView(this);
            subjTv.setText(s.subject);
            subjTv.setTextColor(textPrimary());
            subjTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            subjTv.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(subjTv, createMarginLp(0, dp(6), 0, dp(2)));

            if (s.scope != null && !s.scope.trim().isEmpty()) {
                TextView scopeTv = new TextView(this);
                scopeTv.setText(DiscordMarkdown.renderWithPrefix("📖 範圍：", s.scope.trim()));
                scopeTv.setTextColor(textSecondary());
                scopeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                card.addView(scopeTv, createMarginLp(0, dp(2), 0, dp(4)));
            }

            LinearLayout actRow = new LinearLayout(this);
            actRow.setOrientation(LinearLayout.HORIZONTAL);
            actRow.setGravity(Gravity.END);
            Button editBtn = createSmallChipButton("✏️ 編輯", false);
            editBtn.setOnClickListener(v -> showExamSessionEditor(s));
            actRow.addView(editBtn);

            Button delBtn = createSmallChipButton("🗑️ 刪除", true);
            delBtn.setOnClickListener(v -> showConfirmDeleteSheet(
                    "刪除考程",
                    "確定要刪除「" + s.subject + "（" + s.dateLabel + "）」嗎？",
                    () -> {
                        StudyHubStore.deleteExamSession(this, s.id);
                        renderActiveTab();
                    }));
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlLp.leftMargin = dp(8);
            actRow.addView(delBtn, dlLp);
            card.addView(actRow, createMarginLp(0, dp(8), 0, 0));

            contentContainer.addView(card);
        }
    }

    private void showExamSessionEditor(StudyHubStore.ExamSessionItem existing) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle(existing == null ? "📝 新增段考考程" : "📝 編輯段考考程"));

        Calendar cal = Calendar.getInstance();
        final int[] pY = {existing != null ? existing.year : cal.get(Calendar.YEAR)};
        final int[] pM = {existing != null ? existing.month : (cal.get(Calendar.MONTH) + 1)};
        final int[] pD = {existing != null ? existing.day : cal.get(Calendar.DAY_OF_MONTH)};
        final int[] sH = {existing != null ? existing.startHour : 8};
        final int[] sMin = {existing != null ? existing.startMinute : 10};
        final int[] eH = {existing != null ? existing.endHour : 9};
        final int[] eMin = {existing != null ? existing.endMinute : 0};

        int dlgTheme = darkMode
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;

        root.addView(createFieldLabel("考試科目（可點選快填或自訂）"));
        EditText subjEt = createStyledInput("例如：數位邏輯", existing != null ? existing.subject : "");
        final String[] dummyPick = {existing != null ? existing.subject : ""};
        root.addView(createSubjectSelectorScroll(dummyPick, s -> subjEt.setText(s)), createMarginLp(0, dp(4), 0, dp(6)));
        root.addView(subjEt, createMarginLp(0, 0, 0, dp(10)));

        root.addView(createFieldLabel("日期與節次"));
        LinearLayout dpRow = new LinearLayout(this);
        dpRow.setOrientation(LinearLayout.HORIZONTAL);

        Button dateBtn = createPickerButton(String.format(Locale.US, "📅 %04d/%02d/%02d", pY[0], pM[0], pD[0]));
        dateBtn.setOnClickListener(v -> new DatePickerDialog(this, dlgTheme, (view, y, m, d) -> {
            pY[0] = y;
            pM[0] = m + 1;
            pD[0] = d;
            dateBtn.setText(String.format(Locale.US, "📅 %04d/%02d/%02d", y, m + 1, d));
        }, pY[0], pM[0] - 1, pD[0]).show());
        dpRow.addView(dateBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));

        EditText periodEt = createStyledInput("第 1 節", existing != null ? existing.periodLabel : "第 1 節");
        LinearLayout.LayoutParams peLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        peLp.leftMargin = dp(8);
        dpRow.addView(periodEt, peLp);
        root.addView(dpRow, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("起迄時間"));
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);

        Button startBtn = createPickerButton(String.format(Locale.US, "開始 %02d:%02d", sH[0], sMin[0]));
        startBtn.setOnClickListener(v -> new TimePickerDialog(this, dlgTheme, (view, h, m) -> {
            sH[0] = h;
            sMin[0] = m;
            startBtn.setText(String.format(Locale.US, "開始 %02d:%02d", h, m));
        }, sH[0], sMin[0], true).show());
        timeRow.addView(startBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button endBtn = createPickerButton(String.format(Locale.US, "結束 %02d:%02d", eH[0], eMin[0]));
        endBtn.setOnClickListener(v -> new TimePickerDialog(this, dlgTheme, (view, h, m) -> {
            eH[0] = h;
            eMin[0] = m;
            endBtn.setText(String.format(Locale.US, "結束 %02d:%02d", h, m));
        }, eH[0], eMin[0], true).show());
        LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ebLp.leftMargin = dp(8);
        timeRow.addView(endBtn, ebLp);
        root.addView(timeRow, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("考試範圍／備註（選填）"));
        EditText scopeEt = createStyledInput("例如：Ch.4~Ch.6 卡諾圖與正反器", existing != null ? existing.scope : "");
        root.addView(scopeEt, createMarginLp(0, dp(4), 0, dp(14)));

        root.addView(createSheetButtonRow(sheet, "儲存考程", () -> {
            String subj = subjEt.getText().toString().trim();
            if (subj.isEmpty()) {
                Toast.makeText(this, "請輸入考試科目", Toast.LENGTH_SHORT).show();
                return;
            }
            if ((eH[0] * 60 + eMin[0]) <= (sH[0] * 60 + sMin[0])) {
                Toast.makeText(this, "結束時間需晚於開始時間", Toast.LENGTH_SHORT).show();
                return;
            }
            StudyHubStore.ExamSessionItem item = existing != null ? existing : new StudyHubStore.ExamSessionItem();
            item.year = pY[0];
            item.month = pM[0];
            item.day = pD[0];
            item.dateLabel = String.format(Locale.US, "%04d/%02d/%02d", pY[0], pM[0], pD[0]);
            String p = periodEt.getText().toString().trim();
            item.periodLabel = p.isEmpty() ? "第 1 節" : p;
            item.startHour = sH[0];
            item.startMinute = sMin[0];
            item.endHour = eH[0];
            item.endMinute = eMin[0];
            item.subject = subj;
            item.scope = scopeEt.getText().toString().trim();
            StudyHubStore.saveExamSession(this, item);
            sheet.dismiss();
            renderActiveTab();
        }));
        finishBottomSheet(sheet, root);
    }

    private void renderWeeklyTimetableContent() {
        Calendar nowCal = Calendar.getInstance();
        int dow = nowCal.get(Calendar.DAY_OF_WEEK);
        int actualTodayWd = (dow >= Calendar.MONDAY && dow <= Calendar.FRIDAY) ? (dow - Calendar.MONDAY + 1) : -1;
        int nowMins = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE);

        // Mon..Fri chips (marks Today with a subtle dot!)
        LinearLayout dayRow = new LinearLayout(this);
        dayRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < WEEKDAY_LABELS.length; i++) {
            final int wd = i + 1;
            String label = WEEKDAY_LABELS[i] + (wd == actualTodayWd ? "·今" : "");
            TextView chip = createSelectableChip(label, selectedWeekday == wd);
            chip.setGravity(Gravity.CENTER);
            chip.setOnClickListener(v -> {
                selectedWeekday = wd;
                renderActiveTab();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < WEEKDAY_LABELS.length - 1) lp.rightMargin = dp(6);
            dayRow.addView(chip, lp);
        }
        contentContainer.addView(dayRow, createMarginLp(0, 0, 0, dp(12)));

        List<StudyHubStore.ClassSlotItem> all = StudyHubStore.loadWeeklyTimetable(this);
        List<StudyHubStore.ClassSlotItem> dayList = new ArrayList<>();
        for (StudyHubStore.ClassSlotItem slot : all) {
            if (slot.weekday == selectedWeekday) dayList.add(slot);
        }

        if (dayList.isEmpty()) {
            contentContainer.addView(createEmptyStateCard(
                    "📅",
                    WEEKDAY_LABELS[selectedWeekday - 1] + " 還沒有排入課程",
                    "可以按上方「🤖 AI 提示詞＆Excel匯入」讓 AI 直接幫你轉整週課表，或手動新增單節課程！",
                    "＋ 新增 " + WEEKDAY_LABELS[selectedWeekday - 1] + " 課程",
                    v -> showClassSlotEditor(null)
            ));
            return;
        }

        // Detect live in-progress class & next class when viewing Today
        int activePeriod = -1;
        int nextPeriod = -1;
        StudyHubStore.ClassSlotItem liveSlot = null;
        StudyHubStore.ClassSlotItem nextSlot = null;
        if (selectedWeekday == actualTodayWd) {
            for (StudyHubStore.ClassSlotItem s : dayList) {
                int pIdx = clamp(s.period - 1, 0, CLASS_PERIOD_MINS.length - 1);
                int startM = CLASS_PERIOD_MINS[pIdx][0];
                int endM = CLASS_PERIOD_MINS[pIdx][1];
                if (nowMins >= startM && nowMins <= endM) {
                    activePeriod = s.period;
                    liveSlot = s;
                } else if (nowMins < startM && nextPeriod < 0) {
                    nextPeriod = s.period;
                    nextSlot = s;
                }
            }
            if (liveSlot != null || nextSlot != null) {
                LinearLayout statusBanner = new LinearLayout(this);
                statusBanner.setOrientation(LinearLayout.HORIZONTAL);
                statusBanner.setGravity(Gravity.CENTER_VERTICAL);
                statusBanner.setPadding(dp(13), dp(10), dp(13), dp(10));
                GradientDrawable sbBg = new GradientDrawable();
                boolean isNow = liveSlot != null;
                sbBg.setColor(Color.parseColor(isNow
                        ? (darkMode ? "#2E1C14" : "#FFF7ED")
                        : (darkMode ? "#162544" : "#EFF6FF")));
                sbBg.setCornerRadius(dp(14));
                sbBg.setStroke(dp(1), Color.parseColor(isNow ? "#F97316" : "#3B82F6"));
                statusBanner.setBackground(sbBg);

                StudyHubStore.ClassSlotItem target = isNow ? liveSlot : nextSlot;
                int tIdx = clamp(target.period - 1, 0, CLASS_PERIOD_MINS.length - 1);
                String tStr = String.format(Locale.US, "%02d:%02d",
                        CLASS_PERIOD_MINS[tIdx][0] / 60, CLASS_PERIOD_MINS[tIdx][0] % 60);
                TextView statusTv = new TextView(this);
                statusTv.setText((isNow ? "🔥 上課中：" : "⚡ 下堂課：")
                        + "第 " + target.period + " 節 " + target.subject
                        + "（" + tStr + "）"
                        + (target.roomOrNote != null && !target.roomOrNote.isEmpty() ? " · 📍 " + target.roomOrNote : ""));
                statusTv.setTextColor(Color.parseColor(isNow
                        ? (darkMode ? "#FDBA74" : "#C2410C")
                        : (darkMode ? "#93C5FD" : "#1D4ED8")));
                statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                statusTv.setTypeface(Typeface.DEFAULT_BOLD);
                statusBanner.addView(statusTv);
                contentContainer.addView(statusBanner, createMarginLp(0, 0, 0, dp(10)));
            }
        }

        for (StudyHubStore.ClassSlotItem slot : dayList) {
            boolean isLive = (slot.period == activePeriod);
            boolean isNext = (!isLive && slot.period == nextPeriod);

            LinearLayout card = createCard(isLive || isNext);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            if (isLive) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor(darkMode ? "#2E1C14" : "#FFF7ED"));
                bg.setCornerRadius(dp(16));
                bg.setStroke(dp(2), Color.parseColor("#F97316"));
                card.setBackground(bg);
            } else if (isNext) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor(darkMode ? "#162544" : "#EFF6FF"));
                bg.setCornerRadius(dp(16));
                bg.setStroke(dp(2), Color.parseColor("#3B82F6"));
                card.setBackground(bg);
            }

            int pIdx = clamp(slot.period - 1, 0, CLASS_PERIOD_MINS.length - 1);
            String periodStartStr = String.format(Locale.US, "%02d:%02d",
                    CLASS_PERIOD_MINS[pIdx][0] / 60, CLASS_PERIOD_MINS[pIdx][0] % 60);

            TextView periodBadge = new TextView(this);
            periodBadge.setText("第 " + slot.period + " 節\n" + periodStartStr);
            periodBadge.setGravity(Gravity.CENTER);
            periodBadge.setTextColor(Color.WHITE);
            periodBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            periodBadge.setTypeface(Typeface.DEFAULT_BOLD);
            periodBadge.setPadding(dp(11), dp(7), dp(11), dp(7));
            GradientDrawable pbBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    isLive
                            ? new int[]{Color.parseColor("#EA580C"), Color.parseColor("#F59E0B")}
                            : new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
            );
            pbBg.setCornerRadius(dp(12));
            periodBadge.setBackground(pbBg);
            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pbLp.rightMargin = dp(12);
            card.addView(periodBadge, pbLp);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);

            TextView subjTv = new TextView(this);
            subjTv.setText(slot.subject + (isLive ? "  🔥" : (isNext ? "  ⚡" : "")));
            subjTv.setTextColor(textPrimary());
            subjTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
            subjTv.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(subjTv);

            if (slot.roomOrNote != null && !slot.roomOrNote.trim().isEmpty()) {
                TextView roomTv = new TextView(this);
                roomTv.setText(DiscordMarkdown.renderWithPrefix("📍 ", slot.roomOrNote.trim()));
                roomTv.setTextColor(textSecondary());
                roomTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                col.addView(roomTv);
            }
            card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button editBtn = createSmallChipButton("✏️", false);
            editBtn.setOnClickListener(v -> showClassSlotEditor(slot));
            card.addView(editBtn);

            Button delBtn = createSmallChipButton("🗑️", true);
            delBtn.setOnClickListener(v -> showConfirmDeleteSheet(
                    "刪除課程",
                    "確定要刪除" + WEEKDAY_LABELS[slot.weekday - 1] + "第 " + slot.period + " 節「" + slot.subject + "」嗎？",
                    () -> {
                        StudyHubStore.deleteClassSlot(this, slot.id);
                        renderActiveTab();
                    }));
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlLp.leftMargin = dp(6);
            card.addView(delBtn, dlLp);

            contentContainer.addView(card);
        }
    }

    private void showClassSlotEditor(StudyHubStore.ClassSlotItem existing) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle(existing == null ? "📅 新增每週課程" : "📅 編輯課程"));

        final int[] pickedWd = {existing != null ? existing.weekday : selectedWeekday};
        final int[] pickedPeriod = {existing != null ? existing.period : 1};

        root.addView(createFieldLabel("星期"));
        LinearLayout wdRow = new LinearLayout(this);
        wdRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] wdChips = new TextView[5];
        for (int i = 0; i < 5; i++) {
            final int wd = i + 1;
            wdChips[i] = createSelectableChip(WEEKDAY_LABELS[i], pickedWd[0] == wd);
            wdChips[i].setGravity(Gravity.CENTER);
            wdChips[i].setOnClickListener(v -> {
                pickedWd[0] = wd;
                for (int j = 0; j < 5; j++) styleChipView(wdChips[j], pickedWd[0] == (j + 1));
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 4) lp.rightMargin = dp(6);
            wdRow.addView(wdChips[i], lp);
        }
        root.addView(wdRow, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("節次"));
        HorizontalScrollView pScroll = new HorizontalScrollView(this);
        pScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout pRow = new LinearLayout(this);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] pChips = new TextView[8];
        for (int i = 0; i < 8; i++) {
            final int p = i + 1;
            pChips[i] = createSelectableChip("第" + p + "節", pickedPeriod[0] == p);
            pChips[i].setOnClickListener(v -> {
                pickedPeriod[0] = p;
                for (int j = 0; j < 8; j++) styleChipView(pChips[j], pickedPeriod[0] == (j + 1));
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < 7) lp.rightMargin = dp(6);
            pRow.addView(pChips[i], lp);
        }
        pScroll.addView(pRow);
        root.addView(pScroll, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("科目名稱"));
        EditText subjEt = createStyledInput("例如：基本電學、工業配線實習", existing != null ? existing.subject : "");
        final String[] dummy = {existing != null ? existing.subject : ""};
        root.addView(createSubjectSelectorScroll(dummy, s -> subjEt.setText(s)), createMarginLp(0, dp(4), 0, dp(6)));
        root.addView(subjEt, createMarginLp(0, 0, 0, dp(10)));

        root.addView(createFieldLabel("教室／備註（選填）"));
        EditText roomEt = createStyledInput("例如：電機館 3F 實習工場", existing != null ? existing.roomOrNote : "");
        root.addView(roomEt, createMarginLp(0, dp(4), 0, dp(14)));

        root.addView(createSheetButtonRow(sheet, "儲存課程", () -> {
            String subj = subjEt.getText().toString().trim();
            if (subj.isEmpty()) {
                Toast.makeText(this, "請輸入科目名稱", Toast.LENGTH_SHORT).show();
                return;
            }
            StudyHubStore.ClassSlotItem item = existing != null ? existing : new StudyHubStore.ClassSlotItem();
            item.weekday = pickedWd[0];
            item.period = pickedPeriod[0];
            item.subject = subj;
            item.roomOrNote = roomEt.getText().toString().trim();
            selectedWeekday = pickedWd[0];
            StudyHubStore.saveClassSlot(this, item);
            sheet.dismiss();
            renderActiveTab();
        }));
        finishBottomSheet(sheet, root);
    }

    // TAB 4 (Sticky Notes) & TAB 5 (Photo Vault) extracted to StickyNotesController & PhotoVaultController

    // ==================== Reusable Modern UI Helpers ====================

    interface StringConsumer {
        void accept(String value);
    }

    HorizontalScrollView createSubjectSelectorScroll(String[] pickedHolder, StringConsumer onPick) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] chips = new TextView[StudyHubStore.SUBJECT_PRESETS.length];
        for (int i = 0; i < StudyHubStore.SUBJECT_PRESETS.length; i++) {
            final String s = StudyHubStore.SUBJECT_PRESETS[i];
            chips[i] = createSelectableChip(s, s.equals(pickedHolder[0]));
            chips[i].setOnClickListener(v -> {
                pickedHolder[0] = s;
                for (int j = 0; j < chips.length; j++) {
                    styleChipView(chips[j], StudyHubStore.SUBJECT_PRESETS[j].equals(s));
                }
                if (onPick != null) onPick.accept(s);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < chips.length - 1) lp.rightMargin = dp(6);
            row.addView(chips[i], lp);
        }
        scroll.addView(row);
        return scroll;
    }

    LinearLayout createColorPickerRow(String[] pickedColorHolder) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] chips = new TextView[StudyHubStore.NOTE_COLORS.length];
        for (int i = 0; i < StudyHubStore.NOTE_COLORS.length; i++) {
            final String key = StudyHubStore.NOTE_COLORS[i][0];
            final String label = StudyHubStore.NOTE_COLORS[i][1];
            final String accentHex = darkMode ? StudyHubStore.NOTE_COLORS[i][7] : StudyHubStore.NOTE_COLORS[i][4];
            final String bgHex = darkMode ? StudyHubStore.NOTE_COLORS[i][5] : StudyHubStore.NOTE_COLORS[i][2];

            TextView c = new TextView(this);
            c.setText(label);
            c.setGravity(Gravity.CENTER);
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            c.setTypeface(Typeface.DEFAULT_BOLD);
            c.setTextColor(Color.parseColor(accentHex));
            c.setPadding(dp(8), dp(8), dp(8), dp(8));
            chips[i] = c;

            Runnable apply = () -> {
                for (int j = 0; j < chips.length; j++) {
                    boolean sel = StudyHubStore.NOTE_COLORS[j][0].equals(pickedColorHolder[0]);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setColor(Color.parseColor(darkMode ? StudyHubStore.NOTE_COLORS[j][5] : StudyHubStore.NOTE_COLORS[j][2]));
                    gd.setCornerRadius(dp(10));
                    gd.setStroke(dp(sel ? 2 : 1), Color.parseColor(sel
                            ? (darkMode ? StudyHubStore.NOTE_COLORS[j][7] : StudyHubStore.NOTE_COLORS[j][4])
                            : (darkMode ? StudyHubStore.NOTE_COLORS[j][6] : StudyHubStore.NOTE_COLORS[j][3])));
                    chips[j].setBackground(gd);
                }
            };
            c.setOnClickListener(v -> {
                pickedColorHolder[0] = key;
                apply.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < chips.length - 1) lp.rightMargin = dp(6);
            row.addView(c, lp);
            if (i == chips.length - 1) apply.run();
        }
        return row;
    }

    private LinearLayout createCard(boolean elevated) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(14), dp(15), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardBgColor());
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), borderColor());
        card.setBackground(bg);
        if (elevated) {
            card.setElevation(dp(3));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    LinearLayout createEmptyStateCard(String emoji, String title, String desc,
                                              String ctaText, View.OnClickListener onCta) {
        LinearLayout card = createCard(false);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(22), dp(28), dp(22), dp(26));

        TextView eTv = new TextView(this);
        eTv.setText(emoji);
        eTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        card.addView(eTv);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(textPrimary());
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setGravity(Gravity.CENTER);
        card.addView(tTv, createMarginLp(0, dp(10), 0, dp(6)));

        TextView dTv = new TextView(this);
        dTv.setText(desc);
        dTv.setTextColor(textSecondary());
        dTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dTv.setGravity(Gravity.CENTER);
        dTv.setLineSpacing(dp(3), 1f);
        card.addView(dTv, createMarginLp(0, 0, 0, dp(16)));

        Button cta = new Button(this);
        cta.setText(ctaText);
        cta.setAllCaps(false);
        cta.setTextColor(Color.WHITE);
        cta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cta.setTypeface(Typeface.DEFAULT_BOLD);
        cta.setPadding(dp(20), dp(11), dp(20), dp(11));
        cta.setMinHeight(0);
        cta.setMinimumHeight(0);
        cta.setStateListAnimator(null);
        GradientDrawable cBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
        );
        cBg.setCornerRadius(dp(999));
        cta.setBackground(cBg);
        cta.setOnClickListener(onCta);
        card.addView(cta);

        return card;
    }

    private LinearLayout createMiniStatBox(String label, String value, TextView[] valueOut) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(8), dp(10), dp(8), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(darkMode ? "#162035" : "#F8FAFC"));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), borderColor());
        box.setBackground(bg);

        TextView vTv = new TextView(this);
        vTv.setText(value);
        vTv.setGravity(Gravity.CENTER);
        vTv.setTextColor(textPrimary());
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        vTv.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(vTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (valueOut != null && valueOut.length > 0) {
            valueOut[0] = vTv;
        }

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setGravity(Gravity.CENTER);
        lTv.setTextColor(textSecondary());
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.topMargin = dp(2);
        box.addView(lTv, lLp);
        return box;
    }

    LinearLayout createProgressBar(int value, int max, String fillHex) {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable tBg = new GradientDrawable();
        tBg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#E2E8F0"));
        tBg.setCornerRadius(dp(999));
        track.setBackground(tBg);
        updateProgressBar(track, value, max, fillHex);
        return track;
    }

    private void updateProgressBar(LinearLayout track, int value, int max, String fillHex) {
        if (track == null) return;
        track.removeAllViews();
        float frac = Math.max(0f, Math.min(1f, max <= 0 ? 0f : (float) value / max));
        if (frac > 0.001f) {
            View fill = new View(this);
            GradientDrawable fBg = new GradientDrawable();
            fBg.setColor(Color.parseColor(fillHex));
            fBg.setCornerRadius(dp(999));
            fill.setBackground(fBg);
            track.addView(fill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, frac));
        }
        if (frac < 0.999f) {
            track.addView(new View(this), new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - frac));
        }
    }

    private TextView createSegmentItem(String text, boolean active) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setTextColor(active ? Color.WHITE : textSecondary());
        tv.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable bg = new GradientDrawable();
        if (active) {
            bg.setColors(new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")});
            bg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        } else {
            bg.setColor(Color.TRANSPARENT);
        }
        bg.setCornerRadius(dp(11));
        tv.setBackground(bg);
        return tv;
    }

    TextView createSelectableChip(String text, boolean selected) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        styleChipView(tv, selected);
        return tv;
    }

    void styleChipView(TextView tv, boolean selected) {
        tv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setTextColor(selected ? Color.WHITE : textSecondary());
        GradientDrawable bg = new GradientDrawable();
        if (selected) {
            bg.setColor(Color.parseColor("#2563EB"));
        } else {
            bg.setColor(cardBgColor());
            bg.setStroke(dp(1), borderColor());
        }
        bg.setCornerRadius(dp(999));
        tv.setBackground(bg);
    }

    Button createSmallChipButton(String label, boolean danger) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(11), dp(6), dp(11), dp(6));
        b.setStateListAnimator(null);

        GradientDrawable bg = new GradientDrawable();
        if (danger) {
            b.setTextColor(Color.parseColor(darkMode ? "#FCA5A5" : "#DC2626"));
            bg.setColor(darkMode ? Color.argb(42, 239, 68, 68) : Color.parseColor("#FEF2F2"));
            bg.setStroke(dp(1), darkMode ? Color.argb(72, 248, 113, 113) : Color.parseColor("#FECACA"));
        } else {
            b.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));
            bg.setColor(darkMode ? Color.argb(42, 59, 130, 246) : Color.parseColor("#EFF6FF"));
            bg.setStroke(dp(1), darkMode ? Color.argb(72, 96, 165, 250) : Color.parseColor("#BFDBFE"));
        }
        bg.setCornerRadius(dp(999));
        b.setBackground(bg);
        return b;
    }

    Button createFrostedButton(String label) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setPadding(dp(13), dp(7), dp(13), dp(7));
        btn.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#24FFFFFF"));
        bg.setCornerRadius(dp(999));
        bg.setStroke(dp(1), Color.parseColor("#38FFFFFF"));
        btn.setBackground(bg);
        return btn;
    }

    private Button createPickerButton(String label) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(textPrimary());
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        btn.setPadding(dp(13), dp(11), dp(13), dp(11));
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(inputBgColor());
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), borderColor());
        btn.setBackground(bg);
        return btn;
    }

    EditText createStyledInput(String hint, String initial) {
        EditText et = new EditText(this);
        et.setHint(hint);
        if (initial != null) et.setText(initial);
        et.setSingleLine(true);
        et.setTextColor(textPrimary());
        et.setHintTextColor(textSecondary());
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setPadding(dp(13), dp(11), dp(13), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(inputBgColor());
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), borderColor());
        et.setBackground(bg);
        return et;
    }

    // ==================== Bottom Sheet Helpers ====================

    Dialog createBottomSheetDialog() {
        Dialog sheet = new Dialog(this,
                darkMode ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return sheet;
    }

    LinearLayout createSheetRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(14), dp(20), dp(22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(darkMode ? "#111827" : "#FFFFFF"));
        float r = dp(24);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        if (darkMode) {
            bg.setStroke(dp(1), Color.argb(38, 226, 232, 240));
        }
        root.setBackground(bg);

        View handle = new View(this);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor(darkMode ? "#475569" : "#CBD5E1"));
        hBg.setCornerRadius(dp(99));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(12);
        root.addView(handle, hLp);
        return root;
    }

    TextView createSheetTitle(String title) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(textPrimary());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    TextView createFieldLabel(String label) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(textSecondary());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    LinearLayout createSheetButtonRow(Dialog sheet, String primaryLabel, Runnable onSave) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        Button cancelBtn = new Button(this);
        cancelBtn.setText("取消");
        cancelBtn.setAllCaps(false);
        cancelBtn.setTextColor(textSecondary());
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cancelBtn.setTypeface(Typeface.DEFAULT_BOLD);
        cancelBtn.setPadding(dp(18), dp(12), dp(18), dp(12));
        cancelBtn.setMinHeight(0);
        cancelBtn.setMinimumHeight(0);
        cancelBtn.setStateListAnimator(null);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(inputBgColor());
        cBg.setCornerRadius(dp(999));
        cBg.setStroke(dp(1), borderColor());
        cancelBtn.setBackground(cBg);
        cancelBtn.setOnClickListener(v -> sheet.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.rightMargin = dp(10);
        row.addView(cancelBtn, cLp);

        Button saveBtn = new Button(this);
        saveBtn.setText(primaryLabel);
        saveBtn.setAllCaps(false);
        saveBtn.setTextColor(Color.WHITE);
        saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        saveBtn.setTypeface(Typeface.DEFAULT_BOLD);
        saveBtn.setPadding(dp(18), dp(12), dp(18), dp(12));
        saveBtn.setMinHeight(0);
        saveBtn.setMinimumHeight(0);
        saveBtn.setStateListAnimator(null);
        GradientDrawable sBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
        );
        sBg.setCornerRadius(dp(999));
        saveBtn.setBackground(sBg);
        saveBtn.setOnClickListener(v -> onSave.run());
        row.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    void finishBottomSheet(Dialog sheet, LinearLayout root) {
        if (isFinishing() || isDestroyed() || sheet == null) return;
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, scroll, false));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        // Cap tall WRAP_CONTENT sheets so they never extend behind the status bar/cutout
        final int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.88f);
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
            if (b - t > maxH && w != null) {
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxH);
            }
        });
        trackDialog(sheet);
        sheet.show();
    }

    void showConfirmDeleteSheet(String title, String message, Runnable onConfirm) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle(title));

        TextView msg = new TextView(this);
        msg.setText(message);
        msg.setTextColor(textSecondary());
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        msg.setLineSpacing(dp(3), 1f);
        root.addView(msg, createMarginLp(0, 0, 0, dp(18)));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        Button cancel = new Button(this);
        cancel.setText("取消");
        cancel.setAllCaps(false);
        cancel.setTextColor(textSecondary());
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cancel.setTypeface(Typeface.DEFAULT_BOLD);
        cancel.setPadding(dp(18), dp(12), dp(18), dp(12));
        cancel.setMinHeight(0);
        cancel.setMinimumHeight(0);
        cancel.setStateListAnimator(null);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(inputBgColor());
        cBg.setCornerRadius(dp(999));
        cBg.setStroke(dp(1), borderColor());
        cancel.setBackground(cBg);
        cancel.setOnClickListener(v -> sheet.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.rightMargin = dp(10);
        row.addView(cancel, cLp);

        Button del = new Button(this);
        del.setText("確定刪除");
        del.setAllCaps(false);
        del.setTextColor(Color.WHITE);
        del.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        del.setTypeface(Typeface.DEFAULT_BOLD);
        del.setPadding(dp(18), dp(12), dp(18), dp(12));
        del.setMinHeight(0);
        del.setMinimumHeight(0);
        del.setStateListAnimator(null);
        GradientDrawable dBg = new GradientDrawable();
        dBg.setColor(Color.parseColor("#DC2626"));
        dBg.setCornerRadius(dp(999));
        del.setBackground(dBg);
        del.setOnClickListener(v -> {
            sheet.dismiss();
            onConfirm.run();
        });
        row.addView(del, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row);

        finishBottomSheet(sheet, root);
    }

    // ==================== Theme & System Bar Utilities ====================

    int textPrimary() {
        return Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A");
    }

    int textSecondary() {
        return Color.parseColor(darkMode ? "#94A3B8" : "#64748B");
    }

    int cardBgColor() {
        return Color.parseColor(darkMode ? "#131C31" : "#FFFFFF");
    }

    private int inputBgColor() {
        return Color.parseColor(darkMode ? "#1A2540" : "#F8FAFC");
    }

    int borderColor() {
        return darkMode ? Color.argb(34, 226, 232, 240) : Color.parseColor("#E2E8F0");
    }

    LinearLayout.LayoutParams createMarginLp(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    View createSpacer(int w, int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(w, h));
        return v;
    }

    int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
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
            window.setNavigationBarColor(Color.parseColor(darkMode
                    ? "#0B0F1A"
                    : (Build.VERSION.SDK_INT >= 26 ? "#F1F5F9" : "#0B132B")));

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
}

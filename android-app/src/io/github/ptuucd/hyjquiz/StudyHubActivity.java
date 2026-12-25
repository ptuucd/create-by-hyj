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
    public static final int TAB_PET = 0;
    public static final int TAB_COUNTDOWN = 1;
    public static final int TAB_CHECKLIST = 2;
    public static final int TAB_SCHEDULE = 3;
    public static final int TAB_NOTES = 4;
    public static final int TAB_PHOTOS = 5;

    private static final int REQ_PICK_PHOTO = 4001;
    private static final int REQ_PICK_NOTE_IMAGE = 4002;

    private interface NoteImagePickCallback {
        void onImagePicked(Uri uri);
    }
    private NoteImagePickCallback pendingNoteImageCallback;
    private static final String PREFS_UI = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";

    private static final String[] TAB_LABELS = {
            "🐾 EE寵物", "⏳ 倒數牌", "✅ 清單", "🗓️ 考程表", "🗒️ 便利貼", "📷 圖庫"
    };
    private static final String[] WEEKDAY_LABELS = {"週一", "週二", "週三", "週四", "週五"};

    private boolean darkMode = false;
    private int activeTab = TAB_PET;

    // Sub-tab / filter state
    private int checklistFilter = 0; // 0=all, 1=undone, 2=done
    private boolean weeklyScheduleMode = false;
    private int selectedWeekday = 1; // 1=Mon .. 5=Fri
    private String noteSearchQuery = "";
    private String selectedPhotoSubject = "全部";
    private String lastPetQuote = null;

    // Root views
    private LinearLayout rootLayout;
    private View topInsetSpacer;
    private View bottomInsetSpacer;
    private TextView miniPetBadge;
    private HorizontalScrollView tabScroll;
    private LinearLayout tabStripContainer;
    private ScrollView contentScroll;
    private LinearLayout contentContainer;
    private Button fabButton;
    private LinearLayout notesListHolder;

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
    private LruCache<String, Bitmap> thumbCache;
    private ExecutorService thumbExecutor;
    private final List<Dialog> openDialogs = new ArrayList<>();

    private void trackDialog(Dialog d) {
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
            darkMode = loadDarkModePref();
            activeTab = clamp(getIntent().getIntExtra(EXTRA_INITIAL_TAB, TAB_PET), TAB_PET, TAB_PHOTOS);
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

            petShakeDetector = new FunArcadeSheets.ShakeDetector(this, () -> runOnUiThread(this::onPetStageShaken));

            buildUi();
            configureSystemBars();
            setupInsets();
            renderActiveTab();
        } catch (Throwable t) {
            Toast.makeText(this, "開啟考前衝刺中心失敗：" + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityResumed = true;
        updateMiniPetBadge();
        if (activeTab == TAB_PET && petViewRef != null) {
            refreshPetLiveViews(false);
        }
        updatePetShakeListener();
    }

    @Override
    protected void onPause() {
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
        pendingNoteImageCallback = null;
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
            if (uri != null) {
                showImportPhotoSheet(uri);
            }
        } else if (requestCode == REQ_PICK_NOTE_IMAGE && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null && pendingNoteImageCallback != null) {
                pendingNoteImageCallback.onImagePicked(uri);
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
                showNoteEditor(null);
                break;
            case TAB_PHOTOS:
                launchPhotoPicker();
                break;
        }
    }

    private void renderActiveTab() {
        updateMiniPetBadge();
        updateFabForActiveTab();
        contentContainer.removeAllViews();
        notesListHolder = null;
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
                renderNotesTab();
                break;
            case TAB_PHOTOS:
                renderPhotosTab();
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

        // 4. Evolution Roadmap Card (All 10 Stages Lv.1 ~ Lv.10!)
        LinearLayout evoCard = createCard(false);
        TextView evoTitle = new TextView(this);
        evoTitle.setText("⚡ 進化圖鑑（Lv.1 ～ Lv.10・點擊已解鎖形態可設為外觀）");
        evoTitle.setTextColor(textPrimary());
        evoTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        evoTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.bottomMargin = dp(10);
        evoCard.addView(evoTitle, etLp);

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
                    + " · 🎁 圖鑑 " + GamificationManager.getUnlockedLootCount(this)
                    + "/" + GamificationManager.BLIND_BOX_POOL.length);
        }
        if (petStageTv != null) {
            String baseText = "Lv." + pet.level + "  " + pet.stageTitle
                    + (pet.supercharged ? " · ⚡ 超載中" : (pet.sleepy ? " · 💤 電力偏低" : " · 穩定供電"));
            petStageTv.setText(isCustomFormLocked ? (baseText + "（套裝 Lv." + displayLevel + "）") : baseText);
        }
        if (petBubbleTv != null) {
            petBubbleTv.setText((fromTap && lastPetQuote != null)
                    ? lastPetQuote
                    : (lastPetQuote != null ? lastPetQuote : EEPetManager.getAmbientGreeting(pet)));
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
                    ? ("🌠 已達終極最高階 Lv.10！總經驗值 " + pet.totalExp + " EXP")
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

        Button snackBtn = createSmallChipButton("🍬 補給小舖", false);
        snackBtn.setOnClickListener(v -> FunArcadeSheets.showSnackShopSheet(
                this, darkMode, (petQuote, leveledUp) -> {
                    lastPetQuote = petQuote;
                    if (petViewRef != null) {
                        petViewRef.triggerReaction(EEPetView.REACTION_EAT);
                    }
                    refreshPetLiveViews(true);
                }));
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
        card.addView(row2);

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
            traitTv.setTextColor(textSecondary());
            textCol.addView(traitTv, createMarginLp(0, dp(2), 0, 0));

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
                Toast.makeText(this, targetForm == 0
                        ? "⚡ 已切回目前最高階段背景與專屬套裝"
                        : ("🎨 已切換為 Lv." + stageLv + "「" + EEPetManager.STAGE_BACKDROP_NAMES[stageLv - 1] + "」套裝"),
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
        final int[] bgSel = {pet.appearance.backgroundStyle};     // 0=auto, 1..10=Lv, 11..13=blind-box
        final int[] headSel = {pet.appearance.headStyle};         // 0=auto, 1=none, 2..6=Lv, 7..9=blind-box
        final int[] backSel = {pet.appearance.backStyle};         // 0=auto, 1=none, 2..6=Lv, 7..9=blind-box
        final int[] bodySel = {pet.appearance.bodyStyle};         // 0..3
        final int[] colorSel = {pet.appearance.colorTheme};       // 0..5 free, 6..7=blind-box
        final int[] eyeSel = {pet.appearance.eyeStyle};           // 0..3
        final int equippedForm = pet.appearance.equippedFormLv;
        final int baseDispLv = pet.effectiveDisplayLevel();

        // 1. Backdrops (0 = auto, 1..10 = Lv.1..10, 11..13 = blind-box)
        int bgCount = EEPetManager.MAX_BACKDROP_ID + 1;
        String[] bgLabels = new String[bgCount];
        boolean[] bgUnlocked = new boolean[bgCount];
        String[] bgLockTag = new String[bgCount];
        bgLabels[0] = "⚡ 依等級自動";
        bgUnlocked[0] = true;
        bgLockTag[0] = "";
        for (int i = 1; i < bgCount; i++) {
            bgLabels[i] = EEPetManager.STAGE_BACKDROP_NAMES[i - 1];
            bgUnlocked[i] = GamificationManager.isBackdropUnlocked(this, i, pet.level);
            bgLockTag[i] = (i <= EEPetManager.MAX_LEVEL) ? ("Lv." + i) : "🎁 盲盒";
        }

        // 2. Headgear (0..9)
        int headCount = EEPetManager.HEAD_STYLE_NAMES.length;
        boolean[] headUnlocked = new boolean[headCount];
        String[] headLockTag = new String[headCount];
        for (int i = 0; i < headCount; i++) {
            headUnlocked[i] = GamificationManager.isHeadUnlocked(this, i, pet.level);
            int req = EEPetManager.HEAD_UNLOCK_LEVELS[i];
            headLockTag[i] = (req < 0) ? "🎁 盲盒" : ("Lv." + req);
        }

        // 3. Back Gear (0..9)
        int backCount = EEPetManager.BACK_STYLE_NAMES.length;
        boolean[] backUnlocked = new boolean[backCount];
        String[] backLockTag = new String[backCount];
        for (int i = 0; i < backCount; i++) {
            backUnlocked[i] = GamificationManager.isBackUnlocked(this, i, pet.level);
            int req = EEPetManager.BACK_UNLOCK_LEVELS[i];
            backLockTag[i] = (req < 0) ? "🎁 盲盒" : ("Lv." + req);
        }

        // 4. Color Themes (0..5 free, 6..7 blind-box)
        int colorCount = EEPetManager.COLOR_THEME_NAMES.length;
        boolean[] colorUnlocked = new boolean[colorCount];
        String[] colorLockTag = new String[colorCount];
        for (int i = 0; i < colorCount; i++) {
            colorUnlocked[i] = GamificationManager.isColorThemeUnlocked(this, i);
            colorLockTag[i] = (i <= 5) ? "" : "🎁 盲盒";
        }

        Dialog sheet = createBottomSheetDialog();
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

        // Fixed Top Header + Live Panoramic Preview Stage
        LinearLayout topArea = new LinearLayout(this);
        topArea.setOrientation(LinearLayout.VERTICAL);
        topArea.setPadding(dp(20), dp(12), dp(20), dp(10));

        View handle = new View(this);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor(darkMode ? "#475569" : "#CBD5E1"));
        hBg.setCornerRadius(dp(99));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(10);
        topArea.addView(handle, hLp);

        topArea.addView(createSheetTitle("🎨 自訂舞台背景與專屬配件"));

        FrameLayout previewFrame = new FrameLayout(this);
        final EEPetView previewView = new EEPetView(this);
        previewView.setClickable(false);
        previewFrame.addView(previewView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(184)));

        final TextView previewBadge = new TextView(this);
        previewBadge.setTextColor(Color.WHITE);
        previewBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        previewBadge.setTypeface(Typeface.DEFAULT_BOLD);
        previewBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        pbLp.leftMargin = dp(10);
        pbLp.topMargin = dp(10);
        previewFrame.addView(previewBadge, pbLp);

        topArea.addView(previewFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(184)));
        outerRoot.addView(topArea);

        final Runnable updatePreview = () -> {
            int previewBgLv = (bgSel[0] == 0) ? baseDispLv : bgSel[0];
            int previewHead = (headSel[0] == 0)
                    ? EEPetManager.defaultHeadForLevel(baseDispLv) : headSel[0];
            int previewBack = (backSel[0] == 0)
                    ? EEPetManager.defaultBackForLevel(baseDispLv) : backSel[0];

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

            // Check if any currently previewed item is still locked
            String lockHint = "";
            if (!bgUnlocked[bgSel[0]]) {
                lockHint = "🔒 預覽中：「" + bgLabels[bgSel[0]] + "」需 " + bgLockTag[bgSel[0]] + " 解鎖";
            } else if (!headUnlocked[headSel[0]]) {
                lockHint = "🔒 預覽中：「" + EEPetManager.HEAD_STYLE_NAMES[headSel[0]] + "」需 " + headLockTag[headSel[0]] + " 解鎖";
            } else if (!backUnlocked[backSel[0]]) {
                lockHint = "🔒 預覽中：「" + EEPetManager.BACK_STYLE_NAMES[backSel[0]] + "」需 " + backLockTag[backSel[0]] + " 解鎖";
            } else if (!colorUnlocked[colorSel[0]]) {
                lockHint = "🔒 預覽中：「" + EEPetManager.COLOR_THEME_NAMES[colorSel[0]] + "」需 " + colorLockTag[colorSel[0]] + " 解鎖";
            }

            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(dp(999));
            if (!lockHint.isEmpty()) {
                badgeBg.setColor(Color.argb(208, 180, 83, 9));
                badgeBg.setStroke(dp(1), Color.argb(145, 253, 224, 71));
                previewBadge.setText(lockHint);
            } else {
                badgeBg.setColor(Color.argb(155, 9, 15, 36));
                badgeBg.setStroke(dp(1), Color.argb(72, 226, 232, 240));
                previewBadge.setText(EEPetManager.STAGE_BACKDROP_NAMES[previewBgLv - 1]);
            }
            previewBadge.setBackground(badgeBg);
        };
        updatePreview.run();

        // Scrollable 6-Axis Option Pickers
        ScrollView scroll = new ScrollView(this);
        LinearLayout opts = new LinearLayout(this);
        opts.setOrientation(LinearLayout.VERTICAL);
        opts.setPadding(dp(20), dp(6), dp(20), dp(12));

        opts.addView(createFieldLabel("1. 🌌 舞台背景（升等或雷電盲盒解鎖・點擊可預覽）"));
        opts.addView(createUnlockableChipStrip(bgLabels, bgUnlocked, bgLockTag, bgSel, updatePreview),
                createMarginLp(0, dp(6), 0, dp(12)));

        opts.addView(createFieldLabel("2. 👑 頭飾配件（含🎄聖誕限定・可單獨關掉）"));
        opts.addView(createUnlockableChipStrip(
                EEPetManager.HEAD_STYLE_NAMES, headUnlocked, headLockTag, headSel, updatePreview),
                createMarginLp(0, dp(6), 0, dp(12)));

        opts.addView(createFieldLabel("3. ⚔️ 背飾／光武（含🎄聖誕＆SSR 盲盒限定）"));
        opts.addView(createUnlockableChipStrip(
                EEPetManager.BACK_STYLE_NAMES, backUnlocked, backLockTag, backSel, updatePreview),
                createMarginLp(0, dp(6), 0, dp(12)));

        opts.addView(createFieldLabel("4. 🛡️ 機體樣態"));
        opts.addView(createOptionChipStrip(EEPetManager.BODY_STYLE_NAMES, bodySel, updatePreview),
                createMarginLp(0, dp(6), 0, dp(12)));

        opts.addView(createFieldLabel("5. 🎨 配色主題（含🎄聖誕＆幻彩盲盒限定）"));
        opts.addView(createUnlockableChipStrip(
                EEPetManager.COLOR_THEME_NAMES, colorUnlocked, colorLockTag, colorSel, updatePreview),
                createMarginLp(0, dp(6), 0, dp(12)));

        opts.addView(createFieldLabel("6. 👀 眼部與護目鏡風格"));
        opts.addView(createOptionChipStrip(EEPetManager.EYE_STYLE_NAMES, eyeSel, updatePreview),
                createMarginLp(0, dp(6), 0, dp(8)));

        scroll.addView(opts);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Footer Save Bar with Level + Blind-Box Unlock Guard
        LinearLayout footer = new LinearLayout(this);
        footer.setPadding(dp(20), dp(10), dp(20), dp(16));
        footer.addView(createSheetButtonRow(sheet, "✨ 套用新外觀", () -> {
            if (!bgUnlocked[bgSel[0]]) {
                Toast.makeText(this, "🔒 背景「" + bgLabels[bgSel[0]] + "」需透過 " + bgLockTag[bgSel[0]] + " 解鎖才能裝備！",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (!headUnlocked[headSel[0]]) {
                Toast.makeText(this, "🔒 頭飾「" + EEPetManager.HEAD_STYLE_NAMES[headSel[0]] + "」需透過 " + headLockTag[headSel[0]] + " 解鎖才能裝備！",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (!backUnlocked[backSel[0]]) {
                Toast.makeText(this, "🔒 背飾「" + EEPetManager.BACK_STYLE_NAMES[backSel[0]] + "」需透過 " + backLockTag[backSel[0]] + " 解鎖才能裝備！",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (!colorUnlocked[colorSel[0]]) {
                Toast.makeText(this, "🔒 配色「" + EEPetManager.COLOR_THEME_NAMES[colorSel[0]] + "」需透過 🎁 雷電盲盒 解鎖才能裝備！",
                        Toast.LENGTH_LONG).show();
                return;
            }
            EEPetManager.saveAppearance(this, colorSel[0], bodySel[0], eyeSel[0], 0,
                    equippedForm, bgSel[0], headSel[0], backSel[0]);
            sheet.dismiss();
            refreshPetLiveViews(false);
            if (petViewRef != null) {
                petViewRef.triggerCelebration();
            }
            Toast.makeText(this, "🎨 新背景與配件已套用！陪伴寵物與桌面小工具也會同步更新 ⚡", Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        outerRoot.addView(footer);

        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, outerRoot, true));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int maxHeight = Math.round(getResources().getDisplayMetrics().heightPixels * 0.88f);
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
        title.setText("🛡️ 管理員專屬・寵物經驗控制");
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
                Toast.makeText(this, "🌠 已達終極最高階 Lv.10！", Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, "僅管理員帳號可使用此功能", Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, "僅管理員帳號可使用此功能", Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, "僅管理員帳號可使用此功能", Toast.LENGTH_SHORT).show();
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
                    ? ("🎉 管理員注能成功！進化為 Lv." + after.level + " " + after.stageTitle + " ⚡")
                    : ("⚡ 管理員注能 ＋" + delta + " EXP！目前總計 " + after.totalExp + " EXP");
            if (petViewRef != null) petViewRef.triggerCelebration();
        } else {
            lastPetQuote = "🛡️ 管理員已調整經驗值（目前總計 " + after.totalExp + " EXP）";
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
                    "確定要刪除「" + item.title + "」嗎？",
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
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;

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

        Switch alertSw = new Switch(this);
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
            if (item.alertEnabled) {
                requestNotificationPermissionIfNeeded();
            }
            sheet.dismiss();
            renderActiveTab();
            Toast.makeText(this, item.alertEnabled
                    ? "⏳ 已儲存並同步到首頁（已排程考前提醒 🔔）"
                    : "⏳ 已儲存並同步到首頁", Toast.LENGTH_SHORT).show();
        }));
        finishBottomSheet(sheet, root);
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 4002);
                }
            } catch (Throwable ignored) {
            }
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

            // Delete button
            Button delBtn = createSmallChipButton("✕", true);
            delBtn.setOnClickListener(v -> {
                StudyHubStore.deleteChecklistItem(this, item.id);
                renderActiveTab();
            });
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

        root.addView(createSheetButtonRow(sheet, "加入清單", () -> {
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
        contentContainer.addView(segWrap, createMarginLp(0, 0, 0, dp(14)));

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
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;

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
        // Mon..Fri chips
        LinearLayout dayRow = new LinearLayout(this);
        dayRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < WEEKDAY_LABELS.length; i++) {
            final int wd = i + 1;
            TextView chip = createSelectableChip(WEEKDAY_LABELS[i], selectedWeekday == wd);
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
                    "把每天第 1～8 節的課表與教室記錄下來，滑開就能快速查詢！",
                    "＋ 新增 " + WEEKDAY_LABELS[selectedWeekday - 1] + " 課程",
                    v -> showClassSlotEditor(null)
            ));
            return;
        }

        for (StudyHubStore.ClassSlotItem slot : dayList) {
            LinearLayout card = createCard(false);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);

            TextView periodBadge = new TextView(this);
            periodBadge.setText("第 " + slot.period + " 節");
            periodBadge.setGravity(Gravity.CENTER);
            periodBadge.setTextColor(Color.WHITE);
            periodBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            periodBadge.setTypeface(Typeface.DEFAULT_BOLD);
            periodBadge.setPadding(dp(11), dp(8), dp(11), dp(8));
            GradientDrawable pbBg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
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
            subjTv.setText(slot.subject);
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

    // ==================== TAB 4: 考前重點文字便利貼 ====================

    private void renderNotesTab() {
        // Live Search Input (kept stable outside notesListHolder so typing never loses focus!)
        EditText searchEt = createStyledInput("🔍 搜尋標題、科目或公式關鍵字...", noteSearchQuery);
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                noteSearchQuery = s != null ? s.toString().trim() : "";
                populateNotesList();
            }
        });
        contentContainer.addView(searchEt, createMarginLp(0, 0, 0, dp(12)));

        notesListHolder = new LinearLayout(this);
        notesListHolder.setOrientation(LinearLayout.VERTICAL);
        contentContainer.addView(notesListHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        populateNotesList();
    }

    private void populateNotesList() {
        if (notesListHolder == null) return;
        notesListHolder.removeAllViews();

        List<StudyHubStore.StickyNoteItem> all = StudyHubStore.loadNotes(this);
        String q = noteSearchQuery.toLowerCase(Locale.ROOT);
        List<StudyHubStore.StickyNoteItem> filtered = new ArrayList<>();
        for (StudyHubStore.StickyNoteItem n : all) {
            if (q.isEmpty()
                    || (n.title != null && (n.title.toLowerCase(Locale.ROOT).contains(q)
                        || DiscordMarkdown.strip(n.title).toLowerCase(Locale.ROOT).contains(q)))
                    || (n.content != null && (n.content.toLowerCase(Locale.ROOT).contains(q)
                        || DiscordMarkdown.strip(n.content).toLowerCase(Locale.ROOT).contains(q)))
                    || (n.subject != null && n.subject.toLowerCase(Locale.ROOT).contains(q))) {
                filtered.add(n);
            }
        }

        if (filtered.isEmpty()) {
            notesListHolder.addView(createEmptyStateCard(
                    "🗒️",
                    all.isEmpty() ? "還沒有任何考前重點便利貼" : "找不到符合「" + noteSearchQuery + "」的便利貼",
                    all.isEmpty() ? "把容易忘的公式、腳位表、考前重點記在這裡，支援上傳圖片、Discord 語法、5 色分類、置頂與瞬搜！" : "換個關鍵字試試，或按右下角新增一張新的便利貼。",
                    "＋ 新增重點便利貼",
                    v -> showNoteEditor(null)
            ));
            return;
        }

        for (StudyHubStore.StickyNoteItem note : filtered) {
            String[] theme = StudyHubStore.resolveNoteColorTheme(note.colorKey);
            String bgHex = darkMode ? theme[5] : theme[2];
            String strokeHex = darkMode ? theme[6] : theme[3];
            String accentHex = darkMode ? theme[7] : theme[4];

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(15), dp(13), dp(15), dp(12));
            GradientDrawable cBg = new GradientDrawable();
            cBg.setColor(Color.parseColor(bgHex));
            cBg.setCornerRadius(dp(16));
            cBg.setStroke(dp(1), Color.parseColor(strokeHex));
            card.setBackground(cBg);
            card.setOnClickListener(v -> showNoteDetailSheet(note));

            LinearLayout headRow = new LinearLayout(this);
            headRow.setOrientation(LinearLayout.HORIZONTAL);
            headRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView subjPill = new TextView(this);
            subjPill.setText((note.pinned ? "📌 " : "") + note.subject);
            subjPill.setTextColor(Color.parseColor(accentHex));
            subjPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            subjPill.setTypeface(Typeface.DEFAULT_BOLD);
            subjPill.setPadding(dp(9), dp(3), dp(9), dp(3));
            GradientDrawable spBg = new GradientDrawable();
            spBg.setColor(Color.parseColor(darkMode ? "#0F172A" : "#FFFFFF"));
            spBg.setCornerRadius(dp(999));
            subjPill.setBackground(spBg);
            headRow.addView(subjPill);
            headRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

            Button pinBtn = createSmallChipButton(note.pinned ? "取消置頂" : "📌 置頂", false);
            pinBtn.setOnClickListener(v -> {
                note.pinned = !note.pinned;
                StudyHubStore.saveNote(this, note);
                populateNotesList();
            });
            headRow.addView(pinBtn);
            card.addView(headRow);

            if (note.title != null && !note.title.trim().isEmpty()) {
                TextView titleTv = new TextView(this);
                titleTv.setText(DiscordMarkdown.render(note.title.trim()));
                titleTv.setTextColor(textPrimary());
                titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                titleTv.setTypeface(Typeface.DEFAULT_BOLD);
                card.addView(titleTv, createMarginLp(0, dp(8), 0, dp(3)));
            }

            if (note.content != null && !note.content.trim().isEmpty()) {
                TextView contentTv = new TextView(this);
                contentTv.setText(DiscordMarkdown.render(note.content));
                contentTv.setTextColor(textPrimary());
                contentTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                contentTv.setMaxLines(8);
                contentTv.setEllipsize(TextUtils.TruncateAt.END);
                contentTv.setLineSpacing(dp(3), 1f);
                card.addView(contentTv, createMarginLp(0, dp(3), 0, dp(8)));
            }

            File noteImgFile = StudyHubStore.resolvePhotoFile(this, note.imageFile);
            if (noteImgFile != null && noteImgFile.exists()) {
                FrameLayout imgBox = new FrameLayout(this);
                GradientDrawable ibBg = new GradientDrawable();
                ibBg.setColor(Color.parseColor(darkMode ? "#0F172A" : "#E2E8F0"));
                ibBg.setCornerRadius(dp(12));
                imgBox.setBackground(ibBg);
                imgBox.setClipToOutline(true);

                ImageView imgView = new ImageView(this);
                imgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                bindThumbnailAsync(imgView, note.imageFile);
                imgBox.addView(imgView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                TextView zoomTag = new TextView(this);
                zoomTag.setText("🔍 點擊放大");
                zoomTag.setTextColor(Color.WHITE);
                zoomTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                zoomTag.setTypeface(Typeface.DEFAULT_BOLD);
                zoomTag.setPadding(dp(8), dp(3), dp(8), dp(3));
                GradientDrawable ztBg = new GradientDrawable();
                ztBg.setColor(Color.argb(175, 15, 23, 42));
                ztBg.setCornerRadius(dp(999));
                zoomTag.setBackground(ztBg);
                FrameLayout.LayoutParams ztLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.END);
                ztLp.rightMargin = dp(8);
                ztLp.bottomMargin = dp(8);
                imgBox.addView(zoomTag, ztLp);

                imgBox.setOnClickListener(v -> showNoteImageZoomViewer(note));
                LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(156));
                imgLp.topMargin = dp(4);
                imgLp.bottomMargin = dp(10);
                card.addView(imgBox, imgLp);
            }

            LinearLayout footRow = new LinearLayout(this);
            footRow.setOrientation(LinearLayout.HORIZONTAL);
            footRow.setGravity(Gravity.END);

            Button copyBtn = createSmallChipButton("📋 複製", false);
            copyBtn.setOnClickListener(v -> copyTextToClipboard(
                    (note.title != null && !note.title.isEmpty() ? note.title + "\n" : "") + note.content));
            footRow.addView(copyBtn);

            Button editBtn = createSmallChipButton("✏️ 編輯", false);
            editBtn.setOnClickListener(v -> showNoteEditor(note));
            LinearLayout.LayoutParams edLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            edLp.leftMargin = dp(6);
            footRow.addView(editBtn, edLp);

            Button delBtn = createSmallChipButton("🗑️", true);
            delBtn.setOnClickListener(v -> showConfirmDeleteSheet(
                    "刪除便利貼",
                    "確定要刪除這張重點便利貼嗎？" + (note.imageFile != null && !note.imageFile.isEmpty() ? "（附圖也會一併移除）" : ""),
                    () -> {
                        if (thumbCache != null && note.imageFile != null) {
                            thumbCache.remove(note.imageFile);
                        }
                        StudyHubStore.deleteNote(this, note.id);
                        populateNotesList();
                    }));
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlLp.leftMargin = dp(6);
            footRow.addView(delBtn, dlLp);

            card.addView(footRow);
            notesListHolder.addView(card, createMarginLp(0, 0, 0, dp(11)));
        }
    }

    private void bindThumbnailAsync(ImageView view, String fileName) {
        if (view == null || fileName == null || fileName.isEmpty()) return;
        view.setTag(fileName);
        Bitmap cached = thumbCache != null ? thumbCache.get(fileName) : null;
        if (cached != null && !cached.isRecycled()) {
            view.setImageBitmap(cached);
        } else if (thumbExecutor != null && !thumbExecutor.isShutdown()) {
            final Context appCtx = getApplicationContext();
            try {
                thumbExecutor.execute(() -> {
                    Bitmap decoded = loadThumbnailOffThread(appCtx, fileName);
                    if (decoded != null) {
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()
                                    && fileName.equals(view.getTag())
                                    && !decoded.isRecycled()) {
                                view.setImageBitmap(decoded);
                            }
                        });
                    }
                });
            } catch (Throwable ignored) {
            }
        }
    }

    private void launchNoteImagePicker() {
        try {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(pick, "選擇便利貼附圖"), REQ_PICK_NOTE_IMAGE);
        } catch (Throwable t) {
            Toast.makeText(this, "無法開啟相簿選擇器", Toast.LENGTH_SHORT).show();
        }
    }

    private void showNoteDetailSheet(StudyHubStore.StickyNoteItem note) {
        if (isFinishing() || isDestroyed() || note == null) return;
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();

        String[] theme = StudyHubStore.resolveNoteColorTheme(note.colorKey);
        String accentHex = darkMode ? theme[7] : theme[4];

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView subjPill = new TextView(this);
        subjPill.setText((note.pinned ? "📌 " : "🗒️ ") + note.subject);
        subjPill.setTextColor(Color.parseColor(accentHex));
        subjPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subjPill.setTypeface(Typeface.DEFAULT_BOLD);
        subjPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable spBg = new GradientDrawable();
        spBg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#F1F5F9"));
        spBg.setCornerRadius(dp(999));
        subjPill.setBackground(spBg);
        topRow.addView(subjPill);
        topRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        Button editTopBtn = createSmallChipButton("✏️ 編輯", false);
        editTopBtn.setOnClickListener(v -> {
            sheet.dismiss();
            showNoteEditor(note);
        });
        topRow.addView(editTopBtn);
        root.addView(topRow, createMarginLp(0, 0, 0, dp(10)));

        if (note.title != null && !note.title.trim().isEmpty()) {
            TextView titleTv = new TextView(this);
            titleTv.setText(DiscordMarkdown.render(note.title.trim()));
            titleTv.setTextColor(textPrimary());
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleTv.setTextIsSelectable(true);
            root.addView(titleTv, createMarginLp(0, 0, 0, dp(8)));
        }

        if (note.content != null && !note.content.trim().isEmpty()) {
            TextView contentTv = new TextView(this);
            contentTv.setText(DiscordMarkdown.render(note.content));
            contentTv.setTextColor(textPrimary());
            contentTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            contentTv.setLineSpacing(dp(4), 1f);
            contentTv.setTextIsSelectable(true);
            root.addView(contentTv, createMarginLp(0, 0, 0, dp(12)));
        }

        File imgFile = StudyHubStore.resolvePhotoFile(this, note.imageFile);
        if (imgFile != null && imgFile.exists()) {
            FrameLayout imgBox = new FrameLayout(this);
            GradientDrawable ibBg = new GradientDrawable();
            ibBg.setColor(Color.parseColor(darkMode ? "#0F172A" : "#E2E8F0"));
            ibBg.setCornerRadius(dp(14));
            imgBox.setBackground(ibBg);
            imgBox.setClipToOutline(true);

            ImageView imgView = new ImageView(this);
            imgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            bindThumbnailAsync(imgView, note.imageFile);
            imgBox.addView(imgView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView zoomTag = new TextView(this);
            zoomTag.setText("🔍 全螢幕檢視");
            zoomTag.setTextColor(Color.WHITE);
            zoomTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            zoomTag.setTypeface(Typeface.DEFAULT_BOLD);
            zoomTag.setPadding(dp(10), dp(4), dp(10), dp(4));
            GradientDrawable ztBg = new GradientDrawable();
            ztBg.setColor(Color.argb(180, 15, 23, 42));
            ztBg.setCornerRadius(dp(999));
            zoomTag.setBackground(ztBg);
            FrameLayout.LayoutParams ztLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.END);
            ztLp.rightMargin = dp(10);
            ztLp.bottomMargin = dp(10);
            imgBox.addView(zoomTag, ztLp);

            imgBox.setOnClickListener(v -> showNoteImageZoomViewer(note));
            LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(210));
            imgLp.bottomMargin = dp(14);
            root.addView(imgBox, imgLp);
        }

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button copyBtn = createSmallChipButton("📋 複製原文", false);
        copyBtn.setOnClickListener(v -> copyTextToClipboard(
                (note.title != null && !note.title.isEmpty() ? note.title + "\n" : "") + note.content));
        btnRow.addView(copyBtn);
        btnRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        Button closeBtn = createSmallChipButton("關閉", false);
        closeBtn.setOnClickListener(v -> sheet.dismiss());
        btnRow.addView(closeBtn);
        root.addView(btnRow);

        finishBottomSheet(sheet, root);
    }

    private void showNoteImageZoomViewer(StudyHubStore.StickyNoteItem note) {
        if (isFinishing() || isDestroyed() || note == null || note.imageFile == null) return;
        Dialog dlg = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.parseColor("#050814"));

        ZoomableImageView zoomView = new ZoomableImageView(this);
        frame.addView(zoomView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView errorTv = new TextView(this);
        errorTv.setText("⚠️ 找不到圖片檔案或檔案已損毀");
        errorTv.setTextColor(Color.parseColor("#94A3B8"));
        errorTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        errorTv.setGravity(Gravity.CENTER);
        errorTv.setVisibility(View.GONE);
        frame.addView(errorTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        File file = StudyHubStore.resolvePhotoFile(this, note.imageFile);
        if (file != null && file.exists()) {
            new Thread(() -> {
                Bitmap full = decodeDownsampledFromFile(file, 1600);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !dlg.isShowing()) {
                        if (full != null && !full.isRecycled()) full.recycle();
                        return;
                    }
                    if (full != null) {
                        zoomView.setImageBitmap(full);
                    } else {
                        errorTv.setVisibility(View.VISIBLE);
                    }
                });
            }).start();
        } else {
            errorTv.setVisibility(View.VISIBLE);
        }

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.argb(185, 11, 19, 43));
        topBar.setPadding(dp(14), dp(44), dp(14), dp(12));

        Button closeBtn = createFrostedButton("✕ 關閉");
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        topBar.addView(closeBtn);

        TextView subjTv = new TextView(this);
        subjTv.setText("🗒️ " + note.subject);
        subjTv.setTextColor(Color.parseColor("#FEF08A"));
        subjTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subjTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sLp.leftMargin = dp(12);
        topBar.addView(subjTv, sLp);

        Button editBtn = createFrostedButton("✏️ 編輯");
        editBtn.setOnClickListener(v -> {
            dlg.dismiss();
            showNoteEditor(note);
        });
        topBar.addView(editBtn);

        frame.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        LinearLayout botBar = new LinearLayout(this);
        botBar.setOrientation(LinearLayout.VERTICAL);
        botBar.setBackgroundColor(Color.argb(195, 11, 19, 43));
        botBar.setPadding(dp(18), dp(12), dp(18), dp(32));

        if (note.title != null && !note.title.trim().isEmpty()) {
            TextView titleTv = new TextView(this);
            titleTv.setText(DiscordMarkdown.render(note.title.trim()));
            titleTv.setTextColor(Color.WHITE);
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            botBar.addView(titleTv);
        }
        if (note.content != null && !note.content.trim().isEmpty()) {
            TextView memoTv = new TextView(this);
            memoTv.setText(DiscordMarkdown.render(note.content.trim()));
            memoTv.setTextColor(Color.parseColor("#CBD5E1"));
            memoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            memoTv.setMaxLines(4);
            memoTv.setEllipsize(TextUtils.TruncateAt.END);
            botBar.addView(memoTv, createMarginLp(0, dp(3), 0, 0));
        }

        TextView hintTv = new TextView(this);
        hintTv.setText("🔍 支援雙指縮放、拖曳平移，雙擊圖片可快速放大／還原");
        hintTv.setTextColor(Color.parseColor("#93C5FD"));
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        botBar.addView(hintTv, createMarginLp(0, dp(6), 0, 0));

        frame.addView(botBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        dlg.setContentView(frame);
        dlg.setOnDismissListener(d -> zoomView.setImageBitmap(null));
        trackDialog(dlg);
        dlg.show();
    }

    private void showNoteEditor(StudyHubStore.StickyNoteItem existing) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle(existing == null ? "🗒️ 新增考前重點便利貼" : "🗒️ 編輯便利貼"));

        final String[] pickedSubject = {existing != null ? existing.subject : StudyHubStore.SUBJECT_PRESETS[0]};
        final String[] pickedColor = {existing != null ? existing.colorKey : "amber"};

        File existingImg = (existing != null && existing.imageFile != null)
                ? StudyHubStore.resolvePhotoFile(this, existing.imageFile) : null;
        final String existingImageFile = (existingImg != null && existingImg.exists()) ? existing.imageFile : null;
        final Uri[] pendingUri = {null};
        final boolean[] removeExisting = {false};
        final Bitmap[] transientPreviewBmp = {null};
        final boolean[] saving = {false};

        root.addView(createFieldLabel("科目標籤"));
        root.addView(createSubjectSelectorScroll(pickedSubject, null), createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("標題"));
        EditText titleEt = createStyledInput("例如：戴維寧等效電路步驟", existing != null ? existing.title : "");
        root.addView(titleEt, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("重點內容"));
        EditText contentEt = createStyledInput("輸入公式、口訣或容易搞混的重點...", existing != null ? existing.content : "");
        contentEt.setSingleLine(false);
        contentEt.setMinLines(4);
        contentEt.setMaxLines(10);
        contentEt.setGravity(Gravity.TOP | Gravity.START);
        contentEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        root.addView(contentEt, createMarginLp(0, dp(4), 0, dp(4)));

        TextView mdHint = new TextView(this);
        mdHint.setText("✨ " + DiscordMarkdown.EDITOR_HINT);
        mdHint.setTextColor(textSecondary());
        mdHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        mdHint.setLineSpacing(dp(2), 1f);
        root.addView(mdHint, createMarginLp(0, 0, 0, dp(10)));

        root.addView(createFieldLabel("附加圖片（選填）"));

        ImageView imgPreview = new ImageView(this);
        imgPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable pvBg = new GradientDrawable();
        pvBg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#E2E8F0"));
        pvBg.setCornerRadius(dp(12));
        imgPreview.setBackground(pvBg);
        imgPreview.setClipToOutline(true);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(148));
        pvLp.topMargin = dp(6);
        pvLp.bottomMargin = dp(6);
        root.addView(imgPreview, pvLp);

        LinearLayout imgBtnRow = new LinearLayout(this);
        imgBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        imgBtnRow.setGravity(Gravity.CENTER_VERTICAL);

        Button pickImgBtn = createSmallChipButton(existingImageFile != null ? "🖼️ 更換圖片" : "🖼️ 上傳圖片", false);
        Button removeImgBtn = createSmallChipButton("🗑️ 移除圖片", true);
        LinearLayout.LayoutParams rmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rmLp.leftMargin = dp(8);
        imgBtnRow.addView(pickImgBtn);
        imgBtnRow.addView(removeImgBtn, rmLp);
        root.addView(imgBtnRow, createMarginLp(0, dp(2), 0, dp(12)));

        if (existingImageFile != null) {
            imgPreview.setVisibility(View.VISIBLE);
            removeImgBtn.setVisibility(View.VISIBLE);
            bindThumbnailAsync(imgPreview, existingImageFile);
        } else {
            imgPreview.setVisibility(View.GONE);
            removeImgBtn.setVisibility(View.GONE);
        }

        final NoteImagePickCallback myPickCallback = uri -> {
            if (isFinishing() || isDestroyed() || !sheet.isShowing()) return;
            pendingUri[0] = uri;
            removeExisting[0] = false;
            imgPreview.setTag(null);
            imgPreview.setVisibility(View.VISIBLE);
            removeImgBtn.setVisibility(View.VISIBLE);
            pickImgBtn.setText("🖼️ 更換圖片");
            new Thread(() -> {
                Bitmap bmp = decodeDownsampledFromUri(uri, 480);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !sheet.isShowing() || pendingUri[0] != uri) {
                        if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                        return;
                    }
                    if (bmp != null) {
                        Bitmap oldBmp = transientPreviewBmp[0];
                        transientPreviewBmp[0] = bmp;
                        imgPreview.setImageBitmap(bmp);
                        if (oldBmp != null && !oldBmp.isRecycled()) oldBmp.recycle();
                    } else {
                        Toast.makeText(this, "無法預覽所選圖片，請重新選擇", Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        };

        pickImgBtn.setOnClickListener(v -> {
            pendingNoteImageCallback = myPickCallback;
            launchNoteImagePicker();
        });

        removeImgBtn.setOnClickListener(v -> {
            pendingUri[0] = null;
            removeExisting[0] = true;
            imgPreview.setTag(null);
            imgPreview.setImageBitmap(null);
            if (transientPreviewBmp[0] != null && !transientPreviewBmp[0].isRecycled()) {
                transientPreviewBmp[0].recycle();
                transientPreviewBmp[0] = null;
            }
            imgPreview.setVisibility(View.GONE);
            removeImgBtn.setVisibility(View.GONE);
            pickImgBtn.setText("🖼️ 上傳圖片");
        });

        sheet.setOnDismissListener(d -> {
            if (pendingNoteImageCallback == myPickCallback) {
                pendingNoteImageCallback = null;
            }
            imgPreview.setImageBitmap(null);
            if (transientPreviewBmp[0] != null && !transientPreviewBmp[0].isRecycled()) {
                transientPreviewBmp[0].recycle();
                transientPreviewBmp[0] = null;
            }
        });

        root.addView(createFieldLabel("便利貼底色"));
        root.addView(createColorPickerRow(pickedColor), createMarginLp(0, dp(6), 0, dp(14)));

        root.addView(createSheetButtonRow(sheet, "儲存便利貼", () -> {
            if (saving[0]) return;
            String body = contentEt.getText().toString().trim();
            String title = titleEt.getText().toString().trim();
            boolean willHaveImage = (pendingUri[0] != null) || (existingImageFile != null && !removeExisting[0]);
            if (body.isEmpty() && title.isEmpty() && !willHaveImage) {
                Toast.makeText(this, "請輸入標題、重點內容或附加圖片", Toast.LENGTH_SHORT).show();
                return;
            }

            if (pendingUri[0] != null) {
                saving[0] = true;
                final Uri uriToSave = pendingUri[0];
                final Context appCtx = getApplicationContext();
                Toast.makeText(this, "🖼️ 正在壓縮並儲存附圖...", Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    String savedFile = saveDownsampledPhotoToVault(appCtx, uriToSave, "note_");
                    if (savedFile != null) {
                        StudyHubStore.StickyNoteItem item = existing != null ? existing : new StudyHubStore.StickyNoteItem();
                        item.subject = pickedSubject[0];
                        item.title = title;
                        item.content = body;
                        item.colorKey = pickedColor[0];
                        item.imageFile = savedFile;
                        StudyHubStore.saveNote(appCtx, item);
                        if (existingImageFile != null && !existingImageFile.equals(savedFile)) {
                            StudyHubStore.deleteStoredImage(appCtx, existingImageFile);
                        }
                        if (existing == null) {
                            GamificationManager.recordNoteCreated(appCtx);
                        }
                    }
                    runOnUiThread(() -> {
                        saving[0] = false;
                        if (isFinishing() || isDestroyed()) return;
                        if (savedFile == null) {
                            Toast.makeText(this, "讀取圖片失敗，請重新選擇圖片", Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (thumbCache != null && existingImageFile != null && !existingImageFile.equals(savedFile)) {
                            thumbCache.remove(existingImageFile);
                        }
                        if (sheet.isShowing()) sheet.dismiss();
                        renderActiveTab();
                    });
                }).start();
                return;
            }

            StudyHubStore.StickyNoteItem item = existing != null ? existing : new StudyHubStore.StickyNoteItem();
            item.subject = pickedSubject[0];
            item.title = title;
            item.content = body;
            item.colorKey = pickedColor[0];
            if (removeExisting[0]) {
                item.imageFile = null;
            } else {
                item.imageFile = existingImageFile;
            }
            StudyHubStore.saveNote(this, item);
            if (removeExisting[0] && existingImageFile != null) {
                if (thumbCache != null) thumbCache.remove(existingImageFile);
                StudyHubStore.deleteStoredImage(this, existingImageFile);
            }
            if (existing == null) {
                GamificationManager.recordNoteCreated(this);
            }
            sheet.dismiss();
            renderActiveTab();
        }));
        finishBottomSheet(sheet, root);
    }

    private void copyTextToClipboard(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("HYJ 重點便利貼", text));
                Toast.makeText(this, "📋 已複製重點內容", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
        }
    }

    // ==================== TAB 5: 考前黑板／錯題照片重點夾 ====================

    private void renderPhotosTab() {
        // Subject filter chips
        HorizontalScrollView fScroll = new HorizontalScrollView(this);
        fScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout fRow = new LinearLayout(this);
        fRow.setOrientation(LinearLayout.HORIZONTAL);

        List<String> filterOpts = new ArrayList<>();
        filterOpts.add("全部");
        for (String s : StudyHubStore.SUBJECT_PRESETS) filterOpts.add(s);

        for (int i = 0; i < filterOpts.size(); i++) {
            final String subj = filterOpts.get(i);
            TextView chip = createSelectableChip(subj, subj.equals(selectedPhotoSubject));
            chip.setOnClickListener(v -> {
                selectedPhotoSubject = subj;
                renderActiveTab();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < filterOpts.size() - 1) lp.rightMargin = dp(7);
            fRow.addView(chip, lp);
        }
        fScroll.addView(fRow);
        contentContainer.addView(fScroll, createMarginLp(0, 0, 0, dp(12)));

        List<StudyHubStore.PhotoNoteItem> all = StudyHubStore.loadPhotos(this);
        List<StudyHubStore.PhotoNoteItem> visible = new ArrayList<>();
        for (StudyHubStore.PhotoNoteItem p : all) {
            if ("全部".equals(selectedPhotoSubject) || selectedPhotoSubject.equals(p.subject)) {
                visible.add(p);
            }
        }

        if (visible.isEmpty()) {
            contentContainer.addView(createEmptyStateCard(
                    "📷",
                    all.isEmpty() ? "重點圖庫還是空的" : "「" + selectedPhotoSubject + "」目前沒有重點照片",
                    "匯入老師黑板抄寫、實習電路圖或錯題截圖，依科目分好資料夾，點擊即可雙指縮放看清每個字（無須相簿權限）！",
                    "＋ 從相簿匯入照片",
                    v -> launchPhotoPicker()
            ));
            return;
        }

        // 2-column thumbnail grid
        for (int i = 0; i < visible.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);

            row.addView(createPhotoCard(visible.get(i)),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(createSpacer(dp(10), 1));
            if (i + 1 < visible.size()) {
                row.addView(createPhotoCard(visible.get(i + 1)),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                row.addView(new View(this),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            contentContainer.addView(row, createMarginLp(0, 0, 0, dp(10)));
        }
    }

    private LinearLayout createPhotoCard(StudyHubStore.PhotoNoteItem item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(cardBgColor());
        cBg.setCornerRadius(dp(16));
        cBg.setStroke(dp(1), borderColor());
        card.setBackground(cBg);
        card.setClipToOutline(true);
        card.setOnClickListener(v -> showPhotoZoomViewer(item));

        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(Color.parseColor(darkMode ? "#1E293B" : "#E2E8F0"));
        thumb.setTag(item.fileName);
        Bitmap cached = (thumbCache != null && item.fileName != null) ? thumbCache.get(item.fileName) : null;
        if (cached != null && !cached.isRecycled()) {
            thumb.setImageBitmap(cached);
        } else if (item.fileName != null && !item.fileName.isEmpty() && thumbExecutor != null && !thumbExecutor.isShutdown()) {
            final String targetFile = item.fileName;
            final Context appCtx = getApplicationContext();
            try {
                thumbExecutor.execute(() -> {
                    Bitmap decoded = loadThumbnailOffThread(appCtx, targetFile);
                    if (decoded != null) {
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()
                                    && targetFile.equals(thumb.getTag())
                                    && !decoded.isRecycled()) {
                                thumb.setImageBitmap(decoded);
                            }
                        });
                    }
                });
            } catch (Throwable ignored) {
            }
        }
        card.addView(thumb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(138)));

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(dp(10), dp(9), dp(10), dp(10));

        TextView subjTv = new TextView(this);
        subjTv.setText(item.subject);
        subjTv.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));
        subjTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        subjTv.setTypeface(Typeface.DEFAULT_BOLD);
        meta.addView(subjTv);

        TextView titleTv = new TextView(this);
        titleTv.setText(DiscordMarkdown.render(item.title));
        titleTv.setTextColor(textPrimary());
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setMaxLines(1);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(titleTv, createMarginLp(0, dp(2), 0, 0));

        if (item.memo != null && !item.memo.trim().isEmpty()) {
            TextView memoTv = new TextView(this);
            memoTv.setText(DiscordMarkdown.render(item.memo.trim()));
            memoTv.setTextColor(textSecondary());
            memoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            memoTv.setMaxLines(1);
            memoTv.setEllipsize(TextUtils.TruncateAt.END);
            meta.addView(memoTv, createMarginLp(0, dp(2), 0, 0));
        }

        card.addView(meta);
        return card;
    }

    private void launchPhotoPicker() {
        try {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(pick, "選擇黑板或錯題照片"), REQ_PICK_PHOTO);
        } catch (Throwable t) {
            Toast.makeText(this, "無法開啟相簿選擇器", Toast.LENGTH_SHORT).show();
        }
    }

    private void showImportPhotoSheet(Uri sourceUri) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle("📷 歸檔重點照片"));

        // Small preview thumbnail
        ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable pvBg = new GradientDrawable();
        pvBg.setColor(Color.parseColor(darkMode ? "#1E293B" : "#E2E8F0"));
        pvBg.setCornerRadius(dp(12));
        preview.setBackground(pvBg);
        preview.setClipToOutline(true);
        root.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(140)));

        new Thread(() -> {
            Bitmap previewBmp = decodeDownsampledFromUri(sourceUri, 480);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed() && previewBmp != null && sheet.isShowing()) {
                    preview.setImageBitmap(previewBmp);
                } else if (previewBmp != null && !previewBmp.isRecycled()) {
                    previewBmp.recycle();
                }
            });
        }).start();
        sheet.setOnDismissListener(d -> preview.setImageBitmap(null));

        final String[] pickedSubject = {
                "全部".equals(selectedPhotoSubject) ? StudyHubStore.SUBJECT_PRESETS[0] : selectedPhotoSubject
        };

        root.addView(createFieldLabel("科目資料夾"), createMarginLp(0, dp(10), 0, 0));
        root.addView(createSubjectSelectorScroll(pickedSubject, null), createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("照片標題"));
        EditText titleEt = createStyledInput("例如：卡諾圖化簡黑板筆記", "");
        root.addView(titleEt, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("備註（選填，支援 Discord 語法）"));
        EditText memoEt = createStyledInput("例如：這題必考！**注意輸出反相**", "");
        memoEt.setSingleLine(false);
        memoEt.setMinLines(2);
        memoEt.setMaxLines(5);
        memoEt.setGravity(Gravity.TOP | Gravity.START);
        memoEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        root.addView(memoEt, createMarginLp(0, dp(4), 0, dp(14)));

        final boolean[] saving = {false};
        root.addView(createSheetButtonRow(sheet, "儲存到重點圖庫", () -> {
            if (saving[0]) return;
            saving[0] = true;
            String title = titleEt.getText().toString().trim();
            if (title.isEmpty()) title = pickedSubject[0] + " 重點筆記";
            final String finalTitle = title;
            final String finalMemo = memoEt.getText().toString().trim();
            final String finalSubject = pickedSubject[0];
            final Context appCtx = getApplicationContext();

            Toast.makeText(this, "正在壓縮並儲存照片...", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String savedFile = saveDownsampledPhotoToVault(appCtx, sourceUri);
                List<GamificationManager.BadgeDef> unlockedBadges = null;
                FunArcadeManager.BossAttackResult bossHit = null;
                if (savedFile != null) {
                    StudyHubStore.PhotoNoteItem item = new StudyHubStore.PhotoNoteItem();
                    item.title = finalTitle;
                    item.subject = finalSubject;
                    item.memo = finalMemo;
                    item.fileName = savedFile;
                    StudyHubStore.savePhoto(appCtx, item);
                    EEPetManager.rewardStudyMilestone(appCtx, 10, 5);
                    FunArcadeManager.addCoins(appCtx, 6);
                    bossHit = FunArcadeManager.dealMilestoneBossDamage(appCtx, 15);
                    unlockedBadges = GamificationManager.recordMistakeCaptured(appCtx);
                    HYJHomeWidgetProvider.requestUpdate(appCtx);
                }
                final List<GamificationManager.BadgeDef> finalBadges = unlockedBadges;
                final FunArcadeManager.BossAttackResult finalBossHit = bossHit;
                runOnUiThread(() -> {
                    saving[0] = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (savedFile == null) {
                        Toast.makeText(this, "讀取照片失敗，請重新選擇圖片", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (sheet.isShowing()) sheet.dismiss();
                    renderActiveTab();
                    if (finalBossHit != null && finalBossHit.defeated) {
                        SoundFxManager.playLevelUp(this);
                        Toast.makeText(this, "📷 已儲存照片！" + finalBossHit.summaryText,
                                Toast.LENGTH_LONG).show();
                    } else if (finalBadges != null && !finalBadges.isEmpty()) {
                        GamificationManager.BadgeDef b = finalBadges.get(0);
                        Toast.makeText(this, "📷 已儲存重點照片並解鎖成就「" + b.icon + " " + b.name + "」！",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "📷 已儲存重點照片！+6 電能幣・魔王 -15 HP ⚡", Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        }));
        finishBottomSheet(sheet, root);
    }

    private void showPhotoZoomViewer(StudyHubStore.PhotoNoteItem item) {
        if (isFinishing() || isDestroyed() || item == null) return;
        Dialog dlg = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.parseColor("#050814"));

        ZoomableImageView zoomView = new ZoomableImageView(this);
        frame.addView(zoomView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView errorTv = new TextView(this);
        errorTv.setText("⚠️ 找不到圖片檔案或檔案已損毀");
        errorTv.setTextColor(Color.parseColor("#94A3B8"));
        errorTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        errorTv.setGravity(Gravity.CENTER);
        errorTv.setVisibility(View.GONE);
        frame.addView(errorTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Load high-res downsampled bitmap cleanly off main thread
        File file = StudyHubStore.resolvePhotoFile(this, item.fileName);
        if (file != null && file.exists()) {
            new Thread(() -> {
                Bitmap full = decodeDownsampledFromFile(file, 1600);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !dlg.isShowing()) {
                        if (full != null && !full.isRecycled()) full.recycle();
                        return;
                    }
                    if (full != null) {
                        zoomView.setImageBitmap(full);
                    } else {
                        errorTv.setVisibility(View.VISIBLE);
                    }
                });
            }).start();
        } else {
            errorTv.setVisibility(View.VISIBLE);
        }

        // Top translucent bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.argb(185, 11, 19, 43));
        topBar.setPadding(dp(14), dp(44), dp(14), dp(12));

        Button closeBtn = createFrostedButton("✕ 關閉");
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        topBar.addView(closeBtn);

        TextView subjTv = new TextView(this);
        subjTv.setText(item.subject);
        subjTv.setTextColor(Color.parseColor("#FEF08A"));
        subjTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subjTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sLp.leftMargin = dp(12);
        topBar.addView(subjTv, sLp);

        Button editBtn = createFrostedButton("✏️ 編輯");
        editBtn.setOnClickListener(v -> {
            dlg.dismiss();
            showEditPhotoMetaSheet(item);
        });
        topBar.addView(editBtn);

        Button delBtn = createFrostedButton("🗑️");
        delBtn.setOnClickListener(v -> showConfirmDeleteSheet(
                "刪除重點照片",
                "確定要永久刪除「" + item.title + "」嗎？",
                () -> {
                    dlg.dismiss();
                    if (thumbCache != null && item.fileName != null) {
                        thumbCache.remove(item.fileName);
                    }
                    StudyHubStore.deletePhoto(this, item.id);
                    renderActiveTab();
                }));
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.leftMargin = dp(8);
        topBar.addView(delBtn, dlLp);

        frame.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Bottom caption bar
        LinearLayout botBar = new LinearLayout(this);
        botBar.setOrientation(LinearLayout.VERTICAL);
        botBar.setBackgroundColor(Color.argb(195, 11, 19, 43));
        botBar.setPadding(dp(18), dp(12), dp(18), dp(32));

        TextView titleTv = new TextView(this);
        titleTv.setText(DiscordMarkdown.render(item.title));
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        botBar.addView(titleTv);

        if (item.memo != null && !item.memo.trim().isEmpty()) {
            TextView memoTv = new TextView(this);
            memoTv.setText(DiscordMarkdown.render(item.memo.trim()));
            memoTv.setTextColor(Color.parseColor("#CBD5E1"));
            memoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            botBar.addView(memoTv, createMarginLp(0, dp(3), 0, 0));
        }

        TextView hintTv = new TextView(this);
        hintTv.setText("🔍 支援雙指縮放、拖曳平移，雙擊圖片可快速放大／還原");
        hintTv.setTextColor(Color.parseColor("#93C5FD"));
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        botBar.addView(hintTv, createMarginLp(0, dp(6), 0, 0));

        frame.addView(botBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        dlg.setOnDismissListener(d -> zoomView.setImageBitmap(null));
        dlg.setContentView(frame);
        trackDialog(dlg);
        dlg.show();
    }

    private void showEditPhotoMetaSheet(StudyHubStore.PhotoNoteItem item) {
        Dialog sheet = createBottomSheetDialog();
        LinearLayout root = createSheetRoot();
        root.addView(createSheetTitle("✏️ 編輯照片資訊"));

        final String[] pickedSubject = {item.subject};
        root.addView(createFieldLabel("科目資料夾"));
        root.addView(createSubjectSelectorScroll(pickedSubject, null), createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("照片標題"));
        EditText titleEt = createStyledInput("輸入標題", item.title);
        root.addView(titleEt, createMarginLp(0, dp(4), 0, dp(10)));

        root.addView(createFieldLabel("備註（支援 Discord 語法）"));
        EditText memoEt = createStyledInput("輸入備註", item.memo);
        memoEt.setSingleLine(false);
        memoEt.setMinLines(2);
        memoEt.setMaxLines(5);
        memoEt.setGravity(Gravity.TOP | Gravity.START);
        memoEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        root.addView(memoEt, createMarginLp(0, dp(4), 0, dp(14)));

        root.addView(createSheetButtonRow(sheet, "更新資訊", () -> {
            String t = titleEt.getText().toString().trim();
            if (!t.isEmpty()) item.title = t;
            item.subject = pickedSubject[0];
            item.memo = memoEt.getText().toString().trim();
            StudyHubStore.savePhoto(this, item);
            sheet.dismiss();
            renderActiveTab();
        }));
        finishBottomSheet(sheet, root);
    }

    private Bitmap loadThumbnailOffThread(Context appCtx, String fileName) {
        if (appCtx == null || fileName == null || fileName.isEmpty()) return null;
        Bitmap cached = thumbCache != null ? thumbCache.get(fileName) : null;
        if (cached != null && !cached.isRecycled()) return cached;

        File f = StudyHubStore.resolvePhotoFile(appCtx, fileName);
        if (f == null || !f.exists()) return null;
        Bitmap bmp = decodeDownsampledFromFile(f, 420);
        if (bmp != null && thumbCache != null) {
            thumbCache.put(fileName, bmp);
        }
        return bmp;
    }

    private String saveDownsampledPhotoToVault(Context appCtx, Uri uri) {
        return saveDownsampledPhotoToVault(appCtx, uri, "photo_");
    }

    private String saveDownsampledPhotoToVault(Context appCtx, Uri uri, String prefix) {
        Bitmap bmp = null;
        FileOutputStream fos = null;
        File outFile = null;
        boolean ok = false;
        try {
            bmp = decodeDownsampledFromUri(uri, 1600);
            if (bmp == null) return null;
            String safePrefix = (prefix != null && !prefix.isEmpty()) ? prefix : "photo_";
            String fileName = safePrefix + System.currentTimeMillis() + "_" + ((int) (Math.random() * 10000)) + ".jpg";
            outFile = new File(StudyHubStore.getPhotosDir(appCtx), fileName);
            fos = new FileOutputStream(outFile);
            ok = bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos);
            fos.flush();
            return (ok && outFile.exists() && outFile.length() > 0L) ? fileName : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                if (fos != null) fos.close();
            } catch (Throwable ignored) {
            }
            if ((!ok || (outFile != null && outFile.length() <= 0L)) && outFile != null && outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    private Bitmap decodeDownsampledFromUri(Uri uri, int maxDim) {
        InputStream exifStream = null;
        InputStream boundsStream = null;
        InputStream decodeStream = null;
        try {
            int exifOrientation = ExifInterface.ORIENTATION_NORMAL;
            try {
                exifStream = getContentResolver().openInputStream(uri);
                if (exifStream != null) {
                    ExifInterface exif = new ExifInterface(exifStream);
                    exifOrientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                }
            } catch (Throwable ignored) {
            } finally {
                try { if (exifStream != null) exifStream.close(); } catch (Throwable ignored) {}
                exifStream = null;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            boundsStream = getContentResolver().openInputStream(uri);
            if (boundsStream == null) return null;
            BitmapFactory.decodeStream(boundsStream, null, opts);
            boundsStream.close();
            boundsStream = null;

            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
            opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, maxDim);
            opts.inJustDecodeBounds = false;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;

            decodeStream = getContentResolver().openInputStream(uri);
            if (decodeStream == null) return null;
            Bitmap decoded = BitmapFactory.decodeStream(decodeStream, null, opts);
            Bitmap scaled = scaleDownIfNeeded(decoded, maxDim);
            return applyExifOrientation(scaled, exifOrientation);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { if (exifStream != null) exifStream.close(); } catch (Throwable ignored) {}
            try { if (boundsStream != null) boundsStream.close(); } catch (Throwable ignored) {}
            try { if (decodeStream != null) decodeStream.close(); } catch (Throwable ignored) {}
        }
    }

    private static Bitmap applyExifOrientation(Bitmap src, int orientation) {
        if (src == null) return null;
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.postRotate(90f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.postRotate(180f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.postRotate(270f);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.postScale(1f, -1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.postRotate(90f);
                m.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.postRotate(270f);
                m.postScale(-1f, 1f);
                break;
            default:
                return src;
        }
        try {
            Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            if (rotated != src) {
                src.recycle();
            }
            return rotated;
        } catch (Throwable ignored) {
            return src;
        }
    }

    private Bitmap decodeDownsampledFromFile(File file, int maxDim) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;

            opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, maxDim);
            opts.inJustDecodeBounds = false;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            return scaleDownIfNeeded(decoded, maxDim);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int computeSampleSize(int w, int h, int maxDim) {
        int sample = 1;
        while ((w / sample) > maxDim * 2 || (h / sample) > maxDim * 2) {
            sample *= 2;
        }
        return sample;
    }

    private static Bitmap scaleDownIfNeeded(Bitmap src, int maxDim) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        int largest = Math.max(w, h);
        if (largest <= maxDim) return src;
        float ratio = (float) maxDim / largest;
        int nw = Math.max(1, Math.round(w * ratio));
        int nh = Math.max(1, Math.round(h * ratio));
        Bitmap scaled = Bitmap.createScaledBitmap(src, nw, nh, true);
        if (scaled != src) {
            src.recycle();
        }
        return scaled;
    }

    // ==================== Reusable Modern UI Helpers ====================

    private interface StringConsumer {
        void accept(String value);
    }

    private HorizontalScrollView createSubjectSelectorScroll(String[] pickedHolder, StringConsumer onPick) {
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

    private LinearLayout createColorPickerRow(String[] pickedColorHolder) {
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

    private LinearLayout createEmptyStateCard(String emoji, String title, String desc,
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

    private LinearLayout createProgressBar(int value, int max, String fillHex) {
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

    private TextView createSelectableChip(String text, boolean selected) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        styleChipView(tv, selected);
        return tv;
    }

    private void styleChipView(TextView tv, boolean selected) {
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

    private Button createSmallChipButton(String label, boolean danger) {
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

    private Button createFrostedButton(String label) {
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

    private EditText createStyledInput(String hint, String initial) {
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

    private Dialog createBottomSheetDialog() {
        Dialog sheet = new Dialog(this,
                darkMode ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return sheet;
    }

    private LinearLayout createSheetRoot() {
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

    private TextView createSheetTitle(String title) {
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

    private TextView createFieldLabel(String label) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(textSecondary());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private LinearLayout createSheetButtonRow(Dialog sheet, String primaryLabel, Runnable onSave) {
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

    private void finishBottomSheet(Dialog sheet, LinearLayout root) {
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
        trackDialog(sheet);
        sheet.show();
    }

    private void showConfirmDeleteSheet(String title, String message, Runnable onConfirm) {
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

    private int textPrimary() {
        return Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A");
    }

    private int textSecondary() {
        return Color.parseColor(darkMode ? "#94A3B8" : "#64748B");
    }

    private int cardBgColor() {
        return Color.parseColor(darkMode ? "#131C31" : "#FFFFFF");
    }

    private int inputBgColor() {
        return Color.parseColor(darkMode ? "#1A2540" : "#F8FAFC");
    }

    private int borderColor() {
        return darkMode ? Color.argb(34, 226, 232, 240) : Color.parseColor("#E2E8F0");
    }

    private LinearLayout.LayoutParams createMarginLp(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    private View createSpacer(int w, int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(w, h));
        return v;
    }

    private int dp(int value) {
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

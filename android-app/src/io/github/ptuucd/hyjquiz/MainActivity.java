package io.github.ptuucd.hyjquiz;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final String HOME_URL = "https://ptuucd.github.io/create-by-hyj/";
    private static final String INTERNAL_HOST = "ptuucd.github.io";
    private static final int FILE_CHOOSER_REQUEST_CODE = 1001;
    private static final int NOTIFICATION_PERM_REQUEST_CODE = 1002;
    private static final int BACKUP_SAVE_REQUEST_CODE = 1003;
    private static final int BACKUP_RESTORE_REQUEST_CODE = 1004;
    private static final long BACK_EXIT_INTERVAL_MS = 2000L;
    private static final long SPLASH_MIN_MS = 1650L;
    private static final long SPLASH_MAX_MS = 2800L;

    private static final String PREFS_SETTINGS = "hyj_app_ui_prefs";
    private static final String KEY_DARK_MODE = "dark_mode_enabled";
    private static final String KEY_KEEP_SCREEN_ON = "keep_screen_on";
    private static final String KEY_NOTIF_GUIDE_DISMISSED = "notif_guide_dismissed_v1";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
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

    private LinearLayout rootLayout;
    private View topInsetSpacer;
    private View bottomInsetSpacer;
    private FrameLayout contentFrame;
    private PullToRefreshLayout pullToRefreshLayout;
    private WebView webView;
    private ProgressBar progressBar;
    private LinearLayout errorOverlay;
    private LinearLayout errorCard;
    private TextView errorTitleText;
    private TextView errorDetailText;
    private Button errorHomeBtn;
    private NativeNavBarView nativeNavBar;
    private FloatingPetOverlayView floatingPetOverlay;
    private ScratchpadOverlayView scratchpadOverlay;
    private volatile boolean innerContainerScrolled = false;
    private boolean firstCheckInTodayPending = false;
    private boolean notificationGuideShownThisSession = false;
    private boolean awaitingSettingsReturnForNotif = false;
    private int pendingWidgetHubTab = -1;
    private boolean pendingWidgetWeeklySchedule = false;
    private boolean pendingWidgetBlindBox = false;
    private boolean pendingWidgetFortuneWheel = false;

    // Pending broadcasts opened from status-bar tap or fallback when OS notifications are off
    private final List<String[]> pendingBroadcastQueue = new ArrayList<>();
    private boolean broadcastSheetShowing = false;

    // App appearance & study preferences
    private boolean darkModeEnabled = false;
    private boolean keepScreenOnEnabled = false;
    private boolean earlyDarkInjectedForLoad = false;

    // Branded EE Lightning Strike Splash Screen overlay
    private SplashAnimationView splashOverlay;
    private long splashStartMs = 0L;
    private boolean splashDismissed = false;
    private final Runnable splashForceHideRunnable = this::dismissSplashNow;

    // Offline cache hint throttling
    private boolean offlineHintShown = false;

    // Fullscreen video support
    private FrameLayout fullscreenContainer;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    // OAuth / Popup WebView support
    private Dialog popupDialog;
    private WebView popupWebView;

    // File upload callback
    private ValueCallback<Uri[]> filePathCallback;

    private long lastBackPressTime = 0L;
    private boolean hasMainFrameError = false;
    private String lastFailedUrl = HOME_URL;

    // Stored as Object so ART on Android < 13 never resolves android.window.OnBackInvokedCallback
    private Object backInvokedCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
            loadUserPreferences();
            ApkFileProvider.cleanupCachedApk(this);
            boolean showSplash = (savedInstanceState == null);

            // 1. Build UI and call setContentView() FIRST so DecorView is initialized
            //    before accessing WindowInsetsController (prevents Android 11+ NPE on launch).
            buildUi(showSplash);

            // 2. Configure status/navigation bars, keep-screen-on, and edge-to-edge insets.
            configureSystemBars();
            applyKeepScreenOn();
            setupInsets();

            // 3. Configure WebView, smart offline cache, and back navigation.
            configureWebView(webView, false);
            setupWebViewClients();
            setupBackNavigation();
            applyNetworkCacheMode(true);

            // 4. Restore reminder, countdown, and broadcast notification channels + schedules.
            ReminderManager.ensureNotificationChannel(this);
            ReminderManager.rescheduleAll(this);
            CountdownAlertManager.rescheduleAll(this);
            BroadcastNoticeManager.ensureNotificationChannel(this);
            BroadcastNoticeManager.schedulePeriodicPoll(this);
            BackgroundHealthMonitor.init(this);
            BroadcastPushService.startIfAllowed(this);
            GamificationManager.ensureInitialized(this);
            updateReminderBadge();
            captureBroadcastTapIntent(getIntent());
            captureWidgetDeepLinkIntent(getIntent());
            if (!showSplash) {
                mainHandler.post(() -> {
                    flushPendingBroadcastSheet();
                    flushPendingWidgetDeepLink();
                });
            }

            if (savedInstanceState != null) {
                webView.restoreState(savedInstanceState);
            } else {
                String initialUrl = extractAllowedStartUrl(getIntent());
                webView.loadUrl(initialUrl);
            }

            mainHandler.postDelayed(() -> UpdateChecker.checkOnLaunch(
                    MainActivity.this,
                    hasUpdate -> {
                        if (nativeNavBar != null) {
                            nativeNavBar.setUpdateAvailableDot(hasUpdate);
                        }
                    }
            ), 400L);
        } catch (Throwable t) {
            showFatalFallbackUi(t);
        }
    }

    private void captureWidgetDeepLinkIntent(Intent intent) {
        if (intent == null) return;
        int tab = intent.getIntExtra(HYJHomeWidgetProvider.EXTRA_OPEN_HUB_TAB, -1);
        if (tab >= 0) {
            pendingWidgetHubTab = tab;
            pendingWidgetWeeklySchedule = intent.getBooleanExtra(StudyHubActivity.EXTRA_OPEN_WEEKLY_SCHEDULE, false);
            pendingWidgetBlindBox = false;
            pendingWidgetFortuneWheel = false;
            intent.removeExtra(HYJHomeWidgetProvider.EXTRA_OPEN_HUB_TAB);
            intent.removeExtra(StudyHubActivity.EXTRA_OPEN_WEEKLY_SCHEDULE);
        }
        if (intent.getBooleanExtra(HYJHomeWidgetProvider.EXTRA_OPEN_BLIND_BOX, false)) {
            pendingWidgetBlindBox = true;
            pendingWidgetFortuneWheel = false;
            pendingWidgetHubTab = -1;
            intent.removeExtra(HYJHomeWidgetProvider.EXTRA_OPEN_BLIND_BOX);
        }
        if (intent.getBooleanExtra(HYJHomeWidgetProvider.EXTRA_OPEN_FORTUNE_WHEEL, false)) {
            pendingWidgetFortuneWheel = true;
            pendingWidgetBlindBox = false;
            pendingWidgetHubTab = -1;
            intent.removeExtra(HYJHomeWidgetProvider.EXTRA_OPEN_FORTUNE_WHEEL);
        }
    }

    private void flushPendingWidgetDeepLink() {
        if (isFinishing() || isDestroyed()) return;
        if (pendingWidgetFortuneWheel) {
            pendingWidgetFortuneWheel = false;
            FunArcadeSheets.showFortuneAndWheelSheet(
                    this, darkModeEnabled, FunArcadeSheets.TAB_FORTUNE, () -> {
                        if (floatingPetOverlay != null) {
                            floatingPetOverlay.refreshFromStore(darkModeEnabled);
                        }
                    });
            return;
        }
        if (pendingWidgetBlindBox) {
            pendingWidgetBlindBox = false;
            GamificationSheets.showBlindBoxSheet(this, darkModeEnabled, () -> {
                if (floatingPetOverlay != null) {
                    floatingPetOverlay.refreshFromStore(darkModeEnabled);
                }
            });
            return;
        }
        if (pendingWidgetHubTab >= 0) {
            int tab = pendingWidgetHubTab;
            boolean weekly = pendingWidgetWeeklySchedule;
            pendingWidgetHubTab = -1;
            pendingWidgetWeeklySchedule = false;
            openStudyHub(tab, weekly);
        }
    }

    private void loadUserPreferences() {
        try {
            SharedPreferences prefs = getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE);
            darkModeEnabled = prefs.getBoolean(KEY_DARK_MODE, false);
            keepScreenOnEnabled = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false);
        } catch (Throwable ignored) {
        }
    }

    private void saveUserPreferences() {
        try {
            getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_DARK_MODE, darkModeEnabled)
                    .putBoolean(KEY_KEEP_SCREEN_ON, keepScreenOnEnabled)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private void applyKeepScreenOn() {
        try {
            Window window = getWindow();
            if (window == null) return;
            if (keepScreenOnEnabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        captureBroadcastTapIntent(intent);
        captureWidgetDeepLinkIntent(intent);
        if (splashDismissed) {
            flushPendingBroadcastSheet();
            flushPendingWidgetDeepLink();
        }
        String targetUrl = extractAllowedStartUrl(intent);
        if (webView != null && intent != null && intent.getDataString() != null) {
            hideErrorOverlay();
            applyNetworkCacheMode(false);
            webView.loadUrl(targetUrl);
        }
    }

    private String extractAllowedStartUrl(Intent intent) {
        if (intent != null && intent.getData() != null) {
            Uri data = intent.getData();
            if ("https".equalsIgnoreCase(data.getScheme()) && isInternalHost(data.getHost())) {
                return data.toString();
            }
        }
        return HOME_URL;
    }

    @SuppressWarnings("deprecation")
    private void configureSystemBars() {
        try {
            Window window = getWindow();
            if (window == null) return;

            View decorView = window.getDecorView();
            if (decorView == null) return;

            int navBg = Color.parseColor(darkModeEnabled
                    ? "#0B0F1A"
                    : (Build.VERSION.SDK_INT >= 26 ? "#EEF2F7" : "#0B132B"));
            int statusBg = Color.parseColor(darkModeEnabled ? "#0E1525" : "#090F24");
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(statusBg);
            window.setNavigationBarColor(navBg);

            if (Build.VERSION.SDK_INT >= 30) {
                Api30Helper.configureSystemBars(window, decorView, !darkModeEnabled);
            } else if (Build.VERSION.SDK_INT >= 26) {
                int flags = decorView.getSystemUiVisibility();
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (darkModeEnabled) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                } else {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                decorView.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {
        }
    }

    private void buildUi(boolean showSplash) {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(Color.parseColor(darkModeEnabled ? "#0E1525" : "#090F24"));

        topInsetSpacer = new View(this);
        topInsetSpacer.setBackgroundColor(Color.parseColor(showSplash
                ? "#070C1D"
                : (darkModeEnabled ? "#0E1525" : "#090F24")));
        rootLayout.addView(topInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        contentFrame = new FrameLayout(this);
        contentFrame.setClipChildren(false);
        contentFrame.setBackgroundColor(Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#EEF2F7"));
        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        rootLayout.addView(contentFrame, contentParams);

        pullToRefreshLayout = new PullToRefreshLayout(this);
        pullToRefreshLayout.setBackgroundColor(Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#EEF2F7"));
        pullToRefreshLayout.setDarkMode(darkModeEnabled);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#EEF2F7"));
        pullToRefreshLayout.setContentView(webView);
        pullToRefreshLayout.setCanScrollUpCallback(() ->
                webView == null
                        || customView != null
                        || (scratchpadOverlay != null && scratchpadOverlay.getVisibility() == View.VISIBLE)
                        || (splashOverlay != null && splashOverlay.getVisibility() == View.VISIBLE)
                        || (errorOverlay != null && errorOverlay.getVisibility() == View.VISIBLE)
                        || innerContainerScrolled
                        || webView.getScrollY() > 0
                        || webView.canScrollVertically(-1)
        );
        pullToRefreshLayout.setOnRefreshListener(() -> {
            if (webView != null) {
                hideErrorOverlay();
                applyNetworkCacheMode(true);
                webView.reload();
            } else if (pullToRefreshLayout != null) {
                pullToRefreshLayout.setRefreshing(false);
            }
        });
        contentFrame.addView(pullToRefreshLayout, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Slim horizontal loading progress bar at top of content
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        try {
            progressBar.setProgressDrawable(
                    getResources().getDrawable(R.drawable.progress_bar_blue, getTheme()));
        } catch (Throwable ignored) {
        }
        progressBar.setVisibility(View.GONE);
        contentFrame.addView(progressBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP));

        // Native offline / network error overlay
        errorOverlay = buildErrorOverlay();
        errorOverlay.setVisibility(View.GONE);
        contentFrame.addView(errorOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Floating Translucent Liquid-Glass Bottom Navigation Dock (floats over WebView!)
        nativeNavBar = new NativeNavBarView(this);
        nativeNavBar.setDarkMode(darkModeEnabled);
        nativeNavBar.setActiveTab(NativeNavBarView.TAB_HOME);
        nativeNavBar.setVisibility(showSplash ? View.GONE : View.VISIBLE);
        nativeNavBar.setOnTabSelectedListener(this::handleBottomTabSelected);
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        navLp.leftMargin = dp(16);
        navLp.rightMargin = dp(16);
        navLp.bottomMargin = dp(12);
        contentFrame.addView(nativeNavBar, navLp);

        // Draggable Floating EE Pet Quiz Companion (appears beside you on quiz pages!)
        floatingPetOverlay = new FloatingPetOverlayView(this);
        floatingPetOverlay.setDarkMode(darkModeEnabled);
        floatingPetOverlay.setVisibility(View.GONE);
        floatingPetOverlay.setOnCompanionActionListener(this::showFloatingPetQuickMenu);
        contentFrame.addView(floatingPetOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Translucent Floating Finger-Drawing Scratchpad Overlay for Calculations / Karnaugh Maps
        scratchpadOverlay = new ScratchpadOverlayView(this);
        scratchpadOverlay.setDarkMode(darkModeEnabled);
        scratchpadOverlay.setVisibility(View.GONE);
        scratchpadOverlay.setOnCloseListener(this::hideScratchpad);
        scratchpadOverlay.setOnCaptureListener(() -> captureCurrentQuizToPhotoVault(true));
        scratchpadOverlay.setOnShareListener(this::shareCurrentScratchpadComposite);
        contentFrame.addView(scratchpadOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Fullscreen container for HTML5 video
        fullscreenContainer = new FrameLayout(this);
        fullscreenContainer.setBackgroundColor(Color.BLACK);
        fullscreenContainer.setVisibility(View.GONE);
        contentFrame.addView(fullscreenContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Branded EE Lightning Strike Splash Screen overlay (cold launch only)
        if (showSplash) {
            splashOverlay = new SplashAnimationView(this);
            splashOverlay.setOnClickListener(v -> {
                if (SystemClock.uptimeMillis() - splashStartMs > 950L) {
                    dismissSplashNow();
                }
            });
            contentFrame.addView(splashOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            splashStartMs = SystemClock.uptimeMillis();
            splashDismissed = false;
            splashOverlay.post(() -> {
                if (!splashDismissed && splashOverlay != null) {
                    splashStartMs = SystemClock.uptimeMillis();
                    splashOverlay.startAnimation();
                }
            });
            mainHandler.postDelayed(splashForceHideRunnable, SPLASH_MAX_MS);
        } else {
            splashDismissed = true;
        }

        bottomInsetSpacer = new View(this);
        bottomInsetSpacer.setBackgroundColor(showSplash
                ? Color.parseColor("#070C1D")
                : Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#EEF2F7"));
        rootLayout.addView(bottomInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        setContentView(rootLayout);
    }

    private void updateFloatingPetVisibility(String url) {
        if (floatingPetOverlay == null) return;
        boolean onQuizPage = false;
        if (url != null && !url.isEmpty()) {
            try {
                Uri uri = Uri.parse(url);
                onQuizPage = isInternalHost(uri.getHost()) && !isPortalPath(url);
            } catch (Throwable ignored) {
            }
        }
        boolean shouldShow = splashDismissed
                && onQuizPage
                && customView == null
                && (scratchpadOverlay == null || scratchpadOverlay.getVisibility() != View.VISIBLE)
                && (errorOverlay == null || errorOverlay.getVisibility() != View.VISIBLE)
                && EEPetManager.isCompanionEnabled(this);

        if (shouldShow) {
            floatingPetOverlay.refreshFromStore(darkModeEnabled);
            if (floatingPetOverlay.getVisibility() != View.VISIBLE) {
                floatingPetOverlay.setAlpha(0f);
                floatingPetOverlay.setVisibility(View.VISIBLE);
                floatingPetOverlay.animate()
                        .alpha(1f)
                        .setDuration(220L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
                floatingPetOverlay.showQuizArrivalGreetingIfNeeded();
            }
        } else {
            floatingPetOverlay.animate().cancel();
            floatingPetOverlay.hideSpeechBubble();
            floatingPetOverlay.setVisibility(View.GONE);
        }
    }

    private void showFloatingPetQuickMenu() {
        try {
            syncAdminStateFromWebView();
            final boolean dark = darkModeEnabled;
            Dialog sheet = new Dialog(this,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            EEPetManager.PetState pet = EEPetManager.getState(this);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(20), dp(14), dp(20), dp(22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
            float r = dp(24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            if (dark) {
                bg.setStroke(dp(1), Color.argb(38, 226, 232, 240));
            }
            root.setBackground(bg);

            View handle = new View(this);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.parseColor(dark ? "#475569" : "#CBD5E1"));
            hBg.setCornerRadius(dp(99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(12);
            root.addView(handle, hLp);

            TextView title = new TextView(this);
            title.setText("🐾 " + pet.name + "  ·  Lv." + pet.level + " " + pet.stageTitle);
            title.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.bottomMargin = dp(12);
            root.addView(title, tLp);

            addQuickToolItem(root, "🎨 自訂外觀與查看 15 階進化圖鑑",
                    "切換配色、機甲／晶體／萌貓機體、護目鏡與專屬光刃特效",
                    dark, v -> {
                        sheet.dismiss();
                        openStudyHub(StudyHubActivity.TAB_PET);
                    });
            addQuickToolItem(root, "📸 截圖收藏此題到錯題圖庫",
                    "將目前題目畫面（含手寫算式板筆記）一鍵存入錯題圖庫",
                    dark, v -> {
                        sheet.dismiss();
                        captureCurrentQuizToPhotoVault(true);
                    });
            addQuickToolItem(root, "🎁 每日小任務與雷電盲盒",
                    "領取任務抽獎券、開箱 2027 曜黑赤金＆賽博限定造型與成就稱號",
                    dark, v -> {
                        sheet.dismiss();
                        GamificationSheets.showQuestsAndBadgesSheet(
                                this, darkModeEnabled, GamificationSheets.SECTION_QUESTS, () -> {
                                    if (floatingPetOverlay != null) {
                                        floatingPetOverlay.refreshFromStore(darkModeEnabled);
                                    }
                                });
                    });
            addQuickToolItem(root, "🏮 每日考運靈籤＆幸運轉盤",
                    "搖一搖抽今日電神靈籤、轉盤抽 5 款限定桌面皮膚！",
                    dark, v -> {
                        sheet.dismiss();
                        FunArcadeSheets.showFortuneAndWheelSheet(
                                this, darkModeEnabled, FunArcadeSheets.TAB_FORTUNE, () -> {
                                    if (floatingPetOverlay != null) {
                                        floatingPetOverlay.refreshFromStore(darkModeEnabled);
                                    }
                                });
                    });
            addQuickToolItem(root, "⚔️ 每週考前魔王討伐戰",
                    "查看本週魔王剩餘血量、施放每日必殺技賺電能幣與盲盒券",
                    dark, v -> {
                        sheet.dismiss();
                        FunArcadeSheets.showBossRaidSheet(this, darkModeEnabled, () -> {
                            if (floatingPetOverlay != null) {
                                floatingPetOverlay.refreshFromStore(darkModeEnabled);
                            }
                        });
                    });
            addQuickToolItem(root, "🙈 隱藏寫題陪伴寵物",
                    "需要時可隨時從「工具」或「EE 寵物」分頁重新開啟",
                    dark, v -> {
                        sheet.dismiss();
                        EEPetManager.setCompanionEnabled(this, false);
                        updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
                        Toast.makeText(this, "已隱藏寫題陪伴寵物，可至工具或寵物頁重新開啟", Toast.LENGTH_SHORT).show();
                    });

            ScrollView quickScroll = new ScrollView(this);
            quickScroll.addView(root);
            sheet.setContentView(BottomSheetDragHelper.wrap(sheet, quickScroll, false));
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            if (isFinishing() || isDestroyed()) return;
            trackDialog(sheet);
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    private void handleBottomTabSelected(int tabIndex) {
        switch (tabIndex) {
            case NativeNavBarView.TAB_HOME:
                nativeNavBar.setActiveTab(NativeNavBarView.TAB_HOME);
                if (webView != null) {
                    hideErrorOverlay();
                    if (isHomeUrl(webView.getUrl())) {
                        webView.evaluateJavascript("window.scrollTo({top:0,behavior:'smooth'});", null);
                    } else {
                        applyNetworkCacheMode(false);
                        webView.loadUrl(HOME_URL);
                    }
                }
                break;

            case NativeNavBarView.TAB_REMINDERS:
                openReminderManager();
                break;

            case NativeNavBarView.TAB_UPDATE:
                UpdateChecker.checkForUpdate(this, true, hasUpdate -> {
                    if (nativeNavBar != null) {
                        nativeNavBar.setUpdateAvailableDot(hasUpdate);
                    }
                }, () -> {
                    if (nativeNavBar != null) {
                        nativeNavBar.setActiveTab(NativeNavBarView.TAB_HOME);
                    }
                });
                break;

            case NativeNavBarView.TAB_TOOLS:
                showToolsSheet();
                break;
        }
    }

    private void showScratchpad() {
        if (scratchpadOverlay == null) return;
        List<GamificationManager.BadgeDef> badges = GamificationManager.recordScratchpadUsed(this);
        if (!badges.isEmpty()) {
            GamificationManager.BadgeDef b = badges.get(0);
            Toast.makeText(this, "🏆 解鎖成就「" + b.icon + " " + b.name + "」！", Toast.LENGTH_LONG).show();
        }
        scratchpadOverlay.setDarkMode(darkModeEnabled);
        scratchpadOverlay.animate().cancel();
        scratchpadOverlay.setAlpha(0f);
        scratchpadOverlay.setVisibility(View.VISIBLE);
        scratchpadOverlay.animate()
                .alpha(1f)
                .setDuration(180)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        if (nativeNavBar != null) {
            nativeNavBar.setVisibility(View.GONE);
        }
        updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
    }

    private void hideScratchpad() {
        if (scratchpadOverlay == null || scratchpadOverlay.getVisibility() != View.VISIBLE) return;
        scratchpadOverlay.animate().cancel();
        scratchpadOverlay.animate()
                .alpha(0f)
                .setDuration(150)
                .withEndAction(() -> {
                    if (scratchpadOverlay != null) {
                        scratchpadOverlay.setVisibility(View.GONE);
                    }
                    if (nativeNavBar != null && customView == null && splashDismissed) {
                        nativeNavBar.setVisibility(View.VISIBLE);
                    }
                    updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
                })
                .start();
    }

    private void maybeShowDailyCheckInToast() {
        if (!splashDismissed) return;
        boolean showedCheckIn = false;
        if (firstCheckInTodayPending) {
            firstCheckInTodayPending = false;
            try {
                StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(this);
                String msg = stats.currentStreak > 1
                        ? ("🔥 今日打卡成功！已連續刷題 " + stats.currentStreak + " 天")
                        : "🔥 今日刷題打卡成功！開始今天的高效練習吧";
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                showedCheckIn = true;
            } catch (Throwable ignored) {
            }
        }
        String urgentMsg = CountdownAlertManager.consumeDailyUrgentHint(this);
        if (urgentMsg != null) {
            mainHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    Toast.makeText(MainActivity.this, urgentMsg, Toast.LENGTH_LONG).show();
                }
            }, showedCheckIn ? 1800L : 200L);
        }
    }

    private void scheduleDismissSplash() {
        if (splashDismissed || splashOverlay == null) return;
        long elapsed = SystemClock.uptimeMillis() - splashStartMs;
        long remaining = Math.max(0L, SPLASH_MIN_MS - elapsed);
        mainHandler.removeCallbacks(splashForceHideRunnable);
        if (remaining == 0L) {
            dismissSplashNow();
        } else {
            mainHandler.postDelayed(splashForceHideRunnable, remaining);
        }
    }

    private void dismissSplashNow() {
        if (splashDismissed || splashOverlay == null) return;
        splashDismissed = true;
        mainHandler.removeCallbacks(splashForceHideRunnable);
        if (topInsetSpacer != null) {
            topInsetSpacer.setBackgroundColor(Color.parseColor(darkModeEnabled ? "#0E1525" : "#090F24"));
        }
        if (nativeNavBar != null && customView == null) {
            nativeNavBar.setTranslationY(dp(28));
            nativeNavBar.setAlpha(0f);
            nativeNavBar.setVisibility(View.VISIBLE);
            nativeNavBar.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(280)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
        if (bottomInsetSpacer != null) {
            bottomInsetSpacer.setBackgroundColor(Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#EEF2F7"));
        }
        updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
        final SplashAnimationView target = splashOverlay;
        target.animate()
                .alpha(0f)
                .setDuration(280)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    target.stopAnimation();
                    target.setVisibility(View.GONE);
                    if (target.getParent() instanceof ViewGroup) {
                        ((ViewGroup) target.getParent()).removeView(target);
                    }
                    splashOverlay = null;
                    WhatsNewDialog.showIfNeeded(MainActivity.this, MainActivity.this::openReminderManager, () ->
                            mainHandler.postDelayed(() -> {
                                if (!isFinishing() && !isDestroyed()) {
                                    flushPendingBroadcastSheet();
                                    if (!NotificationRestrictionGate.enforceIfNeeded(MainActivity.this)) {
                                        if (pendingWidgetFortuneWheel || pendingWidgetBlindBox || pendingWidgetHubTab >= 0) {
                                            flushPendingWidgetDeepLink();
                                        }
                                    }
                                }
                            }, 350L));
                    mainHandler.postDelayed(MainActivity.this::maybeShowDailyCheckInToast, 400L);
                })
                .start();
    }

    private void applyAppearanceMode() {
        int pageBg = Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#EEF2F7");
        int topBg = Color.parseColor(darkModeEnabled ? "#0E1525" : "#090F24");
        if (rootLayout != null) rootLayout.setBackgroundColor(topBg);
        if (topInsetSpacer != null && splashDismissed) topInsetSpacer.setBackgroundColor(topBg);
        if (contentFrame != null) contentFrame.setBackgroundColor(pageBg);
        if (pullToRefreshLayout != null) {
            pullToRefreshLayout.setBackgroundColor(pageBg);
            pullToRefreshLayout.setDarkMode(darkModeEnabled);
        }
        if (webView != null) webView.setBackgroundColor(pageBg);
        if (nativeNavBar != null) nativeNavBar.setDarkMode(darkModeEnabled);
        if (floatingPetOverlay != null) floatingPetOverlay.setDarkMode(darkModeEnabled);
        if (scratchpadOverlay != null) scratchpadOverlay.setDarkMode(darkModeEnabled);
        applyErrorOverlayTheme();
        if (bottomInsetSpacer != null && splashDismissed) {
            bottomInsetSpacer.setBackgroundColor(pageBg);
        }
        configureSystemBars();
        if (webView != null) {
            injectDarkModeCss(webView, webView.getUrl());
            injectHomeCountdownWidget(webView, webView.getUrl());
        }
    }

    private void showToolsSheet() {
        try {
            syncAdminStateFromWebView();
            Dialog sheet = new Dialog(this,
                    darkModeEnabled ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
            final boolean[] reopeningForTheme = {false};

            final boolean dark = darkModeEnabled;
            LinearLayout outerRoot = new LinearLayout(this);
            outerRoot.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
            float r = dp(24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            if (dark) {
                bg.setStroke(dp(1), Color.argb(38, 226, 232, 240));
            }
            outerRoot.setBackground(bg);

            // Top handle & fixed title header
            LinearLayout topHead = new LinearLayout(this);
            topHead.setOrientation(LinearLayout.VERTICAL);
            topHead.setPadding(dp(20), dp(12), dp(20), dp(10));

            View handle = new View(this);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.parseColor(dark ? "#475569" : "#CBD5E1"));
            hBg.setCornerRadius(dp(99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(12);
            topHead.addView(handle, hLp);

            LinearLayout headerRow = new LinearLayout(this);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView title = new TextView(this);
            title.setText("App 工具與學習紀錄");
            title.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            headerRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView verBadge = new TextView(this);
            verBadge.setText("v" + UpdateChecker.getCurrentVersionName(this));
            verBadge.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            verBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            verBadge.setTypeface(Typeface.DEFAULT_BOLD);
            verBadge.setPadding(dp(9), dp(4), dp(9), dp(4));
            GradientDrawable vbBg = new GradientDrawable();
            vbBg.setColor(dark ? Color.argb(46, 59, 130, 246) : Color.parseColor("#DBEAFE"));
            vbBg.setCornerRadius(dp(999));
            verBadge.setBackground(vbBg);
            headerRow.addView(verBadge);
            topHead.addView(headerRow);
            outerRoot.addView(topHead);

            // Scrollable Tools Content
            ScrollView scroll = new ScrollView(this);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(20), dp(4), dp(20), dp(22));

            // 0. Notification Permission Alert Banner (shown whenever phone notifications are disabled)
            if (!BroadcastNoticeManager.hasNotificationPermission(this)) {
                addNotificationPermissionAlertCard(root, dark, v -> {
                    awaitingSettingsReturnForNotif = true;
                    sheet.dismiss();
                    BroadcastNoticeManager.requestNotificationPermissionOrSettings(
                            this, NOTIFICATION_PERM_REQUEST_CODE);
                });
            }

            // 1. Hero Study Streak Card (tap for full 28-day heatmap)
            addStudyStreakBanner(root, dark, v -> {
                sheet.dismiss();
                StudyStatsManager.showStudyStatsSheet(this, darkModeEnabled);
            });

            // 2. Exam Command Center & EE Pet Hub Card (6 quick-jump shortcuts)
            addStudyHubBanner(root, dark, sheet);

            // 3. Highlighted Quick Action: Floating Scratchpad / Calculation Board
            boolean hasDraft = scratchpadOverlay != null && scratchpadOverlay.hasStrokes();
            addQuickToolItem(root,
                    hasDraft ? "✍️ 繼續手寫算式板（已保留算式）" : "✍️ 開啟手寫草稿紙／算式板",
                    "直接在題目上寫算式或畫卡諾圖，支援透視題目與方格紙",
                    dark,
                    v -> {
                        sheet.dismiss();
                        showScratchpad();
                    });

            // 3b. 1-Tap Mistake Screenshot Capture (Quiz + Handwritten Scratchpad!)
            addQuickToolItem(root,
                    hasDraft ? "📸 一鍵截圖存進錯題圖庫（含手寫算式）" : "📸 一鍵截圖收藏此題到錯題圖庫",
                    "直接把目前題目與算式筆記合併存進 App 錯題圖庫，考前隨時複習",
                    dark,
                    v -> {
                        sheet.dismiss();
                        mainHandler.postDelayed(() -> captureCurrentQuizToPhotoVault(true), 120L);
                    });

            // 3c. Daily Quests + Lightning Blind Box + Achievement Badges
            boolean isAdminNow = EEPetManager.isAdminSession(this);
            int ticketsNow = GamificationManager.getGachaTickets(this);
            int claimableNow = GamificationManager.countClaimableQuestRewards(this);
            String gamifySub = (isAdminNow ? "👑 無限抽模式" : ("🎟️ 剩 " + ticketsNow + " 抽"))
                    + (claimableNow > 0 ? (" · ✨ " + claimableNow + " 項任務可領") : "")
                    + " · 含🎆 2027 曜黑赤金限定造型與 " + GamificationManager.BADGES.length + " 枚成就徽章";
            addQuickToolItem(root, "🎁 每日小任務・⚡ 雷電盲盒・🏆 成就牆", gamifySub, dark, v -> {
                sheet.dismiss();
                GamificationSheets.showQuestsAndBadgesSheet(
                        this, darkModeEnabled, GamificationSheets.SECTION_QUESTS, () -> {
                            if (floatingPetOverlay != null) {
                                floatingPetOverlay.refreshFromStore(darkModeEnabled);
                            }
                        });
            });

            // 3d. One-Tap Study Battle Card Poster
            addQuickToolItem(root, "🖼️ 一鍵生成並分享「刷題戰績圖卡」",
                    "匯出含你的 EE 寵物、稱號、最高連勝與 28 天熱力圖的精選圖卡",
                    dark, v -> {
                        sheet.dismiss();
                        StudyCardGenerator.showShareCardSheet(this, darkModeEnabled);
                    });

            // 3e. v1.7.0 Daily Exam Fortune Slip & Lucky Spin Wheel (unlocks 4 exclusive Desktop Widget skins!)
            int unlockedWidgetSkins = FunArcadeManager.getUnlockedWidgetSkinIds(this).size();
            boolean wheelReady = FunArcadeManager.canSpinWheelToday(this);
            addQuickToolItem(root, "🏮 每日考運靈籤＆幸運簽到轉盤",
                    (wheelReady ? "✨ 今日免費轉盤可抽！" : "今日已轉過")
                            + " · 桌面皮膚 " + unlockedWidgetSkins + "/" + FunArcadeManager.WIDGET_SKINS.length
                            + " 款 · 搖手機抽考運籤並分享圖卡",
                    dark, v -> {
                        sheet.dismiss();
                        FunArcadeSheets.showFortuneAndWheelSheet(
                                this, darkModeEnabled, FunArcadeSheets.TAB_FORTUNE, () -> {
                                    if (floatingPetOverlay != null) {
                                        floatingPetOverlay.refreshFromStore(darkModeEnabled);
                                    }
                                });
                    });

            // 3f. v1.7.0 Weekly EE Boss Raid Arena
            FunArcadeManager.BossState bossNow = FunArcadeManager.getBossState(this);
            addQuickToolItem(root, "⚔️ 每週考前魔王討伐戰（" + bossNow.boss.emoji + " Lv." + bossNow.tier + "）",
                    bossNow.boss.name + " · 剩餘 HP " + bossNow.currentHp + "/" + bossNow.maxHp
                            + (bossNow.dailyUltAvailable ? " · ⚡ 必殺技就緒！" : ""),
                    dark, v -> {
                        sheet.dismiss();
                        FunArcadeSheets.showBossRaidSheet(this, darkModeEnabled, () -> {
                            if (floatingPetOverlay != null) {
                                floatingPetOverlay.refreshFromStore(darkModeEnabled);
                            }
                        });
                    });

            // 3g. v1.7.0 Live Animated Home Screen Widget Pet & 5 Unlockable Skins
            FunArcadeManager.WidgetSkinDef curSkin =
                    FunArcadeManager.findWidgetSkin(FunArcadeManager.getSelectedWidgetSkin(this));
            addQuickToolItem(root, "🎨 桌面動態電寶＆小工具皮膚（" + curSkin.emoji + " " + curSkin.name + "）",
                    "開關 12 幀流暢動態電寶、切換 5 款桌面皮膚與靈籤金句",
                    dark, v -> {
                        sheet.dismiss();
                        FunArcadeSheets.showWidgetCustomizerSheet(this, darkModeEnabled, () -> {
                            if (floatingPetOverlay != null) {
                                floatingPetOverlay.refreshFromStore(darkModeEnabled);
                            }
                        });
                    });

            // 3h. v2.0.0 Overclock Lab & Tap Skills + Online World Boss / Rankings / Redeem Codes
            addQuickToolItem(root, "🧪 電寶超頻實驗室＆互動招式庫",
                    "升級暴擊／金幣／經驗晶片 (Lv.0→5) 與 5 種點擊電光招式",
                    dark, v -> {
                        sheet.dismiss();
                        PowerupSheets.showOverclockAndSkillsSheet(this, darkModeEnabled, PowerupSheets.TAB_LAB, () -> {
                            if (floatingPetOverlay != null) {
                                floatingPetOverlay.refreshFromStore(darkModeEnabled);
                            }
                        });
                    });

            addQuickToolItem(root, "🐉 全服段考世界王共鬥（領專屬外觀）",
                    "全服共用血條，App 內可領「世界王霸主聖輪」與電能幣／盲盒券",
                    dark, v -> {
                        sheet.dismiss();
                        OnlineArcadeSheets.showWorldBossSheet(this, darkModeEnabled, () -> {
                            if (floatingPetOverlay != null) {
                                floatingPetOverlay.refreshFromStore(darkModeEnabled);
                            }
                        });
                    });

            addQuickToolItem(root, "🏟️ 全站 EE 電寶戰力榜＆討伐榜",
                    "查看全站電寶等級／經驗與每週魔王擊殺排行榜",
                    dark, v -> {
                        sheet.dismiss();
                        OnlineArcadeSheets.showRankingsSheet(this, darkModeEnabled);
                    });

            addQuickToolItem(root, "🎁 限時禮包序號兌換",
                    "輸入活動序號領取電能幣、盲盒抽獎券或量子碎片",
                    dark, v -> {
                        sheet.dismiss();
                        OnlineArcadeSheets.showRedeemCodeSheet(this, darkModeEnabled, () -> {
                            if (floatingPetOverlay != null) {
                                floatingPetOverlay.refreshFromStore(darkModeEnabled);
                            }
                        });
                    });

            // Toggle 1: Dark Eye-Care Mode
            addToolsSwitchRow(root, "🌙 護眼深色模式", "夜間刷題不刺眼，全站與提醒頁同步深色", darkModeEnabled, dark, checked -> {
                darkModeEnabled = checked;
                saveUserPreferences();
                applyAppearanceMode();
                reopeningForTheme[0] = true;
                sheet.dismiss();
                mainHandler.post(this::showToolsSheet);
            });

            // Toggle 2: Quiz-Side Floating EE Pet Companion
            addToolsSwitchRow(root, "🐾 寫題目時寵物隨身陪伴", "在題庫頁側邊浮動陪伴，答對連勝放 Combo 特效並送經驗",
                    EEPetManager.isCompanionEnabled(this), dark, checked -> {
                        EEPetManager.setCompanionEnabled(this, checked);
                        updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
                        Toast.makeText(this, checked ? "⚡ 已開啟寫題陪伴寵物" : "已關閉寫題陪伴寵物", Toast.LENGTH_SHORT).show();
                    });

            // Toggle 3: Synthesized Combo & Gacha Sound Effects (plays on phone Media Volume / STREAM_MUSIC)
            addToolsSwitchRow(root, "🔊 刷題連擊＆盲盒音效", "答對、3/5/10 連勝與開箱用媒體音量播電光音效（不隨通知靜音）",
                    SoundFxManager.isSoundEnabled(this), dark, checked -> {
                        SoundFxManager.setSoundEnabled(this, checked);
                        if (checked) {
                            SoundFxManager.playQuizCorrect(this, 3);
                        }
                        Toast.makeText(this, checked ? "🔊 已開啟刷題連擊音效" : "🔇 已關閉 App 音效", Toast.LENGTH_SHORT).show();
                    });

            // Toggle 4: Tactile Haptics Feedback
            addToolsSwitchRow(root, "📳 連勝與開箱觸覺震動", "答題連擊、拍拍寵物與盲盒開箱時提供細膩震動回饋",
                    SoundFxManager.isHapticsEnabled(this), dark, checked -> {
                        SoundFxManager.setHapticsEnabled(this, checked);
                        if (checked) {
                            SoundFxManager.playPetPat(this);
                        }
                        Toast.makeText(this, checked ? "📳 已開啟觸覺震動回饋" : "已關閉震動回饋", Toast.LENGTH_SHORT).show();
                    });

            // Toggle 5: Keep Screen On
            addToolsSwitchRow(root, "💡 刷題螢幕常亮", "看詳解與重點整理時保持螢幕不熄滅", keepScreenOnEnabled, dark, checked -> {
                keepScreenOnEnabled = checked;
                saveUserPreferences();
                applyKeepScreenOn();
                Toast.makeText(this, checked ? "已開啟螢幕常亮" : "已恢復系統自動熄屏", Toast.LENGTH_SHORT).show();
            });

            // Quick Actions
            addQuickToolItem(root, "🔒 帳號專屬加密備份與還原（防他人匯入）",
                    "AES-256 加密綁定本人 HYJ 帳號，換機安全還原且無法跨帳號複製進度",
                    dark, v -> {
                        sheet.dismiss();
                        openBackupRestoreSheet();
                    });
            addQuickToolItem(root, "📌 新增手機桌面小工具（段考倒數＋寵物）",
                    "把段考倒數、連續打卡與你的 EE 寵物釘在手機桌面隨時看",
                    dark, v -> {
                        sheet.dismiss();
                        boolean launched = HYJHomeWidgetProvider.requestPinWidget(this);
                        if (!launched) {
                            Toast.makeText(this,
                                    "📌 請長按手機桌面空白處 → 點「小工具」→ 找到「HYJ 刷題」拖上桌面即可！",
                                    Toast.LENGTH_LONG).show();
                        }
                    });
            addQuickToolItem(root, "🔄 重新整理目前頁面", "立即載入網站最新題庫與公告", dark, v -> {
                sheet.dismiss();
                if (webView != null) {
                    hideErrorOverlay();
                    applyNetworkCacheMode(true);
                    webView.reload();
                }
            });
            addQuickToolItem(root, "✨ 更新內容與 App 專屬特色", "查看本版亮點與 App 版額外機能", dark, v -> {
                sheet.dismiss();
                WhatsNewDialog.showManual(this, this::openReminderManager);
            });
            addQuickToolItem(root, "⬆️ 檢查最新版本", "App 內一鍵下載並自動開啟更新安裝", dark, v -> {
                sheet.dismiss();
                UpdateChecker.checkForUpdate(this, true, hasUpdate -> {
                    if (nativeNavBar != null) {
                        nativeNavBar.setUpdateAvailableDot(hasUpdate);
                    }
                });
            });

            scroll.addView(root);
            outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            sheet.setOnDismissListener(d -> {
                if (!reopeningForTheme[0] && nativeNavBar != null) {
                    nativeNavBar.setActiveTab(NativeNavBarView.TAB_HOME);
                }
            });
            sheet.setContentView(BottomSheetDragHelper.wrap(sheet, outerRoot, true));
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.86f);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxH);
            }
            if (isFinishing() || isDestroyed()) return;
            trackDialog(sheet);
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Composites the visible WebView quiz + clean Scratchpad canvas (without toolbars) and
     * opens Android's Sharesheet directly so students can send handwritten work to classmates.
     */
    private void shareCurrentScratchpadComposite() {
        if (isFinishing() || isDestroyed()) return;
        if (webView == null || webView.getWidth() <= 0 || webView.getHeight() <= 0) {
            Toast.makeText(this, "目前畫面尚未載入完成，請稍後再試", Toast.LENGTH_SHORT).show();
            return;
        }
        Bitmap bmp = null;
        try {
            int vw = webView.getWidth();
            int vh = webView.getHeight();
            float maxSide = 1440f;
            float scale = Math.min(1f, maxSide / Math.max(vw, vh));
            int outW = Math.max(240, Math.round(vw * scale));
            int outH = Math.max(240, Math.round(vh * scale));

            bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#FFFFFF"));

            canvas.save();
            canvas.scale(scale, scale);
            canvas.translate(-webView.getScrollX(), -webView.getScrollY());
            webView.draw(canvas);
            canvas.restore();

            if (scratchpadOverlay != null
                    && scratchpadOverlay.getVisibility() == View.VISIBLE
                    && scratchpadOverlay.getWidth() > 0 && scratchpadOverlay.getHeight() > 0) {
                float sx = outW / (float) scratchpadOverlay.getWidth();
                float sy = outH / (float) scratchpadOverlay.getHeight();
                canvas.save();
                canvas.scale(sx, sy);
                scratchpadOverlay.drawInkForComposite(canvas);
                canvas.restore();
            }

            final Bitmap exportBmp = bmp;
            bmp = null;
            final Context appCtx = getApplicationContext();
            Toast.makeText(this, "✍️ 正在產生算式分享圖片...", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                boolean ok = false;
                try {
                    File outFile = ApkFileProvider.getScratchpadShareFile(appCtx);
                    File tmpFile = ApkFileProvider.createAtomicTempFile(outFile);
                    boolean compressed;
                    try (FileOutputStream fos = new FileOutputStream(tmpFile)) {
                        compressed = exportBmp.compress(Bitmap.CompressFormat.PNG, 95, fos);
                        fos.flush();
                    } catch (Throwable t) {
                        if (tmpFile.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            tmpFile.delete();
                        }
                        throw t;
                    }
                    ok = compressed && ApkFileProvider.commitAtomicTempFile(tmpFile, outFile)
                            && outFile.exists() && outFile.length() > 0L;
                } catch (Throwable ignored) {
                    ok = false;
                } finally {
                    if (!exportBmp.isRecycled()) {
                        exportBmp.recycle();
                    }
                }
                final boolean finalOk = ok;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (!finalOk) {
                        Toast.makeText(this, "產生算式圖片失敗，請稍後再試", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        Uri uri = ApkFileProvider.getScratchpadShareUri(appCtx);
                        Intent intent = new Intent(Intent.ACTION_SEND);
                        intent.setType("image/png");
                        intent.putExtra(Intent.EXTRA_STREAM, uri);
                        intent.putExtra(Intent.EXTRA_TEXT, "✍️ HYJ 刷題手寫算式分享，這題一起討論看看！");
                        intent.setClipData(ClipData.newRawUri("HYJ 刷題算式筆記", uri));
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        Intent chooser = Intent.createChooser(intent, "分享手寫算式給同學");
                        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(chooser);
                    } catch (Throwable ignored) {
                        Toast.makeText(this, "開啟分享選單失敗，請稍後再試", Toast.LENGTH_SHORT).show();
                    }
                });
            }, "hyj-scratchpad-share").start();
        } catch (Throwable ignored) {
            Toast.makeText(this, "開啟分享選單失敗，請稍後再試", Toast.LENGTH_SHORT).show();
        } finally {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    /**
     * Captures the current WebView quiz screen composited with any handwritten Scratchpad notes
     * (excluding scratchpad toolbars) and opens a sleek Mistake Photo Vault save preview sheet.
     */
    private void captureCurrentQuizToPhotoVault(boolean includeScratchpad) {
        if (isFinishing() || isDestroyed()) return;
        if (webView == null || webView.getWidth() <= 0 || webView.getHeight() <= 0) {
            Toast.makeText(this, "目前畫面尚未載入完成，請稍後再截圖", Toast.LENGTH_SHORT).show();
            return;
        }
        Bitmap bmp = null;
        try {
            int vw = webView.getWidth();
            int vh = webView.getHeight();
            float maxSide = 1440f;
            float scale = Math.min(1f, maxSide / Math.max(vw, vh));
            int outW = Math.max(240, Math.round(vw * scale));
            int outH = Math.max(240, Math.round(vh * scale));

            bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#FFFFFF"));

            // 1. Draw visible WebView viewport
            canvas.save();
            canvas.scale(scale, scale);
            canvas.translate(-webView.getScrollX(), -webView.getScrollY());
            webView.draw(canvas);
            canvas.restore();

            // 2. Composite clean scratchpad canvas (grid + ink strokes only, zero floating buttons!)
            boolean drewInk = false;
            if (includeScratchpad && scratchpadOverlay != null
                    && scratchpadOverlay.getVisibility() == View.VISIBLE
                    && scratchpadOverlay.getWidth() > 0 && scratchpadOverlay.getHeight() > 0) {
                float sx = outW / (float) scratchpadOverlay.getWidth();
                float sy = outH / (float) scratchpadOverlay.getHeight();
                canvas.save();
                canvas.scale(sx, sy);
                scratchpadOverlay.drawInkForComposite(canvas);
                canvas.restore();
                drewInk = scratchpadOverlay.hasStrokes();
            }

            String suggestedTitle = buildDefaultMistakeTitle(drewInk);
            String suggestedSubject = guessSubjectFromCurrentPage();
            showMistakeCapturePreviewSheet(bmp, suggestedTitle, suggestedSubject, drewInk);
        } catch (Throwable ignored) {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
            Toast.makeText(this, "截圖失敗，請稍後再試", Toast.LENGTH_SHORT).show();
        }
    }

    private String buildDefaultMistakeTitle(boolean hasInk) {
        String rawTitle = webView != null ? webView.getTitle() : "";
        if (rawTitle != null) {
            rawTitle = rawTitle.replace("HYJ 刷題", "").replace("HYJ", "").replace("-", "").replace("|", "").trim();
        }
        String stamp = new SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Calendar.getInstance().getTime());
        if (rawTitle != null && !rawTitle.isEmpty()) {
            if (rawTitle.length() > 16) rawTitle = rawTitle.substring(0, 16);
            return rawTitle + (hasInk ? " (含手寫)" : "");
        }
        return (hasInk ? "手寫錯題筆記 " : "錯題截圖 ") + stamp;
    }

    private String guessSubjectFromCurrentPage() {
        String combined = ((webView != null && webView.getTitle() != null) ? webView.getTitle() : "")
                + " " + ((webView != null && webView.getUrl() != null) ? webView.getUrl() : "");
        for (String sub : StudyHubStore.SUBJECT_PRESETS) {
            if (!"其他".equals(sub) && combined.contains(sub)) {
                return sub;
            }
        }
        return StudyHubStore.SUBJECT_PRESETS[0];
    }

    private void showMistakeCapturePreviewSheet(Bitmap capturedBmp, String defaultTitle,
                                                String defaultSubject, boolean hasInk) {
        final boolean dark = darkModeEnabled;
        final Dialog sheet = new Dialog(this,
                dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(14), dp(20), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
        float r = dp(24);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        if (dark) {
            bg.setStroke(dp(1), Color.argb(38, 226, 232, 240));
        }
        root.setBackground(bg);

        View handle = new View(this);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor(dark ? "#475569" : "#CBD5E1"));
        hBg.setCornerRadius(dp(99));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(10);
        root.addView(handle, hLp);

        TextView head = new TextView(this);
        head.setText(hasInk ? "📸 收藏錯題截圖（已合併手寫算式）" : "📸 收藏目前題目到錯題圖庫");
        head.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdLp.bottomMargin = dp(10);
        root.addView(head, hdLp);

        // Captured Thumbnail Preview
        ImageView preview = new ImageView(this);
        preview.setImageBitmap(capturedBmp);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable pvBg = new GradientDrawable();
        pvBg.setColor(Color.parseColor(dark ? "#0B1120" : "#F1F5F9"));
        pvBg.setCornerRadius(dp(14));
        pvBg.setStroke(dp(1), Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        preview.setBackground(pvBg);
        preview.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200));
        pvLp.bottomMargin = dp(12);
        root.addView(preview, pvLp);

        // Subject Chip Selector
        TextView subLbl = new TextView(this);
        subLbl.setText("選擇科目分類");
        subLbl.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#475569"));
        subLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subLbl.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(subLbl);

        final String[] selectedSubject = {defaultSubject};
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] chips = new TextView[StudyHubStore.SUBJECT_PRESETS.length];
        Runnable styleChips = () -> {
            for (int i = 0; i < chips.length; i++) {
                boolean active = StudyHubStore.SUBJECT_PRESETS[i].equals(selectedSubject[0]);
                GradientDrawable cb = new GradientDrawable();
                cb.setCornerRadius(dp(999));
                if (active) {
                    cb.setColors(new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")});
                    cb.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                    chips[i].setTextColor(Color.WHITE);
                    chips[i].setTypeface(Typeface.DEFAULT_BOLD);
                } else {
                    cb.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
                    cb.setStroke(dp(1), Color.parseColor(dark ? "#334155" : "#CBD5E1"));
                    chips[i].setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#334155"));
                    chips[i].setTypeface(Typeface.DEFAULT);
                }
                chips[i].setBackground(cb);
            }
        };
        for (int i = 0; i < StudyHubStore.SUBJECT_PRESETS.length; i++) {
            final String subj = StudyHubStore.SUBJECT_PRESETS[i];
            TextView tv = new TextView(this);
            tv.setText(subj);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            tv.setPadding(dp(12), dp(7), dp(12), dp(7));
            tv.setOnClickListener(v -> {
                selectedSubject[0] = subj;
                styleChips.run();
            });
            chips[i] = tv;
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < StudyHubStore.SUBJECT_PRESETS.length - 1) clp.rightMargin = dp(7);
            chipRow.addView(tv, clp);
        }
        styleChips.run();
        hsv.addView(chipRow);
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsvLp.topMargin = dp(6);
        hsvLp.bottomMargin = dp(10);
        root.addView(hsv, hsvLp);

        // Editable Title & Memo
        final EditText titleEt = new EditText(this);
        titleEt.setText(defaultTitle);
        titleEt.setHint("錯題標題（例：卡諾圖化簡陷阱題）");
        titleEt.setSingleLine(true);
        titleEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        titleEt.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        titleEt.setHintTextColor(Color.parseColor(dark ? "#64748B" : "#94A3B8"));
        titleEt.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable etBg = new GradientDrawable();
        etBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        etBg.setCornerRadius(dp(12));
        etBg.setStroke(dp(1), Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        titleEt.setBackground(etBg);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(8);
        root.addView(titleEt, tLp);

        final EditText memoEt = new EditText(this);
        memoEt.setHint("重點備註（選填，支援 Discord 語法，例：**注意二補數**）");
        memoEt.setSingleLine(false);
        memoEt.setMinLines(2);
        memoEt.setMaxLines(4);
        memoEt.setGravity(Gravity.TOP | Gravity.START);
        memoEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        memoEt.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        memoEt.setHintTextColor(Color.parseColor(dark ? "#64748B" : "#94A3B8"));
        memoEt.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable mBg = new GradientDrawable();
        mBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        mBg.setCornerRadius(dp(12));
        mBg.setStroke(dp(1), Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        memoEt.setBackground(mBg);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.bottomMargin = dp(14);
        root.addView(DiscordMarkdownToolbar.wrapEditorWithToolbar(this, memoEt, dark), mLp);

        // Action Buttons
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        Button cancelBtn = new Button(this);
        cancelBtn.setText("取消");
        cancelBtn.setAllCaps(false);
        cancelBtn.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        cancelBtn.setTypeface(Typeface.DEFAULT_BOLD);
        cancelBtn.setMinHeight(0);
        cancelBtn.setMinimumHeight(0);
        cancelBtn.setStateListAnimator(null);
        cancelBtn.setPadding(dp(16), dp(11), dp(16), dp(11));
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
        cBg.setCornerRadius(dp(999));
        cancelBtn.setBackground(cBg);
        cancelBtn.setOnClickListener(v -> sheet.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.rightMargin = dp(10);
        btnRow.addView(cancelBtn, cLp);

        Button saveBtn = new Button(this);
        saveBtn.setText("💾 存入錯題圖庫");
        saveBtn.setAllCaps(false);
        saveBtn.setTextColor(Color.WHITE);
        saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        saveBtn.setTypeface(Typeface.DEFAULT_BOLD);
        saveBtn.setMinHeight(0);
        saveBtn.setMinimumHeight(0);
        saveBtn.setStateListAnimator(null);
        saveBtn.setPadding(dp(18), dp(11), dp(18), dp(11));
        GradientDrawable sBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
        );
        sBg.setCornerRadius(dp(999));
        saveBtn.setBackground(sBg);
        final boolean[] savingMistake = {false};
        saveBtn.setOnClickListener(v -> {
            if (savingMistake[0]) return;
            if (capturedBmp == null || capturedBmp.isRecycled()) {
                Toast.makeText(this, "截圖已釋放，請重新截圖", Toast.LENGTH_SHORT).show();
                return;
            }
            savingMistake[0] = true;
            saveBtn.setEnabled(false);
            saveBtn.setText("⏳ 儲存中...");
            final String titleVal = titleEt.getText().toString().trim();
            final String finalTitle = titleVal.isEmpty() ? defaultTitle : titleVal;
            final String finalSubject = selectedSubject[0];
            final String finalMemo = memoEt.getText().toString().trim();
            final Context appCtx = getApplicationContext();
            final Bitmap copyForIo = capturedBmp.copy(Bitmap.Config.RGB_565, false);
            if (copyForIo == null) {
                savingMistake[0] = false;
                saveBtn.setEnabled(true);
                saveBtn.setText("💾 存進錯題圖庫");
                Toast.makeText(this, "記憶體不足，請重試", Toast.LENGTH_SHORT).show();
                return;
            }
            new Thread(() -> {
                File outFile = null;
                boolean ok = false;
                FunArcadeManager.BossAttackResult bossHit = null;
                List<GamificationManager.BadgeDef> badges = java.util.Collections.emptyList();
                try {
                    String fileName = "mistake_" + System.currentTimeMillis() + ".jpg";
                    outFile = new File(StudyHubStore.getPhotosDir(appCtx), fileName);
                    boolean compressed;
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        compressed = copyForIo.compress(Bitmap.CompressFormat.JPEG, 88, fos);
                        fos.flush();
                    }
                    if (compressed && outFile.exists() && outFile.length() > 0L) {
                        StudyHubStore.PhotoNoteItem item = new StudyHubStore.PhotoNoteItem();
                        item.title = finalTitle;
                        item.subject = finalSubject;
                        item.memo = finalMemo;
                        item.fileName = fileName;
                        StudyHubStore.savePhoto(appCtx, item);
                        EEPetManager.rewardStudyMilestone(appCtx, 6, 4);
                        FunArcadeManager.addCoins(appCtx, 6);
                        bossHit = FunArcadeManager.dealMilestoneBossDamage(appCtx, 15);
                        badges = GamificationManager.recordMistakeCaptured(appCtx);
                        HYJHomeWidgetProvider.requestUpdate(appCtx);
                        ok = true;
                    } else if (outFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        outFile.delete();
                    }
                } catch (Throwable ignored) {
                    if (outFile != null && outFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        outFile.delete();
                    }
                } finally {
                    if (!copyForIo.isRecycled()) copyForIo.recycle();
                }
                final boolean finalOk = ok;
                final FunArcadeManager.BossAttackResult finalBossHit = bossHit;
                final List<GamificationManager.BadgeDef> finalBadges = badges;
                runOnUiThread(() -> {
                    savingMistake[0] = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (!finalOk) {
                        saveBtn.setEnabled(true);
                        saveBtn.setText("💾 存進錯題圖庫");
                        Toast.makeText(this, "儲存錯題截圖失敗，請稍後再試", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (floatingPetOverlay != null) {
                        floatingPetOverlay.refreshFromStore(darkModeEnabled);
                    }
                    if (sheet.isShowing()) sheet.dismiss();
                    if (finalBossHit != null && finalBossHit.defeated) {
                        SoundFxManager.playLevelUp(this);
                        Toast.makeText(this, "📸 已存進錯題圖庫！" + finalBossHit.summaryText, Toast.LENGTH_LONG).show();
                    } else if (finalBadges != null && !finalBadges.isEmpty()) {
                        GamificationManager.BadgeDef b = finalBadges.get(0);
                        Toast.makeText(this, "📸 已存入「📷 圖庫」並解鎖成就「" + b.icon + " " + b.name + "」！",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "📸 已存入「📷 錯題圖庫」（" + finalSubject + "）！+6 EXP ⚡",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }, "hyj-mistake-save").start();
        });
        btnRow.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(btnRow);

        sheet.setOnDismissListener(d -> {
            preview.setImageDrawable(null);
            if (!capturedBmp.isRecycled()) {
                capturedBmp.recycle();
            }
        });
        ScrollView sheetScroll = new ScrollView(this);
        sheetScroll.setFillViewport(false);
        sheetScroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, sheetScroll, false));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        if (isFinishing() || isDestroyed()) {
            if (!capturedBmp.isRecycled()) capturedBmp.recycle();
            return;
        }
        trackDialog(sheet);
        sheet.show();
    }

    private void addStudyHubBanner(LinearLayout parent, boolean dark, Dialog sheet) {
        EEPetManager.PetState pet = EEPetManager.getState(this);
        StudyHubStore.CountdownItem nearest = StudyHubStore.getNearestUpcomingCountdown(this);
        List<StudyHubStore.ChecklistItem> checklist = StudyHubStore.loadChecklist(this);
        int doneTasks = 0;
        for (StudyHubStore.ChecklistItem c : checklist) {
            if (c.done) doneTasks++;
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? Color.parseColor("#16213A") : Color.parseColor("#F8FAFC"));
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), dark ? Color.argb(46, 147, 197, 253) : Color.parseColor("#CBD5E1"));
        card.setBackground(bg);

        // Header row
        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        headRow.setOnClickListener(v -> {
            sheet.dismiss();
            openStudyHub(StudyHubActivity.TAB_PET);
        });

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(this);
        titleTv.setText("⚡ 考前衝刺中心");
        titleTv.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(titleTv);

        String countdownSummary;
        if (nearest != null) {
            int d = nearest.daysRemainingFrom(java.util.Calendar.getInstance());
            String cleanNearestTitle = DiscordMarkdown.strip(nearest.title);
            countdownSummary = d > 0
                    ? ("⏳ " + cleanNearestTitle + " 剩 " + d + " 天")
                    : (d == 0 ? ("🔥 今天就是 " + cleanNearestTitle + "！") : ("⏳ " + cleanNearestTitle + " 已結束"));
        } else {
            countdownSummary = "⏳ 尚未設定倒數";
        }
        String checkSummary = checklist.isEmpty() ? "" : ("  •  ✅ " + doneTasks + "/" + checklist.size());

        TextView subTv = new TextView(this);
        subTv.setText(countdownSummary + checkSummary);
        subTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#475569"));
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        titleCol.addView(subTv, sLp);
        headRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView petPill = new TextView(this);
        petPill.setText("🐾 Lv." + pet.level + " · " + pet.batteryPercent + "%");
        petPill.setTextColor(Color.parseColor(dark ? "#FEF08A" : "#B45309"));
        petPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        petPill.setTypeface(Typeface.DEFAULT_BOLD);
        petPill.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable ppBg = new GradientDrawable();
        ppBg.setColor(dark ? Color.argb(46, 250, 204, 21) : Color.parseColor("#FEF3C7"));
        ppBg.setCornerRadius(dp(999));
        ppBg.setStroke(dp(1), dark ? Color.argb(90, 250, 204, 21) : Color.parseColor("#FDE68A"));
        petPill.setBackground(ppBg);
        headRow.addView(petPill);
        card.addView(headRow);

        // 2x3 Quick Jump Grid
        String[][] tiles = {
                {"🐾 EE寵物", String.valueOf(StudyHubActivity.TAB_PET)},
                {"⏳ 倒數牌", String.valueOf(StudyHubActivity.TAB_COUNTDOWN)},
                {"✅ 複習清單", String.valueOf(StudyHubActivity.TAB_CHECKLIST)},
                {"🗓️ 考程課表", String.valueOf(StudyHubActivity.TAB_SCHEDULE)},
                {"🗒️ 便利貼", String.valueOf(StudyHubActivity.TAB_NOTES)},
                {"📷 重點圖庫", String.valueOf(StudyHubActivity.TAB_PHOTOS)}
        };

        for (int r = 0; r < 2; r++) {
            LinearLayout gridRow = new LinearLayout(this);
            gridRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams grLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            grLp.topMargin = dp(r == 0 ? 10 : 7);

            for (int c = 0; c < 3; c++) {
                int idx = r * 3 + c;
                final int targetTab = Integer.parseInt(tiles[idx][1]);
                TextView tile = new TextView(this);
                tile.setText(tiles[idx][0]);
                tile.setGravity(Gravity.CENTER);
                tile.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
                tile.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                tile.setTypeface(Typeface.DEFAULT_BOLD);
                tile.setPadding(dp(6), dp(9), dp(6), dp(9));
                GradientDrawable tBg = new GradientDrawable();
                tBg.setColor(dark ? Color.parseColor("#1E2C4D") : Color.WHITE);
                tBg.setCornerRadius(dp(11));
                tBg.setStroke(dp(1), dark ? Color.argb(38, 148, 163, 184) : Color.parseColor("#E2E8F0"));
                tile.setBackground(tBg);
                tile.setOnClickListener(v -> {
                    sheet.dismiss();
                    openStudyHub(targetTab);
                });

                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (c < 2) tLp.rightMargin = dp(7);
                gridRow.addView(tile, tLp);
            }
            card.addView(gridRow, grLp);
        }

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(10);
        parent.addView(card, cLp);
    }

    private void addStudyStreakBanner(LinearLayout parent, boolean dark, View.OnClickListener onClick) {
        StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(this);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(13), dp(15), dp(13));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                dark
                        ? new int[]{Color.parseColor("#162340"), Color.parseColor("#1F2A56")}
                        : new int[]{Color.parseColor("#0F1D45"), Color.parseColor("#1E3A8A")}
        );
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), Color.argb(65, 147, 197, 253));
        card.setBackground(bg);
        card.setOnClickListener(onClick);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);

        TextView streakTv = new TextView(this);
        streakTv.setText("🔥 連續刷題 " + stats.currentStreak + " 天");
        streakTv.setTextColor(Color.WHITE);
        streakTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        streakTv.setTypeface(Typeface.DEFAULT_BOLD);
        leftCol.addView(streakTv);

        TextView subTv = new TextView(this);
        subTv.setText("今日已學 " + StudyStatsManager.formatDurationLabel(stats.todayMinutes, stats.todaySeconds)
                + "  •  最佳 " + stats.bestStreak + " 天");
        subTv.setTextColor(Color.parseColor("#BFDBFE"));
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        leftCol.addView(subTv, sLp);

        topRow.addView(leftCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView detailPill = new TextView(this);
        detailPill.setText("熱力圖 ›");
        detailPill.setTextColor(Color.parseColor("#FEF08A"));
        detailPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        detailPill.setTypeface(Typeface.DEFAULT_BOLD);
        detailPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable dpBg = new GradientDrawable();
        dpBg.setColor(Color.argb(40, 250, 204, 21));
        dpBg.setCornerRadius(dp(999));
        dpBg.setStroke(dp(1), Color.argb(95, 250, 204, 21));
        detailPill.setBackground(dpBg);
        topRow.addView(detailPill);
        card.addView(topRow);

        // 7-day mini visual check-in strip
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams stripLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stripLp.topMargin = dp(11);

        for (int i = 0; i < stats.last7Days.size(); i++) {
            StudyStatsManager.DayRecord d = stats.last7Days.get(i);
            LinearLayout dayCol = new LinearLayout(this);
            dayCol.setOrientation(LinearLayout.VERTICAL);
            dayCol.setGravity(Gravity.CENTER);

            TextView dot = new TextView(this);
            dot.setText(d.checkedIn ? "✓" : "·");
            dot.setGravity(Gravity.CENTER);
            dot.setTextSize(TypedValue.COMPLEX_UNIT_SP, d.checkedIn ? 11.5f : 13f);
            dot.setTypeface(Typeface.DEFAULT_BOLD);
            dot.setTextColor(d.checkedIn ? Color.WHITE : Color.argb(120, 203, 213, 225));
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(d.checkedIn
                    ? (d.isToday ? Color.parseColor("#2563EB") : Color.argb(150, 59, 130, 246))
                    : Color.argb(30, 255, 255, 255));
            if (d.isToday) {
                dotBg.setStroke(dp(1), Color.parseColor("#FACC15"));
            }
            dot.setBackground(dotBg);
            dayCol.addView(dot, new LinearLayout.LayoutParams(dp(24), dp(24)));

            TextView wLbl = new TextView(this);
            wLbl.setText(d.isToday ? "今" : d.weekdayLabel);
            wLbl.setTextColor(d.isToday ? Color.parseColor("#FEF08A") : Color.parseColor("#94A3B8"));
            wLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            wLbl.setTypeface(d.isToday ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            LinearLayout.LayoutParams wlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlLp.topMargin = dp(3);
            dayCol.addView(wLbl, wlLp);

            strip.addView(dayCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(strip, stripLp);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(10);
        parent.addView(card, cLp);
    }

    private interface BooleanToggleCallback {
        void onChanged(boolean checked);
    }

    private void addToolsSwitchRow(LinearLayout parent, String titleText, String subText,
                                   boolean initialChecked, boolean dark, BooleanToggleCallback callback) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? Color.parseColor("#1A243C") : Color.parseColor("#F8FAFC"));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), dark ? Color.argb(28, 255, 255, 255) : Color.parseColor("#E2E8F0"));
        row.setBackground(bg);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView tv1 = new TextView(this);
        tv1.setText(titleText);
        tv1.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        tv1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv1.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(tv1);

        TextView tv2 = new TextView(this);
        tv2.setText(subText);
        tv2.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        tv2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        col.addView(tv2, sLp);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(new android.view.ContextThemeWrapper(
                this, dark ? android.R.style.Theme_Material : android.R.style.Theme_Material_Light));
        sw.setChecked(initialChecked);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> callback.onChanged(isChecked));
        row.addView(sw);

        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.bottomMargin = dp(8);
        parent.addView(row, rLp);
    }

    private void addQuickToolItem(LinearLayout parent, String titleText, String subText,
                                  boolean dark, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? Color.parseColor("#1A243C") : Color.parseColor("#F8FAFC"));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), dark ? Color.argb(28, 255, 255, 255) : Color.parseColor("#E2E8F0"));
        row.setBackground(bg);
        row.setOnClickListener(click);

        TextView tv1 = new TextView(this);
        tv1.setText(titleText);
        tv1.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        tv1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv1.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(tv1);

        TextView tv2 = new TextView(this);
        tv2.setText(subText);
        tv2.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        tv2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        row.addView(tv2, sLp);

        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.bottomMargin = dp(8);
        parent.addView(row, rLp);
    }

    private void openStudyHub(int initialTab) {
        openStudyHub(initialTab, false);
    }

    private void openStudyHub(int initialTab, boolean openWeeklySchedule) {
        try {
            Intent intent = new Intent(this, StudyHubActivity.class);
            intent.putExtra(StudyHubActivity.EXTRA_INITIAL_TAB, initialTab);
            if (openWeeklySchedule) {
                intent.putExtra(StudyHubActivity.EXTRA_OPEN_WEEKLY_SCHEDULE, true);
            }
            startActivity(intent);
        } catch (Throwable e) {
            Toast.makeText(this, "無法開啟考前衝刺中心", Toast.LENGTH_SHORT).show();
        }
    }

    private void openReminderManager() {
        try {
            Intent intent = new Intent(this, ReminderActivity.class);
            startActivity(intent);
        } catch (Throwable e) {
            Toast.makeText(this, "無法開啟自訂提醒介面", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateReminderBadge() {
        if (nativeNavBar == null) return;
        try {
            int pending = ReminderManager.countPendingReminders(this);
            nativeNavBar.setReminderBadgeCount(pending);
        } catch (Throwable ignored) {
        }
    }

    private boolean isNetworkAvailable() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            Network active = cm.getActiveNetwork();
            if (active == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            if (caps == null) return false;
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private void applyNetworkCacheMode(boolean notifyIfOffline) {
        if (webView == null) return;
        try {
            WebSettings settings = webView.getSettings();
            if (isNetworkAvailable()) {
                settings.setCacheMode(WebSettings.LOAD_DEFAULT);
                offlineHintShown = false;
            } else {
                settings.setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
                if (notifyIfOffline && !offlineHintShown) {
                    offlineHintShown = true;
                    Toast.makeText(this, "目前無網路，將優先載入本機快取內容", Toast.LENGTH_SHORT).show();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void showFatalFallbackUi(Throwable error) {
        try {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setBackgroundColor(Color.parseColor("#F8FAFC"));

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            int pad = dp(24);
            box.setPadding(pad, dp(48), pad, dp(48));

            TextView title = new TextView(this);
            title.setText("HYJ 刷題啟動時發生問題");
            title.setTextColor(Color.parseColor("#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setGravity(Gravity.CENTER);
            box.addView(title);

            TextView msg = new TextView(this);
            String errText = error != null
                    ? (error.getClass().getSimpleName() + ": " + error.getMessage())
                    : "未知錯誤";
            msg.setText("若裝置的 Android System WebView 正在更新或未啟用，可能無法開啟內嵌頁面。\n\n詳細資訊：" + errText);
            msg.setTextColor(Color.parseColor("#475569"));
            msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            msg.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            msgLp.topMargin = dp(12);
            msgLp.bottomMargin = dp(20);
            box.addView(msg, msgLp);

            Button openBrowserBtn = createStyledButton("用瀏覽器開啟 HYJ 刷題", "#2563EB", "#FFFFFF");
            openBrowserBtn.setOnClickListener(v -> openExternalUri(Uri.parse(HOME_URL)));
            box.addView(openBrowserBtn);

            scroll.addView(box);
            setContentView(scroll);
        } catch (Throwable ignored) {
        }
    }

    private LinearLayout buildErrorOverlay() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER);
        int pad = dp(24);
        container.setPadding(pad, pad, pad, dp(96));

        errorCard = new LinearLayout(this);
        errorCard.setOrientation(LinearLayout.VERTICAL);
        errorCard.setGravity(Gravity.CENTER);
        errorCard.setPadding(dp(24), dp(30), dp(24), dp(26));
        errorCard.setElevation(dp(4));

        ImageView icon = new ImageView(this);
        try {
            icon.setImageResource(R.drawable.splash_logo);
        } catch (Throwable ignored) {
        }
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(74), dp(74));
        iconParams.bottomMargin = dp(16);
        errorCard.addView(icon, iconParams);

        errorTitleText = new TextView(this);
        errorTitleText.setText("目前無法連線到 HYJ 刷題網站");
        errorTitleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
        errorTitleText.setTypeface(Typeface.DEFAULT_BOLD);
        errorTitleText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.bottomMargin = dp(8);
        errorCard.addView(errorTitleText, titleParams);

        errorDetailText = new TextView(this);
        errorDetailText.setText("請確認手機網路連線後再試一次。");
        errorDetailText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        errorDetailText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        detailParams.bottomMargin = dp(22);
        errorCard.addView(errorDetailText, detailParams);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        Button retryBtn = createStyledButton("重新載入", "#2563EB", "#FFFFFF");
        retryBtn.setOnClickListener(v -> {
            hideErrorOverlay();
            applyNetworkCacheMode(true);
            if (webView != null) {
                if (lastFailedUrl != null && !lastFailedUrl.isEmpty()) {
                    webView.loadUrl(lastFailedUrl);
                } else {
                    webView.reload();
                }
            }
        });
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        retryParams.rightMargin = dp(10);
        btnRow.addView(retryBtn, retryParams);

        errorHomeBtn = createStyledButton("回到首頁", "#F1F5F9", "#334155");
        errorHomeBtn.setOnClickListener(v -> {
            hideErrorOverlay();
            applyNetworkCacheMode(true);
            if (webView != null) {
                webView.loadUrl(HOME_URL);
            }
        });
        btnRow.addView(errorHomeBtn);

        errorCard.addView(btnRow);
        container.addView(errorCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        errorOverlay = container;
        applyErrorOverlayTheme();
        return container;
    }

    private void applyErrorOverlayTheme() {
        if (errorOverlay == null) return;
        errorOverlay.setBackgroundColor(Color.parseColor(darkModeEnabled ? "#0B0F1A" : "#EEF2F7"));
        if (errorCard != null) {
            GradientDrawable cBg = new GradientDrawable();
            cBg.setColor(Color.parseColor(darkModeEnabled ? "#131B2E" : "#FFFFFF"));
            cBg.setCornerRadius(dp(22));
            cBg.setStroke(dp(1), Color.parseColor(darkModeEnabled ? "#26334D" : "#E2E8F0"));
            errorCard.setBackground(cBg);
        }
        if (errorTitleText != null) {
            errorTitleText.setTextColor(Color.parseColor(darkModeEnabled ? "#F1F5F9" : "#0F172A"));
        }
        if (errorDetailText != null) {
            errorDetailText.setTextColor(Color.parseColor(darkModeEnabled ? "#94A3B8" : "#64748B"));
        }
        if (errorHomeBtn != null) {
            errorHomeBtn.setTextColor(Color.parseColor(darkModeEnabled ? "#E2E8F0" : "#334155"));
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.parseColor(darkModeEnabled ? "#1E293B" : "#F1F5F9"));
            hBg.setCornerRadius(dp(999));
            if (darkModeEnabled) {
                hBg.setStroke(dp(1), Color.parseColor("#334155"));
            }
            errorHomeBtn.setBackground(hBg);
        }
    }

    private Button createStyledButton(String label, String bgHex, String textHex) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(Color.parseColor(textHex));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setPadding(dp(20), dp(10), dp(20), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(999));
        btn.setBackground(bg);
        btn.setStateListAnimator(null);
        return btn;
    }

    private void setupInsets() {
        if (Build.VERSION.SDK_INT >= 30) {
            Api30Helper.attachRootInsets(rootLayout, topInsetSpacer, bottomInsetSpacer, contentFrame, imeVisible -> {
                if (nativeNavBar == null) return;
                if (imeVisible) {
                    nativeNavBar.setVisibility(View.GONE);
                } else if (customView == null && splashDismissed
                        && (scratchpadOverlay == null || scratchpadOverlay.getVisibility() != View.VISIBLE)) {
                    nativeNavBar.setVisibility(View.VISIBLE);
                }
            });
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView target, boolean isPopup) {
        WebSettings settings = target.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccess(false);
        settings.setGeolocationEnabled(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(!isPopup);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        try {
            String defaultUa = settings.getUserAgentString();
            if (defaultUa != null) {
                String cleanUa = defaultUa
                        .replace("; wv)", ")")
                        .replace("Version/4.0 ", "");
                settings.setUserAgentString(cleanUa);
            }
        } catch (Throwable ignored) {
        }

        try {
            CookieManager cookieManager = CookieManager.getInstance();
            cookieManager.setAcceptCookie(true);
            cookieManager.setAcceptThirdPartyCookies(target, true);
        } catch (Throwable ignored) {
        }

        if (!isPopup) {
            try {
                RefreshScrollBridge bridge = new RefreshScrollBridge();
                target.addJavascriptInterface(bridge, "HYJRefreshBridge");
                target.addJavascriptInterface(bridge, "HYJAppBridge");
            } catch (Throwable ignored) {
            }
        }
    }

    private boolean isCurrentWebViewInternal() {
        try {
            String url = webView != null ? webView.getUrl() : null;
            if (url == null || url.isEmpty()) return false;
            Uri uri = Uri.parse(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && isInternalHost(uri.getHost());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private final class RefreshScrollBridge {
        @JavascriptInterface
        public void setInnerScrolled(boolean scrolled) {
            innerContainerScrolled = scrolled;
        }

        @JavascriptInterface
        public void checkForUpdate() {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                UpdateChecker.checkForUpdate(MainActivity.this, true, hasUpdate -> {
                    if (nativeNavBar != null) {
                        nativeNavBar.setUpdateAvailableDot(hasUpdate);
                    }
                });
            });
        }

        @JavascriptInterface
        public void openReminders() {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                openReminderManager();
            });
        }

        @JavascriptInterface
        public void openCountdowns() {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                openStudyHub(StudyHubActivity.TAB_COUNTDOWN);
            });
        }

        private long lastQuizAnswerBridgeMs = 0L;

        @JavascriptInterface
        public void onQuizAnswer(boolean correct) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                long nowMs = android.os.SystemClock.elapsedRealtime();
                if (nowMs - lastQuizAnswerBridgeMs < 300L) return;
                lastQuizAnswerBridgeMs = nowMs;
                if (floatingPetOverlay != null && floatingPetOverlay.getVisibility() == View.VISIBLE) {
                    floatingPetOverlay.onQuizAnswered(correct);
                } else {
                    int lvBefore = EEPetManager.getState(MainActivity.this).level;
                    EEPetManager.QuizRewardResult res = EEPetManager.rewardQuizAnswer(MainActivity.this, correct);
                    FunArcadeManager.BossAttackResult bossHit =
                            FunArcadeManager.onQuizAnswerForArcade(MainActivity.this, correct, res.comboCount);
                    int lvAfter = EEPetManager.getState(MainActivity.this).level;
                    boolean anyLevelUp = res.leveledUp || lvAfter > lvBefore;
                    if (anyLevelUp || (bossHit != null && bossHit.defeated)) {
                        SoundFxManager.playLevelUp(MainActivity.this);
                    } else if (correct) {
                        SoundFxManager.playQuizCorrect(MainActivity.this, res.comboCount);
                    } else {
                        SoundFxManager.playQuizWrong(MainActivity.this);
                    }
                    if (bossHit != null && bossHit.defeated) {
                        Toast.makeText(MainActivity.this,
                                anyLevelUp ? ("🎉 進化 Lv." + lvAfter + "！" + bossHit.summaryText) : bossHit.summaryText,
                                Toast.LENGTH_LONG).show();
                    } else if (anyLevelUp || (res.newlyUnlockedBadgeLabel != null && !res.newlyUnlockedBadgeLabel.isEmpty())) {
                        Toast.makeText(MainActivity.this, res.message, Toast.LENGTH_LONG).show();
                    }
                }
                HYJHomeWidgetProvider.requestUpdate(MainActivity.this);
                CloudSyncManager.scheduleAutoUpload(MainActivity.this);
            });
        }

        @JavascriptInterface
        public void setAdminAccountState(boolean isAdmin, String adminLabel) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                EEPetManager.setAdminSession(MainActivity.this, isAdmin, adminLabel);
            });
        }

        @JavascriptInterface
        public void setSyncCredentials(String apiUrl, String token) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                BroadcastNoticeManager.saveSyncCredentials(MainActivity.this, apiUrl, token);
                CloudSyncManager.triggerAutoReconcile(MainActivity.this);
            });
        }

        @JavascriptInterface
        public void setOwnerJwt(String ownerJwt) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                BroadcastNoticeManager.saveOwnerJwt(MainActivity.this, ownerJwt);
            });
        }

        @JavascriptInterface
        public void setAccountIdentity(String accountId, String accountLabel) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                BackupRestoreManager.setActiveAccountIdentity(MainActivity.this, accountId, accountLabel);
                CloudSyncManager.triggerAutoReconcile(MainActivity.this);
            });
        }

        @JavascriptInterface
        public void showBroadcastNotification(String noticeId, String title, String message,
                                              String targetType, long createdAt) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                // Posts phone status-bar notification if not yet alerted (hyj-sync.js ALSO always shows
                // the mandatory "✓ 我收到了 / 我了解了" confirmation modal inside the WebView!).
                BroadcastNoticeManager.showNotificationIfNew(
                        MainActivity.this, noticeId, title, message, targetType, false);
            });
        }

        @JavascriptInterface
        public void onBroadcastConfirmed(String noticeId) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                BroadcastNoticeManager.onNoticeConfirmedLocally(MainActivity.this, noticeId);
            });
        }

        @JavascriptInterface
        public boolean isBroadcastConfirmed(String noticeId) {
            return BroadcastNoticeManager.isConfirmedLocally(MainActivity.this, noticeId);
        }

        @JavascriptInterface
        public void triggerBroadcastPushWakeup(String payloadJson) {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                String currentUrl = webView != null ? webView.getUrl() : null;
                if (!isAdminUrl(currentUrl)) return;
                BroadcastNoticeManager.publishPushWakeupAsync(payloadJson);
            });
        }

        @JavascriptInterface
        public void openWorldBoss() {
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || !isCurrentWebViewInternal()) return;
                OnlineArcadeSheets.showWorldBossSheet(MainActivity.this, darkModeEnabled, () -> {
                    if (floatingPetOverlay != null) {
                        floatingPetOverlay.refreshFromStore(darkModeEnabled);
                    }
                });
            });
        }
    }

    private void syncAdminStateFromWebView() {
        try {
            if (webView != null && isCurrentWebViewInternal()) {
                webView.evaluateJavascript("if(window.__hyjSyncAdmin)window.__hyjSyncAdmin();", null);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Transforms ptuucd.github.io pages inside the App into a sleek mobile-first experience:
     * - Curved deep-space gradient hero header with EE brand badge & frosted subtitle box
     * - Compact single-row horizontal scrollable frosted pill actions (eliminating multi-row button walls)
     * - Single-row horizontal category strip with electric gradient active pill
     * - Elevated 20px rounded cards with warm amber top bar for pinned posts and pill CTAs
     */
    private void injectAppExperience(WebView view, String url) {
        if (view == null || url == null) return;
        try {
            Uri uri = Uri.parse(url);
            if (!isInternalHost(uri.getHost())) return;
            boolean onHome = isHomeUrl(url);
            boolean onPortal = isPortalPath(url);

            StringBuilder css = new StringBuilder();
            // Shared mobile polish across ALL ptuucd.github.io pages (portal + quiz sub-pages)
            css.append("html,body{overscroll-behavior-y:none;-webkit-tap-highlight-color:rgba(37,99,235,0.12);scroll-behavior:smooth;}")
               .append("body{padding-bottom:96px !important;}")
               .append("body.hyj-has-dock{padding-bottom:148px !important;}")
               .append(".hyj-sync-dock{bottom:84px !important;right:12px !important;}")
               .append(".hyj-sync-toast{bottom:138px !important;right:12px !important;}")
               .append(".hyj-auth-backdrop,.hyj-notice-backdrop,.modal-backdrop{padding:16px 14px 92px !important;box-sizing:border-box !important;}")
               .append(".hyj-auth-card,.modal-box{max-height:calc(100vh - 112px) !important;overflow-y:auto !important;}")
               .append("button,.btn,.cat-btn,.header-btn,.bookmark-btn{-webkit-user-select:none;user-select:none;}");

            // Portal homepage ONLY — never hijack quiz sub-page headers (.app-header) or semantic .btn variants!
            if (onHome) {
                css.append("html,body{background:#EEF2F7 !important;}")
                   .append("button,.btn,.cat-btn,.header-btn,.bookmark-btn{transition:transform 0.14s cubic-bezier(.2,.8,.2,1),opacity 0.14s ease,box-shadow 0.18s ease !important;}")
                   .append("button:active,.btn:active,.cat-btn:active,.header-btn:active,.post-card:active{transform:scale(0.975) !important;}")
                   .append("header{position:relative !important;overflow:hidden !important;background:linear-gradient(155deg,#090F24 0%,#132557 58%,#1E3A8A 100%) !important;border-radius:0 0 26px 26px !important;padding:18px 18px 6px !important;box-shadow:0 12px 30px rgba(9,15,36,0.22) !important;}")
                   .append("header::before{content:'';position:absolute;top:-54px;right:-36px;width:190px;height:190px;border-radius:50%;background:radial-gradient(circle,rgba(56,189,248,0.22) 0%,rgba(250,204,21,0.08) 45%,transparent 72%);pointer-events:none;}")
                   .append(".header-inner{display:block !important;position:relative;z-index:1;overflow:visible !important;}")
                   .append(".header-inner>div:first-child{width:100% !important;}")
                   .append("#site-title{display:flex !important;align-items:center !important;gap:10px !important;font-size:21px !important;font-weight:700 !important;letter-spacing:0.06em !important;color:#F1F5F9 !important;}")
                   .append("#site-title::before{content:'⚡ EE';display:inline-flex;align-items:center;justify-content:center;padding:4px 10px;border-radius:10px;background:rgba(11,19,43,0.72);border:1px solid rgba(250,204,21,0.58);color:#F8FAFC;font-size:12px;font-weight:800;letter-spacing:0.06em;box-shadow:0 2px 10px rgba(0,0,0,0.28),inset 0 1px 0 rgba(255,255,255,0.14);}")
                   .append("header p,#site-subtitle{margin:10px 0 0 !important;padding:10px 13px !important;background:rgba(255,255,255,0.07) !important;border:1px solid rgba(255,255,255,0.12) !important;border-radius:13px !important;color:#CBD5E1 !important;font-size:12.5px !important;line-height:1.55 !important;backdrop-filter:blur(8px);}")
                   .append(".header-actions{display:flex !important;flex-wrap:nowrap !important;overflow-x:auto !important;-webkit-overflow-scrolling:touch;gap:8px !important;width:calc(100% + 36px) !important;margin:10px -18px 0 !important;padding:6px 28px 16px 18px !important;scrollbar-width:none;-webkit-mask-image:linear-gradient(to right,#000 0%,#000 88%,transparent 100%);mask-image:linear-gradient(to right,#000 0%,#000 88%,transparent 100%);}")
                   .append(".header-actions::-webkit-scrollbar{display:none;}")
                   .append(".header-btn{border-radius:999px !important;padding:8px 14px !important;font-size:13px !important;font-weight:600 !important;white-space:nowrap !important;flex-shrink:0 !important;background:rgba(255,255,255,0.11) !important;border:1px solid rgba(255,255,255,0.18) !important;color:#F8FAFC !important;backdrop-filter:blur(8px);box-shadow:none !important;}")
                   .append(".header-btn-user{background:linear-gradient(135deg,#2563EB,#4F46E5) !important;border-color:rgba(147,197,253,0.42) !important;box-shadow:0 2px 8px rgba(37,99,235,0.28) !important;}")
                   .append(".header-btn-admin{background:linear-gradient(135deg,#0D9488,#0F766E) !important;border-color:rgba(94,234,212,0.38) !important;}")
                   .append(".header-btn-space{background:linear-gradient(135deg,#7C3AED,#6D28D9) !important;border-color:rgba(196,181,253,0.38) !important;}")
                   .append(".container{margin:14px auto 28px !important;padding:0 15px !important;}")
                   .append(".category-bar{display:flex !important;flex-wrap:nowrap !important;overflow-x:auto !important;-webkit-overflow-scrolling:touch;gap:8px !important;width:calc(100% + 30px) !important;margin:0 -15px 12px !important;padding:6px 24px 14px 15px !important;scrollbar-width:none;-webkit-mask-image:linear-gradient(to right,#000 0%,#000 90%,transparent 100%);mask-image:linear-gradient(to right,#000 0%,#000 90%,transparent 100%);}")
                   .append(".category-bar::-webkit-scrollbar{display:none;}")
                   .append(".cat-btn{white-space:nowrap !important;flex-shrink:0 !important;border-radius:999px !important;padding:8px 14px !important;font-size:13px !important;font-weight:600 !important;border:1px solid #E2E8F0 !important;box-shadow:0 2px 6px rgba(15,23,42,0.04) !important;}")
                   .append(".cat-btn.active{background:linear-gradient(135deg,#2563EB,#4F46E5) !important;border-color:transparent !important;color:#FFF !important;box-shadow:0 3px 10px rgba(37,99,235,0.28) !important;}")
                   .append(".post-grid{gap:16px !important;}")
                   .append(".post-card,.portal-lb-card,.timeline-item{border-radius:20px !important;border:1px solid rgba(226,232,240,0.95) !important;box-shadow:0 8px 24px rgba(15,23,42,0.06),0 1px 3px rgba(15,23,42,0.03) !important;}")
                   .append(".post-card.is-pinned{border-color:rgba(226,232,240,0.95) !important;border-top:3.5px solid #F59E0B !important;box-shadow:0 10px 26px rgba(245,158,11,0.10),0 2px 6px rgba(15,23,42,0.04) !important;}")
                   .append(".post-body{padding:18px 18px 16px !important;}")
                   .append(".post-title{font-size:17.5px !important;font-weight:800 !important;letter-spacing:-0.01em !important;}")
                   .append(".post-footer{padding-top:12px !important;border-top:1px solid #F1F5F9 !important;}")
                   .append(".read-hint{display:inline-flex !important;align-items:center !important;background:#EFF6FF !important;color:#1D4ED8 !important;padding:6px 13px !important;border-radius:999px !important;font-size:12.5px !important;font-weight:700 !important;}")
                   .append(".btn{background:linear-gradient(135deg,#2563EB,#4F46E5) !important;border-radius:11px !important;padding:8px 16px !important;font-weight:600 !important;box-shadow:0 4px 12px rgba(37,99,235,0.24) !important;}")
                   .append(".quiz-progress-box{border-radius:12px !important;background:#F8FAFC !important;border:1px solid #E2E8F0 !important;}")
                   .append(".quiz-progress-fill{background:linear-gradient(90deg,#2563EB,#6366F1) !important;}")
                   .append(".modal{border-radius:22px !important;max-height:calc(100vh - 112px) !important;box-shadow:0 24px 48px rgba(15,23,42,0.28) !important;}")
                   .append(".modal-backdrop{padding:16px 14px 92px !important;backdrop-filter:blur(4px);-webkit-backdrop-filter:blur(4px);}");
            } else if (isSpaceUrl(url) || isAdminUrl(url)) {
                css.append(".modal-backdrop,.mini-modal-backdrop{padding:16px 14px 92px !important;}")
                   .append(".modal,.mini-modal{max-height:calc(100vh - 112px) !important;}");
            }

            // Live admin session, logged-in account identity & GAS credential detector
            String adminSyncJs =
                    "window.__hyjSyncAdmin=function(){"
                    + "try{"
                    + "var isAdm=false,lbl='',syncToken='',syncUrl='',acctId='',acctLbl='';"
                    + "if(window.HYJ_SYNC&&window.HYJ_SYNC.getUser){"
                    + "var u=window.HYJ_SYNC.getUser();"
                    + "var tk=window.HYJ_SYNC.getToken?window.HYJ_SYNC.getToken():'';"
                    + "if(tk)syncToken=String(tk);"
                    + "if(u&&tk){"
                    + "acctId=String(u.userId||u.email||'').trim();"
                    + "acctLbl=String(u.nickname||u.email||u.userId||'').trim();"
                    + "var r=u.role?String(u.role).toLowerCase():'';"
                    + "if(r==='owner'){"
                    + "isAdm=true;lbl=u.nickname||u.email||'總管理員';}}}"
                    + "var raw=localStorage.getItem('hyj_user_session_v1');"
                    + "if(raw){var s=JSON.parse(raw);"
                    + "if(s&&s.token&&(!s.expiresAt||Date.now()<=Number(s.expiresAt))){"
                    + "if(!syncToken)syncToken=String(s.token);"
                    + "if(s.user){"
                    + "if(!acctId)acctId=String(s.user.userId||s.user.email||'').trim();"
                    + "if(!acctLbl)acctLbl=String(s.user.nickname||s.user.email||s.user.userId||'').trim();"
                    + "if(!isAdm){var sr=s.user.role?String(s.user.role).toLowerCase():'';"
                    + "if(sr==='owner'){isAdm=true;lbl=s.user.nickname||s.user.email||'總管理員';}}}}}"
                    + "var epRaw=localStorage.getItem('hyj_sync_endpoint_v1');"
                    + "if(epRaw){try{var ep=JSON.parse(epRaw);if(ep&&ep.userSyncApiUrl)syncUrl=String(ep.userSyncApiUrl);}catch(_){}}"
                    + "var ownerJwt='';"
                    + "if(sessionStorage.getItem('hyj_admin_logged_out')!=='1'){"
                    + "var oj=sessionStorage.getItem('hyj_owner_jwt');"
                    + "if(oj)ownerJwt=String(oj).trim();"
                    + "if(!isAdm&&(ownerJwt||sessionStorage.getItem('gh_unlocked_token'))){"
                    + "isAdm=true;lbl='總管理員';}}"
                    + "if(window.HYJAppBridge&&window.HYJAppBridge.setAdminAccountState){"
                    + "window.HYJAppBridge.setAdminAccountState(!!isAdm,String(lbl||''));}"
                    + "if(window.HYJAppBridge&&window.HYJAppBridge.setOwnerJwt){"
                    + "window.HYJAppBridge.setOwnerJwt(String(ownerJwt||''));}"
                    + "if(window.HYJAppBridge&&window.HYJAppBridge.setAccountIdentity){"
                    + "window.HYJAppBridge.setAccountIdentity(String(acctId||''),String(acctLbl||''));}"
                    + "if(window.HYJAppBridge&&window.HYJAppBridge.setSyncCredentials){"
                    + "window.HYJAppBridge.setSyncCredentials(String(syncUrl||''),String(syncToken||''));}"
                    + "}catch(_){}};"
                    + "window.__hyjSyncAdmin();"
                    + "if(!window.__hyjAdminHooked){window.__hyjAdminHooked=true;"
                    + "if(window.HYJ_SYNC&&window.HYJ_SYNC.onChange){window.HYJ_SYNC.onChange(window.__hyjSyncAdmin);}"
                    + "window.addEventListener('storage',window.__hyjSyncAdmin);"
                    + "setTimeout(window.__hyjSyncAdmin,700);"
                    + "setTimeout(window.__hyjSyncAdmin,2000);}";

            boolean isAdminSessionNow = EEPetManager.isAdminSession(this);
            String quizPetHookJs = onPortal ? ""
                    : ("if(!window.__hyjQuizPetBound){window.__hyjQuizPetBound=true;"
                    + "document.addEventListener('click',function(e){"
                    + "try{"
                    + "var btn=e.target&&e.target.closest?e.target.closest('.option-btn,.opt-btn'):null;"
                    + "if(!btn||btn.disabled||btn.classList.contains('correct')||btn.classList.contains('wrong'))return;"
                    + "setTimeout(function(){"
                    + "try{"
                    + "var isWrong=btn.classList.contains('wrong');"
                    + "var isRight=btn.classList.contains('correct')&&!isWrong;"
                    + "if(!isRight&&!isWrong){"
                    + "var fb=document.querySelector('.feedback-banner.ok,.feedback.ok,.feedback-box.ok');"
                    + "var fe=document.querySelector('.feedback-banner.err,.feedback.err,.feedback-box.err');"
                    + "if(fb&&fb.offsetParent!==null)isRight=true;"
                    + "else if(fe&&fe.offsetParent!==null)isWrong=true;"
                    + "}"
                    + "if((isRight||isWrong)&&window.HYJAppBridge&&window.HYJAppBridge.onQuizAnswer){"
                    + "var wb=document.getElementById('hyj-score-warn-banner');if(wb)wb.remove();"
                    + "window.HYJAppBridge.onQuizAnswer(!!isRight);"
                    + "}"
                    + "}catch(_){}"
                    + "},95);"
                    + "}catch(_){}"
                    + "},true);}"
                    + "if(!window.__hyjScoreChecked){window.__hyjScoreChecked=true;"
                    + "setTimeout(function(){"
                    + "try{"
                    + "if(!document.body)return;"
                    + "var ttl=String(document.title||'').toLowerCase();"
                    + "if(ttl.indexOf('404')>=0||ttl.indexOf('page not found')>=0)return;"
                    + "var parts=[];"
                    + "var inlineNodes=document.querySelectorAll('style,script:not([src])');"
                    + "for(var i=0;i<inlineNodes.length;i++){parts.push(inlineNodes[i].textContent||'');}"
                    + "try{"
                    + "var sheets=document.styleSheets||[];"
                    + "for(var si=0;si<sheets.length;si++){"
                    + "try{var rules=sheets[si].cssRules||[];for(var ri=0;ri<rules.length&&ri<600;ri++){parts.push(rules[ri].cssText||'');}}catch(_){}"
                    + "}"
                    + "}catch(_){}"
                    + "var hasDomOpt=!!document.querySelector('.option-btn,.opt-btn');"
                    + "var hasDomFb=!!document.querySelector('.feedback-banner,.feedback-box');"
                    + "function evalCompat(allTxt){"
                    + "if(/HYJAppBridge\\s*(?:\\?\\.|\\.)\\s*onQuizAnswer/.test(allTxt))return{ok:true,reason:''};"
                    + "var hOpt=hasDomOpt||/option-btn|opt-btn/.test(allTxt);"
                    + "var hOut=hasDomFb||/[\\'\"\\.\\s](correct|wrong)(?:[\\'\"\\.\\s\\):,{;]|$)|classList\\.(add|toggle)\\(\\s*[\\'\"](correct|wrong)[\\'\"]|feedback-banner|feedback-box/.test(allTxt);"
                    + "if(hOpt&&hOut)return{ok:true,reason:''};"
                    + "var miss=[];"
                    + "if(!hOpt)miss.push('缺少 .option-btn/.opt-btn 選項樣式');"
                    + "if(!hOut)miss.push('缺少 .correct/.wrong 或 .feedback-banner 判分樣式');"
                    + "return{ok:false,reason:miss.join('、')+'（且未呼叫 HYJAppBridge.onQuizAnswer）'};"
                    + "}"
                    + "function showWarn(reason){"
                    + "if(document.getElementById('hyj-score-warn-banner'))return;"
                    + "var dk=" + (darkModeEnabled ? "true" : "false") + ";"
                    + "var isAdm=" + (isAdminSessionNow ? "true" : "false") + ";"
                    + "var b=document.createElement('div');"
                    + "b.id='hyj-score-warn-banner';"
                    + "b.style.cssText='position:sticky;top:0;z-index:99998;display:flex;align-items:flex-start;gap:10px;padding:11px 14px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;font-size:13px;line-height:1.45;border-bottom:1.5px solid '+(dk?'rgba(248,113,113,0.48);background:#2C1418;color:#FECACA;':'#FCA5A5;background:#FEF2F2;color:#991B1B;')+'box-shadow:0 4px 12px rgba(0,0,0,0.12);';"
                    + "var txtWrap=document.createElement('div');"
                    + "txtWrap.style.cssText='flex:1;min-width:0;';"
                    + "var mainLine=document.createElement('div');"
                    + "mainLine.style.cssText='font-weight:700;';"
                    + "mainLine.textContent='⚠️ 系統偵測此題庫目前無法自動加分，請管理員更改題庫格式';"
                    + "txtWrap.appendChild(mainLine);"
                    + "if(isAdm&&reason){"
                    + "var subLine=document.createElement('div');"
                    + "subLine.style.cssText='margin-top:3px;font-size:11.5px;opacity:0.88;';"
                    + "subLine.textContent='偵測詳情：'+reason;"
                    + "txtWrap.appendChild(subLine);}"
                    + "var xBtn=document.createElement('button');"
                    + "xBtn.type='button';xBtn.textContent='✕';"
                    + "xBtn.setAttribute('aria-label','關閉提醒');"
                    + "xBtn.style.cssText='flex-shrink:0;border:none;border-radius:999px;width:26px;height:26px;line-height:26px;text-align:center;font-size:13px;font-weight:700;cursor:pointer;background:'+(dk?'rgba(255,255,255,0.12);color:#FECACA;':'rgba(153,27,27,0.10);color:#991B1B;');"
                    + "xBtn.addEventListener('click',function(){b.remove();});"
                    + "b.appendChild(txtWrap);b.appendChild(xBtn);"
                    + "document.body.insertBefore(b,document.body.firstChild);"
                    + "}"
                    + "var baseText=parts.join('\\n');"
                    + "var r0=evalCompat(baseText);"
                    + "if(r0.ok)return;"
                    + "var extUrls=[];"
                    + "var scs=document.querySelectorAll('script[src]');"
                    + "for(var k=0;k<scs.length&&extUrls.length<2;k++){"
                    + "try{"
                    + "var u=new URL(scs[k].getAttribute('src'),location.href);"
                    + "if(u.origin===location.origin&&!/sync-client|markdown/i.test(u.pathname)){extUrls.push(u.href);}"
                    + "}catch(_){}"
                    + "}"
                    + "if(!extUrls.length){showWarn(r0.reason);return;}"
                    + "Promise.all(extUrls.map(function(u){return fetch(u,{cache:'force-cache'}).then(function(rs){return rs.ok?rs.text():'';}).catch(function(){return '';});}))"
                    + ".then(function(txts){"
                    + "var r1=evalCompat(baseText+'\\n'+txts.join('\\n'));"
                    + "if(!r1.ok)showWarn(r1.reason);"
                    + "}).catch(function(){showWarn(r0.reason);});"
                    + "}catch(_){}"
                    + "},700);}");

            String escapedCss = css.toString().replace("\\", "\\\\").replace("'", "\\'");
            String js = "(function(){"
                    + "var p=document.head||document.documentElement;"
                    + "if(!p)return;"
                    + "var st=document.getElementById('hyj-app-polish-css');"
                    + "if(!st){st=document.createElement('style');st.id='hyj-app-polish-css';}"
                    + "st.textContent='" + escapedCss + "';"
                    + "var dk=document.getElementById('hyj-app-dark-css');"
                    + "if(dk&&dk.parentNode===p){p.insertBefore(st,dk);}"
                    + "else if(st.parentNode!==p){p.appendChild(st);}"
                    + "if(!window.__hyjPtrBound){window.__hyjPtrBound=true;"
                    + "window.addEventListener('touchstart',function(e){"
                    + "try{"
                    + "var s=false,el=e.target;"
                    + "while(el&&el!==document.body&&el!==document.documentElement){"
                    + "if(el.scrollTop>0||el.isContentEditable){s=true;break;}"
                    + "el=el.parentElement;}"
                    + "if(window.HYJRefreshBridge)window.HYJRefreshBridge.setInnerScrolled(s);"
                    + "}catch(_){}"
                    + "},{passive:true,capture:true});}"
                    + adminSyncJs
                    + quizPetHookJs
                    + "})();";

            view.evaluateJavascript(js, null);
            injectDarkModeCss(view, url);
            injectHomeCountdownWidget(view, url);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Renders the active Exam Countdown banner right at the top of the portal homepage
     * (synced live from StudyHubStore, styled for Light/Dark mode + urgency glow for <=3 days).
     */
    private void injectHomeCountdownWidget(WebView view, String url) {
        if (view == null || url == null) return;
        try {
            Uri uri = Uri.parse(url);
            if (!isInternalHost(uri.getHost()) || !isHomeUrl(url)) return;

            List<StudyHubStore.CountdownItem> upcoming = StudyHubStore.getUpcomingCountdowns(this);
            Calendar today = Calendar.getInstance();
            JSONArray arr = new JSONArray();
            int limit = Math.min(upcoming.size(), 5);
            for (int i = 0; i < limit; i++) {
                StudyHubStore.CountdownItem c = upcoming.get(i);
                JSONObject o = new JSONObject();
                o.put("title", c.title != null ? DiscordMarkdown.strip(c.title) : "");
                o.put("motto", c.motto != null ? DiscordMarkdown.strip(c.motto.trim()).replace('\n', ' ') : "");
                o.put("date", c.formatDate());
                o.put("days", c.daysRemainingFrom(today));
                o.put("alertOn", c.alertEnabled);
                o.put("alertTime", c.formatAlertTime());
                arr.put(o);
            }

            String jsonLiteral = JSONObject.quote(arr.toString())
                    .replace("\u2028", "\\u2028")
                    .replace("\u2029", "\\u2029");
            boolean dark = darkModeEnabled;

            String js = "(function(){"
                    + "try{"
                    + "var old=document.getElementById('hyj-home-countdown');"
                    + "if(old)old.remove();"
                    + "var list=JSON.parse(" + jsonLiteral + ");"
                    + "if(!list||!list.length)return;"
                    + "var host=document.querySelector('.container')||document.querySelector('main')||document.body;"
                    + "if(!host)return;"
                    + "var dark=" + (dark ? "true" : "false") + ";"
                    + "var p=list[0];"
                    + "var d=p.days;"
                    + "var urgent=d<=1;"
                    + "var soon=d>1&&d<=3;"
                    + "var card=document.createElement('div');"
                    + "card.id='hyj-home-countdown';"
                    + "card.style.cssText='margin:0 0 14px 0;padding:14px 16px;border-radius:20px;cursor:pointer;position:relative;overflow:hidden;transition:transform 0.14s ease;'+"
                    + "(urgent?(dark?'background:linear-gradient(135deg,#2E1519 0%,#3B1B14 100%);border:1.5px solid rgba(248,113,113,0.52);box-shadow:0 10px 24px rgba(220,38,38,0.22);':'background:linear-gradient(135deg,#FFF1F2 0%,#FFF7ED 100%);border:1.5px solid #FDA4AF;box-shadow:0 8px 20px rgba(225,29,72,0.12);')"
                    + ":soon?(dark?'background:linear-gradient(135deg,#261E12 0%,#1E243B 100%);border:1.5px solid rgba(251,191,36,0.48);box-shadow:0 10px 24px rgba(245,158,11,0.16);':'background:linear-gradient(135deg,#FFFBEB 0%,#FEF3C7 100%);border:1.5px solid #FCD34D;box-shadow:0 8px 20px rgba(217,119,6,0.11);')"
                    + ":(dark?'background:linear-gradient(135deg,#131D36 0%,#1B2B52 100%);border:1px solid rgba(96,165,250,0.34);box-shadow:0 10px 24px rgba(0,0,0,0.36);':'background:linear-gradient(135deg,#FFFFFF 0%,#EFF6FF 100%);border:1px solid #BFDBFE;box-shadow:0 8px 22px rgba(37,99,235,0.09);'));"
                    + "card.addEventListener('click',function(){if(window.HYJAppBridge&&window.HYJAppBridge.openCountdowns)window.HYJAppBridge.openCountdowns();});"
                    // Main flex row
                    + "var row=document.createElement('div');"
                    + "row.style.cssText='display:flex;align-items:center;gap:12px;';"
                    + "var left=document.createElement('div');"
                    + "left.style.cssText='flex:1;min-width:0;';"
                    // Pill row
                    + "var pills=document.createElement('div');"
                    + "pills.style.cssText='display:flex;align-items:center;flex-wrap:wrap;gap:6px;margin-bottom:6px;';"
                    + "var tag=document.createElement('span');"
                    + "tag.textContent=d===0?'🔥 今天考試！':(d===1?'🚨 明天考！':(soon?'🔥 最後衝刺':'⏳ 段考倒數'));"
                    + "tag.style.cssText='display:inline-flex;align-items:center;padding:2px 9px;border-radius:999px;font-size:11px;font-weight:800;'+"
                    + "(urgent?'background:#DC2626;color:#FFFFFF;':(soon?'background:#D97706;color:#FFFFFF;':(dark?'background:rgba(59,130,246,0.28);color:#93C5FD;':'background:#DBEAFE;color:#1D4ED8;')));"
                    + "pills.appendChild(tag);"
                    + "var bell=document.createElement('span');"
                    + "bell.textContent=p.alertOn?('🔔 考前提醒 '+p.alertTime):'🔕 提醒已關';"
                    + "bell.style.cssText='font-size:11px;font-weight:600;color:'+(dark?'#94A3B8':'#64748B')+';';"
                    + "pills.appendChild(bell);"
                    + "left.appendChild(pills);"
                    // Title
                    + "var ttl=document.createElement('div');"
                    + "ttl.textContent=p.title;"
                    + "ttl.style.cssText='font-size:17px;font-weight:800;line-height:1.25;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;color:'+(dark?'#F8FAFC':'#0F172A')+';';"
                    + "left.appendChild(ttl);"
                    // Meta line
                    + "var meta=document.createElement('div');"
                    + "meta.textContent='📅 '+p.date+(p.motto?'  •  '+p.motto:'');"
                    + "meta.style.cssText='margin-top:4px;font-size:12px;line-height:1.35;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;color:'+(dark?'#CBD5E1':'#475569')+';';"
                    + "left.appendChild(meta);"
                    + "row.appendChild(left);"
                    // Big days badge on right
                    + "var box=document.createElement('div');"
                    + "box.style.cssText='flex-shrink:0;min-width:74px;padding:8px 12px;border-radius:15px;text-align:center;'+"
                    + "(urgent?(dark?'background:rgba(220,38,38,0.22);border:1px solid rgba(248,113,113,0.45);':'background:#FFFFFF;border:1px solid #FCA5A5;')"
                    + ":soon?(dark?'background:rgba(245,158,11,0.18);border:1px solid rgba(251,191,36,0.42);':'background:#FFFFFF;border:1px solid #FCD34D;')"
                    + ":(dark?'background:rgba(15,23,42,0.72);border:1px solid rgba(96,165,250,0.34);':'background:#FFFFFF;border:1px solid #BFDBFE;'));"
                    + "var num=document.createElement('div');"
                    + "num.textContent=d===0?'🔥':String(d);"
                    + "num.style.cssText='font-size:26px;font-weight:900;line-height:1.05;color:'+(urgent?(dark?'#FCA5A5':'#DC2626'):(soon?(dark?'#FCD34D':'#D97706'):(dark?'#93C5FD':'#2563EB')))+';';"
                    + "var unit=document.createElement('div');"
                    + "unit.textContent=d===0?'就是今天':'天後登場';"
                    + "unit.style.cssText='margin-top:2px;font-size:10.5px;font-weight:700;color:'+(dark?'#94A3B8':'#64748B')+';';"
                    + "box.appendChild(num);box.appendChild(unit);"
                    + "row.appendChild(box);"
                    + "card.appendChild(row);"
                    // Secondary upcoming countdowns strip if 2+ exams
                    + "if(list.length>1){"
                    + "var more=document.createElement('div');"
                    + "more.style.cssText='display:flex;gap:6px;overflow-x:auto;margin-top:10px;padding-top:9px;border-top:1px solid '+(dark?'rgba(255,255,255,0.09)':'rgba(15,23,42,0.08)')+';scrollbar-width:none;';"
                    + "for(var i=1;i<list.length;i++){"
                    + "var it=list[i];var chip=document.createElement('span');"
                    + "chip.textContent=(it.days===0?'🔥 ':'⏳ ')+it.title+' · '+(it.days===0?'今天':'剩 '+it.days+' 天');"
                    + "chip.style.cssText='flex-shrink:0;padding:4px 10px;border-radius:999px;font-size:11.5px;font-weight:700;background:'+(dark?'rgba(255,255,255,0.08)':'rgba(255,255,255,0.85)')+';color:'+(dark?'#E2E8F0':'#334155')+';border:1px solid '+(dark?'rgba(255,255,255,0.12)':'rgba(15,23,42,0.08)')+';';"
                    + "more.appendChild(chip);}"
                    + "card.appendChild(more);}"
                    + "host.insertBefore(card,host.firstChild);"
                    + "}catch(_){}"
                    + "})();";

            view.evaluateJavascript(js, null);
        } catch (Throwable ignored) {
        }
    }

    private void injectDarkModeCss(WebView view, String url) {
        if (view == null || url == null) return;
        try {
            Uri uri = Uri.parse(url);
            if (!isInternalHost(uri.getHost())) return;
            if (!darkModeEnabled) {
                view.evaluateJavascript(
                        "(function(){var d=document.getElementById('hyj-app-dark-css');if(d)d.remove();})();",
                        null);
                return;
            }
            boolean onHome = isHomeUrl(url);

            // Shared hyj-sync.js auth / profile / leaderboard modal dark overrides (used on BOTH homepage and quiz sub-pages)
            String sharedSyncDarkCss =
                    ".hyj-auth-card{background:#131B2E !important;color:#E2E8F0 !important;border:1px solid rgba(148,163,184,0.22) !important;box-shadow:0 24px 56px rgba(0,0,0,0.58) !important;}"
                    + ".hyj-auth-title,.hyj-stat-val,.hyj-loading-text{color:#F8FAFC !important;}"
                    + ".hyj-auth-sub,.hyj-stat-lbl,.hyj-lb-sub{color:#94A3B8 !important;}"
                    + ".hyj-auth-close{background:#1E293B !important;color:#E2E8F0 !important;border:1px solid rgba(148,163,184,0.22) !important;}"
                    + ".hyj-auth-tabs{background:#0E1525 !important;border:1px solid rgba(148,163,184,0.16) !important;}"
                    + ".hyj-auth-tab{color:#94A3B8 !important;}"
                    + ".hyj-auth-tab.active{background:#2563EB !important;color:#FFFFFF !important;}"
                    + ".hyj-btn-outline{background:#1A243C !important;color:#E2E8F0 !important;border-color:rgba(148,163,184,0.28) !important;}"
                    + ".hyj-stat-cell{background:#1A243C !important;border-color:rgba(148,163,184,0.18) !important;}"
                    + ".hyj-verify-card{background:rgba(245,158,11,0.16) !important;color:#FDE68A !important;border-color:rgba(251,191,36,0.38) !important;}"
                    + ".hyj-verify-card [style*='color:#92400e'],.hyj-verify-card [style*='color: #92400e']{color:#FDE68A !important;}"
                    + "#hyj-prof-verify-email{background:#0E1525 !important;color:#F8FAFC !important;border-color:rgba(148,163,184,0.26) !important;}"
                    + ".hyj-lb-tab{background:#1A243C !important;color:#CBD5E1 !important;border-color:rgba(148,163,184,0.20) !important;}"
                    + ".hyj-lb-tab.active{background:#2563EB !important;color:#FFFFFF !important;border-color:#3B82F6 !important;}"
                    + ".hyj-lb-podium{background:#1A243C !important;color:#E2E8F0 !important;border-color:rgba(148,163,184,0.20) !important;}"
                    + ".hyj-lb-podium.r1{background:rgba(245,158,11,0.20) !important;border-color:rgba(251,191,36,0.48) !important;}"
                    + ".hyj-lb-podium.r2{background:rgba(148,163,184,0.20) !important;border-color:rgba(203,213,225,0.42) !important;}"
                    + ".hyj-lb-podium.r3{background:rgba(217,119,6,0.20) !important;border-color:rgba(251,146,60,0.42) !important;}"
                    + ".hyj-lb-podium [style*='color:#0f172a'],.hyj-lb-podium [style*='color: #0f172a']{color:#F8FAFC !important;}"
                    + ".hyj-lb-podium [style*='color:#475569'],.hyj-lb-podium [style*='color: #475569']{color:#CBD5E1 !important;}"
                    + ".hyj-lb-podium [style*='color:#2563eb'],.hyj-lb-podium [style*='color: #2563eb']{color:#60A5FA !important;}"
                    + ".hyj-lb-myrank{background:#1A243C !important;border-color:rgba(148,163,184,0.24) !important;color:#CBD5E1 !important;}"
                    + "[id*='lb'] div[style*='background:#f8fafc'],.hyj-auth-card div[style*='background:#f8fafc']{background:#1A243C !important;color:#CBD5E1 !important;border-color:rgba(148,163,184,0.20) !important;}"
                    + "[id*='lb'] div[style*='color:#0f172a'],.hyj-auth-card [style*='color:#0f172a']{color:#F8FAFC !important;}"
                    + ".hyj-badge-pill[style*='background:#e0e7ff'],.hyj-badge-pill[style*='background: #e0e7ff']{background:rgba(59,130,246,0.24) !important;color:#BFDBFE !important;}"
                    + ".hyj-badge-pill[style*='background:#f1f5f9'],.hyj-badge-pill[style*='background: #f1f5f9']{background:#1E293B !important;color:#CBD5E1 !important;}"
                    + ".hyj-badge-ok{background:rgba(16,185,129,0.22) !important;color:#6EE7B7 !important;}"
                    + ".hyj-badge-warn{background:rgba(245,158,11,0.22) !important;color:#FDE68A !important;}"
                    + ".hyj-badge-admin{background:rgba(139,92,246,0.24) !important;color:#DDD6FE !important;}"
                    + ".hyj-divider{background:rgba(148,163,184,0.18) !important;}"
                    + "#hyj-notice-title{color:#F8FAFC !important;}"
                    + "#hyj-notice-body{background:#1A243C !important;color:#E2E8F0 !important;border-color:rgba(148,163,184,0.24) !important;}"
                    + ".hyj-md-btn{background:#1E293B !important;color:#E2E8F0 !important;border-color:#334155 !important;}"
                    + ".hyj-md-btn-preview{background:#1E3A8A !important;color:#BFDBFE !important;border-color:#3B82F6 !important;}"
                    + ".hyj-md-preview-box{background:#1A243C !important;color:#E2E8F0 !important;border-color:#3B82F6 !important;}"
                    + ".hyj-md-code{background:rgba(148,163,184,0.22) !important;color:#F1F5F9 !important;}"
                    + ".hyj-md-quote{background:rgba(59,130,246,0.14) !important;border-left-color:#60A5FA !important;}";

            boolean onAdmin = isAdminUrl(url);
            String darkCss;
            if (onHome) {
                darkCss =
                        "html{color-scheme:dark !important;}"
                        + "html,body{background:#0B0F1A !important;color:#E2E8F0 !important;}"
                        + "header{background:linear-gradient(160deg,#0E1525 0%,#152138 62%,#1B2D4E 100%) !important;box-shadow:0 12px 28px rgba(0,0,0,0.45) !important;border-bottom:1px solid rgba(255,255,255,0.06) !important;}"
                        + "header::before{background:radial-gradient(circle,rgba(56,189,248,0.14) 0%,rgba(250,204,21,0.05) 45%,transparent 72%) !important;}"
                        + "header p,#site-subtitle{background:rgba(255,255,255,0.05) !important;border-color:rgba(255,255,255,0.09) !important;color:#94A3B8 !important;}"
                        + ".header-btn{background:rgba(255,255,255,0.07) !important;border-color:rgba(255,255,255,0.12) !important;color:#E2E8F0 !important;}"
                        + ".header-btn-user{background:linear-gradient(135deg,#2563EB,#3B82F6) !important;border-color:rgba(147,197,253,0.32) !important;box-shadow:0 2px 8px rgba(37,99,235,0.24) !important;}"
                        + ".header-btn-admin{background:rgba(20,184,166,0.20) !important;border-color:rgba(45,212,191,0.35) !important;color:#99F6E4 !important;}"
                        + ".header-btn-space{background:rgba(139,92,246,0.22) !important;border-color:rgba(167,139,250,0.38) !important;color:#DDD6FE !important;}"
                        + ".post-card,.portal-lb-card,.timeline-item,.modal{background:#131B2E !important;border:1px solid rgba(255,255,255,0.08) !important;color:#E2E8F0 !important;box-shadow:0 10px 26px rgba(0,0,0,0.36) !important;}"
                        + ".post-card.is-pinned{border-color:rgba(255,255,255,0.08) !important;border-top:3px solid rgba(251,191,36,0.75) !important;box-shadow:0 10px 26px rgba(0,0,0,0.40) !important;}"
                        + ".post-title,h1,h2,h3,h4,.portal-lb-head h2,.modal-title,.timeline-title,.rich-content h2,.rich-content h3,#suggest-modal h3{color:#F1F5F9 !important;}"
                        + ".post-excerpt,.date,.empty-msg,.rich-content,.timeline-body,.form-group label,p,li,.quiz-progress-row{color:#CBD5E1 !important;}"
                        + "#suggest-modal p{color:#94A3B8 !important;}"
                        + ".rich-content a,.post-excerpt a{color:#60A5FA !important;}"
                        + ".rich-content blockquote,.post-excerpt blockquote{background:rgba(59,130,246,0.10) !important;border-left-color:#3B82F6 !important;color:#CBD5E1 !important;}"
                        + ".rich-content code{background:rgba(255,255,255,0.09) !important;color:#E2E8F0 !important;}"
                        + ".rich-content hr{border-top-color:rgba(255,255,255,0.10) !important;}"
                        + ".post-excerpt img,.rich-content img{border-color:rgba(255,255,255,0.12) !important;}"
                        + ".modal-close{background:rgba(255,255,255,0.10) !important;color:#E2E8F0 !important;}"
                        + ".badge{background:rgba(59,130,246,0.18) !important;color:#93C5FD !important;border:1px solid rgba(96,165,250,0.26) !important;}"
                        + ".badge-pin{background:rgba(245,158,11,0.18) !important;color:#FCD34D !important;border:1px solid rgba(251,191,36,0.28) !important;}"
                        + ".badge-new{background:rgba(16,185,129,0.18) !important;color:#6EE7B7 !important;border:1px solid rgba(52,211,153,0.28) !important;}"
                        + ".badge-score-warn{background:rgba(220,38,38,0.22) !important;color:#FCA5A5 !important;border:1px solid rgba(248,113,113,0.45) !important;}"
                        + "[style*='254, 240, 138'],[style*='254,240,138'],[style*='fef08a'],[style*='FEF08A']{background-color:rgba(250,204,21,0.18) !important;color:#FDE68A !important;padding:1px 5px !important;border-radius:5px !important;}"
                        + "[style*='background-color: rgb(255, 255, 255)']:not(#hyj-home-countdown):not(#hyj-home-countdown *),[style*='background-color:rgb(255,255,255)']:not(#hyj-home-countdown):not(#hyj-home-countdown *){background-color:transparent !important;}"
                        + "[style*='color: rgb(133, 133, 133)']:not(#hyj-home-countdown):not(#hyj-home-countdown *),[style*='color:rgb(133,133,133)']:not(#hyj-home-countdown):not(#hyj-home-countdown *){color:#94A3B8 !important;}"
                        + "[style*='color: rgb(37, 99, 235)']:not(#hyj-home-countdown):not(#hyj-home-countdown *),[style*='color:rgb(37,99,235)']:not(#hyj-home-countdown):not(#hyj-home-countdown *){color:#60A5FA !important;}"
                        + "[style*='color: rgb(220, 38, 38)']:not(#hyj-home-countdown):not(#hyj-home-countdown *),[style*='color:rgb(220,38,38)']:not(#hyj-home-countdown):not(#hyj-home-countdown *){color:#F87171 !important;}"
                        + "[style*='color: rgb(124, 58, 237)']:not(#hyj-home-countdown):not(#hyj-home-countdown *),[style*='color:rgb(124,58,237)']:not(#hyj-home-countdown):not(#hyj-home-countdown *){color:#C084FC !important;}"
                        + "[style*='color: rgb(22, 163, 74)']:not(#hyj-home-countdown):not(#hyj-home-countdown *),[style*='color:rgb(22,163,74)']:not(#hyj-home-countdown):not(#hyj-home-countdown *){color:#4ADE80 !important;}"
                        + "[style*='color: rgb(217, 119, 6)']:not(#hyj-home-countdown):not(#hyj-home-countdown *),[style*='color:rgb(217,119,6)']:not(#hyj-home-countdown):not(#hyj-home-countdown *){color:#FBBF24 !important;}"
                        + "[style*='color:#0f172a'],[style*='color: #0f172a'],[style*='color:#1e293b'],[style*='color: #1e293b']{color:#F1F5F9 !important;}"
                        + "[style*='color:#475569'],[style*='color: #475569'],[style*='color:#64748b'],[style*='color: #64748b']{color:#94A3B8 !important;}"
                        + ".post-footer{border-top-color:rgba(255,255,255,0.07) !important;}"
                        + ".cat-btn{background:#131B2E !important;border-color:rgba(255,255,255,0.10) !important;color:#CBD5E1 !important;box-shadow:none !important;}"
                        + ".cat-btn.active{background:linear-gradient(135deg,#2563EB,#4F46E5) !important;border-color:transparent !important;color:#FFF !important;box-shadow:0 3px 10px rgba(37,99,235,0.32) !important;}"
                        + ".cat-count{background:rgba(255,255,255,0.08) !important;color:#94A3B8 !important;}"
                        + ".cat-btn.active .cat-count{background:rgba(255,255,255,0.22) !important;color:#FFF !important;}"
                        + ".read-hint{background:rgba(59,130,246,0.16) !important;color:#93C5FD !important;border:1px solid rgba(96,165,250,0.26) !important;}"
                        + ".bookmark-btn{background:rgba(255,255,255,0.05) !important;border-color:rgba(255,255,255,0.12) !important;color:#CBD5E1 !important;}"
                        + ".bookmark-btn.active{background:rgba(245,158,11,0.20) !important;border-color:rgba(251,191,36,0.40) !important;color:#FCD34D !important;}"
                        + ".quiz-progress-box{background:#0E1525 !important;border-color:rgba(255,255,255,0.08) !important;color:#CBD5E1 !important;}"
                        + ".quiz-progress-track{background:rgba(255,255,255,0.10) !important;}"
                        + ".timeline-wrap::before{background:rgba(59,130,246,0.28) !important;}"
                        + ".timeline-dot{border-color:#131B2E !important;box-shadow:0 0 0 2px rgba(59,130,246,0.35) !important;}"
                        + ".timeline-date{background:rgba(59,130,246,0.18) !important;color:#93C5FD !important;}"
                        + "input,select,textarea{background:#0E1525 !important;color:#F8FAFC !important;border-color:rgba(255,255,255,0.14) !important;}"
                        + "table th{background:#1E293B !important;color:#F8FAFC !important;}table td,table th{border-color:rgba(255,255,255,0.10) !important;}"
                        + sharedSyncDarkCss;
            } else if (onAdmin) {
                // Dedicated full dark-mode theme for admin.html (zero white cards, crisp labels, full dark rich editor)
                darkCss =
                        "html{color-scheme:dark !important;}"
                        + "html,body{background:#0B0F1A !important;color:#E2E8F0 !important;}"
                        + ".topbar{background:#0E1525 !important;border-bottom:1px solid rgba(148,163,184,0.18) !important;}"
                        + ".topbar a,.topbar button{background:rgba(255,255,255,0.06) !important;border-color:rgba(148,163,184,0.28) !important;color:#E2E8F0 !important;}"
                        + ".auth-box,.panel,.admin-role-bar,.mini-modal,.pv-card,.pv-full{background:#131B2E !important;border:1px solid rgba(148,163,184,0.20) !important;color:#E2E8F0 !important;box-shadow:0 10px 26px rgba(0,0,0,0.40) !important;}"
                        + ".panel h3{color:#F8FAFC !important;border-bottom-color:rgba(148,163,184,0.18) !important;}"
                        + ".panel h4,.auth-box h2,.mini-modal h4,#admin-identity-summary,.admin-user-name,.notice-sec-label{color:#F1F5F9 !important;}"
                        + ".form-group label,.inline-check-label,.perm-chip,label{color:#CBD5E1 !important;}"
                        + ".inline-check-sub,.counter-stat-card .cs-label,.sug-meta,details{color:#94A3B8 !important;}"
                        + ".site-cat-divider{border-top-color:rgba(148,163,184,0.18) !important;}"
                        + "hr{border-top-color:rgba(148,163,184,0.20) !important;}"
                        + ".post-item{border-bottom-color:rgba(148,163,184,0.14) !important;}"
                        // Role & permission badges
                        + ".role-badge.role-owner{background:rgba(245,158,11,0.22) !important;color:#FDE68A !important;border-color:rgba(251,191,36,0.42) !important;}"
                        + ".role-badge.role-admin{background:rgba(59,130,246,0.24) !important;color:#93C5FD !important;border-color:rgba(96,165,250,0.44) !important;}"
                        + ".role-badge.role-user{background:rgba(148,163,184,0.18) !important;color:#CBD5E1 !important;border-color:rgba(148,163,184,0.32) !important;}"
                        + ".perm-badge{background:rgba(59,130,246,0.16) !important;color:#93C5FD !important;border-color:rgba(96,165,250,0.32) !important;}"
                        + ".perm-badge.read-pill-ok{background:rgba(16,185,129,0.20) !important;color:#6EE7B7 !important;border-color:rgba(52,211,153,0.42) !important;}"
                        + ".perm-badge.read-pill-pending{background:rgba(245,158,11,0.20) !important;color:#FDE68A !important;border-color:rgba(251,191,36,0.42) !important;}"
                        + ".score-ok-pill{background:rgba(16,185,129,0.20) !important;color:#6EE7B7 !important;border-color:rgba(52,211,153,0.42) !important;}"
                        + ".score-warn-pill{background:rgba(220,38,38,0.24) !important;color:#FCA5A5 !important;border-color:rgba(248,113,113,0.48) !important;}"
                        // Navigation tabs & login tabs
                        + ".admin-tab-btn{background:#1A243C !important;color:#CBD5E1 !important;border-color:rgba(148,163,184,0.24) !important;}"
                        + ".admin-tab-btn.active{background:linear-gradient(135deg,#2563EB,#3B82F6) !important;color:#FFFFFF !important;border-color:#60A5FA !important;box-shadow:0 3px 10px rgba(37,99,235,0.34) !important;}"
                        + ".login-tabs{background:#0E1525 !important;border:1px solid rgba(148,163,184,0.18) !important;}"
                        + ".login-tab-btn{color:#94A3B8 !important;background:transparent !important;}"
                        + ".login-tab-btn.active{background:#2563EB !important;color:#FFFFFF !important;}"
                        // Buttons
                        + ".btn{background:linear-gradient(135deg,#2563EB,#3B82F6) !important;color:#FFFFFF !important;border:1px solid rgba(147,197,253,0.28) !important;}"
                        + ".btn.btn-secondary{background:#25334D !important;color:#E2E8F0 !important;border:1px solid rgba(148,163,184,0.26) !important;}"
                        + ".btn.btn-outline{background:#162035 !important;color:#E2E8F0 !important;border:1px solid rgba(148,163,184,0.30) !important;}"
                        + ".btn.btn-danger{background:#DC2626 !important;color:#FFFFFF !important;border-color:rgba(248,113,113,0.38) !important;}"
                        + ".btn.btn-warn{background:#D97706 !important;color:#FFFFFF !important;border-color:rgba(251,191,36,0.38) !important;}"
                        + ".btn:disabled{background:#334155 !important;color:#94A3B8 !important;border-color:transparent !important;}"
                        + ".link-switch{color:#60A5FA !important;}"
                        // Cards, stats, pickers, notices, tables
                        + ".counter-stat-card,.coadmin-status-box,.perm-grid,.notice-compose-box,.lb-card,.lb-formula-panel,.ud-detail-card,.ud-log-box,.user-picker-box,.sug-card,.sug-config-box{background:#1A243C !important;border-color:rgba(148,163,184,0.22) !important;color:#E2E8F0 !important;}"
                        + ".lb-formula-sandbox{background:#0E1525 !important;border-color:rgba(148,163,184,0.22) !important;color:#E2E8F0 !important;}"
                        + ".counter-stat-card .cs-val{color:#F8FAFC !important;}"
                        + ".sug-text,.pv-excerpt,.pv-rich,#ud-modal-body{color:#CBD5E1 !important;}"
                        + ".notice-platform-hint{background:rgba(20,184,166,0.16) !important;border-color:rgba(45,212,191,0.38) !important;color:#99F6E4 !important;}"
                        + ".ue-notice-box{background:rgba(59,130,246,0.16) !important;border-color:rgba(96,165,250,0.36) !important;color:#DBEAFE !important;}"
                        + ".notice-target-pill{background:#131B2E !important;border-color:rgba(148,163,184,0.26) !important;color:#CBD5E1 !important;}"
                        + ".notice-target-pill.selected{background:rgba(37,99,235,0.28) !important;border-color:#60A5FA !important;color:#FFFFFF !important;}"
                        + ".user-picker-row:hover{background:rgba(59,130,246,0.16) !important;}"
                        + ".admin-table-wrap{border-color:rgba(148,163,184,0.20) !important;background:#131B2E !important;}"
                        + ".admin-table th{background:#1A243C !important;color:#CBD5E1 !important;border-bottom-color:rgba(148,163,184,0.20) !important;}"
                        + ".admin-table td{color:#E2E8F0 !important;border-bottom-color:rgba(148,163,184,0.14) !important;}"
                        + ".admin-table tr:hover td{background:rgba(59,130,246,0.10) !important;}"
                        + ".formula-var-chip{background:#131B2E !important;border-color:rgba(148,163,184,0.30) !important;color:#E2E8F0 !important;}"
                        + ".order-bar,.draft-recover-bar,.deploy-banner{background:#1A243C !important;border-color:rgba(96,165,250,0.32) !important;color:#E2E8F0 !important;}"
                        + ".deploy-banner a{color:#6EE7B7 !important;}"
                        // Theme cards, tags, status & storage pills
                        + ".theme-card{background:#1A243C !important;color:#E2E8F0 !important;border-color:rgba(148,163,184,0.26) !important;}"
                        + ".theme-card.active{background:rgba(37,99,235,0.28) !important;color:#FFFFFF !important;border-color:#60A5FA !important;box-shadow:0 0 0 2px rgba(96,165,250,0.32) !important;}"
                        + ".tag{background:rgba(59,130,246,0.20) !important;color:#BFDBFE !important;border:1px solid rgba(96,165,250,0.34) !important;}"
                        + ".tag button{background:transparent !important;border:none !important;color:#93C5FD !important;}"
                        + ".storage-gdrive{background:rgba(16,185,129,0.20) !important;color:#6EE7B7 !important;border:1px solid rgba(52,211,153,0.40) !important;}"
                        + ".storage-github{background:rgba(148,163,184,0.18) !important;color:#CBD5E1 !important;border:1px solid rgba(148,163,184,0.30) !important;}"
                        + ".st-published{background:rgba(16,185,129,0.20) !important;color:#6EE7B7 !important;}"
                        + ".st-draft{background:rgba(148,163,184,0.20) !important;color:#CBD5E1 !important;}"
                        + ".st-archived{background:rgba(249,115,22,0.20) !important;color:#FDBA74 !important;}"
                        + ".pin-pill,.sug-badge{background:rgba(245,158,11,0.20) !important;color:#FDE68A !important;border:1px solid rgba(251,191,36,0.34) !important;}"
                        + ".sug-badge.plat-badge-app{background:rgba(59,130,246,0.24) !important;color:#93C5FD !important;border-color:rgba(96,165,250,0.42) !important;}"
                        + ".sug-badge.plat-badge-web{background:rgba(245,158,11,0.22) !important;color:#FDE68A !important;border-color:rgba(251,191,36,0.42) !important;}"
                        + ".sug-badge.plat-badge-both{background:rgba(139,92,246,0.24) !important;color:#DDD6FE !important;border-color:rgba(167,139,250,0.42) !important;}"
                        + ".key-pill,code{background:#1E293B !important;color:#93C5FD !important;border:1px solid rgba(148,163,184,0.26) !important;}"
                        // Inputs & file picker
                        + "input[type='text'],input[type='password'],input[type='url'],input[type='number'],input[type='datetime-local'],select,textarea{background:#0E1525 !important;color:#F8FAFC !important;border-color:rgba(148,163,184,0.24) !important;}"
                        + "input[type='checkbox'],input[type='radio']{accent-color:#3B82F6 !important;}"
                        + "input[type='file']{background:#0E1525 !important;color:#CBD5E1 !important;border:1px solid rgba(148,163,184,0.24) !important;border-radius:8px !important;padding:6px 8px !important;width:100% !important;}"
                        + "input[type='file']::file-selector-button{background:#1E293B !important;color:#F1F5F9 !important;border:1px solid rgba(148,163,184,0.34) !important;border-radius:6px !important;padding:5px 12px !important;margin-right:10px !important;font-weight:600 !important;}"
                        // Full dark rich-text editor
                        + ".editor-wrapper{background:#0E1525 !important;border-color:rgba(148,163,184,0.28) !important;}"
                        + ".editor-wrapper.drag-over{background:rgba(37,99,235,0.16) !important;border-color:#60A5FA !important;}"
                        + ".editor-toolbar{background:#1A243C !important;border-bottom-color:rgba(148,163,184,0.24) !important;}"
                        + ".tb-group{border-right-color:rgba(148,163,184,0.22) !important;}"
                        + ".tb-label{color:#CBD5E1 !important;}"
                        + ".tb-btn,.tb-select,.fs-combo,.fs-drop-btn,.color-picker-wrap{background:#11192C !important;border-color:rgba(148,163,184,0.30) !important;color:#E2E8F0 !important;}"
                        + ".tb-btn-img{background:rgba(37,99,235,0.24) !important;border-color:rgba(96,165,250,0.44) !important;color:#93C5FD !important;}"
                        + ".fs-combo input[type='text'].fs-input{color:#F8FAFC !important;background:transparent !important;border:none !important;}"
                        + ".fs-menu{background:#131B2E !important;border-color:rgba(148,163,184,0.30) !important;}"
                        + ".fs-opt{background:#1A243C !important;border-color:rgba(148,163,184,0.22) !important;color:#E2E8F0 !important;}"
                        + ".fs-opt.active{background:#2563EB !important;border-color:#3B82F6 !important;color:#FFFFFF !important;}"
                        + ".table-tools,.quote-tools{background:rgba(37,99,235,0.18) !important;border-bottom-color:rgba(96,165,250,0.32) !important;color:#93C5FD !important;}"
                        + ".table-tools button,.quote-tools button{background:#131B2E !important;border-color:rgba(96,165,250,0.42) !important;color:#93C5FD !important;}"
                        + ".rich-editor-area{background:#0E1525 !important;color:#F1F5F9 !important;}"
                        + ".rich-editor-area:empty:before{color:#64748B !important;}"
                        + ".rich-editor-area a{color:#60A5FA !important;}"
                        + ".rich-editor-area blockquote,.pv-rich blockquote{background:rgba(59,130,246,0.12) !important;border-left-color:#3B82F6 !important;color:#E2E8F0 !important;}"
                        + ".rich-editor-area th{background:#1E293B !important;color:#F8FAFC !important;}"
                        + ".rich-editor-area th,.rich-editor-area td,.pv-rich th,.pv-rich td{border-color:rgba(148,163,184,0.30) !important;}"
                        // Safety net for any remaining inline dark text colors
                        + "[style*='color:#1e293b'],[style*='color: #1e293b'],[style*='color:#0f172a'],[style*='color: #0f172a'],[style*='color:#334155'],[style*='color: #334155']{color:#E2E8F0 !important;}"
                        + "[style*='color:#475569'],[style*='color: #475569'],[style*='color:#64748b'],[style*='color: #64748b']{color:#CBD5E1 !important;}"
                        + "[style*='border-top:1px dashed #e2e8f0'],[style*='border-top: 1px dashed #e2e8f0']{border-top-color:rgba(148,163,184,0.24) !important;}"
                        + sharedSyncDarkCss;
            } else if (isSpaceUrl(url)) {
                // Dedicated full dark-mode theme for space.html (owner banner, all modals, rich editor, upload zone, badges & pickers)
                darkCss =
                        ":root{"
                        + "--bg:#0B0F1A !important;"
                        + "--card:#131B2E !important;"
                        + "--text:#E2E8F0 !important;"
                        + "--muted:#94A3B8 !important;"
                        + "--border:rgba(148,163,184,0.20) !important;"
                        + "--primary:#3B82F6 !important;"
                        + "--primary-hover:#2563EB !important;"
                        + "--primary-soft:rgba(59,130,246,0.22) !important;"
                        + "--primary-text:#93C5FD !important;"
                        + "--warn-bg:rgba(245,158,11,0.22) !important;"
                        + "--warn-text:#FDE68A !important;"
                        + "}"
                        + "html{color-scheme:dark !important;}"
                        + "html,body{background:#0B0F1A !important;color:#E2E8F0 !important;}"
                        // Header & actions
                        + "header{background:linear-gradient(160deg,#0E1525 0%,#152138 65%,#1B2D4E 100%) !important;border-bottom:1px solid rgba(148,163,184,0.16) !important;}"
                        + "header p{color:#94A3B8 !important;}"
                        + ".space-role-chip{background:rgba(255,255,255,0.10) !important;border-color:rgba(148,163,184,0.28) !important;color:#F8FAFC !important;}"
                        + ".space-role-chip.is-owner{background:rgba(15,118,110,0.42) !important;border-color:rgba(45,212,191,0.52) !important;color:#99F6E4 !important;}"
                        + ".header-btn{background:rgba(255,255,255,0.06) !important;border-color:rgba(148,163,184,0.26) !important;color:#E2E8F0 !important;}"
                        + ".header-btn-primary{background:linear-gradient(135deg,#2563EB,#3B82F6) !important;border-color:rgba(147,197,253,0.34) !important;color:#FFFFFF !important;}"
                        + ".header-btn-owner{background:#0F766E !important;border-color:rgba(45,212,191,0.45) !important;color:#FFFFFF !important;}"
                        // Gate cards
                        + ".gate-card{background:#131B2E !important;border-color:rgba(148,163,184,0.20) !important;color:#E2E8F0 !important;box-shadow:0 12px 30px rgba(0,0,0,0.45) !important;}"
                        + ".gate-card h2{color:#F8FAFC !important;}"
                        + ".gate-card p{color:#94A3B8 !important;}"
                        + ".spinner{border-color:rgba(148,163,184,0.22) !important;border-top-color:#3B82F6 !important;}"
                        // Owner management banner
                        + ".owner-banner{background:rgba(15,118,110,0.18) !important;border:1px solid rgba(45,212,191,0.36) !important;color:#CCFBF1 !important;}"
                        + ".owner-banner-stats,.owner-banner strong{color:#E2E8F0 !important;}"
                        + ".owner-banner-stats a{color:#5EEAD4 !important;}"
                        // Buttons
                        + ".btn{background:linear-gradient(135deg,#2563EB,#3B82F6) !important;color:#FFFFFF !important;border:1px solid rgba(147,197,253,0.28) !important;}"
                        + ".btn.btn-secondary{background:#25334D !important;color:#E2E8F0 !important;border:1px solid rgba(148,163,184,0.28) !important;}"
                        + ".btn.btn-outline{background:#162035 !important;color:#93C5FD !important;border:1px solid rgba(96,165,250,0.42) !important;}"
                        + ".btn.btn-danger{background:#DC2626 !important;color:#FFFFFF !important;border:1px solid rgba(248,113,113,0.38) !important;}"
                        + ".btn:disabled{background:#334155 !important;color:#94A3B8 !important;border-color:transparent !important;}"
                        // Filter bar & search
                        + ".cat-btn{background:#131B2E !important;border-color:rgba(148,163,184,0.22) !important;color:#CBD5E1 !important;}"
                        + ".cat-btn.active{background:linear-gradient(135deg,#2563EB,#4F46E5) !important;border-color:transparent !important;color:#FFFFFF !important;}"
                        + ".cat-count{background:rgba(255,255,255,0.10) !important;color:#94A3B8 !important;}"
                        + ".cat-btn.active .cat-count{background:rgba(255,255,255,0.22) !important;color:#FFFFFF !important;}"
                        + ".search-input{background:#0E1525 !important;border-color:rgba(148,163,184,0.24) !important;color:#F8FAFC !important;}"
                        // Post cards, badges & rich content
                        + ".space-card{background:#131B2E !important;border-color:rgba(148,163,184,0.18) !important;color:#E2E8F0 !important;box-shadow:0 10px 26px rgba(0,0,0,0.36) !important;}"
                        + ".space-card.is-pinned{border-color:rgba(251,191,36,0.52) !important;box-shadow:0 10px 26px rgba(245,158,11,0.12) !important;}"
                        + ".space-card.is-owner-only{border-left:4px solid #8B5CF6 !important;}"
                        + ".badge{background:rgba(59,130,246,0.22) !important;color:#93C5FD !important;border:1px solid rgba(96,165,250,0.34) !important;}"
                        + ".badge-pin{background:rgba(245,158,11,0.22) !important;color:#FDE68A !important;border:1px solid rgba(251,191,36,0.38) !important;}"
                        + ".badge-vis-owner{background:rgba(139,92,246,0.24) !important;color:#DDD6FE !important;border:1px solid rgba(167,139,250,0.40) !important;}"
                        + ".badge-vis-selected{background:rgba(14,165,233,0.22) !important;color:#7DD3FC !important;border:1px solid rgba(56,189,248,0.40) !important;}"
                        + ".badge-vis-all{background:rgba(16,185,129,0.22) !important;color:#6EE7B7 !important;border:1px solid rgba(52,211,153,0.38) !important;}"
                        + ".card-title{color:#F8FAFC !important;}"
                        + ".card-footer{border-top-color:rgba(148,163,184,0.14) !important;}"
                        + ".empty-msg{background:#131B2E !important;border-color:rgba(148,163,184,0.26) !important;color:#94A3B8 !important;}"
                        + ".rich-content{color:#CBD5E1 !important;}"
                        + ".rich-content h2,.rich-content h3{color:#F1F5F9 !important;}"
                        + ".rich-content a{color:#60A5FA !important;}"
                        + ".rich-content blockquote{background:rgba(59,130,246,0.12) !important;border-left-color:#3B82F6 !important;color:#CBD5E1 !important;}"
                        + ".rich-content code,code{background:#1E293B !important;color:#93C5FD !important;border:1px solid rgba(148,163,184,0.24) !important;}"
                        // Attachments
                        + ".att-img-item{background:#0E1525 !important;border-color:rgba(148,163,184,0.20) !important;}"
                        + ".att-video-card{border-color:rgba(148,163,184,0.22) !important;}"
                        + ".att-video-bar,.att-video-hint{background:#1A243C !important;color:#CBD5E1 !important;border-top-color:rgba(148,163,184,0.18) !important;}"
                        + ".att-file-card{background:#1A243C !important;border-color:rgba(148,163,184,0.20) !important;color:#E2E8F0 !important;}"
                        + ".att-file-name{color:#F1F5F9 !important;}"
                        + ".att-file-sub{color:#94A3B8 !important;}"
                        + ".inline-preview-box{background:#0E1525 !important;border-color:rgba(148,163,184,0.22) !important;}"
                        // Modals (read, composer, settings)
                        + ".modal-backdrop{background:rgba(2,6,23,0.78) !important;}"
                        + ".modal{background:#131B2E !important;border:1px solid rgba(148,163,184,0.22) !important;color:#E2E8F0 !important;box-shadow:0 24px 56px rgba(0,0,0,0.62) !important;}"
                        + ".modal-head{border-bottom-color:rgba(148,163,184,0.18) !important;}"
                        + ".modal-head h3{color:#F8FAFC !important;}"
                        + ".modal-close{background:#1E293B !important;color:#E2E8F0 !important;border:1px solid rgba(148,163,184,0.24) !important;}"
                        + ".modal div[style*='border-top:1px solid #f1f5f9'],.modal div[style*='border-top: 1px solid #f1f5f9']{border-top-color:rgba(148,163,184,0.18) !important;}"
                        + "#set-primary-owner-box{border-top-color:rgba(148,163,184,0.28) !important;}"
                        // Info & warn boxes
                        + ".info-box{background:#1A243C !important;border-color:rgba(148,163,184,0.24) !important;color:#CBD5E1 !important;}"
                        + ".info-box strong{color:#F1F5F9 !important;}"
                        + ".warn-box{background:rgba(245,158,11,0.16) !important;border-color:rgba(251,191,36,0.38) !important;color:#FDE68A !important;}"
                        + ".warn-box strong{color:#FEF3C7 !important;}"
                        // Forms & inputs
                        + ".form-group label,label{color:#CBD5E1 !important;}"
                        + "input[type='text'],input[type='url'],input[type='search'],select,textarea{background:#0E1525 !important;color:#F8FAFC !important;border-color:rgba(148,163,184,0.24) !important;}"
                        + "input[type='checkbox'],input[type='radio']{accent-color:#3B82F6 !important;}"
                        + ".hyj-md-hint{color:#94A3B8 !important;}"
                        // Rich editor & toolbar
                        + ".editor-wrapper{background:#0E1525 !important;border-color:rgba(148,163,184,0.26) !important;}"
                        + ".editor-wrapper.drag-over{background:rgba(37,99,235,0.14) !important;border-color:#60A5FA !important;}"
                        + ".editor-toolbar{background:#1A243C !important;border-bottom-color:rgba(148,163,184,0.22) !important;}"
                        + ".tb-btn,select.tb-btn{background:#11192C !important;border-color:rgba(148,163,184,0.30) !important;color:#E2E8F0 !important;}"
                        + ".tb-btn-img{background:rgba(37,99,235,0.24) !important;border-color:rgba(96,165,250,0.44) !important;color:#93C5FD !important;}"
                        + ".swatch-btn{border-color:rgba(255,255,255,0.28) !important;}"
                        + ".rich-editor{background:#0E1525 !important;color:#F1F5F9 !important;}"
                        + ".rich-editor:empty::before{color:#64748B !important;}"
                        + ".rich-editor a{color:#60A5FA !important;}"
                        // Upload dropzone, progress & draft attachments
                        + ".upload-zone{background:#162035 !important;border-color:rgba(148,163,184,0.32) !important;}"
                        + ".upload-zone:hover,.upload-zone.drag-over{background:rgba(37,99,235,0.16) !important;border-color:#60A5FA !important;}"
                        + ".upload-zone-title{color:#F1F5F9 !important;}"
                        + ".upload-zone-sub{color:#94A3B8 !important;}"
                        + ".upload-prog-item,.draft-att-chip{background:#1A243C !important;border-color:rgba(148,163,184,0.22) !important;color:#E2E8F0 !important;}"
                        + ".upload-prog-track{background:rgba(255,255,255,0.10) !important;}"
                        + ".draft-att-name{color:#F1F5F9 !important;}"
                        + ".draft-att-size,.prog-text{color:#94A3B8 !important;}"
                        // User picker & category tags
                        + ".user-picker-box{background:#0E1525 !important;border-color:rgba(148,163,184,0.24) !important;}"
                        + ".user-pick-row{color:#E2E8F0 !important;}"
                        + ".user-pick-row:hover{background:rgba(59,130,246,0.16) !important;}"
                        + ".user-pick-nick{color:#F1F5F9 !important;}"
                        + ".user-pick-email{color:#94A3B8 !important;}"
                        + ".mini-tag-admin{background:rgba(20,184,166,0.22) !important;color:#5EEAD4 !important;}"
                        + ".mini-tag-owner{background:rgba(139,92,246,0.24) !important;color:#DDD6FE !important;}"
                        + ".cat-tag-chip{background:#1A243C !important;border-color:rgba(148,163,184,0.28) !important;color:#E2E8F0 !important;}"
                        + ".cat-tag-chip button{color:#94A3B8 !important;}"
                        // Lightbox, toast & inline dark text safety nets
                        + ".lightbox-img{background:#0B0F1A !important;}"
                        + ".toast{background:#1E293B !important;color:#F8FAFC !important;border:1px solid rgba(148,163,184,0.26) !important;}"
                        + "[style*='color:#1e293b'],[style*='color: #1e293b'],[style*='color:#0f172a'],[style*='color: #0f172a'],[style*='color:#334155'],[style*='color: #334155']{color:#E2E8F0 !important;}"
                        + "[style*='color:#475569'],[style*='color: #475569'],[style*='color:#64748b'],[style*='color: #64748b']{color:#94A3B8 !important;}"
                        + ".rich-content [style*='254, 240, 138'],.rich-content [style*='254,240,138'],.rich-content [style*='fef08a'],.rich-content [style*='FEF08A'],.rich-editor [style*='254, 240, 138'],.rich-editor [style*='254,240,138'],.rich-editor [style*='fef08a'],.rich-editor [style*='FEF08A']{background-color:rgba(250,204,21,0.18) !important;color:#FDE68A !important;padding:1px 4px !important;border-radius:4px !important;}"
                        + sharedSyncDarkCss;
            } else {
                // Comprehensive dark mode across ALL 5 quiz sites (ee-ma-125, ee115-2-C-1-2, na-q,
                // pe2-115up, qu2-hea-workbook-) + portal privacy page.
                darkCss =
                        ":root{"
                        + "--bg:#0B0F1A !important;"
                        + "--surface:#131B2E !important;"
                        + "--surface-alt:#1A243C !important;"
                        + "--card:#131B2E !important;"
                        + "--text:#E2E8F0 !important;"
                        + "--muted:#94A3B8 !important;"
                        + "--border:rgba(148,163,184,0.22) !important;"
                        + "--border-soft:rgba(148,163,184,0.13) !important;"
                        + "--primary:#3B82F6 !important;"
                        + "--primary-dark:#93C5FD !important;"
                        + "--primary-text:#93C5FD !important;"
                        + "--primary-light:rgba(59,130,246,0.22) !important;"
                        + "--primary-soft:rgba(59,130,246,0.20) !important;"
                        + "--accent-soft:rgba(56,189,248,0.20) !important;"
                        + "--c1-soft:rgba(20,184,166,0.20) !important;"
                        + "--c1-accent:#5EEAD4 !important;"
                        + "--success:#4ADE80 !important;"
                        + "--success-bg:rgba(16,185,129,0.20) !important;"
                        + "--success-soft:rgba(16,185,129,0.20) !important;"
                        + "--danger:#F87171 !important;"
                        + "--danger-bg:rgba(239,68,68,0.20) !important;"
                        + "--danger-soft:rgba(239,68,68,0.20) !important;"
                        + "--warn:#FBBF24 !important;"
                        + "--warn-text:#FDE68A !important;"
                        + "--warn-bg:rgba(245,158,11,0.20) !important;"
                        + "--warn-soft:rgba(245,158,11,0.20) !important;"
                        + "--warning:#FBBF24 !important;"
                        + "--warning-bg:rgba(245,158,11,0.20) !important;"
                        + "--crazy:#C084FC !important;"
                        + "--crazy-bg:rgba(139,92,246,0.22) !important;"
                        + "--crazy-soft:rgba(139,92,246,0.22) !important;"
                        + "--shadow:0 10px 26px rgba(0,0,0,0.42) !important;"
                        + "}"
                        + "html{color-scheme:dark !important;}"
                        + "html,body{background:#0B0F1A !important;color:#E2E8F0 !important;}"
                        + ".wrap h1,.wrap h2{color:#F8FAFC !important;border-bottom-color:rgba(148,163,184,0.16) !important;}"
                        + ".wrap p,.wrap li{color:#CBD5E1 !important;}"
                        + ".wrap a:not(.back-btn){color:#60A5FA !important;}"
                        + ".app-header{background:rgba(14,21,37,0.94) !important;border-bottom-color:rgba(148,163,184,0.14) !important;}"
                        + ".sub-unit-wrap,.unit-grid{background:#162035 !important;border-color:rgba(148,163,184,0.16) !important;}"
                        // Stats cards, pills & progress tracks (fixes bright white cards & invisible progress numbers)
                        + ".stat-box{background:#162035 !important;border:1px solid rgba(148,163,184,0.22) !important;color:#F1F5F9 !important;}"
                        + ".stat-box .lbl{color:#94A3B8 !important;}"
                        + ".progress-wrap,.progress-track{background:#1E293B !important;border:1px solid rgba(148,163,184,0.15) !important;}"
                        + ".pill{background:#162035 !important;border-color:rgba(148,163,184,0.24) !important;color:#E2E8F0 !important;}"
                        + ".pill.ok{background:rgba(16,185,129,0.20) !important;border-color:rgba(52,211,153,0.45) !important;color:#86EFAC !important;}"
                        + ".pill.err{background:rgba(239,68,68,0.20) !important;border-color:rgba(248,113,113,0.45) !important;color:#FCA5A5 !important;}"
                        // Question stem, inline code & category/unit badges
                        + ".q-stem,.question-text,.q-title{color:#F8FAFC !important;}"
                        + ".q-stem code,code{background:#1E293B !important;color:#93C5FD !important;border:1px solid rgba(148,163,184,0.22) !important;}"
                        + ".badge-num,.badge-no,.q-tag{background:#1E293B !important;color:#CBD5E1 !important;border:1px solid rgba(148,163,184,0.20) !important;}"
                        + ".badge-cat{background:rgba(99,102,241,0.24) !important;color:#C7D2FE !important;border:1px solid rgba(129,140,248,0.40) !important;}"
                        + ".badge-cat.c1,.q-tag.u2{background:rgba(20,184,166,0.22) !important;color:#99F6E4 !important;border:1px solid rgba(45,212,191,0.38) !important;}"
                        + ".badge-unit,.q-unit-badge,.unit-tag{background:rgba(59,130,246,0.22) !important;color:#93C5FD !important;border:1px solid rgba(96,165,250,0.38) !important;}"
                        + ".badge-wrong,.q-tag.wrong-tag{background:rgba(239,68,68,0.22) !important;color:#FCA5A5 !important;border:1px solid rgba(248,113,113,0.40) !important;}"
                        + ".badge-crazy{background:rgba(168,85,247,0.24) !important;color:#E9D5FF !important;border:1px solid rgba(192,132,252,0.42) !important;}"
                        + ".q-cat-badge,.hl-star{background:rgba(245,158,11,0.22) !important;color:#FDE68A !important;border:1px solid rgba(251,191,36,0.38) !important;}"
                        // High-contrast answer options (unselected, selected, correct, wrong & disabled!)
                        + ".option-btn,.opt-btn{background:#17223B !important;border:1.5px solid rgba(148,163,184,0.26) !important;color:#F1F5F9 !important;box-shadow:0 2px 8px rgba(0,0,0,0.22) !important;}"
                        + ".option-btn:disabled,.opt-btn:disabled{opacity:0.86 !important;}"
                        + ".option-btn .opt-tag,.opt-btn .opt-idx,.opt-btn .option-key,.opt-tag,.opt-idx,.option-key{background:#253556 !important;color:#E2E8F0 !important;border:1px solid rgba(148,163,184,0.28) !important;}"
                        + ".option-btn.selected,.opt-btn.selected{background:rgba(59,130,246,0.26) !important;border:2px solid #60A5FA !important;color:#EFF6FF !important;opacity:1 !important;}"
                        + ".option-btn.selected .opt-tag,.opt-btn.selected .opt-idx,.opt-btn.selected .option-key{background:#3B82F6 !important;color:#FFFFFF !important;border-color:transparent !important;}"
                        + ".option-btn.correct,.opt-btn.correct{background:linear-gradient(135deg,rgba(16,185,129,0.30),rgba(5,150,105,0.22)) !important;border:2px solid #34D399 !important;color:#ECFDF5 !important;opacity:1 !important;box-shadow:0 0 0 1px rgba(52,211,153,0.20),0 4px 14px rgba(16,185,129,0.20) !important;}"
                        + ".option-btn.correct *,.opt-btn.correct *{color:#ECFDF5 !important;}"
                        + ".option-btn.correct .opt-tag,.opt-btn.correct .opt-idx,.opt-btn.correct .option-key{background:#10B981 !important;color:#FFFFFF !important;border-color:transparent !important;}"
                        + ".option-btn.wrong,.opt-btn.wrong{background:linear-gradient(135deg,rgba(239,68,68,0.30),rgba(220,38,38,0.22)) !important;border:2px solid #F87171 !important;color:#FEF2F2 !important;opacity:1 !important;box-shadow:0 0 0 1px rgba(248,113,113,0.20),0 4px 14px rgba(239,68,68,0.20) !important;}"
                        + ".option-btn.wrong *,.opt-btn.wrong *{color:#FEF2F2 !important;}"
                        + ".option-btn.wrong .opt-tag,.opt-btn.wrong .opt-idx,.opt-btn.wrong .option-key{background:#EF4444 !important;color:#FFFFFF !important;border-color:transparent !important;}"
                        // High-contrast feedback banners, explanations & callouts
                        + ".feedback-banner.ok,.feedback.ok,.feedback-box.ok{background:rgba(16,185,129,0.22) !important;border:1.5px solid #34D399 !important;color:#D1FAE5 !important;}"
                        + ".feedback-banner.err,.feedback.err,.feedback-box.err{background:rgba(239,68,68,0.22) !important;border:1.5px solid #F87171 !important;color:#FEE2E2 !important;}"
                        + ".feedback-banner.crazy-wait,.notice-tip,.callout-warn,.browse-note{background:rgba(245,158,11,0.20) !important;border:1.5px solid #FBBF24 !important;color:#FEF3C7 !important;}"
                        + ".feedback-banner.info,.feedback.study,.callout{background:rgba(59,130,246,0.20) !important;border:1.5px solid #60A5FA !important;color:#DBEAFE !important;}"
                        + ".explanation,.explain-box,.q-explain{background:#162035 !important;border-color:rgba(148,163,184,0.22) !important;color:#E2E8F0 !important;}"
                        // Nav jump grid, overview, browse mode, tables & portal sub-pages
                        + ".nav-cell,.jump-btn{background:#162035 !important;border-color:rgba(148,163,184,0.22) !important;color:#CBD5E1 !important;}"
                        + ".nav-cell.current,.jump-btn.current{background:#2563EB !important;border-color:#60A5FA !important;color:#FFFFFF !important;}"
                        + ".nav-cell.answered-ok,.nav-cell.done-ok,.jump-btn.done-ok{background:rgba(16,185,129,0.24) !important;border-color:#34D399 !important;color:#A7F3D0 !important;}"
                        + ".nav-cell.answered-err,.nav-cell.done-err,.jump-btn.done-err{background:rgba(239,68,68,0.24) !important;border-color:#F87171 !important;color:#FECACA !important;}"
                        + ".overview-item,.modal-box,.wrap,.panel,.auth-box,.card,.quiz-card{background:#131B2E !important;border-color:rgba(148,163,184,0.18) !important;color:#E2E8F0 !important;}"
                        + ".browse-opt,.toggle-chip,.att-file-card,.att-video-bar,.att-video-hint,.sug-card,.sug-config-box{background:#1A243C !important;border-color:rgba(148,163,184,0.20) !important;color:#E2E8F0 !important;}"
                        + ".browse-opt.ans,.ov-opt.ans{background:rgba(16,185,129,0.22) !important;border-color:#34D399 !important;color:#A7F3D0 !important;}"
                        + ".complete-banner,.modal-rules{background:linear-gradient(135deg,#162340,#1E293B) !important;border-color:rgba(96,165,250,0.32) !important;color:#E2E8F0 !important;}"
                        + ".note-card-head h4,.study-section h4,.card-title,.att-file-name{color:#F1F5F9 !important;}"
                        + ".rich-content,.sug-text{color:#CBD5E1 !important;}"
                        + ".tt-table{background:#131B2E !important;color:#E2E8F0 !important;}"
                        + ".tt-table th{background:#1E293B !important;color:#F8FAFC !important;}"
                        + ".tt-table td.y-col{background:rgba(59,130,246,0.22) !important;color:#93C5FD !important;}"
                        // Generic buttons & semantic variants
                        + "button:not(.active):not(.btn-primary):not(.btn-accent):not(.btn-crazy):not(.btn-danger):not(.btn-danger-outline):not(.wrong-btn):not(.page-tab):not(.hyj-btn):not(.hyj-dock-btn):not(.hyj-sync-btn):not(.correct):not(.wrong):not(.selected):not(.option-btn):not(.opt-btn):not(.nav-cell):not(.jump-btn){background:#1A243C;color:#E2E8F0;border-color:rgba(148,163,184,0.24);}"
                        + ".btn-danger-outline,.unit-btn.wrong-btn,.btn.danger-btn{background:rgba(239,68,68,0.18) !important;border-color:rgba(248,113,113,0.44) !important;color:#FECACA !important;}"
                        + ".btn.warn-btn{background:rgba(245,158,11,0.20) !important;border-color:rgba(251,191,36,0.44) !important;color:#FDE68A !important;}"
                        + ".mode-btn.crazy-mode-btn{background:rgba(139,92,246,0.22) !important;border-color:rgba(167,139,250,0.46) !important;color:#DDD6FE !important;}"
                        + ".unit-btn.wrong-btn.active{background:#DC2626 !important;border-color:#DC2626 !important;color:#FFF !important;}"
                        + ".btn-outline,.select-input,.search-input{background:#162035 !important;border-color:rgba(148,163,184,0.24) !important;color:#E2E8F0 !important;}"
                        + ".order-bar,.draft-recover-bar,.deploy-banner{background:#1A243C !important;border-color:rgba(96,165,250,0.30) !important;color:#E2E8F0 !important;}"
                        + ".rules-table tbody tr:nth-child(even),.mini-table tbody tr:nth-child(even){background:rgba(255,255,255,0.03) !important;}"
                        + "input,select,textarea{background:#0E1525 !important;color:#F8FAFC !important;border-color:rgba(148,163,184,0.22) !important;}"
                        + "table th{background:#1E293B !important;color:#F8FAFC !important;}table td,table th{border-color:rgba(148,163,184,0.16) !important;}"
                        // Preserve black-stroke logic circuit & figure SVGs on a soft cool-paper card
                        + ".figure-box,.diagram-box,.modal-box.lightbox{background:#E2E8F0 !important;color:#0F172A !important;border:1.5px solid rgba(148,163,184,0.45) !important;border-radius:12px !important;}"
                        + ".figure-box figcaption,.diagram-box figcaption{color:#1E293B !important;}"
                        + ".cat-btn{background:#131B2E !important;border-color:rgba(148,163,184,0.22) !important;color:#CBD5E1 !important;}"
                        + ".cat-btn.active{background:#2563EB !important;border-color:#3B82F6 !important;color:#FFFFFF !important;}"
                        + ".cat-count{background:rgba(255,255,255,0.10) !important;color:#94A3B8 !important;}"
                        + ".cat-btn.active .cat-count{background:rgba(255,255,255,0.22) !important;color:#FFFFFF !important;}"
                        + sharedSyncDarkCss;
            }

            String escaped = darkCss.replace("\\", "\\\\").replace("'", "\\'");
            String js = "(function(){"
                    + "var p=document.head||document.documentElement;"
                    + "if(!p)return;"
                    + "var d=document.getElementById('hyj-app-dark-css');"
                    + "if(!d){d=document.createElement('style');d.id='hyj-app-dark-css';}"
                    + "d.textContent='" + escaped + "';"
                    + "if(p.lastElementChild!==d){p.appendChild(d);}"
                    + "})();";
            view.evaluateJavascript(js, null);
        } catch (Throwable ignored) {
        }
    }

    private void setupWebViewClients() {
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request != null ? request.getUrl() : null;
                boolean override = handleNavigationUri(uri, false);
                if (!override) {
                    applyNetworkCacheMode(false);
                }
                return override;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                hasMainFrameError = false;
                innerContainerScrolled = false;
                earlyDarkInjectedForLoad = false;
                updateFloatingPetVisibility(url);
                if (progressBar != null) {
                    progressBar.setProgress(12);
                    progressBar.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (progressBar != null) {
                    progressBar.setVisibility(View.GONE);
                }
                if (pullToRefreshLayout != null && pullToRefreshLayout.isRefreshing()) {
                    pullToRefreshLayout.setRefreshing(false);
                }
                if (!hasMainFrameError) {
                    hideErrorOverlay();
                }
                if (nativeNavBar != null) {
                    nativeNavBar.setActiveTab(NativeNavBarView.TAB_HOME);
                }
                injectAppExperience(view, url);
                updateFloatingPetVisibility(url);
                scheduleDismissSplash();
                flushCookiesSafely();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    if (pullToRefreshLayout != null && pullToRefreshLayout.isRefreshing()) {
                        pullToRefreshLayout.setRefreshing(false);
                    }
                    scheduleDismissSplash();
                    int code = error != null ? error.getErrorCode() : -1;
                    if (code == WebViewClient.ERROR_UNKNOWN) {
                        return;
                    }
                    hasMainFrameError = true;
                    lastFailedUrl = request.getUrl() != null ? request.getUrl().toString() : HOME_URL;
                    CharSequence desc = error != null ? error.getDescription() : "";
                    showErrorOverlay(desc != null ? desc.toString() : "");
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (newProgress >= 75 && !earlyDarkInjectedForLoad && darkModeEnabled && view != null) {
                    String curUrl = view.getUrl();
                    if (curUrl != null && !curUrl.isEmpty() && !"about:blank".equals(curUrl)) {
                        earlyDarkInjectedForLoad = true;
                        injectDarkModeCss(view, curUrl);
                    }
                }
                if (newProgress >= 85) {
                    scheduleDismissSplash();
                }
                if (newProgress >= 100 && pullToRefreshLayout != null && pullToRefreshLayout.isRefreshing()) {
                    pullToRefreshLayout.setRefreshing(false);
                }
                if (progressBar == null) return;
                if (newProgress >= 100) {
                    progressBar.setProgress(100);
                    progressBar.setVisibility(View.GONE);
                } else {
                    if (progressBar.getVisibility() != View.VISIBLE) {
                        progressBar.setVisibility(View.VISIBLE);
                    }
                    progressBar.setProgress(Math.max(10, newProgress));
                }
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                return openPopupTransportWebView(resultMsg);
            }

            @Override
            public boolean onShowFileChooser(WebView webView,
                                             ValueCallback<Uri[]> callback,
                                             FileChooserParams fileChooserParams) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                    filePathCallback = null;
                }
                filePathCallback = callback;

                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);

                String[] acceptTypes = fileChooserParams != null ? fileChooserParams.getAcceptTypes() : null;
                List<String> validMimeTypes = new ArrayList<>();
                boolean hasUnmappedWildcard = false;
                if (acceptTypes != null) {
                    for (String rawType : acceptTypes) {
                        if (rawType == null) continue;
                        for (String token : rawType.split(",")) {
                            String t = token.trim().toLowerCase(Locale.US);
                            if (t.isEmpty()) continue;
                            if ("*/*".equals(t)) {
                                hasUnmappedWildcard = true;
                            } else if (t.startsWith(".")) {
                                String ext = t.substring(1);
                                String mapped = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                                if (mapped != null && mapped.contains("/")) {
                                    if (!validMimeTypes.contains(mapped)) validMimeTypes.add(mapped);
                                } else {
                                    hasUnmappedWildcard = true;
                                }
                            } else if (t.contains("/")) {
                                if (!validMimeTypes.contains(t)) validMimeTypes.add(t);
                            } else {
                                hasUnmappedWildcard = true;
                            }
                        }
                    }
                }
                if (hasUnmappedWildcard || validMimeTypes.isEmpty()) {
                    intent.setType("*/*");
                } else if (validMimeTypes.size() == 1) {
                    intent.setType(validMimeTypes.get(0));
                } else {
                    intent.setType("*/*");
                    intent.putExtra(Intent.EXTRA_MIME_TYPES,
                            validMimeTypes.toArray(new String[0]));
                }

                if (fileChooserParams != null
                        && fileChooserParams.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }

                try {
                    startActivityForResult(
                            Intent.createChooser(intent, "選擇檔案"),
                            FILE_CHOOSER_REQUEST_CODE
                    );
                    return true;
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this, "找不到檔案選擇器", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                fullscreenContainer.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                fullscreenContainer.setVisibility(View.VISIBLE);
                if (nativeNavBar != null) nativeNavBar.setVisibility(View.GONE);
                updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
                webView.setVisibility(View.GONE);
            }

            @Override
            public void onHideCustomView() {
                exitFullscreenView();
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimetype, long contentLength) {
                handleDownload(url, userAgent, contentDisposition, mimetype);
            }
        });
    }

    private boolean handleNavigationUri(Uri uri, boolean allowAuthInCurrent) {
        if (uri == null) return false;
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";

        if ("http".equals(scheme) || "https".equals(scheme)) {
            String host = uri.getHost();
            if (isInternalHost(host)) {
                return false;
            }
            if (allowAuthInCurrent && isAuthHost(host)) {
                return false;
            }
            if ("script.google.com".equalsIgnoreCase(host)
                    || "script.googleusercontent.com".equalsIgnoreCase(host)) {
                return false;
            }
            openExternalUri(uri);
            return true;
        }

        if ("about".equals(scheme) || "javascript".equals(scheme) || "data".equals(scheme) || "blob".equals(scheme)) {
            return false;
        }

        openExternalUri(uri);
        return true;
    }

    private boolean openPopupTransportWebView(Message resultMsg) {
        if (resultMsg == null || !(resultMsg.obj instanceof WebView.WebViewTransport)) {
            return false;
        }
        if (isFinishing() || isDestroyed()) {
            return false;
        }
        dismissPopupDialog();

        final WebView childWebView = new WebView(this);
        configureWebView(childWebView, true);
        popupWebView = childWebView;

        childWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request != null ? request.getUrl() : null;
                if (uri == null) return false;
                String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
                String host = uri.getHost();

                if (("http".equals(scheme) || "https".equals(scheme)) && isInternalHost(host)) {
                    if (webView != null) {
                        applyNetworkCacheMode(false);
                        webView.loadUrl(uri.toString());
                    }
                    mainHandler.post(MainActivity.this::dismissPopupDialog);
                    return true;
                }

                if (("http".equals(scheme) || "https".equals(scheme)) && isAuthHost(host)) {
                    ensurePopupDialogVisible(childWebView);
                    return false;
                }

                openExternalUri(uri);
                mainHandler.post(MainActivity.this::dismissPopupDialog);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (url == null) return;
                Uri uri = Uri.parse(url);
                String host = uri.getHost();
                if (isInternalHost(host)) {
                    view.stopLoading();
                    if (webView != null) {
                        applyNetworkCacheMode(false);
                        webView.loadUrl(url);
                    }
                    mainHandler.post(MainActivity.this::dismissPopupDialog);
                } else if (isAuthHost(host)) {
                    ensurePopupDialogVisible(childWebView);
                }
            }
        });

        childWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onCloseWindow(WebView window) {
                mainHandler.post(MainActivity.this::dismissPopupDialog);
            }
        });

        WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
        transport.setWebView(childWebView);
        resultMsg.sendToTarget();
        return true;
    }

    private void ensurePopupDialogVisible(WebView childWebView) {
        if (isFinishing() || isDestroyed() || childWebView == null) return;
        if (popupDialog != null && popupDialog.isShowing()) {
            return;
        }
        try {
            Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar);
            LinearLayout wrapper = new LinearLayout(this);
            wrapper.setOrientation(LinearLayout.VERTICAL);
            wrapper.setBackgroundColor(Color.parseColor("#0B132B"));
            if (Build.VERSION.SDK_INT >= 30) {
                Api30Helper.attachPaddingInsets(wrapper);
            }

            LinearLayout header = new LinearLayout(this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setBackgroundColor(Color.parseColor("#0B132B"));
            header.setPadding(dp(16), dp(12), dp(12), dp(12));

            TextView title = new TextView(this);
            title.setText("帳號登入驗證");
            title.setTextColor(Color.WHITE);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

            Button closeBtn = createStyledButton("關閉", "#334155", "#FFFFFF");
            closeBtn.setOnClickListener(v -> dismissPopupDialog());
            header.addView(closeBtn);

            wrapper.addView(header, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (childWebView.getParent() instanceof ViewGroup) {
                ((ViewGroup) childWebView.getParent()).removeView(childWebView);
            }
            wrapper.addView(childWebView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

            dialog.setContentView(wrapper);
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    Api33BackHelper.registerDialog(dialog, () -> {
                        if (popupWebView != null && popupWebView.canGoBack()) {
                            popupWebView.goBack();
                        } else {
                            dialog.dismiss();
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
            dialog.setOnKeyListener((d, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_BACK && event != null
                        && event.getAction() == KeyEvent.ACTION_UP) {
                    if (popupWebView != null && popupWebView.canGoBack()) {
                        popupWebView.goBack();
                        return true;
                    }
                }
                return false;
            });
            dialog.setOnDismissListener(d -> {
                destroyPopupWebView();
                popupDialog = null;
            });

            popupDialog = dialog;
            dialog.show();
        } catch (Throwable ignored) {
            popupDialog = null;
            destroyPopupWebView();
        }
    }

    private void destroyPopupWebView() {
        if (popupWebView != null) {
            try {
                if (popupWebView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) popupWebView.getParent()).removeView(popupWebView);
                }
                popupWebView.stopLoading();
                popupWebView.destroy();
            } catch (Throwable ignored) {
            }
            popupWebView = null;
        }
    }

    private void dismissPopupDialog() {
        if (popupDialog != null) {
            try {
                if (popupDialog.isShowing()) {
                    popupDialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            popupDialog = null;
        }
        destroyPopupWebView();
    }

    private void handleDownload(String url, String userAgent, String contentDisposition, String mimetype) {
        if (url == null || url.isEmpty()) return;
        Uri uri = Uri.parse(url);
        String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";

        if (host.endsWith("drive.google.com") || host.endsWith("docs.google.com")
                || (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))) {
            openExternalUri(uri);
            return;
        }

        try {
            DownloadManager.Request request = new DownloadManager.Request(uri);
            String filename = URLUtil.guessFileName(url, contentDisposition, mimetype);
            if (filename != null) {
                filename = filename.replaceAll("[\\\\/]+", "_").replace("..", "_").trim();
            }
            if (filename == null || filename.isEmpty()) {
                filename = "hyj_download";
            }
            request.setMimeType(mimetype);
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null) {
                request.addRequestHeader("cookie", cookies);
            }
            if (userAgent != null) {
                request.addRequestHeader("User-Agent", userAgent);
            }
            request.setTitle(filename);
            request.setDescription("正在下載檔案...");
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);

            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm != null) {
                dm.enqueue(request);
                Toast.makeText(this, "開始下載：" + filename, Toast.LENGTH_SHORT).show();
            } else {
                openExternalUri(uri);
            }
        } catch (Throwable e) {
            openExternalUri(uri);
        }
    }

    private void openExternalUri(Uri uri) {
        if (uri == null) return;
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"https".equals(scheme) && !"http".equals(scheme) && !"mailto".equals(scheme)) {
            Toast.makeText(this, "已阻擋不支援的外部連結類型", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "找不到可開啟此連結的應用程式", Toast.LENGTH_SHORT).show();
        }
    }

    private void flushCookiesSafely() {
        try {
            CookieManager.getInstance().flush();
        } catch (Throwable ignored) {
        }
    }

    private boolean isInternalHost(String host) {
        return host != null && INTERNAL_HOST.equalsIgnoreCase(host);
    }

    private boolean isAuthHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("accounts.google.com")
                || h.equals("accounts.youtube.com")
                || h.equals("myaccount.google.com")
                || h.equals("gds.google.com")
                || h.equals("consent.google.com")
                || h.endsWith(".accounts.google.com");
    }

    private boolean isHomeUrl(String url) {
        if (url == null) return true;
        String normalized = url.split("#")[0].split("\\?")[0];
        return normalized.equalsIgnoreCase(HOME_URL)
                || normalized.equalsIgnoreCase("https://ptuucd.github.io/create-by-hyj")
                || normalized.equalsIgnoreCase("https://ptuucd.github.io/create-by-hyj/index.html");
    }

    private boolean isPortalPath(String url) {
        if (url == null || url.isEmpty()) return true;
        try {
            Uri uri = Uri.parse(url);
            String path = uri.getPath();
            if (path == null || path.isEmpty() || "/".equals(path)) return true;
            String lower = path.toLowerCase(Locale.ROOT);
            return lower.equals("/create-by-hyj") || lower.startsWith("/create-by-hyj/");
        } catch (Throwable ignored) {
            return isHomeUrl(url);
        }
    }

    private boolean isAdminUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        try {
            Uri uri = Uri.parse(url);
            String path = uri.getPath();
            if (path == null) return false;
            String lower = path.toLowerCase(Locale.ROOT);
            return lower.endsWith("/admin.html") || lower.equals("/create-by-hyj/admin");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isSpaceUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        try {
            Uri uri = Uri.parse(url);
            String path = uri.getPath();
            if (path == null) return false;
            String lower = path.toLowerCase(Locale.ROOT);
            return lower.endsWith("/space.html") || lower.equals("/create-by-hyj/space");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void showErrorOverlay(String detail) {
        if (errorDetailText != null) {
            if (detail != null && !detail.isEmpty()) {
                errorDetailText.setText("請確認手機網路連線後再試一次\n(" + detail + ")");
            } else {
                errorDetailText.setText("請確認手機網路連線後再試一次。");
            }
        }
        if (errorOverlay != null) {
            errorOverlay.setVisibility(View.VISIBLE);
        }
        updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
    }

    private void hideErrorOverlay() {
        if (errorOverlay != null) {
            errorOverlay.setVisibility(View.GONE);
        }
        updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
    }

    private void exitFullscreenView() {
        if (customView == null) return;
        fullscreenContainer.removeView(customView);
        fullscreenContainer.setVisibility(View.GONE);
        if (nativeNavBar != null && splashDismissed
                && (scratchpadOverlay == null || scratchpadOverlay.getVisibility() != View.VISIBLE)) {
            nativeNavBar.setVisibility(View.VISIBLE);
        }
        if (webView != null) {
            webView.setVisibility(View.VISIBLE);
        }
        if (customViewCallback != null) {
            customViewCallback.onCustomViewHidden();
            customViewCallback = null;
        }
        customView = null;
        updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
    }

    private void setupBackNavigation() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                backInvokedCallback = Api33BackHelper.register(this, this::handleBackNavigation);
            } catch (Throwable ignored) {
            }
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        handleBackNavigation();
    }

    private void handleBackNavigation() {
        if (customView != null) {
            exitFullscreenView();
            return;
        }
        if (scratchpadOverlay != null && scratchpadOverlay.getVisibility() == View.VISIBLE) {
            hideScratchpad();
            return;
        }
        if (popupDialog != null && popupDialog.isShowing()) {
            if (popupWebView != null && popupWebView.canGoBack()) {
                popupWebView.goBack();
            } else {
                dismissPopupDialog();
            }
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        if (webView != null && !isHomeUrl(webView.getUrl())) {
            hideErrorOverlay();
            applyNetworkCacheMode(false);
            webView.loadUrl(HOME_URL);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressTime < BACK_EXIT_INTERVAL_MS) {
            finish();
        } else {
            lastBackPressTime = now;
            Toast.makeText(this, "再按一次返回鍵退出 HYJ 刷題", Toast.LENGTH_SHORT).show();
        }
    }

    private void captureBroadcastTapIntent(Intent intent) {
        if (intent == null) return;
        try {
            String noticeId = intent.getStringExtra(BroadcastNoticeManager.EXTRA_NOTICE_ID);
            if (noticeId == null || noticeId.trim().isEmpty()) return;
            String title = intent.getStringExtra(BroadcastNoticeManager.EXTRA_NOTICE_TITLE);
            String message = intent.getStringExtra(BroadcastNoticeManager.EXTRA_NOTICE_MESSAGE);
            String targetType = intent.getStringExtra(BroadcastNoticeManager.EXTRA_NOTICE_TARGET_TYPE);
            intent.removeExtra(BroadcastNoticeManager.EXTRA_NOTICE_ID);
            intent.removeExtra(BroadcastNoticeManager.EXTRA_NOTICE_TITLE);
            intent.removeExtra(BroadcastNoticeManager.EXTRA_NOTICE_MESSAGE);
            intent.removeExtra(BroadcastNoticeManager.EXTRA_NOTICE_TARGET_TYPE);
            enqueueBroadcastDetailSheet(noticeId.trim(), title, message, targetType);
        } catch (Throwable ignored) {
        }
    }

    private void enqueueBroadcastDetailSheet(String noticeId, String title, String message, String targetType) {
        if (noticeId == null || noticeId.trim().isEmpty()) return;
        String cleanId = noticeId.trim();
        for (String[] existing : pendingBroadcastQueue) {
            if (cleanId.equals(existing[0])) return;
        }
        pendingBroadcastQueue.add(new String[]{
                cleanId,
                title != null ? title : "系統廣播通知",
                message != null ? message : "",
                targetType != null ? targetType : "all"
        });
        if (splashDismissed) {
            flushPendingBroadcastSheet();
        }
    }

    private void flushPendingBroadcastSheet() {
        if (broadcastSheetShowing || pendingBroadcastQueue.isEmpty()) return;
        if (isFinishing() || isDestroyed()) return;
        String[] item = pendingBroadcastQueue.remove(0);
        showBroadcastDetailSheet(item[0], item[1], item[2], item[3]);
    }

    private void notifyWebViewBroadcastConfirmed(String noticeId) {
        if (webView == null || noticeId == null || noticeId.isEmpty() || !isCurrentWebViewInternal()) return;
        try {
            String quoted = JSONObject.quote(noticeId);
            String js = "(function(){try{"
                    + "var id=" + quoted + ";"
                    + "if(window.__hyjMarkNoticeConfirmed){window.__hyjMarkNoticeConfirmed(id);}"
                    + "var k='hyj_dismissed_notices_v1';"
                    + "var a=JSON.parse(localStorage.getItem(k)||'[]');"
                    + "if(!Array.isArray(a))a=[];"
                    + "if(a.indexOf(id)<0){a.push(id);localStorage.setItem(k,JSON.stringify(a.slice(-100)));}"
                    + "}catch(_){}})();";
            webView.evaluateJavascript(js, null);
        } catch (Throwable ignored) {
        }
    }

    private void showBroadcastDetailSheet(String noticeId, String titleText, String messageText, String targetType) {
        if (isFinishing() || isDestroyed()) return;
        if (BroadcastNoticeManager.isConfirmedLocally(this, noticeId)) {
            if (!pendingBroadcastQueue.isEmpty()) {
                mainHandler.postDelayed(this::flushPendingBroadcastSheet, 120L);
            }
            return;
        }
        broadcastSheetShowing = true;
        try {
            final boolean dark = darkModeEnabled;
            final boolean notifEnabled = BroadcastNoticeManager.hasNotificationPermission(this);

            Dialog sheet = new Dialog(this,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
            sheet.setCancelable(false);
            sheet.setCanceledOnTouchOutside(false);

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(20), dp(14), dp(20), dp(22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
            float r = dp(24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            if (dark) {
                bg.setStroke(dp(1), Color.argb(40, 226, 232, 240));
            }
            root.setBackground(bg);

            View handle = new View(this);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.parseColor(dark ? "#475569" : "#CBD5E1"));
            hBg.setCornerRadius(dp(99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(14);
            root.addView(handle, hLp);

            String badgeLabel = "specific".equalsIgnoreCase(targetType) ? "📩 專屬 App 廣播"
                    : ("registered".equalsIgnoreCase(targetType) ? "🎓 會員 App 廣播"
                    : ("guest".equalsIgnoreCase(targetType) ? "👋 訪客 App 廣播" : "📢 App 系統廣播"));
            TextView badge = new TextView(this);
            badge.setText(badgeLabel);
            badge.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setPadding(dp(10), dp(4), dp(10), dp(4));
            GradientDrawable bBg = new GradientDrawable();
            bBg.setColor(dark ? Color.argb(46, 59, 130, 246) : Color.parseColor("#DBEAFE"));
            bBg.setCornerRadius(dp(999));
            badge.setBackground(bBg);
            root.addView(badge, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView title = new TextView(this);
            title.setText(DiscordMarkdown.render(titleText != null && !titleText.trim().isEmpty() ? titleText.trim() : "系統廣播通知"));
            title.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = dp(10);
            tLp.bottomMargin = dp(12);
            root.addView(title, tLp);

            ScrollView msgScroll = new ScrollView(this);
            LinearLayout msgCard = new LinearLayout(this);
            msgCard.setOrientation(LinearLayout.VERTICAL);
            msgCard.setPadding(dp(14), dp(13), dp(14), dp(13));
            GradientDrawable mcBg = new GradientDrawable();
            mcBg.setColor(Color.parseColor(dark ? "#1A243C" : "#F8FAFC"));
            mcBg.setCornerRadius(dp(14));
            mcBg.setStroke(dp(1), dark ? Color.argb(34, 148, 163, 184) : Color.parseColor("#E2E8F0"));
            msgCard.setBackground(mcBg);

            TextView bodyTv = new TextView(this);
            bodyTv.setText(messageText != null && !messageText.trim().isEmpty()
                    ? DiscordMarkdown.render(messageText.trim())
                    : "（此則廣播無額外文字內容）");
            bodyTv.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#334155"));
            bodyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            bodyTv.setLineSpacing(dp(4), 1f);
            bodyTv.setTextIsSelectable(true);
            msgCard.addView(bodyTv);
            msgScroll.addView(msgCard);

            int maxMsgH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.34f);
            LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            msLp.bottomMargin = dp(12);
            root.addView(msgScroll, msLp);
            msgScroll.post(() -> {
                if (msgScroll.getHeight() > maxMsgH) {
                    ViewGroup.LayoutParams lp = msgScroll.getLayoutParams();
                    lp.height = maxMsgH;
                    msgScroll.setLayoutParams(lp);
                }
            });

            if (!notifEnabled) {
                LinearLayout warnBox = new LinearLayout(this);
                warnBox.setOrientation(LinearLayout.VERTICAL);
                warnBox.setPadding(dp(13), dp(11), dp(13), dp(11));
                GradientDrawable wBg = new GradientDrawable();
                wBg.setColor(dark ? Color.argb(38, 245, 158, 11) : Color.parseColor("#FFFBEB"));
                wBg.setCornerRadius(dp(14));
                wBg.setStroke(dp(1), dark ? Color.argb(95, 251, 191, 36) : Color.parseColor("#FCD34D"));
                warnBox.setBackground(wBg);

                TextView warnTv = new TextView(this);
                warnTv.setText("🔔 偵測到手機通知權限未開啟\n開啟後，系統發布重要公告與推播訊息時會直接送達手機通知列，不用打開 App 也能即時收到！");
                warnTv.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#92400E"));
                warnTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                warnTv.setLineSpacing(dp(2), 1f);
                warnBox.addView(warnTv);

                Button enableBtn = new Button(this);
                enableBtn.setText("🔔 立即開啟手機通知權限");
                enableBtn.setAllCaps(false);
                enableBtn.setTextColor(Color.WHITE);
                enableBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                enableBtn.setTypeface(Typeface.DEFAULT_BOLD);
                enableBtn.setPadding(dp(14), dp(9), dp(14), dp(9));
                enableBtn.setMinHeight(0);
                enableBtn.setMinimumHeight(0);
                enableBtn.setStateListAnimator(null);
                GradientDrawable ebBg = new GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{Color.parseColor("#D97706"), Color.parseColor("#F59E0B")}
                );
                ebBg.setCornerRadius(dp(999));
                enableBtn.setBackground(ebBg);
                enableBtn.setOnClickListener(v -> {
                    awaitingSettingsReturnForNotif = true;
                    BroadcastNoticeManager.requestNotificationPermissionOrSettings(
                            MainActivity.this, NOTIFICATION_PERM_REQUEST_CODE);
                });
                LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ebLp.topMargin = dp(9);
                warnBox.addView(enableBtn, ebLp);

                LinearLayout.LayoutParams wbLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                wbLp.bottomMargin = dp(12);
                root.addView(warnBox, wbLp);
            }

            Button okBtn = new Button(this);
            okBtn.setText("✓ 我收到了 / 我了解了");
            okBtn.setAllCaps(false);
            okBtn.setTextColor(Color.WHITE);
            okBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            okBtn.setTypeface(Typeface.DEFAULT_BOLD);
            okBtn.setPadding(dp(18), dp(12), dp(18), dp(12));
            okBtn.setMinHeight(0);
            okBtn.setMinimumHeight(0);
            okBtn.setStateListAnimator(null);
            GradientDrawable okBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
            );
            okBg.setCornerRadius(dp(999));
            okBtn.setBackground(okBg);
            okBtn.setOnClickListener(v -> {
                BroadcastNoticeManager.onNoticeConfirmedLocally(MainActivity.this, noticeId);
                BroadcastNoticeManager.dismissNoticeAsync(MainActivity.this, noticeId);
                notifyWebViewBroadcastConfirmed(noticeId);
                sheet.dismiss();
            });
            root.addView(okBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            sheet.setOnDismissListener(d -> {
                broadcastSheetShowing = false;
                if (!pendingBroadcastQueue.isEmpty()) {
                    mainHandler.postDelayed(this::flushPendingBroadcastSheet, 220L);
                }
            });

            sheet.setContentView(root);
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            if (isFinishing() || isDestroyed()) {
                broadcastSheetShowing = false;
                return;
            }
            trackDialog(sheet);
            sheet.show();
        } catch (Throwable ignored) {
            broadcastSheetShowing = false;
        }
    }

    private void maybePromptNotificationPermission() {
        if (isFinishing() || isDestroyed()) return;
        if (notificationGuideShownThisSession || broadcastSheetShowing) return;
        if (BroadcastNoticeManager.hasNotificationPermission(this)) return;
        try {
            // Re-prompt once per app launch whenever OS notification permission is still off
            // (no longer permanently suppressed by tapping "稍後再說").
            notificationGuideShownThisSession = true;
            showNotificationPermissionSheet();
        } catch (Throwable ignored) {
        }
    }

    private void showNotificationPermissionSheet() {
        try {
            final boolean dark = darkModeEnabled;
            Dialog sheet = new Dialog(this,
                    dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(20), dp(14), dp(20), dp(22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
            float r = dp(24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            if (dark) {
                bg.setStroke(dp(1), Color.argb(40, 226, 232, 240));
            }
            root.setBackground(bg);

            View handle = new View(this);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.parseColor(dark ? "#475569" : "#CBD5E1"));
            hBg.setCornerRadius(dp(99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(14);
            root.addView(handle, hLp);

            TextView badge = new TextView(this);
            badge.setText("🔔 通知權限設定");
            badge.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setPadding(dp(10), dp(4), dp(10), dp(4));
            GradientDrawable bBg = new GradientDrawable();
            bBg.setColor(dark ? Color.argb(44, 245, 158, 11) : Color.parseColor("#FEF3C7"));
            bBg.setCornerRadius(dp(999));
            badge.setBackground(bBg);
            root.addView(badge, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView title = new TextView(this);
            title.setText("開啟手機訊息通知，別漏接重要廣播！");
            title.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = dp(10);
            tLp.bottomMargin = dp(6);
            root.addView(title, tLp);

            TextView desc = new TextView(this);
            desc.setText("允許 HYJ 刷題傳送手機通知後，即可享有以下即時提醒服務：");
            desc.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.bottomMargin = dp(12);
            root.addView(desc, dLp);

            String[][] bullets = {
                    {"📢", "系統公告即時推播", "重要公告與系統通知直接以手機訊息通知送達，不再漏接"},
                    {"⏳", "段考倒數考前提醒", "考前幾天自動推送倒數通知，掌握最後衝刺節奏"},
                    {"⏰", "自訂刷題重複提醒", "時間到自動推播，未按「已完成」依間隔持續提醒"}
            };
            LinearLayout infoCard = new LinearLayout(this);
            infoCard.setOrientation(LinearLayout.VERTICAL);
            infoCard.setPadding(dp(14), dp(12), dp(14), dp(10));
            GradientDrawable icBg = new GradientDrawable();
            icBg.setColor(Color.parseColor(dark ? "#1A243C" : "#F8FAFC"));
            icBg.setCornerRadius(dp(15));
            icBg.setStroke(dp(1), dark ? Color.argb(32, 148, 163, 184) : Color.parseColor("#E2E8F0"));
            infoCard.setBackground(icBg);

            for (int i = 0; i < bullets.length; i++) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.TOP);

                TextView emo = new TextView(this);
                emo.setText(bullets[i][0]);
                emo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
                LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.WRAP_CONTENT);
                eLp.rightMargin = dp(8);
                row.addView(emo, eLp);

                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView bt = new TextView(this);
                bt.setText(bullets[i][1]);
                bt.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
                bt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                bt.setTypeface(Typeface.DEFAULT_BOLD);
                col.addView(bt);

                TextView bs = new TextView(this);
                bs.setText(bullets[i][2]);
                bs.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                bs.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                col.addView(bs);

                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i < bullets.length - 1) rLp.bottomMargin = dp(10);
                infoCard.addView(row, rLp);
            }
            LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            icLp.bottomMargin = dp(16);
            root.addView(infoCard, icLp);

            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);

            Button laterBtn = new Button(this);
            laterBtn.setText("稍後再說");
            laterBtn.setAllCaps(false);
            laterBtn.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
            laterBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            laterBtn.setTypeface(Typeface.DEFAULT_BOLD);
            laterBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
            laterBtn.setMinHeight(0);
            laterBtn.setMinimumHeight(0);
            laterBtn.setStateListAnimator(null);
            GradientDrawable lBg = new GradientDrawable();
            lBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
            lBg.setCornerRadius(dp(999));
            laterBtn.setBackground(lBg);
            laterBtn.setOnClickListener(v -> sheet.dismiss());
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.rightMargin = dp(10);
            btnRow.addView(laterBtn, lLp);

            Button allowBtn = new Button(this);
            allowBtn.setText("🔔 立即開啟通知權限");
            allowBtn.setAllCaps(false);
            allowBtn.setTextColor(Color.WHITE);
            allowBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            allowBtn.setTypeface(Typeface.DEFAULT_BOLD);
            allowBtn.setPadding(dp(18), dp(12), dp(18), dp(12));
            allowBtn.setMinHeight(0);
            allowBtn.setMinimumHeight(0);
            allowBtn.setStateListAnimator(null);
            GradientDrawable aBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
            );
            aBg.setCornerRadius(dp(999));
            allowBtn.setBackground(aBg);
            allowBtn.setOnClickListener(v -> {
                awaitingSettingsReturnForNotif = true;
                sheet.dismiss();
                BroadcastNoticeManager.requestNotificationPermissionOrSettings(
                        MainActivity.this, NOTIFICATION_PERM_REQUEST_CODE);
            });
            btnRow.addView(allowBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            root.addView(btnRow);

            ScrollView notifScroll = new ScrollView(this);
            notifScroll.addView(root);
            sheet.setContentView(BottomSheetDragHelper.wrap(sheet, notifScroll, false));
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            if (isFinishing() || isDestroyed()) return;
            trackDialog(sheet);
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    private void addNotificationPermissionAlertCard(LinearLayout parent, boolean dark, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? Color.argb(42, 245, 158, 11) : Color.parseColor("#FFFBEB"));
        bg.setCornerRadius(dp(15));
        bg.setStroke(dp(1), dark ? Color.argb(110, 251, 191, 36) : Color.parseColor("#FCD34D"));
        card.setBackground(bg);
        card.setOnClickListener(onClick);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView t1 = new TextView(this);
        t1.setText("🔔 尚未開啟手機通知權限");
        t1.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#92400E"));
        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText("開啟後才能即時收到 App 廣播通知、段考倒數與刷題提醒");
        t2.setTextColor(Color.parseColor(dark ? "#FCD34D" : "#B45309"));
        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        col.addView(t2, sLp);
        card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pill = new TextView(this);
        pill.setText("去開啟 ›");
        pill.setTextColor(Color.WHITE);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable pBg = new GradientDrawable();
        pBg.setColor(Color.parseColor("#D97706"));
        pBg.setCornerRadius(dp(999));
        pill.setBackground(pBg);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.leftMargin = dp(8);
        card.addView(pill, pLp);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(10);
        parent.addView(card, cLp);
    }

    private long lastNotifGrantedToastMs = 0L;

    private void onNotificationPermissionGranted() {
        long now = SystemClock.uptimeMillis();
        if (now - lastNotifGrantedToastMs < 3000L) return;
        lastNotifGrantedToastMs = now;
        try {
            getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_NOTIF_GUIDE_DISMISSED, false)
                    .apply();
        } catch (Throwable ignored) {
        }
        Toast.makeText(this, "✅ 已開啟手機通知權限！未來 App 廣播與提醒皆會即時推送通知", Toast.LENGTH_LONG).show();
        BroadcastNoticeManager.ensureNotificationChannel(this);
        BroadcastNoticeManager.schedulePeriodicPoll(this);
        BroadcastPushService.startIfAllowed(this);
        BroadcastNoticeManager.pollAsync(this);
    }

    private void triggerWebViewNoticeRefresh() {
        if (isFinishing() || isDestroyed()) return;
        try {
            if (webView != null && isCurrentWebViewInternal()) {
                webView.evaluateJavascript(
                        "if(window.HYJ_SYNC&&window.HYJ_SYNC.refreshNotices){window.HYJ_SYNC.refreshNotices(true);}",
                        null
                );
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == NotificationRestrictionGate.REQ_CODE_POST_NOTIFICATIONS) {
            boolean granted = (grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED)
                    || BroadcastNoticeManager.hasNotificationPermission(this);
            if (granted) {
                onNotificationPermissionGranted();
            }
            NotificationRestrictionGate.enforceIfNeeded(this);
            return;
        }
        if (requestCode == NOTIFICATION_PERM_REQUEST_CODE) {
            awaitingSettingsReturnForNotif = false;
            boolean granted = (grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED)
                    || BroadcastNoticeManager.hasNotificationPermission(this);
            if (granted) {
                onNotificationPermissionGranted();
            } else {
                Toast.makeText(this, "尚未開啟通知權限，可隨時於「工具 → 開啟通知權限」重新設定", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void openBackupRestoreSheet() {
        final Runnable showSheet = () -> {
            if (isFinishing() || isDestroyed()) return;
            BackupRestoreManager.showBackupRestoreSheet(this, darkModeEnabled,
                    new BackupRestoreManager.BackupHostCallbacks() {
                        @Override
                        public void onRequestSaveBackupFile(String suggestedFileName) {
                            try {
                                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                                intent.addCategory(Intent.CATEGORY_OPENABLE);
                                intent.setType("application/octet-stream");
                                intent.putExtra(Intent.EXTRA_TITLE, suggestedFileName);
                                startActivityForResult(intent, BACKUP_SAVE_REQUEST_CODE);
                            } catch (Throwable ignored) {
                                Toast.makeText(MainActivity.this,
                                        "找不到系統檔案儲存介面，請改用「傳到個人備份空間」", Toast.LENGTH_LONG).show();
                            }
                        }

                        @Override
                        public void onRequestPickRestoreFile() {
                            try {
                                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                                intent.addCategory(Intent.CATEGORY_OPENABLE);
                                // Keep */* without restrictive EXTRA_MIME_TYPES so .hyjbackup files are selectable across all OEM file pickers
                                intent.setType("*/*");
                                startActivityForResult(intent, BACKUP_RESTORE_REQUEST_CODE);
                            } catch (Throwable ignored) {
                                Toast.makeText(MainActivity.this, "找不到系統檔案選擇器", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
        };
        try {
            if (webView != null && isCurrentWebViewInternal()) {
                webView.evaluateJavascript(
                        "if(window.__hyjSyncAdmin)window.__hyjSyncAdmin();",
                        v -> mainHandler.postDelayed(showSheet, 40L)
                );
                return;
            }
        } catch (Throwable ignored) {
        }
        showSheet.run();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST_CODE) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                ClipData clipData = data.getClipData();
                if (clipData != null && clipData.getItemCount() > 0) {
                    List<Uri> validUris = new ArrayList<>();
                    for (int i = 0; i < clipData.getItemCount(); i++) {
                        ClipData.Item ci = clipData.getItemAt(i);
                        if (ci != null && ci.getUri() != null) {
                            validUris.add(ci.getUri());
                        }
                    }
                    if (!validUris.isEmpty()) {
                        results = validUris.toArray(new Uri[0]);
                    }
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        } else if (requestCode == BACKUP_SAVE_REQUEST_CODE) {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
            final Uri targetUri = data.getData();
            final Context appCtx = getApplicationContext();
            Thread t = new Thread(() -> {
                try {
                    BackupRestoreManager.writeBackupToUriOrThrow(appCtx, targetUri);
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        SoundFxManager.playQuizCorrect(MainActivity.this, 3);
                        int skippedImgs = BackupRestoreManager.getLastExportSkippedImageCount();
                        String okMsg = skippedImgs > 0
                                ? ("✅ 加密備份檔已儲存！（有 " + skippedImgs + " 張便利貼附圖超過 3MB 容量上限未封裝）")
                                : "✅ 帳號專屬加密備份檔已成功儲存！（僅限目前登入的 HYJ 帳號可解密還原）";
                        Toast.makeText(MainActivity.this, okMsg, Toast.LENGTH_LONG).show();
                    });
                } catch (final Throwable err) {
                    final String msg = err.getMessage() != null ? err.getMessage() : "儲存備份檔失敗，請再試一次";
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(MainActivity.this, "⚠️ " + msg, Toast.LENGTH_LONG).show();
                    });
                }
            }, "hyj-backup-export");
            t.setDaemon(true);
            t.start();
        } else if (requestCode == BACKUP_RESTORE_REQUEST_CODE) {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
            final Uri sourceUri = data.getData();
            final Context appCtx = getApplicationContext();
            Thread t = new Thread(() -> {
                try {
                    final BackupRestoreManager.ParsedBackup parsed =
                            BackupRestoreManager.readBackupFromUri(appCtx, sourceUri);
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        BackupRestoreManager.showRestoreConfirmSheet(
                                MainActivity.this, darkModeEnabled, parsed, () -> {
                                    loadUserPreferences();
                                    applyAppearanceMode();
                                    applyKeepScreenOn();
                                    updateReminderBadge();
                                    updateFloatingPetVisibility(webView != null ? webView.getUrl() : null);
                                });
                    });
                } catch (final Throwable err) {
                    final String msg = err.getMessage() != null ? err.getMessage() : "無法讀取或驗證備份檔案";
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(MainActivity.this, "⚠️ " + msg, Toast.LENGTH_LONG).show();
                    });
                }
            }, "hyj-backup-import");
            t.setDaemon(true);
            t.start();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    void onCloudStateRestored() {
        try {
            loadUserPreferences();
            applyAppearanceMode();
            applyKeepScreenOn();
            updateReminderBadge();
            if (webView != null) {
                String currentUrl = webView.getUrl();
                if (currentUrl != null) {
                    injectHomeCountdownWidget(webView, currentUrl);
                    updateFloatingPetVisibility(currentUrl);
                }
            }
            HYJHomeWidgetProvider.requestUpdate(this);
            HYJTimetableWidgetProvider.requestUpdate(this);
            HYJMiniWidgetProvider.requestUpdate(this);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        UpdateChecker.startForegroundMonitor(this, hasUpdate -> {
            if (nativeNavBar != null) {
                nativeNavBar.setUpdateAvailableDot(hasUpdate);
            }
        });
        if (splashDismissed) {
            NotificationRestrictionGate.enforceIfNeeded(this);
        }
        CloudSyncManager.startForegroundSyncMonitor(this);
        if (StudyStatsManager.onSessionResume(this)) {
            firstCheckInTodayPending = true;
        }
        maybeShowDailyCheckInToast();
        updateReminderBadge();
        if (awaitingSettingsReturnForNotif) {
            awaitingSettingsReturnForNotif = false;
            if (BroadcastNoticeManager.hasNotificationPermission(this)) {
                onNotificationPermissionGranted();
            }
        }
        BroadcastNoticeManager.schedulePeriodicPoll(this);
        BroadcastPushService.startIfAllowed(this);
        BroadcastNoticeManager.setForegroundNewNoticeListener(() ->
                mainHandler.post(this::triggerWebViewNoticeRefresh));
        if (splashDismissed) {
            flushPendingBroadcastSheet();
            if (pendingWidgetFortuneWheel || pendingWidgetBlindBox || pendingWidgetHubTab >= 0) {
                flushPendingWidgetDeepLink();
            }
        }
        if (nativeNavBar != null) {
            nativeNavBar.setActiveTab(NativeNavBarView.TAB_HOME);
        }
        if (webView != null) {
            webView.onResume();
            String currentUrl = webView.getUrl();
            if (currentUrl != null) {
                injectHomeCountdownWidget(webView, currentUrl);
                updateFloatingPetVisibility(currentUrl);
            }
            mainHandler.postDelayed(this::triggerWebViewNoticeRefresh, 600L);
        }
        HYJHomeWidgetProvider.requestUpdate(this);
        HYJTimetableWidgetProvider.requestUpdate(this);
    }

    @Override
    protected void onPause() {
        UpdateChecker.stopForegroundMonitor(this);
        CloudSyncManager.stopForegroundSyncMonitor(this);
        CloudSyncManager.scheduleAutoUpload(this);
        BroadcastNoticeManager.setForegroundNewNoticeListener(null);
        StudyStatsManager.onSessionPause(this);
        HYJHomeWidgetProvider.requestUpdate(this);
        HYJTimetableWidgetProvider.requestUpdate(this);
        flushCookiesSafely();
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (splashOverlay != null) {
            splashOverlay.animate().cancel();
            splashOverlay.stopAnimation();
            splashOverlay = null;
        }
        if (nativeNavBar != null) {
            nativeNavBar.animate().cancel();
        }
        if (floatingPetOverlay != null) {
            floatingPetOverlay.animate().cancel();
        }
        if (scratchpadOverlay != null) {
            scratchpadOverlay.animate().cancel();
        }
        if (Build.VERSION.SDK_INT >= 33 && backInvokedCallback != null) {
            try {
                Api33BackHelper.unregister(this, backInvokedCallback);
            } catch (Throwable ignored) {
            }
            backInvokedCallback = null;
        }
        dismissPopupDialog();
        for (Dialog d : new ArrayList<>(openDialogs)) {
            try {
                if (d != null && d.isShowing()) {
                    d.dismiss();
                }
            } catch (Throwable ignored) {
            }
        }
        openDialogs.clear();
        if (filePathCallback != null) {
            filePathCallback.onReceiveValue(null);
            filePathCallback = null;
        }
        if (webView != null) {
            try {
                if (webView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) webView.getParent()).removeView(webView);
                }
                webView.stopLoading();
                webView.destroy();
            } catch (Throwable ignored) {
            }
            webView = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    /**
     * Isolated API 30+ (Android 11+) helpers so older ART versions never touch API 30 classes.
     */
    private static final class Api30Helper {
        static void configureSystemBars(Window window, View decorView, boolean lightNavIcons) {
            window.setDecorFitsSystemWindows(false);
            applyBarAppearance(window, lightNavIcons);
            decorView.post(() -> {
                try {
                    applyBarAppearance(window, lightNavIcons);
                } catch (Throwable ignored) {
                }
            });
        }

        private static void applyBarAppearance(Window window, boolean lightNavIcons) {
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

        interface ImeVisibilityListener {
            void onImeVisibilityChanged(boolean visible);
        }

        static void attachRootInsets(View rootLayout,
                                     View topInsetSpacer,
                                     View bottomInsetSpacer,
                                     View contentFrame,
                                     ImeVisibilityListener imeListener) {
            rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());

                int top = sys.top;
                int bottom = Math.max(sys.bottom, ime.bottom);
                if (imeListener != null) {
                    imeListener.onImeVisibilityChanged(ime.bottom > sys.bottom);
                }

                ViewGroup.LayoutParams topLp = topInsetSpacer.getLayoutParams();
                if (topLp != null && topLp.height != top) {
                    topLp.height = top;
                    topInsetSpacer.setLayoutParams(topLp);
                }

                ViewGroup.LayoutParams botLp = bottomInsetSpacer.getLayoutParams();
                if (botLp != null && botLp.height != bottom) {
                    botLp.height = bottom;
                    bottomInsetSpacer.setLayoutParams(botLp);
                }

                if (contentFrame.getPaddingLeft() != sys.left || contentFrame.getPaddingRight() != sys.right) {
                    contentFrame.setPadding(sys.left, 0, sys.right, 0);
                }
                return insets;
            });
            rootLayout.requestApplyInsets();
        }

        static void attachPaddingInsets(View view) {
            view.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(sys.left, sys.top, sys.right, Math.max(sys.bottom, ime.bottom));
                return insets;
            });
        }
    }

    /**
     * Isolated API 33+ (Android 13+) back navigation helper so Android 7-12 never loads OnBackInvokedCallback.
     */
    private static final class Api33BackHelper {
        static Object register(Activity activity, Runnable onBack) {
            OnBackInvokedCallback callback = onBack::run;
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return callback;
        }

        static void registerDialog(Dialog dialog, Runnable onBack) {
            OnBackInvokedCallback cb = onBack::run;
            dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
        }

        static void unregister(Activity activity, Object callback) {
            if (callback instanceof OnBackInvokedCallback) {
                activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (OnBackInvokedCallback) callback);
            }
        }
    }
}

package io.github.ptuucd.hyjquiz;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final String HOME_URL = "https://ptuucd.github.io/create-by-hyj/";
    private static final String INTERNAL_HOST = "ptuucd.github.io";
    private static final int FILE_CHOOSER_REQUEST_CODE = 1001;
    private static final long BACK_EXIT_INTERVAL_MS = 2000L;
    private static final long SPLASH_MIN_MS = 1650L;
    private static final long SPLASH_MAX_MS = 2800L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private LinearLayout rootLayout;
    private View topInsetSpacer;
    private View bottomInsetSpacer;
    private FrameLayout contentFrame;
    private PullToRefreshLayout pullToRefreshLayout;
    private WebView webView;
    private ProgressBar progressBar;
    private LinearLayout errorOverlay;
    private TextView errorDetailText;
    private volatile boolean innerContainerScrolled = false;

    // Branded EE Lightning Strike Splash Screen overlay
    private SplashAnimationView splashOverlay;
    private long splashStartMs = 0L;
    private boolean splashDismissed = false;
    private final Runnable splashForceHideRunnable = this::dismissSplashNow;

    // Draggable floating reminder/tools FAB with pending counter badge
    private FrameLayout reminderFab;
    private TextView reminderBadgeText;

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
            boolean showSplash = (savedInstanceState == null);

            // 1. Build UI and call setContentView() FIRST so DecorView is initialized
            //    before accessing WindowInsetsController (prevents Android 11+ NPE on launch).
            buildUi(showSplash);

            // 2. Configure status/navigation bars and edge-to-edge insets after DecorView exists.
            configureSystemBars();
            setupInsets();

            // 3. Configure WebView, smart offline cache, and back navigation.
            configureWebView(webView, false);
            setupWebViewClients();
            setupBackNavigation();
            applyNetworkCacheMode(true);

            // 4. Restore reminder schedules & schedule silent update check.
            ReminderManager.ensureNotificationChannel(this);
            ReminderManager.rescheduleAll(this);
            updateReminderBadge();

            if (savedInstanceState != null) {
                webView.restoreState(savedInstanceState);
            } else {
                String initialUrl = extractAllowedStartUrl(getIntent());
                webView.loadUrl(initialUrl);
            }

            mainHandler.postDelayed(() -> UpdateChecker.checkForUpdate(MainActivity.this, false), 2600L);
        } catch (Throwable t) {
            showFatalFallbackUi(t);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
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

            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.parseColor("#0B132B"));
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
            // Never block app launch due to OEM system bar quirks
        }
    }

    private void buildUi(boolean showSplash) {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(Color.parseColor("#0B132B"));

        topInsetSpacer = new View(this);
        topInsetSpacer.setBackgroundColor(Color.parseColor("#0B132B"));
        rootLayout.addView(topInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        contentFrame = new FrameLayout(this);
        contentFrame.setBackgroundColor(Color.parseColor("#F8FAFC"));
        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        rootLayout.addView(contentFrame, contentParams);

        pullToRefreshLayout = new PullToRefreshLayout(this);
        pullToRefreshLayout.setBackgroundColor(Color.parseColor("#F8FAFC"));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#F8FAFC"));
        pullToRefreshLayout.setContentView(webView);
        pullToRefreshLayout.setCanScrollUpCallback(() ->
                webView == null
                        || customView != null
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

        // Compact draggable Reminder & Tools floating button (bottom-left to avoid web bottom-right sync button)
        reminderFab = buildReminderFab();
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(54), dp(54));
        fabLp.gravity = Gravity.BOTTOM | Gravity.START;
        fabLp.leftMargin = dp(12);
        fabLp.bottomMargin = dp(18);
        contentFrame.addView(reminderFab, fabLp);

        // Fullscreen container for HTML5 video
        fullscreenContainer = new FrameLayout(this);
        fullscreenContainer.setBackgroundColor(Color.BLACK);
        fullscreenContainer.setVisibility(View.GONE);
        contentFrame.addView(fullscreenContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Branded EE Lightning Strike Splash Screen overlay (cold launch only)
        if (showSplash) {
            topInsetSpacer.setBackgroundColor(Color.parseColor("#070C1D"));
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
                : Color.parseColor("#F8FAFC"));
        rootLayout.addView(bottomInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        setContentView(rootLayout);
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
            topInsetSpacer.setBackgroundColor(Color.parseColor("#0B132B"));
        }
        if (bottomInsetSpacer != null) {
            bottomInsetSpacer.setBackgroundColor(Color.parseColor("#F8FAFC"));
        }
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
                    WhatsNewDialog.showIfNeeded(MainActivity.this, MainActivity.this::openReminderManager);
                })
                .start();
    }

    @SuppressLint("ClickableViewAccessibility")
    private FrameLayout buildReminderFab() {
        FrameLayout container = new FrameLayout(this);
        container.setClipChildren(false);
        container.setClipToPadding(false);

        TextView circle = new TextView(this);
        circle.setText("⏰");
        circle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        circle.setGravity(Gravity.CENTER);
        circle.setElevation(dp(8));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#1E3A8A"), Color.parseColor("#0B132B")}
        );
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(dp(2), Color.parseColor("#FACC15"));
        circle.setBackground(bg);

        FrameLayout.LayoutParams circleLp = new FrameLayout.LayoutParams(dp(46), dp(46));
        circleLp.gravity = Gravity.BOTTOM | Gravity.START;
        container.addView(circle, circleLp);

        reminderBadgeText = new TextView(this);
        reminderBadgeText.setTextColor(Color.WHITE);
        reminderBadgeText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        reminderBadgeText.setTypeface(Typeface.DEFAULT_BOLD);
        reminderBadgeText.setGravity(Gravity.CENTER);
        reminderBadgeText.setElevation(dp(10));
        reminderBadgeText.setPadding(dp(4), 0, dp(4), 0);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(999));
        badgeBg.setColor(Color.parseColor("#EF4444"));
        badgeBg.setStroke(dp(1), Color.WHITE);
        reminderBadgeText.setBackground(badgeBg);
        reminderBadgeText.setVisibility(View.GONE);

        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(19));
        badgeLp.gravity = Gravity.TOP | Gravity.END;
        container.addView(reminderBadgeText, badgeLp);

        // Tap = open Reminder screen, Long-press = quick tools sheet, Drag = reposition to screen edge
        final int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        final float[] touchState = new float[6]; // downRawX, downRawY, startX, startY, movedFlag, longPressedFlag
        final Runnable longPressRunnable = () -> {
            if (touchState[4] < 0.5f) {
                touchState[5] = 1f;
                container.animate().scaleX(1f).scaleY(1f).setDuration(100).start();
                showQuickToolsSheet();
            }
        };

        container.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touchState[0] = event.getRawX();
                    touchState[1] = event.getRawY();
                    touchState[2] = v.getX();
                    touchState[3] = v.getY();
                    touchState[4] = 0f;
                    touchState[5] = 0f;
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start();
                    mainHandler.postDelayed(longPressRunnable, 480L);
                    return true;

                case MotionEvent.ACTION_MOVE: {
                    float dx = event.getRawX() - touchState[0];
                    float dy = event.getRawY() - touchState[1];
                    if (Math.hypot(dx, dy) > touchSlop) {
                        touchState[4] = 1f;
                        mainHandler.removeCallbacks(longPressRunnable);
                    }
                    if (touchState[4] > 0.5f && touchState[5] < 0.5f && contentFrame != null) {
                        float maxX = Math.max(0f, contentFrame.getWidth() - v.getWidth());
                        float maxY = Math.max(0f, contentFrame.getHeight() - v.getHeight());
                        float newX = Math.max(0f, Math.min(maxX, touchState[2] + dx));
                        float newY = Math.max(0f, Math.min(maxY, touchState[3] + dy));
                        v.setX(newX);
                        v.setY(newY);
                    }
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mainHandler.removeCallbacks(longPressRunnable);
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    if (touchState[5] > 0.5f) {
                        return true;
                    }
                    if (touchState[4] < 0.5f && event.getActionMasked() == MotionEvent.ACTION_UP) {
                        openReminderManager();
                    } else if (contentFrame != null) {
                        float centerX = v.getX() + v.getWidth() / 2f;
                        float targetX = centerX < (contentFrame.getWidth() / 2f)
                                ? dp(10)
                                : Math.max(dp(10), contentFrame.getWidth() - v.getWidth() - dp(10));
                        v.animate()
                                .x(targetX)
                                .setDuration(200)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                    }
                    return true;
            }
            return false;
        });

        return container;
    }

    private void showQuickToolsSheet() {
        try {
            Dialog sheet = new Dialog(this, android.R.style.Theme_Material_Light_Dialog);
            sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(20), dp(12), dp(20), dp(20));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            float r = dp(24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            root.setBackground(bg);

            View handle = new View(this);
            GradientDrawable hBg = new GradientDrawable();
            hBg.setColor(Color.parseColor("#CBD5E1"));
            hBg.setCornerRadius(dp(99));
            handle.setBackground(hBg);
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(40), dp(4));
            hLp.gravity = Gravity.CENTER_HORIZONTAL;
            hLp.bottomMargin = dp(14);
            root.addView(handle, hLp);

            TextView title = new TextView(this);
            title.setText("⚡ HYJ 快捷工具");
            title.setTextColor(Color.parseColor("#0F172A"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.bottomMargin = dp(12);
            root.addView(title, tLp);

            addQuickToolItem(root, "⏰ 自訂提醒與通知設定", "管理單次、每週與未完成重複提醒", v -> {
                sheet.dismiss();
                openReminderManager();
            });
            addQuickToolItem(root, "🏠 回到 HYJ 刷題首頁", "快速返回主入口網站", v -> {
                sheet.dismiss();
                if (webView != null) {
                    hideErrorOverlay();
                    applyNetworkCacheMode(false);
                    webView.loadUrl(HOME_URL);
                }
            });
            addQuickToolItem(root, "🔄 重新整理目前頁面", "載入最新題庫與公告內容", v -> {
                sheet.dismiss();
                if (webView != null) {
                    hideErrorOverlay();
                    applyNetworkCacheMode(true);
                    webView.reload();
                }
            });
            addQuickToolItem(root, "⬆️ 檢查 App 更新", "目前版本 v" + UpdateChecker.getCurrentVersionName(this), v -> {
                sheet.dismiss();
                UpdateChecker.checkForUpdate(this, true);
            });
            addQuickToolItem(root, "✨ 更新內容與 App 專屬特色", "查看 v" + UpdateChecker.getCurrentVersionName(this) + " 新功能介紹", v -> {
                sheet.dismiss();
                WhatsNewDialog.showManual(this, this::openReminderManager);
            });

            sheet.setContentView(root);
            Window w = sheet.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setGravity(Gravity.BOTTOM);
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            sheet.show();
        } catch (Throwable ignored) {
        }
    }

    private void addQuickToolItem(LinearLayout parent, String titleText, String subText, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#F8FAFC"));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
        row.setBackground(bg);
        row.setOnClickListener(click);

        TextView tv1 = new TextView(this);
        tv1.setText(titleText);
        tv1.setTextColor(Color.parseColor("#0F172A"));
        tv1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv1.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(tv1);

        TextView tv2 = new TextView(this);
        tv2.setText(subText);
        tv2.setTextColor(Color.parseColor("#64748B"));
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

    private void openReminderManager() {
        try {
            Intent intent = new Intent(this, ReminderActivity.class);
            startActivity(intent);
        } catch (Throwable e) {
            Toast.makeText(this, "無法開啟刷題提醒介面", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateReminderBadge() {
        if (reminderBadgeText == null) return;
        try {
            int pending = ReminderManager.countPendingReminders(this);
            if (pending > 0) {
                reminderBadgeText.setText(pending > 9 ? "9+" : String.valueOf(pending));
                reminderBadgeText.setVisibility(View.VISIBLE);
            } else {
                reminderBadgeText.setVisibility(View.GONE);
            }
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
        container.setBackgroundColor(Color.parseColor("#F8FAFC"));
        int pad = dp(28);
        container.setPadding(pad, pad, pad, pad);

        ImageView icon = new ImageView(this);
        try {
            icon.setImageResource(R.drawable.splash_logo);
        } catch (Throwable ignored) {
        }
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(78), dp(78));
        iconParams.bottomMargin = dp(18);
        container.addView(icon, iconParams);

        TextView title = new TextView(this);
        title.setText("目前無法連線到 HYJ 刷題網站");
        title.setTextColor(Color.parseColor("#0F172A"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.bottomMargin = dp(8);
        container.addView(title, titleParams);

        errorDetailText = new TextView(this);
        errorDetailText.setText("請確認手機網路連線後再試一次。");
        errorDetailText.setTextColor(Color.parseColor("#64748B"));
        errorDetailText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        errorDetailText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        detailParams.bottomMargin = dp(24);
        container.addView(errorDetailText, detailParams);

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
        retryParams.rightMargin = dp(12);
        btnRow.addView(retryBtn, retryParams);

        Button homeBtn = createStyledButton("回到首頁", "#E2E8F0", "#1E293B");
        homeBtn.setOnClickListener(v -> {
            hideErrorOverlay();
            applyNetworkCacheMode(true);
            if (webView != null) {
                webView.loadUrl(HOME_URL);
            }
        });
        btnRow.addView(homeBtn);

        container.addView(btnRow);
        return container;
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
        bg.setCornerRadius(dp(10));
        btn.setBackground(bg);
        btn.setStateListAnimator(null);
        return btn;
    }

    private void setupInsets() {
        // Only Android 11+ (API 30+) runs edge-to-edge (setDecorFitsSystemWindows(false));
        // Android 7-10 fits system windows natively via windowSoftInputMode=adjustResize.
        if (Build.VERSION.SDK_INT >= 30) {
            Api30Helper.attachRootInsets(rootLayout, topInsetSpacer, bottomInsetSpacer, contentFrame);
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
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(!isPopup);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        // Clean User-Agent by removing the embedded WebView marker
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

    private final class RefreshScrollBridge {
        @JavascriptInterface
        public void setInnerScrolled(boolean scrolled) {
            innerContainerScrolled = scrolled;
        }

        @JavascriptInterface
        public void checkForUpdate() {
            mainHandler.post(() -> UpdateChecker.checkForUpdate(MainActivity.this, true));
        }

        @JavascriptInterface
        public void openReminders() {
            mainHandler.post(MainActivity.this::openReminderManager);
        }
    }

    private void injectNestedScrollDetector(WebView view, String url) {
        if (view == null || url == null) return;
        try {
            Uri uri = Uri.parse(url);
            if (!isInternalHost(uri.getHost())) return;
            boolean onHome = isHomeUrl(url);
            String homeButtonsJs = onHome
                    ? ("var act=document.querySelector('.header-actions');"
                    + "if(act&&!document.getElementById('hyj-app-update-btn')){"
                    + "var rBtn=document.createElement('button');rBtn.type='button';rBtn.id='hyj-app-reminder-btn';"
                    + "rBtn.className='header-btn header-btn-accent';rBtn.textContent='⏰ 自訂提醒';"
                    + "rBtn.onclick=function(){if(window.HYJAppBridge)window.HYJAppBridge.openReminders();};"
                    + "var uBtn=document.createElement('button');uBtn.type='button';uBtn.id='hyj-app-update-btn';"
                    + "uBtn.className='header-btn';uBtn.style.borderColor='rgba(250,204,21,0.55)';uBtn.style.background='rgba(250,204,21,0.14)';uBtn.style.color='#FEF08A';uBtn.style.fontWeight='600';"
                    + "uBtn.textContent='⬆️ 檢查更新';"
                    + "uBtn.onclick=function(){if(window.HYJAppBridge)window.HYJAppBridge.checkForUpdate();};"
                    + "act.appendChild(rBtn);act.appendChild(uBtn);}")
                    : "";
            String js = "(function(){"
                    + "if(!document.getElementById('hyj-app-polish-css')){"
                    + "var st=document.createElement('style');st.id='hyj-app-polish-css';"
                    + "st.textContent="
                    + "'html,body{overscroll-behavior-y:none;-webkit-tap-highlight-color:rgba(37,99,235,0.12);scroll-behavior:smooth;}'"
                    + "+'button,.btn,.cat-btn,.header-btn,.bookmark-btn{-webkit-user-select:none;user-select:none;transition:transform 0.12s ease,opacity 0.12s ease,box-shadow 0.15s ease !important;}'"
                    + "+'button:active,.btn:active,.cat-btn:active,.header-btn:active{transform:scale(0.965) !important;opacity:0.92 !important;}'"
                    + "+'.post-card,.portal-lb-card,.timeline-item{border-radius:16px !important;box-shadow:0 4px 16px rgba(15,23,42,0.06) !important;}'"
                    + "+'header{background:linear-gradient(135deg,#0B132B 0%,#16285A 100%) !important;}';"
                    + "(document.head||document.documentElement).appendChild(st);}"
                    + homeButtonsJs
                    + "if(window.__hyjPtrBound)return;window.__hyjPtrBound=true;"
                    + "window.addEventListener('touchstart',function(e){"
                    + "try{"
                    + "var s=false,el=e.target;"
                    + "while(el&&el!==document.body&&el!==document.documentElement){"
                    + "if(el.scrollTop>0||el.isContentEditable){s=true;break;}"
                    + "el=el.parentElement;}"
                    + "if(window.HYJRefreshBridge)window.HYJRefreshBridge.setInnerScrolled(s);"
                    + "}catch(_){}"
                    + "},{passive:true,capture:true});"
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
                scheduleDismissSplash();
                injectNestedScrollDetector(view, url);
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
                    // Ignore cancellation errors triggered by quick link clicks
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
                if (acceptTypes != null) {
                    for (String type : acceptTypes) {
                        if (type != null && !type.trim().isEmpty()) {
                            validMimeTypes.add(type.trim());
                        }
                    }
                }
                if (validMimeTypes.size() == 1) {
                    intent.setType(validMimeTypes.get(0));
                } else {
                    intent.setType("*/*");
                    if (validMimeTypes.size() > 1) {
                        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                                validMimeTypes.toArray(new String[0]));
                    }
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
                if (reminderFab != null) reminderFab.setVisibility(View.GONE);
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
                return false; // Stay inside main WebView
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
                    // Open HYJ quiz links right inside the main app WebView!
                    if (webView != null) {
                        applyNetworkCacheMode(false);
                        webView.loadUrl(uri.toString());
                    }
                    dismissPopupDialog();
                    return true;
                }

                if (("http".equals(scheme) || "https".equals(scheme)) && isAuthHost(host)) {
                    ensurePopupDialogVisible(childWebView);
                    return false;
                }

                // External link (e.g. Google Drive) -> open in system app/browser
                openExternalUri(uri);
                dismissPopupDialog();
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
                    dismissPopupDialog();
                } else if (isAuthHost(host)) {
                    ensurePopupDialogVisible(childWebView);
                }
            }
        });

        childWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onCloseWindow(WebView window) {
                dismissPopupDialog();
            }
        });

        WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
        transport.setWebView(childWebView);
        resultMsg.sendToTarget();
        return true;
    }

    private void ensurePopupDialogVisible(WebView childWebView) {
        if (popupDialog != null && popupDialog.isShowing()) {
            return;
        }
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setBackgroundColor(Color.parseColor("#0F172A"));
        if (Build.VERSION.SDK_INT >= 30) {
            Api30Helper.attachPaddingInsets(wrapper);
        }

        // Top bar with title and close button
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Color.parseColor("#0F172A"));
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
        dialog.setOnDismissListener(d -> {
            destroyPopupWebView();
            popupDialog = null;
        });

        popupDialog = dialog;
        dialog.show();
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

        // Google Drive downloads are best opened by the Drive app or Chrome
        if (host.endsWith("drive.google.com") || host.endsWith("docs.google.com")
                || (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))) {
            openExternalUri(uri);
            return;
        }

        try {
            DownloadManager.Request request = new DownloadManager.Request(uri);
            String filename = URLUtil.guessFileName(url, contentDisposition, mimetype);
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
    }

    private void hideErrorOverlay() {
        if (errorOverlay != null) {
            errorOverlay.setVisibility(View.GONE);
        }
    }

    private void exitFullscreenView() {
        if (customView == null) return;
        fullscreenContainer.removeView(customView);
        fullscreenContainer.setVisibility(View.GONE);
        if (reminderFab != null) reminderFab.setVisibility(View.VISIBLE);
        if (webView != null) {
            webView.setVisibility(View.VISIBLE);
        }
        if (customViewCallback != null) {
            customViewCallback.onCustomViewHidden();
            customViewCallback = null;
        }
        customView = null;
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

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST_CODE) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                ClipData clipData = data.getClipData();
                if (clipData != null && clipData.getItemCount() > 0) {
                    results = new Uri[clipData.getItemCount()];
                    for (int i = 0; i < clipData.getItemCount(); i++) {
                        results[i] = clipData.getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateReminderBadge();
        if (webView != null) {
            webView.onResume();
        }
    }

    @Override
    protected void onPause() {
        flushCookiesSafely();
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (Build.VERSION.SDK_INT >= 33 && backInvokedCallback != null) {
            try {
                Api33BackHelper.unregister(this, backInvokedCallback);
            } catch (Throwable ignored) {
            }
            backInvokedCallback = null;
        }
        dismissPopupDialog();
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
        static void configureSystemBars(Window window, View decorView) {
            window.setDecorFitsSystemWindows(false);
            applyBarAppearance(window);
            decorView.post(() -> {
                try {
                    applyBarAppearance(window);
                } catch (Throwable ignored) {
                }
            });
        }

        private static void applyBarAppearance(Window window) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                );
            }
        }

        static void attachRootInsets(View rootLayout,
                                     View topInsetSpacer,
                                     View bottomInsetSpacer,
                                     View contentFrame) {
            rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());

                int top = sys.top;
                int bottom = Math.max(sys.bottom, ime.bottom);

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

        static void unregister(Activity activity, Object callback) {
            if (callback instanceof OnBackInvokedCallback) {
                activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (OnBackInvokedCallback) callback);
            }
        }
    }
}

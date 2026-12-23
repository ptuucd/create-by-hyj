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
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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

    private LinearLayout rootLayout;
    private View topInsetSpacer;
    private View bottomInsetSpacer;
    private FrameLayout contentFrame;
    private WebView webView;
    private ProgressBar progressBar;
    private LinearLayout errorOverlay;
    private TextView errorDetailText;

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
    private OnBackInvokedCallback backInvokedCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        configureSystemBars();
        buildUi();
        configureWebView(webView, false);
        setupWebViewClients();
        setupInsets();
        setupBackNavigation();

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            String initialUrl = extractAllowedStartUrl(getIntent());
            webView.loadUrl(initialUrl);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String targetUrl = extractAllowedStartUrl(intent);
        if (webView != null && intent != null && intent.getDataString() != null) {
            hideErrorOverlay();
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
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.parseColor("#0F172A"));
        window.setNavigationBarColor(Color.parseColor("#F8FAFC"));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                // Dark status bar -> light icons (0); light nav bar -> dark icons
                controller.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                );
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            View decor = window.getDecorView();
            int flags = decor.getSystemUiVisibility();
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility(flags);
        }
    }

    private void buildUi() {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(Color.parseColor("#0F172A"));

        topInsetSpacer = new View(this);
        topInsetSpacer.setBackgroundColor(Color.parseColor("#0F172A"));
        rootLayout.addView(topInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        contentFrame = new FrameLayout(this);
        contentFrame.setBackgroundColor(Color.parseColor("#F8FAFC"));
        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        rootLayout.addView(contentFrame, contentParams);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#F8FAFC"));
        contentFrame.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Slim horizontal loading progress bar at top of content
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressDrawable(getResources().getDrawable(R.drawable.progress_bar_blue, getTheme()));
        progressBar.setVisibility(View.GONE);
        contentFrame.addView(progressBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP));

        // Native offline / network error overlay
        errorOverlay = buildErrorOverlay();
        errorOverlay.setVisibility(View.GONE);
        contentFrame.addView(errorOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Fullscreen container for HTML5 video
        fullscreenContainer = new FrameLayout(this);
        fullscreenContainer.setBackgroundColor(Color.BLACK);
        fullscreenContainer.setVisibility(View.GONE);
        contentFrame.addView(fullscreenContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bottomInsetSpacer = new View(this);
        bottomInsetSpacer.setBackgroundColor(Color.parseColor("#F8FAFC"));
        rootLayout.addView(bottomInsetSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        setContentView(rootLayout);
    }

    private LinearLayout buildErrorOverlay() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER);
        container.setBackgroundColor(Color.parseColor("#F8FAFC"));
        int pad = dp(28);
        container.setPadding(pad, pad, pad, pad);

        TextView icon = new TextView(this);
        icon.setText("HYJ");
        icon.setTextColor(Color.WHITE);
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        icon.setTypeface(Typeface.DEFAULT_BOLD);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(Color.parseColor("#0F172A"));
        badgeBg.setCornerRadius(dp(18));
        icon.setBackground(badgeBg);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(72), dp(72));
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
            if (lastFailedUrl != null && !lastFailedUrl.isEmpty()) {
                webView.loadUrl(lastFailedUrl);
            } else {
                webView.reload();
            }
        });
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        retryParams.rightMargin = dp(12);
        btnRow.addView(retryBtn, retryParams);

        Button homeBtn = createStyledButton("回到首頁", "#E2E8F0", "#1E293B");
        homeBtn.setOnClickListener(v -> {
            hideErrorOverlay();
            webView.loadUrl(HOME_URL);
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

    @SuppressWarnings("deprecation")
    private void setupInsets() {
        rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            int left;
            int right;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                top = sys.top;
                bottom = Math.max(sys.bottom, ime.bottom);
                left = sys.left;
                right = sys.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }

            ViewGroup.LayoutParams topLp = topInsetSpacer.getLayoutParams();
            if (topLp.height != top) {
                topLp.height = top;
                topInsetSpacer.setLayoutParams(topLp);
            }

            ViewGroup.LayoutParams botLp = bottomInsetSpacer.getLayoutParams();
            if (botLp.height != bottom) {
                botLp.height = bottom;
                bottomInsetSpacer.setLayoutParams(botLp);
            }

            if (contentFrame.getPaddingLeft() != left || contentFrame.getPaddingRight() != right) {
                contentFrame.setPadding(left, 0, right, 0);
            }
            return insets;
        });
        rootLayout.requestApplyInsets();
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
        String defaultUa = settings.getUserAgentString();
        if (defaultUa != null) {
            String cleanUa = defaultUa
                    .replace("; wv)", ")")
                    .replace("Version/4.0 ", "");
            settings.setUserAgentString(cleanUa);
        }

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(target, true);
    }

    private void setupWebViewClients() {
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                return handleNavigationUri(uri, false);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                hasMainFrameError = false;
                progressBar.setProgress(12);
                progressBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                if (!hasMainFrameError) {
                    hideErrorOverlay();
                }
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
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
                Uri uri = request.getUrl();
                if (uri == null) return false;
                String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
                String host = uri.getHost();

                if (("http".equals(scheme) || "https".equals(scheme)) && isInternalHost(host)) {
                    // Open HYJ quiz links right inside the main app WebView!
                    webView.loadUrl(uri.toString());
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
                    webView.loadUrl(url);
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
        wrapper.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(sys.left, sys.top, sys.right, Math.max(sys.bottom, ime.bottom));
            } else {
                v.setPadding(
                        insets.getSystemWindowInsetLeft(),
                        insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),
                        insets.getSystemWindowInsetBottom());
            }
            return insets;
        });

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
            if (popupWebView != null) {
                try {
                    popupWebView.stopLoading();
                    popupWebView.destroy();
                } catch (Exception ignored) {
                }
                popupWebView = null;
            }
            popupDialog = null;
        });

        popupDialog = dialog;
        dialog.show();
    }

    private void dismissPopupDialog() {
        if (popupDialog != null) {
            try {
                if (popupDialog.isShowing()) {
                    popupDialog.dismiss();
                }
            } catch (Exception ignored) {
            }
            popupDialog = null;
        }
        if (popupWebView != null) {
            try {
                popupWebView.stopLoading();
                popupWebView.destroy();
            } catch (Exception ignored) {
            }
            popupWebView = null;
        }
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
        } catch (Exception e) {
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
        if (detail != null && !detail.isEmpty()) {
            errorDetailText.setText("請確認手機網路連線後再試一次\n(" + detail + ")");
        } else {
            errorDetailText.setText("請確認手機網路連線後再試一次。");
        }
        errorOverlay.setVisibility(View.VISIBLE);
    }

    private void hideErrorOverlay() {
        errorOverlay.setVisibility(View.GONE);
    }

    private void exitFullscreenView() {
        if (customView == null) return;
        fullscreenContainer.removeView(customView);
        fullscreenContainer.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        if (customViewCallback != null) {
            customViewCallback.onCustomViewHidden();
            customViewCallback = null;
        }
        customView = null;
    }

    private void setupBackNavigation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backInvokedCallback = this::handleBackNavigation;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backInvokedCallback);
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
        if (webView != null) {
            webView.onResume();
        }
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backInvokedCallback);
        }
        dismissPopupDialog();
        if (filePathCallback != null) {
            filePathCallback.onReceiveValue(null);
            filePathCallback = null;
        }
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}

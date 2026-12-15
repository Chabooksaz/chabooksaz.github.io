package ir.chabooksaz.pakhshdemo;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final String DEMO_URL = "https://pakhsh-demo.chabooksaz.ir/";
    private static final String DEMO_HOST = "pakhsh-demo.chabooksaz.ir";
    private static final long LOAD_TIMEOUT_MS = 45_000L;
    private static final long[] RETRY_DELAYS_MS = {
            3_000L, 5_000L, 10_000L, 20_000L, 30_000L
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView webView;
    private TextView errorView;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private BroadcastReceiver connectivityReceiver;

    private String targetUrl = DEMO_URL;
    private boolean hasLoadedSuccessfully = false;
    private boolean hasFailure = false;
    private boolean loading = false;
    private boolean retryScheduled = false;
    private boolean sslFailure = false;
    private boolean destroyed = false;
    private int retryAttempt = 0;

    private final Runnable loadTimeout = () -> {
        if (loading && !destroyed) {
            handleMainFrameFailure("زمان بارگذاری تمام شد.");
        }
    };

    private final Runnable retryRunnable = () -> {
        retryScheduled = false;
        if (destroyed || sslFailure || !hasFailure) return;

        if (isInternetAvailable()) {
            loadTargetUrl();
        } else {
            showConnectionError("اتصال اینترنت برقرار نیست.");
            scheduleRetry();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(8, 70, 65));
        getWindow().setNavigationBarColor(Color.BLACK);

        connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        buildScreen();
        configureWebView();
        loadTargetUrl();
    }

    private void buildScreen() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.WHITE);
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        errorView = new TextView(this);
        errorView.setTextColor(Color.rgb(42, 55, 55));
        errorView.setTextSize(16);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(dp(30), dp(30), dp(30), dp(30));
        errorView.setBackgroundColor(Color.WHITE);
        errorView.setVisibility(View.GONE);
        errorView.setOnClickListener(v -> retryImmediately());
        root.addView(errorView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.setSafeBrowsingEnabled(true);
        }

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, false);

        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                return routeMainFrameUrl(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return routeMainFrameUrl(Uri.parse(url));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (isInternalUrl(Uri.parse(url))) targetUrl = url;
                loading = true;
                errorView.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);
                handler.removeCallbacks(loadTimeout);
                handler.postDelayed(loadTimeout, LOAD_TIMEOUT_MS);
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                markPageLoaded();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                handler.removeCallbacks(loadTimeout);
                if (!hasFailure && !sslFailure) markPageLoaded();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    handleMainFrameFailure(error == null ? "خطای شبکه" : error.getDescription().toString());
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            android.webkit.WebResourceResponse response) {
                if (request.isForMainFrame() && response != null && response.getStatusCode() >= 500) {
                    handleMainFrameFailure("سرور موقتاً پاسخ‌گو نیست (HTTP "
                            + response.getStatusCode() + ").");
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
                sslFailure = true;
                hasFailure = true;
                loading = false;
                clearPendingCallbacks();
                showSecurityError();
            }
        });
    }

    // Only the exact HTTPS demo host is opened inside the app.
    private boolean isInternalUrl(Uri uri) {
        return "https".equalsIgnoreCase(uri.getScheme())
                && DEMO_HOST.equalsIgnoreCase(uri.getHost());
    }

    private boolean routeMainFrameUrl(Uri uri) {
        if (isInternalUrl(uri)) return false;

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if ("http".equals(scheme) || "https".equals(scheme)) {
            openExternal(uri);
            return true;
        }

        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException ex) {
            Toast.makeText(this, "برنامه‌ای برای بازکردن این پیوند پیدا نشد.", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private void openExternal(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException ex) {
            Toast.makeText(this, "مرورگری برای بازکردن پیوند پیدا نشد.", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadTargetUrl() {
        if (destroyed || webView == null || sslFailure) return;

        if (!isInternetAvailable()) {
            hasFailure = true;
            loading = false;
            showConnectionError("اتصال اینترنت برقرار نیست. برنامه پس از وصل‌شدن اینترنت دوباره تلاش می‌کند.");
            scheduleRetry();
            return;
        }

        hasFailure = false;
        loading = true;
        errorView.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        handler.removeCallbacks(loadTimeout);
        handler.postDelayed(loadTimeout, LOAD_TIMEOUT_MS);
        webView.loadUrl(targetUrl);
    }

    private void markPageLoaded() {
        loading = false;
        hasLoadedSuccessfully = true;
        hasFailure = false;
        sslFailure = false;
        retryAttempt = 0;
        retryScheduled = false;
        handler.removeCallbacks(loadTimeout);
        handler.removeCallbacks(retryRunnable);
        errorView.setOnClickListener(v -> retryImmediately());
        errorView.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
    }

    private void handleMainFrameFailure(String reason) {
        if (destroyed || sslFailure) return;
        loading = false;
        hasFailure = true;
        handler.removeCallbacks(loadTimeout);
        if (webView != null) webView.stopLoading();
        showConnectionError(reason);
        scheduleRetry();
    }

    private void showConnectionError(String reason) {
        if (errorView == null) return;
        errorView.setText(reason + "\n\nتلاش مجدد به‌صورت خودکار انجام می‌شود.\n"
                + "برای تلاش فوری، اینجا را لمس کنید.");
        errorView.setOnClickListener(v -> retryImmediately());
        errorView.setVisibility(View.VISIBLE);
        if (webView != null) webView.setVisibility(View.VISIBLE);
    }

    private void showSecurityError() {
        if (errorView == null) return;
        errorView.setText("گواهی امنیتی سایت معتبر نیست. اتصال برای حفظ امنیت مسدود شد.\n\n"
                + "تا زمان اصلاح گواهی HTTPS سایت، برنامه آن را باز نمی‌کند.");
        errorView.setOnClickListener(null);
        errorView.setVisibility(View.VISIBLE);
        if (webView != null) webView.setVisibility(View.VISIBLE);
    }

    private void scheduleRetry() {
        if (destroyed || sslFailure || retryScheduled || !hasFailure) return;
        int index = Math.min(retryAttempt, RETRY_DELAYS_MS.length - 1);
        long delay = RETRY_DELAYS_MS[index];
        retryAttempt++;
        retryScheduled = true;
        handler.removeCallbacks(retryRunnable);
        handler.postDelayed(retryRunnable, delay);
    }

    private void retryImmediately() {
        if (destroyed || sslFailure) return;
        handler.removeCallbacks(retryRunnable);
        retryScheduled = false;
        retryAttempt = 0;
        loadTargetUrl();
    }

    private boolean isInternetAvailable() {
        if (connectivityManager == null) return false;
        Network network = connectivityManager.getActiveNetwork();
        if (network == null) return false;
        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        return capabilities != null
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerConnectivityListener();
    }

    @Override
    protected void onStop() {
        unregisterConnectivityListener();
        super.onStop();
    }

    private void registerConnectivityListener() {
        if (connectivityManager == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (networkCallback != null) return;
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    runOnUiThread(() -> {
                        if (hasFailure && !sslFailure) retryImmediately();
                    });
                }
            };
            try {
                connectivityManager.registerDefaultNetworkCallback(networkCallback);
            } catch (RuntimeException ignored) {
                networkCallback = null;
            }
        } else {
            if (connectivityReceiver != null) return;
            connectivityReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (hasFailure && !sslFailure && isInternetAvailable()) retryImmediately();
                }
            };
            IntentFilter filter = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
            registerReceiver(connectivityReceiver, filter);
        }
    }

    private void unregisterConnectivityListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (networkCallback != null && connectivityManager != null) {
                try {
                    connectivityManager.unregisterNetworkCallback(networkCallback);
                } catch (RuntimeException ignored) {
                    // Already unregistered by the system.
                }
                networkCallback = null;
            }
        } else if (connectivityReceiver != null) {
            try {
                unregisterReceiver(connectivityReceiver);
            } catch (IllegalArgumentException ignored) {
                // Already unregistered.
            }
            connectivityReceiver = null;
        }
    }

    private void clearPendingCallbacks() {
        handler.removeCallbacks(loadTimeout);
        handler.removeCallbacks(retryRunnable);
        retryScheduled = false;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasFailure && !sslFailure && isInternetAvailable()) retryImmediately();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        unregisterConnectivityListener();
        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}

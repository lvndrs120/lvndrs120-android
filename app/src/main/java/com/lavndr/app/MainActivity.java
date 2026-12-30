package com.lavndr.app;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.graphics.Color;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.view.View;
import android.view.Gravity;
import android.graphics.Typeface;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.webkit.CookieManager;
import android.content.res.ColorStateList;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.util.HashSet;
import java.util.Set;
import android.os.Bundle;
import android.os.Environment;
import android.database.Cursor;
import android.os.Parcel;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient;
import android.webkit.ValueCallback;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.OutputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.core.content.ContextCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.common.api.ApiException;

import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private FrameLayout rootLayout;
    private FrameLayout splashOverlay;
    private ProgressBar pageProgress;
    private volatile boolean pageProgressFinished = false;
    private final Runnable progressHideRunnable = () -> { if(pageProgress!=null) pageProgress.setVisibility(View.GONE); };
    private final Runnable splashTimeout = () -> hideSplash();
    private ValueCallback<Uri[]> fileChooserCallback;
    private BroadcastReceiver apkDownloadReceiver;
    private long pendingApkDownloadId = -1L;
    private static final int REQUEST_FILE_CHOOSER = 1208;
    private final Handler pushHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService pushExecutor = Executors.newSingleThreadExecutor();
    private final Runnable pushPoll = new Runnable() { @Override public void run() { registerPushFromPage(); pushHandler.postDelayed(this, 5000); } };
    private volatile String fcmToken = "";
    private volatile String tokenError = "";
    private volatile String lastRegister = "not_attempted";
    private final Set<String> registeringPairs = java.util.Collections.synchronizedSet(new HashSet<>());
    private volatile boolean hasSessionToken = false;
    private volatile boolean online = true;
    private volatile boolean offlinePageShowing = false;
    private String lastPageUrl = "";
    private volatile String currentPageUrl = "";
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private android.window.OnBackInvokedCallback predictiveBackCallback;
    private ScriptHandler sessionRestoreScript;
    private boolean splashDismissed = false;
    private boolean splashHidePending = false;
    private long splashDeadlineUptime = 0L;
    private final Runnable splashSettle = () -> hideSplash();
    private final Runnable sessionSavePoll = new Runnable() { @Override public void run() { saveSessionFromPage(); pushHandler.postDelayed(this, 8000); } };
    private static MainActivity activeInstance;
    private static final String PUSH_URL = "https://weathered-rice-9b91.omsomer1.workers.dev?action=register_device";
    private static final int REQUEST_GOOGLE_AUTH = 1207;
    private boolean googleAuthorizationPending = false;
    private CredentialManager credentialManager;
    private static final String HOST = "lvndrs120.github.io";
    private static final String SCHEME = "com.lavndr.app";
    private static final String GOOGLE_WEB_CLIENT_ID =
        "166264087849-c8gejdb4q5fdh49tjaarvgsigln040du.apps.googleusercontent.com";

    private static String homeUrl() {
        return "https://lvndrs120.github.io/?app=1&sch=" + SCHEME + "&v=" + BuildConfig.VERSION_CODE;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        activeInstance = this;
        getWindow().setStatusBarColor(Color.parseColor("#0a0a10"));
        credentialManager = CredentialManager.create(getBaseContext());
        if (android.os.Build.VERSION.SDK_INT >= 33) { predictiveBackCallback = this::handleBackNavigation; getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, predictiveBackCallback); }

        if (android.os.Build.VERSION.SDK_INT >= 33
            && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
        }

        try {
            if (App.initFirebase(this)) {
                com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken()
                    .addOnCompleteListener(new com.google.android.gms.tasks.OnCompleteListener<String>() {
                        @Override public void onComplete(com.google.android.gms.tasks.Task<String> task) {
                            if (task.isSuccessful() && task.getResult() != null) {
                                fcmToken = task.getResult();
                                getSharedPreferences("mkt_push", MODE_PRIVATE).edit().putString("fcm", fcmToken).apply();
                                tokenError = "";
                                registerPushFromPage();
                            }
                        }
                    });
            }
        } catch (Exception ignored) {}

        web = new WebView(this);
        connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        online = hasInternetConnection();
        rootLayout = new FrameLayout(this); rootLayout.setBackgroundColor(Color.parseColor("#04040A")); setContentView(rootLayout);
        rootLayout.addView(web, new FrameLayout.LayoutParams(-1, -1));
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (view, insets) -> { androidx.core.graphics.Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime()); view.setPadding(bars.left,bars.top,bars.right,bars.bottom); return insets; });
        ViewCompat.requestApplyInsets(rootLayout);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        pageProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); pageProgress.setMax(100); pageProgress.setProgressTintList(ColorStateList.valueOf(Color.parseColor("#C9A84C"))); pageProgress.setProgressBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#332C2414")));
        rootLayout.addView(pageProgress, new FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP)); pageProgress.setVisibility(View.GONE);
        splashOverlay = new FrameLayout(this); splashOverlay.setBackgroundColor(Color.parseColor("#04040A"));
        ImageView logo = new ImageView(this); logo.setImageResource(R.drawable.b_splash_logo); logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams logoParams = new FrameLayout.LayoutParams(dp(170), dp(170), Gravity.CENTER); logoParams.bottomMargin=dp(24); splashOverlay.addView(logo,logoParams);
        TextView brand = new TextView(this); brand.setText("LAVNDR120"); brand.setTextColor(Color.parseColor("#C9A84C")); brand.setTextSize(22); brand.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL)); brand.setLetterSpacing(0.25f); brand.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams brandParams = new FrameLayout.LayoutParams(-1,dp(42),Gravity.CENTER); brandParams.topMargin=dp(110); splashOverlay.addView(brand,brandParams);
        rootLayout.addView(splashOverlay,new FrameLayout.LayoutParams(-1,-1)); splashDeadlineUptime = android.os.SystemClock.uptimeMillis() + 8000L; scheduleSplashTimeout();

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        try { settings.setUserAgentString(settings.getUserAgentString() + " LavndrApp/" + BuildConfig.VERSION_NAME + "/" + BuildConfig.VERSION_CODE + " LavndrApp/LAVNDR120/" + BuildConfig.VERSION_CODE + " MktApp/2/" + BuildConfig.VERSION_CODE); }
        catch (Exception ignored) {}
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setTextZoom(100); settings.setMediaPlaybackRequiresUserGesture(false); settings.setSupportMultipleWindows(true); settings.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptCookie(true); CookieManager.getInstance().setAcceptThirdPartyCookies(web,true); web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        settings.setCacheMode(online ? WebSettings.LOAD_DEFAULT : WebSettings.LOAD_CACHE_ELSE_NETWORK);
        web.setBackgroundColor(Color.parseColor("#04040A"));

        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public String pushRetry() { runOnUiThread(() -> { saveSessionFromPage(); retryPushRegistration(); }); return "started"; }
            @JavascriptInterface public void sessionChanged() { runOnUiThread(() -> registerPushFromPage(false)); }
            @JavascriptInterface public String pushStatus() { return pushStatusJson(); }
            @JavascriptInterface public boolean isApp() { return true; }
            @JavascriptInterface public void externalActionCompleted(String status) {
                if (!isTrustedOrigin()) return;
                String safe = "success".equalsIgnoreCase(status) ? "success"
                    : ("cancelled".equalsIgnoreCase(status) ? "cancelled" : "failed");
                final String result = safe;
                runOnUiThread(() -> {
                    try {
                        Intent back = new Intent(MainActivity.this, MainActivity.class);
                        back.setAction(Intent.ACTION_VIEW);
                        back.setData(Uri.parse(SCHEME + "://return?status=" + result));
                        back.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        startActivity(back);
                    } catch (Exception ignored) {}
                });
            }
            @JavascriptInterface public void retry() { runOnUiThread(() -> retryCurrentPage()); }
            @JavascriptInterface public String getSavedSession() { try { return isTrustedOrigin() ? getSharedPreferences("web_session", MODE_PRIVATE).getString("builder_session", "{}") : "{}"; } catch (Exception ignored) { return "{}"; } }
            @JavascriptInterface public void saveSession(String value) { try { if (isTrustedOrigin()) saveSessionJson(value); } catch (Exception ignored) {} }
            @JavascriptInterface public void clearSavedSession() { try { if (isTrustedOrigin()) { getSharedPreferences("web_session", MODE_PRIVATE).edit().remove("builder_session").apply(); runOnUiThread(() -> refreshSessionRestoreScript()); } } catch (Exception ignored) {} }
            @JavascriptInterface public String fcm() {
                try { return getSharedPreferences("mkt_push", MODE_PRIVATE).getString("fcm", ""); }
                catch (Exception ignored) { return ""; }
            }
            @JavascriptInterface public void signIn() {
                runOnUiThread(() -> beginGoogleSignIn());
            }
            @JavascriptInterface public void authorize(String scopes) {
                runOnUiThread(() -> beginGoogleAuthorization(scopes));
            }
            @JavascriptInterface public void open(String url) {
                try {
                    final Uri uri = Uri.parse(url);
                    if ("https".equals(uri.getScheme()) && allowedHost(uri.getHost())) {
                        runOnUiThread(() -> {
                            try {
                                new androidx.browser.customtabs.CustomTabsIntent.Builder()
                                    .setShowTitle(true).build().launchUrl(MainActivity.this, uri);
                            } catch (Exception e) {
                                try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
                                catch (Exception ignored) {}
                            }
                        });
                    }
                } catch (Exception ignored) {}
            }
        }, "LavndrApp");
        // Keep the legacy bridge name for pages that already use it.
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public String fcm() {
                try { return getSharedPreferences("mkt_push", MODE_PRIVATE).getString("fcm", ""); }
                catch (Exception ignored) { return ""; }
            }
            @JavascriptInterface public void open(String url) {
                try {
                    final Uri uri = Uri.parse(url);
                    if ("https".equals(uri.getScheme()) && allowedHost(uri.getHost())) {
                        runOnUiThread(() -> {
                            try { new androidx.browser.customtabs.CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(MainActivity.this, uri); }
                            catch (Exception e) { try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {} }
                        });
                    }
                } catch (Exception ignored) {}
            }
        }, "LavndrMkt");

        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                final WebView popup = new WebView(MainActivity.this);
                popup.getSettings().setJavaScriptEnabled(true);
                popup.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView child, WebResourceRequest request) {
                        Uri uri = request.getUrl();
                        routePopupUrl(uri);
                        child.post(() -> child.destroy());
                        return true;
                    }
                    @SuppressWarnings("deprecation")
                    @Override public boolean shouldOverrideUrlLoading(WebView child, String url) {
                        Uri uri = Uri.parse(url);
                        routePopupUrl(uri);
                        child.post(() -> child.destroy());
                        return true;
                    }
                });
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }
            @Override public void onProgressChanged(WebView view,int progress){
                if(pageProgress!=null&&!pageProgressFinished){
                    boolean splashVisible = splashOverlay != null && splashOverlay.getVisibility() == View.VISIBLE;
                    if(splashVisible){
                        pageProgress.setVisibility(View.GONE);
                    } else if(progress<100){
                        pushHandler.removeCallbacks(progressHideRunnable);
                        pageProgress.setProgress(progress);
                        pageProgress.setVisibility(View.VISIBLE);
                    } else {
                        pageProgress.setProgress(100);
                        pageProgress.setVisibility(View.VISIBLE);
                        pushHandler.removeCallbacks(progressHideRunnable);
                        pushHandler.postDelayed(progressHideRunnable,250);
                    }
                }
            }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
                if (fileChooserCallback != null) { fileChooserCallback.onReceiveValue(null); fileChooserCallback = null; }
                fileChooserCallback = callback;
                try { startActivityForResult(params.createIntent(), REQUEST_FILE_CHOOSER); return true; }
                catch (Exception e) { fileChooserCallback.onReceiveValue(null); fileChooserCallback = null; return true; }
            }
            @Override public boolean onJsAlert(WebView view, String url, String message, final android.webkit.JsResult result) {
                if (isFinishing()) { result.cancel(); return true; }
                new android.app.AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("LAVNDR120").setMessage(message == null ? "" : message)
                    .setPositiveButton("حسناً", (dialog, which) -> result.confirm())
                    .setOnCancelListener(dialog -> result.cancel()).show();
                return true;
            }
            @Override public boolean onJsConfirm(WebView view, String url, String message, final android.webkit.JsResult result) {
                if (isFinishing()) { result.cancel(); return true; }
                new android.app.AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage(message == null ? "" : message)
                    .setPositiveButton("موافق", (dialog, which) -> result.confirm())
                    .setNegativeButton("إلغاء", (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel()).show();
                return true;
            }
            @Override public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, final android.webkit.JsPromptResult result) {
                if (isFinishing()) { result.cancel(); return true; }
                final android.widget.EditText input = new android.widget.EditText(MainActivity.this);
                input.setText(defaultValue == null ? "" : defaultValue);
                new android.app.AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("LAVNDR120").setMessage(message == null ? "" : message).setView(input)
                    .setPositiveButton("حسناً", (dialog, which) -> result.confirm(input.getText().toString()))
                    .setNegativeButton("إلغاء", (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel()).show();
                return true;
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                currentPageUrl = url == null ? "" : url;
                Log.i("LAVNDR_NAV", "onPageStarted url=" + currentPageUrl);
                pageProgressFinished = false;
                pushHandler.removeCallbacks(progressHideRunnable);
                pushHandler.removeCallbacks(splashSettle);
                if (pageProgress != null) {
                    pageProgress.setProgress(0);
                    pageProgress.setVisibility(splashOverlay != null && splashOverlay.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                }
                if (!splashDismissed && splashOverlay != null) {
                    scheduleSplashTimeout();
                    splashOverlay.animate().cancel();
                    splashHidePending = false;
                    splashOverlay.setAlpha(1f);
                    splashOverlay.setVisibility(View.VISIBLE);
                }
                if (isTrustedUrl(url) && !url.startsWith("https://lvndrs120.github.io/__offline__/")) {
                    lastPageUrl = url;
                    offlinePageShowing = false;
                    try { getSharedPreferences("web_session", MODE_PRIVATE).edit().putString("last_trusted_url", url).apply(); } catch (Exception ignored) {}
                }
            }
            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) { super.doUpdateVisitedHistory(view, url, isReload); currentPageUrl = url == null ? "" : url; }
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                currentPageUrl = url == null ? "" : url;
                pageProgressFinished = true;
                if (pageProgress != null) {
                    pushHandler.removeCallbacks(progressHideRunnable);
                    pageProgress.setVisibility(View.GONE);
                }
                if (!splashDismissed && splashOverlay != null && splashOverlay.getVisibility() == View.VISIBLE) {
                    pushHandler.removeCallbacks(splashSettle);
                    pushHandler.postDelayed(splashSettle, 700);
                }
                if (isTrustedUrl(url) && !url.startsWith("https://lvndrs120.github.io/__offline__/")) {
                    offlinePageShowing = false;
                    installSessionPersistenceHook();
                    saveSessionFromPage();
                    registerPushFromPage(false);
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return routeMainFrameUrl(request.getUrl());
            }
            @SuppressWarnings("deprecation")
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return routeMainFrameUrl(Uri.parse(url));
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    lastPageUrl=request.getUrl().toString(); offlinePageShowing=true; view.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
                    String html="<html dir='rtl'><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:#04040A;color:#eee;font-family:sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;text-align:center'><div style='padding:24px'><div style='font-size:34px;letter-spacing:6px;color:#C9A84C;font-weight:700'>LAVNDR120</div><p style='font-size:17px;margin:22px 0 4px'>لا يوجد اتصال بالإنترنت</p><p style='font-size:13px;color:#888;margin:0'>افتح التطبيق مرة واحدة وأنت متصل ليحفظ نفسه، وبعدها يعمل بلا إنترنت</p><button onclick='if(window.LavndrApp)LavndrApp.retry()' style='margin-top:26px;padding:13px 34px;border-radius:40px;border:1px solid #C9A84C;background:#C9A84C;color:#1a1230;font-size:16px;font-weight:700'>إعادة المحاولة</button></div></body></html>";
                    view.loadDataWithBaseURL("https://lvndrs120.github.io/__offline__/",html,"text/html; charset=utf-8","UTF-8",null);
                }
            }
        });

        refreshSessionRestoreScript();
        boolean restoredWebState = false;
        if (state != null) {
            try { restoredWebState = web.restoreState(state) != null; } catch (Exception ignored) {}
        } else {
            restoredWebState = restorePersistedWebState();
        }
        if (!restoredWebState) {
            String deepLink = deepUrl(getIntent());
            String savedUrl = getSharedPreferences("web_session", MODE_PRIVATE).getString("last_trusted_url", "");
            String restoreUrl = isTrustedUrl(savedUrl) && !savedUrl.contains("/__offline__/") ? savedUrl : homeUrl();
            web.loadUrl(deepLink != null ? deepLink : restoreUrl);
        }
        pushHandler.postDelayed(pushPoll, 2500);
        pushHandler.postDelayed(sessionSavePoll, 8000);
        monitorDefaultNetwork();
    }

    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private void scheduleSplashTimeout(){pushHandler.removeCallbacks(splashTimeout);long remaining=Math.max(0L,splashDeadlineUptime-android.os.SystemClock.uptimeMillis());pushHandler.postDelayed(splashTimeout,remaining);}
    private void showSplashForRetry(){if(splashOverlay==null)return;splashDismissed=false;splashHidePending=false;splashDeadlineUptime=android.os.SystemClock.uptimeMillis()+8000L;pushHandler.removeCallbacks(splashSettle);splashOverlay.animate().cancel();splashOverlay.setAlpha(1f);splashOverlay.setVisibility(View.VISIBLE);if(pageProgress!=null)pageProgress.setVisibility(View.GONE);scheduleSplashTimeout();}
    private void hideSplash(){
        if(splashOverlay==null||splashDismissed||splashHidePending)return;
        splashHidePending=true;
        pushHandler.removeCallbacks(splashSettle);
        splashOverlay.animate().alpha(0f).setDuration(350).withEndAction(()->{
            splashHidePending=false;
            splashDismissed=true;
            pushHandler.removeCallbacks(splashTimeout);
            if(splashOverlay!=null)splashOverlay.setVisibility(View.GONE);
            if(pageProgress!=null&&!pageProgressFinished)pageProgress.setVisibility(View.VISIBLE);
        }).start();
    }
    private boolean isTrustedUrl(String v){try{Uri u=Uri.parse(v);return "https".equals(u.getScheme())&&HOST.equals(u.getHost());}catch(Exception e){return false;}}
    private boolean isTrustedOrigin(){return isTrustedUrl(currentPageUrl);}
    private boolean hasInternetConnection(){try{Network n=connectivityManager==null?null:connectivityManager.getActiveNetwork();NetworkCapabilities c=n==null?null:connectivityManager.getNetworkCapabilities(n);return c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);}catch(Exception e){return false;}}
    private void monitorDefaultNetwork(){if(connectivityManager==null||networkCallback!=null)return;networkCallback=new ConnectivityManager.NetworkCallback(){@Override public void onAvailable(Network n){runOnUiThread(()->updateNetworkState(true));}@Override public void onLost(Network n){runOnUiThread(()->updateNetworkState(hasInternetConnection()));}@Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){runOnUiThread(()->updateNetworkState(c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)));}};try{connectivityManager.registerDefaultNetworkCallback(networkCallback);}catch(Exception ignored){}}
    private void updateNetworkState(boolean c){online=c;if(web!=null)web.getSettings().setCacheMode(online?WebSettings.LOAD_DEFAULT:WebSettings.LOAD_CACHE_ELSE_NETWORK);if(online&&offlinePageShowing&&web!=null){offlinePageShowing=false;web.loadUrl(lastPageUrl.isEmpty()?homeUrl():lastPageUrl);}}
    private void retryCurrentPage(){online=hasInternetConnection();if(web==null)return;showSplashForRetry();web.getSettings().setCacheMode(online?WebSettings.LOAD_DEFAULT:WebSettings.LOAD_CACHE_ELSE_NETWORK);if(online){offlinePageShowing=false;web.loadUrl(lastPageUrl.isEmpty()?homeUrl():lastPageUrl);}else if(!lastPageUrl.isEmpty())web.loadUrl(lastPageUrl);}
    private void saveSessionJson(String raw){
        try {
            JSONObject src = new JSONObject(raw == null ? "{}" : raw), safe = new JSONObject();
            for (String k : new String[]{"appb_token","appb_email","lavndr_token","lavndr_email","mkv2_token","mkv2_email"}) {
                String v = src.optString(k, "");
                if (v.length() > 4096) v = "";
                safe.put(k, v);
            }
            android.content.SharedPreferences prefs = getSharedPreferences("web_session", MODE_PRIVATE);
            String current = prefs.getString("builder_session", null);
            boolean hasToken = !safe.optString("appb_token").isEmpty() || !safe.optString("lavndr_token").isEmpty() || !safe.optString("mkv2_token").isEmpty();
            if (hasToken) {
                String updated = safe.toString();
                if (!updated.equals(current)) {
                    prefs.edit().putString("builder_session", updated).apply();
                    runOnUiThread(this::refreshSessionRestoreScript);
                }
            } // An empty page snapshot is not a logout signal. Explicit logout calls clearSavedSession().
        } catch (Exception ignored) {}
    }
    private void refreshSessionRestoreScript() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(this::refreshSessionRestoreScript);
            return;
        }
        if (web == null) return;
        if (sessionRestoreScript != null) {
            try { sessionRestoreScript.remove(); } catch (Exception ignored) {}
            sessionRestoreScript = null;
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            Log.w("LAVNDR_SESSION", "Document-start script unsupported; session auto-restore skipped without reload.");
            return;
        }
        String saved = getSharedPreferences("web_session", MODE_PRIVATE).getString("builder_session", "{}");
        try {
            JSONObject data = new JSONObject(saved);
            if (data.optString("appb_token").isEmpty() && data.optString("lavndr_token").isEmpty() && data.optString("mkv2_token").isEmpty()) return;
            String script = "(function(){try{var s=window.sessionStorage,d=" + JSONObject.quote(saved) + ";"
                + "['appb_token','appb_email','lavndr_token','lavndr_email','mkv2_token','mkv2_email'].forEach(function(k){"
                + "if(s.getItem(k)===null&&d[k])s.setItem(k,d[k]);});"
                + "}catch(e){}})();";
            sessionRestoreScript = WebViewCompat.addDocumentStartJavaScript(
                web, script, java.util.Collections.singleton("https://lvndrs120.github.io"));
            Log.i("LAVNDR_SESSION", "Registered origin-restricted document-start session restore.");
        } catch (Exception error) {
            Log.w("LAVNDR_SESSION", "Could not register document-start session restore.", error);
        }
    }
    private void saveSessionFromPage(){if(web==null||!isTrustedOrigin())return;web.evaluateJavascript("(function(){try{var s=sessionStorage,l=localStorage,o={};['appb_token','appb_email','lavndr_token','lavndr_email','mkv2_token','mkv2_email'].forEach(function(k){o[k]=s.getItem(k)||l.getItem(k)||''});return JSON.stringify(o)}catch(e){return '{}'}})()",v->{try{Object d=new org.json.JSONTokener(v==null?"null":v).nextValue();if(d instanceof String)saveSessionJson((String)d);}catch(Exception ignored){}});}
    private void installSessionPersistenceHook(){if(web==null||!isTrustedOrigin())return;String js="(function(){try{if(window.__lvnSessionHook)return;window.__lvnSessionHook=1;var s=sessionStorage,keys=['appb_token','appb_email','lavndr_token','lavndr_email','mkv2_token','mkv2_email'];var save=function(){var o={},l=window.localStorage;keys.forEach(function(k){o[k]=s.getItem(k)||l.getItem(k)||''});try{if(window.LavndrApp&&typeof window.LavndrApp.saveSession==='function')window.LavndrApp.saveSession(JSON.stringify(o));}catch(e){}};var notify=function(){try{if(window.LavndrApp&&typeof window.LavndrApp.sessionChanged==='function')window.LavndrApp.sessionChanged();}catch(e){}};var set=s.setItem.bind(s),rem=s.removeItem.bind(s),clr=s.clear?s.clear.bind(s):null;s.setItem=function(k,v){set(k,v);if(keys.indexOf(k)>=0)save();if((k==='lavndr_token'||k==='mkv2_token')&&v)notify()};s.removeItem=function(k){rem(k);if(k==='lavndr_token'||k==='mkv2_token')notify();if(keys.indexOf(k)>=0){if(!(s.getItem('appb_token')||s.getItem('lavndr_token')||s.getItem('mkv2_token'))){try{if(window.LavndrApp&&typeof window.LavndrApp.clearSavedSession==='function')window.LavndrApp.clearSavedSession();}catch(e){}}else save()}};if(clr)s.clear=function(){clr();notify();try{if(window.LavndrApp&&typeof window.LavndrApp.clearSavedSession==='function')window.LavndrApp.clearSavedSession();}catch(e){}}}catch(e){}})();";web.evaluateJavascript(js,null);}

    private void retryPushRegistration() {
        if (!App.initFirebase(this)) { setTokenError(App.initError); setLastRegister("none", false, -1, "FIREBASE_UNAVAILABLE"); return; }
        com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
            if (!task.isSuccessful() || task.getResult() == null) {
                String error = task.getException() == null ? "TOKEN_UNAVAILABLE" : task.getException().getClass().getSimpleName();
                setTokenError(error); setLastRegister("none", false, -1, error); return;
            }
            fcmToken = task.getResult(); setTokenError("");
            getSharedPreferences("mkt_push", MODE_PRIVATE).edit().putString("fcm", fcmToken).apply();
            registerPushFromPage(true);
        });
    }

    private void registerPushFromPage() { registerPushFromPage(false); }

    private void registerPushFromPage(boolean ignoreDedupe) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            pushHandler.post(() -> registerPushFromPage(ignoreDedupe));
            return;
        }
        if (web == null || isFinishing() || !isTrustedOrigin()) return;
        web.evaluateJavascript("(function(){try{return JSON.stringify({mainToken:sessionStorage.getItem('lavndr_token')||'',marketToken:sessionStorage.getItem('mkv2_token')||''})}catch(e){return '{}'}})()", value -> {
            try {
                Object decoded = new org.json.JSONTokener(value == null ? "null" : value).nextValue();
                String raw = decoded instanceof String ? (String) decoded : "{}";
                JSONObject sessions = new JSONObject(raw);
                String mainToken = sessions.optString("mainToken", "");
                String marketToken = sessions.optString("marketToken", "");
                hasSessionToken = !mainToken.isEmpty() || !marketToken.isEmpty();
                if (!hasSessionToken) { setLastRegister("none", false, -1, "NO_SESSION_TOKEN"); return; }
                if (fcmToken.isEmpty()) { setLastRegister("none", false, -1, "FCM_TOKEN_UNAVAILABLE"); return; }
                if (!mainToken.isEmpty()) enqueuePushRegistration("main", mainToken, fcmToken, ignoreDedupe);
                if (!marketToken.isEmpty()) enqueuePushRegistration("market", marketToken, fcmToken, ignoreDedupe);
            } catch (Exception e) {
                hasSessionToken = false;
                setLastRegister("none", false, -1, "SESSION_READ_FAILED");
            }
        });
    }

    private void enqueuePushRegistration(String sessionType, String sessionToken, String token, boolean ignoreDedupe) {
        String key = digest(sessionType + "|" + sessionToken + "|" + token);
        String preferenceKey = sessionType.equals("main") ? "reg_key_main" : "reg_key_market";
        if (!ignoreDedupe && key.equals(getSharedPreferences("mkt_push", MODE_PRIVATE).getString(preferenceKey, ""))) return;
        if (!registeringPairs.add(key)) return;
        pushExecutor.execute(() -> postPushRegistration(sessionType, sessionToken, token, preferenceKey, key));
    }

    private void postPushRegistration(String sessionType, String sessionToken, String token, String preferenceKey, String key) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(PUSH_URL).openConnection();
            connection.setRequestMethod("POST"); connection.setConnectTimeout(15000); connection.setReadTimeout(20000); connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "text/plain;charset=utf-8");
            connection.setRequestProperty("Authorization", "Bearer " + sessionToken);
            JSONObject body = new JSONObject();
            body.put("action", "register_device"); body.put("token", sessionToken); body.put("fcmToken", token);
            try (OutputStream os = connection.getOutputStream()) {
                os.write(body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            java.io.InputStream stream = status >= 200 && status < 400 ? connection.getInputStream() : connection.getErrorStream();
            StringBuilder response = new StringBuilder();
            if (stream != null) try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) {
                String line; while ((line = reader.readLine()) != null) response.append(line);
            }
            boolean registered = false;
            String error = "";
            try {
                JSONObject result = new JSONObject(response.toString());
                registered = status >= 200 && status < 300 && !result.has("error");
                if (!registered) error = result.has("error") ? result.optString("error", "REGISTRATION_REJECTED") : "HTTP_" + status;
            } catch (Exception invalidJson) {
                error = "INVALID_RESPONSE_JSON";
            }
            if (registered) getSharedPreferences("mkt_push", MODE_PRIVATE).edit().putString(preferenceKey, key).apply();
            setLastRegister(sessionType, registered, status, error);
        } catch (Exception e) {
            setLastRegister(sessionType, false, connection == null ? -1 : safeResponseCode(connection), e.getClass().getSimpleName());
        } finally {
            if (connection != null) connection.disconnect();
            registeringPairs.remove(key);
        }
    }
    private static String digest(String value) { try { byte[] b = MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)); StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format(java.util.Locale.ROOT, "%02x", x)); return s.toString(); } catch (Exception e) { return String.valueOf(value.hashCode()); } }
    private void setTokenError(String value) { tokenError = value == null ? "" : value; getSharedPreferences("mkt_push", MODE_PRIVATE).edit().putString("tok_err", tokenError).apply(); }
    private int safeResponseCode(HttpURLConnection connection) { try { return connection == null ? -1 : connection.getResponseCode(); } catch (Exception ignored) { return -1; } }
    private void setLastRegister(String sessionType, boolean ok, int httpCode, String exception) {
        try {
            JSONObject result = new JSONObject();
            result.put("session", sessionType == null ? "none" : sessionType);
            result.put("ok", ok); result.put("http", httpCode);
            result.put("exception", exception == null ? "" : exception);
            lastRegister = result.toString();
            getSharedPreferences("mkt_push", MODE_PRIVATE).edit().putString("last_reg", lastRegister).apply();
            Log.i("LAVNDR_PUSH", lastRegister);
        } catch (Exception ignored) { Log.w("LAVNDR_PUSH", "Could not persist registration result"); }
    }
    private String pushStatusJson() {
        JSONObject out = new JSONObject();
        try {
            android.content.SharedPreferences prefs = getSharedPreferences("mkt_push", MODE_PRIVATE);
            String currentFcm = fcmToken.isEmpty() ? prefs.getString("fcm", "") : fcmToken;
            String safeFcm = currentFcm == null ? "" : currentFcm;
            if (safeFcm.length() > 10) safeFcm = safeFcm.substring(0, 10) + "…";
            boolean permissionAllowed = android.os.Build.VERSION.SDK_INT < 33 || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == android.content.pm.PackageManager.PERMISSION_GRANTED;
            out.put("firebaseInit", App.firebaseInit);
            out.put("initError", App.initError);
            out.put("fcmToken", safeFcm);
            out.put("token", safeFcm);
            out.put("tokenError", prefs.getString("tok_err", tokenError));
            out.put("lastRegister", prefs.getString("last_reg", lastRegister));
            out.put("hasSessionToken", hasSessionToken);
            out.put("notificationsAllowed", permissionAllowed && NotificationManagerCompat.from(this).areNotificationsEnabled());
        } catch (Exception ignored) {}
        return out.toString();
    }
    public static void onFcmTokenChanged(String token) { MainActivity activity = activeInstance; if (activity != null) activity.runOnUiThread(() -> { activity.fcmToken = token == null ? "" : token; activity.tokenError = ""; activity.registerPushFromPage(true); }); }
    @Override protected void onResume() {
        super.onResume();
        registerPushFromPage();
        if (web != null) {
            refreshSessionRestoreScript();
            web.postDelayed(() -> {
                if (web == null || !isTrustedOrigin()) return;
                saveSessionFromPage();
                web.evaluateJavascript("try{window.dispatchEvent(new Event('lvndr:app-resumed'))}catch(e){}", null);
            }, 250);
        }
    }

    private void beginGoogleSignIn() {
        if (web == null || isFinishing()) return;
        // This bridge serves the site's ordinary Google login (dashboard, business portal and builders).
        // Market accounts use their separate market-login.html browser handoff and market-specific nonce.
        try {
            GetSignInWithGoogleOption googleOption = new GetSignInWithGoogleOption.Builder(GOOGLE_WEB_CLIENT_ID)
                .build();
            GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build();
            credentialManager.getCredentialAsync(
                this,
                request,
                new android.os.CancellationSignal(),
                ContextCompat.getMainExecutor(this),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override public void onResult(GetCredentialResponse response) {
                        try {
                            Credential credential = response.getCredential();
                            if (credential instanceof androidx.credentials.CustomCredential
                                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
                                GoogleIdTokenCredential googleCredential =
                                    GoogleIdTokenCredential.createFrom(((androidx.credentials.CustomCredential) credential).getData());
                                String token = googleCredential.getIdToken();
                                if (token == null || token.isEmpty()) throw new IllegalStateException("Empty Google ID token");
                                String js = "(function(){if(typeof window.handleCredentialResponse!=='function')return false;"
                                    + "window.handleCredentialResponse({credential:" + JSONObject.quote(token) + "});return true;})()";
                                if (web != null) {
                                    web.evaluateJavascript(js, result -> {
                                        if ("false".equals(result)) {
                                            showSignInError("تعذّر إكمال تسجيل الدخول في هذه الصفحة. أعد تحميلها وحاول مجدداً.");
                                        }
                                    });
                                }
                            } else {
                                showSignInError("لم تُرجع Google بيانات تسجيل دخول صالحة. حاول مرة أخرى.");
                            }
                        } catch (Exception e) {
                            showSignInError("تعذّر قراءة نتيجة تسجيل الدخول من Google.");
                        }
                    }
                    @Override public void onError(GetCredentialException e) {
                        if (e instanceof GetCredentialCancellationException) return;
                        String type = e == null ? "unknown" : e.getType();
                        String message = e == null ? "Unknown credential error" : e.getMessage();
                        showSignInError("Google sign-in error [" + type + "]: " + message);
                    }
                }
            );
        } catch (Exception e) {
            showSignInError("تعذّر بدء تسجيل الدخول باستخدام Google.");
        }
    }

    private boolean isBuilderAuthorizationPage() { try { Uri u=Uri.parse(web==null?"":web.getUrl()); String p=u.getPath(); return "https".equals(u.getScheme()) && HOST.equals(u.getHost()) && ("/builder.html".equals(p) || "/market-builder.html".equals(p)); } catch(Exception e){return false;} }

    private void beginGoogleAuthorization(String requestedScopes) {
        if (web == null || isFinishing()) return;
        if (!isBuilderAuthorizationPage()) { sendGoogleAuthorizationResult(null, "authorization_not_allowed_on_this_page"); return; }
        if (googleAuthorizationPending) {
            sendGoogleAuthorizationResult(null, "authorization_in_progress");
            return;
        }

        try {
            java.util.Set<String> allowed = new java.util.HashSet<>(java.util.Arrays.asList(
                "https://www.googleapis.com/auth/script.projects",
                "https://www.googleapis.com/auth/script.deployments",
                "https://www.googleapis.com/auth/spreadsheets",
                "https://www.googleapis.com/auth/drive.file",
                "https://www.googleapis.com/auth/userinfo.email"
            ));
            java.util.List<Scope> scopes = new java.util.ArrayList<>();
            if (requestedScopes != null) {
                for (String value : requestedScopes.trim().split("\\s+")) {
                    if (allowed.contains(value) && !value.isEmpty()) scopes.add(new Scope(value));
                }
            }
            if (scopes.isEmpty()) {
                sendGoogleAuthorizationResult(null, "no_valid_scopes");
                return;
            }

            googleAuthorizationPending = true;
            AuthorizationRequest request = AuthorizationRequest.builder()
                .setRequestedScopes(scopes)
                .build();
            Identity.getAuthorizationClient(this).authorize(request)
                .addOnSuccessListener(result -> {
                    if (result == null) {
                        googleAuthorizationPending = false;
                        sendGoogleAuthorizationResult(null, "empty_authorization_result");
                    } else if (result.hasResolution() && result.getPendingIntent() != null) {
                        try {
                            startIntentSenderForResult(
                                result.getPendingIntent().getIntentSender(),
                                REQUEST_GOOGLE_AUTH, null, 0, 0, 0
                            );
                        } catch (IntentSender.SendIntentException e) {
                            googleAuthorizationPending = false;
                            sendGoogleAuthorizationResult(null, "could_not_open_google_consent");
                        }
                    } else {
                        googleAuthorizationPending = false;
                        String token = result.getAccessToken();
                        if (token == null || token.isEmpty()) {
                            sendGoogleAuthorizationResult(null, "google_returned_no_access_token");
                        } else {
                            sendGoogleAuthorizationResult(token, null);
                        }
                    }
                })
                .addOnFailureListener(error -> {
                    googleAuthorizationPending = false;
                    String message = error == null ? "google_authorization_failed" : error.getMessage();
                    sendGoogleAuthorizationResult(null, message == null ? "google_authorization_failed" : message);
                });
        } catch (Exception error) {
            googleAuthorizationPending = false;
            sendGoogleAuthorizationResult(null, "could_not_start_google_authorization");
        }
    }

    private void sendGoogleAuthorizationResult(String accessToken, String error) {
        if (web == null) return;
        try {
            JSONObject payload = new JSONObject();
            if (accessToken != null && !accessToken.isEmpty()) {
                payload.put("accessToken", accessToken);
                payload.put("expiresIn", 3300);
            } else {
                payload.put("error", normalizeAuthorizationError(error));
            }
            String js = "if(typeof window.__lvnAuth==='function')window.__lvnAuth(" + payload.toString() + ");";
            web.evaluateJavascript(js, null);
        } catch (Exception ignored) {}
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FILE_CHOOSER) {
            if (fileChooserCallback != null) {
                Uri[] selected = null;
                if (resultCode == RESULT_OK && data != null) {
                    android.content.ClipData clip = data.getClipData();
                    if (clip != null && clip.getItemCount() > 0) { selected = new Uri[clip.getItemCount()]; for (int i = 0; i < clip.getItemCount(); i++) selected[i] = clip.getItemAt(i).getUri(); }
                    else if (data.getData() != null) selected = new Uri[]{data.getData()};
                }
                fileChooserCallback.onReceiveValue(selected); fileChooserCallback = null;
            }
            return;
        }
        if (requestCode != REQUEST_GOOGLE_AUTH) return;
        googleAuthorizationPending = false;
        if (resultCode != RESULT_OK || data == null) {
            sendGoogleAuthorizationResult(null, "authorization_cancelled");
            return;
        }
        try {
            AuthorizationResult result = Identity.getAuthorizationClient(this)
                .getAuthorizationResultFromIntent(data);
            String token = result == null ? null : result.getAccessToken();
            if (token == null || token.isEmpty()) {
                sendGoogleAuthorizationResult(null, "google_returned_no_access_token");
            } else {
                sendGoogleAuthorizationResult(token, null);
            }
        } catch (ApiException error) {
            sendGoogleAuthorizationResult(null, "google_authorization_error_" + error.getStatusCode());
        } catch (Exception error) {
            sendGoogleAuthorizationResult(null, "google_authorization_result_error");
        }
    }

    private String normalizeAuthorizationError(String error) {
        String value = error == null ? "" : error.toLowerCase(java.util.Locale.ROOT);
        if (value.contains("cancel")) return "cancelled";
        if (value.contains("denied") || value.contains("consent")) return "denied";
        if (value.contains("no_token") || value.contains("access_token") || value.contains("empty_google")) return "no_token";
        return "failed";
    }

    private void showSignInError(String message) {
        runOnUiThread(() -> {
            if (isFinishing()) return;
            String safe = message == null ? "تعذّر تسجيل الدخول. حاول مرة أخرى." : message;
            safe = safe.replaceAll("(?i)eyJ[a-zA-Z0-9_-]{20,}\\.[a-zA-Z0-9_-]{10,}\\.[a-zA-Z0-9_-]{10,}", "[بيانات مخفية]");
            safe = safe.replaceAll("(?i)(access.?token|id.?token|credential)\\s*[:=]\\s*[^\\s,;]+", "$1: [بيانات مخفية]");
            new android.app.AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("تعذّر تسجيل الدخول")
                .setMessage(safe)
                .setPositiveButton("حسناً", (dialog, which) -> dialog.dismiss())
                .show();
        });
    }

    private boolean routeMainFrameUrl(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        String host = uri.getHost();
        if ("https".equals(scheme) && isInternalWebViewHost(host)) return false;
        if ("http".equals(scheme) || "https".equals(scheme)) {
            openInAppBrowser(uri);
            return true;
        }
        if ("about".equals(scheme) || "javascript".equals(scheme) || "data".equals(scheme) || "blob".equals(scheme)) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
        return true;
    }

    private void routePopupUrl(Uri uri) {
        if (uri == null) return;
        // Google consent for the builder's sheet-sharing action is handled by the native
        // Android authorization flow; do not route its transient popup into a browser tab.
        if (googleAuthorizationPending && isBuilderAuthorizationPage()) return;
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        if ("https".equals(scheme) && isInternalWebViewHost(uri.getHost())) {
            if (web != null) web.post(() -> web.loadUrl(uri.toString()));
            return;
        }
        if ("http".equals(scheme) || "https".equals(scheme)) {
            openInAppBrowser(uri);
            return;
        }
        if (!"about".equals(scheme) && !"javascript".equals(scheme) && !"data".equals(scheme) && !"blob".equals(scheme)) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
        }
    }

    private void openInAppBrowser(Uri uri) {
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(java.util.Locale.ROOT);
        if (path.endsWith(".apk")) {
            downloadAndInstallApk(uri);
            return;
        }
        try {
            new androidx.browser.customtabs.CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(MainActivity.this, uri);
        } catch (Exception e) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
        }
    }

    private void downloadAndInstallApk(Uri remoteUri) {
        if (remoteUri == null || !"https".equalsIgnoreCase(remoteUri.getScheme())
            || !"github.com".equalsIgnoreCase(remoteUri.getHost())
            || remoteUri.getPath() == null
            || !remoteUri.getPath().toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
            showApkDownloadMessage("رابط تنزيل APK غير صالح.");
            return;
        }

        try {
            DownloadManager manager = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager == null) {
                showApkDownloadMessage("خدمة التنزيل غير متاحة على هذا الجهاز.");
                return;
            }

            if (apkDownloadReceiver == null) {
                apkDownloadReceiver = new BroadcastReceiver() {
                    @Override public void onReceive(Context context, Intent intent) {
                        if (intent == null || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
                        long completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                        if (completedId != pendingApkDownloadId) return;

                        DownloadManager.Query query = new DownloadManager.Query().setFilterById(completedId);
                        try (Cursor cursor = manager.query(query)) {
                            if (cursor == null || !cursor.moveToFirst()) {
                                showApkDownloadMessage("تعذّر التحقق من اكتمال تنزيل APK.");
                                pendingApkDownloadId = -1L;
                                return;
                            }
                            int statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                            int reasonIndex = cursor.getColumnIndex(DownloadManager.COLUMN_REASON);
                            int status = statusIndex >= 0 ? cursor.getInt(statusIndex) : -1;
                            int reason = reasonIndex >= 0 ? cursor.getInt(reasonIndex) : -1;
                            pendingApkDownloadId = -1L;

                            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                Uri localUri = manager.getUriForDownloadedFile(completedId);
                                if (localUri == null) {
                                    showApkDownloadMessage("اكتمل التنزيل، لكن تعذّر فتح ملف APK.");
                                    return;
                                }
                                try {
                                    Intent install = new Intent(Intent.ACTION_VIEW);
                                    install.setDataAndType(localUri, "application/vnd.android.package-archive");
                                    install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                    startActivity(install);
                                } catch (Exception installError) {
                                    showApkDownloadMessage("تم تنزيل APK، لكن تعذّر فتح مثبّت التطبيقات.");
                                }
                            } else {
                                showApkDownloadMessage("فشل تنزيل APK. رمز الخطأ: " + reason);
                            }
                        } catch (Exception error) {
                            pendingApkDownloadId = -1L;
                            showApkDownloadMessage("حدث خطأ أثناء التحقق من تنزيل APK.");
                        }
                    }
                };
                ContextCompat.registerReceiver(
                    this,
                    apkDownloadReceiver,
                    new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    ContextCompat.RECEIVER_EXPORTED
                );
            }

            DownloadManager.Request request = new DownloadManager.Request(remoteUri);
            request.setMimeType("application/vnd.android.package-archive");
            request.setTitle("تنزيل تطبيق LAVNDR120");
            request.setDescription("جارٍ تنزيل ملف APK...");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(false);
            request.setDestinationInExternalFilesDir(
                this,
                Environment.DIRECTORY_DOWNLOADS,
                "LAVNDR120-" + System.currentTimeMillis() + ".apk"
            );

            pendingApkDownloadId = manager.enqueue(request);
            showApkDownloadMessage("بدأ تنزيل APK. ستظهر حالة التنزيل في إشعارات الهاتف.");
        } catch (Exception error) {
            pendingApkDownloadId = -1L;
            showApkDownloadMessage("تعذّر بدء تنزيل APK. تحقق من اتصال الإنترنت ومساحة الهاتف.");
            Log.e("LAVNDR_APK", "Could not enqueue APK download.", error);
        }
    }

    private void showApkDownloadMessage(String message) {
        runOnUiThread(() -> android.widget.Toast.makeText(
            MainActivity.this,
            message,
            android.widget.Toast.LENGTH_LONG
        ).show());
    }

    private static boolean isInternalWebViewHost(String host) {
        if (host == null) return false;
        return HOST.equalsIgnoreCase(host);
    }

    private static boolean allowedHost(String host) {
        return HOST.equals(host);
    }

    private String deepUrl(Intent intent) {
        try {
            Uri data = intent == null ? null : intent.getData();
            if (data == null || !SCHEME.equals(data.getScheme())) return null;
            String code = data.getQueryParameter("c");
            if (code == null || !code.matches("[a-f0-9]{12}")) return null;
            String home = homeUrl();
            return home + (home.contains("?") ? "&" : "?") + "hc=" + code;
        } catch (Exception ignored) { return null; }
    }

    private boolean isExternalReturnIntent(Intent intent) {
        try {
            Uri data = intent == null ? null : intent.getData();
            if (data == null || !SCHEME.equalsIgnoreCase(data.getScheme())) return false;
            return "return".equalsIgnoreCase(data.getHost())
                || "/return".equalsIgnoreCase(data.getPath());
        } catch (Exception ignored) { return false; }
    }

    private void handleExternalReturn(Intent intent) {
        if (web == null) return;
        String status = "completed";
        try {
            Uri data = intent == null ? null : intent.getData();
            String supplied = data == null ? null : data.getQueryParameter("status");
            if ("success".equalsIgnoreCase(supplied)
                || "cancelled".equalsIgnoreCase(supplied)
                || "failed".equalsIgnoreCase(supplied)) status = supplied.toLowerCase(java.util.Locale.ROOT);
        } catch (Exception ignored) {}
        final String safeStatus = status;
        web.post(() -> {
            if (web == null) return;
            String js = "window.dispatchEvent(new CustomEvent('lvndr:external-return',{detail:{status:"
                + JSONObject.quote(safeStatus) + "}}));";
            web.evaluateJavascript(js, null);
        });
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (isExternalReturnIntent(intent)) {
            handleExternalReturn(intent);
            return;
        }
        String target = deepUrl(intent);
        if (target != null && web != null) web.loadUrl(target);
    }

    private void persistWebViewState() {
        if (web == null) return;
        try {
            String url = web.getUrl();
            if (!isTrustedUrl(url) || url.contains("/__offline__/")) return;
            Bundle snapshot = new Bundle();
            if (web.saveState(snapshot) == null) return;
            Parcel parcel = Parcel.obtain();
            try {
                snapshot.writeToParcel(parcel, 0);
                byte[] bytes = parcel.marshall();
                // Keep the snapshot bounded; the URL fallback remains available if it is too large.
                if (bytes.length > 900000) return;
                String encoded = Base64.encodeToString(bytes, Base64.NO_WRAP);
                getSharedPreferences("web_session", MODE_PRIVATE).edit()
                    .putString("last_trusted_url", url)
                    .putString("webview_state_v1", encoded)
                    .putLong("webview_state_saved_at", System.currentTimeMillis())
                    .apply();
            } finally { parcel.recycle(); }
        } catch (Exception error) {
            Log.w("LAVNDR_STATE", "Could not persist WebView navigation state.", error);
        }
    }

    private boolean restorePersistedWebState() {
        try {
            android.content.SharedPreferences prefs = getSharedPreferences("web_session", MODE_PRIVATE);
            String encoded = prefs.getString("webview_state_v1", "");
            long savedAt = prefs.getLong("webview_state_saved_at", 0L);
            if (encoded.isEmpty() || savedAt <= 0L || System.currentTimeMillis() - savedAt > 7L * 24L * 60L * 60L * 1000L) return false;
            byte[] bytes = Base64.decode(encoded, Base64.NO_WRAP);
            Parcel parcel = Parcel.obtain();
            try {
                parcel.unmarshall(bytes, 0, bytes.length);
                parcel.setDataPosition(0);
                Bundle snapshot = Bundle.CREATOR.createFromParcel(parcel);
                snapshot.setClassLoader(getClassLoader());
                return web.restoreState(snapshot) != null;
            } finally { parcel.recycle(); }
        } catch (Exception error) {
            Log.w("LAVNDR_STATE", "Saved WebView state was unavailable; using trusted URL fallback.", error);
            return false;
        }
    }

    private void flushPageState(){
        if(web==null||!isTrustedOrigin())return;
        try {
            web.evaluateJavascript("try{if(window.LvndrPageState&&typeof window.LvndrPageState.save==='function')window.LvndrPageState.save()}catch(e){}", null);
        } catch(Exception ignored) {}
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        flushPageState();
        if (web != null) web.saveState(outState);
        persistWebViewState();
        super.onSaveInstanceState(outState);
    }

    @Override protected void onPause(){
        flushPageState();
        persistWebViewState();
        try { if (web != null && isTrustedUrl(web.getUrl())) getSharedPreferences("web_session", MODE_PRIVATE).edit().putString("last_trusted_url", web.getUrl()).apply(); } catch (Exception ignored) {}
        saveSessionFromPage();
        super.onPause();
    }
    @Override protected void onDestroy() {
        pushHandler.removeCallbacksAndMessages(null);
        if(connectivityManager!=null&&networkCallback!=null){try{connectivityManager.unregisterNetworkCallback(networkCallback);}catch(Exception ignored){}networkCallback=null;}
        if(android.os.Build.VERSION.SDK_INT>=33&&predictiveBackCallback!=null){try{getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(predictiveBackCallback);}catch(Exception ignored){}predictiveBackCallback=null;}
        if (fileChooserCallback != null) { fileChooserCallback.onReceiveValue(null); fileChooserCallback = null; }
        if (apkDownloadReceiver != null) { try { unregisterReceiver(apkDownloadReceiver); } catch (Exception ignored) {} apkDownloadReceiver = null; }
        if (web != null) { web.stopLoading(); web.removeAllViews(); web.destroy(); web = null; }
        if (activeInstance == this) activeInstance = null;
        pushExecutor.shutdownNow(); super.onDestroy();
    }
    private void handleBackNavigation() { if (web != null && web.canGoBack()) web.goBack(); else finish(); }
    @Override public void onBackPressed() { handleBackNavigation(); }
}

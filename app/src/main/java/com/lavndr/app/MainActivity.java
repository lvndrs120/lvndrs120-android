package com.lavndr.app;

import android.app.Activity;
import android.content.Intent;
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
import java.util.HashSet;
import java.util.Set;
import android.os.Bundle;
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
    private boolean sessionRestoreAttempted = false;
    private final Runnable sessionSavePoll = new Runnable() { @Override public void run() { saveSessionFromPage(); pushHandler.postDelayed(this, 8000); } };
    private static MainActivity activeInstance;
    private static final String PUSH_URL = "https://weathered-rice-9b91.omsomer1.workers.dev?action=register_device";
    private static final String LOGIN_DIAGNOSTIC_URL = "https://weathered-rice-9b91.omsomer1.workers.dev";
    private volatile boolean loginDiagnosticSending = false;
    private final Object loginDiagnosticTraceLock = new Object();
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
        rootLayout.addView(splashOverlay,new FrameLayout.LayoutParams(-1,-1)); pushHandler.postDelayed(splashTimeout,8000);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        try { settings.setUserAgentString(settings.getUserAgentString() + " LavndrApp/" + BuildConfig.VERSION_NAME + "/" + BuildConfig.VERSION_CODE + " LavndrApp/LAVNDR120/" + BuildConfig.VERSION_CODE + " MktApp/2/" + BuildConfig.VERSION_CODE); }
        catch (Exception ignored) {}
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setTextZoom(100); settings.setMediaPlaybackRequiresUserGesture(false); settings.setSupportMultipleWindows(false); settings.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptCookie(true); CookieManager.getInstance().setAcceptThirdPartyCookies(web,true); web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        settings.setCacheMode(online ? WebSettings.LOAD_DEFAULT : WebSettings.LOAD_CACHE_ELSE_NETWORK);
        web.setBackgroundColor(Color.parseColor("#04040A"));

        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public String pushRetry() { runOnUiThread(() -> { saveSessionFromPage(); retryPushRegistration(); }); return "started"; }
            @JavascriptInterface public void sessionChanged() { runOnUiThread(() -> registerPushFromPage(false)); }
            @JavascriptInterface public String pushStatus() { return pushStatusJson(); }
            @JavascriptInterface public boolean isApp() { return true; }
            @JavascriptInterface public void retry() { runOnUiThread(() -> retryCurrentPage()); }
            @JavascriptInterface public String getSavedSession() { try { return isTrustedOrigin() ? getSharedPreferences("web_session", MODE_PRIVATE).getString("builder_session", "{}") : "{}"; } catch (Exception ignored) { return "{}"; } }
            @JavascriptInterface public void saveSession(String value) { try { if (isTrustedOrigin()) saveSessionJson(value); } catch (Exception ignored) {} }
            @JavascriptInterface public void clearSavedSession() { try { if (isTrustedOrigin()) getSharedPreferences("web_session", MODE_PRIVATE).edit().remove("builder_session").apply(); } catch (Exception ignored) {} }
            @JavascriptInterface public String fcm() {
                try { return getSharedPreferences("mkt_push", MODE_PRIVATE).getString("fcm", ""); }
                catch (Exception ignored) { return ""; }
            }
            @JavascriptInterface public void signIn() {
                runOnUiThread(() -> beginGoogleSignIn());
            }
            @JavascriptInterface public void loginDiagnostic(String payload) {
                queueLoginDiagnostic(payload);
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
            @Override public void onProgressChanged(WebView view,int progress){
                // WebView can emit late subresource progress callbacks after the main
                // page reached 100%. Do not restart the gold bar until a new page load.
                if(pageProgress!=null&&!pageProgressFinished){
                    if(progress<100){
                        pushHandler.removeCallbacks(progressHideRunnable);
                        pageProgress.setProgress(progress);
                        pageProgress.setVisibility(View.VISIBLE);
                    } else {
                        pageProgressFinished=true;
                        pageProgress.setProgress(100);
                        pushHandler.removeCallbacks(progressHideRunnable);
                        pushHandler.postDelayed(progressHideRunnable,250);
                    }
                }
                if(progress>=100)hideSplash();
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
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) { super.onPageStarted(view, url, favicon); currentPageUrl = url == null ? "" : url; pageProgressFinished=false; sessionRestoreAttempted=false; if (isTrustedUrl(url) && !url.startsWith("https://lvndrs120.github.io/__offline__/")) { lastPageUrl=url; offlinePageShowing=false; } }
            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) { super.doUpdateVisitedHistory(view, url, isReload); currentPageUrl = url == null ? "" : url; }
            @Override public void onPageFinished(WebView view, String url) { super.onPageFinished(view, url); currentPageUrl = url == null ? "" : url; pageProgressFinished=true; if(pageProgress!=null){pushHandler.removeCallbacks(progressHideRunnable);pageProgress.setVisibility(View.GONE);} hideSplash(); if (isTrustedUrl(url) && !url.startsWith("https://lvndrs120.github.io/__offline__/")) { offlinePageShowing=false; installLoginDiagnosticHook(); boolean restoring=restoreBuilderSession(url); if(!restoring){installSessionPersistenceHook();saveSessionFromPage();} registerPushFromPage(false); } }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(java.util.Locale.ROOT);
                if (path.endsWith(".apk") || path.endsWith(".pdf")) {
                    try { Intent external = new Intent(Intent.ACTION_VIEW, uri); external.setDataAndType(uri, path.endsWith(".apk") ? "application/vnd.android.package-archive" : "application/pdf"); startActivity(external); } catch (Exception ignored) {}
                    return true;
                }
                if ("https".equals(uri.getScheme()) && allowedHost(uri.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
                return true;
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    lastPageUrl=request.getUrl().toString(); offlinePageShowing=true; view.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
                    String html="<html dir='rtl'><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:#04040A;color:#eee;font-family:sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;text-align:center'><div style='padding:24px'><div style='font-size:34px;letter-spacing:6px;color:#C9A84C;font-weight:700'>LAVNDR120</div><p style='font-size:17px;margin:22px 0 4px'>لا يوجد اتصال بالإنترنت</p><p style='font-size:13px;color:#888;margin:0'>افتح التطبيق مرة واحدة وأنت متصل ليحفظ نفسه، وبعدها يعمل بلا إنترنت</p><button onclick='if(window.LavndrApp)LavndrApp.retry()' style='margin-top:26px;padding:13px 34px;border-radius:40px;border:1px solid #C9A84C;background:#C9A84C;color:#1a1230;font-size:16px;font-weight:700'>إعادة المحاولة</button></div></body></html>";
                    view.loadDataWithBaseURL("https://lvndrs120.github.io/__offline__/",html,"text/html; charset=utf-8","UTF-8",null);
                }
            }
        });

        if (state == null) {
            String deepLink = deepUrl(getIntent());
            web.loadUrl(deepLink != null ? deepLink : homeUrl());
        } else {
            web.restoreState(state);
        }
        pushHandler.postDelayed(pushPoll, 2500);
        pushHandler.postDelayed(sessionSavePoll, 8000);
        monitorDefaultNetwork();
    }

    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private void showSplashForRetry(){if(splashOverlay==null)return;pushHandler.removeCallbacks(splashTimeout);splashOverlay.animate().cancel();splashOverlay.setAlpha(1f);splashOverlay.setVisibility(View.VISIBLE);pushHandler.postDelayed(splashTimeout,8000);}
    private void hideSplash(){if(splashOverlay!=null&&splashOverlay.getVisibility()==View.VISIBLE){splashOverlay.animate().alpha(0f).setDuration(350).withEndAction(()->{if(splashOverlay!=null)splashOverlay.setVisibility(View.GONE);}).start();pushHandler.removeCallbacks(splashTimeout);}}
    private boolean isTrustedUrl(String v){try{Uri u=Uri.parse(v);return "https".equals(u.getScheme())&&HOST.equals(u.getHost());}catch(Exception e){return false;}}
    private boolean isTrustedOrigin(){return isTrustedUrl(currentPageUrl);}
    private boolean hasInternetConnection(){try{Network n=connectivityManager==null?null:connectivityManager.getActiveNetwork();NetworkCapabilities c=n==null?null:connectivityManager.getNetworkCapabilities(n);return c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);}catch(Exception e){return false;}}
    private void monitorDefaultNetwork(){if(connectivityManager==null||networkCallback!=null)return;networkCallback=new ConnectivityManager.NetworkCallback(){@Override public void onAvailable(Network n){runOnUiThread(()->updateNetworkState(true));}@Override public void onLost(Network n){runOnUiThread(()->updateNetworkState(hasInternetConnection()));}@Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){runOnUiThread(()->updateNetworkState(c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)));}};try{connectivityManager.registerDefaultNetworkCallback(networkCallback);}catch(Exception ignored){}}
    private void updateNetworkState(boolean c){online=c;if(web!=null)web.getSettings().setCacheMode(online?WebSettings.LOAD_DEFAULT:WebSettings.LOAD_CACHE_ELSE_NETWORK);if(online)flushPendingLoginDiagnostics();if(online&&offlinePageShowing&&web!=null){offlinePageShowing=false;web.loadUrl(lastPageUrl.isEmpty()?homeUrl():lastPageUrl);}}
    private void retryCurrentPage(){online=hasInternetConnection();if(web==null)return;showSplashForRetry();web.getSettings().setCacheMode(online?WebSettings.LOAD_DEFAULT:WebSettings.LOAD_CACHE_ELSE_NETWORK);if(online){offlinePageShowing=false;web.loadUrl(lastPageUrl.isEmpty()?homeUrl():lastPageUrl);}else if(!lastPageUrl.isEmpty())web.loadUrl(lastPageUrl);}
    private void saveSessionJson(String raw){try{JSONObject src=new JSONObject(raw==null?"{}":raw),safe=new JSONObject();for(String k:new String[]{"appb_token","appb_email","lavndr_token","lavndr_email"}){String v=src.optString(k,"");if(v.length()>4096)v="";safe.put(k,v);}if(safe.optString("appb_token").isEmpty()&&safe.optString("lavndr_token").isEmpty())getSharedPreferences("web_session",MODE_PRIVATE).edit().remove("builder_session").apply();else getSharedPreferences("web_session",MODE_PRIVATE).edit().putString("builder_session",safe.toString()).apply();}catch(Exception ignored){}}
    private void saveSessionFromPage(){if(web==null||!isTrustedOrigin())return;web.evaluateJavascript("(function(){try{var s=sessionStorage,o={};['appb_token','appb_email','lavndr_token','lavndr_email'].forEach(function(k){o[k]=s.getItem(k)||''});return JSON.stringify(o)}catch(e){return '{}'}})()",v->{try{Object d=new org.json.JSONTokener(v==null?"null":v).nextValue();if(d instanceof String)saveSessionJson((String)d);}catch(Exception ignored){}});}
    private boolean restoreBuilderSession(String url){if(web==null||!isTrustedUrl(url)||sessionRestoreAttempted)return false;sessionRestoreAttempted=true;String saved=getSharedPreferences("web_session",MODE_PRIVATE).getString("builder_session","{}");try{JSONObject d=new JSONObject(saved);if(d.optString("appb_token").isEmpty()&&d.optString("lavndr_token").isEmpty())return false;String js="(function(){try{var s=sessionStorage;if(!(s.getItem('appb_token')||s.getItem('lavndr_token'))){var d="+JSONObject.quote(saved)+";['appb_token','appb_email','lavndr_token','lavndr_email'].forEach(function(k){if(d[k])s.setItem(k,d[k])});location.reload()}}catch(e){}})();";web.evaluateJavascript(js,null);return true;}catch(Exception ignored){return false;}}
    private void installSessionPersistenceHook(){if(web==null||!isTrustedOrigin())return;String js="(function(){try{if(window.__lvnSessionHook)return;window.__lvnSessionHook=1;var s=sessionStorage,keys=['appb_token','appb_email','lavndr_token','lavndr_email'];var save=function(){var o={};keys.forEach(function(k){o[k]=s.getItem(k)||''});try{if(window.LavndrApp&&typeof window.LavndrApp.saveSession==='function')window.LavndrApp.saveSession(JSON.stringify(o));}catch(e){}};var notify=function(){try{if(window.LavndrApp&&typeof window.LavndrApp.sessionChanged==='function')window.LavndrApp.sessionChanged();}catch(e){}};var set=s.setItem.bind(s),rem=s.removeItem.bind(s),clr=s.clear?s.clear.bind(s):null;s.setItem=function(k,v){set(k,v);if(keys.indexOf(k)>=0)save();if((k==='lavndr_token'||k==='mkv2_token')&&v)notify()};s.removeItem=function(k){rem(k);if(k==='lavndr_token'||k==='mkv2_token')notify();if(keys.indexOf(k)>=0){if(!(s.getItem('appb_token')||s.getItem('lavndr_token'))){try{if(window.LavndrApp&&typeof window.LavndrApp.clearSavedSession==='function')window.LavndrApp.clearSavedSession();}catch(e){}}else save()}};if(clr)s.clear=function(){clr();notify();try{if(window.LavndrApp&&typeof window.LavndrApp.clearSavedSession==='function')window.LavndrApp.clearSavedSession();}catch(e){}}}catch(e){}})();";web.evaluateJavascript(js,null);}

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
    @Override protected void onResume() { super.onResume(); registerPushFromPage(); flushPendingLoginDiagnostics(); }

    private void installLoginDiagnosticHook() {
        if (web == null || !isTrustedOrigin()) return;
        String js =
            "(function(){" +
            "try{" +
            "var showStage=function(stage,detail){try{var box=document.getElementById('lvnLoginLiveStatus');if(!box){box=document.createElement('div');box.id='lvnLoginLiveStatus';box.style.cssText='display:block;margin:16px auto 0;padding:12px 14px;max-width:320px;width:calc(100% - 28px);box-sizing:border-box;border:1px solid rgba(201,168,76,.55);border-radius:12px;background:rgba(201,168,76,.08);color:#e8d7a4;text-align:right;font:12px/1.8 sans-serif;direction:rtl;white-space:normal;word-break:break-word';var msg=document.getElementById('loginMsg');if(msg&&msg.parentNode)msg.parentNode.insertBefore(box,msg.nextSibling);else document.body.appendChild(box);}var labels={google_signin_started:'١. بدأ تسجيل الدخول عبر Google',google_credential_received:'٢. تم استلام بيانات الحساب من Google',google_handler_invoked:'٣. يجري تسليم بيانات الحساب لصفحة الدخول',google_handler_missing:'تعذر العثور على معالج تسجيل الدخول في الصفحة',google_credential_error:'توقفت خطوة التحقق من Google',google_credential_start_error:'تعذر بدء نافذة التحقق من Google',google_credential_invalid:'أعادت Google بيانات اعتماد غير متوقعة',worker_request_started:'٤. يجري الاتصال بخادم LAVNDR120',worker_response:'٥. وصل رد خادم LAVNDR120',fetch_failed:'فشل الاتصال بالخادم',response_json_failed:'وصل رد الخادم لكن تعذرت قراءة بياناته'};var h=document.createElement('div');h.style.cssText='font-weight:700;color:#F0D080';h.textContent=labels[stage]||String(stage||'حالة تسجيل الدخول');var d=document.createElement('div');d.style.cssText='margin-top:4px;color:#ddd';d.textContent=String(detail||'').slice(0,220);box.replaceChildren(h,d);if(stage==='worker_response'&&/تحقق الخادم من الحساب بنجاح/.test(String(detail||''))&&!window.__lvnPostLoginObserver){var loginMessage=document.getElementById('loginMsg');if(loginMessage&&typeof MutationObserver!=='undefined'){window.__lvnPostLoginObserver=new MutationObserver(function(){var message=String(loginMessage.innerText||loginMessage.textContent||'').trim();if(/فشل الاتصال|حاول مرة اخرى|حاول مرة أخرى|تعذر الاتصال|تعذّر الاتصال/i.test(message)&&!window.__lvnPostLoginUiErrorSent){window.__lvnPostLoginUiErrorSent=true;try{if(window.LavndrApp&&typeof window.LavndrApp.loginDiagnostic==='function')window.LavndrApp.loginDiagnostic(JSON.stringify({stage:'fetch_failed',errorName:'POST_LOGIN_UI_ERROR',errorMessage:message.slice(0,400),httpStatus:0,requestUrl:location.origin+location.pathname,pageUrl:location.origin+location.pathname}));}catch(_){}}});window.__lvnPostLoginObserver.observe(loginMessage,{childList:true,subtree:true,characterData:true,attributes:true});}}if(['worker_request_started','worker_response','session_saved','dashboard_boot_started','dashboard_data_started','dashboard_data_finished','dashboard_data_failed'].indexOf(stage)>=0&&window.LavndrApp&&typeof window.LavndrApp.loginDiagnostic==='function'){window.LavndrApp.loginDiagnostic(JSON.stringify({stage:stage,errorName:'',errorMessage:String(detail||'').slice(0,500),httpStatus:Number((String(detail||'').match(/HTTP\\s+(\\d+)/)||[])[1]||0),requestUrl:location.origin+location.pathname,pageUrl:location.origin+location.pathname}));}}catch(_){}};window.__lvnShowLoginStage=showStage;window.__lvnShowDiagnosticTransport=function(detail){try{var box=document.getElementById('lvnLoginLiveStatus');if(!box){showStage('worker_request_started','');box=document.getElementById('lvnLoginLiveStatus');}var t=document.getElementById('lvnLoginDiagTransport');if(!t){t=document.createElement('div');t.id='lvnLoginDiagTransport';t.style.cssText='margin-top:6px;padding-top:6px;border-top:1px solid rgba(201,168,76,.25);color:#9fe0ad;font-weight:600';box.appendChild(t);}t.textContent='حالة إرسال التشخيص: '+String(detail||'').slice(0,180);}catch(_){}};if(window.__lvnDiagnosticTransportPending){window.__lvnShowDiagnosticTransport(window.__lvnDiagnosticTransportPending);window.__lvnDiagnosticTransportPending='';}try{if(!window.__lvnSessionStageHook){window.__lvnSessionStageHook=1;var _ss=sessionStorage.setItem.bind(sessionStorage);sessionStorage.setItem=function(k,v){_ss(k,v);if(k==='lavndr_token'&&v)showStage('session_saved','تم حفظ جلسة الدخول محلياً دون عرض الرمز.');};}if(typeof window.boot==='function'&&!window.__lvnBootStageHook){window.__lvnBootStageHook=1;var _boot=window.boot;window.boot=function(){showStage('dashboard_boot_started','تم قبول الجلسة؛ يجري فتح لوحة الحساب.');return _boot.apply(this,arguments);};}if(typeof window.loadData==='function'&&!window.__lvnDataStageHook){window.__lvnDataStageHook=1;var _loadData=window.loadData;window.loadData=function(){showStage('dashboard_data_started','بدأ تحميل بيانات الحساب من الخادم.');var _result=_loadData.apply(this,arguments);if(_result&&typeof _result.then==='function')return _result.then(function(v){var m=document.getElementById('mainWrap'),visible=!!(m&&m.style.display!=='none');showStage('dashboard_data_finished',visible?'انتهى تحميل البيانات وأصبحت لوحة الحساب ظاهرة.':'انتهت محاولة التحميل لكن لوحة الحساب لم تظهر.');return v;},function(e){showStage('dashboard_data_failed',String(e&&e.message||e||'تعذر تحميل البيانات'));throw e;});return _result;};}}catch(_){ }" +
            "var report=function(stage,error,response,url){try{showStage(stage,String(error&&error.message||error||''));" +
            "var u='';try{var x=new URL(url||(response&&response.url)||location.href);u=x.origin+x.pathname;}catch(_){};" +
            "if(window.__lvnLoginDiagSent)return;window.__lvnLoginDiagSent=true;" +
            "var p={stage:stage,errorName:String(error&&error.name||''),errorMessage:String(error&&error.message||error||'').slice(0,500)," +
            "httpStatus:response?Number(response.status||0):0,contentType:response&&response.headers?String(response.headers.get('content-type')||'').slice(0,160):''," +
            "requestUrl:u,pageUrl:location.origin+location.pathname};" +
            "if(window.LavndrApp&&typeof window.LavndrApp.loginDiagnostic==='function')window.LavndrApp.loginDiagnostic(JSON.stringify(p));" +
            "}catch(_){}};" +
            "var isLoginBody=function(b){try{if(typeof b==='string')return JSON.parse(b).action==='login';" +
            "if(b&&typeof b==='object'&&typeof b.action==='string')return b.action==='login';" +
            "if(b instanceof URLSearchParams)return b.get('action')==='login';}catch(_){}return false;};" +
            "if(typeof window.fetch==='function'&&!window.__lvnLoginDiagFetch){var original=window.fetch;" +
            "window.fetch=function(input,init){var url='';try{url=typeof input==='string'?input:(input&&input.url)||'';}catch(_){};" +
            "var body=init&&init.body;var workerUrl=/weathered-rice-9b91\\.omsomer1\\.workers\\.dev/i.test(url);var login=isLoginBody(body)||(workerUrl&&!!window.__lvnLoginDiagPending);if(login){window.__lvnLoginDiagPending=false;showStage('worker_request_started','بدأ إرسال طلب التحقق إلى الخادم.');}" +
            "if(!login&&input&&typeof Request!=='undefined'&&input instanceof Request){try{var clone=input.clone();return clone.text().then(function(t){" +
            "var yes=isLoginBody(t)||(/weathered-rice-9b91\\.omsomer1\\.workers\\.dev/i.test(url)&&!!window.__lvnLoginDiagPending);if(yes)window.__lvnLoginDiagPending=false;var promise=original.apply(this,[input,init]);" +
            "return yes?promise.then(function(res){var j=res.json.bind(res);res.json=function(){return j().catch(function(e){report('response_json_failed',e,res,url);throw e;});};return res;})" +
            ".catch(function(e){report('fetch_failed',e,null,url);throw e;}):promise;" +
            "}.bind(this));}catch(_){}};" +
            "var promise=original.apply(this,arguments);if(!login)return promise;" +
            "return promise.then(function(res){if(login){showStage('worker_response','وصل رد الخادم: HTTP '+res.status);try{res.clone().json().then(function(data){if(data&&data.error)showStage('worker_response','رد الخادم: '+String(data.error).slice(0,120));else if(data&&data.token)showStage('worker_response','تحقق الخادم من الحساب بنجاح.');else showStage('worker_response','وصل رد الخادم، لكن بيانات الدخول غير مكتملة.');}).catch(function(){showStage('worker_response','وصل رد الخادم: HTTP '+res.status+' (تعذرت قراءة JSON)');});}catch(_){}}if(res.status>=400)report('fetch_failed',new Error('HTTP '+res.status),res,url);var j=res.json.bind(res);res.json=function(){return j().catch(function(e){report('response_json_failed',e,res,url);throw e;});};return res;})" +
            ".catch(function(e){report('fetch_failed',e,null,url);throw e;});};" +
            "window.__lvnLoginDiagFetch=true;}" +
            "if(typeof XMLHttpRequest!=='undefined'&&!window.__lvnLoginDiagXhr){var xo=XMLHttpRequest.prototype.open,xs=XMLHttpRequest.prototype.send;" +
            "XMLHttpRequest.prototype.open=function(m,u){this.__lvnDiagUrl=String(u||'');return xo.apply(this,arguments);};" +
            "XMLHttpRequest.prototype.send=function(body){var x=this,login=isLoginBody(body);if(login){x.addEventListener('error',function(e){report('fetch_failed',e,null,x.__lvnDiagUrl);});" +
            "x.addEventListener('load',function(){if(x.status===0)report('fetch_failed',new Error('XHR status 0'),null,x.__lvnDiagUrl);});}" +
            "return xs.apply(this,arguments);};window.__lvnLoginDiagXhr=true;}" +
            // Do not report UI text as a network failure: it would consume the one-shot
            // diagnostic flag before the actual Worker fetch/XHR failure is captured. +
            "}catch(e){try{console.warn('LAVNDR login diagnostic hook',e);}catch(_){}}})();";
        web.evaluateJavascript(js, null);
    }

    private void queueLoginDiagnostic(String raw) {
        if (raw == null || raw.length() > 4000 || isFinishing()) return;
        try {
            JSONObject source = new JSONObject(raw);
            String originalStage = source.optString("stage", "");
            android.content.SharedPreferences prefs = getSharedPreferences("login_diagnostics", MODE_PRIVATE);

            // The deployed Apps Script contract accepts only these two stage names.
            // Keep the complete Android journey locally and attach it to the next
            // genuine failure event, rather than queueing rejected success events.
            org.json.JSONArray trace;
            synchronized (loginDiagnosticTraceLock) {
                try { trace = new org.json.JSONArray(prefs.getString("trace", "[]")); }
                catch (Exception ignored) { trace = new org.json.JSONArray(); }
                String traceLine = originalStage + ": " + safeDiagnosticText(source.optString("errorMessage", ""), 100);
                trace.put(traceLine);
                while (trace.length() > 8) {
                    org.json.JSONArray trimmed = new org.json.JSONArray();
                    for (int i = trace.length() - 8; i < trace.length(); i++) trimmed.put(trace.opt(i));
                    trace = trimmed;
                }
                prefs.edit().putString("trace", trace.toString()).apply();
            }

            boolean acceptedStage = "fetch_failed".equals(originalStage) || "response_json_failed".equals(originalStage);
            boolean genuineFailure = acceptedStage || originalStage.endsWith("_failed") ||
                "google_credential_error".equals(originalStage) ||
                "google_credential_start_error".equals(originalStage) ||
                "google_handler_missing".equals(originalStage) ||
                "google_credential_invalid".equals(originalStage);
            if (!genuineFailure) return;

            String stage = acceptedStage ? originalStage : "fetch_failed";
            String originalError = source.optString("errorName", "");
            if (!acceptedStage) originalError = originalStage + (originalError.isEmpty() ? "" : ":" + originalError);
            String originalMessage = source.optString("errorMessage", "");
            String traceText = trace.toString();
            source.put("stage", stage);
            source.put("errorName", originalError);
            source.put("errorMessage", (originalMessage + (traceText.length() > 2 ? " | Android trace " + traceText : "")).substring(
                0, Math.min(500, (originalMessage + (traceText.length() > 2 ? " | Android trace " + traceText : "")).length())));

            String installId = prefs.getString("install_id", "");
            if (installId.isEmpty()) {
                installId = java.util.UUID.randomUUID().toString();
                prefs.edit().putString("install_id", installId).apply();
            }
            JSONObject record = new JSONObject();
            record.put("action", "login_diagnostic");
            record.put("eventId", java.util.UUID.randomUUID().toString());
            record.put("createdAt", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", java.util.Locale.US).format(new java.util.Date()));
            record.put("installId", installId);
            record.put("appVersion", BuildConfig.VERSION_NAME);
            record.put("versionCode", BuildConfig.VERSION_CODE);
            record.put("androidVersion", android.os.Build.VERSION.RELEASE == null ? "" : android.os.Build.VERSION.RELEASE);
            record.put("stage", stage);
            record.put("errorName", safeDiagnosticText(source.optString("errorName", ""), 100));
            record.put("errorMessage", safeDiagnosticText(source.optString("errorMessage", ""), 500));
            record.put("httpStatus", source.optInt("httpStatus", 0));
            record.put("contentType", safeDiagnosticText(source.optString("contentType", ""), 160));
            record.put("requestUrl", safeDiagnosticUrl(source.optString("requestUrl", "")));
            record.put("pageUrl", safeDiagnosticUrl(source.optString("pageUrl", "")));
            record.put("networkType", loginDiagnosticNetworkType());
            record.put("online", hasInternetConnection());

            org.json.JSONArray pending;
            try { pending = new org.json.JSONArray(prefs.getString("pending", "[]")); }
            catch (Exception ignored) { pending = new org.json.JSONArray(); }
            pending.put(record);
            while (pending.length() > 8) {
                org.json.JSONArray trimmed = new org.json.JSONArray();
                for (int i = pending.length() - 8; i < pending.length(); i++) trimmed.put(pending.opt(i));
                pending = trimmed;
            }
            prefs.edit().putString("pending", pending.toString()).apply();
            Log.w("LAVNDR_LOGIN_DIAG", stage + " (" + originalStage + "): " + record.optString("errorName") + " / " + record.optString("errorMessage"));
            flushPendingLoginDiagnostics();
        } catch (Exception e) {
            Log.w("LAVNDR_LOGIN_DIAG", "Could not queue login diagnostic", e);
        }
    }

    private void showLoginDiagnosticTransport(String detail) {
        if (web == null || isFinishing()) return;
        final String safe = safeDiagnosticText(detail, 180);
        runOnUiThread(() -> {
            try {
                if (web == null) return;
                web.evaluateJavascript("(function(){var d=" + JSONObject.quote(safe) +
                    ";if(window.__lvnShowDiagnosticTransport)window.__lvnShowDiagnosticTransport(d);" +
                    "else window.__lvnDiagnosticTransportPending=d;})();", null);
            } catch (Exception ignored) {}
        });
    }

    private String safeDiagnosticText(String value, int max) {
        String safe = value == null ? "" : value;
        safe = safe.replaceAll("(?i)bearer\\s+[^\\s,;]+", "[redacted]");
        safe = safe.replaceAll("[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{10,}", "[redacted]");
        safe = safe.replaceAll("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", "[email]");
        return safe.length() > max ? safe.substring(0, max) : safe;
    }

    private String safeDiagnosticUrl(String value) {
        try {
            Uri uri = Uri.parse(value);
            if (uri.getScheme() == null || uri.getHost() == null) return "";
            return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "") +
                (uri.getPath() == null ? "" : uri.getPath());
        } catch (Exception ignored) { return ""; }
    }

    private String loginDiagnosticNetworkType() {
        try {
            Network network = connectivityManager == null ? null : connectivityManager.getActiveNetwork();
            NetworkCapabilities caps = network == null ? null : connectivityManager.getNetworkCapabilities(network);
            if (caps == null) return "none";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "cellular";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "ethernet";
            return "other";
        } catch (Exception ignored) { return "unknown"; }
    }

    private void flushPendingLoginDiagnostics() {
        if (loginDiagnosticSending || isFinishing()) return;
        loginDiagnosticSending = true;
        try {
            pushExecutor.execute(() -> {
                try {
                    android.content.SharedPreferences prefs = getSharedPreferences("login_diagnostics", MODE_PRIVATE);
                    org.json.JSONArray pending;
                    try { pending = new org.json.JSONArray(prefs.getString("pending", "[]")); }
                    catch (Exception ignored) { pending = new org.json.JSONArray(); }

                    // Remove legacy queued success-stage events. The Apps Script
                    // endpoint explicitly accepts only fetch_failed and response_json_failed.
                    org.json.JSONArray compatible = new org.json.JSONArray();
                    for (int i = 0; i < pending.length(); i++) {
                        JSONObject item = pending.optJSONObject(i);
                        if (item == null) continue;
                        String stage = item.optString("stage", "");
                        if ("fetch_failed".equals(stage) || "response_json_failed".equals(stage)) compatible.put(item);
                    }
                    pending = compatible;
                    prefs.edit().putString("pending", pending.toString()).apply();

                    for (int i = 0; i < pending.length(); i++) {
                        JSONObject item = pending.optJSONObject(i);
                        if (item == null) continue;
                        HttpURLConnection connection = null;
                        try {
                            connection = (HttpURLConnection) new URL(LOGIN_DIAGNOSTIC_URL).openConnection();
                            connection.setRequestMethod("POST");
                            connection.setConnectTimeout(10000);
                            connection.setReadTimeout(12000);
                            connection.setDoOutput(true);
                            connection.setRequestProperty("Content-Type", "text/plain;charset=utf-8");
                            try (OutputStream os = connection.getOutputStream()) {
                                os.write(item.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            }
                            int status = connection.getResponseCode();
                            java.io.InputStream stream = status >= 200 && status < 400 ? connection.getInputStream() : connection.getErrorStream();
                            StringBuilder responseText = new StringBuilder();
                            if (stream != null) try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) {
                                String line;
                                while ((line = reader.readLine()) != null) responseText.append(line);
                            }
                            JSONObject response = new JSONObject(responseText.toString());
                            if (status < 200 || status >= 300 || !response.optBoolean("ok", false)) {
                                String reason = "لم يؤكد الخادم حفظ سجل التشخيص (HTTP " + status + ", " + response.optString("error", "not_acknowledged") + ").";
                                Log.w("LAVNDR_LOGIN_DIAG", reason);
                                showLoginDiagnosticTransport(reason);
                                break;
                            }
                            String eventId = item.optString("eventId", "");
                            org.json.JSONArray latest;
                            try { latest = new org.json.JSONArray(prefs.getString("pending", "[]")); }
                            catch (Exception ignored) { latest = new org.json.JSONArray(); }
                            org.json.JSONArray remaining = new org.json.JSONArray();
                            for (int j = 0; j < latest.length(); j++) {
                                JSONObject queued = latest.optJSONObject(j);
                                if (queued != null && !eventId.equals(queued.optString("eventId", ""))) remaining.put(queued);
                            }
                            prefs.edit().putString("pending", remaining.toString()).apply();
                            if (response.optBoolean("rateLimited", false)) {
                                showLoginDiagnosticTransport("استلم الخادم الحدث، لكن حد التسجيل المؤقت منع إضافة صف جديد.");
                            } else {
                                showLoginDiagnosticTransport("أكد الخادم استلام سجل الفشل وحفظه (HTTP " + status + ").");
                            }
                            synchronized (loginDiagnosticTraceLock) { prefs.edit().remove("trace").apply(); }
                        } catch (Exception e) {
                            String reason = "تعذر إرسال سجل التشخيص: " + safeDiagnosticText(String.valueOf(e.getMessage()), 120);
                            Log.w("LAVNDR_LOGIN_DIAG", reason, e);
                            showLoginDiagnosticTransport(reason);
                            break;
                        } finally {
                            if (connection != null) connection.disconnect();
                        }
                    }
                } finally {
                    loginDiagnosticSending = false;
                }
            });
        } catch (Exception e) {
            loginDiagnosticSending = false;
            Log.w("LAVNDR_LOGIN_DIAG", "Diagnostic sender unavailable", e);
            showLoginDiagnosticTransport("تعذر تشغيل مرسل التشخيص.");
        }
    }

    private void beginGoogleSignIn() {
        if (web == null || isFinishing()) return;
        recordLoginDiagnosticStage("google_signin_started", "", "Native Google sign-in flow started", "");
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
                                recordLoginDiagnosticStage("google_credential_received", "", "Google returned an ID token", "");
                                String js = "(function(){if(typeof window.handleCredentialResponse!=='function')return false;"
                                    + "window.__lvnLoginDiagPending=true;window.__lvnLoginDiagSent=false;"
                                    + "window.handleCredentialResponse({credential:" + JSONObject.quote(token) + "});return true;})()";
                                if (web != null) {
                                    recordLoginDiagnosticStage("google_handler_invoked", "", "Calling page credential handler", "");
                                    web.evaluateJavascript(js, result -> {
                                        if ("false".equals(result)) {
                                            recordLoginDiagnosticStage("google_handler_missing", "HandlerMissing", "Page has no handleCredentialResponse function", "");
                                            showSignInError("تعذّر إكمال تسجيل الدخول في هذه الصفحة. أعد تحميلها وحاول مجدداً.");
                                        }
                                    });
                                }
                            } else {
                                recordLoginDiagnosticStage("google_credential_invalid", "InvalidCredential", "Google returned an unsupported credential type", "");
                                showSignInError("لم تُرجع Google بيانات تسجيل دخول صالحة. حاول مرة أخرى.");
                            }
                        } catch (Exception e) {
                            recordLoginDiagnosticStage("google_credential_error", e.getClass().getSimpleName(), e.getMessage(), "");
                            showSignInError("تعذّر قراءة نتيجة تسجيل الدخول من Google.");
                        }
                    }
                    @Override public void onError(GetCredentialException e) {
                        if (e instanceof GetCredentialCancellationException) return;
                        String type = e == null ? "unknown" : e.getType();
                        String message = e == null ? "Unknown credential error" : e.getMessage();
                        recordLoginDiagnosticStage("google_credential_error", "GoogleCredentialError:" + type, message, "");
                        try {
                            JSONObject diagnostic = new JSONObject();
                            diagnostic.put("stage", "fetch_failed");
                            diagnostic.put("errorName", "GoogleCredentialError:" + type);
                            diagnostic.put("errorMessage", message == null ? "Google credential selection failed" : message);
                            diagnostic.put("requestUrl", "");
                            diagnostic.put("pageUrl", web == null ? "" : web.getUrl());
                            queueLoginDiagnostic(diagnostic.toString());
                        } catch (Exception ignored) {}
                        showSignInError("Google sign-in error [" + type + "]: " + message);
                    }
                }
            );
        } catch (Exception e) {
            recordLoginDiagnosticStage("google_credential_start_error", e.getClass().getSimpleName(),
                e.getMessage() == null ? "Could not start Google credential flow" : e.getMessage(), "");
            showSignInError("تعذّر بدء تسجيل الدخول باستخدام Google.");
        }
    }

    private void recordLoginDiagnosticStage(String stage, String errorName, String errorMessage, String requestUrl) {
        try {
            JSONObject diagnostic = new JSONObject();
            diagnostic.put("stage", stage);
            diagnostic.put("errorName", errorName == null ? "" : errorName);
            diagnostic.put("errorMessage", errorMessage == null ? "" : errorMessage);
            diagnostic.put("requestUrl", requestUrl == null ? "" : requestUrl);
            diagnostic.put("pageUrl", web == null ? "" : web.getUrl());
            queueLoginDiagnostic(diagnostic.toString());
            final String visibleStage = stage;
            final String visibleDetail = safeDiagnosticText(errorMessage == null ? "" : errorMessage, 220);
            runOnUiThread(() -> {
                try {
                    if (web == null) return;
                    String js = "if(window.__lvnShowLoginStage)window.__lvnShowLoginStage(" +
                        JSONObject.quote(visibleStage) + "," + JSONObject.quote(visibleDetail) + ");";
                    web.evaluateJavascript(js, null);
                } catch (Exception ignored) {}
            });
        } catch (Exception e) {
            Log.w("LAVNDR_LOGIN_DIAG", "Could not create Google sign-in stage record", e);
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
                "https://www.googleapis.com/auth/drive.file"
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

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String target = deepUrl(intent);
        if (target != null && web != null) web.loadUrl(target);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override protected void onPause(){saveSessionFromPage();super.onPause();}
    @Override protected void onDestroy() {
        pushHandler.removeCallbacksAndMessages(null);
        if(connectivityManager!=null&&networkCallback!=null){try{connectivityManager.unregisterNetworkCallback(networkCallback);}catch(Exception ignored){}networkCallback=null;}
        if(android.os.Build.VERSION.SDK_INT>=33&&predictiveBackCallback!=null){try{getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(predictiveBackCallback);}catch(Exception ignored){}predictiveBackCallback=null;}
        if (fileChooserCallback != null) { fileChooserCallback.onReceiveValue(null); fileChooserCallback = null; }
        if (web != null) { web.stopLoading(); web.removeAllViews(); web.destroy(); web = null; }
        if (activeInstance == this) activeInstance = null;
        pushExecutor.shutdownNow(); super.onDestroy();
    }
    private void handleBackNavigation() { if (web != null && web.canGoBack()) web.goBack(); else finish(); }
    @Override public void onBackPressed() { handleBackNavigation(); }
}

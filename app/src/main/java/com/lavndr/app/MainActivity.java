package com.lavndr.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;

import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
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
        getWindow().setStatusBarColor(Color.parseColor("#0a0a10"));
        credentialManager = CredentialManager.create(getBaseContext());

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
                                getSharedPreferences("mkt_push", MODE_PRIVATE).edit()
                                    .putString("fcm", task.getResult()).apply();
                            }
                        }
                    });
            }
        } catch (Exception ignored) {}

        web = new WebView(this);
        setContentView(web);
        web.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
            return insets;
        });

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        try { settings.setUserAgentString(settings.getUserAgentString() + " LavndrApp/LAVNDR120/" + BuildConfig.VERSION_CODE); }
        catch (Exception ignored) {}
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        web.setBackgroundColor(Color.parseColor("#0a0a10"));

        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public String fcm() {
                try { return getSharedPreferences("mkt_push", MODE_PRIVATE).getString("fcm", ""); }
                catch (Exception ignored) { return ""; }
            }
            @JavascriptInterface public void signIn() {
                runOnUiThread(() -> beginGoogleSignIn());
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
            @Override public boolean onJsAlert(WebView view, String url, String message, final android.webkit.JsResult result) {
                if (isFinishing()) { result.cancel(); return true; }
                new android.app.AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage(message == null ? "" : message)
                    .setPositiveButton("حسناً", (dialog, which) -> result.confirm())
                    .setOnCancelListener(dialog -> result.cancel()).show();
                return true;
            }
            @Override public boolean onJsConfirm(WebView view, String url, String message, final android.webkit.JsResult result) {
                if (isFinishing()) { result.cancel(); return true; }
                new android.app.AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage(message == null ? "" : message)
                    .setPositiveButton("نعم", (dialog, which) -> result.confirm())
                    .setNegativeButton("لا", (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel()).show();
                return true;
            }
            @Override public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, final android.webkit.JsPromptResult result) {
                if (isFinishing()) { result.cancel(); return true; }
                final android.widget.EditText input = new android.widget.EditText(MainActivity.this);
                input.setText(defaultValue == null ? "" : defaultValue);
                new android.app.AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage(message == null ? "" : message).setView(input)
                    .setPositiveButton("حسناً", (dialog, which) -> result.confirm(input.getText().toString()))
                    .setNegativeButton("إلغاء", (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel()).show();
                return true;
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("https".equals(uri.getScheme()) && allowedHost(uri.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
                return true;
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    view.loadData("<html dir='rtl'><body style='background:#0a0a10;color:#fff;font-family:sans-serif;text-align:center;padding-top:30vh'><h3>لا يوجد اتصال بالإنترنت</h3><p>تحقق من الاتصال ثم أعد فتح التطبيق</p></body></html>",
                        "text/html; charset=utf-8", null);
                }
            }
        });

        if (state == null) {
            String deepLink = deepUrl(getIntent());
            web.loadUrl(deepLink != null ? deepLink : homeUrl());
        } else {
            web.restoreState(state);
        }
    }

    private void beginGoogleSignIn() {
        if (web == null || isFinishing()) return;
        // The market page's backend binds its ID-token nonce to its configured market ID.
        web.evaluateJavascript("(window.MKT_MID || '')", value -> {
            try {
                String marketId = value == null ? "" : new org.json.JSONArray("[" + value + "]").optString(0, "");
                if (marketId.isEmpty() || "null".equals(marketId)) {
                    showSignInError("تعذّر تجهيز تسجيل الدخول. أعد تحميل الصفحة وحاول مجدداً.");
                    return;
                }
                GetGoogleIdOption googleOption = new GetGoogleIdOption.Builder()
                    .setServerClientId(GOOGLE_WEB_CLIENT_ID)
                    .setFilterByAuthorizedAccounts(false)
                    .setNonce("lvnmkt-" + marketId)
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
                                    String js = "if(window.handleCredentialResponse){window.handleCredentialResponse({credential:"
                                        + JSONObject.quote(token) + "});}";
                                    if (web != null) web.evaluateJavascript(js, null);
                                } else {
                                    showSignInError("لم تُرجع Google بيانات تسجيل دخول صالحة. حاول مرة أخرى.");
                                }
                            } catch (Exception e) {
                                showSignInError("تعذّر قراءة نتيجة تسجيل الدخول من Google.");
                            }
                        }
                        @Override public void onError(GetCredentialException e) {
                            String message = e == null ? "" : e.getMessage();
                            if (message != null && (message.toLowerCase().contains("cancel") || message.toLowerCase().contains("user"))) return;
                            showSignInError("تعذّر تسجيل الدخول باستخدام Google. تحقق من اتصالك ثم حاول مجدداً.");
                        }
                    }
                );
            } catch (Exception e) {
                showSignInError("تعذّر بدء تسجيل الدخول باستخدام Google.");
            }
        });
    }

    private void showSignInError(String message) {
        runOnUiThread(() -> {
            if (web == null) return;
            String js = "(function(){var m=document.getElementById('loginMsg');if(m)m.textContent="
                + JSONObject.quote(message) + ";var b=document.getElementById('gsiButtonWrap');if(b)b.style.display='block';})();";
            web.evaluateJavascript(js, null);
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

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}

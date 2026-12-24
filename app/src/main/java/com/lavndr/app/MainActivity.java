package com.lavndr.app;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentSender;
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
        try { settings.setUserAgentString(settings.getUserAgentString() + " LavndrApp/LAVNDR120/" + BuildConfig.VERSION_CODE + " MktApp/2/" + BuildConfig.VERSION_CODE); }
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
                                        if ("false".equals(result)) showSignInError("تعذّر إكمال تسجيل الدخول في هذه الصفحة. أعد تحميلها وحاول مجدداً.");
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

    private void beginGoogleAuthorization(String requestedScopes) {
        if (web == null || isFinishing()) return;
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
                payload.put("expiresIn", 3600);
            } else {
                payload.put("error", error == null ? "authorization_failed" : error);
            }
            String js = "if(window.__lvnAuth)window.__lvnAuth(" + JSONObject.quote(payload.toString()) + ");";
            web.evaluateJavascript(js, null);
        } catch (Exception ignored) {}
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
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

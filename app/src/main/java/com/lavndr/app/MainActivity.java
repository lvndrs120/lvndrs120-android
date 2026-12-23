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

public class MainActivity extends Activity {
    private WebView web;
    private static final String HOST = "lvndrs120.github.io";
    private static final String SCHEME = "com.lavndr.app";

    private static String homeUrl() {
        return "https://lvndrs120.github.io/?app=1&sch=" + SCHEME + "&v=" + BuildConfig.VERSION_CODE;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.parseColor("#0a0a10"));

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

    private static boolean allowedHost(String host) {
        return HOST.equals(host) || "www.lvndrs120.github.io".equals(host);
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

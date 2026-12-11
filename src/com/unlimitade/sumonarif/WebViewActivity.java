package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Generic in-app browser: Facebook signup (user fills it manually),
 * temp-mail provider sites, RingBeta temp-mail. No auto-fill, no
 * auto-click, no credential capture — a plain WebView like a browser tab.
 */
public class WebViewActivity extends Activity {

    public static final String EXTRA_URL = "url";
    public static final String EXTRA_TITLE = "title";

    private WebView webView;
    private TextView statusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String url = getIntent().getStringExtra(EXTRA_URL);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (url == null) url = "https://m.facebook.com";
        if (title == null) title = "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // 6.0.2: English UI
        root.setBackgroundColor(0xFFF5F7FA);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFF1D4ED8);
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));

        Button backBtn = new Button(this);
        backBtn.setText(Lang.t("Back"));
        backBtn.setTextColor(0xFFFFFFFF);
        backBtn.setBackgroundColor(0x00000000);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (webView != null && webView.canGoBack()) {
                    webView.goBack();
                } else {
                    finish();
                }
            }
        });
        bar.addView(backBtn);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(0xFFFFFFFF);
        titleView.setTextSize(14);
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(8), 0, 0, 0);
        titleView.setLayoutParams(tlp);
        bar.addView(titleView);

        Button closeBtn = new Button(this);
        closeBtn.setText("✕");
        closeBtn.setTextColor(0xFFFFFFFF);
        closeBtn.setBackgroundColor(0x00000000);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(closeBtn);
        root.addView(bar);

        statusView = new TextView(this);
        statusView.setText(Lang.t("Loading..."));
        statusView.setTextSize(10);
        statusView.setTextColor(0xFF4B5563);
        statusView.setPadding(dp(12), dp(6), dp(12), dp(6));
        root.addView(statusView);

        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        webView.setWebViewClient(new WebViewClient() {
            // 6.1.17: same scheme guard as the floating windows —
            // intent://, fb://, tg://, mailto: links must open in
            // the app that handles them, never loadUrl() into this
            // WebView (that showed an error page instead).
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String u) {
                return handleOverrideUrl(v, u);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v,
                    WebResourceRequest req) {
                return req != null && handleOverrideUrl(v,
                        req.getUrl() == null
                        ? null : req.getUrl().toString());
            }

            private boolean handleOverrideUrl(WebView v, String u) {
                if (u != null && (u.startsWith("http://")
                        || u.startsWith("https://"))) {
                    v.loadUrl(u);
                    return true;
                }
                if (u == null || u.length() == 0) return true;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse(u)));
                } catch (Exception ignored) {
                    statusView.setText(Lang.t(
                            "Could not open — no app handles this link"));
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String u, Bitmap fav) {
                statusView.setText(Lang.t("Loading..."));
            }
            @Override
            public void onPageFinished(WebView v, String u) {
                statusView.setText(u);
            }
            @Override
            public void onReceivedError(WebView v, WebResourceRequest req,
                                        WebResourceError err) {
                // 6.1.17: an unknown scheme must not blank the page —
                // the link is handled in shouldOverrideUrlLoading.
                if (err != null && err.getErrorCode()
                        == WebViewClient.ERROR_UNSUPPORTED_SCHEME) return;
                if (req.isForMainFrame()) {
                    statusView.setText(Lang.t("Could not load the page — check your connection and try again"));
                }
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT);
        root.addView(webView, wlp);

        setContentView(root);
        webView.loadUrl(url);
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
        if (webView != null) webView.destroy();
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

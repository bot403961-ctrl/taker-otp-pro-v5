package com.unlimitade.sumonarif;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One floating window: a WebView inside a system overlay window.
 * Draggable by the top bar, resizable by the corner handle, minimizable
 * to a small floating bubble (tap the bubble to restore), closable.
 * Lives inside FloatingService; the service owns the WindowManager.
 */
public class FloatWindow {

    public interface Listener {
        void onClosed(FloatWindow w);
    }

    private static final int MIN_W_DP = 240;
    private static final int MIN_H_DP = 200;

    private final Context ctx;
    private final WindowManager wm;
    private final Listener listener;
    private final int id;
    private final String title;
    private final String url;

    private LinearLayout root;
    private WebView webView;
    private TextView loadingView;
    private LinearLayout errorView;
    private WindowManager.LayoutParams params;
    private boolean added = false;

    private View bubble;
    private WindowManager.LayoutParams bubbleParams;
    private boolean bubbleShown = false;

    // Fullscreen video support (e.g. YouTube): a separate fullscreen overlay.
    private View fullscreenView;
    private WindowManager.LayoutParams fullscreenParams;
    private WebChromeClient.CustomViewCallback fullscreenCallback;

    private int screenW;
    private int screenH;

    public FloatWindow(Context ctx, WindowManager wm, int id,
                       String title, String url, Listener listener) {
        this.ctx = ctx;
        this.wm = wm;
        this.id = id;
        this.title = title;
        this.url = url;
        this.listener = listener;
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
    }

    public int getId() { return id; }

    /** True once the window was actually added to the WindowManager. */
    public boolean isShown() { return added; }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    /** Build the window and add it to the WindowManager. */
    public void show() {
        if (added) return;

        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        params = new WindowManager.LayoutParams(
                (int) (screenW * 0.9), (int) (screenH * 0.55),
                type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = (int) (screenW * 0.05);
        params.y = (int) (screenH * 0.18);

        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF14181F);

        // ---- Header: title + minimize + close. Drag the window by it. ----
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setBackgroundColor(0xFF1F2A3A);
        header.setPadding(dp(10), 0, dp(4), 0);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));

        TextView titleView = new TextView(ctx);
        titleView.setText(title);
        titleView.setTextColor(0xFFE8EEF5);
        titleView.setTextSize(15);
        titleView.setSingleLine(true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleView.setLayoutParams(titleLp);
        header.addView(titleView);

        Button minBtn = new Button(ctx);
        minBtn.setText("\u2014"); // em dash = minimize
        minBtn.setTextSize(16);
        minBtn.setTextColor(0xFFE8EEF5);
        minBtn.setBackgroundColor(0x00000000);
        minBtn.setMinWidth(0);
        minBtn.setMinimumWidth(0);
        minBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        minBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { minimize(); }
        });
        header.addView(minBtn);

        Button closeBtn = new Button(ctx);
        closeBtn.setText("\u2715");
        closeBtn.setTextSize(16);
        closeBtn.setTextColor(0xFFFF8A80);
        closeBtn.setBackgroundColor(0x00000000);
        closeBtn.setMinWidth(0);
        closeBtn.setMinimumWidth(0);
        closeBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });
        header.addView(closeBtn);

        header.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float startTouchX, startTouchY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        startTouchX = e.getRawX();
                        startTouchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.x = startX + (int) (e.getRawX() - startTouchX);
                        params.y = startY + (int) (e.getRawY() - startTouchY);
                        safeUpdate(root, params);
                        return true;
                    default:
                        return false;
                }
            }
        });
        root.addView(header);

        // ---- Loading indicator: visible while the page loads, so the
        // window is never a silent white box. ----
        loadingView = new TextView(ctx);
        loadingView.setText("جاري التحميل...");
        loadingView.setTextColor(0xFF9FB3C8);
        loadingView.setTextSize(13);
        loadingView.setGravity(Gravity.CENTER);
        loadingView.setBackgroundColor(0xFF1F2A3A);
        loadingView.setPadding(0, dp(4), 0, dp(4));
        loadingView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(28)));
        root.addView(loadingView);

        // ---- WebView body ----
        webView = new WebView(ctx);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String u) {
                view.loadUrl(u);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String u, Bitmap favicon) {
                super.onPageStarted(view, u, favicon);
                if (loadingView != null) {
                    loadingView.setVisibility(View.VISIBLE);
                }
                if (errorView != null) {
                    errorView.setVisibility(View.GONE);
                }
                view.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                super.onPageFinished(view, u);
                if (loadingView != null) {
                    loadingView.setVisibility(View.GONE);
                }
            }

            // API < 23: main-frame errors only.
            @Override
            public void onReceivedError(WebView view, int errorCode,
                                        String description, String failingUrl) {
                showError();
            }

            // API >= 23: only the main frame matters; sub-resource
            // errors must not blank the page.
            @Override
            public void onReceivedError(WebView view,
                                        WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    showError();
                }
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                showFullscreen(view, cb);
            }

            @Override
            public void onHideCustomView() {
                hideFullscreen();
            }
        });
        // Overlay windows can leave WebView content blank on some
        // devices without a hardware layer.
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        webView.loadUrl(url);
        root.addView(webView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        // ---- Error view: shown instead of the WebView when the page
        // fails to load. No auto-retry (it would burn mobile data);
        // the user taps to retry. ----
        errorView = new LinearLayout(ctx);
        errorView.setOrientation(LinearLayout.VERTICAL);
        errorView.setGravity(Gravity.CENTER);
        errorView.setBackgroundColor(0xFF14181F);
        errorView.setVisibility(View.GONE);

        TextView errMsg = new TextView(ctx);
        errMsg.setText("تعذّر تحميل الصفحة.\nتحقّق من الاتصال بالإنترنت ثم أعد المحاولة.");
        errMsg.setTextColor(0xFFE8EEF5);
        errMsg.setTextSize(14);
        errMsg.setGravity(Gravity.CENTER);
        errMsg.setPadding(dp(16), 0, dp(16), dp(14));
        errorView.addView(errMsg);

        Button retryBtn = new Button(ctx);
        retryBtn.setText("إعادة المحاولة");
        retryBtn.setTextSize(15);
        retryBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (errorView != null) {
                    errorView.setVisibility(View.GONE);
                }
                if (webView != null) {
                    webView.setVisibility(View.VISIBLE);
                    webView.reload();
                }
            }
        });
        errorView.addView(retryBtn);

        root.addView(errorView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        // ---- Resize handle (bottom-right corner) ----
        TextView resize = new TextView(ctx);
        resize.setText("\u25E2");
        resize.setTextColor(0xFF8FA3B8);
        resize.setTextSize(14);
        resize.setGravity(Gravity.END | Gravity.BOTTOM);
        resize.setPadding(0, 0, dp(4), dp(2));
        resize.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(22)));
        resize.setOnTouchListener(new View.OnTouchListener() {
            private int startW, startH;
            private float startTouchX, startTouchY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startW = params.width;
                        startH = params.height;
                        startTouchX = e.getRawX();
                        startTouchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int nw = startW + (int) (e.getRawX() - startTouchX);
                        int nh = startH + (int) (e.getRawY() - startTouchY);
                        params.width = Math.max(dp(MIN_W_DP),
                                Math.min(nw, screenW));
                        params.height = Math.max(dp(MIN_H_DP),
                                Math.min(nh, screenH));
                        safeUpdate(root, params);
                        return true;
                    default:
                        return false;
                }
            }
        });
        root.addView(resize);

        try {
            wm.addView(root, params);
            added = true;
        } catch (Exception e) {
            added = false;
        }
    }

    /** Shrink to a small floating bubble; tap the bubble to restore. */
    public void minimize() {
        if (!added) return;
        removeWindow();
        if (bubbleShown) return;

        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        bubbleParams = new WindowManager.LayoutParams(
                dp(56), dp(56), type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = Math.max(0, params.x);
        bubbleParams.y = Math.max(0, params.y);

        TextView b = new TextView(ctx);
        String letter = title.length() > 0 ? title.substring(0, 1) : "T";
        b.setText(letter);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(22);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xFF2563EB);
        b.setBackground(bg);

        final int[] down = new int[2];
        final float[] downTouch = new float[2];
        final boolean[] moved = new boolean[1];
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        down[0] = bubbleParams.x;
                        down[1] = bubbleParams.y;
                        downTouch[0] = e.getRawX();
                        downTouch[1] = e.getRawY();
                        moved[0] = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - downTouch[0]);
                        int dy = (int) (e.getRawY() - downTouch[1]);
                        if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) {
                            moved[0] = true;
                        }
                        bubbleParams.x = down[0] + dx;
                        bubbleParams.y = down[1] + dy;
                        safeUpdate(bubble, bubbleParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved[0]) restore();
                        return true;
                    default:
                        return false;
                }
            }
        });

        bubble = b;
        try {
            wm.addView(bubble, bubbleParams);
            bubbleShown = true;
        } catch (Exception e) {
            bubbleShown = false;
        }
    }

    /** Restore the window from the bubble. */
    public void restore() {
        removeBubble();
        show();
    }

    /** Close the window (and its bubble) for good. */
    public void close() {
        removeBubble();
        hideFullscreen();
        removeWindow();
        if (webView != null) {
            try { webView.stopLoading(); } catch (Exception ignored) {}
            try { webView.destroy(); } catch (Exception ignored) {}
            webView = null;
        }
        root = null;
        if (listener != null) listener.onClosed(this);
    }

    /** Show the error view instead of the WebView after a load failure. */
    private void showError() {
        if (loadingView != null) {
            loadingView.setVisibility(View.GONE);
        }
        if (webView != null) {
            webView.setVisibility(View.GONE);
        }
        if (errorView != null) {
            errorView.setVisibility(View.VISIBLE);
        }
    }

    private void removeWindow() {
        if (added && root != null) {
            try { wm.removeView(root); } catch (Exception ignored) {}
            added = false;
        }
    }

    private void removeBubble() {
        if (bubbleShown && bubble != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubbleShown = false;
            bubble = null;
        }
    }

    private void safeUpdate(View v, WindowManager.LayoutParams p) {
        try { wm.updateViewLayout(v, p); } catch (Exception ignored) {}
    }

    // ---- Fullscreen video (e.g. YouTube fullscreen button) ----
    private void showFullscreen(View view, WebChromeClient.CustomViewCallback cb) {
        if (fullscreenView != null) return;
        int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        fullscreenParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        fullscreenParams.gravity = Gravity.TOP | Gravity.START;
        FrameLayout holder = new FrameLayout(ctx);
        holder.setBackgroundColor(0xFF000000);
        holder.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        fullscreenView = holder;
        fullscreenCallback = cb;
        try { wm.addView(holder, fullscreenParams); } catch (Exception e) {
            fullscreenView = null;
            fullscreenCallback = null;
        }
    }

    private void hideFullscreen() {
        if (fullscreenView != null) {
            try { wm.removeView(fullscreenView); } catch (Exception ignored) {}
            fullscreenView = null;
        }
        if (fullscreenCallback != null) {
            try { fullscreenCallback.onCustomViewHidden(); } catch (Exception ignored) {}
            fullscreenCallback = null;
        }
    }
}

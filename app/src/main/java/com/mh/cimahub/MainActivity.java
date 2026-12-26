package com.mh.cimahub;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import android.net.http.SslError;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {

    static final String PREFS = "cimahub_prefs";
    static final String KEY_URL = "home_url";
    static final String KEY_MODE = "mode";
    static final String MODE_INTERNAL = "internal";
    static final String MODE_EXTERNAL = "external";
    static final String INTERNAL_URL = "http://" + Engine.VHOST + "/";
    static final String DEFAULT_URL = "http://127.0.0.1:8088/";
    static final String[] PRESETS = {
            "http://127.0.0.1:8088/",
            "http://127.0.0.1:8080/"
    };
    static final String[] PRESET_LABELS = {
            "Shoffree · 8088",
            "CimaWbas · 8080"
    };
    static final int FILE_CHOOSER_REQ = 4101;

    static final int COL_BG = 0xFF0A0E14;
    static final int COL_BAR = 0xFF11161F;
    static final int COL_SURFACE = 0xFF1C2430;
    static final int COL_TEXT = 0xFFF0F4F8;
    static final int COL_MUTED = 0xFF94A3B8;
    static final int COL_RED = 0xFFEF4444;
    static final int COL_CYAN = 0xFF22D3EE;

    WebView web;
    LinearLayout toolbar;
    LinearLayout content;
    TextView titleView;
    TextView subtitleView;
    TextView errorMsg;
    View errorView;
    ProgressBar progress;
    FrameLayout root;
    FrameLayout fullscreenHolder;

    View customView;
    WebChromeClient.CustomViewCallback customViewCallback;
    ValueCallback<Uri[]> filePathCallback;
    long lastBack = 0;

    String homeUrl;
    SharedPreferences prefs;
    boolean internalMode;
    Engine engine;

    static int dp(Context c, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable rounded(int color, int radius, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        homeUrl = prefs.getString(KEY_URL, DEFAULT_URL);
        internalMode = MODE_INTERNAL.equals(prefs.getString(KEY_MODE, MODE_INTERNAL));
        engine = new Engine(getApplicationContext());

        getWindow().setStatusBarColor(COL_BG);
        getWindow().setNavigationBarColor(COL_BG);
        getWindow().setBackgroundDrawableResource(android.R.color.black);

        root = new FrameLayout(this);
        root.setBackgroundColor(COL_BG);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(COL_BG);

        toolbar = buildToolbar();

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(COL_RED));
        progress.setVisibility(View.GONE);

        web = new WebView(this);
        web.setBackgroundColor(COL_BG);
        configureWebView(web);

        content.addView(toolbar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(this, 52)));
        content.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(this, 3)));
        content.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        errorView = buildErrorView();
        errorView.setVisibility(View.GONE);
        root.addView(errorView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    new android.window.OnBackInvokedCallback() {
                        @Override
                        public void onBackInvoked() { handleBack(); }
                    });
        }

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
            if (web.getUrl() == null) loadHome();
        } else {
            loadHome();
        }
    }

    LinearLayout buildToolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(COL_BAR);
        bar.setPadding(dp(this, 12), 0, dp(this, 8), 0);

        LinearLayout brandBox = new LinearLayout(this);
        brandBox.setOrientation(LinearLayout.VERTICAL);
        brandBox.setGravity(Gravity.CENTER_VERTICAL);

        titleView = new TextView(this);
        titleView.setText("CimaHub");
        titleView.setTextColor(COL_RED);
        titleView.setTextSize(17f);
        titleView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleView.setIncludeFontPadding(false);

        subtitleView = new TextView(this);
        subtitleView.setText("أفلام ومسلسلات");
        subtitleView.setTextColor(COL_MUTED);
        subtitleView.setTextSize(10f);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        subtitleView.setIncludeFontPadding(false);
        subtitleView.setMaxWidth(dp(this, 190));

        brandBox.addView(titleView);
        brandBox.addView(subtitleView);

        bar.addView(brandBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View spacer = new View(this);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        bar.addView(makeBtn("⌂", "الرئيسية", new View.OnClickListener() {
            @Override
            public void onClick(View v) { loadHome(); }
        }));
        bar.addView(makeBtn("↻", "إعادة تحميل", new View.OnClickListener() {
            @Override
            public void onClick(View v) { web.reload(); }
        }));
        bar.addView(makeBtn("↗", "فتح في المتصفح", new View.OnClickListener() {
            @Override
            public void onClick(View v) { openExternal(web.getUrl()); }
        }));
        bar.addView(makeBtn("⚙", "الإعدادات", new View.OnClickListener() {
            @Override
            public void onClick(View v) { showSettings(); }
        }));
        return bar;
    }

    TextView makeBtn(String label, String desc, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(COL_TEXT);
        b.setTextSize(18f);
        b.setGravity(Gravity.CENTER);
        b.setContentDescription(desc);
        b.setBackground(rounded(COL_SURFACE, 10, this));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(this, 42), dp(this, 38));
        lp.leftMargin = dp(this, 6);
        b.setLayoutParams(lp);
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    View buildErrorView() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(COL_BG);
        box.setPadding(dp(this, 28), dp(this, 28), dp(this, 28), dp(this, 28));

        TextView emoji = new TextView(this);
        emoji.setText("📡");
        emoji.setTextSize(46f);
        emoji.setGravity(Gravity.CENTER);

        TextView t = new TextView(this);
        t.setText("تعذر الاتصال بالسيرفر");
        t.setTextColor(COL_TEXT);
        t.setTextSize(19f);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(this, 10), 0, dp(this, 6));

        errorMsg = new TextView(this);
        errorMsg.setTextColor(COL_MUTED);
        errorMsg.setTextSize(13f);
        errorMsg.setGravity(Gravity.CENTER);
        errorMsg.setLineSpacing(0, 1.25f);

        TextView tip = new TextView(this);
        tip.setText("تأكد من تشغيل السيرفر المحلي على نفس الجهاز، أو غيّر الرابط من الإعدادات.");
        tip.setTextColor(COL_CYAN);
        tip.setTextSize(12f);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(dp(this, 8), dp(this, 14), dp(this, 8), dp(this, 20));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER);

        Button retry = new Button(this);
        retry.setText("إعادة المحاولة");
        retry.setTextColor(Color.WHITE);
        retry.setBackground(rounded(COL_RED, 12, this));
        retry.setPadding(dp(this, 22), dp(this, 10), dp(this, 22), dp(this, 10));
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { loadHome(); }
        });

        Button setBtn = new Button(this);
        setBtn.setText("الإعدادات");
        setBtn.setTextColor(COL_TEXT);
        setBtn.setBackground(rounded(COL_SURFACE, 12, this));
        setBtn.setPadding(dp(this, 22), dp(this, 10), dp(this, 22), dp(this, 10));
        setBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showSettings(); }
        });

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(this, 6);
        blp.rightMargin = dp(this, 6);
        btns.addView(retry, blp);
        btns.addView(setBtn, blp);

        box.addView(emoji);
        box.addView(t);
        box.addView(errorMsg);
        box.addView(tip);
        box.addView(btns);
        return box;
    }

    void configureWebView(WebView w) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setLoadsImagesAutomatically(true);
        String ua = s.getUserAgentString();
        if (ua != null) s.setUserAgentString(ua + " CimaHub/1.0");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cm.setAcceptThirdPartyCookies(w, true);
        }

        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request.getUrl() == null ? "" : request.getUrl().toString());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(url);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                progress.setVisibility(View.VISIBLE);
                errorView.setVisibility(View.GONE);
                content.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
                if (internalMode) {
                    String t = view.getTitle();
                    boolean plain = TextUtils.isEmpty(t) || "CimaHub".equals(t) || "about:blank".equals(t);
                    subtitleView.setText(plain ? "الوضع المدمج" : "الوضع المدمج · " + t);
                } else if (!TextUtils.isEmpty(url)) {
                    subtitleView.setText(url.replaceFirst("^https?://", ""));
                }
                CookieManager.getInstance().flush();
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                try {
                    if (engine == null) return null;
                    Uri u = request.getUrl();
                    if (u == null || !Engine.VHOST.equals(u.getHost())) return null;
                    String path = u.getPath();
                    if (path == null) path = "/";
                    if (path.equals("/") || path.equals("/index.html")) {
                        return assetResponse("index.html", "text/html");
                    }
                    if (path.equals("/hls.min.js")) {
                        return assetResponse("hls.min.js", "application/javascript");
                    }
                    if (path.startsWith("/api/")) {
                        return engine.handleApi(path, u);
                    }
                    if (path.equals("/proxy")) {
                        return engine.handleProxy(request, u);
                    }
                } catch (Exception ignored) { }
                return null;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    showError(error == null ? "" : String.valueOf(error.getDescription()));
                }
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) showError(description);
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                String host = "";
                try {
                    if (error != null && error.getUrl() != null) host = Uri.parse(error.getUrl()).getHost();
                } catch (Exception ignored) { }
                if (host != null && (host.equals("127.0.0.1") || host.equals("localhost"))) {
                    handler.proceed();
                } else {
                    handler.cancel();
                    Toast.makeText(MainActivity.this, "شهادة SSL غير موثوقة", Toast.LENGTH_SHORT).show();
                }
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
                progress.setProgress(newProgress);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (!TextUtils.isEmpty(title)) subtitleView.setText(title);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                enterFullscreen(view, callback);
            }

            @Override
            public void onHideCustomView() {
                exitFullscreen();
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                    filePathCallback = null;
                }
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    startActivityForResult(Intent.createChooser(intent, "اختر ملف"), FILE_CHOOSER_REQ);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
            }
        });

        w.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimetype, long contentLength) {
                try {
                    String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    req.setTitle(fileName);
                    req.setDescription("CimaHub");
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalFilesDir(MainActivity.this, Environment.DIRECTORY_DOWNLOADS, fileName);
                    req.addRequestHeader("User-Agent", userAgent != null ? userAgent : "Mozilla/5.0");
                    String cookie = CookieManager.getInstance().getCookie(url);
                    if (cookie != null) req.addRequestHeader("Cookie", cookie);
                    String ref = web.getUrl();
                    if (ref != null) req.addRequestHeader("Referer", ref);
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    dm.enqueue(req);
                    Toast.makeText(MainActivity.this, "بدأ التحميل: " + fileName, Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    openExternal(url);
                }
            }
        });
    }

    boolean handleUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        String low = url.toLowerCase();
        if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("about:") || low.startsWith("javascript:") || low.startsWith("blob:") || low.startsWith("data:") || low.startsWith("file:")) {
            return false;
        }
        if (low.startsWith("intent:")) {
            try {
                Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "لا يوجد تطبيق لهذا الرابط", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "لا يوجد تطبيق لهذا الرابط", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    void openExternal(String url) {
        if (url == null || url.isEmpty() || url.equals("about:blank")) return;
        if (url.startsWith(INTERNAL_URL)) {
            Toast.makeText(this, "الوضع المدمج يعمل داخل التطبيق فقط", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "تعذر فتح الرابط", Toast.LENGTH_SHORT).show();
        }
    }

    WebResourceResponse assetResponse(String name, String mime) throws Exception {
        InputStream in = getAssets().open(name);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        byte[] data = bos.toByteArray();
        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", mime + "; charset=utf-8");
        h.put("Content-Length", String.valueOf(data.length));
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, "utf-8", 200, "OK", h, new ByteArrayInputStream(data));
    }

    void loadHome() {
        errorView.setVisibility(View.GONE);
        content.setVisibility(View.VISIBLE);
        if (internalMode) {
            subtitleView.setText("الوضع المدمج");
            web.loadUrl(INTERNAL_URL);
        } else {
            subtitleView.setText(homeUrl.replaceFirst("^https?://", ""));
            web.loadUrl(homeUrl);
        }
    }

    void showError(String detail) {
        progress.setVisibility(View.GONE);
        String where = internalMode ? "الوضع المدمج" : homeUrl;
        errorMsg.setText("المصدر: " + where + (TextUtils.isEmpty(detail) ? "" : "\n" + detail));
        errorView.setVisibility(View.VISIBLE);
        content.setVisibility(View.GONE);
    }

    void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(this, 20);
        box.setPadding(p, dp(this, 8), p, dp(this, 8));

        RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(RadioGroup.VERTICAL);
        RadioButton rbInternal = new RadioButton(this);
        rbInternal.setId(View.generateViewId());
        rbInternal.setText("الوضع المدمج (بدون سيرفر — جاهز فورًا)");
        rbInternal.setTextSize(13.5f);
        RadioButton rbExternal = new RadioButton(this);
        rbExternal.setId(View.generateViewId());
        rbExternal.setText("سيرفر خارجي (Web Player على 127.0.0.1)");
        rbExternal.setTextSize(13.5f);
        rg.addView(rbInternal);
        rg.addView(rbExternal);
        if (internalMode) rbInternal.setChecked(true); else rbExternal.setChecked(true);

        TextView lbl = new TextView(this);
        lbl.setText("عنوان السيرفر الخارجي");
        lbl.setTextColor(COL_TEXT);
        lbl.setTextSize(13f);
        lbl.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        lbl.setPadding(0, dp(this, 12), 0, dp(this, 4));

        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        et.setText(homeUrl);
        et.setSelectAllOnFocus(true);
        et.setTextColor(COL_TEXT);
        et.setHint("http://127.0.0.1:8088/");
        et.setBackground(rounded(COL_SURFACE, 10, this));
        et.setPadding(dp(this, 12), dp(this, 10), dp(this, 12), dp(this, 10));

        TextView hint = new TextView(this);
        hint.setText("مثال: python shoffree_web.py على 8088، أو cimawbas_red.py على 8080. في الوضع المدمج لا يحتاج التطبيق أي سيرفر.");
        hint.setTextColor(COL_MUTED);
        hint.setTextSize(12f);
        hint.setPadding(0, dp(this, 8), 0, dp(this, 12));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PRESETS.length; i++) {
            final String u = PRESETS[i];
            Button b = new Button(this);
            b.setText(PRESET_LABELS[i]);
            b.setAllCaps(false);
            b.setTextSize(12f);
            b.setTextColor(COL_CYAN);
            b.setBackground(rounded(COL_SURFACE, 10, this));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    rbExternal.setChecked(true);
                    et.setText(u);
                    et.setSelection(et.getText().length());
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(this, 8);
            row.addView(b, lp);
        }

        box.addView(rg);
        box.addView(lbl);
        box.addView(et, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle("الإعدادات")
                .setView(box)
                .setPositiveButton("حفظ وتشغيل", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        internalMode = rbInternal.isChecked();
                        String u = et.getText().toString().trim();
                        if (u.isEmpty()) u = DEFAULT_URL;
                        if (!u.toLowerCase().startsWith("http://") && !u.toLowerCase().startsWith("https://")) {
                            u = "http://" + u;
                        }
                        homeUrl = u;
                        prefs.edit().putString(KEY_URL, homeUrl).putString(KEY_MODE, internalMode ? MODE_INTERNAL : MODE_EXTERNAL).apply();
                        exitFullscreen();
                        loadHome();
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    void enterFullscreen(View view, WebChromeClient.CustomViewCallback callback) {
        if (customView != null) {
            if (callback != null) callback.onCustomViewHidden();
            return;
        }
        customView = view;
        customViewCallback = callback;
        fullscreenHolder = new FrameLayout(this);
        fullscreenHolder.setBackgroundColor(Color.BLACK);
        fullscreenHolder.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(fullscreenHolder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    void exitFullscreen() {
        if (customView == null) return;
        if (fullscreenHolder != null) {
            fullscreenHolder.removeAllViews();
            root.removeView(fullscreenHolder);
            fullscreenHolder = null;
        }
        customView = null;
        content.setVisibility(View.VISIBLE);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        WebChromeClient.CustomViewCallback cb = customViewCallback;
        customViewCallback = null;
        if (cb != null) cb.onCustomViewHidden();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQ) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            try {
                results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            } catch (Exception ignored) { }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    void handleBack() {
        if (customView != null) {
            exitFullscreen();
            return;
        }
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBack < 2000) {
            finish();
        } else {
            lastBack = now;
            Toast.makeText(this, "اضغط رجوع مرة أخرى للخروج", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onDestroy() {
        try {
            if (customView != null) exitFullscreen();
            if (engine != null) engine.destroy();
            if (web != null) {
                web.loadUrl("about:blank");
                web.stopLoading();
                web.setWebChromeClient(null);
                web.setWebViewClient(null);
                root.removeView(web);
                web.destroy();
                web = null;
            }
            CookieManager.getInstance().flush();
        } catch (Exception ignored) { }
        super.onDestroy();
    }
}

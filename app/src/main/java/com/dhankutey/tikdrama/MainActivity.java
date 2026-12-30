package com.dhankutey.tikdrama;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";
    private WebView ui, tiktok;
    private LinearLayout root, browser;
    private boolean busy;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> fail("TikTok did not answer. Check the link and your internet, then try again.");
    private final Runnable reveal = () -> { if (busy) { browser.setVisibility(View.VISIBLE); ui.setVisibility(View.GONE); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });

        ui = new WebView(this);
        ui.getSettings().setJavaScriptEnabled(true);
        ui.getSettings().setDomStorageEnabled(true);
        ui.addJavascriptInterface(new UiBridge(), "App");
        ui.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!"app.local".equals(u.getHost())) return null;
                try {
                    InputStream in = "/".equals(u.getPath()) ? getAssets().open("index.html")
                            : new FileInputStream(Library.cover(MainActivity.this, u.getLastPathSegment()));
                    return new WebResourceResponse("/".equals(u.getPath()) ? "text/html" : "image/jpeg", "utf-8", in);
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0]));
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });

        // TikTok page: hidden behind the app, shown only if TikTok asks to verify.
        browser = new LinearLayout(this);
        browser.setOrientation(LinearLayout.VERTICAL);
        Button close = new Button(this);
        close.setText("If TikTok shows a puzzle, solve it here  •  Tap to cancel");
        close.setOnClickListener(v -> fail("Cancelled."));
        browser.addView(close);
        tiktok = new WebView(this);
        tiktok.getSettings().setJavaScriptEnabled(true);
        tiktok.getSettings().setDomStorageEnabled(true);
        tiktok.getSettings().setUserAgentString(UA);
        tiktok.getSettings().setUseWideViewPort(true);
        tiktok.getSettings().setLoadWithOverviewMode(true);
        tiktok.getSettings().setBuiltInZoomControls(true);
        tiktok.getSettings().setDisplayZoomControls(false);
        tiktok.getSettings().setMediaPlaybackRequiresUserGesture(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(tiktok, true);
        tiktok.addJavascriptInterface(new PageBridge(), "Grab");
        tiktok.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !DownloadService.trusted(r.getUrl().toString());
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (busy) v.evaluateJavascript(asset("grab.js"), null);
            }
        });
        browser.addView(tiktok, new LinearLayout.LayoutParams(-1, 0, 1));
        browser.setVisibility(View.INVISIBLE);

        FrameLayout stack = new FrameLayout(this);
        stack.addView(browser);
        stack.addView(ui);
        root.addView(stack, new LinearLayout.LayoutParams(-1, -1));
        setContentView(root);
        ui.loadUrl("https://app.local/");
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toString("UTF-8");
        } catch (IOException e) { return ""; }
    }

    private void js(String code) { ui.evaluateJavascript(code, null); }

    private void finishGrab() {
        busy = false;
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(reveal);
        browser.setVisibility(View.INVISIBLE);
        ui.setVisibility(View.VISIBLE);
        tiktok.loadUrl("about:blank");
    }

    private void fail(String msg) {
        finishGrab();
        js("onError(" + JSONObject.quote(msg) + ")");
    }

    class UiBridge {
        @JavascriptInterface public String library() { return Library.read(MainActivity.this).toString(); }
        @JavascriptInterface public String status() { return DownloadService.status; }
        @JavascriptInterface public String clipboard() {
            ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
            return c == null || c.getItemCount() == 0 ? "" : String.valueOf(c.getItemAt(0).coerceToText(MainActivity.this));
        }
        @JavascriptInterface public void download(String link) {
            handler.post(() -> {
                if (!DownloadService.trusted(link)) { js("onError('Please paste a TikTok link.')"); return; }
                busy = true;
                handler.removeCallbacks(timeout);
                handler.postDelayed(timeout, 120000);
                handler.removeCallbacks(reveal);
                handler.postDelayed(reveal, 25000);
                tiktok.loadUrl(link);
            });
        }
        @JavascriptInterface public void play(String playlist, String video) {
            startActivity(new Intent(MainActivity.this, PlayerActivity.class).putExtra("id", playlist).putExtra("video", video));
        }
        @JavascriptInterface public void resume(String id) { handler.post(() -> start(id)); }
        @JavascriptInterface public void delete(String id) {
            handler.post(() -> new AlertDialog.Builder(MainActivity.this)
                    .setMessage("Delete this playlist and its videos from your phone?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (d, w) -> {
                        try {
                            DownloadService.cancelled.add(id);
                            JSONObject p = Library.find(MainActivity.this, id);
                            JSONArray v = p.getJSONArray("videos");
                            for (int i = 0; i < v.length(); i++)
                                if (v.getJSONObject(i).has("uri"))
                                    try { getContentResolver().delete(Uri.parse(v.getJSONObject(i).getString("uri")), null, null); } catch (Exception ignored) { }
                            Library.cover(MainActivity.this, id).delete();
                            Library.remove(MainActivity.this, id);
                        } catch (Exception ignored) { }
                        js("closeList();render()");
                    }).show());
        }
        @JavascriptInterface public void theme(boolean dark) {
            handler.post(() -> {
                int color = Color.parseColor(dark ? "#0B141A" : "#0B2F7D");
                root.setBackgroundColor(color);
                getWindow().setStatusBarColor(color);
                getWindow().setNavigationBarColor(color);
            });
        }
    }

    /** Receives results from the TikTok page. */
    class PageBridge {
        @JavascriptInterface public void error(String msg) { handler.post(() -> { if (busy) fail(msg); }); }
        @JavascriptInterface public void result(String json) {
            handler.post(() -> {
                if (!busy) return;
                try {
                    JSONObject p = new JSONObject(json);
                    if (!p.getString("id").matches("\\d+") || p.getJSONArray("videos").length() == 0) throw new JSONException("empty");
                    Library.save(MainActivity.this, p);
                    finishGrab();
                    start(p.getString("id"));
                    js("onStarted()");
                } catch (Exception e) { fail("No videos found. The playlist may be private."); }
            });
        }
    }

    private void start(String id) {
        startForegroundService(new Intent(this, DownloadService.class).putExtra("id", id).putExtra("ua", UA));
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); shared(); }
    private void shared() {
        String t = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        if (t != null) { js("onShared(" + JSONObject.quote(t) + ")"); getIntent().removeExtra(Intent.EXTRA_TEXT); }
    }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) handler.postDelayed(this::shared, 600); }
    @Override public void onBackPressed() {
        if (busy) { fail("Cancelled."); return; }
        ui.evaluateJavascript("goBack()", r -> { if (!"true".equals(r)) moveTaskToBack(true); });
    }
}

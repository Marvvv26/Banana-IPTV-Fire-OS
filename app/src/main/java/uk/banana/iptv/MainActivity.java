package uk.banana.iptv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

/**
 * Hosts the TV interface (HTML/JS in assets/web) in a WebView. The page is
 * served from a fixed https origin inside the app, so it gets normal browser
 * storage without file:// access. Calls to the IPTV server go through /net,
 * which this activity fetches natively (no CORS problems, custom User-Agent).
 * Video plays in PlayerActivity, using the Fire TV's own hardware decoders.
 */
public class MainActivity extends Activity {
    static final String HOST = "appassets.androidplatform.net";
    static final String ORIGIN = "https://" + HOST;
    static final String UA = "Mozilla/5.0 (Linux; Android; AFT) BananaIPTV/0.10";

    private WebView web;
    private SecureStore secrets;
    private PlayerStore store;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(getApplicationContext());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        secrets = new SecureStore(this);
        store = new PlayerStore(this);

        web = new WebView(this);
        web.setBackgroundColor(0xFF0B0F1A);
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE); // http posters/logos
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(s.getUserAgentString() + " BananaIPTV/0.10");
        web.addJavascriptInterface(new Bridge(), "BananaNative");
        web.setWebViewClient(new Client());
        // Errors from the TV interface go into the diagnostics log too.
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            private int logged;
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR && logged < 20) {
                    logged++;
                    CrashLog.write("UI ERROR", m.message() + "  (" + m.sourceId().replaceAll(".*/", "") + ":" + m.lineNumber() + ")");
                }
                return false;
            }
        });
        setContentView(web);
        web.requestFocus();
        web.loadUrl(ORIGIN + "/index.html");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            web.onResume();
            js("window.bananaResume && window.bananaResume()", null);
        }
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    private void js(String code, ValueCallback<String> cb) {
        if (web != null) web.evaluateJavascript(code, cb);
    }

    // Keys the WebView doesn't pass to the page reliably are forwarded by hand.
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        String name = null;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_MENU: name = "menu"; break;
            case KeyEvent.KEYCODE_MEDIA_REWIND: name = "rew"; break;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: name = "ff"; break;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY: name = "play"; break;
            case KeyEvent.KEYCODE_BACK:
                if (e.getAction() == KeyEvent.ACTION_UP) handleBack();
                return true;
            default: break;
        }
        if (name != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                js("window.bananaKey && window.bananaKey('" + name + "'," + e.getRepeatCount() + ")", null);
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void handleBack() {
        js("window.bananaBack ? window.bananaBack() : 'exit'", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                if (v == null || v.contains("exit")) finish();
            }
        });
    }

    // ------------------------------------------------------------------ web
    private final class Client extends WebViewClient {
        // API 24+ (Fire OS 6+); no @Override because we compile against API 23.
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            return !(HOST.equals(u.getHost()) && "https".equals(u.getScheme())); // never leave the app page
        }

        @Override
        @SuppressWarnings("deprecation")
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            Uri u = Uri.parse(url);
            return !(HOST.equals(u.getHost()) && "https".equals(u.getScheme()));
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (!HOST.equals(u.getHost()) || !"https".equals(u.getScheme())) return null; // images etc. load normally
            String path = u.getPath() == null ? "/" : u.getPath();
            if ("/net".equals(path)) {
                if (!"GET".equalsIgnoreCase(req.getMethod())) return status(405, "Method not allowed");
                return proxy(u.getQueryParameter("u"));
            }
            return asset(path);
        }
    }

    private static String mimeFor(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "application/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".txt")) return "text/plain";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    private WebResourceResponse asset(String path) {
        if (path.equals("/")) path = "/index.html";
        if (path.contains("..") || !path.matches("/[A-Za-z0-9_./-]+")) return status(404, "Not found");
        try {
            InputStream in = getAssets().open("web" + path);
            Map<String, String> h = new HashMap<String, String>();
            h.put("Cache-Control", "no-cache");
            h.put("X-Content-Type-Options", "nosniff");
            return new WebResourceResponse(mimeFor(path), "utf-8", 200, "OK", h, in);
        } catch (IOException e) {
            return status(404, "Not found");
        }
    }

    private static WebResourceResponse status(int code, String msg) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse("text/plain", "utf-8", code, msg,
                h, new ByteArrayInputStream(msg.getBytes()));
    }

    /** Fetch an IPTV server URL for the page (player_api.php, xmltv.php, M3U). */
    static WebResourceResponse proxy(String target) {
        if (target == null || !(target.startsWith("http://") || target.startsWith("https://"))) {
            return status(400, "Bad URL");
        }
        try {
            HttpURLConnection c = null;
            String url = target;
            for (int hop = 0; hop < 6; hop++) {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(45000);
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept", "*/*");
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    String next = new URL(new URL(url), c.getHeaderField("Location")).toString();
                    c.disconnect();
                    if (!(next.startsWith("http://") || next.startsWith("https://"))) return status(502, "Bad redirect");
                    url = next;
                    continue;
                }
                break;
            }
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) { c.disconnect(); return status(502, "Too many redirects"); }
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) in = new ByteArrayInputStream(new byte[0]);
            String ct = c.getContentType();
            String mime = "text/plain";
            String charset = "utf-8";
            if (ct != null) {
                String[] parts = ct.split(";");
                mime = parts[0].trim();
                for (String p : parts) {
                    p = p.trim();
                    if (p.toLowerCase().startsWith("charset=")) charset = p.substring(8).replace("\"", "");
                }
            }
            Map<String, String> h = new HashMap<String, String>();
            h.put("Cache-Control", "no-store");
            String reason = c.getResponseMessage();
            if (reason == null || reason.trim().isEmpty()) reason = code < 400 ? "OK" : "Error";
            if (code < 100 || code > 599) code = 502;
            return new WebResourceResponse(mime, charset, code, reason, h, in);
        } catch (Exception e) {
            String m = e.getClass().getSimpleName();
            return status(502, "Network error: " + m);
        }
    }

    // ------------------------------------------------------------- external
    static final String[] PLAYERS = { "org.videolan.vlc", "is.xyz.mpv", "com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro" };

    static boolean installed(Context ctx, String pkg) {
        try { ctx.getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    static void openExternal(Activity a, String url, String title) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.parse(url), "video/*");
        i.putExtra("title", title);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        for (String p : PLAYERS) {
            if (installed(a, p)) { i.setPackage(p); break; }
        }
        try {
            a.startActivity(i);
            // Most IPTV logins allow one or two streams at once, and VLC keeps its stream open
            // in the background until it's closed.
            Toast.makeText(a, "When you're done in VLC, press Back until it closes, or new streams in Banana may not start.", Toast.LENGTH_LONG).show();
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, "No external player found. Install VLC from the Amazon Appstore.", Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------- updates
    static final String UPDATE_PREFIX = "https://github.com/Marvvv26/Banana-IPTV-Fire-OS/releases/";
    private volatile boolean updating;

    private void updateStatus(final String js) {
        runOnUiThread(new Runnable() { @Override public void run() { if (web != null) web.evaluateJavascript(js, null); } });
    }

    private void downloadAndInstall(String url) {
        java.io.File out = UpdateProvider.file(this);
        try {
            //noinspection ResultOfMethodCallIgnored
            out.getParentFile().mkdirs();
            HttpURLConnection c = null;
            String at = url;
            for (int hop = 0; hop < 6; hop++) {           // GitHub redirects to its file host
                c = (HttpURLConnection) new URL(at).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", UA);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) {
                    String next = c.getHeaderField("Location");
                    c.disconnect();
                    if (next == null || !next.startsWith("https://")) throw new IOException("bad redirect");
                    at = next;
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                break;
            }
            if (c == null) throw new IOException("no connection");
            long total = c.getContentLength(), got = 0;
            if (total > 200L * 1024 * 1024) throw new IOException("too big");
            int lastPct = -1;
            try (InputStream in = c.getInputStream(); java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    fo.write(buf, 0, n);
                    got += n;
                    if (got > 200L * 1024 * 1024) throw new IOException("too big");
                    int pct = total > 0 ? (int) (got * 100 / total) : -1;
                    if (pct != lastPct && pct % 5 == 0) { lastPct = pct; updateStatus("window.bananaUpdate&&bananaUpdate(" + pct + ")"); }
                }
            } finally { c.disconnect(); }
            runOnUiThread(new Runnable() { @Override public void run() { openInstaller(); } });
        } catch (Exception e) {
            CrashLog.write("UPDATE", "Download failed: " + e);
            updateStatus("window.bananaUpdate&&bananaUpdate(-2)");
        } finally {
            updating = false;
        }
    }

    private void openInstaller() {
        // Fire OS 7+ (Android 8+): the person has to allow this app to install updates once.
        if (android.os.Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Allow Banana IPTV to install apps (switch it on), then press Back and choose Update again.", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                updateStatus("window.bananaUpdate&&bananaUpdate(-3)");
            }
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(UpdateProvider.uri(this), "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            updateStatus("window.bananaUpdate&&bananaUpdate(100)");
        } catch (Exception e) {
            CrashLog.write("UPDATE", "Installer failed: " + e);
            updateStatus("window.bananaUpdate&&bananaUpdate(-3)");
        }
    }

    // --------------------------------------------------------------- bridge
    /** Methods the page can call as window.BananaNative.x(). Only our own page is ever loaded. */
    private final class Bridge {
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
        }

        @JavascriptInterface public String platform() { return "firetv"; }

        @JavascriptInterface public String diagnostics() { return CrashLog.read(); }

        @JavascriptInterface public void clearDiagnostics() { CrashLog.clear(); }

        @JavascriptInterface public void play(final String json) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    PlayerActivity.pending = json;
                    startActivity(new Intent(MainActivity.this, PlayerActivity.class));
                }
            });
        }

        @JavascriptInterface public void openExternal(final String url, final String title) {
            if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return;
            runOnUiThread(new Runnable() {
                @Override public void run() { MainActivity.openExternal(MainActivity.this, url, title); }
            });
        }

        @JavascriptInterface public String externalPlayer() {
            for (String p : PLAYERS) if (installed(MainActivity.this, p)) return p;
            return "";
        }

        @JavascriptInterface public boolean secretSet(String id, String value) { return secrets.put(id, value); }

        @JavascriptInterface public String secretGet(String id) { return secrets.get(id); }

        @JavascriptInterface public void secretDel(String id) { secrets.remove(id); }

        @JavascriptInterface public String playerState() { return store.stateJson(); }

        @JavascriptInterface public void clearPlayerState(String what) { store.clear(what); }

        @JavascriptInterface public void forgetResume(String key) { store.forget(key); }

        @JavascriptInterface public void toast(final String msg) {
            runOnUiThread(new Runnable() {
                @Override public void run() { Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show(); }
            });
        }

        /**
         * Downloads a newer version from this app's own GitHub Releases and opens
         * Android's installer. Android only accepts it if it's signed with the same
         * key as the installed app, so a tampered file can't replace it.
         */
        @JavascriptInterface public void installUpdate(final String url) {
            if (url == null || !url.startsWith(UPDATE_PREFIX) || !url.endsWith(".apk")) return;
            if (updating) return;
            updating = true;
            new Thread(new Runnable() { @Override public void run() { downloadAndInstall(url); } }).start();
        }

        @JavascriptInterface public void exitApp() {
            runOnUiThread(new Runnable() { @Override public void run() { finish(); } });
        }
    }
}

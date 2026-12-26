package uk.banana.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.util.VLCVideoLayout;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen player built on libVLC, the engine inside the VLC app.
 *
 * - Hardware decoding when the Fire TV supports the format, software otherwise
 *   (HEVC 10-bit, AV1...), so "sound but no picture" fixes itself.
 * - Subtitles and audio tracks from the file or stream, chosen from the ☰ menu.
 * - A buffer you can size in Settings, and automatic recovery when a stream freezes.
 *
 * Live:  ▲▼ / CH+ CH- change channel · OK shows info · ☰ options
 * Films and episodes: ◀▶ skip 10 s (hold for more) · ⏪⏩ 30 s · OK / ⏯ pause · ☰ options
 */
public class PlayerActivity extends Activity {
    static volatile String pending; // set by MainActivity before starting us

    private static final int ACCENT = 0xFFFB923C;
    private final Handler ui = new Handler(Looper.getMainLooper());
    // libVLC calls that can wait on the network (stop, setMedia, release) run here,
    // never on the screen thread: a stuck stream must not freeze the app.
    private final ExecutorService vlcThread = Executors.newSingleThreadExecutor();
    private void onVlc(Runnable r) { try { vlcThread.execute(r); } catch (Exception ignored) { } }

    private static final class Item {
        String key, id, title, sub, url, alt, epg;
    }

    // what to play
    private String type = "live";
    private final List<Item> items = new ArrayList<>();
    private int index;
    private long startAt;        // ms to start at (films/episodes)
    private String ua = "";
    private String acctUrl = ""; // player_api.php?username&password (to check connection limits)
    private int bufferMs = 3000;
    private String subsPref = "off";
    private int subSize = 16; // VLC relative font size (smaller = bigger text)
    private String subColor = "white";   // Settings › Playback › Subtitle colour
    private boolean subBox;              // black box behind subtitles
    private String audioLang = "";       // preferred soundtrack language ("" = the video's default)
    private long spuDelayMs, audioDelayMs; // timing nudges for the current video
    private boolean audioChosen;
    private String profile = "";      // "<profile id>|" for extra profiles, "" for the main one

    // engine
    private LibVLC vlc;
    private MediaPlayer mp;
    private VLCVideoLayout videoLayout;
    private PlayerStore store;
    private SharedPreferences prefs;

    // state
    private boolean playing, started, userPaused, usingAlt, softwareOnly, subsChosen;
    private int retries, recoveries;
    private long lastTime = -1, lastTimeAt, startedAt, knownLength;
    private int aspect;          // 0 fit, 1 fill (stretch), 2 zoom (crop)
    private long seekTarget = -1;
    private int zapIndex = -1;
    private boolean closing;
    private int vouts;           // video outputs actually showing pictures
    private volatile int startGen; // bumps on every start(), so stale queued starts are skipped
    private boolean videoChecked;

    // overlay
    private FrameLayout root;
    private ProgressBar spinner, progress;
    private TextView msg, title, sub, time, hint, clock, badge;
    private LinearLayout overlay;
    private AlertDialog dialog;

    private final Map<String, JSONArray> epgCache = new HashMap<>();
    private final Map<String, Long> epgTime = new HashMap<>();

    // --------------------------------------------------------------- lifecycle
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(getApplicationContext());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        store = new PlayerStore(this);
        prefs = getSharedPreferences("banana_player_prefs", MODE_PRIVATE);
        if (!parse(pending)) { finish(); return; }
        pending = null;
        buildUi();
        try {
            ArrayList<String> opts = new ArrayList<>();
            opts.add("--http-reconnect");
            opts.add("--audio-time-stretch");
            opts.add("--freetype-rel-fontsize=" + subSize);   // Settings › Playback › Subtitle size
            opts.add("--freetype-color=" + ("yellow".equals(subColor) ? 16776960 : 16777215));
            if (subBox) {   // a solid black box behind the text, for busy pictures
                opts.add("--freetype-background-color=0");
                opts.add("--freetype-background-opacity=200");
                opts.add("--freetype-outline-thickness=0");
            } else {
                opts.add("--freetype-background-opacity=0");
                opts.add("--freetype-outline-thickness=4");
            }
            opts.add("--no-stats");
            vlc = new LibVLC(this, opts);
            mp = new MediaPlayer(vlc);
            mp.setEventListener(new MediaPlayer.EventListener() {
                @Override public void onEvent(MediaPlayer.Event e) { onVlcEvent(e); }
            });
        } catch (Throwable t) {
            Toast.makeText(this, "The video player couldn't start on this device.", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mp == null) return;
        try { mp.attachViews(videoLayout, null, true, false); } catch (Throwable ignored) { }
        applyAspect();
        start();
        ui.post(tick);
    }

    @Override
    protected void onStop() {
        saveResume(true);
        ui.removeCallbacks(tick);
        if (mp != null) {
            final MediaPlayer p = mp;
            try { p.detachViews(); } catch (Throwable ignored) { }
            onVlc(() -> { try { p.stop(); } catch (Throwable ignored) { } });
        }
        playing = false;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        closing = true;
        ui.removeCallbacksAndMessages(null);
        if (dialog != null) dialog.dismiss();
        final MediaPlayer p = mp;
        final LibVLC v = vlc;
        mp = null;
        vlc = null;
        onVlc(() -> {
            if (p != null) { try { p.setEventListener(null); p.stop(); p.release(); } catch (Throwable ignored) { } }
            if (v != null) { try { v.release(); } catch (Throwable ignored) { } }
        });
        vlcThread.shutdown();
        super.onDestroy();
    }

    private boolean parse(String json) {
        if (json == null) return false;
        try {
            JSONObject o = new JSONObject(json);
            type = o.optString("type", "live");
            index = o.optInt("index", 0);
            startAt = o.optLong("start", 0);
            ua = o.optString("ua", "");
            aspect = o.optInt("aspect", 0);
            bufferMs = Math.max(500, Math.min(30000, o.optInt("buffer", 3000)));
            subsPref = o.optString("subs", "off");
            subSize = Math.max(6, Math.min(24, o.optInt("subSize", 16)));
            subColor = "yellow".equals(o.optString("subColor")) ? "yellow" : "white";
            subBox = o.optBoolean("subBox", false);
            audioLang = o.optString("audioLang", "").toLowerCase(Locale.UK).replaceAll("[^a-z]", "");
            acctUrl = o.optString("acct", "");
            profile = o.optString("profile", "");
            if (!profile.matches("[A-Za-z0-9]{0,20}\\|?")) profile = "";
            JSONArray a = o.getJSONArray("items");
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.getJSONObject(i);
                Item it = new Item();
                it.key = j.optString("key", "");
                it.id = j.optString("id", "");
                it.title = j.optString("title", "");
                it.sub = j.optString("sub", "");
                it.url = j.optString("url", "");
                it.alt = j.optString("alt", "");
                it.epg = j.optString("epg", "");
                if (isHttp(it.url)) items.add(it);
            }
            if (items.isEmpty()) return false;
            index = Math.max(0, Math.min(index, items.size() - 1));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isHttp(String u) { return u != null && (u.startsWith("http://") || u.startsWith("https://")); }
    private boolean isLive() { return "live".equals(type); }
    private Item cur() { return items.get(index); }

    // ---------------------------------------------------------------- playback
    private void start() {
        if (mp == null || closing) return;
        final Item it = cur();
        String url = usingAlt && !it.alt.isEmpty() ? it.alt : it.url;
        msg.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        title.setText(it.title);
        sub.setText(it.sub);
        playing = false; started = false; subsChosen = false; audioChosen = false; spuDelayMs = 0; audioDelayMs = 0;
        lastTime = -1; lastTimeAt = System.currentTimeMillis(); startedAt = System.currentTimeMillis();
        knownLength = 0;
        vouts = 0;
        videoChecked = false;
        if (isLive()) { store.addRecentLive(profile + it.id); loadEpg(it); }
        try {
            Media m = new Media(vlc, Uri.parse(url));
            m.setHWDecoderEnabled(!softwareOnly, false); // hardware when possible, software otherwise
            int cache = isLive() ? bufferMs : Math.max(bufferMs, 3000);
            m.addOption(":network-caching=" + cache);
            m.addOption(":http-reconnect");
            m.addOption(":http-user-agent=" + (ua.isEmpty() ? MainActivity.UA : ua));
            if (!isLive() && startAt > 0) m.addOption(":start-time=" + (startAt / 1000.0));
            final MediaPlayer p = mp;
            final int gen = ++startGen;
            onVlc(() -> {
                if (gen != startGen || closing) { m.release(); return; } // a newer channel was picked meanwhile
                try {
                    p.setMedia(m);
                    m.release();
                    p.play();
                } catch (Throwable t) {
                    ui.post(() -> onFail("couldn't open the stream"));
                }
            });
        } catch (Throwable t) {
            onFail("couldn't open the stream");
        }
        updateBadge();
        showOverlay(true);
    }

    private void onVlcEvent(MediaPlayer.Event e) {
        if (closing || mp == null) return;
        switch (e.type) {
            case MediaPlayer.Event.Playing:
                playing = true;
                if (!started) { started = true; startedAt = System.currentTimeMillis(); }
                spinner.setVisibility(View.GONE);
                msg.setVisibility(View.GONE);
                startAt = 0;
                break;
            case MediaPlayer.Event.Paused:
                playing = false;
                break;
            case MediaPlayer.Event.Buffering:
                spinner.setVisibility(e.getBuffering() < 100f ? View.VISIBLE : View.GONE);
                break;
            case MediaPlayer.Event.TimeChanged:
                long t = e.getTimeChanged();
                if (t != lastTime) { lastTime = t; lastTimeAt = System.currentTimeMillis(); }
                if (t > 0) spinner.setVisibility(View.GONE);
                if (t > 30000 && System.currentTimeMillis() - startedAt > 30000) { retries = 0; recoveries = 0; }
                break;
            case MediaPlayer.Event.LengthChanged:
                knownLength = e.getLengthChanged();
                break;
            case MediaPlayer.Event.Vout:
                vouts = e.getVoutCount();
                updateBadge();
                break;
            case MediaPlayer.Event.ESAdded:
                ui.postDelayed(this::applySubtitlePref, 400);
                ui.postDelayed(this::applyAudioPref, 400);
                ui.postDelayed(this::updateBadge, 400);
                break;
            case MediaPlayer.Event.EndReached:
                onEnded();
                break;
            case MediaPlayer.Event.EncounteredError:
                onFail(null);
                break;
            default:
                break;
        }
    }

    private void onEnded() {
        if (isLive()) { // a live stream "ending" is a dropout: reconnect
            recover("reconnecting…");
            return;
        }
        // A film that "ends" well before its length is a dropped connection, not the end.
        if (knownLength > 0 && lastTime > 0 && lastTime < knownLength - 30000) {
            recover("reconnecting…");
            return;
        }
        saveResume(false);
        if ("series".equals(type) && index < items.size() - 1) {
            index++;
            resetForNew();
            Toast.makeText(this, "Next episode: " + cur().title, Toast.LENGTH_SHORT).show();
            start();
        } else {
            finish();
        }
    }

    /** Reconnect and carry on from where we were (films) or from now (live). */
    private void recover(String why) {
        if (recoveries >= 4) { onFail("the stream keeps dropping"); return; }
        recoveries++;
        if (!isLive() && lastTime > 0) startAt = lastTime;
        spinner.setVisibility(View.VISIBLE);
        if (why != null) toast(why);
        ui.postDelayed(this::start, 700);
    }

    private void onFail(String reason) {
        boolean playedLong = started && System.currentTimeMillis() - startedAt > 30000;
        if (playedLong) retries = 0;
        if (!isLive() && lastTime > 0) startAt = lastTime;
        Item it = cur();
        if (!usingAlt && !it.alt.isEmpty() && retries == 0) {
            usingAlt = true; // e.g. live .m3u8 failed: try .ts (or the other way round)
            ui.postDelayed(this::start, 300);
            return;
        }
        if (retries < 2) {
            retries++;
            spinner.setVisibility(View.VISIBLE);
            ui.postDelayed(this::start, 1500L * retries);
            return;
        }
        final MediaPlayer p = mp;
        onVlc(() -> { try { p.stop(); } catch (Throwable ignored) { } });
        spinner.setVisibility(View.GONE);
        showError("Can't play this stream" + (reason != null ? " (" + reason + ")" : "") + ".");
        checkConnections();
    }

    private void showError(String text) {
        msg.setText(text + "\n\nOK  try again      ☰  options");
        msg.setVisibility(View.VISIBLE);
        showOverlay(false);
    }

    /** Ask the provider whether the login's connection limit is full (often the real reason). */
    private void checkConnections() {
        if (acctUrl.isEmpty()) return;
        new Thread(() -> {
            try {
                JSONObject u = new JSONObject(get(acctUrl)).optJSONObject("user_info");
                if (u == null) return;
                final int active = u.optInt("active_cons", 0), max = u.optInt("max_connections", 0);
                if (max > 0 && active >= max) {
                    ui.post(() -> showError("Your login is already using " + active + " of " + max
                            + " connections.\nClose VLC (press Back until it exits) or stop playing on other devices, then try again."));
                }
            } catch (Exception ignored) { }
        }).start();
    }

    private void retryNow() {
        retries = 0; recoveries = 0; usingAlt = false;
        start();
    }

    private void resetForNew() {
        usingAlt = false; retries = 0; recoveries = 0; startAt = 0; softwareOnly = false;
    }

    /** Runs every second: watches for frozen streams and missing pictures. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (closing) return;
            refresh();
            if (mp != null && started && !userPaused && msg.getVisibility() != View.VISIBLE) {
                long now = System.currentTimeMillis();
                long frozenFor = now - lastTimeAt;
                // Frozen: time hasn't moved for a while although we're meant to be playing.
                if (frozenFor > (isLive() ? 15000 : 20000) + bufferMs) {
                    lastTimeAt = now;
                    recover("Stream froze, reconnecting…");
                } else if (!videoChecked && playing && now - startedAt > 6000 && lastTime > 2000) {
                    videoChecked = true;
                    if (!softwareOnly && hasVideoTrack() && voutCount() == 0) {
                    // Sound but no picture: this format isn't supported in hardware here.
                    softwareOnly = true;
                    if (!isLive() && lastTime > 0) startAt = lastTime;
                    toast("Switching to software decoding for this video…");
                    start();
                    }
                }
            }
            ui.postDelayed(this, 1000);
        }
    };

    private boolean hasVideoTrack() { try { return mp.getVideoTracksCount() > 0; } catch (Throwable t) { return false; } }
    private int voutCount() { return vouts; }

    private void saveResume(boolean stopping) {
        if (isLive() || mp == null || !started) return;
        try {
            long pos = mp.getTime(), dur = mp.getLength();
            if (pos <= 0) return;
            store.saveResume(cur().key, pos, dur);
            if (stopping) startAt = pos;
        } catch (Throwable ignored) { }
    }

    // --------------------------------------------------------------- subtitles
    private void applySubtitlePref() {
        if (mp == null || subsChosen) return;
        try {
            MediaPlayer.TrackDescription[] spu = mp.getSpuTracks();
            if (spu == null || spu.length <= 1) return; // first entry is "Disable"
            subsChosen = true;
            boolean on = prefs.getBoolean("subsOn", "on".equals(subsPref));
            if (!on) { mp.setSpuTrack(-1); return; }
            String lang = prefs.getString("subsLang", "english");
            int pick = -1;
            for (MediaPlayer.TrackDescription t : spu) {
                if (t.id >= 0 && t.name != null && t.name.toLowerCase(Locale.UK).contains(lang)) { pick = t.id; break; }
            }
            if (pick < 0) for (MediaPlayer.TrackDescription t : spu) if (t.id >= 0) { pick = t.id; break; }
            if (pick >= 0) mp.setSpuTrack(pick);
        } catch (Throwable ignored) { }
    }

    /** Picks the soundtrack in the preferred language, if the video has one. */
    private void applyAudioPref() {
        if (mp == null || audioChosen || audioLang.isEmpty()) return;
        try {
            MediaPlayer.TrackDescription[] tr = mp.getAudioTracks();
            if (tr == null || tr.length <= 2) return; // "Disable" + a single track: nothing to choose
            audioChosen = true;
            for (MediaPlayer.TrackDescription t : tr) {
                if (t.id >= 0 && t.name != null && languageWord(t.name).equals(audioLang)) { mp.setAudioTrack(t.id); return; }
            }
        } catch (Throwable ignored) { }
    }

    /** Subtitle or sound timing, in half-second steps. VLC wants microseconds. */
    private void timingDialog(final boolean subtitles) {
        if (mp == null) return;
        final long ms = subtitles ? spuDelayMs : audioDelayMs;
        String now = (ms == 0 ? "In time" : String.format(Locale.UK, "%+.1f s", ms / 1000.0));
        String[] items = {
                subtitles ? "Show subtitles earlier (−0.5 s)" : "Play sound earlier (−0.5 s)",
                subtitles ? "Show subtitles later (+0.5 s)" : "Play sound later (+0.5 s)",
                "Reset", "Done" };
        dialog = new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle((subtitles ? "Subtitle timing: " : "Sound timing: ") + now)
                .setItems(items, (d, which) -> {
                    if (which == 3) return;
                    long v = which == 2 ? 0 : ms + (which == 0 ? -500 : 500);
                    v = Math.max(-10000, Math.min(10000, v));
                    try {
                        if (subtitles) { mp.setSpuDelay(v * 1000); spuDelayMs = v; }
                        else { mp.setAudioDelay(v * 1000); audioDelayMs = v; }
                    } catch (Throwable ignored) { }
                    ui.post(() -> timingDialog(subtitles));   // stay open for more nudges
                })
                .create();
        dialog.show();
    }

    private void pickTrack(final boolean subtitles) {
        if (mp == null) return;
        final MediaPlayer.TrackDescription[] tr;
        try { tr = subtitles ? mp.getSpuTracks() : mp.getAudioTracks(); } catch (Throwable t) { return; }
        if (tr == null || tr.length == 0) { toast(subtitles ? "No subtitles in this video" : "Only one audio track"); return; }
        int current;
        try { current = subtitles ? mp.getSpuTrack() : mp.getAudioTrack(); } catch (Throwable t) { current = -2; }
        String[] names = new String[tr.length];
        int checked = -1;
        for (int i = 0; i < tr.length; i++) {
            String n = tr[i].name == null ? "Track " + i : tr[i].name;
            if (tr[i].id < 0) n = subtitles ? "Off" : "Disable";
            names[i] = n;
            if (tr[i].id == current) checked = i;
        }
        dialog = new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(subtitles ? "Subtitles" : "Audio track")
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    try {
                        if (subtitles) {
                            mp.setSpuTrack(tr[which].id);
                            boolean on = tr[which].id >= 0;
                            SharedPreferences.Editor ed = prefs.edit().putBoolean("subsOn", on);
                            if (on && tr[which].name != null) ed.putString("subsLang", languageWord(tr[which].name));
                            ed.apply();
                        } else {
                            mp.setAudioTrack(tr[which].id);
                        }
                    } catch (Throwable ignored) { }
                    d.dismiss();
                })
                .create();
        dialog.show();
    }

    /** "Track 2 - [English]" -> "english", so the same language is picked next time. */
    private static String languageWord(String name) {
        String n = name.toLowerCase(Locale.UK);
        String[] langs = { "english", "french", "spanish", "german", "italian", "portuguese", "dutch", "arabic", "polish",
                "turkish", "romanian", "greek", "swedish", "danish", "norwegian", "finnish", "russian", "hindi", "chinese", "japanese", "korean" };
        for (String l : langs) if (n.contains(l)) return l;
        int a = n.indexOf('['), z = n.indexOf(']');
        return a >= 0 && z > a ? n.substring(a + 1, z).trim() : n.trim();
    }

    // ------------------------------------------------------------------ layout
    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setShadowLayer(4, 0, 1, 0xAA000000);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        videoLayout = new VLCVideoLayout(this);
        root.addView(videoLayout, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleLarge);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        root.addView(spinner, new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER));

        msg = text(20, Color.WHITE, false);
        msg.setSingleLine(false);
        msg.setGravity(Gravity.CENTER);
        msg.setBackgroundColor(0xCC000000);
        msg.setPadding(dp(24), dp(16), dp(24), dp(16));
        msg.setVisibility(View.GONE);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        mlp.setMargins(dp(80), 0, dp(80), 0);
        root.addView(msg, mlp);

        badge = text(18, Color.WHITE, true);
        badge.setBackgroundColor(0xB3000000);
        badge.setPadding(dp(14), dp(8), dp(14), dp(8));
        badge.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        blp.setMargins(dp(40), dp(28), 0, 0);
        root.addView(badge, blp);

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setPadding(dp(48), dp(56), dp(48), dp(28));
        overlay.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] { 0xF2000000, 0xB3000000, 0x00000000 }));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        title = text(28, Color.WHITE, true);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        clock = text(20, 0xFFD1D5DB, false);
        top.addView(clock);
        overlay.addView(top);

        sub = text(18, 0xFFE5E7EB, false);
        sub.setSingleLine(false);
        sub.setMaxLines(2);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        overlay.addView(sub, slp);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressTintList(ColorStateList.valueOf(ACCENT));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(0x55FFFFFF));
        bar.addView(progress, new LinearLayout.LayoutParams(0, dp(8), 1));
        time = text(16, 0xFFD1D5DB, false);
        time.setPadding(dp(16), 0, 0, 0);
        bar.addView(time);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(14);
        overlay.addView(bar, plp);

        hint = text(14, 0xFF9CA3AF, false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        overlay.addView(hint, hlp);

        root.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        setContentView(root);
        hint.setText(isLive()
                ? "▲▼ change channel   ·   OK info   ·   ☰ subtitles, audio, options   ·   Back to list"
                : "◀▶ skip 10s (hold for more)   ·   OK pause   ·   ☰ subtitles, audio, options");
    }

    private void applyAspect() {
        if (mp == null) return;
        try {
            MediaPlayer.ScaleType t = aspect == 1 ? MediaPlayer.ScaleType.SURFACE_FILL
                    : aspect == 2 ? MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                    : MediaPlayer.ScaleType.SURFACE_BEST_FIT;
            mp.setVideoScale(t);
        } catch (Throwable ignored) { }
    }

    private void updateBadge() {
        String q = "";
        try {
            IMedia.VideoTrack v = mp == null ? null : mp.getCurrentVideoTrack();
            if (v != null && v.height > 0) {
                int h = v.height;
                q = h >= 2000 ? "4K" : h >= 1000 ? "FHD" : h >= 700 ? "HD" : "SD";
            }
        } catch (Throwable ignored) { }
        if (softwareOnly && !q.isEmpty()) q += " · SW";
        String n = isLive() ? (index + 1) + "/" + items.size() : "";
        String s = (n + (!q.isEmpty() && !n.isEmpty() ? "  ·  " : "") + q).trim();
        badge.setText(s);
        badge.setVisibility(!s.isEmpty() && overlay.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
    }

    // ----------------------------------------------------------------- overlay
    private final Runnable hideOverlay = () -> {
        if (playing && msg.getVisibility() != View.VISIBLE && !userPaused) {
            overlay.setVisibility(View.GONE);
            badge.setVisibility(View.GONE);
        }
    };

    private void showOverlay(boolean autoHide) {
        overlay.setVisibility(View.VISIBLE);
        updateBadge();
        refresh();
        ui.removeCallbacks(hideOverlay);
        if (autoHide) ui.postDelayed(hideOverlay, 5000);
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms / 1000), h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.UK, "%d:%02d:%02d", h, m, sec) : String.format(Locale.UK, "%d:%02d", m, sec);
    }

    private final SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.UK);

    private void refresh() {
        if (overlay.getVisibility() != View.VISIBLE) return;
        clock.setText(hm.format(new Date()));
        if (zapIndex >= 0) return;
        if (isLive()) {
            JSONObject[] nn = nowNext(cur());
            if (nn[0] != null) {
                long s = nn[0].optLong("s"), e = nn[0].optLong("e"), now = System.currentTimeMillis();
                progress.setVisibility(View.VISIBLE);
                progress.setProgress(e > s ? (int) (1000 * (now - s) / (e - s)) : 0);
                time.setText(Math.max(0, (e - now) / 60000) + " min left");
                String line = "Now  " + hm.format(new Date(s)) + "  " + nn[0].optString("t");
                if (nn[1] != null) line += "\nNext  " + hm.format(new Date(nn[1].optLong("s"))) + "  " + nn[1].optString("t");
                sub.setText(line);
            } else {
                progress.setVisibility(View.INVISIBLE);
                time.setText(userPaused ? "Paused" : "LIVE");
                sub.setText(cur().sub);
            }
            return;
        }
        progress.setVisibility(View.VISIBLE);
        if (mp == null || !started) { time.setText(""); return; }
        try {
            long dur = mp.getLength();
            long pos = seekTarget >= 0 ? seekTarget : mp.getTime();
            progress.setProgress(dur > 0 ? (int) (1000 * pos / dur) : 0);
            time.setText((userPaused ? "❚❚  " : "") + fmt(pos) + " / " + fmt(dur));
        } catch (Throwable ignored) { }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // --------------------------------------------------------------------- EPG
    private void loadEpg(final Item it) {
        if (it.epg.isEmpty()) return;
        Long t = epgTime.get(it.id);
        if (t != null && System.currentTimeMillis() - t < 5 * 60000) return;
        epgTime.put(it.id, System.currentTimeMillis());
        new Thread(() -> {
            try {
                JSONArray l = new JSONObject(get(it.epg)).optJSONArray("epg_listings");
                final JSONArray out = new JSONArray();
                if (l != null) {
                    for (int i = 0; i < l.length(); i++) {
                        JSONObject e = l.getJSONObject(i), p = new JSONObject();
                        p.put("s", e.optLong("start_timestamp") * 1000);
                        p.put("e", e.optLong("stop_timestamp") * 1000);
                        p.put("t", b64(e.optString("title")));
                        out.put(p);
                    }
                }
                ui.post(() -> { epgCache.put(it.id, out); refresh(); });
            } catch (Exception ignored) { }
        }).start();
    }

    private JSONObject[] nowNext(Item it) {
        JSONObject[] r = new JSONObject[2];
        JSONArray l = epgCache.get(it.id);
        if (l == null) return r;
        long now = System.currentTimeMillis();
        for (int i = 0; i < l.length(); i++) {
            JSONObject p = l.optJSONObject(i);
            if (p == null) continue;
            if (r[0] == null && p.optLong("s") <= now && p.optLong("e") > now) r[0] = p;
            else if (r[0] != null && r[1] == null && p.optLong("s") >= r[0].optLong("e") - 60000) r[1] = p;
        }
        return r;
    }

    private static String b64(String s) {
        try { return new String(Base64.decode(s, Base64.DEFAULT), "UTF-8").trim(); } catch (Exception e) { return s; }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", MainActivity.UA);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 2_000_000) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    // -------------------------------------------------------------------- keys
    private final Runnable doZap = () -> {
        if (zapIndex < 0) return;
        index = zapIndex;
        zapIndex = -1;
        resetForNew();
        start();
    };

    private void zap(int d) {
        if (items.size() < 2) { showOverlay(true); return; }
        int base = zapIndex >= 0 ? zapIndex : index;
        zapIndex = (base + d + items.size()) % items.size();
        Item it = items.get(zapIndex);
        title.setText(it.title);
        sub.setText(it.sub);
        badge.setText((zapIndex + 1) + "/" + items.size());
        badge.setVisibility(View.VISIBLE);
        progress.setVisibility(View.INVISIBLE);
        time.setText("");
        overlay.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideOverlay);
        ui.postDelayed(hideOverlay, 5000);
        ui.removeCallbacks(doZap);
        ui.postDelayed(doZap, 650);
    }

    private final Runnable doSeek = () -> {
        if (mp != null && started && seekTarget >= 0) {
            try { mp.setTime(seekTarget); } catch (Throwable ignored) { }
            lastTime = seekTarget; lastTimeAt = System.currentTimeMillis();
        }
        seekTarget = -1;
    };

    private void seekBy(long ms) {
        if (mp == null || !started) return;
        try {
            long dur = mp.getLength();
            if (dur <= 0) return;
            if (seekTarget < 0) seekTarget = mp.getTime();
            seekTarget = Math.max(0, Math.min(dur - 2000, seekTarget + ms));
            showOverlay(true);
            refresh();
            ui.removeCallbacks(doSeek);
            ui.postDelayed(doSeek, 600);
        } catch (Throwable ignored) { }
    }

    private void togglePause() {
        if (mp == null || !started) return;
        try {
            if (mp.isPlaying()) { mp.pause(); userPaused = true; saveResume(false); showOverlay(false); }
            else { mp.play(); userPaused = false; lastTimeAt = System.currentTimeMillis(); showOverlay(true); }
            refresh();
        } catch (Throwable ignored) { }
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        int rep = e.getRepeatCount();
        boolean live = isLive();
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                if (live) zap(-1); else showOverlay(true);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if (live) zap(1); else showOverlay(true);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (live) showOverlay(true); else seekBy(-(rep > 20 ? 60000 : rep > 6 ? 30000 : 10000));
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (live) showOverlay(true); else seekBy(rep > 20 ? 60000 : rep > 6 ? 30000 : 10000);
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (!live) seekBy(-30000);
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (!live) seekBy(30000);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (rep > 0) return true;
                if (msg.getVisibility() == View.VISIBLE) { retryNow(); return true; }
                if (live) {
                    if (overlay.getVisibility() == View.VISIBLE) { overlay.setVisibility(View.GONE); badge.setVisibility(View.GONE); }
                    else showOverlay(true);
                } else togglePause();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                togglePause();
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (rep == 0) showOptions();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (zapIndex >= 0) { ui.removeCallbacks(doZap); zapIndex = -1; title.setText(cur().title); refresh(); return true; }
                finish();
                return true;
            default:
                return super.onKeyDown(code, e);
        }
    }

    // ----------------------------------------------------------------- options
    private void showOptions() {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        int spuCount = 0, audioCount = 0;
        try {
            if (mp != null) {
                MediaPlayer.TrackDescription[] s = mp.getSpuTracks();
                MediaPlayer.TrackDescription[] a = mp.getAudioTracks();
                spuCount = s == null ? 0 : Math.max(0, s.length - 1);
                audioCount = a == null ? 0 : Math.max(0, a.length - 1);
            }
        } catch (Throwable ignored) { }
        labels.add(spuCount > 0 ? "Subtitles (" + spuCount + ")" : "Subtitles (none in this video)");
        acts.add(() -> pickTrack(true));
        if (audioCount > 1) {
            labels.add("Audio track (" + audioCount + ")");
            acts.add(() -> pickTrack(false));
        }
        if (spuCount > 0) {
            labels.add("Subtitle timing" + (spuDelayMs == 0 ? "" : String.format(Locale.UK, " (%+.1f s)", spuDelayMs / 1000.0)));
            acts.add(() -> timingDialog(true));
        }
        labels.add("Sound timing" + (audioDelayMs == 0 ? "" : String.format(Locale.UK, " (%+.1f s)", audioDelayMs / 1000.0)));
        acts.add(() -> timingDialog(false));
        final String[] aspects = { "Fit", "Fill (stretch)", "Zoom (crop)" };
        labels.add("Picture: " + aspects[aspect] + "  →  " + aspects[(aspect + 1) % 3]);
        acts.add(() -> { aspect = (aspect + 1) % 3; applyAspect(); });
        if ("series".equals(type) && index < items.size() - 1) {
            labels.add("Next episode: " + items.get(index + 1).title);
            acts.add(() -> { saveResume(false); index++; resetForNew(); start(); });
        }
        if (!isLive()) {
            labels.add("Start from the beginning");
            acts.add(() -> { if (mp != null) { try { mp.setTime(0); } catch (Throwable ignored) { } } });
        }
        if (!cur().alt.isEmpty()) {
            labels.add(usingAlt ? "Use the main stream format" : "Try the other stream format (HLS / TS)");
            acts.add(() -> { usingAlt = !usingAlt; retries = 0; saveResume(true); start(); });
        }
        labels.add(softwareOnly ? "Use hardware decoding again" : "Use software decoding (if the picture is wrong)");
        acts.add(() -> { softwareOnly = !softwareOnly; saveResume(true); start(); });
        labels.add("Reload");
        acts.add(() -> { saveResume(true); retryNow(); });
        labels.add("Open in VLC / external player");
        acts.add(() -> {
            Item it = cur();
            saveResume(false);
            final String url = usingAlt && !it.alt.isEmpty() ? it.alt : it.url;
            final MediaPlayer p = mp;
            // Free the connection first (most logins allow one stream), then hand over.
            onVlc(() -> {
                try { p.stop(); } catch (Throwable ignored) { }
                ui.post(() -> { MainActivity.openExternal(PlayerActivity.this, url, it.title); finish(); });
            });
        });
        labels.add("Close player");
        acts.add(this::finish);

        dialog = new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(cur().title)
                .setItems(labels.toArray(new String[0]), (d, which) -> acts.get(which).run())
                .create();
        dialog.show();
    }
}

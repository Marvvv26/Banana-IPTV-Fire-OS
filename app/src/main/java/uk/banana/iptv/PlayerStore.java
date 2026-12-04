package uk.banana.iptv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * What the player remembers between sessions: where you stopped in films and
 * episodes, and which live channels you watched last. Only stream ids and
 * positions are stored (never stream links, which contain the password).
 */
final class PlayerStore {
    private static final String PREFS = "banana_player";
    private static final int MAX_RESUME = 200;
    private static final int MAX_RECENT = 30;

    private final SharedPreferences prefs;

    PlayerStore(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private JSONObject obj(String k) {
        try { return new JSONObject(prefs.getString(k, "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private JSONArray arr(String k) {
        try { return new JSONArray(prefs.getString(k, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    synchronized void saveResume(String key, long posMs, long durMs) {
        if (key == null || key.length() == 0) return;
        try {
            JSONObject all = obj("resume");
            boolean finished = durMs > 0 && posMs > durMs - 90_000L && posMs > durMs * 0.92;
            if (posMs < 30_000L && !finished) return; // barely started: keep any older position
            JSONObject e = new JSONObject();
            e.put("p", posMs);
            e.put("d", durMs);
            e.put("t", System.currentTimeMillis());
            if (finished) e.put("done", true);
            all.put(key, e);
            if (all.length() > MAX_RESUME) {
                // drop the oldest entries
                String oldest = null; long ot = Long.MAX_VALUE;
                java.util.Iterator<String> it = all.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    long t = all.optJSONObject(k) != null ? all.optJSONObject(k).optLong("t") : 0;
                    if (t < ot) { ot = t; oldest = k; }
                }
                if (oldest != null) all.remove(oldest);
            }
            prefs.edit().putString("resume", all.toString()).apply();
        } catch (Exception ignored) { }
    }

    synchronized long resumeFor(String key) {
        JSONObject e = obj("resume").optJSONObject(key == null ? "" : key);
        if (e == null || e.optBoolean("done")) return 0;
        return e.optLong("p", 0);
    }

    synchronized void addRecentLive(String streamId) {
        if (streamId == null || streamId.length() == 0) return;
        try {
            JSONArray old = arr("recentLive");
            JSONArray out = new JSONArray();
            out.put(streamId);
            for (int i = 0; i < old.length() && out.length() < MAX_RECENT; i++) {
                if (!streamId.equals(old.optString(i))) out.put(old.optString(i));
            }
            prefs.edit().putString("recentLive", out.toString()).apply();
        } catch (Exception ignored) { }
    }

    synchronized String stateJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("resume", obj("resume"));
            o.put("recentLive", arr("recentLive"));
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    synchronized void clear(String what) {
        SharedPreferences.Editor ed = prefs.edit();
        if ("resume".equals(what) || "all".equals(what)) ed.remove("resume");
        if ("recentLive".equals(what) || "all".equals(what)) ed.remove("recentLive");
        ed.apply();
    }

    synchronized void forget(String key) {
        JSONObject all = obj("resume");
        all.remove(key);
        prefs.edit().putString("resume", all.toString()).apply();
    }
}

package uk.banana.iptv;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * A small diagnostics log kept on the device (never sent anywhere):
 * - crashes (any uncaught error, with where it happened),
 * - freezes (the screen thread stuck for 5+ seconds, with what it was doing),
 * - errors from the TV interface.
 * Shown in Settings › About so a crash can be read off the screen.
 */
final class CrashLog {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int MAX_BYTES = 24 * 1024;
    private static File file;
    private static boolean installed;
    private static String appVersion = "?";
    private static volatile long lastPong;

    static synchronized void install(Context ctx) {
        try { appVersion = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; } catch (Exception ignored) { }
        if (installed) return;
        installed = true;
        file = new File(ctx.getFilesDir(), "diagnostics.txt");

        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            write("CRASH", "thread " + t.getName() + "\n" + trim(sw.toString(), 25));
            if (previous != null) previous.uncaughtException(t, e);
        });

        // Freeze watchdog: if the screen thread doesn't answer for 5 s, note what it was doing.
        final Handler main = new Handler(Looper.getMainLooper());
        lastPong = System.currentTimeMillis();
        Thread dog = new Thread(() -> {
            boolean reported = false;
            while (true) {
                main.post(() -> lastPong = System.currentTimeMillis());
                try { Thread.sleep(2000); } catch (InterruptedException ie) { return; }
                long stuck = System.currentTimeMillis() - lastPong;
                if (stuck > 5000 && !reported) {
                    reported = true;
                    StringBuilder sb = new StringBuilder("screen stuck for " + stuck / 1000 + " s, doing:\n");
                    for (StackTraceElement el : Looper.getMainLooper().getThread().getStackTrace()) {
                        sb.append("  at ").append(el).append('\n');
                        if (sb.length() > 2500) break;
                    }
                    write("FREEZE", sb.toString());
                } else if (stuck < 3000) {
                    reported = false;
                }
            }
        }, "banana-watchdog");
        dog.setDaemon(true);
        dog.start();
    }

    private static String trim(String s, int lines) {
        String[] l = s.split("\n");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(lines, l.length); i++) b.append(l[i]).append('\n');
        return b.toString();
    }

    static synchronized void write(String kind, String text) {
        if (file == null) return;
        try {
            String stamp = new SimpleDateFormat("d MMM HH:mm:ss", Locale.UK).format(new Date());
            String entry = "=== " + kind + "  " + stamp + "  v" + appVersion + " · " + Build.MODEL + " · Android " + Build.VERSION.SDK_INT + "\n"
                    + (text.length() > 4000 ? text.substring(0, 4000) : text) + "\n";
            String old = read();
            String all = old + entry;
            if (all.length() > MAX_BYTES) all = all.substring(all.length() - MAX_BYTES);
            try (FileOutputStream out = new FileOutputStream(file, false)) { out.write(all.getBytes(UTF8)); }
        } catch (Throwable ignored) { }
    }

    static synchronized String read() {
        try {
            if (file == null || !file.exists()) return "";
            // (java.nio.file isn't available on Fire OS 6, so read it the old way)
            try (FileInputStream in = new FileInputStream(file)) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toString("UTF-8");
            }
        } catch (Throwable t) {
            return "";
        }
    }

    static synchronized void clear() {
        if (file != null) file.delete();
    }
}

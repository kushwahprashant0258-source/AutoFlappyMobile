package com.autoflappy.mobile;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.util.Log;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** A short event history kept on the phone, for finding out why something stopped. */
final class Report {
    private static final int MAX_LINES = 40;

    static synchronized void add(Context c, String event) {
        Log.i("AutoFlappy", event);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String[] old = c.getSharedPreferences("report", 0).getString("log", "").split("\n");
        StringBuilder all = new StringBuilder(time + " " + event);
        for (int i = 0; i < old.length && i < MAX_LINES - 1; i++) {
            if (!old[i].isEmpty()) all.append('\n').append(old[i]);
        }
        // commit, not apply: the process may be about to die
        c.getSharedPreferences("report", 0).edit().putString("log", all.toString()).commit();
    }

    static String text(Context c) {
        StringBuilder s = new StringBuilder("Phone: " + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + "\n");
        if (Build.VERSION.SDK_INT >= 30) {
            ActivityManager am = c.getSystemService(ActivityManager.class);
            for (ApplicationExitInfo e : am.getHistoricalProcessExitReasons(null, 0, 3)) {
                s.append("Earlier app exit: reason ").append(e.getReason()).append(' ')
                        .append(e.getDescription()).append('\n');
            }
        }
        return s + "Events (newest first):\n" + c.getSharedPreferences("report", 0).getString("log", "none");
    }
}

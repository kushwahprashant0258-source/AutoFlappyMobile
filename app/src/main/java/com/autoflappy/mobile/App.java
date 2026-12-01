package com.autoflappy.mobile;

import android.app.Application;
import android.util.Log;

/** Records crashes so the next launch can show what went wrong. */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            String trace = Log.getStackTraceString(error);
            Report.add(this, "CRASH: " + trace.substring(0, Math.min(1200, trace.length())).replace('\n', ' '));
            if (system != null) system.uncaughtException(thread, error);
        });
    }
}

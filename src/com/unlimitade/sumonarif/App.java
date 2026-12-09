package com.unlimitade.sumonarif;

import android.app.Application;

/** Installs the uncaught-exception crash diagnostic on startup. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Lang.init(this);
        CrashHandler.install();
    }
}

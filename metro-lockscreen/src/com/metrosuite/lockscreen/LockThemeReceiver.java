package com.metrosuite.lockscreen;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class LockThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_LOCK_THEME_REFRESH = "com.metrosuite.lockscreen.THEME_REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_LOCK_THEME_REFRESH));
    }
}

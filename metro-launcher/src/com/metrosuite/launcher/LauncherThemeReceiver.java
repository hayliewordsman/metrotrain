package com.metrosuite.launcher;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class LauncherThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_LOCAL_REFRESH = "com.metrosuite.launcher.REFRESH_THEME";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_LOCAL_REFRESH));
    }
}

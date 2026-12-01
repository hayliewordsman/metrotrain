package com.metrosuite.clock;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class ClockThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_CLOCK_REFRESH = "com.metrosuite.clock.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_CLOCK_REFRESH));
    }
}

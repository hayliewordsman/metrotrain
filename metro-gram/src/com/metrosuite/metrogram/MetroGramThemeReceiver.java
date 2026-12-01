package com.metrosuite.metrogram;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class MetroGramThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_GRAM_REFRESH = "com.metrosuite.metrogram.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_GRAM_REFRESH));
    }
}

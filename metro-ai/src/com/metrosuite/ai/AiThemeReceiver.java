package com.metrosuite.ai;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class AiThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_AI_REFRESH = "com.metrosuite.ai.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_AI_REFRESH));
    }
}

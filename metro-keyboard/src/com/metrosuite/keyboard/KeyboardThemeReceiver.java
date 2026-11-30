package com.metrosuite.keyboard;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class KeyboardThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_KEYBOARD_THEME_REFRESH = "com.metrosuite.keyboard.THEME_REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_KEYBOARD_THEME_REFRESH));
    }
}

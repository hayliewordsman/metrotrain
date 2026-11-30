package com.metrosuite.calculator;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class CalcThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_CALC_REFRESH = "com.metrosuite.calculator.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_CALC_REFRESH));
    }
}

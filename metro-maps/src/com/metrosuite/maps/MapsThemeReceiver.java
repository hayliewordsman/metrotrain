package com.metrosuite.maps;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class MapsThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_MAPS_REFRESH = "com.metrosuite.maps.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_MAPS_REFRESH));
    }
}

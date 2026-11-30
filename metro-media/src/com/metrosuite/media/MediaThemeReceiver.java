package com.metrosuite.media;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class MediaThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_MEDIA_REFRESH = "com.metrosuite.media.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_MEDIA_REFRESH));
    }
}

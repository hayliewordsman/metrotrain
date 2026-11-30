package com.metrosuite.photos;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class PhotosThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_PHOTOS_REFRESH = "com.metrosuite.photos.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_PHOTOS_REFRESH));
    }
}

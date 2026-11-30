package com.metrosuite.files;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class FilesThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_FILES_REFRESH = "com.metrosuite.files.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_FILES_REFRESH));
    }
}

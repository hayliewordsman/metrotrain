package com.metrosuite.notes;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class NotesThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_NOTES_REFRESH = "com.metrosuite.notes.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_NOTES_REFRESH));
    }
}

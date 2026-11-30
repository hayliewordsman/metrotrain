package com.metrosuite.contacts;

import android.content.Context;
import android.content.Intent;

import com.metrosuite.theme.MetroThemeSyncReceiver;

public class ContactsThemeReceiver extends MetroThemeSyncReceiver {
    public static final String ACTION_CONTACTS_REFRESH = "com.metrosuite.contacts.REFRESH";

    @Override
    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        context.sendBroadcast(new Intent(ACTION_CONTACTS_REFRESH));
    }
}

package com.metrosuite.theme;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Receives cross-app Metro theme updates when sync is enabled.
 */
public class MetroThemeSyncReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !MetroTheme.ACTION_THEME_CHANGED.equals(intent.getAction())) {
            return;
        }
        if (!MetroTheme.isSyncEnabled(context)) {
            return;
        }
        String accent = intent.getStringExtra(MetroTheme.EXTRA_ACCENT);
        boolean dark = intent.getBooleanExtra(MetroTheme.EXTRA_DARK_THEME, true);
        if (accent != null) {
            MetroTheme.saveTheme(context, accent, dark, false);
            onThemeSynced(context, accent, dark);
        }
    }

    protected void onThemeSynced(Context context, String accentKey, boolean darkTheme) {
        // Subclasses may override to refresh live services/views.
    }
}

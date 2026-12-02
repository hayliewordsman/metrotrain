package com.metrosuite.lockscreen;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            if (LockPrefs.isEnabled(context)) {
                context.startService(new Intent(context, LockScreenService.class));
                LockScreenService.launchLockScreen(context);
            }
        } else if ("android.intent.action.MY_PACKAGE_REPLACED".equals(action)) {
            // App updated: the old service was killed, bring the override back without a reboot.
            if (LockPrefs.isEnabled(context)) {
                context.startService(new Intent(context, LockScreenService.class));
            }
        }
    }
}

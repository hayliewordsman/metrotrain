package com.metrosuite.lockscreen;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            if (LockPrefs.isEnabled(context)) {
                context.startService(new Intent(context, LockScreenService.class));
                LockScreenService.launchLockScreen(context);
            }
        }
    }
}

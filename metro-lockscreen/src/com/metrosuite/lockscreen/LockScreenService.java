package com.metrosuite.lockscreen;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.IBinder;
import android.telephony.TelephonyManager;

/**
 * Persistent Android 4.2.2 foreground service that overrides the default lock screen:
 * - Suppresses the standard Slide keyguard via KeyguardManager.KeyguardLock
 * - Listens to ACTION_SCREEN_OFF / ACTION_SCREEN_ON and displays LockScreenActivity
 * - Respects active phone calls so incoming calls are never obstructed
 */
@SuppressWarnings("deprecation")
public class LockScreenService extends Service {

    private static final int NOTIF_ID = 4221;
    private KeyguardManager.KeyguardLock keyguardLock;
    private boolean inCall = false;

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(action)) {
                String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
                inCall = TelephonyManager.EXTRA_STATE_RINGING.equals(state)
                        || TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state);
                return;
            }
            if (!LockPrefs.isEnabled(context) || inCall) return;
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                launchLockScreen(context);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        disableStockKeyguard();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        registerReceiver(screenReceiver, filter);

        startAsForeground();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!LockPrefs.isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        disableStockKeyguard();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(screenReceiver);
        } catch (Throwable ignored) {}
        reenableStockKeyguard();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startAsForeground() {
        Intent settingsIntent = new Intent(this, LockSettingsActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, settingsIntent, 0);
        Notification n = new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Metro Lock Screen active")
                .setContentText("Tap to configure theme, photo, or PIN/password")
                .setContentIntent(pi)
                .setOngoing(true)
                .setPriority(Notification.PRIORITY_MIN)
                .build();
        startForeground(NOTIF_ID, n);
    }

    private void disableStockKeyguard() {
        try {
            if (keyguardLock == null) {
                KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                if (km != null) {
                    keyguardLock = km.newKeyguardLock("MetroLockScreen");
                }
            }
            if (keyguardLock != null) {
                keyguardLock.disableKeyguard();
            }
        } catch (Throwable ignored) {}
    }

    private void reenableStockKeyguard() {
        try {
            if (keyguardLock != null) {
                keyguardLock.reenableKeyguard();
                keyguardLock = null;
            }
        } catch (Throwable ignored) {}
    }

    public static void launchLockScreen(Context ctx) {
        Intent lock = new Intent(ctx, LockScreenActivity.class);
        lock.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        ctx.startActivity(lock);
    }
}

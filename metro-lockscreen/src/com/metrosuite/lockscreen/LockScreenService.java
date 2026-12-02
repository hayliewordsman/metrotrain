package com.metrosuite.lockscreen;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.IBinder;
import android.provider.MediaStore;
import android.telephony.TelephonyManager;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Persistent Android 4.2.2 foreground service that:
 * - Overrides the default Slide keyguard via KeyguardManager.KeyguardLock
 * - Listens to ACTION_SCREEN_OFF / ACTION_SCREEN_ON and displays LockScreenActivity
 * - Captures Now Playing metadata & album art from Metro Media and third-party 4.2.2 music apps
 */
@SuppressWarnings("deprecation")
public class LockScreenService extends Service {

    public static final String ACTION_NOW_PLAYING_UPDATED = "com.metrosuite.lockscreen.NOW_PLAYING_UPDATED";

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
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                MediaRemote.ensureRegistered(context);
                if (LockPrefs.isEnabled(context) && !inCall) {
                    launchLockScreen(context);
                }
                return;
            }
            if ("com.metrosuite.media.STOPPED".equals(action)) {
                if (!MediaRemote.isRemoteClientActive()) {
                    LockPrefs.clearNowPlaying(context);
                    context.sendBroadcast(new Intent(ACTION_NOW_PLAYING_UPDATED));
                }
                return;
            }
            if (isMediaBroadcast(action)) {
                handleMediaMetadata(context, intent);
            }
        }
    };

    private boolean isMediaBroadcast(String action) {
        if (action == null) return false;
        return action.contains("metachanged") || action.contains("playstatechanged")
                || action.contains("metadatachanged") || action.contains("METACHANGED")
                || action.contains("playbackstatechanged");
    }

    private void handleMediaMetadata(Context ctx, Intent intent) {
        // Players with a RemoteControlClient (incl. Metro Music) are tracked precisely by
        // MediaRemote; these legacy broadcasts are only a fallback for players without one.
        if (MediaRemote.isRemoteClientActive()) return;
        String track = intent.getStringExtra("track");
        String artist = intent.getStringExtra("artist");
        String album = intent.getStringExtra("album");
        boolean playing = intent.getBooleanExtra("playing", LockPrefs.isNpPlaying(ctx));
        if (intent.hasExtra("playstate")) {
            playing = intent.getBooleanExtra("playstate", playing);
        }

        String artPath = intent.getStringExtra("art_path");
        String filePath = intent.getStringExtra("file_path");
        if ((artPath == null || artPath.length() == 0) && filePath != null && new File(filePath).exists()) {
            artPath = extractEmbeddedArt(ctx, filePath);
        }
        if ((artPath == null || artPath.length() == 0) && album != null && album.length() > 0) {
            artPath = lookupMediaStoreAlbumArt(ctx, album, artist);
        }

        LockPrefs.saveNowPlaying(ctx, track, artist, album, playing, artPath);
        LockPrefs.setNpSourcePackage(ctx, sourcePackageFor(intent));
        ctx.sendBroadcast(new Intent(ACTION_NOW_PLAYING_UPDATED));
    }

    /** "com.spotify.music.metadatachanged" -> "com.spotify.music" (used to detect force-close). */
    private static String sourcePackageFor(Intent intent) {
        String pkg = intent.getStringExtra("package");
        if (pkg != null && pkg.length() > 0) return pkg;
        String a = intent.getAction();
        if (a == null) return "";
        if (a.startsWith("com.metrosuite.media.")) return "com.metrosuite.media";
        int dot = a.lastIndexOf('.');
        return dot > 0 ? a.substring(0, dot) : "";
    }

    private String extractEmbeddedArt(Context ctx, String audioFilePath) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(audioFilePath);
            byte[] pic = mmr.getEmbeddedPicture();
            if (pic != null && pic.length > 0) {
                File out = new File(ctx.getCacheDir(), "now_playing_art.jpg");
                FileOutputStream fos = new FileOutputStream(out);
                fos.write(pic);
                fos.flush();
                fos.close();
                return out.getAbsolutePath();
            }
        } catch (Throwable ignored) {
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
        return "";
    }

    private String lookupMediaStoreAlbumArt(Context ctx, String album, String artist) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI,
                    new String[] { MediaStore.Audio.Albums.ALBUM_ART },
                    MediaStore.Audio.Albums.ALBUM + "=?",
                    new String[] { album }, null);
            if (c != null && c.moveToFirst()) {
                String art = c.getString(0);
                if (art != null && new File(art).exists()) return art;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return "";
    }

    @Override
    public void onCreate() {
        super.onCreate();
        disableStockKeyguard();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        // Standard Android 4.2.2 music metadata broadcasts
        filter.addAction("com.android.music.metachanged");
        filter.addAction("com.android.music.playstatechanged");
        filter.addAction("com.metrosuite.media.METACHANGED");
        filter.addAction("com.spotify.music.metadatachanged");
        filter.addAction("com.spotify.music.playbackstatechanged");
        filter.addAction("com.htc.music.metachanged");
        filter.addAction("com.sec.android.app.music.metachanged");
        filter.addAction("com.miui.player.metachanged");
        filter.addAction("com.metrosuite.media.STOPPED");
        registerReceiver(screenReceiver, filter);
        MediaRemote.start(this);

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
        try { unregisterReceiver(screenReceiver); } catch (Throwable ignored) {}
        MediaRemote.stop();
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
                .setContentText("Tap to configure theme, photo, album art, or PIN/password")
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
                if (km != null) keyguardLock = km.newKeyguardLock("MetroLockScreen");
            }
            if (keyguardLock != null) keyguardLock.disableKeyguard();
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

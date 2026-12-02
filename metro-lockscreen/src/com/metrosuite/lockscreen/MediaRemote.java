package com.metrosuite.lockscreen;

import android.app.ActivityManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Universal "Now Playing" bridge for the Metro lock screen on Android 4.2.2.
 *
 * <p><b>Metadata:</b> registers as the system's remote control display - the same hidden
 * {@code IRemoteControlDisplay} interface the stock 4.x keyguard uses - so ANY player that
 * publishes a {@code RemoteControlClient} (Metro Music, Google Play Music, Spotify, Poweramp,
 * Pandora, ...) reports its title / artist / album / artwork / play state here. The system tells
 * the display when that player goes away (stops, abandons focus, or its process dies / is
 * force-closed), so the lock screen controls clear themselves instead of sticking around.
 * Transaction codes are read from the framework's own Stub class at runtime, so this follows
 * whatever the ROM's AIDL looks like.</p>
 *
 * <p><b>Controls:</b> media keys go to the current player's media button PendingIntent (exactly
 * like the stock keyguard), else through AudioService's media key routing - i.e. to whatever
 * app currently owns the media buttons, not just Metro Music.</p>
 */
@SuppressWarnings("deprecation")
public final class MediaRemote {

    private static final String TAG = "MetroLockMedia";
    private static final String DESCRIPTOR = "android.media.IRemoteControlDisplay";

    // RemoteControlClient play states
    private static final int PLAYSTATE_STOPPED = 1;
    private static final int PLAYSTATE_PLAYING = 3;
    private static final int PLAYSTATE_ERROR = 9;

    /** Broadcast-sourced info (players without RemoteControlClient) expires after this. */
    private static final long BROADCAST_PAUSED_TTL_MS = 20L * 60L * 1000L;
    private static final long BROADCAST_PLAYING_TTL_MS = 3L * 60L * 60L * 1000L;

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static Context sApp;
    private static DisplayBinder sBinder;
    private static Object sDisplayProxy;
    private static boolean sRegistered = false;
    private static final Map<Integer, String> sCodes = new HashMap<Integer, String>();

    // Current remote-control-client state (main thread only)
    private static int sClientGeneration = -1;
    private static PendingIntent sClientIntent;
    private static boolean sRccActive = false;
    private static int sPlayState = 0;
    private static String sRccPackage;

    private MediaRemote() {}

    // ------------------------------------------------------------------ public API

    /** Starts listening (idempotent). Call from the always-running LockScreenService. */
    public static synchronized void start(Context ctx) {
        sApp = ctx.getApplicationContext();
        register();
        expireStale(sApp);
    }

    /** Re-registers in case another display (e.g. the stock keyguard) took over. */
    public static synchronized void ensureRegistered(Context ctx) {
        sApp = ctx.getApplicationContext();
        sRegistered = false;
        register();
        expireStale(sApp);
    }

    public static synchronized void stop() {
        if (sDisplayProxy == null || sApp == null) return;
        try {
            AudioManager am = (AudioManager) sApp.getSystemService(Context.AUDIO_SERVICE);
            for (Method m : AudioManager.class.getMethods()) {
                if ("unregisterRemoteControlDisplay".equals(m.getName()) && m.getParameterTypes().length == 1) {
                    m.invoke(am, sDisplayProxy);
                }
            }
        } catch (Throwable ignored) {}
        sRegistered = false;
    }

    /** True if a RemoteControlClient player is currently attached to our display. */
    public static boolean isRemoteClientActive() {
        return sRccActive;
    }

    /**
     * Sends a media key (KEYCODE_MEDIA_PLAY_PAUSE / NEXT / PREVIOUS) to the app that currently
     * owns the media buttons.
     */
    public static void sendMediaKey(Context ctx, int keyCode) {
        long now = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
        KeyEvent up = new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0);

        // 1. The current player's own media button PendingIntent (what the stock keyguard does).
        if (sRccActive && sClientIntent != null) {
            try {
                sClientIntent.send(ctx, 0, new Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, down));
                sClientIntent.send(ctx, 0, new Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, up));
                return;
            } catch (Throwable t) {
                Log.w(TAG, "client intent send failed: " + t);
            }
        }
        // 2. AudioService media key routing (same path as a headset / hardware key).
        if (dispatchViaAudioService(ctx, down) && dispatchViaAudioService(ctx, up)) return;

        // 3. Last resort: broadcast to media button receivers + legacy Metro control.
        Intent di = new Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, down);
        ctx.sendOrderedBroadcast(di, null);
        Intent ui = new Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, up);
        ctx.sendOrderedBroadcast(ui, null);
    }

    /**
     * Drops Now Playing info from broadcast-only players that has gone stale or whose app is no
     * longer running (e.g. force-closed). RemoteControlClient players are cleared by the system.
     */
    public static void expireStale(Context ctx) {
        if (sRccActive) return;
        String track = LockPrefs.getNpTrack(ctx);
        if (track.length() == 0 && LockPrefs.getNpArtist(ctx).length() == 0) return;
        boolean playing = LockPrefs.isNpPlaying(ctx);
        long age = System.currentTimeMillis() - LockPrefs.getNpUpdatedAt(ctx);
        boolean musicActive = false;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            musicActive = am != null && am.isMusicActive();
        } catch (Throwable ignored) {}
        String pkg = LockPrefs.getNpSourcePackage(ctx);
        boolean sourceGone = pkg.length() > 0 && !isPackageRunning(ctx, pkg);
        boolean expired = (playing && !musicActive && age > 2L * 60L * 1000L)
                || (!playing && age > BROADCAST_PAUSED_TTL_MS)
                || age > BROADCAST_PLAYING_TTL_MS
                || LockPrefs.getNpUpdatedAt(ctx) == 0L;
        if (sourceGone || (expired && !musicActive)) {
            LockPrefs.clearNowPlaying(ctx);
            notifyUi(ctx);
        }
    }

    // ------------------------------------------------------------------ registration

    private static void register() {
        if (sRegistered || sApp == null) return;
        try {
            if (sBinder == null) {
                readTransactionCodes();
                sBinder = new DisplayBinder();
                Class<?> stub = Class.forName("android.media.IRemoteControlDisplay$Stub");
                Method asInterface = stub.getMethod("asInterface", IBinder.class);
                sDisplayProxy = asInterface.invoke(null, sBinder);
            }
            AudioManager am = (AudioManager) sApp.getSystemService(Context.AUDIO_SERVICE);
            Class<?> rcdClass = Class.forName("android.media.IRemoteControlDisplay");
            boolean ok = false;
            for (Method m : AudioManager.class.getMethods()) {
                if (!"registerRemoteControlDisplay".equals(m.getName())) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 1 && p[0] == rcdClass) {
                    m.invoke(am, sDisplayProxy);
                    ok = true;
                } else if (p.length == 3 && p[0] == rcdClass) {
                    Object r = m.invoke(am, sDisplayProxy, 512, 512);
                    ok = !(r instanceof Boolean) || (Boolean) r;
                }
                if (ok) break;
            }
            for (Method m : AudioManager.class.getMethods()) {
                if ("remoteControlDisplayUsesBitmapSize".equals(m.getName()) && m.getParameterTypes().length == 3) {
                    m.invoke(am, sDisplayProxy, 512, 512);
                }
            }
            sRegistered = ok;
            Log.i(TAG, "remote control display registered=" + ok + " codes=" + sCodes);
        } catch (Throwable t) {
            Log.w(TAG, "remote control display unavailable: " + t);
        }
    }

    private static void readTransactionCodes() {
        sCodes.clear();
        try {
            Class<?> stub = Class.forName("android.media.IRemoteControlDisplay$Stub");
            for (Field f : stub.getDeclaredFields()) {
                if (f.getName().startsWith("TRANSACTION_") && f.getType() == int.class) {
                    f.setAccessible(true);
                    sCodes.put(f.getInt(null), f.getName().substring("TRANSACTION_".length()));
                }
            }
        } catch (Throwable ignored) {}
        if (sCodes.isEmpty()) {
            // Android 4.0 - 4.2 declaration order as a fallback.
            String[] names = { "setCurrentClientId", "setPlaybackState", "setTransportControlFlags",
                    "setMetadata", "setArtwork", "setAllMetadata" };
            for (int i = 0; i < names.length; i++) sCodes.put(IBinder.FIRST_CALL_TRANSACTION + i, names[i]);
        }
    }

    private static boolean dispatchViaAudioService(Context ctx, KeyEvent ev) {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder b = (IBinder) sm.getMethod("getService", String.class).invoke(null, Context.AUDIO_SERVICE);
            Class<?> stub = Class.forName("android.media.IAudioService$Stub");
            Object svc = stub.getMethod("asInterface", IBinder.class).invoke(null, b);
            svc.getClass().getMethod("dispatchMediaKeyEvent", KeyEvent.class).invoke(svc, ev);
            return true;
        } catch (Throwable t) {
            try {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                AudioManager.class.getMethod("dispatchMediaKeyEvent", KeyEvent.class).invoke(am, ev);
                return true;
            } catch (Throwable t2) {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------ display callbacks

    /** Our IRemoteControlDisplay implementation, parsed straight from the binder parcel. */
    private static final class DisplayBinder extends Binder {
        DisplayBinder() {
            attachInterface(null, DESCRIPTOR);
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) {
                if (reply != null) reply.writeString(DESCRIPTOR);
                return true;
            }
            final String name = sCodes.get(code);
            if (name == null) return true;
            try {
                data.enforceInterface(DESCRIPTOR);
                final int gen = data.readInt();
                if ("setCurrentClientId".equals(name)) {
                    final PendingIntent pi = data.readInt() != 0 ? PendingIntent.CREATOR.createFromParcel(data) : null;
                    final boolean clearing = data.readInt() != 0;
                    post(new Runnable() { @Override public void run() { onClientId(gen, pi, clearing); } });
                } else if ("setPlaybackState".equals(name)) {
                    final int state = data.readInt();
                    post(new Runnable() { @Override public void run() { onPlaybackState(gen, state); } });
                } else if ("setMetadata".equals(name)) {
                    final Bundle md = data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null;
                    post(new Runnable() { @Override public void run() { onMetadata(gen, md, null, false); } });
                } else if ("setArtwork".equals(name)) {
                    final Bitmap art = data.readInt() != 0 ? Bitmap.CREATOR.createFromParcel(data) : null;
                    post(new Runnable() { @Override public void run() { onMetadata(gen, null, art, true); } });
                } else if ("setAllMetadata".equals(name)) {
                    final Bundle md = data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null;
                    final Bitmap art = data.readInt() != 0 ? Bitmap.CREATOR.createFromParcel(data) : null;
                    post(new Runnable() { @Override public void run() { onMetadata(gen, md, art, true); } });
                }
            } catch (Throwable t) {
                Log.w(TAG, "bad " + name + " transaction: " + t);
            }
            return true;
        }

        private void post(Runnable r) {
            sMain.post(r);
        }
    }

    private static void onClientId(int gen, PendingIntent pi, boolean clearing) {
        Context ctx = sApp;
        if (ctx == null) return;
        sClientGeneration = gen;
        if (clearing || pi == null) {
            // The player went away (stopped, lost focus for good, or its process died).
            boolean wasActive = sRccActive;
            sRccActive = false;
            sClientIntent = null;
            sPlayState = 0;
            // Only drop info that came from a RemoteControlClient player. Re-registering the
            // display also produces a "clear", which must not wipe broadcast-only players.
            if (wasActive && sRccPackage != null
                    && sRccPackage.equals(LockPrefs.getNpSourcePackage(ctx))) {
                LockPrefs.clearNowPlaying(ctx);
                notifyUi(ctx);
            }
            sRccPackage = null;
            return;
        }
        sClientIntent = pi;
        String pkg = null;
        try { pkg = pi.getTargetPackage(); } catch (Throwable ignored) {}
        if (sRccActive && pkg != null && !pkg.equals(LockPrefs.getNpSourcePackage(ctx))) {
            // A different player took over: drop the previous player's track.
            LockPrefs.clearNowPlaying(ctx);
        }
        sRccActive = true;
        sRccPackage = pkg;
        LockPrefs.setNpSourcePackage(ctx, pkg);
    }

    private static void onPlaybackState(int gen, int state) {
        Context ctx = sApp;
        if (ctx == null || gen != sClientGeneration) return;
        sPlayState = state;
        if (state == PLAYSTATE_STOPPED || state == PLAYSTATE_ERROR) {
            LockPrefs.clearNowPlaying(ctx);
            if (sClientIntent != null) {
                try { LockPrefs.setNpSourcePackage(ctx, sClientIntent.getTargetPackage()); } catch (Throwable ignored) {}
            }
        } else if (LockPrefs.getNpTrack(ctx).length() > 0 || LockPrefs.getNpArtist(ctx).length() > 0) {
            LockPrefs.saveNowPlaying(ctx, null, null, null, state == PLAYSTATE_PLAYING, null);
        }
        notifyUi(ctx);
    }

    private static void onMetadata(int gen, Bundle md, Bitmap art, boolean artUpdate) {
        Context ctx = sApp;
        if (ctx == null || gen != sClientGeneration) return;
        if (sPlayState == PLAYSTATE_STOPPED || sPlayState == PLAYSTATE_ERROR) return;
        String track = null, artist = null, album = null;
        if (md != null) {
            // RemoteControlClient keys are MediaMetadataRetriever METADATA_KEY_* ints as strings.
            track = md.getString("7");          // METADATA_KEY_TITLE
            artist = md.getString("2");         // METADATA_KEY_ARTIST
            if (artist == null || artist.length() == 0) artist = md.getString("13"); // ALBUMARTIST
            if (artist == null || artist.length() == 0) artist = md.getString("3");  // AUTHOR
            album = md.getString("1");          // METADATA_KEY_ALBUM
            if (track == null) track = "";
            if (artist == null) artist = "";
            if (album == null) album = "";
        }
        String artPath = null;
        if (artUpdate) artPath = art != null ? saveArt(ctx, art) : "";
        boolean playing = sPlayState == PLAYSTATE_PLAYING || (sPlayState == 0 && LockPrefs.isNpPlaying(ctx));
        LockPrefs.saveNowPlaying(ctx, track, artist, album, playing, artPath);
        notifyUi(ctx);
    }

    private static String saveArt(Context ctx, Bitmap art) {
        try {
            File out = new File(ctx.getCacheDir(), "now_playing_rcc_art.png");
            FileOutputStream fos = new FileOutputStream(out);
            art.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.close();
            return out.getAbsolutePath();
        } catch (Throwable t) {
            return "";
        }
    }

    static boolean isPackageRunning(Context ctx, String pkg) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) return true;
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                if (p.pkgList != null) {
                    for (String s : p.pkgList) if (pkg.equals(s)) return true;
                }
                if (p.processName != null && (p.processName.equals(pkg) || p.processName.startsWith(pkg + ":"))) return true;
            }
            return false;
        } catch (Throwable t) {
            return true;
        }
    }

    private static void notifyUi(Context ctx) {
        ctx.sendBroadcast(new Intent(LockScreenService.ACTION_NOW_PLAYING_UPDATED).setPackage(ctx.getPackageName()));
    }
}

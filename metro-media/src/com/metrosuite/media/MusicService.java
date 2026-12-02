package com.metrosuite.media;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.RemoteControlClient;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Background music playback for Metro Music (Android 4.2.2 / API 17).
 *
 * Plays a queue with shuffle / repeat, holds audio focus, pauses when headphones are unplugged,
 * shows a notification with controls and registers a {@link RemoteControlClient} + media button
 * receiver. The RemoteControlClient is what lets the stock and Metro lock screens show the track
 * and control playback through the system's normal media-key routing - and because the system
 * watches the client's process, the lock screen controls are cleared automatically when this
 * app stops playing or is force-closed.
 */
@SuppressWarnings("deprecation")
public class MusicService extends Service implements AudioManager.OnAudioFocusChangeListener {

    public static final String ACTION_TOGGLE = "com.metrosuite.media.music.TOGGLE";
    public static final String ACTION_PLAY = "com.metrosuite.media.music.PLAY";
    public static final String ACTION_PAUSE = "com.metrosuite.media.music.PAUSE";
    public static final String ACTION_NEXT = "com.metrosuite.media.music.NEXT";
    public static final String ACTION_PREV = "com.metrosuite.media.music.PREV";
    public static final String ACTION_STOP = "com.metrosuite.media.music.STOP";
    public static final String ACTION_START_QUEUE = "com.metrosuite.media.music.START_QUEUE";

    public static final int REPEAT_OFF = 0;
    public static final int REPEAT_ALL = 1;
    public static final int REPEAT_ONE = 2;

    private static final int NOTIF_ID = 7317;
    private static final String PREFS = "metro_music_state";

    /** UI listener; callbacks always arrive on the main thread. */
    public interface Listener {
        void onMusicStateChanged();
    }

    // ---- Static, in-process state shared with the activities ----
    private static MusicService sInstance;
    private static final List<Listener> sListeners = new CopyOnWriteArrayList<Listener>();
    private static List<MusicLibrary.Song> sPendingQueue;
    private static int sPendingIndex;
    private static boolean sPendingShuffle;

    public static MusicService get() { return sInstance; }

    public static void addListener(Listener l) { if (!sListeners.contains(l)) sListeners.add(l); }
    public static void removeListener(Listener l) { sListeners.remove(l); }

    /** Starts playing songs from index (shuffle == true shuffles the whole list). */
    public static void playQueue(Context ctx, List<MusicLibrary.Song> songs, int index, boolean shuffle) {
        if (songs == null || songs.isEmpty()) return;
        sPendingQueue = new ArrayList<MusicLibrary.Song>(songs);
        sPendingIndex = Math.max(0, Math.min(index, songs.size() - 1));
        sPendingShuffle = shuffle;
        ctx.startService(new Intent(ctx, MusicService.class).setAction(ACTION_START_QUEUE));
    }

    public static void command(Context ctx, String action) {
        ctx.startService(new Intent(ctx, MusicService.class).setAction(action));
    }

    // ---- Instance state ----
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private boolean prepared = false;
    private boolean playWhenPrepared = false;
    private final List<MusicLibrary.Song> queue = new ArrayList<MusicLibrary.Song>();
    /** order[i] = index into queue for playback position i. */
    private final List<Integer> order = new ArrayList<Integer>();
    private int pos = -1;
    private boolean shuffle = false;
    private int repeatMode = REPEAT_OFF;
    private boolean pausedByFocusLoss = false;
    private int consecutiveErrors = 0;

    private AudioManager audioManager;
    private ComponentName mediaButtonComponent;
    private RemoteControlClient remoteControl;
    private Bitmap currentArt;
    private long currentArtSongId = -1;

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) pause();
        }
    };

    private final Runnable idleStop = new Runnable() {
        @Override
        public void run() {
            if (!isPlaying()) stopSelf();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        mediaButtonComponent = new ComponentName(this, MediaButtonReceiver.class);
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        shuffle = sp.getBoolean("shuffle", false);
        repeatMode = sp.getInt("repeat", REPEAT_OFF);
        registerReceiver(noisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_START_QUEUE.equals(action) && sPendingQueue != null) {
            startQueue(sPendingQueue, sPendingIndex, sPendingShuffle);
            sPendingQueue = null;
        } else if (ACTION_TOGGLE.equals(action)) {
            toggle();
        } else if (ACTION_PLAY.equals(action)) {
            play();
        } else if (ACTION_PAUSE.equals(action)) {
            pause();
        } else if (ACTION_NEXT.equals(action)) {
            next(true);
        } else if (ACTION_PREV.equals(action)) {
            previous();
        } else if (ACTION_STOP.equals(action)) {
            stopPlayback();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (queue.isEmpty()) {
            // Started by a media button with nothing loaded: nothing to do.
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if (!isPlaying()) stopSelf();
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(idleStop);
        stopPlayback();
        try { unregisterReceiver(noisyReceiver); } catch (Throwable ignored) {}
        if (sInstance == this) sInstance = null;
        notifyListeners();
        super.onDestroy();
    }

    // ---- Public API used by the UI ----

    public MusicLibrary.Song getCurrentSong() {
        if (pos < 0 || pos >= order.size()) return null;
        int qi = order.get(pos);
        return qi >= 0 && qi < queue.size() ? queue.get(qi) : null;
    }

    /** Songs in playback order (what plays next). */
    public List<MusicLibrary.Song> getPlaybackOrder() {
        List<MusicLibrary.Song> out = new ArrayList<MusicLibrary.Song>(order.size());
        for (Integer i : order) out.add(queue.get(i));
        return out;
    }

    public int getPlaybackPosition() { return pos; }

    public boolean isPlaying() {
        try {
            return player != null && prepared && player.isPlaying();
        } catch (Throwable t) {
            return false;
        }
    }

    /** True while a track is loaded (playing or paused). */
    public boolean hasTrack() { return getCurrentSong() != null; }

    public long getPositionMs() {
        try {
            return (player != null && prepared) ? player.getCurrentPosition() : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    public long getDurationMs() {
        try {
            if (player != null && prepared) return player.getDuration();
        } catch (Throwable ignored) {}
        MusicLibrary.Song s = getCurrentSong();
        return s != null ? s.durationMs : 0L;
    }

    public boolean isShuffle() { return shuffle; }
    public int getRepeatMode() { return repeatMode; }
    public Bitmap getCurrentArt() { return currentArt; }

    public void seekTo(long ms) {
        try {
            if (player != null && prepared) player.seekTo((int) ms);
        } catch (Throwable ignored) {}
        updateRemoteState();
        notifyListeners();
    }

    public void setShuffle(boolean on) {
        if (shuffle == on) return;
        shuffle = on;
        int currentQi = (pos >= 0 && pos < order.size()) ? order.get(pos) : 0;
        rebuildOrder(currentQi);
        savePrefs();
        notifyListeners();
    }

    public void cycleRepeat() {
        repeatMode = (repeatMode + 1) % 3;
        savePrefs();
        notifyListeners();
    }

    /** Jump to a position in the playback order (queue list taps). */
    public void playAtOrderPosition(int p) {
        if (p < 0 || p >= order.size()) return;
        pos = p;
        loadCurrent(true);
    }

    /** Inserts a song right after the current one ("play next"). */
    public void playNext(MusicLibrary.Song song) {
        if (order.isEmpty()) {
            startQueue(java.util.Collections.singletonList(song), 0, false);
            return;
        }
        queue.add(song);
        order.add(Math.min(pos + 1, order.size()), queue.size() - 1);
        notifyListeners();
    }

    /** Appends songs to the end of the now playing list. */
    public void enqueue(List<MusicLibrary.Song> songs) {
        if (order.isEmpty()) {
            startQueue(songs, 0, false);
            return;
        }
        for (MusicLibrary.Song s : songs) {
            queue.add(s);
            order.add(queue.size() - 1);
        }
        notifyListeners();
    }

    public void toggle() {
        if (isPlaying()) pause(); else play();
    }

    public void play() {
        if (getCurrentSong() == null) return;
        if (!requestFocus()) return;
        pausedByFocusLoss = false;
        if (player == null || !prepared) {
            if (player == null) loadCurrent(true); else playWhenPrepared = true;
            return;
        }
        try { player.start(); } catch (Throwable ignored) {}
        main.removeCallbacks(idleStop);
        onPlaybackStateChanged();
    }

    public void pause() {
        playWhenPrepared = false;
        try {
            if (player != null && prepared && player.isPlaying()) player.pause();
        } catch (Throwable ignored) {}
        onPlaybackStateChanged();
        // Release the service (and the lock screen controls) if left paused for a long time.
        main.removeCallbacks(idleStop);
        main.postDelayed(idleStop, 30L * 60L * 1000L);
    }

    public void next(boolean userAction) {
        if (order.isEmpty()) return;
        if (pos + 1 < order.size()) {
            pos++;
        } else if (repeatMode == REPEAT_ALL || userAction) {
            if (shuffle && !userAction) rebuildOrder(-1);
            pos = 0;
        } else {
            // End of queue: stop at the start of the list.
            pos = 0;
            loadCurrent(false);
            return;
        }
        loadCurrent(true);
    }

    public void previous() {
        if (order.isEmpty()) return;
        if (getPositionMs() > 3000) {
            seekTo(0);
            return;
        }
        pos = pos - 1 >= 0 ? pos - 1 : (repeatMode == REPEAT_ALL ? order.size() - 1 : 0);
        loadCurrent(true);
    }

    // ---- Internals ----

    private void startQueue(List<MusicLibrary.Song> songs, int index, boolean shuffleAll) {
        queue.clear();
        queue.addAll(songs);
        if (shuffleAll) shuffle = true;
        rebuildOrder(shuffleAll ? -1 : index);
        savePrefs();
        loadCurrent(true);
    }

    /** Rebuilds playback order; keeps queue index firstQi at the front (or random if -1). */
    private void rebuildOrder(int firstQi) {
        order.clear();
        for (int i = 0; i < queue.size(); i++) order.add(i);
        if (shuffle) {
            Collections.shuffle(order, new Random(SystemClock.uptimeMillis()));
            if (firstQi >= 0) {
                order.remove(Integer.valueOf(firstQi));
                order.add(0, firstQi);
            }
            pos = 0;
        } else {
            pos = Math.max(0, firstQi);
        }
    }

    private void loadCurrent(final boolean autoPlay) {
        final MusicLibrary.Song song = getCurrentSong();
        if (song == null) return;
        releasePlayer();
        prepared = false;
        playWhenPrepared = autoPlay;
        if (autoPlay && !requestFocus()) playWhenPrepared = false;
        try {
            player = new MediaPlayer();
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            player.setDataSource(song.path);
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    if (mp != player) return;
                    prepared = true;
                    consecutiveErrors = 0;
                    if (playWhenPrepared) {
                        try { mp.start(); } catch (Throwable ignored) {}
                        main.removeCallbacks(idleStop);
                    }
                    onPlaybackStateChanged();
                }
            });
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    if (mp != player) return;
                    if (repeatMode == REPEAT_ONE) {
                        loadCurrent(true);
                    } else if (pos + 1 >= order.size() && repeatMode == REPEAT_OFF) {
                        pos = 0;
                        loadCurrent(false);
                    } else {
                        next(false);
                    }
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    if (mp != player) return true;
                    skipBrokenTrack();
                    return true;
                }
            });
            player.prepareAsync();
        } catch (Throwable t) {
            skipBrokenTrack();
            return;
        }
        updateMetadata(song);
        onPlaybackStateChanged();
    }

    private void skipBrokenTrack() {
        releasePlayer();
        consecutiveErrors++;
        if (consecutiveErrors >= Math.min(5, Math.max(1, queue.size()))) {
            consecutiveErrors = 0;
            onPlaybackStateChanged();
            return;
        }
        main.post(new Runnable() {
            @Override public void run() { next(true); }
        });
    }

    private void releasePlayer() {
        if (player != null) {
            MediaPlayer p = player;
            player = null;
            prepared = false;
            try { p.reset(); } catch (Throwable ignored) {}
            try { p.release(); } catch (Throwable ignored) {}
        }
    }

    private void stopPlayback() {
        releasePlayer();
        broadcastLegacy(getCurrentSong(), false);
        stopForeground(true);
        unregisterRemote();
        if (audioManager != null) {
            try { audioManager.abandonAudioFocus(this); } catch (Throwable ignored) {}
        }
        queue.clear();
        order.clear();
        pos = -1;
        sendBroadcast(new Intent("com.metrosuite.media.STOPPED"));
    }

    private boolean requestFocus() {
        if (audioManager == null) return true;
        int r = audioManager.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        if (r != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false;
        registerRemote();
        return true;
    }

    @Override
    public void onAudioFocusChange(int focusChange) {
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_LOSS:
                pausedByFocusLoss = false;
                pause();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (isPlaying()) {
                    pause();
                    pausedByFocusLoss = true;
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                try { if (player != null) player.setVolume(0.2f, 0.2f); } catch (Throwable ignored) {}
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                try { if (player != null) player.setVolume(1f, 1f); } catch (Throwable ignored) {}
                if (pausedByFocusLoss) {
                    pausedByFocusLoss = false;
                    play();
                }
                break;
        }
    }

    // ---- Remote control client (lock screens, Bluetooth AVRCP, headsets) ----

    private void registerRemote() {
        if (audioManager == null) return;
        try {
            audioManager.registerMediaButtonEventReceiver(mediaButtonComponent);
            if (remoteControl == null) {
                Intent mb = new Intent(Intent.ACTION_MEDIA_BUTTON);
                mb.setComponent(mediaButtonComponent);
                PendingIntent pi = PendingIntent.getBroadcast(this, 0, mb, 0);
                remoteControl = new RemoteControlClient(pi);
                remoteControl.setTransportControlFlags(
                        RemoteControlClient.FLAG_KEY_MEDIA_PREVIOUS
                        | RemoteControlClient.FLAG_KEY_MEDIA_NEXT
                        | RemoteControlClient.FLAG_KEY_MEDIA_PLAY
                        | RemoteControlClient.FLAG_KEY_MEDIA_PAUSE
                        | RemoteControlClient.FLAG_KEY_MEDIA_PLAY_PAUSE
                        | RemoteControlClient.FLAG_KEY_MEDIA_STOP);
                audioManager.registerRemoteControlClient(remoteControl);
                MusicLibrary.Song s = getCurrentSong();
                if (s != null) updateMetadata(s);
            }
        } catch (Throwable ignored) {}
    }

    private void unregisterRemote() {
        if (audioManager == null) return;
        try {
            if (remoteControl != null) {
                remoteControl.setPlaybackState(RemoteControlClient.PLAYSTATE_STOPPED);
                audioManager.unregisterRemoteControlClient(remoteControl);
            }
            audioManager.unregisterMediaButtonEventReceiver(mediaButtonComponent);
        } catch (Throwable ignored) {}
        remoteControl = null;
    }

    private void updateMetadata(final MusicLibrary.Song song) {
        if (song.id != currentArtSongId) {
            currentArtSongId = song.id;
            currentArt = null;
            // Decode art off the main thread, then push it to RCC / notification / UI.
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final Bitmap art = MusicLibrary.loadArt(MusicService.this, song.albumId, song.path, 512);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (currentArtSongId != song.id) return;
                            currentArt = art;
                            pushRemoteMetadata(song);
                            updateNotification();
                            notifyListeners();
                        }
                    });
                }
            }, "metro-music-art").start();
        }
        pushRemoteMetadata(song);
    }

    private void pushRemoteMetadata(MusicLibrary.Song song) {
        if (remoteControl == null) return;
        try {
            RemoteControlClient.MetadataEditor ed = remoteControl.editMetadata(true);
            ed.putString(MediaMetadataRetriever.METADATA_KEY_TITLE, song.title);
            ed.putString(MediaMetadataRetriever.METADATA_KEY_ARTIST, song.artist);
            ed.putString(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST, song.artist);
            ed.putString(MediaMetadataRetriever.METADATA_KEY_ALBUM, song.album);
            ed.putLong(MediaMetadataRetriever.METADATA_KEY_DURATION, song.durationMs);
            if (currentArt != null) {
                ed.putBitmap(RemoteControlClient.MetadataEditor.BITMAP_KEY_ARTWORK,
                        currentArt.copy(currentArt.getConfig() != null ? currentArt.getConfig() : Bitmap.Config.ARGB_8888, false));
            }
            ed.apply();
        } catch (Throwable ignored) {}
    }

    private void updateRemoteState() {
        if (remoteControl == null) return;
        try {
            int state;
            if (isPlaying()) state = RemoteControlClient.PLAYSTATE_PLAYING;
            else if (player != null && !prepared && playWhenPrepared) state = RemoteControlClient.PLAYSTATE_BUFFERING;
            else if (hasTrack()) state = RemoteControlClient.PLAYSTATE_PAUSED;
            else state = RemoteControlClient.PLAYSTATE_STOPPED;
            remoteControl.setPlaybackState(state);
        } catch (Throwable ignored) {}
    }

    private void onPlaybackStateChanged() {
        updateRemoteState();
        updateNotification();
        broadcastLegacy(getCurrentSong(), isPlaying() || playWhenPrepared);
        notifyListeners();
    }

    /** Standard com.android.music broadcasts (scrobblers, widgets, older lock screens). */
    private void broadcastLegacy(MusicLibrary.Song s, boolean playing) {
        if (s == null) return;
        String[] actions = new String[] {
            "com.android.music.metachanged",
            "com.android.music.playstatechanged",
            "com.metrosuite.media.METACHANGED"
        };
        for (String act : actions) {
            Intent i = new Intent(act);
            i.putExtra("id", s.id);
            i.putExtra("track", s.title);
            i.putExtra("artist", s.artist);
            i.putExtra("album", s.album);
            i.putExtra("playing", playing);
            i.putExtra("duration", s.durationMs);
            i.putExtra("position", getPositionMs());
            i.putExtra("file_path", s.path);
            i.putExtra("package", getPackageName());
            sendBroadcast(i);
        }
    }

    private void updateNotification() {
        MusicLibrary.Song s = getCurrentSong();
        if (s == null) {
            stopForeground(true);
            return;
        }
        boolean playing = isPlaying() || playWhenPrepared;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, NowPlayingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 0);
        Notification.Builder b = new Notification.Builder(this)
                .setSmallIcon(playing ? android.R.drawable.ic_media_play : android.R.drawable.ic_media_pause)
                .setContentTitle(s.title)
                .setContentText(s.artist + " • " + s.album)
                .setContentIntent(open)
                .setOngoing(playing)
                .setPriority(Notification.PRIORITY_DEFAULT)
                .setDeleteIntent(servicePending(ACTION_STOP, 5))
                .addAction(android.R.drawable.ic_media_previous, "", servicePending(ACTION_PREV, 1))
                .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, "",
                        servicePending(ACTION_TOGGLE, 2))
                .addAction(android.R.drawable.ic_media_next, "", servicePending(ACTION_NEXT, 3));
        if (currentArt != null) {
            int sz = getResources().getDimensionPixelSize(android.R.dimen.notification_large_icon_height);
            try { b.setLargeIcon(Bitmap.createScaledBitmap(currentArt, sz, sz, true)); } catch (Throwable ignored) {}
        }
        Notification n = b.build();
        if (playing) {
            startForeground(NOTIF_ID, n);
        } else {
            // Paused: drop foreground so the notification can be swiped away (which stops music).
            stopForeground(false);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTIF_ID, n);
        }
    }

    private PendingIntent servicePending(String action, int req) {
        return PendingIntent.getService(this, req, new Intent(this, MusicService.class).setAction(action), 0);
    }

    private void savePrefs() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean("shuffle", shuffle).putInt("repeat", repeatMode).apply();
    }

    private void notifyListeners() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(new Runnable() { @Override public void run() { notifyListeners(); } });
            return;
        }
        for (Listener l : sListeners) {
            try { l.onMusicStateChanged(); } catch (Throwable ignored) {}
        }
    }
}

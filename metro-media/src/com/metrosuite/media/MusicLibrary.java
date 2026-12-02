package com.metrosuite.media;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * MediaStore-backed music collection for Android 4.2.2 (API 17): songs, albums, artists,
 * genres and playlists (create / rename / delete / add / remove), plus async album art.
 */
public final class MusicLibrary {

    public static final class Song {
        public final long id;
        public final String title, artist, album, path;
        public final long albumId, artistId, durationMs;
        public final int track;

        Song(long id, String title, String artist, String album, String path,
                long albumId, long artistId, long durationMs, int track) {
            this.id = id;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.path = path;
            this.albumId = albumId;
            this.artistId = artistId;
            this.durationMs = durationMs;
            this.track = track;
        }
    }

    public static final class Album {
        public final long id;
        public final String name, artist;
        public final int songCount;
        Album(long id, String name, String artist, int songCount) {
            this.id = id; this.name = name; this.artist = artist; this.songCount = songCount;
        }
    }

    public static final class Artist {
        public final long id;
        public final String name;
        public final int albumCount, songCount;
        Artist(long id, String name, int albumCount, int songCount) {
            this.id = id; this.name = name; this.albumCount = albumCount; this.songCount = songCount;
        }
    }

    /** A genre or a playlist: a named, id'd collection of songs. */
    public static final class Group {
        public final long id;
        public final String name;
        public int songCount;
        Group(long id, String name, int songCount) {
            this.id = id; this.name = name; this.songCount = songCount;
        }
    }

    private static final String UNKNOWN = "<unknown>";

    private MusicLibrary() {}

    static String clean(String s, String fallback) {
        if (s == null || s.trim().length() == 0 || UNKNOWN.equals(s)) return fallback;
        return s;
    }

    private static final String[] SONG_PROJ = new String[] {
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.ARTIST_ID,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.TRACK
    };

    private static Song songFrom(Cursor c, int idCol) {
        String path = c.getString(4);
        String title = clean(c.getString(1), path != null ? new java.io.File(path).getName() : "Unknown");
        return new Song(c.getLong(idCol), title,
                clean(c.getString(2), "Unknown Artist"),
                clean(c.getString(3), "Unknown Album"),
                path, c.getLong(5), c.getLong(6), c.getLong(7), c.getInt(8) % 1000);
    }

    private static List<Song> querySongs(Context ctx, Uri uri, String[] proj, String sel, String[] args,
            String order, int idCol) {
        List<Song> out = new ArrayList<Song>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, proj, sel, args, order);
            if (c != null) {
                while (c.moveToNext()) {
                    if (c.getString(4) == null) continue;
                    out.add(songFrom(c, idCol));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    private static final String MUSIC_ONLY = MediaStore.Audio.Media.IS_MUSIC + "!=0";

    public static List<Song> loadSongs(Context ctx) {
        return querySongs(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, SONG_PROJ, MUSIC_ONLY, null,
                MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC", 0);
    }

    public static List<Song> songsForAlbum(Context ctx, long albumId) {
        return querySongs(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, SONG_PROJ,
                MUSIC_ONLY + " AND " + MediaStore.Audio.Media.ALBUM_ID + "=?",
                new String[] { String.valueOf(albumId) },
                MediaStore.Audio.Media.TRACK + " ASC, " + MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC", 0);
    }

    public static List<Song> songsForArtist(Context ctx, long artistId) {
        return querySongs(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, SONG_PROJ,
                MUSIC_ONLY + " AND " + MediaStore.Audio.Media.ARTIST_ID + "=?",
                new String[] { String.valueOf(artistId) },
                MediaStore.Audio.Media.ALBUM + " COLLATE NOCASE ASC, " + MediaStore.Audio.Media.TRACK + " ASC", 0);
    }

    public static List<Song> songsForGenre(Context ctx, long genreId) {
        Uri uri = MediaStore.Audio.Genres.Members.getContentUri("external", genreId);
        String[] proj = SONG_PROJ.clone();
        proj[0] = MediaStore.Audio.Genres.Members.AUDIO_ID;
        return querySongs(ctx, uri, proj, null, null,
                MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC", 0);
    }

    public static List<Song> songsForPlaylist(Context ctx, long playlistId) {
        Uri uri = MediaStore.Audio.Playlists.Members.getContentUri("external", playlistId);
        String[] proj = SONG_PROJ.clone();
        proj[0] = MediaStore.Audio.Playlists.Members.AUDIO_ID;
        return querySongs(ctx, uri, proj, null, null,
                MediaStore.Audio.Playlists.Members.PLAY_ORDER + " ASC", 0);
    }

    public static List<Album> loadAlbums(Context ctx, long artistIdOrMinus1) {
        List<Album> out = new ArrayList<Album>();
        Cursor c = null;
        try {
            Uri uri = artistIdOrMinus1 >= 0
                    ? MediaStore.Audio.Artists.Albums.getContentUri("external", artistIdOrMinus1)
                    : MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI;
            c = ctx.getContentResolver().query(uri,
                    new String[] {
                        MediaStore.Audio.Albums._ID,
                        MediaStore.Audio.Albums.ALBUM,
                        MediaStore.Audio.Albums.ARTIST,
                        MediaStore.Audio.Albums.NUMBER_OF_SONGS
                    }, null, null, MediaStore.Audio.Albums.ALBUM + " COLLATE NOCASE ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    out.add(new Album(c.getLong(0), clean(c.getString(1), "Unknown Album"),
                            clean(c.getString(2), "Unknown Artist"), c.getInt(3)));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public static List<Artist> loadArtists(Context ctx) {
        List<Artist> out = new ArrayList<Artist>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(MediaStore.Audio.Artists.EXTERNAL_CONTENT_URI,
                    new String[] {
                        MediaStore.Audio.Artists._ID,
                        MediaStore.Audio.Artists.ARTIST,
                        MediaStore.Audio.Artists.NUMBER_OF_ALBUMS,
                        MediaStore.Audio.Artists.NUMBER_OF_TRACKS
                    }, null, null, MediaStore.Audio.Artists.ARTIST + " COLLATE NOCASE ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    out.add(new Artist(c.getLong(0), clean(c.getString(1), "Unknown Artist"),
                            c.getInt(2), c.getInt(3)));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public static List<Group> loadGenres(Context ctx) {
        List<Group> out = new ArrayList<Group>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
                    new String[] { MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME },
                    null, null, MediaStore.Audio.Genres.NAME + " COLLATE NOCASE ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    String name = c.getString(1);
                    if (name == null || name.trim().length() == 0) continue;
                    Group g = new Group(c.getLong(0), name, countRows(ctx,
                            MediaStore.Audio.Genres.Members.getContentUri("external", c.getLong(0))));
                    if (g.songCount > 0) out.add(g);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public static List<Group> loadPlaylists(Context ctx) {
        List<Group> out = new ArrayList<Group>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI,
                    new String[] { MediaStore.Audio.Playlists._ID, MediaStore.Audio.Playlists.NAME },
                    null, null, MediaStore.Audio.Playlists.NAME + " COLLATE NOCASE ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    out.add(new Group(c.getLong(0), clean(c.getString(1), "Playlist"), countRows(ctx,
                            MediaStore.Audio.Playlists.Members.getContentUri("external", c.getLong(0)))));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    private static int countRows(Context ctx, Uri uri) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, new String[] { "_id" }, null, null, null);
            return c != null ? c.getCount() : 0;
        } catch (Throwable t) {
            return 0;
        } finally {
            if (c != null) c.close();
        }
    }

    // --- Playlist editing ---

    public static long createPlaylist(Context ctx, String name) {
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Audio.Playlists.NAME, name);
            cv.put(MediaStore.Audio.Playlists.DATE_ADDED, System.currentTimeMillis() / 1000L);
            cv.put(MediaStore.Audio.Playlists.DATE_MODIFIED, System.currentTimeMillis() / 1000L);
            Uri u = ctx.getContentResolver().insert(MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI, cv);
            return u != null ? ContentUris.parseId(u) : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    public static boolean renamePlaylist(Context ctx, long playlistId, String name) {
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Audio.Playlists.NAME, name);
            return ctx.getContentResolver().update(
                    ContentUris.withAppendedId(MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI, playlistId),
                    cv, null, null) > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean deletePlaylist(Context ctx, long playlistId) {
        try {
            return ctx.getContentResolver().delete(
                    ContentUris.withAppendedId(MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI, playlistId),
                    null, null) > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int addToPlaylist(Context ctx, long playlistId, List<Song> songs) {
        ContentResolver cr = ctx.getContentResolver();
        Uri members = MediaStore.Audio.Playlists.Members.getContentUri("external", playlistId);
        int base = 0;
        Cursor c = null;
        try {
            c = cr.query(members, new String[] { "max(" + MediaStore.Audio.Playlists.Members.PLAY_ORDER + ")" },
                    null, null, null);
            if (c != null && c.moveToFirst()) base = c.getInt(0) + 1;
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        ContentValues[] rows = new ContentValues[songs.size()];
        for (int i = 0; i < songs.size(); i++) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Audio.Playlists.Members.AUDIO_ID, songs.get(i).id);
            cv.put(MediaStore.Audio.Playlists.Members.PLAY_ORDER, base + i);
            rows[i] = cv;
        }
        try {
            return cr.bulkInsert(members, rows);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static boolean removeFromPlaylist(Context ctx, long playlistId, long audioId) {
        try {
            return ctx.getContentResolver().delete(
                    MediaStore.Audio.Playlists.Members.getContentUri("external", playlistId),
                    MediaStore.Audio.Playlists.Members.AUDIO_ID + "=?",
                    new String[] { String.valueOf(audioId) }) > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    // --- Album art ---

    private static final Uri ALBUM_ART_BASE = Uri.parse("content://media/external/audio/albumart");
    private static final Object NO_ART = new Object();
    private static final LruCache<String, Object> sArtCache = new LruCache<String, Object>(
            (int) Math.min(16L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8)) {
        @Override
        protected int sizeOf(String key, Object value) {
            return value instanceof Bitmap ? ((Bitmap) value).getByteCount() : 64;
        }
    };
    private static final ThreadPoolExecutor sPool = new ThreadPoolExecutor(
            2, 2, 30L, TimeUnit.SECONDS, new LinkedBlockingDeque<Runnable>() {
                @Override public boolean offer(Runnable r) { return offerFirst(r); }
            });
    private static final Handler sMain = new Handler(Looper.getMainLooper());

    /** Synchronously decodes album art (MediaStore album art, then embedded ID3/MP4 picture). */
    public static Bitmap loadArt(Context ctx, long albumId, String songPathOrNull, int maxPx) {
        Bitmap bmp = null;
        if (albumId >= 0) {
            bmp = decodeStream(ctx, ContentUris.withAppendedId(ALBUM_ART_BASE, albumId), maxPx);
        }
        if (bmp == null && songPathOrNull != null) {
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(songPathOrNull);
                byte[] pic = mmr.getEmbeddedPicture();
                if (pic != null) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
                    o.inSampleSize = sampleFor(o, maxPx);
                    o.inJustDecodeBounds = false;
                    bmp = BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
                }
            } catch (Throwable ignored) {
            } finally {
                try { mmr.release(); } catch (Throwable ignored) {}
            }
        }
        return bmp;
    }

    /** First song path of an album (for embedded-art fallback). */
    public static String firstSongPath(Context ctx, long albumId) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    new String[] { MediaStore.Audio.Media.DATA },
                    MediaStore.Audio.Media.ALBUM_ID + "=?", new String[] { String.valueOf(albumId) }, null);
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    private static int sampleFor(BitmapFactory.Options o, int maxPx) {
        int s = 1;
        while (o.outWidth / (s * 2) >= maxPx && o.outHeight / (s * 2) >= maxPx) s *= 2;
        return s;
    }

    private static Bitmap decodeStream(Context ctx, Uri uri, int maxPx) {
        InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, o);
            in.close();
            if (o.outWidth <= 0) return null;
            o.inSampleSize = sampleFor(o, maxPx);
            o.inJustDecodeBounds = false;
            in = ctx.getContentResolver().openInputStream(uri);
            return BitmapFactory.decodeStream(in, null, o);
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
        }
    }

    /** Async album art into an ImageView (keeps the view's tile colour when there is no art). */
    public static void loadArtAsync(final Context ctx, final long albumId, final String songPath,
            final int maxPx, final ImageView target) {
        final String key = albumId + "@" + maxPx;
        target.setTag(key);
        Object cached = sArtCache.get(key);
        if (cached != null) {
            target.setImageBitmap(cached instanceof Bitmap ? (Bitmap) cached : null);
            return;
        }
        target.setImageDrawable(null);
        final Context app = ctx.getApplicationContext();
        sPool.execute(new Runnable() {
            @Override
            public void run() {
                if (!key.equals(target.getTag())) return;
                String p = songPath != null ? songPath : firstSongPath(app, albumId);
                final Bitmap bmp = loadArt(app, albumId, p, maxPx);
                sArtCache.put(key, bmp != null ? bmp : NO_ART);
                sMain.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(target.getTag())) target.setImageBitmap(bmp);
                    }
                });
            }
        });
    }

    public static String formatTime(long ms) {
        if (ms < 0) ms = 0;
        long totalSec = ms / 1000L;
        long h = totalSec / 3600L, m = (totalSec / 60L) % 60L, s = totalSec % 60L;
        if (h > 0) return String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(java.util.Locale.US, "%d:%02d", m, s);
    }

    /** Groups a song list by first letter (WP8 jump-list style headers). */
    public static Map<Character, Integer> sectionIndex(List<Song> songs) {
        Map<Character, Integer> map = new HashMap<Character, Integer>();
        for (int i = 0; i < songs.size(); i++) {
            String t = songs.get(i).title;
            char c = t.length() > 0 ? Character.toLowerCase(t.charAt(0)) : '#';
            if (c < 'a' || c > 'z') c = '#';
            if (!map.containsKey(c)) map.put(c, i);
        }
        return map;
    }
}

package com.metrosuite.photos;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * MediaStore photo scanner, album grouper, favorites persistence, and async
 * LruCache thumbnail loader with EXIF orientation correction for Android 4.2.2.
 */
public final class PhotoRepository {

    public static final class PhotoItem {
        public final long id;
        public final String path;
        public final String title;
        public final String bucketName;
        public final long dateTaken;
        public final long sizeBytes;

        public PhotoItem(long id, String path, String title, String bucketName, long dateTaken, long sizeBytes) {
            this.id = id;
            this.path = path;
            this.title = title != null ? title : "";
            this.bucketName = (bucketName != null && bucketName.length() > 0) ? bucketName : "Pictures";
            this.dateTaken = dateTaken;
            this.sizeBytes = sizeBytes;
        }
    }

    public static final class AlbumBucket {
        public final String name;
        public final List<PhotoItem> photos = new ArrayList<PhotoItem>();

        public AlbumBucket(String name) {
            this.name = name;
        }
    }

    private static final String PREFS = "metro_photos_prefs";
    private static final String KEY_FAVS = "favorite_paths";

    private static final ExecutorService sPool = Executors.newFixedThreadPool(3);
    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> sCache = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private PhotoRepository() {}

    public static List<PhotoItem> loadAllPhotos(Context ctx) {
        List<PhotoItem> list = new ArrayList<PhotoItem>();
        Cursor c = null;
        try {
            String[] proj = new String[] {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DATA,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Images.Media.DATE_MODIFIED,
                MediaStore.Images.Media.SIZE
            };
            c = ctx.getContentResolver().query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    proj, null, null,
                    MediaStore.Images.Media.DATE_MODIFIED + " DESC");
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String path = c.getString(1);
                    if (path == null || !new File(path).exists()) continue;
                    String title = c.getString(2);
                    String bucket = c.getString(3);
                    long date = c.getLong(4) * 1000L;
                    long sz = c.getLong(5);
                    list.add(new PhotoItem(id, path, title, bucket, date, sz));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return list;
    }

    public static List<AlbumBucket> groupByAlbum(List<PhotoItem> all) {
        Map<String, AlbumBucket> map = new LinkedHashMap<String, AlbumBucket>();
        for (PhotoItem p : all) {
            AlbumBucket b = map.get(p.bucketName);
            if (b == null) {
                b = new AlbumBucket(p.bucketName);
                map.put(p.bucketName, b);
            }
            b.photos.add(p);
        }
        return new ArrayList<AlbumBucket>(map.values());
    }

    public static Set<String> getFavorites(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> set = sp.getStringSet(KEY_FAVS, null);
        return set != null ? new HashSet<String>(set) : new HashSet<String>();
    }

    public static boolean isFavorite(Context ctx, String path) {
        return path != null && getFavorites(ctx).contains(path);
    }

    public static boolean toggleFavorite(Context ctx, String path) {
        Set<String> set = getFavorites(ctx);
        boolean nowFav;
        if (set.contains(path)) {
            set.remove(path);
            nowFav = false;
        } else {
            set.add(path);
            nowFav = true;
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_FAVS, set).commit();
        return nowFav;
    }

    public static void loadThumbnailAsync(final Context ctx, final PhotoItem item, final int targetPx, final ImageView target) {
        final String key = item.id + "@" + targetPx;
        target.setTag(key);
        Bitmap cached = sCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageBitmap(null);
        sPool.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = MediaStore.Images.Thumbnails.getThumbnail(
                            ctx.getContentResolver(), item.id,
                            MediaStore.Images.Thumbnails.MINI_KIND, null);
                } catch (Throwable ignored) {}
                if (bmp == null) {
                    bmp = decodeSampled(item.path, targetPx, targetPx);
                } else {
                    bmp = applyExifRotation(item.path, bmp);
                }
                if (bmp != null) {
                    sCache.put(key, bmp);
                    final Bitmap ready = bmp;
                    sMain.post(new Runnable() {
                        @Override
                        public void run() {
                            if (key.equals(target.getTag())) {
                                target.setImageBitmap(ready);
                            }
                        }
                    });
                }
            }
        });
    }

    public static Bitmap decodeSampled(String path, int reqW, int reqH) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, opts);
            int sample = 1;
            while (opts.outWidth / sample > reqW * 2 || opts.outHeight / sample > reqH * 2) {
                sample *= 2;
            }
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeFile(path, opts);
            return applyExifRotation(path, bmp);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Bitmap applyExifRotation(String path, Bitmap bmp) {
        if (bmp == null || path == null) return bmp;
        try {
            ExifInterface exif = new ExifInterface(path);
            int orient = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            int deg = 0;
            if (orient == ExifInterface.ORIENTATION_ROTATE_90) deg = 90;
            else if (orient == ExifInterface.ORIENTATION_ROTATE_180) deg = 180;
            else if (orient == ExifInterface.ORIENTATION_ROTATE_270) deg = 270;
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                if (rotated != bmp) bmp.recycle();
                return rotated;
            }
        } catch (Throwable ignored) {}
        return bmp;
    }
}

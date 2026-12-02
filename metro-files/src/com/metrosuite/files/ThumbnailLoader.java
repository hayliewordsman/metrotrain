package com.metrosuite.files;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.media.ThumbnailUtils;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * ES-style async thumbnails: image previews, video frames, APK icons and embedded album art.
 * Newest requests decode first (LIFO) so fast scrolling stays responsive.
 */
public final class ThumbnailLoader {

    private static final Object NONE = new Object();
    private static final LruCache<String, Object> sCache = new LruCache<String, Object>(
            (int) Math.min(12L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8)) {
        @Override
        protected int sizeOf(String key, Object value) {
            return value instanceof Bitmap ? ((Bitmap) value).getByteCount() : 32;
        }
    };
    private static final ThreadPoolExecutor sPool = new ThreadPoolExecutor(
            2, 2, 30L, TimeUnit.SECONDS, new LinkedBlockingDeque<Runnable>() {
                @Override public boolean offer(Runnable r) { return offerFirst(r); }
            });
    private static final Handler sMain = new Handler(Looper.getMainLooper());

    private ThumbnailLoader() {}

    public static boolean hasThumbnail(int type) {
        return type == FileOps.TYPE_IMAGE || type == FileOps.TYPE_VIDEO
                || type == FileOps.TYPE_APK || type == FileOps.TYPE_AUDIO;
    }

    /** Loads a thumbnail into target (cleared while loading; stays cleared if none). */
    public static void load(Context ctx, final File f, final int type, final int px, final ImageView target) {
        final String key = f.getAbsolutePath() + "@" + f.lastModified() + "@" + px;
        target.setTag(key);
        Object cached = sCache.get(key);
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
                Bitmap b = null;
                try {
                    b = decode(app, f, type, px);
                } catch (Throwable ignored) {}
                sCache.put(key, b != null ? b : NONE);
                final Bitmap ready = b;
                sMain.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(target.getTag())) target.setImageBitmap(ready);
                    }
                });
            }
        });
    }

    private static Bitmap decode(Context ctx, File f, int type, int px) {
        switch (type) {
            case FileOps.TYPE_IMAGE: {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(f.getAbsolutePath(), o);
                if (o.outWidth <= 0) return null;
                int s = 1;
                while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2;
                o.inJustDecodeBounds = false;
                o.inSampleSize = s;
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
                return b != null ? ThumbnailUtils.extractThumbnail(b, px, px, ThumbnailUtils.OPTIONS_RECYCLE_INPUT) : null;
            }
            case FileOps.TYPE_VIDEO: {
                Bitmap b = ThumbnailUtils.createVideoThumbnail(f.getAbsolutePath(), MediaStore.Images.Thumbnails.MINI_KIND);
                return b != null ? ThumbnailUtils.extractThumbnail(b, px, px, ThumbnailUtils.OPTIONS_RECYCLE_INPUT) : null;
            }
            case FileOps.TYPE_APK: {
                PackageManager pm = ctx.getPackageManager();
                PackageInfo pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
                if (pi == null || pi.applicationInfo == null) return null;
                ApplicationInfo ai = pi.applicationInfo;
                ai.sourceDir = f.getAbsolutePath();
                ai.publicSourceDir = f.getAbsolutePath();
                return drawableToBitmap(ai.loadIcon(pm), px);
            }
            case FileOps.TYPE_AUDIO: {
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                try {
                    mmr.setDataSource(f.getAbsolutePath());
                    byte[] pic = mmr.getEmbeddedPicture();
                    if (pic == null) return null;
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
                    int s = 1;
                    while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2;
                    o.inJustDecodeBounds = false;
                    o.inSampleSize = s;
                    Bitmap b = BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
                    return b != null ? ThumbnailUtils.extractThumbnail(b, px, px, ThumbnailUtils.OPTIONS_RECYCLE_INPUT) : null;
                } finally {
                    try { mmr.release(); } catch (Throwable ignored) {}
                }
            }
            default:
                return null;
        }
    }

    static Bitmap drawableToBitmap(Drawable d, int px) {
        if (d == null) return null;
        if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null) {
            return Bitmap.createScaledBitmap(((BitmapDrawable) d).getBitmap(), px, px, true);
        }
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, px, px);
        d.draw(c);
        return b;
    }
}

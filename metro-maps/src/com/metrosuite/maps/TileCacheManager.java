package com.metrosuite.maps;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.util.LruCache;

import com.metrosuite.theme.MetroHttp;
import com.metrosuite.theme.MetroTheme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Offline & online OpenStreetMap / Carto tile manager with regional download support.
 * Stores tiles on SD storage (/sdcard/MetroMaps/tiles/<style>/<z>/<x>/<y>.png) with fallback
 * to app internal storage, plus an in-memory LruCache for smooth Android 4.2.2 panning.
 */
public final class TileCacheManager {

    private static final String PREFS = "metro_maps_prefs";
    private static final String KEY_OFFLINE_ONLY = "offline_only";
    private static final String KEY_STYLE = "tile_style";
    private static final String KEY_METRIC = "metric_units";
    private static final String KEY_REGIONS = "saved_regions";

    public static final String STYLE_AUTO = "auto";
    public static final String STYLE_OSM = "osm";
    public static final String STYLE_CARTO_DARK = "dark";
    public static final String STYLE_CARTO_LIGHT = "light";

    public static final class RegionPreset {
        public final String name;
        public final double minLat, maxLat, minLon, maxLon;
        public final int minZoom, maxZoom;

        public RegionPreset(String name, double minLat, double maxLat,
                            double minLon, double maxLon, int minZoom, int maxZoom) {
            this.name = name;
            this.minLat = minLat;
            this.maxLat = maxLat;
            this.minLon = minLon;
            this.maxLon = maxLon;
            this.minZoom = minZoom;
            this.maxZoom = maxZoom;
        }

        public double centerLat() { return (minLat + maxLat) / 2.0; }
        public double centerLon() { return (minLon + maxLon) / 2.0; }
    }

    public static final RegionPreset[] PRESET_REGIONS = new RegionPreset[] {
        new RegionPreset("Toronto & GTA, ON",     43.58, 43.82, -79.64, -79.18, 10, 14),
        new RegionPreset("Vancouver, BC",         49.18, 49.33, -123.26, -122.95, 10, 14),
        new RegionPreset("Montreal, QC",          45.42, 45.62, -73.76, -73.48, 10, 14),
        new RegionPreset("Ottawa, ON",            45.32, 45.49, -75.82, -75.56, 10, 14),
        new RegionPreset("Calgary, AB",           50.94, 51.14, -114.22, -113.92, 10, 14),
        new RegionPreset("Edmonton, AB",          53.44, 53.62, -113.64, -113.36, 10, 14),
        new RegionPreset("New York City, NY",     40.66, 40.85, -74.05, -73.85, 10, 14),
        new RegionPreset("Los Angeles, CA",       33.94, 34.14, -118.46, -118.16, 10, 14),
        new RegionPreset("Chicago, IL",           41.78, 41.98, -87.76, -87.58, 10, 14),
        new RegionPreset("Seattle, WA",           47.52, 47.70, -122.42, -122.25, 10, 14),
        new RegionPreset("San Francisco, CA",     37.70, 37.82, -122.52, -122.36, 10, 14)
    };

    public interface DownloadProgressListener {
        void onProgress(int done, int total, int failed);
        void onComplete(int downloaded, int failed, boolean cancelled);
    }

    private static final LruCache<String, Bitmap> memCache = new LruCache<String, Bitmap>(64) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return 1;
        }
    };

    private TileCacheManager() {}

    public static boolean isOfflineOnly(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OFFLINE_ONLY, false);
    }

    public static void setOfflineOnly(Context ctx, boolean v) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_OFFLINE_ONLY, v).commit();
    }

    public static String getTileStyle(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_STYLE, STYLE_AUTO);
    }

    public static void setTileStyle(Context ctx, String style) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_STYLE, style).commit();
        memCache.evictAll();
    }

    public static boolean isMetric(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_METRIC, true);
    }

    public static void setMetric(Context ctx, boolean metric) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_METRIC, metric).commit();
    }

    public static String resolveEffectiveStyle(Context ctx) {
        String s = getTileStyle(ctx);
        if (STYLE_AUTO.equals(s)) {
            return MetroTheme.isDarkTheme(ctx) ? STYLE_CARTO_DARK : STYLE_OSM;
        }
        return s;
    }

    public static File getTileRoot(Context ctx) {
        try {
            if (Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
                File dir = new File(Environment.getExternalStorageDirectory(), "MetroMaps/tiles");
                if (dir.exists() || dir.mkdirs()) return dir;
            }
        } catch (Throwable ignored) {}
        File fallback = new File(ctx.getFilesDir(), "tiles");
        if (!fallback.exists()) fallback.mkdirs();
        return fallback;
    }

    public static File tileFile(Context ctx, String style, int z, int x, int y) {
        return new File(new File(new File(new File(getTileRoot(ctx), style), String.valueOf(z)),
                String.valueOf(x)), y + ".png");
    }

    public static String tileUrl(String style, int z, int x, int y) {
        String sub = new String[] { "a", "b", "c" }[(Math.abs(x + y)) % 3];
        if (STYLE_CARTO_DARK.equals(style)) {
            return "https://" + sub + ".basemaps.cartocdn.com/dark_all/" + z + "/" + x + "/" + y + ".png";
        }
        if (STYLE_CARTO_LIGHT.equals(style)) {
            return "https://" + sub + ".basemaps.cartocdn.com/rastertiles/voyager/" + z + "/" + x + "/" + y + ".png";
        }
        return "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png";
    }

    public static Bitmap getFromMemory(String style, int z, int x, int y) {
        return memCache.get(style + "/" + z + "/" + x + "/" + y);
    }

    public static Bitmap loadOrFetchTile(Context ctx, String style, int z, int x, int y) {
        String key = style + "/" + z + "/" + x + "/" + y;
        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) return cached;

        File f = tileFile(ctx, style, z, x, y);
        if (f.exists() && f.length() > 0) {
            Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (bmp != null) {
                memCache.put(key, bmp);
                return bmp;
            }
        }
        if (isOfflineOnly(ctx)) return null;

        try {
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("Accept", "image/png,image/*");
            byte[] bytes = MetroHttp.getBytes(tileUrl(style, z, x, y), headers, 12000);
            if (bytes != null && bytes.length > 0) {
                Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bmp != null) {
                    writeBytes(f, bytes);
                    memCache.put(key, bmp);
                    return bmp;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static int lonToTileX(double lon, int zoom) {
        int n = 1 << zoom;
        int x = (int) Math.floor((lon + 180.0) / 360.0 * n);
        return Math.max(0, Math.min(n - 1, x));
    }

    public static int latToTileY(double lat, int zoom) {
        double clamped = Math.max(-85.0511, Math.min(85.0511, lat));
        double rad = Math.toRadians(clamped);
        int n = 1 << zoom;
        int y = (int) Math.floor((1.0 - Math.log(Math.tan(rad) + 1.0 / Math.cos(rad)) / Math.PI) / 2.0 * n);
        return Math.max(0, Math.min(n - 1, y));
    }

    public static int estimateTileCount(RegionPreset region) {
        int total = 0;
        for (int z = region.minZoom; z <= region.maxZoom; z++) {
            int x1 = lonToTileX(region.minLon, z);
            int x2 = lonToTileX(region.maxLon, z);
            int y1 = latToTileY(region.maxLat, z);
            int y2 = latToTileY(region.minLat, z);
            total += (Math.abs(x2 - x1) + 1) * (Math.abs(y2 - y1) + 1);
        }
        return total;
    }

    public static void downloadRegionBlocking(Context ctx, RegionPreset region, String style,
                                              AtomicBoolean cancelFlag, DownloadProgressListener listener) {
        int total = estimateTileCount(region);
        int done = 0;
        int failed = 0;
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Accept", "image/png,image/*");

        outer:
        for (int z = region.minZoom; z <= region.maxZoom; z++) {
            int xMin = Math.min(lonToTileX(region.minLon, z), lonToTileX(region.maxLon, z));
            int xMax = Math.max(lonToTileX(region.minLon, z), lonToTileX(region.maxLon, z));
            int yMin = Math.min(latToTileY(region.maxLat, z), latToTileY(region.minLat, z));
            int yMax = Math.max(latToTileY(region.maxLat, z), latToTileY(region.minLat, z));

            for (int x = xMin; x <= xMax; x++) {
                for (int y = yMin; y <= yMax; y++) {
                    if (cancelFlag != null && cancelFlag.get()) break outer;
                    File f = tileFile(ctx, style, z, x, y);
                    if (!f.exists() || f.length() == 0) {
                        try {
                            byte[] data = MetroHttp.getBytes(tileUrl(style, z, x, y), headers, 12000);
                            if (data != null && data.length > 0) {
                                writeBytes(f, data);
                            } else {
                                failed++;
                            }
                        } catch (Throwable t) {
                            failed++;
                        }
                        try { Thread.sleep(35); } catch (InterruptedException ignored) {}
                    }
                    done++;
                    if (listener != null && (done % 3 == 0 || done == total)) {
                        listener.onProgress(done, total, failed);
                    }
                }
            }
        }
        boolean cancelled = cancelFlag != null && cancelFlag.get();
        if (!cancelled) {
            recordDownloadedRegion(ctx, region, style, done);
        }
        if (listener != null) {
            listener.onComplete(done, failed, cancelled);
        }
    }

    public static void recordDownloadedRegion(Context ctx, RegionPreset r, String style, int tileCount) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString(KEY_REGIONS, "[]"));
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (!r.name.equals(o.optString("name"))) {
                    next.put(o);
                }
            }
            JSONObject cur = new JSONObject();
            cur.put("name", r.name);
            cur.put("style", style);
            cur.put("tiles", tileCount);
            cur.put("lat", r.centerLat());
            cur.put("lon", r.centerLon());
            cur.put("minZoom", r.minZoom);
            cur.put("maxZoom", r.maxZoom);
            next.put(cur);
            sp.edit().putString(KEY_REGIONS, next.toString()).commit();
        } catch (Throwable ignored) {}
    }

    public static List<JSONObject> getDownloadedRegions(Context ctx) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        try {
            String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_REGIONS, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                out.add(arr.getJSONObject(i));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static long computeCacheSizeBytes(Context ctx) {
        return folderSize(getTileRoot(ctx));
    }

    public static void clearCache(Context ctx) {
        memCache.evictAll();
        deleteRecursive(getTileRoot(ctx));
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_REGIONS, "[]").commit();
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static void writeBytes(File f, byte[] data) {
        try {
            File p = f.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            FileOutputStream fos = new FileOutputStream(f);
            try {
                fos.write(data);
                fos.flush();
            } finally {
                fos.close();
            }
        } catch (Throwable ignored) {}
    }

    private static long folderSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long sum = 0;
        File[] list = f.listFiles();
        if (list != null) {
            for (File c : list) sum += folderSize(c);
        }
        return sum;
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] list = f.listFiles();
            if (list != null) {
                for (File c : list) deleteRecursive(c);
            }
        }
        f.delete();
    }
}

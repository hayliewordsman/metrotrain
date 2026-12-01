package com.metrosuite.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Persists pinned Metro Start Screen tiles and Windows 8 Desktop shortcuts.
 */
public final class TileModel {

    public static final int SIZE_SMALL = 1;  // 1x1
    public static final int SIZE_MEDIUM = 2; // 2x2
    public static final int SIZE_WIDE = 4;   // 4x2

    public static final String TYPE_APP = "app";
    public static final String TYPE_CLOCK = "clock";
    public static final String TYPE_MESSAGES = "messages";
    public static final String TYPE_SETTINGS = "settings";
    public static final String TYPE_ALL_APPS = "all_apps";

    private static final String PREFS = "metro_launcher_tiles";
    private static final String KEY_TILES = "pinned_tiles_json";
    private static final String KEY_DESKTOP = "desktop_shortcuts_json";
    private static final String KEY_TASKBAR = "taskbar_pins_json";
    private static final String KEY_FLOATING_WINDOWS = "floating_windows_xhalo";
    private static final String KEY_WALLPAPER_MODE = "desktop_wallpaper_mode";
    private static final String KEY_WALLPAPER_PATH = "desktop_wallpaper_path";

    public static final String WALLPAPER_METRO_GEO = "metro_geo";
    public static final String WALLPAPER_SOLID = "solid";
    public static final String WALLPAPER_PHOTO = "photo";

    public static final class Tile {
        public String id;
        public String type;
        public String title;
        public String packageName;
        public String className;
        public int size;
        public String customAccentKey; // null = follow global Metro accent

        public Tile(String id, String type, String title, String pkg, String cls, int size, String customAccentKey) {
            this.id = id;
            this.type = type;
            this.title = title;
            this.packageName = pkg;
            this.className = cls;
            this.size = size;
            this.customAccentKey = customAccentKey;
        }

        public String componentKey() {
            return (packageName != null ? packageName : "") + "/" + (className != null ? className : "");
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("type", type);
                o.put("title", title);
                o.put("pkg", packageName != null ? packageName : "");
                o.put("cls", className != null ? className : "");
                o.put("size", size);
                o.put("accent", customAccentKey != null ? customAccentKey : "");
            } catch (Exception ignored) {}
            return o;
        }

        public static Tile fromJson(JSONObject o) {
            String acc = o.optString("accent", "");
            return new Tile(
                o.optString("id", String.valueOf(System.nanoTime())),
                o.optString("type", TYPE_APP),
                o.optString("title", "App"),
                o.optString("pkg", ""),
                o.optString("cls", ""),
                o.optInt("size", SIZE_MEDIUM),
                acc.length() > 0 ? acc : null
            );
        }
    }

    private TileModel() {}

    public static List<Tile> loadStartTiles(Context ctx, List<AppInfo> installedApps) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_TILES, null);
        if (raw != null && raw.length() > 2) {
            List<Tile> parsed = parseTiles(raw);
            if (!parsed.isEmpty()) return parsed;
        }
        List<Tile> defaults = buildDefaultStartTiles(installedApps);
        saveStartTiles(ctx, defaults);
        return defaults;
    }

    public static void saveStartTiles(Context ctx, List<Tile> tiles) {
        JSONArray arr = new JSONArray();
        for (Tile t : tiles) arr.put(t.toJson());
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TILES, arr.toString()).commit();
    }

    public static void resetStartTiles(Context ctx, List<AppInfo> installedApps) {
        List<Tile> defaults = buildDefaultStartTiles(installedApps);
        saveStartTiles(ctx, defaults);
    }

    public static List<Tile> loadDesktopShortcuts(Context ctx, List<AppInfo> installedApps) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_DESKTOP, null);
        if (raw != null && raw.length() > 2) {
            List<Tile> parsed = parseTiles(raw);
            if (!parsed.isEmpty()) return parsed;
        }
        List<Tile> defaults = buildDefaultDesktopShortcuts(installedApps);
        saveDesktopShortcuts(ctx, defaults);
        return defaults;
    }

    public static void saveDesktopShortcuts(Context ctx, List<Tile> items) {
        JSONArray arr = new JSONArray();
        for (Tile t : items) arr.put(t.toJson());
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_DESKTOP, arr.toString()).commit();
    }

    public static List<Tile> loadTaskbarPins(Context ctx, List<AppInfo> installedApps) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_TASKBAR, null);
        if (raw != null) {
            return parseTiles(raw);
        }
        List<Tile> defaults = new ArrayList<Tile>();
        int added = 0;
        for (AppInfo a : installedApps) {
            if (added >= 5) break;
            defaults.add(new Tile("tb_" + added + "_" + a.packageName, TYPE_APP,
                    a.label, a.packageName, a.className, SIZE_SMALL, null));
            added++;
        }
        saveTaskbarPins(ctx, defaults);
        return defaults;
    }

    public static void saveTaskbarPins(Context ctx, List<Tile> items) {
        JSONArray arr = new JSONArray();
        for (Tile t : items) arr.put(t.toJson());
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TASKBAR, arr.toString()).commit();
    }

    public static boolean isFloatingWindowMode(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_FLOATING_WINDOWS, false);
    }

    public static void setFloatingWindowMode(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_FLOATING_WINDOWS, enabled).commit();
    }

    public static String getWallpaperMode(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_WALLPAPER_MODE, WALLPAPER_METRO_GEO);
    }

    public static void setWallpaperMode(Context ctx, String mode) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_WALLPAPER_MODE, mode).commit();
    }

    public static String getWallpaperPath(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_WALLPAPER_PATH, null);
    }

    public static void setWallpaperPath(Context ctx, String path) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_WALLPAPER_PATH, path).commit();
    }

    private static List<Tile> parseTiles(String raw) {
        List<Tile> out = new ArrayList<Tile>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                out.add(Tile.fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static List<Tile> buildDefaultStartTiles(List<AppInfo> installed) {
        List<Tile> list = new ArrayList<Tile>();
        list.add(new Tile("live_clock", TYPE_CLOCK, "Clock", "", "", SIZE_WIDE, null));
        list.add(new Tile("live_messages", TYPE_MESSAGES, "Messaging", "", "", SIZE_WIDE, null));
        list.add(new Tile("metro_settings", TYPE_SETTINGS, "Metro Settings", "", "", SIZE_MEDIUM, null));
        list.add(new Tile("metro_all_apps", TYPE_ALL_APPS, "All Apps", "", "", SIZE_MEDIUM, null));

        // Pin up to 8 real installed apps (preferring browser, camera, gallery, settings, contacts, etc.)
        String[] preferred = new String[] {
            "browser", "chrome", "camera", "gallery", "music", "email", "mail",
            "calendar", "contacts", "settings", "vending", "clock", "deskclock", "calculator"
        };
        List<AppInfo> picked = new ArrayList<AppInfo>();
        for (String hint : preferred) {
            for (AppInfo a : installed) {
                if (picked.size() >= 8) break;
                if (picked.contains(a)) continue;
                if (a.packageName.toLowerCase().contains(hint) || a.label.toLowerCase().contains(hint)) {
                    picked.add(a);
                    break;
                }
            }
        }
        for (AppInfo a : installed) {
            if (picked.size() >= 8) break;
            if (!picked.contains(a)) picked.add(a);
        }

        int i = 0;
        for (AppInfo a : picked) {
            int sz = (i < 4) ? SIZE_MEDIUM : SIZE_SMALL;
            list.add(new Tile("app_" + i + "_" + a.packageName, TYPE_APP, a.label,
                    a.packageName, a.className, sz, null));
            i++;
        }
        return list;
    }

    private static List<Tile> buildDefaultDesktopShortcuts(List<AppInfo> installed) {
        List<Tile> list = new ArrayList<Tile>();
        list.add(new Tile("desk_messages", TYPE_MESSAGES, "Message Hub", "", "", SIZE_MEDIUM, null));
        list.add(new Tile("desk_apps", TYPE_ALL_APPS, "All Apps", "", "", SIZE_MEDIUM, null));
        list.add(new Tile("desk_settings", TYPE_SETTINGS, "Personalize", "", "", SIZE_MEDIUM, null));
        int count = 0;
        for (AppInfo a : installed) {
            if (count >= 6) break;
            list.add(new Tile("desk_" + count + "_" + a.packageName, TYPE_APP, a.label,
                    a.packageName, a.className, SIZE_MEDIUM, null));
            count++;
        }
        return list;
    }
}

package com.metrosuite.theme;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;

/**
 * Shared Windows Phone 8 / Windows 8 Metro colour scheme definitions and persistence
 * used across MetroLauncher, MetroKeyboard, and MetroLockScreen.
 */
public final class MetroTheme {

    public static final String PREFS_NAME = "metro_suite_theme";
    public static final String KEY_ACCENT = "accent_key";
    public static final String KEY_DARK_THEME = "dark_theme";
    public static final String KEY_SYNC_THEME = "sync_theme";

    public static final String ACTION_THEME_CHANGED = "com.metrosuite.ACTION_THEME_CHANGED";
    public static final String EXTRA_ACCENT = "accent_key";
    public static final String EXTRA_DARK_THEME = "dark_theme";

    public static final class AccentColor {
        public final String key;
        public final String label;
        public final int color;
        public final int darkVariant;
        public final int lightVariant;

        public AccentColor(String key, String label, int color) {
            this.key = key;
            this.label = label;
            this.color = color;
            this.darkVariant = darken(color, 0.72f);
            this.lightVariant = lighten(color, 0.25f);
        }
    }

    /** Standard 20 Windows Phone 8 / Metro accent colours */
    public static final AccentColor[] ACCENTS = new AccentColor[] {
        new AccentColor("cyan",    "Cyan",    0xFF1BA1E2),
        new AccentColor("cobalt",  "Cobalt",  0xFF0050EF),
        new AccentColor("teal",    "Teal",    0xFF00ABA9),
        new AccentColor("emerald", "Emerald", 0xFF008A00),
        new AccentColor("green",   "Green",   0xFF60A917),
        new AccentColor("lime",    "Lime",    0xFFA4C400),
        new AccentColor("indigo",  "Indigo",  0xFF6A00FF),
        new AccentColor("violet",  "Violet",  0xFFAA00FF),
        new AccentColor("pink",    "Pink",    0xFFF472D0),
        new AccentColor("magenta", "Magenta", 0xFFD80073),
        new AccentColor("crimson", "Crimson", 0xFFA20025),
        new AccentColor("red",     "Red",     0xFFE51400),
        new AccentColor("orange",  "Orange",  0xFFFA6800),
        new AccentColor("amber",   "Amber",   0xFFF0A30A),
        new AccentColor("yellow",  "Yellow",  0xFFE3C800),
        new AccentColor("brown",   "Brown",   0xFF825A2C),
        new AccentColor("olive",   "Olive",   0xFF6D8764),
        new AccentColor("steel",   "Steel",   0xFF647687),
        new AccentColor("mauve",   "Mauve",   0xFF76608A),
        new AccentColor("taupe",   "Taupe",   0xFF87794E),
    };

    private MetroTheme() {}

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getAccentKey(Context ctx) {
        return prefs(ctx).getString(KEY_ACCENT, "cyan");
    }

    public static AccentColor getAccent(Context ctx) {
        return findAccent(getAccentKey(ctx));
    }

    public static AccentColor findAccent(String key) {
        if (key != null) {
            for (AccentColor a : ACCENTS) {
                if (a.key.equals(key)) {
                    return a;
                }
            }
        }
        return ACCENTS[0];
    }

    public static int getAccentColor(Context ctx) {
        return getAccent(ctx).color;
    }

    public static boolean isDarkTheme(Context ctx) {
        return prefs(ctx).getBoolean(KEY_DARK_THEME, true);
    }

    public static boolean isSyncEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SYNC_THEME, true);
    }

    public static void setSyncEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_SYNC_THEME, enabled).commit();
    }

    public static void saveTheme(Context ctx, String accentKey, boolean darkTheme, boolean broadcast) {
        prefs(ctx).edit()
            .putString(KEY_ACCENT, accentKey)
            .putBoolean(KEY_DARK_THEME, darkTheme)
            .commit();
        if (broadcast) {
            Intent intent = new Intent(ACTION_THEME_CHANGED);
            intent.putExtra(EXTRA_ACCENT, accentKey);
            intent.putExtra(EXTRA_DARK_THEME, darkTheme);
            ctx.sendBroadcast(intent);
        }
    }

    public static int getBackgroundColor(Context ctx) {
        return isDarkTheme(ctx) ? 0xFF000000 : 0xFFFFFFFF;
    }

    public static int getSurfaceColor(Context ctx) {
        return isDarkTheme(ctx) ? 0xFF1A1A1A : 0xFFEFEFEF;
    }

    public static int getElevatedSurfaceColor(Context ctx) {
        return isDarkTheme(ctx) ? 0xFF2B2B2B : 0xFFDCDCDC;
    }

    public static int getPrimaryTextColor(Context ctx) {
        return isDarkTheme(ctx) ? 0xFFFFFFFF : 0xFF000000;
    }

    public static int getSecondaryTextColor(Context ctx) {
        return isDarkTheme(ctx) ? 0xFFB0B0B0 : 0xFF555555;
    }

    public static int getDividerColor(Context ctx) {
        return isDarkTheme(ctx) ? 0xFF333333 : 0xFFCCCCCC;
    }

    public static int getTaskbarColor(Context ctx) {
        return isDarkTheme(ctx) ? 0xE6111111 : 0xE6EAEAEA;
    }

    public static int darken(int color, float factor) {
        int a = Color.alpha(color);
        int r = Math.max(0, Math.min(255, Math.round(Color.red(color) * factor)));
        int g = Math.max(0, Math.min(255, Math.round(Color.green(color) * factor)));
        int b = Math.max(0, Math.min(255, Math.round(Color.blue(color) * factor)));
        return Color.argb(a, r, g, b);
    }

    public static int lighten(int color, float amount) {
        int a = Color.alpha(color);
        int r = Math.min(255, Math.round(Color.red(color) + (255 - Color.red(color)) * amount));
        int g = Math.min(255, Math.round(Color.green(color) + (255 - Color.green(color)) * amount));
        int b = Math.min(255, Math.round(Color.blue(color) + (255 - Color.blue(color)) * amount));
        return Color.argb(a, r, g, b);
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Returns crisp black or white text colour with high contrast against bgColor. */
    public static int contrastTextColor(int bgColor) {
        double lum = (0.299 * Color.red(bgColor)
                    + 0.587 * Color.green(bgColor)
                    + 0.114 * Color.blue(bgColor)) / 255.0;
        return lum > 0.65 ? 0xFF000000 : 0xFFFFFFFF;
    }
}

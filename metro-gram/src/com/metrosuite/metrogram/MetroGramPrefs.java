package com.metrosuite.metrogram;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Stores MetroGram Telegram API credentials (api_id / api_hash) and service preferences.
 */
public final class MetroGramPrefs {

    private static final String PREFS = "metrogram_prefs";
    private static final String KEY_API_ID = "tg_api_id";
    private static final String KEY_API_HASH = "tg_api_hash";
    private static final String KEY_KEEP_ALIVE = "keep_alive_service";
    private static final String KEY_HUB_SYNC = "hub_inline_sync";

    private MetroGramPrefs() {}

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int getApiId(Context ctx) {
        return sp(ctx).getInt(KEY_API_ID, 0);
    }

    public static String getApiHash(Context ctx) {
        return sp(ctx).getString(KEY_API_HASH, "").trim();
    }

    public static boolean hasApiCredentials(Context ctx) {
        return getApiId(ctx) > 0 && getApiHash(ctx).length() >= 16;
    }

    public static void saveApiCredentials(Context ctx, int apiId, String apiHash) {
        sp(ctx).edit()
                .putInt(KEY_API_ID, apiId)
                .putString(KEY_API_HASH, apiHash != null ? apiHash.trim() : "")
                .commit();
    }

    public static boolean isKeepAliveEnabled(Context ctx) {
        return sp(ctx).getBoolean(KEY_KEEP_ALIVE, true);
    }

    public static void setKeepAliveEnabled(Context ctx, boolean enabled) {
        sp(ctx).edit().putBoolean(KEY_KEEP_ALIVE, enabled).commit();
    }

    public static boolean isHubSyncEnabled(Context ctx) {
        return sp(ctx).getBoolean(KEY_HUB_SYNC, true);
    }

    public static void setHubSyncEnabled(Context ctx, boolean enabled) {
        sp(ctx).edit().putBoolean(KEY_HUB_SYNC, enabled).commit();
    }
}

package com.metrosuite.ai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tracks rolling 5-hour and 7-day weekly subscription usage windows independently
 * for ChatGPT Plus, Claude Pro, and Gemini.
 */
public final class UsageTracker {

    public static final String PROVIDER_CHATGPT = "chatgpt";
    public static final String PROVIDER_CLAUDE  = "claude";
    public static final String PROVIDER_GEMINI  = "gemini";

    private static final String PREFS = "metro_ai_usage";
    private static final long FIVE_HOURS_MS = 5L * 60L * 60L * 1000L;
    private static final long SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L;

    public static final class UsageSnapshot {
        public final String provider;
        public final int used5h;
        public final int limit5h;
        public final long reset5hMs;
        public final int usedWeekly;
        public final int limitWeekly;
        public final long resetWeeklyMs;

        public UsageSnapshot(String provider, int used5h, int limit5h, long reset5hMs,
                             int usedWeekly, int limitWeekly, long resetWeeklyMs) {
            this.provider = provider;
            this.used5h = used5h;
            this.limit5h = limit5h;
            this.reset5hMs = reset5hMs;
            this.usedWeekly = usedWeekly;
            this.limitWeekly = limitWeekly;
            this.resetWeeklyMs = resetWeeklyMs;
        }
    }

    private UsageTracker() {}

    public static int default5hLimit(String provider) {
        if (PROVIDER_CLAUDE.equals(provider)) return 45;
        if (PROVIDER_GEMINI.equals(provider)) return 100;
        return 80; // ChatGPT Plus
    }

    public static int defaultWeeklyLimit(String provider) {
        if (PROVIDER_CLAUDE.equals(provider)) return 350;
        if (PROVIDER_GEMINI.equals(provider)) return 700;
        return 600;
    }

    public static int get5hLimit(Context ctx, String provider) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt("lim5h_" + provider, default5hLimit(provider));
    }

    public static int getWeeklyLimit(Context ctx, String provider) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt("limwk_" + provider, defaultWeeklyLimit(provider));
    }

    public static void setLimits(Context ctx, String provider, int lim5h, int limWk) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("lim5h_" + provider, Math.max(1, lim5h))
                .putInt("limwk_" + provider, Math.max(1, limWk))
                .commit();
    }

    public static void recordRequest(Context ctx, String provider, int weight) {
        long now = System.currentTimeMillis();
        List<Long> stamps = loadTimestamps(ctx, provider);
        int w = Math.max(1, weight);
        for (int i = 0; i < w; i++) {
            stamps.add(now);
        }
        pruneAndSave(ctx, provider, stamps, now);
    }

    public static void resetProvider(Context ctx, String provider) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("stamps_" + provider, "[]").commit();
    }

    public static UsageSnapshot getSnapshot(Context ctx, String provider) {
        long now = System.currentTimeMillis();
        List<Long> stamps = loadTimestamps(ctx, provider);
        int count5h = 0;
        int countWk = 0;
        long oldest5h = Long.MAX_VALUE;
        long oldestWk = Long.MAX_VALUE;

        for (Long ts : stamps) {
            long age = now - ts;
            if (age <= SEVEN_DAYS_MS) {
                countWk++;
                if (ts < oldestWk) oldestWk = ts;
            }
            if (age <= FIVE_HOURS_MS) {
                count5h++;
                if (ts < oldest5h) oldest5h = ts;
            }
        }
        long reset5h = (oldest5h == Long.MAX_VALUE) ? 0L : Math.max(0L, (oldest5h + FIVE_HOURS_MS) - now);
        long resetWk = (oldestWk == Long.MAX_VALUE) ? 0L : Math.max(0L, (oldestWk + SEVEN_DAYS_MS) - now);
        return new UsageSnapshot(
                provider,
                count5h, get5hLimit(ctx, provider), reset5h,
                countWk, getWeeklyLimit(ctx, provider), resetWk);
    }

    public static String formatCountdown(long ms) {
        if (ms <= 0) return "fresh window";
        long mins = ms / 60000L;
        long hrs = mins / 60L;
        long days = hrs / 24L;
        if (days > 0) return String.format(Locale.US, "resets in %dd %dh", days, hrs % 24L);
        if (hrs > 0) return String.format(Locale.US, "resets in %dh %dm", hrs, mins % 60L);
        return String.format(Locale.US, "resets in %dm", Math.max(1L, mins));
    }

    private static List<Long> loadTimestamps(Context ctx, String provider) {
        List<Long> out = new ArrayList<Long>();
        String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("stamps_" + provider, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                out.add(arr.getLong(i));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static void pruneAndSave(Context ctx, String provider, List<Long> stamps, long now) {
        JSONArray arr = new JSONArray();
        for (Long ts : stamps) {
            if (now - ts <= SEVEN_DAYS_MS) {
                arr.put(ts.longValue());
            }
        }
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putString("stamps_" + provider, arr.toString()).commit();
    }
}

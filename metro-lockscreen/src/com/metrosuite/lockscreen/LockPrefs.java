package com.metrosuite.lockscreen;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Stores Metro Lock Screen settings, lock wallpaper choice, and salted SHA-256
 * PIN / alphanumeric password hashes.
 */
public final class LockPrefs {

    public static final String MODE_SLIDE = "slide";
    public static final String MODE_PIN = "pin";
    public static final String MODE_PASSWORD = "password";

    public static final String BG_METRO_GEO = "metro_geo";
    public static final String BG_SOLID = "solid";
    public static final String BG_PHOTO = "photo";

    private static final String PREFS = "metro_lockscreen_prefs";
    private static final String KEY_ENABLED = "lock_enabled";
    private static final String KEY_MODE = "security_mode";
    private static final String KEY_CRED_HASH = "credential_hash";
    private static final String KEY_CRED_SALT = "credential_salt";
    private static final String KEY_USER_NAME = "user_display_name";
    private static final String KEY_BG_MODE = "bg_mode";
    private static final String KEY_PHOTO_PATH = "photo_path";

    private LockPrefs() {}

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context ctx) {
        return sp(ctx).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context ctx, boolean enabled) {
        sp(ctx).edit().putBoolean(KEY_ENABLED, enabled).commit();
    }

    public static String getSecurityMode(Context ctx) {
        String mode = sp(ctx).getString(KEY_MODE, MODE_SLIDE);
        if ((MODE_PIN.equals(mode) || MODE_PASSWORD.equals(mode)) && !hasCredential(ctx)) {
            return MODE_SLIDE;
        }
        return mode;
    }

    public static boolean hasCredential(Context ctx) {
        String h = sp(ctx).getString(KEY_CRED_HASH, null);
        return h != null && h.length() > 0;
    }

    public static void setSlideOnly(Context ctx) {
        sp(ctx).edit()
            .putString(KEY_MODE, MODE_SLIDE)
            .remove(KEY_CRED_HASH)
            .remove(KEY_CRED_SALT)
            .commit();
    }

    public static void saveCredential(Context ctx, String mode, String secret) {
        byte[] saltBytes = new byte[16];
        new SecureRandom().nextBytes(saltBytes);
        String salt = toHex(saltBytes);
        String hash = sha256(salt + ":" + secret);
        sp(ctx).edit()
            .putString(KEY_MODE, mode)
            .putString(KEY_CRED_SALT, salt)
            .putString(KEY_CRED_HASH, hash)
            .commit();
    }

    public static boolean verifyCredential(Context ctx, String candidate) {
        if (candidate == null) return false;
        String salt = sp(ctx).getString(KEY_CRED_SALT, null);
        String expected = sp(ctx).getString(KEY_CRED_HASH, null);
        if (salt == null || expected == null) return true;
        String actual = sha256(salt + ":" + candidate);
        return constantTimeEquals(expected, actual);
    }

    public static String getUserName(Context ctx) {
        return sp(ctx).getString(KEY_USER_NAME, "Metro User");
    }

    public static void setUserName(Context ctx, String name) {
        sp(ctx).edit().putString(KEY_USER_NAME,
                (name != null && name.trim().length() > 0) ? name.trim() : "Metro User").commit();
    }

    public static String getBgMode(Context ctx) {
        return sp(ctx).getString(KEY_BG_MODE, BG_METRO_GEO);
    }

    public static void setBgMode(Context ctx, String mode) {
        sp(ctx).edit().putString(KEY_BG_MODE, mode).commit();
    }

    public static String getPhotoPath(Context ctx) {
        return sp(ctx).getString(KEY_PHOTO_PATH, null);
    }

    public static void setPhotoPath(Context ctx, String path) {
        sp(ctx).edit().putString(KEY_PHOTO_PATH, path).commit();
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes("UTF-8"));
            return toHex(digest);
        } catch (Exception e) {
            return String.valueOf(input.hashCode());
        }
    }

    private static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            int v = b & 0xFF;
            if (v < 16) sb.append('0');
            sb.append(Integer.toHexString(v));
        }
        return sb.toString();
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= (a.charAt(i) ^ b.charAt(i));
        }
        return diff == 0;
    }
}

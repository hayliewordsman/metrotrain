package com.metrosuite.theme;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Loads and caches Zanfardino Sans Light (primary Metro typeface) and Regular/Bold
 * from app assets for Android 4.2.2 (API 17).
 */
public final class MetroFonts {

    private static Typeface sLight;
    private static Typeface sRegular;
    private static Typeface sMedium;

    private MetroFonts() {}

    public static synchronized Typeface light(Context ctx) {
        if (sLight == null) {
            try {
                sLight = Typeface.createFromAsset(ctx.getApplicationContext().getAssets(),
                        "fonts/ZanfardinoSans-Light.ttf");
            } catch (Exception e) {
                sLight = Typeface.SANS_SERIF;
            }
        }
        return sLight;
    }

    public static synchronized Typeface regular(Context ctx) {
        if (sRegular == null) {
            try {
                sRegular = Typeface.createFromAsset(ctx.getApplicationContext().getAssets(),
                        "fonts/ZanfardinoSans-Regular.ttf");
            } catch (Exception e) {
                sRegular = light(ctx);
            }
        }
        return sRegular;
    }

    public static synchronized Typeface medium(Context ctx) {
        if (sMedium == null) {
            try {
                sMedium = Typeface.createFromAsset(ctx.getApplicationContext().getAssets(),
                        "fonts/ZanfardinoSans-Medium.ttf");
            } catch (Exception e) {
                sMedium = regular(ctx);
            }
        }
        return sMedium;
    }

    /** Recursively applies Zanfardino Sans Light to all TextViews in a view hierarchy. */
    public static void applyLight(Context ctx, View root) {
        if (root == null) return;
        Typeface tf = light(ctx);
        applyTypeface(root, tf);
    }

    private static void applyTypeface(View view, Typeface tf) {
        if (view instanceof TextView) {
            ((TextView) view).setTypeface(tf);
        } else if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyTypeface(vg.getChildAt(i), tf);
            }
        }
    }
}

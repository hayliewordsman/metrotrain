package com.metrosuite.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.widget.TextView;

import com.android.inputmethod.keyboard.Key;
import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

/**
 * Renders Windows Phone 8 / Metro flat keyboard visuals for the forked AOSP 4.2.2 LatinIME:
 * - Zero rounded corners (0dp radius) flat Metro key tiles
 * - Authentic WP8 Dark & Light palettes + all 20 Metro accent colours
 * - Zanfardino Sans Light typography for keycaps, hints, popups, and suggestion strip
 */
public final class MetroKeyRenderer {

    private static final Paint sBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    static {
        sBgPaint.setStyle(Paint.Style.FILL);
        sStrokePaint.setStyle(Paint.Style.STROKE);
        sStrokePaint.setStrokeWidth(1.0f);
    }

    private MetroKeyRenderer() {}

    public static int getKeyboardBackgroundColor(Context ctx) {
        return MetroTheme.isDarkTheme(ctx) ? 0xFF000000 : 0xFFF2F2F2;
    }

    public static int getSuggestionStripBackground(Context ctx) {
        return MetroTheme.isDarkTheme(ctx) ? 0xFF000000 : 0xFFE8E8E8;
    }

    public static boolean isKeyPressed(Key key) {
        if (key == null) return false;
        int[] states = key.getCurrentDrawableState();
        if (states == null) return false;
        for (int s : states) {
            if (s == android.R.attr.state_pressed) {
                return true;
            }
        }
        return false;
    }

    public static boolean isKeyAccented(Key key) {
        if (key == null) return false;
        return isKeyPressed(key) || key.mBackgroundType == Key.BACKGROUND_TYPE_STICKY_ON;
    }

    /** Draws an authentic flat sharp-edged WP8/Metro key tile onto the canvas. */
    public static void drawMetroKeyBackground(Context ctx, Key key, Canvas canvas) {
        if (key == null) return;
        final float d = ctx.getResources().getDisplayMetrics().density;
        final int w = key.getDrawWidth();
        final int h = key.mHeight;
        final boolean dark = MetroTheme.isDarkTheme(ctx);
        final int accent = MetroTheme.getAccentColor(ctx);
        final boolean pressed = isKeyPressed(key);
        final boolean stickyOn = (key.mBackgroundType == Key.BACKGROUND_TYPE_STICKY_ON);
        final boolean functional = (key.mBackgroundType == Key.BACKGROUND_TYPE_FUNCTIONAL
                || key.mBackgroundType == Key.BACKGROUND_TYPE_STICKY_OFF);
        final boolean action = (key.mBackgroundType == Key.BACKGROUND_TYPE_ACTION);

        final int fill;
        if (pressed || stickyOn) {
            fill = accent;
        } else if (action) {
            fill = dark ? 0xFF202020 : 0xFFD8D8D8;
        } else if (functional) {
            fill = dark ? 0xFF1F1F1F : 0xFFDCDCDC;
        } else {
            // Standard alphanumeric key
            fill = dark ? 0xFF333333 : 0xFFFFFFFF;
        }

        // Crisp WP8 key inset margins for clean Metro grid gutters
        final float insetX = Math.max(1f, 1.5f * d);
        final float insetY = Math.max(1f, 2.0f * d);
        final float left = insetX;
        final float top = insetY;
        final float right = Math.max(left + 2f, w - insetX);
        final float bottom = Math.max(top + 2f, h - insetY);

        sBgPaint.setColor(fill);
        canvas.drawRect(left, top, right, bottom, sBgPaint);

        // In Light mode, draw crisp 1px Metro key border so white keys stand out cleanly
        if (!dark && !pressed && !stickyOn) {
            sStrokePaint.setColor(0xFFCFCFCF);
            canvas.drawRect(left, top, right, bottom, sStrokePaint);
        }

        // Action key (Enter / Go / Search / Send) gets an iconic WP8 bottom accent bar
        if (action && !pressed) {
            sBgPaint.setColor(accent);
            float barH = Math.max(2f, 3f * d);
            canvas.drawRect(left, bottom - barH, right, bottom, sBgPaint);
        }
    }

    public static Typeface getMetroKeyTypeface(Context ctx) {
        return MetroFonts.light(ctx);
    }

    public static int getKeyTextColor(Context ctx, Key key) {
        if (isKeyAccented(key)) {
            return MetroTheme.contrastTextColor(MetroTheme.getAccentColor(ctx));
        }
        return MetroTheme.isDarkTheme(ctx) ? 0xFFFFFFFF : 0xFF000000;
    }

    public static int getKeyHintColor(Context ctx, Key key) {
        if (isKeyAccented(key)) {
            return MetroTheme.withAlpha(MetroTheme.contrastTextColor(MetroTheme.getAccentColor(ctx)), 200);
        }
        return MetroTheme.isDarkTheme(ctx) ? 0xFFAAAAAA : 0xFF666666;
    }

    public static void tintKeyIcon(Context ctx, Key key, Drawable icon) {
        if (icon == null) return;
        int color = getKeyTextColor(ctx, key);
        icon.mutate().setColorFilter(color, PorterDuff.Mode.SRC_IN);
    }

    /** Styles the floating key press preview popup in flat WP8 Accent style with Zanfardino Sans Light. */
    public static void styleKeyPreview(Context ctx, TextView previewText) {
        if (previewText == null) return;
        int accent = MetroTheme.getAccentColor(ctx);
        int fg = MetroTheme.contrastTextColor(accent);
        previewText.setBackgroundColor(accent);
        previewText.setTextColor(fg);
        previewText.setTypeface(MetroFonts.light(ctx));
    }
}

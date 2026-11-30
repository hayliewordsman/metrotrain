package com.metrosuite.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;

import com.metrosuite.theme.MetroTheme;

import java.io.File;

/**
 * Draws the Windows 8 Desktop wallpaper in Landscape mode:
 * - Built-in geometric Windows 8 Metro facets tinted to the active accent colour
 * - Solid Metro background
 * - Custom user-selected photo from storage
 */
public class MetroWallpaperView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap cachedBitmap;
    private String cachedPath;

    public MetroWallpaperView(Context context) {
        super(context);
    }

    public void reloadWallpaper() {
        String path = TileModel.getWallpaperPath(getContext());
        if (path == null || !path.equals(cachedPath)) {
            if (cachedBitmap != null && !cachedBitmap.isRecycled()) {
                cachedBitmap.recycle();
            }
            cachedBitmap = null;
            cachedPath = path;
            if (path != null && new File(path).exists()) {
                try {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(path, opts);
                    int sample = 1;
                    while (opts.outWidth / sample > 1600 || opts.outHeight / sample > 1200) {
                        sample *= 2;
                    }
                    opts.inJustDecodeBounds = false;
                    opts.inSampleSize = sample;
                    cachedBitmap = BitmapFactory.decodeFile(path, opts);
                } catch (Throwable ignored) {
                    cachedBitmap = null;
                }
            }
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        Context ctx = getContext();
        String mode = TileModel.getWallpaperMode(ctx);
        int accent = MetroTheme.getAccentColor(ctx);
        boolean dark = MetroTheme.isDarkTheme(ctx);

        if (TileModel.WALLPAPER_PHOTO.equals(mode) && cachedBitmap != null && !cachedBitmap.isRecycled()) {
            drawCenterCrop(canvas, cachedBitmap, w, h);
            // Subtle dark scrim near bottom for taskbar legibility
            paint.setShader(new LinearGradient(0, h * 0.7f, 0, h,
                    0x00000000, 0x66000000, Shader.TileMode.CLAMP));
            canvas.drawRect(0, h * 0.7f, w, h, paint);
            paint.setShader(null);
            return;
        }

        if (TileModel.WALLPAPER_SOLID.equals(mode)) {
            canvas.drawColor(dark ? MetroTheme.darken(accent, 0.35f) : MetroTheme.lighten(accent, 0.72f));
            return;
        }

        // Default: Windows 8-inspired flat geometric Metro facets
        int baseTop = dark ? MetroTheme.darken(accent, 0.42f) : MetroTheme.lighten(accent, 0.45f);
        int baseBottom = dark ? MetroTheme.darken(accent, 0.16f) : MetroTheme.darken(accent, 0.85f);
        paint.setShader(new LinearGradient(0, 0, w, h, baseTop, baseBottom, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        // Faceted translucent geometric shards reminiscent of Windows 8 wallpapers
        drawFacet(canvas, w * 0.0f, h * 0.0f, w * 0.55f, h * 0.0f, w * 0.25f, h * 0.65f,
                MetroTheme.withAlpha(MetroTheme.lighten(accent, 0.25f), dark ? 52 : 65));
        drawFacet(canvas, w * 0.55f, h * 0.0f, w * 1.0f, h * 0.0f, w * 0.70f, h * 0.52f,
                MetroTheme.withAlpha(MetroTheme.darken(accent, 0.5f), dark ? 70 : 50));
        drawFacet(canvas, w * 0.25f, h * 0.65f, w * 0.70f, h * 0.52f, w * 0.52f, h * 1.0f,
                MetroTheme.withAlpha(MetroTheme.lighten(accent, 0.35f), dark ? 44 : 75));
        drawFacet(canvas, w * 0.70f, h * 0.52f, w * 1.0f, h * 0.25f, w * 1.0f, h * 1.0f,
                MetroTheme.withAlpha(accent, dark ? 60 : 55));
        drawFacet(canvas, w * 0.0f, h * 0.45f, w * 0.25f, h * 0.65f, w * 0.0f, h * 1.0f,
                MetroTheme.withAlpha(0xFF000000, dark ? 65 : 22));
    }

    private void drawFacet(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3, int color) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        p.lineTo(x3, y3);
        p.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawPath(p, paint);
    }

    private void drawCenterCrop(Canvas canvas, Bitmap bmp, int w, int h) {
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        float scale = Math.max((float) w / bw, (float) h / bh);
        int sw = Math.round(w / scale);
        int sh = Math.round(h / scale);
        int left = Math.max(0, (bw - sw) / 2);
        int top = Math.max(0, (bh - sh) / 2);
        Rect src = new Rect(left, top, Math.min(bw, left + sw), Math.min(bh, top + sh));
        Rect dst = new Rect(0, 0, w, h);
        canvas.drawBitmap(bmp, src, dst, null);
    }
}

package com.metrosuite.lockscreen;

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
 * Full-bleed Metro Lock Screen background supporting:
 * - User-chosen lock screen photo from Gallery
 * - Built-in Windows 8 / WP8 geometric Metro artwork tinted with active accent colour
 * - Solid Metro accent/dark surface
 */
public class LockWallpaperView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap cachedBmp;
    private String cachedPath;

    public LockWallpaperView(Context context) {
        super(context);
    }

    public void reload() {
        Context ctx = getContext();
        String path = null;
        boolean useAlbumArt = LockPrefs.isFullscreenAlbumArt(ctx)
                && LockPrefs.getNpTrack(ctx).length() > 0
                && LockPrefs.getNpArtPath(ctx).length() > 0
                && new File(LockPrefs.getNpArtPath(ctx)).exists();
        if (useAlbumArt) {
            path = LockPrefs.getNpArtPath(ctx);
        } else {
            path = LockPrefs.getPhotoPath(ctx);
        }
        if (path == null || !path.equals(cachedPath)) {
            if (cachedBmp != null && !cachedBmp.isRecycled()) {
                cachedBmp.recycle();
            }
            cachedBmp = null;
            cachedPath = path;
            if (path != null && new File(path).exists()) {
                try {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(path, opts);
                    int sample = 1;
                    while (opts.outWidth / sample > 1600 || opts.outHeight / sample > 1600) {
                        sample *= 2;
                    }
                    opts.inJustDecodeBounds = false;
                    opts.inSampleSize = sample;
                    cachedBmp = BitmapFactory.decodeFile(path, opts);
                } catch (Throwable ignored) {
                    cachedBmp = null;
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
        String mode = LockPrefs.getBgMode(ctx);
        int accent = MetroTheme.getAccentColor(ctx);
        boolean dark = MetroTheme.isDarkTheme(ctx);
        boolean showingAlbumArt = LockPrefs.isFullscreenAlbumArt(ctx)
                && LockPrefs.getNpTrack(ctx).length() > 0
                && LockPrefs.getNpArtPath(ctx).length() > 0
                && cachedBmp != null && !cachedBmp.isRecycled();

        if ((showingAlbumArt || LockPrefs.BG_PHOTO.equals(mode)) && cachedBmp != null && !cachedBmp.isRecycled()) {
            drawCenterCrop(canvas, cachedBmp, w, h);
            paint.setShader(new LinearGradient(0, h * 0.35f, 0, h,
                    0x22000000, 0xBB000000, Shader.TileMode.CLAMP));
            canvas.drawRect(0, h * 0.35f, w, h, paint);
            paint.setShader(null);
            return;
        }

        if (LockPrefs.BG_SOLID.equals(mode)) {
            canvas.drawColor(dark ? MetroTheme.darken(accent, 0.30f) : accent);
            return;
        }

        // Built-in Windows 8 / WP8 geometric lock screen ribbons
        int topCol = dark ? MetroTheme.darken(accent, 0.46f) : MetroTheme.lighten(accent, 0.20f);
        int botCol = dark ? 0xFF0A0A0A : MetroTheme.darken(accent, 0.72f);
        paint.setShader(new LinearGradient(0, 0, w, h, topCol, botCol, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        drawPoly(canvas, 0, h * 0.15f, w * 0.65f, 0, w * 0.42f, h * 0.58f,
                MetroTheme.withAlpha(MetroTheme.lighten(accent, 0.35f), 58));
        drawPoly(canvas, w * 0.65f, 0, w, h * 0.22f, w * 0.42f, h * 0.58f,
                MetroTheme.withAlpha(accent, 75));
        drawPoly(canvas, w * 0.42f, h * 0.58f, w, h * 0.22f, w, h,
                MetroTheme.withAlpha(MetroTheme.darken(accent, 0.45f), 85));
        drawPoly(canvas, 0, h * 0.48f, w * 0.42f, h * 0.58f, 0, h,
                MetroTheme.withAlpha(0xFF000000, 70));
    }

    private void drawPoly(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3, int color) {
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

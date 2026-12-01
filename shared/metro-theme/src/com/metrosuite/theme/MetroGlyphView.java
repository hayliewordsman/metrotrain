package com.metrosuite.theme;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Crisp Canvas-drawn Metro icons so Android 4.2.2 never renders missing Unicode glyph squares.
 */
public class MetroGlyphView extends View {

    public static final int GLYPH_SEARCH = 1;
    public static final int GLYPH_MESSAGES = 2;
    public static final int GLYPH_GRID = 3;
    public static final int GLYPH_THEME = 4;
    public static final int GLYPH_SETTINGS = 5;
    public static final int GLYPH_MENU = 6;
    public static final int GLYPH_PREV = 7;
    public static final int GLYPH_PLAY = 8;
    public static final int GLYPH_PAUSE = 9;
    public static final int GLYPH_NEXT = 10;
    public static final int GLYPH_PLUS = 11;

    private int glyphType;
    private int color;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public MetroGlyphView(Context context, int glyphType, int color) {
        super(context);
        this.glyphType = glyphType;
        this.color = color;
    }

    public void setGlyph(int glyphType, int color) {
        this.glyphType = glyphType;
        this.color = color;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) * 0.34f;
        float stroke = Math.max(2f, r * 0.16f);

        paint.setColor(color);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.SQUARE);
        paint.setStrokeJoin(Paint.Join.MITER);

        switch (glyphType) {
            case GLYPH_SEARCH: {
                paint.setStyle(Paint.Style.STROKE);
                float cr = r * 0.62f;
                float ccx = cx - r * 0.18f;
                float ccy = cy - r * 0.18f;
                c.drawCircle(ccx, ccy, cr, paint);
                c.drawLine(ccx + cr * 0.72f, ccy + cr * 0.72f, cx + r * 0.95f, cy + r * 0.95f, paint);
                break;
            }
            case GLYPH_MESSAGES: {
                paint.setStyle(Paint.Style.STROKE);
                RectF rect = new RectF(cx - r * 1.05f, cy - r * 0.72f, cx + r * 1.05f, cy + r * 0.55f);
                c.drawRect(rect, paint);
                c.drawLine(cx - r * 0.42f, cy + r * 0.55f, cx - r * 0.68f, cy + r * 0.95f, paint);
                c.drawLine(cx - r * 0.68f, cy + r * 0.95f, cx - r * 0.02f, cy + r * 0.55f, paint);
                break;
            }
            case GLYPH_GRID: {
                paint.setStyle(Paint.Style.FILL);
                float g = Math.max(2f, r * 0.20f);
                float sq = r * 0.76f;
                c.drawRect(cx - sq - g / 2f, cy - sq - g / 2f, cx - g / 2f, cy - g / 2f, paint);
                c.drawRect(cx + g / 2f, cy - sq - g / 2f, cx + sq + g / 2f, cy - g / 2f, paint);
                c.drawRect(cx - sq - g / 2f, cy + g / 2f, cx - g / 2f, cy + sq + g / 2f, paint);
                c.drawRect(cx + g / 2f, cy + g / 2f, cx + sq + g / 2f, cy + sq + g / 2f, paint);
                break;
            }
            case GLYPH_THEME: {
                paint.setStyle(Paint.Style.STROKE);
                c.drawRect(cx - r * 0.9f, cy - r * 0.9f, cx + r * 0.9f, cy + r * 0.9f, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawRect(cx - r * 0.52f, cy - r * 0.52f, cx + r * 0.08f, cy + r * 0.08f, paint);
                c.drawRect(cx + r * 0.14f, cy + r * 0.14f, cx + r * 0.55f, cy + r * 0.55f, paint);
                break;
            }
            case GLYPH_SETTINGS: {
                paint.setStyle(Paint.Style.STROKE);
                c.drawCircle(cx, cy, r * 0.54f, paint);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2.0 * i / 8.0;
                    float x1 = cx + (float) (Math.cos(a) * r * 0.68f);
                    float y1 = cy + (float) (Math.sin(a) * r * 0.68f);
                    float x2 = cx + (float) (Math.cos(a) * r * 1.02f);
                    float y2 = cy + (float) (Math.sin(a) * r * 1.02f);
                    c.drawLine(x1, y1, x2, y2, paint);
                }
                break;
            }
            case GLYPH_MENU: {
                paint.setStyle(Paint.Style.STROKE);
                float hw = r * 0.85f;
                c.drawLine(cx - hw, cy - r * 0.55f, cx + hw, cy - r * 0.55f, paint);
                c.drawLine(cx - hw, cy, cx + hw, cy, paint);
                c.drawLine(cx - hw, cy + r * 0.55f, cx + hw, cy + r * 0.55f, paint);
                break;
            }
            case GLYPH_PREV: {
                paint.setStyle(Paint.Style.FILL);
                float barW = Math.max(2f, r * 0.22f);
                c.drawRect(cx - r * 0.85f, cy - r * 0.68f, cx - r * 0.85f + barW, cy + r * 0.68f, paint);
                path.reset();
                path.moveTo(cx - r * 0.55f, cy);
                path.lineTo(cx + r * 0.15f, cy - r * 0.68f);
                path.lineTo(cx + r * 0.15f, cy + r * 0.68f);
                path.close();
                c.drawPath(path, paint);
                path.reset();
                path.moveTo(cx + r * 0.15f, cy);
                path.lineTo(cx + r * 0.85f, cy - r * 0.68f);
                path.lineTo(cx + r * 0.85f, cy + r * 0.68f);
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case GLYPH_NEXT: {
                paint.setStyle(Paint.Style.FILL);
                float barW = Math.max(2f, r * 0.22f);
                c.drawRect(cx + r * 0.85f - barW, cy - r * 0.68f, cx + r * 0.85f, cy + r * 0.68f, paint);
                path.reset();
                path.moveTo(cx + r * 0.55f, cy);
                path.lineTo(cx - r * 0.15f, cy - r * 0.68f);
                path.lineTo(cx - r * 0.15f, cy + r * 0.68f);
                path.close();
                c.drawPath(path, paint);
                path.reset();
                path.moveTo(cx - r * 0.15f, cy);
                path.lineTo(cx - r * 0.85f, cy - r * 0.68f);
                path.lineTo(cx - r * 0.85f, cy + r * 0.68f);
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case GLYPH_PLAY: {
                paint.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(cx - r * 0.55f, cy - r * 0.78f);
                path.lineTo(cx + r * 0.78f, cy);
                path.lineTo(cx - r * 0.55f, cy + r * 0.78f);
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case GLYPH_PAUSE: {
                paint.setStyle(Paint.Style.FILL);
                float bw = r * 0.34f;
                float g = r * 0.28f;
                c.drawRect(cx - g / 2f - bw, cy - r * 0.72f, cx - g / 2f, cy + r * 0.72f, paint);
                c.drawRect(cx + g / 2f, cy - r * 0.72f, cx + g / 2f + bw, cy + r * 0.72f, paint);
                break;
            }
            case GLYPH_PLUS: {
                paint.setStyle(Paint.Style.STROKE);
                c.drawLine(cx - r * 0.72f, cy, cx + r * 0.72f, cy, paint);
                c.drawLine(cx, cy - r * 0.72f, cx, cy + r * 0.72f, paint);
                break;
            }
        }
    }
}

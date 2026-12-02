package com.metrosuite.theme;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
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
    public static final int GLYPH_BACKSPACE = 12;
    public static final int GLYPH_SHUFFLE = 13;
    public static final int GLYPH_REPEAT = 14;
    public static final int GLYPH_REPEAT_ONE = 15;
    public static final int GLYPH_STAR = 16;
    public static final int GLYPH_STAR_OUTLINE = 17;
    public static final int GLYPH_REFRESH = 18;
    public static final int GLYPH_ARROW_UP = 19;
    public static final int GLYPH_ARROW_RIGHT = 20;
    public static final int GLYPH_MUSIC_NOTE = 21;
    public static final int GLYPH_BACK = 22;
    public static final int GLYPH_FOLDER = 23;
    public static final int GLYPH_CHECK = 24;
    public static final int GLYPH_CLOSE = 25;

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
            case GLYPH_BACKSPACE: {
                // Windows 8 calculator style: left-pointing key outline with an X inside
                paint.setStyle(Paint.Style.STROKE);
                float bw = r * 1.05f, bh = r * 0.72f;
                path.reset();
                path.moveTo(cx - bw, cy);
                path.lineTo(cx - bw * 0.45f, cy - bh);
                path.lineTo(cx + bw, cy - bh);
                path.lineTo(cx + bw, cy + bh);
                path.lineTo(cx - bw * 0.45f, cy + bh);
                path.close();
                c.drawPath(path, paint);
                float xc = cx + bw * 0.22f, xs = bh * 0.42f;
                paint.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(xc - xs, cy - xs, xc + xs, cy + xs, paint);
                c.drawLine(xc - xs, cy + xs, xc + xs, cy - xs, paint);
                break;
            }
            case GLYPH_SHUFFLE: {
                paint.setStyle(Paint.Style.STROKE);
                float hw = r * 0.9f, hh = r * 0.55f;
                c.drawLine(cx - hw, cy - hh, cx + hw * 0.7f, cy + hh, paint);
                c.drawLine(cx - hw, cy + hh, cx + hw * 0.7f, cy - hh, paint);
                drawArrowHead(c, cx + hw, cy + hh, 0f, r * 0.38f);
                drawArrowHead(c, cx + hw, cy - hh, 0f, r * 0.38f);
                break;
            }
            case GLYPH_REPEAT:
            case GLYPH_REPEAT_ONE: {
                paint.setStyle(Paint.Style.STROKE);
                float hw = r * 0.9f, hh = r * 0.55f;
                c.drawLine(cx - hw, cy - hh, cx + hw * 0.6f, cy - hh, paint);
                c.drawLine(cx - hw, cy - hh, cx - hw, cy + hh * 0.2f, paint);
                c.drawLine(cx + hw, cy + hh, cx - hw * 0.6f, cy + hh, paint);
                c.drawLine(cx + hw, cy + hh, cx + hw, cy - hh * 0.2f, paint);
                drawArrowHead(c, cx + hw * 0.95f, cy - hh, 0f, r * 0.34f);
                drawArrowHead(c, cx - hw * 0.95f, cy + hh, 180f, r * 0.34f);
                if (glyphType == GLYPH_REPEAT_ONE) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setTypeface(Typeface.DEFAULT_BOLD);
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setTextSize(r * 0.8f);
                    c.drawText("1", cx, cy + r * 0.28f, paint);
                }
                break;
            }
            case GLYPH_STAR:
            case GLYPH_STAR_OUTLINE: {
                paint.setStyle(glyphType == GLYPH_STAR ? Paint.Style.FILL : Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, stroke * 0.7f));
                path.reset();
                float outer = r * 1.0f, inner = r * 0.42f;
                for (int i = 0; i < 10; i++) {
                    double ang = Math.PI / 5.0 * i - Math.PI / 2.0;
                    float rad = (i % 2 == 0) ? outer : inner;
                    float px = cx + (float) (Math.cos(ang) * rad);
                    float py = cy + r * 0.08f + (float) (Math.sin(ang) * rad);
                    if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case GLYPH_REFRESH: {
                paint.setStyle(Paint.Style.STROKE);
                RectF oval = new RectF(cx - r * 0.8f, cy - r * 0.8f, cx + r * 0.8f, cy + r * 0.8f);
                c.drawArc(oval, -60f, 300f, false, paint);
                float ax = cx + (float) (Math.cos(Math.toRadians(-60)) * r * 0.8f);
                float ay = cy + (float) (Math.sin(Math.toRadians(-60)) * r * 0.8f);
                drawArrowHead(c, ax, ay, 30f, r * 0.36f);
                break;
            }
            case GLYPH_ARROW_UP:
            case GLYPH_ARROW_RIGHT:
            case GLYPH_BACK: {
                paint.setStyle(Paint.Style.STROKE);
                float len = r * 0.85f;
                float deg = glyphType == GLYPH_ARROW_UP ? -90f : (glyphType == GLYPH_BACK ? 180f : 0f);
                double rad = Math.toRadians(deg);
                float tx = cx + (float) (Math.cos(rad) * len), ty = cy + (float) (Math.sin(rad) * len);
                float bx = cx - (float) (Math.cos(rad) * len), by = cy - (float) (Math.sin(rad) * len);
                c.drawLine(bx, by, tx, ty, paint);
                drawArrowHead(c, tx, ty, deg, r * 0.5f);
                break;
            }
            case GLYPH_MUSIC_NOTE: {
                paint.setStyle(Paint.Style.FILL);
                float headR = r * 0.3f;
                c.drawCircle(cx - r * 0.45f, cy + r * 0.55f, headR, paint);
                c.drawCircle(cx + r * 0.6f, cy + r * 0.35f, headR, paint);
                paint.setStyle(Paint.Style.STROKE);
                c.drawLine(cx - r * 0.45f + headR, cy + r * 0.55f, cx - r * 0.45f + headR, cy - r * 0.75f, paint);
                c.drawLine(cx + r * 0.6f + headR, cy + r * 0.35f, cx + r * 0.6f + headR, cy - r * 0.95f, paint);
                c.drawLine(cx - r * 0.45f + headR, cy - r * 0.75f, cx + r * 0.6f + headR, cy - r * 0.95f, paint);
                break;
            }
            case GLYPH_FOLDER: {
                paint.setStyle(Paint.Style.FILL);
                float fw = r * 1.05f, fh = r * 0.78f;
                path.reset();
                path.moveTo(cx - fw, cy - fh);
                path.lineTo(cx - fw * 0.25f, cy - fh);
                path.lineTo(cx - fw * 0.05f, cy - fh * 0.72f);
                path.lineTo(cx + fw, cy - fh * 0.72f);
                path.lineTo(cx + fw, cy + fh);
                path.lineTo(cx - fw, cy + fh);
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case GLYPH_CHECK: {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                path.reset();
                path.moveTo(cx - r * 0.75f, cy);
                path.lineTo(cx - r * 0.2f, cy + r * 0.55f);
                path.lineTo(cx + r * 0.8f, cy - r * 0.6f);
                c.drawPath(path, paint);
                break;
            }
            case GLYPH_CLOSE: {
                paint.setStyle(Paint.Style.STROKE);
                c.drawLine(cx - r * 0.7f, cy - r * 0.7f, cx + r * 0.7f, cy + r * 0.7f, paint);
                c.drawLine(cx - r * 0.7f, cy + r * 0.7f, cx + r * 0.7f, cy - r * 0.7f, paint);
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

    /** Draws a filled triangular arrow head whose tip is at (x, y), pointing toward angle deg. */
    private void drawArrowHead(Canvas c, float x, float y, float deg, float size) {
        Paint.Style prev = paint.getStyle();
        paint.setStyle(Paint.Style.FILL);
        double a = Math.toRadians(deg);
        double back = Math.PI * 0.82;
        path.reset();
        path.moveTo(x, y);
        path.lineTo(x + (float) (Math.cos(a + back) * size), y + (float) (Math.sin(a + back) * size));
        path.lineTo(x + (float) (Math.cos(a - back) * size), y + (float) (Math.sin(a - back) * size));
        path.close();
        c.drawPath(path, paint);
        paint.setStyle(prev);
    }
}

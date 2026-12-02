package com.metrosuite.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Flat Windows Phone 8 / Windows 8 Live Tile View rendered with Zanfardino Sans Light.
 * Zero rounded corners, crisp Metro glyphs, live clock/date/battery and live Message Hub counters.
 */
public class MetroTileView extends View {

    private final TileModel.Tile tile;
    private final AppInfo appInfo;
    private final android.graphics.Rect iconDst = new android.graphics.Rect();
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private int unreadCount;
    private String latestMsgTitle;
    private String latestMsgBody;
    private int batteryPercent = -1;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dayFmt = new SimpleDateFormat("EEEE", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("MMMM d", Locale.getDefault());

    public MetroTileView(Context context, TileModel.Tile tile, AppInfo appInfo) {
        super(context);
        this.tile = tile;
        this.appInfo = appInfo;
        setClickable(true);
        setLongClickable(true);
    }

    public TileModel.Tile getTile() {
        return tile;
    }

    public void updateLiveState(int unreadCount, String latestTitle, String latestBody, int batteryPercent) {
        this.unreadCount = unreadCount;
        this.latestMsgTitle = latestTitle;
        this.latestMsgBody = latestBody;
        this.batteryPercent = batteryPercent;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                animate().scaleX(0.96f).scaleY(0.96f).setDuration(70).start();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                animate().scaleX(1.0f).scaleY(1.0f).setDuration(110).start();
                break;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        Context ctx = getContext();
        float d = getResources().getDisplayMetrics().density;
        int tileColor = (tile.customAccentKey != null)
                ? MetroTheme.findAccent(tile.customAccentKey).color
                : MetroTheme.getAccentColor(ctx);
        int fg = MetroTheme.contrastTextColor(tileColor);
        int fgSoft = MetroTheme.withAlpha(fg, 200);
        Typeface light = MetroFonts.light(ctx);

        // Flat Metro tile fill (0dp corner radius)
        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(tileColor);
        canvas.drawRect(0, 0, w, h, bgPaint);

        // Subtle crisp Metro 1px inner sheen along top edge
        bgPaint.setColor(MetroTheme.withAlpha(0xFFFFFFFF, 28));
        canvas.drawRect(0, 0, w, Math.max(1f, d), bgPaint);

        float pad = 10f * d;

        if (TileModel.TYPE_CLOCK.equals(tile.type)) {
            drawClockTile(canvas, w, h, d, pad, fg, fgSoft, light);
            return;
        }
        if (TileModel.TYPE_MESSAGES.equals(tile.type)) {
            drawMessagesTile(canvas, w, h, d, pad, fg, fgSoft, light);
            return;
        }
        if (TileModel.TYPE_SETTINGS.equals(tile.type)) {
            drawBuiltInTile(canvas, w, h, d, pad, fg, light, "Settings", true);
            return;
        }
        if (TileModel.TYPE_ALL_APPS.equals(tile.type)) {
            drawBuiltInTile(canvas, w, h, d, pad, fg, light, "All Apps", false);
            return;
        }

        // Standard App Tile
        drawAppTile(canvas, w, h, d, pad, fg, light);
    }

    private void drawClockTile(Canvas canvas, int w, int h, float d, float pad, int fg, int fgSoft, Typeface light) {
        Date now = new Date();
        String timeStr = timeFmt.format(now);
        String dayStr = dayFmt.format(now).toLowerCase(Locale.getDefault());
        String dateStr = dateFmt.format(now).toLowerCase(Locale.getDefault());

        textPaint.setTypeface(light);
        textPaint.setColor(fg);

        if (tile.size == TileModel.SIZE_SMALL) {
            textPaint.setTextSize(20f * d);
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(timeStr, w / 2f, h / 2f + 7f * d, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
            return;
        }

        float timeSize = (tile.size == TileModel.SIZE_WIDE) ? Math.min(48f * d, h * 0.44f) : Math.min(34f * d, h * 0.34f);
        textPaint.setTextSize(timeSize);
        textPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(timeStr, pad, pad + timeSize * 0.92f, textPaint);

        textPaint.setTextSize(15f * d);
        textPaint.setColor(fgSoft);
        canvas.drawText(dayStr + ", " + dateStr, pad, h - pad - 2f * d, textPaint);

        if (batteryPercent >= 0 && tile.size == TileModel.SIZE_WIDE) {
            textPaint.setTextAlign(Paint.Align.RIGHT);
            textPaint.setTextSize(14f * d);
            canvas.drawText("battery " + batteryPercent + "%", w - pad, pad + 16f * d, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
        }
    }

    private void drawMessagesTile(Canvas canvas, int w, int h, float d, float pad, int fg, int fgSoft, Typeface light) {
        textPaint.setTypeface(light);
        textPaint.setTextAlign(Paint.Align.LEFT);

        if (tile.size == TileModel.SIZE_SMALL) {
            drawSpeechBubbleGlyph(canvas, w / 2f, h / 2f, Math.min(w, h) * 0.24f, fg);
            if (unreadCount > 0) {
                textPaint.setColor(fg);
                textPaint.setTextSize(13f * d);
                textPaint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(String.valueOf(unreadCount), w - 6f * d, 16f * d, textPaint);
                textPaint.setTextAlign(Paint.Align.LEFT);
            }
            return;
        }

        if (unreadCount > 0) {
            // Big WP8 live count on top-right
            textPaint.setColor(fg);
            textPaint.setTextSize(Math.min(36f * d, h * 0.34f));
            textPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(String.valueOf(unreadCount), w - pad, pad + 32f * d, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
        }

        if (latestMsgBody != null && latestMsgBody.length() > 0 && tile.size == TileModel.SIZE_WIDE) {
            textPaint.setColor(fg);
            textPaint.setTextSize(16f * d);
            String t = TextUtils.ellipsize(latestMsgTitle != null ? latestMsgTitle : "Message",
                    textPaint, w - pad * 3 - 48f * d, TextUtils.TruncateAt.END).toString();
            canvas.drawText(t, pad, pad + 20f * d, textPaint);

            textPaint.setColor(fgSoft);
            textPaint.setTextSize(13f * d);
            String b = TextUtils.ellipsize(latestMsgBody.replace('\n', ' '),
                    textPaint, w - pad * 2, TextUtils.TruncateAt.END).toString();
            canvas.drawText(b, pad, pad + 42f * d, textPaint);
        } else {
            drawSpeechBubbleGlyph(canvas, w / 2f, h * 0.44f, Math.min(w, h) * 0.20f, fg);
        }

        // Bottom-left tile title
        textPaint.setColor(fg);
        textPaint.setTextSize(13f * d);
        canvas.drawText("Messaging", pad, h - pad + 2f * d, textPaint);
    }

    private void drawBuiltInTile(Canvas canvas, int w, int h, float d, float pad, int fg, Typeface light,
            String label, boolean isSettings) {
        float iconR = Math.min(w, h) * (tile.size == TileModel.SIZE_SMALL ? 0.24f : 0.20f);
        float cy = (tile.size == TileModel.SIZE_SMALL) ? h * 0.50f : h * 0.44f;
        if (isSettings) {
            drawGearGlyph(canvas, w / 2f, cy, iconR, fg);
        } else {
            drawGridGlyph(canvas, w / 2f, cy, iconR, fg);
        }
        if (tile.size != TileModel.SIZE_SMALL) {
            textPaint.setTypeface(light);
            textPaint.setColor(fg);
            textPaint.setTextSize(13f * d);
            textPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(label, pad, h - pad + 2f * d, textPaint);
        }
    }

    private void drawAppTile(Canvas canvas, int w, int h, float d, float pad, int fg, Typeface light) {
        android.graphics.Bitmap icon = (appInfo != null) ? appInfo.iconBitmap : null;
        int iconSize = Math.round(Math.min(w, h) * (tile.size == TileModel.SIZE_SMALL ? 0.52f : 0.42f));
        if (icon != null && !icon.isRecycled()) {
            int cx = w / 2;
            int cy = (tile.size == TileModel.SIZE_SMALL) ? h / 2 : Math.round(h * 0.43f);
            int half = iconSize / 2;
            iconDst.set(cx - half, cy - half, cx + half, cy + half);
            canvas.save();
            canvas.clipRect(0, 0, w, h);
            canvas.drawBitmap(icon, null, iconDst, iconPaint);
            canvas.restore();
        } else {
            // Crisp initial glyph fallback
            String init = (tile.title != null && tile.title.length() > 0)
                    ? tile.title.substring(0, 1).toUpperCase(Locale.getDefault()) : "?";
            textPaint.setTypeface(light);
            textPaint.setColor(fg);
            textPaint.setTextSize(Math.min(w, h) * 0.38f);
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(init, w / 2f, h * 0.54f, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
        }

        if (tile.size != TileModel.SIZE_SMALL) {
            textPaint.setTypeface(light);
            textPaint.setColor(fg);
            textPaint.setTextSize(13f * d);
            textPaint.setTextAlign(Paint.Align.LEFT);
            String label = tile.title != null ? tile.title : "";
            String ellip = TextUtils.ellipsize(label, textPaint, w - pad * 2, TextUtils.TruncateAt.END).toString();
            canvas.drawText(ellip, pad, h - pad + 2f * d, textPaint);
        }
    }

    private void drawSpeechBubbleGlyph(Canvas c, float cx, float cy, float r, int color) {
        glyphPaint.setColor(color);
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeWidth(Math.max(2f, r * 0.14f));
        RectF rect = new RectF(cx - r * 1.15f, cy - r * 0.78f, cx + r * 1.15f, cy + r * 0.65f);
        c.drawRect(rect, glyphPaint);
        // Classic WP8 Metro speech tail
        c.drawLine(cx - r * 0.45f, cy + r * 0.65f, cx - r * 0.75f, cy + r * 1.05f, glyphPaint);
        c.drawLine(cx - r * 0.75f, cy + r * 1.05f, cx - r * 0.05f, cy + r * 0.65f, glyphPaint);
    }

    private void drawGearGlyph(Canvas c, float cx, float cy, float r, int color) {
        glyphPaint.setColor(color);
        glyphPaint.setStyle(Paint.Style.STROKE);
        glyphPaint.setStrokeWidth(Math.max(2.5f, r * 0.18f));
        c.drawCircle(cx, cy, r * 0.58f, glyphPaint);
        for (int i = 0; i < 8; i++) {
            double ang = Math.PI * 2.0 * i / 8.0;
            float x1 = cx + (float) (Math.cos(ang) * r * 0.72f);
            float y1 = cy + (float) (Math.sin(ang) * r * 0.72f);
            float x2 = cx + (float) (Math.cos(ang) * r * 1.02f);
            float y2 = cy + (float) (Math.sin(ang) * r * 1.02f);
            c.drawLine(x1, y1, x2, y2, glyphPaint);
        }
    }

    private void drawGridGlyph(Canvas c, float cx, float cy, float r, int color) {
        glyphPaint.setColor(color);
        glyphPaint.setStyle(Paint.Style.FILL);
        float gap = r * 0.18f;
        float sq = r * 0.76f;
        c.drawRect(cx - sq - gap / 2f, cy - sq - gap / 2f, cx - gap / 2f, cy - gap / 2f, glyphPaint);
        c.drawRect(cx + gap / 2f, cy - sq - gap / 2f, cx + sq + gap / 2f, cy - gap / 2f, glyphPaint);
        c.drawRect(cx - sq - gap / 2f, cy + gap / 2f, cx - gap / 2f, cy + sq + gap / 2f, glyphPaint);
        c.drawRect(cx + gap / 2f, cy + gap / 2f, cx + sq + gap / 2f, cy + sq + gap / 2f, glyphPaint);
    }
}

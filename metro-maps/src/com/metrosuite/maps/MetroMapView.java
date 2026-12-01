package com.metrosuite.maps;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import com.metrosuite.theme.MetroTheme;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Custom slippy-tile Web Mercator map view for Android 4.2.2 (API 17).
 * Supports smooth drag pan, pinch-to-zoom, double-tap zoom, long-press destination pin,
 * offline/online OSM & Carto tiles, GPS dot, and Metro Accent route polyline.
 */
public class MetroMapView extends View {

    public interface OnMapInteractionListener {
        void onLongPressGeo(double lat, double lon);
        void onCameraChanged(double lat, double lon, int zoom);
    }

    private static final int TILE_SIZE = 256;
    private static final int MIN_ZOOM = 3;
    private static final int MAX_ZOOM = 18;

    private double centerLat = 43.6532;   // Toronto default
    private double centerLon = -79.3832;
    private int zoom = 12;

    private boolean hasUserLoc = false;
    private double userLat, userLon;

    private boolean hasDest = false;
    private double destLat, destLon;
    private String destLabel = "";

    private List<RoutingEngine.GeoPoint> routePolyline;
    private OnMapInteractionListener listener;

    private final ExecutorService tilePool = Executors.newFixedThreadPool(4);
    private final Set<String> inFlight = Collections.synchronizedSet(new HashSet<String>());
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Paint gridPaint = new Paint();
    private final Paint routeOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBgPaint = new Paint();
    private final Paint labelTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path routePath = new Path();

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private float lastTouchX, lastTouchY;
    private boolean dragging = false;
    private float accumScale = 1f;

    public MetroMapView(Context context) {
        super(context);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f);

        routeOutlinePaint.setStyle(Paint.Style.STROKE);
        routeOutlinePaint.setStrokeWidth(12f);
        routeOutlinePaint.setStrokeCap(Paint.Cap.ROUND);
        routeOutlinePaint.setStrokeJoin(Paint.Join.ROUND);

        routePaint.setStyle(Paint.Style.STROKE);
        routePaint.setStrokeWidth(7f);
        routePaint.setStrokeCap(Paint.Cap.ROUND);
        routePaint.setStrokeJoin(Paint.Join.ROUND);

        labelTextPaint.setTextSize(26f);
        labelTextPaint.setColor(0xFFFFFFFF);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                accumScale *= detector.getScaleFactor();
                if (accumScale > 1.35f) {
                    setZoom(zoom + 1);
                    accumScale = 1f;
                } else if (accumScale < 0.72f) {
                    setZoom(zoom - 1);
                    accumScale = 1f;
                }
                return true;
            }
        });

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                double[] geo = screenToLatLon(e.getX(), e.getY());
                centerLat = geo[0];
                centerLon = geo[1];
                setZoom(zoom + 1);
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                double[] geo = screenToLatLon(e.getX(), e.getY());
                if (listener != null) {
                    listener.onLongPressGeo(geo[0], geo[1]);
                }
            }
        });
    }

    public void setListener(OnMapInteractionListener l) {
        this.listener = l;
    }

    public void setCenter(double lat, double lon, int newZoom) {
        this.centerLat = Math.max(-85.0, Math.min(85.0, lat));
        this.centerLon = Math.max(-180.0, Math.min(180.0, lon));
        this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, newZoom));
        notifyCamera();
        invalidate();
    }

    public void setZoom(int newZoom) {
        int clamped = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, newZoom));
        if (clamped != this.zoom) {
            this.zoom = clamped;
            notifyCamera();
            invalidate();
        }
    }

    public double getCenterLat() { return centerLat; }
    public double getCenterLon() { return centerLon; }
    public int getZoom() { return zoom; }

    public void setUserLocation(double lat, double lon) {
        this.hasUserLoc = true;
        this.userLat = lat;
        this.userLon = lon;
        invalidate();
    }

    public void setDestination(double lat, double lon, String label) {
        this.hasDest = true;
        this.destLat = lat;
        this.destLon = lon;
        this.destLabel = label != null ? label : "Destination";
        invalidate();
    }

    public void clearRouteAndDestination() {
        this.hasDest = false;
        this.routePolyline = null;
        invalidate();
    }

    public void setRoutePolyline(List<RoutingEngine.GeoPoint> pts) {
        this.routePolyline = pts;
        invalidate();
    }

    /** Returns {minLat, maxLat, minLon, maxLon} for the currently visible viewport. */
    public double[] getVisibleBounds() {
        int w = Math.max(256, getWidth());
        int h = Math.max(256, getHeight());
        double[] tl = screenToLatLon(0, 0);
        double[] br = screenToLatLon(w, h);
        return new double[] {
                Math.min(tl[0], br[0]),
                Math.max(tl[0], br[0]),
                Math.min(tl[1], br[1]),
                Math.max(tl[1], br[1])
        };
    }

    public void shutdown() {
        tilePool.shutdownNow();
    }

    private void notifyCamera() {
        if (listener != null) listener.onCameraChanged(centerLat, centerLon, zoom);
    }

    private double lonToWorldX(double lon, int z) {
        return (lon + 180.0) / 360.0 * (1 << z) * TILE_SIZE;
    }

    private double latToWorldY(double lat, int z) {
        double clamped = Math.max(-85.0511, Math.min(85.0511, lat));
        double rad = Math.toRadians(clamped);
        return (1.0 - Math.log(Math.tan(rad) + 1.0 / Math.cos(rad)) / Math.PI) / 2.0 * (1 << z) * TILE_SIZE;
    }

    private double worldXToLon(double wx, int z) {
        return wx / ((1 << z) * (double) TILE_SIZE) * 360.0 - 180.0;
    }

    private double worldYToLat(double wy, int z) {
        double n = Math.PI - 2.0 * Math.PI * wy / ((1 << z) * (double) TILE_SIZE);
        return Math.toDegrees(Math.atan(0.5 * (Math.exp(n) - Math.exp(-n))));
    }

    private PointF latLonToScreen(double lat, double lon) {
        double cx = lonToWorldX(centerLon, zoom);
        double cy = latToWorldY(centerLat, zoom);
        double px = lonToWorldX(lon, zoom);
        double py = latToWorldY(lat, zoom);
        return new PointF((float) (px - cx + getWidth() / 2.0), (float) (py - cy + getHeight() / 2.0));
    }

    private double[] screenToLatLon(float sx, float sy) {
        double cx = lonToWorldX(centerLon, zoom);
        double cy = latToWorldY(centerLat, zoom);
        double wx = cx + (sx - getWidth() / 2.0);
        double wy = cy + (sy - getHeight() / 2.0);
        return new double[] { worldYToLat(wy, zoom), worldXToLon(wx, zoom) };
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            lastTouchX = event.getX();
            lastTouchY = event.getY();
            dragging = true;
            return true;
        } else if (action == MotionEvent.ACTION_MOVE && dragging && !scaleDetector.isInProgress()
                && event.getPointerCount() == 1) {
            float dx = event.getX() - lastTouchX;
            float dy = event.getY() - lastTouchY;
            lastTouchX = event.getX();
            lastTouchY = event.getY();
            double cx = lonToWorldX(centerLon, zoom) - dx;
            double cy = latToWorldY(centerLat, zoom) - dy;
            double maxWorld = (1 << zoom) * (double) TILE_SIZE;
            cy = Math.max(0, Math.min(maxWorld, cy));
            centerLon = worldXToLon(cx, zoom);
            if (centerLon < -180.0) centerLon += 360.0;
            if (centerLon > 180.0) centerLon -= 360.0;
            centerLat = Math.max(-85.0, Math.min(85.0, worldYToLat(cy, zoom)));
            notifyCamera();
            invalidate();
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            dragging = false;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        boolean dark = MetroTheme.isDarkTheme(getContext());
        int accent = MetroTheme.getAccentColor(getContext());
        canvas.drawColor(dark ? 0xFF141414 : 0xFFEAEAEA);
        gridPaint.setColor(dark ? 0xFF262626 : 0xFFD0D0D0);

        final String style = TileCacheManager.resolveEffectiveStyle(getContext());
        double cx = lonToWorldX(centerLon, zoom);
        double cy = latToWorldY(centerLat, zoom);
        double leftWorld = cx - w / 2.0;
        double topWorld = cy - h / 2.0;

        int maxTile = (1 << zoom);
        int txMin = (int) Math.floor(leftWorld / TILE_SIZE);
        int txMax = (int) Math.floor((leftWorld + w) / TILE_SIZE);
        int tyMin = (int) Math.floor(topWorld / TILE_SIZE);
        int tyMax = (int) Math.floor((topWorld + h) / TILE_SIZE);

        for (int tx = txMin; tx <= txMax; tx++) {
            int wrappedX = ((tx % maxTile) + maxTile) % maxTile;
            for (int ty = tyMin; ty <= tyMax; ty++) {
                if (ty < 0 || ty >= maxTile) continue;
                float drawX = (float) (tx * TILE_SIZE - leftWorld);
                float drawY = (float) (ty * TILE_SIZE - topWorld);

                Bitmap bmp = TileCacheManager.getFromMemory(style, zoom, wrappedX, ty);
                if (bmp != null && !bmp.isRecycled()) {
                    canvas.drawBitmap(bmp, drawX, drawY, null);
                } else {
                    canvas.drawRect(drawX, drawY, drawX + TILE_SIZE, drawY + TILE_SIZE, gridPaint);
                    requestTileAsync(style, zoom, wrappedX, ty);
                }
            }
        }

        // Draw route polyline
        if (routePolyline != null && routePolyline.size() >= 2) {
            routePath.reset();
            for (int i = 0; i < routePolyline.size(); i++) {
                RoutingEngine.GeoPoint gp = routePolyline.get(i);
                PointF p = latLonToScreen(gp.lat, gp.lon);
                if (i == 0) routePath.moveTo(p.x, p.y);
                else routePath.lineTo(p.x, p.y);
            }
            routeOutlinePaint.setColor(dark ? 0xCC000000 : 0xCCFFFFFF);
            routePaint.setColor(accent);
            canvas.drawPath(routePath, routeOutlinePaint);
            canvas.drawPath(routePath, routePaint);
        }

        // Draw destination pin
        if (hasDest) {
            PointF dp = latLonToScreen(destLat, destLon);
            pinPaint.setColor(0xFFE51400);
            pinInnerPaint.setColor(0xFFFFFFFF);
            canvas.drawCircle(dp.x, dp.y, 16f, pinPaint);
            canvas.drawCircle(dp.x, dp.y, 6f, pinInnerPaint);

            if (destLabel.length() > 0) {
                String lbl = destLabel.length() > 28 ? destLabel.substring(0, 28) + "..." : destLabel;
                float tw = labelTextPaint.measureText(lbl);
                labelBgPaint.setColor(0xCC000000);
                canvas.drawRect(dp.x - tw / 2f - 10f, dp.y - 54f, dp.x + tw / 2f + 10f, dp.y - 22f, labelBgPaint);
                canvas.drawText(lbl, dp.x - tw / 2f, dp.y - 30f, labelTextPaint);
            }
        }

        // Draw user GPS dot
        if (hasUserLoc) {
            PointF up = latLonToScreen(userLat, userLon);
            pinPaint.setColor(MetroTheme.withAlpha(accent, 75));
            canvas.drawCircle(up.x, up.y, 26f, pinPaint);
            pinInnerPaint.setColor(0xFFFFFFFF);
            canvas.drawCircle(up.x, up.y, 12f, pinInnerPaint);
            pinPaint.setColor(accent);
            canvas.drawCircle(up.x, up.y, 8f, pinPaint);
        }
    }

    private void requestTileAsync(final String style, final int z, final int x, final int y) {
        final String key = style + "/" + z + "/" + x + "/" + y;
        if (!inFlight.add(key)) return;
        tilePool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Bitmap b = TileCacheManager.loadOrFetchTile(getContext(), style, z, x, y);
                    if (b != null) {
                        mainHandler.post(new Runnable() {
                            @Override public void run() { invalidate(); }
                        });
                    }
                } finally {
                    inFlight.remove(key);
                }
            }
        });
    }
}

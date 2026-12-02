package com.metrosuite.photos;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.io.File;
import java.util.ArrayList;

/**
 * Fullscreen Metro Photo Viewer with pinch-to-zoom, pan, swipe prev/next,
 * EXIF details, favorite, Share, Set Wallpaper, and Delete.
 */
public class PhotoViewerActivity extends Activity {

    public static final String EXTRA_PATHS = "paths";
    public static final String EXTRA_INDEX = "index";
    public static final String EXTRA_USE_PENDING = "use_pending";
    /** Path list handed over in-process by PhotosActivity (avoids TransactionTooLargeException). */
    static ArrayList<String> sPendingPaths;

    private ArrayList<String> paths = new ArrayList<String>();
    private int index = 0;
    private Bitmap currentBitmap;

    private ImageView imageView;
    private TextView titleTv;
    private TextView favBtn;
    private LinearLayout topBar;
    private LinearLayout bottomBar;
    private boolean chromeVisible = true;

    private final Matrix matrix = new Matrix();
    private float scale = 1.0f;
    private float transX = 0f, transY = 0f;
    private ScaleGestureDetector scaleDetector;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (intent != null && intent.getBooleanExtra(EXTRA_USE_PENDING, false) && sPendingPaths != null) {
            paths = new ArrayList<String>(sPendingPaths);
            index = intent.getIntExtra(EXTRA_INDEX, 0);
        } else if (intent != null && intent.hasExtra(EXTRA_PATHS)) {
            paths = intent.getStringArrayListExtra(EXTRA_PATHS);
            index = intent.getIntExtra(EXTRA_INDEX, 0);
        } else if (intent != null && intent.getData() != null) {
            String p = resolveToPath(intent.getData());
            if (p != null) paths.add(p);
        }
        if (paths == null || paths.isEmpty()) {
            finish();
            return;
        }
        if (index < 0 || index >= paths.size()) index = 0;

        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                scale = Math.max(1.0f, Math.min(5.0f, scale * detector.getScaleFactor()));
                applyTransform();
                return true;
            }
        });

        buildUi();
        showCurrentPhoto();
    }

    /** Resolves file:// and content:// (MediaStore / gallery / file manager) URIs to a file path. */
    private String resolveToPath(Uri uri) {
        if ("file".equals(uri.getScheme())) return uri.getPath();
        android.database.Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[] { MediaStore.Images.Media.DATA }, null, null, null);
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        try {
            // Last resort: copy the stream into cache so any provider's image can be viewed.
            java.io.InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return null;
            File out = new File(getCacheDir(), "shared_view.jpg");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            fos.close();
            in.close();
            return out.getAbsolutePath();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (imageView != null) imageView.setImageDrawable(null);
        if (currentBitmap != null && !currentBitmap.isRecycled()) {
            currentBitmap.recycle();
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildUi() {
        int accent = MetroTheme.getAccentColor(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        imageView = new ImageView(this);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setOnTouchListener(new View.OnTouchListener() {
            private float lastX, lastY, downX;
            private boolean dragging = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                scaleDetector.onTouchEvent(event);
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = lastX = event.getX();
                        lastY = event.getY();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!scaleDetector.isInProgress()) {
                            float dx = event.getX() - lastX;
                            float dy = event.getY() - lastY;
                            if (Math.abs(dx) > 6 || Math.abs(dy) > 6) dragging = true;
                            if (scale > 1.05f) {
                                transX += dx;
                                transY += dy;
                                applyTransform();
                            }
                            lastX = event.getX();
                            lastY = event.getY();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        float totalDx = event.getX() - downX;
                        if (scale <= 1.05f && Math.abs(totalDx) > dp(65)) {
                            if (totalDx < 0) navigate(1);
                            else navigate(-1);
                        } else if (!dragging) {
                            chromeVisible = !chromeVisible;
                            int vis = chromeVisible ? View.VISIBLE : View.GONE;
                            topBar.setVisibility(vis);
                            bottomBar.setVisibility(vis);
                        }
                        return true;
                }
                return true;
            }
        });
        root.addView(imageView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top Bar
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xAA000000);
        topBar.setPadding(dp(14), dp(10), dp(14), dp(10));

        TextView back = makeText("< back", 16, accent);
        back.setPadding(0, dp(4), dp(14), dp(4));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        topBar.addView(back);

        titleTv = makeText("", 16, 0xFFFFFFFF);
        titleTv.setSingleLine(true);
        titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(titleTv);

        TextView prevBtn = makeText("‹", 28, 0xFFFFFFFF);
        prevBtn.setPadding(dp(12), 0, dp(12), 0);
        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { navigate(-1); }
        });
        topBar.addView(prevBtn);

        TextView nextBtn = makeText("›", 28, 0xFFFFFFFF);
        nextBtn.setPadding(dp(12), 0, dp(6), 0);
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { navigate(1); }
        });
        topBar.addView(nextBtn);

        root.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Bottom Metro Command Bar
        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setBackgroundColor(0xCC000000);
        bottomBar.setPadding(dp(10), dp(10), dp(10), dp(10));

        favBtn = makeAction("fav", accent, new Runnable() {
            @Override
            public void run() {
                String p = paths.get(index);
                boolean now = PhotoRepository.toggleFavorite(PhotoViewerActivity.this, p);
                updateFavButton(now);
            }
        });
        bottomBar.addView(favBtn);
        bottomBar.addView(makeAction("wallpaper", 0xFFFFFFFF, new Runnable() {
            @Override public void run() { setAsWallpaper(); }
        }));
        bottomBar.addView(makeAction("share", 0xFFFFFFFF, new Runnable() {
            @Override public void run() { sharePhoto(); }
        }));
        bottomBar.addView(makeAction("info", 0xFFFFFFFF, new Runnable() {
            @Override public void run() { showExifInfo(); }
        }));
        bottomBar.addView(makeAction("delete", 0xFFFF6666, new Runnable() {
            @Override public void run() { confirmDelete(); }
        }));

        root.addView(bottomBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        setContentView(root);
    }

    private TextView makeAction(String label, int color, final Runnable action) {
        TextView tv = makeText(label, 15, color);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(8), dp(10), dp(8));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        return tv;
    }

    private void navigate(int delta) {
        int next = index + delta;
        if (next < 0 || next >= paths.size()) return;
        index = next;
        showCurrentPhoto();
    }

    private void showCurrentPhoto() {
        String p = paths.get(index);
        File f = new File(p);
        titleTv.setText((index + 1) + "/" + paths.size() + "  " + f.getName());
        boolean fav = PhotoRepository.isFavorite(this, p);
        updateFavButton(fav);

        scale = 1.0f;
        transX = 0f;
        transY = 0f;
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);

        // Detach before recycling, otherwise a failed decode leaves the ImageView drawing a
        // recycled bitmap ("Canvas: trying to use a recycled bitmap" crash).
        imageView.setImageDrawable(null);
        if (currentBitmap != null && !currentBitmap.isRecycled()) {
            currentBitmap.recycle();
        }
        currentBitmap = null;
        int maxW = Math.max(800, getResources().getDisplayMetrics().widthPixels);
        int maxH = Math.max(800, getResources().getDisplayMetrics().heightPixels);
        try {
            currentBitmap = PhotoRepository.decodeSampled(p, maxW, maxH);
        } catch (OutOfMemoryError oom) {
            currentBitmap = PhotoRepository.decodeSampled(p, maxW / 2, maxH / 2);
        }
        if (currentBitmap != null) {
            imageView.setImageBitmap(currentBitmap);
        } else {
            Toast.makeText(this, "Cannot open " + f.getName(), Toast.LENGTH_SHORT).show();
        }
    }

    private void updateFavButton(boolean fav) {
        favBtn.setText(fav ? "unfavorite" : "favorite");
        favBtn.setTextColor(fav ? MetroTheme.getAccentColor(this) : 0xFFFFFFFF);
    }

    private void applyTransform() {
        if (scale <= 1.01f) {
            scale = 1.0f;
            transX = 0f;
            transY = 0f;
            imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            return;
        }
        if (currentBitmap == null) return;
        imageView.setScaleType(ImageView.ScaleType.MATRIX);
        float vw = imageView.getWidth();
        float vh = imageView.getHeight();
        float bw = currentBitmap.getWidth();
        float bh = currentBitmap.getHeight();
        float baseScale = Math.min(vw / bw, vh / bh);
        float finalScale = baseScale * scale;
        matrix.reset();
        matrix.postScale(finalScale, finalScale);
        matrix.postTranslate((vw - bw * finalScale) / 2f + transX, (vh - bh * finalScale) / 2f + transY);
        imageView.setImageMatrix(matrix);
    }

    private void setAsWallpaper() {
        if (currentBitmap == null) return;
        try {
            WallpaperManager.getInstance(this).setBitmap(currentBitmap);
            Toast.makeText(this, "Wallpaper updated", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "Could not set wallpaper", Toast.LENGTH_SHORT).show();
        }
    }

    private void sharePhoto() {
        File f = new File(paths.get(index));
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("image/*");
        share.putExtra(Intent.EXTRA_STREAM, Uri.fromFile(f));
        try {
            startActivity(Intent.createChooser(share, "Share photo"));
        } catch (Throwable ignored) {}
    }

    private void showExifInfo() {
        String p = paths.get(index);
        File f = new File(p);
        StringBuilder sb = new StringBuilder();
        sb.append("File: ").append(f.getName()).append("\n");
        sb.append("Path: ").append(p).append("\n");
        sb.append("Size: ").append(f.length() / 1024).append(" KB\n");
        try {
            ExifInterface ex = new ExifInterface(p);
            String dt = ex.getAttribute(ExifInterface.TAG_DATETIME);
            String w = ex.getAttribute(ExifInterface.TAG_IMAGE_WIDTH);
            String h = ex.getAttribute(ExifInterface.TAG_IMAGE_LENGTH);
            String model = ex.getAttribute(ExifInterface.TAG_MODEL);
            if (w != null && h != null) sb.append("Resolution: ").append(w).append(" × ").append(h).append("\n");
            if (dt != null) sb.append("Date: ").append(dt).append("\n");
            if (model != null) sb.append("Camera: ").append(model).append("\n");
        } catch (Throwable ignored) {}
        new AlertDialog.Builder(this)
                .setTitle("Photo Details")
                .setMessage(sb.toString())
                .setPositiveButton("OK", null)
                .show();
    }

    private void confirmDelete() {
        final String p = paths.get(index);
        new AlertDialog.Builder(this)
                .setTitle("Delete Photo?")
                .setMessage(new File(p).getName())
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            getContentResolver().delete(
                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                    MediaStore.Images.Media.DATA + "=?",
                                    new String[] { p });
                        } catch (Throwable ignored) {}
                        new File(p).delete();
                        paths.remove(index);
                        if (paths.isEmpty()) {
                            finish();
                        } else {
                            if (index >= paths.size()) index = paths.size() - 1;
                            showCurrentPhoto();
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private TextView makeText(String s, int sp, int col) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(col);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }
}

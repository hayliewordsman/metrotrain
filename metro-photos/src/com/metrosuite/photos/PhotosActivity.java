package com.metrosuite.photos;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Metro Photos / Gallery Hub for Android 4.2.2 (API 17):
 * - Portrait: Windows Phone 8 Photos Hub Pivot (all photos | albums | favorites)
 * - Landscape: Windows 8 Photos App (horizontal album hero tiles & wide tablet mosaic)
 * - Uses Zanfardino Sans Light & shared 20 WP8 accent colour schemes + Dark/Light themes
 */
public class PhotosActivity extends Activity {

    private static final int TAB_ALL = 0;
    private static final int TAB_ALBUMS = 1;
    private static final int TAB_FAVORITES = 2;

    private int currentTab = TAB_ALL;
    private String openAlbumName = null;

    private List<PhotoRepository.PhotoItem> allPhotos = new ArrayList<PhotoRepository.PhotoItem>();
    private List<PhotoRepository.AlbumBucket> albums = new ArrayList<PhotoRepository.AlbumBucket>();

    private LinearLayout contentHost;
    private TextView tabAll, tabAlbums, tabFavs;

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            buildChrome();
            renderContent();
        }
    };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean loading = false;
    private boolean libraryDirty = true;
    private String chromeThemeKey = "";
    private int loadGeneration = 0;

    /** Marks the library dirty whenever MediaStore images change (new photo, delete, SD mount). */
    private final ContentObserver mediaObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            libraryDirty = true;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildChrome();
        renderContent();
        try {
            getContentResolver().registerContentObserver(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, mediaObserver);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(themeReceiver, new IntentFilter(PhotosThemeReceiver.ACTION_PHOTOS_REFRESH));
        if (!currentThemeKey().equals(chromeThemeKey)) {
            buildChrome();
            renderContent();
        }
        if (libraryDirty) startLibraryLoad();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { getContentResolver().unregisterContentObserver(mediaObserver); } catch (Throwable ignored) {}
    }

    private String currentThemeKey() {
        return MetroTheme.getAccentKey(this) + "/" + MetroTheme.isDarkTheme(this);
    }

    /** Queries MediaStore off the UI thread so big libraries never freeze (ANR) the app. */
    private void startLibraryLoad() {
        libraryDirty = false;
        loading = allPhotos.isEmpty();
        if (loading) renderContent();
        final int gen = ++loadGeneration;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<PhotoRepository.PhotoItem> photos = PhotoRepository.loadAllPhotos(PhotosActivity.this);
                final List<PhotoRepository.AlbumBucket> grouped = PhotoRepository.groupByAlbum(photos);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != loadGeneration || isFinishing()) return;
                        loading = false;
                        allPhotos = photos;
                        albums = grouped;
                        renderContent();
                    }
                });
            }
        }, "metro-photos-scan").start();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildChrome();
        renderContent();
    }

    @Override
    public void onBackPressed() {
        if (openAlbumName != null) {
            openAlbumName = null;
            renderContent();
            return;
        }
        super.onBackPressed();
    }

    private boolean isLandscape() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                || dm.widthPixels > dm.heightPixels;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildChrome() {
        int bg = MetroTheme.getBackgroundColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(16), dp(12), dp(16), dp(10));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView hdr = makeText("METRO PHOTOS", 13, accent);
        hdr.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(hdr);

        TextView themeBtn = makeText("theme", 15, fgSub);
        themeBtn.setPadding(dp(10), dp(4), dp(4), dp(4));
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(PhotosActivity.this, PhotosSettingsActivity.class));
            }
        });
        top.addView(themeBtn);
        root.addView(top);

        // WP8 / Win8 Pivot Bar
        LinearLayout pivot = new LinearLayout(this);
        pivot.setOrientation(LinearLayout.HORIZONTAL);
        pivot.setPadding(0, dp(2), 0, dp(10));
        tabAll = makeTab("photos", TAB_ALL);
        tabAlbums = makeTab("albums", TAB_ALBUMS);
        tabFavs = makeTab("favorites", TAB_FAVORITES);
        pivot.addView(tabAll);
        pivot.addView(tabAlbums);
        pivot.addView(tabFavs);
        root.addView(pivot);

        contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        contentHost.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(contentHost);

        setContentView(root);
        chromeThemeKey = currentThemeKey();
        updateTabColors();
    }

    private TextView makeTab(String label, final int idx) {
        TextView tv = makeText(label, 28, MetroTheme.getSecondaryTextColor(this));
        tv.setPadding(0, 0, dp(22), dp(2));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                currentTab = idx;
                openAlbumName = null;
                updateTabColors();
                renderContent();
            }
        });
        return tv;
    }

    private void updateTabColors() {
        int active = MetroTheme.getPrimaryTextColor(this);
        int inactive = MetroTheme.withAlpha(active, 95);
        tabAll.setTextColor(currentTab == TAB_ALL ? active : inactive);
        tabAlbums.setTextColor(currentTab == TAB_ALBUMS ? active : inactive);
        tabFavs.setTextColor(currentTab == TAB_FAVORITES ? active : inactive);
    }

    private void renderContent() {
        if (contentHost == null) return;
        contentHost.removeAllViews();

        if (loading) {
            TextView wait = makeText("loading photos...", 20, MetroTheme.getSecondaryTextColor(this));
            wait.setPadding(0, dp(24), 0, 0);
            contentHost.addView(wait);
            return;
        }

        if (openAlbumName != null) {
            List<PhotoRepository.PhotoItem> filtered = new ArrayList<PhotoRepository.PhotoItem>();
            for (PhotoRepository.PhotoItem p : allPhotos) {
                if (openAlbumName.equals(p.bucketName)) filtered.add(p);
            }
            LinearLayout sub = new LinearLayout(this);
            sub.setOrientation(LinearLayout.HORIZONTAL);
            sub.setGravity(Gravity.CENTER_VERTICAL);
            sub.setPadding(0, 0, 0, dp(8));
            TextView back = makeText("< albums", 16, MetroTheme.getAccentColor(this));
            back.setPadding(0, dp(4), dp(14), dp(4));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openAlbumName = null; renderContent(); }
            });
            sub.addView(back);
            sub.addView(makeText(openAlbumName + " (" + filtered.size() + ")", 18, MetroTheme.getPrimaryTextColor(this)));
            contentHost.addView(sub);
            renderPhotoGrid(filtered);
            return;
        }

        if (currentTab == TAB_ALL) {
            renderPhotoGrid(allPhotos);
        } else if (currentTab == TAB_ALBUMS) {
            renderAlbumsView();
        } else {
            Set<String> favs = PhotoRepository.getFavorites(this);
            List<PhotoRepository.PhotoItem> favList = new ArrayList<PhotoRepository.PhotoItem>();
            for (PhotoRepository.PhotoItem p : allPhotos) {
                if (favs.contains(p.path)) favList.add(p);
            }
            renderPhotoGrid(favList);
        }
    }

    private void renderPhotoGrid(final List<PhotoRepository.PhotoItem> photos) {
        if (photos.isEmpty()) {
            TextView empty = makeText("No photos found on device storage.", 17, MetroTheme.getSecondaryTextColor(this));
            empty.setPadding(0, dp(24), 0, 0);
            contentHost.addView(empty);
            return;
        }
        final int cols = isLandscape() ? 5 : 3;
        final int gap = dp(6);
        final int gridW = getResources().getDisplayMetrics().widthPixels - dp(32);
        final int cellSize = Math.max(dp(72), (gridW - gap * (cols - 1)) / cols);
        final int surface = MetroTheme.getSurfaceColor(this);

        GridView grid = new GridView(this);
        grid.setNumColumns(cols);
        grid.setHorizontalSpacing(gap);
        grid.setVerticalSpacing(gap);
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return photos.size(); }
            @Override public Object getItem(int pos) { return photos.get(pos); }
            @Override public long getItemId(int pos) { return photos.get(pos).id; }
            @Override
            public View getView(final int pos, View convertView, ViewGroup parent) {
                ImageView iv;
                if (convertView instanceof ImageView) {
                    iv = (ImageView) convertView;
                } else {
                    iv = new ImageView(PhotosActivity.this);
                    iv.setLayoutParams(new GridView.LayoutParams(cellSize, cellSize));
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setBackgroundColor(surface);
                }
                PhotoRepository.loadThumbnailAsync(PhotosActivity.this, photos.get(pos), cellSize, iv);
                return iv;
            }
        });
        grid.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                openViewer(photos, pos);
            }
        });
        grid.setSelector(new android.graphics.drawable.ColorDrawable(MetroTheme.withAlpha(MetroTheme.getAccentColor(this), 90)));
        grid.setDrawSelectorOnTop(true);
        contentHost.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void renderAlbumsView() {
        if (albums.isEmpty()) {
            TextView empty = makeText("No photo albums found.", 17, MetroTheme.getSecondaryTextColor(this));
            empty.setPadding(0, dp(24), 0, 0);
            contentHost.addView(empty);
            return;
        }
        final int accent = MetroTheme.getAccentColor(this);
        final int surface = MetroTheme.getSurfaceColor(this);

        if (isLandscape()) {
            // Windows 8 Horizontal Metro Album Hero Tiles
            HorizontalScrollView hsv = new HorizontalScrollView(this);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(6), 0, dp(10));
            hsv.addView(row);

            int tileW = dp(220);
            int tileH = dp(180);
            for (final PhotoRepository.AlbumBucket b : albums) {
                FrameLayout tile = makeAlbumTile(b, tileW, tileH, accent, surface);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileW, tileH);
                lp.rightMargin = dp(12);
                tile.setLayoutParams(lp);
                row.addView(tile);
            }
            contentHost.addView(hsv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            // WP8 2-Column Album Tiles
            final int gap = dp(10);
            final int tileW = (getResources().getDisplayMetrics().widthPixels - dp(32) - gap) / 2;
            final int tileH = Math.round(tileW * 0.82f);
            GridView grid = new GridView(this);
            grid.setNumColumns(2);
            grid.setHorizontalSpacing(gap);
            grid.setVerticalSpacing(gap);
            grid.setAdapter(new BaseAdapter() {
                @Override public int getCount() { return albums.size(); }
                @Override public Object getItem(int pos) { return albums.get(pos); }
                @Override public long getItemId(int pos) { return pos; }
                @Override
                public View getView(int pos, View convertView, ViewGroup parent) {
                    FrameLayout tile = makeAlbumTile(albums.get(pos), tileW, tileH, accent, surface);
                    tile.setLayoutParams(new GridView.LayoutParams(tileW, tileH));
                    return tile;
                }
            });
            contentHost.addView(grid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    private FrameLayout makeAlbumTile(final PhotoRepository.AlbumBucket b, int w, int h, int accent, int surface) {
        FrameLayout tile = new FrameLayout(this);
        tile.setBackgroundColor(surface);

        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(cover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (!b.photos.isEmpty()) {
            PhotoRepository.loadThumbnailAsync(this, b.photos.get(0), Math.max(w, h), cover);
        }

        LinearLayout labelBar = new LinearLayout(this);
        labelBar.setOrientation(LinearLayout.VERTICAL);
        labelBar.setBackgroundColor(0xAA000000);
        labelBar.setPadding(dp(10), dp(6), dp(10), dp(6));
        labelBar.addView(makeText(b.name, 16, 0xFFFFFFFF));
        labelBar.addView(makeText(b.photos.size() + " photos", 12, MetroTheme.lighten(accent, 0.3f)));
        tile.addView(labelBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAlbumName = b.name;
                renderContent();
            }
        });
        return tile;
    }

    private void openViewer(List<PhotoRepository.PhotoItem> list, int index) {
        ArrayList<String> paths = new ArrayList<String>(list.size());
        for (PhotoRepository.PhotoItem p : list) paths.add(p.path);
        Intent i = new Intent(this, PhotoViewerActivity.class);
        // Large libraries would overflow the 1 MB binder limit if sent as an extra.
        PhotoViewerActivity.sPendingPaths = paths;
        i.putExtra(PhotoViewerActivity.EXTRA_USE_PENDING, true);
        i.putExtra(PhotoViewerActivity.EXTRA_INDEX, index);
        startActivity(i);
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

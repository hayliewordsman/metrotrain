package com.metrosuite.media;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroGlyphView;
import com.metrosuite.theme.MetroTheme;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Metro Music & Video Hub for Android 4.2.2 (API 17):
 * - Pivot 0: Music (WP8 collection: artists | albums | songs | playlists | genres, background
 *   MusicService playback, Now Playing screen + persistent now playing bar)
 * - Pivot 1: Videos (MediaStore + direct .mkv / H.265 / H.264 filesystem scan)
 * - Pivot 2: FAST TV (Canada & USA IPTV featuring CityNews 24/7 + live iptv-org M3U refresh + custom streams)
 * - Pivot 3: MKV Tools (FFmpeg 4.4.5 codec probe + lossless H.264/H.265 Matroska .mkv remuxer)
 */
public class MediaHubActivity extends Activity {

    private static final int TAB_MUSIC = 0;
    private static final int TAB_VIDEOS = 1;
    private static final int TAB_FAST_TV = 2;
    private static final int TAB_MKV_TOOLS = 3;

    private static final class VideoItem {
        final String title, path;
        final long sizeBytes;
        VideoItem(String title, String path, long sz) {
            this.title = title; this.path = path; this.sizeBytes = sz;
        }
    }

    private static int currentTab = TAB_MUSIC;
    private String tvCountryFilter = "ALL"; // ALL, CA, US, FAV
    private String tvSearch = "";

    private List<VideoItem> videoList = new ArrayList<VideoItem>();
    private List<IptvRepository.Channel> liveChannels = new ArrayList<IptvRepository.Channel>();

    // Persistent now playing bar (driven by MusicService)
    private LinearLayout nowPlayingBar;
    private TextView npTitleTv;
    private TextView npArtistTv;
    private ImageView npArt;
    private MetroGlyphView npPlayGlyph;
    private long npArtSongId = -2;
    private MusicCollectionView musicView;

    private LinearLayout contentHost;
    private TextView tabMusic, tabVideos, tabFastTv, tabMkv;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            buildChrome();
            renderContent();
        }
    };

    private final MusicService.Listener musicListener = new MusicService.Listener() {
        @Override public void onMusicStateChanged() { updateNowPlayingBar(); }
    };

    /** Rescan when songs / playlists change in MediaStore (new downloads, SD card mount). */
    private final ContentObserver audioObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            libraryDirty = true;
            if (resumed) {
                // Debounce: the media scanner fires many changes in a row.
                uiHandler.removeCallbacks(liveReload);
                uiHandler.postDelayed(liveReload, 2000);
            }
        }
    };
    private boolean libraryDirty = false;
    private boolean resumed = false;
    private final Runnable liveReload = new Runnable() {
        @Override
        public void run() {
            if (!resumed || !libraryDirty) return;
            libraryDirty = false;
            if (musicView != null) musicView.reloadLibrary(currentTab == TAB_MUSIC);
            videoList = scanVideos();
            if (currentTab == TAB_VIDEOS || currentTab == TAB_MKV_TOOLS) renderContent();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        reloadLibraries();
        buildChrome();
        renderContent();
        registerReceiver(themeReceiver, new IntentFilter(MediaThemeReceiver.ACTION_MEDIA_REFRESH));
        try {
            getContentResolver().registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, audioObserver);
            getContentResolver().registerContentObserver(MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI, true, audioObserver);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        MusicService.addListener(musicListener);
        if (libraryDirty) liveReload.run();
        updateNowPlayingBar();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        uiHandler.removeCallbacks(liveReload);
        MusicService.removeListener(musicListener);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
        try { getContentResolver().unregisterContentObserver(audioObserver); } catch (Throwable ignored) {}
    }

    @Override
    public void onBackPressed() {
        if (currentTab == TAB_MUSIC && musicView != null && musicView.goBack()) return;
        super.onBackPressed();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildChrome();
        renderContent();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void reloadLibraries() {
        videoList = scanVideos();
        if (liveChannels.isEmpty()) {
            liveChannels.addAll(IptvRepository.loadCustomChannels(this));
            liveChannels.addAll(IptvRepository.getBuiltInChannels());
        }
    }

    private void buildChrome() {
        int bg = MetroTheme.getBackgroundColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(16), dp(12), dp(16), dp(10));

        // Top Bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView hdr = makeText("MUSIC + VIDEOS", 13, accent);
        hdr.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(hdr);

        TextView themeBtn = makeText("theme", 15, fgSub);
        themeBtn.setPadding(dp(10), dp(4), dp(4), dp(4));
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MediaHubActivity.this, MediaSettingsActivity.class));
            }
        });
        top.addView(themeBtn);
        root.addView(top);

        // WP8 / Zune Pivot Tabs
        LinearLayout pivot = new LinearLayout(this);
        pivot.setOrientation(LinearLayout.HORIZONTAL);
        pivot.setPadding(0, dp(2), 0, dp(10));
        tabMusic = makeTab("music", TAB_MUSIC);
        tabVideos = makeTab("videos", TAB_VIDEOS);
        tabFastTv = makeTab("fast tv", TAB_FAST_TV);
        tabMkv = makeTab("mkv", TAB_MKV_TOOLS);
        pivot.addView(tabMusic);
        pivot.addView(tabVideos);
        pivot.addView(tabFastTv);
        pivot.addView(tabMkv);
        root.addView(pivot);

        contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        contentHost.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(contentHost);

        // Persistent now playing bar (visible while MusicService has a track)
        nowPlayingBar = new LinearLayout(this);
        nowPlayingBar.setOrientation(LinearLayout.HORIZONTAL);
        nowPlayingBar.setGravity(Gravity.CENTER_VERTICAL);
        nowPlayingBar.setBackgroundColor(surface);
        nowPlayingBar.setPadding(0, 0, dp(6), 0);
        LinearLayout.LayoutParams nblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        nblp.topMargin = dp(8);
        nowPlayingBar.setLayoutParams(nblp);
        nowPlayingBar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MediaHubActivity.this, NowPlayingActivity.class));
            }
        });

        FrameLayout artTile = new FrameLayout(this);
        artTile.setBackgroundColor(accent);
        artTile.addView(new MetroGlyphView(this, MetroGlyphView.GLYPH_MUSIC_NOTE, onAccent),
                new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        npArt = new ImageView(this);
        npArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artTile.addView(npArt, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams atlp = new LinearLayout.LayoutParams(dp(64), dp(64));
        atlp.rightMargin = dp(12);
        nowPlayingBar.addView(artTile, atlp);
        npArtSongId = -2;

        LinearLayout npText = new LinearLayout(this);
        npText.setOrientation(LinearLayout.VERTICAL);
        npText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        npTitleTv = makeText("", 16, fg);
        npTitleTv.setSingleLine(true);
        npTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        npArtistTv = makeText("", 13, fgSub);
        npArtistTv.setSingleLine(true);
        npArtistTv.setEllipsize(TextUtils.TruncateAt.END);
        npText.addView(npTitleTv);
        npText.addView(npArtistTv);
        nowPlayingBar.addView(npText);

        nowPlayingBar.addView(makeBarGlyph(MetroGlyphView.GLYPH_PREV, fg, MusicService.ACTION_PREV));
        npPlayGlyph = makeBarGlyph(MetroGlyphView.GLYPH_PLAY, fg, MusicService.ACTION_TOGGLE);
        nowPlayingBar.addView(npPlayGlyph);
        nowPlayingBar.addView(makeBarGlyph(MetroGlyphView.GLYPH_NEXT, fg, MusicService.ACTION_NEXT));
        root.addView(nowPlayingBar);
        updateNowPlayingBar();

        setContentView(root);
        updateTabColors();
    }

    private TextView makeTab(String label, final int idx) {
        TextView tv = makeText(label, 25, MetroTheme.getSecondaryTextColor(this));
        tv.setPadding(0, 0, dp(18), dp(2));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                currentTab = idx;
                updateTabColors();
                renderContent();
            }
        });
        return tv;
    }

    private void updateTabColors() {
        int active = MetroTheme.getPrimaryTextColor(this);
        int inactive = MetroTheme.withAlpha(active, 95);
        tabFastTv.setTextColor(currentTab == TAB_FAST_TV ? active : inactive);
        tabVideos.setTextColor(currentTab == TAB_VIDEOS ? active : inactive);
        tabMusic.setTextColor(currentTab == TAB_MUSIC ? active : inactive);
        tabMkv.setTextColor(currentTab == TAB_MKV_TOOLS ? active : inactive);
    }

    private void renderContent() {
        if (contentHost == null) return;
        contentHost.removeAllViews();
        if (currentTab == TAB_FAST_TV) renderFastTvTab();
        else if (currentTab == TAB_VIDEOS) renderVideosTab();
        else if (currentTab == TAB_MUSIC) renderMusicTab();
        else renderMkvToolsTab();
    }

    // --- TAB 1: CANADA & USA FAST IPTV (INCLUDING CITYNEWS 24/7) ---
    private void renderFastTvTab() {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        // Filter chips + Live Refresh + Add Custom Stream
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setPadding(0, 0, 0, dp(8));
        controls.addView(makeChip("All", "ALL", accent, onAccent, surface, fg));
        controls.addView(makeGap(6));
        controls.addView(makeChip("Canada", "CA", accent, onAccent, surface, fg));
        controls.addView(makeGap(6));
        controls.addView(makeChip("USA", "US", accent, onAccent, surface, fg));
        controls.addView(makeGap(6));
        controls.addView(makeChip("Favs", "FAV", accent, onAccent, surface, fg));
        controls.addView(makeGap(6));

        TextView syncBtn = makeText("refresh iptv-org", 13, onAccent);
        syncBtn.setBackgroundColor(accent);
        syncBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshLiveIptvOrg(); }
        });
        controls.addView(syncBtn);

        controls.addView(makeGap(6));
        TextView addBtn = makeText("+ url", 13, fg);
        addBtn.setBackgroundColor(surface);
        addBtn.setPadding(dp(10), dp(7), dp(10), dp(7));
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAddStreamDialog(); }
        });
        controls.addView(addBtn);
        contentHost.addView(controls);

        // Search input
        EditText search = new EditText(this);
        search.setHint("search CityNews 24/7, CBC, ABC, CBS, Bloomberg...");
        search.setText(tvSearch);
        search.setSingleLine(true);
        search.setTextColor(fg);
        search.setHintTextColor(fgSub);
        search.setTypeface(MetroFonts.light(this));
        search.setBackgroundColor(surface);
        search.setPadding(dp(10), dp(7), dp(10), dp(7));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(8);
        search.setLayoutParams(slp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override
            public void afterTextChanged(Editable s) {
                tvSearch = s != null ? s.toString().trim() : "";
                renderFastTvListOnly();
            }
        });
        contentHost.addView(search);

        ScrollView scroll = new ScrollView(this);
        scroll.setTag("tv_scroll");
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout list = new LinearLayout(this);
        list.setTag("tv_list");
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        contentHost.addView(scroll);
        populateFastTvList(list);
    }

    private void renderFastTvListOnly() {
        View v = contentHost.findViewWithTag("tv_list");
        if (v instanceof LinearLayout) {
            populateFastTvList((LinearLayout) v);
        }
    }

    private void populateFastTvList(LinearLayout list) {
        list.removeAllViews();
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        Set<String> favs = IptvRepository.getFavorites(this);
        String q = tvSearch.toLowerCase(Locale.getDefault());

        int shown = 0;
        for (final IptvRepository.Channel ch : liveChannels) {
            if ("CA".equals(tvCountryFilter) && !"CA".equals(ch.country)) continue;
            if ("US".equals(tvCountryFilter) && !"US".equals(ch.country)) continue;
            if ("FAV".equals(tvCountryFilter) && !favs.contains(ch.url)) continue;
            if (q.length() > 0 && !ch.name.toLowerCase(Locale.getDefault()).contains(q)
                    && !ch.group.toLowerCase(Locale.getDefault()).contains(q)) continue;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(surface);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);

            // Country Metro tile badge
            TextView flag = makeText(ch.country, 13, onAccent);
            flag.setBackgroundColor("CA".equals(ch.country) ? 0xFFE51400 : accent);
            flag.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(42), dp(38));
            flp.rightMargin = dp(12);
            flag.setLayoutParams(flp);
            row.addView(flag);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            info.addView(makeText(ch.name, 17, fg));
            info.addView(makeText(ch.group + "   •   HLS LIVE", 12, fgSub));
            row.addView(info);

            final boolean isFav = favs.contains(ch.url);
            MetroGlyphView star = new MetroGlyphView(this,
                    isFav ? MetroGlyphView.GLYPH_STAR : MetroGlyphView.GLYPH_STAR_OUTLINE, isFav ? accent : fgSub);
            star.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
            star.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    IptvRepository.toggleFavorite(MediaHubActivity.this, ch.url);
                    renderFastTvListOnly();
                }
            });
            row.addView(star);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchVideoPlayer(ch.url, ch.name, true, false);
                }
            });
            list.addView(row);
            shown++;
        }
        if (shown == 0) {
            list.addView(makeText("No channels match this filter.", 16, fgSub));
        }
    }

    private void refreshLiveIptvOrg() {
        Toast.makeText(this, "Fetching live CA & US FAST channels from iptv-org...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    List<IptvRepository.Channel> ca = IptvRepository.fetchM3u(IptvRepository.IPTV_ORG_CA_URL, "CA", 80);
                    List<IptvRepository.Channel> us = IptvRepository.fetchM3u(IptvRepository.IPTV_ORG_US_URL, "US", 100);
                    final List<IptvRepository.Channel> merged = new ArrayList<IptvRepository.Channel>();
                    merged.addAll(IptvRepository.loadCustomChannels(MediaHubActivity.this));
                    merged.addAll(IptvRepository.getBuiltInChannels());
                    Set<String> seen = new java.util.HashSet<String>();
                    for (IptvRepository.Channel c : merged) seen.add(c.url);
                    for (IptvRepository.Channel c : ca) if (seen.add(c.url)) merged.add(c);
                    for (IptvRepository.Channel c : us) if (seen.add(c.url)) merged.add(c);
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            liveChannels = merged;
                            Toast.makeText(MediaHubActivity.this,
                                    "Loaded " + merged.size() + " CA/US FAST channels", Toast.LENGTH_SHORT).show();
                            renderContent();
                        }
                    });
                } catch (final Throwable t) {
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MediaHubActivity.this,
                                    "Could not refresh iptv-org (using built-in CA/US lineup)", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void showAddStreamDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(6));
        final EditText nameIn = new EditText(this);
        nameIn.setHint("Channel Name (e.g. CityNews Local)");
        nameIn.setTypeface(MetroFonts.light(this));
        box.addView(nameIn);
        final EditText urlIn = new EditText(this);
        urlIn.setHint("Stream URL (.m3u8 / .mkv / http...)");
        urlIn.setTypeface(MetroFonts.light(this));
        box.addView(urlIn);
        new AlertDialog.Builder(this)
                .setTitle("Add FAST IPTV Stream")
                .setView(box)
                .setPositiveButton("Add", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String n = nameIn.getText().toString().trim();
                        String u = urlIn.getText().toString().trim();
                        if (u.length() == 0) return;
                        IptvRepository.Channel ch = new IptvRepository.Channel(
                                n.length() > 0 ? n : "Custom Stream", u, "CUSTOM", "Custom");
                        IptvRepository.addCustomChannel(MediaHubActivity.this, ch);
                        liveChannels.add(0, ch);
                        renderContent();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // --- TAB 2: VIDEOS (INCLUDING MKV H.265 / H.264) ---
    private void renderVideosTab() {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        contentHost.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (videoList.isEmpty()) {
            list.addView(makeText(
                    "No local videos found in Movies, Download, or DCIM.\nCopy .mkv (H.265/HEVC or H.264) or .mp4 files to storage and reopen.",
                    16, fgSub));
            return;
        }

        for (final VideoItem v : videoList) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(surface);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);

            boolean isMkv = v.path.toLowerCase(Locale.US).endsWith(".mkv");
            TextView badge = makeText(isMkv ? "MKV" : "VID", 12, onAccent);
            badge.setBackgroundColor(accent);
            badge.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(44), dp(38));
            blp.rightMargin = dp(12);
            badge.setLayoutParams(blp);
            row.addView(badge);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            info.addView(makeText(v.title, 17, fg));
            info.addView(makeText((v.sizeBytes / (1024 * 1024)) + " MB   •   " + v.path, 11, fgSub));
            row.addView(info);

            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    launchVideoPlayer(v.path, v.title, false, isMkv);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View view) {
                    showVideoOptionsDialog(v);
                    return true;
                }
            });
            list.addView(row);
        }
    }

    private void showVideoOptionsDialog(final VideoItem v) {
        new AlertDialog.Builder(this)
                .setTitle(v.title)
                .setItems(new String[] {
                    "Play (FFmpeg H.265 / H.264 / MKV Engine)",
                    "Play (Hardware MediaPlayer)",
                    "Inspect Codecs (FFmpeg Probe)",
                    "Remux / Package to .mkv"
                }, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) launchVideoPlayer(v.path, v.title, false, true);
                        else if (which == 1) launchVideoPlayer(v.path, v.title, false, false);
                        else if (which == 2) {
                            String info = FfmpegBridge.isAvailable() ? FfmpegBridge.nativeProbe(v.path) : "FFmpeg unavailable";
                            new AlertDialog.Builder(MediaHubActivity.this)
                                    .setTitle("Codec Probe").setMessage(info).setPositiveButton("OK", null).show();
                        } else if (which == 3) {
                            remuxVideoToMkv(v.path);
                        }
                    }
                }).show();
    }

    // --- TAB 1: MUSIC (WP8 COLLECTION + BACKGROUND MUSIC SERVICE) ---
    private void renderMusicTab() {
        // Recreate on theme / orientation changes; otherwise keep the drill-down state.
        musicView = new MusicCollectionView(this);
        contentHost.addView(musicView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private MetroGlyphView makeBarGlyph(int glyph, int color, final String action) {
        MetroGlyphView g = new MetroGlyphView(this, glyph, color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
        g.setLayoutParams(lp);
        g.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { MusicService.command(MediaHubActivity.this, action); }
        });
        return g;
    }

    private void updateNowPlayingBar() {
        if (nowPlayingBar == null) return;
        MusicService svc = MusicService.get();
        MusicLibrary.Song s = svc != null ? svc.getCurrentSong() : null;
        if (s == null) {
            nowPlayingBar.setVisibility(View.GONE);
            return;
        }
        nowPlayingBar.setVisibility(View.VISIBLE);
        npTitleTv.setText(s.title);
        npArtistTv.setText(s.artist);
        npPlayGlyph.setGlyph(svc.isPlaying() ? MetroGlyphView.GLYPH_PAUSE : MetroGlyphView.GLYPH_PLAY,
                MetroTheme.getPrimaryTextColor(this));
        if (svc.getCurrentArt() != null) {
            npArt.setImageBitmap(svc.getCurrentArt());
            npArtSongId = s.id;
        } else if (npArtSongId != s.id) {
            npArt.setImageDrawable(null);
        }
    }

    // --- TAB 4: MKV / H.265 / H.264 TOOLS ---
    private void renderMkvToolsTab() {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(box);
        contentHost.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        String ver = FfmpegBridge.isAvailable() ? FfmpegBridge.nativeVersion() : "Native FFmpeg library not loaded";
        TextView banner = makeText(ver, 16, onAccent);
        banner.setBackgroundColor(accent);
        banner.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = dp(14);
        banner.setLayoutParams(blp);
        box.addView(banner);

        box.addView(makeText(
                "Bundled Native Codecs (Android 4.2.2 ARMv7 & x86):\n"
                + "• Containers: Matroska (.mkv), MP4/MOV, MPEG-TS, HLS (.m3u8), AVI, FLAC, OGG\n"
                + "• Video Decoders: H.265 (HEVC), H.264 (AVC), MPEG-4, VP8, VP9\n"
                + "• Audio Decoders: AAC, MP3, AC3, Opus, Vorbis, FLAC, PCM\n"
                + "• Matroska Muxer: Lossless H.265/H.264 stream remuxing to .mkv",
                14, fgSub));

        TextView listHdr = makeText("REMUX OR PROBE LOCAL VIDEOS", 13, accent);
        listHdr.setPadding(0, dp(18), 0, dp(8));
        box.addView(listHdr);

        if (videoList.isEmpty()) {
            box.addView(makeText("Add local MP4/MKV/TS videos to storage to probe or remux them to .mkv.", 15, fgSub));
        } else {
            for (final VideoItem v : videoList) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundColor(surface);
                row.setPadding(dp(10), dp(9), dp(10), dp(9));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(6);
                row.setLayoutParams(rlp);

                TextView t = makeText(v.title, 15, fg);
                t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(t);

                TextView probe = makeText("probe", 13, accent);
                probe.setPadding(dp(10), dp(6), dp(10), dp(6));
                probe.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        String info = FfmpegBridge.isAvailable() ? FfmpegBridge.nativeProbe(v.path) : "Unavailable";
                        new AlertDialog.Builder(MediaHubActivity.this).setTitle(v.title).setMessage(info).setPositiveButton("OK", null).show();
                    }
                });
                row.addView(probe);

                TextView mkvBtn = makeText("to .mkv", 13, onAccent);
                mkvBtn.setBackgroundColor(accent);
                mkvBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
                mkvBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { remuxVideoToMkv(v.path); }
                });
                row.addView(mkvBtn);
                box.addView(row);
            }
        }
    }

    private void remuxVideoToMkv(final String srcPath) {
        if (!FfmpegBridge.isAvailable()) {
            Toast.makeText(this, "FFmpeg engine not available", Toast.LENGTH_SHORT).show();
            return;
        }
        File src = new File(srcPath);
        String base = src.getName().replaceAll("\\.[^.]+$", "");
        final File dst = new File(src.getParentFile(), base + "_metro.mkv");
        Toast.makeText(this, "Remuxing to " + dst.getName() + "...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int rc = FfmpegBridge.nativeRemuxToMkv(srcPath, dst.getAbsolutePath());
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(MediaHubActivity.this,
                                rc == 0 ? ("Saved " + dst.getName()) : ("Remux failed (code " + rc + ")"),
                                Toast.LENGTH_LONG).show();
                        videoList = scanVideos();
                        renderContent();
                    }
                });
            }
        }).start();
    }

    private void launchVideoPlayer(String url, String title, boolean isLive, boolean forceFfmpeg) {
        MusicService svc = MusicService.get();
        if (svc != null && svc.isPlaying()) svc.pause();
        Intent i = new Intent(this, VideoPlayerActivity.class);
        i.putExtra(VideoPlayerActivity.EXTRA_URL, url);
        i.putExtra(VideoPlayerActivity.EXTRA_TITLE, title);
        i.putExtra(VideoPlayerActivity.EXTRA_IS_LIVE, isLive);
        i.putExtra(VideoPlayerActivity.EXTRA_FORCE_FFMPEG, forceFfmpeg);
        startActivity(i);
    }

    private List<VideoItem> scanVideos() {
        Map<String, VideoItem> map = new LinkedHashMap<String, VideoItem>();
        Cursor c = null;
        try {
            c = getContentResolver().query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    new String[] {
                        MediaStore.Video.Media.TITLE,
                        MediaStore.Video.Media.DATA,
                        MediaStore.Video.Media.SIZE
                    },
                    null, null, MediaStore.Video.Media.DATE_MODIFIED + " DESC");
            if (c != null) {
                while (c.moveToNext()) {
                    String p = c.getString(1);
                    if (p != null && new File(p).exists()) {
                        map.put(p, new VideoItem(
                                c.getString(0) != null ? c.getString(0) : new File(p).getName(),
                                p, c.getLong(2)));
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        // Direct scan for .mkv / H.265 / .mp4 / .ts files missed by 4.2.2 MediaScanner
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null && ext.exists()) {
            String[] dirs = new String[] { "Movies", "Download", "DCIM", "Videos", "" };
            for (String d : dirs) {
                File dir = d.length() == 0 ? ext : new File(ext, d);
                if (dir.exists() && dir.isDirectory()) {
                    File[] files = dir.listFiles();
                    if (files != null) {
                        for (File f : files) {
                            if (f.isFile()) {
                                String low = f.getName().toLowerCase(Locale.US);
                                if (low.endsWith(".mkv") || low.endsWith(".mp4") || low.endsWith(".hevc")
                                        || low.endsWith(".h265") || low.endsWith(".avi") || low.endsWith(".ts")
                                        || low.endsWith(".webm")) {
                                    if (!map.containsKey(f.getAbsolutePath())) {
                                        map.put(f.getAbsolutePath(), new VideoItem(f.getName(), f.getAbsolutePath(), f.length()));
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return new ArrayList<VideoItem>(map.values());
    }

    private View makeChip(String label, final String key, int accent, int onAccent, int surface, int fg) {
        boolean sel = key.equals(tvCountryFilter);
        TextView tv = makeText(label, 13, sel ? onAccent : fg);
        tv.setBackgroundColor(sel ? accent : surface);
        tv.setPadding(dp(10), dp(7), dp(10), dp(7));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { tvCountryFilter = key; renderContent(); }
        });
        return tv;
    }

    private View makeGap(int dpVal) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpVal), 1));
        return v;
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

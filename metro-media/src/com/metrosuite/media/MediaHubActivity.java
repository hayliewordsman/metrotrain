package com.metrosuite.media;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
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
 * - Pivot 0: Music (MediaStore Audio + persistent Zune/WP8 Now Playing bar)
 * - Pivot 1: Videos (MediaStore + direct .mkv / H.265 / H.264 filesystem scan)
 * - Pivot 2: FAST TV (Canada & USA IPTV featuring CityNews 24/7 + live iptv-org M3U refresh + custom streams)
 * - Pivot 3: MKV Tools (FFmpeg 4.4.5 codec probe + lossless H.264/H.265 Matroska .mkv remuxer)
 */
public class MediaHubActivity extends Activity {

    private static final int TAB_MUSIC = 0;
    private static final int TAB_VIDEOS = 1;
    private static final int TAB_FAST_TV = 2;
    private static final int TAB_MKV_TOOLS = 3;

    private static final class AudioItem {
        final String title, artist, album, path;
        final long durationMs;
        AudioItem(String title, String artist, String album, String path, long dur) {
            this.title = title; this.artist = artist; this.album = album; this.path = path; this.durationMs = dur;
        }
    }

    private static final class VideoItem {
        final String title, path;
        final long sizeBytes;
        VideoItem(String title, String path, long sz) {
            this.title = title; this.path = path; this.sizeBytes = sz;
        }
    }

    private int currentTab = TAB_FAST_TV;
    private String tvCountryFilter = "ALL"; // ALL, CA, US, FAV
    private String tvSearch = "";

    private List<AudioItem> musicList = new ArrayList<AudioItem>();
    private List<VideoItem> videoList = new ArrayList<VideoItem>();
    private List<IptvRepository.Channel> liveChannels = new ArrayList<IptvRepository.Channel>();

    // Persistent Music Player
    private MediaPlayer musicPlayer;
    private int playingMusicIndex = -1;
    private LinearLayout nowPlayingBar;
    private TextView npTitleTv;
    private TextView npPlayPauseBtn;
    private SeekBar npSeekBar;

    private LinearLayout contentHost;
    private TextView tabMusic, tabVideos, tabFastTv, tabMkv;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private final Runnable musicTick = new Runnable() {
        @Override
        public void run() {
            if (musicPlayer != null && npSeekBar != null) {
                try {
                    if (musicPlayer.isPlaying()) {
                        int dur = musicPlayer.getDuration();
                        int pos = musicPlayer.getCurrentPosition();
                        if (dur > 0) npSeekBar.setProgress((pos * 1000) / dur);
                    }
                } catch (Throwable ignored) {}
            }
            uiHandler.postDelayed(this, 600);
        }
    };

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && "com.metrosuite.media.CONTROL".equals(intent.getAction())) {
                String cmd = intent.getStringExtra("cmd");
                if ("play_pause".equals(cmd)) toggleMusicPause();
                else if ("next".equals(cmd)) stepMusic(1);
                else if ("prev".equals(cmd)) stepMusic(-1);
                return;
            }
            buildChrome();
            renderContent();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        reloadLibraries();
        buildChrome();
        renderContent();
        IntentFilter ctrlFilter = new IntentFilter();
        ctrlFilter.addAction(MediaThemeReceiver.ACTION_MEDIA_REFRESH);
        ctrlFilter.addAction("com.metrosuite.media.CONTROL");
        registerReceiver(themeReceiver, ctrlFilter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        uiHandler.post(musicTick);
        buildChrome();
        renderContent();
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(musicTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
        releaseMusicPlayer();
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
        musicList = scanAudio();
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
        TextView hdr = makeText("MUSIC + VIDEOS + FAST TV", 13, accent);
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
        tabFastTv = makeTab("fast tv", TAB_FAST_TV);
        tabVideos = makeTab("videos", TAB_VIDEOS);
        tabMusic = makeTab("music", TAB_MUSIC);
        tabMkv = makeTab("mkv", TAB_MKV_TOOLS);
        pivot.addView(tabFastTv);
        pivot.addView(tabVideos);
        pivot.addView(tabMusic);
        pivot.addView(tabMkv);
        root.addView(pivot);

        contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        contentHost.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(contentHost);

        // Persistent Now Playing Bar (visible when music is active)
        nowPlayingBar = new LinearLayout(this);
        nowPlayingBar.setOrientation(LinearLayout.VERTICAL);
        nowPlayingBar.setBackgroundColor(surface);
        nowPlayingBar.setPadding(dp(12), dp(8), dp(12), dp(8));
        nowPlayingBar.setVisibility(playingMusicIndex >= 0 ? View.VISIBLE : View.GONE);

        LinearLayout npRow = new LinearLayout(this);
        npRow.setOrientation(LinearLayout.HORIZONTAL);
        npRow.setGravity(Gravity.CENTER_VERTICAL);

        String npLabel = (playingMusicIndex >= 0 && playingMusicIndex < musicList.size())
                ? (musicList.get(playingMusicIndex).title + " — " + musicList.get(playingMusicIndex).artist)
                : "";
        npTitleTv = makeText(npLabel, 14, fg);
        npTitleTv.setSingleLine(true);
        npTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        npTitleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        npRow.addView(npTitleTv);

        TextView prevBtn = makeText("‹‹", 18, fg);
        prevBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepMusic(-1); }
        });
        npRow.addView(prevBtn);

        npPlayPauseBtn = makeText((musicPlayer != null && musicPlayer.isPlaying()) ? "pause" : "play", 14, onAccent);
        npPlayPauseBtn.setBackgroundColor(accent);
        npPlayPauseBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        npPlayPauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleMusicPause(); }
        });
        npRow.addView(npPlayPauseBtn);

        TextView nextBtn = makeText("››", 18, fg);
        nextBtn.setPadding(dp(10), dp(4), dp(4), dp(4));
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepMusic(1); }
        });
        npRow.addView(nextBtn);
        nowPlayingBar.addView(npRow);

        npSeekBar = new SeekBar(this);
        npSeekBar.setMax(1000);
        npSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {}
            @Override
            public void onStopTrackingTouch(SeekBar s) {
                if (musicPlayer != null) {
                    try {
                        int dur = musicPlayer.getDuration();
                        if (dur > 0) musicPlayer.seekTo((dur * s.getProgress()) / 1000);
                    } catch (Throwable ignored) {}
                }
            }
        });
        nowPlayingBar.addView(npSeekBar);
        root.addView(nowPlayingBar);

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

        TextView syncBtn = makeText("↻ iptv-org", 13, onAccent);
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
            TextView star = makeText(isFav ? "★" : "☆", 20, isFav ? accent : fgSub);
            star.setPadding(dp(10), dp(4), dp(6), dp(4));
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

    // --- TAB 3: MUSIC (AOSP MEDIASTORE + ZUNE NOW PLAYING) ---
    private void renderMusicTab() {
        int accent = MetroTheme.getAccentColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        contentHost.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (musicList.isEmpty()) {
            list.addView(makeText("No music tracks found on device storage.", 16, fgSub));
            return;
        }
        for (int i = 0; i < musicList.size(); i++) {
            final int idx = i;
            AudioItem a = musicList.get(i);
            boolean active = (idx == playingMusicIndex);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundColor(active ? MetroTheme.withAlpha(accent, 45) : surface);
            row.setPadding(dp(12), dp(9), dp(12), dp(9));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(5);
            row.setLayoutParams(rlp);
            row.addView(makeText(a.title, 17, active ? accent : fg));
            row.addView(makeText(a.artist, 13, fgSub));
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { playMusicAt(idx); }
            });
            list.addView(row);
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

                TextView mkvBtn = makeText("→ .mkv", 13, onAccent);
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
        if (musicPlayer != null && musicPlayer.isPlaying()) {
            try { musicPlayer.pause(); } catch (Throwable ignored) {}
        }
        Intent i = new Intent(this, VideoPlayerActivity.class);
        i.putExtra(VideoPlayerActivity.EXTRA_URL, url);
        i.putExtra(VideoPlayerActivity.EXTRA_TITLE, title);
        i.putExtra(VideoPlayerActivity.EXTRA_IS_LIVE, isLive);
        i.putExtra(VideoPlayerActivity.EXTRA_FORCE_FFMPEG, forceFfmpeg);
        startActivity(i);
    }

    private void playMusicAt(int index) {
        if (index < 0 || index >= musicList.size()) return;
        releaseMusicPlayer();
        AudioItem item = musicList.get(index);
        try {
            musicPlayer = new MediaPlayer();
            musicPlayer.setAudioStreamType(AudioManager.STREAM_MUSIC);
            musicPlayer.setDataSource(item.path);
            musicPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer mp) { stepMusic(1); }
            });
            musicPlayer.prepare();
            musicPlayer.start();
            playingMusicIndex = index;
            if (nowPlayingBar != null) nowPlayingBar.setVisibility(View.VISIBLE);
            if (npTitleTv != null) npTitleTv.setText(item.title + " — " + item.artist);
            if (npPlayPauseBtn != null) npPlayPauseBtn.setText("pause");
            broadcastNowPlaying(item, true);
            renderContent();
        } catch (Throwable t) {
            Toast.makeText(this, "Cannot play " + item.title, Toast.LENGTH_SHORT).show();
        }
    }

    private void broadcastNowPlaying(AudioItem item, boolean playing) {
        if (item == null) return;
        String[] actions = new String[] {
            "com.android.music.metachanged",
            "com.android.music.playstatechanged",
            "com.metrosuite.media.METACHANGED"
        };
        for (String act : actions) {
            Intent i = new Intent(act);
            i.putExtra("track", item.title);
            i.putExtra("artist", item.artist);
            i.putExtra("album", item.album);
            i.putExtra("playing", playing);
            i.putExtra("file_path", item.path);
            sendBroadcast(i);
        }
    }

    private void toggleMusicPause() {
        if (musicPlayer == null) return;
        try {
            boolean nowPlaying;
            if (musicPlayer.isPlaying()) {
                musicPlayer.pause();
                npPlayPauseBtn.setText("play");
                nowPlaying = false;
            } else {
                musicPlayer.start();
                npPlayPauseBtn.setText("pause");
                nowPlaying = true;
            }
            if (playingMusicIndex >= 0 && playingMusicIndex < musicList.size()) {
                broadcastNowPlaying(musicList.get(playingMusicIndex), nowPlaying);
            }
        } catch (Throwable ignored) {}
    }

    private void stepMusic(int delta) {
        if (musicList.isEmpty()) return;
        int next = playingMusicIndex + delta;
        if (next < 0) next = musicList.size() - 1;
        if (next >= musicList.size()) next = 0;
        playMusicAt(next);
    }

    private void releaseMusicPlayer() {
        if (musicPlayer != null) {
            try { musicPlayer.stop(); } catch (Throwable ignored) {}
            try { musicPlayer.release(); } catch (Throwable ignored) {}
            musicPlayer = null;
        }
    }

    private List<AudioItem> scanAudio() {
        List<AudioItem> out = new ArrayList<AudioItem>();
        Cursor c = null;
        try {
            c = getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    new String[] {
                        MediaStore.Audio.Media.TITLE,
                        MediaStore.Audio.Media.ARTIST,
                        MediaStore.Audio.Media.ALBUM,
                        MediaStore.Audio.Media.DATA,
                        MediaStore.Audio.Media.DURATION
                    },
                    MediaStore.Audio.Media.IS_MUSIC + "!=0", null,
                    MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    String path = c.getString(3);
                    if (path != null && new File(path).exists()) {
                        out.add(new AudioItem(
                                c.getString(0) != null ? c.getString(0) : new File(path).getName(),
                                c.getString(1) != null ? c.getString(1) : "Unknown Artist",
                                c.getString(2) != null ? c.getString(2) : "",
                                path, c.getLong(4)));
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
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

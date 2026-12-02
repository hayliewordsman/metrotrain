package com.metrosuite.media;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroGlyphView;
import com.metrosuite.theme.MetroTheme;

import java.util.ArrayList;
import java.util.List;

/**
 * Zune / Windows Phone 8 style full-screen Now Playing: large album art, track / artist / album,
 * seek bar with elapsed and remaining time, shuffle / previous / play-pause / next / repeat,
 * and an "up next" queue. Portrait stacks art over controls; landscape puts art beside them.
 */
public class NowPlayingActivity extends Activity implements MusicService.Listener {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean showQueue = false;
    private boolean userSeeking = false;

    private ImageView artView;
    private FrameLayout artFrame;
    private TextView titleTv, artistTv, albumTv, elapsedTv, remainTv, queueToggle;
    private SeekBar seekBar;
    private MetroGlyphView playGlyph, shuffleGlyph, repeatGlyph;
    private ListView queueList;
    private QueueAdapter queueAdapter;
    private long shownArtSongId = -2;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MusicService.addListener(this);
        refresh();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        MusicService.removeListener(this);
        handler.removeCallbacks(tick);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        shownArtSongId = -2;
        buildUi();
        refresh();
    }

    @Override
    public void onMusicStateChanged() {
        refresh();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private boolean isLandscape() {
        return getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
    }

    private void buildUi() {
        final int bg = MetroTheme.getBackgroundColor(this);
        final int fg = MetroTheme.getPrimaryTextColor(this);
        final int fgSub = MetroTheme.getSecondaryTextColor(this);
        final int accent = MetroTheme.getAccentColor(this);
        final boolean land = isLandscape();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(18), dp(12), dp(18), dp(14));

        // Header
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        MetroGlyphView back = new MetroGlyphView(this, MetroGlyphView.GLYPH_BACK, fg);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(back);
        TextView hdr = makeText("NOW PLAYING", 13, accent);
        hdr.setPadding(dp(8), 0, 0, 0);
        hdr.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(hdr);
        queueToggle = makeText("up next", 16, fgSub);
        queueToggle.setPadding(dp(12), dp(6), dp(4), dp(6));
        queueToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showQueue = !showQueue;
                applyQueueVisibility();
            }
        });
        top.addView(queueToggle);
        root.addView(top);

        // Art (or queue) area
        artFrame = new FrameLayout(this);
        artFrame.setBackgroundColor(accent);
        MetroGlyphView note = new MetroGlyphView(this, MetroGlyphView.GLYPH_MUSIC_NOTE, MetroTheme.contrastTextColor(accent));
        artFrame.addView(note, new FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER));
        artView = new ImageView(this);
        artView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artFrame.addView(artView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        queueList = new ListView(this);
        queueList.setDivider(null);
        queueList.setCacheColorHint(0);
        queueList.setSelector(new ColorDrawable(MetroTheme.withAlpha(accent, 70)));
        queueAdapter = new QueueAdapter();
        queueList.setAdapter(queueAdapter);
        queueList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                MusicService svc = MusicService.get();
                if (svc != null) svc.playAtOrderPosition(position);
            }
        });

        // Info + controls column
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        titleTv = makeText("", land ? 30 : 32, fg);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        artistTv = makeText("", 20, fg);
        artistTv.setSingleLine(true);
        artistTv.setEllipsize(TextUtils.TruncateAt.END);
        albumTv = makeText("", 16, fgSub);
        albumTv.setSingleLine(true);
        albumTv.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(titleTv);
        info.addView(artistTv);
        info.addView(albumTv);

        seekBar = new SeekBar(this);
        styleSeekBar(seekBar, accent, MetroTheme.getElevatedSurfaceColor(this), fg);
        seekBar.setMax(1000);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        sblp.topMargin = dp(16);
        seekBar.setLayoutParams(sblp);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) {
                    MusicService svc = MusicService.get();
                    if (svc != null) {
                        long d = svc.getDurationMs();
                        elapsedTv.setText(MusicLibrary.formatTime(d * p / 1000L));
                        remainTv.setText("-" + MusicLibrary.formatTime(d - d * p / 1000L));
                    }
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { userSeeking = true; }
            @Override
            public void onStopTrackingTouch(SeekBar s) {
                userSeeking = false;
                MusicService svc = MusicService.get();
                if (svc != null) svc.seekTo(svc.getDurationMs() * s.getProgress() / 1000L);
            }
        });
        info.addView(seekBar);

        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        elapsedTv = makeText("0:00", 13, fgSub);
        elapsedTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        remainTv = makeText("-0:00", 13, fgSub);
        times.addView(elapsedTv);
        times.addView(remainTv);
        info.addView(times);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84));
        clp.topMargin = dp(8);
        controls.setLayoutParams(clp);
        shuffleGlyph = addControl(controls, MetroGlyphView.GLYPH_SHUFFLE, fgSub, 44, new Runnable() {
            @Override public void run() {
                MusicService svc = MusicService.get();
                if (svc != null) svc.setShuffle(!svc.isShuffle());
            }
        });
        addControl(controls, MetroGlyphView.GLYPH_PREV, fg, 56, new Runnable() {
            @Override public void run() { MusicService.command(NowPlayingActivity.this, MusicService.ACTION_PREV); }
        });
        playGlyph = addControl(controls, MetroGlyphView.GLYPH_PLAY, fg, 76, new Runnable() {
            @Override public void run() { MusicService.command(NowPlayingActivity.this, MusicService.ACTION_TOGGLE); }
        });
        playGlyph.setBackgroundDrawable(new RingDrawable(fg, dp(2)));
        addControl(controls, MetroGlyphView.GLYPH_NEXT, fg, 56, new Runnable() {
            @Override public void run() { MusicService.command(NowPlayingActivity.this, MusicService.ACTION_NEXT); }
        });
        repeatGlyph = addControl(controls, MetroGlyphView.GLYPH_REPEAT, fgSub, 44, new Runnable() {
            @Override public void run() {
                MusicService svc = MusicService.get();
                if (svc != null) svc.cycleRepeat();
            }
        });
        info.addView(controls);

        if (land) {
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.HORIZONTAL);
            body.setPadding(0, dp(10), 0, 0);
            body.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            int h = getResources().getDisplayMetrics().heightPixels - dp(110);
            int side = Math.min(h, getResources().getDisplayMetrics().widthPixels / 2);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(side, side);
            alp.rightMargin = dp(24);
            FrameLayout left = new FrameLayout(this);
            left.addView(artFrame, new FrameLayout.LayoutParams(side, side));
            body.addView(left, alp);

            LinearLayout right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            right.addView(info);
            right.addView(queueList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            body.addView(right);
            root.addView(body);
            showQueue = true; // landscape always has room for the queue under the controls
        } else {
            int w = getResources().getDisplayMetrics().widthPixels - dp(36);
            int maxSide = getResources().getDisplayMetrics().heightPixels - dp(420);
            int side = Math.max(dp(160), Math.min(w, maxSide));
            FrameLayout area = new FrameLayout(this);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            alp.topMargin = dp(10);
            alp.bottomMargin = dp(16);
            area.setLayoutParams(alp);
            area.addView(artFrame, new FrameLayout.LayoutParams(side, side, Gravity.CENTER_HORIZONTAL | Gravity.TOP));
            area.addView(queueList, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            root.addView(area);
            root.addView(info);
        }
        setContentView(root);
        applyQueueVisibility();
    }

    private void applyQueueVisibility() {
        boolean land = isLandscape();
        queueList.setVisibility(showQueue ? View.VISIBLE : View.GONE);
        if (!land) artFrame.setVisibility(showQueue ? View.GONE : View.VISIBLE);
        queueToggle.setTextColor(showQueue ? MetroTheme.getAccentColor(this) : MetroTheme.getSecondaryTextColor(this));
        queueToggle.setVisibility(land ? View.GONE : View.VISIBLE);
        if (showQueue) scrollQueueToCurrent();
    }

    private void scrollQueueToCurrent() {
        MusicService svc = MusicService.get();
        if (svc != null && queueList != null) {
            final int p = Math.max(0, svc.getPlaybackPosition());
            queueList.post(new Runnable() {
                @Override public void run() { queueList.setSelectionFromTop(p, dp(8)); }
            });
        }
    }

    private MetroGlyphView addControl(LinearLayout row, int glyph, int color, int sizeDp, final Runnable action) {
        MetroGlyphView g = new MetroGlyphView(this, glyph, color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        lp.leftMargin = dp(10);
        lp.rightMargin = dp(10);
        g.setLayoutParams(lp);
        g.setClickable(true);
        g.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        return addAndReturn(row, g);
    }

    private MetroGlyphView addAndReturn(LinearLayout row, MetroGlyphView g) {
        row.addView(g);
        return g;
    }

    private void refresh() {
        MusicService svc = MusicService.get();
        MusicLibrary.Song s = svc != null ? svc.getCurrentSong() : null;
        if (s == null) {
            titleTv.setText("nothing playing");
            artistTv.setText("Pick a song in Music to start.");
            albumTv.setText("");
            artView.setImageDrawable(null);
            shownArtSongId = -1;
            playGlyph.setGlyph(MetroGlyphView.GLYPH_PLAY, MetroTheme.getPrimaryTextColor(this));
            queueAdapter.setSongs(new ArrayList<MusicLibrary.Song>(), -1);
            updateProgress();
            return;
        }
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        titleTv.setText(s.title);
        artistTv.setText(s.artist);
        albumTv.setText(s.album);
        Bitmap art = svc.getCurrentArt();
        if (art != null) {
            artView.setImageBitmap(art);
            shownArtSongId = s.id;
        } else if (shownArtSongId != s.id) {
            artView.setImageDrawable(null);
        }
        playGlyph.setGlyph(svc.isPlaying() ? MetroGlyphView.GLYPH_PAUSE : MetroGlyphView.GLYPH_PLAY, fg);
        shuffleGlyph.setGlyph(MetroGlyphView.GLYPH_SHUFFLE, svc.isShuffle() ? accent : fgSub);
        int rm = svc.getRepeatMode();
        repeatGlyph.setGlyph(rm == MusicService.REPEAT_ONE ? MetroGlyphView.GLYPH_REPEAT_ONE : MetroGlyphView.GLYPH_REPEAT,
                rm == MusicService.REPEAT_OFF ? fgSub : accent);
        int prevCount = queueAdapter.getCount();
        int prevPos = queueAdapter.current;
        queueAdapter.setSongs(svc.getPlaybackOrder(), svc.getPlaybackPosition());
        if (showQueue && (prevCount != queueAdapter.getCount() || prevPos != queueAdapter.current)) {
            scrollQueueToCurrent();
        }
        updateProgress();
    }

    private void updateProgress() {
        if (userSeeking || seekBar == null) return;
        MusicService svc = MusicService.get();
        long d = svc != null ? svc.getDurationMs() : 0L;
        long p = svc != null ? svc.getPositionMs() : 0L;
        seekBar.setProgress(d > 0 ? (int) (p * 1000L / d) : 0);
        elapsedTv.setText(MusicLibrary.formatTime(p));
        remainTv.setText("-" + MusicLibrary.formatTime(Math.max(0, d - p)));
    }

    private final class QueueAdapter extends BaseAdapter {
        private List<MusicLibrary.Song> songs = new ArrayList<MusicLibrary.Song>();
        int current = -1;

        void setSongs(List<MusicLibrary.Song> list, int cur) {
            songs = list;
            current = cur;
            notifyDataSetChanged();
        }

        @Override public int getCount() { return songs.size(); }
        @Override public Object getItem(int i) { return songs.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            LinearLayout row;
            TextView t, a;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                t = (TextView) row.getChildAt(0);
                a = (TextView) row.getChildAt(1);
            } else {
                row = new LinearLayout(NowPlayingActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(6), dp(8), dp(6), dp(8));
                t = makeText("", 19, 0);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                a = makeText("", 13, MetroTheme.getSecondaryTextColor(NowPlayingActivity.this));
                a.setSingleLine(true);
                a.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(t);
                row.addView(a);
            }
            MusicLibrary.Song s = songs.get(i);
            t.setText(s.title);
            t.setTextColor(i == current ? MetroTheme.getAccentColor(NowPlayingActivity.this)
                    : (i < current ? MetroTheme.getSecondaryTextColor(NowPlayingActivity.this)
                    : MetroTheme.getPrimaryTextColor(NowPlayingActivity.this)));
            a.setText(s.artist + "  •  " + MusicLibrary.formatTime(s.durationMs));
            return row;
        }
    }

    /** Flat Metro seek bar: thin track, accent fill, small square thumb. */
    static void styleSeekBar(SeekBar sb, int accent, int track, int thumbColor) {
        Context ctx = sb.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        ColorDrawable bgD = new ColorDrawable(track);
        ClipDrawable fill = new ClipDrawable(new ColorDrawable(accent), Gravity.LEFT, ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(new Drawable[] { bgD, fill });
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        int inset = Math.round(15 * d);
        layers.setLayerInset(0, 0, inset, 0, inset);
        layers.setLayerInset(1, 0, inset, 0, inset);
        sb.setProgressDrawable(layers);
        ShapeDrawable thumb = new ShapeDrawable(new RectShape());
        thumb.getPaint().setColor(thumbColor);
        thumb.setIntrinsicWidth(Math.round(8 * d));
        thumb.setIntrinsicHeight(Math.round(22 * d));
        sb.setThumb(thumb);
        sb.setThumbOffset(Math.round(4 * d));
        sb.setPadding(Math.round(4 * d), 0, Math.round(4 * d), 0);
    }

    /** Thin circular outline behind the play / pause glyph (WP8 app bar button). */
    static final class RingDrawable extends Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        RingDrawable(int color, int stroke) {
            p.setColor(color);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
        }
        @Override
        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float r = Math.min(b.width(), b.height()) / 2f - p.getStrokeWidth();
            c.drawCircle(b.exactCenterX(), b.exactCenterY(), r, p);
        }
        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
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

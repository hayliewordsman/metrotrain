package com.metrosuite.media;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroGlyphView;
import com.metrosuite.theme.MetroTheme;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Windows Phone 8 Music collection: a secondary pivot (artists | albums | songs | playlists |
 * genres) with drill-down into an artist, album, playlist or genre. Everything is queried off
 * the UI thread and shown in recycling ListViews / GridViews so large libraries stay smooth.
 */
public class MusicCollectionView extends LinearLayout implements MusicService.Listener {

    public static final int SUB_ARTISTS = 0;
    public static final int SUB_ALBUMS = 1;
    public static final int SUB_SONGS = 2;
    public static final int SUB_PLAYLISTS = 3;
    public static final int SUB_GENRES = 4;
    private static final String[] SUB_LABELS = { "artists", "albums", "songs", "playlists", "genres" };

    private static final int DRILL_ARTIST = 1, DRILL_ALBUM = 2, DRILL_PLAYLIST = 3, DRILL_GENRE = 4;

    private static final class Drill {
        final int kind;
        final long id;
        final String name, subtitle;
        Drill(int kind, long id, String name, String subtitle) {
            this.kind = kind; this.id = id; this.name = name; this.subtitle = subtitle;
        }
    }

    /** One row in the generic list. */
    private static final class Row {
        static final int SONG = 0, ARTIST = 1, ALBUM = 2, GROUP = 3, ACTIONS = 4, HEADER = 5, EMPTY = 6;
        int type;
        String title = "", subtitle = "";
        MusicLibrary.Song song;
        MusicLibrary.Album album;
        MusicLibrary.Artist artist;
        MusicLibrary.Group group;
        int songIndex = -1;
        String[] actions;
        Runnable[] actionRuns;
    }

    private final Activity activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private static int sSub = SUB_SONGS;
    private final List<Drill> drillStack = new ArrayList<Drill>();
    private final Map<String, Object> cache = new HashMap<String, Object>();
    private int requestGen = 0;
    private LinearLayout subPivot;
    private FrameLayout body;
    private BaseAdapter currentAdapter;

    private final int accent, onAccent, fg, fgSub, surface;

    public MusicCollectionView(Activity activity) {
        super(activity);
        this.activity = activity;
        accent = MetroTheme.getAccentColor(activity);
        onAccent = MetroTheme.contrastTextColor(accent);
        fg = MetroTheme.getPrimaryTextColor(activity);
        fgSub = MetroTheme.getSecondaryTextColor(activity);
        surface = MetroTheme.getSurfaceColor(activity);
        setOrientation(VERTICAL);

        HorizontalScrollView hsv = new HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        subPivot = new LinearLayout(activity);
        subPivot.setOrientation(HORIZONTAL);
        subPivot.setPadding(0, 0, 0, dp(8));
        hsv.addView(subPivot);
        addView(hsv);

        body = new FrameLayout(activity);
        addView(body, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        render();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        MusicService.addListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        MusicService.removeListener(this);
    }

    @Override
    public void onMusicStateChanged() {
        // Re-highlight the playing song.
        if (currentAdapter != null) currentAdapter.notifyDataSetChanged();
    }

    /** Library changed (MediaStore observer / playlist edit). */
    public void reloadLibrary(boolean rerender) {
        cache.clear();
        if (rerender) render();
    }

    /** @return true if a drill-down level was closed. */
    public boolean goBack() {
        if (drillStack.isEmpty()) return false;
        drillStack.remove(drillStack.size() - 1);
        render();
        return true;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private boolean isLandscape() {
        return getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
    }

    // ------------------------------------------------------------------ rendering

    private void render() {
        subPivot.removeAllViews();
        if (drillStack.isEmpty()) {
            for (int i = 0; i < SUB_LABELS.length; i++) {
                final int idx = i;
                TextView tv = makeText(SUB_LABELS[i], 19, i == sSub ? accent : fgSub);
                tv.setPadding(0, dp(2), dp(18), dp(2));
                tv.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) { sSub = idx; render(); }
                });
                subPivot.addView(tv);
            }
        } else {
            final Drill d = drillStack.get(drillStack.size() - 1);
            MetroGlyphView back = new MetroGlyphView(activity, MetroGlyphView.GLYPH_BACK, accent);
            back.setLayoutParams(new LayoutParams(dp(30), dp(30)));
            back.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { goBack(); }
            });
            subPivot.addView(back);
            TextView crumb = makeText(parentLabel(), 17, accent);
            crumb.setPadding(dp(4), dp(2), 0, dp(2));
            crumb.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { goBack(); }
            });
            subPivot.addView(crumb);
        }

        body.removeAllViews();
        currentAdapter = null;
        final String key = cacheKey();
        Object data = cache.get(key);
        if (data == null) {
            TextView wait = makeText("loading...", 18, fgSub);
            wait.setPadding(0, dp(16), 0, 0);
            body.addView(wait);
            final int gen = ++requestGen;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final Object loaded = loadData();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            cache.put(key, loaded);
                            if (gen == requestGen) render();
                        }
                    });
                }
            }, "metro-music-load").start();
            return;
        }
        if (drillStack.isEmpty() && sSub == SUB_ALBUMS) {
            @SuppressWarnings("unchecked")
            List<MusicLibrary.Album> albums = (List<MusicLibrary.Album>) data;
            showAlbumGrid(albums);
        } else {
            @SuppressWarnings("unchecked")
            List<Row> rows = (List<Row>) data;
            showRows(rows);
        }
    }

    private String parentLabel() {
        if (drillStack.size() >= 2) return drillStack.get(drillStack.size() - 2).name.toLowerCase(Locale.getDefault());
        return SUB_LABELS[sSub];
    }

    private String cacheKey() {
        if (drillStack.isEmpty()) return "sub:" + sSub;
        Drill d = drillStack.get(drillStack.size() - 1);
        return "drill:" + d.kind + ":" + d.id;
    }

    /** Runs on a worker thread. */
    private Object loadData() {
        if (drillStack.isEmpty()) {
            switch (sSub) {
                case SUB_ALBUMS: return MusicLibrary.loadAlbums(activity, -1);
                case SUB_ARTISTS: {
                    List<Row> rows = new ArrayList<Row>();
                    for (MusicLibrary.Artist a : MusicLibrary.loadArtists(activity)) {
                        Row r = new Row();
                        r.type = Row.ARTIST;
                        r.artist = a;
                        r.title = a.name.toLowerCase(Locale.getDefault());
                        r.subtitle = plural(a.albumCount, "album") + "  •  " + plural(a.songCount, "song");
                        rows.add(r);
                    }
                    if (rows.isEmpty()) rows.add(empty("No artists found. Copy music to your device storage."));
                    return rows;
                }
                case SUB_PLAYLISTS: {
                    List<Row> rows = new ArrayList<Row>();
                    rows.add(actionsRow(new String[] { "+ new playlist" }, new Runnable[] {
                        new Runnable() { @Override public void run() { promptNewPlaylist(null); } }
                    }));
                    for (MusicLibrary.Group g : MusicLibrary.loadPlaylists(activity)) {
                        Row r = new Row();
                        r.type = Row.GROUP;
                        r.group = g;
                        r.title = g.name.toLowerCase(Locale.getDefault());
                        r.subtitle = plural(g.songCount, "song");
                        rows.add(r);
                    }
                    if (rows.size() == 1) rows.add(empty("No playlists yet. Create one, or long-press any song to add it."));
                    return rows;
                }
                case SUB_GENRES: {
                    List<Row> rows = new ArrayList<Row>();
                    for (MusicLibrary.Group g : MusicLibrary.loadGenres(activity)) {
                        Row r = new Row();
                        r.type = Row.GROUP;
                        r.group = g;
                        r.title = g.name.toLowerCase(Locale.getDefault());
                        r.subtitle = plural(g.songCount, "song");
                        rows.add(r);
                    }
                    if (rows.isEmpty()) rows.add(empty("No genres found."));
                    return rows;
                }
                default: {
                    final List<MusicLibrary.Song> songs = MusicLibrary.loadSongs(activity);
                    return songRows(songs, true, -1);
                }
            }
        }
        Drill d = drillStack.get(drillStack.size() - 1);
        List<MusicLibrary.Song> songs;
        switch (d.kind) {
            case DRILL_ARTIST: songs = MusicLibrary.songsForArtist(activity, d.id); break;
            case DRILL_ALBUM: songs = MusicLibrary.songsForAlbum(activity, d.id); break;
            case DRILL_PLAYLIST: songs = MusicLibrary.songsForPlaylist(activity, d.id); break;
            default: songs = MusicLibrary.songsForGenre(activity, d.id); break;
        }
        List<Row> rows = new ArrayList<Row>();
        Row title = new Row();
        title.type = Row.HEADER;
        title.title = d.name.toLowerCase(Locale.getDefault());
        long total = 0;
        for (MusicLibrary.Song s : songs) total += s.durationMs;
        title.subtitle = (d.subtitle != null && d.subtitle.length() > 0 ? d.subtitle + "  •  " : "")
                + plural(songs.size(), "song") + "  •  " + MusicLibrary.formatTime(total);
        if (d.kind == DRILL_ALBUM) title.album = new MusicLibrary.Album(d.id, d.name, d.subtitle, songs.size());
        rows.add(title);

        if (d.kind == DRILL_ARTIST) {
            // Albums by this artist, then all their songs.
            for (MusicLibrary.Album a : MusicLibrary.loadAlbums(activity, d.id)) {
                Row r = new Row();
                r.type = Row.ALBUM;
                r.album = a;
                r.title = a.name;
                r.subtitle = plural(a.songCount, "song");
                rows.add(r);
            }
        }
        rows.addAll(songRows(songs, false, d.kind == DRILL_PLAYLIST ? d.id : -1));
        return rows;
    }

    private List<Row> songRows(final List<MusicLibrary.Song> songs, boolean topLevel, final long playlistId) {
        List<Row> rows = new ArrayList<Row>();
        if (songs.isEmpty()) {
            rows.add(empty(topLevel ? "No music found on device storage." : "Nothing here yet."));
            return rows;
        }
        rows.add(actionsRow(new String[] { "play all", "shuffle", "add to playlist" }, new Runnable[] {
            new Runnable() { @Override public void run() { playSongs(songs, 0, false); } },
            new Runnable() { @Override public void run() { playSongs(songs, 0, true); } },
            new Runnable() { @Override public void run() { choosePlaylistFor(songs, playlistId); } }
        }));
        for (int i = 0; i < songs.size(); i++) {
            Row r = new Row();
            r.type = Row.SONG;
            r.song = songs.get(i);
            r.songIndex = i;
            r.title = r.song.title;
            r.subtitle = r.song.artist + "  •  " + r.song.album;
            r.group = playlistId >= 0 ? new MusicLibrary.Group(playlistId, "", 0) : null;
            rows.add(r);
        }
        return rows;
    }

    private static String plural(int n, String w) {
        return n + " " + w + (n == 1 ? "" : "s");
    }

    private Row empty(String msg) {
        Row r = new Row();
        r.type = Row.EMPTY;
        r.title = msg;
        return r;
    }

    private Row actionsRow(String[] labels, Runnable[] runs) {
        Row r = new Row();
        r.type = Row.ACTIONS;
        r.actions = labels;
        r.actionRuns = runs;
        return r;
    }

    private List<MusicLibrary.Song> songsOf(List<Row> rows) {
        List<MusicLibrary.Song> out = new ArrayList<MusicLibrary.Song>();
        for (Row r : rows) if (r.type == Row.SONG) out.add(r.song);
        return out;
    }

    private void showRows(final List<Row> rows) {
        ListView lv = new ListView(activity);
        lv.setDivider(null);
        lv.setCacheColorHint(0);
        lv.setFastScrollEnabled(rows.size() > 60);
        lv.setSelector(new ColorDrawable(MetroTheme.withAlpha(accent, 70)));
        final RowAdapter adapter = new RowAdapter(rows);
        currentAdapter = adapter;
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Row r = rows.get(position);
                switch (r.type) {
                    case Row.SONG: playSongs(songsOf(rows), r.songIndex, false); break;
                    case Row.ARTIST:
                        drill(new Drill(DRILL_ARTIST, r.artist.id, r.artist.name, plural(r.artist.albumCount, "album")));
                        break;
                    case Row.ALBUM:
                        drill(new Drill(DRILL_ALBUM, r.album.id, r.album.name, r.album.artist));
                        break;
                    case Row.GROUP:
                        boolean pl = drillStack.isEmpty() && sSub == SUB_PLAYLISTS;
                        drill(new Drill(pl ? DRILL_PLAYLIST : DRILL_GENRE, r.group.id, r.group.name, pl ? "playlist" : "genre"));
                        break;
                }
            }
        });
        lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                Row r = rows.get(position);
                if (r.type == Row.SONG) {
                    showSongMenu(r.song, r.group != null ? r.group.id : -1);
                    return true;
                }
                if (r.type == Row.GROUP && drillStack.isEmpty() && sSub == SUB_PLAYLISTS) {
                    showPlaylistMenu(r.group);
                    return true;
                }
                if (r.type == Row.ALBUM || r.type == Row.ARTIST) {
                    final boolean isAlbum = r.type == Row.ALBUM;
                    final long gid = isAlbum ? r.album.id : r.artist.id;
                    new Thread(new Runnable() {
                        @Override public void run() {
                            final List<MusicLibrary.Song> s = isAlbum ? MusicLibrary.songsForAlbum(activity, gid)
                                    : MusicLibrary.songsForArtist(activity, gid);
                            main.post(new Runnable() { @Override public void run() { showCollectionMenu(s); } });
                        }
                    }).start();
                    return true;
                }
                return false;
            }
        });
        body.addView(lv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void showAlbumGrid(final List<MusicLibrary.Album> albums) {
        if (albums.isEmpty()) {
            body.addView(makeText("No albums found.", 17, fgSub));
            return;
        }
        final int cols = isLandscape() ? 5 : 3;
        final int gap = dp(10);
        final int w = (getResources().getDisplayMetrics().widthPixels - dp(32) - gap * (cols - 1)) / cols;
        GridView grid = new GridView(activity);
        grid.setNumColumns(cols);
        grid.setHorizontalSpacing(gap);
        grid.setVerticalSpacing(dp(14));
        grid.setCacheColorHint(0);
        grid.setSelector(new ColorDrawable(MetroTheme.withAlpha(accent, 70)));
        grid.setDrawSelectorOnTop(true);
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return albums.size(); }
            @Override public Object getItem(int i) { return albums.get(i); }
            @Override public long getItemId(int i) { return albums.get(i).id; }
            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                LinearLayout cell;
                ImageView art;
                TextView name, artist;
                if (convert instanceof LinearLayout) {
                    cell = (LinearLayout) convert;
                    art = (ImageView) ((FrameLayout) cell.getChildAt(0)).getChildAt(1);
                    name = (TextView) cell.getChildAt(1);
                    artist = (TextView) cell.getChildAt(2);
                } else {
                    cell = new LinearLayout(activity);
                    cell.setOrientation(VERTICAL);
                    FrameLayout tile = new FrameLayout(activity);
                    tile.setBackgroundColor(accent);
                    tile.addView(new MetroGlyphView(activity, MetroGlyphView.GLYPH_MUSIC_NOTE, onAccent),
                            new FrameLayout.LayoutParams(w / 3, w / 3, Gravity.CENTER));
                    art = new ImageView(activity);
                    art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    tile.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    cell.addView(tile, new LayoutParams(w, w));
                    name = makeText("", 15, fg);
                    name.setSingleLine(true);
                    name.setEllipsize(TextUtils.TruncateAt.END);
                    name.setPadding(0, dp(4), 0, 0);
                    artist = makeText("", 12, fgSub);
                    artist.setSingleLine(true);
                    artist.setEllipsize(TextUtils.TruncateAt.END);
                    cell.addView(name, new LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT));
                    cell.addView(artist, new LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                MusicLibrary.Album a = albums.get(i);
                name.setText(a.name.toLowerCase(Locale.getDefault()));
                artist.setText(a.artist);
                MusicLibrary.loadArtAsync(activity, a.id, null, w, art);
                return cell;
            }
        };
        currentAdapter = adapter;
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                MusicLibrary.Album a = albums.get(position);
                drill(new Drill(DRILL_ALBUM, a.id, a.name, a.artist));
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                final long aid = albums.get(position).id;
                new Thread(new Runnable() {
                    @Override public void run() {
                        final List<MusicLibrary.Song> s = MusicLibrary.songsForAlbum(activity, aid);
                        main.post(new Runnable() { @Override public void run() { showCollectionMenu(s); } });
                    }
                }).start();
                return true;
            }
        });
        body.addView(grid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void drill(Drill d) {
        drillStack.add(d);
        render();
    }

    private final class RowAdapter extends BaseAdapter {
        private final List<Row> rows;
        RowAdapter(List<Row> rows) { this.rows = rows; }
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 7; }
        @Override public int getItemViewType(int i) { return rows.get(i).type; }
        @Override public boolean isEnabled(int i) {
            int t = rows.get(i).type;
            return t != Row.ACTIONS && t != Row.HEADER && t != Row.EMPTY;
        }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            Row r = rows.get(i);
            switch (r.type) {
                case Row.ACTIONS: return actionsView(r);
                case Row.HEADER: return headerView(r);
                case Row.EMPTY: {
                    TextView t = makeText(r.title, 16, fgSub);
                    t.setPadding(0, dp(14), 0, dp(14));
                    return t;
                }
                case Row.ALBUM: return albumRowView(r, convert);
                default: return textRowView(r, convert);
            }
        }
    }

    private View textRowView(Row r, View convert) {
        LinearLayout row;
        TextView t, s;
        if (convert instanceof LinearLayout && "text".equals(convert.getTag())) {
            row = (LinearLayout) convert;
            t = (TextView) row.getChildAt(0);
            s = (TextView) row.getChildAt(1);
        } else {
            row = new LinearLayout(activity);
            row.setTag("text");
            row.setOrientation(VERTICAL);
            t = makeText("", 19, fg);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            s = makeText("", 13, fgSub);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(t);
            row.addView(s);
        }
        boolean big = r.type == Row.ARTIST || r.type == Row.GROUP;
        row.setPadding(dp(2), dp(big ? 8 : 7), dp(2), dp(big ? 8 : 7));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, big ? 26 : 19);
        t.setText(r.title);
        s.setText(r.subtitle);
        boolean playing = false;
        if (r.type == Row.SONG) {
            MusicService svc = MusicService.get();
            MusicLibrary.Song cur = svc != null ? svc.getCurrentSong() : null;
            playing = cur != null && cur.id == r.song.id;
        }
        t.setTextColor(playing ? accent : fg);
        return row;
    }

    private View albumRowView(Row r, View convert) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        FrameLayout tile = new FrameLayout(activity);
        tile.setBackgroundColor(accent);
        ImageView art = new ImageView(activity);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LayoutParams tlp = new LayoutParams(dp(64), dp(64));
        tlp.rightMargin = dp(12);
        row.addView(tile, tlp);
        MusicLibrary.loadArtAsync(activity, r.album.id, null, dp(64), art);
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(VERTICAL);
        TextView t = makeText(r.title.toLowerCase(Locale.getDefault()), 20, fg);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(t);
        col.addView(makeText(r.subtitle, 13, fgSub));
        row.addView(col);
        return row;
    }

    private View headerView(Row r) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(2), 0, dp(10));
        if (r.album != null) {
            FrameLayout tile = new FrameLayout(activity);
            tile.setBackgroundColor(accent);
            tile.addView(new MetroGlyphView(activity, MetroGlyphView.GLYPH_MUSIC_NOTE, onAccent),
                    new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
            ImageView art = new ImageView(activity);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LayoutParams tlp = new LayoutParams(dp(120), dp(120));
            tlp.rightMargin = dp(16);
            row.addView(tile, tlp);
            MusicLibrary.loadArtAsync(activity, r.album.id, null, dp(120), art);
        }
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(VERTICAL);
        TextView t = makeText(r.title, 34, fg);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(t);
        col.addView(makeText(r.subtitle, 14, fgSub));
        row.addView(col, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private View actionsView(Row r) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(HORIZONTAL);
        row.setPadding(0, dp(2), 0, dp(10));
        for (int i = 0; i < r.actions.length; i++) {
            final Runnable run = r.actionRuns[i];
            TextView b = makeText(r.actions[i], 14, i == 0 ? onAccent : fg);
            b.setBackgroundColor(i == 0 ? accent : surface);
            b.setPadding(dp(14), dp(8), dp(14), dp(8));
            b.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { run.run(); }
            });
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            row.addView(b, lp);
        }
        return row;
    }

    // ------------------------------------------------------------------ actions

    private void playSongs(List<MusicLibrary.Song> songs, int index, boolean shuffle) {
        if (songs.isEmpty()) return;
        // A tapped song always plays first; the user's shuffle preference orders the rest.
        MusicService.playQueue(activity, songs, index, shuffle);
        activity.startActivity(new Intent(activity, NowPlayingActivity.class));
    }

    private void showSongMenu(final MusicLibrary.Song song, final long playlistId) {
        List<String> items = new ArrayList<String>();
        final List<Runnable> runs = new ArrayList<Runnable>();
        items.add("play next");
        runs.add(new Runnable() { @Override public void run() {
            MusicService svc = MusicService.get();
            if (svc != null) svc.playNext(song);
            else MusicService.playQueue(activity, java.util.Collections.singletonList(song), 0, false);
            toast("Playing next: " + song.title);
        } });
        items.add("add to now playing");
        runs.add(new Runnable() { @Override public void run() {
            MusicService svc = MusicService.get();
            if (svc != null) svc.enqueue(java.util.Collections.singletonList(song));
            else MusicService.playQueue(activity, java.util.Collections.singletonList(song), 0, false);
            toast("Added to now playing");
        } });
        items.add("add to playlist...");
        runs.add(new Runnable() { @Override public void run() {
            choosePlaylistFor(java.util.Collections.singletonList(song), playlistId);
        } });
        if (playlistId >= 0) {
            items.add("remove from playlist");
            runs.add(new Runnable() { @Override public void run() {
                MusicLibrary.removeFromPlaylist(activity, playlistId, song.id);
                reloadLibrary(true);
            } });
        }
        items.add("go to album");
        runs.add(new Runnable() { @Override public void run() {
            drill(new Drill(DRILL_ALBUM, song.albumId, song.album, song.artist));
        } });
        items.add("go to artist");
        runs.add(new Runnable() { @Override public void run() {
            drill(new Drill(DRILL_ARTIST, song.artistId, song.artist, ""));
        } });
        new AlertDialog.Builder(activity)
                .setTitle(song.title)
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { runs.get(which).run(); }
                }).show();
    }

    private void showCollectionMenu(final List<MusicLibrary.Song> songs) {
        if (songs.isEmpty()) return;
        new AlertDialog.Builder(activity)
                .setItems(new String[] { "play", "shuffle", "add to now playing", "add to playlist..." },
                        new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) playSongs(songs, 0, false);
                        else if (which == 1) playSongs(songs, 0, true);
                        else if (which == 2) {
                            MusicService svc = MusicService.get();
                            if (svc != null) svc.enqueue(songs); else MusicService.playQueue(activity, songs, 0, false);
                            toast("Added " + plural(songs.size(), "song"));
                        } else choosePlaylistFor(songs, -1);
                    }
                }).show();
    }

    private void showPlaylistMenu(final MusicLibrary.Group g) {
        new AlertDialog.Builder(activity)
                .setTitle(g.name)
                .setItems(new String[] { "play", "shuffle", "rename", "delete" }, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which <= 1) {
                            final boolean sh = which == 1;
                            new Thread(new Runnable() {
                                @Override public void run() {
                                    final List<MusicLibrary.Song> s = MusicLibrary.songsForPlaylist(activity, g.id);
                                    main.post(new Runnable() { @Override public void run() { playSongs(s, 0, sh); } });
                                }
                            }).start();
                        } else if (which == 2) {
                            promptName("Rename playlist", g.name, new NameCallback() {
                                @Override public void onName(String name) {
                                    MusicLibrary.renamePlaylist(activity, g.id, name);
                                    reloadLibrary(true);
                                }
                            });
                        } else {
                            new AlertDialog.Builder(activity)
                                    .setTitle("Delete " + g.name + "?")
                                    .setMessage("The songs stay in your collection.")
                                    .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface dd, int w) {
                                            MusicLibrary.deletePlaylist(activity, g.id);
                                            reloadLibrary(true);
                                        }
                                    })
                                    .setNegativeButton("Cancel", null).show();
                        }
                    }
                }).show();
    }

    private void choosePlaylistFor(final List<MusicLibrary.Song> songs, final long excludeId) {
        final List<MusicLibrary.Group> lists = MusicLibrary.loadPlaylists(activity);
        final List<MusicLibrary.Group> targets = new ArrayList<MusicLibrary.Group>();
        List<String> names = new ArrayList<String>();
        names.add("+ new playlist...");
        for (MusicLibrary.Group g : lists) {
            if (g.id == excludeId) continue;
            targets.add(g);
            names.add(g.name);
        }
        new AlertDialog.Builder(activity)
                .setTitle("Add " + plural(songs.size(), "song") + " to")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            promptNewPlaylist(songs);
                        } else {
                            MusicLibrary.Group g = targets.get(which - 1);
                            int n = MusicLibrary.addToPlaylist(activity, g.id, songs);
                            toast("Added " + plural(n, "song") + " to " + g.name);
                            reloadLibrary(false);
                        }
                    }
                }).show();
    }

    private void promptNewPlaylist(final List<MusicLibrary.Song> songsOrNull) {
        promptName("New playlist", "", new NameCallback() {
            @Override
            public void onName(String name) {
                long id = MusicLibrary.createPlaylist(activity, name);
                if (id < 0) {
                    toast("Could not create playlist");
                    return;
                }
                if (songsOrNull != null) MusicLibrary.addToPlaylist(activity, id, songsOrNull);
                toast("Created " + name);
                reloadLibrary(true);
            }
        });
    }

    private interface NameCallback { void onName(String name); }

    private void promptName(String title, String initial, final NameCallback cb) {
        final EditText in = new EditText(activity);
        in.setSingleLine(true);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        in.setTypeface(MetroFonts.light(activity));
        in.setText(initial);
        in.setSelection(in.getText().length());
        FrameLayout wrap = new FrameLayout(activity);
        wrap.setPadding(dp(18), dp(8), dp(18), dp(4));
        wrap.addView(in);
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = in.getText().toString().trim();
                        if (n.length() > 0) cb.onName(n);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void toast(String s) {
        Toast.makeText(activity, s, Toast.LENGTH_SHORT).show();
    }

    private TextView makeText(String s, int sp, int col) {
        TextView tv = new TextView(activity);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(col);
        tv.setTypeface(MetroFonts.light(activity));
        return tv;
    }
}

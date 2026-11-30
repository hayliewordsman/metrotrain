package com.metrosuite.media;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * FAST IPTV catalog for Canada & USA (featuring CityNews 24/7) sourced from FOSS iptv-org/iptv,
 * with live M3U/M3U8 refresh using Android 4.2.2 TLSv1.2 socket enabling, favorites, and custom streams.
 */
public final class IptvRepository {

    public static final String IPTV_ORG_CA_URL = "https://iptv-org.github.io/iptv/countries/ca.m3u";
    public static final String IPTV_ORG_US_URL = "https://iptv-org.github.io/iptv/countries/us.m3u";

    private static final String PREFS = "metro_media_iptv";
    private static final String KEY_FAVS = "iptv_fav_urls";
    private static final String KEY_CUSTOM = "iptv_custom_json";

    public static final class Channel {
        public final String name;
        public final String url;
        public final String country; // "CA" or "US" or "CUSTOM"
        public final String group;

        public Channel(String name, String url, String country, String group) {
            this.name = name;
            this.url = url;
            this.country = country;
            this.group = group != null && group.length() > 0 ? group : "FAST TV";
        }
    }

    private IptvRepository() {}

    /** Curated, working Canada & USA FAST IPTV lineup with CityNews 24/7 featured first. */
    public static List<Channel> getBuiltInChannels() {
        List<Channel> list = new ArrayList<Channel>();
        // --- CANADA (CityNews 24/7 + Canadian FAST / FTA) ---
        list.add(new Channel("CityNews 24/7 Toronto", "https://citynewsregional.akamaized.net/hls/live/1024052/Regional_Live_7/master.m3u8", "CA", "News"));
        list.add(new Channel("CityNews 24/7 Vancouver", "https://citynewsregional.akamaized.net/hls/live/1024054/Regional_Live_9/master.m3u8", "CA", "News"));
        list.add(new Channel("CityNews 24/7 Calgary", "https://citynewsregional.akamaized.net/hls/live/1024053/Regional_Live_8/master.m3u8", "CA", "News"));
        list.add(new Channel("CityNews 24/7 Edmonton", "https://citynewsregional.akamaized.net/hls/live/1024053/Regional_Live_8/Video-2Mbps.m3u8", "CA", "News"));
        list.add(new Channel("CBC News Network", "https://aka-live1050.delivery.roku.com/0c24a9ef-e9c3-485c-bf68-3f1ae5ef3e85/t2-origin/out/v1/live.m3u8", "CA", "News"));
        list.add(new Channel("CPAC English", "https://d7z3qjdsxbwoq.cloudfront.net/groupa/live/f9809cea-1e07-47cd-a94d-2ddd3e1351db/live.isml/.m3u8", "CA", "News"));
        list.add(new Channel("The Weather Network (CA)", "https://jmp2.uk/plu-63da370e2e477400081cf8b6.m3u8", "CA", "Weather"));
        list.add(new Channel("CTV Toronto CFTO-DT", "http://stream.cammonitorplus.net/1712/index.m3u8", "CA", "General"));
        list.add(new Channel("CTV 2 Atlantic", "http://stream.cammonitorplus.net/1731/index.m3u8", "CA", "General"));
        list.add(new Channel("PBS Travel (CA/US)", "https://d3hqevbyoxtkoi.cloudfront.net/PBS_Travel.m3u8", "CA", "Lifestyle"));
        list.add(new Channel("Pluto TV Classic TV Variety CA", "https://jmp2.uk/plu-68d25c623175a2780d051d3a.m3u8", "CA", "Classic"));
        list.add(new Channel("Pluto TV Crime Drama CA", "https://jmp2.uk/plu-696e61287d2afdec4ff2cb75.m3u8", "CA", "Classic"));
        list.add(new Channel("Classic TV: Families CA", "https://jmp2.uk/plu-62e91af00c43540007f2bb43.m3u8", "CA", "Classic"));

        // --- USA FAST Channels ---
        list.add(new Channel("ABC News Live (720p)", "https://abcnews-streams.akamaized.net/hls/live/2023561/abcnewshudson2/master.m3u8", "US", "News"));
        list.add(new Channel("ABC News Live 1 (1080p)", "https://abcnews-livestreams.akamaized.net/out/v1/42a9b78d0a1f4b6599bbdfb1ae512bc4/abcn-live-01-cmaf-manifest/abcn-live-01-index.m3u8", "US", "News"));
        list.add(new Channel("CBS News 24/7", "https://jmp2.uk/plu-6350fdd266e9ea0007bedec5.m3u8", "US", "News"));
        list.add(new Channel("CBS News Bay Area", "https://cbsn-sf.cbsnstream.cbsnews.com/out/v1/dac63c1abb3f4a2dac9f508f44bb072a/master.m3u8", "US", "News"));
        list.add(new Channel("CBS News Chicago", "https://cbsn-chi.cbsnstream.cbsnews.com/out/v1/b2fc0d5715d54908adf07f97d2616646/master.m3u8", "US", "News"));
        list.add(new Channel("CBS News Boston", "https://cbsn-bos.cbsnstream.cbsnews.com/out/v1/589d66ec6eb8434c96c28de0370d1326/master.m3u8", "US", "News"));
        list.add(new Channel("Bloomberg Originals", "https://86fdc85a.wurl.com/master/f36d25e7e52f1ba8d7e56eb859c636563214f541/TEctZ2JfQmxvb21iZXJnT3JpZ2luYWxzX0hMUw/playlist.m3u8", "US", "Business"));
        list.add(new Channel("Bloomberg TV Live", "https://bloomberg.com/media-manifest/streams/us-event.m3u8", "US", "Business"));
        list.add(new Channel("AccuWeather NOW", "https://cdn-ue1-prod.tsv2.amagi.tv/linear/amg00684-accuweather-accuweather-plex/playlist.m3u8", "US", "Weather"));
        list.add(new Channel("Bon Appetit", "https://bonappetit-samsung.amagi.tv/playlist.m3u8", "US", "Lifestyle"));
        list.add(new Channel("30A TV Classic Movies", "https://30a-tv.com/feeds/pzaz/30atvmovies.m3u8", "US", "Movies"));
        list.add(new Channel("48 Hours FAST", "https://dai.google.com/linear/hls/event/JUr94WL2QAiVpGNHY5n5dA/master.m3u8", "US", "Series"));
        list.add(new Channel("00s Replay Movies", "https://jmp2.uk/plu-62ba60f059624e000781c436.m3u8", "US", "Movies"));
        return list;
    }

    public static List<Channel> loadCustomChannels(Context ctx) {
        List<Channel> out = new ArrayList<Channel>();
        String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CUSTOM, null);
        if (raw == null) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Channel(
                        o.optString("name", "Stream"),
                        o.optString("url", ""),
                        o.optString("country", "CUSTOM"),
                        o.optString("group", "Custom")));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void addCustomChannel(Context ctx, Channel ch) {
        List<Channel> list = loadCustomChannels(ctx);
        list.add(0, ch);
        JSONArray arr = new JSONArray();
        for (Channel c : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("name", c.name);
                o.put("url", c.url);
                o.put("country", c.country);
                o.put("group", c.group);
            } catch (Throwable ignored) {}
            arr.put(o);
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_CUSTOM, arr.toString()).commit();
    }

    public static Set<String> getFavorites(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> s = sp.getStringSet(KEY_FAVS, null);
        return s != null ? new HashSet<String>(s) : new HashSet<String>();
    }

    public static boolean toggleFavorite(Context ctx, String url) {
        Set<String> favs = getFavorites(ctx);
        boolean now;
        if (favs.contains(url)) {
            favs.remove(url);
            now = false;
        } else {
            favs.add(url);
            now = true;
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_FAVS, favs).commit();
        return now;
    }

    /** Downloads and parses an M3U/M3U8 playlist with Android 4.2.2 TLSv1.2 support. */
    public static List<Channel> fetchM3u(String m3uUrl, String countryTag, int maxChannels) throws Exception {
        List<Channel> out = new ArrayList<Channel>();
        HttpURLConnection conn = (HttpURLConnection) new URL(m3uUrl).openConnection();
        if (conn instanceof HttpsURLConnection) {
            try {
                ((HttpsURLConnection) conn).setSSLSocketFactory(new Tls12SocketFactory());
            } catch (Throwable ignored) {}
        }
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(12000);
        conn.setRequestProperty("User-Agent", "MetroMedia/1.0 (Android 4.2.2)");
        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
        String line;
        String pendingName = null;
        String pendingGroup = "FAST TV";
        while ((line = br.readLine()) != null && out.size() < maxChannels) {
            line = line.trim();
            if (line.length() == 0) continue;
            if (line.startsWith("#EXTINF")) {
                pendingGroup = extractAttr(line, "group-title");
                int comma = line.lastIndexOf(',');
                pendingName = (comma >= 0 && comma < line.length() - 1)
                        ? line.substring(comma + 1).trim() : "Live Channel";
            } else if (!line.startsWith("#") && (line.startsWith("http://") || line.startsWith("https://"))) {
                if (pendingName == null) pendingName = "Stream " + (out.size() + 1);
                out.add(new Channel(pendingName, line, countryTag, pendingGroup));
                pendingName = null;
            }
        }
        br.close();
        conn.disconnect();
        return out;
    }

    private static String extractAttr(String line, String attr) {
        String key = attr + "=\"";
        int idx = line.indexOf(key);
        if (idx < 0) return "FAST TV";
        int start = idx + key.length();
        int end = line.indexOf('"', start);
        if (end > start) return line.substring(start, end);
        return "FAST TV";
    }

    /** Enables TLSv1.2 on Android 4.2.2 OpenSSL sockets for modern HTTPS IPTV endpoints. */
    private static final class Tls12SocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;

        Tls12SocketFactory() throws Exception {
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, null, null);
            this.delegate = sc.getSocketFactory();
        }

        private Socket patch(Socket s) {
            if (s instanceof SSLSocket) {
                try {
                    ((SSLSocket) s).setEnabledProtocols(new String[] { "TLSv1.2", "TLSv1.1", "TLSv1" });
                } catch (Throwable ignored) {}
            }
            return s;
        }

        @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
        @Override public Socket createSocket(Socket s, String h, int p, boolean a) throws java.io.IOException { return patch(delegate.createSocket(s, h, p, a)); }
        @Override public Socket createSocket(String h, int p) throws java.io.IOException { return patch(delegate.createSocket(h, p)); }
        @Override public Socket createSocket(String h, int p, InetAddress lh, int lp) throws java.io.IOException { return patch(delegate.createSocket(h, p, lh, lp)); }
        @Override public Socket createSocket(InetAddress h, int p) throws java.io.IOException { return patch(delegate.createSocket(h, p)); }
        @Override public Socket createSocket(InetAddress a, int p, InetAddress la, int lp) throws java.io.IOException { return patch(delegate.createSocket(a, p, la, lp)); }
    }
}

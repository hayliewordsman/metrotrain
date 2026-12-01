package com.metrosuite.maps;

import com.metrosuite.theme.MetroHttp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Open-source geocoding (Nominatim / OSM) and turn-by-turn routing (OSRM)
 * over Android 4.2.2 TLSv1.2 HTTP.
 */
public final class RoutingEngine {

    public static final String PROFILE_DRIVING = "driving";
    public static final String PROFILE_WALKING = "foot";
    public static final String PROFILE_CYCLING = "bike";

    public static final class GeoPoint {
        public final double lat;
        public final double lon;

        public GeoPoint(double lat, double lon) {
            this.lat = lat;
            this.lon = lon;
        }
    }

    public static final class PlaceResult {
        public final String displayName;
        public final String shortName;
        public final double lat;
        public final double lon;

        public PlaceResult(String displayName, double lat, double lon) {
            this.displayName = displayName != null ? displayName : "";
            int comma = this.displayName.indexOf(',');
            this.shortName = comma > 0 ? this.displayName.substring(0, comma).trim() : this.displayName;
            this.lat = lat;
            this.lon = lon;
        }
    }

    public static final class NavStep {
        public final String instruction;
        public final String roadName;
        public final double distanceMeters;
        public final double durationSeconds;
        public final double lat;
        public final double lon;

        public NavStep(String instruction, String roadName, double distanceMeters,
                       double durationSeconds, double lat, double lon) {
            this.instruction = instruction;
            this.roadName = roadName;
            this.distanceMeters = distanceMeters;
            this.durationSeconds = durationSeconds;
            this.lat = lat;
            this.lon = lon;
        }
    }

    public static final class RouteResult {
        public final String profile;
        public final double totalDistanceMeters;
        public final double totalDurationSeconds;
        public final List<GeoPoint> polyline;
        public final List<NavStep> steps;
        public final boolean offlineDirect;

        public RouteResult(String profile, double totalDistanceMeters, double totalDurationSeconds,
                           List<GeoPoint> polyline, List<NavStep> steps, boolean offlineDirect) {
            this.profile = profile;
            this.totalDistanceMeters = totalDistanceMeters;
            this.totalDurationSeconds = totalDurationSeconds;
            this.polyline = polyline;
            this.steps = steps;
            this.offlineDirect = offlineDirect;
        }
    }

    private RoutingEngine() {}

    public static List<PlaceResult> searchPlaces(String query) throws Exception {
        List<PlaceResult> results = new ArrayList<PlaceResult>();
        if (query == null || query.trim().length() == 0) return results;
        String url = "https://nominatim.openstreetmap.org/search?format=json&limit=8&q="
                + URLEncoder.encode(query.trim(), "UTF-8");
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Accept", "application/json");
        MetroHttp.Response resp = MetroHttp.get(url, headers, 15000);
        if (!resp.isOk()) {
            throw new Exception("Search HTTP " + resp.code);
        }
        JSONArray arr = new JSONArray(resp.body);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            results.add(new PlaceResult(
                    o.optString("display_name", "Location"),
                    o.optDouble("lat", 0.0),
                    o.optDouble("lon", 0.0)));
        }
        return results;
    }

    public static RouteResult computeRoute(double startLat, double startLon,
                                           double endLat, double endLon,
                                           String profile, boolean offlineOnly) throws Exception {
        if (offlineOnly) {
            return buildOfflineDirectRoute(startLat, startLon, endLat, endLon, profile);
        }
        String p = profile != null ? profile : PROFILE_DRIVING;
        String coords = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", startLon, startLat, endLon, endLat);
        String url = "https://router.project-osrm.org/route/v1/" + p + "/" + coords
                + "?overview=full&geometries=geojson&steps=true";
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Accept", "application/json");
        MetroHttp.Response resp = MetroHttp.get(url, headers, 18000);
        if (!resp.isOk()) {
            throw new Exception("Routing HTTP " + resp.code);
        }
        JSONObject root = new JSONObject(resp.body);
        JSONArray routes = root.optJSONArray("routes");
        if (routes == null || routes.length() == 0) {
            throw new Exception("No route found between points");
        }
        JSONObject r0 = routes.getJSONObject(0);
        double dist = r0.optDouble("distance", 0);
        double dur = r0.optDouble("duration", 0);

        List<GeoPoint> poly = new ArrayList<GeoPoint>();
        JSONObject geom = r0.optJSONObject("geometry");
        if (geom != null) {
            JSONArray cArr = geom.optJSONArray("coordinates");
            if (cArr != null) {
                for (int i = 0; i < cArr.length(); i++) {
                    JSONArray pt = cArr.getJSONArray(i);
                    poly.add(new GeoPoint(pt.getDouble(1), pt.getDouble(0)));
                }
            }
        }

        List<NavStep> steps = new ArrayList<NavStep>();
        JSONArray legs = r0.optJSONArray("legs");
        if (legs != null) {
            for (int l = 0; l < legs.length(); l++) {
                JSONArray stArr = legs.getJSONObject(l).optJSONArray("steps");
                if (stArr == null) continue;
                for (int s = 0; s < stArr.length(); s++) {
                    JSONObject st = stArr.getJSONObject(s);
                    String road = st.optString("name", "");
                    double sDist = st.optDouble("distance", 0);
                    double sDur = st.optDouble("duration", 0);
                    JSONObject man = st.optJSONObject("maneuver");
                    String type = man != null ? man.optString("type", "continue") : "continue";
                    String mod = man != null ? man.optString("modifier", "") : "";
                    double mLat = startLat;
                    double mLon = startLon;
                    if (man != null) {
                        JSONArray loc = man.optJSONArray("location");
                        if (loc != null && loc.length() >= 2) {
                            mLon = loc.getDouble(0);
                            mLat = loc.getDouble(1);
                        }
                    }
                    String instr = formatManeuver(type, mod, road);
                    steps.add(new NavStep(instr, road, sDist, sDur, mLat, mLon));
                }
            }
        }
        return new RouteResult(p, dist, dur, poly, steps, false);
    }

    public static RouteResult buildOfflineDirectRoute(double startLat, double startLon,
                                                      double endLat, double endLon, String profile) {
        double dist = haversineMeters(startLat, startLon, endLat, endLon);
        double speedMps = PROFILE_WALKING.equals(profile) ? 1.4 : (PROFILE_CYCLING.equals(profile) ? 4.5 : 13.8);
        double dur = dist / speedMps;
        List<GeoPoint> poly = new ArrayList<GeoPoint>();
        poly.add(new GeoPoint(startLat, startLon));
        poly.add(new GeoPoint(endLat, endLon));
        List<NavStep> steps = new ArrayList<NavStep>();
        steps.add(new NavStep("Head " + bearingCardinal(startLat, startLon, endLat, endLon) + " toward destination (offline direct)",
                "Direct Bearing", dist, dur, startLat, startLon));
        steps.add(new NavStep("Arrive at destination", "", 0, 0, endLat, endLon));
        return new RouteResult(profile, dist, dur, poly, steps, true);
    }

    private static String formatManeuver(String type, String mod, String road) {
        String onto = (road != null && road.trim().length() > 0) ? (" onto " + road.trim()) : "";
        if ("depart".equals(type)) return "Start" + (mod.length() > 0 ? " heading " + mod : "") + onto;
        if ("arrive".equals(type)) return "Arrive at your destination";
        if ("roundabout".equals(type) || "rotary".equals(type)) return "Enter roundabout" + onto;
        if ("merge".equals(type)) return "Merge " + mod + onto;
        if ("on ramp".equals(type) || "off ramp".equals(type)) return "Take " + type + onto;
        if ("fork".equals(type)) return "Keep " + (mod.length() > 0 ? mod : "straight") + " at fork" + onto;
        if ("turn".equals(type) || "end of road".equals(type) || "new name".equals(type)) {
            if ("uturn".equals(mod)) return "Make a U-turn" + onto;
            if (mod.length() > 0) return "Turn " + mod + onto;
        }
        if (mod.length() > 0) return "Continue " + mod + onto;
        return "Continue" + onto;
    }

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double R = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static String bearingCardinal(double lat1, double lon1, double lat2, double lon2) {
        double y = Math.sin(Math.toRadians(lon2 - lon1)) * Math.cos(Math.toRadians(lat2));
        double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
                - Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.cos(Math.toRadians(lon2 - lon1));
        double brng = (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
        String[] dirs = new String[] { "North", "Northeast", "East", "Southeast", "South", "Southwest", "West", "Northwest" };
        return dirs[(int) Math.round(brng / 45.0) % 8];
    }

    public static String formatDistance(double meters, boolean metric) {
        if (metric) {
            if (meters < 1000) return Math.round(meters) + " m";
            return String.format(Locale.US, "%.1f km", meters / 1000.0);
        } else {
            double feet = meters * 3.28084;
            if (feet < 1000) return Math.round(feet) + " ft";
            return String.format(Locale.US, "%.1f mi", meters / 1609.344);
        }
    }

    public static String formatDuration(double seconds) {
        int mins = (int) Math.max(1, Math.round(seconds / 60.0));
        if (mins < 60) return mins + " min";
        return (mins / 60) + " hr " + (mins % 60) + " min";
    }
}

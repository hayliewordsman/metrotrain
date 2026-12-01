package com.metrosuite.maps;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Metro Maps for Android 4.2.2 tablets.
 * Open-source OpenStreetMap/Carto slippy map with offline regional downloads,
 * Nominatim search, OSRM turn-by-turn navigation, and spoken TTS guidance.
 */
public class MapsActivity extends Activity implements LocationListener {

    private MetroMapView mapView;
    private EditText searchInput;
    private TextView statusBar;
    private LinearLayout navHud;
    private TextView navPrimaryText;
    private TextView navSubText;
    private TextView navVoiceBtn;

    private LocationManager locationManager;
    private Location lastLocation;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean voiceEnabled = true;

    private RoutingEngine.RouteResult activeRoute;
    private int currentStepIndex = 0;
    private String selectedProfile = RoutingEngine.PROFILE_DRIVING;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            rebuildUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS) {
                    tts.setLanguage(Locale.getDefault());
                    ttsReady = true;
                }
            }
        });
        registerReceiver(themeReceiver, new IntentFilter(MapsThemeReceiver.ACTION_MAPS_REFRESH));
        mapView = new MetroMapView(this);
        mapView.setListener(new MetroMapView.OnMapInteractionListener() {
            @Override
            public void onLongPressGeo(final double lat, final double lon) {
                String lbl = String.format(Locale.US, "Pin (%.4f, %.4f)", lat, lon);
                mapView.setDestination(lat, lon, lbl);
                promptRouteTo(lat, lon, lbl);
            }

            @Override
            public void onCameraChanged(double lat, double lon, int zoom) {
                updateStatusBar();
            }
        });

        rebuildUi();
        startLocationUpdates();
        handleGeoIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleGeoIntent(intent);
    }

    private void handleGeoIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri u = intent.getData();
        if (!"geo".equals(u.getScheme())) return;
        String ssp = u.getSchemeSpecificPart();
        if (ssp == null) return;
        int qIdx = ssp.indexOf("?q=");
        if (qIdx >= 0) {
            String query = Uri.decode(ssp.substring(qIdx + 3));
            if (searchInput != null) searchInput.setText(query);
            performSearch(query);
            return;
        }
        String[] parts = ssp.split(",");
        if (parts.length >= 2) {
            try {
                double lat = Double.parseDouble(parts[0].trim());
                double lon = Double.parseDouble(parts[1].trim());
                mapView.setCenter(lat, lon, 15);
                mapView.setDestination(lat, lon, "Shared Location");
            } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        startLocationUpdates();
        if (mapView != null) mapView.invalidate();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { locationManager.removeUpdates(this); } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
        if (mapView != null) mapView.shutdown();
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildUi();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void startLocationUpdates() {
        try {
            Location gps = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Location net = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            Location best = gps != null ? gps : net;
            if (best != null) {
                lastLocation = best;
                mapView.setUserLocation(best.getLatitude(), best.getLongitude());
            }
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3000, 5f, this);
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 8000, 15f, this);
            }
        } catch (Throwable ignored) {}
    }

    private void rebuildUi() {
        int bg = MetroTheme.getBackgroundColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int elevated = MetroTheme.getElevatedSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        if (mapView.getParent() instanceof ViewGroup) {
            ((ViewGroup) mapView.getParent()).removeView(mapView);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        // Top Metro bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(10), dp(14), dp(8));
        top.setBackgroundColor(bg);

        TextView kicker = makeText("METRO MAPS", 13, accent);
        kicker.setPadding(0, 0, dp(10), 0);
        top.addView(kicker);

        searchInput = new EditText(this);
        searchInput.setHint("search places or address...");
        searchInput.setSingleLine(true);
        searchInput.setTextColor(fg);
        searchInput.setHintTextColor(fgSub);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchInput.setTypeface(MetroFonts.light(this));
        searchInput.setBackgroundColor(surface);
        searchInput.setPadding(dp(10), dp(8), dp(10), dp(8));
        searchInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(searchInput);

        TextView goBtn = makeChip("go", accent, onAccent);
        goBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { performSearch(searchInput.getText().toString()); }
        });
        top.addView(goBtn);

        TextView offlineBtn = makeChip("offline", surface, fg);
        offlineBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showOfflineRegionsDialog(); }
        });
        top.addView(offlineBtn);

        TextView settingsBtn = makeChip("settings", surface, fgSub);
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MapsActivity.this, MapsSettingsActivity.class));
            }
        });
        top.addView(settingsBtn);

        root.addView(top);

        // Turn-by-Turn Navigation HUD (visible when routing is active)
        navHud = new LinearLayout(this);
        navHud.setOrientation(LinearLayout.VERTICAL);
        navHud.setBackgroundColor(accent);
        navHud.setPadding(dp(16), dp(10), dp(16), dp(10));
        navHud.setVisibility(activeRoute != null ? View.VISIBLE : View.GONE);

        navPrimaryText = makeText("", 21, onAccent);
        navHud.addView(navPrimaryText);

        navSubText = makeText("", 13, onAccent);
        navSubText.setPadding(0, dp(2), 0, dp(8));
        navHud.addView(navSubText);

        LinearLayout navBtns = new LinearLayout(this);
        navBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView prevBtn = makeNavBtn("prev step", onAccent);
        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepNav(-1); }
        });
        navBtns.addView(prevBtn);

        TextView nextBtn = makeNavBtn("next step", onAccent);
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepNav(1); }
        });
        navBtns.addView(nextBtn);

        TextView stepsBtn = makeNavBtn("all steps", onAccent);
        stepsBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAllStepsDialog(); }
        });
        navBtns.addView(stepsBtn);

        navVoiceBtn = makeNavBtn(voiceEnabled ? "voice: ON" : "voice: OFF", onAccent);
        navVoiceBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                voiceEnabled = !voiceEnabled;
                navVoiceBtn.setText(voiceEnabled ? "voice: ON" : "voice: OFF");
            }
        });
        navBtns.addView(navVoiceBtn);

        TextView stopBtn = makeNavBtn("stop", onAccent);
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                activeRoute = null;
                mapView.clearRouteAndDestination();
                navHud.setVisibility(View.GONE);
                if (tts != null) try { tts.stop(); } catch (Throwable ignored) {}
            }
        });
        navBtns.addView(stopBtn);
        navHud.addView(navBtns);
        root.addView(navHud);

        // Map viewport + floating Metro zoom/GPS buttons
        FrameLayout mapWrap = new FrameLayout(this);
        mapWrap.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        mapWrap.addView(mapView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.RIGHT | Gravity.BOTTOM);
        cLp.rightMargin = dp(14);
        cLp.bottomMargin = dp(14);
        controls.setLayoutParams(cLp);

        TextView zoomIn = makeMapFab("+", surface, fg);
        zoomIn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { mapView.setZoom(mapView.getZoom() + 1); }
        });
        controls.addView(zoomIn);

        TextView zoomOut = makeMapFab("-", surface, fg);
        zoomOut.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { mapView.setZoom(mapView.getZoom() - 1); }
        });
        controls.addView(zoomOut);

        TextView myLoc = makeMapFab("GPS", accent, onAccent);
        myLoc.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (lastLocation != null) {
                    mapView.setCenter(lastLocation.getLatitude(), lastLocation.getLongitude(), 15);
                } else {
                    Toast.makeText(MapsActivity.this, "Waiting for GPS/network fix...", Toast.LENGTH_SHORT).show();
                }
            }
        });
        controls.addView(myLoc);
        mapWrap.addView(controls);

        root.addView(mapWrap);

        // Bottom Metro status bar
        statusBar = makeText("", 12, fgSub);
        statusBar.setBackgroundColor(elevated);
        statusBar.setPadding(dp(14), dp(6), dp(14), dp(6));
        root.addView(statusBar);

        updateStatusBar();
        if (activeRoute != null) updateNavHud(false);

        setContentView(root);
    }

    private void updateStatusBar() {
        if (statusBar == null || mapView == null) return;
        String mode = TileCacheManager.isOfflineOnly(this) ? "OFFLINE ONLY" : "ONLINE + CACHE";
        statusBar.setText(String.format(Locale.US,
                "Z%d  |  %.4f, %.4f  |  %s  |  Long-press map to navigate",
                mapView.getZoom(), mapView.getCenterLat(), mapView.getCenterLon(), mode));
    }

    private void performSearch(final String query) {
        if (query == null || query.trim().length() == 0) {
            Toast.makeText(this, "Enter a city, address, or landmark", Toast.LENGTH_SHORT).show();
            return;
        }
        if (TileCacheManager.isOfflineOnly(this)) {
            Toast.makeText(this, "Offline-only mode enabled — long-press map to drop a pin", Toast.LENGTH_LONG).show();
            return;
        }
        final ProgressDialog pd = ProgressDialog.show(this, "Searching", "Querying OpenStreetMap Nominatim...", true, true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<RoutingEngine.PlaceResult> res = RoutingEngine.searchPlaces(query);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            if (res.isEmpty()) {
                                Toast.makeText(MapsActivity.this, "No places found", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            showPlacePicker(res);
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            Toast.makeText(MapsActivity.this, "Search error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void showPlacePicker(final List<RoutingEngine.PlaceResult> results) {
        String[] labels = new String[results.size()];
        for (int i = 0; i < results.size(); i++) {
            labels[i] = results.get(i).displayName;
        }
        new AlertDialog.Builder(this)
                .setTitle("Select Destination")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        RoutingEngine.PlaceResult p = results.get(which);
                        mapView.setCenter(p.lat, p.lon, 14);
                        mapView.setDestination(p.lat, p.lon, p.shortName);
                        promptRouteTo(p.lat, p.lon, p.shortName);
                    }
                })
                .show();
    }

    private void promptRouteTo(final double destLat, final double destLon, final String label) {
        String[] opts = new String[] {
                "Turn-by-Turn Driving",
                "Turn-by-Turn Walking",
                "Turn-by-Turn Cycling",
                "Just Drop Pin"
        };
        new AlertDialog.Builder(this)
                .setTitle("Navigate to " + label)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 3) return;
                        selectedProfile = which == 0 ? RoutingEngine.PROFILE_DRIVING
                                : (which == 1 ? RoutingEngine.PROFILE_WALKING : RoutingEngine.PROFILE_CYCLING);
                        startNavigation(destLat, destLon, label);
                    }
                })
                .show();
    }

    private void startNavigation(final double destLat, final double destLon, final String label) {
        final double startLat = lastLocation != null ? lastLocation.getLatitude() : mapView.getCenterLat();
        final double startLon = lastLocation != null ? lastLocation.getLongitude() : mapView.getCenterLon();
        final boolean offline = TileCacheManager.isOfflineOnly(this);
        final ProgressDialog pd = ProgressDialog.show(this, "Routing", "Computing turn-by-turn directions...", true, true);

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final RoutingEngine.RouteResult route = RoutingEngine.computeRoute(
                            startLat, startLon, destLat, destLon, selectedProfile, offline);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            activeRoute = route;
                            currentStepIndex = 0;
                            mapView.setDestination(destLat, destLon, label);
                            mapView.setRoutePolyline(route.polyline);
                            mapView.setCenter(startLat, startLon, 14);
                            navHud.setVisibility(View.VISIBLE);
                            updateNavHud(true);
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            Toast.makeText(MapsActivity.this, "Routing failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void stepNav(int delta) {
        if (activeRoute == null || activeRoute.steps.isEmpty()) return;
        currentStepIndex = Math.max(0, Math.min(activeRoute.steps.size() - 1, currentStepIndex + delta));
        RoutingEngine.NavStep s = activeRoute.steps.get(currentStepIndex);
        mapView.setCenter(s.lat, s.lon, Math.max(15, mapView.getZoom()));
        updateNavHud(true);
    }

    private void updateNavHud(boolean speak) {
        if (activeRoute == null || activeRoute.steps.isEmpty()) return;
        boolean metric = TileCacheManager.isMetric(this);
        RoutingEngine.NavStep s = activeRoute.steps.get(currentStepIndex);
        String dist = s.distanceMeters > 5 ? (" in " + RoutingEngine.formatDistance(s.distanceMeters, metric)) : "";
        navPrimaryText.setText(s.instruction);
        navSubText.setText("Step " + (currentStepIndex + 1) + "/" + activeRoute.steps.size()
                + dist + "   |   Total: "
                + RoutingEngine.formatDistance(activeRoute.totalDistanceMeters, metric)
                + " (" + RoutingEngine.formatDuration(activeRoute.totalDurationSeconds) + ")");
        if (speak && voiceEnabled && ttsReady && tts != null) {
            try {
                tts.speak(s.instruction + dist, TextToSpeech.QUEUE_FLUSH, null);
            } catch (Throwable ignored) {}
        }
    }

    private void showAllStepsDialog() {
        if (activeRoute == null) return;
        boolean metric = TileCacheManager.isMetric(this);
        String[] items = new String[activeRoute.steps.size()];
        for (int i = 0; i < activeRoute.steps.size(); i++) {
            RoutingEngine.NavStep s = activeRoute.steps.get(i);
            items[i] = (i + 1) + ". " + s.instruction
                    + (s.distanceMeters > 0 ? (" (" + RoutingEngine.formatDistance(s.distanceMeters, metric) + ")") : "");
        }
        new AlertDialog.Builder(this)
                .setTitle("Turn-by-Turn Directions")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        currentStepIndex = which;
                        stepNav(0);
                    }
                })
                .show();
    }

    private void showOfflineRegionsDialog() {
        final List<JSONObject> downloaded = TileCacheManager.getDownloadedRegions(this);
        long size = TileCacheManager.computeCacheSizeBytes(this);
        final int presetOffset = 1 + downloaded.size();
        String[] items = new String[presetOffset + TileCacheManager.PRESET_REGIONS.length];

        items[0] = "Download Current Map View (Zoom 10-14)";
        for (int i = 0; i < downloaded.size(); i++) {
            JSONObject o = downloaded.get(i);
            items[1 + i] = "[Saved] " + o.optString("name") + " (" + o.optInt("tiles") + " tiles) — Jump here";
        }
        for (int i = 0; i < TileCacheManager.PRESET_REGIONS.length; i++) {
            TileCacheManager.RegionPreset p = TileCacheManager.PRESET_REGIONS[i];
            items[presetOffset + i] = "Download: " + p.name + " (~" + TileCacheManager.estimateTileCount(p) + " tiles)";
        }

        new AlertDialog.Builder(this)
                .setTitle("Offline Maps (" + TileCacheManager.formatSize(size) + " cached)")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            double[] b = mapView.getVisibleBounds();
                            int minZ = Math.max(9, Math.min(11, mapView.getZoom()));
                            int maxZ = Math.min(15, Math.max(13, mapView.getZoom() + 1));
                            TileCacheManager.RegionPreset custom = new TileCacheManager.RegionPreset(
                                    String.format(Locale.US, "Area %.2f, %.2f", mapView.getCenterLat(), mapView.getCenterLon()),
                                    b[0], b[1], b[2], b[3], minZ, maxZ);
                            startRegionDownload(custom);
                        } else if (which < presetOffset) {
                            JSONObject o = downloaded.get(which - 1);
                            mapView.setCenter(o.optDouble("lat", 43.65), o.optDouble("lon", -79.38), 12);
                        } else {
                            TileCacheManager.RegionPreset preset = TileCacheManager.PRESET_REGIONS[which - presetOffset];
                            startRegionDownload(preset);
                        }
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void startRegionDownload(final TileCacheManager.RegionPreset region) {
        final int total = TileCacheManager.estimateTileCount(region);
        if (total > 2500) {
            Toast.makeText(this, "Zoom in closer before downloading current view (" + total + " tiles is too large)",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final String style = TileCacheManager.resolveEffectiveStyle(this);
        final AtomicBoolean cancel = new AtomicBoolean(false);
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("Downloading " + region.name);
        pd.setMessage("0 / " + total + " tiles (" + style + ")");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(total);
        pd.setCancelable(false);
        pd.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { cancel.set(true); }
        });
        pd.show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                TileCacheManager.downloadRegionBlocking(MapsActivity.this, region, style, cancel,
                        new TileCacheManager.DownloadProgressListener() {
                            @Override
                            public void onProgress(final int done, final int tot, final int failed) {
                                mainHandler.post(new Runnable() {
                                    @Override public void run() {
                                        pd.setProgress(done);
                                        pd.setMessage(done + " / " + tot + " tiles" + (failed > 0 ? (" (" + failed + " failed)") : ""));
                                    }
                                });
                            }

                            @Override
                            public void onComplete(final int downloaded, final int failed, final boolean cancelled) {
                                mainHandler.post(new Runnable() {
                                    @Override public void run() {
                                        pd.dismiss();
                                        mapView.setCenter(region.centerLat(), region.centerLon(), 12);
                                        Toast.makeText(MapsActivity.this,
                                                cancelled ? "Download cancelled"
                                                        : ("Offline region ready: " + region.name + " (" + downloaded + " tiles)"),
                                                Toast.LENGTH_LONG).show();
                                    }
                                });
                            }
                        });
            }
        }).start();
    }

    @Override
    public void onLocationChanged(Location location) {
        if (location == null) return;
        lastLocation = location;
        mapView.setUserLocation(location.getLatitude(), location.getLongitude());
        // Auto-advance turn-by-turn navigation step when within 35 meters of the next maneuver
        if (activeRoute != null && currentStepIndex + 1 < activeRoute.steps.size()) {
            RoutingEngine.NavStep next = activeRoute.steps.get(currentStepIndex + 1);
            double dist = RoutingEngine.haversineMeters(
                    location.getLatitude(), location.getLongitude(), next.lat, next.lon);
            if (dist < 35.0) {
                currentStepIndex++;
                updateNavHud(true);
            }
        }
    }

    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) {}

    private TextView makeChip(String s, int bg, int fg) {
        TextView tv = makeText(s, 14, fg);
        tv.setBackgroundColor(bg);
        tv.setPadding(dp(11), dp(8), dp(11), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makeNavBtn(String s, int fg) {
        TextView tv = makeText(s, 13, fg);
        tv.setBackgroundColor(0x33000000);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makeMapFab(String s, int bg, int fg) {
        TextView tv = makeText(s, 16, fg);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundColor(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(46), dp(46));
        lp.topMargin = dp(8);
        tv.setLayoutParams(lp);
        return tv;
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

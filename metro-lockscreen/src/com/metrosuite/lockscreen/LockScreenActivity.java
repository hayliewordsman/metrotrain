package com.metrosuite.lockscreen;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Full-screen Metro Lock Screen for Android 4.2.2 (API 17) tablets:
 * - Portrait: Windows Phone 8 Lock Screen (photo, large bottom-left clock/date, slide-up curtain)
 * - Landscape: Windows 8 Lock Screen + Sign-In Screen (photo, bottom-left clock, slide-up to avatar + PIN/Password)
 * - Supports Slide Up, Metro PIN (4-8 digits), and Alphanumeric Password
 * - Uses Zanfardino Sans Light and shared 20 WP8 accent colour schemes + Dark/Light themes
 */
public class LockScreenActivity extends Activity {

    private FrameLayout rootFrame;
    private FrameLayout curtainLayer;
    private LinearLayout authLayer;
    private LockWallpaperView wallpaperView;

    private TextView clockTv;
    private TextView dayTv;
    private TextView dateTv;
    private TextView statusTv;
    private LinearLayout nowPlayingBox;
    private TextView npTrackTv;
    private TextView npArtistAlbumTv;
    private com.metrosuite.theme.MetroGlyphView npPlayPauseGlyph;

    // PIN / Password state
    private boolean showingAuth = false;
    private final StringBuilder pinBuffer = new StringBuilder();
    private TextView pinDotsTv;
    private TextView authErrorTv;
    private EditText passwordInput;

    private int batteryPercent = -1;
    private boolean batteryCharging = false;

    private final SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dayFmt = new SimpleDateFormat("EEEE", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("MMMM d", Locale.getDefault());

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                int lvl = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                if (lvl >= 0 && scale > 0) {
                    batteryPercent = Math.round(lvl * 100f / scale);
                }
                batteryCharging = (status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL);
                updateClockAndStatus();
            } else if (Intent.ACTION_TIME_TICK.equals(action)
                    || Intent.ACTION_TIME_CHANGED.equals(action)
                    || Intent.ACTION_DATE_CHANGED.equals(action)) {
                updateClockAndStatus();
            } else if (LockScreenService.ACTION_NOW_PLAYING_UPDATED.equals(action)) {
                if (wallpaperView != null) wallpaperView.reload();
                updateNowPlayingUi();
            } else if (LockThemeReceiver.ACTION_LOCK_THEME_REFRESH.equals(action)) {
                buildUi();
                updateClockAndStatus();
            }
        }
    };

    private boolean registered = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);

        buildUi();
        updateClockAndStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!registered) {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_TIME_TICK);
            f.addAction(Intent.ACTION_TIME_CHANGED);
            f.addAction(Intent.ACTION_DATE_CHANGED);
            f.addAction(Intent.ACTION_BATTERY_CHANGED);
            f.addAction(LockThemeReceiver.ACTION_LOCK_THEME_REFRESH);
            f.addAction(LockScreenService.ACTION_NOW_PLAYING_UPDATED);
            registerReceiver(statusReceiver, f);
            registered = true;
        }
        if (wallpaperView != null) wallpaperView.reload();
        updateClockAndStatus();
        updateNowPlayingUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (registered) {
            try { unregisterReceiver(statusReceiver); } catch (Throwable ignored) {}
            registered = false;
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildUi();
        updateClockAndStatus();
        updateNowPlayingUi();
    }

    @Override
    public void onBackPressed() {
        if (showingAuth) {
            pullDownCurtain();
        }
        // Ignore Back on the lock curtain so lock screen stays locked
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

    private void buildUi() {
        final boolean landscape = isLandscape();
        final String secMode = LockPrefs.getSecurityMode(this);
        final int accent = MetroTheme.getAccentColor(this);
        final int onAccent = MetroTheme.contrastTextColor(accent);
        final boolean dark = MetroTheme.isDarkTheme(this);

        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(dark ? 0xFF000000 : MetroTheme.darken(accent, 0.35f));

        // 1. Underlying Auth / Sign-In Layer (revealed when curtain slides up for PIN / Password)
        authLayer = buildAuthLayer(landscape, secMode, accent, onAccent, dark);
        authLayer.setVisibility(showingAuth ? View.VISIBLE : View.INVISIBLE);
        rootFrame.addView(authLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Slide-Up Lock Curtain Layer (WP8 Portrait / Windows 8 Landscape)
        curtainLayer = new FrameLayout(this);
        wallpaperView = new LockWallpaperView(this);
        wallpaperView.reload();
        curtainLayer.addView(wallpaperView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Bottom-left Metro Now Playing (above clock) + Clock, Weekday, Date & Live Status
        LinearLayout infoBox = new LinearLayout(this);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(landscape ? 42 : 26);
        int padB = dp(landscape ? 32 : 40);
        infoBox.setPadding(padH, dp(24), padH, padB);

        // NOW PLAYING PANEL (ABOVE CLOCK)
        nowPlayingBox = new LinearLayout(this);
        nowPlayingBox.setOrientation(LinearLayout.VERTICAL);
        nowPlayingBox.setBackgroundColor(0x99000000);
        nowPlayingBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams npLp = new LinearLayout.LayoutParams(
                landscape ? dp(400) : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        npLp.bottomMargin = dp(18);
        nowPlayingBox.setLayoutParams(npLp);

        npTrackTv = makeText("", 20, 0xFFFFFFFF);
        npTrackTv.setSingleLine(true);
        nowPlayingBox.addView(npTrackTv);

        npArtistAlbumTv = makeText("", 14, 0xCCFFFFFF);
        npArtistAlbumTv.setSingleLine(true);
        npArtistAlbumTv.setPadding(0, dp(2), 0, dp(10));
        nowPlayingBox.addView(npArtistAlbumTv);

        LinearLayout mediaBtns = new LinearLayout(this);
        mediaBtns.setOrientation(LinearLayout.HORIZONTAL);
        mediaBtns.setGravity(Gravity.CENTER_VERTICAL);

        mediaBtns.addView(makeMediaBtn(com.metrosuite.theme.MetroGlyphView.GLYPH_PREV, 0x44FFFFFF, 0xFFFFFFFF,
                new Runnable() { @Override public void run() { sendMediaControl(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "prev"); } }));

        View g1 = new View(this);
        g1.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        mediaBtns.addView(g1);

        FrameLayout ppBox = new FrameLayout(this);
        ppBox.setBackgroundColor(accent);
        ppBox.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(44)));
        npPlayPauseGlyph = new com.metrosuite.theme.MetroGlyphView(
                this, com.metrosuite.theme.MetroGlyphView.GLYPH_PAUSE, onAccent);
        ppBox.addView(npPlayPauseGlyph, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        ppBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendMediaControl(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "play_pause");
                boolean next = !LockPrefs.isNpPlaying(LockScreenActivity.this);
                LockPrefs.saveNowPlaying(LockScreenActivity.this, null, null, null, next, null);
                updateNowPlayingUi();
            }
        });
        mediaBtns.addView(ppBox);

        View g2 = new View(this);
        g2.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        mediaBtns.addView(g2);

        mediaBtns.addView(makeMediaBtn(com.metrosuite.theme.MetroGlyphView.GLYPH_NEXT, 0x44FFFFFF, 0xFFFFFFFF,
                new Runnable() { @Override public void run() { sendMediaControl(KeyEvent.KEYCODE_MEDIA_NEXT, "next"); } }));

        nowPlayingBox.addView(mediaBtns);
        infoBox.addView(nowPlayingBox);

        clockTv = makeText("12:00", landscape ? 84 : 74, 0xFFFFFFFF);
        clockTv.setShadowLayer(6f, 0f, 2f, 0x77000000);
        infoBox.addView(clockTv);

        dayTv = makeText("Monday", landscape ? 32 : 28, 0xFFFFFFFF);
        dayTv.setShadowLayer(4f, 0f, 1f, 0x77000000);
        infoBox.addView(dayTv);

        dateTv = makeText("November 30", landscape ? 28 : 24, 0xEEFFFFFF);
        dateTv.setShadowLayer(4f, 0f, 1f, 0x77000000);
        infoBox.addView(dateTv);

        statusTv = makeText("", 15, 0xDDFFFFFF);
        statusTv.setPadding(0, dp(14), 0, 0);
        statusTv.setShadowLayer(3f, 0f, 1f, 0x77000000);
        infoBox.addView(statusTv);

        TextView hintTv = makeText("slide up to unlock", 14, 0xCCFFFFFF);
        hintTv.setPadding(0, dp(16), 0, 0);
        infoBox.addView(hintTv);

        FrameLayout.LayoutParams infoLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT);
        curtainLayer.addView(infoBox, infoLp);

        // Attach interactive slide-up curtain touch handler
        attachSlideUpGesture(curtainLayer);

        if (showingAuth) {
            curtainLayer.setVisibility(View.GONE);
        }
        rootFrame.addView(curtainLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
        updateNowPlayingUi();
    }

    private View makeMediaBtn(int glyphType, int bg, int fg, final Runnable onClick) {
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(bg);
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(50), dp(44)));
        com.metrosuite.theme.MetroGlyphView gv = new com.metrosuite.theme.MetroGlyphView(this, glyphType, fg);
        box.addView(gv, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return box;
    }

    private void updateNowPlayingUi() {
        if (nowPlayingBox == null) return;
        String track = LockPrefs.getNpTrack(this);
        String artist = LockPrefs.getNpArtist(this);
        String album = LockPrefs.getNpAlbum(this);
        boolean playing = LockPrefs.isNpPlaying(this);

        if (track.length() == 0 && artist.length() == 0) {
            nowPlayingBox.setVisibility(View.GONE);
            return;
        }
        nowPlayingBox.setVisibility(View.VISIBLE);
        npTrackTv.setText(track.length() > 0 ? track : "Now Playing");
        String sub = artist;
        if (album.length() > 0) {
            sub = sub.length() > 0 ? (sub + "  •  " + album) : album;
        }
        npArtistAlbumTv.setText(sub);
        if (npPlayPauseGlyph != null) {
            int onAccent = MetroTheme.contrastTextColor(MetroTheme.getAccentColor(this));
            npPlayPauseGlyph.setGlyph(
                    playing ? com.metrosuite.theme.MetroGlyphView.GLYPH_PAUSE
                            : com.metrosuite.theme.MetroGlyphView.GLYPH_PLAY,
                    onAccent);
        }
    }

    private void sendMediaControl(int keyCode, String metroCmd) {
        // 1. Direct broadcast for Metro Music & Video
        Intent direct = new Intent("com.metrosuite.media.CONTROL");
        direct.putExtra("cmd", metroCmd);
        sendBroadcast(direct);

        // 2. Standard Android 4.2.2 ACTION_MEDIA_BUTTON key event for third-party music apps
        long now = android.os.SystemClock.uptimeMillis();
        Intent down = new Intent(Intent.ACTION_MEDIA_BUTTON);
        down.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        sendOrderedBroadcast(down, null);

        Intent up = new Intent(Intent.ACTION_MEDIA_BUTTON);
        up.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        sendOrderedBroadcast(up, null);
    }

    private void attachSlideUpGesture(final View curtain) {
        curtain.setOnTouchListener(new View.OnTouchListener() {
            private float startY;
            private float lastDeltaY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int h = Math.max(1, v.getHeight());
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startY = event.getRawY();
                        lastDeltaY = 0f;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dy = event.getRawY() - startY;
                        if (dy > 0f) dy = 0f; // Only slide upwards
                        lastDeltaY = dy;
                        v.setTranslationY(dy);
                        float progress = Math.min(1f, Math.abs(dy) / (h * 0.45f));
                        if (authLayer != null && !LockPrefs.MODE_SLIDE.equals(LockPrefs.getSecurityMode(LockScreenActivity.this))) {
                            authLayer.setVisibility(View.VISIBLE);
                            authLayer.setAlpha(progress);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (Math.abs(lastDeltaY) > h * 0.18f) {
                            onCurtainUnlocked(h);
                        } else {
                            v.animate().translationY(0f).setDuration(180).start();
                            if (authLayer != null && !showingAuth) {
                                authLayer.setVisibility(View.INVISIBLE);
                            }
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void onCurtainUnlocked(int screenH) {
        final String mode = LockPrefs.getSecurityMode(this);
        if (LockPrefs.MODE_SLIDE.equals(mode)) {
            curtainLayer.animate().translationY(-screenH).setDuration(190).withEndAction(new Runnable() {
                @Override
                public void run() {
                    finishUnlock();
                }
            }).start();
        } else {
            showingAuth = true;
            pinBuffer.setLength(0);
            updatePinDisplay();
            if (authErrorTv != null) authErrorTv.setText("");
            authLayer.setVisibility(View.VISIBLE);
            authLayer.setAlpha(1f);
            curtainLayer.animate().translationY(-screenH).setDuration(200).withEndAction(new Runnable() {
                @Override
                public void run() {
                    curtainLayer.setVisibility(View.GONE);
                    curtainLayer.setTranslationY(0f);
                    if (LockPrefs.MODE_PASSWORD.equals(mode) && passwordInput != null) {
                        passwordInput.requestFocus();
                        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showSoftInput(passwordInput, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
            }).start();
        }
    }

    private void pullDownCurtain() {
        showingAuth = false;
        pinBuffer.setLength(0);
        if (passwordInput != null) {
            passwordInput.setText("");
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(passwordInput.getWindowToken(), 0);
        }
        curtainLayer.setVisibility(View.VISIBLE);
        curtainLayer.setTranslationY(-Math.max(400, rootFrame.getHeight()));
        curtainLayer.animate().translationY(0f).setDuration(220).start();
        authLayer.setVisibility(View.INVISIBLE);
    }

    private LinearLayout buildAuthLayer(boolean landscape, final String mode,
            int accent, int onAccent, boolean dark) {
        int bg = dark ? MetroTheme.darken(accent, 0.22f) : 0xFFF2F2F2;
        int fg = dark ? 0xFFFFFFFF : 0xFF000000;
        int fgSub = dark ? 0xCCFFFFFF : 0xFF555555;

        LinearLayout layer = new LinearLayout(this);
        layer.setBackgroundColor(bg);
        layer.setGravity(Gravity.CENTER);
        layer.setPadding(dp(28), dp(24), dp(28), dp(24));
        layer.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);

        // User identity block (Windows 8 Sign-In avatar + user name)
        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setGravity(landscape ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams idLp = new LinearLayout.LayoutParams(
                landscape ? dp(240) : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (landscape) idLp.rightMargin = dp(36);
        else idLp.bottomMargin = dp(20);
        identity.setLayoutParams(idLp);

        String userName = LockPrefs.getUserName(this);
        String initial = userName.length() > 0 ? userName.substring(0, 1).toUpperCase(Locale.getDefault()) : "M";
        TextView avatar = makeText(initial, landscape ? 48 : 34, onAccent);
        avatar.setBackgroundColor(accent);
        avatar.setGravity(Gravity.CENTER);
        int avSize = dp(landscape ? 108 : 74);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(avSize, avSize);
        avLp.bottomMargin = dp(12);
        avatar.setLayoutParams(avLp);
        identity.addView(avatar);

        TextView nameTv = makeText(userName, landscape ? 30 : 24, fg);
        nameTv.setGravity(Gravity.CENTER);
        identity.addView(nameTv);

        TextView backBtn = makeText("< back to lock screen", 14, accent);
        backBtn.setPadding(dp(8), dp(14), dp(8), dp(8));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pullDownCurtain(); }
        });
        identity.addView(backBtn);
        layer.addView(identity);

        // Credential entry pane (PIN keypad OR Alphanumeric Password box)
        LinearLayout credPane = new LinearLayout(this);
        credPane.setOrientation(LinearLayout.VERTICAL);
        credPane.setGravity(Gravity.CENTER_HORIZONTAL);
        credPane.setLayoutParams(new LinearLayout.LayoutParams(
                landscape ? dp(340) : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        authErrorTv = makeText("", 14, 0xFFFF5555);
        authErrorTv.setPadding(0, 0, 0, dp(8));

        if (LockPrefs.MODE_PIN.equals(mode)) {
            credPane.addView(makeText("enter PIN", 18, fgSub));

            pinDotsTv = makeText("", 32, fg);
            pinDotsTv.setGravity(Gravity.CENTER);
            pinDotsTv.setBackgroundColor(dark ? 0x33FFFFFF : 0x18000000);
            pinDotsTv.setPadding(dp(16), dp(10), dp(16), dp(10));
            LinearLayout.LayoutParams pdLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
            pdLp.topMargin = dp(8);
            pdLp.bottomMargin = dp(8);
            pinDotsTv.setLayoutParams(pdLp);
            credPane.addView(pinDotsTv);
            credPane.addView(authErrorTv);

            // Flat sharp-edged 3x4 WP8/Win8 PIN Pad
            String[][] keys = new String[][] {
                { "1", "2", "3" },
                { "4", "5", "6" },
                { "7", "8", "9" },
                { "DEL", "0", "OK" }
            };
            int keyBg = dark ? 0xFF2B2B2B : 0xFFFFFFFF;
            int keyFg = dark ? 0xFFFFFFFF : 0xFF000000;
            for (int r = 0; r < keys.length; r++) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(landscape ? 54 : 62));
                rlp.bottomMargin = dp(8);
                row.setLayoutParams(rlp);

                for (int c = 0; c < 3; c++) {
                    final String k = keys[r][c];
                    boolean isSubmit = "OK".equals(k);
                    TextView btn = makeText(k, isSubmit || "DEL".equals(k) ? 18 : 24, isSubmit ? onAccent : keyFg);
                    btn.setBackgroundColor(isSubmit ? accent : keyBg);
                    btn.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (c < 2) blp.rightMargin = dp(8);
                    btn.setLayoutParams(blp);
                    btn.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            onPinKeyPressed(k);
                        }
                    });
                    row.addView(btn);
                }
                credPane.addView(row);
            }
            updatePinDisplay();
        } else if (LockPrefs.MODE_PASSWORD.equals(mode)) {
            credPane.addView(makeText("enter password", 18, fgSub));

            LinearLayout inputRow = new LinearLayout(this);
            inputRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams irLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
            irLp.topMargin = dp(10);
            irLp.bottomMargin = dp(8);
            inputRow.setLayoutParams(irLp);

            passwordInput = new EditText(this);
            passwordInput.setHint("Password");
            passwordInput.setSingleLine(true);
            passwordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            passwordInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
            passwordInput.setTextColor(0xFF000000);
            passwordInput.setHintTextColor(0xFF777777);
            passwordInput.setBackgroundColor(0xFFFFFFFF);
            passwordInput.setTypeface(MetroFonts.light(this));
            passwordInput.setPadding(dp(12), dp(8), dp(12), dp(8));
            passwordInput.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            passwordInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                @Override
                public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                    if (actionId == EditorInfo.IME_ACTION_DONE
                            || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                        tryUnlockPassword();
                        return true;
                    }
                    return false;
                }
            });
            inputRow.addView(passwordInput);

            TextView submitBtn = makeText("GO", 18, onAccent);
            submitBtn.setBackgroundColor(accent);
            submitBtn.setGravity(Gravity.CENTER);
            submitBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.MATCH_PARENT));
            submitBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { tryUnlockPassword(); }
            });
            inputRow.addView(submitBtn);
            credPane.addView(inputRow);

            // Show/hide password toggle
            final boolean[] visible = new boolean[] { false };
            final TextView toggleVis = makeText("show password", 14, fgSub);
            toggleVis.setPadding(dp(6), dp(6), dp(6), dp(6));
            toggleVis.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    visible[0] = !visible[0];
                    int pos = passwordInput.getSelectionEnd();
                    passwordInput.setInputType(visible[0]
                            ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                            : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                    passwordInput.setTypeface(MetroFonts.light(LockScreenActivity.this));
                    if (pos >= 0) passwordInput.setSelection(pos);
                    toggleVis.setText(visible[0] ? "hide password" : "show password");
                }
            });
            credPane.addView(toggleVis);
            credPane.addView(authErrorTv);
        }

        layer.addView(credPane);
        return layer;
    }

    private void onPinKeyPressed(String key) {
        if ("DEL".equals(key)) {
            if (pinBuffer.length() > 0) {
                pinBuffer.deleteCharAt(pinBuffer.length() - 1);
            }
            if (authErrorTv != null) authErrorTv.setText("");
            updatePinDisplay();
        } else if ("OK".equals(key)) {
            if (LockPrefs.verifyCredential(this, pinBuffer.toString())) {
                finishUnlock();
            } else {
                pinBuffer.setLength(0);
                updatePinDisplay();
                if (authErrorTv != null) authErrorTv.setText("Incorrect PIN. Try again.");
            }
        } else {
            if (pinBuffer.length() < 12) {
                pinBuffer.append(key);
                if (authErrorTv != null) authErrorTv.setText("");
                updatePinDisplay();
                // Instant unlock when exact PIN matches
                if (pinBuffer.length() >= 4 && LockPrefs.verifyCredential(this, pinBuffer.toString())) {
                    finishUnlock();
                }
            }
        }
    }

    private void updatePinDisplay() {
        if (pinDotsTv == null) return;
        StringBuilder dots = new StringBuilder();
        for (int i = 0; i < pinBuffer.length(); i++) {
            if (i > 0) dots.append(" ");
            dots.append("●");
        }
        pinDotsTv.setText(dots.toString());
    }

    private void tryUnlockPassword() {
        if (passwordInput == null) return;
        String entered = passwordInput.getText().toString();
        if (LockPrefs.verifyCredential(this, entered)) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(passwordInput.getWindowToken(), 0);
            finishUnlock();
        } else {
            passwordInput.setText("");
            if (authErrorTv != null) authErrorTv.setText("Incorrect password. Try again.");
        }
    }

    private void finishUnlock() {
        finish();
        overridePendingTransition(0, 0);
    }

    private void updateClockAndStatus() {
        Date now = new Date();
        if (clockTv != null) clockTv.setText(clockFmt.format(now));
        if (dayTv != null) dayTv.setText(dayFmt.format(now));
        if (dateTv != null) dateTv.setText(dateFmt.format(now));
        if (statusTv != null) {
            StringBuilder sb = new StringBuilder();
            if (batteryPercent >= 0) {
                sb.append(batteryCharging ? "Charging " : "Battery ").append(batteryPercent).append("%");
            }
            if (isWifiConnected()) {
                if (sb.length() > 0) sb.append("   •   ");
                sb.append("Wi-Fi");
            }
            int unreadSms = queryUnreadSmsCount();
            if (unreadSms > 0) {
                if (sb.length() > 0) sb.append("   •   ");
                sb.append(unreadSms).append(" unread message").append(unreadSms == 1 ? "" : "s");
            }
            statusTv.setText(sb.toString());
        }
    }

    private boolean isWifiConnected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo ni = cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
                return ni != null && ni.isConnected();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private int queryUnreadSmsCount() {
        Cursor c = null;
        try {
            c = getContentResolver().query(Uri.parse("content://sms/inbox"),
                    new String[] { "_id" }, "read = 0", null, null);
            return c != null ? c.getCount() : 0;
        } catch (Throwable ignored) {
            return 0;
        } finally {
            if (c != null) c.close();
        }
    }

    private TextView makeText(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }
}

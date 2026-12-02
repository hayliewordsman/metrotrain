package com.metrosuite.media;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.util.Locale;

/**
 * Fullscreen Dual-Engine Metro Video & FAST IPTV Player for Android 4.2.2 (API 17):
 * - Hardware Engine: Android MediaPlayer (hardware H.264 / MP4 / HTTPS HLS)
 * - Software Engine: Bundled native FFmpeg 4.4.5 (Matroska .mkv, H.265/HEVC, H.264, AC3/Opus/FLAC)
 * Includes automatic engine selection, 1-tap engine switch, FFmpeg stream probe, and Metro HUD.
 */
public class VideoPlayerActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_URL = "url";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_IS_LIVE = "is_live";
    public static final String EXTRA_FORCE_FFMPEG = "force_ffmpeg";

    private String mediaUrl;
    private String mediaTitle;
    private boolean isLive;
    private boolean useFfmpeg;

    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private boolean surfaceReady = false;

    private LinearLayout topHud;
    private LinearLayout bottomHud;
    private TextView statusTv;
    private TextView engineBtn;
    private TextView playPauseBtn;
    private TextView timeTv;
    private SeekBar seekBar;
    private boolean hudVisible = true;
    private boolean isPaused = false;
    private boolean seeking = false;

    // Hardware engine
    private MediaPlayer hwPlayer;

    // Native FFmpeg engine
    private long ffHandle = 0L;
    private Thread ffThread;
    private FfmpegBridge.AudioTrackCallback ffAudioCb;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            updateProgressUi();
            uiHandler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        Intent i = getIntent();
        if (i != null && i.hasExtra(EXTRA_URL)) {
            mediaUrl = i.getStringExtra(EXTRA_URL);
            mediaTitle = i.getStringExtra(EXTRA_TITLE);
            isLive = i.getBooleanExtra(EXTRA_IS_LIVE, false);
            useFfmpeg = i.getBooleanExtra(EXTRA_FORCE_FFMPEG, shouldDefaultToFfmpeg(mediaUrl));
        } else if (i != null && i.getData() != null) {
            Uri u = i.getData();
            mediaUrl = "file".equals(u.getScheme()) ? u.getPath() : u.toString();
            mediaTitle = u.getLastPathSegment();
            isLive = mediaUrl != null && mediaUrl.startsWith("http");
            useFfmpeg = shouldDefaultToFfmpeg(mediaUrl);
        }
        if (mediaUrl == null || mediaUrl.length() == 0) {
            finish();
            return;
        }
        if (mediaTitle == null || mediaTitle.length() == 0) mediaTitle = "Video";
        if (useFfmpeg && !FfmpegBridge.isAvailable()) useFfmpeg = false;

        buildUi();
    }

    private boolean shouldDefaultToFfmpeg(String url) {
        if (url == null || !FfmpegBridge.isAvailable()) return false;
        String low = url.toLowerCase(Locale.US);
        return low.endsWith(".mkv") || low.endsWith(".hevc") || low.endsWith(".h265")
                || low.endsWith(".avi") || low.endsWith(".ts") || low.contains("265") || low.contains("hevc");
    }

    @Override
    protected void onResume() {
        super.onResume();
        uiHandler.post(progressTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(progressTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopCurrentEngine();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildUi() {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        surfaceView = new SurfaceView(this);
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);
        surfaceView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hudVisible = !hudVisible;
                int vis = hudVisible ? View.VISIBLE : View.GONE;
                topHud.setVisibility(vis);
                bottomHud.setVisibility(vis);
            }
        });
        root.addView(surfaceView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        // Top HUD
        topHud = new LinearLayout(this);
        topHud.setOrientation(LinearLayout.HORIZONTAL);
        topHud.setGravity(Gravity.CENTER_VERTICAL);
        topHud.setBackgroundColor(0xBB000000);
        topHud.setPadding(dp(14), dp(10), dp(14), dp(10));

        TextView back = makeText("< back", 16, accent);
        back.setPadding(0, dp(4), dp(14), dp(4));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        topHud.addView(back);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleCol.addView(makeText((isLive ? "LIVE  /  " : "") + mediaTitle, 17, 0xFFFFFFFF));
        statusTv = makeText("Loading...", 12, 0xCCFFFFFF);
        titleCol.addView(statusTv);
        topHud.addView(titleCol);

        engineBtn = makeText(useFfmpeg ? "FFMPEG" : "HW", 13, onAccent);
        engineBtn.setBackgroundColor(accent);
        engineBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        engineBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!FfmpegBridge.isAvailable()) {
                    Toast.makeText(VideoPlayerActivity.this, "FFmpeg native library unavailable", Toast.LENGTH_SHORT).show();
                    return;
                }
                useFfmpeg = !useFfmpeg;
                engineBtn.setText(useFfmpeg ? "FFMPEG" : "HW");
                restartPlayback();
            }
        });
        topHud.addView(engineBtn);

        TextView probeBtn = makeText("info", 14, 0xFFFFFFFF);
        probeBtn.setPadding(dp(12), dp(6), dp(4), dp(6));
        probeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showCodecProbe(); }
        });
        topHud.addView(probeBtn);

        root.addView(topHud, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Bottom HUD
        bottomHud = new LinearLayout(this);
        bottomHud.setOrientation(LinearLayout.VERTICAL);
        bottomHud.setBackgroundColor(0xCC000000);
        bottomHud.setPadding(dp(14), dp(8), dp(14), dp(12));

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setVisibility(isLive ? View.GONE : View.VISIBLE);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar sb) { seeking = true; }
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {}
            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                seeking = false;
                seekToFraction(sb.getProgress() / 1000.0);
            }
        });
        bottomHud.addView(seekBar);

        LinearLayout ctrlRow = new LinearLayout(this);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        ctrlRow.setGravity(Gravity.CENTER_VERTICAL);

        playPauseBtn = makeText("pause", 16, onAccent);
        playPauseBtn.setBackgroundColor(accent);
        playPauseBtn.setPadding(dp(16), dp(8), dp(16), dp(8));
        playPauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { togglePause(); }
        });
        ctrlRow.addView(playPauseBtn);

        timeTv = makeText(isLive ? "LIVE STREAM" : "00:00 / 00:00", 14, 0xDDFFFFFF);
        timeTv.setPadding(dp(14), 0, 0, 0);
        ctrlRow.addView(timeTv);

        bottomHud.addView(ctrlRow);
        root.addView(bottomHud, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        setContentView(root);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        restartPlayback();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        stopCurrentEngine();
    }

    private void restartPlayback() {
        stopCurrentEngine();
        if (!surfaceReady) return;
        isPaused = false;
        playPauseBtn.setText("pause");
        if (useFfmpeg) {
            startFfmpegEngine();
        } else {
            startHardwareEngine();
        }
    }

    private void startHardwareEngine() {
        statusTv.setText("Hardware MediaPlayer — buffering...");
        try {
            hwPlayer = new MediaPlayer();
            hwPlayer.setAudioStreamType(AudioManager.STREAM_MUSIC);
            hwPlayer.setDisplay(surfaceHolder);
            hwPlayer.setDataSource(mediaUrl);
            hwPlayer.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    int vw = mp.getVideoWidth();
                    int vh = mp.getVideoHeight();
                    statusTv.setText("HW Player (" + vw + "x" + vh + ")");
                    mp.start();
                }
            });
            hwPlayer.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    if (FfmpegBridge.isAvailable() && !useFfmpeg) {
                        statusTv.setText("Switching to FFmpeg H.265/MKV engine...");
                        useFfmpeg = true;
                        engineBtn.setText("FFMPEG");
                        restartPlayback();
                        return true;
                    }
                    statusTv.setText("Playback error (" + what + "/" + extra + ")");
                    return true;
                }
            });
            hwPlayer.prepareAsync();
        } catch (Throwable t) {
            if (FfmpegBridge.isAvailable()) {
                useFfmpeg = true;
                engineBtn.setText("FFMPEG");
                startFfmpegEngine();
            } else {
                statusTv.setText("Unable to play: " + t.getMessage());
            }
        }
    }

    private void startFfmpegEngine() {
        statusTv.setText("FFmpeg 4.4.5 (H.265/H.264/MKV) — opening...");
        ffHandle = FfmpegBridge.nativeCreateState();
        ffAudioCb = new FfmpegBridge.AudioTrackCallback(new FfmpegBridge.AudioTrackCallback.VideoInfoListener() {
            @Override
            public void onVideoInfo(final int width, final int height, final long durationMs) {
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        statusTv.setText("FFmpeg Engine (" + width + "x" + height + ")");
                    }
                });
            }
        });
        final long handle = ffHandle;
        ffThread = new Thread(new Runnable() {
            @Override
            public void run() {
                final int rc = FfmpegBridge.nativePlay(handle, mediaUrl, surfaceHolder.getSurface(), ffAudioCb);
                if (ffAudioCb != null) ffAudioCb.release();
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (rc < 0) {
                            statusTv.setText("FFmpeg could not open stream (code " + rc + ") — tap FFMPEG to try HW");
                        }
                    }
                });
            }
        }, "MetroFFmpegPlayer");
        ffThread.start();
    }

    private void stopCurrentEngine() {
        if (hwPlayer != null) {
            try { hwPlayer.stop(); } catch (Throwable ignored) {}
            try { hwPlayer.release(); } catch (Throwable ignored) {}
            hwPlayer = null;
        }
        if (ffHandle != 0L) {
            FfmpegBridge.nativeStop(ffHandle);
            if (ffThread != null) {
                try { ffThread.join(1200); } catch (Throwable ignored) {}
                ffThread = null;
            }
            if (ffAudioCb != null) {
                ffAudioCb.release();
                ffAudioCb = null;
            }
            FfmpegBridge.nativeDestroyState(ffHandle);
            ffHandle = 0L;
        }
    }

    private void togglePause() {
        isPaused = !isPaused;
        playPauseBtn.setText(isPaused ? "play" : "pause");
        if (useFfmpeg && ffHandle != 0L) {
            FfmpegBridge.nativeSetPaused(ffHandle, isPaused);
        } else if (hwPlayer != null) {
            try {
                if (isPaused) hwPlayer.pause();
                else hwPlayer.start();
            } catch (Throwable ignored) {}
        }
    }

    private void seekToFraction(double frac) {
        if (useFfmpeg && ffHandle != 0L) {
            long dur = FfmpegBridge.nativeGetDurationMs(ffHandle);
            if (dur > 0) FfmpegBridge.nativeSeekMs(ffHandle, (long) (dur * frac));
        } else if (hwPlayer != null) {
            try {
                int dur = hwPlayer.getDuration();
                if (dur > 0) hwPlayer.seekTo((int) (dur * frac));
            } catch (Throwable ignored) {}
        }
    }

    private void updateProgressUi() {
        if (isLive || seeking) return;
        long pos = 0, dur = 0;
        if (useFfmpeg && ffHandle != 0L) {
            pos = FfmpegBridge.nativeGetPositionMs(ffHandle);
            dur = FfmpegBridge.nativeGetDurationMs(ffHandle);
        } else if (hwPlayer != null) {
            try {
                pos = hwPlayer.getCurrentPosition();
                dur = hwPlayer.getDuration();
            } catch (Throwable ignored) {}
        }
        if (dur > 0) {
            seekBar.setProgress((int) Math.min(1000, (pos * 1000L) / dur));
            timeTv.setText(fmtTime(pos) + " / " + fmtTime(dur));
        }
    }

    private void showCodecProbe() {
        String info = FfmpegBridge.isAvailable()
                ? FfmpegBridge.nativeProbe(mediaUrl)
                : "URL: " + mediaUrl;
        new AlertDialog.Builder(this)
                .setTitle("Stream & Codec Info")
                .setMessage(info + "\n\nSource:\n" + mediaUrl)
                .setPositiveButton("OK", null)
                .show();
    }

    private String fmtTime(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        return String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60);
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

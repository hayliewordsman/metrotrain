package com.metrosuite.media;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.view.Surface;

/**
 * JNI bridge to bundled native FFmpeg 4.4.5 (libmetroffmpeg.so) compiled for Android 4.2.2 (API 17).
 * Supports Matroska (.mkv), H.265 (HEVC), H.264, MP4, MPEG-TS, HLS, AAC/MP3/Opus/Vorbis/AC3/FLAC,
 * ANativeWindow surface rendering, AudioTrack PCM output, and lossless MKV remuxing.
 */
public final class FfmpegBridge {

    private static boolean sLoaded = false;

    static {
        try {
            System.loadLibrary("metroffmpeg");
            sLoaded = true;
        } catch (Throwable t) {
            sLoaded = false;
        }
    }

    public static boolean isAvailable() {
        return sLoaded;
    }

    public interface PlaybackCallback {
        void onVideoInfo(int width, int height, long durationMs);
        void onAudioInit(int sampleRate, int channels);
        void onAudioPcm(byte[] pcm, int length);
    }

    /** Ready-to-use AudioTrack PCM callback for nativePlay. */
    public static class AudioTrackCallback implements PlaybackCallback {
        private AudioTrack track;
        private final VideoInfoListener infoListener;

        public interface VideoInfoListener {
            void onVideoInfo(int width, int height, long durationMs);
        }

        public AudioTrackCallback(VideoInfoListener infoListener) {
            this.infoListener = infoListener;
        }

        @Override
        public void onVideoInfo(int width, int height, long durationMs) {
            if (infoListener != null) infoListener.onVideoInfo(width, height, durationMs);
        }

        @Override
        public void onAudioInit(int sampleRate, int channels) {
            release();
            int chMask = (channels == 1) ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
            int minBuf = AudioTrack.getMinBufferSize(sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 16384;
            try {
                track = new AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        sampleRate,
                        chMask,
                        AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(minBuf * 2, 32768),
                        AudioTrack.MODE_STREAM);
                track.play();
            } catch (Throwable ignored) {
                track = null;
            }
        }

        @Override
        public void onAudioPcm(byte[] pcm, int length) {
            if (track != null && length > 0) {
                try {
                    track.write(pcm, 0, length);
                } catch (Throwable ignored) {}
            }
        }

        public void release() {
            if (track != null) {
                try { track.stop(); } catch (Throwable ignored) {}
                try { track.release(); } catch (Throwable ignored) {}
                track = null;
            }
        }
    }

    public static native String nativeVersion();
    public static native String nativeProbe(String path);
    public static native long nativeCreateState();
    public static native void nativeDestroyState(long handle);
    public static native void nativeStop(long handle);
    public static native void nativeSetPaused(long handle, boolean paused);
    public static native void nativeSeekMs(long handle, long ms);
    public static native long nativeGetPositionMs(long handle);
    public static native long nativeGetDurationMs(long handle);
    public static native int nativePlay(long handle, String url, Surface surface, PlaybackCallback callback);
    public static native int nativeRemuxToMkv(String srcPath, String dstMkvPath);
}

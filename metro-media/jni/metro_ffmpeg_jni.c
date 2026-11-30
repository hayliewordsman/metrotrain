#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <stdio.h>

#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libavutil/avutil.h>
#include <libavutil/imgutils.h>
#include <libavutil/time.h>
#include <libswscale/swscale.h>
#include <libswresample/swresample.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "MetroFFmpeg", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "MetroFFmpeg", __VA_ARGS__)

typedef struct {
    volatile int stop_flag;
    volatile int pause_flag;
    volatile int64_t seek_target_ms;
    volatile int64_t current_pos_ms;
    volatile int64_t duration_ms;
} PlayerState;

JNIEXPORT jstring JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeVersion(JNIEnv *env, jclass cls) {
    char buf[256];
    snprintf(buf, sizeof(buf), "FFmpeg %s (MKV / HEVC H.265 / H.264 / HLS)", av_version_info());
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jstring JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeProbe(JNIEnv *env, jclass cls, jstring jpath) {
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    if (!path) return (*env)->NewStringUTF(env, "Invalid path");

    AVFormatContext *fmt = NULL;
    char out[512];
    if (avformat_open_input(&fmt, path, NULL, NULL) < 0) {
        (*env)->ReleaseStringUTFChars(env, jpath, path);
        return (*env)->NewStringUTF(env, "Unable to open media");
    }
    avformat_find_stream_info(fmt, NULL);

    const char *vcodec = "none";
    const char *acodec = "none";
    int vw = 0, vh = 0, arate = 0;
    for (unsigned int i = 0; i < fmt->nb_streams; i++) {
        AVCodecParameters *par = fmt->streams[i]->codecpar;
        const AVCodecDescriptor *desc = avcodec_descriptor_get(par->codec_id);
        if (par->codec_type == AVMEDIA_TYPE_VIDEO && strcmp(vcodec, "none") == 0) {
            vcodec = desc ? desc->name : "unknown";
            vw = par->width;
            vh = par->height;
        } else if (par->codec_type == AVMEDIA_TYPE_AUDIO && strcmp(acodec, "none") == 0) {
            acodec = desc ? desc->name : "unknown";
            arate = par->sample_rate;
        }
    }
    int64_t dur_sec = (fmt->duration != AV_NOPTS_VALUE && fmt->duration > 0)
            ? (fmt->duration / AV_TIME_BASE) : 0;
    snprintf(out, sizeof(out),
             "Container: %s | Video: %s (%dx%d) | Audio: %s (%d Hz) | Duration: %lld:%02lld",
             fmt->iformat ? fmt->iformat->name : "?",
             vcodec, vw, vh, acodec, arate,
             (long long)(dur_sec / 60), (long long)(dur_sec % 60));

    avformat_close_input(&fmt);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    return (*env)->NewStringUTF(env, out);
}

JNIEXPORT jlong JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeCreateState(JNIEnv *env, jclass cls) {
    PlayerState *st = (PlayerState *)calloc(1, sizeof(PlayerState));
    if (st) st->seek_target_ms = -1;
    return (jlong)(intptr_t)st;
}

JNIEXPORT void JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeDestroyState(JNIEnv *env, jclass cls, jlong handle) {
    PlayerState *st = (PlayerState *)(intptr_t)handle;
    if (st) free(st);
}

JNIEXPORT void JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeStop(JNIEnv *env, jclass cls, jlong handle) {
    PlayerState *st = (PlayerState *)(intptr_t)handle;
    if (st) st->stop_flag = 1;
}

JNIEXPORT void JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeSetPaused(JNIEnv *env, jclass cls, jlong handle, jboolean paused) {
    PlayerState *st = (PlayerState *)(intptr_t)handle;
    if (st) st->pause_flag = paused ? 1 : 0;
}

JNIEXPORT void JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeSeekMs(JNIEnv *env, jclass cls, jlong handle, jlong ms) {
    PlayerState *st = (PlayerState *)(intptr_t)handle;
    if (st) st->seek_target_ms = ms;
}

JNIEXPORT jlong JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeGetPositionMs(JNIEnv *env, jclass cls, jlong handle) {
    PlayerState *st = (PlayerState *)(intptr_t)handle;
    return st ? st->current_pos_ms : 0;
}

JNIEXPORT jlong JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeGetDurationMs(JNIEnv *env, jclass cls, jlong handle) {
    PlayerState *st = (PlayerState *)(intptr_t)handle;
    return st ? st->duration_ms : 0;
}

/**
 * Full native FFmpeg playback loop (supports MKV, H.265/HEVC, H.264, MP4, MPEG-TS, HLS).
 * Renders video frames via ANativeWindow RGBA_8888 and pushes resampled 16-bit stereo PCM
 * to Java's AudioTrack via callback.onAudioPcm(byte[], int).
 */
JNIEXPORT jint JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativePlay(JNIEnv *env, jclass cls,
        jlong handle, jstring jurl, jobject jsurface, jobject jcallback) {
    PlayerState *st = (PlayerState *)(intptr_t)handle;
    if (!st || !jurl || !jsurface) return -1;
    st->stop_flag = 0;
    st->pause_flag = 0;
    st->seek_target_ms = -1;
    st->current_pos_ms = 0;
    st->duration_ms = 0;

    const char *url = (*env)->GetStringUTFChars(env, jurl, NULL);
    if (!url) return -2;

    AVFormatContext *fmt = NULL;
    AVDictionary *opts = NULL;
    av_dict_set(&opts, "reconnect", "1", 0);
    av_dict_set(&opts, "reconnect_streamed", "1", 0);
    av_dict_set(&opts, "rw_timeout", "8000000", 0);

    int ret = avformat_open_input(&fmt, url, NULL, &opts);
    av_dict_free(&opts);
    (*env)->ReleaseStringUTFChars(env, jurl, url);
    if (ret < 0) {
        LOGE("avformat_open_input failed: %d", ret);
        return -3;
    }

    if (avformat_find_stream_info(fmt, NULL) < 0) {
        avformat_close_input(&fmt);
        return -4;
    }

    if (fmt->duration != AV_NOPTS_VALUE && fmt->duration > 0) {
        st->duration_ms = fmt->duration / 1000;
    }

    int vIdx = av_find_best_stream(fmt, AVMEDIA_TYPE_VIDEO, -1, -1, NULL, 0);
    int aIdx = av_find_best_stream(fmt, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0);

    AVCodecContext *vCtx = NULL;
    AVCodecContext *aCtx = NULL;
    struct SwsContext *sws = NULL;
    struct SwrContext *swr = NULL;
    ANativeWindow *win = ANativeWindow_fromSurface(env, jsurface);

    int outW = 0, outH = 0;
    if (vIdx >= 0) {
        const AVCodec *vc = avcodec_find_decoder(fmt->streams[vIdx]->codecpar->codec_id);
        if (vc) {
            vCtx = avcodec_alloc_context3(vc);
            avcodec_parameters_to_context(vCtx, fmt->streams[vIdx]->codecpar);
            vCtx->thread_count = 2;
            if (avcodec_open2(vCtx, vc, NULL) == 0 && win) {
                outW = vCtx->width;
                outH = vCtx->height;
                // Cap software scaling on 4.2.2 tablets to 1280x720 for smooth H.265/HEVC playback
                if (outW > 1280) {
                    outH = (int)((int64_t)outH * 1280 / outW);
                    outW = 1280;
                }
                outW = (outW + 1) & ~1;
                outH = (outH + 1) & ~1;
                ANativeWindow_setBuffersGeometry(win, outW, outH, WINDOW_FORMAT_RGBA_8888);
                sws = sws_getContext(vCtx->width, vCtx->height, vCtx->pix_fmt,
                        outW, outH, AV_PIX_FMT_RGBA, SWS_FAST_BILINEAR, NULL, NULL, NULL);
            }
        }
    }

    jclass cbCls = jcallback ? (*env)->GetObjectClass(env, jcallback) : NULL;
    jmethodID mInitAudio = cbCls ? (*env)->GetMethodID(env, cbCls, "onAudioInit", "(II)V") : NULL;
    jmethodID mWriteAudio = cbCls ? (*env)->GetMethodID(env, cbCls, "onAudioPcm", "([BI)V") : NULL;
    jmethodID mVideoInfo = cbCls ? (*env)->GetMethodID(env, cbCls, "onVideoInfo", "(IIJ)V") : NULL;

    if (mVideoInfo && jcallback) {
        (*env)->CallVoidMethod(env, jcallback, mVideoInfo, (jint)outW, (jint)outH, (jlong)st->duration_ms);
    }

    int outSampleRate = 44100;
    jbyteArray audioBufArr = NULL;
    uint8_t *audioOutBuf = NULL;
    int audioOutBufSize = 0;

    if (aIdx >= 0 && mInitAudio && mWriteAudio) {
        const AVCodec *ac = avcodec_find_decoder(fmt->streams[aIdx]->codecpar->codec_id);
        if (ac) {
            aCtx = avcodec_alloc_context3(ac);
            avcodec_parameters_to_context(aCtx, fmt->streams[aIdx]->codecpar);
            if (avcodec_open2(aCtx, ac, NULL) == 0) {
                outSampleRate = aCtx->sample_rate > 0 ? aCtx->sample_rate : 44100;
                int64_t inLayout = aCtx->channel_layout
                        ? aCtx->channel_layout
                        : av_get_default_channel_layout(aCtx->channels > 0 ? aCtx->channels : 2);
                swr = swr_alloc_set_opts(NULL,
                        AV_CH_LAYOUT_STEREO, AV_SAMPLE_FMT_S16, outSampleRate,
                        inLayout, aCtx->sample_fmt, aCtx->sample_rate, 0, NULL);
                if (swr && swr_init(swr) >= 0) {
                    (*env)->CallVoidMethod(env, jcallback, mInitAudio, (jint)outSampleRate, (jint)2);
                    audioOutBufSize = 192000;
                    audioOutBuf = (uint8_t *)av_malloc(audioOutBufSize);
                    audioBufArr = (*env)->NewByteArray(env, audioOutBufSize);
                }
            }
        }
    }

    AVPacket *pkt = av_packet_alloc();
    AVFrame *frame = av_frame_alloc();
    AVFrame *rgbaFrame = av_frame_alloc();
    uint8_t *rgbaBuf = NULL;
    if (outW > 0 && outH > 0) {
        int numBytes = av_image_get_buffer_size(AV_PIX_FMT_RGBA, outW, outH, 1);
        rgbaBuf = (uint8_t *)av_malloc(numBytes);
        av_image_fill_arrays(rgbaFrame->data, rgbaFrame->linesize, rgbaBuf, AV_PIX_FMT_RGBA, outW, outH, 1);
    }

    int64_t startWallUs = av_gettime_relative();
    int64_t firstPtsMs = -1;

    while (!st->stop_flag) {
        if (st->pause_flag) {
            usleep(25000);
            startWallUs = av_gettime_relative() - (st->current_pos_ms * 1000LL);
            continue;
        }
        if (st->seek_target_ms >= 0) {
            int64_t targetUs = st->seek_target_ms * 1000LL;
            st->seek_target_ms = -1;
            if (av_seek_frame(fmt, -1, targetUs, AVSEEK_FLAG_BACKWARD) >= 0) {
                if (vCtx) avcodec_flush_buffers(vCtx);
                if (aCtx) avcodec_flush_buffers(aCtx);
                firstPtsMs = -1;
                startWallUs = av_gettime_relative();
            }
        }

        int rr = av_read_frame(fmt, pkt);
        if (rr < 0) break;

        if (pkt->stream_index == vIdx && vCtx && sws && win && rgbaBuf) {
            if (avcodec_send_packet(vCtx, pkt) == 0) {
                while (!st->stop_flag && avcodec_receive_frame(vCtx, frame) == 0) {
                    int64_t pts = (frame->best_effort_timestamp != AV_NOPTS_VALUE)
                            ? frame->best_effort_timestamp : 0;
                    AVRational tb = fmt->streams[vIdx]->time_base;
                    int64_t ptsMs = (int64_t)(pts * av_q2d(tb) * 1000.0);
                    if (firstPtsMs < 0) {
                        firstPtsMs = ptsMs;
                        startWallUs = av_gettime_relative();
                    }
                    st->current_pos_ms = ptsMs;

                    int64_t elapsedMs = (av_gettime_relative() - startWallUs) / 1000;
                    int64_t targetMs = ptsMs - firstPtsMs;
                    if (targetMs > elapsedMs && (targetMs - elapsedMs) < 500) {
                        usleep((useconds_t)((targetMs - elapsedMs) * 1000));
                    }

                    sws_scale(sws, (const uint8_t * const *)frame->data, frame->linesize,
                            0, vCtx->height, rgbaFrame->data, rgbaFrame->linesize);

                    ANativeWindow_Buffer buf;
                    if (ANativeWindow_lock(win, &buf, NULL) == 0) {
                        uint8_t *dst = (uint8_t *)buf.bits;
                        int dstStride = buf.stride * 4;
                        int srcStride = rgbaFrame->linesize[0];
                        int copyW = (outW < buf.width ? outW : buf.width) * 4;
                        int copyH = outH < buf.height ? outH : buf.height;
                        for (int y = 0; y < copyH; y++) {
                            memcpy(dst + y * dstStride, rgbaFrame->data[0] + y * srcStride, copyW);
                        }
                        ANativeWindow_unlockAndPost(win);
                    }
                }
            }
        } else if (pkt->stream_index == aIdx && aCtx && swr && audioOutBuf && audioBufArr) {
            if (avcodec_send_packet(aCtx, pkt) == 0) {
                while (!st->stop_flag && avcodec_receive_frame(aCtx, frame) == 0) {
                    int maxOutSamples = audioOutBufSize / 4;
                    uint8_t *outPlanes[1] = { audioOutBuf };
                    int converted = swr_convert(swr, outPlanes, maxOutSamples,
                            (const uint8_t **)frame->data, frame->nb_samples);
                    if (converted > 0) {
                        int bytes = converted * 4; // 2ch * 16-bit
                        if (bytes > audioOutBufSize) bytes = audioOutBufSize;
                        (*env)->SetByteArrayRegion(env, audioBufArr, 0, bytes, (const jbyte *)audioOutBuf);
                        (*env)->CallVoidMethod(env, jcallback, mWriteAudio, audioBufArr, (jint)bytes);
                    }
                }
            }
        }
        av_packet_unref(pkt);
    }

    if (rgbaBuf) av_free(rgbaBuf);
    if (audioOutBuf) av_free(audioOutBuf);
    if (audioBufArr) (*env)->DeleteLocalRef(env, audioBufArr);
    av_frame_free(&rgbaFrame);
    av_frame_free(&frame);
    av_packet_free(&pkt);
    if (swr) swr_free(&swr);
    if (sws) sws_freeContext(sws);
    if (vCtx) avcodec_free_context(&vCtx);
    if (aCtx) avcodec_free_context(&aCtx);
    if (win) ANativeWindow_release(win);
    avformat_close_input(&fmt);
    return 0;
}

/**
 * Lossless Matroska (.mkv) remuxer supporting H.265 (HEVC), H.264, MPEG-4, VP8/VP9 & audio tracks.
 */
JNIEXPORT jint JNICALL
Java_com_metrosuite_media_FfmpegBridge_nativeRemuxToMkv(JNIEnv *env, jclass cls,
        jstring jsrc, jstring jdst) {
    const char *src = (*env)->GetStringUTFChars(env, jsrc, NULL);
    const char *dst = (*env)->GetStringUTFChars(env, jdst, NULL);
    if (!src || !dst) return -1;

    AVFormatContext *inFmt = NULL;
    AVFormatContext *outFmt = NULL;
    int ret = avformat_open_input(&inFmt, src, NULL, NULL);
    if (ret < 0) goto cleanup;
    if ((ret = avformat_find_stream_info(inFmt, NULL)) < 0) goto cleanup;

    ret = avformat_alloc_output_context2(&outFmt, NULL, "matroska", dst);
    if (ret < 0 || !outFmt) goto cleanup;

    for (unsigned int i = 0; i < inFmt->nb_streams; i++) {
        AVStream *inSt = inFmt->streams[i];
        AVStream *outSt = avformat_new_stream(outFmt, NULL);
        if (!outSt) { ret = -10; goto cleanup; }
        avcodec_parameters_copy(outSt->codecpar, inSt->codecpar);
        outSt->codecpar->codec_tag = 0;
        outSt->time_base = inSt->time_base;
    }

    if (!(outFmt->oformat->flags & AVFMT_NOFILE)) {
        if ((ret = avio_open(&outFmt->pb, dst, AVIO_FLAG_WRITE)) < 0) goto cleanup;
    }
    if ((ret = avformat_write_header(outFmt, NULL)) < 0) goto cleanup;

    AVPacket *pkt = av_packet_alloc();
    while (av_read_frame(inFmt, pkt) >= 0) {
        AVStream *inSt = inFmt->streams[pkt->stream_index];
        AVStream *outSt = outFmt->streams[pkt->stream_index];
        av_packet_rescale_ts(pkt, inSt->time_base, outSt->time_base);
        pkt->pos = -1;
        av_interleaved_write_frame(outFmt, pkt);
        av_packet_unref(pkt);
    }
    av_packet_free(&pkt);
    av_write_trailer(outFmt);
    ret = 0;

cleanup:
    if (outFmt) {
        if (!(outFmt->oformat->flags & AVFMT_NOFILE) && outFmt->pb) {
            avio_closep(&outFmt->pb);
        }
        avformat_free_context(outFmt);
    }
    if (inFmt) avformat_close_input(&inFmt);
    (*env)->ReleaseStringUTFChars(env, jsrc, src);
    (*env)->ReleaseStringUTFChars(env, jdst, dst);
    return ret;
}

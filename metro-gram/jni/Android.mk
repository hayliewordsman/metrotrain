LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := metrotd
LOCAL_SRC_FILES := metro_td_jni.c
LOCAL_LDLIBS := -ldl -llog
LOCAL_CFLAGS := -O2 -Wall -Wextra
include $(BUILD_SHARED_LIBRARY)

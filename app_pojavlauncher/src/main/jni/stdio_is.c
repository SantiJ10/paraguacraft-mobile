#include <jni.h>
#include <sys/types.h>
#include <stdbool.h>
#include <unistd.h>
#include <pthread.h>
#include <stdio.h>
#include <fcntl.h>
#include <string.h>
#include <errno.h>
#include <stdlib.h>
#include <time.h>
#include <environ/environ.h>

#include "stdio_is.h"

//
// Created by maks on 17.02.21.
//

static volatile jobject exitTrap_ctx;
static volatile jclass exitTrap_exitClass;
static volatile jmethodID exitTrap_staticMethod;
static JavaVM *exitTrap_jvm;

static int pfd[2];
static pthread_t logger;
static jmethodID logger_onEventLogged;
static jobject logListener = NULL;
static pthread_mutex_t log_listener_mutex = PTHREAD_MUTEX_INITIALIZER;
static int latestlog_fd = -1;

#define LOG_SYNC_INTERVAL_NS (2LL * 1000000000LL)

static long long last_sync_ns = 0;

static long long monotonic_ns(void) {
    struct timespec ts;
    if(clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return (long long)ts.tv_sec * 1000000000LL + (long long)ts.tv_nsec;
}

static bool containsSensitiveToken(const char* buf) {
    return strstr(buf, "Session ID is") != NULL
        || strstr(buf, "--accessToken") != NULL
        || strstr(buf, "refresh_token=") != NULL
        || strstr(buf, "Bearer eyJ") != NULL
        || strstr(buf, "XBL3.0 x=") != NULL;
}

// Replaces invalid UTF-8 bytes with '?' so JNI NewStringUTF never aborts ART on split multibyte reads.
static void sanitizeUtf8InPlace(char* buf, ssize_t len) {
    ssize_t i = 0;
    while (i < len) {
        unsigned char c = (unsigned char) buf[i];
        if (c == 0) {
            buf[i] = ' ';
            i++;
        } else if (c < 0x80) {
            i++;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < len && ((unsigned char) buf[i + 1] & 0xC0) == 0x80 && c >= 0xC2) {
            i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < len
                && ((unsigned char) buf[i + 1] & 0xC0) == 0x80
                && ((unsigned char) buf[i + 2] & 0xC0) == 0x80) {
            i += 3;
        } else {
            // 4-byte UTF-8 is not valid Modified UTF-8 for NewStringUTF, and truncated sequences abort ART.
            buf[i] = '?';
            i++;
        }
    }
}

static bool recordBuffer(const char* buf, ssize_t len) {
    if (containsSensitiveToken(buf)) return false;
    int fd = latestlog_fd;
    if (fd != -1) {
        ssize_t ignored = write(fd, buf, (size_t) len);
        (void) ignored;
        long long now = monotonic_ns();
        if (now - last_sync_ns >= LOG_SYNC_INTERVAL_NS) {
            last_sync_ns = now;
            fdatasync(fd);
        }
    }
    return true;
}

static void dispatchToLogListener(JNIEnv* env, jstring text) {
    pthread_mutex_lock(&log_listener_mutex);
    jobject localListener = logListener != NULL ? (*env)->NewLocalRef(env, logListener) : NULL;
    pthread_mutex_unlock(&log_listener_mutex);
    if (localListener != NULL) {
        (*env)->CallVoidMethod(env, localListener, logger_onEventLogged, text);
        (*env)->DeleteLocalRef(env, localListener);
    }
}

static void *logger_thread(void* arg) {
    (void) arg;
    JNIEnv *env;
    JavaVM* dvm = pojav_environ->dalvikJavaVMPtr;
    if ((*dvm)->AttachCurrentThread(dvm, &env, NULL) != JNI_OK) {
        return NULL;
    }
    ssize_t rsize;
    char buf[2050];
    while ((rsize = read(pfd[0], buf, sizeof(buf) - 1)) > 0) {
        buf[rsize] = 0x00; // NUL-terminate BEFORE recordBuffer/strstr
        bool shouldRecordString = recordBuffer(buf, rsize);
        if (buf[rsize - 1] == '\n') {
            rsize = rsize - 1;
            buf[rsize] = 0x00;
        }
        if (shouldRecordString) {
            pthread_mutex_lock(&log_listener_mutex);
            bool hasListener = (logListener != NULL);
            pthread_mutex_unlock(&log_listener_mutex);
            if (hasListener) {
                sanitizeUtf8InPlace(buf, rsize);
                jstring writeString = (*env)->NewStringUTF(env, buf);
                if (writeString != NULL) {
                    dispatchToLogListener(env, writeString);
                    (*env)->DeleteLocalRef(env, writeString);
                }
            }
        }
    }
    (*dvm)->DetachCurrentThread(dvm);
    return NULL;
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_Logger_begin(JNIEnv *env, __attribute((unused)) jclass clazz, jstring logPath) {
    if (latestlog_fd != -1) {
        int localfd = latestlog_fd;
        latestlog_fd = -1;
        fdatasync(localfd);
        close(localfd);
    }
    if (logger_onEventLogged == NULL) {
        jclass eventLogListener = (*env)->FindClass(env, "net/kdt/pojavlaunch/Logger$eventLogListener");
        logger_onEventLogged = (*env)->GetMethodID(env, eventLogListener, "onEventLogged", "(Ljava/lang/String;)V");
    }
    jclass ioeClass = (*env)->FindClass(env, "java/io/IOException");

    setvbuf(stdout, 0, _IOLBF, 0);
    setvbuf(stderr, 0, _IONBF, 0);

    pipe(pfd);
    dup2(pfd[1], 1);
    dup2(pfd[1], 2);

    last_sync_ns = monotonic_ns();
    const char* logFilePath = (*env)->GetStringUTFChars(env, logPath, NULL);
    latestlog_fd = open(logFilePath, O_WRONLY | O_TRUNC | O_CREAT, 0644);
    (*env)->ReleaseStringUTFChars(env, logPath, logFilePath);
    if (latestlog_fd == -1) {
        (*env)->ThrowNew(env, ioeClass, strerror(errno));
        return;
    }

    int result = pthread_create(&logger, 0, logger_thread, NULL);
    if (result != 0) {
        close(latestlog_fd);
        latestlog_fd = -1;
        (*env)->ThrowNew(env, ioeClass, strerror(result));
        return;
    }
    pthread_detach(logger);
}

_Noreturn void nominal_exit(int code, bool is_signal) {
    // Flush stdout/stderr and latestlog.txt BEFORE launching ExitActivity so CrashDiagnosis sees the full trace.
    fflush(stdout);
    fflush(stderr);
    int fd = latestlog_fd;
    if (fd != -1) {
        fdatasync(fd);
    }

    JNIEnv *env;
    jint errorCode = (*exitTrap_jvm)->GetEnv(exitTrap_jvm, (void**)&env, JNI_VERSION_1_6);
    if (errorCode == JNI_EDETACHED) {
        errorCode = (*exitTrap_jvm)->AttachCurrentThread(exitTrap_jvm, &env, NULL);
    }
    if (errorCode != JNI_OK) {
        killpg(getpgrp(), SIGTERM);
    }
    if (code != 0) {
        (*env)->CallStaticVoidMethod(env, exitTrap_exitClass, exitTrap_staticMethod, exitTrap_ctx, code, is_signal);
    }
    (*env)->DeleteGlobalRef(env, exitTrap_ctx);
    (*env)->DeleteGlobalRef(env, exitTrap_exitClass);

    jclass systemClass = (*env)->FindClass(env,"java/lang/System");
    jmethodID exitMethod = (*env)->GetStaticMethodID(env, systemClass, "exit", "(I)V");
    (*env)->CallStaticVoidMethod(env, systemClass, exitMethod, 0);
    while(1) {}
}

JNIEXPORT void JNICALL Java_net_kdt_pojavlaunch_Logger_appendToLog(JNIEnv *env, __attribute((unused)) jclass clazz, jstring text) {
    if (text == NULL) return;
    jsize appendStringLength = (*env)->GetStringUTFLength(env, text);
    char* newChars = (char*) malloc((size_t) appendStringLength + 2);
    if (newChars == NULL) return;
    (*env)->GetStringUTFRegion(env, text, 0, (*env)->GetStringLength(env, text), newChars);
    newChars[appendStringLength] = '\n';
    newChars[appendStringLength + 1] = 0;
    bool shouldDispatch = recordBuffer(newChars, appendStringLength + 1);
    free(newChars);
    if (shouldDispatch) {
        dispatchToLogListener(env, text);
    }
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_Logger_setLogListener(JNIEnv *env, __attribute((unused)) jclass clazz, jobject log_listener) {
    jobject newRef = log_listener != NULL ? (*env)->NewGlobalRef(env, log_listener) : NULL;
    pthread_mutex_lock(&log_listener_mutex);
    jobject oldRef = logListener;
    logListener = newRef;
    pthread_mutex_unlock(&log_listener_mutex);
    if (oldRef != NULL) {
        (*env)->DeleteGlobalRef(env, oldRef);
    }
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_utils_JREUtils_setupExitMethod(JNIEnv *env, jclass clazz,
                                                        jobject context) {
    exitTrap_ctx = (*env)->NewGlobalRef(env, context);
    (*env)->GetJavaVM(env, &exitTrap_jvm);
    exitTrap_exitClass = (*env)->NewGlobalRef(env, (*env)->FindClass(env, "net/kdt/pojavlaunch/ExitActivity"));
    exitTrap_staticMethod = (*env)->GetStaticMethodID(env, exitTrap_exitClass, "showExitMessage", "(Landroid/content/Context;IZ)V");
}

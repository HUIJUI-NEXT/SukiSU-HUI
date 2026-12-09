//
// Created by Tungsten on 2022/10/12.
//

#ifndef _GNU_SOURCE
#define _GNU_SOURCE 1
#endif

#include <fcntl.h>
#include <unistd.h>
#include <jni.h>
#include <stdlib.h>
#include <assert.h>
#include <android/log.h>
#include <string.h>
#include "log.h"
#include <sys/mman.h>
#include <pthread.h>
#include <stdbool.h>
#include <errno.h>
#include <stdio.h>
#include <stdatomic.h>

static volatile jobject exitTrap_bridge;
static volatile jmethodID exitTrap_method;
static JavaVM *exitTrap_jvm;
static atomic_flag exit_in_progress = ATOMIC_FLAG_INIT;
typedef struct {
    JavaVM *vm;
    jobject bridge;
    jmethodID method;
    int read_fd;
} LogPipeContext;

static pthread_mutex_t log_redirect_lock = PTHREAD_MUTEX_INITIALIZER;
static bool log_redirected;

void correctUtfBytes(char *bytes) {
    char three = 0;
    while (*bytes != '\0') {
        unsigned char utf8 = *(bytes++);
        three = 0;
        // Switch on the high four bits.
        switch (utf8 >> 4) {
            case 0x00:
            case 0x01:
            case 0x02:
            case 0x03:
            case 0x04:
            case 0x05:
            case 0x06:
            case 0x07:
                // Bit pattern 0xxx. No need for any extra bytes.
                break;
            case 0x08:
            case 0x09:
            case 0x0a:
            case 0x0b:
            case 0x0f:
                /*
                 * Bit pattern 10xx or 1111, which are illegal start bytes.
                 * Note: 1111 is valid for normal UTF-8, but not the
                 * modified UTF-8 used here.
                 */
                *(bytes - 1) = '?';
                break;
            case 0x0e:
                // Bit pattern 1110, so there are two additional bytes.
                utf8 = *(bytes++);
                if ((utf8 & 0xc0) != 0x80) {
                    --bytes;
                    *(bytes - 1) = '?';
                    break;
                }
                three = 1;
                // Fall through to take care of the final byte.
            case 0x0c:
            case 0x0d:
                // Bit pattern 110x, so there is one additional byte.
                utf8 = *(bytes++);
                if ((utf8 & 0xc0) != 0x80) {
                    --bytes;
                    if (three)--bytes;
                    *(bytes - 1) = '?';
                }
                break;
        }
    }
}

static void *logger_thread(void *argument) {
    LogPipeContext *context = argument;
    JNIEnv *env = NULL;
    bool attached = (*context->vm)->AttachCurrentThread(context->vm, &env, NULL) == JNI_OK;
    bool forward_to_java = attached;
    if (!attached) {
        __android_log_print(ANDROID_LOG_ERROR, "HCLProRuntime", "Could not attach log reader; draining to logcat");
    }
    char buffer[2048];
    for (;;) {
        ssize_t size = read(context->read_fd, buffer, sizeof(buffer) - 1);
        if (size < 0) {
            if (errno == EINTR) continue;
            __android_log_print(ANDROID_LOG_ERROR, "HCLProRuntime", "Log pipe read failed: %s", strerror(errno));
            break;
        }
        // EOF is terminal. Retrying read() here would spin at 100% CPU forever.
        if (size == 0) break;
        buffer[size] = '\0';
        if (!forward_to_java) {
            __android_log_print(ANDROID_LOG_DEBUG, "HCLProRuntime", "%s", buffer);
            continue;
        }
        correctUtfBytes(buffer);
        jstring message = (*env)->NewStringUTF(env, buffer);
        if (message != NULL) {
            (*env)->CallVoidMethod(env, context->bridge, context->method, message);
            (*env)->DeleteLocalRef(env, message);
        }
        if ((*env)->ExceptionCheck(env)) {
            // A failed Java log callback must not poison every subsequent JNI call or block the game.
            (*env)->ExceptionClear(env);
            forward_to_java = false;
            __android_log_print(ANDROID_LOG_ERROR, "HCLProRuntime", "Java log callback failed; continuing in logcat");
        }
    }
    close(context->read_fd);
    if (attached) {
        (*env)->DeleteGlobalRef(env, context->bridge);
        (*context->vm)->DetachCurrentThread(context->vm);
    }
    free(context);
    pthread_mutex_lock(&log_redirect_lock);
    log_redirected = false;
    pthread_mutex_unlock(&log_redirect_lock);
    return NULL;
}

static int duplicate_fd(int source, int destination) {
    int result;
    do { result = dup2(source, destination); } while (result < 0 && errno == EINTR);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_tungsten_fclauncher_bridge_FCLBridge_redirectStdio(JNIEnv *env, jobject bridge,
                                                          jstring path) {
    (void) path;
    pthread_mutex_lock(&log_redirect_lock);
    if (log_redirected) {
        pthread_mutex_unlock(&log_redirect_lock);
        return 0;
    }
    int result = 1;
    int descriptors[2] = {-1, -1};
    int saved_stdout = -1;
    int saved_stderr = -1;
    LogPipeContext *context = calloc(1, sizeof(*context));
    if (context == NULL) goto cleanup;
    jclass bridge_class = (*env)->GetObjectClass(env, bridge);
    if (bridge_class == NULL) goto cleanup;
    context->method = (*env)->GetMethodID(env, bridge_class, "receiveLog", "(Ljava/lang/String;)V");
    (*env)->DeleteLocalRef(env, bridge_class);
    if (context->method == NULL) { result = 4; goto cleanup; }
    if ((*env)->GetJavaVM(env, &context->vm) != JNI_OK) goto cleanup;
    context->bridge = (*env)->NewGlobalRef(env, bridge);
    if (context->bridge == NULL) goto cleanup;
    if (pipe2(descriptors, O_CLOEXEC) < 0) goto cleanup;
    context->read_fd = descriptors[0];
    // Retain the original streams so setup failures can restore them instead of leaving a broken pipe.
    saved_stdout = dup(STDOUT_FILENO);
    saved_stderr = dup(STDERR_FILENO);
    if (saved_stdout < 0 || saved_stderr < 0) goto cleanup;
    pthread_t logger;
    if (pthread_create(&logger, NULL, logger_thread, context) != 0) { result = 5; goto cleanup; }
    pthread_detach(logger);
    log_redirected = true;
    // Ownership of the read descriptor and global reference has transferred to logger_thread.
    context = NULL;
    descriptors[0] = -1;
    if (duplicate_fd(descriptors[1], STDOUT_FILENO) != STDOUT_FILENO
            || duplicate_fd(descriptors[1], STDERR_FILENO) != STDERR_FILENO) {
        duplicate_fd(saved_stdout, STDOUT_FILENO);
        duplicate_fd(saved_stderr, STDERR_FILENO);
        result = 2;
        goto cleanup;
    }
    setvbuf(stdout, NULL, _IOLBF, 0);
    setvbuf(stderr, NULL, _IONBF, 0);
    result = 0;
cleanup:
    if (descriptors[0] >= 0) close(descriptors[0]);
    if (descriptors[1] >= 0) close(descriptors[1]);
    if (saved_stdout >= 0) close(saved_stdout);
    if (saved_stderr >= 0) close(saved_stderr);
    if (context != NULL) {
        if (context->bridge != NULL) (*env)->DeleteGlobalRef(env, context->bridge);
        free(context);
    }
    pthread_mutex_unlock(&log_redirect_lock);
    if (result == 0) FCL_LOG("HCL Pro log pipe ready.");
    return result;
}

JNIEXPORT void JNICALL
Java_com_tungsten_fclauncher_bridge_FCLBridge_setenv(JNIEnv *env, jobject jobject, jstring str1,
                                                     jstring str2) {
    char const *name = (*env)->GetStringUTFChars(env, str1, 0);
    char const *value = (*env)->GetStringUTFChars(env, str2, 0);

    setenv(name, value, 1);

    (*env)->ReleaseStringUTFChars(env, str1, name);
    (*env)->ReleaseStringUTFChars(env, str2, value);
}

_Noreturn void nominal_exit(int code) {
    if (atomic_flag_test_and_set_explicit(&exit_in_progress, memory_order_relaxed)) _exit(code);
    // JNI may be unavailable after a failed JVM start. Do not dereference a null VM or kill a process group.
    if (exitTrap_jvm == NULL) _exit(code);
    JNIEnv *env = NULL;
    jint status = (*exitTrap_jvm)->GetEnv(exitTrap_jvm, (void **) &env, JNI_VERSION_1_6);
    if (status == JNI_EDETACHED) status = (*exitTrap_jvm)->AttachCurrentThread(exitTrap_jvm, &env, NULL);
    if (status != JNI_OK || env == NULL) _exit(code);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    if (code != 0 && exitTrap_bridge != NULL && exitTrap_method != NULL) {
        (*env)->CallVoidMethod(env, exitTrap_bridge, exitTrap_method, code);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    }
    if (exitTrap_bridge != NULL) {
        (*env)->DeleteGlobalRef(env, exitTrap_bridge);
        exitTrap_bridge = NULL;
    }
    // Give Android its normal shutdown path first, then use a terminating fallback if it returns.
    jclass system_class = (*env)->FindClass(env, "java/lang/System");
    if (system_class != NULL) {
        jmethodID exit_method = (*env)->GetStaticMethodID(env, system_class, "exit", "(I)V");
        if (exit_method != NULL) (*env)->CallStaticVoidMethod(env, system_class, exit_method, 0);
    }
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    _exit(code);
}

JNIEXPORT void JNICALL
Java_com_tungsten_fclauncher_bridge_FCLBridge_setupExitTrap(JNIEnv *env, jobject caller,
                                                          jobject bridge) {
    (void) caller;
    jclass bridge_class = (*env)->GetObjectClass(env, bridge);
    if (bridge_class == NULL) return;
    jmethodID method = (*env)->GetMethodID(env, bridge_class, "onExit", "(I)V");
    (*env)->DeleteLocalRef(env, bridge_class);
    if (method == NULL) return;
    JavaVM *vm;
    if ((*env)->GetJavaVM(env, &vm) != JNI_OK) return;
    jobject reference = (*env)->NewGlobalRef(env, bridge);
    if (reference == NULL) return;
    if (exitTrap_bridge != NULL) (*env)->DeleteGlobalRef(env, exitTrap_bridge);
    exitTrap_jvm = vm;
    exitTrap_bridge = reference;
    exitTrap_method = method;
}

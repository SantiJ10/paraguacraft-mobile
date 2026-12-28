//
// Created by maks on 05.01.2025.
//

#include "jvm_hooks.h"
#include <libgen.h>
#include <string.h>
#include <stdlib.h>
#include <dlfcn.h>

#include "environ/environ.h"
#include "utils.h"

static jint (*orig_ProcessImpl_forkAndExec)(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath, jbyteArray prog, jbyteArray argBlock, jint argc, jbyteArray envBlock, jint envc, jbyteArray dir, jintArray std_fds, jboolean redirectErrorStream);

// Turn a C-style string into a Java byte array
static jbyteArray stringToBytes(JNIEnv *env, const char* string) {
    const jsize string_data_len = (jsize)(strlen(string) + 1);
    jbyteArray result = (*env)->NewByteArray(env, (jsize)string_data_len);
    (*env)->SetByteArrayRegion(env, result, 0, (jsize)string_data_len, (const jbyte*) string);
    return result;
}

// Replace the env block with the one that has the desired LD_LIBRARY_PATH/PATH.
// (Due to my laziness this ignores the current contents of the block)
static void replaceLibPathInEnvBlock(JNIEnv *env, jbyteArray* envBlock, jint* envc, const char* directory) {
    static bool env_block_replacement_warning = false;
    if(*envBlock != NULL && !env_block_replacement_warning) {
        printf("exec_hooks WARN: replaceLibPathInEnvBlock does not preserve original env. Please notify PojavLauncherTeam if you need that feature\n");
        env_block_replacement_warning = true;
    }
    char envStr[1024];
    jsize new_envl = snprintf(envStr, sizeof(envStr) / sizeof(char), "LD_LIBRARY_PATH=%s%cPATH=%s", directory, 0 ,directory) + 1;
    jbyteArray newBlock = (*env)->NewByteArray(env, new_envl);
    (*env)->SetByteArrayRegion(env, newBlock, 0, new_envl, (jbyte*) envStr);
    *envBlock = newBlock;
    *envc = 2;
}

/**
 * Hooked version of java.lang.UNIXProcess.forkAndExec()
 * which is used to handle the "open" command and "ffmpeg" invocations
 */
static jint hooked_ProcessImpl_forkAndExec(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath, jbyteArray prog, jbyteArray argBlock, jint argc, jbyteArray envBlock, jint envc, jbyteArray dir, jintArray std_fds, jboolean redirectErrorStream) {
    jsize progLen = (*env)->GetArrayLength(env, prog);
    char* progCopy = (char*) malloc((size_t) progLen + 1);
    if (progCopy == NULL) {
        return orig_ProcessImpl_forkAndExec(env, process, mode, helperpath, prog, argBlock, argc, envBlock, envc, dir, std_fds, redirectErrorStream);
    }
    (*env)->GetByteArrayRegion(env, prog, 0, progLen, (jbyte*) progCopy);
    progCopy[progLen] = '\0';
    const char* pProgBaseName = basename(progCopy);
    const size_t basename_len = strlen(pProgBaseName);
    char* prog_basename = (char*) malloc(basename_len + 1);
    if (prog_basename != NULL) {
        memcpy(prog_basename, pProgBaseName, basename_len + 1);
    }
    free(progCopy);
    if (prog_basename == NULL) {
        return orig_ProcessImpl_forkAndExec(env, process, mode, helperpath, prog, argBlock, argc, envBlock, envc, dir, std_fds, redirectErrorStream);
    }

    if(strcmp(prog_basename, "xdg-open") == 0) {
        free(prog_basename);
        // When invoking xdg-open, send the open URL into Android
        Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard(env, NULL, CLIPBOARD_OPEN, argBlock);
        return 0;
    }else if(strcmp(prog_basename, "ffmpeg") == 0) {
        // When invoking ffmpeg, always replace the program path with the path to ffmpeg from the plugin.
        const char* ffmpeg_path = getenv("POJAV_FFMPEG_PATH");
        if(ffmpeg_path != NULL) {
            char* ffmpegCopy = strdup(ffmpeg_path);
            if (ffmpegCopy != NULL) {
                replaceLibPathInEnvBlock(env, &envBlock, &envc, dirname(ffmpegCopy));
                free(ffmpegCopy);
            }
            prog = stringToBytes(env, ffmpeg_path);
        }
    }
    free(prog_basename);
    return orig_ProcessImpl_forkAndExec(env, process, mode, helperpath, prog, argBlock, argc, envBlock, envc, dir, std_fds, redirectErrorStream);
}

// Hook the forkAndExec method in the Java runtime for custom executable overriding.
void hookExec(JNIEnv *env) {
    jclass hookClass;
    orig_ProcessImpl_forkAndExec = dlsym(RTLD_DEFAULT, "Java_java_lang_UNIXProcess_forkAndExec");
    if (!orig_ProcessImpl_forkAndExec) {
        orig_ProcessImpl_forkAndExec = dlsym(RTLD_DEFAULT, "Java_java_lang_ProcessImpl_forkAndExec");
        hookClass = (*env)->FindClass(env, "java/lang/ProcessImpl");
    } else {
        hookClass = (*env)->FindClass(env, "java/lang/UNIXProcess");
    }
    JNINativeMethod methods[] = {
            {"forkAndExec", "(I[B[B[BI[BI[B[IZ)I", (void *)&hooked_ProcessImpl_forkAndExec}
    };
    (*env)->RegisterNatives(env, hookClass, methods, 1);
    printf("Registered forkAndExec\n");
}
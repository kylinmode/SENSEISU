// SPDX-License-Identifier: GPL-2.0
/*
 * libssu_host.so - 注入进宿主应用进程后运行的模块
 *
 * 职责：
 *   1. 读 /data/ssu/host.conf 拿到"激活画面"
 *   2. 轮询宿主的 ActivityThread，判断当前是否处于该画面
 *   3. 是 → 往宿主的 DecorView 里加一个 View（图层归宿主）
 *      否 → 移除，回到"不存在"状态
 *
 * 不依赖任何 hook 框架，纯 JNI 反射，因此不需要额外依赖。
 */
#define _GNU_SOURCE
#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <time.h>

#define CONF_PATH "/data/ssu/host.conf"
#define TAG "ssu_host"

static JavaVM *g_vm;
static volatile int g_running = 1;

/* 配置 */
static char g_pkg[256];
static char g_scene[256];
static int g_enabled;

/* 已挂载的 View（全局引用） */
static jobject g_view;
static jobject g_decor;

/* ---------------- root 获取（SKRoot 式：进程内提权）---------------- */

#include <sys/ioctl.h>
#include <sys/syscall.h>
#include <sys/wait.h>

#define KSU_INSTALL_MAGIC1 0xDEADBEEF
#define KSU_INSTALL_MAGIC2 0xCAFEBABE
/* _IOC(_IOC_NONE, 'K', 1, 0) */
#define KSU_IOCTL_GRANT_ROOT 0x00004B01

static int g_driver_fd = -1;

static int ssu_get_driver_fd(void)
{
    if (g_driver_fd >= 0) return g_driver_fd;
    int fd = -1;
    long r = syscall(SYS_reboot, KSU_INSTALL_MAGIC1, KSU_INSTALL_MAGIC2, 0, &fd);
    (void)r;
    if (fd >= 0) g_driver_fd = fd;
    return g_driver_fd;
}

/** 让当前进程变成 root；成功后 fork 出来的子进程也是 root */
static int ssu_gain_root(void)
{
    if (geteuid() == 0) return 0;
    int fd = ssu_get_driver_fd();
    if (fd < 0) {
        __android_log_print(4, TAG, "no driver fd");
        return -1;
    }
    int ret = ioctl(fd, KSU_IOCTL_GRANT_ROOT, 0);
    __android_log_print(4, TAG, "grant_root ret=%d euid=%d", ret, geteuid());
    return ret == 0 ? 0 : -1;
}

/* 以 root 执行一条命令并取输出（最多 4KB） */
static int ssu_run(const char *cmd, char *out, size_t outlen)
{
    if (outlen) out[0] = 0;
    if (ssu_gain_root() != 0) {
        snprintf(out, outlen, "grant root failed (euid=%d)", geteuid());
        return -1;
    }
    FILE *f = popen(cmd, "r");
    if (!f) { snprintf(out, outlen, "popen failed"); return -1; }
    size_t n = fread(out, 1, outlen - 1, f);
    out[n] = 0;
    int st = pclose(f);
    return st;
}

/* ---------------- 配置读取 ---------------- */

static void trim(char *s)
{
    char *p = s;
    while (*p == ' ' || *p == '\t') p++;
    if (p != s) memmove(s, p, strlen(p) + 1);
    size_t n = strlen(s);
    while (n && (s[n-1] == '\n' || s[n-1] == '\r' || s[n-1] == ' ')) s[--n] = 0;
}

static void load_conf(void)
{
    FILE *f = fopen(CONF_PATH, "r");
    if (!f) { g_enabled = 0; return; }
    char line[512];
    while (fgets(line, sizeof(line), f)) {
        trim(line);
        if (line[0] == '#' || line[0] == 0) continue;
        char *eq = strchr(line, '=');
        if (!eq) continue;
        *eq = 0;
        const char *k = line;
        const char *v = eq + 1;
        if (!strcmp(k, "enabled")) g_enabled = atoi(v);
        else if (!strcmp(k, "pkg")) snprintf(g_pkg, sizeof(g_pkg), "%s", v);
        else if (!strcmp(k, "scene")) snprintf(g_scene, sizeof(g_scene), "%s", v);
    }
    fclose(f);
}

/* ---------------- JNI 小工具 ---------------- */

static jclass find_class(JNIEnv *env, const char *name)
{
    jclass c = (*env)->FindClass(env, name);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return NULL;
    }
    return c;
}

static jobject get_static_obj(JNIEnv *env, jclass cls, const char *name, const char *sig)
{
    jfieldID f = (*env)->GetStaticFieldID(env, cls, name, sig);
    if (!f) { (*env)->ExceptionClear(env); return NULL; }
    return (*env)->GetStaticObjectField(env, cls, f);
}

static jobject call_obj(JNIEnv *env, jobject obj, const char *name, const char *sig)
{
    jclass c = (*env)->GetObjectClass(env, obj);
    jmethodID m = (*env)->GetMethodID(env, c, name, sig);
    if (!m) { (*env)->ExceptionClear(env); return NULL; }
    return (*env)->CallObjectMethod(env, obj, m);
}

static jint call_int(JNIEnv *env, jobject obj, const char *name, const char *sig)
{
    jclass c = (*env)->GetObjectClass(env, obj);
    jmethodID m = (*env)->GetMethodID(env, c, name, sig);
    if (!m) { (*env)->ExceptionClear(env); return 0; }
    return (*env)->CallIntMethod(env, obj, m);
}

static jobject call_obj_i(JNIEnv *env, jobject obj, const char *name, const char *sig, jint idx)
{
    jclass c = (*env)->GetObjectClass(env, obj);
    jmethodID m = (*env)->GetMethodID(env, c, name, sig);
    if (!m) { (*env)->ExceptionClear(env); return NULL; }
    return (*env)->CallObjectMethod(env, obj, m, idx);
}

static jboolean get_bool_field(JNIEnv *env, jobject obj, const char *name)
{
    jclass c = (*env)->GetObjectClass(env, obj);
    jfieldID f = (*env)->GetFieldID(env, c, name, "Z");
    if (!f) { (*env)->ExceptionClear(env); return JNI_TRUE; }
    return (*env)->GetBooleanField(env, obj, f);
}

static jobject get_obj_field(JNIEnv *env, jobject obj, const char *name, const char *sig)
{
    jclass c = (*env)->GetObjectClass(env, obj);
    jfieldID f = (*env)->GetFieldID(env, c, name, sig);
    if (!f) { (*env)->ExceptionClear(env); return NULL; }
    return (*env)->GetObjectField(env, obj, f);
}

static void throw_clear(JNIEnv *env)
{
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
}

/* ---------------- 视图挂载 / 卸载 ---------------- */

static void detach_view(JNIEnv *env)
{
    if (g_view && g_decor) {
        jclass decor_cls = (*env)->GetObjectClass(env, g_decor);
        jmethodID remove = (*env)->GetMethodID(env, decor_cls, "removeView",
                                               "(Landroid/view/View;)V");
        if (remove && g_view) {
            (*env)->CallVoidMethod(env, g_decor, remove, g_view);
            throw_clear(env);
        }
    }
    if (g_view) { (*env)->DeleteGlobalRef(env, g_view); g_view = NULL; }
    if (g_decor) { (*env)->DeleteGlobalRef(env, g_decor); g_decor = NULL; }
}

/* ---- Java 面板（ssu.host.Panel）---- */

static jstring JNICALL panel_run(JNIEnv *env, jclass cls, jstring cmd)
{
    const char *c = cmd ? (*env)->GetStringUTFChars(env, cmd, NULL) : NULL;
    char out[4096];
    ssu_run(c ? c : "id", out, sizeof(out));
    if (c) (*env)->ReleaseStringUTFChars(env, cmd, c);
    return (*env)->NewStringUTF(env, out);
}

static JNINativeMethod g_panel_methods[] = {
    { "ssuRunNative", "(Ljava/lang/String;)Ljava/lang/String;", (void *)panel_run },
};

static jobject build_panel(JNIEnv *env, jobject activity)
{
    /* DexClassLoader("/data/ssu/hostui.apk", null, null, hostClassLoader) */
    jclass dcl = find_class(env, "dalvik/system/DexClassLoader");
    if (!dcl) return NULL;
    jmethodID ctor = (*env)->GetMethodID(env, dcl, "<init>",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/ClassLoader;)V");
    if (!ctor) { throw_clear(env); return NULL; }

    /* 宿主的 ClassLoader：activity.getClass().getClassLoader() */
    jobject loader = call_obj(env, activity, "getClassLoader", "()Ljava/lang/ClassLoader;");
    if (!loader) { throw_clear(env); return NULL; }

    jstring apk = (*env)->NewStringUTF(env, "/data/ssu/hostui.apk");
    jobject dclObj = (*env)->NewObject(env, dcl, ctor, apk, NULL, NULL, loader);
    if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionClear(env); return NULL; }

    jmethodID load = (*env)->GetMethodID(env, dcl, "loadClass",
                                         "(Ljava/lang/String;)Ljava/lang/Class;");
    if (!load) { throw_clear(env); return NULL; }
    jstring name = (*env)->NewStringUTF(env, "ssu.host.Panel");
    jclass panel = (jclass)(*env)->CallObjectMethod(env, dclObj, load, name);
    if (!panel) { throw_clear(env); return NULL; }

    (*env)->RegisterNatives(env, panel, g_panel_methods, 1);
    throw_clear(env);

    jmethodID build = (*env)->GetStaticMethodID(env, panel, "build",
        "(Landroid/content/Context;)Landroid/view/View;");
    if (!build) { throw_clear(env); return NULL; }
    jobject view = (*env)->CallStaticObjectMethod(env, panel, build, activity);
    if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionClear(env); return NULL; }
    return view;
}

static void attach_view(JNIEnv *env, jobject activity)
{
    if (g_view) return;

    /* TextView tv = new TextView(activity); tv.setText("SSU"); */
    jobject tv = build_panel(env, activity);
    if (!tv) {
        __android_log_print(4, TAG, "build panel failed, fallback to text");
        jclass tv_cls = find_class(env, "android/widget/TextView");
        if (!tv_cls) return;
        jmethodID tv_ctor = (*env)->GetMethodID(env, tv_cls, "<init>",
                                                "(Landroid/content/Context;)V");
        if (!tv_ctor) { throw_clear(env); return; }
        tv = (*env)->NewObject(env, tv_cls, tv_ctor, activity);
        if (!tv) { throw_clear(env); return; }
        jmethodID set_text = (*env)->GetMethodID(env, tv_cls, "setText",
                                                 "(Ljava/lang/CharSequence;)V");
        jstring s = (*env)->NewStringUTF(env, "SSU");
        if (set_text && s) (*env)->CallVoidMethod(env, tv, set_text, s);
    }

    /* ViewGroup decor = activity.getWindow().getDecorView(); */
    jobject window = call_obj(env, activity, "getWindow", "()Landroid/view/Window;");
    if (!window) { throw_clear(env); return; }
    jobject decor = call_obj(env, window, "getDecorView", "()Landroid/view/View;");
    if (!decor) { throw_clear(env); return; }

    jclass decor_cls = (*env)->GetObjectClass(env, decor);
    jmethodID add = (*env)->GetMethodID(env, decor_cls, "addView", "(Landroid/view/View;)V");
    if (!add) { throw_clear(env); return; }
    (*env)->CallVoidMethod(env, decor, add, tv);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return;
    }

    g_view = (*env)->NewGlobalRef(env, tv);
    g_decor = (*env)->NewGlobalRef(env, decor);
    __android_log_print(4, TAG, "attached to %s", g_scene);
}

/* ---------------- 场景判定 ---------------- */

/* 返回当前 resumed 的 Activity 类名；没有则返回 NULL */
static jstring current_activity_class(JNIEnv *env)
{
    jclass at_cls = find_class(env, "android/app/ActivityThread");
    if (!at_cls) return NULL;
    jobject at = get_static_obj(env, at_cls, "sCurrentActivityThread",
                                "Landroid/app/ActivityThread;");
    if (!at) {
        jmethodID cur = (*env)->GetStaticMethodID(env, at_cls, "currentActivityThread",
                                                  "()Landroid/app/ActivityThread;");
        if (!cur) { throw_clear(env); return NULL; }
        at = (*env)->CallStaticObjectMethod(env, at_cls, cur);
    }
    if (!at) return NULL;

    jobject map = get_obj_field(env, at, "mActivities", "Landroid/util/ArrayMap;");
    if (!map) return NULL;

    jint n = call_int(env, map, "size", "()I");
    for (jint i = 0; i < n; i++) {
        jobject rec = call_obj_i(env, map, "valueAt",
                                 "(I)Ljava/lang/Object;", i);
        if (!rec) continue;
        jboolean paused = get_bool_field(env, rec, "paused");
        if (paused) continue;
        jobject act = get_obj_field(env, rec, "activity", "Landroid/app/Activity;");
        if (!act) continue;
        jclass act_cls = (*env)->GetObjectClass(env, act);
        jmethodID get_name = (*env)->GetMethodID(env, act_cls, "getClass",
                                                 "()Ljava/lang/Class;");
        jobject cls = get_name ? (*env)->CallObjectMethod(env, act, get_name) : NULL;
        if (!cls) { throw_clear(env); continue; }
        jclass cls_cls = (*env)->GetObjectClass(env, cls);
        jmethodID get_nm = (*env)->GetMethodID(env, cls_cls, "getName",
                                               "()Ljava/lang/String;");
        if (!get_nm) { throw_clear(env); continue; }
        return (jstring)(*env)->CallObjectMethod(env, cls, get_nm);
    }
    return NULL;
}

/* ---------------- 主循环 ---------------- */

static void *worker(void *arg)
{
    (void)arg;
    JNIEnv *env = NULL;
    int attached = 0;

    while (g_running) {
        if ((*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
            if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) {
                sleep(1);
                continue;
            }
            attached = 1;
        }

        load_conf();

        if (g_enabled && g_scene[0]) {
            jstring cls = current_activity_class(env);
            if (cls) {
                const char *name = (*env)->GetStringUTFChars(env, cls, NULL);
                int match = name && strstr(name, g_scene) != NULL;
                (*env)->ReleaseStringUTFChars(env, cls, name);
                if (match) {
                    jobject at_cls = NULL;
                    (void)at_cls;
                    /* 取到 activity 后挂 View */
                    /* 简化：重新走一遍取 activity */
                    jclass atc = find_class(env, "android/app/ActivityThread");
                    if (atc) {
                        jobject at = get_static_obj(env, atc, "sCurrentActivityThread",
                                                    "Landroid/app/ActivityThread;");
                        jobject map = at ? get_obj_field(env, at, "mActivities",
                                                         "Landroid/util/ArrayMap;") : NULL;
                        if (map) {
                            jint n = call_int(env, map, "size", "()I");
                            for (jint i = 0; i < n; i++) {
                                jobject rec = call_obj_i(env, map, "valueAt",
                                                         "(I)Ljava/lang/Object;", i);
                                if (!rec) continue;
                                if (get_bool_field(env, rec, "paused")) continue;
                                jobject act = get_obj_field(env, rec, "activity",
                                                            "Landroid/app/Activity;");
                                if (act) { attach_view(env, act); break; }
                            }
                        }
                    }
                } else {
                    detach_view(env);
                }
            }
        } else {
            detach_view(env);
        }

        usleep(500 * 1000);
    }

    if (attached) (*g_vm)->DetachCurrentThread(g_vm);
    return NULL;
}

__attribute__((constructor))
static void ssu_host_init(void)
{
    /* 只在宿主进程里跑：应用进程的 cmdline 里带包名，这里直接放行 */
    pthread_t t;
    if (pthread_create(&t, NULL, worker, NULL) == 0) {
        pthread_detach(t);
    }
}

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved)
{
    (void)reserved;
    g_vm = vm;
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNI_OnUnload(JavaVM *vm, void *reserved)
{
    (void)vm; (void)reserved;
    g_running = 0;
}

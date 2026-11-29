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
static char g_url_keyword[128];
static int g_enabled;

/* 已挂载的 View（全局引用） */
static jobject g_view;
static jobject g_decor;

/* JNI_GetCreatedJavaVMs 只在构造函数里解析一次：那时加载器锁由本线程持有，递归 dlopen 安全 */
#include <dlfcn.h>
typedef jint (*ssu_get_vms_fn)(JavaVM **, jsize, jsize *);
static ssu_get_vms_fn g_get_vms;

static void ssu_resolve_vms(void)
{
    if (g_get_vms) return;
    void *h = dlopen("libnativehelper.so", RTLD_NOW | RTLD_NOLOAD);
    if (!h) h = dlopen("libnativehelper.so", RTLD_NOW | RTLD_LOCAL);
    if (h) g_get_vms = (ssu_get_vms_fn)dlsym(h, "JNI_GetCreatedJavaVMs");
    if (!g_get_vms) {
        h = dlopen("libart.so", RTLD_NOW | RTLD_LOCAL);
        if (h) g_get_vms = (ssu_get_vms_fn)dlsym(h, "JNI_GetCreatedJavaVMs");
    }
}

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
        else if (!strcmp(k, "url_keyword")) snprintf(g_url_keyword, sizeof(g_url_keyword), "%s", v);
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
    /* 全屏覆盖：LayoutParams(MATCH_PARENT, MATCH_PARENT) */
    jclass lp_cls = find_class(env, "android/widget/FrameLayout$LayoutParams");
    jmethodID lp_ctor = lp_cls ? (*env)->GetMethodID(env, lp_cls, "<init>", "(II)V") : NULL;
    jmethodID set_lp = (*env)->GetMethodID(env, decor_cls, "setLayoutParams",
                                           "(Landroid/view/ViewGroup$LayoutParams;)V");
    if (lp_ctor && set_lp) {
        /* -1 == MATCH_PARENT */
        jobject lp = (*env)->NewObject(env, lp_cls, lp_ctor, -1, -1);
        if (lp) (*env)->CallVoidMethod(env, tv, set_lp, lp);
    }
    throw_clear(env);

    (*env)->CallVoidMethod(env, decor, add, tv);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return;
    }

    g_view = (*env)->NewGlobalRef(env, tv);
    g_decor = (*env)->NewGlobalRef(env, decor);
    __android_log_print(4, TAG, "attached to %s", g_scene);
}

/* ---------------- WebView URL 检测 ---------------- */

/* 递归在 View 树里找 WebView，返回它的 URL（局部引用 jstring），找不到返回 NULL */
static jstring find_webview_url(JNIEnv *env, jobject view, int depth)
{
    if (!view || depth > 24) return NULL;

    jclass cls = (*env)->GetObjectClass(env, view);
    if (!cls) return NULL;

    /* 类名判断 */
    jclass cls_cls = (*env)->GetObjectClass(env, cls);
    jmethodID get_name = (*env)->GetMethodID(env, cls_cls, "getName", "()Ljava/lang/String;");
    if (get_name) {
        jstring nm = (jstring)(*env)->CallObjectMethod(env, cls, get_name);
        if (nm) {
            const char *c = (*env)->GetStringUTFChars(env, nm, NULL);
            int is_wv = c && strcmp(c, "android.webkit.WebView") == 0;
            if (is_wv) {
                jmethodID get_url = (*env)->GetMethodID(env, cls, "getUrl", "()Ljava/lang/String;");
                if (get_url) {
                    jstring url = (jstring)(*env)->CallObjectMethod(env, view, get_url);
                    (*env)->ReleaseStringUTFChars(env, nm, c);
                    return url;
                }
            }
            if (c) (*env)->ReleaseStringUTFChars(env, nm, c);
        }
    }
    throw_clear(env);

    /* 是 ViewGroup 就往下找 */
    jclass vg_cls = find_class(env, "android/view/ViewGroup");
    if (vg_cls && (*env)->IsInstanceOf(env, view, vg_cls)) {
        jmethodID count = (*env)->GetMethodID(env, vg_cls, "getChildCount", "()I");
        jmethodID child = (*env)->GetMethodID(env, vg_cls, "getChildAt",
                                              "(I)Landroid/view/View;");
        if (count && child) {
            jint n = (*env)->CallIntMethod(env, view, count);
            for (jint i = 0; i < n && i < 200; i++) {
                jobject c = (*env)->CallObjectMethod(env, view, child, i);
                jstring url = find_webview_url(env, c, depth + 1);
                if (url) return url;
            }
        }
        throw_clear(env);
    }
    return NULL;
}

/* 递归扫描 View 树里的文本（EditText / TextView），命中关键词返回 1 */
static int find_keyword_in_text(JNIEnv *env, jobject view, const char *kw, int depth)
{
    if (!view || depth > 30) return 0;

    jclass tv_cls = find_class(env, "android/widget/TextView");
    if (tv_cls && (*env)->IsInstanceOf(env, view, tv_cls)) {
        jclass cls = (*env)->GetObjectClass(env, view);
        jmethodID get_text = cls ? (*env)->GetMethodID(env, cls, "getText",
                                                       "()Ljava/lang/CharSequence;") : NULL;
        if (get_text) {
            jobject cs = (*env)->CallObjectMethod(env, view, get_text);
            if (cs) {
                jclass cs_cls = (*env)->GetObjectClass(env, cs);
                jmethodID to_str = (*env)->GetMethodID(env, cs_cls, "toString",
                                                       "()Ljava/lang/String;");
                if (to_str) {
                    jstring s = (jstring)(*env)->CallObjectMethod(env, cs, to_str);
                    if (s) {
                        const char *c = (*env)->GetStringUTFChars(env, s, NULL);
                        int hit = c && strstr(c, kw) != NULL;
                        if (c) (*env)->ReleaseStringUTFChars(env, s, c);
                        if (hit) return 1;
                    }
                }
            }
        }
        throw_clear(env);
    }

    jclass vg_cls = find_class(env, "android/view/ViewGroup");
    if (vg_cls && (*env)->IsInstanceOf(env, view, vg_cls)) {
        jmethodID count = (*env)->GetMethodID(env, vg_cls, "getChildCount", "()I");
        jmethodID child = (*env)->GetMethodID(env, vg_cls, "getChildAt", "(I)Landroid/view/View;");
        if (count && child) {
            jint n = (*env)->CallIntMethod(env, view, count);
            for (jint i = 0; i < n && i < 300; i++) {
                jobject c = (*env)->CallObjectMethod(env, view, child, i);
                if (find_keyword_in_text(env, c, kw, depth + 1)) return 1;
            }
        }
        throw_clear(env);
    }
    return 0;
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
    int boot_retry = 0;

    /* LD_PRELOAD 在进程刚启动时就会执行到这里，此时 ART/JVM 还没就绪。
     * 直接 AttachCurrentThread 有可能把主线程一起卡在启动画面，所以先等一会儿。 */
    sleep(8);

    while (g_running) {
        /* JVM 没创建好就别碰 JNI */
        JavaVM *vms[1] = {0};
        jsize n = 0;
        if (!g_get_vms || g_get_vms(vms, 1, &n) != JNI_OK || n == 0) {
            if (boot_retry++ < 30) { sleep(1); continue; }
            /* 一直没 JVM（例如非 Java 进程），退出，别占资源 */
            break;
        }
        if (g_vm == NULL) g_vm = vms[0];
        if ((*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
            if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) {
                sleep(2);
                continue;
            }
            attached = 1;
        }

        load_conf();

        /* 当前 resumed 的 activity */
        jobject act = NULL;
        jstring act_cls_name = current_activity_class(env);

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
                    act = get_obj_field(env, rec, "activity", "Landroid/app/Activity;");
                    if (act) break;
                }
            }
        }

        int show = 0;
        if (g_enabled && act) {
            /* ① 画面过滤（scene 为空表示不限画面） */
            int scene_ok = 1;
            if (g_scene[0] && act_cls_name) {
                const char *nm = (*env)->GetStringUTFChars(env, act_cls_name, NULL);
                scene_ok = nm && strstr(nm, g_scene) != NULL;
                if (nm) (*env)->ReleaseStringUTFChars(env, act_cls_name, nm);
            }

            /* ② URL 关键词过滤（仅对 WebView 内核浏览器有效） */
            int url_ok = 1;
            if (scene_ok && g_url_keyword[0]) {
                url_ok = 0;
                jobject win = call_obj(env, act, "getWindow", "()Landroid/view/Window;");
                jobject decor = win ? call_obj(env, win, "getDecorView", "()Landroid/view/View;") : NULL;
                if (decor) {
                    jstring url = find_webview_url(env, decor, 0);
                    if (url) {
                        const char *u = (*env)->GetStringUTFChars(env, url, NULL);
                        url_ok = u && strstr(u, g_url_keyword) != NULL;
                        if (u) (*env)->ReleaseStringUTFChars(env, url, u);
                    }
                    /* 拿不到 URL（非 WebView 应用）时，退化为扫描界面文本 */
                    if (!url_ok) {
                        url_ok = find_keyword_in_text(env, decor, g_url_keyword, 0);
                    }
                }
            }

            show = scene_ok && url_ok;
        }

        if (show) attach_view(env, act);
        else detach_view(env);

        usleep(500 * 1000);
    }

    if (attached) (*g_vm)->DetachCurrentThread(g_vm);
    return NULL;
}

/* /data/ssu/mode 里写 probe 时，只加载不打线程，用于排查卡启动 */
static int ssu_probe_only(void)
{
    char buf[32] = {0};
    FILE *f = fopen("/data/ssu/mode", "r");
    if (!f) return 0;
    size_t n = fread(buf, 1, sizeof(buf) - 1, f);
    fclose(f);
    if (n == 0) return 0;
    return strstr(buf, "probe") != NULL;
}

__attribute__((constructor))
static void ssu_host_init(void)
{
    __android_log_print(4, TAG, "loaded (pid=%d)", getpid());
    if (ssu_probe_only()) {
        __android_log_print(4, TAG, "probe mode: no worker started");
        return;
    }
    ssu_resolve_vms();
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

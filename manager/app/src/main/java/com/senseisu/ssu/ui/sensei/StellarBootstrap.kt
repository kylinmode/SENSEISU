package com.senseisu.ssu.ui.sensei

import android.content.Context
import com.topjohnwu.superuser.Shell

/**
 * 内置 Stellar 特权服务的启动器。
 *
 * 为什么要内置：越狱载荷全部需要 shell 域（uid 2000），而普通应用是 `untrusted_app`。
 * 外部方案是让用户装 Shizuku 或 Stellar，但那样就成了"装两个 App 才能越狱"。
 * 这里把 Stellar 的四个 native 组件打进 SSU，用户只要在系统里开一次无线调试。
 *
 * 四个库的分工（合计约 120 KB）：
 *   libadb.so      —— 无线调试配对与 ADB 通道
 *   libstellar.so  —— 特权服务本体（app_process 拉起）
 *   libchid.so     —— 降权到 uid 2000
 *   librish.so     —— 服务内的 shell 组件
 *
 * 启动命令对齐 Shizuku 系的标准形态：
 *   app_process -Djava.class.path=<apk> /system/bin --nice-name=stellar_starter <libstellar.so> --apk=<apk>
 */
object StellarBootstrap {

    private const val TAG = "stellar_starter"

    data class State(
        val libsPresent: Boolean,
        val running: Boolean,
        val pid: Int,
    )

    private fun nativeDir(ctx: Context): String = ctx.applicationInfo.nativeLibraryDir

    private fun apkPath(ctx: Context): String = ctx.applicationInfo.sourceDir

    /** 四个库是否都在（APK 被裁剪或架构不匹配时可能缺） */
    fun libsPresent(ctx: Context): Boolean = runCatching {
        val dir = java.io.File(nativeDir(ctx))
        listOf("libstellar.so", "libadb.so", "libchid.so", "librish.so")
            .all { java.io.File(dir, it).isFile }
    }.getOrDefault(false)

    /** 进程是否已经在跑 */
    fun runningPid(): Int = runCatching {
        val out = Shell.cmd("pidof $TAG 2>/dev/null").exec().out
        out.firstOrNull()?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.toIntOrNull() ?: -1
    }.getOrDefault(-1)

    fun state(ctx: Context): State {
        val pid = runningPid()
        return State(libsPresent(ctx), pid > 0, pid)
    }

    /**
     * 拉起服务。
     *
     * 需要 root 或 shell 通道：app_process 必须以 uid 2000 或 0 起，
     * 普通应用起不了特权服务。
     */
    fun start(ctx: Context, onLog: (String) -> Unit): Boolean {
        if (!libsPresent(ctx)) {
            onLog("[fail] 内置服务库缺失，检查 APK 是否被裁剪")
            return false
        }
        if (runningPid() > 0) {
            onLog("[i] 服务已在运行（pid=${runningPid()}）")
            return true
        }

        val dir = nativeDir(ctx)
        val apk = apkPath(ctx)
        // 先停掉可能残留的同名进程，避免端口/管道冲突
        val script = buildString {
            append("pkill -f $TAG 2>/dev/null; sleep 0.3")
            append("; CHILD_PATH='$dir' nohup app_process")
            append(" -Djava.class.path='$apk'")
            append(" /system/bin")
            append(" --nice-name=$TAG")
            append(" '$dir/libstellar.so'")
            append(" --apk='$apk'")
            append(" >/data/local/tmp/stellar.log 2>&1 &")
            append(" ; sleep 1.5")
            append(" ; if pidof $TAG >/dev/null 2>&1; then echo '[done] started pid='\\$(pidof $TAG);")
            append(" else echo '[fail] 启动失败，日志如下'; tail -n 20 /data/local/tmp/stellar.log 2>/dev/null; fi")
        }

        onLog("启动内置特权服务…")
        val lines = mutableListOf<String>()
        PrivilegeChannel.execShell(script) { lines += it; onLog(it) }
        return lines.any { it.contains("[done] started") }
    }

    fun stop(onLog: (String) -> Unit): Boolean {
        onLog("停止内置服务…")
        val lines = mutableListOf<String>()
        PrivilegeChannel.execShell("pkill -f $TAG 2>/dev/null; sleep 0.3; pidof $TAG || echo stopped") {
            lines += it
        }
        return lines.any { it.contains("stopped") }
    }
}

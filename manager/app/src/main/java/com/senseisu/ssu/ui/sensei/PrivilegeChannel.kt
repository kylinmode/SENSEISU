package com.senseisu.ssu.ui.sensei

import com.senseisu.ssu.ksuApp
import com.topjohnwu.superuser.Shell

/**
 * 提权通道探测。
 *
 * 越狱载荷必须在 `shell` 域（uid 2000）里执行，普通应用（`untrusted_app`）
 * 读不到 `/dev/uhid`、`/sys/kernel/tracing` 这些入口。所以先要有一条通道把
 * 进程身份换成 shell，再跑载荷。目前支持两条：
 *
 *  · ROOT    —— 设备已经有永久 root，直接拿最高权限执行（最省事，但只对已 root 设备有效）
 *  · STELLAR —— 无线调试特权服务。用户在系统里开「无线调试」并配对，
 *                 Stellar 服务端以 shell 身份常驻，通过 newProcess 代跑命令。
 *                 这条是给未 root 设备准备的，也是「一个 App 就能越狱」的关键。
 *
 * 两条都没有时，页面会引导用户去开无线调试。
 */
object PrivilegeChannel {

    enum class Kind { ROOT, STELLAR, NONE }

    data class Status(
        val kind: Kind,
        /** Stellar 服务端是否已安装 */
        val stellarInstalled: Boolean,
        /** Stellar 服务是否已激活（配对成功且服务在跑） */
        val stellarAlive: Boolean,
        /** Stellar 是否已授权本应用 */
        val stellarGranted: Boolean,
        /** 通道进程的 uid，用于在日志里自证身份 */
        val uid: Int,
    ) {
        val usable: Boolean get() = kind != Kind.NONE
    }

    /** 探测当前可用的最高等级通道 */
    fun detect(): Status {
        // 1) 永久 root：最直接
        val hasRoot = runCatching { Shell.isAppGrantedRoot() == true }.getOrDefault(false)
        if (hasRoot) {
            return Status(
                kind = Kind.ROOT,
                stellarInstalled = stellarInstalled(),
                stellarAlive = stellarAlive(),
                stellarGranted = stellarGranted(),
                uid = 0,
            )
        }

        // 2) Stellar：未 root 设备的正路
        val installed = stellarInstalled()
        val alive = stellarAlive()
        val granted = stellarGranted()
        if (alive && granted) {
            return Status(Kind.STELLAR, installed, alive, granted, -1)
        }

        return Status(Kind.NONE, installed, alive, granted, -1)
    }

    /** 服务端包名在设备上是否存在 */
    private fun stellarInstalled(): Boolean = runCatching {
        // ksuApp 未初始化时会抛 UninitializedPropertyAccessException，由 runCatching 兜住
        ksuApp.packageManager.getPackageInfo("roro.stellar", 0)
        true
    }.getOrDefault(false)

    /**
     * 服务是否在跑。Stellar 没装时 `pingBinder` 会抛 NoClassDefFound / 返回 false，
     * 统一用 runCatching 兜住，不让探测本身把页面打崩。
     */
    fun stellarAlive(): Boolean = runCatching { roro.stellar.Stellar.pingBinder() }.getOrDefault(false)

    fun stellarGranted(): Boolean = runCatching {
        stellarAlive() && roro.stellar.Stellar.checkSelfPermission()
    }.getOrDefault(false)

    /** 通过通道跑一次 id -u 拿到真实身份，用于日志自证 */
    fun shellUid(): Int = runCatching {
        val p = roro.stellar.Stellar.newProcess(arrayOf("id", "-u"), null, null)
        val v = p.inputStream.bufferedReader().readText().trim().toIntOrNull() ?: -1
        p.waitFor()
        v
    }.getOrDefault(-1)

    /**
     * 在 shell 域执行一段脚本。
     *
     * root 通道走 libsu；Stellar 通道走 newProcess。
     * 返回退出码，-1 表示通道本身不可用。
     */
    fun execShell(script: String, onLog: (String) -> Unit): Int {
        val st = detect()
        return when (st.kind) {
            Kind.ROOT -> {
                val out = mutableListOf<String>()
                val err = mutableListOf<String>()
                val code = runCatching {
                    Shell.cmd(script).to(out, err).exec().code
                }.getOrElse { e ->
                    onLog("[fail] root 通道异常：${e.message}")
                    return -1
                }
                out.forEach { onLog(it.trimEnd()) }
                err.forEach { onLog("[stderr] ${it.trimEnd()}") }
                code
            }

            Kind.STELLAR -> {
                runCatching {
                    // Stellar 的 newProcess 直接跑 sh -c，stdout/stderr 拿到流后同步读完，
                    // 避免载荷写满管道缓冲卡死。
                    val p = roro.stellar.Stellar.newProcess(
                        arrayOf("sh", "-c", script), null, null,
                    )
                    val reader = p.inputStream.bufferedReader()
                    val errReader = p.errorStream.bufferedReader()
                    reader.forEachLine { onLog(it) }
                    errReader.forEachLine { onLog("[stderr] $it") }
                    p.waitFor()
                }.getOrElse { e ->
                    onLog("[fail] Stellar 通道异常：${e.message}")
                    -1
                }
            }

            Kind.NONE -> {
                onLog("[fail] 没有可用的提权通道")
                -1
            }
        }
    }
}

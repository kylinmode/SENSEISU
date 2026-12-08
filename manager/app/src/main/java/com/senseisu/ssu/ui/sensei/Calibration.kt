package com.senseisu.ssu.ui.sensei

import android.os.Build
import com.topjohnwu.superuser.Shell
import java.io.File

/**
 * 标定信息导出。
 *
 * 提权需要知道内核里每个结构体的精确偏移，而这只能从「内核镜像本体」推出来。
 * 当前内核没有配置档时，用户唯一能帮上忙的，就是把身份信息完整导出来交给适配方。
 *
 * 导出内容刻意做成「够用且不含隐私」：
 *   · 内核标识（uname -r / /proc/version）—— 用来锁定 build
 *   · 设备型号、SoC、Android 版本 —— 用来归到机型
 *   · 关键内核配置项 —— 决定哪条收尾路线能走
 * 不含 IMEI、账号、序列号、文件列表。
 */
object Calibration {

    data class Info(
        val model: String,
        val device: String,
        val soc: String,
        val android: String,
        val kernelRelease: String,
        val procVersion: String,
        val pageSize: String,
        val selinux: String,
        val kconfig: Map<String, String>,
    )

    fun collect(): Info {
        fun sh(cmd: String): String =
            runCatching { Shell.cmd(cmd).exec().out.firstOrNull()?.trim().orEmpty() }.getOrDefault("")

        val kconfig = linkedMapOf<String, String>()
        listOf(
            "CONFIG_MODULES",
            "CONFIG_MODULE_FORCE_LOAD",
            "CONFIG_MODVERSIONS",
            "CONFIG_MODULE_SIG_FORCE",
            "CONFIG_CFI_CLANG",
            "CONFIG_RANDSTRUCT",
        ).forEach { key ->
            val v = sh("grep -m1 '^$key=' /proc/config.gz 2>/dev/null || zcat /proc/config.gz 2>/dev/null | grep -m1 '^$key='")
            if (v.isNotBlank()) kconfig[key] = v
        }

        return Info(
            model = Build.MODEL.orEmpty(),
            device = Build.DEVICE.orEmpty(),
            soc = runCatching { Build.SOC_MODEL.orEmpty() }.getOrDefault(""),
            android = "API ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})",
            kernelRelease = sh("uname -r"),
            procVersion = sh("cat /proc/version"),
            pageSize = sh("getconf PAGE_SIZE 2>/dev/null"),
            selinux = sh("getenforce 2>/dev/null"),
            kconfig = kconfig,
        )
    }

    /** 导出成纯文本，落一份到用户可见目录 */
    fun export(): File? = runCatching {
        val i = collect()
        val body = buildString {
            appendLine("# SenseiSU 越狱标定信息")
            appendLine("# 生成时间: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
            appendLine()
            appendLine("## 设备")
            appendLine("model   = ${i.model}")
            appendLine("device  = ${i.device}")
            appendLine("soc     = ${i.soc}")
            appendLine("android = ${i.android}")
            appendLine()
            appendLine("## 内核（适配方需要这一整行，一字不能改）")
            appendLine("release     = ${i.kernelRelease}")
            appendLine("procVersion = ${i.procVersion}")
            appendLine("pageSize    = ${i.pageSize}")
            appendLine("selinux     = ${i.selinux}")
            appendLine()
            appendLine("## 关键内核配置（决定收尾路线）")
            if (i.kconfig.isEmpty()) {
                appendLine("（读不到 /proc/config.gz，可能被裁剪）")
            } else {
                i.kconfig.forEach { (k, v) -> appendLine("$k = $v") }
            }
            appendLine()
            appendLine("## 用法")
            appendLine("把这个文件发给适配方，对方据此生成偏移档。")
            appendLine("注意：本文件不含任何账号或序列号信息。")
        }

        val dir = File("/sdcard/Download/SenseiSU").apply { mkdirs() }
        val safeModel = i.model.ifBlank { "unknown" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = File(dir, "calibration-$safeModel.txt")
        out.writeText(body)
        out
    }.getOrNull()
}

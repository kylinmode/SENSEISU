package com.senseisu.ssu.ui.sensei

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.senseisu.ssu.ui.util.execKsudOutputRaw
import com.senseisu.ssu.ui.util.ksudPathForDiagnostics
import com.topjohnwu.superuser.ShellUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一条检测项：来自 ACE / 各类反作弊常见手段 */
data class AuditItem(
    val title: String,
    val detail: String,
    val leaked: Boolean,   // true = 能被检测到（危险）
)


/** 以管理器自身的应用身份执行（不经过 su）——普通 App 看到的就是这个结果 */
private fun shAsApp(script: String): String = runCatching {
    val pb = ProcessBuilder("/system/bin/sh", "-s")
    pb.redirectErrorStream(true)
    val proc = pb.start()
    proc.outputStream.use { it.write(script.toByteArray()); it.flush() }
    val out = proc.inputStream.bufferedReader().readText()
    proc.waitFor()
    out
}.getOrDefault("")

private fun sh(cmd: String): String =
    runCatching { ShellUtils.fastCmd(cmd) }.getOrDefault("").trim()

/** 一次 root shell 里跑完所有检查（每次 fastCmd 都要新建 shell，分开跑会非常慢） */
private fun runAudit(): List<AuditItem> {
    val checks = listOf(
        "modules" to "grep -E 'kernelsu|susfs|magisk' /proc/modules || true",
        "sysfs" to "ls /sys/module 2>/dev/null | grep -E 'kernelsu|susfs|magisk' || true",
        "kallsyms" to "grep -c -E 'kernelsu|susfs' /proc/kallsyms 2>/dev/null | grep -v '^0$' || true",
        "mounts" to "grep -E 'magisk|kernelsu|susfs|worker' /proc/mounts | head -3 || true",
        "procs" to "for p in /proc/[0-9]*/cmdline; do tr '\\0' ' ' < \$p 2>/dev/null; echo; done | grep -E 'magisk|ksud|susfs|zygisk' | head -3 || true",
        "props" to "for k in ro.debuggable ro.secure init.svc.zygiskd ro.boot.verifiedbootstate ro.boot.warranty_bit; do echo -n \"\$k=\"; getprop \$k; done",
        "files" to "ls -d /sbin/su /system/bin/su /system/xbin/su /debug_ramdisk /data/adb/ksu /data/ssu 2>/dev/null || true",
        "pkgs" to "pm list packages 2>/dev/null | grep -E 'magisk|kernelsu|senseisu|lsposed|apatch|zygisk' || true",
        "selinux" to "getenforce 2>/dev/null || true",
        "susfs" to "cat /proc/susfs_version 2>/dev/null || true",
    )

    val script = buildString {
        checks.forEach { (k, c) -> appendLine("echo \"@@$k\"; $c") }
    }

    // 关键：用「应用自身身份」跑，root/shell 对 sus_path 是豁免的，看到的不算数。
    // 脚本走 stdin，不落盘（避免 /data/local/tmp 留下痕迹）
    val out = shAsApp(script)
    val sections = linkedMapOf<String, StringBuilder>()
    var cur: String? = null
    out.lines().forEach { line ->
        if (line.startsWith("@@")) {
            cur = line.removePrefix("@@").trim()
            sections[cur!!] = StringBuilder()
        } else if (cur != null) {
            sections[cur]!!.appendLine(line)
        }
    }

    val titles = mapOf(
        "modules" to "模块表 /proc/modules",
        "sysfs" to "sysfs /sys/module",
        "kallsyms" to "kallsyms 符号",
        "mounts" to "挂载表可疑项",
        "procs" to "进程名可疑",
        "props" to "系统属性",
        "files" to "常见 root 文件",
        "pkgs" to "管理器包名可见",
        "selinux" to "SELinux 模式",
        "susfs" to "SUSFS 已加载",
    )

    return checks.map { (k, _) ->
        val text = sections[k]?.toString()?.trim().orEmpty()
        val leaked = when (k) {
            "props" -> text.lines().any { l ->
                (l.startsWith("ro.debuggable=1")) ||
                    (l.startsWith("ro.secure=0")) ||
                    (l.startsWith("init.svc.zygiskd=") && !l.endsWith("="))
            }
            "selinux" -> text.contains("Permissive", true)
            "susfs" -> text.isNotBlank()
            else -> text.isNotBlank()
        }
        AuditItem(titles[k] ?: k, text.ifBlank { "（无输出）" }.take(180), leaked)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>
@Composable
fun DetectAuditScreen(navigator: DestinationsNavigator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var items by remember { mutableStateOf<List<AuditItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf(false) }

    fun scan() {
        busy = true
        scope.launch {
            items = withContext(Dispatchers.IO) { runAudit() }
            busy = false
            scanned = true
        }
    }

    LaunchedEffect(Unit) { scan() }

    fun harden() {
        busy = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                val conf = buildString {
                    appendLine("# 反检测预设（由自查页生成）")
                    // 注意：不能隐藏 /data/ssu，否则管理器自己读不到配置
                    appendLine("paths=/data/adb/modules|/data/adb/ksu|/data/adb/ksu/bin|/data/adb/ksud|/debug_ramdisk|/data/local/tmp")
                    appendLine("uname_release=" + sh("uname -r"))
                    appendLine("uname_version=#1 SMP PREEMPT")
                    appendLine("cmdline=androidboot.verifiedbootstate=green androidboot.warranty_bit=0")
                    appendLine("avc_log_spoof=true")
                    appendLine("log_enabled=false")
                    appendLine("hide_sus_mnts=true")
                    appendLine("hide_modules=kernelsu|ssu|susfs_guard_lkm")
                }
                val b64 = android.util.Base64.encodeToString(conf.toByteArray(), android.util.Base64.NO_WRAP)
                ShellUtils.fastCmd("mkdir -p /data/ssu && echo $b64 | base64 -d > /data/ssu/susfs.conf")
                val k = ksudPathForDiagnostics()
                execKsudOutputRaw("$k susfs hide-modules add kernelsu susfs_guard_lkm")
                execKsudOutputRaw("$k susfs apply")
            }
            busy = false
            snackbar.showSnackbar(msg.ifBlank { "已套用加固配置" })
            scan()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) { Snackbar(it, shape = RoundedCornerShape(14.dp)) } },
        topBar = {
            TopAppBar(
                title = { Text("反检测自查", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = { navigator.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { if (!busy) scan() }, enabled = !busy) {
                        Text(if (busy) "扫描中…" else "重扫")
                    }
                },
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .padding(bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("模拟反作弊视角", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        "下面这些项，就是 ACE / 各类反作弊会去读的东西。红色 = 当前能被看到。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val leaked = items.count { it.leaked }
                    Text(
                        if (!scanned) "扫描中…" else "共 ${items.size} 项，可被检测 $leaked 项",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (leaked == 0) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                    )
                }
            }

            items.forEach { item ->
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (item.leaked) "⚠" else "✓",
                                fontSize = 14.sp,
                                color = if (item.leaked) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            item.detail,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            ShellUtils.fastCmd(
                                "rm -rf /data/ssu /data/adb/ssu /data/local/tmp/ssu-audit.sh " +
                                    "/data/local/tmp/ssu-* 2>/dev/null; echo done"
                            )
                        }
                        busy = false
                        snackbar.showSnackbar(if (r.contains("done")) "残留目录已清理" else r)
                        scan()
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("清理残留目录（/data/ssu 等）") }

            Button(
                onClick = { harden() },
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "处理中…" else "一键加固（隐藏路径/模块名/挂载/uname）") }

            Text(
                "加固后会写入 /data/ssu/susfs.conf 并立即下发内核；需要 SUSFS 已加载。",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

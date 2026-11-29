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

private fun sh(cmd: String): String =
    runCatching { ShellUtils.fastCmd(cmd) }.getOrDefault("").trim()

private fun runAudit(): List<AuditItem> {
    val items = mutableListOf<AuditItem>()

    fun add(title: String, cmd: String, dangerousIfContains: String? = null) {
        val out = sh(cmd)
        val leaked = if (dangerousIfContains == null) out.isNotBlank() else out.contains(dangerousIfContains)
        items += AuditItem(title, out.ifBlank { "（无输出）" }.take(180), leaked)
    }

    // 1. 内核模块
    add("模块表 /proc/modules", "grep -E 'kernelsu|susfs|magisk' /proc/modules || true")
    add("sysfs /sys/module", "ls /sys/module 2>/dev/null | grep -E 'kernelsu|susfs|magisk' || true")
    add("kallsyms 符号", "grep -c -E 'kernelsu|susfs' /proc/kallsyms 2>/dev/null | grep -v '^0$' || true")

    // 2. 挂载
    add("挂载表可疑项", "grep -E 'magisk|kernelsu|susfs|worker|overlay' /proc/mounts | head -5 || true")

    // 3. 进程
    add("进程名可疑", "for p in /proc/[0-9]*/cmdline; do tr '\\0' ' ' < \$p 2>/dev/null; echo; done | grep -E 'magisk|ksud|susfs|zygisk' | head -5 || true")

    // 4. 属性
    val props = listOf(
        "ro.debuggable", "ro.secure", "init.svc.zygiskd",
        "persist.sys.zygisk", "ro.boot.verifiedbootstate", "ro.boot.warranty_bit"
    ).joinToString("; ") { "echo -n \"$it=\"; getprop $it" }
    add("系统属性", props)

    // 5. 文件痕迹
    add("常见 root 文件", "ls -d /sbin/su /system/bin/su /system/xbin/su /debug_ramdisk /data/adb/ksu /data/ssu 2>/dev/null || true")

    // 6. 管理器包名
    add("管理器包名可见", "pm list packages 2>/dev/null | grep -E 'magisk|kernelsu|senseisu|lsposed|apatch|zygisk' || true")

    // 7. SELinux
    add("SELinux 模式", "getenforce 2>/dev/null || true")

    // 8. SUSFS 状态
    add("SUSFS 已加载", "cat /proc/susfs_version 2>/dev/null || true")

    return items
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
                    appendLine("paths=/data/adb/modules|/data/adb/ksu/bin|/data/ssu|/debug_ramdisk|/data/local/tmp")
                    appendLine("uname_release=" + sh("uname -r"))
                    appendLine("uname_version=#1 SMP PREEMPT")
                    appendLine("cmdline=androidboot.verifiedbootstate=green androidboot.warranty_bit=0")
                    appendLine("avc_log_spoof=true")
                    appendLine("log_enabled=false")
                    appendLine("hide_sus_mnts=true")
                    appendLine("hide_modules=kernelsu|susfs_guard_lkm")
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
                actions = { TextButton(onClick = { scan() }) { Text("重扫") } },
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
            Card(shape = RoundedCornerShape(18.dp)) {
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
                Card(shape = RoundedCornerShape(16.dp)) {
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

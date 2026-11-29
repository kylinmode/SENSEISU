package com.senseisu.ssu.ui.sensei

import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

const val HOST_CONF = "/data/ssu/host.conf"
const val HOST_LIB = "/data/ssu/libssu_host.so"

private data class AppEntry(val pkg: String, val label: String)

private fun listApps(pm: PackageManager): List<AppEntry> =
    runCatching {
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
            .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString()) }
            .sortedBy { it.label }
    }.getOrDefault(emptyList())

private fun writeHostConf(enabled: Boolean, pkg: String, scene: String): Boolean = runCatching {
    val body = buildString {
        appendLine("# SenseiSU 寄生宿主配置")
        appendLine("enabled=" + if (enabled) 1 else 0)
        appendLine("pkg=$pkg")
        appendLine("scene=$scene")
    }
    val b64 = android.util.Base64.encodeToString(body.toByteArray(), android.util.Base64.NO_WRAP)
    ShellUtils.fastCmd("mkdir -p /data/ssu && echo $b64 | base64 -d > $HOST_CONF && chmod 600 $HOST_CONF")
    true
}.getOrDefault(false)

private fun readHostConf(): Triple<Boolean, String, String> = runCatching {
    val text = ShellUtils.fastCmd("cat $HOST_CONF 2>/dev/null")
    val map = text.lines().mapNotNull { l ->
        val t = l.trim()
        if (t.isEmpty() || t.startsWith("#") || !t.contains("=")) null
        else t.substringBefore("=").trim() to t.substringAfter("=").trim()
    }.toMap()
    Triple(map["enabled"] == "1", map["pkg"].orEmpty(), map["scene"].orEmpty())
}.getOrDefault(Triple(false, "", ""))

@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>
@Composable
fun HostInjectScreen(navigator: DestinationsNavigator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val pm = context.packageManager

    val apps = remember { listApps(pm) }
    var enabled by remember { mutableStateOf(false) }
    var hostPkg by remember { mutableStateOf("") }
    var scene by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val (e, p, s) = withContext(Dispatchers.IO) { readHostConf() }
        enabled = e; hostPkg = p; scene = s
    }

    fun save(andInject: Boolean) {
        busy = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                writeHostConf(enabled, hostPkg, scene)
                // 把 so 放到 /data/ssu
                ShellUtils.fastCmd(
                    "mkdir -p /data/ssu && " +
                        "cp /data/data/com.senseisu.ssu/assets/libssu_host.so $HOST_LIB && chmod 755 $HOST_LIB && " +
                        "cp /data/data/com.senseisu.ssu/assets/hostui.apk /data/ssu/hostui.apk && chmod 644 /data/ssu/hostui.apk"
                )
                if (andInject && hostPkg.isNotBlank()) {
                    execKsudOutputRaw("${ksudPathForDiagnostics()} inject --pkg $hostPkg --lib $HOST_LIB")
                } else ""
            }
            busy = false
            snackbar.showSnackbar(msg.ifBlank { if (andInject) "已注入" else "配置已保存" })
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) { Snackbar(it, shape = RoundedCornerShape(14.dp)) } },
        topBar = {
            TopAppBar(
                title = { Text("寄生宿主", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = { navigator.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("启用寄生", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                    Text(
                        "开启后，只有下面这个「激活画面」出现时，SSU 才会出现在宿主进程里。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("宿主应用", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        hostPkg.ifBlank { "未选择" },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { showPicker = true },
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("选择宿主") }
                }
            }

            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("激活画面（Activity 类名）", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    OutlinedTextField(
                        value = scene,
                        onValueChange = { scene = it },
                        singleLine = true,
                        placeholder = { Text("com.example.host.MainActivity") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "留空则只在宿主包名匹配时激活；填类名则只在该画面激活。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = { save(false) },
                enabled = !busy && hostPkg.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "处理中…" else "保存配置") }

            Button(
                onClick = { save(true) },
                enabled = !busy && hostPkg.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
            ) { Text("保存并立即注入") }

            Text(
                "配置：$HOST_CONF\n模块：$HOST_LIB",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showPicker) {
        val filtered = apps.filter {
            query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true)
        }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("选择宿主应用") },
            text = {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("搜索") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(filtered) { app ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        hostPkg = app.pkg
                                        showPicker = false
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(app.label, fontSize = 13.sp)
                                Text(app.pkg, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("关闭") } },
        )
    }
}

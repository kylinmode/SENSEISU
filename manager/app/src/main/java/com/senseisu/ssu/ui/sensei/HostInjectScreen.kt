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
import androidx.compose.material3.HorizontalDivider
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

private data class AppEntry(val pkgs: List<String>, val label: String) {
    constructor(pkg: String, label: String) : this(listOf(pkg), label)
}

/** 只支持 WebView 内核的浏览器（Chrome / Firefox 读不到 URL） */
private val BROWSERS = listOf(
    AppEntry(
        listOf(
            "mark.via.gp", "mark.via", "mark.via.multi",
            "mark.via.lite", "mark.via.beta",
        ), "Via"
    ),
    AppEntry(
        listOf(
            "com.UCMobile", "com.uc.browser", "com.UCMobile.intl",
            "com.ucmobile", "com.uc.browser.hd", "com.uc.browser.en",
        ), "UC 浏览器"
    ),
    AppEntry(
        listOf(
            "com.quark.browser", "com.quark.browser.lite",
            "com.quark.browser.pad", "com.quark.browser.car",
        ), "夸克"
    ),
    AppEntry(
        listOf(
            "com.tencent.mtt", "com.tencent.mtt.intl",
            "com.tencent.mtt.qb", "com.tencent.mtt.hd",
        ), "QQ 浏览器"
    ),
    AppEntry(
        listOf(
            "com.baidu.searchbox", "com.baidu.searchbox.lite",
            "com.baidu.searchbox.pad", "com.baidu.browser",
        ), "百度"
    ),
    AppEntry(
        listOf(
            "com.qihoo.browser", "com.qihoo.contents",
            "com.qihoo.browser.lite", "com.qihoo.browser.pad",
        ), "360 浏览器"
    ),
    AppEntry(
        listOf(
            "com.mmbox.xbrowser", "com.mmbox.xbrowser.pro",
            "com.mmbox.xbrowser.play",
        ), "X 浏览器"
    ),
    AppEntry(
        listOf(
            "com.heytap.browser", "com.coloros.browser",
            "com.oppo.browser", "com.android.browser",
        ), "OPPO / 一加浏览器"
    ),
    AppEntry(
        listOf(
            "com.vivo.browser", "com.bbk.browser", "com.vivo.browser.lite",
        ), "vivo 浏览器"
    ),
    AppEntry(
        listOf(
            "com.huawei.browser", "com.hihonor.browser",
        ), "华为 / 荣耀浏览器"
    ),
    AppEntry(
        listOf(
            "com.miui.browser", "com.android.browser.miui",
            "com.mi.globalbrowser",
        ), "小米浏览器"
    ),
    AppEntry(
        listOf(
            "com.browser2345", "com.browser2345.lite",
        ), "2345 浏览器"
    ),
    AppEntry(
        listOf(
            "com.sogou.explorer", "com.sogou.browser",
        ), "搜狗浏览器"
    ),
    AppEntry(
        listOf(
            "com.mx.browser", "com.mx.browser.intl",
        ), "傲游浏览器"
    ),
    AppEntry(
        listOf(
            "org.mozilla.fennec_fdroid", "com.lemurbrowser",
        ), "其他 WebView 浏览器"
    ),
)

/** 找出这个浏览器实际安装的包名，没有则返回 null */
private fun resolveInstalled(pm: PackageManager, entry: AppEntry, installed: Set<String> = emptySet()): String? {
    for (p in entry.pkgs) {
        if (p in installed) return p
        if (runCatching { pm.getPackageInfo(p, 0) }.isSuccess) return p
    }
    // 兜底：按应用名匹配（有些浏览器改了包名）
    val want = entry.label.replace("浏览器", "").trim()
    if (want.isEmpty()) return null
    return runCatching {
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .firstOrNull { app ->
                val label = pm.getApplicationLabel(app).toString()
                label.equals(entry.label, true) ||
                    (want.length >= 2 && label.contains(want, true))
            }?.packageName
    }.getOrNull()
}

private fun listApps(pm: PackageManager): List<AppEntry> =
    runCatching {
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
            .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString()) }
            .sortedBy { it.label }
    }.getOrDefault(emptyList())

/** 把 APK 里的 asset 写成本地文件（assets 不能直接当路径访问） */
private fun stageAsset(context: android.content.Context, name: String): java.io.File? = runCatching {
    val out = java.io.File(context.filesDir, name)
    context.assets.open(name).use { input ->
        out.outputStream().use { input.copyTo(it) }
    }
    out
}.getOrNull()

private fun writeHostConf(enabled: Boolean, pkg: String, scene: String, urlKeyword: String): Boolean = runCatching {
    val body = buildString {
        appendLine("# SenseiSU 寄生宿主配置")
        appendLine("enabled=" + if (enabled) 1 else 0)
        appendLine("pkg=$pkg")
        appendLine("scene=$scene")
        appendLine("url_keyword=$urlKeyword")
    }
    val b64 = android.util.Base64.encodeToString(body.toByteArray(), android.util.Base64.NO_WRAP)
    ShellUtils.fastCmd("mkdir -p /data/ssu && echo $b64 | base64 -d > $HOST_CONF && chmod 600 $HOST_CONF")
    true
}.getOrDefault(false)

private fun readUrlKeyword(): String = runCatching {
    val text = ShellUtils.fastCmd("cat $HOST_CONF 2>/dev/null")
    text.lines().firstOrNull { it.startsWith("url_keyword=") }?.substringAfter("=")?.trim().orEmpty()
}.getOrDefault("")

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

    // root 侧枚举（PackageManager 在部分 ROM 上仍受限）
    val installedPkgs = remember {
        runCatching {
            ShellUtils.fastCmd("pm list packages 2>/dev/null")
                .lines()
                .mapNotNull { it.trim().removePrefix("package:").takeIf { p -> p.isNotBlank() } }
                .toSet()
        }.getOrDefault(emptySet())
    }

    val otherBrowsers = remember {
        // 名字里带「浏览器 / Browser / Via」但不在清单里的，也列出来供选择
        val known = BROWSERS.flatMap { it.pkgs }.toSet()
        runCatching {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .mapNotNull { app ->
                    val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault("")
                    val looksBrowser = label.contains("浏览器") || label.contains("Browser", true) ||
                        label.contains("Via", true) || label.contains("explorer", true)
                    if (!looksBrowser || app.packageName in known) return@mapNotNull null
                    AppEntry(listOf(app.packageName), label)
                }
                .sortedBy { it.label }
        }.getOrDefault(emptyList()) + installedPkgs
            .filter { it !in known }
            .filter { p ->
                listOf("via", "browser", "quark", "ucmobile", "uc.browser", "mtt", "baidu", "qihoo", "mmbox", "explorer")
                    .any { p.contains(it, true) }
            }
            .sorted()
            .map { AppEntry(listOf(it), it) }
    }

    val browsers = remember {
        BROWSERS.map { b ->
            val real = resolveInstalled(pm, b, installedPkgs)
            val label = real?.let {
                runCatching { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }
                    .getOrDefault(b.label)
            } ?: b.label
            Triple(b, real, label)
        }
    }
    var enabled by remember { mutableStateOf(false) }
    var hostPkg by remember { mutableStateOf("") }
    var scene by remember { mutableStateOf("") }
    var urlKeyword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val (e, p, s) = withContext(Dispatchers.IO) { readHostConf() }
        enabled = e; hostPkg = p; scene = s
        urlKeyword = withContext(Dispatchers.IO) { readUrlKeyword() }
    }

    fun save(andInject: Boolean) {
        busy = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                writeHostConf(enabled, hostPkg, scene, urlKeyword)
                // 把 so 放到 /data/ssu
                val soFile = stageAsset(context, "libssu_host.so")
                val dexFile = stageAsset(context, "hostui.apk")
                if (soFile == null || dexFile == null) {
                    return@withContext "内置文件缺失（libssu_host.so / hostui.apk）"
                }
                ShellUtils.fastCmd(
                    "mkdir -p /data/ssu && " +
                        "cp '${soFile.absolutePath}' $HOST_LIB && chmod 755 $HOST_LIB && " +
                        "cp '${dexFile.absolutePath}' /data/ssu/hostui.apk && chmod 644 /data/ssu/hostui.apk"
                )
                if (andInject && hostPkg.isNotBlank()) {
                    val ksud = ksudPathForDiagnostics()
                    // ① ksud 装进 /data/adb（卸载管理器后仍可用）
                    execKsudOutputRaw("$ksud install")
                    // ② 给宿主授权 root（写 allowlist，重启有效）
                    val grant = execKsudOutputRaw("$ksud su grant $hostPkg")
                    // ③ 用 wrap 属性预加载（安全，不改运行中进程）
                    val wrap = execKsudOutputRaw("$ksud inject --wrap --pkg $hostPkg --lib $HOST_LIB")
                    listOf(grant, wrap).filter { it.isNotBlank() }.joinToString("\n")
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

            Card(shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("URL 关键词（可选）", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    OutlinedTextField(
                        value = urlKeyword,
                        onValueChange = { urlKeyword = it },
                        singleLine = true,
                        placeholder = { Text("例如 ssu —— 只有地址含这个词才出现") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "留空 = 进入宿主就显示；填了则只在匹配的网页显示。\n仅对 WebView 内核浏览器有效（Chrome / Firefox 不支持）。",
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

            OutlinedButton(
                onClick = {
                    if (hostPkg.isBlank()) return@OutlinedButton
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            val k = ksudPathForDiagnostics()
                            val u = execKsudOutputRaw("$k inject --unwrap --pkg $hostPkg")
                            execKsudOutputRaw("am force-stop $hostPkg")
                            u
                        }
                        busy = false
                        snackbar.showSnackbar(r.ifBlank { "已取消预加载" })
                    }
                },
                enabled = !busy && hostPkg.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("取消预加载（浏览器卡住时用）") }

            Button(
                onClick = {
                    if (hostPkg.isBlank()) return@Button
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            execKsudOutputRaw("pkill -f $hostPkg; am force-stop $hostPkg; echo 已结束宿主进程")
                        }
                        busy = false
                        snackbar.showSnackbar(r.ifBlank { "已结束宿主进程，重新打开浏览器即可" })
                    }
                },
                enabled = !busy && hostPkg.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("结束宿主进程（让预加载生效）") }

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
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("选择浏览器宿主") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (otherBrowsers.isNotEmpty()) {
                        item {
                            Text(
                                "已安装的其他浏览器",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                            )
                        }
                        items(otherBrowsers) { e ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        hostPkg = e.pkgs.first()
                                        showPicker = false
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(e.label, fontSize = 13.sp)
                                    Text(e.pkgs.first(), fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        item { HorizontalDivider() }
                    }
                    items(browsers) { (entry, realPkg, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = realPkg != null) {
                                    hostPkg = realPkg!!
                                    showPicker = false
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    label,
                                    fontSize = 13.sp,
                                    color = if (realPkg != null) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    realPkg ?: entry.pkgs.first(),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (realPkg == null) {
                                Text("未安装", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("关闭") } },
        )
    }
}

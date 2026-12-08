package com.senseisu.ssu.ui.sensei

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.senseisu.ssu.ui.theme.SenseiFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 越狱模式（临时 root）。
 *
 * 页面设计目标：不懂 root 的人也能照着走完。
 *   · 顶部一句话说清「能不能用、为什么」
 *   · 中间只放一个主按钮，不给用户做多余的选择
 *   · 失败时给的是「下一步做什么」，不是堆错误码
 *
 * 技术事实：
 *   · 走的是内核 UAF 提权（CVE-2026-99491），只改内存，不碰任何分区
 *   · 重启后内核内存清空，权限自动消失，设备恢复原样
 *   · 必须匹配内核 build，配置档缺一不可（地址错一个就是死机）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>
@Composable
fun JailbreakScreen(navigator: DestinationsNavigator) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var env by remember { mutableStateOf<Jailbreak.Env?>(null) }
    var checking by remember { mutableStateOf(true) }
    var running by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf(listOf<String>()) }
    var showLog by remember { mutableStateOf(false) }
    var verify by remember { mutableStateOf<Jailbreak.Verify?>(null) }
    var importedCount by remember { mutableStateOf(0) }


    // 云端载荷清单：内置不支持时，再问一次「远端有没有」
    var feedLoading by remember { mutableStateOf(true) }
    var feedPayload by remember { mutableStateOf<JailbreakFeed.Payload?>(null) }
    var feedTotal by remember { mutableStateOf(0) }

    fun append(line: String) {
        log = (log + line).takeLast(240)
    }

    fun probe() {
        checking = true
        scope.launch {
            env = withContext(Dispatchers.IO) {
                runCatching { Jailbreak.probe(ctx) }.getOrNull()
            }
            importedCount = withContext(Dispatchers.IO) {
                runCatching { ProfileStore.list(ctx).size }.getOrDefault(0)
            }
            checking = false
        }
    }

    // 配置档导入：用户在 PC 上标定完，把生成的 .conf/.json 拷回来这里导入

    val importProfile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = ProfileStore.import(ctx, uri)
            importedCount = ProfileStore.list(ctx).size
            append(if (name != null) "已导入配置档：$name" else "导入失败（只接受 .conf / .json）")
            showLog = true
            probe()
        }
    }

    LaunchedEffect(Unit) { probe() }

    // 配对完成后服务不会主动通知页面，这里轮询等它起来：
    // 每 2 秒查一次 Stellar 是否可用，最多 40 秒，一旦通了就自动刷新整页。
    LaunchedEffect(env?.channel) {
        if (env?.channel != PrivilegeChannel.Kind.NONE) return@LaunchedEffect
        repeat(20) {
            kotlinx.coroutines.delay(2000)
            val alive = withContext(Dispatchers.IO) {
                runCatching { PrivilegeChannel.stellarAlive() }.getOrDefault(false)
            }
            if (alive) {
                append("检测到特权服务已就绪，刷新状态。")
                probe()
                return@LaunchedEffect
            }
        }
    }

    // 等 env 出来再匹配，避免拿空内核串去比对
    LaunchedEffect(env?.kernelRelease) {
        val rel = env?.kernelRelease ?: return@LaunchedEffect
        if (env?.profileFound == true) {
            feedLoading = false
            return@LaunchedEffect
        }
        feedLoading = true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val f = JailbreakFeed.fetchSamsungTargets() ?: return@runCatching null
                feedTotal = f.payloads.size
                JailbreakFeed.match(f, rel, JailbreakFeed.deviceModel())
            }.getOrNull()
        }
        feedPayload = result
        feedLoading = false
    }

    val state = env

    // 配对码是通过通知栏输入的，没有通知权限就完全看不到输入框
    val notifyPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { /* 拒绝也不阻断，用户可去系统设置再开 */ }

    // Android 17 (SDK 37) 起，mDNS 发现本地网络需要单独授权；
    // 不请求的话服务会「启动了但永远找不到配对端口」，最难排查的那种失败。
    val localNetPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }

    fun ensureNotifyPermissionThen(action: () -> Unit) {
        val need = android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                ctx, android.Manifest.permission.POST_NOTIFICATIONS,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (need) {
            notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (android.os.Build.VERSION.SDK_INT >= 37) {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                ctx, "android.permission.ACCESS_LOCAL_NETWORK",
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) localNetPermission.launch("android.permission.ACCESS_LOCAL_NETWORK")
        }
        action()
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text("越狱模式", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = { navigator.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { probe() }) { Text("重新检测") }
                },
            )
        },
    ) { inner ->
        SenseiBackground {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .padding(horizontal = pagePadding)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.height(2.dp))

                when {
                    checking || state == null -> LoadingBlock()
                    state.profileFound && state.channel != PrivilegeChannel.Kind.NONE -> ReadyBlock(
                        env = state,
                        running = running,
                        verify = verify,
                        onRestore = { Jailbreak.softReboot { append(it) } },
                        onRun = {
                            running = true
                            log = emptyList()
                            scope.launch {
                                append("开始越狱…")
                                val rc = withContext(Dispatchers.IO) {
                                    runCatching {
                                        when (state.cve) {
                                            "CVE-2026-98260" -> Jailbreak.runTimer(ctx) { line -> append(line) }
                                            "CVE-2026-43284" -> {
                                                val r = DirtyFrag.run(ctx) { line -> append(line) }
                                                if (r.triggered) 0 else -1
                                            }
                                            else -> Jailbreak.run(ctx) { line -> append(line) }
                                        }
                                    }.getOrElse { e ->
                                        append("异常：${e.message}")
                                        -1
                                    }
                                }
                                append(if (rc == 0) "载荷执行完毕，开始自检…" else "流程中止（rc=$rc），见日志。")
                                verify = withContext(Dispatchers.IO) {
                                    runCatching { Jailbreak.verify { line -> append(line) } }.getOrNull()
                                }
                                append(
                                    if (verify?.rootUsable == true) "临时 root 已就绪，重启后自动失效。"
                                    else "自检未通过，见上方 verify 行。"
                                )
                                running = false
                                showLog = log.isNotEmpty()
                                probe()
                            }
                        },
                    )
                    state.profileFound && state.channel == PrivilegeChannel.Kind.NONE -> NeedChannelBlock(
                        env = state,
                        onPair = {
                            ensureNotifyPermissionThen {
                                runCatching {
                                    ctx.startForegroundService(
                                        com.senseisu.ssu.ui.sensei.adb.AdbPairingService.startIntent(ctx)
                                    )
                                }.onFailure { e ->
                                    append("启动配对服务失败：${e.message}")
                                    showLog = true
                                }
                            }
                        },
                    )
                    else -> UnsupportedBlock(
                        env = state,
                        feedLoading = feedLoading,
                        feedPayload = feedPayload,
                        feedTotal = feedTotal,
                        running = running,
                        onRunGhostLock = { payload ->
                            running = true
                            log = emptyList()
                            showLog = true
                            scope.launch {
                                append("开始 GhostLock 流程…")
                                val ret = withContext(Dispatchers.IO) {
                                    runCatching {
                                        GhostLock.run(ctx, payload.exploitUrl, payload.ksudUrl) { line ->
                                            append(line)
                                        }
                                    }.getOrElse { e ->
                                        append("异常：${e.message}")
                                        null
                                    }
                                }
                                running = false
                                append(
                                    when {
                                        ret == null -> "流程异常中止"
                                        ret.socketUp -> "提权通道已建立，可继续后续操作。"
                                        ret.injected -> "注入成功但通道未建立，见日志。"
                                        else -> "注入未生效，见日志。"
                                    }
                                )
                            }
                        },
                    )
                }

                // ── 解释区：小白看得懂的说明 ──────────────────
                SenseiCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Info, null, tint = Sensei.SkyDeep, modifier = Modifier.width(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("这个功能是什么", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Sensei.Ink)
                    }
                    Spacer(Modifier.height(8.dp))
                    BulletLine("越狱模式 = 临时的 root。它能让你现在就有最高权限，但重启后自动消失。")
                    BulletLine("它不改任何分区、不刷机、不解锁 Bootloader。设备重启后和没越狱时一模一样。")
                    BulletLine("常见用途：改系统设置、卸载预装应用、备份数据、装模块试验。试验完重启即可还原。")
                    BulletLine("如果你要的是永久 root，用「安装」页刷 LKM 或 GKI，那是另一条路。")
                }

                // ── 执行日志（折叠） ────────────────────
                if (log.isNotEmpty()) {
                    SenseiCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("执行日志", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Sensei.Ink)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { showLog = !showLog }) {
                                Text(if (showLog) "收起" else "展开", fontSize = 12.sp)
                            }
                        }
                        if (showLog) {
                            Spacer(Modifier.height(6.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .background(Sensei.CardSoft, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                            ) {
                                log.forEach { line ->
                                    Text(
                                        line,
                                        fontFamily = SenseiFont.Digits,
                                        fontSize = 10.sp,
                                        lineHeight = 14.sp,
                                        color = Sensei.InkSoft,
                                    )
                                }
                            }
                        }
                    }
                }

                // ── 技术信息（给进阶用户） ──────────────
                if (state != null) {
                    SenseiCard {
                        Text("技术信息", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Sensei.Ink)
                        Spacer(Modifier.height(6.dp))
                        TechRow("设备", state.deviceName?.let { "$it（${state.deviceCode}）" } ?: "未识别")
                        TechRow("内核", state.kernelRelease, mono = true)
                        TechRow("构建号", state.buildHash ?: "未识别", mono = true)
                        TechRow("配置档", if (state.profileFound) "命中 g${state.profileLabel}" else "未命中")
                        TechRow("配置库", "${state.profileCount} 个内核 build")
                        TechRow(
                            "覆盖内核",
                            if (state.coveredKernels.isEmpty()) "—"
                            else state.coveredKernels.joinToString(" / "),
                        )
                        TechRow(
                            "通道",
                            when (state.channel) {
                                PrivilegeChannel.Kind.ROOT -> "root 直连"
                                PrivilegeChannel.Kind.STELLAR -> "Stellar 无线调试"
                                PrivilegeChannel.Kind.NONE -> "未开启"
                            },
                        )
                        TechRow("命中漏洞", state.cve ?: "无")
                        TechRow(
                            "配对能力",
                            if (runCatching {
                                    com.senseisu.ssu.ui.sensei.adb.ConscryptCompat.available()
                                }.getOrDefault(false)
                            ) "可用（TLS 密钥导出正常）" else "不可用（设备缺少 Conscrypt）",
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "已导入配置档 $importedCount 个",
                                fontSize = 11.sp,
                                color = Sensei.InkFaint,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                importProfile.launch(arrayOf("*/*"))
                            }) { Text("导入", fontSize = 12.sp) }
                        }
                    }
                }

                Spacer(Modifier.height(senseiBottomInset()))
            }
        }
    }
}

// ── 状态块 ────────────────────────────────────────────

@Composable
private fun LoadingBlock() {
    SenseiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("正在检测你的设备…", fontSize = 15.sp, color = Sensei.Ink)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "读取内核版本、匹配配置档、检查权限通道。",
            fontSize = 11.sp,
            color = Sensei.InkSoft,
        )
    }
}

/** 支持 + 有 root：可以直接跑 */
@Composable
private fun ReadyBlock(
    env: Jailbreak.Env,
    running: Boolean,
    verify: Jailbreak.Verify? = null,
    onRestore: () -> Unit = {},
    onRun: () -> Unit,
) {
    // 大号结论卡
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Sensei.Mint.copy(alpha = 0.13f), RoundedCornerShape(SenseiRadius))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, null, tint = Sensei.Mint, modifier = Modifier.width(26.dp).height(26.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "你的设备可以用",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Sensei.Ink,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            env.deviceName ?: "已识别设备",
            fontSize = 13.sp,
            color = Sensei.Ink,
            fontWeight = FontWeight.Medium,
        )
        Text(
            "内核 ${env.kernelRelease.substringBefore('-')} · ${env.cve ?: "—"}",
            fontSize = 11.sp,
            color = Sensei.InkSoft,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "点下面的按钮，几秒内拿到临时 root。\n重启后自动失效，设备恢复原样。",
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = Sensei.InkSoft,
        )
    }

    Spacer(Modifier.height(12.dp))

    Button(
        onClick = onRun,
        enabled = !running,
        shape = RoundedCornerShape(SenseiRadius),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        Icon(Icons.Filled.Bolt, null, modifier = Modifier.width(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (running) "正在越狱…" else "开始越狱",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }

    if (verify != null) {
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (verify.rootUsable) Sensei.Mint.copy(alpha = 0.13f)
                    else Sensei.Amber.copy(alpha = 0.15f),
                    RoundedCornerShape(SenseiRadiusInner),
                )
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (verify.rootUsable) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    null,
                    tint = if (verify.rootUsable) Sensei.Mint else Sensei.Amber,
                    modifier = Modifier.width(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (verify.rootUsable) "临时 root 已就绪" else "自检未通过",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Sensei.Ink,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "uid=${verify.uid} · SELinux ${verify.selinux}" +
                    if (verify.kernelModule) " · 模块已加载" else "",
                fontSize = 10.sp,
                fontFamily = SenseiFont.Digits,
                color = Sensei.InkSoft,
            )
            if (verify.rootUsable) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onRestore,
                    shape = RoundedCornerShape(SenseiRadiusInner),
                ) { Text("重启界面，立即恢复原状", fontSize = 12.sp) }
            }
        }
    }

    Spacer(Modifier.height(8.dp))
    Text(
        "越狱期间 SELinux 会短暂放宽，结束时自动恢复。中途不要强制关机。",
        fontSize = 10.sp,
        lineHeight = 15.sp,
        color = Sensei.InkFaint,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 支持但没有 root：需要先开通道 */
@Composable
private fun NeedChannelBlock(env: Jailbreak.Env, onPair: () -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Sensei.Amber.copy(alpha = 0.15f), RoundedCornerShape(SenseiRadius))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LockOpen, null, tint = Sensei.Amber, modifier = Modifier.width(24.dp).height(24.dp))
            Spacer(Modifier.width(10.dp))
            Text("还差一步", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Sensei.Ink)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            env.deviceName?.let { "$it 支持越狱，但需要先打开一个权限通道。" }
                ?: "你的设备支持越狱，但需要先打开一个权限通道。",
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = Sensei.Ink,
        )
    }

    Spacer(Modifier.height(12.dp))

    SenseiCard {
        Text("为什么要这一步", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Sensei.Ink)
        Spacer(Modifier.height(6.dp))
        Text(
            "提权漏洞必须从「shell」身份发起，普通应用没有这个身份。" +
                "系统给了两条路能拿到它，选一条即可。",
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = Sensei.InkSoft,
        )
    }

    SenseiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepBadge("1")
            Spacer(Modifier.width(8.dp))
            Text("方式一：无线调试（推荐，不用电脑）", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Sensei.Ink)
        }
        Spacer(Modifier.height(8.dp))
        NumberedLine("打开「设置 → 关于手机」，连点「版本号」7 次，打开开发者选项。")
        NumberedLine("回到「设置 → 系统 → 开发者选项」，找到「无线调试」并打开。")
        NumberedLine("点「使用配对码配对设备」，系统会给你 6 位配对码和端口。")
        NumberedLine("回到这里点下面的按钮，输入配对码。")
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onPair,
            shape = RoundedCornerShape(SenseiRadiusInner),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("开始配对", fontSize = 13.sp) }
        Spacer(Modifier.height(6.dp))
        Text(
            "点下去后，系统通知栏会弹出输入框，把第 3 步看到的配对码填进去即可。",
            fontSize = 10.sp,
            lineHeight = 15.sp,
            color = Sensei.InkFaint,
        )
    }

    SenseiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepBadge("2")
            Spacer(Modifier.width(8.dp))
            Text("方式二：已 root 的设备", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Sensei.Ink)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "如果这台设备已经用「安装」页刷过 root，越狱按钮会直接可用，不需要这一步。",
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = Sensei.InkSoft,
        )
    }
}

/** 不支持：解释清楚为什么，以及怎么帮上忙 */
@Composable
private fun UnsupportedBlock(
    env: Jailbreak.Env,
    feedLoading: Boolean = false,
    feedPayload: JailbreakFeed.Payload? = null,
    feedTotal: Int = 0,
    running: Boolean = false,
    onRunGhostLock: (JailbreakFeed.Payload) -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Sensei.Amber.copy(alpha = 0.15f), RoundedCornerShape(SenseiRadius))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = Sensei.Amber, modifier = Modifier.width(24.dp).height(24.dp))
            Spacer(Modifier.width(10.dp))
            Text("暂不支持你的内核", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Sensei.Ink)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            env.kernelRelease,
            fontSize = 11.sp,
            fontFamily = SenseiFont.Digits,
            color = Sensei.InkSoft,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }

    Spacer(Modifier.height(12.dp))

    SenseiCard {
        Text("为什么不行", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Sensei.Ink)
        Spacer(Modifier.height(6.dp))
        Text(
            "提权需要往内核内存的精确地址写数据。每个内核版本的内存布局都不一样，" +
                "地址差一个字节就会死机，所以只能一个版本准备一份「配置档」。",
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = Sensei.InkSoft,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "当前内置了 ${env.profileCount} 个内核版本的配置档，覆盖范围见下方「技术信息」。" +
                "你的这个版本还不在里面，硬跑会直接宕机，所以这里选择停下来。",
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = Sensei.InkSoft,
        )
    }

    // 云端命中：比"等更新"更好，直接告诉用户有现成的
    if (feedLoading) {
        SenseiCard {
            Text("正在查云端载荷库…", fontSize = 12.sp, color = Sensei.InkSoft)
        }
    } else if (feedPayload != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Sensei.Mint.copy(alpha = 0.13f), RoundedCornerShape(SenseiRadius))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = Sensei.Mint, modifier = Modifier.width(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("云端有这个机型", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Sensei.Ink)
            }
            Spacer(Modifier.height(6.dp))
            Text(feedPayload.name, fontSize = 12.sp, color = Sensei.Ink)
            Text(
                "型号 ${feedPayload.models.take(2).joinToString(" / ")} · " +
                    "载荷 ${feedPayload.exploitSize / 1024} KB",
                fontSize = 10.sp,
                color = Sensei.InkSoft,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "这是另一套漏洞（GhostLock）。点下面的按钮会联网下载载荷并注入执行。",
                fontSize = 10.sp,
                lineHeight = 15.sp,
                color = Sensei.InkSoft,
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { onRunGhostLock(feedPayload) },
                enabled = !running,
                shape = RoundedCornerShape(SenseiRadiusInner),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Bolt, null, modifier = Modifier.width(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (running) "执行中…" else "下载并执行", fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
    } else if (feedTotal > 0) {
        SenseiCard {
            Text("云端也没有", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Sensei.Ink)
            Spacer(Modifier.height(4.dp))
            Text(
                "已查过远端 ${feedTotal} 个机型载荷，没有匹配你这个内核的。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = Sensei.InkSoft,
            )
        }
    }

    SenseiCard {
        Text("怎么让它支持", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Sensei.Ink)
        Spacer(Modifier.height(6.dp))
        NumberedLine("等官方更新：新内核会陆续补进配置库，留意版本更新。")
        NumberedLine("自己标定：从本机固件里取出 boot.img，解析内核符号表，生成偏移档。这一步需要电脑，进阶用户可做。")
        NumberedLine("换路子：如果只是想要 root，回「安装」页刷 LKM 或 GKI 才是正解。")
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = { Calibration.export() },
            shape = RoundedCornerShape(SenseiRadiusInner),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("导出标定信息", fontSize = 12.sp) }
        Spacer(Modifier.height(4.dp))
        Text(
            "导出到 /sdcard/Download/SenseiSU/，不含账号与序列号，可直接发给适配方。",
            fontSize = 10.sp,
            lineHeight = 15.sp,
            color = Sensei.InkFaint,
        )
    }
}

// ── 小组件 ────────────────────────────────────────────

@Composable
private fun StepBadge(text: String) {
    Box(
        modifier = Modifier
            .width(20.dp)
            .height(20.dp)
            .background(Sensei.Pink.copy(alpha = 0.18f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Sensei.PinkDeep)
    }
}

@Composable
private fun NumberedLine(text: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text("·", fontSize = 12.sp, color = Sensei.PinkDeep, modifier = Modifier.width(10.dp))
        Text(text, fontSize = 11.sp, lineHeight = 17.sp, color = Sensei.InkSoft, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun BulletLine(text: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text("·", fontSize = 12.sp, color = Sensei.SkyDeep, modifier = Modifier.width(10.dp))
        Text(text, fontSize = 11.sp, lineHeight = 17.sp, color = Sensei.InkSoft, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TechRow(label: String, value: String, mono: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, fontSize = 11.sp, color = Sensei.InkFaint, modifier = Modifier.width(66.dp))
        Text(
            value,
            fontSize = 11.sp,
            color = Sensei.InkSoft,
            fontFamily = if (mono) SenseiFont.Digits else null,
            modifier = Modifier.weight(1f),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

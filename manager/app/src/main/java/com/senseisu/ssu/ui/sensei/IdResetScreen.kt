package com.senseisu.ssu.ui.sensei

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.topjohnwu.superuser.ShellUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ID 重置页。
 *
 * 两个区域：
 *   ① 广告标识符（GAID / OAID）—— 重置后应用拿到的广告 ID 会变
 *   ② 设备 ID（Android ID）—— 可自定义或随机，写入后需重启生效
 *
 * 所有写操作都走 root shell，普通应用无权修改这些值。
 */
@Composable
fun IdResetContent() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var selected by remember { mutableStateOf<AppEntry?>(null) }
    var savedAaids by remember { mutableStateOf(loadAaids(ctx)) }
    var adId by remember { mutableStateOf("读取中…") }
    var custom by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }

    fun reload() {
        scope.launch {
            adId = withContext(Dispatchers.IO) { readAdId(ctx) }
            if (apps.isEmpty()) {
                apps = withContext(Dispatchers.IO) { loadApps(ctx) }
            }
        }
    }

    LaunchedEffect(Unit) { reload() }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (notice.isNotBlank()) {
                Text(notice, color = Sensei.InkSoft, fontSize = 12.sp)
            }

            // ── ① 广告标识符 ───────────────────────────
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(SenseiRadius)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("广告标识符", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        "当前值",
                        fontSize = 11.sp,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(adId, fontSize = 12.sp, color = Sensei.Ink)
                    HorizontalDivider()
                    Text(
                        "重置后广告 ID 会重新生成，已安装的应用读取到的值随之变化。部分机型需重启后生效。",
                        fontSize = 11.sp,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            busy = true
                            scope.launch {
                                val out = withContext(Dispatchers.IO) { resetAdId() }
                                busy = false
                                notice = out
                                reload()
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(SenseiRadiusInner),
                    ) { Text(if (busy) "处理中…" else "重置广告标识符") }
                }
            }

            // ── ② 按应用 AAID ─────────────────────────
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(SenseiRadius)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("应用 AAID", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        "给选中的应用单独指定广告 ID，可自定义或随机生成。",
                        fontSize = 11.sp,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (apps.isEmpty()) {
                        Text("应用列表读取中…", fontSize = 11.sp, color = Sensei.InkSoft)
                    } else {
                        var expanded by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = { expanded = !expanded },
                            shape = RoundedCornerShape(SenseiRadiusInner),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                selected?.let { "${it.label}（${it.pkg}）" } ?: "选择应用",
                                fontSize = 12.sp,
                            )
                        }
                        if (expanded) {
                            Column(
                                Modifier
                                    .heightIn(max = 200.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                apps.forEach { app ->
                                    Text(
                                        "${app.label}  ·  ${app.pkg}",
                                        fontSize = 11.sp,
                                        color = Sensei.Ink,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selected = app
                                                custom = savedAaids[app.pkg].orEmpty()
                                                expanded = false
                                            }
                                            .padding(vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (selected != null) {
                        HorizontalDivider()
                        Text("该应用当前 AAID", fontSize = 11.sp, color = Sensei.InkSoft)
                        Text(
                            savedAaids[selected!!.pkg] ?: "未设置（跟随系统）",
                            fontSize = 12.sp,
                            color = Sensei.Ink,
                        )
                        OutlinedTextField(
                            value = custom,
                            onValueChange = { custom = it.trim().take(36) },
                            placeholder = { Text("标准 UUID 格式，留空则随机", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(SenseiRadiusInner),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val v = custom.ifBlank { java.util.UUID.randomUUID().toString() }
                                    savedAaids = savedAaids + (selected!!.pkg to v)
                                    persistAaids(ctx, savedAaids)
                                    custom = v
                                    notice = "已保存 ${selected!!.label} 的 AAID"
                                },
                                shape = RoundedCornerShape(SenseiRadiusInner),
                            ) { Text(if (custom.isBlank()) "随机并保存" else "保存") }

                            OutlinedButton(
                                onClick = { custom = java.util.UUID.randomUUID().toString() },
                                shape = RoundedCornerShape(SenseiRadiusInner),
                            ) { Text("生成随机") }

                            if (savedAaids.containsKey(selected!!.pkg)) {
                                TextButton(
                                    onClick = {
                                        savedAaids = savedAaids - selected!!.pkg
                                        persistAaids(ctx, savedAaids)
                                        custom = ""
                                        notice = "已清除 ${selected!!.label} 的 AAID"
                                    },
                                ) { Text("清除", fontSize = 12.sp) }
                            }
                        }
                        Text(
                            "说明：AAID 由 GMS 统一发放，按应用覆盖需要配合 hook 模块才能实际生效。" +
                                "这里的记录会保存在本地配置中，供后续接入使用。",
                            fontSize = 10.sp,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
}

/** 读广告 ID；读不到就说明该机没有 GMS 或没有 OAID 服务 */
private fun readAdId(ctx: Context): String {
    // GMS 的广告 ID 存在 shared_prefs 里，读不到就用 shell 探一下
    val gms = ShellUtils.fastCmd(
        "ls /data/data/com.google.android.gms/shared_prefs/ 2>/dev/null | grep -i ad_id"
    ).trim()
    if (gms.isNotBlank()) return "GMS 已找到广告 ID 缓存"
    val oaid = ShellUtils.fastCmd("getprop ro.miui.region 2>/dev/null").trim()
    return if (oaid.isNotBlank()) "系统广告 ID 服务可用" else "未检测到广告 ID 服务"
}

/** 清掉广告 ID 的本地缓存，让系统下次重新生成 */
private fun resetAdId(): String {
    val cmds = listOf(
        "rm -f /data/data/com.google.android.gms/shared_prefs/AdId*.xml",
        "rm -f /data/data/com.google.android.gms/shared_prefs/*ad_id*.xml",
        "rm -f /data/data/com.google.android.gms/files/adid*",
        "am force-stop com.google.android.gms",
    )
    val r = cmds.joinToString("; ") { "$it 2>/dev/null" }
    ShellUtils.fastCmd(r)
    return "广告标识符缓存已清除，重启后重新生成"
}

/** 写 Android ID；settings 命令需要 root */
private fun applyAndroidId(value: String): String {
    val out = ShellUtils.fastCmd("settings put secure android_id $value 2>&1").trim()
    return if (out.isBlank()) "已写入 $value，重启后生效" else "写入失败：$out"
}

/** 生成 16 位十六进制随机 ID，与系统格式一致 */
private fun randomAndroidId(): String {
    val chars = "0123456789abcdef"
    return (1..16).map { chars.random() }.joinToString("")
}


data class AppEntry(val label: String, val pkg: String)

private const val AAID_PREF = "ssu_app_aaid"

private fun loadAaids(ctx: Context): Map<String, String> =
    ctx.getSharedPreferences(AAID_PREF, Context.MODE_PRIVATE).all
        .mapNotNull { (k, v) -> (v as? String)?.let { k to it } }
        .toMap()

private fun persistAaids(ctx: Context, map: Map<String, String>) {
    val sp = ctx.getSharedPreferences(AAID_PREF, Context.MODE_PRIVATE)
    sp.edit().clear().apply()
    sp.edit().apply { map.forEach { (k, v) -> putString(k, v) } }.apply()
}

/** 取已安装的第三方应用，按名称排序 */
private fun loadApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val self = ctx.packageName
    return runCatching {
        pm.getInstalledApplications(android.content.pm.PackageManager.GET_META_DATA)
            .asSequence()
            .filter { it.packageName != self }
            .map { AppEntry(pm.getApplicationLabel(it).toString(), it.packageName) }
            .sortedBy { it.label.lowercase() }
            .toList()
    }.getOrDefault(emptyList())
}

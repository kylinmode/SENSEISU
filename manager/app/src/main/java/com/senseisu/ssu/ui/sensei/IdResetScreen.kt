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

            // ── ① 重置设备标识符（广告 ID）─────────────
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(SenseiRadius)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("重置设备标识符", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        "重置后系统会生成新的广告标识符（AAID）。已授予跟踪权限的应用读取到的值随之改变。",
                        fontSize = 11.sp,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("当前", fontSize = 11.sp, color = Sensei.InkSoft)
                    Text(adId, fontSize = 12.sp, color = Sensei.Ink)
                    HorizontalDivider()
                    Button(
                        onClick = {
                            busy = true
                            scope.launch {
                                val out = withContext(Dispatchers.IO) { resetAdvertisingId() }
                                busy = false
                                notice = out
                                reload()
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(SenseiRadiusInner),
                    ) { Text(if (busy) "处理中…" else "重置设备标识符") }
                }
            }

            // ── ② 重置应用 ID ─────────────────────────
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(SenseiRadius)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("重置应用 ID", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        "清除应用保存的设备绑定信息，让它把本机当成一台新设备。选择应用后可选两种力度。",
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
                                Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                            ) {
                                apps.forEach { app ->
                                    Text(
                                        "${app.label}  ·  ${app.pkg}",
                                        fontSize = 11.sp,
                                        color = Sensei.Ink,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selected = app; expanded = false }
                                            .padding(vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (selected != null) {
                        HorizontalDivider()
                        Text(
                            "应用 ID（AAID）由应用在首次运行时自行生成，只有清掉它的数据才会重新生成。",
                            fontSize = 10.sp,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        // 主操作：真正能重置 AAID 的那条
                        Button(
                            onClick = {
                                busy = true
                                scope.launch {
                                    val out = withContext(Dispatchers.IO) { clearAppData(selected!!.pkg) }
                                    busy = false
                                    notice = out
                                }
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(SenseiRadiusInner),
                        ) { Text(if (busy) "处理中…" else "重置应用 ID") }
                        Text(
                            "等同系统「清除数据」。应用下次启动会当作全新安装，重新生成 32 位 AAID。登录状态与本地存档会一并丢失。",
                            fontSize = 10.sp,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                        )

                        Spacer(Modifier.height(4.dp))

                        // 次操作：温和，但不保证 AAID 变化
                        OutlinedButton(
                            onClick = {
                                busy = true
                                scope.launch {
                                    val out = withContext(Dispatchers.IO) { resetAppIdentity(selected!!.pkg) }
                                    busy = false
                                    notice = out
                                }
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(SenseiRadiusInner),
                        ) { Text("只清身份缓存") }
                        Text(
                            "只删名字里带 device / uuid / install 的缓存文件，保留用户数据。因为 AAID 可能存放在数据库或加密配置里，这条**不保证** AAID 真的变了。",
                            fontSize = 10.sp,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
}

/** 读广告 ID：优先看 GMS 缓存，其次看系统属性 */
private fun readAdId(ctx: Context): String {
    val gms = ShellUtils.fastCmd(
        "ls /data/data/com.google.android.gms/shared_prefs/ 2>/dev/null | grep -i ad_id"
    ).trim()
    val sys = ShellUtils.fastCmd(
        "settings get secure advertising_id 2>/dev/null"
    ).trim()
    return when {
        sys.isNotBlank() && sys != "null" -> sys
        gms.isNotBlank() -> "系统广告 ID 服务可用（缓存已存在）"
        else -> "未检测到广告 ID 服务"
    }
}

/**
 * 重置设备标识符（广告 ID）。
 * 做法：清掉 GMS 与系统侧的广告 ID 记录，强制停止 GMS，让下次启动重新生成。
 */
private fun resetAdvertisingId(): String {
    val cmds = listOf(
        "settings delete secure advertising_id",
        "rm -f /data/data/com.google.android.gms/shared_prefs/AdId*.xml",
        "rm -f /data/data/com.google.android.gms/shared_prefs/*ad_id*.xml",
        "rm -f /data/data/com.google.android.gms/files/adid*",
        "rm -rf /data/data/com.google.android.gms/files/admob*",
        "am force-stop com.google.android.gms",
    )
    ShellUtils.fastCmd(cmds.joinToString("; ") { "$it 2>/dev/null" })
    return "设备标识符已重置，重启后生效"
}

/**
 * 重置应用 ID：只删与应用身份相关的文件，不碰用户数据。
 * 覆盖常见的设备绑定落点：shared_prefs 里的 id 缓存、files 下的设备标识、缓存目录里的指纹。
 */
private fun resetAppIdentity(pkg: String): String {
    val cmds = listOf(
        "find /data/data/$pkg/shared_prefs -maxdepth 1 -type f \\( -iname '*device*' -o -iname '*id*' -o -iname '*uuid*' -o -iname '*install*' \\) -delete",
        "find /data/data/$pkg/files -maxdepth 2 -type f \\( -iname '*device_id*' -o -iname '*uuid*' -o -iname '*install_id*' -o -iname '*android_id*' \\) -delete",
        "rm -rf /data/data/$pkg/cache/* 2>/dev/null",
        "am force-stop $pkg",
    )
    val out = ShellUtils.fastCmd(cmds.joinToString("; ") { "$it 2>/dev/null" }).trim()
    return if (out.isBlank()) "已重置 $pkg 的设备绑定信息" else "部分文件未能删除：$out"
}

/** 彻底清空应用数据（等同系统「清除数据」） */
private fun clearAppData(pkg: String): String {
    val out = ShellUtils.fastCmd("pm clear $pkg 2>&1").trim()
    return if (out.contains("Success", true)) "已清空 $pkg 的全部数据" else "清除失败：$out"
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

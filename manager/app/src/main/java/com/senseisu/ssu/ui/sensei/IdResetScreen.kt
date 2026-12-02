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

    var adId by remember { mutableStateOf("读取中…") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }

    fun reload() {
        scope.launch {
            adId = withContext(Dispatchers.IO) { readAdId(ctx) }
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

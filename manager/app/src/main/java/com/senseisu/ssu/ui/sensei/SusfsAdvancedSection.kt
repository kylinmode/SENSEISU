package com.senseisu.ssu.ui.sensei

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * SUSFS 高级功能面板。
 *
 * 三项都会改动进程可见的内核视图，配错可能导致应用闪退，所以单独成页、默认收起编辑区。
 * 每项都是「列表 + 输入 + 删除」，配置落到 susfs.conf，开机 apply 时重放。
 */
@Composable
fun SusfsAdvancedSection(
    susMaps: List<String>,
    kstats: List<String>,
    redirects: List<String>,
    busy: Boolean,
    onAddMap: (String) -> Unit,
    onRemoveMap: (String) -> Unit,
    onAddKstat: (String, String) -> Unit,
    onRemoveKstat: (String) -> Unit,
    onAddRedirect: (String, String) -> Unit,
    onRemoveRedirect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // ── 内存映射隐藏 ────────────────────────────────
        AdvancedCard(
            title = "内存映射隐藏",
            tag = "SUS_MAP",
            desc = "从 /proc/<pid>/maps 抹掉指定路径，防检测工具扫到 su / ksud 的映射。",
            entries = susMaps,
            placeholder1 = "/data/adb/ksud",
            placeholder2 = null,
            busy = busy,
            onAdd = { a, _ -> onAddMap(a) },
            onRemove = onRemoveMap,
            hint = "常用：/data/adb/ksud、/data/adb/modules",
        )

        // ── 文件属性伪装 ────────────────────────────────
        AdvancedCard(
            title = "文件属性伪装",
            tag = "SUS_KSTAT",
            desc = "把目标文件的 inode、大小、时间戳伪装成参照文件的样子。模块文件看起来就像系统文件。",
            entries = kstats,
            placeholder1 = "目标文件（要伪装谁）",
            placeholder2 = "参照文件（伪装成谁）",
            busy = busy,
            onAdd = onAddKstat,
            onRemove = onRemoveKstat,
            hint = "例：/data/adb/modules/xxx ← /system/framework/framework.jar",
        )

        // ── 打开重定向 ──────────────────────────────────
        AdvancedCard(
            title = "打开重定向",
            tag = "OPEN_REDIRECT",
            desc = "进程打开 A 时实际拿到 B。用于让检测方读到一份「干净」的替代文件。",
            entries = redirects,
            placeholder1 = "源路径（被打开的那个）",
            placeholder2 = "实际返回的文件",
            busy = busy,
            onAdd = onAddRedirect,
            onRemove = onRemoveRedirect,
            hint = "对非 su 进程生效。配错会让目标文件读不到内容。",
        )
    }
}

@Composable
private fun AdvancedCard(
    title: String,
    tag: String,
    desc: String,
    entries: List<String>,
    placeholder1: String,
    placeholder2: String?,
    busy: Boolean,
    onAdd: (String, String) -> Unit,
    onRemove: (String) -> Unit,
    hint: String,
) {
    var open by remember { mutableStateOf(false) }
    var input1 by remember { mutableStateOf("") }
    var input2 by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(SenseiRadius)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(Modifier.width(6.dp))
                Text(
                    tag,
                    fontSize = 9.sp,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { open = !open }) {
                    Text(if (open) "收起" else "配置", fontSize = 12.sp)
                }
            }
            Text(
                desc,
                fontSize = 11.sp,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (entries.isEmpty()) {
                Text(
                    "未配置",
                    fontSize = 11.sp,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                entries.forEach { entry ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            entry,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onRemove(entry.split('>').first()) }, enabled = !busy) {
                            Text("删除", fontSize = 11.sp)
                        }
                    }
                }
            }

            if (open) {
                HorizontalDivider()
                OutlinedTextField(
                    value = input1,
                    onValueChange = { input1 = it },
                    placeholder = { Text(placeholder1, fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(SenseiRadiusInner),
                )
                if (placeholder2 != null) {
                    OutlinedTextField(
                        value = input2,
                        onValueChange = { input2 = it },
                        placeholder = { Text(placeholder2, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(SenseiRadiusInner),
                    )
                }
                Row {
                    Button(
                        onClick = {
                            val a = input1.trim()
                            val b = input2.trim()
                            if (a.startsWith("/") && (placeholder2 == null || b.startsWith("/"))) {
                                onAdd(a, b)
                                input1 = ""
                                input2 = ""
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(SenseiRadiusInner),
                    ) { Text("添加", fontSize = 12.sp) }
                }
                Text(
                    hint,
                    fontSize = 10.sp,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

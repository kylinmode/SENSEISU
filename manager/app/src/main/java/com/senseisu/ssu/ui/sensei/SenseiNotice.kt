package com.senseisu.ssu.ui.sensei

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseisu.ssu.ui.theme.SenseiFont
import kotlinx.coroutines.delay

/**
 * 界面内通知。
 *
 * 取代系统 Toast：只在 SSU 界面里飘一条，带学生头像，2.6 秒后自动消失。
 * 不用 Toast 的原因——Toast 会盖在别的应用上，玩游戏时弹出来等于自己暴露。
 */
data class SenseiNotice(
    val text: String,
    val avatar: Bitmap?,
    val stamp: Long = System.currentTimeMillis(),
)

class SenseiNoticeState internal constructor() {
    internal var item by mutableStateOf<SenseiNotice?>(null)

    /** 展示一条通知；头像随机从学生名册里取。 */
    fun show(text: String, avatars: List<Bitmap?> = emptyList()) {
        val pick = avatars.filterNotNull().randomOrNull()
        item = SenseiNotice(text, pick)
    }

    internal fun dismiss() {
        item = null
    }
}

val LocalSenseiNotice = staticCompositionLocalOf<SenseiNoticeState?> { null }

@Composable
fun rememberSenseiNoticeState(): SenseiNoticeState = remember { SenseiNoticeState() }

/** 浮层本体，放在 Sensei 页面最外层的 Box 里。 */
@Composable
fun SenseiNoticeHost(
    state: SenseiNoticeState,
    modifier: Modifier = Modifier,
) {
    val current = state.item
    LaunchedEffect(current?.stamp) {
        if (current != null) {
            delay(2600)
            state.dismiss()
        }
    }

    AnimatedVisibility(
        visible = current != null,
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 },
        modifier = modifier,
    ) {
        val n = current ?: return@AnimatedVisibility
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(SenseiRadiusInner))
                .background(Sensei.Card)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 学生头像：有立绘就画立绘，没有就退回首字母圆片
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Sensei.SkySoft),
                contentAlignment = Alignment.Center,
            ) {
                if (n.avatar != null) {
                    Image(
                        bitmap = n.avatar.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().clip(CircleShape),
                    )
                } else {
                    Text(
                        "SSU",
                        fontFamily = SenseiFont.Display,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Sensei.SkyDeep,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // 台词部分用粗一点的字体，原文用细的
                val lines = n.text.lines()
                Text(
                    lines.firstOrNull().orEmpty(),
                    color = Sensei.Ink,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 16.sp,
                )
                if (lines.size > 1) {
                    Text(
                        lines.drop(1).joinToString("\n"),
                        color = Sensei.InkSoft,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
            }
        }
    }
}

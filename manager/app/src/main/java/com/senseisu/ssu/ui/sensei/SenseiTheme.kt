package com.senseisu.ssu.ui.sensei

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senseisu.ssu.ui.theme.SenseiFont

/**
 * SSU (Sensei SU) 视觉规范。
 *
 * 关键词：描图纸底、白色半透明卡片、22dp 圆角、柔光阴影、
 * 樱花粉点缀、英文小标 + 中文大标题。
 *
 * 深浅两套色板，跟随系统。切到深色时不再出现「首页白、设置黑」的割裂。
 */

/** 白色卡片背景不透明度（0.35~1.0），由主题设置里的滑块控制，只影响底板，不影响文字。 */
val LocalSenseiCardAlpha = staticCompositionLocalOf { 0.94f }

/** 完整的 SSU 色板。 */
data class SenseiPalette(
    val paperTop: Color,
    val paperBottom: Color,
    val grid: Color,
    val card: Color,
    val cardSoft: Color,
    val stroke: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val sky: Color,
    val skyDeep: Color,
    val skySoft: Color,
    val pink: Color,
    val pinkDeep: Color,
    val pinkWash: Color,
    val mint: Color,
    val amber: Color,
    /** 错误/失败专用（珊瑚红），不再和品牌粉混用 */
    val danger: Color,
    /** 卡片阴影的柔光色，深色下要更暗 */
    val glow: Color,
    /** 色板是否为深色，个别地方（立绘压暗、渐变方向）需要区别处理 */
    val isDark: Boolean,
)

/** 浅色：蔚蓝档案白天 —— 淡蓝描图纸 + 白卡 */
val LightSenseiPalette = SenseiPalette(
    paperTop = Color(0xFFF2FAFF),
    paperBottom = Color(0xFFE4F1FE),
    grid = Color(0xFFBBD8F0),
    card = Color(0xF2FFFFFF),
    cardSoft = Color(0xE6FFFFFF),
    stroke = Color(0xFFCFE5F7),
    ink = Color(0xFF1B2A38),
    inkSoft = Color(0xFF6B8199),
    inkFaint = Color(0xFF9DB2C6),
    sky = Color(0xFF3E9BE0),
    skyDeep = Color(0xFF1F6FB2),
    skySoft = Color(0xFFBFE2FB),
    pink = Color(0xFFF58AB8),
    pinkDeep = Color(0xFFE4679C),
    pinkWash = Color(0xFFFDE7F0),
    mint = Color(0xFF57C9A4),
    amber = Color(0xFFF0B24B),
    danger = Color(0xFFE4667E),
    glow = Color(0x2A5C93C4),
    isDark = false,
)

/** 深色：蔚蓝档案夜晚 —— 深蓝灰底 + 冷白字，保留粉蓝点缀 */
val DarkSenseiPalette = SenseiPalette(
    paperTop = Color(0xFF16222E),
    paperBottom = Color(0xFF0D1620),
    grid = Color(0xFF24384B),
    card = Color(0xF215212C),
    cardSoft = Color(0xE6131F29),
    stroke = Color(0xFF2A3F53),
    ink = Color(0xFFE6EFF7),
    inkSoft = Color(0xFF9BB0C4),
    inkFaint = Color(0xFF647C92),
    sky = Color(0xFF5FAEEE),
    skyDeep = Color(0xFF9ED2F7),
    skySoft = Color(0xFF1C3143),
    pink = Color(0xFFF58AB8),
    pinkDeep = Color(0xFFFF9CC4),
    pinkWash = Color(0xFF2E1B25),
    mint = Color(0xFF5FD4AE),
    amber = Color(0xFFF5BC5C),
    danger = Color(0xFFFF91A6),
    glow = Color(0x66000000),
    isDark = true,
)

val LocalSenseiPalette = staticCompositionLocalOf { LightSenseiPalette }

/** 在 Composable 内取当前色板用 Sensei.Xxx；需要整份色板时用 currentSenseiPalette()。 */
@Composable
@ReadOnlyComposable
fun currentSenseiPalette(): SenseiPalette = LocalSenseiPalette.current

/**
 * 颜色入口。全部改成 Composable getter，调用点写法不变（仍是 Sensei.Ink），
 * 但会自动跟随深浅主题刷新。
 */
object Sensei {
    val PaperTop: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.paperTop
    val PaperBottom: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.paperBottom
    val Grid: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.grid

    val Card: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.card
    val CardSoft: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.cardSoft
    val Stroke: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.stroke

    val Ink: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.ink
    val InkSoft: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.inkSoft
    val InkFaint: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.inkFaint

    val Sky: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.sky
    val SkyDeep: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.skyDeep
    val SkySoft: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.skySoft

    val Pink: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.pink
    val PinkDeep: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.pinkDeep
    val PinkWash: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.pinkWash

    val Mint: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.mint
    val Amber: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.amber
    val Danger: Color @Composable @ReadOnlyComposable get() = LocalSenseiPalette.current.danger

    /** 学生立绘配色（占位用，真立绘放 assets/sensei/ 即可替换） */
    val StudentPalettes = listOf(
        Color(0xFF8E7CF0) to Color(0xFFD9D2FF), // 紫
        Color(0xFFF58AB8) to Color(0xFFFDE0EC), // 粉
        Color(0xFF4EA8E8) to Color(0xFFD6ECFC), // 蓝
        Color(0xFFF08A8A) to Color(0xFFFFE0E0), // 珊瑚
        Color(0xFF6C7BA8) to Color(0xFFDCE3F5), // 靛
        Color(0xFFE0B25C) to Color(0xFFFBEDD0), // 金
        Color(0xFFB79BE0) to Color(0xFFEDE3FA), // 薰衣草
    )
}

// ── 圆角体系：三档，不再到处写 20/22/24 ──────────────────────────
/** 卡片 */
val SenseiRadius = 22.dp
/** 卡片内部元素：输入框、行内子卡、图片 */
val SenseiRadiusInner = 16.dp
/** 小胶囊、徽章、按钮 */
val SenseiRadiusPill = 999.dp

/** 卡片阴影：浅色下是柔光，深色下是暗影，都不再是 14dp 的重压感 */
@Composable
internal fun Modifier.senseiCardShadow(shape: androidx.compose.ui.graphics.Shape): Modifier {
    val p = LocalSenseiPalette.current
    return this.shadow(
        elevation = if (p.isDark) 0.dp else 7.dp,
        shape = shape,
        ambientColor = p.glow,
        spotColor = p.glow,
        clip = false,
    )
}

/** 白色卡片：圆角 22dp + 柔光阴影 + 细描边。 */
@Composable
fun SenseiCard(
    modifier: Modifier = Modifier,
    radius: Dp = SenseiRadius,
    padding: Dp = 18.dp,
    color: Color? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val p = LocalSenseiPalette.current
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .senseiCardShadow(shape)
            .clip(shape)
            .background(color ?: p.card)
            .padding(padding),
        content = content,
    )
}

/** 英文小标，比如 MISSION 01 / SETUP。字重与字距交给 SenseiFont.Display。 */
@Composable
fun SenseiSectionLabel(text: String, modifier: Modifier = Modifier, color: Color? = null) {
    Text(
        text = text,
        modifier = modifier,
        color = color ?: Sensei.InkFaint,
        fontFamily = SenseiFont.Display,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.7.sp,
    )
}

/** 状态点。 */
@Composable
fun StatusDot(color: Color, size: Dp = 6.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

/** 粉色 SENSEI ONLY 徽章。 */
@Composable
fun SenseiOnlyBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(SenseiRadiusPill))
            .background(Sensei.PinkWash)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("✦", color = Sensei.PinkDeep, fontSize = 10.sp)
        Text(
            "SENSEI ONLY",
            color = Sensei.PinkDeep,
            fontFamily = SenseiFont.Display,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.3.sp,
        )
    }
}

/** 顶部分区标题：左侧英文小标 + 右侧状态。 */
@Composable
fun SenseiHeader(title: String, trailing: String? = null, trailingColor: Color? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SenseiSectionLabel(title)
        Spacer(Modifier.weight(1f))
        if (trailing != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusDot(trailingColor ?: Sensei.Mint)
                Text(
                    trailing,
                    color = Sensei.InkFaint,
                    fontFamily = SenseiFont.Display,
                    fontSize = 9.sp,
                    letterSpacing = 1.2.sp,
                )
            }
        }
    }
}

/** 圆形学生头像占位：渐变底 + 首字。 */
@Composable
fun StudentAvatar(
    index: Int,
    label: String,
    size: Dp = 46.dp,
    ring: Color? = null,
    bitmap: android.graphics.Bitmap? = null,
) {
    val p = LocalSenseiPalette.current
    val (main, soft) = Sensei.StudentPalettes[index % Sensei.StudentPalettes.size]
    Box(contentAlignment = Alignment.TopCenter) {
        // 光环压在头像上方，BA 每个学生头上都有
        SenseiHalo(
            modifier = Modifier.offset(y = (-6).dp),
            diameter = size * 0.72f,
            color = main,
            strokeWidth = 1.5.dp,
        )
        Box(
        modifier = Modifier
            .size(size + 4.dp)
            .clip(CircleShape)
            .background(ring ?: p.card)
            .padding(2.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(soft, main))),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = label,
                color = Color.White.copy(alpha = LocalSenseiCardAlpha.current),
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.34f).sp,
            )
        }
        }
    }
}

/** 页面底纹：深浅色自动切换的渐变 + 网格线。 */
@Composable
fun SenseiBackground(content: @Composable () -> Unit) {
    val p = LocalSenseiPalette.current
    val brush = Brush.verticalGradient(listOf(p.paperTop, p.paperBottom))
    val gridColor = p.grid
    val gridAlpha = if (p.isDark) 0.22f else 0.35f
    Box(Modifier.fillMaxSize().background(brush)) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val step = 44.dp.toPx()
            var x = 0f
            while (x <= size.width) {
                drawLine(
                    gridColor,
                    start = androidx.compose.ui.geometry.Offset(x, 0f),
                    end = androidx.compose.ui.geometry.Offset(x, size.height),
                    strokeWidth = 1f,
                    alpha = gridAlpha,
                )
                x += step
            }
            var y = 0f
            while (y <= size.height) {
                drawLine(
                    gridColor,
                    start = androidx.compose.ui.geometry.Offset(0f, y),
                    end = androidx.compose.ui.geometry.Offset(size.width, y),
                    strokeWidth = 1f,
                    alpha = gridAlpha,
                )
                y += step
            }
        }
        content()
    }
}

@Composable
fun SenseiScreenTitle(title: String, subtitle: String) {
    Column {
        Text(
            title,
            color = Sensei.Ink,
            fontFamily = SenseiFont.Sans,
            fontSize = 25.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = Sensei.InkSoft, fontFamily = SenseiFont.Sans, fontSize = 12.sp)
    }
}

/** 细分割线。 */
@Composable
fun SenseiDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Sensei.Stroke.copy(alpha = 0.6f)),
    )
}

/** 按当前深浅模式提供色板。所有 Sensei 页面必须包在这一层里。 */
@Composable
fun SenseiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalSenseiPalette provides if (darkTheme) DarkSenseiPalette else LightSenseiPalette,
        content = content,
    )
}

internal val cardGap = 12.dp
internal val pagePadding = 16.dp

// ── 蔚蓝档案标志性视觉元素 ──────────────────────────────

/** 光环形状（BA 头部那个圈）。默认细圆环。 */
@Composable
fun SenseiHalo(
    modifier: Modifier = Modifier,
    diameter: Dp = 28.dp,
    color: Color? = null,
    strokeWidth: Dp = 2.dp,
) {
    val c = color ?: Sensei.Pink
    val density = androidx.compose.ui.platform.LocalDensity.current
    val strokePx = with(density) { strokeWidth.toPx() }
    androidx.compose.foundation.Canvas(modifier.size(diameter)) {
        val r = this.size.minDimension / 2f - strokePx / 2f
        drawCircle(
            color = c.copy(alpha = 0.9f),
            radius = r,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx),
        )
    }
}

/**
 * 带对角切角的卡片外形（真正的斜切，用 Path 画）。
 * 左上与右下各切一刀，是 BA 标签式裁切的典型样子。
 */
@Composable
fun senseiBevelShape(cut: Dp = 14.dp, radius: Dp = 8.dp): androidx.compose.ui.graphics.Shape {
    return androidx.compose.runtime.remember(cut, radius) {
        object : androidx.compose.ui.graphics.Shape {
            override fun createOutline(
                size: androidx.compose.ui.geometry.Size,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                density: androidx.compose.ui.unit.Density,
            ): androidx.compose.ui.graphics.Outline {
                val cutPx = with(density) { cut.toPx() }
                val radiusPx = with(density) { radius.toPx() }
                val c = cutPx.coerceAtMost(minOf(size.width, size.height) / 3f)
                val r = radiusPx.coerceAtMost(minOf(size.width, size.height) / 4f)
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(c, 0f)
                    lineTo(size.width - r, 0f)
                    quadraticBezierTo(size.width, 0f, size.width, r)
                    lineTo(size.width, size.height - c)
                    lineTo(size.width - c, size.height)
                    lineTo(r, size.height)
                    quadraticBezierTo(0f, size.height, 0f, size.height - r)
                    lineTo(0f, c)
                    close()
                }
                return androidx.compose.ui.graphics.Outline.Generic(path)
            }
        }
    }
}

/** 菱形装饰点，用作分隔或强调。 */
@Composable
fun SenseiDiamond(
    modifier: Modifier = Modifier,
    size: Dp = 6.dp,
    color: Color? = null,
) {
    Box(
        modifier
            .size(size)
            .rotate(45f)
            .background(color ?: Sensei.Pink, RoundedCornerShape(1.dp))
    )
}

/** 章节标签：左侧菱形 + 全大写英文，BA 的任务标题样式。 */
@Composable
fun SenseiSectionBadge(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SenseiDiamond(size = 5.dp)
        Text(
            text,
            color = Sensei.InkFaint,
            fontFamily = SenseiFont.Display,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.6.sp,
        )
    }
}

// ── 底部留白 ──────────────────────────────────────────────
/**
 * 页面底部应该留出的空间。
 *
 * 底部栏是 FloatingBottomBar 浮层（MainActivity 里以 AnimatedVisibility 叠在内容上），
 * 不占布局空间，所以每个页面得自己把这块让出来，否则最后一行内容会被盖住。
 *
 * 计算方式与 SettingScreen 保持一致：
 *   系统导航栏高度 + (底栏启用 ? 112dp : 0)
 *
 * 底栏禁用时只让出导航栏，不然会多出一大片空白。
 */
@androidx.compose.runtime.Composable
fun senseiBottomInset(): androidx.compose.ui.unit.Dp {
    val enabled = com.senseisu.ssu.ui.LocalNavBarEnabled.current
    val hidden = enabled?.value == false
    val sys = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    return sys + if (hidden) 0.dp else 112.dp
}

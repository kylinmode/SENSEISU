package com.senseisu.ssu.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.senseisu.ssu.R

/**
 * SSU 字体体系
 *
 * Sans    = 思源黑体子集（中文正文 / 对话框 / 列表）
 * Display = Montserrat（英文标题、版本号、全大写小标 —— 蔚蓝档案那种「MISSION 01」的观感）
 *
 * 两者都是 SIL OFL / Apache 系开源许可，可随 APK 分发。
 */
object SenseiFont {

    /** 中文正文：思源黑体（子集：GB2312 一级字 + 项目全量文案） */
    val Sans = FontFamily(
        Font(R.font.ssu_sans, FontWeight.Normal),
        Font(R.font.ssu_sans_bold, FontWeight.Bold),
    )

    /** 英文/数字：Montserrat 几何无衬线，字距拉宽后即为 BA 标题质感 */
    val Display = FontFamily(
        Font(R.font.ssu_display_medium, FontWeight.Medium),
        Font(R.font.ssu_display, FontWeight.SemiBold),
        Font(R.font.ssu_display_bold, FontWeight.Bold),
    )

    /** 等宽数字：版本号、大小、数字计数对齐用 */
    val Digits = FontFamily(
        Font(R.font.ssu_display_medium, FontWeight.Medium),
        Font(R.font.ssu_display_bold, FontWeight.Bold),
    )
}

/** Material3 全局排版：整体切到 SSU 字体，仍保留上游组件可读性 */
val Typography = androidx.compose.material3.Typography(
    bodyLarge = TextStyle(
        fontFamily = SenseiFont.Sans,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.2.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = SenseiFont.Sans,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.2.sp
    ),
    bodySmall = TextStyle(
        fontFamily = SenseiFont.Sans,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SenseiFont.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.3.sp
    ),
    titleMedium = TextStyle(
        fontFamily = SenseiFont.Sans,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.2.sp
    ),
    titleSmall = TextStyle(
        fontFamily = SenseiFont.Sans,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.2.sp
    ),
    labelLarge = TextStyle(
        fontFamily = SenseiFont.Sans,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = SenseiFont.Sans,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontFamily = SenseiFont.Display,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 1.4.sp
    ),
)

package com.senseisu.ssu.ui.sensei

import androidx.compose.ui.graphics.Color

/**
 * 场景主题。
 *
 * 每个场景是一整套 SenseiPalette，切换时整个界面换气质。
 * 只换颜色，不动布局与字体 —— 这样切换是安全的，不会把哪个组件撑坏。
 */
enum class SenseiScene(
    val id: String,
    val label: String,
    val en: String,
    val palette: SenseiPalette,
) {
    /** 阿拜多斯：荒漠黄沙，废校感 */
    ABYDOS(
        "abydos", "阿拜多斯", "ABYDOS",
        LightSenseiPalette.copy(
            paperTop = Color(0xFFFFF8ED),
            paperBottom = Color(0xFFF7E6C9),
            grid = Color(0xFFE3C89B),
            card = Color(0xF2FFFDF8),
            cardSoft = Color(0xE6FFFBF3),
            stroke = Color(0xFFEBD9BB),
            ink = Color(0xFF3A2E1E),
            inkSoft = Color(0xFF8A7455),
            inkFaint = Color(0xFFB6A183),
            sky = Color(0xFFD99A3C),
            skyDeep = Color(0xFFA8701F),
            skySoft = Color(0xFFF8E2BC),
            pink = Color(0xFFE88A6B),
            pinkDeep = Color(0xFFCC6845),
            pinkWash = Color(0xFFFDEDE4),
            mint = Color(0xFF8FAE5C),
            amber = Color(0xFFE0A93A),
            danger = Color(0xFFD9604A),
            glow = Color(0x2AA9862F),
        )
    ),

    /** 千年科技：冷蓝白金，实验室 */
    MILLENNIUM(
        "millennium", "千年科技", "MILLENNIUM",
        LightSenseiPalette.copy(
            paperTop = Color(0xFFF2F7FF),
            paperBottom = Color(0xFFDCE8FA),
            grid = Color(0xFFB8CFEC),
            card = Color(0xF2FFFFFF),
            cardSoft = Color(0xE6FBFCFF),
            stroke = Color(0xFFC6DBF2),
            ink = Color(0xFF172539),
            inkSoft = Color(0xFF61799A),
            inkFaint = Color(0xFF9AAFC7),
            sky = Color(0xFF3D7BE0),
            skyDeep = Color(0xFF1E56B0),
            skySoft = Color(0xFFB9D4F8),
            pink = Color(0xFF7FA8E8),
            pinkDeep = Color(0xFF4F7FD0),
            pinkWash = Color(0xFFE4EEFC),
            mint = Color(0xFF4FC4C0),
            amber = Color(0xFFE8B84B),
            danger = Color(0xFFE05A70),
            glow = Color(0x2A3F6FA8),
        )
    ),

    /** 格黑娜：暗红黑金，威严 */
    GEHENNA(
        "gehenna", "格黑娜", "GEHENNA",
        LightSenseiPalette.copy(
            paperTop = Color(0xFFFFF5F5),
            paperBottom = Color(0xFFF6DEDE),
            grid = Color(0xFFE6BDBD),
            card = Color(0xF2FFFDFD),
            cardSoft = Color(0xE6FFFAFA),
            stroke = Color(0xFFEBCBCB),
            ink = Color(0xFF33181B),
            inkSoft = Color(0xFF8B6065),
            inkFaint = Color(0xFFB89A9E),
            sky = Color(0xFFC93B4E),
            skyDeep = Color(0xFF96222F),
            skySoft = Color(0xFFF3C6CC),
            pink = Color(0xFFD4576B),
            pinkDeep = Color(0xFFAF3346),
            pinkWash = Color(0xFFFBE2E6),
            mint = Color(0xFF6FA88E),
            amber = Color(0xFFD9A23C),
            danger = Color(0xFFB3261E),
            glow = Color(0x2A9B3A45),
        )
    ),

    /** 崔尼蒂：教堂白与金，典雅 */
    TRINITY(
        "trinity", "崔尼蒂", "TRINITY",
        LightSenseiPalette.copy(
            paperTop = Color(0xFFFFFDF8),
            paperBottom = Color(0xFFF5EEDF),
            grid = Color(0xFFE4D8BF),
            card = Color(0xF2FFFFFF),
            cardSoft = Color(0xE6FFFEFB),
            stroke = Color(0xFFEADFC8),
            ink = Color(0xFF2A2519),
            inkSoft = Color(0xFF7E7360),
            inkFaint = Color(0xFFB0A48C),
            sky = Color(0xFF4F8FBF),
            skyDeep = Color(0xFF2E6A96),
            skySoft = Color(0xFFCFE4F2),
            pink = Color(0xFFD9B05C),
            pinkDeep = Color(0xFFB08A34),
            pinkWash = Color(0xFFFBF1DA),
            mint = Color(0xFF7DB08D),
            amber = Color(0xFFD9A23C),
            danger = Color(0xFFC9503E),
            glow = Color(0x2A8A7840),
        )
    ),
    ;

    companion object {
        fun byId(id: String?): SenseiScene =
            entries.firstOrNull { it.id == id } ?: MILLENNIUM
    }
}

/** 偏好键：当前场景 id */
const val SENSEI_SCENE_KEY = "sensei_scene"

/** 全局场景状态：可被 Compose 观察，改动后界面立刻重组。 */
object SenseiSceneState {
    private val _current = androidx.compose.runtime.mutableStateOf(SenseiScene.MILLENNIUM)

    val current: SenseiScene get() = _current.value

    fun init(id: String?) {
        _current.value = SenseiScene.byId(id)
    }

    fun select(ctx: android.content.Context, scene: SenseiScene) {
        _current.value = scene
        ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(SENSEI_SCENE_KEY, scene.id)
            .apply()
    }
}

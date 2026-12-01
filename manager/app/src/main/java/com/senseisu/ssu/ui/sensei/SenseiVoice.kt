package com.senseisu.ssu.ui.sensei

/**
 * 学生台词库。
 *
 * 用途：把冷冰冰的操作反馈换成学生口吻，让工具有一点人味。
 * 每个场景随机抽一句，同一次会话内尽量不连着重复。
 */
object SenseiVoice {

    /** 场景 → 台词池。台词里的角色名只是标注，不参与显示逻辑。 */
    private val pool: Map<String, List<String>> = mapOf(

        "hide" to listOf(
            "白子：老师，藏好了。",
            "星野：呼…这下看不到了吧。",
            "优香：这种程度的隐藏，算得上严谨了吧？",
            "日奈：已经处理掉了，老师。",
            "阿露：这种小事，交给我们就行。",
        ),

        "show" to listOf(
            "白子：恢复原样了。",
            "星野：诶…真的要露出来吗。",
            "优香：按您说的做了。",
        ),

        "success" to listOf(
            "白子：完成了，老师。",
            "星野：辛苦啦～要不要休息一下？",
            "优香：一切正常。",
            "亚丝娜：交给我就对了。",
            "瞬：做完了哦。",
        ),

        "error" to listOf(
            "白子：……失败了。",
            "星野：唔…好像不太顺利。",
            "优香：这里出错了，老师。",
            "日奈：需要重新确认一下。",
        ),

        "root" to listOf(
            "白子：权限拿到了。",
            "优香：已经授权，请注意使用。",
            "日奈：记住，能力越大责任越大。",
        ),

        "boot" to listOf(
            "白子：早，老师。",
            "星野：今天也来折腾手机吗？",
            "优香：设备状态良好。",
            "阿露：又见面了。",
        ),

        "danger" to listOf(
            "日奈：这个操作有风险，想清楚了吗？",
            "优香：请再确认一次。",
            "白子：……真的要这么做？",
        ),
    )

    private var lastPick: String = ""

    /** 取一句台词；池子为空时返回 null，调用方回退到原文。 */
    fun say(scene: String): String? {
        val list = pool[scene]?.takeIf { it.isNotEmpty() } ?: return null
        if (list.size == 1) return list[0]
        var pick: String
        var guard = 0
        do {
            pick = list.random()
            guard++
        } while (pick == lastPick && guard < 6)
        lastPick = pick
        return pick
    }

    /** 把提示语和台词拼起来：「台词 · 原文」的形式，信息不丢。 */
    fun wrap(scene: String, detail: String): String {
        val line = say(scene) ?: return detail
        return if (detail.isBlank()) line else "$line\n$detail"
    }
}

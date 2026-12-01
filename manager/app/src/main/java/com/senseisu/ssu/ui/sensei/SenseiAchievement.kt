package com.senseisu.ssu.ui.sensei

import android.content.Context
import java.util.Calendar

/**
 * 成就系统。
 *
 * 只是给折腾 root 这件事留一点记录，不涉及任何权限或内核操作。
 * 解锁状态存在 SharedPreferences，卸载即清空。
 */
enum class SenseiAchievement(
    val id: String,
    val title: String,
    val desc: String,
    /** 解锁时的祝贺台词 */
    val toast: String,
) {
    FIRST_LAUNCH(
        "first_launch", "初次见面",
        "第一次打开 SenseiSU",
        "白子：老师，欢迎回来。",
    ),
    FIRST_ROOT(
        "first_root", "老师的第一课",
        "第一次给应用授予 root 权限",
        "优香：这就是授权的样子，记好了。",
    ),
    FIRST_HIDE(
        "first_hide", "隐身术",
        "第一次配置 sus_map 内存映射隐藏",
        "日奈：藏起来的功夫，你学得很快。",
    ),
    MODULE_COLLECTOR(
        "module_collector", "收藏家",
        "同时安装 10 个以上模块",
        "阿露：这么多…你到底装了些什么。",
    ),
    NIGHT_OWL(
        "night_owl", "夜猫子",
        "在凌晨 2 点到 5 点之间使用",
        "星野：这个点还不睡？真是的。",
    ),
    WEEK_STREAK(
        "week_streak", "长生不老",
        "连续 7 天打开管理器",
        "瞬：七天了呢，坚持得不错。",
    ),
    ;

    companion object {
        private const val PREF = "sensei_achievements"
        private const val KEY_PREFIX = "unlocked_"
        private const val KEY_LAST_DAY = "last_day"
        private const val KEY_STREAK = "streak"

        /** 是否已解锁 */
        fun isUnlocked(ctx: Context, a: SenseiAchievement): Boolean =
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getBoolean(KEY_PREFIX + a.id, false)

        /**
         * 尝试解锁；返回本次**新**解锁的成就（用于弹提示）。
         * 已解锁的不会重复返回。
         */
        fun unlock(ctx: Context, vararg list: SenseiAchievement): List<SenseiAchievement> {
            val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val fresh = mutableListOf<SenseiAchievement>()
            val editor = sp.edit()
            list.forEach { a ->
                if (!sp.getBoolean(KEY_PREFIX + a.id, false)) {
                    editor.putBoolean(KEY_PREFIX + a.id, true)
                    fresh += a
                }
            }
            editor.apply()
            return fresh
        }

        /** 每次启动调用：处理「夜猫子」和连续天数 */
        fun onLaunch(ctx: Context): List<SenseiAchievement> {
            val fresh = mutableListOf<SenseiAchievement>()
            fresh += unlock(ctx, FIRST_LAUNCH)

            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (hour in 2..4) {
                fresh += unlock(ctx, NIGHT_OWL)
            }

            // 连续天数：同一天不重复计，断档则归 1
            val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                .format(java.util.Date())
            val last = sp.getString(KEY_LAST_DAY, null)
            var streak = sp.getInt(KEY_STREAK, 0)
            if (last != today) {
                val yesterday = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                    .format(java.util.Date(System.currentTimeMillis() - 86_400_000L))
                streak = if (last == yesterday) streak + 1 else 1
                sp.edit().putString(KEY_LAST_DAY, today).putInt(KEY_STREAK, streak).apply()
                if (streak >= 7) fresh += unlock(ctx, WEEK_STREAK)
            }
            return fresh
        }

        fun unlockedCount(ctx: Context): Int = entries.count { isUnlocked(ctx, it) }
        val total: Int get() = entries.size
    }
}

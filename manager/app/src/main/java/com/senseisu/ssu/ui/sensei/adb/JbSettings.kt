package com.senseisu.ssu.ui.sensei.adb

import android.content.Context
import android.content.SharedPreferences

/** 越狱相关设置，独立 prefs，不和 SSU 主设置混在一起 */
object JbSettings {
    private const val PREF = "ssu_jailbreak"

    const val DROP_PRIVILEGES = "drop_privileges"
    const val WIRELESS_DEBUGGING_SU = "wireless_debugging_su"
    const val TCPIP_PORT = "tcpip_port"
    const val TCPIP_PORT_ENABLED = "tcpip_port_enabled"

    @Volatile
    private var appContext: Context? = null

    fun attach(ctx: Context) {
        appContext = ctx.applicationContext
    }

    fun getPreferences(): SharedPreferences? =
        appContext?.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun getBoolean(key: String, def: Boolean = false): Boolean =
        getPreferences()?.getBoolean(key, def) ?: def

    fun getInt(key: String, def: Int = 0): Int =
        getPreferences()?.getInt(key, def) ?: def
}

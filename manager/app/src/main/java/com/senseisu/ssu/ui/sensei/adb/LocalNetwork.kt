package com.senseisu.ssu.ui.sensei.adb

import android.content.Context
import android.content.SharedPreferences

/** 对应 Stellar 的 compat.LocalNetwork */
object LocalNetwork {
    fun hasAccess(ctx: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 37) return true
        return runCatching {
            ctx.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }.getOrDefault(true)
    }

    fun localAddresses(): List<java.net.InetAddress> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList()
            ?.flatMap { it.inetAddresses?.toList() ?: emptyList() }
            ?.filter { !it.isLoopbackAddress && it is java.net.Inet4Address }
            ?: emptyList()
    }.getOrDefault(emptyList())
}

/** 对应 Stellar 的 util.EnvironmentUtils —— 只需一个「系统 ADB TCP 端口」查询 */
object EnvironmentUtils {
    fun getAdbTcpPort(): Int = runCatching {
        // SystemProperties 是内部 API，走反射拿，拿不到就用默认端口
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java, String::class.java)
        val v = m.invoke(null, "service.adb.tcp.port", "") as? String
        v?.toIntOrNull() ?: 5555
    }.getOrDefault(5555)
}

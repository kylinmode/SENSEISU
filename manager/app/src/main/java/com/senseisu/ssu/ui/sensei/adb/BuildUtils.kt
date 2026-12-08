package com.senseisu.ssu.ui.sensei.adb

/** 对应 Stellar 的 compat.BuildUtils */
object BuildUtils {
    val atLeast29: Boolean get() = android.os.Build.VERSION.SDK_INT >= 29
    val atLeast30: Boolean get() = android.os.Build.VERSION.SDK_INT >= 30
    val atLeast31: Boolean get() = android.os.Build.VERSION.SDK_INT >= 31
    val atLeast34: Boolean get() = android.os.Build.VERSION.SDK_INT >= 34
}

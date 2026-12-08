package com.senseisu.ssu.ui.sensei.adb

import android.content.Context
import android.content.SharedPreferences

@Volatile
private var ssuCtx: Context? = null

val application: Context
    get() = requireNotNull(ssuCtx) { "attachApplication() 未被调用" }

fun attachApplication(ctx: Context) {
    ssuCtx = ctx.applicationContext
    JbSettings.attach(ctx)
}

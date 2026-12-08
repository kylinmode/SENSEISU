package com.senseisu.ssu.ui.sensei.adb

import com.senseisu.ssu.ui.sensei.adb.application
import java.io.File

object Chid {

    private val chidFile = File(application.applicationInfo.nativeLibraryDir, "libchid.so")

    val path: String = chidFile.absolutePath
}

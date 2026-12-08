package com.senseisu.ssu.ui.sensei.adb

import com.senseisu.ssu.ui.sensei.adb.application
import java.io.File

object Starter {

    private val starterFile = File(application.applicationInfo.nativeLibraryDir, "libstellar.so")

    val userCommand: String = starterFile.absolutePath

    val adbCommand = "adb shell $userCommand"

    val internalCommand: String
        get() {
            val baseCommand = "$userCommand --apk=${application.applicationInfo.sourceDir}"
            // 越狱场景必须降权：载荷要的是 shell 域（uid 2000），
            // 以 root 起服务反而拿不到 /dev/uhid、tracing 这些只对 shell 开放的入口，
            // 而且 root 身份的进程本身更容易被检测。
            val dropPrivileges = JbSettings.getPreferences()!!
                .getBoolean(JbSettings.DROP_PRIVILEGES, true)
            return if (dropPrivileges) {
                "${Chid.path} 2000 $baseCommand"
            } else {
                baseCommand
            }
        }

    val wirelessDebuggingCommand: String
        get() {
            if (!JbSettings.getPreferences()!!.getBoolean(JbSettings.WIRELESS_DEBUGGING_SU, false)) {
                return internalCommand
            }
            val quotedCommand = internalCommand.replace("'", "'\\\"'\\\"'")
            return "su -c '$quotedCommand' || $internalCommand"
        }
}

package com.senseisu.ssu.ui.sensei.adb

/**
 * Conscrypt.exportKeyingMaterial 的反射封装。
 * ADB 配对要用 TLS 导出密钥材料，但那是 AOSP 内部类，编译期引用不了。
 */
object ConscryptCompat {
    fun exportKeyingMaterial(
        socket: javax.net.ssl.SSLSocket,
        label: String,
        context: ByteArray?,
        length: Int,
    ): ByteArray? = runCatching {
        val cls = Class.forName("com.android.org.conscrypt.Conscrypt")
        val m = cls.getMethod(
            "exportKeyingMaterial",
            javax.net.ssl.SSLSocket::class.java,
            String::class.java,
            ByteArray::class.java,
            Int::class.javaPrimitiveType,
        )
        m.invoke(null, socket, label, context, length) as? ByteArray
    }.getOrNull()

    fun available(): Boolean = runCatching {
        Class.forName("com.android.org.conscrypt.Conscrypt")
        true
    }.getOrDefault(false)
}

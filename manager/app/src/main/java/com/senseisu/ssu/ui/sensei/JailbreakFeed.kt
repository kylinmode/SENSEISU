package com.senseisu.ssu.ui.sensei

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 越狱载荷在线源。
 *
 * 内置配置档只覆盖欧加真（143 个 build），三星、小米等机型的内核布局完全不同，
 * 全塞进 APK 会涨到 100 MB 以上。所以这里做成按需拉取：
 *
 *   1. 拉「目标清单」（十几 KB），看当前设备在不在支持列表
 *   2. 命中才下载对应 payload（100 KB ~ 5 MB）
 *
 * 清单格式对齐 Root My Galaxy 的 targets-v3.json，这样上游更新了机型，SSU 不用发版就能跟上。
 */
object JailbreakFeed {

    /** 三星 / 高通系载荷清单（Root My Galaxy 维护） */
    const val SAMSUNG_TARGETS_URL =
        "https://raw.githubusercontent.com/BuSung-dev/Root-My-Galaxy-Payloads/main/support/targets-v3.json"

    data class Payload(
        val id: String,
        val name: String,
        val models: List<String>,
        val kernelVersions: List<String>,
        val exploitUrl: String,
        val exploitSize: Long,
        val ksudUrl: String?,
        val ksudSize: Long,
    )

    data class Feed(
        val payloads: List<Payload>,
        val fetchedAt: Long,
    )

    /**
     * 拉清单。失败返回 null，调用方据此退化成「只有内置配置档可用」。
     * 这个请求体积很小（~12 KB），可以每次进页面都刷新。
     */
    fun fetchSamsungTargets(timeoutMs: Int = 12_000): Feed? = runCatching {
        val conn = (URL(SAMSUNG_TARGETS_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "SenseiSU-Jailbreak")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            parseSamsungTargets(text)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    fun parseSamsungTargets(text: String): Feed? = runCatching {
        val root = JSONObject(text)
        val arr = root.optJSONArray("payloads") ?: return null
        val list = mutableListOf<Payload>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val models = mutableListOf<String>()
            o.optJSONArray("models")?.let { a ->
                for (j in 0 until a.length()) models += a.optString(j)
            }
            val kernels = mutableListOf<String>()
            o.optJSONArray("kernelVersions")?.let { a ->
                for (j in 0 until a.length()) kernels += a.optString(j)
            }
            val ex = o.optJSONObject("exploit")
            val ks = o.optJSONObject("kernelsu")
            val url = ex?.optString("url").orEmpty()
            if (url.isBlank()) continue
            list += Payload(
                id = o.optString("payloadId"),
                name = o.optString("displayName"),
                models = models,
                kernelVersions = kernels,
                exploitUrl = url,
                exploitSize = ex?.optLong("size") ?: 0L,
                ksudUrl = ks?.optString("url")?.takeIf { it.isNotBlank() },
                ksudSize = ks?.optLong("size") ?: 0L,
            )
        }
        Feed(list, System.currentTimeMillis())
    }.getOrNull()

    /**
     * 按内核版本匹配。
     *
     * 清单里存的是三段式版本（如 `6.1.145`），设备上是
     * `6.1.145-android14-11-...`，所以取前三位做前缀匹配。
     * 型号（SM-S928U 之类）作为二次校验，避免同内核不同机型的错配。
     */
    fun match(feed: Feed, kernelRelease: String, model: String?): Payload? {
        val short = kernelRelease.split("-").firstOrNull().orEmpty()
        if (short.isBlank()) return null
        val byKernel = feed.payloads.filter { p -> p.kernelVersions.any { it == short || short.startsWith(it) } }
        if (byKernel.isEmpty()) return null
        if (model.isNullOrBlank()) return byKernel.first()
        return byKernel.firstOrNull { p -> p.models.any { it.equals(model, ignoreCase = true) } }
            ?: byKernel.firstOrNull()
    }

    /**
     * 下载载荷。
     *
     * @return 落盘的文件；失败为 null。带进度回调，页面可以显示百分比。
     */
    fun download(url: String, dest: java.io.File, onProgress: ((Long, Long) -> Unit)? = null): java.io.File? =
        runCatching {
            dest.parentFile?.mkdirs()
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "SenseiSU-Jailbreak")
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            // 每 256 KB 报一次，避免刷屏
                            if (onProgress != null && done - lastReport >= 256 * 1024) {
                                lastReport = done
                                onProgress(done, total)
                            }
                        }
                        onProgress?.invoke(done, total)
                    }
                }
                if (total > 0 && dest.length() != total) return null
                dest
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

    /** 读设备型号，如 SM-S928U1 */
    fun deviceModel(): String = runCatching {
        android.os.Build.MODEL.orEmpty()
    }.getOrDefault("")
}

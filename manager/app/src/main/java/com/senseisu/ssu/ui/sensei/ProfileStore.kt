package com.senseisu.ssu.ui.sensei

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * 用户导入的配置档仓库。
 *
 * 内置配置档放在 assets 里（只读），但标定工具是在 PC 上跑的——
 * 用户拿到生成的 conf 之后得能塞进来。所以这里做一层「私有目录优先」：
 *
 *   查找顺序：filesDir/jb-profiles/  →  assets/jailbreak/
 *
 * 这样用户自己标的档不会覆盖内置的，也不影响升级。
 */
object ProfileStore {

    private const val DIR = "jb-profiles"

    fun dir(ctx: Context): File = File(ctx.filesDir, DIR).apply { mkdirs() }

    /** 已导入的配置档文件名 */
    fun list(ctx: Context): List<String> =
        runCatching {
            dir(ctx).listFiles()?.filter { it.isFile }?.map { it.name }?.sorted() ?: emptyList()
        }.getOrDefault(emptyList())

    /**
     * 从外部 URI 导入。
     *
     * 只接受 .conf 和 .json 两种（98260 用 conf，99491 用 json）。
     * 文件名保持原样——查找时是按名字精确匹配的，改名就找不到了。
     */
    fun import(ctx: Context, uri: Uri): String? = runCatching {
        val name = queryName(ctx, uri) ?: return null
        if (!name.endsWith(".conf") && !name.endsWith(".json")) return null
        // 防路径穿越
        if (name.contains('/') || name.contains("..")) return null
        val dest = File(dir(ctx), name)
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        if (dest.length() == 0L) {
            dest.delete()
            return null
        }
        name
    }.getOrNull()

    /** 删掉某个导入的档 */
    fun remove(ctx: Context, name: String): Boolean =
        runCatching { File(dir(ctx), name).delete() }.getOrDefault(false)

    private fun queryName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        } ?: uri.lastPathSegment
    }.getOrNull()

    /**
     * 解析 98260 的 conf：先找私有目录，再退回 assets。
     * 返回可供 tool 直接使用的真实路径（私有目录）或需要先释放的 asset 名。
     */
    fun resolveTimerConf(ctx: Context, release: String): Pair<File?, String?> {
        val name = "$release.conf"
        val local = File(dir(ctx), name)
        if (local.isFile) return local to null
        val inAssets = runCatching {
            ctx.assets.list("jailbreak/cve98260/conf")?.contains(name) == true
        }.getOrDefault(false)
        return null to if (inAssets) name else null
    }
}

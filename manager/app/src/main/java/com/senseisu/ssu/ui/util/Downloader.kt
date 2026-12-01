package com.senseisu.ssu.ui.util

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.senseisu.ssu.ksuApp
import com.senseisu.ssu.ui.util.module.LatestVersionInfo

/**
 * @author weishu
 * @date 2023/6/22.
 */
@SuppressLint("Range")
fun download(
    context: Context,
    url: String,
    fileName: String,
    description: String,
    onDownloaded: (Uri) -> Unit = {},
    onDownloading: () -> Unit = {}
) {
    val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    val query = DownloadManager.Query()
    query.setFilterByStatus(DownloadManager.STATUS_RUNNING or DownloadManager.STATUS_PAUSED or DownloadManager.STATUS_PENDING)
    downloadManager.query(query).use { cursor ->
        while (cursor.moveToNext()) {
            val uri = cursor.getString(cursor.getColumnIndex(DownloadManager.COLUMN_URI))
            val localUri = cursor.getString(cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI))
            val status = cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_STATUS))
            val columnTitle = cursor.getString(cursor.getColumnIndex(DownloadManager.COLUMN_TITLE))
            if (url == uri || fileName == columnTitle) {
                if (status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING) {
                    onDownloading()
                    return
                } else if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    onDownloaded(localUri.toUri())
                    return
                }
            }
        }
    }

    val request = DownloadManager.Request(url.toUri())
        .setDestinationInExternalPublicDir(
            Environment.DIRECTORY_DOWNLOADS,
            fileName
        )
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setMimeType("application/vnd.android.package-archive")
        .setTitle(fileName)
        .setDescription(description)

    downloadManager.enqueue(request)
}

fun checkNewVersion(preferSpoofed: Boolean? = null): LatestVersionInfo {
    // Next version updates
    val url = "https://api.github.com/repos/kylinmode/SENSEISU/releases/latest"
    // default null value if failed
    val defaultValue = LatestVersionInfo()
    runCatching {
        ksuApp.okhttpClient.newCall(okhttp3.Request.Builder().url(url).build()).execute()
            .use { response ->
                if (!response.isSuccessful) {
                    return defaultValue
                }
                val body = response.body?.string() ?: return defaultValue
                val json = org.json.JSONObject(body)
                val changelog = json.optString("body")
                val versionTag = json.optString("tag_name", "")

                val assets = json.getJSONArray("assets")

                val mainApk = mutableListOf<Triple<String, String, String>>()
                val spoofedApk = mutableListOf<Triple<String, String, String>>()
                
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.getString("name")
                    val isApk = name.endsWith(".apk")
                    if (!isApk) continue

                    // 支持 SenseiSU_V1.0.1_10001-release.apk 与 SenseiSU-V1.0.1.apk 两种命名
                    val regex = Regex("[vV](\\d+\\.\\d+\\.\\d+)(?:_(\\d+))?")
                    val matchResult = regex.find(name) ?: continue
                    val versionName = matchResult.groupValues[1]
                    val versionCode = matchResult.groupValues[2].ifBlank {
                        versionName.replace(".", "").padEnd(5, '0')
                    }
                    val downloadUrl = asset.getString("browser_download_url")
                    
                    val isSpoofed = name.contains("spoofed", ignoreCase = true)
                    val apkInfo = Triple(versionName, versionCode, downloadUrl)
                    
                    if (isSpoofed) {
                        spoofedApk.add(apkInfo)
                    } else {
                        mainApk.add(apkInfo)
                    }
                }
                
                val selectedApk = when (preferSpoofed) {
                    true -> spoofedApk.firstOrNull() ?: mainApk.firstOrNull()
                    false -> mainApk.firstOrNull() ?: spoofedApk.firstOrNull()
                    null -> mainApk.firstOrNull() ?: spoofedApk.firstOrNull() // Default to main
                }
                
                if (selectedApk != null) {
                    val versionCode = selectedApk.second.toInt()
                    val downloadUrl = selectedApk.third
                    return LatestVersionInfo(
                        versionCode,
                        downloadUrl,
                        changelog,
                        versionTag
                    )
                }
            }
    }
    return defaultValue
}

@Composable
fun DownloadListener(context: Context, onDownloaded: (Uri) -> Unit) {
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            @SuppressLint("Range")
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == DownloadManager.ACTION_DOWNLOAD_COMPLETE) {
                    val id = intent.getLongExtra(
                        DownloadManager.EXTRA_DOWNLOAD_ID, -1
                    )
                    val query = DownloadManager.Query().setFilterById(id)
                    val downloadManager =
                        context?.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val cursor = downloadManager.query(query)
                    if (cursor.moveToFirst()) {
                        val status = cursor.getInt(
                            cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        )
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            // 必须用 getUriForDownloadedFile 拿 content://，
                            // COLUMN_LOCAL_URI 是 file://，Android 7+ 拉起安装器会直接崩
                            val uri = downloadManager.getUriForDownloadedFile(id)
                                ?: cursor.getString(cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI))?.toUri()
                            if (uri != null) onDownloaded(uri)
                        }
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
        onDispose {
            context.unregisterReceiver(receiver)
        }
    }
}

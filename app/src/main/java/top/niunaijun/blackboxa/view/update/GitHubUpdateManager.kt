package top.niunaijun.blackboxa.view.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import top.niunaijun.blackboxa.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Checks GitHub Releases API, picks the optimal ABI APK asset, downloads with live progress
 * (supporting optional domestic GitHub proxy mirror + direct fallback), and launches Android installer.
 */
object GitHubUpdateManager {

    data class ReleaseAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long
    )

    data class ReleaseInfo(
        val tagName: String,
        val title: String,
        val body: String,
        val publishedAt: String,
        val htmlUrl: String,
        val bestApk: ReleaseAsset?,
        val hasUpdate: Boolean
    )

    sealed class CheckResult {
        data class Success(val info: ReleaseInfo) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    interface DownloadCallback {
        fun onProgress(downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long)
        fun onSuccess(apkFile: File)
        fun onError(message: String)
        fun onCancelled()
    }

    fun getCurrentVersionName(): String = BuildConfig.VERSION_NAME

    fun checkLatestRelease(context: Context): CheckResult {
        val repo = UpdateConfigStore.getGitHubRepo(context)
        if (!UpdateConfigStore.isRepoConfigured(context)) {
            return CheckResult.Error("尚未配置 GitHub 仓库地址（请在下方设置您的 用户名/仓库名）")
        }

        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 12000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "VirtualLocationUpdater/${BuildConfig.VERSION_NAME}")
            }

            val code = conn.responseCode
            if (code == 404) {
                return CheckResult.Error("仓库 $repo 尚未发布任何 Release（404）")
            }
            if (code == 403) {
                return CheckResult.Error("GitHub API 访问频率受限（403），请稍后再试")
            }
            if (code !in 200..299) {
                return CheckResult.Error("检查更新失败，服务器返回状态码：$code")
            }

            val rawJson = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(rawJson)

            val tagName = json.optString("tag_name", "").trim()
            val title = json.optString("name", tagName).trim().ifEmpty { tagName }
            val body = json.optString("body", "").trim()
            val publishedAt = json.optString("published_at", "")
            val htmlUrl = json.optString("html_url", "https://github.com/$repo/releases")

            val assetsArray = json.optJSONArray("assets")
            val apkAssets = mutableListOf<ReleaseAsset>()
            if (assetsArray != null) {
                for (i in 0 until assetsArray.length()) {
                    val item = assetsArray.getJSONObject(i)
                    val name = item.optString("name", "")
                    val url = item.optString("browser_download_url", "")
                    val size = item.optLong("size", -1L)
                    if (name.endsWith(".apk", ignoreCase = true) && url.isNotEmpty()) {
                        apkAssets.add(ReleaseAsset(name, url, size))
                    }
                }
            }

            val bestApk = selectBestApkAsset(apkAssets, Build.SUPPORTED_ABIS ?: emptyArray())
            val hasUpdate = VersionComparator.isNewer(tagName, getCurrentVersionName())

            return CheckResult.Success(
                ReleaseInfo(
                    tagName = tagName,
                    title = title,
                    body = body,
                    publishedAt = publishedAt,
                    htmlUrl = htmlUrl,
                    bestApk = bestApk,
                    hasUpdate = hasUpdate
                )
            )
        } catch (e: Exception) {
            return CheckResult.Error("网络请求失败：${e.localizedMessage ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Picks the best matching APK for the device ABI:
     * arm64-v8a device -> arm64 APK -> universal APK -> generic APK.
     */
    fun selectBestApkAsset(assets: List<ReleaseAsset>, supportedAbis: Array<String>): ReleaseAsset? {
        if (assets.isEmpty()) return null
        val prefersArm64 = supportedAbis.any { it.equals("arm64-v8a", ignoreCase = true) }
        val prefersArmV7 = !prefersArm64 && supportedAbis.any { it.equals("armeabi-v7a", ignoreCase = true) }

        // Prefer release over debug if both exist for the same ABI
        val sorted = assets.sortedBy { if (it.name.contains("debug", ignoreCase = true)) 1 else 0 }

        if (prefersArm64) {
            sorted.firstOrNull {
                it.name.contains("arm64", ignoreCase = true) || it.name.contains("v8a", ignoreCase = true)
            }?.let { return it }
        } else if (prefersArmV7) {
            sorted.firstOrNull {
                it.name.contains("armeabi", ignoreCase = true) || it.name.contains("v7a", ignoreCase = true)
            }?.let { return it }
        }

        sorted.firstOrNull { it.name.contains("universal", ignoreCase = true) }?.let { return it }
        return sorted.firstOrNull()
    }

    fun getDownloadedApkFile(context: Context, asset: ReleaseAsset): File {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "updates")
        if (!dir.exists()) dir.mkdirs()
        val safeName = asset.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(dir, safeName)
    }

    fun isApkAlreadyDownloaded(context: Context, asset: ReleaseAsset): Boolean {
        val file = getDownloadedApkFile(context, asset)
        return file.exists() && file.length() > 0 && (asset.sizeBytes <= 0 || file.length() == asset.sizeBytes)
    }

    fun downloadApk(
        context: Context,
        asset: ReleaseAsset,
        cancelFlag: AtomicBoolean,
        callback: DownloadCallback
    ) {
        val targetFile = getDownloadedApkFile(context, asset)
        if (isApkAlreadyDownloaded(context, asset)) {
            callback.onProgress(targetFile.length(), targetFile.length(), 0L)
            callback.onSuccess(targetFile)
            return
        }

        val urlsToTry = mutableListOf<String>()
        if (UpdateConfigStore.isMirrorEnabled(context)) {
            val prefix = UpdateConfigStore.getMirrorPrefix(context)
            urlsToTry.add(prefix + asset.downloadUrl)
        }
        urlsToTry.add(asset.downloadUrl)

        var lastError = "下载失败"
        for (urlStr in urlsToTry) {
            if (cancelFlag.get()) {
                callback.onCancelled()
                return
            }
            val result = downloadSingleAttempt(urlStr, targetFile, asset.sizeBytes, cancelFlag, callback)
            when (result) {
                DownloadAttemptResult.SUCCESS -> {
                    callback.onSuccess(targetFile)
                    return
                }
                DownloadAttemptResult.CANCELLED -> {
                    callback.onCancelled()
                    return
                }
                is DownloadAttemptResult.FAILED -> {
                    lastError = result.reason
                }
            }
        }
        callback.onError(lastError)
    }

    private sealed class DownloadAttemptResult {
        object SUCCESS : DownloadAttemptResult()
        object CANCELLED : DownloadAttemptResult()
        data class FAILED(val reason: String) : DownloadAttemptResult()
    }

    private fun downloadSingleAttempt(
        urlStr: String,
        targetFile: File,
        expectedSize: Long,
        cancelFlag: AtomicBoolean,
        callback: DownloadCallback
    ): DownloadAttemptResult {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
        if (tempFile.exists()) tempFile.delete()

        var conn: HttpURLConnection? = null
        try {
            conn = openFollowingRedirects(urlStr)
            val code = conn.responseCode
            if (code !in 200..299) {
                return DownloadAttemptResult.FAILED("下载接口返回异常状态码：$code")
            }
            val totalBytes = conn.contentLengthLong.let { if (it > 0) it else expectedSize }
            val buffer = ByteArray(16 * 1024)
            var downloaded = 0L
            var lastNotifyTime = System.currentTimeMillis()
            var lastNotifyBytes = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        if (cancelFlag.get()) {
                            tempFile.delete()
                            return DownloadAttemptResult.CANCELLED
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        val elapsed = now - lastNotifyTime
                        if (elapsed >= 250) {
                            val speed = ((downloaded - lastNotifyBytes) * 1000L) / elapsed.coerceAtLeast(1L)
                            callback.onProgress(downloaded, totalBytes, speed)
                            lastNotifyTime = now
                            lastNotifyBytes = downloaded
                        }
                    }
                    output.flush()
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            callback.onProgress(downloaded, if (totalBytes > 0) totalBytes else downloaded, 0L)
            return DownloadAttemptResult.SUCCESS
        } catch (e: Exception) {
            tempFile.delete()
            return DownloadAttemptResult.FAILED(e.localizedMessage ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    private fun openFollowingRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", "VirtualLocationUpdater/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                || code == HttpURLConnection.HTTP_MOVED_TEMP
                || code == HttpURLConnection.HTTP_SEE_OTHER
                || code == 307
                || code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrEmpty()) break
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
            } else {
                return conn
            }
        }
        throw IllegalStateException("下载重定向次数过多")
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun installApk(context: Context, apkFile: File) {
        val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.update.fileprovider",
                apkFile
            )
        } else {
            Uri.fromFile(apkFile)
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "未知大小"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.US, "%.2f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
            else -> "$bytes B"
        }
    }
}

package com.jmgo.jellylite.core.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * APK 下载器，写入缓存 updates/ 目录并执行大小与 SHA-256 校验（DESIGN §7）。
 */
class ApkDownloader(
    private val context: Context,
    private val client: OkHttpClient = UpdateHttp.client
) {

    suspend fun download(
        url: String,
        expected: ApkEntry,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // 剥离任何路径分隔符，防止远端 update.json 路径穿越
        val safeFileName = File(expected.file).name
            .takeIf { it.isNotBlank() && it != "." && it != ".." }
            ?: throw IOException("非法安装包文件名")

        val targetFile = File(dir, safeFileName)
        val partFile = File(dir, "$safeFileName.part")

        // 若本地已有通过大小与 SHA-256 校验的同名包（例如首次授权未知来源后重装），直接复用避免重下
        if (isVerifiedApk(targetFile, expected)) {
            dir.listFiles()?.forEach { old ->
                if (old.isFile && old != targetFile) old.delete()
            }
            val size = targetFile.length()
            onProgress(size, size)
            return@withContext targetFile
        }

        // 清理旧缓存文件
        dir.listFiles()?.forEach { old ->
            if (old.isFile) old.delete()
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UpdateConfig.userAgent)
            .build()

        val call = client.newCall(request)
        val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }

        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("下载失败：HTTP ${resp.code}")
                }
                val body = resp.body
                val contentLength = body.contentLength()
                val totalBytes = if (contentLength > 0L) contentLength else expected.size

                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)

                try {
                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                downloaded += read
                                onProgress(downloaded, totalBytes)
                            }
                        }
                    }
                } catch (t: Throwable) {
                    partFile.delete()
                    throw t
                }

                if (expected.size > 0L && downloaded != expected.size) {
                    partFile.delete()
                    throw IOException("校验失败：文件大小不匹配 ($downloaded != ${expected.size})")
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha.equals(expected.sha256, ignoreCase = true)) {
                    partFile.delete()
                    throw IOException("校验失败：SHA-256 不一致")
                }

                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!partFile.renameTo(targetFile)) {
                    partFile.delete()
                    throw IOException("校验通过但重命名安装包失败")
                }
                targetFile
            }
        } finally {
            cancelHandle.dispose()
        }
    }

    private fun isVerifiedApk(file: File, expected: ApkEntry): Boolean {
        if (!file.isFile || expected.sha256.isBlank()) return false
        if (expected.size > 0L && file.length() != expected.size) return false
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { fis ->
                while (true) {
                    val n = fis.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            sha.equals(expected.sha256, ignoreCase = true)
        }.getOrDefault(false)
    }
}

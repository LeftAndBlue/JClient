package com.jmgo.jellylite.core.update

import android.os.Build
import com.jmgo.jellylite.BuildConfig
import com.jmgo.jellylite.core.network.JsonProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 基于 GitHub 发行版与 update.json 清单的版本检查器。
 */
class UpdateChecker(
    private val prefs: UpdatePreferences,
    private val json: Json = JsonProvider.json,
    private val client: OkHttpClient = UpdateHttp.client
) {

    suspend fun check(manual: Boolean): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val releaseReq = Request.Builder()
                .url(UpdateConfig.apiLatestUrl)
                .header("User-Agent", UpdateConfig.userAgent)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .build()

            val releaseBody = client.newCall(releaseReq).execute().use { resp ->
                if (resp.code == 404) {
                    return@withContext UpdateCheckResult.Failed("仓库未公开或尚无发行版")
                }
                if (resp.code == 403) {
                    return@withContext UpdateCheckResult.Failed("检查失败：请求受限 (HTTP 403)，请稍后重试")
                }
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Failed("检查失败：HTTP ${resp.code}")
                }
                resp.body.string()
            }

            val release = json.decodeFromString<GitHubReleaseDto>(releaseBody)
            val assets = release.assets.orEmpty()
            val manifestUrl = assets
                .firstOrNull { it.name == UpdateConfig.MANIFEST_ASSET }
                ?.browserDownloadUrl
                ?.takeIf { it.isNotBlank() }
                ?: return@withContext UpdateCheckResult.Failed("发行版缺少 ${UpdateConfig.MANIFEST_ASSET}")

            val manifestReq = Request.Builder()
                .url(manifestUrl)
                .header("User-Agent", UpdateConfig.userAgent)
                .header("Accept", "application/json")
                .build()

            val manifestBody = client.newCall(manifestReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Failed("拉取清单失败：HTTP ${resp.code}")
                }
                resp.body.string()
            }

            val manifest = json.decodeFromString<UpdateManifest>(manifestBody)
            if (manifest.versionCode <= BuildConfig.VERSION_CODE) {
                return@withContext UpdateCheckResult.UpToDate
            }
            if (!manual && manifest.versionCode == prefs.ignoredVersionCode) {
                return@withContext UpdateCheckResult.UpToDate
            }

            val abi = AbiSelector.select(Build.SUPPORTED_ABIS, manifest.apks.keys)
                ?: return@withContext UpdateCheckResult.Failed("未找到匹配当前设备架构的安装包")

            val apk = manifest.apks[abi]
                ?: return@withContext UpdateCheckResult.Failed("清单缺少架构 $abi 信息")

            val apkUrl = assets
                .firstOrNull { it.name == apk.file }
                ?.browserDownloadUrl
                ?.takeIf { it.isNotBlank() }
                ?: return@withContext UpdateCheckResult.Failed("发行版缺少安装包 ${apk.file}")

            UpdateCheckResult.Available(
                manifest = manifest,
                abi = abi,
                apk = apk,
                apkUrl = apkUrl
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            UpdateCheckResult.Failed(t.message ?: t::class.java.simpleName)
        }
    }
}

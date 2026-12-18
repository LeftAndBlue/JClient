package com.jmgo.jellylite.core.update

import com.jmgo.jellylite.core.network.JsonProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UpdateManifestParseTest {

    @Test
    fun parsesUpdateJsonManifest() {
        val raw = """
            {
              "versionCode": 10001,
              "versionName": "1.0.1",
              "tag": "v1.0.1",
              "changelog": "修复杜比视界切换问题\n优化播放缓存",
              "apks": {
                "armeabi-v7a": {
                  "file": "JellyLiteTV-v1.0.1-armeabi-v7a.apk",
                  "sha256": "abc123def456",
                  "size": 12859907
                },
                "arm64-v8a": {
                  "file": "JellyLiteTV-v1.0.1-arm64-v8a.apk",
                  "sha256": "fedcba654321",
                  "size": 13324685
                }
              }
            }
        """.trimIndent()

        val manifest = JsonProvider.json.decodeFromString<UpdateManifest>(raw)
        assertEquals(10001, manifest.versionCode)
        assertEquals("1.0.1", manifest.versionName)
        assertEquals("v1.0.1", manifest.tag)
        assertEquals(2, manifest.apks.size)
        val v7a = manifest.apks["armeabi-v7a"]
        assertNotNull(v7a)
        assertEquals("JellyLiteTV-v1.0.1-armeabi-v7a.apk", v7a?.file)
        assertEquals("abc123def456", v7a?.sha256)
        assertEquals(12859907L, v7a?.size)
    }

    @Test
    fun parsesGitHubLatestReleaseWithExtraFields() {
        val raw = """
            {
              "id": 998877,
              "html_url": "https://github.com/LeftAndBlue/JClient/releases/tag/v1.0.1",
              "tag_name": "v1.0.1",
              "target_commitish": "main",
              "draft": false,
              "prerelease": false,
              "name": "JellyLite TV v1.0.1",
              "body": "发布说明内容",
              "assets": [
                {
                  "id": 1001,
                  "name": "update.json",
                  "content_type": "application/json",
                  "size": 512,
                  "browser_download_url": "https://github.com/LeftAndBlue/JClient/releases/download/v1.0.1/update.json"
                },
                {
                  "id": 1002,
                  "name": "JellyLiteTV-v1.0.1-armeabi-v7a.apk",
                  "content_type": "application/vnd.android.package-archive",
                  "size": 14167637,
                  "browser_download_url": "https://github.com/LeftAndBlue/JClient/releases/download/v1.0.1/JellyLiteTV-v1.0.1-armeabi-v7a.apk"
                }
              ]
            }
        """.trimIndent()

        val release = JsonProvider.json.decodeFromString<GitHubReleaseDto>(raw)
        assertEquals("v1.0.1", release.tagName)
        assertEquals("JellyLite TV v1.0.1", release.name)
        assertEquals(2, release.assets?.size)
        assertEquals(
            "https://github.com/LeftAndBlue/JClient/releases/download/v1.0.1/update.json",
            release.assets?.firstOrNull { it.name == "update.json" }?.browserDownloadUrl
        )
    }

    @Test
    fun buildsGitHubLatestReleaseUrl() {
        assertEquals(
            "https://api.github.com/repos/LeftAndBlue/JClient/releases/latest",
            UpdateConfig.apiLatestUrl
        )
    }
}

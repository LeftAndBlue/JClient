package com.jmgo.jellylite.core.update

import kotlinx.serialization.Serializable

/**
 * 由 CI 随 APK 一并上传至 Gitee 发行版的版本清单（DESIGN §7）。
 */
@Serializable
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val tag: String,
    val changelog: String? = null,
    val apks: Map<String, ApkEntry>
)

@Serializable
data class ApkEntry(
    val file: String,
    val sha256: String,
    val size: Long
)

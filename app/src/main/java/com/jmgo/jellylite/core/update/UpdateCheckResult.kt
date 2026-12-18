package com.jmgo.jellylite.core.update

/**
 * 版本检查结果（DESIGN §7）。
 */
sealed class UpdateCheckResult {
    data object UpToDate : UpdateCheckResult()

    data class Available(
        val manifest: UpdateManifest,
        val abi: String,
        val apk: ApkEntry,
        val apkUrl: String
    ) : UpdateCheckResult()

    data class Failed(val reason: String) : UpdateCheckResult()
}

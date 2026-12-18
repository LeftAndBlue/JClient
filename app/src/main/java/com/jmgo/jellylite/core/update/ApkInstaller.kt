package com.jmgo.jellylite.core.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * APK 安装器，封装未知来源授权引导与 FileProvider 调起系统安装（DESIGN §7）。
 * 兼容坚果 Bonfire OS 等裁剪了原生未知来源设置页的定制 TV 系统。
 */
class ApkInstaller(private val context: Context) {

    private val appContext: Context = context.applicationContext

    fun canInstall(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    /**
     * 尝试打开系统「安装未知应用」授权页；若定制 TV 系统已裁剪该页面则返回 false。
     */
    fun openUnknownSourcesSettings(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}")
        )
        return try {
            activity.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * 通过 FileProvider 调起系统安装器；返回是否成功拉起安装界面。
     */
    fun install(activity: Activity, file: File): Boolean {
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file
        )
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MIME_APK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            activity.startActivity(viewIntent)
            true
        } catch (_: ActivityNotFoundException) {
            tryInstallPackageFallback(activity, uri)
        } catch (_: SecurityException) {
            tryInstallPackageFallback(activity, uri)
        }
    }

    @Suppress("DEPRECATION")
    private fun tryInstallPackageFallback(activity: Activity, uri: Uri): Boolean {
        val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }
        return try {
            activity.startActivity(installIntent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val MIME_APK = "application/vnd.android.package-archive"
    }
}

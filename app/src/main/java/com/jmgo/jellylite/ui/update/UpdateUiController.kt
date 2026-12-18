package com.jmgo.jellylite.ui.update

import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.update.ApkDownloader
import com.jmgo.jellylite.core.update.ApkInstaller
import com.jmgo.jellylite.core.update.UpdateCheckResult
import com.jmgo.jellylite.core.update.UpdateChecker
import com.jmgo.jellylite.core.update.UpdatePreferences
import com.jmgo.jellylite.databinding.DialogUpdateProgressBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 内置更新 UI 控制器（DESIGN §7）。
 * 负责静默/手动检查、版本说明弹窗、下载进度弹窗与未知来源安装引导。
 */
class UpdateUiController(
    private val activity: AppCompatActivity,
    private val checker: UpdateChecker,
    private val downloader: ApkDownloader,
    private val installer: ApkInstaller,
    private val prefs: UpdatePreferences
) {

    private var isChecking = false
    private var isDownloading = false

    fun checkSilently() {
        if (isChecking || isDownloading) return
        activity.lifecycleScope.launch {
            delay(3000L)
            if (activity.isFinishing || activity.isDestroyed) return@launch
            isChecking = true
            try {
                val result = checker.check(manual = false)
                if (result is UpdateCheckResult.Available &&
                    !activity.isFinishing && !activity.isDestroyed
                ) {
                    showAvailableDialog(result)
                }
            } finally {
                isChecking = false
            }
        }
    }

    fun checkManually() {
        if (isDownloading) {
            Toast.makeText(activity, R.string.update_downloading_title, Toast.LENGTH_SHORT).show()
            return
        }
        if (isChecking) return
        isChecking = true
        Toast.makeText(activity, R.string.update_checking, Toast.LENGTH_SHORT).show()

        activity.lifecycleScope.launch {
            try {
                when (val result = checker.check(manual = true)) {
                    is UpdateCheckResult.Available -> showAvailableDialog(result)
                    is UpdateCheckResult.UpToDate -> {
                        Toast.makeText(activity, R.string.update_up_to_date, Toast.LENGTH_SHORT)
                            .show()
                    }
                    is UpdateCheckResult.Failed -> {
                        Toast.makeText(
                            activity,
                            activity.getString(R.string.update_check_failed_fmt, result.reason),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } finally {
                isChecking = false
            }
        }
    }

    private fun showAvailableDialog(result: UpdateCheckResult.Available) {
        if (activity.isFinishing || activity.isDestroyed) return
        val changelog = result.manifest.changelog?.takeIf { it.isNotBlank() }
            ?: activity.getString(R.string.update_default_changelog)

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_found_title_fmt, result.manifest.versionName))
            .setMessage(changelog)
            .setPositiveButton(R.string.update_action_now) { _, _ ->
                startDownloadAndInstall(result)
            }
            .setNeutralButton(R.string.update_action_later, null)
            .setNegativeButton(R.string.update_action_ignore) { _, _ ->
                prefs.ignoredVersionCode = result.manifest.versionCode
            }
            .show()
    }

    private fun startDownloadAndInstall(result: UpdateCheckResult.Available) {
        if (isDownloading) return
        isDownloading = true

        val progressBinding = DialogUpdateProgressBinding.inflate(LayoutInflater.from(activity))
        val progressDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.update_downloading_title)
            .setView(progressBinding.root)
            .setCancelable(false)
            .create()
        progressDialog.show()

        activity.lifecycleScope.launch {
            var lastPercent = -1
            try {
                val apkFile = downloader.download(result.apkUrl, result.apk) { downloaded, total ->
                    val percent = if (total > 0L) {
                        ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                    if (percent != lastPercent) {
                        lastPercent = percent
                        activity.runOnUiThread {
                            if (!activity.isFinishing && !activity.isDestroyed) {
                                progressBinding.progressBar.progress = percent
                                progressBinding.tvProgress.text =
                                    activity.getString(R.string.update_progress_fmt, percent)
                            }
                        }
                    }
                }
                progressDialog.dismiss()
                if (!installer.canInstall()) {
                    Toast.makeText(
                        activity,
                        R.string.update_need_unknown_sources_hint,
                        Toast.LENGTH_LONG
                    ).show()
                    installer.openUnknownSourcesSettings(activity)
                } else {
                    installer.install(activity, apkFile)
                }
            } catch (ce: CancellationException) {
                progressDialog.dismiss()
                throw ce
            } catch (t: Throwable) {
                progressDialog.dismiss()
                val msg = t.message ?: t::class.java.simpleName
                Toast.makeText(
                    activity,
                    activity.getString(R.string.update_download_failed_fmt, msg),
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isDownloading = false
            }
        }
    }
}

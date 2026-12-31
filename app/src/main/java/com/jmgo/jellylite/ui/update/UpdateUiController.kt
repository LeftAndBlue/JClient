package com.jmgo.jellylite.ui.update

import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.jmgo.jellylite.R
import com.jmgo.jellylite.core.update.ApkDownloader
import com.jmgo.jellylite.core.update.ApkInstaller
import com.jmgo.jellylite.core.update.UpdateCheckResult
import com.jmgo.jellylite.core.update.UpdateChecker
import com.jmgo.jellylite.core.update.UpdatePreferences
import com.jmgo.jellylite.databinding.DialogUpdateProgressBinding
import com.jmgo.jellylite.ui.common.GlassDialogs
import com.jmgo.jellylite.ui.common.Navigator
import com.jmgo.jellylite.ui.livetv.LiveTvFragment
import com.jmgo.jellylite.ui.player.PlayerFragment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * 内置更新 UI 控制器（DESIGN §7）。
 * 负责静默/手动检查、版本说明弹窗、可取消下载进度弹窗与未知来源授权返回自动续装。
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
    private var downloadJob: Job? = null
    private var pendingInstallFile: File? = null

    fun checkSilently() {
        if (isChecking || isDownloading) return
        activity.lifecycleScope.launch {
            delay(3000L)
            if (isChecking || isDownloading) return@launch
            if (activity.isFinishing || activity.isDestroyed) return@launch
            isChecking = true
            try {
                val result = checker.check(manual = false)
                val current = Navigator.currentFragment(activity.supportFragmentManager)
                val inFullscreenPlayback = current is PlayerFragment || current is LiveTvFragment
                val isResumed = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (result is UpdateCheckResult.Available &&
                    isResumed &&
                    !inFullscreenPlayback &&
                    !activity.isFinishing && !activity.isDestroyed
                ) {
                    showAvailableDialog(result)
                }
            } finally {
                isChecking = false
            }
        }
    }

    /**
     * 用户从系统「允许安装未知应用」设置页授权返回后，自动调起刚下载好的安装包，无需重复下载。
     */
    fun onActivityResumed() {
        val file = pendingInstallFile ?: return
        if (!file.isFile) {
            pendingInstallFile = null
            return
        }
        if (installer.canInstall()) {
            pendingInstallFile = null
            installer.install(activity, file)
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

        GlassDialogs.showMessage(
            context = activity,
            title = activity.getString(R.string.update_found_title_fmt, result.manifest.versionName),
            message = changelog,
            positiveTextRes = R.string.update_action_now,
            onPositive = { startDownloadAndInstall(result) },
            neutralTextRes = R.string.update_action_later,
            negativeTextRes = R.string.update_action_ignore,
            onNegative = { prefs.ignoredVersionCode = result.manifest.versionCode }
        )
    }

    private fun startDownloadAndInstall(result: UpdateCheckResult.Available) {
        if (isDownloading) return
        isDownloading = true

        val progressBinding = DialogUpdateProgressBinding.inflate(LayoutInflater.from(activity))
        val progressDialog = GlassDialogs.showCustomView(
            context = activity,
            titleRes = R.string.update_downloading_title,
            contentView = progressBinding.root,
            negativeTextRes = R.string.update_action_cancel,
            cancelable = true,
            onCancel = { downloadJob?.cancel() }
        )

        downloadJob = activity.lifecycleScope.launch {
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
                            if (!activity.isFinishing && !activity.isDestroyed && progressDialog.isShowing) {
                                progressBinding.progressBar.progress = percent
                                progressBinding.tvProgress.text =
                                    activity.getString(R.string.update_progress_fmt, percent)
                            }
                        }
                    }
                }
                if (progressDialog.isShowing) progressDialog.dismiss()
                if (!installer.canInstall()) {
                    val openedSettings = installer.openUnknownSourcesSettings(activity)
                    if (openedSettings) {
                        pendingInstallFile = apkFile
                        Toast.makeText(
                            activity,
                            R.string.update_need_unknown_sources_hint,
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        // 定制 TV 系统裁剪了原生未知来源设置页，直接尝试拉起系统安装器接管
                        pendingInstallFile = null
                        val launched = installer.install(activity, apkFile)
                        if (!launched) {
                            showManualInstallHintDialog()
                        }
                    }
                } else {
                    pendingInstallFile = null
                    val launched = installer.install(activity, apkFile)
                    if (!launched) {
                        showManualInstallHintDialog()
                    }
                }
            } catch (ce: CancellationException) {
                if (progressDialog.isShowing) progressDialog.dismiss()
                throw ce
            } catch (t: Throwable) {
                if (progressDialog.isShowing) progressDialog.dismiss()
                val msg = t.message ?: t::class.java.simpleName
                Toast.makeText(
                    activity,
                    activity.getString(R.string.update_download_failed_fmt, msg),
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isDownloading = false
                downloadJob = null
            }
        }
    }

    private fun showManualInstallHintDialog() {
        if (activity.isFinishing || activity.isDestroyed) return
        GlassDialogs.showMessage(
            context = activity,
            title = activity.getString(R.string.update_manual_install_title),
            message = activity.getString(R.string.update_unknown_sources_fallback),
            positiveTextRes = R.string.update_action_later,
            onPositive = {}
        )
    }
}

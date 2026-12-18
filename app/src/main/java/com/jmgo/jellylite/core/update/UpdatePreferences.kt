package com.jmgo.jellylite.core.update

import android.content.Context
import android.content.SharedPreferences

/**
 * 内置更新偏好存储（记录用户选择忽略的版本号）。
 */
class UpdatePreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var ignoredVersionCode: Int
        get() = prefs.getInt(KEY_IGNORED_VERSION_CODE, 0)
        set(value) {
            prefs.edit().putInt(KEY_IGNORED_VERSION_CODE, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "jellylite_update"
        private const val KEY_IGNORED_VERSION_CODE = "ignored_version_code"
    }
}

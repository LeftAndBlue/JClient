package com.jmgo.jellylite.ui.common

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.jmgo.jellylite.R

/**
 * 单 Activity Fragment 导航器（DESIGN §1.2）。
 * 对 `isDestroyed` / `isStateSaved` 做安全防护，避免异步回调在后台触发 `IllegalStateException`。
 */
object Navigator {

    fun replaceRoot(fragmentManager: FragmentManager, fragment: Fragment) {
        if (fragmentManager.isDestroyed) return
        if (!fragmentManager.isStateSaved) {
            fragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
            fragmentManager.beginTransaction()
                .replace(R.id.nav_host, fragment)
                .commit()
        } else {
            fragmentManager.beginTransaction()
                .replace(R.id.nav_host, fragment)
                .commitAllowingStateLoss()
        }
    }

    fun push(fragmentManager: FragmentManager, fragment: Fragment) {
        if (fragmentManager.isDestroyed || fragmentManager.isStateSaved) return
        fragmentManager.beginTransaction()
            .replace(R.id.nav_host, fragment)
            .addToBackStack(fragment::class.java.simpleName)
            .commit()
    }

    fun pop(fragmentManager: FragmentManager): Boolean {
        if (fragmentManager.isDestroyed || fragmentManager.isStateSaved) return false
        if (fragmentManager.backStackEntryCount <= 0) return false
        fragmentManager.popBackStack()
        return true
    }
}

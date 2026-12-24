package com.jmgo.jellylite.ui.common

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.jmgo.jellylite.R
import com.jmgo.jellylite.ui.livetv.LiveTvFragment
import com.jmgo.jellylite.ui.player.PlayerFragment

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
                .setCustomAnimations(R.anim.nav_fade_in, R.anim.nav_fade_out)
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
        val isVideoSurfacePage = fragment is PlayerFragment || fragment is LiveTvFragment
        val tx = fragmentManager.beginTransaction()
        if (isVideoSurfacePage) {
            // 含 SurfaceView 的全屏播放页仅用纯淡入，避免缩放动画触发画面闪烁
            tx.setCustomAnimations(
                R.anim.nav_fade_in,
                R.anim.nav_fade_out,
                R.anim.nav_fade_in,
                R.anim.nav_fade_out
            )
        } else {
            tx.setCustomAnimations(
                R.anim.nav_enter,
                R.anim.nav_exit,
                R.anim.nav_pop_enter,
                R.anim.nav_pop_exit
            )
        }
        tx.replace(R.id.nav_host, fragment)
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

package com.jmgo.jellylite.ui.common

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import com.jmgo.jellylite.R
import com.jmgo.jellylite.ui.home.HomeFragment
import com.jmgo.jellylite.ui.library.LibraryFragment
import com.jmgo.jellylite.ui.livetv.LiveTvFragment
import com.jmgo.jellylite.ui.music.MusicFragment
import com.jmgo.jellylite.ui.player.PlayerFragment
import com.jmgo.jellylite.ui.posterwall.PosterWallFragment

/**
 * 单 Activity Fragment 导航器（DESIGN §1.2）。
 *
 * 视图保活策略：
 * - 顶层主浏览页（[HomeFragment] / [PosterWallFragment] / [LibraryFragment] / [MusicFragment]）
 *   在 `push` 进入二级页面时使用 `hide + setMaxLifecycle(CREATED) + add` 保留完整视图树、RecyclerView 滚动位置与 ViewHolder，
 *   同时暂停后台流订阅与返回拦截器；返回时零膨胀直接 `show` 恢复，消除二次布局与重绑卡顿。
 * - 非顶层页面使用 `detach + add` 释放自身视图但不破坏底层已保活的顶层页面（避免 `replace` 误杀被 `hide` 的首页视图树）。
 */
object Navigator {

    /**
     * 判断该页面是否属于顶层主浏览页，需要在压栈时保活视图树。
     */
    fun isKeepAlivePage(fragment: Fragment): Boolean {
        return fragment is HomeFragment ||
            fragment is PosterWallFragment ||
            fragment is LibraryFragment ||
            fragment is MusicFragment
    }

    /**
     * 获取当前栈顶真正可见的活动 Fragment（兼容 `add/hide` 保活栈）。
     */
    fun currentFragment(fragmentManager: FragmentManager): Fragment? {
        val fragments = fragmentManager.fragments
        for (i in fragments.indices.reversed()) {
            val f = fragments[i]
            if (f.id == R.id.nav_host && f.isAdded && !f.isHidden && !f.isDetached) {
                return f
            }
        }
        return fragmentManager.findFragmentById(R.id.nav_host)
    }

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
        val current = currentFragment(fragmentManager)
        val tx = fragmentManager.beginTransaction()
            .setReorderingAllowed(true)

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

        if (current != null && current !== fragment) {
            if (isKeepAlivePage(current)) {
                // 顶层主页面保活视图树：隐藏并降生命周期至 CREATED，暂停协程收集但保留完整 View/RecyclerView
                tx.hide(current)
                tx.setMaxLifecycle(current, Lifecycle.State.CREATED)
            } else {
                // 深层页面释放视图但绝不使用 replace，避免破坏栈底保活的主页面视图树
                tx.detach(current)
            }
            tx.add(R.id.nav_host, fragment, fragment::class.java.simpleName)
            tx.setMaxLifecycle(fragment, Lifecycle.State.RESUMED)
        } else {
            tx.replace(R.id.nav_host, fragment, fragment::class.java.simpleName)
        }

        tx.addToBackStack(fragment::class.java.simpleName)
            .commit()
    }

    fun pop(fragmentManager: FragmentManager): Boolean {
        if (fragmentManager.isDestroyed || fragmentManager.isStateSaved) return false
        if (fragmentManager.backStackEntryCount <= 0) return false
        fragmentManager.popBackStack()
        return true
    }
}

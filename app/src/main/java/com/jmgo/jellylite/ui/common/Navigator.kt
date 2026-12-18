package com.jmgo.jellylite.ui.common

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.jmgo.jellylite.R

/**
 * 单 Activity Fragment 导航器（DESIGN §1.2）。
 */
object Navigator {

    fun replaceRoot(fragmentManager: FragmentManager, fragment: Fragment) {
        fragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        fragmentManager.beginTransaction()
            .replace(R.id.nav_host, fragment)
            .commit()
    }

    fun push(fragmentManager: FragmentManager, fragment: Fragment) {
        fragmentManager.beginTransaction()
            .replace(R.id.nav_host, fragment)
            .addToBackStack(fragment::class.java.simpleName)
            .commit()
    }

    fun pop(fragmentManager: FragmentManager): Boolean {
        if (fragmentManager.backStackEntryCount <= 0) return false
        fragmentManager.popBackStack()
        return true
    }
}

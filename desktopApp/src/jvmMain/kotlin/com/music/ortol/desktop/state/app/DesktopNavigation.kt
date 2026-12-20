package com.music.ortol.desktop.state.app

import com.music.ortol.shared.ui.navigation.Navigator
import com.music.ortol.shared.ui.navigation.Screen

object DesktopNavigation {
    // shortcut: Bridge legacy desktop state until shared screens accept Navigator directly.
    private var boundNavigator: Navigator? = null

    val navigator: Navigator
        get() = checkNotNull(boundNavigator) { "Desktop navigation is not bound" }

    fun bind(navigator: Navigator) {
        boundNavigator = navigator
    }

    fun unbind(navigator: Navigator) {
        if (boundNavigator === navigator) boundNavigator = null
    }

    fun navigate(route: Screen) {
        navigator.navigate(route)
    }

    fun goBack(): Boolean {
        val navigator = boundNavigator ?: return false
        return performNavigationBack(navigator.canGoBack, navigator::goBack)
    }
}

internal fun performNavigationBack(
    canGoBack: Boolean,
    onBack: () -> Unit,
): Boolean {
    if (!canGoBack) return false
    onBack()
    return true
}

/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.android.utils

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Ortol has one launcher entry, the MainActivityOriginal alias. Older builds offered alternative icons
 * by disabling that alias, and Android remembers the disabled state across updates, so restore it.
 */
object LauncherEntry {
    private const val LAUNCHER_ALIAS = "com.music.ortol.android.MainActivityOriginal"

    fun ensureEnabled(context: Context) {
        val component = ComponentName(context, LAUNCHER_ALIAS)
        val pm = context.packageManager
        if (pm.getComponentEnabledSetting(component) != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
            pm.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
        }
    }
}

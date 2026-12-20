package com.music.ortol.android

import android.app.Activity
import com.music.ortol.android.utils.isAndroidTv
import com.music.ortol.shared.settings.Settings

internal fun Activity.exitApp() {
    if (isAndroidTv() && Settings.shared.stopMusicOnTaskClear) {
        // TV has no recents gesture; a confirmed root Back exit removes the task instead.
        finishAndRemoveTask()
    } else {
        finish()
    }
}

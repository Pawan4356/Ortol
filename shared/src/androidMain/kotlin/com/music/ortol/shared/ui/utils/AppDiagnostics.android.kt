package com.music.ortol.shared.ui.utils

import android.os.Build
import com.music.ortol.shared.crash.FileCrashStore
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.diagnostics_android
import com.music.ortol.shared.youtube.playback.AndroidContextProvider
import org.jetbrains.compose.resources.getString
import java.io.File

internal actual suspend fun diagnosticDeviceInfo(): DiagnosticDeviceInfo =
    DiagnosticDeviceInfo(
        platform = getString(Res.string.diagnostics_android),
        version = "${Build.VERSION.RELEASE} (${Build.ID})",
        device = Build.MODEL,
        crashes =
            runCatching {
                FileCrashStore(File(AndroidContextProvider.applicationContext.filesDir, "crashes")).count()
            }.getOrNull(),
    )

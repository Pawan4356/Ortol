package com.music.ortol.shared.ui.utils

import com.music.ortol.shared.crash.FileCrashStore
import com.music.ortol.shared.utils.XdgUtils
import java.io.File

internal actual suspend fun diagnosticDeviceInfo(): DiagnosticDeviceInfo =
    DiagnosticDeviceInfo(
        platform = System.getProperty("os.name"),
        version = System.getProperty("os.version"),
        device = System.getProperty("os.arch"),
        crashes = runCatching { FileCrashStore(File(XdgUtils.getXdgDataHome(), "ortol/crashes")).count() }.getOrNull(),
    )

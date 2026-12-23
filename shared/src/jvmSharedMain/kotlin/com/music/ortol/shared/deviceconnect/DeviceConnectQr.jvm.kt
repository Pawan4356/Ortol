/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.deviceconnect

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

internal actual fun qrCodeModules(text: String): List<BooleanArray>? =
    runCatching {
        val matrix = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
        List(matrix.height) { y -> BooleanArray(matrix.width) { x -> matrix.get(x, y).toInt() == 1 } }
    }.getOrNull()

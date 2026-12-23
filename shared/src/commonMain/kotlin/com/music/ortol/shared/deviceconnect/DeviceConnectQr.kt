/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.deviceconnect

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private const val QR_SCHEME = "ortol-connect:"

/**
 * What the QR code in the sync settings holds: this device's address, for when devices cannot discover each
 * other (some phone hotspots block it). Scanning it connects like Connect by IP address; pairing still asks
 * both screens to confirm the code.
 */
fun deviceConnectQrPayload(
    host: String,
    port: Int,
): String = QR_SCHEME + if (':' in host) "[$host]:$port" else "$host:$port"

/** The address in a scanned Ortol QR code, in the form Connect by IP address takes, or null for any other code. */
fun parseDeviceConnectQr(text: String): String? {
    val input = text.trim()
    if (!input.startsWith(QR_SCHEME, ignoreCase = true)) return null
    return input.substring(QR_SCHEME.length).takeIf { parseDeviceConnectEndpoint(it) != null }
}

/** The modules of a QR code for [text], true for dark, or null when it cannot be encoded. */
internal expect fun qrCodeModules(text: String): List<BooleanArray>?

@Composable
fun DeviceConnectQrCode(
    payload: String,
    modifier: Modifier = Modifier,
) {
    val modules = remember(payload) { qrCodeModules(payload) } ?: return
    // Dark on white with a quiet zone, whatever the theme, so every camera reads it.
    Canvas(modifier.size(200.dp).background(Color.White).padding(16.dp)) {
        val cell = size.minDimension / modules.size
        modules.forEachIndexed { y, row ->
            row.forEachIndexed { x, dark ->
                // A little overlap hides hairline gaps between modules at fractional sizes.
                if (dark) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

package com.music.ortol.shared.utils

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Calls [extract] once a second until it returns a value, staying cancellable between attempts. */
suspend fun <T : Any> pollUntilNotNull(extract: suspend () -> T?): T {
    while (true) {
        currentCoroutineContext().ensureActive()
        val value = extract()
        if (value != null) return value
        delay(1_000)
    }
}

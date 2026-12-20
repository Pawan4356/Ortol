package com.music.ortol.shared.auth

import com.metrolist.innertubex.utils.parseCookieString

private val supportedAuthCookieNames =
    listOf(
        "SAPISID",
        "__Secure-3PAPISID",
        "__Secure-1PAPISID",
    )

internal fun supportedYouTubeAuthCredential(cookie: String): String? {
    val parsed = parseCookieString(cookie)
    return supportedAuthCookieNames.firstNotNullOfOrNull { name -> parsed[name]?.takeIf(String::isNotEmpty) }
}

fun hasSupportedYouTubeAuthCookie(cookie: String): Boolean = supportedYouTubeAuthCredential(cookie) != null

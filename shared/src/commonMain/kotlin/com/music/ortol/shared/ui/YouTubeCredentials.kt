package com.music.ortol.shared.ui

import com.metrolist.innertubex.models.AccountInfo
import com.music.ortol.shared.auth.hasSupportedYouTubeAuthCookie
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

val COOKIE_REGEX =
    Regex("""\*\*\*INNERTUBE COOKIE\*\*\*[ \t]*=?[ \t]*(.*?)(?=\n\*\*\*|$)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
val VISITOR_DATA_REGEX =
    Regex("""\*\*\*VISITOR DATA\*\*\*[ \t]*=?[ \t]*(.*?)(?=\n\*\*\*|$)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
val DATASYNC_ID_REGEX =
    Regex("""\*\*\*DATASYNC ID\*\*\*[ \t]*=?[ \t]*(.*?)(?=\n\*\*\*|$)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
val AUTH_USER_REGEX =
    Regex(
        """(?:\*\*\*AUTH USER\*\*\*|x-goog-authuser|X-Goog-AuthUser|SESSION_INDEX)["']?\s*[:=]?\s*["']?([0-9]+)""",
        setOf(RegexOption.IGNORE_CASE),
    )
private val ACCOUNT_NAME_REGEX = tokenFieldRegex("ACCOUNT NAME")
private val ACCOUNT_EMAIL_REGEX = tokenFieldRegex("ACCOUNT EMAIL")
private val ACCOUNT_CHANNEL_HANDLE_REGEX = tokenFieldRegex("ACCOUNT CHANNEL HANDLE")

data class ParsedToken(
    val cookie: String,
    val visitorData: String?,
    val dataSyncId: String?,
    val authUser: String?,
    val isStructured: Boolean,
    val accountName: String?,
    val accountEmail: String?,
    val accountChannelHandle: String?,
) {
    fun resolveAccountInfo(fallback: AccountInfo): AccountInfo =
        AccountInfo(
            name = accountName?.takeIf(String::isNotBlank) ?: fallback.name,
            email = accountEmail?.takeIf(String::isNotBlank) ?: fallback.email,
            channelHandle = accountChannelHandle?.takeIf(String::isNotBlank) ?: fallback.channelHandle,
            thumbnailUrl = fallback.thumbnailUrl,
        )
}

data class TokenLoginCredentials(
    val cookie: String,
    val visitorData: String,
    val dataSyncId: String,
    val authUser: String,
    val accountInfo: AccountInfo,
)

fun sanitizeCookie(cookie: String): String = normalizeCookieInput(cookie).removeSuffix(";").trim()

fun normalizeCookieInput(input: String): String {
    val value = input.trim()
    if (value.isEmpty()) return ""

    val jsonCookies =
        runCatching {
            val root = Json.parseToJsonElement(value)
            val cookies =
                when (root) {
                    is JsonArray -> root
                    is JsonObject -> root["cookies"] as? JsonArray ?: return@runCatching null
                    else -> return@runCatching null
                }
            cookies
                .mapNotNull { element ->
                    val cookie = element.jsonObject
                    val domain = cookie["domain"]?.jsonPrimitive?.contentOrNull
                    if (!isYouTubeCookieDomain(domain)) return@mapNotNull null
                    val name =
                        cookie["name"]
                            ?.jsonPrimitive
                            ?.contentOrNull
                            ?.trim()
                            .orEmpty()
                    val cookieValue = cookie["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    cookieEntry(name, cookieValue)
                }
        }.getOrNull()
    if (jsonCookies != null) return jsonCookies.joinToString("; ")

    val headerCookies = mutableListOf<String>()
    val netscapeCookies = mutableListOf<String>()
    value.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        when {
            line.startsWith("Cookie:", ignoreCase = true) -> {
                line
                    .substringAfter(':')
                    .trim()
                    .takeIf(String::isNotBlank)
                    ?.let(headerCookies::add)
            }

            line.startsWith("Set-Cookie:", ignoreCase = true) -> {
                line
                    .substringAfter(':')
                    .substringBefore(';')
                    .trim()
                    .takeIf(String::isNotBlank)
                    ?.let(headerCookies::add)
            }

            line.count { it == '\t' } >= 6 -> {
                val fields = line.split('\t')
                val domain = fields.firstOrNull()?.removePrefix("#HttpOnly_")
                if (!isYouTubeCookieDomain(domain)) return@forEach
                val name = fields.getOrNull(fields.lastIndex - 1)?.trim().orEmpty()
                val cookieValue = fields.lastOrNull()?.trim().orEmpty()
                cookieEntry(name, cookieValue)?.let(netscapeCookies::add)
            }
        }
    }
    if (headerCookies.isNotEmpty()) return headerCookies.joinToString("; ")
    if (netscapeCookies.isNotEmpty()) return netscapeCookies.joinToString("; ")

    return value
        .removePrefix("Cookie:")
        .removePrefix("cookie:")
        .trim()
}

private val cookieNamePattern = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")

private fun cookieEntry(
    name: String?,
    value: String?,
): String? {
    if (name.isNullOrBlank() || !cookieNamePattern.matches(name) || value == null) return null
    if (value.any { it <= '\u001F' || it == '\u007F' || it == ';' }) return null
    return "$name=$value"
}

private fun isYouTubeCookieDomain(domain: String?): Boolean {
    val normalized = domain?.trim()?.removePrefix(".")?.lowercase() ?: return false
    return normalized == "youtube.com" || normalized.endsWith(".youtube.com")
}

fun sanitizeDataSyncId(dataSyncId: String): String =
    dataSyncId
        .trim()
        .substringBefore("||")
        .ifBlank {
            dataSyncId.trim().substringAfter("||", "").trim()
        }

// Pasted tokens often wrap long visitor data; header values cannot contain the resulting line breaks.
fun sanitizeVisitorData(visitorData: String): String = visitorData.filterNot(Char::isWhitespace).removePrefix("=")

fun sanitizeAuthUser(authUser: String): String = authUser.filter { it.isDigit() }.ifBlank { "0" }

fun hasAuthCookie(cookie: String): Boolean = hasSupportedYouTubeAuthCookie(cookie)

private fun tokenFieldRegex(name: String) =
    Regex("""\*\*\*$name\*\*\*[ \t]*=?[ \t]*(.*?)(?=\n\*\*\*|$)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

private fun Regex.tokenField(token: String): String? = find(token)?.groupValues?.get(1)?.trim()

fun ParsedToken.resolveCredentials(
    existingCookie: String,
    existingVisitorData: String,
    existingDataSyncId: String,
    existingAuthUser: String,
    existingAccountInfo: AccountInfo,
): TokenLoginCredentials {
    val normalizedCookie = sanitizeCookie(cookie)
    val sameCookie = normalizedCookie == sanitizeCookie(existingCookie)
    val resolvedDataSyncId = sanitizeDataSyncId(dataSyncId ?: existingDataSyncId.takeIf { sameCookie }.orEmpty())
    val resolvedAuthUser =
        sanitizeAuthUser(
            authUser ?: existingAuthUser.takeIf { sameCookie && !isStructured }.orEmpty(),
        )
    val sameAccount =
        sameCookie &&
            resolvedDataSyncId == sanitizeDataSyncId(existingDataSyncId) &&
            resolvedAuthUser == sanitizeAuthUser(existingAuthUser)
    val resolvedAccountInfo =
        if (sameAccount) {
            resolveAccountInfo(existingAccountInfo)
        } else {
            AccountInfo(
                name = accountName?.takeIf { it.isNotBlank() && it != existingAccountInfo.name }.orEmpty(),
                email = accountEmail?.takeIf { it.isNotBlank() && it != existingAccountInfo.email.orEmpty() },
                channelHandle =
                    accountChannelHandle?.takeIf {
                        it.isNotBlank() && it != existingAccountInfo.channelHandle.orEmpty()
                    },
                thumbnailUrl = null,
            )
        }
    return TokenLoginCredentials(
        cookie = normalizedCookie,
        visitorData = sanitizeVisitorData(visitorData ?: existingVisitorData.takeIf { sameCookie }.orEmpty()),
        dataSyncId = resolvedDataSyncId,
        authUser = resolvedAuthUser,
        accountInfo = resolvedAccountInfo,
    )
}

fun parseToken(token: String): ParsedToken {
    val isStructured = token.contains("***")
    val cookie =
        COOKIE_REGEX
            .find(token)
            ?.groupValues
            ?.get(1)
            ?.let(::sanitizeCookie)
            ?: if (!isStructured) sanitizeCookie(token) else ""
    val visitorData =
        VISITOR_DATA_REGEX
            .find(token)
            ?.groupValues
            ?.get(1)
            ?.let(::sanitizeVisitorData)
    val dataSyncId =
        DATASYNC_ID_REGEX
            .find(token)
            ?.groupValues
            ?.get(1)
            ?.let(::sanitizeDataSyncId)
    val authUser =
        AUTH_USER_REGEX
            .find(token)
            ?.groupValues
            ?.get(1)
            ?.let(::sanitizeAuthUser)
    return ParsedToken(
        cookie = cookie,
        visitorData = visitorData,
        dataSyncId = dataSyncId,
        authUser = authUser,
        isStructured = isStructured,
        accountName = ACCOUNT_NAME_REGEX.tokenField(token),
        accountEmail = ACCOUNT_EMAIL_REGEX.tokenField(token),
        accountChannelHandle = ACCOUNT_CHANNEL_HANDLE_REGEX.tokenField(token),
    )
}

fun buildTokenText(
    cookie: String,
    visitorData: String,
    dataSyncId: String,
    authUser: String,
    accountName: String,
    accountEmail: String,
    accountChannelHandle: String,
): String =
    buildList {
        val sanitizedCookie = sanitizeCookie(cookie)
        val sanitizedVisitorData = sanitizeVisitorData(visitorData)
        val sanitizedDataSyncId = sanitizeDataSyncId(dataSyncId)

        if (sanitizedCookie.isNotBlank()) {
            add("***INNERTUBE COOKIE*** =$sanitizedCookie")
        }
        if (sanitizedVisitorData.isNotBlank()) {
            add("***VISITOR DATA*** =$sanitizedVisitorData")
        }
        if (sanitizedDataSyncId.isNotBlank()) {
            add("***DATASYNC ID*** =$sanitizedDataSyncId")
        }
        val sanitizedAuthUser = sanitizeAuthUser(authUser)
        add("***AUTH USER*** =$sanitizedAuthUser")
        add("***ACCOUNT NAME*** =$accountName")
        add("***ACCOUNT EMAIL*** =$accountEmail")
        add("***ACCOUNT CHANNEL HANDLE*** =$accountChannelHandle")
    }.joinToString("\n")

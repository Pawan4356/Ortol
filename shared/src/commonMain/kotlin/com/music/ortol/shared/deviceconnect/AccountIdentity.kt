/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Account identity for DeviceConnect.
 *
 * Account scope is a public filter, never authentication. Updated peers authorize
 * new pairings through mutual SAS approval and reconnect with saved pair secrets.
 * Credential-derived proofs are retained only for legacy peers; neither the
 * credential nor the raw account identifier is transmitted.
 */

package com.music.ortol.shared.deviceconnect

import com.music.ortol.shared.settings.Settings

object AccountIdentity {
    // Ortol never signs in to YouTube, so every device is anonymous once its stored credentials are readable.
    private val anonymous = AccountIdentitySnapshot(secret = "", fingerprint = "", anonymous = true, resolved = true)
    private val unresolved =
        AccountIdentitySnapshot(secret = UNRESOLVED_SENTINEL, fingerprint = "", anonymous = false, resolved = false)

    fun accountSecret(): String = snapshot().secret

    fun snapshot(): AccountIdentitySnapshot = if (Settings.shared.credentialsPending) unresolved else anonymous

    fun isAnonymous(secret: String = accountSecret()): Boolean = secret.isEmpty()

    fun accountFingerprint(accountScope: String): String =
        DeviceCrypto.sha256("$ACCOUNT_SCOPE_LABEL/$accountScope".encodeToByteArray()).toBase64()
}

data class AccountIdentitySnapshot(
    val secret: String,
    val fingerprint: String,
    val anonymous: Boolean,
    val resolved: Boolean,
)

private const val UNRESOLVED_SENTINEL = "device-connect-account-unresolved"
private const val ACCOUNT_SCOPE_LABEL = "ortol-device-connect-v2/account-scope"

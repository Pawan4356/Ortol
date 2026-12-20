package com.music.ortol.desktop.spotifyimport

import androidx.compose.runtime.Composable
import com.music.ortol.shared.deezerimport.DeezerImportManager
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.import_connect_deezer_account
import com.music.ortol.shared.generated.resources.import_deezer_session_sign_in
import org.jetbrains.compose.resources.stringResource

@Composable
@Suppress("FunctionName")
internal fun DeezerLoginDialog(
    onDismissRequest: () -> Unit,
    onSessionToken: (String) -> Unit,
) {
    ProviderLoginDialog(
        title = stringResource(Res.string.import_connect_deezer_account),
        loginUrl = DEEZER_LOGIN_URL,
        signInHint = stringResource(Res.string.import_deezer_session_sign_in),
        onDismissRequest = onDismissRequest,
        extractCredentials = { state ->
            val cookies =
                state.cookies(DEEZER_URL) +
                    state.cookies("https://www.deezer.com")
            val cookieHeader = cookies.joinToString("; ") { "${it.name}=${it.value}" }
            DeezerImportManager.extractArl(cookieHeader)
        },
        onAuthenticated = onSessionToken,
    )
}

private const val DEEZER_URL = "https://www.deezer.com"
private const val DEEZER_LOGIN_URL = "https://www.deezer.com/"

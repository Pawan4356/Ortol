package com.music.ortol.shared.settings

import com.music.ortol.shared.constants.DelegatedSessionDataSyncIdKey
import com.music.ortol.shared.constants.DelegatedSessionIdKey
import com.music.ortol.shared.constants.DiscordPendingAuthSessionKey
import com.music.ortol.shared.constants.LyricsOpenRouterOAuthKey
import com.music.ortol.shared.constants.LyricsOpenRouterOAuthSessionKey
import com.music.ortol.shared.constants.RemoteApiClientsKey
import com.music.ortol.shared.constants.SonosphereTokenKey
import com.music.ortol.shared.constants.TealAppPasswordKey

internal val secureSettingsKeys =
    setOf(
        DiscordPendingAuthSessionKey,
        "innerTubeCookie",
        "visitorData",
        "dataSyncId",
        DelegatedSessionIdKey,
        DelegatedSessionDataSyncIdKey,
        "innerTubeAuthUser",
        "lastFmSession",
        "listenBrainzToken",
        SonosphereTokenKey,
        TealAppPasswordKey,
        "lyricsAiApiKey",
        "lyricsAiApiKeys",
        LyricsOpenRouterOAuthKey,
        LyricsOpenRouterOAuthSessionKey,
        "lyricsDeepLApiKey",
        "accountName",
        "accountEmail",
        "accountChannelHandle",
        "accountThumbnail",
        "discordAccessToken",
        "discordRefreshToken",
        "listenTogetherDesktopSession",
        "listenTogetherServerUrl",
        "listenTogetherCustomServers",
        "listenTogetherServerMetadata",
        "deviceConnectPairedDevices",
        RemoteApiClientsKey,
        "listenTogetherPairedRoomCode",
        "spotifySession",
    )

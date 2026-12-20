/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@file:Suppress("FunctionName", "ktlint:standard:no-wildcard-imports")

package com.music.ortol.shared.ui.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import com.music.ortol.shared.generated.resources.*
import com.music.ortol.shared.settings.BlockedContent
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.settings.SongShareLink
import com.music.ortol.shared.settings.updateDefaultOpenTab
import com.music.ortol.shared.ui.icons.OrtolIcons
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SettingsUiRegistryBuilder.registerContentSettings(host: SharedSettingsHost) {
    val settings = Settings.shared
    page(
        id = SettingsPageId.CONTENT,
        title = stringResource(Res.string.settings_content_title),
        subtitle = stringResource(Res.string.settings_content_description),
        icon = OrtolIcons.Outlined.Language,
        tone = SettingsTone.ROSE,
    ) {
        val contentLanguageChoices = host.hostChoices[SettingsHostChoice.CONTENT_LANGUAGE].orEmpty()
        val contentCountryChoices = host.hostChoices[SettingsHostChoice.CONTENT_COUNTRY].orEmpty()
        val appLanguageChoices = host.hostChoices[SettingsHostChoice.APP_LANGUAGE].orEmpty()
        if (contentLanguageChoices.isNotEmpty() || contentCountryChoices.isNotEmpty() || appLanguageChoices.isNotEmpty()) {
            group("localization", stringResource(Res.string.settings_localization)) {
                if (contentLanguageChoices.isNotEmpty()) {
                    choice(
                        id = "contentLanguage",
                        title = stringResource(Res.string.settings_content_language),
                        valueLabel =
                            contentLanguageChoices.firstOrNull { it.id == settings.contentLanguage }?.label ?: settings.contentLanguage,
                        choices = contentLanguageChoices,
                        selectedChoiceId = settings.contentLanguage,
                        description = stringResource(Res.string.settings_content_language_summary),
                    ) { host.onHostChoiceSelected(SettingsHostChoice.CONTENT_LANGUAGE, it) }
                }
                if (contentCountryChoices.isNotEmpty()) {
                    choice(
                        id = "contentCountry",
                        title = stringResource(Res.string.settings_content_country),
                        valueLabel =
                            contentCountryChoices.firstOrNull { it.id == settings.contentCountry }?.label ?: settings.contentCountry,
                        choices = contentCountryChoices,
                        selectedChoiceId = settings.contentCountry,
                        description = stringResource(Res.string.settings_content_country_summary),
                    ) { host.onHostChoiceSelected(SettingsHostChoice.CONTENT_COUNTRY, it) }
                }
                if (appLanguageChoices.isNotEmpty()) {
                    choice(
                        id = "appLanguage",
                        title = stringResource(Res.string.app_language),
                        valueLabel = appLanguageChoices.firstOrNull { it.id == settings.appLanguage }?.label ?: settings.appLanguage,
                        choices = appLanguageChoices,
                        selectedChoiceId = settings.appLanguage,
                    ) { host.onHostChoiceSelected(SettingsHostChoice.APP_LANGUAGE, it) }
                }
            }
        }
        group("filtering", stringResource(Res.string.content_filters_filtering)) {
            switch(
                id = "hidePodcasts",
                title = stringResource(Res.string.hide_podcasts),
                description = stringResource(Res.string.hide_podcasts_desc),
                checked = settings.hidePodcasts,
            ) {
                settings.hidePodcasts = it
                if (it && settings.defaultOpenTab == "PODCASTS") {
                    settings.updateDefaultOpenTab("LIBRARY")
                }
                BlockedContent.contentFiltersChanged()
                host.onSettingChanged(SettingsChangeEffect.CONTENT, null)
            }
            switch(
                id = "hidePlaylistRecommendations",
                title = stringResource(Res.string.hide_playlist_recommendations),
                description = stringResource(Res.string.hide_playlist_recommendations_desc),
                checked = settings.hidePlaylistRecommendations,
            ) {
                settings.hidePlaylistRecommendations = it
            }
        }
        val artistIconSourceChoices = host.hostChoices[SettingsHostChoice.ARTIST_ICON_SOURCE].orEmpty()
        val artistBannerSourceChoices = host.hostChoices[SettingsHostChoice.ARTIST_BANNER_SOURCE].orEmpty()
        if (artistIconSourceChoices.isNotEmpty() || artistBannerSourceChoices.isNotEmpty()) {
            group("artistSources", stringResource(Res.string.settings_artist_sources)) {
                if (artistIconSourceChoices.isNotEmpty()) {
                    choice(
                        id = "artistIconSource",
                        title = stringResource(Res.string.settings_artist_icon_source),
                        valueLabel = artistIconSourceChoices.firstOrNull { it.id == settings.artistIconSource }?.label,
                        choices = artistIconSourceChoices,
                        selectedChoiceId = settings.artistIconSource,
                        description = stringResource(Res.string.settings_artist_icon_summary),
                    ) { host.onHostChoiceSelected(SettingsHostChoice.ARTIST_ICON_SOURCE, it) }
                }
                if (artistBannerSourceChoices.isNotEmpty()) {
                    choice(
                        id = "artistBannerSource",
                        title = stringResource(Res.string.settings_artist_banner_source),
                        valueLabel = artistBannerSourceChoices.firstOrNull { it.id == settings.artistBannerSource }?.label,
                        choices = artistBannerSourceChoices,
                        selectedChoiceId = settings.artistBannerSource,
                        description = stringResource(Res.string.settings_artist_banner_summary),
                    ) { host.onHostChoiceSelected(SettingsHostChoice.ARTIST_BANNER_SOURCE, it) }
                }
            }
        }
        val songShareLinkChoices =
            listOf(
                SettingsChoice(SongShareLink.YOUTUBE_MUSIC.name, stringResource(Res.string.youtube_music)),
                SettingsChoice(SongShareLink.SONG_LINK.name, stringResource(Res.string.song_link)),
            )
        group("sharing", stringResource(Res.string.share)) {
            choice(
                id = "songShareLink",
                title = stringResource(Res.string.song_share_link),
                valueLabel = songShareLinkChoices.firstOrNull { it.id == settings.songShareLink }?.label,
                choices = songShareLinkChoices,
                selectedChoiceId = settings.songShareLink,
                description = stringResource(Res.string.song_share_link_description),
            ) { settings.songShareLink = it }
        }
        group(
            "autoPlaylists",
            stringResource(Res.string.appearance_auto_playlists),
            description = stringResource(Res.string.settings_auto_playlist_summary),
        ) {
            switch(
                "showLiked",
                stringResource(Res.string.appearance_show_liked_playlist),
                checked = settings.showLikedPlaylist,
            ) {
                settings.showLikedPlaylist = it
            }
            switch(
                "showDownloaded",
                stringResource(Res.string.appearance_show_downloaded_playlist),
                checked = settings.showDownloadedPlaylist,
            ) {
                settings.showDownloadedPlaylist = it
            }
            switch(
                "showTop",
                stringResource(Res.string.appearance_show_top_playlist),
                checked = settings.showTopPlaylist,
            ) {
                settings.showTopPlaylist = it
            }
            switch(
                "showUploaded",
                stringResource(Res.string.appearance_show_uploaded_playlist),
                checked = settings.showUploadedPlaylist,
            ) {
                settings.showUploadedPlaylist = it
            }
            switch(
                "showCached",
                stringResource(Res.string.appearance_show_cached_playlist),
                checked = settings.showCachedPlaylist,
            ) {
                settings.showCachedPlaylist = it
            }
        }
        if (host.homeSections.isNotEmpty()) {
            group(
                id = "homeSections",
                title = stringResource(Res.string.settings_home_sections),
                description = stringResource(Res.string.settings_home_sections_description),
            ) {
                host.homeSections.forEach { section ->
                    switch(
                        id = "homeSection:${section.id}",
                        title = section.title,
                        description = section.description,
                        checked = section.visible,
                    ) { visible -> host.onHomeSectionVisibilityChanged(section.preferenceKey, visible) }
                }
            }
        }
    }
}

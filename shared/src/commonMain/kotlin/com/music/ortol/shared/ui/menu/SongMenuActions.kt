package com.music.ortol.shared.ui.menu

import androidx.compose.runtime.Composable
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.add_to_playlist
import com.music.ortol.shared.generated.resources.adjust_audio_equalizer
import com.music.ortol.shared.generated.resources.allow_song_to_be_liked_again
import com.music.ortol.shared.generated.resources.block_artist
import com.music.ortol.shared.generated.resources.dislike_song
import com.music.ortol.shared.generated.resources.dislike_this_song_on_youtube_music
import com.music.ortol.shared.generated.resources.equalizer
import com.music.ortol.shared.generated.resources.listen_together
import com.music.ortol.shared.generated.resources.playback_speed
import com.music.ortol.shared.generated.resources.remove_dislike
import com.music.ortol.shared.generated.resources.share
import com.music.ortol.shared.generated.resources.start_radio
import com.music.ortol.shared.generated.resources.suggest_to_host
import com.music.ortol.shared.generated.resources.tempo_and_pitch
import com.music.ortol.shared.generated.resources.view_album
import com.music.ortol.shared.generated.resources.view_podcast
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.ui.LocalIsTv
import com.music.ortol.shared.ui.components.PlayerMenuAction
import com.music.ortol.shared.ui.icons.OrtolIcons
import org.jetbrains.compose.resources.stringResource

@Composable
fun songPrimaryActions(
    onDismiss: () -> Unit,
    isGuest: Boolean = false,
    onStartRadio: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onAltShare: (() -> Unit)? = null,
    playbackEnabled: Boolean = true,
): List<PlayerMenuAction> =
    listOfNotNull(
        onStartRadio?.takeUnless { isGuest }?.let {
            action(OrtolIcons.Outlined.Sensors, stringResource(Res.string.start_radio), onDismiss, it).copy(enabled = playbackEnabled)
        },
        onAddToPlaylist?.let {
            PlayerMenuAction(OrtolIcons.AutoMirrored.Outlined.PlaylistAdd, stringResource(Res.string.add_to_playlist), onClick = it)
        },
        onShare?.takeUnless { LocalIsTv.current }?.let {
            action(OrtolIcons.Outlined.Share, stringResource(Res.string.share), onDismiss, it, onLongClick = onAltShare)
        },
    )

@Composable
fun dislikeMenuAction(
    isDisliked: Boolean,
    onDismiss: () -> Unit,
    onDislike: (() -> Unit)?,
    showDescription: Boolean = false,
): PlayerMenuAction? =
    onDislike?.let {
        action(
            if (isDisliked) OrtolIcons.Filled.ThumbDown else OrtolIcons.Outlined.ThumbDown,
            stringResource(if (isDisliked) Res.string.remove_dislike else Res.string.dislike_song),
            onDismiss,
            it,
            description =
                if (showDescription) {
                    stringResource(
                        if (isDisliked) Res.string.allow_song_to_be_liked_again else Res.string.dislike_this_song_on_youtube_music,
                    )
                } else {
                    null
                },
        )
    }

@Composable
fun blockArtistMenuAction(
    onDismiss: () -> Unit,
    onBlockArtist: (() -> Unit)?,
    description: String? = null,
): PlayerMenuAction? =
    onBlockArtist?.let {
        action(OrtolIcons.Outlined.Block, stringResource(Res.string.block_artist), onDismiss, it, description)
    }

@Composable
fun albumNavigationMenuAction(
    onDismiss: () -> Unit,
    onGoToAlbum: (() -> Unit)?,
    description: String? = null,
    isPodcast: Boolean = false,
): PlayerMenuAction? =
    onGoToAlbum?.let {
        action(
            OrtolIcons.Outlined.Album,
            stringResource(if (isPodcast) Res.string.view_podcast else Res.string.view_album),
            onDismiss,
            it,
            description,
        )
    }

@Composable
fun suggestToHostMenuAction(
    onDismiss: () -> Unit,
    onSuggest: () -> Unit,
): PlayerMenuAction =
    action(OrtolIcons.AutoMirrored.Outlined.QueueMusic, stringResource(Res.string.suggest_to_host), onDismiss, onSuggest)

@Composable
fun listenTogetherMenuAction(
    onDismiss: () -> Unit,
    onNavigate: (() -> Unit)?,
): PlayerMenuAction? =
    onNavigate?.takeIf { Settings.shared.listenTogetherEnabled }?.let {
        action(OrtolIcons.Outlined.Group, stringResource(Res.string.listen_together), onDismiss, it)
    }

@Composable
fun equalizerMenuAction(
    onOpen: () -> Unit,
    showDescription: Boolean = true,
): PlayerMenuAction =
    PlayerMenuAction(
        OrtolIcons.Outlined.BarChart,
        stringResource(Res.string.equalizer),
        if (showDescription) stringResource(Res.string.adjust_audio_equalizer) else null,
        onClick = onOpen,
    )

@Composable
fun tempoPitchMenuAction(
    varispeed: Boolean,
    onOpen: () -> Unit,
): PlayerMenuAction =
    PlayerMenuAction(
        OrtolIcons.Outlined.Tune,
        stringResource(if (varispeed) Res.string.playback_speed else Res.string.tempo_and_pitch),
        onClick = onOpen,
    )

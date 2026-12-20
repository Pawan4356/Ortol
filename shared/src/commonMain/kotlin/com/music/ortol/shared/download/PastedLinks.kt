package com.music.ortol.shared.download

import com.metrolist.innertubex.utils.YouTubeUrlParser
import com.music.ortol.shared.api.musicvideo.MusicTrackResult
import com.music.ortol.shared.api.musicvideo.MusicVideoResolver
import com.music.ortol.shared.model.ArtistTiny
import com.music.ortol.shared.model.SongItem
import com.music.ortol.shared.state.GlobalYouTubeRepository
import com.music.ortol.shared.utils.parseYouTubeUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val urlInText = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

/**
 * Finds a YouTube / YouTube Music link in pasted or shared text. Share sheets often send
 * "Song title https://youtu.be/…", so every URL in the text is tried before the whole text.
 */
fun findYouTubeLink(text: String): YouTubeUrlParser.ParsedUrl? {
    val candidates =
        urlInText
            .findAll(text)
            .map { it.value.trimEnd('.', ',', ';', ')', ']', '"', '\'') }
            .toList() + text.trim()
    return candidates.firstNotNullOfOrNull { candidate -> runCatching { parseYouTubeUrl(candidate) }.getOrNull() }
}

/** A pasted song link, resolved for the "Download from link" dialog. */
data class PastedSong(
    val song: SongItem,
    // The music video that was pasted, when it was swapped for its studio track.
    val matchedFromVideo: SongItem? = null,
)

/** Song links waiting for the "Download from link" dialog, which each app hosts at its root. */
object PastedLinkRequests {
    private val _pendingVideoId = MutableStateFlow<String?>(null)
    val pendingVideoId: StateFlow<String?> = _pendingVideoId.asStateFlow()

    fun openVideo(videoId: String) {
        _pendingVideoId.value = videoId
    }

    fun clear() {
        _pendingVideoId.value = null
    }
}

/**
 * Resolves a pasted video id to clean song metadata. Official music videos are swapped for
 * their studio track (no intro or skits) using Metrolist's music-video matcher.
 */
suspend fun resolvePastedSong(
    videoId: String,
    musicVideoResolver: MusicVideoResolver?,
): PastedSong? {
    val repository = GlobalYouTubeRepository.instance
    val video =
        repository.getSongMetadata(videoId)
            ?: repository.getSongPlayerInformation(videoId)?.let { info ->
                SongItem(
                    id = videoId,
                    title = info.title ?: videoId,
                    thumbnail = info.thumbnail,
                    artists = listOfNotNull(info.artist?.let { ArtistTiny(id = null, name = it) }),
                    album = null,
                    duration = info.durationSeconds,
                    musicVideoType = info.musicVideoType,
                )
            }
            ?: return null
    val match =
        try {
            musicVideoResolver?.resolveMusicTrack(video)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    return if (match is MusicTrackResult.Found && match.song.id != video.id) {
        PastedSong(song = match.song, matchedFromVideo = video)
    } else {
        PastedSong(song = video)
    }
}

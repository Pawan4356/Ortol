/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.sync

/**
 * Items deleted on this device. They stay private to it and stop the next sync from bringing them back.
 * Downloading a song again (or clearing the list in settings) removes it from here.
 */
data class DoNotResync(
    val trackIds: Set<String> = emptySet(),
    val playlistIds: Set<String> = emptySet(),
) {
    companion object {
        val EMPTY = DoNotResync()
    }
}

/** What this device should fetch and change after comparing its manifest with a peer's. */
data class SyncPlan(
    /** Peer tracks to download, in the order they should be fetched. */
    val tracksToPull: List<SyncTrack>,
    /** Playlists that exist only on the peer. */
    val playlistsToCreate: List<SyncPlaylist>,
    /** Playlists both devices have, where the peer's copy is newer and replaces ours. */
    val playlistsToReplace: List<SyncPlaylist>,
) {
    val isEmpty: Boolean get() = tracksToPull.isEmpty() && playlistsToCreate.isEmpty() && playlistsToReplace.isEmpty()
    val bytesToPull: Long get() = tracksToPull.sumOf { it.size }
}

/**
 * Computes the one-way half of a two-way sync: what [local] takes from [remote]. Each side runs it
 * against the other's manifest, so both end up with the union of both libraries.
 *
 * - Tracks match by videoId. A peer track missing here is pulled unless it is in [doNotResync].
 * - A playlist only the peer has is copied unless it is in [doNotResync] or filtered out by [syncPlaylist].
 * - A playlist both have takes the copy edited most recently. Equal times with different contents fall
 *   back to the higher deviceId's copy, so both devices settle on the same one.
 * - Songs in an adopted playlist that are missing here are pulled too, when the peer has them.
 * - With [pullAllTracks] off, only songs in the peer's synced playlists are pulled, not its whole download list.
 */
fun planSync(
    local: LibraryManifest,
    remote: LibraryManifest,
    doNotResync: DoNotResync = DoNotResync.EMPTY,
    pullAllTracks: Boolean = true,
    syncPlaylist: (SyncPlaylist) -> Boolean = { true },
): SyncPlan {
    require(local.deviceId != remote.deviceId) { "Cannot sync a device with itself" }
    val localTrackIds = local.tracks.mapTo(HashSet()) { it.videoId }
    val remoteTracks = remote.tracks.filter { it.isValid() }.associateBy { it.videoId }
    val localPlaylists = local.playlists.associateBy { it.id }

    val created = mutableListOf<SyncPlaylist>()
    val replaced = mutableListOf<SyncPlaylist>()
    val kept = mutableListOf<SyncPlaylist>()
    for (theirs in remote.playlists.distinctBy { it.id }) {
        if (!syncPlaylist(theirs)) continue
        val ours = localPlaylists[theirs.id]
        when {
            ours == null -> if (theirs.id !in doNotResync.playlistIds) created += theirs
            ours.sameContentAs(theirs) -> kept += theirs
            remoteWins(ours, local.deviceId, theirs, remote.deviceId) -> replaced += theirs
            else -> kept += ours
        }
    }

    val wanted = LinkedHashSet<String>()
    // Playlist songs first, so an adopted playlist fills in before the rest of the library.
    (created + replaced).forEach { playlist -> wanted += playlist.trackIds }
    if (pullAllTracks) {
        remote.tracks.sortedByDescending { it.addedAt }.forEach { wanted += it.videoId }
    } else {
        kept.forEach { playlist -> wanted += playlist.trackIds }
    }
    val pull =
        wanted.mapNotNull { id ->
            remoteTracks[id]?.takeIf { id !in localTrackIds && id !in doNotResync.trackIds }
        }
    return SyncPlan(pull, created, replaced)
}

private fun SyncTrack.isValid(): Boolean = videoId.isNotBlank() && sha256.length == 64 && size > 0L

private fun SyncPlaylist.sameContentAs(other: SyncPlaylist): Boolean = name == other.name && trackIds == other.trackIds

private fun remoteWins(
    ours: SyncPlaylist,
    localDeviceId: String,
    theirs: SyncPlaylist,
    remoteDeviceId: String,
): Boolean =
    when {
        theirs.updatedAt != ours.updatedAt -> theirs.updatedAt > ours.updatedAt
        else -> remoteDeviceId > localDeviceId
    }

private const val SYNCED_LIKES_PREFIX = "LP_SYNCLIKED_"

/** True for a "Liked on <device>" playlist made from another device's liked songs. */
fun isSyncedLikesPlaylist(playlistId: String?): Boolean = playlistId?.startsWith(SYNCED_LIKES_PREFIX) == true

/**
 * The peer's liked songs as a playlist this device keeps apart from its own likes. Its id contains '_', so
 * it is never sent back as an ordinary playlist. Null when the peer shares no likes.
 */
fun syncedLikesPlaylist(
    remote: LibraryManifest,
    name: String,
): SyncPlaylist? {
    if (remote.likedTrackIds.isEmpty()) return null
    val safeId = remote.deviceId.filter { it.isLetterOrDigit() || it == '-' }.ifBlank { return null }
    return SyncPlaylist(
        id = SYNCED_LIKES_PREFIX + safeId,
        name = name,
        trackIds = remote.likedTrackIds.distinct(),
        updatedAt = remote.updatedAt,
        originDeviceId = remote.deviceId,
    )
}

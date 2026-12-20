package com.music.ortol.shared.settings

import com.music.ortol.shared.model.CollectionSort
import com.music.ortol.shared.model.PlaylistSongSort
import com.music.ortol.shared.model.SortDirection
import kotlinx.serialization.Serializable

@Serializable
data class SavedPlaylistSongSorting(
    val sort: PlaylistSongSort,
    val direction: SortDirection,
)

@Serializable
data class SavedPlaylistCollectionSorting(
    val sort: CollectionSort,
    val direction: SortDirection,
)

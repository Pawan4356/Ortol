package com.music.ortol.shared.db

fun interface OfflineSongAvailability {
    suspend fun songIds(): Set<String>
}

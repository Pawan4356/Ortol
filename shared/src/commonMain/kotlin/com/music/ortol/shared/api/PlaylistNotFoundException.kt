package com.music.ortol.shared.api

class PlaylistNotFoundException(
    val playlistId: String,
) : Exception()

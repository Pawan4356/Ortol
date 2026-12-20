package com.music.ortol.shared.listentogether.network

import com.music.ortol.listentogether.codec.MessageCodec

internal actual fun createListenTogetherMessageCodec(): ListenTogetherMessageCodec = MessageCodec()

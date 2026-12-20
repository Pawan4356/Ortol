package com.music.ortol.shared.network

import io.ktor.client.HttpClient

expect fun createHttpClient(): HttpClient

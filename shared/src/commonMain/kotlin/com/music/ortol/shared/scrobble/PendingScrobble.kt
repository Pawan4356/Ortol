package com.music.ortol.shared.scrobble

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import kotlinx.serialization.Serializable

// Scrobbling is removed. This entity only keeps the `pending_scrobble` table in the Room schema
// until the Phase 2 database cleanup drops it in a migration.
@Serializable
enum class ScrobbleProvider { LAST_FM, LISTEN_BRAINZ, SONOSPHERE, TEAL }

@Serializable
@Entity(tableName = "pending_scrobble")
data class PendingScrobble(
    @PrimaryKey val id: String,
    val provider: ScrobbleProvider,
    val account: String,
    val track: String,
    val artist: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val duration: Long? = null,
    val timestamp: Long,
    val attemptCount: Int = 0,
    val nextAttemptAtMs: Long = 0L,
)

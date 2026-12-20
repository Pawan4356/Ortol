package com.music.ortol.shared.backup

import com.music.ortol.shared.constants.ArtistNameAliasesJsonKey
import com.music.ortol.shared.settings.ArtistNameAliases
import com.music.ortol.shared.settings.PortableSetting
import com.music.ortol.shared.settings.PortableSettings
import com.music.ortol.shared.settings.SettingType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

fun PortableSettings?.withLegacyArtistNameAliases(serialized: String): PortableSettings {
    val aliases = ArtistNameAliases.deserialize(serialized)
    val settings = this ?: PortableSettings(entries = emptyList())
    return settings.copy(
        entries =
            settings.entries.filterNot { it.key == ArtistNameAliasesJsonKey } +
                PortableSetting(ArtistNameAliasesJsonKey, SettingType.STRING, Json.encodeToString(aliases)),
    )
}

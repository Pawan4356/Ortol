package com.music.ortol.shared.settings

import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopSecretStoreTest {
    @Test
    fun newerFallbackSecretsOverrideRecoveredSecureValues() {
        val secure =
            Properties().apply {
                setProperty("innerTubeCookie", "old-cookie")
                setProperty("secureOnly", "retained")
            }
        val fallback = Properties().apply { setProperty("innerTubeCookie", "new-cookie") }

        mergeFallbackSecrets(secure, fallback)

        assertEquals("new-cookie", secure.getProperty("innerTubeCookie"))
        assertEquals("retained", secure.getProperty("secureOnly"))
    }
}

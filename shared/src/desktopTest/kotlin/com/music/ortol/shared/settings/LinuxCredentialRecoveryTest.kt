package com.music.ortol.shared.settings

import com.music.ortol.shared.auth.invalidateYouTubeSession
import com.music.ortol.shared.deviceconnect.AccountIdentity
import com.music.ortol.shared.deviceconnect.DevicePairStore
import com.music.ortol.shared.state.GlobalInnerTube
import com.music.ortol.shared.utils.LogBridge
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinuxCredentialRecoveryTest {
    @Test
    fun startupLoadFailuresReachTheLoggerWithoutCredentialOutput() {
        val root = createTempDirectory("ortol-credential-log").toFile()
        val previousSink = LogBridge.sink
        try {
            LogBridge.sink = null
            LinuxSecretServiceStore(
                File(root, "secrets.properties"),
                secretToolPath = "secret-tool",
                runCommand = { _, _ -> CredentialCommandResult(2, "fake-secret-output", "fake-secret-error") },
            )
            val messages = mutableListOf<String>()
            LogBridge.sink = { level, tag, message, _ -> messages += "$level $tag $message" }
            flushDesktopCredentialWarnings()
            assertTrue(messages.any { it.contains("WARN DesktopCredentials Credential load failed") })
            assertFalse(messages.any { it.contains("fake-secret") })
        } finally {
            LogBridge.sink = previousSink
            root.deleteRecursively()
        }
    }

    private class Service {
        var payload = "innerTubeCookie=SAPISID=stored\nvisitorData=stored-visitor\nlastFmSession=stored-lastfm\n"
        var failure: String? = "locked"
        var failWrites = false
        var storedPayload: (String) -> String = { it }
        var beforeCommand: (String) -> Unit = {}
        val writes = mutableListOf<String>()

        fun command(
            command: List<String>,
            input: String,
        ): CredentialCommandResult {
            beforeCommand(command[1])
            return when {
                command.first() == "dbus-send" -> {
                    CredentialCommandResult(0, "array [ ] array [ object path \"/locked/item\" ]", "")
                }

                command[1] == "lookup" -> {
                    when (failure) {
                        "locked" -> CredentialCommandResult(1, "", "")
                        "timeout" -> throw IllegalStateException("timeout")
                        "absent" -> CredentialCommandResult(1, "", "No service")
                        "invalid" -> CredentialCommandResult(0, "innerTubeCookie=\\uXYZW", "")
                        else -> CredentialCommandResult(0, payload, "")
                    }
                }

                command[1] == "store" -> {
                    if (failWrites) return CredentialCommandResult(1, "", "locked")
                    writes += input
                    payload = storedPayload(input)
                    CredentialCommandResult(0, "", "")
                }

                else -> {
                    error("Unexpected command")
                }
            }
        }

        fun store(file: File) = LinuxSecretServiceStore(file, secretToolPath = "secret-tool", runCommand = ::command)
    }

    @Test
    fun restoredSessionsRemainAvailableWhenKeyringSyncFails() {
        for (lockedAtStartup in listOf(false, true)) {
            for (truncate in listOf(false, true)) {
                val root = createTempDirectory("ortol-restored-sync-failure").toFile()
                try {
                    val service =
                        Service().apply {
                            failure = if (lockedAtStartup) "locked" else null
                            payload += "discordAccessToken=stored-discord\nspotifySession=stored-spotify\nlyricsDeepLApiKey=stored-deepl\n"
                            failWrites = !truncate
                            if (truncate) storedPayload = { it.lineSequence().first() }
                        }
                    val file = File(root, "secrets.properties").apply { writeText("visitorData=pending-visitor\n") }
                    val store = service.store(file)
                    val backing = DesktopFileSettings(File(root, "settings.properties"), migratedProperties(), store)
                    val settings = Settings(backing)
                    if (lockedAtStartup) {
                        assertTrue(settings.credentialsPending)
                        service.failure = null
                        assertEquals(true, backing.recoverSecrets(settings::finishPendingSecretMigrations))
                        settings.refreshStoredValues()
                    }
                    assertFalse(settings.credentialsPending)
                    assertEquals("SAPISID=stored", settings.innerTubeCookie)
                    assertEquals("stored-lastfm", settings.lastFmSession)
                    assertEquals("stored-spotify", settings.spotifySession)
                    assertEquals("stored-deepl", settings.lyricsDeepLApiKey)
                    assertEquals("pending-visitor", settings.visitorData)
                    assertTrue(store.needsSync)
                    assertTrue(file.exists())
                    val restarted = service.store(file)
                    assertFalse(restarted.isPending)
                    assertEquals(store.snapshot(), restarted.snapshot())
                    service.failWrites = false
                    service.storedPayload = { it }
                    assertTrue(restarted.recover())
                    assertFalse(file.exists())
                } finally {
                    root.deleteRecursively()
                }
            }
        }
    }

    @Test
    fun successfulStoreWithTruncatedOrStaleLookupKeepsPendingTranslatorKeysAcrossRestart() {
        for (truncate in listOf(true, false)) {
            val root = createTempDirectory("ortol-read-back").toFile()
            try {
                val service = Service().apply { failure = null }
                val original = service.payload
                service.storedPayload = { if (truncate) it.lineSequence().first() else original }
                val file = File(root, "secrets.properties")
                val store = service.store(file)
                store.update {
                    put("lyricsDeepLApiKey", "fake-deepl")
                    put("lyricsAiApiKeys", "{\"provider\":\"fake-ai\"}")
                }
                assertFalse(store.recover())
                assertTrue(file.exists())
                val restarted = service.store(file)
                assertEquals("fake-deepl", restarted.get("lyricsDeepLApiKey"))
                assertEquals("{\"provider\":\"fake-ai\"}", restarted.get("lyricsAiApiKeys"))
                assertEquals("stored-lastfm", restarted.get("lastFmSession"))
                assertEquals("SAPISID=stored", restarted.get("innerTubeCookie"))
                assertTrue(file.exists())
                service.storedPayload = { it }
                assertTrue(restarted.recover())
                assertFalse(file.exists())
                assertEquals(restarted.snapshot(), service.store(file).snapshot())
            } finally {
                root.deleteRecursively()
            }
        }
    }

    @Test
    fun failedReadsNeverReplaceUnreadCredentialsAndPartialWritesSurviveRestart() {
        for (failure in listOf("locked", "timeout", "absent", "invalid")) {
            val root = createTempDirectory("ortol-read-failure").toFile()
            try {
                val service = Service().apply { this.failure = failure }
                val file = File(root, "secrets.properties")
                val store = service.store(file)
                assertTrue(store.isPending)
                store.put("visitorData", "new-visitor")
                assertFalse(store.recover())
                assertTrue(service.writes.isEmpty())
                val restarted = service.store(file)
                assertTrue(restarted.isPending)
                assertEquals("new-visitor", restarted.get("visitorData"))
                service.failure = null
                assertTrue(restarted.recover())
                assertEquals("SAPISID=stored", restarted.get("innerTubeCookie"))
                assertEquals("stored-lastfm", restarted.get("lastFmSession"))
                assertEquals("new-visitor", restarted.get("visitorData"))
                assertFalse(file.exists())
                assertEquals(restarted.snapshot(), service.store(file).snapshot())
            } finally {
                root.deleteRecursively()
            }
        }
    }

    @Test
    fun missingToolIsRetriedAndNewLoginWinsOverStoredAccount() {
        val root = createTempDirectory("ortol-missing-tool").toFile()
        try {
            val service = Service().apply { failure = null }
            var tool: String? = null
            val file = File(root, "secrets.properties")
            val store = LinuxSecretServiceStore(file, null, service::command, findSecretTool = { tool })
            assertTrue(store.isPending)
            store.update {
                put("innerTubeCookie", "SAPISID=new")
                put("innerTubeAuthUser", "2")
                put("visitorData", "new-visitor")
            }
            assertFalse(store.recover())
            tool = "secret-tool"
            assertTrue(store.recover())
            assertEquals("SAPISID=new", store.get("innerTubeCookie"))
            assertEquals("2", store.get("innerTubeAuthUser"))
            assertEquals("stored-lastfm", store.get("lastFmSession"))
            assertEquals(store.snapshot(), service.store(file).snapshot())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun onlyConfirmedAbsenceAllowsANewEmptyStore() {
        val root = createTempDirectory("ortol-empty-keyring").toFile()
        try {
            var search = CredentialCommandResult(1, "", "no service")
            val store =
                LinuxSecretServiceStore(
                    File(root, "secrets.properties"),
                    "secret-tool",
                    runCommand = { command, _ ->
                        when {
                            command.last() == "string:Collections" -> CredentialCommandResult(0, "variant array [ ]", "")
                            command.first() == "dbus-send" -> search
                            else -> CredentialCommandResult(1, "", "")
                        }
                    },
                )
            assertTrue(store.isPending)
            search = CredentialCommandResult(0, "array [ ] array [ ]", "")
            assertTrue(store.recover())
            assertFalse(store.isPending)
            assertTrue(store.keys().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun emptySearchCannotHideALockedCollection() {
        val root = createTempDirectory("ortol-locked-collection").toFile()
        try {
            var locked = true
            val store =
                LinuxSecretServiceStore(
                    File(root, "secrets.properties"),
                    "secret-tool",
                    runCommand = { command, _ ->
                        when {
                            command[1] == "lookup" -> {
                                CredentialCommandResult(1, "", "")
                            }

                            command.last() == "string:Collections" -> {
                                CredentialCommandResult(
                                    0,
                                    "variant array [ object path \"/collection/login\" ]",
                                    "",
                                )
                            }

                            command.last() == "string:Locked" -> {
                                CredentialCommandResult(0, "variant boolean $locked", "")
                            }

                            else -> {
                                CredentialCommandResult(0, "array [ ] array [ ]", "")
                            }
                        }
                    },
                )
            assertTrue(store.isPending)
            assertFalse(store.recover())
            locked = false
            assertTrue(store.recover())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun removalsAndClearWhileLockedDoNotResurrectSecretsAfterRestart() {
        for (clear in listOf(false, true)) {
            val root = createTempDirectory("ortol-credential-removal").toFile()
            try {
                val service = Service()
                val file = File(root, "secrets.properties")
                val store = service.store(file)
                if (clear) store.clear() else store.remove("innerTubeCookie")
                store.put("visitorData", "after-removal")
                val restarted = service.store(file)
                service.failure = null
                assertTrue(restarted.recover())
                assertNull(restarted.get("innerTubeCookie"))
                assertEquals(if (clear) null else "stored-lastfm", restarted.get("lastFmSession"))
                assertEquals("after-removal", restarted.get("visitorData"))
                assertEquals(restarted.snapshot(), service.store(file).snapshot())
            } finally {
                root.deleteRecursively()
            }
        }
    }

    @Test
    fun writesDuringLookupStoreAndMigrationAreNonblockingDurableAndReplayedInOrder() {
        for (blockedCommand in listOf("lookup", "store", "migration")) {
            val root = createTempDirectory("ortol-recovery-race").toFile()
            val executor = Executors.newFixedThreadPool(2)
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            try {
                val service = Service()
                val file = File(root, "secrets.properties")
                val store = service.store(file)
                val settings = DesktopFileSettings(File(root, "settings.properties"), migratedProperties(), store)
                settings.putString("visitorData", "before-recovery")
                service.failure = null
                service.beforeCommand = {
                    if (it == blockedCommand) {
                        started.countDown()
                        check(release.await(60, TimeUnit.SECONDS))
                    }
                }
                val recovering =
                    executor.submit<Boolean?> {
                        settings.recoverSecrets {
                            if (blockedCommand == "migration") {
                                started.countDown()
                                check(release.await(60, TimeUnit.SECONDS))
                            }
                        }
                    }
                assertTrue(started.await(5, TimeUnit.SECONDS))
                executor
                    .submit {
                        settings.applyBatch(
                            listOf(
                                PortableSetting("innerTubeCookie", SettingType.STRING, "SAPISID=first-login"),
                                PortableSetting("innerTubeAuthUser", SettingType.STRING, "1"),
                            ),
                            emptySet(),
                        )
                        settings.remove("innerTubeCookie")
                        settings.applyBatch(
                            listOf(
                                PortableSetting("innerTubeCookie", SettingType.STRING, "SAPISID=second-login"),
                                PortableSetting("innerTubeAuthUser", SettingType.STRING, "2"),
                            ),
                            emptySet(),
                        )
                        settings.putString("visitorData", "latest-visitor")
                        assertEquals("SAPISID=second-login", settings.getStringOrNull("innerTubeCookie"))
                        assertTrue(file.readText().contains("SAPISID\\=second-login"))
                    }.get(30, TimeUnit.SECONDS)
                release.countDown()
                assertEquals(true, recovering.get(5, TimeUnit.SECONDS))
                val restarted = service.store(file)
                assertEquals("SAPISID=second-login", restarted.get("innerTubeCookie"))
                assertEquals("2", restarted.get("innerTubeAuthUser"))
                assertEquals("latest-visitor", restarted.get("visitorData"))
                assertEquals("stored-lastfm", restarted.get("lastFmSession"))
                assertEquals(restarted.snapshot(), store.snapshot())
            } finally {
                release.countDown()
                executor.shutdownNow()
                executor.awaitTermination(5, TimeUnit.SECONDS)
                root.deleteRecursively()
            }
        }
    }

    @Test
    fun serviceFailureAfterSuccessfulStartupRetainsWritesAcrossRestart() =
        runBlocking {
            withTimeout(5_000) {
                val root = createTempDirectory("ortol-write-failure").toFile()
                try {
                    val service = Service().apply { failure = null }
                    val file = File(root, "secrets.properties")
                    val store = service.store(file)
                    service.failWrites = true
                    val syncing =
                        async(start = CoroutineStart.UNDISPATCHED) {
                            store.awaitPendingChanges()
                            store.recover()
                        }
                    store.put("innerTubeCookie", "SAPISID=new")
                    assertFalse(syncing.await())
                    assertEquals("SAPISID=new", store.get("innerTubeCookie"))
                    val restarted = service.store(file)
                    assertFalse(restarted.isPending)
                    service.failWrites = false
                    assertTrue(restarted.recover())
                    assertEquals("SAPISID=new", restarted.get("innerTubeCookie"))
                    assertEquals("stored-lastfm", restarted.get("lastFmSession"))
                    val nextSync =
                        async(start = CoroutineStart.UNDISPATCHED) {
                            restarted.awaitPendingChanges()
                            restarted.recover()
                        }
                    restarted.put("lastFmSession", "updated-lastfm")
                    assertTrue(nextSync.await())
                    assertEquals(restarted.snapshot(), service.store(file).snapshot())
                    assertEquals("updated-lastfm", service.store(file).get("lastFmSession"))
                } finally {
                    root.deleteRecursively()
                }
            }
        }

    @Test
    fun failedLocalCommitKeepsThePersistedAndRuntimeSession() {
        val root = createTempDirectory("ortol-local-write-failure").toFile()
        val previous = GlobalInnerTube.instance.sessionSnapshot()
        try {
            val service = Service().apply { failure = null }
            val file = File(root, "secrets.properties")
            val store = service.store(file)
            val settings = Settings(DesktopFileSettings(File(root, "settings.properties"), migratedProperties(), store))
            Settings.replaceSharedForTest(settings)
            GlobalInnerTube.instance.replaceSession("SAPISID=stored", "stored-visitor", "sync", "1", true)
            val before = GlobalInnerTube.instance.sessionSnapshot()
            if (file.exists()) assertTrue(file.delete())
            assertTrue(file.mkdir())
            File(file, "cannot-replace-directory").writeText("test")
            assertFailsWith<Exception> { invalidateYouTubeSession(GlobalInnerTube.instance) }
            assertEquals(before, GlobalInnerTube.instance.sessionSnapshot())
            assertEquals("SAPISID=stored", settings.innerTubeCookie)
            assertEquals("SAPISID=stored", store.get("innerTubeCookie"))
        } finally {
            GlobalInnerTube.instance.replaceSession(
                previous.cookie,
                previous.visitorData,
                previous.dataSyncId,
                previous.authUser,
                previous.useLoginForBrowse,
            )
            Settings.replaceSharedForTest(null)
            root.deleteRecursively()
        }
    }

    @Test
    fun accountIdentityRemainsUnresolvedWhileCredentialsArePending() {
        val root = createTempDirectory("ortol-pending-account-identity").toFile()
        try {
            val service =
                Service().apply {
                    failure = "locked"
                    payload = "innerTubeCookie=SAPISID=stored\ndataSyncId=personal-user\n"
                }
            val store = service.store(File(root, "secrets.properties"))
            val backing = DesktopFileSettings(File(root, "settings.properties"), migratedProperties(), store)
            val settings = Settings(backing)
            Settings.replaceSharedForTest(settings)

            assertTrue(settings.credentialsPending)
            val pendingIdentity = AccountIdentity.snapshot()
            assertFalse(pendingIdentity.resolved)
            assertFalse(pendingIdentity.anonymous)

            val pairStore = DevicePairStore(settings)
            assertFailsWith<IllegalArgumentException> {
                pairStore.save(
                    peerDeviceId = "peer-pending",
                    peerDeviceName = "Phone",
                    peerModel = "Pixel",
                    identity = pendingIdentity,
                    secret = ByteArray(32) { 1 },
                )
            }

            service.failure = null
            assertEquals(true, backing.recoverSecrets(settings::finishPendingSecretMigrations))
            settings.refreshStoredValues()

            assertFalse(settings.credentialsPending)
            val recoveredIdentity = AccountIdentity.snapshot()
            assertTrue(recoveredIdentity.resolved)
            assertFalse(recoveredIdentity.anonymous)
            assertEquals(AccountIdentity.accountFingerprint("personal-user"), recoveredIdentity.fingerprint)
        } finally {
            Settings.replaceSharedForTest(null)
            root.deleteRecursively()
        }
    }

    @Test
    fun fallbackCredentialsDeferPairingAndPreserveKeyringGrantsUntilRecovery() {
        val root = createTempDirectory("ortol-pending-fallback-grants").toFile()
        try {
            val seedSettings = Settings(MapSettings())
            seedSettings.innerTubeCookie = "SAPISID=stored"
            seedSettings.dataSyncId = "personal-user"
            Settings.replaceSharedForTest(seedSettings)
            val storedIdentity = AccountIdentity.snapshot()
            DevicePairStore(seedSettings).save(
                peerDeviceId = "peer-existing",
                peerDeviceName = "Existing Phone",
                peerModel = "Pixel",
                identity = storedIdentity,
                secret = ByteArray(32) { 7 },
            )
            val storedPairsJson = seedSettings.deviceConnectPairedDevices
            val keyringPayload =
                Properties().apply {
                    setProperty("innerTubeCookie", "SAPISID=stored")
                    setProperty("dataSyncId", "personal-user")
                    setProperty("deviceConnectPairedDevices", storedPairsJson)
                }
            val payloadOut = ByteArrayOutputStream()
            keyringPayload.store(payloadOut, null)

            val secretsFile =
                File(root, "secrets.properties").apply {
                    writeText("innerTubeCookie=SAPISID=stored\ndataSyncId=personal-user\n")
                }
            val service =
                Service().apply {
                    failure = "locked"
                    payload = payloadOut.toString(Charsets.UTF_8)
                }
            val store = service.store(secretsFile)
            val backing = DesktopFileSettings(File(root, "settings.properties"), migratedProperties(), store)
            val settings = Settings(backing)
            Settings.replaceSharedForTest(settings)

            assertTrue(settings.credentialsPending)
            val pendingIdentity = AccountIdentity.snapshot()
            assertFalse(pendingIdentity.resolved)
            assertFalse(pendingIdentity.anonymous)

            val pairStore = DevicePairStore(settings)
            assertFailsWith<IllegalArgumentException> {
                pairStore.save(
                    peerDeviceId = "peer-while-pending",
                    peerDeviceName = "Phone",
                    peerModel = "Pixel",
                    identity = pendingIdentity,
                    secret = ByteArray(32) { 2 },
                )
            }
            assertFailsWith<IllegalStateException> {
                pairStore.save(
                    peerDeviceId = "peer-while-pending",
                    peerDeviceName = "Phone",
                    peerModel = "Pixel",
                    identity = storedIdentity,
                    secret = ByteArray(32) { 2 },
                )
            }

            service.failure = null
            assertEquals(true, backing.recoverSecrets(settings::finishPendingSecretMigrations))
            settings.refreshStoredValues()

            assertFalse(settings.credentialsPending)
            val recoveredIdentity = AccountIdentity.snapshot()
            assertTrue(recoveredIdentity.resolved)
            assertEquals(listOf("peer-existing"), pairStore.pairsFor(recoveredIdentity).map { it.peerDeviceId })

            pairStore.save(
                peerDeviceId = "peer-after-recovery",
                peerDeviceName = "Tablet",
                peerModel = "Pixel Tablet",
                identity = recoveredIdentity,
                secret = ByteArray(32) { 3 },
            )
            assertEquals(
                setOf("peer-existing", "peer-after-recovery"),
                pairStore.pairsFor(recoveredIdentity).map { it.peerDeviceId }.toSet(),
            )
        } finally {
            Settings.replaceSharedForTest(null)
            root.deleteRecursively()
        }
    }

    private fun migratedProperties() =
        Properties().apply {
            setProperty("desktopLegacySecretCleanupV2", "true")
            setProperty("desktopLegacyPreferencesMigrated", "true")
            setProperty("desktopAutoCacheDefaultEnabledV1", "true")
        }
}

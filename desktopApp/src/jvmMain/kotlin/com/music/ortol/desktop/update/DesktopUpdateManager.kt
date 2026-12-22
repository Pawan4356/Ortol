/**
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.desktop.update

import com.music.ortol.shared.BuildConfig
import com.music.ortol.shared.network.sharedOkHttpClient
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.update.ReleaseVersion
import com.music.ortol.shared.utils.OsUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Request
import java.awt.Desktop
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Desktop updates from the `Pawan4356/Ortol` GitHub Releases. CI attaches `Ortol-linux-x64.AppImage` and
 * `Ortol-windows.zip` to every `v*` release.
 *
 * - Linux, running from the AppImage: the new AppImage is downloaded, verified against the release's SHA-256,
 *   swapped in place and started once this instance has exited.
 * - Windows (portable ZIP) and anything else: the verified ZIP is saved to Downloads and its folder opened, or
 *   the release page is opened when that is not possible.
 */
object DesktopUpdateManager {
    private const val API_BASE = "https://api.github.com/repos/Pawan4356/Ortol"
    internal const val RELEASES_URL = "$API_BASE/releases?per_page=30"
    private const val MAX_PACKAGE_BYTES = 1024L * 1024 * 1024
    private const val CACHE_SOURCE = "desktop-github-releases-ortol-v2"

    private val client = sharedOkHttpClient
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableDownloadProgress = MutableStateFlow<Int?>(null)
    val downloadProgress = mutableDownloadProgress.asStateFlow()

    @Volatile private var activeDownload: Call? = null

    data class RecoveryRelease(
        val tag: String,
        val assetDigest: String?,
        val version: String,
        val url: String,
        val inApp: Boolean,
    )

    suspend fun checkForRecovery(): Result<RecoveryRelease?> =
        withContext(Dispatchers.IO) {
            runCatching {
                findUpdate(getReleaseJson(RELEASES_URL), BuildConfig.APP_VERSION)?.let {
                    RecoveryRelease(it.tagName, it.asset?.digest, it.version, it.url, it.canInstall())
                }
            }
        }

    suspend fun check(): Result<List<GitHubDesktopRelease>> =
        withContext(Dispatchers.IO) {
            runCatching {
                Settings.shared.lastUpdateCheckAttemptTimestamp = System.currentTimeMillis()
                val releases = parseReleases(getReleaseJson(RELEASES_URL))
                currentCoroutineContext().ensureActive()
                Settings.shared.cachedUpdateReleasesJson = json.encodeToString(releases)
                Settings.shared.lastUpdateCheckTimestamp = System.currentTimeMillis()
                releases
            }.onFailure { if (it is CancellationException) throw it }
        }

    suspend fun cachedReleases(): List<GitHubDesktopRelease> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (Settings.shared.updateCacheSource != CACHE_SOURCE) {
                    Settings.shared.cachedUpdateReleasesJson = ""
                    Settings.shared.lastUpdateCheckTimestamp = 0L
                    Settings.shared.lastUpdateCheckAttemptTimestamp = 0L
                    Settings.shared.updateCacheSource = CACHE_SOURCE
                }
                parseReleases(Settings.shared.cachedUpdateReleasesJson)
            }.getOrDefault(emptyList())
        }

    /** Published stable releases with a parseable version, newest first. */
    internal fun parseReleases(releasesJson: String): List<GitHubDesktopRelease> =
        json
            .decodeFromString<List<GitHubDesktopRelease>>(releasesJson)
            .filter { !it.draft && !it.prerelease && ReleaseVersion.parse(it.version)?.prerelease?.isEmpty() == true }
            .sortedByDescending { ReleaseVersion.parse(it.version) }

    internal fun availableUpdate(releases: List<GitHubDesktopRelease>): GitHubDesktopRelease? =
        releases.firstOrNull { isNewerDesktopVersion(it.version, BuildConfig.APP_VERSION) }

    internal fun findUpdate(
        releasesJson: String,
        currentVersion: String,
    ): GitHubDesktopRelease? = parseReleases(releasesJson).firstOrNull { isNewerDesktopVersion(it.version, currentVersion) }

    suspend fun canInstall(release: GitHubDesktopRelease): Boolean = withContext(Dispatchers.IO) { release.canInstall() }

    fun cancelDownload() {
        activeDownload?.cancel()
    }

    /**
     * Downloads the release's package for this platform and verifies it against [assetDigest] (the digest that was
     * offered) and GitHub's SHA-256. On Linux the AppImage is replaced and [onLaunched] runs once the restart is
     * scheduled, so the caller can exit; on Windows the ZIP is saved to Downloads and its folder opened.
     */
    suspend fun downloadAndLaunch(
        tag: String,
        assetDigest: String?,
        onLaunched: suspend () -> Unit = {},
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            mutableDownloadProgress.value = null
            runCatching {
                val release = getRelease("$API_BASE/releases/tags/$tag")
                check(release.tagName == tag && release.canInstall()) { "Release $tag cannot be installed here" }
                val asset = checkNotNull(release.asset) { "Release $tag has no package for this system" }
                check(assetDigest == null || asset.digest == assetDigest) { "Release $tag changed after it was offered" }
                check(asset.size in 1..MAX_PACKAGE_BYTES) { "The update has an invalid size" }
                val expectedDigest = parseGitHubSHA256(asset.digest)
                val appImage = runningAppImage()
                if (appImage != null) {
                    installAppImage(appImage, asset, expectedDigest)
                    currentCoroutineContext().ensureActive()
                    withContext(NonCancellable) {
                        restartWhenExited(appImage)
                        onLaunched()
                    }
                } else {
                    val target = saveToDownloads(asset, expectedDigest)
                    runCatching { Desktop.getDesktop().open(target.parentFile) }
                }
                Unit
            }.onFailure { if (it is CancellationException) throw it }
                .also {
                    activeDownload = null
                    mutableDownloadProgress.value = null
                }
        }

    private suspend fun installAppImage(
        appImage: Path,
        asset: GitHubDesktopAsset,
        expectedDigest: ByteArray,
    ) {
        val partial = appImage.resolveSibling(".${appImage.fileName}.update")
        Files.deleteIfExists(partial)
        try {
            download(asset, partial, expectedDigest)
            partial.toFile().setExecutable(true, false)
            Files.move(partial, appImage, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(partial)
        }
    }

    private suspend fun saveToDownloads(
        asset: GitHubDesktopAsset,
        expectedDigest: ByteArray,
    ): File {
        val directory = File(System.getProperty("user.home"), "Downloads").takeIf { it.isDirectory || it.mkdirs() }
        checkNotNull(directory) { "No Downloads folder" }
        val target = File(directory, asset.name.substringAfterLast('/').substringAfterLast('\\'))
        val partial = File(directory, "${target.name}.part")
        try {
            download(asset, partial.toPath(), expectedDigest)
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            partial.delete()
        }
        return target
    }

    /** Starts the updated AppImage after this process exits; the app is single-instance, so it cannot start sooner. */
    private fun restartWhenExited(appImage: Path) {
        val script = "while kill -0 \"\$1\" 2>/dev/null; do sleep 0.5; done; exec \"\$2\""
        ProcessBuilder("sh", "-c", script, "ortol-update", ProcessHandle.current().pid().toString(), appImage.toString())
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start()
    }

    private fun getRelease(url: String): GitHubDesktopRelease = json.decodeFromString(getReleaseJson(url))

    private fun getReleaseJson(url: String): String {
        val request =
            Request
                .Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Ortol-Desktop/${BuildConfig.APP_VERSION}")
                .build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "GitHub returned ${response.code}" }
            checkNotNull(response.body).string()
        }
    }

    private suspend fun download(
        asset: GitHubDesktopAsset,
        destination: Path,
        expectedDigest: ByteArray,
    ) {
        val request =
            Request
                .Builder()
                .url(asset.downloadUrl)
                .header("User-Agent", "Ortol-Desktop/${BuildConfig.APP_VERSION}")
                .build()
        val call = client.newCall(request)
        activeDownload = call
        try {
            currentCoroutineContext().ensureActive()
            call.execute().use { response ->
                check(response.isSuccessful) { "Update download returned ${response.code}" }
                val body = checkNotNull(response.body)
                check(body.contentLength() < 0 || body.contentLength() == asset.size) { "Update download size mismatch" }
                body.byteStream().buffered().use { input ->
                    Files.newOutputStream(destination).buffered().use { output ->
                        copyVerifiedUpdate(input, output, asset.size, expectedDigest) { mutableDownloadProgress.value = it }
                    }
                }
            }
        } finally {
            activeDownload = null
        }
    }
}

/** The AppImage this process runs from, when it can be replaced in place. */
internal fun runningAppImage(): Path? =
    runCatching {
        if (!OsUtil.isLinux) return null
        val path = Path.of(System.getenv("APPIMAGE") ?: return null)
        path.takeIf { Files.isRegularFile(it) && Files.isWritable(it) && Files.isWritable(it.parent) }
    }.getOrNull()

@Serializable
data class GitHubDesktopRelease(
    @SerialName("tag_name") val tagName: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<GitHubDesktopAsset>,
) {
    val version: String get() = tagName.removePrefix("v")

    /** Key for "already notified" checks. */
    val updateKey: String get() = version

    /** This platform's package, under the names the release workflows give them. */
    val asset: GitHubDesktopAsset?
        get() =
            assets.firstOrNull { asset ->
                asset.state == "uploaded" &&
                    when {
                        OsUtil.isWindows -> asset.name.endsWith("-windows.zip", ignoreCase = true)
                        OsUtil.isLinux -> asset.name.endsWith("-linux-${desktopArchitecture()}.AppImage")
                        else -> false
                    }
            }

    val url: String get() = "https://github.com/Pawan4356/Ortol/releases/tag/$tagName"

    /** True when the app can fetch and verify this release's package itself. */
    internal fun canInstall(): Boolean =
        !draft && !prerelease && asset?.digest?.startsWith("sha256:") == true && (OsUtil.isWindows || runningAppImage() != null)
}

@Serializable
data class GitHubDesktopAsset(
    val name: String,
    val state: String,
    val size: Long,
    val digest: String? = null,
    @SerialName("browser_download_url") val downloadUrl: String,
)

internal fun parseGitHubSHA256(value: String?): ByteArray {
    val digest = value?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
    require(digest != null && digest.length == 64 && digest.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
        "The GitHub asset is missing a valid SHA-256 digest"
    }
    return digest.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

internal fun isNewerDesktopVersion(
    candidate: String,
    current: String,
): Boolean {
    val candidateVersion = ReleaseVersion.parse(candidate) ?: return false
    val currentVersion = ReleaseVersion.parse(current) ?: return false
    return candidateVersion > currentVersion
}

internal suspend fun copyVerifiedUpdate(
    input: InputStream,
    output: OutputStream,
    expectedSize: Long,
    expectedDigest: ByteArray,
    onProgress: (Int) -> Unit,
) {
    require(expectedSize > 0)
    val digest = MessageDigest.getInstance("SHA-256")
    var downloaded = 0L
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    onProgress(0)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        check(downloaded + count <= expectedSize) { "Update download exceeded its expected size" }
        output.write(buffer, 0, count)
        digest.update(buffer, 0, count)
        downloaded += count
        onProgress(((downloaded * 100) / expectedSize).toInt())
    }
    currentCoroutineContext().ensureActive()
    check(downloaded == expectedSize) { "Update download was incomplete" }
    check(MessageDigest.isEqual(digest.digest(), expectedDigest)) { "Update SHA-256 verification failed" }
}

internal fun desktopUpdateCheckIsDue(
    lastAttempt: Long,
    now: Long,
): Boolean = lastAttempt !in 1..now || now - lastAttempt >= 60 * 60 * 1_000L

private fun desktopArchitecture(): String =
    when (System.getProperty("os.arch").lowercase()) {
        "aarch64", "arm64" -> "arm64"
        else -> "x64"
    }

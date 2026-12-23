/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.android.deviceconnect

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.music.ortol.android.R
import com.music.ortol.android.playback.SongDownloadManager
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.library_sync_preparing
import com.music.ortol.shared.generated.resources.library_sync_progress
import com.music.ortol.shared.generated.resources.library_sync_title
import com.music.ortol.shared.sync.LibrarySyncStatus
import com.music.ortol.shared.sync.LibrarySyncStatusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import timber.log.Timber

/**
 * Keeps a library sync running while the screen is off: a foreground service with a progress notification that
 * holds a Wi-Fi lock and a partial wake lock until the sync ends. The sync itself runs in LibrarySync.
 */
class LibrarySyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var foreground = false
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // Every startForegroundService() call needs its own startForeground().
        if (!enterForeground(placeholder())) {
            stopSelf()
            return START_NOT_STICKY
        }
        acquireLocks()
        if (!watching) {
            watching = true
            scope.launch {
                LibrarySyncStatusStore.state.collectLatest { status ->
                    if (status !is LibrarySyncStatus.Running) {
                        finish()
                        return@collectLatest
                    }
                    // Updating through startForeground needs no notification permission.
                    enterForeground(notification(status))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun enterForeground(notification: Notification): Boolean =
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
            foreground = true
            true
        } catch (e: RuntimeException) {
            // The sync goes on without the service; it may just pause while the screen is off.
            Timber.tag(TAG).w(e, "library sync could not enter the foreground")
            foreground
        }

    @SuppressLint("WakelockTimeout")
    private fun acquireLocks() {
        if (wifiLock == null) {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            wifiLock =
                wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Ortol:LibrarySync")?.apply {
                    setReferenceCounted(false)
                    runCatching { acquire() }
                }
        }
        if (wakeLock == null) {
            val power = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock =
                power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Ortol:LibrarySync")?.apply {
                    setReferenceCounted(false)
                    runCatching { acquire(MAX_LOCK_MS) }
                }
        }
    }

    private fun releaseLocks() {
        wifiLock?.runCatching { if (isHeld) release() }
        wifiLock = null
        wakeLock?.runCatching { if (isHeld) release() }
        wakeLock = null
    }

    private fun finish() {
        releaseLocks()
        if (foreground) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        // Android limits how long a data-sync service runs; the sync continues as long as the app is allowed to.
        finish()
    }

    override fun onDestroy() {
        releaseLocks()
        scope.cancel()
        super.onDestroy()
    }

    private fun placeholder(): Notification = builder().setProgress(0, 0, true).build()

    private suspend fun notification(status: LibrarySyncStatus.Running): Notification {
        val builder = builder().setContentTitle(getString(Res.string.library_sync_title))
        if (status.songsTotal == 0) {
            builder.setContentText(getString(Res.string.library_sync_preparing, status.peerName)).setProgress(0, 0, true)
        } else {
            builder
                .setContentText(
                    getString(
                        Res.string.library_sync_progress,
                        status.peerName,
                        status.songsDone,
                        status.songsTotal,
                        (status.bytesDone / MB).toInt(),
                        (status.bytesTotal / MB).toInt(),
                    ),
                ).setProgress(status.songsTotal, status.songsDone, false)
        }
        return builder.build()
    }

    private fun builder(): NotificationCompat.Builder =
        NotificationCompat
            .Builder(this, SongDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    companion object {
        private const val TAG = "LibrarySyncService"
        private const val NOTIFICATION_ID = 20_100
        private const val MAX_LOCK_MS = 3L * 60 * 60 * 1000
        private const val MB = 1024L * 1024L

        /** Starts the service whenever a sync starts, for as long as the app runs. */
        fun follow(
            context: Context,
            scope: CoroutineScope,
        ) {
            val appContext = context.applicationContext
            scope.launch(Dispatchers.Main) {
                LibrarySyncStatusStore.state
                    .map { it is LibrarySyncStatus.Running }
                    .distinctUntilChanged()
                    .collectLatest { running -> if (running) start(appContext) }
            }
        }

        private fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, LibrarySyncService::class.java))
            } catch (e: RuntimeException) {
                // Android 12+ refuses to start it from the background, e.g. when the other device asked for the sync.
                Timber.tag(TAG).w(e, "library sync service not started")
            }
        }
    }
}

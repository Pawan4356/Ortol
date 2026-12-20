@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.music.ortol.desktop.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.music.ortol.desktop.backup.DesktopAutomaticBackupScheduler
import com.music.ortol.desktop.backup.DesktopBackupRestoreManager
import com.music.ortol.desktop.utils.pickDesktopFile
import com.music.ortol.desktop.utils.saveDesktopFile
import com.music.ortol.shared.backup.AutoBackupFrequency
import com.music.ortol.shared.backup.defaultBackupFilename
import com.music.ortol.shared.backup.foreignImportMessage
import com.music.ortol.shared.backup.importForeignBackup
import com.music.ortol.shared.db.JdbcSQLiteDriver
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.app_data
import com.music.ortol.shared.generated.resources.automatic_backup
import com.music.ortol.shared.generated.resources.automatic_backup_daily
import com.music.ortol.shared.generated.resources.automatic_backup_description
import com.music.ortol.shared.generated.resources.automatic_backup_frequency
import com.music.ortol.shared.generated.resources.automatic_backup_location
import com.music.ortol.shared.generated.resources.automatic_backup_monthly
import com.music.ortol.shared.generated.resources.automatic_backup_restore
import com.music.ortol.shared.generated.resources.automatic_backup_restore_desc
import com.music.ortol.shared.generated.resources.automatic_backup_restore_empty
import com.music.ortol.shared.generated.resources.automatic_backup_weekly
import com.music.ortol.shared.generated.resources.backup_created
import com.music.ortol.shared.generated.resources.backup_failed
import com.music.ortol.shared.generated.resources.backup_filename_prefix
import com.music.ortol.shared.generated.resources.backup_picker_title
import com.music.ortol.shared.generated.resources.backup_restore_busy
import com.music.ortol.shared.generated.resources.backup_sensitive_message
import com.music.ortol.shared.generated.resources.cancel
import com.music.ortol.shared.generated.resources.close
import com.music.ortol.shared.generated.resources.could_not_open_file_picker
import com.music.ortol.shared.generated.resources.create_backup
import com.music.ortol.shared.generated.resources.create_backup_countdown
import com.music.ortol.shared.generated.resources.create_backup_desc
import com.music.ortol.shared.generated.resources.create_backup_dialog_title
import com.music.ortol.shared.generated.resources.foreign_import_desc
import com.music.ortol.shared.generated.resources.foreign_import_title
import com.music.ortol.shared.generated.resources.restore
import com.music.ortol.shared.generated.resources.restore_backup
import com.music.ortol.shared.generated.resources.restore_backup_confirm
import com.music.ortol.shared.generated.resources.restore_backup_desc
import com.music.ortol.shared.generated.resources.restore_failed
import com.music.ortol.shared.generated.resources.restore_replaces_data
import com.music.ortol.shared.generated.resources.restoring_backup
import com.music.ortol.shared.generated.resources.sensitive_backup
import com.music.ortol.shared.settings.Settings
import com.music.ortol.shared.ui.components.AlertDialog
import com.music.ortol.shared.ui.components.Dialog
import com.music.ortol.shared.ui.components.PopupContent
import com.music.ortol.shared.ui.components.PopupVisibility
import com.music.ortol.shared.ui.utils.verticalScrollWithDrag
import com.music.ortol.shared.utils.XdgUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

@Composable
@Suppress("FunctionName")
fun BackupRestoreSettingsScreen(colorScheme: ColorScheme) {
    val scope = rememberCoroutineScope()
    val appSettings = Settings.shared
    val database: MusicDatabase = koinInject()

    var showBackupWarning by remember { mutableStateOf(false) }
    var warningSeconds by remember { mutableIntStateOf(5) }
    var restoreFile by remember { mutableStateOf<File?>(null) }
    var automaticBackups by remember { mutableStateOf<List<File>>(emptyList()) }
    var showAutomaticBackupPicker by remember { mutableStateOf(false) }
    var isRestoring by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    var isBusy by remember { mutableStateOf(false) }

    val appData = stringResource(Res.string.app_data)
    val restorePickerTitle = stringResource(Res.string.backup_picker_title)
    val createBackupDialogTitle = stringResource(Res.string.create_backup_dialog_title)
    val backupFilenamePrefix = stringResource(Res.string.backup_filename_prefix)
    val backupCreated = stringResource(Res.string.backup_created)

    LaunchedEffect(showBackupWarning) {
        if (showBackupWarning) {
            warningSeconds = 5
            while (warningSeconds > 0) {
                delay(1_000.milliseconds)
                warningSeconds--
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScrollWithDrag(rememberScrollState())
                    .padding(vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (isBusy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            Material3SettingsGroup(
                title = appData,
                colorScheme = colorScheme,
                searchKeywords = listOf("backup", "restore", "export", "import"),
                items =
                    listOf(
                        Material3SettingsItem(
                            title = { Text(stringResource(Res.string.automatic_backup)) },
                            description = {
                                Text(
                                    "${stringResource(Res.string.automatic_backup_description)}\n" +
                                        stringResource(Res.string.automatic_backup_location),
                                )
                            },
                            checked = appSettings.autoBackupEnabled,
                            trailingContent = { SettingsSwitch(appSettings.autoBackupEnabled) },
                            onClick = {
                                appSettings.autoBackupEnabled = !appSettings.autoBackupEnabled
                                DesktopAutomaticBackupScheduler.schedule()
                            },
                        ),
                        Material3SettingsItem(
                            title = { Text(stringResource(Res.string.automatic_backup_frequency)) },
                            description = {
                                Text(
                                    stringResource(
                                        when (AutoBackupFrequency.fromSetting(appSettings.autoBackupFrequency)) {
                                            AutoBackupFrequency.DAILY -> Res.string.automatic_backup_daily
                                            AutoBackupFrequency.WEEKLY -> Res.string.automatic_backup_weekly
                                            AutoBackupFrequency.MONTHLY -> Res.string.automatic_backup_monthly
                                        },
                                    ),
                                )
                            },
                            enabled = appSettings.autoBackupEnabled,
                            onClick = {
                                appSettings.autoBackupFrequency =
                                    when (AutoBackupFrequency.fromSetting(appSettings.autoBackupFrequency)) {
                                        AutoBackupFrequency.DAILY -> AutoBackupFrequency.WEEKLY
                                        AutoBackupFrequency.WEEKLY -> AutoBackupFrequency.MONTHLY
                                        AutoBackupFrequency.MONTHLY -> AutoBackupFrequency.DAILY
                                    }.name
                                DesktopAutomaticBackupScheduler.schedule()
                            },
                        ),
                        Material3SettingsItem(
                            title = { Text(stringResource(Res.string.create_backup)) },
                            description = { Text(stringResource(Res.string.create_backup_desc)) },
                            onClick = { showBackupWarning = true },
                        ),
                        Material3SettingsItem(
                            title = { Text(stringResource(Res.string.restore_backup)) },
                            description = { Text(stringResource(Res.string.restore_backup_desc)) },
                            onClick = {
                                scope.launch {
                                    runCatching {
                                        pickDesktopFile(restorePickerTitle, listOf("zip", "backup"))
                                    }.onSuccess { selected -> restoreFile = selected }
                                        .onFailure { status = getString(Res.string.could_not_open_file_picker, it.message ?: "") }
                                }
                            },
                        ),
                        Material3SettingsItem(
                            title = { Text(stringResource(Res.string.automatic_backup_restore)) },
                            description = { Text(stringResource(Res.string.automatic_backup_restore_desc)) },
                            onClick = {
                                scope.launch {
                                    automaticBackups = withContext(Dispatchers.IO) { DesktopAutomaticBackupScheduler.listBackups() }
                                    showAutomaticBackupPicker = true
                                }
                            },
                        ),
                        Material3SettingsItem(
                            title = { Text(stringResource(Res.string.foreign_import_title)) },
                            description = {
                                Text(stringResource(if (isBusy) Res.string.backup_restore_busy else Res.string.foreign_import_desc))
                            },
                            enabled = !isBusy,
                            onClick = {
                                if (isBusy) return@Material3SettingsItem
                                isBusy = true
                                scope.launch {
                                    try {
                                        val file =
                                            runCatching {
                                                pickDesktopFile(restorePickerTitle)
                                            }.onFailure {
                                                status = getString(Res.string.could_not_open_file_picker, it.message ?: "")
                                            }.getOrNull() ?: return@launch
                                        val result =
                                            withContext(Dispatchers.IO) {
                                                runCatching {
                                                    file.inputStream().use { input ->
                                                        database.importForeignBackup(
                                                            input,
                                                            File(XdgUtils.getXdgCacheHome(), "ortol/foreign-import"),
                                                            JdbcSQLiteDriver(),
                                                        )
                                                    }
                                                }
                                            }
                                        status = result.foreignImportMessage()
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                        ),
                    ),
            )

            status?.let {
                Text(
                    it,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    PopupVisibility(visible = showBackupWarning) {
        AlertDialog(
            onDismissRequest = { showBackupWarning = false },
            title = { Text(stringResource(Res.string.sensitive_backup)) },
            text = {
                Text(
                    stringResource(Res.string.backup_sensitive_message),
                    color = colorScheme.error,
                )
            },
            confirmButton = {
                Button(
                    enabled = warningSeconds == 0,
                    onClick = {
                        showBackupWarning = false
                        scope.launch {
                            runCatching {
                                saveDesktopFile(
                                    title = createBackupDialogTitle,
                                    suggestedName = defaultBackupFilename(backupFilenamePrefix),
                                    extension = "zip",
                                )
                            }.onSuccess { selected ->
                                val destination = selected ?: return@onSuccess
                                val result = withContext(Dispatchers.IO) { DesktopBackupRestoreManager.backup(destination) }
                                status = result.fold({ backupCreated }, { getString(Res.string.backup_failed, it.message ?: "") })
                            }.onFailure { status = getString(Res.string.could_not_open_file_picker, it.message ?: "") }
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(
                        if (warningSeconds == 0) {
                            stringResource(Res.string.create_backup)
                        } else {
                            stringResource(Res.string.create_backup_countdown, warningSeconds)
                        },
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showBackupWarning = false },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }

    PopupContent(restoreFile) { file ->
        AlertDialog(
            onDismissRequest = { restoreFile = null },
            title = { Text(stringResource(Res.string.restore_backup_confirm)) },
            text = {
                Text(
                    stringResource(Res.string.restore_replaces_data),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        restoreFile = null
                        isRestoring = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { DesktopBackupRestoreManager.stageRestoreAndRestart(file) }
                            result
                                .onFailure {
                                    isRestoring = false
                                    status = getString(Res.string.restore_failed, it.message ?: "")
                                }
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.restore)) }
            },
            dismissButton = {
                TextButton(onClick = { restoreFile = null }, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }

    PopupVisibility(visible = showAutomaticBackupPicker) {
        AlertDialog(
            onDismissRequest = { showAutomaticBackupPicker = false },
            title = { Text(stringResource(Res.string.automatic_backup)) },
            text = {
                if (automaticBackups.isEmpty()) {
                    Text(stringResource(Res.string.automatic_backup_restore_empty))
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(automaticBackups) { file ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    showAutomaticBackupPicker = false
                                    restoreFile = file
                                },
                            ) {
                                Text(file.name)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutomaticBackupPicker = false }) {
                    Text(stringResource(Res.string.close))
                }
            },
        )
    }

    PopupVisibility(visible = isRestoring) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            Surface(shape = MaterialTheme.shapes.extraLarge) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(Res.string.restoring_backup), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

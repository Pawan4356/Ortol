package com.music.ortol.android.ui.menu

import androidx.compose.runtime.Composable
import com.music.ortol.shared.db.MusicDatabase
import com.music.ortol.shared.model.YTItem
import com.music.ortol.shared.ui.menu.SpeedDialToggle
import org.koin.compose.koinInject
import com.music.ortol.shared.ui.menu.rememberSpeedDialToggle as rememberSharedSpeedDialToggle

@Composable
internal fun rememberSpeedDialToggle(item: YTItem): SpeedDialToggle = rememberSharedSpeedDialToggle(item, koinInject<MusicDatabase>())

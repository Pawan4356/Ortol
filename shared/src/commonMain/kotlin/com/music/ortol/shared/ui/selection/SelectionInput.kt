/*
 * Ortol (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.ortol.shared.ui.selection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import com.music.ortol.shared.generated.resources.Res
import com.music.ortol.shared.generated.resources.select_this_song
import com.music.ortol.shared.ui.components.PlayerMenuAction
import com.music.ortol.shared.ui.icons.OrtolIcons
import org.jetbrains.compose.resources.stringResource

/**
 * Click handling for song lists with a keyboard: Ctrl (Cmd on macOS) + click adds or removes one song, and
 * Shift + click selects a range. Without a modifier a click toggles while selecting and otherwise runs
 * [plain]. On touch screens no modifier is ever held, so behaviour there is unchanged.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun rememberSelectionClick(
    selection: SelectionState,
    enabled: Boolean = true,
): (id: String, orderedIds: List<String>, plain: () -> Unit) -> Unit {
    val windowInfo = LocalWindowInfo.current
    val currentEnabled = rememberUpdatedState(enabled)
    return { id, orderedIds, plain ->
        val modifiers = windowInfo.keyboardModifiers
        when {
            !currentEnabled.value -> {
                plain()
            }

            modifiers.isShiftPressed -> {
                selection.selectRange(id, orderedIds)
            }

            modifiers.isCtrlPressed || modifiers.isMetaPressed -> {
                if (selection.active) selection.toggle(id) else selection.begin(id)
            }

            selection.active -> {
                selection.toggle(id)
            }

            else -> {
                plain()
            }
        }
    }
}

/**
 * The song list on screen, for keyboard shortcuts handled outside it: Ctrl+A selects every song and Escape
 * leaves selection. The most recently shown list wins.
 */
object SongSelectionShortcuts {
    private class Registration(
        val selection: SelectionState,
        val ids: () -> List<String>,
    )

    // A stack: going back to an earlier page makes its list the target again.
    private val registrations = mutableListOf<Registration>()
    private val current: Registration? get() = registrations.lastOrNull()

    /** Selects every song in the list on screen; false when no song list is showing. */
    fun selectAll(): Boolean {
        val registration = current ?: return false
        val ids = registration.ids()
        if (ids.isEmpty()) return false
        registration.selection.selectAll(ids)
        return true
    }

    /** Leaves selection mode; false when nothing is being selected. */
    fun exit(): Boolean {
        val selection = current?.selection?.takeIf { it.active } ?: return false
        selection.exit()
        return true
    }

    @Composable
    fun Register(
        selection: SelectionState,
        ids: List<String>,
        enabled: Boolean = true,
    ) {
        val currentIds = rememberUpdatedState(ids)
        if (!enabled) return
        DisposableEffect(selection) {
            val registration = Registration(selection) { currentIds.value }
            registrations += registration
            onDispose { registrations.remove(registration) }
        }
    }
}

/** "Select" in a song's menu: starts selection with this song, or adds it when selection is already on. */
@Composable
fun selectSongAction(
    selection: SelectionState,
    songId: String,
    onDismiss: () -> Unit,
): PlayerMenuAction =
    PlayerMenuAction(
        icon = OrtolIcons.Default.Check,
        title = stringResource(Res.string.select_this_song),
        onClick = {
            if (selection.active) {
                if (!selection.isSelected(songId)) selection.toggle(songId)
            } else {
                selection.begin(songId)
            }
            onDismiss()
        },
    )

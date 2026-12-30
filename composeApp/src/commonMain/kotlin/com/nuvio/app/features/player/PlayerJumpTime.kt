package com.nuvio.app.features.player

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.player_jump_confirm
import nuvio.composeapp.generated.resources.player_jump_time_hint
import nuvio.composeapp.generated.resources.player_jump_time_invalid
import nuvio.composeapp.generated.resources.player_jump_to_time
import org.jetbrains.compose.resources.stringResource

/** Accept seconds, M:SS or H:MM:SS. Never turn a typo into a seek to the end. */
internal fun parseJumpTimeMs(input: String, durationMs: Long): Long? {
    val parts = input.trim().split(':', limit = 4)
    if (parts.size > 3) return null
    var seconds = 0L
    for ((index, part) in parts.withIndex()) {
        if (part.any { it !in '0'..'9' }) return null
        val value = part.toIntOrNull() ?: return null
        if (index > 0 && (value >= 60 || part.length > 2)) return null
        seconds = seconds * 60 + value
    }
    return (seconds * 1000L).takeIf { it < durationMs }
}

@Composable
internal fun PlayerJumpTimeDialog(
    durationMs: Long,
    onJump: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val target = parseJumpTimeMs(input, durationMs)
    val invalid = input.isNotEmpty() && target == null && !input.endsWith(':')
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.player_jump_to_time)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.focusRequester(focus),
                singleLine = true,
                label = { Text("0:00 – ${formatPlaybackTime(durationMs)}") },
                placeholder = { Text("0:00") },
                isError = invalid,
                supportingText = {
                    Text(
                        if (invalid) stringResource(Res.string.player_jump_time_invalid, formatPlaybackTime(durationMs))
                        else stringResource(Res.string.player_jump_time_hint),
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { target?.let(onJump) }),
            )
            LaunchedEffect(focus) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(enabled = target != null, onClick = { target?.let(onJump) }) {
                Text(stringResource(Res.string.player_jump_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

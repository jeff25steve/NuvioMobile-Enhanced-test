package com.nuvio.app.features.watchprogress

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/** A displayed prompt belongs to the account, profile and app content lifetime that loaded it. */
internal data class ResumePromptOwner(
    val profileId: Int,
    val authenticatedIdentity: Pair<String, Boolean>?,
    val contentGeneration: Int,
)

@Composable
internal fun rememberResumePromptItem(owner: ResumePromptOwner): MutableState<ContinueWatchingItem?> =
    remember(owner) { mutableStateOf<ContinueWatchingItem?>(null) }

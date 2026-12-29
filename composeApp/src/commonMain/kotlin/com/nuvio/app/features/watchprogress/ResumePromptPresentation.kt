package com.nuvio.app.features.watchprogress

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/** A displayed prompt belongs to the exact ready account/profile/app-content lifetime. */
@Composable
internal fun rememberResumePromptItem(ownerKey: Any?): MutableState<ContinueWatchingItem?> =
    remember(ownerKey) { mutableStateOf<ContinueWatchingItem?>(null) }

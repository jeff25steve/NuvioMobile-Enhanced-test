package com.nuvio.app.features.watchprogress

internal expect object ResumePromptStorage {
    fun savePendingPrompt(profileId: Int, identity: ResumePromptIdentity?)
    fun consumePendingPrompt(profileId: Int): ResumePromptIdentity?
}

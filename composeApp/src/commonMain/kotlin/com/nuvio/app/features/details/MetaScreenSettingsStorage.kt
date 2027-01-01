package com.nuvio.app.features.details

internal expect object MetaScreenSettingsStorage {
    fun loadPayload(): String?
    fun savePayload(payload: String)
    fun loadEpisodeSpoilerText(exactKey: String): Boolean?
    fun saveEpisodeSpoilerText(exactKey: String, enabled: Boolean)
}
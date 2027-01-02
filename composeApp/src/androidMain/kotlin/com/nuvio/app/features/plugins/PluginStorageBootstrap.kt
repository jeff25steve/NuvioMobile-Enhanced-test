package com.nuvio.app.features.plugins

import android.content.Context

internal interface PluginStorageInitializer {
    fun initialize(context: Context)
}

/** The selected role retains its existing storage policy and context ownership. */
internal object PluginStorageBootstrap {
    private val backend: PluginStorageInitializer = FlavorPluginStorageInitializer

    fun initialize(context: Context) = backend.initialize(context)
}

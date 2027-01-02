package com.nuvio.app.features.plugins

import android.content.Context

internal object FlavorPluginStorageInitializer : PluginStorageInitializer {
    override fun initialize(context: Context) = PluginStorage.initialize(context)
}

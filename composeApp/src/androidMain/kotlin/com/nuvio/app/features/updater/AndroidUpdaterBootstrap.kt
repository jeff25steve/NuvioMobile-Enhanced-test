package com.nuvio.app.features.updater

import android.content.Context

/** Android lifecycle entry point, including the Store's local What's New cache. */
internal object AndroidUpdaterBootstrap {
    fun initialize(context: Context) = AndroidUpdaterRuntime.backend.initialize(context)
}

package com.nuvio.app.features.plugins

/** Shared canonical type for scraper matching and repository request routing. */
fun normalizePluginMediaType(value: String): String =
    when (value.lowercase()) {
        "series", "show", "other" -> "tv"
        else -> value.lowercase()
    }

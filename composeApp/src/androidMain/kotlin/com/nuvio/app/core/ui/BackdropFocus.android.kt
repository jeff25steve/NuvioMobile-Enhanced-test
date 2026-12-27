package com.nuvio.app.core.ui

import android.graphics.Bitmap
import coil3.Image
import coil3.toBitmap

internal actual fun sampleBackdropPixels(image: Image, targetWidth: Int): SampledPixels? {
    val source = image.toBitmap()
    if (source.width <= 0 || source.height <= 0) return null
    val software = if (source.config == Bitmap.Config.HARDWARE) {
        source.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        source
    }
    return try {
        sampleArgbRows(software.width, software.height, targetWidth) { y, row ->
            software.getPixels(row, 0, row.size, 0, y, row.size, 1)
        }
    } finally {
        if (software !== source) software.recycle()
    }
}

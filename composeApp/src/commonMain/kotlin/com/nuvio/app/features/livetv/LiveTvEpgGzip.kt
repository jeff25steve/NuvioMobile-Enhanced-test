package com.nuvio.app.features.livetv

internal expect fun readLiveTvGzip(bytes: ByteArray, maxOutputBytes: Int, consume: (String) -> Unit)

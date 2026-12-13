package com.nuvio.app.core.network

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Android TLS setup can surface an IOException wrapped in one or more RuntimeExceptions.
 * OkHttp requires I/O failures to be IOException so async requests reach onFailure
 * instead of the uncaught-exception handler.
 */
internal class NetworkErrorInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        try {
            chain.proceed(chain.request())
        } catch (error: RuntimeException) {
            throw error.findNestedIOException() ?: error
        }
}

private fun RuntimeException.findNestedIOException(): IOException? {
    val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var current: Throwable? = cause
    while (current != null && visited.add(current)) {
        if (current is IOException) return current
        current = current.cause
    }
    return null
}

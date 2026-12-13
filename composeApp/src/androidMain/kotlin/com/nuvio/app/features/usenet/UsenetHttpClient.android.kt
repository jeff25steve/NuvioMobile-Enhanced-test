package com.nuvio.app.features.usenet

import com.nuvio.app.core.network.NuvioDns
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout

internal actual fun createUsenetHttpClient(socketTimeoutMillis: Long, requestTimeoutMillis: Long): HttpClient =
    HttpClient(OkHttp) {
        followRedirects = false
        expectSuccess = false
        engine {
            dns = NuvioDns
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            this.socketTimeoutMillis = socketTimeoutMillis
            this.requestTimeoutMillis = requestTimeoutMillis
        }
    }

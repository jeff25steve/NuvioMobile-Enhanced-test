package com.nuvio.app.features.usenet

import com.nuvio.app.core.network.SharedOkHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout

internal actual fun createUsenetHttpClient(socketTimeoutMillis: Long, requestTimeoutMillis: Long): HttpClient =
    HttpClient(OkHttp) {
        expectSuccess = false
        engine {
            preconfigured = SharedOkHttpClient.base
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            this.socketTimeoutMillis = socketTimeoutMillis
            this.requestTimeoutMillis = requestTimeoutMillis
        }
    }

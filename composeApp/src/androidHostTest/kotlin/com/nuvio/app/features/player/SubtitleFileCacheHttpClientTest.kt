package com.nuvio.app.features.player

import okhttp3.OkHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import com.nuvio.app.core.diagnostics.SentryNetworkBreadcrumbInterceptor

class SubtitleFileCacheHttpClientTest {
    @Test
    fun subtitleClientReusesSharedConnectionPoolAndDispatcher() {
        val base = OkHttpClient.Builder().build()

        val subtitleClient = createSubtitleCacheHttpClient(base)

        assertSame(base.connectionPool, subtitleClient.connectionPool)
        assertSame(base.dispatcher, subtitleClient.dispatcher)
    }

    @Test
    fun subtitleClientPreservesBaseInterceptorsAndAddsOnlySubtitleDiagnostics() {
        val baseInterceptor = okhttp3.Interceptor { chain -> chain.proceed(chain.request()) }
        val base = OkHttpClient.Builder()
            .addInterceptor(baseInterceptor)
            .build()

        val subtitleClient = createSubtitleCacheHttpClient(base)

        assertEquals(base.interceptors.size + 1, subtitleClient.interceptors.size)
        assertSame(baseInterceptor, subtitleClient.interceptors.first())
        assertTrue(subtitleClient.interceptors.last() is SentryNetworkBreadcrumbInterceptor)
    }
}

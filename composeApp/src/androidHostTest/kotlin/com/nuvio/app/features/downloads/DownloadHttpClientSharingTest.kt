package com.nuvio.app.features.downloads

import com.nuvio.app.core.network.SharedOkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DownloadHttpClientSharingTest {
    @Test
    fun downloadClientSharesTheAppConnectionPoolAndDispatcher() {
        val shared = SharedOkHttpClient.base

        assertSame(shared.connectionPool, downloadHttpClient.connectionPool)
        assertSame(shared.dispatcher, downloadHttpClient.dispatcher)
    }

    @Test
    fun downloadClientRetainsItsLongTransferTimeouts() {
        assertEquals(TimeUnit.SECONDS.toMillis(60).toInt(), downloadHttpClient.connectTimeoutMillis)
        assertEquals(TimeUnit.SECONDS.toMillis(60).toInt(), downloadHttpClient.readTimeoutMillis)
        assertEquals(TimeUnit.SECONDS.toMillis(60).toInt(), downloadHttpClient.writeTimeoutMillis)
    }

    @Test
    fun downloadClientContinuesToFollowHttpAndHttpsRedirects() {
        assertTrue(downloadHttpClient.followRedirects)
        assertTrue(downloadHttpClient.followSslRedirects)
    }

    @Test
    fun downloadClientKeepsSharedNetworkErrorInterceptor() {
        val shared = SharedOkHttpClient.base
        assertSame(shared.interceptors.first(), downloadHttpClient.interceptors.first())
    }
}

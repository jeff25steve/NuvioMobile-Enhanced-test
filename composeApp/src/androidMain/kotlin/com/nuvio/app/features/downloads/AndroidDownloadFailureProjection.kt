package com.nuvio.app.features.downloads

import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Map actual local exception types to closed reasons. Do not retain unsafe causes. */
internal fun projectAndroidDownloadFailure(error: Exception): String = when (error) {
    is DownloadHttpException -> safeDownloadHttpFailure(error.statusCode) ?: DownloadFailureKind.Generic.message
    is InvalidDownloadRangeException -> DownloadFailureKind.InvalidRange.message
    is DownloadResumeKeyPersistenceException -> DownloadFailureKind.Storage.message
    is UnsupportedDownloadResponseException -> DownloadFailureKind.UnsupportedFormat.message
    is EmptyDownloadResponseException -> DownloadFailureKind.EmptyResponse.message
    is SocketTimeoutException -> DownloadFailureKind.Timeout.message
    is SSLException -> DownloadFailureKind.SecureConnection.message
    is UnknownHostException, is ConnectException, is NoRouteToHostException, is SocketException ->
        DownloadFailureKind.Connection.message
    is FileNotFoundException, is SecurityException -> DownloadFailureKind.Storage.message
    is IllegalArgumentException -> DownloadFailureKind.InvalidRequest.message
    is IOException -> when (error.message) {
        DownloadFailureKind.EmptyResponse.message -> DownloadFailureKind.EmptyResponse.message
        DownloadFailureKind.Incomplete.message -> DownloadFailureKind.Incomplete.message
        DownloadFailureKind.Finalize.message -> DownloadFailureKind.Finalize.message
        else -> DownloadFailureKind.Interrupted.message
    }
    else -> DownloadFailureKind.Generic.message
}

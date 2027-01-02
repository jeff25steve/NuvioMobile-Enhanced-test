package com.nuvio.app.core.build

import com.nuvio.app.core.build.abi.AppVersionBackend

actual object AppVersionConfig {
    actual val VERSION_NAME: String get() = AppVersionBackend.versionName()
    actual val VERSION_CODE: Int get() = AppVersionBackend.versionCode()
}

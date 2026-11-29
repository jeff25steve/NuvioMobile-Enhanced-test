package com.nuvio.app.core.ui

import platform.UIKit.UIAccessibility

actual val systemReduceMotionEnabled: Boolean
    get() = UIAccessibility.isReduceMotionEnabled

package com.nuvio.app.core.ui

import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

actual val systemReduceMotionEnabled: Boolean
    get() = UIAccessibilityIsReduceMotionEnabled()

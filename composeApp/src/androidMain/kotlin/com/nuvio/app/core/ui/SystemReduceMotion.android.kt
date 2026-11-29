package com.nuvio.app.core.ui

import android.animation.ValueAnimator
import android.os.Build

actual val systemReduceMotionEnabled: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()

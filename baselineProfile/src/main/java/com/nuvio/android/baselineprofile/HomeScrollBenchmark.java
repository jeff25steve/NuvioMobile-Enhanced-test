package com.nuvio.android.baselineprofile;

import androidx.benchmark.macro.CompilationMode;
import androidx.benchmark.macro.FrameTimingMetric;
import androidx.benchmark.macro.BaselineProfileMode;
import androidx.benchmark.macro.junit4.MacrobenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.Direction;
import androidx.test.uiautomator.UiDevice;

import kotlin.Unit;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Measures the Home vertical-feed scroll independently from cold-start timing.
 *
 * Run on a physical Android 12+ phone/tablet with the isolated benchmark app
 * signed in and a populated Home feed. FrameTimingMetric reports CPU frame
 * duration and (API 31+) frame deadline overrun; it does not report GPU time.
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
public final class HomeScrollBenchmark {
    private static final int ITERATIONS = 10;

    @Rule
    public final MacrobenchmarkRule benchmarkRule = new MacrobenchmarkRule();

    @Test
    public void homeVerticalFeedScrollWithBaselineProfile() {
        benchmarkRule.measureRepeated(
                StartupReadiness.TARGET_APP_PACKAGE,
                java.util.Collections.singletonList(new FrameTimingMetric()),
                new CompilationMode.Partial(BaselineProfileMode.Require),
                null,
                ITERATIONS,
                scope -> {
                    scope.pressHome();
                    scope.startActivityAndWait();
                    UiDevice device = UiDevice.getInstance(
                            InstrumentationRegistry.getInstrumentation());
                    StartupReadiness.awaitHomeAndFullyDrawn(
                            device, "home_scroll_frame_timing", scope.getIteration());
                    return Unit.INSTANCE;
                },
                scope -> {
                    UiDevice device = UiDevice.getInstance(
                            InstrumentationRegistry.getInstrumentation());
                    HomeBrowseReadiness.scrollRequired(
                            device,
                            "nuvio_benchmark_home_scroll",
                            Direction.DOWN,
                            "Home feed");
                    HomeBrowseReadiness.scrollRequired(
                            device,
                            "nuvio_benchmark_home_scroll",
                            Direction.UP,
                            "Home feed");
                    return Unit.INSTANCE;
                }
        );
    }
}

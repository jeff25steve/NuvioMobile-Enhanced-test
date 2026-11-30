package com.nuvio.android.baselineprofile;

import android.content.Context;
import android.os.SystemClock;

import androidx.benchmark.ExperimentalConfig;
import androidx.benchmark.StartupInsightsConfig;
import androidx.benchmark.macro.BaselineProfileMode;
import androidx.benchmark.macro.CompilationMode;
import androidx.benchmark.macro.FrameTimingMetric;
import androidx.benchmark.macro.StartupMode;
import androidx.benchmark.macro.junit4.MacrobenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import kotlin.Unit;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Measures the real floating-navigation voice waveform on a physical Android device.
 *
 * Run manually on API 31+ with the benchmark app signed in on Home and an on-device English
 * recognition model installed. The benchmark enables the profile-scoped voice-search preference
 * and grants microphone permission before each measured journey. FrameTimingMetric reports
 * frameDurationCpuMs and, on API 31+, frameOverrunMs; it does not claim a direct GPU-time metric.
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
@SdkSuppress(minSdkVersion = 31)
public final class VoiceSearchFrameTimingBenchmark {
    private static final int ITERATIONS = 5;
    private static final long WAVEFORM_CAPTURE_MS = 2_500L;
    private static final ExperimentalConfig STARTUP_INSIGHTS_CONFIG =
            new ExperimentalConfig(null, new StartupInsightsConfig(true), null);

    @Rule
    public final MacrobenchmarkRule benchmarkRule = new MacrobenchmarkRule();

    @Test
    public void expandedNavigationVoiceSearchWaveformFrameTiming() {
        benchmarkRule.measureRepeated(
                StartupReadiness.TARGET_APP_PACKAGE,
                java.util.Arrays.asList(new FrameTimingMetric()),
                ITERATIONS,
                STARTUP_INSIGHTS_CONFIG,
                new CompilationMode.Partial(BaselineProfileMode.Require),
                StartupMode.WARM,
                scope -> {
                    scope.pressHome();
                    Context targetContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
                    targetContext.getSharedPreferences("nuvio_theme_settings", Context.MODE_PRIVATE)
                            .edit()
                            .putBoolean("voice_search_enabled_1", true)
                            .apply();
                    UiDevice device = UiDevice.getInstance(
                            InstrumentationRegistry.getInstrumentation());
                    try {
                        device.executeShellCommand(
                                "pm grant " + StartupReadiness.TARGET_APP_PACKAGE
                                        + " android.permission.RECORD_AUDIO");
                    } catch (java.io.IOException exception) {
                        throw new IllegalStateException(
                                "Unable to grant microphone permission for voice-search benchmark",
                                exception);
                    }
                    scope.startActivityAndWait();
                    StartupReadiness.awaitHomeAndFullyDrawn(
                            device,
                            "voiceSearchWaveformFrameTiming",
                            scope.getIteration());
                    return Unit.INSTANCE;
                },
                scope -> {
                    UiDevice device = UiDevice.getInstance(
                            InstrumentationRegistry.getInstrumentation());
                    if (!device.wait(Until.hasObject(By.text("Search")), 5_000L)) {
                        throw new AssertionError("Search navigation item was not visible");
                    }
                    UiObject2 search = device.findObject(By.text("Search"));
                    if (search == null) {
                        throw new AssertionError("Search navigation item could not be resolved");
                    }
                    search.longClick();
                    boolean waveformVisible =
                            device.wait(Until.hasObject(By.descContains("Listening")), 1_000L)
                                    || device.wait(
                                            Until.hasObject(By.descContains("Preparing offline speech recognition")),
                                            1_000L)
                                    || device.wait(
                                            Until.hasObject(By.descContains("Waiting for microphone permission")),
                                            1_000L);
                    if (!waveformVisible) {
                        device.pressBack();
                        Assume.assumeTrue(
                                "Voice waveform benchmark requires an active voice-search surface and a usable on-device recognizer",
                                false);
                    }
                    try {
                        SystemClock.sleep(WAVEFORM_CAPTURE_MS);
                    } finally {
                        device.pressBack();
                    }
                    return Unit.INSTANCE;
                }
        );
    }
}

package com.nuvio.android.baselineprofile;

import android.app.Instrumentation;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.Trace;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import androidx.benchmark.macro.ArtMetric;
import androidx.benchmark.macro.BaselineProfileMode;
import androidx.benchmark.macro.CompilationMode;
import androidx.benchmark.macro.FrameTimingMetric;
import androidx.benchmark.macro.MemoryUsageMetric;
import androidx.benchmark.macro.StartupMode;
import androidx.benchmark.macro.StartupTimingMetric;
import androidx.benchmark.macro.junit4.MacrobenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.Direction;
import androidx.test.uiautomator.EventCondition;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.UiWindow;

import java.util.Arrays;

import kotlin.Unit;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** One randomized install slot. The host owns the order, repetition and stopping rule. */
@RunWith(AndroidJUnit4.class)
@LargeTest
public final class PairedHomeBenchmark {
    @Rule
    public final MacrobenchmarkRule benchmarkRule = new MacrobenchmarkRule();

    @Test
    public void coldHomeAndScroll() {
        // Keep ordinary profile qualification and standalone scrolling unchanged.
        String turn = InstrumentationRegistry.getArguments().getString("androidx.benchmark.output.payload.turn");
        Assume.assumeTrue(turn != null && !turn.isEmpty());
        // Optional trace attribution only; ordinary paired verdicts leave this disabled.
        final boolean diagnostic = "true".equals(
                InstrumentationRegistry.getArguments().getString("nuvio.benchmark.phaseTrace"));
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        UiDevice device = UiDevice.getInstance(instrumentation);
        benchmarkRule.measureRepeated(
                StartupReadiness.TARGET_APP_PACKAGE,
                Arrays.asList(new StartupTimingMetric(), new FrameTimingMetric(), new ArtMetric(),
                        new MemoryUsageMetric(MemoryUsageMetric.Mode.Max)),
                new CompilationMode.Partial(BaselineProfileMode.Require),
                StartupMode.COLD,
                1,
                scope -> {
                    scope.pressHome();
                    return Unit.INSTANCE;
                },
                scope -> {
                    boolean phaseTrace = diagnostic && scope.getIteration() != null;
                    long start = SystemClock.elapsedRealtime();
                    long ready;
                    if (phaseTrace) Trace.beginSection("nuvio.paired.launch_ready");
                    try {
                        scope.startActivityAndWait();
                        StartupReadiness.awaitHomeAndFullyDrawn(device, "coldHomeAndScroll", scope.getIteration());
                        ready = SystemClock.elapsedRealtime();
                    } finally {
                        if (phaseTrace) Trace.endSection();
                    }
                    String feed = "nuvio_benchmark_home_scroll";
                    int down;
                    if (phaseTrace) Trace.beginSection("nuvio.paired.scroll_down");
                    try {
                        down = scroll(device, feed, Direction.DOWN, 0);
                    } finally {
                        if (phaseTrace) Trace.endSection();
                    }
                    String row = "nuvio_benchmark_catalog_row";
                    if (phaseTrace) Trace.beginSection("nuvio.paired.shelf_wait");
                    try {
                        if (!StartupReadiness.waitForMarker(device, row, StartupReadiness.HOME_BROWSE_MARKER_TIMEOUT_MS)
                                || StartupReadiness.targetScrollableMarker(device, row) == null) {
                            throw new AssertionError("Expected a populated scrollable catalogue shelf");
                        }
                    } finally {
                        if (phaseTrace) Trace.endSection();
                    }
                    long end;
                    if (phaseTrace) Trace.beginSection("nuvio.paired.scroll_up");
                    try {
                        scroll(device, feed, Direction.UP, down);
                        end = SystemClock.elapsedRealtime();
                    } finally {
                        if (phaseTrace) Trace.endSection();
                    }
                    if (phaseTrace) Trace.beginSection("nuvio.paired.final_marker_check");
                    try {
                        if (!StartupReadiness.targetMarkerHasVisibleBounds(device, feed)) {
                            throw new AssertionError("Lost visible Home feed after scrolling");
                        }
                    } finally {
                        if (phaseTrace) Trace.endSection();
                    }
                    if (scope.getIteration() != null) {
                        Bundle result = new Bundle();
                        result.putString(Instrumentation.REPORT_KEY_STREAMRESULT,
                                "NUVIO_JOURNEY " + turn + " " + (ready - start) + " " + (end - start));
                        instrumentation.sendStatus(0, result);
                    }
                    return Unit.INSTANCE;
                }
        );
    }

    private static final class SwipeWitness {
        final AccessibilityNodeInfo node;
        final int windowId;
        final Rect bounds;
        final Rect nodeBounds;
        final Rect windowBounds;

        SwipeWitness(AccessibilityNodeInfo node, int windowId, Rect bounds,
                Rect nodeBounds, Rect windowBounds) {
            this.node = node;
            this.windowId = windowId;
            this.bounds = bounds;
            this.nodeBounds = nodeBounds;
            this.windowBounds = windowBounds;
        }
    }

    /** Read-only acquisition; a stale-node retry must never inject a second gesture. */
    private static SwipeWitness acquireSwipeWitness(UiDevice device, String feed) {
        UiWindow active = device.findWindow(By.Window.active(true));
        if (active == null || active.getDisplayId() != Display.DEFAULT_DISPLAY
                || !StartupReadiness.TARGET_APP_PACKAGE.equals(active.getPackageName())) return null;
        int windowId = active.getId();
        UiObject2 target = active.findObject(StartupReadiness.composeTagSelector(feed));
        if (target == null || target.getDisplayId() != Display.DEFAULT_DISPLAY) return null;
        Rect bounds = target.getVisibleBounds();
        AccessibilityNodeInfo node = target.getAccessibilityNodeInfo();
        if (node.getWindowId() != windowId
                || !StartupReadiness.TARGET_APP_PACKAGE.equals(String.valueOf(node.getPackageName()))
                || !feed.equals(node.getViewIdResourceName())
                || !node.isScrollable() || !node.isVisibleToUser()) return null;
        AccessibilityWindowInfo window = node.getWindow();
        if (window == null) return null;
        try {
            if (window.getId() != windowId || !window.isActive()) return null;
            Rect windowBounds = new Rect();
            window.getBoundsInScreen(windowBounds);
            // UI Automator can return its original rectangle for a disjoint clip.
            // The refreshed node and its prior clipped bounds must still overlap.
            Rect nodeBounds = new Rect();
            node.getBoundsInScreen(nodeBounds);
            // Recheck both the actual window and the display used by device.swipe().
            if (!bounds.intersect(nodeBounds)
                    || !bounds.intersect(windowBounds)
                    || !bounds.intersect(0, 0, device.getDisplayWidth(), device.getDisplayHeight())
                    || bounds.width() <= 0 || bounds.height() <= 0) return null;
            return new SwipeWitness(node, windowId, bounds, nodeBounds, windowBounds);
        } finally {
            window.recycle();
        }
    }

    private static int scroll(UiDevice device, String feed, Direction direction, int previous) {
        SwipeWitness witness = StaleNodeRetry.run(() -> acquireSwipeWitness(device, feed));
        if (witness == null) throw new AssertionError("Expected a visible scrollable Home feed in the active target window");
        Rect bounds = witness.bounds;
        boolean down = direction == Direction.DOWN;
        int top = bounds.top + bounds.height() / 6;
        int bottom = Math.min(bounds.bottom - 1, bounds.bottom - bounds.height() / 6);
        if (bottom <= top) throw new AssertionError("Home feed swipe has no positive travel");
        // Compose emits the vertical position, not necessarily a pixel delta.
        // Require motion of this feed, not an unrelated carousel or startup frame.
        long[] swipeStartedAt = {Long.MAX_VALUE};
        Integer position = device.performActionAndWait(() -> {
            // The accessibility lookup and screen-level gesture are not atomic.
            // Abort if the exact active target or geometry changed before injection.
            SwipeWitness current = acquireSwipeWitness(device, feed);
            if (current == null || current.windowId != witness.windowId
                    || !witness.node.equals(current.node)
                    || !witness.bounds.equals(current.bounds)
                    || !witness.nodeBounds.equals(current.nodeBounds)
                    || !witness.windowBounds.equals(current.windowBounds)) {
                throw new AssertionError("Home feed target changed before swipe");
            }
            swipeStartedAt[0] = SystemClock.uptimeMillis();
            if (!device.swipe(bounds.centerX(), down ? bottom : top,
                    bounds.centerX(), down ? top : bottom, 40)) {
                throw new AssertionError("Could not inject Home swipe");
            }
        }, new EventCondition<Integer>() {
            private Integer observed;

            @Override
            public boolean accept(AccessibilityEvent event) {
                if (event.getEventType() != AccessibilityEvent.TYPE_VIEW_SCROLLED
                        || event.getEventTime() < swipeStartedAt[0]
                        || event.getWindowId() != witness.windowId
                        || !StartupReadiness.TARGET_APP_PACKAGE.equals(String.valueOf(event.getPackageName()))) {
                    return false;
                }
                int y = event.getScrollY();
                if (y < 0 || (down ? y <= previous : y >= previous)) return false;
                AccessibilityNodeInfo source = event.getSource();
                if (source == null) return false;
                try {
                    if (source.getWindowId() != witness.windowId
                            || !StartupReadiness.TARGET_APP_PACKAGE.equals(String.valueOf(source.getPackageName()))
                            || !feed.equals(source.getViewIdResourceName())
                            || !witness.node.equals(source)) return false;
                    observed = y;
                    return true;
                } finally {
                    source.recycle();
                }
            }

            @Override
            public Integer getResult() {
                return observed;
            }
        }, 5000L);
        if (position == null) throw new AssertionError("No verified Home scroll " + direction);
        return position;
    }
}

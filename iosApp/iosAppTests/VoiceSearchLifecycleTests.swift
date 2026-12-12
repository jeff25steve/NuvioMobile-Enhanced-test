import XCTest
@testable import Nuvio

final class VoiceSearchLifecycleTests: XCTestCase {
    func testPreparationGateEndsWhenCaptureStartsOrSessionTerminates() {
        var lifecycle = VoiceSearchLifecycle()
        let session = lifecycle.begin()

        XCTAssertTrue(lifecycle.isPreparing(session))
        XCTAssertTrue(lifecycle.markListening(session))
        XCTAssertFalse(lifecycle.isPreparing(session))
        XCTAssertTrue(lifecycle.terminate(sessionID: session, as: .cancelled))
        XCTAssertFalse(lifecycle.isPreparing(session))
    }

    func testFinalResultCanOnlyBePublishedAfterInputFinalization() {
        var lifecycle = VoiceSearchLifecycle()
        let session = lifecycle.begin()

        XCTAssertTrue(lifecycle.isCurrent(session))
        XCTAssertFalse(lifecycle.canPublishFinalResult(session))
        XCTAssertTrue(lifecycle.markListening(session))
        XCTAssertTrue(lifecycle.acceptsAudio(session))
        XCTAssertFalse(lifecycle.canPublishFinalResult(session))
        XCTAssertTrue(lifecycle.beginFinalization(session))
        XCTAssertFalse(lifecycle.acceptsAudio(session))
        XCTAssertTrue(lifecycle.canPublishFinalResult(session))

        XCTAssertTrue(lifecycle.terminate(sessionID: session, as: .completed))
        XCTAssertEqual(lifecycle.phase, .completed)
        XCTAssertFalse(lifecycle.isCurrent(session))
        XCTAssertFalse(lifecycle.canPublishFinalResult(session))
    }

    func testCancellationDuringPreparationFencesLateStartupCompletion() {
        var lifecycle = VoiceSearchLifecycle()
        let session = lifecycle.begin()

        XCTAssertTrue(lifecycle.terminate(sessionID: session, as: .cancelled))
        XCTAssertEqual(lifecycle.phase, .cancelled)
        XCTAssertFalse(lifecycle.markListening(session))
        XCTAssertFalse(lifecycle.isCurrent(session))
        XCTAssertFalse(lifecycle.canPublishFinalResult(session))
    }

    func testCancellationWhileListeningFencesLatePartialAndFinalCallbacks() {
        var lifecycle = VoiceSearchLifecycle()
        let session = lifecycle.begin()
        XCTAssertTrue(lifecycle.markListening(session))

        XCTAssertTrue(lifecycle.terminate(sessionID: session, as: .cancelled))
        XCTAssertFalse(lifecycle.acceptsAudio(session))
        XCTAssertFalse(lifecycle.beginFinalization(session))
        XCTAssertFalse(lifecycle.canPublishFinalResult(session))
    }

    func testNaturalLegacyFinalCanAdvanceFromListeningToFinalization() {
        var lifecycle = VoiceSearchLifecycle()
        let session = lifecycle.begin()
        XCTAssertTrue(lifecycle.markListening(session))
        XCTAssertTrue(lifecycle.prepareFinalResult(session))
        XCTAssertEqual(lifecycle.phase, .finalizing)
        XCTAssertTrue(lifecycle.canPublishFinalResult(session))
    }

    func testAudioConfigurationChangeCanRetireAnActiveCapture() {
        var lifecycle = VoiceSearchLifecycle()
        let session = lifecycle.begin()
        XCTAssertTrue(lifecycle.markListening(session))

        XCTAssertTrue(lifecycle.terminate(sessionID: session, as: .interrupted))
        XCTAssertEqual(lifecycle.phase, .interrupted)
        XCTAssertFalse(lifecycle.acceptsAudio(session))
        XCTAssertFalse(lifecycle.canPublishFinalResult(session))
    }

    func testInterruptionDuringFinalizationRejectsTheLateAnalyzerResult() {
        var lifecycle = VoiceSearchLifecycle()
        let session = lifecycle.begin()
        XCTAssertTrue(lifecycle.markListening(session))
        XCTAssertTrue(lifecycle.beginFinalization(session))

        XCTAssertTrue(lifecycle.terminate(sessionID: session, as: .interrupted))
        XCTAssertEqual(lifecycle.phase, .interrupted)
        XCTAssertFalse(lifecycle.canPublishFinalResult(session))
        XCTAssertFalse(lifecycle.terminate(sessionID: session, as: .completed))
    }

    func testReplacingSessionInvalidatesAllCallbacksFromThePreviousGeneration() {
        var lifecycle = VoiceSearchLifecycle()
        let previous = lifecycle.begin()
        XCTAssertTrue(lifecycle.markListening(previous))

        let replacement = lifecycle.begin()

        XCTAssertNotEqual(previous, replacement)
        XCTAssertFalse(lifecycle.isCurrent(previous))
        XCTAssertTrue(lifecycle.isCurrent(replacement))
        XCTAssertFalse(lifecycle.beginFinalization(previous))
        XCTAssertTrue(lifecycle.markListening(replacement))
    }

    func testBoundedAudioInputBufferDetectsDroppedBuffers() {
        let (stream, continuation) = AsyncStream.makeStream(
            of: Int.self,
            bufferingPolicy: .bufferingOldest(1)
        )
        let iterator = stream.makeAsyncIterator()

        XCTAssertFalse(voiceSearchAudioInputWasDropped(continuation.yield(1)))
        XCTAssertTrue(voiceSearchAudioInputWasDropped(continuation.yield(2)))

        continuation.finish()
        _ = iterator
    }

    func testLifecycleCannotSkipOrRepeatFinalizationTransitions() {
        var lifecycle = VoiceSearchLifecycle()
        let session = lifecycle.begin()

        XCTAssertFalse(lifecycle.beginFinalization(session))
        XCTAssertTrue(lifecycle.markListening(session))
        XCTAssertTrue(lifecycle.beginFinalization(session))
        XCTAssertFalse(lifecycle.beginFinalization(session))
    }
}

final class VoiceSearchWaveformFrameDeltaTests: XCTestCase {
    func testFrameDeltaTracksCommonDisplayRefreshRates() {
        for framesPerSecond in [24, 30, 60, 120, 144] {
            let expected = CGFloat(1) / CGFloat(framesPerSecond)
            let actual = voiceSearchWaveformFrameDelta(
                previousTimestamp: 100,
                timestamp: 100 + 1 / CFTimeInterval(framesPerSecond),
                initialFramesPerSecond: 60
            )
            XCTAssertEqual(actual, expected, accuracy: 0.00001)
        }
    }

    func testFirstFrameUsesTheCompactOrExpandedTargetRate() {
        let expanded = voiceSearchWaveformFrameDelta(
            previousTimestamp: 0,
            timestamp: 10,
            initialFramesPerSecond: 60
        )
        let compact = voiceSearchWaveformFrameDelta(
            previousTimestamp: 0,
            timestamp: 10,
            initialFramesPerSecond: 30
        )

        XCTAssertEqual(expanded, 1 / 60, accuracy: 0.00001)
        XCTAssertEqual(compact, 1 / 30, accuracy: 0.00001)
    }

    func testFrameDeltaClampsLongPausesAndRejectsInvalidTimestamps() {
        XCTAssertEqual(
            voiceSearchWaveformFrameDelta(
                previousTimestamp: 1,
                timestamp: 10,
                initialFramesPerSecond: 60
            ),
            1 / 15,
            accuracy: 0.00001
        )
        XCTAssertEqual(
            voiceSearchWaveformFrameDelta(
                previousTimestamp: 10,
                timestamp: 9,
                initialFramesPerSecond: 60
            ),
            0
        )
        XCTAssertEqual(
            voiceSearchWaveformFrameDelta(
                previousTimestamp: 1,
                timestamp: .nan,
                initialFramesPerSecond: 60
            ),
            0
        )
    }
}


final class VoiceSearchWaveformLayoutTests: XCTestCase {
    func testExpandedNativeBarCapsWaveformAtThirtyPoints() {
        XCTAssertEqual(
            voiceSearchWaveformCanvasHeight(surfaceHeight: 62),
            30,
            accuracy: 0.0001
        )
    }

    func testCompactNativeBarContractsWaveformToTwentyTwoPoints() {
        XCTAssertEqual(
            voiceSearchWaveformCanvasHeight(surfaceHeight: 44),
            22,
            accuracy: 0.0001
        )
    }

    func testCollapsedNativeBarDoesNotExpandWaveformBeyondTwentyTwoPoints() {
        XCTAssertEqual(
            voiceSearchWaveformCanvasHeight(surfaceHeight: 40),
            22,
            accuracy: 0.0001
        )
    }

    func testInvalidNativeBarHeightUsesSafeExpandedViewport() {
        XCTAssertEqual(
            voiceSearchWaveformCanvasHeight(surfaceHeight: .nan),
            30,
            accuracy: 0.0001
        )
    }
}

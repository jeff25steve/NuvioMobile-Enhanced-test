import AVFoundation
import Foundation
import XCTest
@testable import Nuvio

final class PlayerAudioRouteChangePolicyTests: XCTestCase {
    func testReloadsForRouteConfigurationChangeWhenOutputPortsAreUnchanged() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .routeConfigurationChange,
                previousOutputUIDs: ["bluetooth-device"],
                currentOutputUIDs: ["bluetooth-device"]
            )
        )
    }

    func testRouteConfigurationChangeDoesNotPausePlayback() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .routeConfigurationChange,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.bluetoothA2DP]
            )
        )
    }

    func testPausesWhenUSBPersonalAudioOutputIsRemoved() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.usbAudio],
                currentOutputs: [.builtInSpeaker]
            )
        )
    }

    func testPausesWhenPersonalAudioOutputIsRemoved() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.builtInSpeaker]
            )
        )
    }

    func testDoesNotPauseWhenAnotherPersonalOutputRemainsAvailable() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.bluetoothLE]
            )
        )
    }

    func testDoesNotPauseWhenOutputIsOverridden() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .override,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.builtInSpeaker]
            )
        )
    }

    func testReloadsWhenSamePortTypeSwitchesToDifferentPhysicalDevice() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .newDeviceAvailable,
                previousOutputUIDs: ["bluetooth-headphones-a"],
                currentOutputUIDs: ["bluetooth-headphones-b"]
            )
        )
    }

    func testDoesNotReloadWhenOnlyOutputOrderChanges() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .categoryChange,
                previousOutputUIDs: ["built-in-speaker", "bluetooth-device"],
                currentOutputUIDs: ["bluetooth-device", "built-in-speaker"]
            )
        )
    }

    func testReloadsWhenNewOutputPortBecomesAvailable() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .newDeviceAvailable,
                previousOutputUIDs: ["built-in-speaker"],
                currentOutputUIDs: ["wired-headphones"]
            )
        )
    }

    func testReloadsWhenCategoryChangeReplacesOutputPorts() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .categoryChange,
                previousOutputUIDs: ["built-in-speaker"],
                currentOutputUIDs: ["bluetooth-device"]
            )
        )
    }

    func testReloadsAfterWakeWhenOutputPortsChange() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .wakeFromSleep,
                previousOutputUIDs: ["built-in-speaker"],
                currentOutputUIDs: ["wired-headphones"]
            )
        )
    }

    func testDoesNotReloadForUnchangedOutputUIDsOnUnrelatedReason() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .categoryChange,
                previousOutputUIDs: ["bluetooth-device"],
                currentOutputUIDs: ["bluetooth-device"]
            )
        )
    }
}


final class MpvTeardownGateTests: XCTestCase {
    func testTeardownGatePublishesStateAndBeginsOnlyOnce() {
        let gate = MpvTeardownGate()

        XCTAssertFalse(gate.isTeardownStarted())
        XCTAssertTrue(gate.beginTeardown())
        XCTAssertTrue(gate.isTeardownStarted())
        XCTAssertFalse(gate.beginTeardown())
        XCTAssertTrue(gate.isTeardownStarted())
    }

    func testConcurrentTeardownAttemptsOnlyBeginOnce() {
        let gate = MpvTeardownGate()
        let countLock = NSLock()
        var successfulBegins = 0

        DispatchQueue.concurrentPerform(iterations: 64) { _ in
            guard gate.beginTeardown() else { return }
            countLock.lock()
            successfulBegins += 1
            countLock.unlock()
        }

        XCTAssertEqual(successfulBegins, 1)
        XCTAssertTrue(gate.isTeardownStarted())
    }
}

import AVFoundation
import XCTest
@testable import Nuvio

final class PlayerAudioRouteChangePolicyTests: XCTestCase {
    func testPausesWhenHeadphonesAreRemovedAndRouteFallsBackToSpeaker() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.headphones],
                currentOutputs: [.builtInSpeaker]
            )
        )
    }

    func testPausesWhenBluetoothPersonalAudioDisconnects() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.builtInSpeaker]
            )
        )
    }

    func testDoesNotPauseWhenAnotherPersonalAudioRouteRemains() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.headphones],
                currentOutputs: [.bluetoothA2DP]
            )
        )
    }

    func testDoesNotPauseForNewDeviceOrUnrelatedRouteChanges() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .newDeviceAvailable,
                previousOutputs: [.builtInSpeaker],
                currentOutputs: [.headphones]
            )
        )
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(reason: .categoryChange) == false
                ? PlayerAudioRouteChangePolicy.shouldPausePlayback(
                    reason: .categoryChange,
                    previousOutputs: [.headphones],
                    currentOutputs: [.builtInSpeaker]
                )
                : true
        )
    }

    func testReloadsAudioOutputForDeviceAvailabilityChangesOnly() {
        XCTAssertTrue(PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(reason: .newDeviceAvailable))
        XCTAssertTrue(PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(reason: .oldDeviceUnavailable))
        XCTAssertTrue(PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(reason: .override))
        XCTAssertFalse(PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(reason: .categoryChange))
    }
}

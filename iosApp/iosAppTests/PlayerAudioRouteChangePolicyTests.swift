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
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .categoryChange,
                previousOutputs: [.headphones],
                currentOutputs: [.builtInSpeaker]
            )
        )
    }

    func testReloadsAudioOutputOnlyWhenTheOutputRouteActuallyChanges() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .newDeviceAvailable,
                previousOutputs: [.builtInSpeaker],
                currentOutputs: [.headphones]
            )
        )
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.headphones],
                currentOutputs: [.builtInSpeaker]
            )
        )
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .override,
                previousOutputs: [.builtInSpeaker],
                currentOutputs: [.headphones]
            )
        )
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .newDeviceAvailable,
                previousOutputs: [.builtInSpeaker],
                currentOutputs: [.builtInSpeaker]
            )
        )
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.headphones],
                currentOutputs: [.headphones]
            )
        )
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .override,
                previousOutputs: [.builtInSpeaker, .headphones],
                currentOutputs: [.headphones, .builtInSpeaker]
            )
        )
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .categoryChange,
                previousOutputs: [.headphones],
                currentOutputs: [.builtInSpeaker]
            )
        )
    }

    func testReloadsAudioOutputWhenPortConfigurationChangesWithoutChangingPorts() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .routeConfigurationChange,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.bluetoothA2DP]
            )
        )
    }

    func testNewInputDoesNotReloadAnUnchangedOutputRoute() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .newDeviceAvailable,
                previousOutputs: [.builtInSpeaker],
                currentOutputs: [.builtInSpeaker]
            )
        )
    }
}

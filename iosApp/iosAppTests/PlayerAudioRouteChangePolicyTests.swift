import AVFoundation
import XCTest
@testable import Nuvio

final class PlayerAudioRouteChangePolicyTests: XCTestCase {
    func testReloadsForRouteConfigurationChangeWhenOutputPortsAreUnchanged() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .routeConfigurationChange,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.bluetoothA2DP]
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
}

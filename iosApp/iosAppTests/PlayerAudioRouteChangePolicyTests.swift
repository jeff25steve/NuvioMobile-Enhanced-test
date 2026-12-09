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

    func testPausesWhenPersonalAudioOutputIsRemoved() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldPausePlayback(
                reason: .oldDeviceUnavailable,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.builtInSpeaker]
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

    func testReloadsWhenNewOutputPortBecomesAvailable() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .newDeviceAvailable,
                previousOutputs: [.builtInSpeaker],
                currentOutputs: [.headphones]
            )
        )
    }

    func testReloadsWhenCategoryChangeReplacesOutputPorts() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .categoryChange,
                previousOutputs: [.builtInSpeaker],
                currentOutputs: [.bluetoothA2DP]
            )
        )
    }

    func testReloadsAfterWakeWhenOutputPortsChange() {
        XCTAssertTrue(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .wakeFromSleep,
                previousOutputs: [.builtInSpeaker],
                currentOutputs: [.headphones]
            )
        )
    }

    func testDoesNotReloadForUnchangedPortsOnUnrelatedReason() {
        XCTAssertFalse(
            PlayerAudioRouteChangePolicy.shouldReloadAudioOutput(
                reason: .categoryChange,
                previousOutputs: [.bluetoothA2DP],
                currentOutputs: [.bluetoothA2DP]
            )
        )
    }
}


final class MpvAudioOutputReloadCommandTests: XCTestCase {
    func testReloadUsesTheExplicitMpvAudioOutputCommand() {
        var commands: [String] = []
        MpvAudioOutputReloadCommand.execute { commands.append($0) }
        XCTAssertEqual(commands, ["ao-reload"])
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
}

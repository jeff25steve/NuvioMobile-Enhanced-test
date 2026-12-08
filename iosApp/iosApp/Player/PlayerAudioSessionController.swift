import AVFoundation
import CallKit

enum PlayerAudioRouteChangePolicy {
    private static let personalAudioPorts: Set<AVAudioSession.Port> = [
        .headphones,
        .bluetoothA2DP,
        .bluetoothHFP,
        .bluetoothLE,
    ]

    static func shouldPausePlayback(
        reason: AVAudioSession.RouteChangeReason,
        previousOutputs: [AVAudioSession.Port],
        currentOutputs: [AVAudioSession.Port]
    ) -> Bool {
        guard reason == .oldDeviceUnavailable else { return false }
        let previousHadPersonalOutput = previousOutputs.contains { personalAudioPorts.contains($0) }
        let currentHasPersonalOutput = currentOutputs.contains { personalAudioPorts.contains($0) }
        return previousHadPersonalOutput && !currentHasPersonalOutput
    }

    static func shouldReloadAudioOutput(
        reason: AVAudioSession.RouteChangeReason,
        previousOutputs: [AVAudioSession.Port],
        currentOutputs: [AVAudioSession.Port]
    ) -> Bool {
        // Apple can report route changes caused by category changes, device wake, or
        // unavailable routes as well as device plug/unplug. Any actual output-port change
        // needs mpv's audio output rebuilt, regardless of which system reason caused it.
        // routeConfigurationChange is special: port identity can stay the same while its
        // I/O configuration (for example the selected data source) changes.
        if reason == .routeConfigurationChange { return true }
        return Set(previousOutputs) != Set(currentOutputs)
    }
}

/// Keeps normal playback eligible for Now Playing without taking audio away from calls.
final class PlayerAudioSessionController: NSObject, CXCallObserverDelegate {
    private let callObserver = CXCallObserver()
    private var isActive = false
    private var interruptionObserver: NSObjectProtocol?
    private var routeChangeObserver: NSObjectProtocol?
    var onConfigurationChanged: (() -> Void)?
    var onRouteChanged: ((
        AVAudioSession.RouteChangeReason,
        AVAudioSessionRouteDescription?,
        AVAudioSessionRouteDescription
    ) -> Void)?

    func activate() {
        if !isActive {
            isActive = true
            callObserver.setDelegate(self, queue: .main)
            interruptionObserver = NotificationCenter.default.addObserver(
                forName: AVAudioSession.interruptionNotification,
                object: AVAudioSession.sharedInstance(), queue: .main
            ) { [weak self] notification in
                guard let self, self.isActive,
                      let value = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                      AVAudioSession.InterruptionType(rawValue: value) == .ended else { return }
                // Restore the session, but leave the player's play/pause decision unchanged.
                self.configure()
            }
            routeChangeObserver = NotificationCenter.default.addObserver(
                forName: AVAudioSession.routeChangeNotification,
                object: AVAudioSession.sharedInstance(),
                queue: .main
            ) { [weak self] notification in
                guard let self, self.isActive,
                      let value = notification.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
                      let reason = AVAudioSession.RouteChangeReason(rawValue: value) else { return }
                let previousRoute = notification.userInfo?[AVAudioSessionRouteChangePreviousRouteKey]
                    as? AVAudioSessionRouteDescription
                self.onRouteChanged?(reason, previousRoute, AVAudioSession.sharedInstance().currentRoute)
            }
        }
        configure()
    }

    func deactivate() {
        isActive = false
        callObserver.setDelegate(nil, queue: nil)
        if let interruptionObserver {
            NotificationCenter.default.removeObserver(interruptionObserver)
            self.interruptionObserver = nil
        }
        if let routeChangeObserver {
            NotificationCenter.default.removeObserver(routeChangeObserver)
            self.routeChangeObserver = nil
        }
        do {
            try AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        } catch {
            print("[NowPlaying] Failed to deactivate audio session: \(error)")
        }
    }

    func callObserver(_ callObserver: CXCallObserver, callChanged call: CXCall) {
        guard isActive else { return }
        // Include ringing, outgoing and held calls, and keep mixing until the last call ends.
        // Use the event for this call even if the observer's snapshot hasn't caught up yet.
        let hasCall = !call.hasEnded || callObserver.calls.contains {
            $0.uuid != call.uuid && !$0.hasEnded
        }
        configure(hasCall: hasCall)
    }

    private func configure(hasCall: Bool? = nil) {
        let session = AVAudioSession.sharedInstance()
        let mixing = hasCall ?? callObserver.calls.contains { !$0.hasEnded }
        let options: AVAudioSession.CategoryOptions = mixing ? [.mixWithOthers] : []
        // Declare video so iOS does not present playback as music; long-form policies cannot mix.
        let policy: AVAudioSession.RouteSharingPolicy = mixing ? .default : .longFormVideo
        do {
            if session.category != .playback || session.mode != .moviePlayback ||
                session.categoryOptions != options || session.routeSharingPolicy != policy {
                try session.setCategory(.playback, mode: .moviePlayback, policy: policy, options: options)
            }
            try session.setActive(true)
            onConfigurationChanged?()
        } catch {
            print("[NowPlaying] Failed to activate audio session (call mixing: \(mixing)): \(error)")
        }
    }

    deinit {
        if let interruptionObserver {
            NotificationCenter.default.removeObserver(interruptionObserver)
        }
        if let routeChangeObserver {
            NotificationCenter.default.removeObserver(routeChangeObserver)
        }
    }
}

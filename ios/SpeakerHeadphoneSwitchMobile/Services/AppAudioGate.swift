import AVFAudio

/// Volume that belongs to this app's audio graph. iOS does not expose a safe
/// API for changing the device-wide volume, so the switch flow uses this gate.
final class AppAudioGate {
    private let engine = AVAudioEngine()

    var volume: Float {
        get { engine.mainMixerNode.outputVolume }
        set { engine.mainMixerNode.outputVolume = max(0, min(newValue, 1)) }
    }

    func setVolume(_ value: Float) {
        volume = value
    }
}

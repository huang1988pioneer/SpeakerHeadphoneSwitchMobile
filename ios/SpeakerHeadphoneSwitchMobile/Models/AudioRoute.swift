import AVFAudio

enum MobileRouteKind: String, CaseIterable, Identifiable {
    case speaker
    case wired
    case bluetoothSpeaker
    case bluetooth
    case other

    var id: String { rawValue }

    var title: String {
        switch self {
        case .speaker: return "手機喇叭"
        case .wired: return "有線耳機"
        case .bluetoothSpeaker: return "藍牙喇叭"
        case .bluetooth: return "藍牙耳機"
        case .other: return "其他輸出"
        }
    }

    var shortTitle: String {
        switch self {
        case .speaker: return "喇叭"
        case .wired: return "有線"
        case .bluetoothSpeaker: return "藍牙喇叭"
        case .bluetooth: return "藍牙"
        case .other: return "其他"
        }
    }

    var systemSymbol: String {
        switch self {
        case .speaker: return "speaker.wave.3.fill"
        case .wired: return "headphones"
        case .bluetoothSpeaker: return "hifispeaker.2.fill"
        case .bluetooth: return "dot.radiowaves.left.and.right"
        case .other: return "hifispeaker.fill"
        }
    }

    init(portType: AVAudioSession.Port, portName: String = "") {
        let name = portName.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: .current)
        switch portType {
        case .builtInSpeaker:
            self = .speaker
        case .headphones, .headsetMic, .lineOut, .usbAudio:
            self = .wired
        case .bluetoothA2DP, .bluetoothHFP, .bluetoothLE:
            let headphoneTokens = [
                "headphone", "headset", "earbud", "airpod", "buds", "quietcomfort",
                "wh-", "wf-", "momentum", "freebuds", "galaxy buds", "pixel buds"
            ]
            if headphoneTokens.contains(where: { name.contains($0) }) {
                self = .bluetooth
            } else {
                let speakerTokens = [
                    "speaker", "soundbar", "loudspeaker", "soundlink", "homepod", "sonos",
                    "jbl flip", "jbl charge", "jbl xtreme", "jbl boombox", "ue boom",
                    "megaboom", "wonderboom", "echo", "nest audio", "beats pill", "roam"
                ]
                self = speakerTokens.contains(where: { name.contains($0) }) || name.contains("喇叭")
                    ? .bluetoothSpeaker
                    : .bluetooth
            }
        default:
            self = .other
        }
    }
}

/// Saved roles are preferences for this app's audio session, not iOS defaults.
enum DefaultRouteSlot: String, CaseIterable, Identifiable {
    case speaker
    case wired
    case bluetoothSpeaker
    case bluetooth

    var id: String { rawValue }

    var title: String {
        switch self {
        case .speaker: return "預設喇叭"
        case .wired: return "預設耳機"
        case .bluetoothSpeaker: return "預設藍牙喇叭"
        case .bluetooth: return "預設藍牙耳機"
        }
    }

    var acceptedKind: MobileRouteKind {
        switch self {
        case .speaker: return .speaker
        case .wired: return .wired
        case .bluetoothSpeaker: return .bluetoothSpeaker
        case .bluetooth: return .bluetooth
        }
    }
}

struct AudioRouteOption: Identifiable, Hashable {
    let id: String
    let name: String
    let kind: MobileRouteKind
    let portType: String
    var isCurrent: Bool
}

struct DefaultRoute: Identifiable {
    let slot: DefaultRouteSlot
    var route: AudioRouteOption?
    var savedName: String?

    var id: String { slot.id }

    var displayName: String {
        if let route { return route.name }
        if let savedName { return "\(savedName)（未連線）" }
        return "尚未指定"
    }
}

enum RouteStatusLevel {
    case info
    case progress
    case success
    case warning
    case error

    var colorName: String {
        switch self {
        case .info: return "routeInfo"
        case .progress: return "routeAccent"
        case .success: return "routeSuccess"
        case .warning: return "routeWarning"
        case .error: return "routeError"
        }
    }
}

struct RouteStatus {
    var title: String
    var detail: String
    var level: RouteStatusLevel
}

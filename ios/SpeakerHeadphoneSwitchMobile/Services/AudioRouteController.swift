import AVFAudio
import Combine
import UIKit
import Foundation

@MainActor
final class AudioRouteController: ObservableObject {
    @Published private(set) var routes: [AudioRouteOption] = []
    @Published private(set) var currentRoute: AudioRouteOption?
    @Published private(set) var isBusy = false
    @Published private(set) var status = RouteStatus(
        title: "",
        detail: "",
        level: .info
    )
    @Published private(set) var gatePercent = 0
    @Published var targetPercent = UserDefaults.standard.object(forKey: "target") as? Int ?? 50 {
        didSet { preferences.set(targetPercent, forKey: "target") }
    }
    @Published var bluetoothSpeaker = UserDefaults.standard.bool(forKey: "btSpeaker") {
        didSet { preferences.set(bluetoothSpeaker, forKey: "btSpeaker") }
    }
    @Published var bluetoothHeadphones = UserDefaults.standard.bool(forKey: "btHeadphones") {
        didSet { preferences.set(bluetoothHeadphones, forKey: "btHeadphones") }
    }
    @Published private(set) var defaults: [DefaultRoute] = DefaultRouteSlot.allCases.map {
        DefaultRoute(slot: $0, route: nil, savedName: nil)
    }

    let session = AVAudioSession.sharedInstance()
    let gate = AppAudioGate()
    private let preferences = UserDefaults.standard
    private var notificationTokens: [NSObjectProtocol] = []
    private var setupDone = false
    private var previewPlayer: AVAudioPlayerNode?
    private var previewEngine: AVAudioEngine?
    private var previewOutput: String?

    init() {
        gatePercent = Int((gate.volume * 100).rounded())
        observeRouteChanges()
        configureSession()
    }

    deinit {
        notificationTokens.forEach(NotificationCenter.default.removeObserver)
    }

    func configureSession() {
        do {
            try session.setCategory(
                .playAndRecord,
                mode: .default,
                options: [.allowBluetoothHFP, .allowBluetoothA2DP, .defaultToSpeaker, .mixWithOthers]
            )
            try session.setActive(true, options: [])
            setupDone = true
            refresh()
        } catch {
            setupDone = false
            status = RouteStatus(
                title: "無法啟用音訊工作階段",
                detail: "iOS 拒絕啟用本 App 的音訊路由：\(error.localizedDescription)",
                level: .error
            )
            refresh()
        }
    }

    func refresh() {
        let previousID = currentRoute?.id
        let currentPorts = session.currentRoute.outputs
        let currentUIDs = Set(currentPorts.map(\.uid))
        var descriptions: [AVAudioSessionPortDescription] = currentPorts
        if let inputs = session.availableInputs {
            descriptions.append(contentsOf: inputs)
        }

        var seen = Set<String>()
        routes = descriptions.compactMap { port in
            guard seen.insert(port.uid).inserted else { return nil }
            var kind = MobileRouteKind(portType: port.portType, portName: port.portName)
            if kind == .bluetooth || kind == .bluetoothSpeaker,
               let saved = preferences.string(forKey: "kind." + port.uid),
               let manual = MobileRouteKind(rawValue: saved),
               manual == .bluetooth || manual == .bluetoothSpeaker {
                kind = manual
            }
            // Input-only microphones are not useful output choices. Keep the
            // built-in mic out, but retain headset/Bluetooth/USB ports.
            guard kind != .other || port.portType == .lineOut else { return nil }
            return AudioRouteOption(
                id: port.uid,
                name: port.portName.isEmpty ? kind.title : port.portName,
                kind: kind,
                portType: port.portType.rawValue,
                isCurrent: currentUIDs.contains(port.uid)
            )
        }
        .sorted { lhs, rhs in
            if lhs.isCurrent != rhs.isCurrent { return lhs.isCurrent }
            if lhs.kind == .speaker && rhs.kind != .speaker { return true }
            if lhs.kind != .speaker && rhs.kind == .speaker { return false }
            return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
        }

        if !routes.contains(where: { $0.kind == .speaker }), session.isInputAvailable,
           UIDevice.current.userInterfaceIdiom == .phone {
            routes.append(AudioRouteOption(id: "builtin-speaker", name: "手機喇叭", kind: .speaker,
                                           portType: AVAudioSession.Port.builtInSpeaker.rawValue, isCurrent: false))
        }
        currentRoute = routes.first(where: { $0.isCurrent }) ?? currentPorts.first.map { port in
            AudioRouteOption(
                id: port.uid,
                name: port.portName,
                kind: MobileRouteKind(portType: port.portType, portName: port.portName),
                portType: port.portType.rawValue,
                isCurrent: true
            )
        }
        if let previewOutput, previewOutput != currentRoute?.id {
            endPreview(completed: false)
        } else if !isBusy && status.level == .success && previousID != currentRoute?.id {
            updateStatus(title: "輸出已變更", detail: currentRoute?.name ?? "等待確認輸出", level: .info)
        }
        rebuildDefaults()
    }

    func rescan() {
        guard !isBusy else { return }
        if !setupDone { configureSession() }
        guard setupDone else { return }
        refresh()
        updateStatus(title: "已重新掃描", detail: "裝置清單已更新。", level: .info)
    }

    func toggle() {
        guard !isBusy else { return }
        guard let target = targetRoute else {
            status = RouteStatus(
                title: "沒有可切換的外接裝置",
                detail: "請先插入有線耳機，或連接藍牙喇叭／藍牙耳機，再重新掃描。",
                level: .warning
            )
            return
        }
        select(target)
    }

    func select(_ target: AudioRouteOption) {
        guard !isBusy, setupDone, routes.contains(where: { $0.id == target.id && !$0.isCurrent }) else { return }
        isBusy = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            await performSwitch(to: target)
        }
    }

    /// Save a device as an app-local role. iOS does not expose a global default
    /// output API; the saved role is used by this app's next route switch.
    func setDefault(_ route: AudioRouteOption, for slot: DefaultRouteSlot) {
        guard route.kind == slot.acceptedKind else {
            updateStatus(
                title: "無法設定預設裝置",
                detail: "「\(slot.title)」只能指定\(slot.acceptedKind.title)。",
                level: .warning
            )
            return
        }
        preferences.set(route.id, forKey: idKey(slot))
        preferences.set(route.name, forKey: nameKey(slot))
        rebuildDefaults()
        updateStatus(
            title: "已設定\(slot.title)",
            detail: "「\(route.name)」現在是本 App 的\(slot.title)。不會改變其他 App 或 iPhone 系統的預設輸出。",
            level: .success
        )
    }

    func clearDefault(for slot: DefaultRouteSlot) {
        preferences.removeObject(forKey: idKey(slot))
        preferences.removeObject(forKey: nameKey(slot))
        rebuildDefaults()
        updateStatus(
            title: "已清除\(slot.title)",
            detail: "下次切換會使用其他可用裝置。",
            level: .info
        )
    }

    func defaultRoute(for slot: DefaultRouteSlot) -> AudioRouteOption? {
        defaults.first(where: { $0.slot == slot })?.route
    }

    func isDefault(_ route: AudioRouteOption, for slot: DefaultRouteSlot) -> Bool {
        defaultRoute(for: slot)?.id == route.id
    }

    func classifyBluetooth(_ route: AudioRouteOption, as kind: MobileRouteKind?) {
        preferences.set(kind?.rawValue, forKey: "kind." + route.id)
        refresh()
    }

    var targetRoute: AudioRouteOption? {
        guard currentRoute != nil, setupDone else { return nil }
        let speakers: [DefaultRouteSlot] = bluetoothSpeaker ? [.bluetoothSpeaker, .speaker] : [.speaker, .bluetoothSpeaker]
        let headphones: [DefaultRouteSlot] = bluetoothHeadphones ? [.bluetooth, .wired] : [.wired, .bluetooth]
        let toHeadphones = currentRoute?.kind == .speaker || currentRoute?.kind == .bluetoothSpeaker
        let order = toHeadphones ? headphones + speakers : speakers
        for slot in order {
            if let saved = defaultRoute(for: slot), !saved.isCurrent { return saved }
            if let match = routes.first(where: { $0.kind == slot.acceptedKind && !$0.isCurrent }) {
                return match
            }
        }
        return nil
    }

    private func writeGate(_ percent: Int) -> Bool {
        gate.setVolume(Float(percent) / 100)
        gatePercent = Int((gate.volume * 100).rounded())
        return gatePercent == percent
    }

    func alignVolume() {
        guard !isBusy, setupDone else { return }
        if writeGate(targetPercent) {
            updateStatus(title: "音量已對齊", detail: "本 App 音量已設為 \(gatePercent)%。", level: .success)
        } else {
            updateStatus(title: "音量設定失敗", detail: "無法確認本 App 音量。", level: .error)
        }
    }

    /// Use a separate mixer so auditioning the target never overwrites the app gain.
    func preview() {
        guard !isBusy, setupDone, let output = currentRoute, targetPercent > 0 else { return }
        let rate = 44_100
        let length = rate / 5
        let frames = AVAudioFrameCount(2 * length + rate / 20)
        guard let format = AVAudioFormat(standardFormatWithSampleRate: Double(rate), channels: 1),
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frames),
              let samples = buffer.floatChannelData?[0] else { return }
        buffer.frameLength = frames
        samples.update(repeating: 0, count: Int(frames))
        for (index, frequency) in [440.0, 660.0].enumerated() {
            let offset = index * (length + rate / 20)
            for frame in 0..<length {
                let envelope = sin(.pi * Double(frame) / Double(length - 1))
                let phase = 2 * Double.pi * frequency * Double(frame) / Double(rate)
                samples[offset + frame] = Float(0.11 * envelope * envelope * sin(phase))
            }
        }
        let engine = AVAudioEngine()
        let player = AVAudioPlayerNode()
        engine.attach(player)
        engine.connect(player, to: engine.mainMixerNode, format: format)
        player.volume = Float(targetPercent) / 100
        isBusy = true
        previewEngine = engine
        previewPlayer = player
        previewOutput = output.id
        updateStatus(title: "試聽中", detail: "「\(output.name)」 · 目標音量 \(targetPercent)%", level: .progress)
        do {
            try engine.start()
            guard session.currentRoute.outputs.contains(where: { $0.uid == output.id }) else {
                endPreview(completed: false)
                return
            }
            player.scheduleBuffer(buffer, completionCallbackType: .dataPlayedBack) { [weak self, weak player] _ in
                Task { @MainActor in
                    guard let self, let player, self.previewPlayer === player else { return }
                    self.endPreview(completed: true)
                }
            }
            player.play()
        } catch {
            endPreview(completed: false)
        }
    }

    func endPreview(completed: Bool) {
        guard let player = previewPlayer else { return }
        previewPlayer = nil
        previewOutput = nil
        player.stop()
        previewEngine?.stop()
        previewEngine = nil
        isBusy = false
        if completed {
            updateStatus(title: "試聽結束", detail: "已保留原本的 App 音量。", level: .success)
        } else {
            updateStatus(title: "已停止試聽", detail: "請確認目前的輸出裝置。", level: .warning)
        }
    }

    private func performSwitch(to target: AudioRouteOption) async {
        let original = currentRoute
        updateStatus(
            title: "步驟 1 / 3",
            detail: "先將本 App 音訊閘門降到 0%，不更動 iPhone 系統音量。",
            level: .progress
        )
        defer { isBusy = false }
        let previous = Int((gate.volume * 100).rounded())
        guard writeGate(0) else {
            updateStatus(title: "切換已停止", detail: "無法確認本 App 音量為 0%。", level: .error)
            return
        }
        try? await Task.sleep(nanoseconds: 80_000_000)

        updateStatus(
            title: "步驟 2 / 3",
            detail: "正在切換至「\(target.name)」…",
            level: .progress
        )
        let applied = apply(route: target)
        // Swift does not allow an async call on the right-hand side of `&&`
        // because the operator's second operand is an autoclosure.
        let verified: Bool
        if applied {
            verified = await waitForRoute(target)
        } else {
            verified = false
        }
        if verified {
            updateStatus(title: "步驟 3 / 3", detail: "正在設定本 App 音量至 \(targetPercent)%。", level: .progress)
        }
        var completed = false
        if verified && writeGate(targetPercent) {
            try? await Task.sleep(nanoseconds: 80_000_000)
            refresh()
            completed = currentRoute?.id == target.id || (target.kind == .speaker && currentRoute?.kind == .speaker)
        }
        guard completed else {
            var restored = false
            if writeGate(0), let original, apply(route: original), await waitForRoute(original) {
                restored = writeGate(previous)
            }
            let result = restored ? "已恢復原本輸出與音量。" : "請使用右上角的系統輸出選擇器確認連線。"
            updateStatus(title: "切換未完成", detail: "無法套用「\(target.name)」或目標音量。\(result)", level: .error)
            refresh()
            return
        }
        updateStatus(
            title: "切換完成",
            detail: "本 App 音量 \(gatePercent)%",
            level: .success
        )
    }

    private func apply(route: AudioRouteOption) -> Bool {
        do {
            if route.kind == .speaker {
                try session.overrideOutputAudioPort(.speaker)
                return true
            }

            // Clearing the speaker override lets iOS restore an attached
            // wired/A2DP output. For HFP/headset ports, preferred input also
            // selects the corresponding duplex route when available.
            try session.overrideOutputAudioPort(.none)
            if let preferredInput = session.availableInputs?.first(where: { $0.uid == route.id }) {
                try session.setPreferredInput(preferredInput)
            }
            return true
        } catch {
            updateStatus(
                title: "系統拒絕路由",
                detail: error.localizedDescription,
                level: .error
            )
            return false
        }
    }

    private func waitForRoute(_ target: AudioRouteOption) async -> Bool {
        for _ in 0..<10 {
            refresh()
            if currentRoute?.id == target.id { return true }
            if target.kind == .speaker && session.currentRoute.outputs.contains(where: {
                $0.portType == .builtInSpeaker
            }) { return true }
            try? await Task.sleep(nanoseconds: 60_000_000)
        }
        refresh()
        return currentRoute?.id == target.id
    }

    private func observeRouteChanges() {
        let center = NotificationCenter.default
        notificationTokens.append(center.addObserver(
            forName: AVAudioSession.routeChangeNotification,
            object: session,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in self?.refresh() }
        })
        notificationTokens.append(center.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: session,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.endPreview(completed: false)
                self?.configureSession()
            }
        })
        notificationTokens.append(center.addObserver(
            forName: AVAudioSession.mediaServicesWereResetNotification,
            object: session,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.endPreview(completed: false)
                self?.configureSession()
            }
        })
    }

    private func updateStatus(title: String, detail: String, level: RouteStatusLevel) {
        status = RouteStatus(title: title, detail: detail, level: level)
    }

    private func rebuildDefaults() {
        defaults = DefaultRouteSlot.allCases.map { slot in
            let savedName = preferences.string(forKey: nameKey(slot))
            let savedID = preferences.string(forKey: idKey(slot))
            let candidates = routes.filter { $0.kind == slot.acceptedKind }
            let named = candidates.filter { $0.name.caseInsensitiveCompare(savedName ?? "") == .orderedSame }
            var route = candidates.first { $0.id == savedID }
            if route == nil && slot == .speaker && savedID != nil {
                route = candidates.first
            } else if route == nil && named.count == 1 && savedID == nil {
                route = named.first
            }
            return DefaultRoute(slot: slot, route: route, savedName: savedName)
        }
    }

    private func idKey(_ slot: DefaultRouteSlot) -> String {
        "speakerHeadphoneSwitch.default.\(slot.rawValue).id"
    }

    private func nameKey(_ slot: DefaultRouteSlot) -> String {
        "speakerHeadphoneSwitch.default.\(slot.rawValue).name"
    }
}

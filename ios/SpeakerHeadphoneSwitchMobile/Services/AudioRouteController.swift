import AVFAudio
import Combine
import Foundation

@MainActor
final class AudioRouteController: ObservableObject {
    @Published private(set) var routes: [AudioRouteOption] = []
    @Published private(set) var currentRoute: AudioRouteOption?
    @Published private(set) var isBusy = false
    @Published private(set) var status = RouteStatus(
        title: "準備中",
        detail: "正在讀取 iPhone 音訊路由…",
        level: .info
    )
    @Published private(set) var gatePercent: Int = 33
    @Published private(set) var defaults: [DefaultRoute] = DefaultRouteSlot.allCases.map {
        DefaultRoute(slot: $0, route: nil, savedName: nil)
    }

    let session = AVAudioSession.sharedInstance()
    let gate = AppAudioGate()
    private let preferences = UserDefaults.standard
    private var notificationTokens: [NSObjectProtocol] = []
    private var setupDone = false

    init() {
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
        let currentPorts = session.currentRoute.outputs
        let currentUIDs = Set(currentPorts.map(\.uid))
        var descriptions: [AVAudioSessionPortDescription] = currentPorts
        if let inputs = session.availableInputs {
            descriptions.append(contentsOf: inputs)
        }

        var seen = Set<String>()
        routes = descriptions.compactMap { port in
            guard seen.insert(port.uid).inserted else { return nil }
            let kind = MobileRouteKind(portType: port.portType, portName: port.portName)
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

        currentRoute = routes.first(where: { $0.isCurrent }) ?? currentPorts.first.map { port in
            AudioRouteOption(
                id: port.uid,
                name: port.portName,
                kind: MobileRouteKind(portType: port.portType, portName: port.portName),
                portType: port.portType.rawValue,
                isCurrent: true
            )
        }
        rebuildDefaults()
    }

    func toggle() {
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
        guard !isBusy else { return }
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

    var targetRoute: AudioRouteOption? {
        guard let currentRoute else {
            return defaultRoute(for: .speaker)
                ?? routes.first(where: { $0.kind == .speaker })
                ?? routes.first
        }
        if currentRoute.kind == .speaker {
            return defaultRoute(for: .bluetooth)
                ?? defaultRoute(for: .wired)
                ?? defaultRoute(for: .bluetoothSpeaker)
                ?? routes.first(where: { $0.kind == .bluetooth })
                ?? routes.first(where: { $0.kind == .wired })
                ?? routes.first(where: { $0.kind == .bluetoothSpeaker })
        }
        return defaultRoute(for: .speaker)
            ?? routes.first(where: { $0.kind == .speaker })
    }

    private func performSwitch(to target: AudioRouteOption) async {
        let original = currentRoute
        updateStatus(
            title: "步驟 1 / 3",
            detail: "先將本 App 音訊閘門降到 0%，不更動 iPhone 系統音量。",
            level: .progress
        )
        gate.setVolume(0)
        gatePercent = 0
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
        guard verified else {
            if let original {
                _ = apply(route: original)
                _ = await waitForRoute(original)
            }
            gate.setVolume(0.33)
            gatePercent = 33
            isBusy = false
            updateStatus(
                title: "切換未完成",
                detail: "iOS 未確認「\(target.name)」成為本 App 輸出。請使用右上角的系統輸出選擇器確認耳機連線。",
                level: .error
            )
            refresh()
            return
        }

        updateStatus(
            title: "步驟 3 / 3",
            detail: "路由已回報，正在將本 App 音訊閘門恢復到 33%。",
            level: .progress
        )
        gate.setVolume(0.33)
        gatePercent = 33
        try? await Task.sleep(nanoseconds: 80_000_000)
        isBusy = false
        refresh()
        updateStatus(
            title: "切換完成",
            detail: "目前已使用「\(currentRoute?.name ?? target.name)」。只影響本 App，不會改變其他 App 的輸出。",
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
            Task { @MainActor in self?.configureSession() }
        })
        notificationTokens.append(center.addObserver(
            forName: AVAudioSession.mediaServicesWereResetNotification,
            object: session,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in self?.configureSession() }
        })
    }

    private func updateStatus(title: String, detail: String, level: RouteStatusLevel) {
        status = RouteStatus(title: title, detail: detail, level: level)
    }

    private func rebuildDefaults() {
        defaults = DefaultRouteSlot.allCases.map { slot in
            let savedName = preferences.string(forKey: nameKey(slot))
            let savedID = preferences.string(forKey: idKey(slot))
            let route = routes.first(where: { candidate in
                guard candidate.kind == slot.acceptedKind else { return false }
                if candidate.id == savedID { return true }
                guard let savedName else { return false }
                return candidate.name.caseInsensitiveCompare(savedName) == .orderedSame
            })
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

import AVKit
import SwiftUI

struct ContentView: View {
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @StateObject private var controller = AudioRouteController()

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Text("音訊輸出").font(.title.bold())
                    Spacer()
                    RoutePickerButton()
                        .frame(width: 44, height: 44)
                        .background(Color.routeSurface, in: Circle())
                        .accessibilityLabel("開啟 iOS 音訊輸出選擇器")
                }
                currentCard
                if !controller.status.title.isEmpty { statusCard }
                ForEach(controller.defaults.filter { $0.savedName != nil && $0.route == nil }) { item in
                    Text("\(item.displayName)，將自動選擇可用裝置。")
                        .font(.footnote).foregroundStyle(Color.routeWarning)
                }
                volumeCard
                routesSection
                DisclosureGroup("預設裝置") {
                    defaultsSection.padding(.top, 12)
                }
                .font(.headline)
                .tint(.routeAccent)
                .padding(16)
                .background(Color.routeSurface, in: RoundedRectangle(cornerRadius: 16))
                safetyCard
            }
            .frame(maxWidth: 560)
            .padding(20)
        }
        .background(Color.routeBackground.ignoresSafeArea())
        .preferredColorScheme(.dark)
        .onAppear { controller.refresh() }
        .onChange(of: scenePhase) { phase in
            if phase != .active { controller.endPreview(completed: false) }
        }
    }

    private var currentCard: some View {
        VStack(spacing: 10) {
            Text(controller.currentRoute.map { "本 App 輸出 · \($0.kind.title)" } ?? "本 App 輸出")
                .font(.subheadline)
                .foregroundStyle(Color.routeTextSecondary)
            HStack(spacing: 14) {
                waveform
                Image(systemName: controller.currentRoute?.kind.systemSymbol ?? "speaker.slash.fill")
                    .font(.system(size: 30))
                    .foregroundStyle(Color.routeAccentStrong)
                    .frame(width: 72, height: 72)
                    .background(Color.routeAccent.opacity(0.12), in: Circle())
                    .overlay(Circle().stroke(Color.routeAccent.opacity(0.45)))
                waveform.scaleEffect(x: -1, y: 1)
            }
            Text(controller.currentRoute?.name ?? "尚未偵測到輸出")
                .font(.title2.bold())
                .multilineTextAlignment(.center)
            primaryAction.padding(.top, 6)
            if controller.isBusy {
                ProgressView().progressViewStyle(.linear).tint(.routeAccent)
            }
        }
        .padding(18)
        .background(LinearGradient(colors: [.routeAccentSoft, .routeSurface],
                                   startPoint: .top, endPoint: .bottom),
                    in: RoundedRectangle(cornerRadius: 24))
        .overlay(RoundedRectangle(cornerRadius: 24).stroke(Color.routeLine))
    }

    private var waveform: some View {
        let heights: [CGFloat] = [4, 10, 6, 16, 24, 12, 8, 22, 38, 18, 30, 50, 26, 12]
        return HStack(spacing: 0) {
            ForEach(heights.indices, id: \.self) { i in
                Capsule().fill(Color.routeAccent.opacity(0.2 + Double(i) * 0.05))
                    .frame(width: 3, height: heights[i])
                    .frame(maxWidth: .infinity)
            }
        }.accessibilityHidden(true)
    }

    private var routesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("可用輸出")
                    .font(.system(size: 17, weight: .bold, design: .rounded))
                    .foregroundStyle(Color.routeTextPrimary)
                Spacer()
                Button {
                    controller.rescan()
                } label: {
                    Label("重新掃描", systemImage: "arrow.clockwise")
                        .font(.system(size: 12, weight: .semibold, design: .rounded))
                        .foregroundStyle(Color.routeTextSecondary)
                        .padding(.horizontal, 11)
                        .frame(minHeight: 44)
                        .background(Color.routeSurfaceMuted, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                        .overlay(RoundedRectangle(cornerRadius: 11, style: .continuous).stroke(Color.routeLine, lineWidth: 1))
                }
                .disabled(controller.isBusy)
            }
            if controller.routes.isEmpty {
                Text("目前沒有可用的輸出裝置。請確認 iPhone 音訊設定。")
                    .font(.system(size: 13, design: .rounded))
                    .foregroundStyle(Color.routeTextSecondary)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .padding(.vertical, 22)
                    .background(Color.routeSurface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            } else {
                ForEach(controller.routes) { route in
                    routeRow(route)
                }
            }
        }
    }

    private var volumeCard: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(spacing: 8)) : AnyLayout(HStackLayout(spacing: 8))
        return VStack(spacing: 10) {
            HStack {
                Text("本 App 音量 \(controller.gatePercent)%")
                    .foregroundStyle(Color.routeTextSecondary)
                Spacer()
                Text("目標 \(controller.targetPercent)%")
                    .foregroundStyle(Color.routeAccent).bold()
            }
            .font(.subheadline).monospacedDigit()
            Slider(value: Binding(get: { Double(controller.targetPercent) },
                                  set: { controller.targetPercent = Int($0.rounded()) }), in: 0...100, step: 1)
                .accessibilityLabel("本 App 目標音量")
                .accessibilityValue("\(controller.targetPercent)%")
            layout {
                Button {
                    controller.preview()
                } label: {
                    Label("試聽", systemImage: "play.fill")
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(Color.routeSurfaceElevated, in: RoundedRectangle(cornerRadius: 12))
                }
                .disabled(controller.currentRoute == nil || controller.targetPercent == 0)
                Button {
                    controller.alignVolume()
                } label: {
                    Text("對齊音量至 \(controller.targetPercent)%")
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(Color.routeSurfaceElevated, in: RoundedRectangle(cornerRadius: 12))
                }
            }
            .font(.subheadline.bold())
        }
        .tint(Color.routeAccent)
        .padding(16)
        .background(Color.routeSurface, in: RoundedRectangle(cornerRadius: 16))
        .disabled(controller.isBusy)
    }

    private var defaultsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("點選裝置旁的星號，快速切換時會優先使用該裝置。")
                .font(.subheadline)
                .foregroundStyle(Color.routeTextSecondary)
            Group {
                Toggle("喇叭優先使用藍牙", isOn: $controller.bluetoothSpeaker)
                Toggle("耳機優先使用藍牙", isOn: $controller.bluetoothHeadphones)
                ForEach(controller.routes.filter { $0.kind == .bluetooth || $0.kind == .bluetoothSpeaker }) { route in
                    Menu("\(route.name) · \(route.kind.title) ▾") {
                        Button("自動判斷") { controller.classifyBluetooth(route, as: nil) }
                        Button("藍牙喇叭") { controller.classifyBluetooth(route, as: .bluetoothSpeaker) }
                        Button("藍牙耳機") { controller.classifyBluetooth(route, as: .bluetooth) }
                    }.frame(minHeight: 44)
                }
            }
            .disabled(controller.isBusy)
            ForEach(controller.defaults) { defaultRoute in
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(defaultRoute.slot.title)
                            .font(.system(size: 14, weight: .bold, design: .rounded))
                            .foregroundStyle(Color.routeTextPrimary)
                        Text(defaultRoute.displayName)
                            .font(.system(size: 12, design: .rounded))
                            .foregroundStyle(defaultRoute.route == nil ? Color.routeTextMuted : Color.routeTextSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    Spacer(minLength: 0)
                    if defaultRoute.route != nil || defaultRoute.savedName != nil {
                        Button("清除") {
                            controller.clearDefault(for: defaultRoute.slot)
                        }
                        .font(.system(size: 12, weight: .bold, design: .rounded))
                        .foregroundStyle(Color.routeTextSecondary)
                        .padding(.horizontal, 10)
                        .frame(minHeight: 44)
                        .background(Color.routeSurfaceElevated, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(Color.routeLine, lineWidth: 1))
                        .disabled(controller.isBusy)
                    }
                }
                .padding(.horizontal, 13)
                .padding(.vertical, 10)
                .background(Color.routeSurface, in: RoundedRectangle(cornerRadius: 13, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 13, style: .continuous).stroke(Color.routeLine, lineWidth: 1))
            }
        }
    }

    private func routeRow(_ route: AudioRouteOption) -> some View {
        let slot = defaultSlot(for: route.kind)
        let assigned = slot.map { controller.isDefault(route, for: $0) } ?? false
        return HStack(spacing: 8) {
            Button {
                controller.select(route)
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: route.kind.systemSymbol)
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundStyle(route.isCurrent ? Color.routeAccentStrong : Color.routeTextSecondary)
                        .frame(width: 44, height: 44)
                        .background(route.isCurrent ? Color.routeAccentSoft : Color.routeSurfaceElevated, in: Circle())
                    VStack(alignment: .leading, spacing: 3) {
                        Text(route.name)
                            .font(.system(size: 15, weight: .bold, design: .rounded))
                            .foregroundStyle(Color.routeTextPrimary)
                        Text(route.kind.title)
                            .font(.system(size: 12, design: .rounded))
                            .foregroundStyle(Color.routeTextSecondary)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    Text(route.isCurrent ? "使用中" : "切換")
                        .font(.system(size: 12, weight: .bold, design: .rounded))
                        .foregroundStyle(route.isCurrent ? Color.routeAccentStrong : Color.routeTextSecondary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(route.isCurrent ? Color.routeAccentSoft : Color.routeSurfaceElevated, in: Capsule())
                        .overlay(Capsule().stroke(route.isCurrent ? Color.routeAccent : Color.routeLine, lineWidth: 1))
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .buttonStyle(.plain)
            .disabled(controller.isBusy || route.isCurrent)
            .accessibilityLabel(route.isCurrent ? "目前輸出，\(route.kind.title)，\(route.name)" : "切換至\(route.kind.title)，\(route.name)")

            if let slot {
                Button {
                    if assigned {
                        controller.clearDefault(for: slot)
                    } else {
                        controller.setDefault(route, for: slot)
                    }
                } label: {
                    Image(systemName: assigned ? "star.fill" : "star")
                        .foregroundStyle(assigned ? Color.routeAccent : Color.routeTextSecondary)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(controller.isBusy)
                .accessibilityLabel(assigned ? "清除\(slot.title)" : "將\(route.name)設為\(slot.title)")
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .background(route.isCurrent ? Color.routeAccentSoft.opacity(0.7) : Color.routeSurfaceMuted,
                    in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous)
            .stroke(route.isCurrent ? Color.routeAccent : Color.routeLine, lineWidth: 1))
        .opacity(controller.isBusy && !route.isCurrent ? 0.55 : 1)
    }

    private var statusCard: some View {
        let color = statusColor(controller.status.level)
        return VStack(alignment: .leading, spacing: 5) {
            Text(controller.status.title)
                .font(.system(size: 14, weight: .bold, design: .rounded))
                .foregroundStyle(color)
            Text(controller.status.detail)
                .font(.system(size: 13, design: .rounded))
                .foregroundStyle(Color.routeTextSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(15)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.routeSurfaceElevated, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(color, lineWidth: 1))
    }

    private var primaryAction: some View {
        Button {
            controller.toggle()
        } label: {
            HStack {
                Spacer()
                Image(systemName: "arrow.left.arrow.right")
                Text(primaryTitle)
                Spacer()
            }
            .font(.system(size: 16, weight: .bold, design: .rounded))
            .foregroundStyle(Color.routeButtonText)
            .frame(minHeight: 54)
            .background(Color.routeAccent, in: RoundedRectangle(cornerRadius: 15, style: .continuous))
        }
        .disabled(controller.isBusy || controller.targetRoute == nil)
        .opacity(controller.isBusy || controller.targetRoute == nil ? 0.55 : 1)
    }

    private var primaryTitle: String {
        if controller.isBusy { return controller.status.title }
        if let target = controller.targetRoute { return "切換至 \(target.kind == .speaker ? target.kind.title : target.name)" }
        return "請使用右上角選擇輸出"
    }

    private var safetyCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("靜音  →  確認輸出裝置  →  設為 \(controller.targetPercent)%")
                .foregroundStyle(Color.routeTextSecondary)
            Text("只調整本 App 音訊，不影響系統音量或其他 App。選擇藍牙裝置時，可使用右上角的系統輸出選擇器。")
                .foregroundStyle(Color.routeTextMuted)
        }
        .font(.footnote)
    }

    private func statusColor(_ level: RouteStatusLevel) -> Color {
        switch level {
        case .info: return .routeInfo
        case .progress: return .routeAccent
        case .success: return .routeSuccess
        case .warning: return .routeWarning
        case .error: return .routeError
        }
    }

    private func defaultSlot(for kind: MobileRouteKind) -> DefaultRouteSlot? {
        DefaultRouteSlot.allCases.first(where: { $0.acceptedKind == kind })
    }
}

struct RoutePickerButton: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let view = AVRoutePickerView()
        view.tintColor = UIColor(Color.routeAccentStrong)
        view.activeTintColor = UIColor(Color.routeAccent)
        view.prioritizesVideoDevices = false
        return view
    }

    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {}
}

private extension Color {
    static let routeBackground = Color(red: 0.063, green: 0.067, blue: 0.075)
    static let routeSurface = Color(red: 0.110, green: 0.118, blue: 0.129)
    static let routeSurfaceElevated = Color(red: 0.145, green: 0.153, blue: 0.169)
    static let routeSurfaceMuted = Color(red: 0.110, green: 0.118, blue: 0.129)
    static let routeLine = Color(red: 0.224, green: 0.227, blue: 0.239)
    static let routeTextPrimary = Color(red: 0.973, green: 0.980, blue: 0.988)
    static let routeTextSecondary = Color(red: 0.761, green: 0.765, blue: 0.780)
    static let routeTextMuted = Color(red: 0.631, green: 0.639, blue: 0.667)
    static let routeAccent = Color(red: 1.000, green: 0.792, blue: 0.392)
    static let routeAccentStrong = Color(red: 1.000, green: 0.820, blue: 0.400)
    static let routeAccentSoft = Color(red: 0.216, green: 0.176, blue: 0.122)
    static let routeSuccess = Color(red: 0.337, green: 0.839, blue: 0.627)
    static let routeWarning = Color(red: 1.000, green: 0.812, blue: 0.439)
    static let routeError = Color(red: 1.000, green: 0.549, blue: 0.549)
    static let routeInfo = Color(red: 0.490, green: 0.827, blue: 0.988)
    static let routeButtonText = Color(red: 0.086, green: 0.071, blue: 0.039)
}

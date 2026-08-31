import AVKit
import SwiftUI

struct ContentView: View {
    @StateObject private var controller = AudioRouteController()

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                header
                currentCard
                    .padding(.top, 22)
                defaultsSection
                    .padding(.top, 22)
                routesSection
                    .padding(.top, 24)
                statusCard
                    .padding(.top, 14)
                if controller.isBusy {
                    ProgressView()
                        .progressViewStyle(.linear)
                        .tint(.routeAccent)
                        .padding(.top, 10)
                }
                primaryAction
                    .padding(.top, 14)
                routePickerCard
                    .padding(.top, 12)
                safetyCard
                    .padding(.top, 18)
            }
            .padding(.horizontal, 20)
            .padding(.top, 18)
            .padding(.bottom, 28)
        }
        .background(Color.routeBackground.ignoresSafeArea())
        .preferredColorScheme(.dark)
        .onAppear { controller.refresh() }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("AUDIO ROUTE")
                    .font(.system(size: 12, weight: .bold, design: .rounded))
                    .foregroundStyle(Color.routeAccentStrong)
                    .tracking(1.4)
                Spacer()
                Text("iOS")
                    .font(.system(size: 11, weight: .bold, design: .rounded))
                    .foregroundStyle(Color.routeTextSecondary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Color.routeSurfaceMuted, in: Capsule())
                    .overlay(Capsule().stroke(Color.routeLine, lineWidth: 1))
            }
            Text("喇叭／耳機切換器")
                .font(.system(size: 30, weight: .bold, design: .rounded))
                .foregroundStyle(Color.routeTextPrimary)
            Text("手機喇叭、有線耳機、藍牙喇叭與藍牙耳機")
                .font(.system(size: 14, weight: .regular, design: .rounded))
                .foregroundStyle(Color.routeTextSecondary)
        }
    }

    private var currentCard: some View {
        HStack(spacing: 15) {
            Image(systemName: controller.currentRoute?.kind.systemSymbol ?? "speaker.wave.3.fill")
                .font(.system(size: 25, weight: .semibold))
                .foregroundStyle(Color.routeAccentStrong)
                .frame(width: 58, height: 58)
                .background(Color.routeAccentSoft, in: Circle())
            VStack(alignment: .leading, spacing: 4) {
                Text("目前輸出（本 App）")
                    .font(.system(size: 12, weight: .bold, design: .rounded))
                    .foregroundStyle(Color.routeTextMuted)
                Text(controller.currentRoute?.name ?? "尚未偵測到輸出")
                    .font(.system(size: 18, weight: .bold, design: .rounded))
                    .foregroundStyle(Color.routeTextPrimary)
                    .lineLimit(2)
                Text(controller.currentRoute.map { "\($0.kind.title) · 本 App 音訊" } ?? "請連接耳機或重新掃描")
                    .font(.system(size: 13, weight: .regular, design: .rounded))
                    .foregroundStyle(Color.routeTextSecondary)
            }
            Spacer(minLength: 0)
        }
        .padding(18)
        .background(Color.routeSurface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Color.routeLine, lineWidth: 1))
    }

    private var routesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("可用輸出")
                    .font(.system(size: 17, weight: .bold, design: .rounded))
                    .foregroundStyle(Color.routeTextPrimary)
                Spacer()
                Button {
                    controller.refresh()
                } label: {
                    Label("重新掃描", systemImage: "arrow.clockwise")
                        .font(.system(size: 12, weight: .semibold, design: .rounded))
                        .foregroundStyle(Color.routeTextSecondary)
                        .padding(.horizontal, 11)
                        .padding(.vertical, 8)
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

    private var defaultsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("預設裝置（本 App）")
                .font(.system(size: 17, weight: .bold, design: .rounded))
                .foregroundStyle(Color.routeTextPrimary)
            Text("把已連線的裝置指定給四個角色；下次快速切換會優先使用這些偏好。")
                .font(.system(size: 13, design: .rounded))
                .foregroundStyle(Color.routeTextSecondary)
                .fixedSize(horizontal: false, vertical: true)
            ForEach(controller.defaults) { defaultRoute in
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(defaultRoute.slot.title)
                            .font(.system(size: 14, weight: .bold, design: .rounded))
                            .foregroundStyle(Color.routeTextPrimary)
                        Text(defaultRoute.displayName)
                            .font(.system(size: 12, design: .rounded))
                            .foregroundStyle(defaultRoute.route == nil ? Color.routeTextMuted : Color.routeTextSecondary)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    if defaultRoute.route != nil || defaultRoute.savedName != nil {
                        Button("清除") {
                            controller.clearDefault(for: defaultRoute.slot)
                        }
                        .font(.system(size: 12, weight: .bold, design: .rounded))
                        .foregroundStyle(Color.routeTextSecondary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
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
                        Text(route.kind.title)
                            .font(.system(size: 15, weight: .bold, design: .rounded))
                            .foregroundStyle(Color.routeTextPrimary)
                        Text(route.name)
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
                    Text(assigned ? "預設✓" : "設為預設")
                        .font(.system(size: 11, weight: .bold, design: .rounded))
                        .foregroundStyle(assigned ? Color.routeAccentStrong : Color.routeTextSecondary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 8)
                        .background(assigned ? Color.routeAccentSoft : Color.routeSurfaceElevated,
                                    in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .stroke(assigned ? Color.routeAccent : Color.routeLine, lineWidth: 1))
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
            .frame(height: 56)
            .background(Color.routeAccent, in: RoundedRectangle(cornerRadius: 15, style: .continuous))
        }
        .disabled(controller.isBusy || controller.targetRoute == nil)
        .opacity(controller.isBusy || controller.targetRoute == nil ? 0.55 : 1)
    }

    private var primaryTitle: String {
        if controller.isBusy { return "切換中…" }
        if let target = controller.targetRoute { return "切換至\(target.kind.title)" }
        return "等待外接裝置連接"
    }

    private var routePickerCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                Image(systemName: "point.3.connected.trianglepath.dotted")
                    .foregroundStyle(Color.routeAccentStrong)
                Text("iOS 系統路由選擇器")
                    .font(.system(size: 14, weight: .bold, design: .rounded))
                    .foregroundStyle(Color.routeTextPrimary)
                Spacer()
                RoutePickerButton()
                    .frame(width: 36, height: 36)
                    .accessibilityLabel("開啟 iOS 音訊輸出選擇器")
            }
            Text("藍牙喇叭與藍牙耳機的精確輸出選擇由 iOS 管理；點右側按鈕可選擇 AirPods 或其他已連接裝置。預設角色只套用到本 App。")
                .font(.system(size: 12, design: .rounded))
                .foregroundStyle(Color.routeTextMuted)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(15)
        .background(Color.routeSurface, in: RoundedRectangle(cornerRadius: 15, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 15, style: .continuous).stroke(Color.routeLine, lineWidth: 1))
    }

    private var safetyCard: some View {
        VStack(alignment: .leading, spacing: 7) {
            Text("安全切換流程")
                .font(.system(size: 14, weight: .bold, design: .rounded))
                .foregroundStyle(Color.routeTextPrimary)
            Text("1  本 App 閘門 0%   →   2  套用路由   →   3  本 App 閘門 33%")
                .font(.system(size: 12, design: .rounded))
                .foregroundStyle(Color.routeTextSecondary)
            Text("iOS 不允許一般 App 改變其他 App 的輸出或系統主音量；預設喇叭、預設耳機、預設藍牙喇叭、預設藍牙耳機都是本 App 的偏好。")
                .font(.system(size: 12, design: .rounded))
                .foregroundStyle(Color.routeTextMuted)
        }
        .padding(15)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.routeSurface, in: RoundedRectangle(cornerRadius: 15, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 15, style: .continuous).stroke(Color.routeLine, lineWidth: 1))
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
    static let routeBackground = Color(red: 0.043, green: 0.067, blue: 0.125)
    static let routeSurface = Color(red: 0.067, green: 0.110, blue: 0.200)
    static let routeSurfaceElevated = Color(red: 0.090, green: 0.149, blue: 0.259)
    static let routeSurfaceMuted = Color(red: 0.106, green: 0.169, blue: 0.286)
    static let routeLine = Color(red: 0.165, green: 0.231, blue: 0.365)
    static let routeTextPrimary = Color(red: 0.973, green: 0.980, blue: 0.988)
    static let routeTextSecondary = Color(red: 0.722, green: 0.769, blue: 0.851)
    static let routeTextMuted = Color(red: 0.510, green: 0.569, blue: 0.663)
    static let routeAccent = Color(red: 0.961, green: 0.710, blue: 0.267)
    static let routeAccentStrong = Color(red: 1.000, green: 0.820, blue: 0.400)
    static let routeAccentSoft = Color(red: 0.231, green: 0.192, blue: 0.125)
    static let routeSuccess = Color(red: 0.337, green: 0.839, blue: 0.627)
    static let routeWarning = Color(red: 1.000, green: 0.812, blue: 0.439)
    static let routeError = Color(red: 1.000, green: 0.549, blue: 0.549)
    static let routeInfo = Color(red: 0.490, green: 0.827, blue: 0.988)
    static let routeButtonText = Color(red: 0.086, green: 0.071, blue: 0.039)
}

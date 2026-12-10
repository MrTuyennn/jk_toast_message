import ImageIO
import SwiftUI
import UIKit

// MARK: - Model

enum PillToastThemeOption: String {
    case system, dark, light

    var interfaceStyle: UIUserInterfaceStyle {
        switch self {
        case .system: return .unspecified
        case .dark: return .dark
        case .light: return .light
        }
    }
}

enum PillToastPositionOption: String {
    case top, center
}

struct PillToastContent {
    let id: Int
    let message: String
    let subtitle: String?
    var avatar: UIImage?
    let avatarURL: URL?
    let icon: UIImage?
    let iconColor: Color?
    let position: PillToastPositionOption
    let duration: TimeInterval
    let haptic: Bool
    let dismissOnTap: Bool
    let theme: PillToastThemeOption
    let dismissLabel: String

    var hasAvatar: Bool { avatar != nil || avatarURL != nil }

    /// Toast ở giữa chỉ để hiển thị, không nhận touch.
    var isInteractive: Bool { position == .top }

    static func color(argb: Int64) -> Color {
        Color(
            .sRGB,
            red: Double((argb >> 16) & 0xFF) / 255,
            green: Double((argb >> 8) & 0xFF) / 255,
            blue: Double(argb & 0xFF) / 255,
            opacity: Double((argb >> 24) & 0xFF) / 255
        )
    }

    var accessibilityText: String {
        if let subtitle = subtitle, !subtitle.isEmpty { return "\(message). \(subtitle)" }
        return message
    }
}

enum PillExit {
    /// Thu lên đỉnh (timeout / tap / programmatic), ~200ms easeIn.
    case shrink
    /// Bay tiếp theo hướng vuốt tới offset này rồi mờ dần ~250ms.
    case fly(CGSize)
}

private enum TouchMode {
    case undecided
    case vertical
    case horizontal
    case longPress
}

// MARK: - Window

/// Window riêng cho toast. Chỉ nhận touch nằm trong khung pill, ngoài khung trả `nil`
/// để touch lọt xuống Flutter.
final class PillToastWindow: UIWindow {
    weak var controller: PillToastController?

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
        // KHÔNG dựa vào `hitView == rootView` vì iOS 18 đã đổi hit testing của SwiftUI.
        guard let controller = controller, controller.hitRect(in: self).contains(point) else {
            return nil
        }
        return super.hitTest(point, with: event) ?? rootViewController?.view
    }
}

/// Forward status bar / orientation từ window chính để window toast không làm đổi chúng.
final class PillHostingController: UIHostingController<PillToastView> {
    var mainWindowProvider: (() -> UIWindow?)?

    private var mainController: UIViewController? { mainWindowProvider?()?.rootViewController }

    override var preferredStatusBarStyle: UIStatusBarStyle {
        mainController?.preferredStatusBarStyle ?? .default
    }

    override var prefersStatusBarHidden: Bool {
        mainController?.prefersStatusBarHidden ?? false
    }

    override var supportedInterfaceOrientations: UIInterfaceOrientationMask {
        mainController?.supportedInterfaceOrientations ?? .all
    }
}

// MARK: - Controller

/// Toàn bộ state machine của toast (content, session, appeared, dragOffset, isPressed,
/// timer, pending). View chỉ lo render.
final class PillToastController: ObservableObject {

    // MARK: Published state

    @Published private(set) var content: PillToastContent?
    /// Nội dung cũ đang mờ dần khi thay nội dung tại chỗ.
    @Published private(set) var outgoing: PillToastContent?
    /// Tăng mỗi lần toast được dựng mới => view gắn `.id(session)`.
    @Published private(set) var session = 0
    @Published private(set) var appeared = false
    @Published private(set) var dragOffset: CGSize = .zero
    @Published private(set) var isPressed = false
    @Published private(set) var exitOpacity: Double = 1
    @Published private(set) var incoming: Double = 1
    @Published private(set) var bounce: CGFloat = 1
    @Published private(set) var dragIsHorizontal = false

    let style = GlassStyle.default

    /// Kích thước pill do GeometryReader đo (không bị scale/offset ảnh hưởng).
    var pillSize: CGSize = .zero

    /// (type, id, reason)
    var emit: (String, Int, String?) -> Void = { _, _, _ in }

    // MARK: Private state

    private var window: PillToastWindow?
    private var pending: PillToastContent?
    private var dismissing = false
    private var exitReason = "programmatic"

    private var timer: Timer?
    private var deadline = Date()
    private var remaining: TimeInterval = 0

    private var touchMode: TouchMode = .undecided
    private var crossedThreshold = false
    private var longPressTimer: Timer?
    private let selectionFeedback = UISelectionFeedbackGenerator()

    // MARK: Public API

    func show(_ new: PillToastContent) {
        if content == nil {
            present(new)
        } else if dismissing {
            // Đang chạy animation đóng: xếp hàng, chỉ giữ 1 pending.
            if let old = pending { emit("dismissed", old.id, "replaced") }
            pending = new
        } else if content?.position != new.position {
            // Đổi vị trí: không thay tại chỗ, dựng toast mới ở vị trí mới.
            if let old = content { emit("dismissed", old.id, "replaced") }
            present(new)
        } else {
            replace(with: new)
        }
    }

    func dismiss() {
        if let queued = pending {
            pending = nil
            emit("dismissed", queued.id, "programmatic")
        }
        if content != nil, !dismissing {
            beginDismiss("programmatic", exit: .shrink)
        }
    }

    /// Plugin bị gỡ khỏi engine: bỏ hết, không gửi event.
    func teardown() {
        cancelTimer()
        cancelLongPress()
        pending = nil
        dismissing = false
        content = nil
        outgoing = nil
        removeWindow()
    }

    // MARK: Hit test

    func hitRect(in window: UIWindow) -> CGRect {
        guard content?.isInteractive == true, pillSize != .zero else { return .null }
        // Khung pill = size đo bằng GeometryReader + safe area + top padding, nới thêm 8pt.
        let rect = CGRect(
            x: (window.bounds.width - pillSize.width) / 2,
            y: window.safeAreaInsets.top + style.topPadding,
            width: pillSize.width,
            height: pillSize.height
        )
        return rect.insetBy(dx: -style.hitSlop, dy: -style.hitSlop)
    }

    // MARK: Present / replace

    private func present(_ new: PillToastContent) {
        guard ensureWindow() else {
            emit("dismissed", new.id, "unavailable")
            return
        }
        window?.overrideUserInterfaceStyle = new.theme.interfaceStyle

        cancelLongPress()
        touchMode = .undecided
        crossedThreshold = false
        dismissing = false
        isPressed = false
        dragOffset = .zero
        dragIsHorizontal = false
        exitOpacity = 1
        incoming = 1
        bounce = 1
        outgoing = nil
        appeared = false
        session += 1
        content = new

        loadAvatarIfNeeded(for: new)
        if new.haptic { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
        announce(new)
        startTimer(effectiveDuration(new.duration))
    }

    /// Thay nội dung tại chỗ: crossfade, nảy scale nhẹ, animate độ rộng, reset timer.
    private func replace(with new: PillToastContent) {
        guard let old = content else { return }
        emit("dismissed", old.id, "replaced")
        window?.overrideUserInterfaceStyle = new.theme.interfaceStyle

        outgoing = old
        incoming = 0
        withAnimation(.spring(response: 0.4, dampingFraction: 0.8)) {
            content = new
        }
        // Chuyển sang lượt render kế tiếp để crossfade thực sự chạy từ 0 -> 1.
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            withAnimation(.easeInOut(duration: 0.28)) { self.incoming = 1 }
            withAnimation(.spring(response: 0.18, dampingFraction: 0.5)) { self.bounce = 1.06 }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) { [weak self] in
                withAnimation(.spring(response: 0.3, dampingFraction: 0.55)) { self?.bounce = 1 }
            }
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in
            guard let self = self, self.content?.id == new.id else { return }
            self.outgoing = nil
        }

        loadAvatarIfNeeded(for: new)
        if new.haptic { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
        announce(new)
        startTimer(effectiveDuration(new.duration))
    }

    /// Animation vào chạy trong `.onAppear` của view.
    func viewDidAppear(reduceMotion: Bool) {
        if reduceMotion {
            withAnimation(.easeOut(duration: 0.2)) { appeared = true }
        } else {
            withAnimation(.spring(response: 0.42, dampingFraction: 0.66)) { appeared = true }
        }
    }

    // MARK: Dismiss

    private func beginDismiss(_ reason: String, exit: PillExit) {
        guard content != nil, !dismissing else { return }
        dismissing = true
        exitReason = reason
        cancelTimer()
        cancelLongPress()

        switch exit {
        case .shrink:
            withAnimation(.easeIn(duration: 0.2)) { appeared = false }
            scheduleFinish(after: 0.2)
        case .fly(let target):
            withAnimation(.easeOut(duration: 0.25)) {
                dragOffset = target
                exitOpacity = 0
            }
            scheduleFinish(after: 0.25)
        }
    }

    private func scheduleFinish(after delay: TimeInterval) {
        let currentSession = session
        DispatchQueue.main.asyncAfter(deadline: .now() + delay + 0.02) { [weak self] in
            guard let self = self, self.session == currentSession else { return }
            self.finishDismiss()
        }
    }

    private func finishDismiss() {
        guard let finished = content, dismissing else { return }
        let reason = exitReason
        content = nil
        outgoing = nil
        dismissing = false
        isPressed = false
        dragOffset = .zero
        dragIsHorizontal = false
        exitOpacity = 1
        emit("dismissed", finished.id, reason)

        if let next = pending {
            pending = nil
            present(next)
        } else {
            removeWindow()
        }
    }

    // MARK: Gesture (MỘT handler duy nhất)

    func touchChanged(translation: CGSize) {
        guard content != nil, !dismissing else { return }

        if !isPressed {
            // Chạm xuống: tạm dừng timer, co pill, sáng lớp highlight.
            isPressed = true
            touchMode = .undecided
            crossedThreshold = false
            pauseTimer()
            startLongPressTimer()
            selectionFeedback.prepare()
        }

        let dx = translation.width
        let dy = translation.height

        switch touchMode {
        case .undecided:
            // Di chuyển quá touch slop thì chuyển sang chế độ kéo và huỷ long press.
            if hypot(dx, dy) > style.touchSlop {
                cancelLongPress()
                touchMode = abs(dx) > abs(dy) ? .horizontal : .vertical
                dragIsHorizontal = touchMode == .horizontal
                updateDrag(dx: dx, dy: dy)
            }
        case .vertical, .horizontal:
            updateDrag(dx: dx, dy: dy)
        case .longPress:
            // Toast đứng yên đến khi thả tay.
            break
        }
    }

    func touchEnded(translation: CGSize, predictedEnd: CGSize) {
        guard isPressed else { return }
        cancelLongPress()
        let mode = touchMode
        isPressed = false
        touchMode = .undecided
        guard content != nil, !dismissing else { return }

        switch mode {
        case .undecided:
            handleTap()

        case .longPress:
            resumeTimer()

        case .vertical:
            let dy = translation.height
            let extra = predictedEnd.height - dy
            if dy < -style.dismissUp || extra < -style.flingUp {
                // Kéo lên: bay tiếp lên trên.
                let target = CGSize(
                    width: 0,
                    height: -(pillSize.height + (window?.safeAreaInsets.top ?? 0) + 80)
                )
                beginDismiss("swipe", exit: .fly(target))
            } else {
                springBack()
            }

        case .horizontal:
            let dx = translation.width
            let extra = predictedEnd.width - dx
            let flung = abs(extra) > style.flingSide
            if abs(dx) > style.dismissSide || flung {
                let direction: CGFloat = flung ? (extra > 0 ? 1 : -1) : (dx > 0 ? 1 : -1)
                let width = window?.bounds.width ?? UIScreen.main.bounds.width
                beginDismiss("swipe", exit: .fly(CGSize(width: direction * width, height: 0)))
            } else {
                springBack()
            }
        }
    }

    /// Gesture bị cancel (hệ thống cướp touch...): về trạng thái bình thường.
    func touchCancelled() {
        guard isPressed else { return }
        cancelLongPress()
        let mode = touchMode
        isPressed = false
        touchMode = .undecided
        guard content != nil, !dismissing else { return }
        if mode == .vertical || mode == .horizontal { springBack() } else { resumeTimer() }
    }

    func accessibilityTap() {
        guard content != nil, !dismissing else { return }
        handleTap()
    }

    func accessibilityDismiss() {
        beginDismiss("tap", exit: .shrink)
    }

    private func handleTap() {
        guard let current = content else { return }
        emit("tap", current.id, nil)
        if current.dismissOnTap {
            beginDismiss("tap", exit: .shrink)
        } else {
            resumeTimer()
        }
    }

    private func updateDrag(dx: CGFloat, dy: CGFloat) {
        switch touchMode {
        case .horizontal:
            // Kéo ngang: bám tay 1:1.
            dragOffset = CGSize(width: dx, height: 0)
        case .vertical:
            if dy < 0 {
                // Kéo lên: bám ngón tay 1:1.
                dragOffset = CGSize(width: 0, height: dy)
            } else {
                // Kéo xuống: rubber-band (1 − 1/(x·0.55/limit + 1))·limit
                let limit = style.rubberLimit
                dragOffset = CGSize(width: 0, height: (1 - 1 / (dy * 0.55 / limit + 1)) * limit)
            }
        default:
            return
        }

        let past: Bool
        if touchMode == .horizontal {
            past = abs(dx) > style.dismissSide
        } else {
            past = dy < -style.dismissUp
        }
        if past && !crossedThreshold {
            crossedThreshold = true
            selectionFeedback.selectionChanged() // tick đúng 1 lần khi vượt ngưỡng đóng
            selectionFeedback.prepare()
        } else if !past {
            crossedThreshold = false
        }
    }

    /// Thả tay mà không đóng: spring về vị trí cũ, timer chạy tiếp.
    private func springBack() {
        withAnimation(.spring(response: 0.35, dampingFraction: 0.7)) {
            dragOffset = .zero
        }
        dragIsHorizontal = false
        resumeTimer()
    }

    private func startLongPressTimer() {
        cancelLongPress()
        let timer = Timer(timeInterval: style.longPressDelay, repeats: false) { [weak self] _ in
            self?.longPressFired()
        }
        RunLoop.main.add(timer, forMode: .common)
        longPressTimer = timer
    }

    private func cancelLongPress() {
        longPressTimer?.invalidate()
        longPressTimer = nil
    }

    private func longPressFired() {
        longPressTimer = nil
        guard isPressed, touchMode == .undecided, !dismissing, let current = content else { return }
        touchMode = .longPress
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        emit("longPress", current.id, nil)
    }

    // MARK: Timer

    private func startTimer(_ duration: TimeInterval) {
        remaining = max(duration, 1)
        schedule(after: remaining)
    }

    private func pauseTimer() {
        timer?.invalidate()
        timer = nil
        remaining = max(0, deadline.timeIntervalSinceNow)
    }

    /// Thả tay: timer chạy tiếp với thời gian CÒN LẠI, tối thiểu 1s.
    private func resumeTimer() {
        guard content != nil, !dismissing else { return }
        remaining = max(remaining, 1)
        schedule(after: remaining)
    }

    private func cancelTimer() {
        timer?.invalidate()
        timer = nil
    }

    private func schedule(after interval: TimeInterval) {
        timer?.invalidate()
        deadline = Date().addingTimeInterval(interval)
        let newTimer = Timer(timeInterval: interval, repeats: false) { [weak self] _ in
            self?.timer = nil
            self?.beginDismiss("timeout", exit: .shrink)
        }
        RunLoop.main.add(newTimer, forMode: .common)
        timer = newTimer
    }

    /// VoiceOver đang bật: duration x2, tối thiểu 5s.
    private func effectiveDuration(_ duration: TimeInterval) -> TimeInterval {
        UIAccessibility.isVoiceOverRunning ? max(duration * 2, 5) : duration
    }

    private func announce(_ content: PillToastContent) {
        UIAccessibility.post(notification: .announcement, argument: content.accessibilityText)
    }

    // MARK: Avatar

    private func loadAvatarIfNeeded(for target: PillToastContent) {
        guard target.avatar == nil, let url = target.avatarURL else { return }
        let id = target.id
        let size = style.avatarSize
        URLSession.shared.dataTask(with: url) { [weak self] data, _, _ in
            guard let data = data,
                  let image = PillToastController.downsample(data: data, pointSize: size) else { return }
            DispatchQueue.main.async {
                guard let self = self else { return }
                if self.content?.id == id { self.content?.avatar = image }
                if self.outgoing?.id == id { self.outgoing?.avatar = image }
            }
        }.resume()
    }

    /// Decode bằng ImageIO thumbnail theo kích thước avatar (đỡ tốn RAM với ảnh lớn).
    static func downsample(data: Data, pointSize: CGFloat) -> UIImage? {
        let scale = UIScreen.main.scale
        let sourceOptions: [CFString: Any] = [kCGImageSourceShouldCache: false]
        guard let source = CGImageSourceCreateWithData(data as CFData, sourceOptions as CFDictionary) else {
            return nil
        }
        let thumbnailOptions: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(1, pointSize * scale),
        ]
        guard let cgImage = CGImageSourceCreateThumbnailAtIndex(
            source, 0, thumbnailOptions as CFDictionary
        ) else { return nil }
        return UIImage(cgImage: cgImage, scale: scale, orientation: .up)
    }

    // MARK: Window

    private func activeScene() -> UIWindowScene? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.first(where: { $0.activationState == .foregroundActive })
            ?? scenes.first(where: { $0.activationState == .foregroundInactive })
    }

    private func mainWindow(in scene: UIWindowScene?) -> UIWindow? {
        guard let scene = scene else { return nil }
        let candidates = scene.windows.filter { $0 !== window && !$0.isHidden && $0.windowLevel == .normal }
        return candidates.first(where: { $0.isKeyWindow }) ?? candidates.first
    }

    /// Tạo UIWindow riêng, KHÔNG makeKey (không cướp keyboard/focus của Flutter).
    private func ensureWindow() -> Bool {
        if window != nil { return true }
        guard let scene = activeScene() else { return false }

        let newWindow = PillToastWindow(windowScene: scene)
        newWindow.windowLevel = UIWindow.Level.alert + 1
        newWindow.backgroundColor = .clear
        newWindow.controller = self

        let host = PillHostingController(rootView: PillToastView(controller: self))
        host.view.backgroundColor = .clear
        host.mainWindowProvider = { [weak self, weak scene] in self?.mainWindow(in: scene) }
        newWindow.rootViewController = host
        newWindow.isHidden = false

        window = newWindow
        return true
    }

    /// Gỡ window khi không còn toast nào.
    private func removeWindow() {
        guard let old = window else { return }
        window = nil
        old.isHidden = true
        old.rootViewController = nil
        old.controller = nil
    }
}

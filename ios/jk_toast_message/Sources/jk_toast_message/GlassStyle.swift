import SwiftUI
import UIKit

/// Toàn bộ tham số của kiểu glass. Chỉnh ở đây là đổi được cả giao diện.
///
/// Các lớp vẽ từ dưới lên (nhánh iOS 15–25):
/// 1. backdrop: `UIVisualEffectView` (ultra-thin material theo theme)
/// 2. tint
/// 3. specular highlight (nửa trên)
/// 4. inner shade (1/3 dưới)
/// 5. rim (viền gradient)
/// 6. outer shadow
/// 7. press highlight
///
/// iOS 26+ dùng Liquid Glass thật nên các lớp này không được dùng.
struct GlassStyle {
    // MARK: Kích thước
    var minHeight: CGFloat = 56
    var horizontalPadding: CGFloat = 22
    var avatarSize: CGFloat = 32
    var avatarSpacing: CGFloat = 12
    var iconSize: CGFloat = 24
    /// Khoảng cách từ safe area top tới đỉnh pill.
    var topPadding: CGFloat = 4
    /// Lề tối thiểu hai bên màn hình.
    var edgeMargin: CGFloat = 24
    /// Vùng nhận touch nới thêm quanh pill.
    var hitSlop: CGFloat = 8

    // MARK: Lớp 2: tint
    var darkTint: Double = 0.20
    var lightTint: Double = 0.30
    /// Tint thêm cho Liquid Glass ở dark theme.
    var liquidDarkTint: Double = 0.15

    // MARK: Lớp 3: specular
    var specularTop: Double = 0.18
    var specularCoverage: CGFloat = 0.5

    // MARK: Lớp 4: inner shade
    var innerShade: Double = 0.12
    var innerShadeCoverage: CGFloat = 1.0 / 3.0

    // MARK: Lớp 5: rim
    var rimTop: Double = 0.45
    var rimBottom: Double = 0.08
    var rimWidth: CGFloat = 1

    // MARK: Lớp 6: shadow
    var shadowOpacity: Double = 0.25
    var shadowRadius: CGFloat = 20
    var shadowY: CGFloat = 8

    // MARK: Lớp 7: press
    var pressHighlight: Double = 0.06
    var pressedScale: CGFloat = 0.96

    // MARK: Chữ
    var darkText = Color.white
    var lightText = Color(white: 0.07)
    var subtitleOpacity: Double = 0.70
    var textShadowOpacity: Double = 0.15

    // MARK: Gesture
    var touchSlop: CGFloat = 8
    var longPressDelay: TimeInterval = 0.45
    var dismissUp: CGFloat = 28
    var dismissSide: CGFloat = 90
    var rubberLimit: CGFloat = 70
    /// Phần quãng đường dự đoán thêm (predictedEndTranslation - translation) coi là fling.
    var flingUp: CGFloat = 60
    var flingSide: CGFloat = 100

    static let `default` = GlassStyle()
}

enum GlassSupport {
    /// Liquid Glass thật: cần SDK build bằng Swift >= 6.2 (Xcode 26) và chạy trên iOS 26+.
    static var isLiquidGlass: Bool {
        #if compiler(>=6.2)
        if #available(iOS 26, *) { return true }
        #endif
        return false
    }
}

// MARK: - Backdrop

/// Lớp 1 của nhánh iOS 15–25: blur thật của UIKit, lấy nội dung phía sau window.
struct VisualEffectBlur: UIViewRepresentable {
    var style: UIBlurEffect.Style

    func makeUIView(context: Context) -> UIVisualEffectView {
        let view = UIVisualEffectView(effect: UIBlurEffect(style: style))
        // Không chặn touch của gesture SwiftUI.
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ view: UIVisualEffectView, context: Context) {
        view.effect = UIBlurEffect(style: style)
    }
}

// MARK: - Glass (iOS 15–25)

/// Glass dựng thủ công theo công thức chung. KHÔNG chỉ dùng `.ultraThinMaterial` trơn.
struct GlassCapsuleBackground: View {
    let style: GlassStyle
    let isDark: Bool
    let isPressed: Bool

    var body: some View {
        ZStack {
            // 1. Backdrop
            VisualEffectBlur(style: isDark ? .systemUltraThinMaterialDark : .systemUltraThinMaterialLight)
                .allowsHitTesting(false)

            // 2. Tint: dark -> đen 20%, light -> trắng 30%
            Capsule()
                .fill((isDark ? Color.black : Color.white).opacity(isDark ? style.darkTint : style.lightTint))

            // 3. Specular highlight: trắng 18% -> 0% phủ nửa trên
            Capsule().fill(
                LinearGradient(
                    stops: [
                        .init(color: Color.white.opacity(style.specularTop), location: 0),
                        .init(color: Color.white.opacity(0), location: style.specularCoverage),
                        .init(color: Color.white.opacity(0), location: 1),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
            )

            // 4. Inner shade: đen 0% -> 12% ở 1/3 dưới
            Capsule().fill(
                LinearGradient(
                    stops: [
                        .init(color: Color.black.opacity(0), location: 0),
                        .init(color: Color.black.opacity(0), location: 1 - style.innerShadeCoverage),
                        .init(color: Color.black.opacity(style.innerShade), location: 1),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
            )

            // 7. Press highlight
            Capsule().fill(Color.white.opacity(isPressed ? style.pressHighlight : 0))
        }
        .clipShape(Capsule())
        // 5. Rim: stroke gradient, sáng ở trên -> mờ ở dưới
        .overlay(
            Capsule().strokeBorder(
                LinearGradient(
                    colors: [Color.white.opacity(style.rimTop), Color.white.opacity(style.rimBottom)],
                    startPoint: .top,
                    endPoint: .bottom
                ),
                lineWidth: style.rimWidth
            )
        )
        // 6. Outer shadow
        .background(OuterShadow(style: style))
        .animation(.easeOut(duration: 0.12), value: isPressed)
    }
}

/// Chỉ vẽ phần bóng ở NGOÀI capsule (khoét phần trong) để bóng không lộ xuyên qua kính mờ.
private struct OuterShadow: View {
    let style: GlassStyle

    var body: some View {
        Capsule()
            .fill(Color.black)
            .shadow(color: Color.black.opacity(style.shadowOpacity), radius: style.shadowRadius, x: 0, y: style.shadowY)
            .mask(
                ZStack {
                    Rectangle().padding(-120)
                    Capsule().blendMode(.destinationOut)
                }
                .compositingGroup()
            )
            .allowsHitTesting(false)
    }
}

// MARK: - Modifier

extension View {
    /// Áp glass cho pill: Liquid Glass thật trên iOS 26+, còn lại dựng theo công thức chung.
    @ViewBuilder
    func pillGlass(style: GlassStyle, isDark: Bool, isPressed: Bool, interactive: Bool) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26, *) {
            if isDark {
                self.glassEffect(
                    .regular.tint(Color.black.opacity(style.liquidDarkTint)).interactive(interactive),
                    in: .capsule
                )
            } else {
                self.glassEffect(.regular.interactive(interactive), in: .capsule)
            }
        } else {
            self.background(GlassCapsuleBackground(style: style, isDark: isDark, isPressed: isPressed))
        }
        #else
        self.background(GlassCapsuleBackground(style: style, isDark: isDark, isPressed: isPressed))
        #endif
    }
}

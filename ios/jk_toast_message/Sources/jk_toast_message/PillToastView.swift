import SwiftUI
import UIKit

/// View gốc của window toast: chỉ lo render, mọi state nằm trong `PillToastController`.
struct PillToastView: View {
    @ObservedObject var controller: PillToastController

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: alignment) {
                if let content = controller.content {
                    PillBody(
                        controller: controller,
                        content: content,
                        maxWidth: max(120, geo.size.width - controller.style.edgeMargin * 2)
                    )
                    // Mỗi session là một lần vào mới => `.onAppear` chạy lại.
                    .id(controller.session)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: alignment)
        }
        // Dynamic Type, giới hạn tới xxLarge.
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    private var alignment: Alignment {
        controller.content?.position == .center ? .center : .top
    }
}

private struct NaturalWidthKey: PreferenceKey {
    static var defaultValue: CGFloat? = nil
    static func reduce(value: inout CGFloat?, nextValue: () -> CGFloat?) { value = nextValue() ?? value }
}

private struct PillBody: View {
    @ObservedObject var controller: PillToastController
    let content: PillToastContent
    let maxWidth: CGFloat

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Tự reset về false kể cả khi gesture bị cancel.
    @GestureState private var touching = false
    @State private var naturalWidth: CGFloat?

    private var style: GlassStyle { controller.style }
    private var isDark: Bool { colorScheme == .dark }
    private let isLiquid = GlassSupport.isLiquidGlass
    private var isCenter: Bool { content.position == .center }
    private var anchor: UnitPoint { isCenter ? .center : .top }

    var body: some View {
        PillRow(content: content, style: style, isDark: isDark)
            .opacity(controller.outgoing == nil ? 1 : controller.incoming)
            .overlay {
                // Crossfade: nội dung cũ mờ dần chồng lên nội dung mới.
                if let old = controller.outgoing {
                    PillRow(content: old, style: style, isDark: isDark)
                        .opacity(1 - controller.incoming)
                        .allowsHitTesting(false)
                }
            }
            // Ôm nội dung, tối đa `maxWidth`. (`.frame(maxWidth:)` sẽ kéo giãn pill ra hết cỡ
            // nên đo chiều rộng tự nhiên của nội dung rồi đặt `frame(width:)`.)
            .frame(width: min(naturalWidth ?? maxWidth, maxWidth))
            .animation(.spring(response: 0.4, dampingFraction: 0.8), value: naturalWidth)
            .background(
                PillRow(content: content, style: style, isDark: isDark)
                    .fixedSize()
                    .hidden()
                    .background(
                        GeometryReader { proxy in
                            Color.clear.preference(key: NaturalWidthKey.self, value: proxy.size.width)
                        }
                    )
            )
            .onPreferenceChange(NaturalWidthKey.self) { naturalWidth = $0 }
            .pillGlass(
                style: style,
                isDark: isDark,
                isPressed: controller.isPressed,
                interactive: content.isInteractive
            )
            // Đo kích thước TRƯỚC khi scale/offset để window biết khung pill.
            .background(
                GeometryReader { proxy in
                    Color.clear
                        .onAppear { controller.pillSize = proxy.size }
                        .onChange(of: proxy.size) { controller.pillSize = $0 }
                }
            )
            .contentShape(Capsule())
            // Toast ở giữa không gắn gesture.
            .gesture(dragGesture, including: content.isInteractive ? .all : .none)
            .onChange(of: touching) { isTouching in
                // Gesture bị cancel (không có onEnded): trả toast về trạng thái bình thường.
                // Hoãn 1 lượt runloop để `onEnded` (nếu có) luôn chạy trước.
                if !isTouching {
                    DispatchQueue.main.async { controller.touchCancelled() }
                }
            }
            // Co về 0.96 khi chạm. Liquid Glass `.interactive()` đã tự co giãn nên không scale thêm.
            .scaleEffect(pressScale, anchor: anchor)
            .animation(.spring(response: 0.25, dampingFraction: 0.7), value: controller.isPressed)
            .scaleEffect(enterScale * controller.bounce, anchor: anchor)
            .offset(
                x: controller.dragOffset.width,
                y: controller.dragOffset.height + enterOffset
            )
            .opacity(totalOpacity)
            .padding(.top, isCenter ? 0 : style.topPadding)
            .onAppear { controller.viewDidAppear(reduceMotion: reduceMotion) }
            .allowsHitTesting(content.isInteractive)
            // Accessibility: gộp thành 1 element; toast ở đỉnh có thêm trait button và action.
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text(content.accessibilityText))
            .modifier(PillAccessibilityActions(controller: controller, content: content))
    }

    // MARK: Animation values

    private var pressScale: CGFloat {
        (controller.isPressed && !isLiquid) ? style.pressedScale : 1
    }

    /// Vào: scale 0.6 -> 1 (ở giữa: 0.85 -> 1). Reduce Motion: chỉ fade.
    private var enterScale: CGFloat {
        if reduceMotion { return 1 }
        return controller.appeared ? 1 : (isCenter ? 0.85 : 0.6)
    }

    /// Vào: translateY -24 -> 0 (chỉ toast ở đỉnh).
    private var enterOffset: CGFloat {
        if reduceMotion || isCenter { return 0 }
        return controller.appeared ? 0 : -24
    }

    private var totalOpacity: Double {
        var value: Double = controller.appeared ? 1 : 0
        value *= controller.exitOpacity
        if controller.dragIsHorizontal {
            // Kéo ngang: alpha giảm dần theo khoảng cách.
            value *= max(0.3, 1 - Double(abs(controller.dragOffset.width)) / 260)
        }
        return value
    }

    // MARK: Gesture — MỘT handler duy nhất

    /// `.global` để không giật khi view đang dịch chuyển.
    private var dragGesture: some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .global)
            .updating($touching) { _, state, _ in state = true }
            .onChanged { value in
                controller.touchChanged(translation: value.translation)
            }
            .onEnded { value in
                controller.touchEnded(
                    translation: value.translation,
                    predictedEnd: value.predictedEndTranslation
                )
            }
    }
}

private struct PillAccessibilityActions: ViewModifier {
    let controller: PillToastController
    let content: PillToastContent

    @ViewBuilder
    func body(content view: Content) -> some View {
        if content.isInteractive {
            view
                .accessibilityAddTraits(.isButton)
                .accessibilityAction(.default) { controller.accessibilityTap() }
                .accessibilityAction(named: Text(content.dismissLabel)) { controller.accessibilityDismiss() }
        } else {
            view
        }
    }
}

private struct PillRow: View {
    let content: PillToastContent
    let style: GlassStyle
    let isDark: Bool

    private var textColor: Color { isDark ? style.darkText : style.lightText }
    private var shadowColor: Color {
        (isDark ? Color.black : Color.white).opacity(style.textShadowOpacity)
    }

    var body: some View {
        HStack(spacing: style.avatarSpacing) {
            if content.hasAvatar {
                AvatarView(image: content.avatar, size: style.avatarSize)
            } else if let icon = content.icon {
                Image(uiImage: icon)
                    .resizable()
                    .scaledToFit()
                    .frame(width: style.iconSize, height: style.iconSize)
                    .foregroundColor(content.iconColor ?? textColor)
            }
            VStack(alignment: .leading, spacing: 1) {
                Text(content.message)
                    .font(.system(.callout).weight(.medium))
                    .foregroundColor(textColor)
                    .shadow(color: shadowColor, radius: 1, x: 0, y: 0.5)
                    .lineLimit(1)
                    .truncationMode(.tail)
                if let subtitle = content.subtitle, !subtitle.isEmpty {
                    Text(subtitle)
                        .font(.footnote)
                        .foregroundColor(textColor.opacity(style.subtitleOpacity))
                        .shadow(color: shadowColor, radius: 1, x: 0, y: 0.5)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            }
        }
        .padding(.horizontal, style.horizontalPadding)
        .frame(minHeight: style.minHeight)
    }
}

private struct AvatarView: View {
    let image: UIImage?
    let size: CGFloat

    var body: some View {
        ZStack {
            Circle().fill(Color.gray.opacity(0.35))
            if let image = image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
    }
}

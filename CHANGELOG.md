## 1.0.1

* `position: PillToastPosition.center`: hiện toast giữa màn hình, chỉ để xem — không nhận chạm / gesture,
  touch lọt xuống Flutter, tự đóng khi hết `duration`.
* `icon` / `iconColor`: thêm icon (`IconData`) bên trái nội dung.
* Sửa lỗi Android: gọi `show()` ngay sau khi toast trước vừa đóng làm toast không hiện, Future không bao giờ
  hoàn thành và các toast sau đó bị kẹt theo.

## 1.0.0

Bản đầu tiên.

* Toast dạng viên thuốc (pill) kiểu Instagram, vẽ native: SwiftUI (iOS) và Jetpack Compose (Android).
  Flutter chỉ gọi qua một `MethodChannel` (`jk_toast_message`), không dùng thư viện bên thứ ba.
* API: `PillToast.show(...)` (trả về `PillToastDismissReason`), `PillToast.dismiss()`,
  `PillToastTheme` (`system` / `dark` / `light`).
* Giao diện glass:
  * iOS 26+: Liquid Glass thật (`.glassEffect(.regular.interactive(), in: .capsule)`).
  * iOS 15–25: `UIVisualEffectView` + công thức 7 lớp (tint, specular, inner shade, rim, shadow, press).
  * Android (minSdk 24): chụp snapshot nền Flutter bằng `PixelCopy` / `TextureView.getBitmap()`, blur bằng
    `RenderEffect` (API 31+) hoặc stack blur, tăng saturation, vẽ lớp kính bằng Compose.
    Tự động rơi về tint đậm khi không chụp được nền (`FLAG_SECURE`...).
* Gesture (một handler duy nhất): tap, long press, kéo/vuốt lên hoặc ngang để đóng, rubber-band khi kéo xuống,
  haptic, tạm dừng timer khi chạm.
* Thay nội dung tại chỗ khi gọi `show()` lúc toast đang hiện; hàng đợi 1 phần tử khi đang đóng.
* Accessibility: VoiceOver/TalkBack đọc nội dung, một element dạng button, custom action đóng,
  tăng thời gian hiển thị; iOS Reduce Motion chỉ fade, Dynamic Type tới xxLarge.
* Hỗ trợ CocoaPods và Swift Package Manager (iOS 15+), Android minSdk 24 / compileSdk 35.

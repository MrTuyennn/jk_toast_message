# jk_toast_message

Toast dạng viên thuốc (pill) kiểu glass giống toast "Đã chuyển sang <username>" của Instagram.
UI vẽ **native**: SwiftUI trên iOS, Jetpack Compose trên Android. Flutter chỉ gọi qua một
`MethodChannel` (`jk_toast_message`). Không dùng thư viện bên thứ ba.

## Ảnh chụp

Chụp từ `example/` trên simulator/emulator thật (nền gradient nhiều màu để thấy rõ hiệu ứng kính).

| iOS 26 — Liquid Glass (light) | iOS 26 — Liquid Glass (dark) |
| --- | --- |
| ![iOS 26 light](screenshots/ios26_liquid_glass_light.png) | ![iOS 26 dark](screenshots/ios26_liquid_glass_dark.png) |

| iOS 18 — glass dựng thủ công (light) | iOS 18 — glass dựng thủ công (dark) |
| --- | --- |
| ![iOS 18 light](screenshots/ios18_glass_light.png) | ![iOS 18 dark](screenshots/ios18_glass_dark.png) |

| Android 15+ (API 37, `RenderEffect`) — light | Android (API 37) — dark |
| --- | --- |
| ![Android light](screenshots/android_api37_light.png) | ![Android dark](screenshots/android_api37_dark.png) |

| Chạm giữ (iOS 26) | Kéo xuống — snapshot nền trượt theo (iOS 26) | Kéo ngang — mờ dần (Android API 28, stack blur) |
| --- | --- | --- |
| ![Press](screenshots/ios26_press.png) | ![Drag down](screenshots/ios26_drag_down.png) | ![Drag side](screenshots/android_api28_drag_side.png) |

### Icon và vị trí giữa màn hình (1.0.1)

| iOS 26 — icon, ở đỉnh | iOS 26 — icon, ở giữa |
| --- | --- |
| ![iOS icon top](screenshots/ios26_icon_top.png) | ![iOS icon center](screenshots/ios26_icon_center.png) |

| Android API 28 — icon, ở đỉnh | Android API 28 — icon, ở giữa |
| --- | --- |
| ![Android icon top](screenshots/android_api28_icon_top.png) | ![Android icon center](screenshots/android_api28_icon_center.png) |

## Cài đặt

```yaml
dependencies:
  jk_toast_message: ^1.0.1
```

Hoặc lấy trực tiếp từ git:

```yaml
dependencies:
  jk_toast_message:
    git:
      url: https://github.com/MrTuyennn/jk_toast_message.git
```

| Nền tảng | Yêu cầu |
| --- | --- |
| iOS | iOS 15+, Swift 5 language mode. Hỗ trợ CocoaPods và Swift Package Manager (`ios/jk_toast_message/Package.swift`). Liquid Glass thật cần build bằng Xcode 26+ (Swift 6.2). |
| Android | minSdk 24, compileSdk 35, Kotlin 2.0+ với Compose compiler plugin (plugin đã tự áp dụng `org.jetbrains.kotlin.plugin.compose`). Không cần `SYSTEM_ALERT_WINDOW`. |

## Sử dụng

```dart
final reason = await PillToast.show(
  'Đã chuyển sang juncook',
  subtitle: 'Instagram',            // tuỳ chọn
  avatarBytes: bytes,               // ưu tiên hơn avatarUrl
  avatarUrl: 'https://…/a.png',
  icon: Icons.check_circle,         // tuỳ chọn; có avatar thì avatar được ưu tiên
  iconColor: Colors.green,          // mặc định cùng màu chữ
  position: PillToastPosition.top,  // top | center
  duration: const Duration(milliseconds: 2500),
  haptic: true,
  dismissOnTap: true,
  liveBackdrop: true,               // chỉ Android
  theme: PillToastTheme.system,     // system | dark | light
  dismissLabel: 'Đóng',             // nhãn custom action của accessibility
  onTap: () {},
  onLongPress: () {},
);
// reason: timeout | swipe | tap | programmatic | replaced | unavailable

await PillToast.dismiss();
```

- Gọi `show()` khi toast đang hiện: nội dung được thay tại chỗ (crossfade, nảy nhẹ, animate độ rộng,
  reset timer), toast cũ trả về `replaced`.
- Gọi `show()` khi toast đang đóng: xếp hàng, chỉ giữ 1 pending (pending cũ trả `replaced`).
- `dismiss()` đóng có animation và huỷ pending (`programmatic`).
- `unavailable`: không có activity/scene, plugin chưa đăng ký (web, desktop, test) hoặc lỗi platform.
- VoiceOver/TalkBack bật: thời gian hiển thị tăng (iOS: x2, tối thiểu 5s; Android: `getRecommendedTimeoutMillis`).

## Toast ở giữa màn hình

```dart
PillToast.show(
  'Đã lưu thành công',
  icon: Icons.check_circle,
  position: PillToastPosition.center,
);
```

Toast ở giữa chỉ để hiển thị: không có gesture, không chặn touch, `dismissOnTap` / `onTap` / `onLongPress`
không có tác dụng. Đóng khi hết `duration` hoặc khi gọi `PillToast.dismiss()`. Nếu đang có toast ở vị trí khác,
toast mới thay thế ngay (toast cũ trả về `replaced`).

Dùng `Icons.*` cần `uses-material-design: true` trong `pubspec.yaml` của app.

## Gesture

Áp dụng cho `PillToastPosition.top`.

Chỉ có MỘT gesture handler trên mỗi nền tảng (không ghép nhiều detector nên không conflict).

| Thao tác | Kết quả |
| --- | --- |
| Chạm xuống | Tạm dừng timer, pill co về 0.96 (trừ Liquid Glass iOS 26 vì `.interactive()` đã tự co), lớp highlight sáng thêm ~6% |
| Tap | Event `tap`; đóng nếu `dismissOnTap` |
| Giữ yên ≥ ~450ms (Android: `longPressTimeoutMillis`) | Haptic medium + event `longPress`, toast đứng yên đến khi thả |
| Kéo lên | Bám ngón tay 1:1; > 28 hoặc fling lên → đóng `swipe`, bay lên |
| Kéo xuống | Rubber-band, thả thì spring về |
| Kéo ngang | Bám tay 1:1, alpha giảm dần; > 90 hoặc fling → đóng `swipe`, bay ngang |
| Vượt ngưỡng đóng | Haptic tick 1 lần |
| Thả tay | Timer chạy tiếp với thời gian còn lại (tối thiểu 1s) |

Vùng ngoài pill không nhận touch: touch lọt xuống Flutter.

## Cách làm glass

Tham số gom trong `GlassStyle` (`GlassStyle.swift` / `GlassStyle.kt`). Công thức 7 lớp, từ dưới lên:
backdrop blur + saturation 1.8x → tint (dark đen 20%, light trắng 30%) → specular (trắng 18% → 0% nửa trên)
→ inner shade (đen 0 → 12% ở 1/3 dưới) → rim gradient 1px (trắng 45% → 8%) → outer shadow (đen 25%, blur 20, y 8)
→ press highlight 6%.

### iOS

- **iOS 26+**: Liquid Glass thật `.glassEffect(.regular.interactive(), in: .capsule)` (dark thêm `.tint(.black.opacity(0.15))`).
  Chỉ được biên dịch khi `#if compiler(>=6.2)`; nếu build bằng Xcode cũ hơn sẽ tự rơi về nhánh bên dưới.
- **iOS 15–25**: `UIVisualEffectView` (`systemUltraThinMaterialDark/Light` theo theme) clip capsule, các lớp 2–7 vẽ bằng SwiftUI.
  Saturation do material hệ thống đảm nhiệm (không chỉnh được hệ số 1.8).
- Overlay nằm ở `UIWindow` riêng (`windowLevel = .alert + 1`, không `makeKey`). Đã kiểm tra trên simulator:
  cả Liquid Glass lẫn `UIVisualEffectView` đều lấy được nội dung Flutter ở window bên dưới.
- `hitTest` của window chỉ nhận touch trong khung pill (nới 8pt), phần còn lại trả `nil`.
- Reduce Motion: chỉ fade. Dynamic Type giới hạn tới xxLarge.

### Android

View nằm trên surface của Flutter nên `RenderEffect` không blur được nền phía sau, vì vậy:

1. Lúc show (và khi thay nội dung) chụp vùng đầu màn hình Flutter (từ mép trên tới hết pill + 120dp) bằng
   `PixelCopy.request(surfaceView, srcRect, …)` trên `FlutterSurfaceView` (hoặc `TextureView.getBitmap()`),
   scale thẳng xuống 1/6.
2. Blur: API 31+ dùng `RenderEffect`; API thấp hơn dùng stack blur trên bitmap nhỏ. Saturation 1.8x bằng `ColorMatrix`.
3. Snapshot vẽ làm lớp dưới cùng của pill, dịch ngược theo vị trí/scale/translation hiện tại nên luôn khớp nền thật.
4. `liveBackdrop` (mặc định `true`): chụp lại ~4 lần/giây khi toast đang hiện; dừng khi chạy animation ra.

Fallback (không có backdrop): bỏ lớp 1, tint đậm hơn (đen ~85% / trắng ~90%), giữ nguyên các lớp 3–7. Áp dụng khi:
- chưa chụp xong (backdrop fade in khi có);
- không tìm thấy `SurfaceView`/`TextureView` trong `FlutterView`, API < 26 với `SurfaceView`, hoặc `PixelCopy` lỗi;
- bitmap trả về toàn đen (`FLAG_SECURE`, surface secure). Hệ quả: nếu phần đầu màn hình của app là đen tuyệt đối
  thì cũng dùng fallback (trông gần như giống nhau).

Compose được gắn vào `decorView`. `FlutterActivity` không phải `ComponentActivity` nên plugin tự tạo lifecycle owner
(`SavedStateRegistryOwner`, luôn RESUMED) cho ComposeView và, nếu `decorView` chưa có, cho cả `decorView` (Compose lấy recomposer
theo root của cửa sổ); sẽ gỡ lại khi toast đóng. Mất activity (kể cả xoay màn hình) thì toast bị gỡ và trả `unavailable`.

## Đã kiểm tra

Test thủ công trên simulator/emulator với touch thật (iOS: mô phỏng chuột lên cửa sổ Device Hub; Android: `adb input`).
Mỗi lượt kiểm tra: tap (đóng + event `tap`), giữ (event `longPress`, timer dừng khi giữ), vuốt lên và vuốt ngang
(đóng `swipe`), kéo xuống / kéo ngắn rồi thả (spring về, không đóng), thay nội dung khi đang hiện (`replaced`),
và chạm nút Flutter nằm ngoài pill khi toast đang hiện (touch lọt xuống Flutter).

| Nền tảng | Glass | Kết quả |
| --- | --- | --- |
| iOS 26.0 (iPhone 17) | Liquid Glass thật | Đạt tất cả |
| iOS 18.6 (iPhone 16 Pro) | `UIVisualEffectView` + công thức 7 lớp | Đạt tất cả |
| Android API 37 | `RenderEffect` | Đạt tất cả |
| Android API 28 (SurfaceView) | stack blur | Đạt tất cả |
| Android API 28 (TextureView, `background_mode=transparent`) | stack blur | show / vuốt / tap đạt |

Bản 1.0.1 (icon, toast ở giữa):

| Nền tảng | Đã kiểm tra |
| --- | --- |
| Android API 28 emulator (chạm thật bằng `adb input`) | timeout, tap, vuốt lên / ngang, `dismiss()`, chạm xuyên qua toast ở giữa, đổi vị trí, `show()` liên tiếp |
| iOS 26.0 và 18.6 simulator (script tự động) | timeout, `dismiss()`, đổi vị trí; chưa thử chạm trên 1.0.1 |

Toast ở giữa chưa kiểm tra trên Android API 31+ (nhánh `RenderEffect`).

Chưa kiểm tra: máy thật, Android 12–14 (API 31–34, chỉ suy ra từ API 28/37), tablet / xoay màn hình,
VoiceOver / TalkBack, VoiceOver bật làm tăng thời gian hiển thị.

## Example

`example/` có nền gradient nhiều màu ở đầu màn hình, nút "Đổi account" (bấm liên tục để thử thay nội dung),
toast 2 dòng, avatar từ URL, `dismissOnTap=false`, nút Dismiss, chọn theme, bật/tắt `liveBackdrop` và log các event.

```sh
cd example && flutter run
```

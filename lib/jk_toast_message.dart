/// Toast dạng viên thuốc (pill) kiểu glass / Liquid Glass, vẽ NATIVE
/// (SwiftUI trên iOS, Jetpack Compose trên Android).
///
/// Flutter chỉ gọi qua một `MethodChannel` duy nhất tên `jk_toast_message`.
library;

import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';

/// Lý do toast bị đóng. Là kết quả của [PillToast.show].
enum PillToastDismissReason {
  /// Hết thời gian hiển thị.
  timeout,

  /// Người dùng vuốt đi.
  swipe,

  /// Người dùng chạm vào toast (khi `dismissOnTap = true`) hoặc dùng custom
  /// action "đóng" của accessibility.
  tap,

  /// Gọi [PillToast.dismiss].
  programmatic,

  /// Bị một lần gọi [PillToast.show] khác thay thế (kể cả khi đang chờ trong
  /// hàng đợi).
  replaced,

  /// Native không hiển thị được: không có activity/scene, plugin chưa được
  /// đăng ký (web, desktop, test), hoặc lỗi platform.
  unavailable,
}

/// Bảng màu của toast.
enum PillToastTheme {
  /// Theo hệ thống.
  system,

  /// Luôn dark.
  dark,

  /// Luôn light.
  light,
}

/// Vị trí hiển thị toast.
enum PillToastPosition {
  /// Trên đỉnh màn hình, nhận gesture (chạm, giữ, vuốt để đóng).
  top,

  /// Giữa màn hình, chỉ để hiển thị: KHÔNG nhận chạm / gesture, touch lọt
  /// xuống Flutter. Toast tự đóng khi hết `duration`.
  center,
}

/// API Flutter của toast.
class PillToast {
  PillToast._();

  static const MethodChannel _channel = MethodChannel('jk_toast_message');

  static final Map<int, _ToastEntry> _entries = <int, _ToastEntry>{};
  static int _nextId = 0;
  static bool _handlerInstalled = false;

  static final Map<IconData, Uint8List> _iconCache = <IconData, Uint8List>{};

  /// Lệnh native cuối cùng còn đang chờ (do phải vẽ icon). `null` nếu không có.
  static Future<void>? _tail;

  /// Hiển thị toast.
  ///
  /// Future hoàn thành khi toast đóng, với lý do đóng. Nếu toast đang hiện thì
  /// nội dung được thay tại chỗ và toast cũ hoàn thành với
  /// [PillToastDismissReason.replaced].
  ///
  /// * [avatarBytes] được ưu tiên hơn [avatarUrl].
  /// * [liveBackdrop] chỉ có tác dụng trên Android.
  /// * [icon] hiện bên trái chữ, tô màu [iconColor] (mặc định cùng màu chữ).
  ///   Nếu có [avatarBytes] / [avatarUrl] thì avatar được ưu tiên.
  /// * Với [PillToastPosition.center], [dismissOnTap], [onTap] và
  ///   [onLongPress] không có tác dụng.
  static Future<PillToastDismissReason> show(
    String message, {
    String? subtitle,
    Uint8List? avatarBytes,
    String? avatarUrl,
    IconData? icon,
    Color? iconColor,
    PillToastPosition position = PillToastPosition.top,
    Duration duration = const Duration(milliseconds: 2500),
    bool haptic = true,
    bool dismissOnTap = true,
    bool liveBackdrop = true,
    PillToastTheme theme = PillToastTheme.system,
    String dismissLabel = 'Dismiss',
    VoidCallback? onTap,
    VoidCallback? onLongPress,
  }) {
    _installHandler();

    final int id = ++_nextId;
    final _ToastEntry entry = _ToastEntry(onTap: onTap, onLongPress: onLongPress);
    _entries[id] = entry;

    final Map<String, Object?> args = <String, Object?>{
      'id': id,
      'message': message,
      'subtitle': subtitle,
      'avatarBytes': avatarBytes,
      // avatarBytes ưu tiên hơn avatarUrl nên không cần gửi cả hai.
      'avatarUrl': avatarBytes == null ? avatarUrl : null,
      'iconColor': iconColor?.toARGB32(),
      'position': position.name,
      'durationMs': duration.inMilliseconds,
      'haptic': haptic,
      'dismissOnTap': dismissOnTap,
      'liveBackdrop': liveBackdrop,
      'theme': theme.name,
      'dismissLabel': dismissLabel,
    };

    void send() {
      _channel.invokeMethod<void>('show', args).catchError((Object error) {
        if (error is MissingPluginException || error is PlatformException) {
          _complete(id, PillToastDismissReason.unavailable);
          return;
        }
        throw error;
      });
    }

    // Có avatar thì không cần icon.
    final bool useIcon =
        icon != null && avatarBytes == null && avatarUrl == null;
    final Uint8List? cached = useIcon ? _iconCache[icon] : null;

    _enqueue(() {
      if (!useIcon || cached != null) {
        args['iconBytes'] = cached;
        send();
        return null;
      }
      return _renderIcon(icon).then((Uint8List? bytes) {
        args['iconBytes'] = bytes;
        send();
      });
    });

    return entry.completer.future;
  }

  /// Đóng toast đang hiện (có animation) và huỷ toast đang chờ trong hàng đợi.
  /// Cả hai hoàn thành với [PillToastDismissReason.programmatic].
  static Future<void> dismiss() async {
    _installHandler();
    Future<void>? done;
    await _enqueue(() {
      done = _invokeDismiss();
      return null;
    });
    await done;
  }

  static Future<void> _invokeDismiss() async {
    try {
      await _channel.invokeMethod<void>('dismiss');
    } on MissingPluginException {
      // Không có native: không có gì để đóng.
    } on PlatformException {
      // Bỏ qua.
    }
  }

  /// Giữ đúng thứ tự gọi `show()` / `dismiss()` khi có lệnh phải chờ vẽ icon.
  /// Không có gì đang chờ thì [job] chạy ngay.
  static Future<void> _enqueue(Future<void>? Function() job) {
    final Future<void>? tail = _tail;
    final Future<void>? next =
        tail == null ? job() : tail.then((_) => job());
    if (next == null) return Future<void>.value();
    _tail = next;
    return next.whenComplete(() {
      if (identical(_tail, next)) _tail = null;
    });
  }

  /// Vẽ [icon] thành PNG màu trắng; native tự tô lại màu.
  /// Trả `null` nếu vẽ lỗi (toast vẫn hiện, chỉ không có icon).
  static Future<Uint8List?> _renderIcon(IconData icon) async {
    // 24pt ở mật độ 4x.
    const int size = 96;
    try {
      final ui.PictureRecorder recorder = ui.PictureRecorder();
      final TextPainter painter = TextPainter(
        textDirection: TextDirection.ltr,
        text: TextSpan(
          text: String.fromCharCode(icon.codePoint),
          style: TextStyle(
            inherit: false,
            color: const Color(0xFFFFFFFF),
            fontSize: size.toDouble(),
            height: 1,
            fontFamily: icon.fontFamily,
            package: icon.fontPackage,
            fontFamilyFallback: icon.fontFamilyFallback,
          ),
        ),
      )..layout();
      painter.paint(
        Canvas(recorder),
        Offset((size - painter.width) / 2, (size - painter.height) / 2),
      );
      painter.dispose();

      final ui.Picture picture = recorder.endRecording();
      final ui.Image image = await picture.toImage(size, size);
      picture.dispose();
      final ByteData? data =
          await image.toByteData(format: ui.ImageByteFormat.png);
      image.dispose();
      if (data == null) return null;
      return _iconCache[icon] = data.buffer.asUint8List();
    } catch (error) {
      debugPrint('jk_toast_message: không vẽ được icon: $error');
      return null;
    }
  }

  static void _installHandler() {
    if (_handlerInstalled) return;
    _handlerInstalled = true;
    _channel.setMethodCallHandler(_handleNativeCall);
  }

  static Future<Object?> _handleNativeCall(MethodCall call) async {
    if (call.method != 'onEvent') return null;
    final Object? raw = call.arguments;
    if (raw is! Map) return null;

    final int? id = (raw['id'] as num?)?.toInt();
    final String? type = raw['type'] as String?;
    if (id == null || type == null) return null;

    final _ToastEntry? entry = _entries[id];
    if (entry == null) return null;

    switch (type) {
      case 'tap':
        entry.onTap?.call();
      case 'longPress':
        entry.onLongPress?.call();
      case 'dismissed':
        _complete(id, _parseReason(raw['reason'] as String?));
    }
    return null;
  }

  static void _complete(int id, PillToastDismissReason reason) {
    final _ToastEntry? entry = _entries.remove(id);
    if (entry != null && !entry.completer.isCompleted) {
      entry.completer.complete(reason);
    }
  }

  static PillToastDismissReason _parseReason(String? name) {
    for (final PillToastDismissReason reason in PillToastDismissReason.values) {
      if (reason.name == name) return reason;
    }
    return PillToastDismissReason.programmatic;
  }

  /// Chỉ dùng cho test: số toast Dart đang giữ callback.
  @visibleForTesting
  static int get debugPendingCount => _entries.length;
}

class _ToastEntry {
  _ToastEntry({this.onTap, this.onLongPress});

  final VoidCallback? onTap;
  final VoidCallback? onLongPress;
  final Completer<PillToastDismissReason> completer =
      Completer<PillToastDismissReason>();
}

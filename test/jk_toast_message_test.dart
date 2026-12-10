import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:jk_toast_message/jk_toast_message.dart';

const MethodChannel _channel = MethodChannel('jk_toast_message');

Future<void> _sendEvent(Map<String, Object?> args) async {
  const StandardMethodCodec codec = StandardMethodCodec();
  await TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
      .handlePlatformMessage(
    'jk_toast_message',
    codec.encodeMethodCall(MethodCall('onEvent', args)),
    (ByteData? _) {},
  );
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  final List<MethodCall> calls = <MethodCall>[];

  setUp(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, (MethodCall call) async {
      calls.add(call);
      return null;
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, null);
  });

  test('show gửi đúng tham số và hoàn thành khi native báo dismissed', () async {
    final Future<PillToastDismissReason> future = PillToast.show(
      'Đã chuyển sang juncook',
      subtitle: 'Instagram',
      avatarBytes: Uint8List.fromList(<int>[1, 2, 3]),
      avatarUrl: 'https://example.com/a.png',
      duration: const Duration(seconds: 4),
      theme: PillToastTheme.dark,
      dismissLabel: 'Đóng',
    );
    await Future<void>.delayed(Duration.zero);

    expect(calls, hasLength(1));
    expect(calls.single.method, 'show');
    final Map<Object?, Object?> args =
        calls.single.arguments as Map<Object?, Object?>;
    final int id = args['id']! as int;
    expect(args['message'], 'Đã chuyển sang juncook');
    expect(args['subtitle'], 'Instagram');
    expect(args['avatarBytes'], isA<Uint8List>());
    // avatarBytes ưu tiên hơn avatarUrl.
    expect(args['avatarUrl'], isNull);
    expect(args['durationMs'], 4000);
    expect(args['theme'], 'dark');
    expect(args['dismissLabel'], 'Đóng');
    expect(args['haptic'], isTrue);
    expect(args['dismissOnTap'], isTrue);
    expect(args['liveBackdrop'], isTrue);
    expect(args['position'], 'top');
    expect(args['iconBytes'], isNull);

    await _sendEvent(<String, Object?>{
      'type': 'dismissed',
      'id': id,
      'reason': 'swipe',
    });
    expect(await future, PillToastDismissReason.swipe);
    expect(PillToast.debugPendingCount, 0);
  });

  test('id tăng dần và callback tap/longPress đúng toast', () async {
    int taps = 0;
    int longPresses = 0;
    final Future<PillToastDismissReason> first =
        PillToast.show('một', onTap: () => taps++, onLongPress: () => longPresses++);
    final Future<PillToastDismissReason> second = PillToast.show('hai');
    await Future<void>.delayed(Duration.zero);

    final int id1 = (calls[0].arguments as Map<Object?, Object?>)['id']! as int;
    final int id2 = (calls[1].arguments as Map<Object?, Object?>)['id']! as int;
    expect(id2, greaterThan(id1));

    await _sendEvent(<String, Object?>{'type': 'tap', 'id': id1});
    await _sendEvent(<String, Object?>{'type': 'longPress', 'id': id1});
    await _sendEvent(<String, Object?>{'type': 'tap', 'id': id2});
    expect(taps, 1);
    expect(longPresses, 1);

    await _sendEvent(<String, Object?>{
      'type': 'dismissed',
      'id': id1,
      'reason': 'replaced',
    });
    await _sendEvent(<String, Object?>{
      'type': 'dismissed',
      'id': id2,
      'reason': 'timeout',
    });
    expect(await first, PillToastDismissReason.replaced);
    expect(await second, PillToastDismissReason.timeout);
  });

  test('icon và position center được gửi xuống native', () async {
    PillToast.show(
      'x',
      icon: Icons.check,
      iconColor: const Color(0xFF00FF00),
      position: PillToastPosition.center,
    );
    // Gọi ngay sau, khi icon còn đang vẽ: thứ tự phải được giữ.
    PillToast.show('y');
    await PillToast.dismiss();

    expect(
      calls.map((MethodCall c) => c.method),
      <String>['show', 'show', 'dismiss'],
    );
    final Map<Object?, Object?> args =
        calls.first.arguments as Map<Object?, Object?>;
    expect(args['message'], 'x');
    expect(args['position'], 'center');
    expect(args['iconColor'], 0xFF00FF00);
    expect(args['iconBytes'], isA<Uint8List>());
  });

  test('có avatar thì không gửi icon', () async {
    PillToast.show('x', icon: Icons.check, avatarUrl: 'https://a/b.png');
    await Future<void>.delayed(Duration.zero);
    expect((calls.single.arguments as Map<Object?, Object?>)['iconBytes'], isNull);
  });

  test('dismiss gọi native', () async {
    await PillToast.dismiss();
    expect(calls.single.method, 'dismiss');
  });

  test('MissingPluginException => unavailable', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, (MethodCall call) async {
      throw MissingPluginException();
    });
    expect(await PillToast.show('x'), PillToastDismissReason.unavailable);
  });

  test('PlatformException => unavailable', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(_channel, (MethodCall call) async {
      throw PlatformException(code: 'boom');
    });
    expect(await PillToast.show('x'), PillToastDismissReason.unavailable);
  });
}

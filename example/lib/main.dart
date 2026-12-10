import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:jk_toast_message/jk_toast_message.dart';

void main() => runApp(const ExampleApp());

class ExampleApp extends StatelessWidget {
  const ExampleApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'jk_toast_message',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(colorSchemeSeed: Colors.deepPurple, useMaterial3: true),
      darkTheme: ThemeData(
        colorSchemeSeed: Colors.deepPurple,
        brightness: Brightness.dark,
        useMaterial3: true,
      ),
      home: const ExamplePage(),
    );
  }
}

class ExamplePage extends StatefulWidget {
  const ExamplePage({super.key});

  @override
  State<ExamplePage> createState() => _ExamplePageState();
}

class _Account {
  const _Account(this.username, this.color);

  final String username;
  final Color color;
}

class _ExamplePageState extends State<ExamplePage> {
  static const List<_Account> _accounts = <_Account>[
    _Account('juncook', Color(0xFFE91E63)),
    _Account('nguyen.ngoc.tuyen', Color(0xFF3F51B5)),
    _Account('flutter_dev', Color(0xFF009688)),
    _Account('mot_cai_ten_that_su_la_dai_de_thu_ellipsis', Color(0xFFFF9800)),
  ];

  final List<String> _log = <String>[];
  final Map<String, Uint8List> _avatars = <String, Uint8List>{};
  int _accountIndex = 0;
  PillToastTheme _theme = PillToastTheme.system;
  bool _liveBackdrop = true;

  @override
  void initState() {
    super.initState();
    _buildAvatars();
  }

  /// Vẽ avatar tròn (chữ cái đầu) bằng canvas để khỏi cần asset hay mạng.
  Future<void> _buildAvatars() async {
    for (final _Account account in _accounts) {
      final ui.PictureRecorder recorder = ui.PictureRecorder();
      final Canvas canvas = Canvas(recorder);
      const double size = 192;
      canvas.drawRect(
        const Rect.fromLTWH(0, 0, size, size),
        Paint()
          ..shader = ui.Gradient.linear(
            Offset.zero,
            const Offset(size, size),
            <Color>[account.color, Colors.black87],
          ),
      );
      final TextPainter painter = TextPainter(
        text: TextSpan(
          text: account.username[0].toUpperCase(),
          style: const TextStyle(
            color: Colors.white,
            fontSize: 110,
            fontWeight: FontWeight.w700,
          ),
        ),
        textDirection: TextDirection.ltr,
      )..layout();
      painter.paint(
        canvas,
        Offset((size - painter.width) / 2, (size - painter.height) / 2),
      );
      final ui.Image image = await recorder.endRecording().toImage(192, 192);
      final ByteData? data = await image.toByteData(format: ui.ImageByteFormat.png);
      if (data != null) {
        _avatars[account.username] = data.buffer.asUint8List();
      }
    }
    if (mounted) setState(() {});
  }

  void _addLog(String line) {
    debugPrint('[jk_toast_message] $line');
    if (!mounted) return;
    setState(() {
      _log.insert(0, '${TimeOfDay.now().format(context)}  $line');
      if (_log.length > 40) _log.removeLast();
    });
  }

  Future<void> _showToast(
    String message, {
    String? subtitle,
    Uint8List? avatarBytes,
    String? avatarUrl,
    Duration duration = const Duration(milliseconds: 2500),
    bool dismissOnTap = true,
    IconData? icon,
    Color? iconColor,
    PillToastPosition position = PillToastPosition.top,
  }) async {
    _addLog('show("$message")');
    final PillToastDismissReason reason = await PillToast.show(
      message,
      subtitle: subtitle,
      avatarBytes: avatarBytes,
      avatarUrl: avatarUrl,
      icon: icon,
      iconColor: iconColor,
      position: position,
      duration: duration,
      dismissOnTap: dismissOnTap,
      liveBackdrop: _liveBackdrop,
      theme: _theme,
      dismissLabel: 'Đóng',
      onTap: () => _addLog('  onTap: "$message"'),
      onLongPress: () => _addLog('  onLongPress: "$message"'),
    );
    _addLog('  dismissed("$message") -> ${reason.name}');
  }

  void _switchAccount() {
    final _Account account = _accounts[_accountIndex % _accounts.length];
    _accountIndex++;
    _showToast(
      'Đã chuyển sang ${account.username}',
      avatarBytes: _avatars[account.username],
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Stack(
        children: <Widget>[
          // Nền nhiều màu ở đầu màn hình để thấy rõ hiệu ứng kính.
          const Positioned(
            left: 0,
            right: 0,
            top: 0,
            height: 360,
            child: _ColorfulHeader(),
          ),
          SafeArea(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(16, 120, 16, 16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  const Text(
                    'jk_toast_message',
                    style: TextStyle(
                      fontSize: 26,
                      fontWeight: FontWeight.w800,
                      color: Colors.white,
                      shadows: <Shadow>[Shadow(blurRadius: 8, color: Colors.black54)],
                    ),
                  ),
                  const SizedBox(height: 150),
                  Wrap(
                    spacing: 8,
                    runSpacing: 8,
                    children: <Widget>[
                      FilledButton.icon(
                        onPressed: _switchAccount,
                        icon: const Icon(Icons.swap_horiz),
                        label: const Text('Đổi account'),
                      ),
                      FilledButton.tonalIcon(
                        onPressed: () => _showToast(
                          'Đã lưu vào bộ sưu tập',
                          subtitle: 'Chạm giữ để thử long press, vuốt để đóng',
                          avatarBytes: _avatars[_accounts[0].username],
                          duration: const Duration(seconds: 5),
                        ),
                        icon: const Icon(Icons.view_headline),
                        label: const Text('Toast 2 dòng'),
                      ),
                      FilledButton.tonalIcon(
                        onPressed: () => _showToast('Toast không avatar'),
                        icon: const Icon(Icons.chat_bubble_outline),
                        label: const Text('Không avatar'),
                      ),
                      FilledButton.tonalIcon(
                        onPressed: () => _showToast(
                          'Avatar từ URL',
                          subtitle: 'Tải bằng URLSession / HttpURLConnection',
                          avatarUrl: 'https://i.pravatar.cc/96?img=12',
                        ),
                        icon: const Icon(Icons.cloud_download_outlined),
                        label: const Text('Avatar URL'),
                      ),
                      FilledButton.tonalIcon(
                        onPressed: () => _showToast(
                          'Không tự đóng khi chạm',
                          subtitle: 'dismissOnTap = false',
                          dismissOnTap: false,
                          duration: const Duration(seconds: 6),
                        ),
                        icon: const Icon(Icons.touch_app_outlined),
                        label: const Text('dismissOnTap=false'),
                      ),
                      FilledButton.tonalIcon(
                        onPressed: () => _showToast(
                          'Đã lưu thành công',
                          icon: Icons.check_circle,
                          iconColor: Colors.green,
                        ),
                        icon: const Icon(Icons.check_circle),
                        label: const Text('Có icon'),
                      ),
                      FilledButton.tonalIcon(
                        onPressed: () => _showToast(
                          'Toast ở giữa',
                          icon: Icons.info_outline,
                          position: PillToastPosition.center,
                        ),
                        icon: const Icon(Icons.center_focus_strong),
                        label: const Text('Ở giữa'),
                      ),
                      OutlinedButton.icon(
                        onPressed: () {
                          _addLog('dismiss()');
                          PillToast.dismiss();
                        },
                        icon: const Icon(Icons.close),
                        label: const Text('Dismiss'),
                      ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  SegmentedButton<PillToastTheme>(
                    segments: const <ButtonSegment<PillToastTheme>>[
                      ButtonSegment<PillToastTheme>(
                        value: PillToastTheme.system,
                        label: Text('system'),
                      ),
                      ButtonSegment<PillToastTheme>(
                        value: PillToastTheme.dark,
                        label: Text('dark'),
                      ),
                      ButtonSegment<PillToastTheme>(
                        value: PillToastTheme.light,
                        label: Text('light'),
                      ),
                    ],
                    selected: <PillToastTheme>{_theme},
                    onSelectionChanged: (Set<PillToastTheme> value) =>
                        setState(() => _theme = value.first),
                  ),
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    dense: true,
                    title: const Text('liveBackdrop (chỉ Android)'),
                    value: _liveBackdrop,
                    onChanged: (bool value) => setState(() => _liveBackdrop = value),
                  ),
                  const Divider(height: 1),
                  Expanded(
                    child: ListView.builder(
                      padding: const EdgeInsets.only(top: 8),
                      itemCount: _log.length,
                      itemBuilder: (BuildContext context, int index) => Text(
                        _log[index],
                        style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// Gradient nhiều màu + vài vòng tròn / vạch sáng-tối: nền khó, blur mới lộ rõ.
class _ColorfulHeader extends StatelessWidget {
  const _ColorfulHeader();

  @override
  Widget build(BuildContext context) {
    return CustomPaint(painter: _HeaderPainter());
  }
}

class _HeaderPainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final Rect rect = Offset.zero & size;
    canvas.drawRect(
      rect,
      Paint()
        ..shader = ui.Gradient.linear(
          Offset.zero,
          Offset(size.width, size.height),
          const <Color>[
            Color(0xFFFF512F),
            Color(0xFFF09819),
            Color(0xFF00C9FF),
            Color(0xFF7F00FF),
            Color(0xFFE100FF),
          ],
          const <double>[0, 0.25, 0.5, 0.75, 1],
        ),
    );

    // Sọc trắng / đen để thấy rõ độ mờ và vị trí snapshot khi kéo toast.
    final Paint stripe = Paint();
    for (int i = 0; i < 12; i++) {
      stripe.color = (i.isEven ? Colors.white : Colors.black).withValues(alpha: 0.55);
      canvas.drawRect(
        Rect.fromLTWH(size.width * i / 12, 20, size.width / 24, 70),
        stripe,
      );
    }

    final math.Random random = math.Random(7);
    for (int i = 0; i < 14; i++) {
      canvas.drawCircle(
        Offset(random.nextDouble() * size.width, 30 + random.nextDouble() * 240),
        14 + random.nextDouble() * 38,
        Paint()
          ..color = HSVColor.fromAHSV(0.85, random.nextDouble() * 360, 0.9, 1).toColor(),
      );
    }
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}

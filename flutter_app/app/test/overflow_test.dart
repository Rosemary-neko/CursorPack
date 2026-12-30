import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:cursorpack/main.dart';
import 'package:cursorpack/l10n.dart';
import 'package:cursorpack/theme.dart';
import 'package:prism_ui/prism_ui.dart' as p;

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const ch = MethodChannel('cursorpack/bridge');
  setUp(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(ch, (call) async {
      switch (call.method) {
        case 'getState':
          return <String, dynamic>{
            'rev': 1, 'ready': true, 'enabled': true, 'arrowAnimFallback': true,
            'touchIconsEnabled': false, 'themeRef': '@builtin:win11', 'themeName': 'Windows 11 简洁白（含旋转加载动画）',
            'scale': 1.25, 'speed': 1.0,
            'builtins': [
              {'ref': '@builtin:win11', 'name': 'Windows 11 简洁白（含旋转加载动画）'},
              {'ref': '@builtin:classic', 'name': '经典黑白像素箭头'},
              {'ref': '@builtin:dark', 'name': '暗夜纯黑指针'},
              {'ref': '@builtin:neon', 'name': '霓虹青发光（动效演示）'},
            ],
            'importedThemes': [{'id': 't1', 'name': '测试导入主题', 'ref': '@remote:t1'}],
            'roles': List.generate(24, (i) => {'key': 'r$i', 'label': '箭头（默认指针）', 'touchRelated': false, 'desc': '跟随系统默认', 'file': null, 'hasHotspot': i == 0}),
          };
        case 'previewFrames':
          return <dynamic>[];
        case 'previewPng':
          return null;
        default:
          return null;
      }
    });
  });

  testWidgets('scroll dashboard and tabs on phone width', (tester) async {
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(p.PrismApp(
      theme: buildTheme(brightness: Brightness.light),
      localizationsDelegates: uiLocalizationsDelegates,
      builder: (context, child) => p.ViewScope(size: MediaQuery.sizeOf(context), isMobile: true, child: child!),
      home: const HomePage(),
    ));
    await tester.pump(const Duration(milliseconds: 200));
    for (var i = 0; i < 5; i++) {
      await tester.drag(find.byType(CustomScrollView).first, const Offset(0, -500));
      await tester.pump(const Duration(milliseconds: 100));
    }
    expect(tester.takeException(), isNull);
  });

  testWidgets('landscape tablet dashboard renders without overflow', (tester) async {
    tester.view.physicalSize = const Size(2560, 1600);
    tester.view.devicePixelRatio = 2.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(p.PrismApp(
      theme: buildTheme(brightness: Brightness.light),
      localizationsDelegates: uiLocalizationsDelegates,
      builder: (context, child) => p.ViewScope(size: MediaQuery.sizeOf(context), isMobile: false, child: child!),
      home: const HomePage(),
    ));
    await tester.pump(const Duration(milliseconds: 200));
    expect(tester.takeException(), isNull);
    expect(find.text('CursorPack'), findsOneWidget);
  });
}

// Landscape tablet layout must not overflow either.

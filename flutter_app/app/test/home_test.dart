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
            'rev': 1, 'ready': false, 'enabled': true, 'arrowAnimFallback': true,
            'touchIconsEnabled': false, 'themeRef': '@builtin:win11', 'themeName': 'Windows 11',
            'scale': 1.0, 'speed': 1.0,
            'builtins': [{'ref': '@builtin:win11', 'name': 'Windows 11'}],
            'importedThemes': [], 'roles': [
              {'key': 'arrow', 'label': '箭头', 'touchRelated': false, 'desc': '跟随系统默认', 'file': null, 'hasHotspot': false},
            ],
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

  testWidgets('home renders with empty backend state', (tester) async {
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
    expect(tester.takeException(), isNull);
    expect(find.text('CursorPack'), findsOneWidget);
    debugDumpApp();
  });
}

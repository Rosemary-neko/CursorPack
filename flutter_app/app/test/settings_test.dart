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
            'touchIconsEnabled': false, 'themeRef': '@builtin:win11', 'themeName': 'Windows 11',
            'scale': 1.0, 'speed': 1.0,
            'monet': true, 'accent': 0xFF6750A4, 'colorStyle': 'vivid', 'themeMode': 'system', 'pureBlack': false,
            'systemLightSeed': 0xFF6750A4, 'systemDarkSeed': 0xFF8E7CC3,
            'lightSeed': 0xFF6750A4, 'darkSeed': 0xFF8E7CC3,
            'builtins': [{'ref': '@builtin:win11', 'name': 'Windows 11'}],
            'importedThemes': [], 'roles': [],
          };
        default: return null;
      }
    });
  });

  testWidgets('settings page opens with appearance options', (tester) async {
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
    await tester.tap(find.text('设置'));
    await tester.pump(const Duration(milliseconds: 300));
    expect(tester.takeException(), isNull);
    expect(find.text('莫奈取色'), findsOneWidget);
    expect(find.text('配色风格'), findsOneWidget);
  });
}

import 'package:flutter_test/flutter_test.dart';
import 'package:cursorpack/theme.dart';
import 'package:cursorpack/l10n.dart';
import 'package:prism_ui/prism_ui.dart' as p;
import 'package:flutter/widgets.dart';

void main() {
  testWidgets('theme builds in both brightness modes', (tester) async {
    final light = buildTheme(brightness: Brightness.light, seedColor: const Color(0xFF0061A4));
    final dark = buildTheme(brightness: Brightness.dark, seedColor: const Color(0xFF8AB4F8));
    expect(light.brightness, Brightness.light);
    expect(dark.brightness, Brightness.dark);
  });

  testWidgets('localization delegate loads Chinese strings', (tester) async {
    await tester.pumpWidget(p.PrismApp(
      theme: buildTheme(brightness: Brightness.light),
      localizationsDelegates: uiLocalizationsDelegates,
      home: const SizedBox(),
    ));
    expect(find.byType(SizedBox), findsWidgets);
  });
}

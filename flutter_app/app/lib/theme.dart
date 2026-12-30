import 'package:flutter/widgets.dart';
import 'package:prism_ui/prism_ui.dart';

const _fallbackSeed = Color(0xFF6750A4);

/// Build the prism_ui theme the same way FlClash does: seed a Material color
/// scheme from the system dynamic color and apply FlClash's pure-black rule.
ThemeData buildTheme({
  required Brightness brightness,
  Color? seedColor,
  bool pureBlack = false,
  ColorStyle style = ColorStyle.vivid,
}) {
  final seed = seedColor ?? _fallbackSeed;
  final scheme = seededColorScheme(
    seedColor: seed,
    brightness: brightness,
    style: style,
  ).toPureBlack(pureBlack && brightness == Brightness.dark);
  return ThemeData(
    colorScheme: scheme,
    fontFamily: 'TsukushiARdGothic',
    fontFamilyFallback: const ['Noto Sans CJK SC', 'Roboto'],
  );
}

import 'dart:async';

import 'package:flutter/foundation.dart' show ValueListenable;
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:prism_ui/prism_ui.dart' as p;
import 'package:prism_ui/icons/icons.dart';

import 'app_glyphs.dart';
import 'bridge.dart';
import 'l10n.dart';
import 'squircle.dart';
import 'theme.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  CursorPackBridge.init();
  runApp(const CursorPackApp());
}

class CursorPackApp extends StatefulWidget {
  const CursorPackApp({super.key});
  @override
  State<CursorPackApp> createState() => _CursorPackAppState();
}

class _CursorPackAppState extends State<CursorPackApp> {
  Color? _lightSeed;
  Color? _darkSeed;
  Brightness _brightness = Brightness.light;
  bool _monet = true;
  int _accent = 0xFF6750A4;
  String _colorStyle = 'vivid';
  String _themeMode = 'system';
  bool _pureBlack = false;
  Color? _systemLightSeed;
  Color? _systemDarkSeed;
  StreamSubscription<Map<String, dynamic>>? _sub;

  @override
  void initState() {
    super.initState();
    _brightness = WidgetsBinding.instance.platformDispatcher.platformBrightness;
    WidgetsBinding.instance.platformDispatcher.onPlatformBrightnessChanged = () {
      if (!mounted) return;
      setState(() {
        _brightness = WidgetsBinding.instance.platformDispatcher.platformBrightness;
      });
    };
    SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
    SystemChrome.setSystemUIOverlayStyle(const SystemUiOverlayStyle(
      statusBarColor: Color(0x00000000),
      systemNavigationBarColor: Color(0x00000000),
      systemNavigationBarDividerColor: Color(0x00000000),
      systemNavigationBarContrastEnforced: false,
      systemStatusBarContrastEnforced: false,
    ));
    _loadSeeds();
    _sub = CursorPackBridge.stateStream.listen((s) {
      if (!mounted) return;
      _applyAppearance(s);
    });
  }

  Future<void> _loadSeeds() async {
    try {
      final s = await CursorPackBridge.getState();
      if (mounted) _applyAppearance(s);
    } catch (_) {}
  }

  void _applyAppearance(Map<String, dynamic> s) {
    setState(() {
      if (s['lightSeed'] is int) _lightSeed = Color(s['lightSeed'] as int);
      if (s['darkSeed'] is int) _darkSeed = Color(s['darkSeed'] as int);
      if (s['systemLightSeed'] is int) _systemLightSeed = Color(s['systemLightSeed'] as int);
      if (s['systemDarkSeed'] is int) _systemDarkSeed = Color(s['systemDarkSeed'] as int);
      if (s['monet'] is bool) _monet = s['monet'] as bool;
      if (s['accent'] is int) _accent = s['accent'] as int;
      if (s['colorStyle'] is String) _colorStyle = s['colorStyle'] as String;
      if (s['themeMode'] is String) _themeMode = s['themeMode'] as String;
      if (s['pureBlack'] is bool) _pureBlack = s['pureBlack'] as bool;
    });
  }

  @override
  void dispose() {
    _sub?.cancel();
    super.dispose();
  }

  p.ColorStyle _styleOf(String v) => switch (v) {
        'soft' => p.ColorStyle.soft,
        'tinted' => p.ColorStyle.tinted,
        'monochrome' => p.ColorStyle.monochrome,
        _ => p.ColorStyle.vivid,
      };

  p.ThemeMode _modeOf() => switch (_themeMode) {
        'light' => p.ThemeMode.light,
        'dark' => p.ThemeMode.dark,
        _ => _brightness == Brightness.dark ? p.ThemeMode.dark : p.ThemeMode.light,
      };

  String _themeKey = '';
  p.ThemeData? _cachedLightTheme;
  p.ThemeData? _cachedDarkTheme;

  void _ensureThemes() {
    final style = _styleOf(_colorStyle);
    final Color lightSeed = _monet ? (_systemLightSeed ?? _lightSeed ?? const Color(0xFF6750A4)) : Color(_accent);
    final Color darkSeed = _monet ? (_systemDarkSeed ?? _darkSeed ?? const Color(0xFF8E7CC3)) : Color(_accent);
    final key = '${lightSeed.toARGB32()}|${darkSeed.toARGB32()}|${style.name}|$_pureBlack';
    if (key == _themeKey && _cachedLightTheme != null && _cachedDarkTheme != null) return;
    _themeKey = key;
    _cachedLightTheme = buildTheme(brightness: Brightness.light, seedColor: lightSeed, style: style);
    _cachedDarkTheme = buildTheme(brightness: Brightness.dark, seedColor: darkSeed, style: style, pureBlack: _pureBlack);
  }

  @override
  Widget build(BuildContext context) {
    _ensureThemes();
    final pageColor = _brightness == Brightness.dark ? const Color(0xFF141218) : const Color(0xFFFFFBF5);
    final app = p.PrismApp(
      title: 'CursorPack',
      debugShowCheckedModeBanner: false,
      theme: _cachedLightTheme,
      darkTheme: _cachedDarkTheme,
      themeMode: _modeOf(),
      localizationsDelegates: uiLocalizationsDelegates,
      supportedLocales: const [Locale('zh', 'CN'), Locale('en', 'US')],
      builder: (context, child) {
        final size = MediaQuery.sizeOf(context);
        final isDark = p.Theme.of(context).brightness == Brightness.dark;
        return AnnotatedRegion<SystemUiOverlayStyle>(
          value: SystemUiOverlayStyle(
            statusBarColor: const Color(0x00000000),
            systemNavigationBarColor: const Color(0x00000000),
            systemNavigationBarDividerColor: const Color(0x00000000),
            statusBarIconBrightness: isDark ? Brightness.light : Brightness.dark,
            systemNavigationBarIconBrightness: isDark ? Brightness.light : Brightness.dark,
            systemNavigationBarContrastEnforced: false,
            systemStatusBarContrastEnforced: false,
          ),
          child: p.ViewScope(size: size, isMobile: size.width < 600, child: child!),
        );
      },
      home: const HomePage(),
    );
    return ColoredBox(
      color: pageColor,
      child: TweenAnimationBuilder<double>(
        tween: Tween(begin: 0.0, end: 1.0),
        duration: const Duration(milliseconds: 320),
        curve: Curves.easeOut,
        builder: (ctx, t, child) => Opacity(opacity: t, child: child),
        child: app,
      ),
    );
  }
}

class HomePage extends StatefulWidget {
  const HomePage({super.key});
  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> with WidgetsBindingObserver {
  bool _ready = false;
  bool _enabled = true;
  bool _arrowAnimFallback = true;
  bool _touchIconsEnabled = false;
  String _themeRef = '@builtin:win11';
  String _themeName = '';
  double _scale = 1.0;
  double _speed = 1.0;
  List<Map<String, dynamic>> _builtins = [];
  List<Map<String, dynamic>> _imported = [];
  List<Map<String, dynamic>> _roles = [];
  int _rev = 0;
  int _tab = 0;
  bool _busy = false;
  bool _monet = true;
  int _accent = 0xFF6750A4;
  String _colorStyle = 'vivid';
  String _themeMode = 'system';
  bool _pureBlack = false;
  StreamSubscription<Map<String, dynamic>>? _sub;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _sub = CursorPackBridge.stateStream.listen((s) => _apply(s));
    _refresh();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _sub?.cancel();
    _previewTick.dispose();
    super.dispose();
  }

  final ValueNotifier<int> _previewTick = ValueNotifier<int>(0);

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _refresh();
      _previewTick.value++;
    }
  }

  Future<void> _refresh() async {
    try {
      final s = await CursorPackBridge.getState();
      if (mounted) _apply(s);
    } catch (_) {}
  }

  void _apply(Map<String, dynamic> s) {
    final rev = s['rev'];
    if (rev is int && rev < _rev) return;
    final wasReady = _ready;
    setState(() {
      if (rev is int) _rev = rev;
      _ready = s['ready'] == true;
      _enabled = s['enabled'] != false;
      _arrowAnimFallback = s['arrowAnimFallback'] != false;
      _touchIconsEnabled = s['touchIconsEnabled'] == true;
      _themeRef = (s['themeRef'] as String?) ?? '@builtin:win11';
      _themeName = (s['themeName'] as String?) ?? '';
      _scale = (s['scale'] as num?)?.toDouble() ?? 1.0;
      _speed = (s['speed'] as num?)?.toDouble() ?? 1.0;
      _builtins = ((s['builtins'] as List?) ?? []).map((e) => (e as Map).cast<String, dynamic>()).toList();
      _imported = ((s['importedThemes'] as List?) ?? []).map((e) => (e as Map).cast<String, dynamic>()).toList();
      _roles = ((s['roles'] as List?) ?? []).map((e) => (e as Map).cast<String, dynamic>()).toList();
      if (s['monet'] is bool) _monet = s['monet'] as bool;
      if (s['accent'] is int) _accent = s['accent'] as int;
      if (s['colorStyle'] is String) _colorStyle = s['colorStyle'] as String;
      if (s['themeMode'] is String) _themeMode = s['themeMode'] as String;
      if (s['pureBlack'] is bool) _pureBlack = s['pureBlack'] as bool;
    });
    if (!wasReady && _ready) _previewTick.value++;
  }

  Future<void> _save({double? scale, double? speed}) async {
    setState(() {
      if (scale != null) _scale = scale;
      if (speed != null) _speed = speed;
    });
    try {
      await CursorPackBridge.save(
        enabled: _enabled, themeRef: _themeRef, themeName: _themeName,
        scale: _scale, speed: _speed,
        arrowAnimFallback: _arrowAnimFallback, touchIconsEnabled: _touchIconsEnabled,
      );
    } catch (_) {}
  }

  Future<void> _saveAppearance() async {
    try {
      await CursorPackBridge.saveAppSettings(
        monet: _monet, accent: _accent, colorStyle: _colorStyle,
        themeMode: _themeMode, pureBlack: _pureBlack,
      );
      await _refresh();
    } catch (_) {}
  }

  Future<void> _run(Future<void> Function() action) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await action();
    } catch (e) {
      if (mounted) _toast('$e');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _toast(String msg) {
    final overlay = Overlay.maybeOf(context);
    if (overlay == null) return;
    final entry = OverlayEntry(
      builder: (ctx) => Positioned(
        left: 24, right: 24, bottom: 110,
        child: IgnorePointer(
          child: Center(
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
              decoration: BoxDecoration(
                color: const Color(0xCC000000),
                borderRadius: BorderRadius.circular(20),
              ),
              child: Text(msg, textAlign: TextAlign.center, style: const TextStyle(color: Color(0xFFFFFFFF), fontSize: 13)),
            ),
          ),
        ),
      ),
    );
    overlay.insert(entry);
    Future.delayed(const Duration(seconds: 2), () { try { entry.remove(); } catch (_) {} });
  }

  Future<bool> _confirm(String title, String body, {bool destructive = false}) async {
    final ok = await p.showFloatingDialog<bool>(
      context: context,
      child: Builder(builder: (ctx) => p.AlertDialog(
        title: title,
        actions: [
          p.TextButton(onPressed: () => Navigator.of(ctx).pop(false), child: const Text('取消')),
          p.TextButton(onPressed: () => Navigator.of(ctx).pop(true), child: const Text('执行')),
        ],
        child: Text(body),
      )),
    );
    return ok == true;
  }

  Future<void> _pickTheme() async {
    final all = <Map<String, dynamic>>[..._builtins, ..._imported];
    final picked = await p.showFloatingDialog<Map<String, dynamic>>(
      context: context,
      child: Builder(builder: (ctx) => p.AlertDialog(
        title: '选择主题',
        actions: [
          p.TextButton(onPressed: () => Navigator.of(ctx).pop(), child: const Text('关闭')),
        ],
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxHeight: 360),
          child: SingleChildScrollView(
            child: Column(mainAxisSize: MainAxisSize.min, children: [
              for (final t in all)
                Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: _card(
                    ctx,
                    selected: _themeRef == t['ref'],
                    onTap: () => Navigator.of(ctx).pop(t),
                    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
                    child: Row(children: [
                      Expanded(child: Text(t['name'] as String? ?? '', style: p.AppTextStyle.body.of(ctx))),
                      if (_themeRef == t['ref']) GlyphIcon(Glyphs.check, size: 20),
                    ]),
                  ),
                ),
            ]),
          ),
        ),
      )),
    );
    if (picked == null) return;
    await _run(() async {
      await CursorPackBridge.selectTheme(picked['ref'] as String, picked['name'] as String);
      await _refresh();
    });
  }

  Future<void> _showHotspot(Map<String, dynamic> role) async {
    final key = role['key'] as String;
    final ctrlX = TextEditingController();
    final ctrlY = TextEditingController();
    await p.showFloatingDialog<void>(
      context: context,
      child: Builder(builder: (ctx) => p.AlertDialog(
        title: '热点偏移 · ${role['label']}',
        hasFields: true,
        actions: [
          p.TextButton(
            onPressed: () async {
              Navigator.of(ctx).pop();
              await _run(() async {
                await CursorPackBridge.setHotspot(key);
                await _refresh();
              });
            },
            child: const Text('重置'),
          ),
          p.TextButton(
            onPressed: () async {
              final dx = double.tryParse(ctrlX.text.trim());
              final dy = double.tryParse(ctrlY.text.trim());
              if (dx == null || dy == null) return;
              Navigator.of(ctx).pop();
              await _run(() async {
                await CursorPackBridge.setHotspot(key, dx: dx / 100, dy: dy / 100);
                await _refresh();
              });
            },
            child: const Text('保存'),
          ),
        ],
        child: Column(mainAxisSize: MainAxisSize.min, spacing: 10, children: [
          Text('相对图标宽/高的百分比偏移', style: p.AppTextStyle.footnote.of(ctx)),
          p.TextField(
            controller: ctrlX,
            keyboardType: const TextInputType.numberWithOptions(decimal: true, signed: true),
            decoration: const p.InputDecoration(hintText: '水平偏移 %'),
          ),
          p.TextField(
            controller: ctrlY,
            keyboardType: const TextInputType.numberWithOptions(decimal: true, signed: true),
            decoration: const p.InputDecoration(hintText: '垂直偏移 %'),
          ),
        ]),
      )),
    );
  }

  @override
  Widget build(BuildContext context) {
    final cs = context.colorScheme;
    final bottomPad = p.NavigationDock.insetOf(context);
    final pages = [
      _buildDashboard(context, bottomPad),
      _buildThemes(context, bottomPad),
      _buildRoles(context, bottomPad),
      _buildSystem(context, bottomPad),
    ];
    return p.Surface(
      color: p.SurfaceLevel.page.colorOf(cs),
      child: Stack(children: [
        Positioned.fill(
          child: IndexedStack(index: _tab, children: [
            for (var i = 0; i < pages.length; i++)
              MediaQuery(
                data: MediaQuery.of(context).copyWith(
                  padding: MediaQuery.of(context).padding.copyWith(
                        bottom: MediaQuery.of(context).padding.bottom + (i == _tab ? p.NavigationDock.insetOf(context) : 0),
                      ),
                ),
                child: pages[i],
              ),
          ]),
        ),
        PositionedDirectional(
          start: 0, end: 0, bottom: 0,
          child: SafeArea(top: false, child: p.NavigationDock(
            destinations: const [
              p.NavigationDockDestination(glyph: AppGlyphs.dashboard, label: '状态'),
              p.NavigationDockDestination(glyph: AppGlyphs.sun, label: '主题'),
              p.NavigationDockDestination(glyph: AppGlyphs.proxies, label: '光标'),
              p.NavigationDockDestination(glyph: AppGlyphs.settings, label: '设置'),
            ],
            selectedIndex: _tab,
            onSelected: (i) {
              setState(() => _tab = i);
              if (i == 0) { _refresh(); _previewTick.value++; }
            },
          )),
        ),
      ]),
    );
  }

  // Roles that are intentionally excluded from the live preview strip:
  // no_drop / unavailable is the theme's hazard-striped "forbidden" cursor
  // and looks like a warning tape in the preview.
  static const _previewHidden = {'no_drop', 'unavailable'};

  List<String> get _previewKeys {
    final keys = _roles
        .map((r) => r['key'] as String? ?? '')
        .where((k) => k.isNotEmpty && !_previewHidden.contains(k))
        .toList();
    return keys.isNotEmpty ? keys : const ['arrow', 'hand', 'text', 'wait', 'crosshair'];
  }

  // ---------- 状态 ----------
  Widget _buildDashboard(BuildContext context, double bottomPad) {
    final wide = MediaQuery.sizeOf(context).width >= 840;
    if (wide) return _dashboardLandscape(context, bottomPad);
    return _dashboardPortrait(context, bottomPad);
  }

  Widget _dashboardPortrait(BuildContext context, double bottomPad) {
    return CustomScrollView(slivers: [
      SliverToBoxAdapter(child: _homeHeader(context)),
      SliverPadding(
        padding: EdgeInsets.fromLTRB(16, 0, 16, bottomPad + 24),
        sliver: SliverList.list(children: [
          _heroCard(context),
          const SizedBox(height: 14),
          _statTiles(context),
          const SizedBox(height: 14),
          _infoCard(context),
          const SizedBox(height: 14),
          _PreviewCard(keys: _previewKeys, refreshToken: _previewTick),
          const SizedBox(height: 14),
          _quickActionsCard(context),
        ]),
      ),
    ]);
  }

  Widget _dashboardLandscape(BuildContext context, double bottomPad) {
    return CustomScrollView(slivers: [
      SliverToBoxAdapter(child: _homeHeader(context)),
      SliverPadding(
        padding: EdgeInsets.fromLTRB(20, 0, 20, bottomPad + 24),
        sliver: SliverToBoxAdapter(
          child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Expanded(
              child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
                _heroCard(context),
                const SizedBox(height: 14),
                _statTiles(context),
                const SizedBox(height: 14),
                _infoCard(context),
              ]),
            ),
            const SizedBox(width: 18),
            Expanded(
              child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
                _PreviewCard(keys: _previewKeys, refreshToken: _previewTick),
                const SizedBox(height: 14),
                _quickActionsCard(context),
              ]),
            ),
          ]),
        ),
      ),
    ]);
  }

  Widget _homeHeader(BuildContext context) {
    final cs = context.colorScheme;
    return SafeArea(
      bottom: false,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(20, 10, 20, 10),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Row(children: [
            Expanded(child: Text('CursorPack', style: p.AppTextStyle.largeTitle.of(context).copyWith(fontWeight: FontWeight.w700))),
            p.IconButton(
              onPressed: _busy ? null : _refresh,
              tooltip: '刷新',
              icon: GlyphIcon(AppGlyphs.refresh, color: cs.onSurfaceVariant), iconSize: 28,
            ),
            p.IconButton(
              onPressed: _busy ? null : () => _run(() async => CursorPackBridge.rootAction('reboot')),
              tooltip: '重启手机',
              icon: GlyphIcon(AppGlyphs.power, color: cs.onSurfaceVariant), iconSize: 28,
            ),
          ]),
          Text('鼠标指针主题', style: p.AppTextStyle.footnote.of(context).copyWith(color: cs.onSurfaceVariant)),
        ]),
      ),
    );
  }

  Widget _heroCard(BuildContext context) {
    final cs = context.colorScheme;
    final ok = _ready && _enabled;
    final base = ok ? cs.primary : cs.error;
    final on = ok ? cs.onPrimary : cs.onError;
    final title = !_ready ? '未连接' : (!_enabled ? '已停用' : '工作中');
    final sub = _ready
        ? '版本 3.0.12 · system_server ${_enabled ? '实时生效' : '已暂停'}'
        : '请在 LSPosed 中启用模块并勾选「系统框架」';
    final heroGradient = LinearGradient(
      begin: Alignment.topLeft, end: Alignment.bottomRight,
      colors: [base, Color.lerp(base, cs.surface, 0.28)!],
    );
    return SizedBox(
      width: double.infinity,
      child: SquircleCard(
      radius: 32,
      color: base,
      gradient: heroGradient,
      padding: const EdgeInsets.all(22),
      child: Stack(clipBehavior: Clip.none, children: [
        Positioned(
          right: -40, top: -40,
          child: IgnorePointer(
            child: Container(
              width: 190, height: 190,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                border: Border.all(color: on.withValues(alpha: 0.10), width: 22),
              ),
              child: Center(
                child: Container(
                  width: 110, height: 110,
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    border: Border.all(color: on.withValues(alpha: 0.10), width: 18),
                  ),
                ),
              ),
            ),
          ),
        ),
        Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 5),
            decoration: BoxDecoration(
              color: on.withValues(alpha: 0.18),
              borderRadius: BorderRadius.circular(10),
            ),
            child: Text('LSPosed', style: p.AppTextStyle.footnote.of(context).copyWith(color: on, fontWeight: FontWeight.w600)),
          ),
          const SizedBox(height: 22),
          Text(title, style: p.AppTextStyle.largeTitle.of(context).copyWith(color: on, fontSize: 40, fontWeight: FontWeight.w700)),
          const SizedBox(height: 4),
          Text(sub, style: p.AppTextStyle.footnote.of(context).copyWith(color: on.withValues(alpha: 0.86))),
          if (_ready) ...[
            const SizedBox(height: 16),
            Row(children: [
              Expanded(child: _heroButton(context, '打开 LSPosed', solid: true, onPressed: () => _run(() async => CursorPackBridge.openLsposed()))),
              const SizedBox(width: 10),
              Expanded(child: _heroButton(context, '请求系统框架', solid: false, onPressed: () => _run(() async => CursorPackBridge.requestScope()))),
            ]),
          ],
        ]),
      ]),
      ),
    );
  }

  Widget _heroButton(BuildContext context, String label, {required bool solid, required VoidCallback onPressed}) {
    final cs = context.colorScheme;
    final on = cs.onPrimary;
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: _busy ? null : onPressed,
      child: Container(
        height: 44,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: solid ? on : on.withValues(alpha: 0.14),
          borderRadius: BorderRadius.circular(22),
          border: solid ? null : Border.all(color: on.withValues(alpha: 0.35)),
        ),
        child: Text(label, maxLines: 1, overflow: TextOverflow.ellipsis,
            style: p.AppTextStyle.subheadline.of(context).copyWith(
              color: solid ? cs.primary : on, fontWeight: FontWeight.w600)),
      ),
    );
  }

  Widget _statTiles(BuildContext context) {
    final cs = context.colorScheme;
    final rolesCount = _roles.isNotEmpty ? _roles.length : 5;
    final themeCount = _builtins.length + _imported.length;
    Widget tile(String num, String label) => Expanded(
      child: SquircleCard(
        radius: 24,
        color: p.SurfaceLevel.card.colorOf(cs),
        padding: const EdgeInsets.fromLTRB(18, 14, 18, 14),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(num, style: p.AppTextStyle.display.of(context).copyWith(fontWeight: FontWeight.w700)),
          const SizedBox(height: 2),
          Text(label, style: p.AppTextStyle.footnote.of(context).copyWith(color: cs.onSurfaceVariant)),
        ]),
      ),
    );
    return Row(children: [tile('$rolesCount', '指针角色'), const SizedBox(width: 12), tile('$themeCount', '主题')]);
  }

  Widget _infoCard(BuildContext context) {
    final cs = context.colorScheme;
    final rows = <(String, String)>[
      ('当前主题', _themeName.isEmpty ? _themeRef : _themeName),
      ('大小倍率', '${_scale.toStringAsFixed(2)}×'),
      ('动画速度', '${_speed.toStringAsFixed(2)}×'),
      ('服务状态', _ready ? '已连接 · 实时生效' : '未连接'),
    ];
    return SizedBox(
      width: double.infinity,
      child: SquircleCard(
      radius: 24,
      color: p.SurfaceLevel.card.colorOf(cs),
      padding: const EdgeInsets.fromLTRB(18, 6, 18, 6),
      child: Column(children: [
        for (var i = 0; i < rows.length; i++) ...[
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 11),
            child: Row(children: [
              Text(rows[i].$1, style: p.AppTextStyle.footnote.of(context).copyWith(color: cs.onSurfaceVariant)),
              const Spacer(),
              Flexible(child: Text(rows[i].$2, textAlign: TextAlign.right, maxLines: 1, overflow: TextOverflow.ellipsis, style: p.AppTextStyle.footnote.of(context))),
            ]),
          ),
          if (i < rows.length - 1) Container(height: 1, color: cs.outlineVariant.withValues(alpha: 0.45)),
        ],
      ]),
      ),
    );
  }

  Widget _quickActionsCard(BuildContext context) {
    final cs = context.colorScheme;
    return _card(context, padding: EdgeInsets.zero,
      child: Column(children: [
        _row(context, icon: AppGlyphs.scopePiece, title: '启用指针主题替换', subtitle: _enabled ? '已开启' : '已关闭',
            trailing: p.Switch(value: _enabled, onChanged: (v) { setState(() => _enabled = v); _save(); })),
        _divider(context),
        _row(context, icon: AppGlyphs.themePack, title: '当前主题', subtitle: _themeName.isEmpty ? _themeRef : _themeName,
            onTap: _pickTheme, trailing: GlyphIcon(AppGlyphs.chevronForward, size: 18, color: cs.onSurfaceVariant)),
        _divider(context),
        _row(context, icon: AppGlyphs.sliders, title: '主题设置', subtitle: '比例 ${_scale.toStringAsFixed(2)}× · 速度 ${_speed.toStringAsFixed(2)}×',
            onTap: () => setState(() => _tab = 1), trailing: GlyphIcon(AppGlyphs.chevronForward, size: 18, color: cs.onSurfaceVariant)),
      ]),
    );
  }

  // ---------- 主题 ----------
  Widget _buildThemes(BuildContext context, double bottomPad) {
    final cs = context.colorScheme;
    return CustomScrollView(slivers: [
      SliverToBoxAdapter(child: _pageHeader(context, '主题', '内置预设与导入的主题包')),
      SliverPadding(
        padding: EdgeInsets.fromLTRB(16, 4, 16, bottomPad + 24),
        sliver: SliverList.list(children: [
          _card(context, padding: EdgeInsets.zero,
            child: Column(children: [
              _row(context, icon: AppGlyphs.scopePiece, title: '启用指针主题替换', subtitle: _enabled ? '已开启' : '已关闭',
                  trailing: p.Switch(value: _enabled, onChanged: (v) { setState(() => _enabled = v); _save(); })),
              _divider(context),
              _row(context, icon: AppGlyphs.playCircle, title: '箭头动画兜底', subtitle: '原生不播默认箭头动画，用软件切帧',
                  trailing: p.Switch(value: _arrowAnimFallback, onChanged: (v) { setState(() => _arrowAnimFallback = v); _save(); })),
              _divider(context),
              _row(context, icon: AppGlyphs.touchPoint, title: '触控圆点 / 悬停点', subtitle: '同时替换触控相关光标（默认关）',
                  trailing: p.Switch(value: _touchIconsEnabled, onChanged: (v) { setState(() => _touchIconsEnabled = v); _save(); })),
            ]),
          ),
          const SizedBox(height: 12),
          _sectionLabel(context, '主题选择'),
          const SizedBox(height: 8),
          _card(context, padding: EdgeInsets.zero,
            child: Column(children: [
              for (final t in _builtins)
                _themeRow(context, t['ref'] as String, t['name'] as String),
              for (final t in _imported) ...[
                _divider(context),
                _themeRow(context, t['ref'] as String, '导入 · ${t['name']}'),
              ],
            ]),
          ),
          const SizedBox(height: 12),
          _sectionLabel(context, '导入 / 导出'),
          const SizedBox(height: 8),
          _card(context, padding: EdgeInsets.zero,
            child: Column(children: [
              _row(context, icon: AppGlyphs.packagePlus, title: '导入主题包', subtitle: '支持 Windows 主题包与 CursorPack 原生包 (.zip)',
                  onTap: _busy ? null : () => _run(() async {
                    await CursorPackBridge.pickZip();
                    await _refresh();
                  }),
                  trailing: GlyphIcon(AppGlyphs.chevronForward, size: 18, color: cs.onSurfaceVariant)),
              _divider(context),
              _row(context, icon: AppGlyphs.shareBox, title: '导出当前搭配', subtitle: '导出为 Windows 主题包 (.zip)',
                  onTap: _busy ? null : () => _run(CursorPackBridge.exportZip),
                  trailing: GlyphIcon(AppGlyphs.chevronForward, size: 18, color: cs.onSurfaceVariant)),
              _divider(context),
              _row(context, icon: AppGlyphs.export, title: '导出原生主题包', subtitle: '导出为 CursorPack 原生格式 (.zip)',
                  onTap: _busy ? null : () => _run(CursorPackBridge.exportNativeZip),
                  trailing: GlyphIcon(AppGlyphs.chevronForward, size: 18, color: cs.onSurfaceVariant)),
            ]),
          ),
          const SizedBox(height: 12),
          _sectionLabel(context, '大小与速度'),
          const SizedBox(height: 8),
          _card(context, padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
            child: Column(children: [
              _sliderRow(context, '大小倍率', _scale, 0.3, 3.0, (v) => _save(scale: v)),
              _sliderRow(context, '动画速度', _speed, 0.2, 3.0, (v) => _save(speed: v)),
            ]),
          ),
        ]),
      ),
    ]);
  }

  Widget _themeRow(BuildContext context, String ref, String name) {
    final selected = _themeRef == ref;
    final cs = context.colorScheme;
    return _row(
      context,
      icon: selected ? AppGlyphs.checkCircle : AppGlyphs.radioEmpty,
      iconColor: selected ? cs.primary : cs.onSurfaceVariant,
      title: name,
      subtitle: selected ? '当前使用' : null,
      onTap: _busy ? null : () => _run(() async {
        await CursorPackBridge.selectTheme(ref, name.startsWith('导入 · ') ? name.substring(5) : name);
        await _refresh();
      }),
    );
  }

  Widget _sliderRow(BuildContext context, String title, double value, double min, double max, ValueChanged<double> onChanged) {
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Row(mainAxisAlignment: MainAxisAlignment.spaceBetween, children: [
        Text(title, style: p.AppTextStyle.body.of(context)),
        Text('${value.toStringAsFixed(2)}×', style: p.AppTextStyle.subheadline.of(context).copyWith(color: context.colorScheme.onSurfaceVariant)),
      ]),
      p.Slider(value: value.clamp(min, max), min: min, max: max, onChanged: onChanged),
    ]);
  }

  // ---------- 光标角色 ----------
  Widget _buildRoles(BuildContext context, double bottomPad) {
    return CustomScrollView(slivers: [
      SliverToBoxAdapter(child: _pageHeader(context, '光标角色', '支持 .cur / .ani / .png')),
      SliverPadding(
        padding: EdgeInsets.fromLTRB(16, 4, 16, bottomPad + 24),
        sliver: SliverList.list(children: [
          _card(context, padding: EdgeInsets.zero,
            child: Column(children: [
              for (var i = 0; i < _roles.length; i++) ...[
                if (i > 0) _divider(context),
                _roleRow(context, _roles[i]),
              ],
            ]),
          ),
        ]),
      ),
    ]);
  }

  Widget _roleRow(BuildContext context, Map<String, dynamic> role) {
    final cs = context.colorScheme;
    final key = role['key'] as String;
    final hasHotspot = role['hasHotspot'] == true;
    return Padding(
      padding: const EdgeInsets.fromLTRB(12, 8, 8, 8),
      child: Row(children: [
        _RoleThumb(roleKey: key, size: 40),
        const SizedBox(width: 12),
        Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(role['label'] as String? ?? key, style: p.AppTextStyle.subheadline.of(context, emphasized: true)),
          const SizedBox(height: 2),
          Text(role['desc'] as String? ?? '', maxLines: 1, overflow: TextOverflow.ellipsis,
              style: p.AppTextStyle.caption1.of(context).copyWith(color: cs.onSurfaceVariant)),
        ])),
        p.IconButton(
          onPressed: _busy ? null : () => _run(() async {
            await CursorPackBridge.pickSingle(key);
            await _refresh();
          }),
          tooltip: '换图标',
          icon: GlyphIcon(AppGlyphs.packagePlus, fill: 1, color: cs.onSurfaceVariant),
        ),
        p.IconButton(
          onPressed: _busy ? null : () => _showHotspot(role),
          tooltip: '热点',
          icon: GlyphIcon(AppGlyphs.touchPoint, fill: 1, color: hasHotspot ? cs.primary : cs.onSurfaceVariant),
        ),
        p.IconButton(
          onPressed: _busy ? null : () async {
            final ok = await _confirm('清除角色', '将「${role['label']}」恢复为跟随系统默认？');
            if (!ok) return;
            await _run(() async {
              await CursorPackBridge.clearRole(key);
              await _refresh();
            });
          },
          tooltip: '清除',
          icon: GlyphIcon(AppGlyphs.delete, fill: 1, color: cs.onSurfaceVariant),
        ),
      ]),
    );
  }

  // ---------- 系统 ----------
  Widget _buildSystem(BuildContext context, double bottomPad) {
    final cs = context.colorScheme;
    return CustomScrollView(slivers: [
      SliverToBoxAdapter(child: _pageHeader(context, '设置', '外观、作用域与 Root')),
      SliverPadding(
        padding: EdgeInsets.fromLTRB(16, 4, 16, bottomPad + 24),
        sliver: SliverList.list(children: [
          _sectionLabel(context, '外观'),
          const SizedBox(height: 8),
          _card(context, padding: const EdgeInsets.fromLTRB(0, 4, 0, 12),
            child: Column(children: [
              _row(context, icon: AppGlyphs.themePack, title: '莫奈取色',
                  subtitle: _monet ? '跟随系统动态色' : '使用下方强调色',
                  trailing: p.Switch(value: _monet, onChanged: (v) {
                    setState(() => _monet = v);
                    _saveAppearance();
                  })),
              _divider(context),
              _row(context, icon: AppGlyphs.display, title: '跟随系统深浅色',
                  subtitle: '当前：${_themeMode == 'system' ? '跟随系统' : _themeMode == 'light' ? '浅色' : '深色'}',
                  trailing: p.Switch(value: _themeMode == 'system', onChanged: (v) {
                    setState(() => _themeMode = v ? 'system' : (MediaQuery.platformBrightnessOf(context) == Brightness.dark ? 'light' : 'dark'));
                    _saveAppearance();
                  })),
              _divider(context),
              _row(context, icon: AppGlyphs.eyeOff, title: '纯黑深色',
                  subtitle: '仅深色模式生效',
                  trailing: p.Switch(value: _pureBlack, onChanged: (v) {
                    setState(() => _pureBlack = v);
                    _saveAppearance();
                  })),
              _divider(context),
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 10, 16, 0),
                child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                  Text('强调色', style: p.AppTextStyle.body.of(context)),
                  const SizedBox(height: 8),
                  Row(mainAxisAlignment: MainAxisAlignment.spaceBetween, children: [
                    for (final c in const [0xFF6750A4, 0xFF0061A4, 0xFF006E1C, 0xFFB3261E, 0xFF7D5260, 0xFF8C5000])
                      GestureDetector(
                        onTap: _monet ? null : () { setState(() => _accent = c); _saveAppearance(); },
                        child: Container(
                          width: 30, height: 30,
                          decoration: BoxDecoration(
                            color: Color(c),
                            shape: BoxShape.circle,
                            border: _accent == c ? Border.all(color: cs.onSurface, width: 2) : null,
                          ),
                        ),
                      ),
                  ]),
                  const SizedBox(height: 12),
                  Text('配色风格', style: p.AppTextStyle.body.of(context)),
                  const SizedBox(height: 8),
                  Wrap(spacing: 8, runSpacing: 8, children: [
                    for (final v in const ['vivid', 'tinted', 'soft', 'monochrome'])
                      p.Chip(label: v, selected: _colorStyle == v, onPressed: () { setState(() => _colorStyle = v); _saveAppearance(); }),
                  ]),
                ]),
              ),
            ]),
          ),
          const SizedBox(height: 12),
          _sectionLabel(context, 'LSPosed 作用域'),
          const SizedBox(height: 8),
          _card(context, padding: EdgeInsets.zero,
            child: Column(children: [
              _row(context, icon: AppGlyphs.scopePiece, title: '打开 LSPosed', subtitle: '在 LSPosed 管理器中查看模块设置',
                  onTap: _busy ? null : () => _run(() async => CursorPackBridge.openLsposed()),
                  trailing: GlyphIcon(AppGlyphs.chevronForward, size: 18, color: cs.onSurfaceVariant)),
              _divider(context),
              _row(context, icon: AppGlyphs.shieldCheck, title: '请求勾选系统框架', subtitle: '向 LSPosed 请求将「系统框架」加入作用域',
                  onTap: _busy ? null : () => _run(() async => CursorPackBridge.requestScope()),
                  trailing: GlyphIcon(AppGlyphs.chevronForward, size: 18, color: cs.onSurfaceVariant)),
            ]),
          ),
          const SizedBox(height: 12),
          _sectionLabel(context, 'Root 操作'),
          const SizedBox(height: 8),
          _card(context, padding: EdgeInsets.zero,
            child: Column(children: [
              _row(context, icon: AppGlyphs.shieldCheck, title: '检测 Root', subtitle: '执行 su -c id',
                  onTap: _busy ? null : () => _rootAction('id', '检测 Root')),
              _divider(context),
              _row(context, icon: AppGlyphs.refresh, title: '重启系统界面', subtitle: '杀死 com.android.systemui，系统界面会自动重启',
                  onTap: _busy ? null : () => _rootAction('systemui', '重启系统界面',
                      '将用 Root 杀死 com.android.systemui 进程，系统界面会自动重启。\n注意：鼠标指针由 system_server 绘制，重启系统界面不会改变指针，只用于界面刷新。')),
              _divider(context),
              _row(context, icon: AppGlyphs.sync, title: '软重启 system_server', subtitle: '杀死 system_server，黑屏几秒到十几秒后自动恢复',
                  onTap: _busy ? null : () => _rootAction('system_server', '软重启 system_server',
                      '将用 Root 杀死 system_server 进程，系统会自动软重启（黑屏几秒到十几秒）。\nLSPosed 会重新注入模块，鼠标指针主题随之生效。需要 Root 权限。')),
              _divider(context),
              _row(context, icon: AppGlyphs.power, title: '重启手机', subtitle: '完整重启设备，重启后 LSPosed 会注入 system_server',
                  onTap: _busy ? null : () => _rootAction('reboot', '重启手机',
                      '将用 Root 执行 reboot，完整重启手机。重启后 LSPosed 会注入 system_server，主题生效。')),
            ]),
          ),
        ]),
      ),
    ]);
  }

  Future<void> _rootAction(String kind, String title, [String? message, bool destructive = false]) async {
    if (kind != 'id') {
      final ok = await _confirm(title, message ?? '', destructive: destructive);
      if (!ok) return;
    }
    await _run(() async {
      final r = await CursorPackBridge.rootAction(kind);
      final code = r['code'];
      final out = (r['out'] as String?)?.trim() ?? '';
      if (mounted) _toast(code == 0 ? (out.isEmpty ? '执行成功' : out) : '执行返回 $code $out');
    });
  }

  // ---------- 通用 ----------
  Widget _pageHeader(BuildContext context, String title, String subtitle) {
    return SafeArea(
      bottom: false,
      child: Padding(
        padding: EdgeInsets.fromLTRB(MediaQuery.orientationOf(context) == Orientation.landscape ? 28 : 20, 8, MediaQuery.orientationOf(context) == Orientation.landscape ? 28 : 20, 12),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(title, style: p.AppTextStyle.largeTitle.of(context)),
          const SizedBox(height: 2),
          Text(subtitle, style: p.AppTextStyle.footnote.of(context).copyWith(color: context.colorScheme.onSurfaceVariant)),
        ]),
      ),
    );
  }

  Widget _sectionLabel(BuildContext context, String text) {
    return Padding(
      padding: const EdgeInsets.only(left: 4),
      child: Text(text.toUpperCase(), style: p.AppTextStyle.caption1.of(context, emphasized: true).copyWith(color: context.colorScheme.onSurfaceVariant)),
    );
  }

  Widget _row(
    BuildContext context, {
    required String title,
    String? subtitle,
    required Glyph icon,
    Color? iconColor,
    Widget? trailing,
    VoidCallback? onTap,
  }) {
    final cs = context.colorScheme;
    final content = Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
      child: Row(children: [
        SizedBox(width: 28, height: 28, child: GlyphIcon(icon, size: 26, fill: 1, color: iconColor ?? cs.onSurfaceVariant)),
        const SizedBox(width: 14),
        Expanded(child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(title, style: p.AppTextStyle.body.of(context)),
          if (subtitle != null && subtitle.isNotEmpty) ...[
            const SizedBox(height: 1),
            Text(subtitle, maxLines: 2, overflow: TextOverflow.ellipsis,
                style: p.AppTextStyle.footnote.of(context).copyWith(color: cs.onSurfaceVariant)),
          ],
        ])),
        if (trailing != null) ...[const SizedBox(width: 8), trailing],
      ]),
    );
    if (onTap == null) return content;
    return GestureDetector(behavior: HitTestBehavior.opaque, onTap: onTap, child: content);
  }

  Widget _card(BuildContext context, {required Widget child, EdgeInsetsGeometry padding = const EdgeInsets.all(16), VoidCallback? onTap, bool selected = false}) {
    final cs = context.colorScheme;
    return SquircleCard(
      radius: 24,
      color: selected ? cs.primary : p.SurfaceLevel.card.colorOf(cs),
      padding: padding,
      onTap: onTap,
      child: selected ? DefaultTextStyle.merge(style: TextStyle(color: cs.onPrimary), child: IconTheme.merge(data: IconThemeData(color: cs.onPrimary), child: child)) : child,
    );
  }

  Widget _divider(BuildContext context) {
    return Container(height: 1, margin: const EdgeInsets.only(left: 54), color: context.colorScheme.outlineVariant.withValues(alpha: 0.5));
  }
}

class _RoleThumb extends StatelessWidget {
  const _RoleThumb({required this.roleKey, required this.size});
  final String roleKey;
  final double size;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: size, height: size,
      child: FutureBuilder<Uint8List?>(
        future: CursorPackBridge.previewPng(roleKey, 64),
        builder: (context, snap) {
          final data = snap.data;
          if (data == null) {
            return Center(child: GlyphIcon(AppGlyphs.proxies, size: size * 0.5, color: context.colorScheme.onSurfaceVariant));
          }
          return Padding(
            padding: const EdgeInsets.all(4),
            child: Image.memory(data, fit: BoxFit.contain, filterQuality: FilterQuality.none),
          );
        },
      ),
    );
  }
}

class _PreviewCard extends StatefulWidget {
  const _PreviewCard({this.keys = const ['arrow', 'hand', 'text', 'wait', 'crosshair'], this.refreshToken});
  final List<String> keys;
  final ValueListenable<int>? refreshToken;
  @override
  State<_PreviewCard> createState() => _PreviewCardState();
}

class _PreviewCardState extends State<_PreviewCard> {
  List<String> get _keys => widget.keys.where((k) => k != 'no_drop' && k != 'unavailable').toList();
  final Map<String, List<Map<String, dynamic>>> _frames = {};
  int _tick = 0;
  Timer? _timer;
  bool _loading = true;
  bool _started = false;
  final ValueNotifier<int> _tickNotifier = ValueNotifier<int>(0);

  @override
  void initState() {
    super.initState();
    widget.refreshToken?.addListener(_onRefreshToken);
  }

  void _onRefreshToken() => _load();

  @override
  void didUpdateWidget(covariant _PreviewCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.refreshToken != widget.refreshToken) {
      oldWidget.refreshToken?.removeListener(_onRefreshToken);
      widget.refreshToken?.addListener(_onRefreshToken);
    }
    if (oldWidget.keys.join('|') != widget.keys.join('|')) _load();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_started) return;
    _started = true;
    _load();
    _timer = Timer.periodic(const Duration(milliseconds: 120), (_) {
      if (!mounted) return;
      if (_frames.values.any((f) => f.length > 1)) {
        _tick = (_tick + 1) & 0x3fffffff;
        _tickNotifier.value = _tick;
      }
    });
  }

  @override
  void dispose() {
    widget.refreshToken?.removeListener(_onRefreshToken);
    _retryTimer?.cancel();
    _timer?.cancel();
    _tickNotifier.dispose();
    super.dispose();
  }

  bool _loadingFrames = false;
  bool _reloadPending = false;
  Timer? _retryTimer;

  Future<void> _load({bool showLoading = false}) async {
    if (_loadingFrames) { _reloadPending = true; return; }
    _loadingFrames = true;
    if (showLoading && mounted && _frames.isEmpty) setState(() => _loading = true);
    final out = <String, List<Map<String, dynamic>>>{};
    try {
      final all = await CursorPackBridge.previewAll(64).timeout(const Duration(seconds: 5));
      for (final item in all) {
        final k = item['key'] as String?;
        final raw = item['frames'];
        if (k == null || raw is! List) continue;
        final list = raw.map((e) => (e as Map).cast<String, dynamic>()).toList();
        if (list.isNotEmpty) out[k] = list;
      }
    } catch (_) {}
    if (out.isEmpty) {
      // Fallback: fetch every role in parallel so a slow role never blocks the rest.
      final futures = <Future<void>>[];
      for (final k in _keys) {
        futures.add(() async {
          try {
            final f = await CursorPackBridge.previewFrames(k, 64).timeout(const Duration(seconds: 3));
            if (f.isNotEmpty) out[k] = f;
          } catch (_) {}
        }());
      }
      await Future.wait(futures);
    }
    _loadingFrames = false;
    if (!mounted) return;
    setState(() {
      _frames..clear()..addAll(out);
      _loading = false;
    });
    if (_reloadPending) { _reloadPending = false; _load(); }
    // If some roles still have no frames, retry those once shortly after first paint.
    final missing = _keys.where((k) => !(_frames[k]?.isNotEmpty ?? false)).toList();
    if (missing.isNotEmpty && !_retrying) {
      _retrying = true;
      _retryTimer?.cancel();
      _retryTimer = Timer(const Duration(milliseconds: 600), () async {
        for (final k in missing) {
          if (!mounted) break;
          try {
            final f = await CursorPackBridge.previewFrames(k, 64);
            if (f.isNotEmpty && mounted) setState(() => _frames[k] = f);
          } catch (_) {}
        }
        _retrying = false;
      });
    }
  }

  bool _retrying = false;

  @override
  Widget build(BuildContext context) {
    final cs = context.colorScheme;
    return SquircleCard(
      radius: 24,
      color: p.SurfaceLevel.card.colorOf(cs),
      padding: const EdgeInsets.all(16),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Row(children: [
          Expanded(child: Text('实时预览', style: p.AppTextStyle.headline.of(context))),
          p.IconButton(onPressed: () => _load(showLoading: true),
              tooltip: '刷新预览', icon: const GlyphIcon(AppGlyphs.refresh)),
        ]),
        const SizedBox(height: 8),
        SquircleCard(
          radius: 20,
          color: cs.surfaceContainerHighest,
          child: LayoutBuilder(builder: (ctx, cons) {
            final avail = cons.maxWidth;
            // Single row, like the reference: fill every slot across the width.
            // If there are fewer roles than slots, cycle through the ones that
            // actually have a displayable cursor so the row stays full.
            final cellH = MediaQuery.orientationOf(context) == Orientation.landscape ? 96.0 : 116.0;
            final minCellW = 64.0;
            final slots = (avail / minCellW).floor().clamp(1, 12);
            final allKeys = _keys;
            final displayable = allKeys.where((k) => (_frames[k]?.isNotEmpty ?? false)).toList();
            // Fit at most `slots` cursors into one row and stretch them to fill
            // the width. Never exceed the available width: Flutter would paint
            // its yellow/black overflow stripe at the row's end.
            final pool = displayable.isNotEmpty ? displayable : allKeys;
            final shown = pool.take(slots).toList();
            final cellW = avail / shown.length.clamp(1, slots);
            return SizedBox(
              width: double.infinity,
              height: cellH + 26,
              child: _loading || _frames.isEmpty
                  ? Center(child: Text('正在加载预览…', style: p.AppTextStyle.footnote.of(context).copyWith(color: cs.onSurfaceVariant)))
                  : ValueListenableBuilder<int>(
                      valueListenable: _tickNotifier,
                      builder: (ctx, tick, _) => Row(
                        children: [
                          for (var i = 0; i < shown.length; i++)
                            Expanded(child: _previewCell(context, '${shown[i]}#$i', shown[i], cellW, cellH, tick)),
                        ],
                      ),
                    ),
            );
          }),
        ),
      ]),
    );
  }

  Widget _previewCell(BuildContext context, String cellId, String key, double cellW, double cellH, int tick) {
    final frames = _frames[key];
    if (frames == null || frames.isEmpty) return SizedBox(width: cellW, height: cellH);
    final f = frames[tick % frames.length];
    final frame = f['frame'] as Uint8List?;
    final rawW = (f['w'] as num?)?.toDouble() ?? 32;
    final rawH = (f['h'] as num?)?.toDouble() ?? 32;
    // Fit the rendered cursor inside the cell (mask), keeping aspect ratio so
    // large theme scales no longer spill over the card edge.
    final pad = 6.0;
    final fit = [
      1.0,
      (cellW - pad * 2) / rawW,
      (cellH - pad * 2) / rawH,
    ].reduce((a, b) => a < b ? a : b).clamp(0.15, 1.0);
    final w = rawW * fit;
    final h = rawH * fit;
    final left = (cellW - w) / 2;
    final top = (cellH - h) / 2;
    return SizedBox(
      key: ValueKey(cellId),
      width: cellW,
      height: cellH,
      child: ClipRect(
        child: Stack(clipBehavior: Clip.hardEdge, children: [
          if (frame != null)
            Positioned(
              left: left, top: top,
              width: w, height: h,
              child: Image.memory(frame, width: w, height: h, fit: BoxFit.fill, filterQuality: FilterQuality.none, gaplessPlayback: true),
            ),
        ]),
      ),
    );
  }

}

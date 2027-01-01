import 'dart:async';
import 'package:flutter/services.dart';

class CursorRoleInfo {
  final String key;
  final String label;
  final bool touchRelated;
  final String desc;
  final String? file;
  CursorRoleInfo({required this.key, required this.label, required this.touchRelated, required this.desc, this.file});
}

class CursorPackState {
  bool ready = false;
  bool enabled = true;
  bool arrowAnimFallback = true;
  bool touchIconsEnabled = false;
  String themeRef = '@builtin:win11';
  String themeName = '';
  double scale = 1.0;
  double speed = 1.0;
  List<Map<String, dynamic>> builtins = [];
  List<Map<String, dynamic>> importedThemes = [];
  List<Map<String, dynamic>> roles = [];
}

class CursorPackBridge {
  static const _ch = MethodChannel('cursorpack/bridge');
  static Future<Map<String, dynamic>> _call(String method, [Map<String, dynamic>? args]) async {
    final r = await _ch.invokeMethod<Map<dynamic, dynamic>>(method, args);
    return (r ?? <dynamic, dynamic>{}).cast<String, dynamic>();
  }

  static final StreamController<Map<String, dynamic>> _stateCtrl = StreamController.broadcast();
  static Stream<Map<String, dynamic>> get stateStream => _stateCtrl.stream;

  static void init() {
    _ch.setMethodCallHandler((call) async {
      if (call.method == 'stateChanged') {
        final m = (call.arguments as Map?)?.cast<String, dynamic>();
        if (m != null) _stateCtrl.add(m);
      }
      return null;
    });
  }

  static Future<Map<String, dynamic>> getState() => _call('getState');
  static Future<Map<String, dynamic>> save({required bool enabled, required String themeRef, required String themeName, required double scale, required double speed, required bool arrowAnimFallback, required bool touchIconsEnabled}) =>
      _call('save', {
        'enabled': enabled, 'themeRef': themeRef, 'themeName': themeName,
        'scale': scale, 'speed': speed, 'arrowAnimFallback': arrowAnimFallback,
        'touchIconsEnabled': touchIconsEnabled,
      });
  static Future<void> selectTheme(String ref, String name) => _call('selectTheme', {'ref': ref, 'name': name});
  static Future<void> pickZip() => _call('pickZip');
  static Future<void> pickSingle(String roleKey) => _call('pickSingle', {'role': roleKey});
  static Future<void> clearRole(String roleKey) => _call('clearRole', {'role': roleKey});
  static Future<void> exportZip() => _call('exportZip');
  static Future<void> exportNativeZip() => _call('exportNativeZip');
  static Future<void> setHotspot(String roleKey, {double? dx, double? dy}) => _call('setHotspot', {'role': roleKey, 'dx': dx, 'dy': dy});
  static Future<void> openLsposed() => _call('openLsposed');
  static Future<void> saveAppSettings({required bool monet, required int accent, required String colorStyle, required String themeMode, required bool pureBlack}) => _call('saveAppSettings', {
        'monet': monet, 'accent': accent, 'colorStyle': colorStyle, 'themeMode': themeMode, 'pureBlack': pureBlack,
      });
  static Future<void> requestScope() => _call('requestScope');
  static Future<Map<String, dynamic>> rootAction(String kind) => _call('rootAction', {'kind': kind});
  static Future<Uint8List?> previewPng(String roleKey, int size) async {
    final r = await _ch.invokeMethod<Uint8List>('previewPng', {'role': roleKey, 'size': size});
    return r;
  }
  static Future<List<Map<String, dynamic>>> previewAll(int size, {List<String>? keys}) async {
    final r = await _ch.invokeMethod<List<dynamic>>('previewAll', {'size': size, 'keys': ?keys});
    return (r ?? []).map((e) => (e as Map).cast<String, dynamic>()).toList();
  }

  static Future<List<Map<String, dynamic>>> previewFrames(String roleKey, int size) async {
    final r = await _ch.invokeMethod<List<dynamic>>('previewFrames', {'role': roleKey, 'size': size});
    return (r ?? []).map((e) {
      final m = (e as Map).cast<String, dynamic>();
      final raw = m['frame'];
      if (raw is Uint8List) m['frame'] = raw;
      return m;
    }).toList();
  }
}

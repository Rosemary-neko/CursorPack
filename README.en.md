# CursorPack

[简体中文](README.md) · **English**

CursorPack is an LSPosed module that customizes Android system mouse pointers with Windows `.cur`/`.ani` themes or native CursorPack packs.

![CursorPack logo](release-assets/cursorpack-logo-512.png)

## Features

- Animated and static cursors, hotspots, live preview, size and speed tuning
- Windows cursor packs and native `cursorpack.json` packs
- Android 15–17, LSPosed 2.x, Zygisk, `system_server` scope

## Installation

1. Download the latest APK from [Releases](https://github.com/Rosemary-neko/CursorPack/releases).
2. Enable CursorPack in LSPosed and select **System Framework (`system_server`)**.
3. Reboot the phone or restart `system_server`.
4. Import a cursor pack in the app and adjust the theme.

## Demo

![Live switching demo](docs/cursorpack-live-switch.gif)

## Compatibility

Tested mainly on Android 15–17 with LSPosed 2.x / libxposed API 102 and Zygisk. Vendor-specific input changes may affect compatibility.

## Version 3.0 UI

Since 3.0 the app UI is built with Flutter and FlClash's `prism_ui` component library (source in `flutter_app/app`), while the original Java LSPosed module and `system_server` hooks are kept:

- Continuous-corner (squircle) cards and a floating navigation dock
- Settings page with Monet dynamic color, system light/dark, pure black, accent colors and color styles
- 1:1 live cursor preview with hotspot marker
- Launcher icon background and outline follow the system dynamic color

### Building from source

Requires Flutter 3.50.x (Dart 3.14) and the Android SDK / NDK. `flutter_app/app/plugins_prism_ui` is the `prism_ui` submodule:

```bash
git submodule update --init --recursive
cd flutter_app/app
flutter pub get
flutter build apk --debug --target-platform android-arm64
```

The APK is at `build/app/outputs/flutter-apk/app-debug.apk`. Debug builds use the original signing keystore (`tools/cursor.keystore`, password `android`). The current arm64 Linux build host cannot produce a matching Android AOT snapshot, so the published package is a debug build; on an x86_64 host `flutter build apk --release --target-platform android-arm64` produces the smaller release package.

## Contributing

Please include Android version, ROM, LSPosed version and reproduction steps in Issues or Pull Requests.

[Back to Chinese README](README.md)

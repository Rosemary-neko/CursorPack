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

## Contributing

Please include Android version, ROM, LSPosed version and reproduction steps in Issues or Pull Requests.

[Back to Chinese README](README.md)

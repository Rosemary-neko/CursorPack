# CursorPack 光标工坊

[English](README.en.md) · **简体中文**
<img align="right" src="release-assets/cursorpack-logo-512.png" width="240" alt="CursorPack logo">

一个 **Android 鼠标指针主题** LSPosed 模块：把 Windows 鼠标主题包（`.cur` / `.ani`）或 CursorPack 原生主题包应用到系统指针，支持动画、热点、大小与速度热切换。

CursorPack 适合在 Android 平板、桌面模式或连接鼠标的手机上使用，让系统鼠标指针拥有可导入、可预览、可实时调整的主题。项目完全开源，欢迎提交 Issue 和 Pull Request。

**English:** CursorPack is an LSPosed module that customizes Android system mouse pointers with Windows `.cur`/`.ani` themes or native CursorPack packs. It supports animated cursors, hotspots, live size/speed tuning, and real-time preview.

**Android 15–17 · LSPosed 2.x · system_server 作用域**

## 它是做什么的

- 把系统鼠标指针替换成你喜欢的主题，支持箭头、手型、文本、等待、十字、缩放等全部指针角色
- 支持 `.cur` 静态光标、`.ani` 多帧动画、`.png` 静态图、`.gif`（首帧）
- 支持热点（点击点）校准
- 支持实时预览、大小倍率、动画速度，拖动即生效

## 使用效果

下面是实际的主题切换效果（动图）：

![CursorPack 实时切换效果](docs/cursorpack-live-switch.gif)


## 工作原理

鼠标指针由 Android 的 `system_server` 里的 `InputManagerService`（native `PointerChoreographer` / `SpriteController`）绘制，不是 SystemUI 画的。

本模块通过 LSPosed 注入 `system_server`，Hook `PointerIcon` / `PointerIconCache` / `InputManagerService` 的加载路径，把系统指针替换成主题里的位图、热点和多帧动画数据。配置和主题文件通过 LSPosed 远程配置/文件通道从 App 传给 `system_server`，所以改主题、改大小/速度可以热切换，不需要重启。

## 准备工作

1. **Root**（KernelSU / Magisk / APatch 等，能运行 LSPosed 即可）
2. **LSPosed 2.x**（libxposed API 102）
3. **Zygisk**（Zygisk Next 等）
4. 在 LSPosed 中启用本模块，并在作用域里勾选 **「系统框架」（system）**
5. 首次启用后重启一次手机（或软重启 `system_server`）
6. 准备主题包：Windows 鼠标主题 `.zip`，或 CursorPack 原生主题 `.zip`

> 重启 SystemUI 不会改变鼠标指针；指针由 `system_server` 绘制，首次生效需要重启 `system_server` 或手机。

## 支持的主题包

### Windows 主题包

```
主题名/
  install.inf
  Normal.ani / Arrow.cur / ...
```

按 INF 中的角色映射（`[Wreg]` / `[Strings]`）；没有 INF 时按文件名识别。

### CursorPack 原生主题包

```
cursorpack.json
cursors/
  Arrow.ani
  Hand.cur
  Wait.gif
```

`cursorpack.json` 示例：

```json
{
  "format": "cursorpack",
  "version": 1,
  "name": "主题名",
  "roles": {
    "Arrow": "cursors/Arrow.ani",
    "Hand": "cursors/Hand.cur",
    "Wait": "cursors/Wait.gif"
  }
}
```

角色名使用 Windows INF 名称：`Arrow`、`Hand`、`IBeam`、`Wait`、`Crosshair`、`Help`、`No`、`SizeAll`、`SizeWE`、`SizeNS`、`SizeNESW`、`SizeNWSE`、`NWPen`、`Pin`、`Person`、`UpArrow` 等。

## 安装

1. 从本仓库的 **Releases** 页面下载最新 APK（不要把源码 ZIP 当作安装包）
2. 打开 LSPosed，启用「光标工坊 CursorPack」，勾选「系统框架」
3. 重启手机一次
4. 打开 App，导入主题包，调整大小/速度/热点即可实时生效

## 兼容性

- 主要在 **Android 15–17** 的 LSPosed 环境验证
- 需要 **LSPosed 2.x / libxposed API 102**，并启用 Zygisk
- 需要在 LSPosed 作用域中勾选 **系统框架（`system_server`）**
- 首次启用后需要重启手机，或软重启 `system_server`
- 厂商对输入系统/指针实现改动较大的 ROM 可能不兼容

如果指针没有变化，请先确认模块已启用、作用域包含系统框架，并重启 `system_server`；只重启 SystemUI 通常无效。

## 3.0 版界面

3.0 起 App 界面使用 Flutter + FlClash 的 `prism_ui` 组件库重建（源码在 `flutter_app/app`），并保留原来的 Java LSPosed 模块与 `system_server` Hook：

- 连续圆角（squircle）卡片、悬浮底栏
- 设置页：莫奈取色、跟随系统深浅色、纯黑深色、强调色与配色风格
- 1:1 实时指针预览与热点标记
- 图标背景与描边跟随系统动态色

### 从源码构建

需要 Flutter 3.50.x（Dart 3.14）与 Android SDK / NDK。`flutter_app/app/plugins_prism_ui` 是 `prism_ui` 子模块，首次克隆后先初始化：

```bash
git submodule update --init --recursive
cd flutter_app/app
flutter pub get
flutter build apk --debug --target-platform android-arm64
```

产物在 `build/app/outputs/flutter-apk/app-debug.apk`。debug 构建使用原签名 keystore（`tools/cursor.keystore`，口令 `android`）。当前环境无法在 arm64 Linux 上正确生成 Android AOT 快照，所以发布包使用 debug 构建；在 x86_64 构建机上可直接用 `flutter build apk --release --target-platform android-arm64` 得到更小的正式包。

## 反馈与参与

请在 [Issues](https://github.com/Rosemary-neko/CursorPack/issues) 中附上 Android 版本、ROM、LSPosed 版本和复现步骤。提交主题包或代码前，请确认内容可以公开发布。

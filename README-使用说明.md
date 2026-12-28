# 光标工坊 CursorPack 使用说明

一个替换 Android 鼠标指针样式的 LSPosed 模块，支持：
- Windows 鼠标主题包（`.zip` + `Install.inf` + `.cur`/`.ani`）
- CursorPack 原生主题包（`cursorpack.json` + `cursors/`）
- 多帧动画、静态 PNG、GIF 首帧、热点自定义
- 大小倍率、动画速度实时预览与热切换

## 安装
1. 从本仓库的 **Releases** 页面下载最新 APK 并安装；仓库源码目录中的构建文件不是安装包。
2. 打开 LSPosed 管理器，在模块列表找到「光标工坊 CursorPack」，打开启用开关。
3. 在作用域里勾选「系统框架」。
4. 重启手机一次（或软重启 system_server）。
5. 打开桌面上的「光标工坊 CursorPack」App，导入主题包即可。

## 主题包格式
### Windows 格式
```
主题名/
  install.inf
  Normal.ani / Arrow.cur / ...
```
按 INF 中的 `[Wreg]` / `[Strings]` 角色映射；没有 INF 时按文件名识别。

### CursorPack 原生格式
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

支持的图片格式：`.cur`、`.ani`、`.png`（静态）、`.gif`（取第一帧；Android PointerIcon 原生不支持 GIF 多帧播放）。

## 热切换
在 App 里切换内置主题、已导入主题、调整大小/速度，保存后立即生效，不需要重启手机或 system_server。

## 兼容性与排查
- 本模块主要面向 Android 15–17、LSPosed 2.x / libxposed API 102、启用 Zygisk 的环境。
- 作用域必须包含「系统框架」（`system_server`）。首次启用后请重启手机或软重启 `system_server`。
- 厂商对输入系统/指针实现改动较大的 ROM 可能不兼容；只重启 SystemUI 通常不会改变指针。
- 鼠标指针由 system_server 绘制，重启 SystemUI 不会改变指针。

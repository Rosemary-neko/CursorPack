# 澎湃指针工坊 — 第一版复查报告（发现的问题与修复情况）

> 复查方式：对照 AOSP Android 12/13/14/15/16/17 的 `PointerIcon`、`InputManagerService`、`PointerIconCache`、
> JNI `android_view_PointerIcon.cpp`、`MouseCursorController.cpp` 源码逐行核对；同时用真实第三方 Windows
> 光标包（GitHub 上的 `WUCEYWE/naiwa-cursors` 奶蛙光标包、`SamToki/Sam-Toki-Mouse-Cursors` 光标包）跑解析器测试。

## 一、参考的现成项目（按你要求「有人做就当事例」）

| 项目 | 做法 | 它的不足 | 我们的取舍 |
|---|---|---|---|
| **replaceCursor** (Young-Lord / moe.lyniko) | 用 `XResources.setSystemWideReplacement` 替换 `framework-res` 的 `pointer_arrow` 等图片资源 | 作者自己注明**热点改不了**；图片受 density 缩放不可控；**改一次必须重启手机**；动画靠替换 AnimationDrawable 资源，箭头不稳定 | 采用「替换入口的权限与清单思路」，但**不替换资源**，改在 `system_server` 里直接构建 `PointerIcon` 对象，**热点可精确到像素，配置热生效** |
| **R-Pointer** (hujiayucc) | Hook 所有 Activity 的 `View.onResolvePointerIcon` | 只在 App 窗口内有效、热点写死 `(0,0)`、对指针样式状态映射粗糙 | 不采用（App 层面 Hook 管不到锁屏/桌面外鼠标） |
| **pointer_replacer** / **TouchPointer** | 只换触控圆点 | 不是鼠标指针主题 | 触控圆点功能保留为**可选默认关闭**开关 |
| **MaxMiPad** | 解决小米平板 Magic Pointer 遮挡/冲突 | 非换肤工具 | 在文档里提示平板「妙享指针」叠加层可能需要配合关闭 |

## 二、复查发现并已修复的真实 Bug（共 11 处）

### 原生机制层（会直接导致动画失效或系统卡死）
1. **【严重】默认箭头 `TYPE_ARROW` 原生不播放多帧动画**
   - AOSP `MouseCursorController.cpp` 的 `updatePointerLocked()` 写死了：当 `resolvedPointerType == defaultPointerIconId`（即箭头）时，只调用 `pointerSprite->setIcon(pointerIcon)`，永远不进 `animationResources` / `doBitmapAnimationLocked()`。`loadAdditionalMouseResources` 也只收集 1001–1022 和悬停点，不含 1000。
   - **修复**：非默认角色（手型/等待/文本/十字/缩放等）直接填 `mBitmapFrames` + `mDurationPerFrame`，走原生多帧动画；箭头单独提供「软件切帧兜底」（可开关）。
2. **【严重】第一版箭头软动画每帧调用 `reloadPointerIcons()` 会把所有原生动画光标强制重置回第 0 帧**
   - 原生 `loadResourcesLocked()` 会 `mLocked.animationResources.clear()` 并在 `updatePointerLocked()` 里把非默认动画 `animationFrameIndex = 0`。结果：箭头每 90ms 重载一次，如果鼠标同时处于「等待旋转」或其他动画状态，原生动画就永远卡在首帧抖动！
   - **修复**：追踪 `IMS.setPointerIcon` 请求到的光标类型，**仅在当前光标确实是箭头（`TYPE_ARROW`/`TYPE_NOT_SPECIFIED`）时才推进箭头切帧**；非箭头状态下暂停软切帧，绝不打扰原生动画。
3. **【严重】切帧或重载时重复解码+缩放全部 22 个角色的 `.ani` 大图，造成 `system_server` GC 抖动**
   - **修复**：按 `(角色 + 尺寸 + 配置版本)` 缓存已构建的 `PointerIcon` 和已解码的像素数组。切帧只缩放当前箭头的一帧；热重载只清 Java 静态图标缓存，不重复解析文件。
4. **`mDurationPerFrame = 0` 会导致 native 整数除零崩溃（system_server SIGABRT）**
   - 原生 `incr = (timestamp - lastFrameUpdatedTime) / durationPerFrame` 没有判 0。
   - **修复**：解析器与构建器双层 `Math.max(10, durationMs)` 钳制；`.ani` 的 jiffy 换算按 `jiffy * 1000 / 60` 四舍五入（1/60 秒）。
5. **非自定义类型跨 Binder 打包（`writeToParcel`）只写 `mType`，动画帧会丢**
   - **修复**：所有 Hook 都放在 `system_server` 内部（`getLoadedSystemIcon` / `getLoadedPointerIcon` / `PointerIconCache.getLoadedPointerIcon` / `getSystemIcon` / `PointerIcon.load` / `IMS.getPointerIcon`），`mType` 保持原系统值（不改造成 `TYPE_CUSTOM`），由 native 本地直接读字段，不经 Binder parcel。`mSystemIconResourceId` 置 0 使 Android 12–14 的 `load(Context)` 直接返回原对象不覆盖图片。

### 真实光标包测试发现的问题
6. **真实 `.inf` 里有注册表式 `HKCU` 行与 `%10%\Cursors\...` 变量路径**
   - 拿奶蛙光标包实测：它的 `右键安装.inf` 角色映射写在 `HKCU, "Control Panel\Cursors", Arrow, 0x00020000, "%10%\Cursors\NaiwaCursors\normal_select.cur"`，第一版只读 `[Scheme.Cur]`，14 个角色漏了一半。
   - **修复**：`InfParser` 新增解析 `HKCU` 光标注册表行；路径解析自动剥离 `%10%` / `%SystemRoot%` 等变量，并按路径后缀 + 文件名匹配压缩包内文件。**实测修复后 14 个 INF 角色 100% 匹配、0 警告。**
7. **`normal_select.cur` 被误判为「禁止」（`no_drop`）！**
   - 原因：文件名匹配先按子串遍历到 `"no"`，`normal` 开头正好是 `"no"`。同理 `unavailable` 和 `no` 优先级混乱。
   - **修复**：先查完整文件名精确映射表（`normal_select`→arrow、`link_select`→hand、`text_select`→text、`busy`→wait、`precision_select`→crosshair 等），子串兜底禁止长度 `<4` 的短词。
8. **多分辨率 `.cur`（含 32/48/64/128/256 五档）选图策略不合理**
   - 第一版无脑选最大的 256×256，像素位图 256KB/帧，又必须缩回小尺寸，浪费内存。同时 `.cur` 的 `wPlanes`/`wBitCount` 字段实际是 `hotSpotX`/`hotSpotY`，已按 CUR 规范解析。
   - **修复**：优先选最接近 64px 的档位（过滤 16px 模糊小图），热点按选中档位的像素坐标原样读取再按比例缩放。
9. **INF 里同时出现 `Wait` 和 `AppStarting` 时，`AppStarting` 覆盖 `Wait` 导致等待光标语义错乱**
   - 原生语义里 `Wait` 才是「完全忙碌旋转圈」， `AppStarting` 是「后台忙碌（箭头带小圈）」。实测很多包把 `AppStarting` 写成箭头带圈。
   - **修复**：`Wait` 只映射 `wait` 角色，不互相抢槽位；文件名中 `working_in_background` 只在 `wait` 未指定时才回退。

### 配置、热加载与生命周期
10. **【严重】2 秒配置热轮询根本没启动（线程重复创建提前 return）**
    - 第一版 `handleLoadPackage` 末尾直接 new 了 `sWorkerThread`，导致 IMS 构造回调里的 `startWorker()` 判断 `!= null` 直接返回，轮询 Runnable 从未被 post——改配置只能重启。
    - **修复**：统一走 `startWorker()`（幂等创建线程 + `sPollStarted` 保证轮询只注册一次），配置变更 2 秒内自动热生效并调用 native reload。
11. **`clearSystemStaticCaches` 遍历并清空 `PointerIcon` 所有 `SparseArray` 静态字段太粗暴；先用打开 App 再启用模块会导致配置丢失**
    - **修复**：只精确清理 `SYSTEM_ICONS` / `gSystemIconsByDisplay` 和 `PointerIconCache.mLoadedPointerIconsByDisplayAndType`；配置同时双写到 LSPosed 重定向偏好目录（`xposedminversion=93` + `MODE_WORLD_READABLE` + 显式 `chmod 0644/0755`）与标准 `/data/data/.../shared_prefs` XML 备份，App 读取时自动迁移合并。

## 三、受 Android 原生机制限制、已如实保留的限制（没能硬改，也不建议硬改）

1. **箭头动画是「软件切帧」而非原生插帧管线**
   - 原生只为非默认类型做硬件精灵层换帧；箭头动画我们限制在 **≥100ms/帧（约 10fps）** 且**只在当前是箭头时切帧**。
   - 代价：箭头切帧的瞬时会触发一次轻量指针资源重载，如果你把箭头的 `.ani` 做成每秒 30 帧，在手机上也会平滑度打折且更耗电。建议箭头 `.ani` 用 8–12 帧、80–120ms/帧，或者只让「等待/忙」转起来（原生 30fps 都不卡）。
2. **部分 OEM/澎湃「妙享指针 / Magic Pointer」是 SystemUI 悬浮窗画的自定义指针**
   - 在部分小米平板上，系统开启「妙享指针」后鼠标指针由 SystemUI 层的 Magic Pointer 视图绘制而非底层硬件光标，此时 Hook `system_server` 只会在悬浮窗没接管或关闭妙享指针时生效。遇到平板指针没变，先在系统设置关掉「妙享指针」或配合 MaxMiPad 模块的「关闭 Magic Pointer」选项。
3. **HID 触摸屏下的「显示触摸操作」圆点不属于鼠标指针**
   - 已拆成独立的「触控圆点/触控板悬停」开关，默认关闭，避免换了鼠标主题后手指一点屏幕也跟着变图标。
4. **工作线程与 LSPosed 注入时机**
   - 首次在 LSPosed 勾选「Android 系统（系统框架）」并启用模块后，**必须重启手机一次**让 LSPosed 注入 `system_server`。这是 LSPosed 框架本身对 `system` 作用域的硬性要求（ScopeAdapter 源码也会弹「需要重启」提示）。
   - 完成这一次重启后，之后所有换主题、换图标、调大小、调热点、调速度，都 **2 秒内免重启生效**。

## 四、验证记录

- **纯 Java 解析器 JVM 单元测试**：自造含 UTF-16LE INF、12 帧 `.ani`、静态 `.cur` 的示例包 → 18 项断言全 PASS（尺寸、热点、帧数、时长换算、无 INF 文件名回退、INF 角色映射、主题名解析）。
- **真实开源包测试**：
  - `WUCEYWE/naiwa-cursors`（中文 INF 名 + HKCU 注册表路径 + 256px 多分辨率 CUR）：修复后 14/14 INF 角色匹配、0 警告，自动选 64px 档热点 `(4,4)` 准确。
  - `SamToki/Sam-Toki-Mouse-Cursors`（48×48 大图 15 帧 `.ani`）：解析出 15 帧、33ms/帧（原始 2 jiffy = 33.33ms 精确）、热点 `(6,6)`，逐帧检查非空白。
- **APK 构建与签名验证**：`aapt2 2.20` 编译链接、`d8` 生成 dex、解析 dex `class_defs` 确认 **0 个 Xposed 类被错误打进 APK**（共 60 个自有类），`zipalign` 校验通过，`apksigner` 签名与校验通过。

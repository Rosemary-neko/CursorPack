# libxposed service + module entry are resolved reflectively by LSPosed.
-keep class io.github.yg.cursorpack.hook.** { *; }
-keep class io.github.yg.cursorpack.model.** { *; }
-keep class io.github.libxposed.service.** { *; }
-keep class io.github.libxposed.api.** { *; }
-keep interface io.github.libxposed.service.** { *; }
-keep class io.github.yg.cursorpack.ui.CursorBridge { *; }
-keep class io.github.yg.cursorpack.MainActivity { *; }

package io.github.yg.cursorpack.model;
/** Pure Java holder (no Xposed superclass dependencies) safe to reference from MainActivity. */
public final class ModuleStatus {
    public static volatile boolean moduleLoadedInSelf = false;
    public static volatile int loadedApi = 0;
    private ModuleStatus() {}
}

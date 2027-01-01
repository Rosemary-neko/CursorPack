package io.github.yg.cursorpack.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Build;
import android.view.PointerIcon;
import android.util.Base64;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.flutter.plugin.common.BinaryMessenger;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import io.github.yg.cursorpack.model.BuiltInThemes;
import io.github.yg.cursorpack.model.CursorConfig;
import io.github.yg.cursorpack.model.CursorRoles;
import io.github.yg.cursorpack.parser.AniCurParser;
import io.github.yg.cursorpack.parser.CursorImage;
import io.github.yg.cursorpack.parser.ThemePackImporter;

/** Native backend adapter for the Flutter UI (same logic as the former Java activity). */
public final class CursorBridge {
    private final Context ctx;
    private final MethodChannel channel;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final RemoteStore store;
    private final java.util.concurrent.ExecutorService saveExecutor = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Map<String, CursorImage> previewImages = new HashMap<>();
    private final Map<String, byte[]> rawFiles = new HashMap<>();
    private final Map<String, List<Map<String, Object>>> frameCache = new HashMap<>();
    private String frameCacheKey = "";
    private int cachedSysLight = 0xFF6750A4, cachedSysDark = 0xFF8E7CC3;
    private volatile boolean seedCached = false;
    private boolean settingMonet = true;
    private int settingAccent = 0xFF6750A4;
    private String settingColorStyle = "vivid";
    private String settingThemeMode = "system";
    private boolean settingPureBlack = false;
    private volatile CursorConfig config;
    private volatile Activity activity;
    private volatile boolean started = false;
    private int stateRev = 0;
    private MethodChannel.Result pendingResult;
    private int pendingRequest = -1;
    private String pendingRole = null;

    private final XposedServiceHelper.OnServiceListener serviceListener =
            new XposedServiceHelper.OnServiceListener() {
                @Override public void onServiceBind(XposedService service) {
                    main.post(() -> {
                        store.setService(service);
                        config = store.loadConfig();
                        if (config.overrides.isEmpty() && config.themeRef.startsWith("@builtin:")) {
                            config.overrides.putAll(BuiltInThemes.defaultOverrides(config.themeRef));
                        }
                        emitState();
                    });
                }
                @Override public void onServiceDied(XposedService service) {
                    main.post(() -> {
                        store.setService(null);
                        emitState();
                    });
                }
            };

    public CursorBridge(Context ctx, BinaryMessenger messenger) {
        this.ctx = ctx;
        this.channel = new MethodChannel(messenger, "cursorpack/bridge");
        this.store = new RemoteStore(ctx.getFilesDir());
        this.config = store.loadConfig();
        if (config.overrides.isEmpty() && config.themeRef.startsWith("@builtin:")) {
            config.overrides.putAll(BuiltInThemes.defaultOverrides(config.themeRef));
        }
        loadAppSettings();
    }

    private java.util.Properties settingsFile() {
        java.util.Properties p = new java.util.Properties();
        File f = new File(ctx.getFilesDir(), "cursor_app_settings.properties");
        if (f.exists()) {
            try (InputStream in = new java.io.FileInputStream(f)) { p.load(in); } catch (Throwable ignored) {}
        }
        return p;
    }

    private void loadAppSettings() {
        java.util.Properties p = settingsFile();
        settingMonet = !"false".equals(p.getProperty("monet", "true"));
        try { settingAccent = Integer.parseInt(p.getProperty("accent", String.valueOf(settingAccent))); } catch (Throwable ignored) {}
        settingColorStyle = p.getProperty("colorStyle", "vivid");
        settingThemeMode = p.getProperty("themeMode", "system");
        settingPureBlack = "true".equals(p.getProperty("pureBlack", "false"));
    }

    private void saveAppSettings() {
        java.util.Properties p = new java.util.Properties();
        p.setProperty("monet", String.valueOf(settingMonet));
        p.setProperty("accent", String.valueOf(settingAccent));
        p.setProperty("colorStyle", settingColorStyle);
        p.setProperty("themeMode", settingThemeMode);
        p.setProperty("pureBlack", String.valueOf(settingPureBlack));
        try (FileOutputStream out = new FileOutputStream(new File(ctx.getFilesDir(), "cursor_app_settings.properties"))) {
            p.store(out, "CursorPack app settings");
        } catch (Throwable ignored) {}
    }

    private android.content.BroadcastReceiver themeReceiver;

    public void register() {
        channel.setMethodCallHandler(this::onCall);
        try {
            themeReceiver = new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { seedCached = false; emitState(); }
            };
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
            f.addAction(Intent.ACTION_WALLPAPER_CHANGED);
            ctx.registerReceiver(themeReceiver, f);
        } catch (Throwable ignored) {}
    }

    public void dispose() {
        channel.setMethodCallHandler(null);
        try { if (themeReceiver != null) ctx.unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    public void attachActivity(Activity a) { this.activity = a; }

    public void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != pendingRequest) return;
        final MethodChannel.Result res = pendingResult;
        pendingResult = null; pendingRequest = -1;
        if (res == null) return;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) { res.success(null); return; }
        final Uri uri = data.getData();
        final int req = requestCode;
        new Thread(() -> {
            try {
                if (req == 1001 || req == 1002) {
                    File tmp = new File(ctx.getCacheDir(), "pick_" + System.currentTimeMillis() + (req == 1001 ? ".zip" : ".cur"));
                    InputStream in = ctx.getContentResolver().openInputStream(uri);
                    FileOutputStream out = new FileOutputStream(tmp);
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.close(); in.close();
                    if (req == 1001) doImportZip(tmp); else doImportSingle(tmp, pendingRole);
                    tmp.delete();
                    main.post(() -> { emitState(); res.success(null); });
                } else {
                    File tmp = new File(ctx.getCacheDir(), "export_" + System.currentTimeMillis() + ".zip");
                    doExport(tmp.getAbsolutePath(), req == 1004);
                    OutputStream os = ctx.getContentResolver().openOutputStream(uri);
                    InputStream in = new java.io.FileInputStream(tmp);
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    os.close(); in.close(); tmp.delete();
                    main.post(() -> res.success(null));
                }
            } catch (Throwable e) { main.post(() -> res.error("io", String.valueOf(e.getMessage()), null)); }
        }, "cursor-io").start();
    }

    private void doImportZip(File file) throws Exception {
        InputStream in = new java.io.FileInputStream(file);
        File tmp = new File(ctx.getCacheDir(), "import_" + System.currentTimeMillis());
        ThemePackImporter.ImportResult r;
        try { r = ThemePackImporter.importZip(in, tmp); } finally { in.close(); }
        String themeId = "t" + System.currentTimeMillis();
        Map<String, String> uploaded = new LinkedHashMap<>();
        Map<String, CursorImage> decoded = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : r.roleToFileName.entrySet()) {
            File f = new File(tmp, e.getValue());
            byte[] bytes = readAll(f);
            String remoteName = store.uploadRoleFile(themeId, e.getKey(), bytes);
            uploaded.put(e.getKey(), remoteName);
            CursorImage ci = r.decoded.get(e.getKey());
            if (ci != null) decoded.put(e.getKey(), ci);
            rawFiles.put(e.getKey(), bytes);
        }
        RemoteStore.ThemeEntry te = new RemoteStore.ThemeEntry();
        te.id = themeId;
        te.name = (r.packName != null && !r.packName.isEmpty()) ? r.packName : "导入的主题";
        te.roleFiles.putAll(uploaded);
        store.saveImportedTheme(te);
        config.themeRef = "@remote:" + themeId;
        config.themeName = te.name;
        config.enabled = true;
        config.overrides.clear();
        config.overrides.putAll(uploaded);
        previewImages.clear();
        frameCache.clear(); frameCacheKey = "";
        previewImages.putAll(decoded);
        final CursorConfig snapshot = config.copy();
        store.saveConfig(snapshot, null);
        emitState();
        deleteDir(tmp);
    }

    private void doImportSingle(File file, String role) throws Exception {
        InputStream in = new java.io.FileInputStream(file);
        byte[] bytes = readAll(in); in.close();
        CursorImage img;
        if (bytes.length > 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') {
            Bitmap b = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            int[] px = new int[b.getWidth() * b.getHeight()];
            b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
            img = new CursorImage(b.getWidth(), b.getHeight(), b.getWidth()*0.1f, b.getHeight()*0.1f, 0, new int[][]{px});
        } else img = AniCurParser.parse(bytes);
        String remoteName = store.uploadRoleFile(role, bytes);
        if (config.themeRef.startsWith("@builtin:")) config.themeRef = "@custom:mix";
        config.overrides.put(role, remoteName);
        previewImages.put(role, img);
        rawFiles.put(role, bytes);
        final CursorConfig snapshot = config.copy();
        store.saveConfig(snapshot, null);
        emitState();
    }


    private void ensureStarted() {
        if (started) return;
        started = true;
        try {
            ctx.getContentResolver().call(Uri.parse("content://io.github.yg.cursorpack.XposedService"), "ping", null, null);
        } catch (Throwable ignored) {}
        try { XposedServiceHelper.registerListener(serviceListener); } catch (Throwable ignored) {}
    }

    private void emitState() {
        main.post(() -> {
            try { channel.invokeMethod("stateChanged", stateMap()); } catch (Throwable ignored) {}
        });
    }

    private synchronized Map<String, Object> stateMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("rev", ++stateRev);
        m.put("ready", store.isReady());
        int sysLight = cachedSysLight, sysDark = cachedSysDark;
        if (!seedCached) {
            try {
                sysLight = ctx.getColor(android.R.color.system_accent1_500);
                sysDark = ctx.getColor(android.R.color.system_accent1_200);
            } catch (Throwable ignored) {}
            try {
                if (Build.VERSION.SDK_INT >= 31 && sysLight == 0xFF6750A4) {
                    android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(ctx);
                    android.app.WallpaperColors wc = wm.getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM);
                    if (wc != null) {
                        int primary = wc.getPrimaryColor() != null ? wc.getPrimaryColor().toArgb() : 0;
                        int secondary = wc.getSecondaryColor() != null ? wc.getSecondaryColor().toArgb() : 0;
                        if (primary != 0) sysLight = primary;
                        if (secondary != 0) sysDark = secondary;
                    }
                }
            } catch (Throwable ignored) {}
            cachedSysLight = sysLight; cachedSysDark = sysDark; seedCached = true;
        }
        m.put("systemLightSeed", sysLight);
        m.put("systemDarkSeed", sysDark);
        m.put("monet", settingMonet);
        m.put("accent", settingAccent);
        m.put("colorStyle", settingColorStyle);
        m.put("themeMode", settingThemeMode);
        m.put("pureBlack", settingPureBlack);
        m.put("lightSeed", settingMonet ? sysLight : settingAccent);
        m.put("darkSeed", settingMonet ? sysDark : settingAccent);
        m.put("enabled", config.enabled);
        m.put("arrowAnimFallback", config.arrowAnimFallback);
        m.put("touchIconsEnabled", config.touchIconsEnabled);
        m.put("themeRef", config.themeRef);
        m.put("themeName", config.themeName);
        m.put("scale", (double) config.scale);
        m.put("speed", (double) config.speed);
        List<Map<String, Object>> builtins = new ArrayList<>();
        for (BuiltInThemes.Entry e : BuiltInThemes.BUILTINS) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("ref", e.ref); b.put("name", e.name);
            builtins.add(b);
        }
        m.put("builtins", builtins);
        List<Map<String, Object>> imported = new ArrayList<>();
        for (RemoteStore.ThemeEntry te : store.loadImportedThemes()) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("id", te.id); b.put("name", te.name);
            b.put("ref", "@remote:" + te.id);
            imported.add(b);
        }
        m.put("importedThemes", imported);
        List<Map<String, Object>> roles = new ArrayList<>();
        for (CursorRoles.Role r : CursorRoles.ROLES) {
            Map<String, Object> rm = new LinkedHashMap<>();
            rm.put("key", r.key); rm.put("label", r.label); rm.put("touchRelated", r.touchRelated);
            String ov = config.overrides.get(r.key);
            rm.put("file", ov);
            String desc;
            if (ov == null) desc = "跟随系统默认";
            else if ("@builtin".equals(ov)) desc = "内置主题 · " + config.themeName;
            else desc = "已覆盖（远端文件）: " + ov;
            rm.put("desc", desc);
            float[] hs = config.hotspotOffsets.get(r.key);
            rm.put("hasHotspot", hs != null);
            roles.add(rm);
        }
        m.put("roles", roles);
        return m;
    }

    private synchronized void onCall(MethodCall call, MethodChannel.Result result) {
        ensureStarted();
        try {
            switch (call.method) {
                case "getState": {
                    // Build the state off the UI thread: it touches files and
                    // the wallpaper service, which used to delay first frame.
                    final String method = call.method;
                    runAsync(result, () -> stateMap());
                    break;
                }
                case "save": {
                    Map<?, ?> a = call.arguments instanceof Map ? (Map<?, ?>) call.arguments : new HashMap<>();
                    if (a.get("enabled") instanceof Boolean) config.enabled = (Boolean) a.get("enabled");
                    if (a.get("arrowAnimFallback") instanceof Boolean) config.arrowAnimFallback = (Boolean) a.get("arrowAnimFallback");
                    if (a.get("touchIconsEnabled") instanceof Boolean) config.touchIconsEnabled = (Boolean) a.get("touchIconsEnabled");
                    if (a.get("themeRef") instanceof String) config.themeRef = (String) a.get("themeRef");
                    if (a.get("themeName") instanceof String) config.themeName = (String) a.get("themeName");
                    if (a.get("scale") instanceof Number) config.scale = ((Number) a.get("scale")).floatValue();
                    if (a.get("speed") instanceof Number) config.speed = ((Number) a.get("speed")).floatValue();
                    final CursorConfig snapshot = config.copy();
                    saveExecutor.execute(() -> {
                        try { store.saveConfig(snapshot, null); main.post(() -> result.success(null)); }
                        catch (Throwable e) { main.post(() -> result.error("save", e.getMessage(), null)); }
                    });
                    return;
                }
                case "selectTheme": {
                    Map<?, ?> a = (Map<?, ?>) call.arguments;
                    String ref = (String) a.get("ref");
                    String name = (String) a.get("name");
                    config.themeRef = ref;
                    config.themeName = name;
                    config.enabled = true;
                    config.overrides.clear();
                    if (ref.startsWith("@builtin:")) config.overrides.putAll(BuiltInThemes.defaultOverrides(ref));
                    else if (ref.startsWith("@remote:")) {
                        String id = ref.substring(8);
                        for (RemoteStore.ThemeEntry te : store.loadImportedThemes()) {
                            if (id.equals(te.id)) { config.overrides.putAll(te.roleFiles); break; }
                        }
                    }
                    previewImages.clear();
                    frameCache.clear(); frameCacheKey = "";
                    if (!store.isReady()) {
                        result.error("not_ready", "LSPosed 服务未连接", null);
                        break;
                    }
                    final CursorConfig snapshot = config.copy();
                    try {
                        store.saveConfig(snapshot, null);
                    } catch (Throwable e) {
                        result.error("save", String.valueOf(e.getMessage()), null);
                        break;
                    }
                    emitState();
                    result.success(null); break;
                }
                case "pickZip": {
                    if (activity == null) { result.error("no_activity", "no activity", null); break; }
                    pendingResult = result; pendingRequest = 1001;
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    activity.startActivityForResult(i, 1001);
                    break;
                }
                case "pickSingle": {
                    if (activity == null) { result.error("no_activity", "no activity", null); break; }
                    Map<?, ?> a = (Map<?, ?>) call.arguments;
                    pendingRole = a.get("role") instanceof String ? (String) a.get("role") : null;
                    pendingResult = result; pendingRequest = 1002;
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    activity.startActivityForResult(i, 1002);
                    break;
                }
                case "exportZip": {
                    if (activity == null) { result.error("no_activity", "no activity", null); break; }
                    pendingResult = result; pendingRequest = 1003;
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/zip");
                    i.putExtra(Intent.EXTRA_TITLE, "CursorPack.zip");
                    activity.startActivityForResult(i, 1003);
                    break;
                }
                case "exportNativeZip": {
                    if (activity == null) { result.error("no_activity", "no activity", null); break; }
                    pendingResult = result; pendingRequest = 1004;
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/zip");
                    i.putExtra(Intent.EXTRA_TITLE, "CursorPack-theme.zip");
                    activity.startActivityForResult(i, 1004);
                    break;
                }
                case "setHotspot": {
                    Map<?, ?> a = (Map<?, ?>) call.arguments;
                    String role = (String) a.get("role");
                    Object dx = a.get("dx"), dy = a.get("dy");
                    if (dx == null && dy == null) config.hotspotOffsets.remove(role);
                    else {
                        float ox = dx instanceof Number ? ((Number) dx).floatValue() : 0;
                        float oy = dy instanceof Number ? ((Number) dy).floatValue() : 0;
                        config.hotspotOffsets.put(role, new float[]{ox, oy});
                    }
                    saveSync(); emitState(); result.success(null); break;
                }
                case "openLsposed": {
                    Activity act = activity;
                    if (act == null) { result.success(null); break; }
                    boolean ok = false;
                    try {
                        Intent i = act.getPackageManager().getLaunchIntentForPackage("org.lsposed.manager");
                        if (i != null) { act.startActivity(i); ok = true; }
                    } catch (Throwable ignored) {}
                    if (!ok) try { act.startActivity(new Intent("org.lsposed.manager.OPEN_MANAGER")); } catch (Throwable ignored) {}
                    result.success(null); break;
                }
                case "requestScope": {
                    if (!store.isReady()) { result.success(null); break; }
                    List<String> list = new ArrayList<>(); list.add("system");
                    try { store.getService().requestScope(list, new XposedService.OnScopeEventListener() {
                        @Override public void onScopeRequestApproved(List<String> approved) {}
                        @Override public void onScopeRequestFailed(String reason) {}
                    }); } catch (Throwable ignored) {}
                    result.success(null); break;
                }
                case "rootAction": {
                    Map<?, ?> a = (Map<?, ?>) call.arguments;
                    String kind = (String) a.get("kind");
                    String cmd;
                    switch (kind == null ? "" : kind) {
                        case "id": cmd = "id"; break;
                        case "systemui": cmd = "kill -9 $(pidof com.android.systemui)"; break;
                        case "system_server": cmd = "kill -9 $(pidof system_server)"; break;
                        case "reboot": cmd = "reboot"; break;
                        default: cmd = "id";
                    }
                    runAsync(result, () -> {
                        Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        InputStream in = p.getInputStream();
                        byte[] buf = new byte[4096]; int n;
                        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                        InputStream er = p.getErrorStream();
                        while ((n = er.read(buf)) > 0) bos.write(buf, 0, n);
                        int code = p.waitFor();
                        Map<String, Object> r = new LinkedHashMap<>();
                        r.put("code", code);
                        r.put("out", new String(bos.toByteArray(), StandardCharsets.UTF_8));
                        return r;
                    });
                    break;
                }
                case "saveAppSettings": {
                    Map<?, ?> a = (Map<?, ?>) call.arguments;
                    if (a.get("monet") instanceof Boolean) settingMonet = (Boolean) a.get("monet");
                    if (a.get("accent") instanceof Number) settingAccent = ((Number) a.get("accent")).intValue();
                    if (a.get("colorStyle") instanceof String) settingColorStyle = (String) a.get("colorStyle");
                    if (a.get("themeMode") instanceof String) settingThemeMode = (String) a.get("themeMode");
                    if (a.get("pureBlack") instanceof Boolean) settingPureBlack = (Boolean) a.get("pureBlack");
                    saveAppSettings();
                    emitState();
                    result.success(null);
                    break;
                }
                case "previewFrames": {
                    Map<?, ?> a = (Map<?, ?>) call.arguments;
                    final String role = (String) a.get("role");
                    final int size = a.get("size") instanceof Number ? ((Number) a.get("size")).intValue() : 80;
                    runAsync(result, () -> renderRoleFrames(role, size));
                    break;
                }
                case "previewAll": {
                    Map<?, ?> a = (Map<?, ?>) call.arguments;
                    final int size = a.get("size") instanceof Number ? ((Number) a.get("size")).intValue() : 48;
                    final java.util.Set<String> wanted = new java.util.HashSet<>();
                    Object rawKeys = a.get("keys");
                    if (rawKeys instanceof List) {
                        for (Object o : (List<?>) rawKeys) if (o instanceof String) wanted.add((String) o);
                    }
                    runAsync(result, () -> {
                        final List<Map<String, Object>> all = new ArrayList<>();
                        for (CursorRoles.Role r : CursorRoles.ROLES) {
                            if (!wanted.isEmpty() && !wanted.contains(r.key)) continue;
                            List<Map<String, Object>> frames = renderRoleFrames(r.key, size);
                            if (frames.size() > 4) {
                                // Preview only needs a short loop; fewer frames keep the
                                // first paint and refresh fast on low-end devices.
                                List<Map<String, Object>> trimmed = new ArrayList<>(4);
                                for (int i = 0; i < 4; i++) trimmed.add(frames.get(i * frames.size() / 4));
                                frames = trimmed;
                            }
                            Map<String, Object> one = new LinkedHashMap<>();
                            one.put("key", r.key);
                            one.put("label", r.label);
                            one.put("frames", frames);
                            all.add(one);
                        }
                        return all;
                    });
                    break;
                }
                case "previewPng": {
                    Map<?, ?> a = (Map<?, ?>) call.arguments;
                    final String role = (String) a.get("role");
                    final int size = a.get("size") instanceof Number ? ((Number) a.get("size")).intValue() : 96;
                    runAsync(result, () -> renderRolePng(role, size));
                    break;
                }
                default: result.notImplemented();
            }
        } catch (Throwable t) {
            result.error("bridge", String.valueOf(t.getMessage()), null);
        }
    }

    private void saveSync() {
        try { store.saveConfig(config, null); } catch (Throwable ignored) {}
    }

    private interface Task { Object run() throws Exception; }
    private void runAsync(final MethodChannel.Result result, final Task task) {
        new Thread(() -> {
            try {
                final Object r = task.run();
                main.post(() -> result.success(r));
            } catch (Throwable e) {
                main.post(() -> result.error("bridge", String.valueOf(e.getMessage()), null));
            }
        }, "cursor-bridge").start();
    }

    private synchronized Bitmap roleBitmap(String role, int size) {
        String ov = config.overrides.get(role);
        if (ov == null || "@builtin".equals(ov)) {
            String ref = config.themeRef.startsWith("@builtin:") ? config.themeRef : "@builtin:win11";
            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(ref, role, size);
            return bb != null && bb.frames.length > 0 ? bb.frames[0] : null;
        }
        CursorImage img = previewImages.get(role);
        if (img == null) {
            try {
                byte[] b = rawFiles.get(role);
                if (b == null && store.isReady()) b = store.downloadRemoteFile(ov);
                if (b == null) return null;
                img = AniCurParser.parse(b);
                rawFiles.put(role, b);
                previewImages.put(role, img);
            } catch (Throwable e) { return null; }
        }
        int h = Math.max(1, Math.round(img.height * ((float) size / img.width)));
        int[] px = img.frames[0];
        Bitmap raw = Bitmap.createBitmap(px, img.width, img.height, Bitmap.Config.ARGB_8888);
        Bitmap scaled = Bitmap.createScaledBitmap(raw, size, h, false);
        raw.recycle();
        return scaled;
    }

    private String previewKey() {
        return config.version + "|" + config.speed + "|" + config.scale + "|" + config.themeRef + "|" + config.overrides.hashCode() + "|" + config.hotspotOffsets.hashCode();
    }

    private synchronized List<Map<String, Object>> renderRoleFrames(String role, int size) {
        final String pk = previewKey();
        if (!pk.equals(frameCacheKey)) { frameCache.clear(); frameCacheKey = pk; }
        String cacheName = role + "@" + size;
        List<Map<String, Object>> cached = frameCache.get(cacheName);
        if (cached != null) return cached;
        List<Map<String, Object>> out = new ArrayList<>();
        String ov = config.overrides.get(role);
        CursorImage ci = null;
        if (ov != null && !"@builtin".equals(ov)) {
            ci = previewImages.get(role);
            if (ci == null) {
                try {
                    byte[] b = rawFiles.get(role);
                    if (b == null && store.isReady()) b = store.downloadRemoteFile(ov);
                    if (b != null) {
                        ci = AniCurParser.parse(b);
                        rawFiles.put(role, b);
                        previewImages.put(role, ci);
                    }
                } catch (Throwable t) { ci = null; }
            }
            if (ci == null && store.isReady()) {
                try {
                    for (RemoteStore.ThemeEntry te : store.loadImportedThemes()) {
                        String fn = te.roleFiles.get(role);
                        if (fn == null || fn.isEmpty()) continue;
                        byte[] b = store.downloadRemoteFile(fn);
                        if (b == null) continue;
                        ci = AniCurParser.parse(b);
                        rawFiles.put(role, b);
                        previewImages.put(role, ci);
                        break;
                    }
                } catch (Throwable ignored) {}
            }
        }
        float hxRatio = 0.15f, hyRatio = 0.1f;
        int baseW = size;
        if (ci != null) {
            int w = ci.width, h = ci.height;
            int tw = baseW, th = Math.max(1, Math.round(h * ((float) tw / w)));
            hxRatio = (ci.hotSpotX / w) + hotspotDx(role);
            hyRatio = (ci.hotSpotY / h) + hotspotDy(role);
            int step = Math.max(1, ci.frameCount() / 16);
            for (int i = 0; i < ci.frameCount(); i += step) {
                Bitmap raw = Bitmap.createBitmap(ci.frames[i], w, h, Bitmap.Config.ARGB_8888);
                Bitmap scaled = Bitmap.createScaledBitmap(raw, tw, th, false);
                raw.recycle();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                scaled.compress(Bitmap.CompressFormat.PNG, 100, bos);
                Map<String, Object> fm = new LinkedHashMap<>();
                fm.put("frame", bos.toByteArray());
                fm.put("durationMs", Math.max(10, Math.round(ci.durationMs / Math.max(0.2f, config.speed))));
                fm.put("hotX", Math.max(0, Math.min(tw - 1, hxRatio * tw)));
                fm.put("hotY", Math.max(0, Math.min(th - 1, hyRatio * th)));
                fm.put("w", tw); fm.put("h", th);
                out.add(fm);
            }
        } else {
            Bitmap b = roleBitmap(role, size);
            if (b != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.PNG, 100, bos);
                Map<String, Object> fm = new LinkedHashMap<>();
                fm.put("frame", bos.toByteArray());
                fm.put("durationMs", 90);
                if ("@builtin".equals(ov) || ov == null) {
                    BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(config.themeRef.startsWith("@builtin:") ? config.themeRef : "@builtin:win11", role, size);
                    if (bb != null) {
                        fm.put("hotX", Math.max(0, Math.min(b.getWidth() - 1, (bb.hx / bb.w) * b.getWidth() + hotspotDx(role) * b.getWidth())));
                        fm.put("hotY", Math.max(0, Math.min(b.getHeight() - 1, (bb.hy / bb.h) * b.getHeight() + hotspotDy(role) * b.getHeight())));
                        if (bb.durationMs > 0) fm.put("durationMs", Math.max(10, Math.round(bb.durationMs / Math.max(0.2f, config.speed))));
                        if (bb.frames.length > 1) {
                            out.clear();
                            int step = Math.max(1, bb.frames.length / 16);
                            for (int i = 0; i < bb.frames.length; i += step) {
                                ByteArrayOutputStream fb = new ByteArrayOutputStream();
                                bb.frames[i].compress(Bitmap.CompressFormat.PNG, 100, fb);
                                Map<String, Object> ff = new LinkedHashMap<>(fm);
                                ff.put("frame", fb.toByteArray());
                                ff.put("w", bb.frames[i].getWidth()); ff.put("h", bb.frames[i].getHeight());
                                ff.put("hotX", bb.hx + hotspotDx(role) * bb.w);
                                ff.put("hotY", bb.hy + hotspotDy(role) * bb.h);
                                out.add(ff);
                            }
                        }
                    }
                } else {
                    fm.put("hotX", hxRatio * b.getWidth()); fm.put("hotY", hyRatio * b.getHeight());
                }
                fm.put("w", b.getWidth()); fm.put("h", b.getHeight());
                if (out.isEmpty()) out.add(fm);
            }
        }
        if (out.isEmpty()) return out;
        // clamp hotspot in all
        for (Map<String, Object> fm : out) {
            int w = ((Number) fm.get("w")).intValue(), h = ((Number) fm.get("h")).intValue();
            float hx = ((Number) fm.get("hotX")).floatValue(), hy = ((Number) fm.get("hotY")).floatValue();
            fm.put("hotX", Math.max(0, Math.min(w - 1, hx)));
            fm.put("hotY", Math.max(0, Math.min(h - 1, hy)));
        }
        frameCache.put(cacheName, out);
        return out;
    }

    private float hotspotDx(String role) {
        float[] off = config.hotspotOffsets.get(role);
        return off != null ? off[0] : 0f;
    }
    private float hotspotDy(String role) {
        float[] off = config.hotspotOffsets.get(role);
        return off != null ? off[1] : 0f;
    }

    private synchronized byte[] renderRolePng(String role, int size) {
        Bitmap b = roleBitmap(role, size);
        if (b == null) return null;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, bos);
        return bos.toByteArray();
    }

    private void doExport(String path, boolean nativeFormat) throws Exception {
        if (nativeFormat) {
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("format", "cursorpack");
            root.put("version", 1);
            root.put("name", config.themeName == null || config.themeName.isEmpty() ? "CursorPack Theme" : config.themeName);
            org.json.JSONObject roles = new org.json.JSONObject();
            ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(path));
            for (CursorRoles.Role r : CursorRoles.ROLES) {
                String fn = config.overrides.get(r.key);
                if (fn == null || "@builtin".equals(fn) || !fn.startsWith("r_")) continue;
                byte[] b;
                try { b = store.downloadRemoteFile(fn); } catch (Exception e) { continue; }
                String ext = fn.endsWith(".ani") ? ".ani" : fn.endsWith(".cur") ? ".cur"
                        : fn.endsWith(".png") ? ".png" : fn.endsWith(".gif") ? ".gif" : ".cur";
                String roleName = infNameForRole(r.key);
                String rpath = "cursors/" + roleName + ext;
                zos.putNextEntry(new ZipEntry(rpath));
                zos.write(b); zos.closeEntry();
                roles.put(roleName, rpath);
            }
            root.put("roles", roles);
            zos.putNextEntry(new ZipEntry("cursorpack.json"));
            zos.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.finish(); zos.close();
            return;
        }
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(path));
        String[][] pairs = {{"Arrow","arrow"},{"Hand","hand"},{"IBeam","text"},{"Wait","wait"},{"Crosshair","crosshair"},{"Help","help"},{"No","no_drop"},{"SizeAll","all_scroll"},{"SizeWE","horiz_resize"},{"SizeNS","vert_resize"},{"SizeNESW","diag_resize_1"},{"SizeNWSE","diag_resize_2"},{"Pin","context_menu"},{"NWPen","handwriting"},{"UpArrow","alias"},{"Person","context_menu"},{"Copy","copy"},{"Cell","cell"},{"VerticalText","vertical_text"},{"ZoomIn","zoom_in"},{"ZoomOut","zoom_out"},{"Grab","grab"},{"Grabbing","grabbing"}};
        StringBuilder inf = new StringBuilder("[Version]\r\nsignature=\"$CHICAGO$\"\r\n\r\n[DefaultInstall]\r\nCopyFiles = Scheme.Cur\r\n\r\n[Scheme.Cur]\r\n");
        for (String[] p : pairs) {
            String fn = config.overrides.get(p[1]);
            if (fn != null && fn.startsWith("r_")) {
                byte[] b = store.downloadRemoteFile(fn);
                String ext = fn.endsWith(".ani") ? ".ani" : ".cur";
                zos.putNextEntry(new ZipEntry("Pack/" + p[0] + ext));
                zos.write(b); zos.closeEntry();
                inf.append(p[0]).append(" = ").append(p[0]).append(ext).append("\r\n");
            }
        }
        zos.putNextEntry(new ZipEntry("Pack/Install.inf"));
        byte[] s = inf.toString().getBytes(StandardCharsets.UTF_16LE);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(0xFF); bos.write(0xFE); bos.write(s);
        zos.write(bos.toByteArray()); zos.closeEntry();
        zos.finish(); zos.close();
    }

    private static String infNameForRole(String key) {
        CursorRoles.Role r = CursorRoles.byKey(key);
        if (r != null && r.infNames.length > 0) return r.infNames[0];
        return key;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) != -1) bos.write(b, 0, n);
        return bos.toByteArray();
    }

    private static byte[] readAll(File f) throws Exception {
        InputStream in = new java.io.FileInputStream(f);
        try { return readAll(in); } finally { in.close(); }
    }

    private static void deleteDir(File f) {
        if (f.isDirectory()) {
            File[] c = f.listFiles();
            if (c != null) for (File k : c) deleteDir(k);
        }
        f.delete();
    }
}

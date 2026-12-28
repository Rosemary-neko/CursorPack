package io.github.yg.cursorpack.hook;

import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.ParcelFileDescriptor;
import android.view.PointerIcon;

import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import io.github.yg.cursorpack.model.BuiltInThemes;
import io.github.yg.cursorpack.model.CursorConfig;
import io.github.yg.cursorpack.model.CursorRoles;
import io.github.yg.cursorpack.parser.AniCurParser;
import io.github.yg.cursorpack.parser.CursorImage;

/**
 * Modern libxposed entry (API 101+, runs on LSPosed v2.2.x with API 102).
 * Loaded in system_server via META-INF/xposed/scope.list ("system").
 *
 * Config & cursor binary files are served by LSPosed daemon (root) over Binder:
 *  - Config: getRemotePreferences("cursor") — persisted in LSPosed database,
 *    pushed live to hooked processes with change listeners. Zero file-permission issues.
 *  - .cur/.ani files: listRemoteFiles() + openRemoteFile(name) — root daemon opens
 *    the FD and passes it over Binder, so system_server never needs filesystem perms.
 */
public class ModernHookEntry extends XposedModule {

    private static final String TAG = "MiCursorTheme";
    private static final int TYPE_CUSTOM = -1;
    private static final int TYPE_NULL = 0;

    private static ModernHookEntry sInstance;
    private SharedPreferences sPrefs;

    private static Field fBitmap, fHotX, fHotY, fFrames, fDuration, fDropShadow, fSysResId, fType;
    private static Constructor<?> sPiCtor;

    private static volatile ContextHolder sCtxHolder = new ContextHolder();
    private static volatile long sConfigVersion = 0;
    private static volatile CursorConfig sCachedConfig;
    private static volatile long sCachedConfigVersion = -1;

    // Cache of PointerIcon per (roleKey, ref, targetW, speed, version, type)
    private static final Map<String, PointerIcon> sIconCache = new HashMap<>();
    // Decoded CursorImage cache per (fileName, remoteFileLengthOrTs)
    private static final Map<String, CursorImage> sDecodedCache = new HashMap<>();
    // Remote file names currently listed in LSPosed remote files dir
    private static volatile Map<String, String> sRemoteRoleFiles = new HashMap<>(); // roleKey -> remote file name

    private static int sCurrentPointerType = CursorRoles.TYPE_ARROW;

    private static final class ContextHolder {
        android.content.Context context;
        Object ims;
    }

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        sInstance = this;
        io.github.yg.cursorpack.model.ModuleStatus.loadedApi = getApiVersion();
        if (param.isSystemServer()) {
            // system_server
        }
        // Self-detection when scope includes our own package (optional)
        try {
            String pkg = getModuleApplicationInfo() != null ? getModuleApplicationInfo().packageName : "";
            if (param.getProcessName() != null && param.getProcessName().startsWith("io.github.yg.cursorpack")) {
                io.github.yg.cursorpack.model.ModuleStatus.moduleLoadedInSelf = true;
            }
        } catch (Throwable ignored) {}
        log(android.util.Log.INFO, TAG, "onModuleLoaded proc=" + param.getProcessName()
                + " system=" + param.isSystemServer() + " api=" + io.github.yg.cursorpack.model.ModuleStatus.loadedApi
                + " fw=" + getFrameworkName() + " " + getFrameworkVersion());
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        ApplicationInfo ai = param.getApplicationInfo();
        if (ai != null && ai.packageName != null && ai.packageName.equals("io.github.yg.cursorpack")) {
            io.github.yg.cursorpack.model.ModuleStatus.moduleLoadedInSelf = true;
        }
        // If scope list has "system", LSPosed loads modules into system_server via onSystemServerStarting
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        log(android.util.Log.INFO, TAG, "onSystemServerStarting: installing cursor hooks");
        installSystemServerHooks(param.getClassLoader());
    }

    private void installSystemServerHooks(ClassLoader cl) {
        try {
            log(android.util.Log.INFO, TAG, "installSystemServerHooks start api=" + getApiVersion()
                    + " fw=" + getFrameworkName() + " " + getFrameworkVersion());
            sInstance = this;
            cachePointerReflection(PointerIcon.class);

            // Read config via RemotePreferences (backed by lspd database)
            try {
                sPrefs = getRemotePreferences("cursor");
                sConfigVersion = sPrefs.getLong("version", System.currentTimeMillis());
            } catch (Throwable t) {
                log(android.util.Log.ERROR, TAG, "getRemotePreferences failed: " + t);
            }

            // Refresh remote role file list
            refreshRemoteRoleFiles();

            // Listen for config changes pushed from lspd -> instant hot apply (<50ms)
            if (sPrefs != null) {
                try {
                    sPrefs.registerOnSharedPreferenceChangeListener(new SharedPreferences.OnSharedPreferenceChangeListener() {
                        @Override
                        public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                            // LSPosedRemotePreferences fires this once per changed key in one update.
                            // Acting on every key would call refreshRemoteRoleFiles() (Binder list)
                            // and schedule a reload N times for one save. Only react to 'version',
                            // which is written last in the same commit. Still keep a fallback for
                            // saves that somehow omitted version.
                            if (!"version".equals(key)) {
                                sCachedConfig = null;
                                sCachedConfigVersion = -1;
                                return;
                            }
                            try {
                                sCachedConfig = null;
                                sCachedConfigVersion = -1;
                                sConfigVersion = sharedPreferences.getLong("version", System.currentTimeMillis());
                                synchronized (sIconCache) { sIconCache.clear(); }
                                synchronized (sDecodedCache) { sDecodedCache.clear(); }
                                refreshRemoteRoleFiles();
                                scheduleReloadNativeIcons();
                                log(android.util.Log.INFO, TAG, "config updated via remote prefs version=" + sConfigVersion);
                            } catch (Throwable t) {
                                log(android.util.Log.ERROR, TAG, "remote pref change err", t);
                            }
                        }
                    });
                } catch (Throwable t) {
                    log(android.util.Log.ERROR, TAG, "registerOnSharedPreferenceChangeListener err", t);
                }
            }

            // Hook IMS constructors & methods
            final Class<?> imsClz = XposedHelpers_findClass(cl);
            if (imsClz != null) {
                // Hook IMS constructor via getDeclaredConstructors
                for (Constructor<?> c : imsClz.getDeclaredConstructors()) {
                    hookSafe(c, new XposedInterface.Hooker() {
                        @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                            Object res = chain.proceed();
                            sCtxHolder.ims = chain.getThisObject();
                            Object ctx = safeGetField(sCtxHolder.ims, "mContext");
                            if (ctx instanceof android.content.Context) sCtxHolder.context = (android.content.Context) ctx;
                            // Re-check config when IMS constructed (system boot complete phase)
                            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                                @Override public void run() {
                                    try { reloadNativeIcons(); } catch (Throwable ignored) {}
                                }
                            }, 2000);
                            return res;
                        }
                    });

                    // Also hook getContext() on IMS
                    Method mGetCtx = findMethodByName(imsClz, "getContext", 0);
                    if (mGetCtx != null) {
                        hookSafe(mGetCtx, new XposedInterface.Hooker() {
                            @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                                Object res = chain.proceed();
                                if (res instanceof android.content.Context) sCtxHolder.context = (android.content.Context) res;
                                return res;
                            }
                        });
                    }
                }

                for (Method m : imsClz.getDeclaredMethods()) {
                    String name = m.getName();
                    Class<?>[] pts = m.getParameterTypes();
                    if (name.equals("setPointerIcon") && pts.length >= 1 && pts[0] == PointerIcon.class) {
                        hookSafe(m, new XposedInterface.Hooker() {
                            @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                                Object arg0 = chain.getArg(0);
                                if (arg0 instanceof PointerIcon) {
                                    int t = getTypeOf((PointerIcon) arg0);
                                    sCurrentPointerType = t;
                                }
                                return chain.proceed();
                            }
                        });
                    } else if (name.equals("getLoadedPointerIcon") && pts.length == 2) {
                        hookSafe(m, new XposedInterface.Hooker() {
                            @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                                int t = (Integer) chain.getArg(1);
                                if (t == 1) {
                                    PointerIcon custom = buildForType(CursorRoles.TYPE_ARROW, sCtxHolder.context);
                                    if (custom != null) return custom;
                                } else if (t == -1) {
                                    return chain.proceed();
                                }
                                Object res = chain.proceed();
                                PointerIcon custom = buildForType(t, sCtxHolder.context);
                                return custom != null ? custom : res;
                            }
                        });
                    } else if (name.equals("getPointerIcon") && pts.length == 1) {
                        hookSafe(m, new XposedInterface.Hooker() {
                            @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                                Object res = chain.proceed();
                                PointerIcon custom = buildForType(CursorRoles.TYPE_ARROW, sCtxHolder.context);
                                return custom != null ? custom : res;
                            }
                        });
                    }
                }
            }

            // Android 15–17: PointerIcon.getLoadedSystemIcon(Context, int, boolean, float)
            Method mLoaded = findMethodByName(PointerIcon.class, "getLoadedSystemIcon", 4);
            if (mLoaded != null) {
                hookSafe(mLoaded, new XposedInterface.Hooker() {
                    @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        int t = (Integer) chain.getArg(1);
                        if (t == 1) {
                            PointerIcon custom = buildForType(CursorRoles.TYPE_ARROW,
                                    (android.content.Context) chain.getArg(0));
                            if (custom != null) return custom;
                        } else if (t == -1) {
                            return chain.proceed();
                        }
                        Object res = chain.proceed();
                        PointerIcon custom = buildForType(t, (android.content.Context) chain.getArg(0));
                        if (custom == null && (t >= 1014 && t <= 1017)) {
                            log(android.util.Log.WARN, TAG, "resize icon type " + t + " has no override, fallback to system icon");
                        }
                        return custom != null ? custom : res;
                    }
                });
            }

            // PointerIconCache (A15+) & IMS.getLoadedPointerIcon
            Class<?> picClz = findClassQuiet("com.android.server.input.PointerIconCache", cl);
            if (picClz != null) {
                Method mPic = findMethodByName(picClz, "getLoadedPointerIcon", 2);
                if (mPic != null) {
                    hookSafe(mPic, new XposedInterface.Hooker() {
                        @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                            int t = (Integer) chain.getArg(1);
                            if (t == 1) {
                                PointerIcon custom = buildForType(CursorRoles.TYPE_ARROW, sCtxHolder.context);
                                if (custom != null) return custom;
                            } else if (t == -1) {
                                return chain.proceed();
                            }
                            Object res = chain.proceed();
                            PointerIcon custom = buildForType(t, sCtxHolder.context);
                            return custom != null ? custom : res;
                        }
                    });
                }
            }

            // Android 12–14 paths (keep for compatibility if run on older ROMs)
            for (Method m : PointerIcon.class.getDeclaredMethods()) {
                if (m.getName().equals("getSystemIcon") && m.getParameterTypes().length == 2) {
                    hookSafe(m, new XposedInterface.Hooker() {
                        @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                            Object res = chain.proceed();
                            int t = (Integer) chain.getArg(1);
                            PointerIcon custom = buildForType(t, (android.content.Context) chain.getArg(0));
                            return custom != null ? custom : res;
                        }
                    });
                }
            }
            Method mLoadCtx = findMethodByName(PointerIcon.class, "load", 1);
            if (mLoadCtx != null) {
                hookSafe(mLoadCtx, new XposedInterface.Hooker() {
                    @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        Object res = chain.proceed();
                        PointerIcon self = (PointerIcon) chain.getThisObject();
                        int t = getTypeOf(self);
                        PointerIcon custom = buildForType(t, (android.content.Context) chain.getArg(0));
                        return custom != null ? custom : res;
                    }
                });
            }

            // Software arrow animation fallback (ticking only while current pointer is arrow)
            startArrowAnimationLoop();

        } catch (Throwable t) {
            log(android.util.Log.ERROR, TAG, "installSystemServerHooks failed", t);
        }
    }

    private void hookSafe(Executable origin, XposedInterface.Hooker hooker) {
        try {
            hook(origin).intercept(hooker);
        } catch (Throwable t) {
            log(android.util.Log.ERROR, TAG, "hook failed on " + origin + ": " + t);
        }
    }

    private static void refreshRemoteRoleFiles() {
        if (sInstance == null) return;
        try {
            String[] names = sInstance.listRemoteFiles();
            Map<String, String> map = new HashMap<>();
            if (names != null) {
                for (String n : names) {
                    if (!n.startsWith("r_") || !(n.endsWith(".cur") || n.endsWith(".ani"))) continue;
                    String stem = n.substring(2, n.length() - 4);
                    // Current theme configs reference exact file names (r_<themeId>_<role>.ext),
                    // so sRemoteRoleFiles only needs the legacy short-name fallback. Keep the
                    // full stem so old r_<role> configs still resolve.
                    map.put(stem, n);
                }
            }
            sRemoteRoleFiles = map;
        } catch (Throwable t) {
            sInstance.log(android.util.Log.ERROR, TAG, "listRemoteFiles err: " + t);
        }
    }

    private static SharedPreferences getPrefs() {
        if (sInstance == null) return null;
        if (sInstance.sPrefs == null) {
            try { sInstance.sPrefs = sInstance.getRemotePreferences("cursor"); } catch (Throwable ignored) {}
        }
        return sInstance.sPrefs;
    }

    private static CursorConfig defaultConfig() {
        CursorConfig cfg = new CursorConfig();
        cfg.themeRef = "@builtin:win11";
        cfg.themeName = "Windows 11 风格（内置）";
        cfg.enabled = true;
        cfg.overrides.putAll(BuiltInThemes.defaultOverrides(cfg.themeRef));
        return cfg;
    }

    private static CursorConfig readConfigFromPrefs() {
        SharedPreferences sp = getPrefs();
        if (sp == null) {
            CursorConfig c = sCachedConfig;
            return c != null ? c : defaultConfig();
        }
        try {
            long ver = sp.getLong("version", 0L);
            CursorConfig cached = sCachedConfig;
            if (cached != null && sCachedConfigVersion == ver) return cached;

            CursorConfig cfg = new CursorConfig();
            cfg.enabled = sp.getBoolean("enabled", true);
            cfg.themeRef = sp.getString("themeRef", "@builtin:win11");
            cfg.themeName = sp.getString("themeName", "Windows 11 风格（内置）");
            cfg.scale = sp.getFloat("scale", 1.0f);
            cfg.speed = sp.getFloat("speed", 1.0f);
            cfg.arrowAnimFallback = sp.getBoolean("arrowAnimFallback", true);
            cfg.touchIconsEnabled = sp.getBoolean("touchIconsEnabled", false);
            cfg.version = ver;
            for (CursorRoles.Role r : CursorRoles.ROLES) {
                String val = sp.getString("ov_" + r.key, null);
                if (val != null && !val.isEmpty()) cfg.overrides.put(r.key, val);
                String hs = sp.getString("hs_" + r.key, null);
                if (hs != null && hs.contains(",")) {
                    String[] p = hs.split(",");
                    try { cfg.hotspotOffsets.put(r.key, new float[]{Float.parseFloat(p[0]), Float.parseFloat(p[1])}); } catch (Exception ignored) {}
                }
            }
            // Built-in themes must always contain all built-in roles (including resize arrows).
            // Previously this only ran when overrides was empty, so an older partial config
            // left horiz_resize/vert_resize/diag_resize_* missing.
            if (cfg.themeRef != null && cfg.themeRef.startsWith("@builtin:")) {
                Map<String, String> defs = BuiltInThemes.defaultOverrides(cfg.themeRef);
                for (Map.Entry<String, String> e : defs.entrySet()) {
                    if (!cfg.overrides.containsKey(e.getKey())) {
                        cfg.overrides.put(e.getKey(), e.getValue());
                    }
                }
            }
            sCachedConfig = cfg;
            sCachedConfigVersion = ver;
            return cfg;
        } catch (Throwable t) {
            CursorConfig c = sCachedConfig;
            return c != null ? c : defaultConfig();
        }
    }

    private static CursorImage loadRemoteCursorImage(String roleKey, String fileName) {
        String ck = sConfigVersion + "|" + roleKey + "|" + fileName;
        synchronized (sDecodedCache) {
            CursorImage c = sDecodedCache.get(ck);
            if (c != null) return c;
        }
        if (sInstance == null) return null;
        ParcelFileDescriptor pfd = null;
        try {
            pfd = sInstance.openRemoteFile(fileName);
            if (pfd == null) return null;
            InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pfd);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            byte[] bytes = bos.toByteArray();
            in.close();
            pfd = null; // closed by AutoCloseInputStream
            CursorImage img;
            if (bytes.length > 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') {
                Bitmap b = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (b == null) return null;
                int[] px = new int[b.getWidth() * b.getHeight()];
                b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
                img = new CursorImage(b.getWidth(), b.getHeight(), b.getWidth() * 0.1f, b.getHeight() * 0.1f, 0, new int[][]{px});
            } else {
                img = AniCurParser.parse(bytes);
            }
            synchronized (sDecodedCache) { sDecodedCache.put(ck, img); }
            return img;
        } catch (Throwable t) {
            if (sInstance != null) sInstance.log(android.util.Log.ERROR, TAG, "openRemoteFile(" + fileName + ") err: " + t);
            try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
            return null;
        }
    }

    // ===================== Icon Building =====================

    private static int estimateBaseSize(android.content.Context ctx) {
        float density = 2.5f;
        try { if (ctx != null) density = ctx.getResources().getDisplayMetrics().density; } catch (Throwable ignored) {}
        return Math.max(28, Math.min(84, Math.round(density * 18f)));
    }

    private static PointerIcon buildForType(int type, android.content.Context context) {
        CursorConfig cfg = readConfigFromPrefs();
        if (!cfg.enabled || type == TYPE_CUSTOM || type == TYPE_NULL) return null;
        String key = CursorRoles.keyForType(type);
        if (key == null) return null;
        CursorRoles.Role role = CursorRoles.BY_KEY.get(key);
        if (role == null) return null;
        if (role.touchRelated && !cfg.touchIconsEnabled) return null;
        final String ref = cfg.overrides.get(key);
        if (ref == null || ref.isEmpty()) return null;
        final int effectiveType = (type == 1) ? CursorRoles.TYPE_ARROW : type;

        // Base canvas size for Windows cursor theme: target logical canvas = basePx * cfg.scale
        // Windows .cur is authored on a 32px grid (or larger); scaling whole canvas to basePx*scale
        // keeps hotspot ratio identical to Windows.
        int targetW = Math.max(12, Math.round(estimateBaseSize(context) * cfg.scale));
        String ck = key + "|" + ref + "|" + targetW + "|" + cfg.scale + "|" + cfg.speed + "|" + cfg.version + "|" + type;
        synchronized (sIconCache) {
            PointerIcon c = sIconCache.get(ck);
            if (c != null) return c;
        }

        try {
            PointerIcon built;
            if ("@builtin".equals(ref)) {
                String tref = cfg.themeRef.startsWith("@builtin:") ? cfg.themeRef : "@builtin:win11";
                BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(tref, key, targetW);
                if (bb == null) return null;
                float[] hs = hotspot(key, bb.hx, bb.hy, bb.w, bb.h, cfg);
                int dur = Math.max(10, Math.round(bb.durationMs / Math.max(0.2f, cfg.speed)));
                built = assemblePointerIcon(effectiveType, bb.frames, hs[0], hs[1], dur);
            } else {
                // Resolve filename: either explicit ref (e.g. "r_arrow.ani") or role-keyed remote file
                String remoteName = (ref.startsWith("r_") || ref.endsWith(".cur") || ref.endsWith(".ani"))
                        ? ref : sRemoteRoleFiles.get(key);
                if (remoteName == null) remoteName = sRemoteRoleFiles.get(key);
                if (remoteName == null) return null;
                CursorImage img = loadRemoteCursorImage(key, remoteName);
                if (img == null) return null;
                float ratio = targetW / (float) img.width;
                int targetH = Math.max(12, Math.round(img.height * ratio));
                Bitmap[] bms = new Bitmap[img.frameCount()];
                for (int i = 0; i < bms.length; i++) {
                    Bitmap raw = Bitmap.createBitmap(img.frames[i], img.width, img.height, Bitmap.Config.ARGB_8888);
                    if (raw.getWidth() != targetW || raw.getHeight() != targetH) {
                        // Pixel-art themes are authored at a small grid (e.g. 32px). Bilinear
                        // scaling blurs every pixel; nearest-neighbor preserves crisp blocks.
                        bms[i] = Bitmap.createScaledBitmap(raw, targetW, targetH, false);
                        raw.recycle();
                    } else bms[i] = raw;
                }
                float[] hs = hotspot(key, img.hotSpotX * ratio, img.hotSpotY * ratio, targetW, targetH, cfg);
                int dur = Math.max(10, Math.round(img.durationMs / Math.max(0.2f, cfg.speed)));
                built = assemblePointerIcon(effectiveType, bms, hs[0], hs[1], dur);
            }
            if (built != null) synchronized (sIconCache) { sIconCache.put(ck, built); }
            return built;
        } catch (Throwable t) {
            if (sInstance != null) sInstance.log(android.util.Log.ERROR, TAG, "buildForType err " + key, t);
            return null;
        }
    }

    private static float[] hotspot(String key, float hx, float hy, int w, int h, CursorConfig cfg) {
        float[] off = cfg.hotspotOffsets.get(key);
        float dx = off != null ? off[0] : 0f;
        float dy = off != null ? off[1] : 0f;
        return new float[]{
            Math.max(0f, Math.min(w - 1f, hx + dx * w)),
            Math.max(0f, Math.min(h - 1f, hy + dy * h))
        };
    }

    private static PointerIcon assemblePointerIcon(int type, Bitmap[] frames, float hx, float hy, int durMs) throws Exception {
        if (frames == null || frames.length == 0 || frames[0] == null) return null;
        float chx = Math.max(0f, Math.min(frames[0].getWidth() - 1f, hx));
        float chy = Math.max(0f, Math.min(frames[0].getHeight() - 1f, hy));
        PointerIcon icon;
        if (sPiCtor != null) {
            icon = (PointerIcon) sPiCtor.newInstance(type);
            fBitmap.set(icon, frames[0]);
            fHotX.setFloat(icon, chx);
            fHotY.setFloat(icon, chy);
        } else {
            icon = PointerIcon.create(frames[0], chx, chy);
            fType.setInt(icon, type);
        }
        if (fSysResId != null) fSysResId.setInt(icon, 0);
        if (frames.length > 1) {
            Bitmap[] rest = new Bitmap[frames.length - 1];
            System.arraycopy(frames, 1, rest, 0, rest.length);
            fFrames.set(icon, rest);
            fDuration.setInt(icon, Math.max(10, durMs));
        } else {
            fFrames.set(icon, null);
        }
        if (fDropShadow != null) fDropShadow.setBoolean(icon, false);
        return icon;
    }

    // ===================== Native Reload & Arrow Fallback =====================

    private static void clearPointerIconCacheReflectively() {
        // A15+ PointerIconCache holds loaded icons per display/type. Without clearing it,
        // hot theme switching keeps returning the old cached icon (and resize arrows can
        // stay stuck on the fallback arrow).
        try {
            Object ims = sCtxHolder.ims;
            if (ims == null) return;
            Object pic = safeGetField(ims, "mPointerIconCache");
            if (pic == null) return;
            Field fMap = pic.getClass().getDeclaredField("mLoadedPointerIconsByDisplayAndType");
            fMap.setAccessible(true);
            Object map = fMap.get(pic);
            if (map instanceof android.util.SparseArray) {
                synchronized (map) { ((android.util.SparseArray<?>) map).clear(); }
            }
        } catch (Throwable ignored) {}
    }

    private static final Runnable sReloadRunnable = new Runnable() {
        @Override public void run() {
            reloadNativeIcons();
        }
    };

    private static void scheduleReloadNativeIcons() {
        try {
            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.removeCallbacks(sReloadRunnable);
            h.postDelayed(sReloadRunnable, 100);
        } catch (Throwable t) {
            reloadNativeIcons();
        }
    }

    private static void reloadNativeIcons() {
        try {
            for (String n : new String[]{"SYSTEM_ICONS", "gSystemIconsByDisplay"}) {
                try {
                    Field f = PointerIcon.class.getDeclaredField(n);
                    f.setAccessible(true);
                    Object v = f.get(null);
                    if (v instanceof android.util.SparseArray) synchronized (v) { ((android.util.SparseArray<?>) v).clear(); }
                } catch (Throwable ignored) {}
            }
            clearPointerIconCacheReflectively();
            Object ims = sCtxHolder.ims;
            if (ims == null) return;
            Object nativeSvc = safeGetField(ims, "mNative");
            if (nativeSvc != null) {
                Method m = nativeSvc.getClass().getMethod("reloadPointerIcons");
                m.invoke(nativeSvc);
                return;
            }
            Method mr = ims.getClass().getDeclaredMethod("reloadPointerIcons");
            mr.setAccessible(true);
            mr.invoke(ims);
        } catch (Throwable t) {
            if (sInstance != null) sInstance.log(android.util.Log.ERROR, TAG, "reloadNativeIcons err", t);
        }
    }

    private static void startArrowAnimationLoop() {
        final android.os.HandlerThread th = new android.os.HandlerThread("MiCursorArrowAnim");
        th.start();
        final android.os.Handler handler = new android.os.Handler(th.getLooper());
        Runnable loop = new Runnable() {
            int idx = 0;
            long lastTick = 0;
            @Override public void run() {
                long period = 200;
                try {
                    CursorConfig cfg = readConfigFromPrefs();
                    if (cfg.enabled && cfg.arrowAnimFallback) {
                        String ref = cfg.overrides.get("arrow");
                        if (ref != null) {
                            CursorImage img = null;
                            if (!"@builtin".equals(ref)) {
                                String rname = (ref.startsWith("r_") || ref.endsWith(".cur") || ref.endsWith(".ani"))
                                        ? ref : sRemoteRoleFiles.get("arrow");
                                if (rname == null) rname = sRemoteRoleFiles.get("arrow");
                                if (rname != null) img = loadRemoteCursorImage("arrow", rname);
                            }
                            if (img != null && img.isAnimated()) {
                                period = Math.max(100, Math.min(600, Math.round(img.durationMs / Math.max(0.2f, cfg.speed))));
                                boolean isArrowNow = (sCurrentPointerType == CursorRoles.TYPE_ARROW || sCurrentPointerType == 1);
                                long now = android.os.SystemClock.uptimeMillis();
                                if (isArrowNow && now - lastTick >= period - 10) {
                                    lastTick = now;
                                    int i = (idx++) % img.frameCount();
                                    int targetW = Math.max(12, Math.round(estimateBaseSize(sCtxHolder.context) * cfg.scale));
                                    float ratio = targetW / (float) img.width;
                                    int targetH = Math.max(12, Math.round(img.height * ratio));
                                    Bitmap raw = Bitmap.createBitmap(img.frames[i], img.width, img.height, Bitmap.Config.ARGB_8888);
                                    Bitmap scaled = (raw.getWidth() != targetW || raw.getHeight() != targetH)
                                            ? Bitmap.createScaledBitmap(raw, targetW, targetH, false) : raw;
                                    float[] hs = hotspot("arrow", img.hotSpotX * ratio, img.hotSpotY * ratio, targetW, targetH, cfg);
                                    PointerIcon one = assemblePointerIcon(CursorRoles.TYPE_ARROW, new Bitmap[]{scaled}, hs[0], hs[1], 0);
                                    // Replace arrow in static cache so native reload reads this frame
                                    synchronized (sIconCache) {
                                        for (Map.Entry<String, PointerIcon> e : sIconCache.entrySet()) {
                                            if (e.getKey().startsWith("arrow|")) { e.setValue(one); break; }
                                        }
                                    }
                                    reloadNativeIcons();
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    if (sInstance != null) sInstance.log(android.util.Log.ERROR, TAG, "arrow loop err", t);
                }
                handler.postDelayed(this, period);
            }
        };
        handler.postDelayed(loop, 500);
    }

    // ===================== Helpers =====================

    private static void cachePointerReflection(Class<?> piClz) {
        try { fType = piClz.getDeclaredField("mType"); fType.setAccessible(true); } catch (Throwable ignored) {}
        try { fBitmap = piClz.getDeclaredField("mBitmap"); fBitmap.setAccessible(true); } catch (Throwable ignored) {}
        try { fHotX = piClz.getDeclaredField("mHotSpotX"); fHotX.setAccessible(true); } catch (Throwable ignored) {}
        try { fHotY = piClz.getDeclaredField("mHotSpotY"); fHotY.setAccessible(true); } catch (Throwable ignored) {}
        try { fFrames = piClz.getDeclaredField("mBitmapFrames"); fFrames.setAccessible(true); } catch (Throwable ignored) {}
        try { fDuration = piClz.getDeclaredField("mDurationPerFrame"); fDuration.setAccessible(true); } catch (Throwable ignored) {}
        try { fDropShadow = piClz.getDeclaredField("mDrawNativeDropShadow"); fDropShadow.setAccessible(true); } catch (Throwable ignored) {}
        try { fSysResId = piClz.getDeclaredField("mSystemIconResourceId"); fSysResId.setAccessible(true); } catch (Throwable ignored) {}
        try { sPiCtor = piClz.getDeclaredConstructor(int.class); sPiCtor.setAccessible(true); } catch (Throwable ignored) {}
    }

    private static int getTypeOf(PointerIcon pi) {
        try { if (fType != null) return fType.getInt(pi); } catch (Throwable ignored) {}
        try { Field f = PointerIcon.class.getDeclaredField("mType"); f.setAccessible(true); return f.getInt(pi); } catch (Throwable e) { return 0; }
    }

    private static Object safeGetField(Object obj, String name) {
        if (obj == null) return null;
        try { Field f = obj.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(obj); } catch (Throwable e) { return null; }
    }

    private static Method findMethodByName(Class<?> clz, String name, int argCount) {
        for (Method m : clz.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == argCount) return m;
        }
        return null;
    }

    private static Class<?> findClassQuiet(String name, ClassLoader cl) {
        try { return Class.forName(name, false, cl); } catch (Throwable t) { return null; }
    }

    private static Class<?> XposedHelpers_findClass(ClassLoader cl) {
        return findClassQuiet("com.android.server.input.InputManagerService", cl);
    }
}

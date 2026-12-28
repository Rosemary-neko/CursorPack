package io.github.yg.cursorpack.hook;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.PointerIcon;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import io.github.yg.cursorpack.model.BuiltInThemes;
import io.github.yg.cursorpack.model.CursorConfig;
import io.github.yg.cursorpack.model.CursorRoles;
import io.github.yg.cursorpack.parser.AniCurParser;
import io.github.yg.cursorpack.parser.CursorImage;

/**
 * v1.1 Hook entry — hardened after first-version self-review against AOSP sources
 * and real-world cursor packs (naiwa-cursors, Sam-Toki Mouse Cursors).
 */
public class HookEntry implements IXposedHookLoadPackage {
    public static volatile boolean moduleLoadedInSelf = false;
    public static volatile boolean inSystemServer = false;

    private static final String MODULE_PKG = "io.github.yg.cursorpack";
    private static final String TAG = "MiCursorTheme";
    private static final int TYPE_CUSTOM = -1;
    private static final int TYPE_NULL = 0;

    private static volatile Context sContext;
    private static volatile WeakReference<Object> sImsRef = new WeakReference<>(null);
    private static volatile CursorConfig sConfig = new CursorConfig();
    private static volatile long sAppliedVersion = -1;
    private static volatile XSharedPreferences sXsp;

    private static Field fBitmap, fHotX, fHotY, fFrames, fDuration, fDropShadow, fSysResId, fType;
    private static Constructor<?> sPiCtor;

    // Cache per (roleKey + targetW + configVersion) so reloads reuse identical PointerIcon instances
    // and never re-decode/re-scale non-arrow .ani bitmaps on every arrow frame tick.
    private static final Map<String, PointerIcon> sIconCache = new HashMap<>();
    private static final Map<String, CursorImage> sDecodedCache = new HashMap<>();

    private static HandlerThread sWorkerThread;
    private static Handler sWorkerHandler;
    private static volatile int sCurrentPointerType = 1000; // last app-requested icon style
    private static volatile long sLastNonArrowChangeTs = 0;
    private static int sArrowFrameIndex = 0;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (MODULE_PKG.equals(lpparam.packageName)) {
            // LSPosed always injects a module into its own package.
            moduleLoadedInSelf = true;
            return;
        }
        if (android.os.Process.myUid() != 1000) return;
        if (!"system".equals(lpparam.packageName) && !"android".equals(lpparam.packageName)) return;
        if (inSystemServer) return;
        inSystemServer = true;

        XposedBridge.log(TAG + ": loaded in system_server pkg=" + lpparam.packageName
                + " proc=" + lpparam.processName + " SDK=" + Build.VERSION.SDK_INT);

        ClassLoader cl = lpparam.classLoader;
        Class<?> piClz = PointerIcon.class;
        cachePointerReflection(piClz);

        // Capture IMS instance + mContext, and track last requested cursor style so arrow animation
        // never runs (and never resets native animations) while cursor is hand/wait/text/etc.
        try {
            Class<?> imsClz = XposedHelpers.findClass("com.android.server.input.InputManagerService", cl);
            XposedBridge.hookAllConstructors(imsClz, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    sImsRef = new WeakReference<>(param.thisObject);
                    Object ctx = XposedHelpers.getObjectField(param.thisObject, "mContext");
                    if (ctx instanceof Context) sContext = (Context) ctx;
                    startWorker();
                    if (sWorkerHandler != null) {
                        sWorkerHandler.postDelayed(new Runnable() {
                            @Override public void run() { checkConfigAndReload(true); }
                        }, 2500);
                    }
                }
            });

            for (Method m : imsClz.getDeclaredMethods()) {
                if (m.getName().equals("setPointerIcon") && m.getParameterTypes().length >= 1
                        && m.getParameterTypes()[0] == PointerIcon.class) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                PointerIcon pi = (PointerIcon) param.args[0];
                                if (pi != null) {
                                    int t = XposedHelpers.getIntField(pi, "mType");
                                    sCurrentPointerType = t;
                                    sLastNonArrowChangeTs = android.os.SystemClock.uptimeMillis();
                                }
                            } catch (Throwable ignored) {}
                        }
                    });
                }
                if (m.getName().equals("getLoadedPointerIcon") && m.getParameterTypes().length == 2) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            replaceResult(param, (Integer) param.args[1]);
                        }
                    });
                }
                if (m.getName().equals("getPointerIcon") && m.getParameterTypes().length == 1) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            replaceResult(param, CursorRoles.TYPE_ARROW);
                        }
                    });
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": IMS hook setup err " + t);
        }

        // A15+ PointerIcon.getLoadedSystemIcon(Context, int, boolean, float)
        Method mLoaded = XposedHelpers.findMethodExactIfExists(piClz, "getLoadedSystemIcon",
                Context.class, int.class, boolean.class, float.class);
        if (mLoaded != null) {
            XposedBridge.hookMethod(mLoaded, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    replaceResult(param, (Integer) param.args[1]);
                }
            });
        }

        // PointerIconCache.getLoadedPointerIcon(int, int) — bypass pre-populated Java cache
        try {
            Class<?> picClz = XposedHelpers.findClassIfExists("com.android.server.input.PointerIconCache", cl);
            if (picClz != null) {
                Method mPic = XposedHelpers.findMethodExactIfExists(picClz, "getLoadedPointerIcon", int.class, int.class);
                if (mPic != null) {
                    XposedBridge.hookMethod(mPic, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            replaceResult(param, (Integer) param.args[1]);
                        }
                    });
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": PointerIconCache hook skipped " + t);
        }

        // A12–A14 paths: getSystemIcon(Context, int) and PointerIcon.load(Context)
        try {
            XposedHelpers.findAndHookMethod(piClz, "getSystemIcon", Context.class, int.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    replaceResult(param, (Integer) param.args[1]);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": getSystemIcon hook err " + t);
        }

        try {
            XposedHelpers.findAndHookMethod(piClz, "load", Context.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        PointerIcon self = (PointerIcon) param.thisObject;
                        int type = XposedHelpers.getIntField(self, "mType");
                        PointerIcon custom = buildForType(type, (Context) param.args[0], self);
                        if (custom != null) param.setResult(custom);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {
            // Expected on Android 15+
        }

        startWorker();
    }

    private static void replaceResult(XC_MethodHook.MethodHookParam param, int type) {
        try {
            PointerIcon orig = param.getResult() instanceof PointerIcon ? (PointerIcon) param.getResult() : null;
            PointerIcon custom = buildForType(type, sContext, orig);
            if (custom != null) param.setResult(custom);
        } catch (Throwable t) {
            // Never throw inside native callback (native LOG(FATAL) on callback exception!)
            XposedBridge.log(TAG + ": hook callback guarded err " + t);
        }
    }

    private static void cachePointerReflection(Class<?> piClz) {
        try { fType = piClz.getDeclaredField("mType"); fType.setAccessible(true); } catch (Throwable ignored) {}
        try { fBitmap = piClz.getDeclaredField("mBitmap"); fBitmap.setAccessible(true); } catch (Throwable ignored) {}
        try { fHotX = piClz.getDeclaredField("mHotSpotX"); fHotX.setAccessible(true); } catch (Throwable ignored) {}
        try { fHotY = piClz.getDeclaredField("mHotSpotY"); fHotY.setAccessible(true); } catch (Throwable ignored) {}
        try { fFrames = piClz.getDeclaredField("mBitmapFrames"); fFrames.setAccessible(true); } catch (Throwable ignored) {}
        try { fDuration = piClz.getDeclaredField("mDurationPerFrame"); fDuration.setAccessible(true); } catch (Throwable ignored) {}
        try { fDropShadow = piClz.getDeclaredField("mDrawNativeDropShadow"); fDropShadow.setAccessible(true); } catch (Throwable ignored) {}
        try { fSysResId = piClz.getDeclaredField("mSystemIconResourceId"); fSysResId.setAccessible(true); } catch (Throwable ignored) {}
        try {
            sPiCtor = piClz.getDeclaredConstructor(int.class);
            sPiCtor.setAccessible(true);
        } catch (Throwable ignored) {}
    }

    // ===================== Config =====================

    private static synchronized void checkConfigAndReload(boolean force) {
        try {
            if (sXsp == null) sXsp = new XSharedPreferences(MODULE_PKG, CursorConfig.PREF_NAME);
            try { sXsp.reload(); } catch (Throwable ignored) {}

            String propsStr = sXsp.getString(CursorConfig.PREF_STATE_KEY, null);
            if (propsStr == null || propsStr.isEmpty()) return;
            CursorConfig cfg = CursorConfig.fromBytes(propsStr.getBytes(StandardCharsets.UTF_8));
            if (!force && cfg.version == sAppliedVersion) return;

            long oldV = sAppliedVersion;
            sAppliedVersion = cfg.version;
            sConfig = cfg;
            if (cfg.version != oldV) {
                synchronized (sIconCache) { sIconCache.clear(); }
                synchronized (sDecodedCache) { sDecodedCache.clear(); }
                sArrowFrameIndex = 0;
            }
            // Clean reload into native sprites
            reloadNativeIcons();

            if (cfg.enabled) startArrowLoopIfNeeded();
            XposedBridge.log(TAG + ": applied theme '" + cfg.themeName + "' enabled=" + cfg.enabled + " v=" + cfg.version);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": checkConfigAndReload error " + t);
        }
    }

    private static volatile boolean sPollStarted = false;
    private static void startWorker() {
        if (sWorkerThread == null || sWorkerHandler == null) {
            sWorkerThread = new HandlerThread("MiCursorThemeWorker");
            sWorkerThread.start();
            sWorkerHandler = new Handler(sWorkerThread.getLooper());
        }
        if (sPollStarted) return;
        sPollStarted = true;
        sWorkerHandler.postDelayed(new Runnable() {
            @Override public void run() {
                checkConfigAndReload(false);
                if (sWorkerHandler != null) sWorkerHandler.postDelayed(this, 2000);
            }
        }, 2000);
    }

    // ===================== Icon Building =====================

    private static int estimateBaseSize(Context ctx, PointerIcon original) {
        Bitmap origBmp = null;
        try {
            if (original != null) origBmp = (Bitmap) XposedHelpers.getObjectField(original, "mBitmap");
        } catch (Throwable ignored) {}
        if (origBmp != null) {
            int w = origBmp.getWidth();
            // System stock arrows are typically 32–48px; if stock is large accessibility icon, use density
            if (w >= 24 && w <= 80) return w;
        }
        float density = 2.5f;
        try { if (ctx != null) density = ctx.getResources().getDisplayMetrics().density; } catch (Throwable ignored) {}
        return Math.max(28, Math.min(80, Math.round(density * 18f)));
    }

    private static PointerIcon buildForType(int type, Context context, PointerIcon original) {
        CursorConfig cfg = sConfig;
        if (!cfg.enabled || type == TYPE_CUSTOM || type == TYPE_NULL) return null;
        String key = CursorRoles.keyForType(type);
        if (key == null) return null;
        CursorRoles.Role role = CursorRoles.BY_KEY.get(key);
        if (role == null) return null;
        if (role.touchRelated && !cfg.touchIconsEnabled) return null;
        final String ref = cfg.overrides.get(key);
        if (ref == null || ref.isEmpty()) return null;

        // Arrow animation handled by software tick when enabled: keep base build as frame 0
        int basePx = estimateBaseSize(context, original);
        int targetW = Math.max(12, Math.round(basePx * cfg.scale));
        String cacheKey = key + "|" + ref + "|" + targetW + "|" + cfg.scale + "|" + cfg.speed
                + "|" + cfg.version + "|" + type;

        synchronized (sIconCache) {
            PointerIcon cached = sIconCache.get(cacheKey);
            if (cached != null) {
                // For non-arrow roles return cached instance directly (native wraps Bitmap by ref/copy).
                // For arrow also return cached instance — software tick mutates it in place, and when
                // native reloads on its own it picks up latest frame. Zero per-tick allocation!
                return cached;
            }
        }

        try {
            PointerIcon built;
            if ("@builtin".equals(ref)) {
                String themeRef = cfg.themeRef.startsWith("@builtin:") ? cfg.themeRef : "@builtin:win11";
                BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(themeRef, key, targetW);
                if (bb == null) return null;
                float[] hs = hotspotForKey(key, bb.hx, bb.hy, bb.w, bb.h);
                // If arrow software animation is active, keep mBitmapFrames=null so native doesn't
                // treat it as an animation source (and native ignores arrow animations anyway).
                int dur = Math.max(10, Math.round(bb.durationMs / Math.max(0.2f, cfg.speed)));
                built = assemblePointerIcon(type, bb.frames, hs[0], hs[1], dur);
            } else {
                CursorImage img = getDecodedImage(key, ref, cfg);
                if (img == null) return null;
                // Scale Windows cursor so its natural 32px canvas maps to targetW (density aware)
                float ratio = targetW / (float) img.width;
                int targetH = Math.max(12, Math.round(img.height * ratio));
                Bitmap[] bms = new Bitmap[img.frameCount()];
                for (int i = 0; i < bms.length; i++) {
                    Bitmap raw = Bitmap.createBitmap(img.frames[i], img.width, img.height, Bitmap.Config.ARGB_8888);
                    if (raw.getWidth() != targetW || raw.getHeight() != targetH) {
                        bms[i] = Bitmap.createScaledBitmap(raw, targetW, targetH, true);
                        raw.recycle();
                    } else bms[i] = raw;
                }
                float[] hs = hotspotForKey(key, img.hotSpotX * ratio, img.hotSpotY * ratio, targetW, targetH);
                int dur = Math.max(10, Math.round(img.durationMs / Math.max(0.2f, cfg.speed)));
                built = assemblePointerIcon(type, bms, hs[0], hs[1], dur);
            }
            if (built != null) {
                synchronized (sIconCache) { sIconCache.put(cacheKey, built); }
            }
            return built;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": buildForType(" + key + ") failed " + t);
            return null;
        }
    }

    private static CursorImage getDecodedImage(String key, String fileName, CursorConfig cfg) {
        String ck = cfg.version + "|" + key + "|" + fileName + "|" + cfg.themeRef;
        synchronized (sDecodedCache) {
            CursorImage cached = sDecodedCache.get(ck);
            if (cached != null) return cached;
        }
        try {
            File dir = resolveFilesDir(cfg);
            if (dir == null) return null;
            File f = new File(dir, fileName);
            if (!f.canRead()) {
                // Only log once per version/file
                if (!sLoggedMissing.contains(ck)) {
                    sLoggedMissing.add(ck);
                    XposedBridge.log(TAG + ": role file unreadable " + f.getAbsolutePath() + " exists=" + f.exists());
                }
                return null;
            }
            byte[] bytes = readAllBytes(f);
            CursorImage img;
            // Support PNG files if user somehow saved one
            if (bytes.length > 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') {
                Bitmap b = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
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
            XposedBridge.log(TAG + ": decode failed " + key + " " + t);
            return null;
        }
    }

    private static final java.util.Set<String> sLoggedMissing =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    private static File resolveFilesDir(CursorConfig cfg) {
        try {
            File prefDir = sXsp.getFile().getParentFile();
            String ref = cfg.themeRef;
            if (ref.startsWith("@builtin:")) return null;
            String id = ref.startsWith("@custom:") ? ref.substring(8) : ref;
            if (ref.startsWith("/")) {
                File abs = new File(ref);
                if (abs.isDirectory()) return abs;
            }
            id = id.replaceAll("[^a-zA-Z0-9_-]", "_");
            return new File(new File(prefDir, "ct_files"), id);
        } catch (Throwable t) { return null; }
    }

    private static float[] hotspotForKey(String key, float hx, float hy, int w, int h) {
        float[] off = sConfig.hotspotOffsets.get(key);
        float dx = off != null ? off[0] : 0f;
        float dy = off != null ? off[1] : 0f;
        float fhx = Math.max(0f, Math.min(w - 1f, hx + dx * w));
        float fhy = Math.max(0f, Math.min(h - 1f, hy + dy * h));
        return new float[]{fhx, fhy};
    }

    private static PointerIcon assemblePointerIcon(int type, Bitmap[] frames, float hx, float hy, int durMs) throws Exception {
        if (frames == null || frames.length == 0 || frames[0] == null) return null;
        float chx = Math.max(0f, Math.min(frames[0].getWidth() - 1f, hx));
        float chy = Math.max(0f, Math.min(frames[0].getHeight() - 1f, hy));

        PointerIcon icon;
        if (sPiCtor != null) {
            // Cleanest: private PointerIcon(int) sets final mType without field mutation
            icon = (PointerIcon) sPiCtor.newInstance(type);
            if (fBitmap != null) fBitmap.set(icon, frames[0]);
            else XposedHelpers.setObjectField(icon, "mBitmap", frames[0]);
            if (fHotX != null) fHotX.setFloat(icon, chx); else XposedHelpers.setFloatField(icon, "mHotSpotX", chx);
            if (fHotY != null) fHotY.setFloat(icon, chy); else XposedHelpers.setFloatField(icon, "mHotSpotY", chy);
        } else {
            icon = PointerIcon.create(frames[0], chx, chy);
            if (fType != null) fType.setInt(icon, type); else XposedHelpers.setIntField(icon, "mType", type);
        }
        if (fSysResId != null) fSysResId.setInt(icon, 0); // A12–A14 load(Context) becomes no-op

        if (frames.length > 1) {
            Bitmap[] rest = new Bitmap[frames.length - 1];
            System.arraycopy(frames, 1, rest, 0, rest.length);
            if (fFrames != null) fFrames.set(icon, rest); else XposedHelpers.setObjectField(icon, "mBitmapFrames", rest);
            if (fDuration != null) fDuration.setInt(icon, Math.max(10, durMs)); else XposedHelpers.setIntField(icon, "mDurationPerFrame", Math.max(10, durMs));
        } else {
            if (fFrames != null) fFrames.set(icon, null); else XposedHelpers.setObjectField(icon, "mBitmapFrames", null);
        }
        if (fDropShadow != null) fDropShadow.setBoolean(icon, false); else {
            try { XposedHelpers.setBooleanField(icon, "mDrawNativeDropShadow", false); } catch (Throwable ignored) {}
        }
        return icon;
    }

    // ===================== Native Reload & Arrow Software Animation =====================

    private static void clearJavaIconCaches() {
        // Clear ONLY named system-icon caches — never unrelated SparseArray fields!
        String[] names = {"SYSTEM_ICONS", "gSystemIconsByDisplay"};
        for (String n : names) {
            try {
                Field f = PointerIcon.class.getDeclaredField(n);
                f.setAccessible(true);
                Object val = f.get(null);
                if (val instanceof android.util.SparseArray) {
                    synchronized (val) { ((android.util.SparseArray<?>) val).clear(); }
                }
            } catch (Throwable ignored) {}
        }
        // PointerIconCache (A15+)
        try {
            Object ims = sImsRef.get();
            if (ims != null) {
                Field fPic = ims.getClass().getDeclaredField("mPointerIconCache");
                fPic.setAccessible(true);
                Object pic = fPic.get(ims);
                if (pic != null) {
                    Field fMap = pic.getClass().getDeclaredField("mLoadedPointerIconsByDisplayAndType");
                    fMap.setAccessible(true);
                    Object map = fMap.get(pic);
                    if (map != null) synchronized (map) { ((android.util.SparseArray<?>) map).clear(); }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void reloadNativeIcons() {
        try {
            clearJavaIconCaches();
            // Note: sIconCache is intentionally NOT cleared here so arrow ticks don't re-allocate
            // non-arrow bitmaps. Only clear sIconCache on config version change (done above).

            Object ims = sImsRef.get();
            if (ims == null) return;
            Object nativeSvc = null;
            try {
                Field fNative = ims.getClass().getDeclaredField("mNative");
                fNative.setAccessible(true);
                nativeSvc = fNative.get(ims);
            } catch (Throwable ignored) {}
            if (nativeSvc == null) {
                // A10–A12 had mNative on IMS or nativeReloadPointerIcons(mPtr)
                try {
                    Method m = ims.getClass().getDeclaredMethod("nativeReloadPointerIcons", long.class);
                    m.setAccessible(true);
                    Field fPtr = ims.getClass().getDeclaredField("mPtr");
                    fPtr.setAccessible(true);
                    m.invoke(null, fPtr.getLong(ims));
                    return;
                } catch (Throwable ignored2) { return; }
            }
            Method mReload = nativeSvc.getClass().getMethod("reloadPointerIcons");
            mReload.invoke(nativeSvc);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": reloadNativeIcons err " + t);
        }
    }

    private static volatile boolean sArrowLoopStarted = false;

    private static void startArrowLoopIfNeeded() {
        // Always start one single loop if theme enabled; loop self-paces based on config.
        if (sArrowLoopStarted || sWorkerHandler == null) return;
        sArrowLoopStarted = true;
        Runnable loop = new Runnable() {
            @Override public void run() {
                long sleepMs = 200;
                try {
                    CursorConfig c = sConfig;
                    String ref = c.overrides.get("arrow");
                    if (c.enabled && c.arrowAnimFallback && ref != null) {
                        // Determine whether arrow actually has >1 frames and its duration
                        int framesCount = 1, dur = 120;
                        if ("@builtin".equals(ref)) {
                            String tref = c.themeRef.startsWith("@builtin:") ? c.themeRef : "@builtin:win11";
                            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(tref, "arrow", 32);
                            if (bb != null) { framesCount = bb.frames.length; dur = bb.durationMs; }
                        } else {
                            CursorImage img = getDecodedImage("arrow", ref, c);
                            if (img != null) { framesCount = img.frameCount(); dur = img.durationMs; }
                        }
                        if (framesCount > 1) {
                            // Rate-limit software arrow animation to >=100ms (10fps) for system_server health
                            int period = Math.max(100, Math.min(600, Math.round(dur / Math.max(0.2f, c.speed))));
                            sleepMs = period;

                            // ONLY advance arrow when current pointer is arrow or NOT_SPECIFIED (or custom icon on idle).
                            // If user is hovering hand/text/wait/etc., we must not call reloadPointerIcons(),
                            // because native reloadPointerResources() resets animationFrameIndex=0 on non-default icons!
                            boolean isArrowNow = (sCurrentPointerType == CursorRoles.TYPE_ARROW
                                    || sCurrentPointerType == 1 /*TYPE_NOT_SPECIFIED*/);
                            if (isArrowNow) {
                                tickArrowFrame(c, ref, framesCount);
                            }
                        }
                    } else if (c.enabled) {
                        // If previously arrow was software-animating and user disabled it, ensure frame 0 restored once
                        // (handled by reloadNativeIcons on config change).
                    }
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": arrow loop error " + t);
                }
                if (sWorkerHandler != null) sWorkerHandler.postDelayed(this, sleepMs);
            }
        };
        sWorkerHandler.postDelayed(loop, 300);
    }

    private static long sLastArrowTickTs = 0;

    private static void tickArrowFrame(CursorConfig c, String ref, int framesCount) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastArrowTickTs < 95) return;
        sLastArrowTickTs = now;

        PointerIcon cachedArrow = null;
        String foundKeyPrefix = "arrow|" + ref + "|";
        synchronized (sIconCache) {
            for (Map.Entry<String, PointerIcon> e : sIconCache.entrySet()) {
                if (e.getKey().startsWith(foundKeyPrefix)) { cachedArrow = e.getValue(); break; }
            }
        }
        if (cachedArrow == null) {
            cachedArrow = buildForType(CursorRoles.TYPE_ARROW, sContext, null);
        }
        if (cachedArrow == null) return;

        Bitmap targetBmp;
        float hx, hy;
        if ("@builtin".equals(ref)) {
            int base = estimateBaseSize(sContext, null);
            int targetW = Math.round(base * c.scale);
            String tref = c.themeRef.startsWith("@builtin:") ? c.themeRef : "@builtin:win11";
            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(tref, "arrow", targetW);
            if (bb == null || bb.frames.length == 0) return;
            int idx = (sArrowFrameIndex++) % bb.frames.length;
            targetBmp = bb.frames[idx];
            hx = bb.hx; hy = bb.hy;
        } else {
            CursorImage img = getDecodedImage("arrow", ref, c);
            if (img == null || !img.isAnimated()) return;
            int base = estimateBaseSize(sContext, null);
            int targetW = Math.max(12, Math.round(base * c.scale));
            float ratio = targetW / (float) img.width;
            int targetH = Math.max(12, Math.round(img.height * ratio));
            int idx = (sArrowFrameIndex++) % img.frameCount();
            Bitmap raw = Bitmap.createBitmap(img.frames[idx], img.width, img.height, Bitmap.Config.ARGB_8888);
            targetBmp = (raw.getWidth() != targetW || raw.getHeight() != targetH)
                    ? Bitmap.createScaledBitmap(raw, targetW, targetH, true) : raw;
            if (targetBmp != raw) raw.recycle();
            hx = img.hotSpotX * ratio; hy = img.hotSpotY * ratio;
        }

        try {
            // Mutate the cached PointerIcon's bitmap in place so native loadPointerIcon reads new frame
            // (and our hook returns this same instance from cache without rebuilding other icons).
            float[] hs = hotspotForKey("arrow", hx, hy, targetBmp.getWidth(), targetBmp.getHeight());
            if (fBitmap != null) fBitmap.set(cachedArrow, targetBmp); else XposedHelpers.setObjectField(cachedArrow, "mBitmap", targetBmp);
            if (fHotX != null) fHotX.setFloat(cachedArrow, hs[0]); else XposedHelpers.setFloatField(cachedArrow, "mHotSpotX", hs[0]);
            if (fHotY != null) fHotY.setFloat(cachedArrow, hs[1]); else XposedHelpers.setFloatField(cachedArrow, "mHotSpotY", hs[1]);
            reloadNativeIcons();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": tickArrowFrame err " + t);
        }
    }

    private static byte[] readAllBytes(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            long len = f.length();
            if (len > 32L * 1024 * 1024) throw new IllegalArgumentException("file too large");
            byte[] buf = new byte[(int) len];
            int off = 0, n;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) != -1) off += n;
            if (off == buf.length) return buf;
            byte[] exact = new byte[off];
            System.arraycopy(buf, 0, exact, 0, off);
            return exact;
        } finally { in.close(); }
    }
}

package io.github.yg.cursorpack.model;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public final class ThemeStore {
    public final File rootDir;
    public final File themesDir;

    public ThemeStore(File rootDir) {
        this.rootDir = rootDir;
        this.themesDir = new File(rootDir, "themes");
    }

    public static File findThemeRoot(Context ctx) {
        // Must be readable by system_server (uid 1000).
        // With xposedminversion=93, LSPosed redirects SharedPreferences into
        // /data/misc/<uuid>/prefs/<pkg>/ whose parent dirs are 0711 & magisk_file label.
        // SharedPreferences XML is written there with MODE_WORLD_READABLE.
        // For theme files (.cur/.ani), write them into the same prefs directory
        // (SharedPreferences getFile dir) because its Unix perms can be relaxed to 0755.
        try {
            SharedPreferences sp = getPrefs(ctx);
            // Reflect backing file from SharedPreferencesImpl if available; fallback via getPreferencesDir redirect
        } catch (Throwable ignored) {}
        File prefsFile = new File(ctx.getSharedPreferences(CursorConfig.PREF_NAME, Context.MODE_PRIVATE).toString(), "");
        // Preferred: ask ContextImpl for preferences directory via getPreferencesDir hidden method
        try {
            java.lang.reflect.Method m = ctx.getClass().getDeclaredMethod("getPreferencesDir");
            m.setAccessible(true);
            File dir = (File) m.invoke(ctx);
            File themes = new File(dir, "ct");
            return themes;
        } catch (Throwable t) {
            // Fallback: dataDir/files/ct (chmod'ed world-readable by ensureReadablePerms)
            File dir = new File(ctx.getFilesDir(), "ct");
            return dir;
        }
    }

    public static SharedPreferences getPrefs(Context ctx) {
        try {
            return ctx.getSharedPreferences(CursorConfig.PREF_NAME, Context.MODE_WORLD_READABLE);
        } catch (Throwable t) {
            return ctx.getSharedPreferences(CursorConfig.PREF_NAME, Context.MODE_PRIVATE);
        }
    }

    public static void relaxPermissions(Context ctx, File themeRoot) {
        // Relax parent prefs dir and all theme files so system_server (uid 1000) can read.
        try {
            File prefsDir = themeRoot != null ? themeRoot.getParentFile() : null;
            if (prefsDir != null) {
                prefsDir.setExecutable(true, false);
                prefsDir.setReadable(true, false);
                try { android.system.Os.chmod(prefsDir.getAbsolutePath(), 0755); } catch (Throwable ignored) {}
            }
            if (themeRoot != null) {
                themeRoot.setExecutable(true, false);
                themeRoot.setReadable(true, false);
                try { android.system.Os.chmod(themeRoot.getAbsolutePath(), 0755); } catch (Throwable ignored) {}
                makeTreeReadable(themeRoot);
            }
            File f = getPrefsFile(ctx);
            if (f != null && f.exists()) {
                f.setReadable(true, false);
                try { android.system.Os.chmod(f.getAbsolutePath(), 0644); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private static void makeTreeReadable(File f) {
        if (f.isDirectory()) {
            try { android.system.Os.chmod(f.getAbsolutePath(), 0755); } catch (Throwable ignored) {}
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) makeTreeReadable(k);
        } else {
            try { android.system.Os.chmod(f.getAbsolutePath(), 0644); } catch (Throwable ignored) {}
        }
    }

    public static File getPrefsFile(Context ctx) {
        try {
            java.lang.reflect.Field f = ctx.getClass().getDeclaredField("mPreferencesDir");
            // context wrapper won't have it; try SharedPreferencesImpl mFile
        } catch (Throwable ignored) {}
        try {
            SharedPreferences sp = ctx.getSharedPreferences(CursorConfig.PREF_NAME, Context.MODE_PRIVATE);
            java.lang.reflect.Field f = sp.getClass().getDeclaredField("mFile");
            f.setAccessible(true);
            return (File) f.get(sp);
        } catch (Throwable t) {
            File dir;
            try {
                java.lang.reflect.Method m = ctx.getClass().getDeclaredMethod("getPreferencesDir");
                m.setAccessible(true);
                dir = (File) m.invoke(ctx);
            } catch (Throwable e) {
                dir = new File(ctx.getApplicationInfo().dataDir, "shared_prefs");
            }
            return new File(dir, CursorConfig.PREF_NAME + ".xml");
        }
    }

    public static void saveConfig(Context ctx, CursorConfig cfg, boolean relax) {
        cfg.version = System.currentTimeMillis();
        String payload = new String(cfg.toBytes(), java.nio.charset.StandardCharsets.UTF_8);
        // 1. Standard LSPosed-redirected world-readable prefs (read by XSharedPreferences)
        getPrefs(ctx).edit().putString(CursorConfig.PREF_STATE_KEY, payload).commit();
        // 2. Backup into raw dataDir/shared_prefs in case LSPosed redirection was not active when set
        try {
            File rawDir = new File(ctx.getApplicationInfo().dataDir, "shared_prefs");
            rawDir.mkdirs();
            File f = new File(rawDir, CursorConfig.PREF_NAME + ".xml");
            String esc = escapeXml(payload);
            String xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\""
                    + CursorConfig.PREF_STATE_KEY + "\">" + esc + "</string>\n</map>\n";
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            fos.close();
            android.system.Os.chmod(rawDir.getAbsolutePath(), 0755);
            android.system.Os.chmod(f.getAbsolutePath(), 0644);
        } catch (Throwable ignored) {}
        if (relax) relaxPermissions(ctx, findThemeRoot(ctx));
    }

    private static String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("'", "&apos;").replace("\"", "&quot;");
    }

    public static CursorConfig loadSavedConfig(Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        String s = sp.getString(CursorConfig.PREF_STATE_KEY, null);
        if (s != null) return CursorConfig.fromBytes(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        // Fallback: read raw XML backup (covers config written before LSPosed enabled the module)
        try {
            File f = new File(new File(ctx.getApplicationInfo().dataDir, "shared_prefs"),
                    CursorConfig.PREF_NAME + ".xml");
            if (f.isFile()) {
                String xml = new String(readFile(f), java.nio.charset.StandardCharsets.UTF_8);
                int a = xml.indexOf("name=\"" + CursorConfig.PREF_STATE_KEY + "\">");
                if (a < 0) a = xml.indexOf("name='" + CursorConfig.PREF_STATE_KEY + "'>");
                if (a >= 0) {
                    int gt = xml.indexOf('>', a);
                    int end = xml.indexOf("</string>", gt);
                    if (gt > 0 && end > gt) {
                        String inner = xml.substring(gt + 1, end)
                                .replace("&apos;", "'").replace("&quot;", "\"")
                                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
                        CursorConfig c = CursorConfig.fromBytes(inner.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        // Migrate into redirected prefs now that app is loaded
                        getPrefs(ctx).edit().putString(CursorConfig.PREF_STATE_KEY, inner).commit();
                        return c;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public File themeDir(String ref) {
        if (ref == null) return null;
        if (ref.startsWith("@builtin:")) return null;
        String id = ref;
        if (id.startsWith("@custom:")) id = id.substring(8);
        else if (ref.startsWith("/")) return new File(ref);
        id = id.replaceAll("[^a-zA-Z0-9_-]", "_");
        return new File(themesDir, id);
    }

    public static String makeCustomRef(String id) { return "@custom:" + id; }

    public List<String[]> listCustomThemes() {
        List<String[]> out = new ArrayList<>();
        File[] dirs = themesDir.listFiles();
        if (dirs != null) {
            java.util.Arrays.sort(dirs);
            for (File d : dirs) {
                if (!d.isDirectory()) continue;
                File meta = new File(d, "name.txt");
                String name = d.getName();
                try {
                    if (meta.exists()) {
                        byte[] b = new byte[(int) Math.min(256, meta.length())];
                        FileInputStream fis = new FileInputStream(meta);
                        int n = fis.read(b); fis.close();
                        if (n > 0) name = new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8);
                    }
                } catch (Throwable ignored) {}
                out.add(new String[]{makeCustomRef(d.getName()), name});
            }
        }
        return out;
    }

    public void saveThemeName(File dir, String name) {
        try {
            FileOutputStream fos = new FileOutputStream(new File(dir, "name.txt"));
            fos.write(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            fos.close();
        } catch (Throwable ignored) {}
    }

    public void saveRoleFile(File themeDir, String roleKey, InputStream content) throws IOException {
        if (themeDir.exists()) {
            // Clear old extension of same role
            for (String ext : new String[]{".ani", ".cur"}) {
                new File(themeDir, roleKey + ext).delete();
            }
        }
        if (!themeDir.exists() && !themeDir.mkdirs() && !themeDir.exists()) {
            throw new IOException("无法创建主题目录");
        }
        // Peek header to pick extension
        byte[] data = readAllBytes(content);
        String ext = (data.length > 4 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F') ? ".ani" : ".cur";
        File out = new File(themeDir, roleKey + ext);
        FileOutputStream fos = new FileOutputStream(out);
        fos.write(data);
        fos.close();
    }

    public static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    public static byte[] readFile(File f) throws IOException {
        FileInputStream fis = new FileInputStream(f);
        try { return readAllBytes(fis); } finally { fis.close(); }
    }
}

package io.github.yg.cursorpack.ui;

import android.content.SharedPreferences;
import android.os.ParcelFileDescriptor;
import android.system.Os;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

import io.github.libxposed.service.XposedService;
import io.github.yg.cursorpack.model.CursorConfig;
import io.github.yg.cursorpack.model.CursorRoles;

/**
 * Reads/writes configuration and cursor files via XposedService (LSPosed daemon),
 * never touching local SharedPreferences — avoids the LSPosed prefs-dir redirect
 * crash on Android 17 and works cross-process into system_server.
 */
public final class RemoteStore {
    private XposedService service;
    public final File localCacheFile;
    public final File themeLibraryFile;
    private static final AtomicLong VERSION_GEN = new AtomicLong(System.currentTimeMillis());

    public static final class ThemeEntry {
        public String id;
        public String name;
        public final Map<String, String> roleFiles = new LinkedHashMap<>();
    }

    public RemoteStore(File filesDir) {
        this.localCacheFile = new File(filesDir, "cursor_ui_state.properties");
        this.themeLibraryFile = new File(filesDir, "theme_library.properties");
    }

    public void setService(XposedService s) { this.service = s; }
    public XposedService getService() { return service; }
    public boolean isReady() { return service != null; }

    public SharedPreferences prefs() {
        return service.getRemotePreferences("cursor");
    }

    public CursorConfig loadConfig() {
        // Prefer live RemotePreferences when bound; else local mirror cache for instant UI
        if (service != null) {
            try {
                CursorConfig c = fromPrefs(prefs());
                writeLocalMirror(c);
                return c;
            } catch (Throwable ignored) {}
        }
        return readLocalMirror();
    }

    public void saveConfig(CursorConfig cfg, List<String> removedRoles) {
        // Monotonic version: rapid saves in the same millisecond must still be distinct.
        long now = System.currentTimeMillis();
        long prev = VERSION_GEN.get();
        long ver = now > prev ? now : prev + 1;
        while (!VERSION_GEN.compareAndSet(prev, ver)) {
            prev = VERSION_GEN.get();
            ver = Math.max(now, prev + 1);
        }
        cfg.version = ver;
        writeLocalMirror(cfg);
        if (service == null) throw new IllegalStateException("尚未连接 LSPosed 服务（请确认模块已在 LSPosed 中启用）");
        SharedPreferences sp = prefs();
        SharedPreferences.Editor ed = sp.edit();
        ed.putBoolean("enabled", cfg.enabled);
        ed.putString("themeRef", cfg.themeRef);
        ed.putString("themeName", cfg.themeName);
        ed.putFloat("scale", cfg.scale);
        ed.putFloat("speed", cfg.speed);
        ed.putBoolean("arrowAnimFallback", cfg.arrowAnimFallback);
        ed.putBoolean("touchIconsEnabled", cfg.touchIconsEnabled);
        // cfg.overrides / hotspotOffsets are authoritative. Always remove stale ov_/hs_
        // keys left behind by a previous theme, otherwise switching themes keeps old roles.
        for (CursorRoles.Role r : CursorRoles.ROLES) {
            String v = cfg.overrides.get(r.key);
            if (v != null && !v.isEmpty()) ed.putString("ov_" + r.key, v);
            else ed.remove("ov_" + r.key);
            float[] hs = cfg.hotspotOffsets.get(r.key);
            if (hs != null) ed.putString("hs_" + r.key, hs[0] + "," + hs[1]);
            else ed.remove("hs_" + r.key);
        }
        ed.putLong("version", cfg.version);
        ed.commit();
    }

    private static CursorConfig fromPrefs(SharedPreferences sp) {
        CursorConfig c = new CursorConfig();
        c.enabled = sp.getBoolean("enabled", true);
        c.themeRef = sp.getString("themeRef", "@builtin:win11");
        c.themeName = sp.getString("themeName", "内置主题");
        c.scale = sp.getFloat("scale", 1.0f);
        c.speed = sp.getFloat("speed", 1.0f);
        c.arrowAnimFallback = sp.getBoolean("arrowAnimFallback", true);
        c.touchIconsEnabled = sp.getBoolean("touchIconsEnabled", false);
        c.version = sp.getLong("version", 0L);
        for (CursorRoles.Role r : CursorRoles.ROLES) {
            String v = sp.getString("ov_" + r.key, null);
            if (v != null && !v.isEmpty()) c.overrides.put(r.key, v);
            String hs = sp.getString("hs_" + r.key, null);
            if (hs != null && hs.contains(",")) {
                String[] p = hs.split(",");
                try { c.hotspotOffsets.put(r.key, new float[]{Float.parseFloat(p[0]), Float.parseFloat(p[1])}); } catch (Exception ignored) {}
            }
        }
        return c;
    }

    /** Upload a cursor binary file to LSPosed remote files as r_<role>.<ext> (legacy). */
    public String uploadRoleFile(String roleKey, byte[] data) throws Exception {
        return uploadRoleFile("", roleKey, data);
    }

    /**
     * Upload a cursor binary file for a theme pack. Each imported theme keeps its own
     * r_<themeId>_<role>.<ext> files, so switching between packs never overwrites another pack.
     */
    public String uploadRoleFile(String themeId, String roleKey, byte[] data) throws Exception {
        if (service == null) throw new IllegalStateException("LSPosed 服务未连接");
        String safeTheme = themeId == null ? "" : themeId.replaceAll("[^A-Za-z0-9]", "");
        String ext = isAni(data) ? ".ani" : ".cur";
        String remoteName = "r_" + (safeTheme.isEmpty() ? "" : safeTheme + "_") + roleKey + ext;
        String other = "r_" + (safeTheme.isEmpty() ? "" : safeTheme + "_") + roleKey
                + (ext.equals(".ani") ? ".cur" : ".ani");
        writeRemoteFile(remoteName, data);
        try { service.deleteRemoteFile(other); } catch (Throwable ignored) {}
        return remoteName;
    }

    public void deleteRemoteFile(String name) {
        if (service == null || name == null) return;
        try { service.deleteRemoteFile(name); } catch (Throwable ignored) {}
    }

    // ===================== Imported theme library (local file, not LSPosed prefs) =====================

    public List<ThemeEntry> loadImportedThemes() {
        List<ThemeEntry> list = new ArrayList<>();
        Properties p = new Properties();
        if (themeLibraryFile.exists()) {
            try (FileInputStream in = new FileInputStream(themeLibraryFile)) {
                p.load(in);
            } catch (Throwable ignored) {}
        }
        String order = p.getProperty("order", "");
        List<String> ids = new ArrayList<>();
        if (!order.isEmpty()) {
            for (String id : order.split(",")) {
                String t = id.trim();
                if (!t.isEmpty() && !ids.contains(t)) ids.add(t);
            }
        }
        for (String key : p.stringPropertyNames()) {
            if (key.startsWith("theme.") && key.endsWith(".name")) {
                String id = key.substring("theme.".length(), key.length() - ".name".length());
                if (!ids.contains(id)) ids.add(id);
            }
        }
        for (String id : ids) {
            String name = p.getProperty("theme." + id + ".name", null);
            if (name == null) continue;
            ThemeEntry e = new ThemeEntry();
            e.id = id;
            e.name = name;
            for (CursorRoles.Role r : CursorRoles.ROLES) {
                String f = p.getProperty("theme." + id + ".role." + r.key, null);
                if (f != null && !f.isEmpty()) e.roleFiles.put(r.key, f);
            }
            if (!e.roleFiles.isEmpty()) list.add(e);
        }
        return list;
    }

    public void saveImportedTheme(ThemeEntry entry) {
        List<ThemeEntry> list = loadImportedThemes();
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (entry.id.equals(list.get(i).id)) { list.set(i, entry); replaced = true; break; }
        }
        if (!replaced) list.add(entry);
        Properties p = new Properties();
        StringBuilder order = new StringBuilder();
        for (ThemeEntry e : list) {
            if (order.length() > 0) order.append(',');
            order.append(e.id);
            p.setProperty("theme." + e.id + ".name", e.name == null ? e.id : e.name);
            for (Map.Entry<String, String> f : e.roleFiles.entrySet()) {
                p.setProperty("theme." + e.id + ".role." + f.getKey(), f.getValue());
            }
        }
        p.setProperty("order", order.toString());
        try (FileOutputStream out = new FileOutputStream(themeLibraryFile)) {
            p.store(out, "MiCursorTheme imported theme library");
        } catch (Throwable ignored) {}
    }

    public void deleteRoleFile(String roleKey) {
        if (service == null) return;
        try { service.deleteRemoteFile("r_" + roleKey + ".ani"); } catch (Throwable ignored) {}
        try { service.deleteRemoteFile("r_" + roleKey + ".cur"); } catch (Throwable ignored) {}
    }

    public byte[] downloadRemoteFile(String remoteName) throws Exception {
        ParcelFileDescriptor pfd = service.openRemoteFile(remoteName);
        try {
            InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pfd);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            in.close();
            pfd = null;
            return bos.toByteArray();
        } finally {
            if (pfd != null) try { pfd.close(); } catch (Exception ignored) {}
        }
    }

    private void writeRemoteFile(String name, byte[] data) throws Exception {
        ParcelFileDescriptor pfd = service.openRemoteFile(name);
        OutputStream os = null;
        FileOutputStream fos = null;
        try {
            // Truncate to zero first so overwriting a larger old file doesn't leave trailing bytes
            Os.ftruncate(pfd.getFileDescriptor(), 0L);
            fos = new FileOutputStream(pfd.getFileDescriptor());
            os = fos;
            os.write(data);
            os.flush();
            fos.getFD().sync();
        } finally {
            try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
            try { pfd.close(); } catch (Throwable ignored) {}
        }
    }

    private static boolean isAni(byte[] d) {
        return d != null && d.length > 11 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F';
    }

    private void writeLocalMirror(CursorConfig c) {
        try {
            Properties p = new Properties();
            p.setProperty("themeRef", c.themeRef);
            p.setProperty("themeName", c.themeName);
            p.setProperty("enabled", String.valueOf(c.enabled));
            p.setProperty("scale", String.valueOf(c.scale));
            p.setProperty("speed", String.valueOf(c.speed));
            p.setProperty("arrowAnimFallback", String.valueOf(c.arrowAnimFallback));
            p.setProperty("touchIconsEnabled", String.valueOf(c.touchIconsEnabled));
            StringBuilder ov = new StringBuilder();
            for (java.util.Map.Entry<String, String> e : c.overrides.entrySet()) {
                if (ov.length() > 0) ov.append(';');
                ov.append(e.getKey()).append('=').append(e.getValue());
            }
            p.setProperty("ov", ov.toString());
            FileOutputStream fos = new FileOutputStream(localCacheFile);
            p.store(fos, "ui-mirror");
            fos.close();
        } catch (Throwable ignored) {}
    }

    private CursorConfig readLocalMirror() {
        CursorConfig c = new CursorConfig();
        c.overrides.clear();
        try {
            if (localCacheFile.exists()) {
                Properties p = new Properties();
                FileInputStream fis = new FileInputStream(localCacheFile);
                p.load(fis); fis.close();
                c.themeRef = p.getProperty("themeRef", "@builtin:win11");
                c.themeName = p.getProperty("themeName", BuiltInThemesName());
                c.enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
                try { c.scale = Float.parseFloat(p.getProperty("scale", "1.0")); } catch (Exception ignored) {}
                try { c.speed = Float.parseFloat(p.getProperty("speed", "1.0")); } catch (Exception ignored) {}
                c.arrowAnimFallback = Boolean.parseBoolean(p.getProperty("arrowAnimFallback", "true"));
                c.touchIconsEnabled = Boolean.parseBoolean(p.getProperty("touchIconsEnabled", "false"));
                String ov = p.getProperty("ov", "");
                for (String item : ov.split(";")) {
                    int eq = item.indexOf('=');
                    if (eq > 0) c.overrides.put(item.substring(0, eq), item.substring(eq + 1));
                }
                return c;
            }
        } catch (Throwable ignored) {}
        c.themeRef = "@builtin:win11";
        c.themeName = BuiltInThemesName();
        c.overrides.putAll(io.github.yg.cursorpack.model.BuiltInThemes.defaultOverrides(c.themeRef));
        return c;
    }

    private static String BuiltInThemesName() {
        return "Windows 11 风格（内置）";
    }
}

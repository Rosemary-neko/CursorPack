package io.github.yg.cursorpack.parser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import io.github.yg.cursorpack.model.CursorRoles;

/**
 * Imports cursor theme zip packs into a flat theme directory.
 *
 * Supported formats:
 *  - Windows cursor packs: .cur / .ani + optional Install.inf (roles mapped by INF or filename)
 *  - CursorPack native format: cursorpack.json manifest + role files under cursors/
 *
 * Native pack layout (all role names follow the same names as Windows INF roles):
 *   cursorpack.json      { "format": "cursorpack", "version": 1, "name": "...", "roles": {
 *                            "Arrow": "cursors/Arrow.cur", ... } }
 *   cursors/             .cur / .ani / .png / .gif (animated GIF is decoded by the app)
 *
 * The manifest uses Windows INF role names (Arrow, Hand, IBeam, Wait, Crosshair, Help,
 * No, SizeAll, SizeWE, SizeNS, SizeNESW, SizeNWSE, ...), so both formats share one role table.
 * Pure Java so host unit tests can run directly on real cursor packs.
 */
public final class ThemePackImporter {

    public static final class ImportResult {
        public final Map<String, String> roleToFileName = new HashMap<>();
        public final Map<String, CursorImage> decoded = new LinkedHashMap<>();
        public String packName = "";
        public int matchedCount = 0;
        public int skippedCount = 0;
        public final List<String> warnings = new ArrayList<>();
    }

    private static final class ZipFileEntry {
        final String name;
        final byte[] bytes;
        ZipFileEntry(String name, byte[] bytes) { this.name = name; this.bytes = bytes; }
    }

    public static ImportResult importZip(InputStream zipIn, File destDir) throws IOException {
        ImportResult res = new ImportResult();
        List<ZipFileEntry> files = new ArrayList<>();
        ZipInputStream zis = new ZipInputStream(zipIn);
        ZipEntry entry;
        while ((entry = zis.getNextEntry()) != null) {
            if (entry.isDirectory()) continue;
            String name = normalizePath(entry.getName());
            if (name.startsWith("__MACOSX/") || name.contains("/__MACOSX/")) continue;
            String base = basename(name);
            if (base.startsWith(".") || base.startsWith("Thumbs.db")) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".cur") || lower.endsWith(".ani") || lower.endsWith(".inf")
                    || lower.endsWith(".png") || lower.endsWith(".gif")
                    || lower.endsWith(".json")) {
                byte[] data = readLimited(zis, 32 * 1024 * 1024);
                files.add(new ZipFileEntry(name, data));
            }
            zis.closeEntry();
        }
        if (files.isEmpty()) throw new IOException("压缩包里没有找到可用的光标文件");

        if (destDir.exists()) deleteRecursive(destDir);
        if (!destDir.mkdirs() && !destDir.exists()) throw new IOException("无法创建主题目录");

        // Native CursorPack format: cursorpack.json manifest + cursors/ files.
        String nativeManifest = null;
        for (ZipFileEntry f : files) {
            if (f.name.equalsIgnoreCase("cursorpack.json")) { nativeManifest = f.name; break; }
        }
        if (nativeManifest != null) {
            return importNativePack(files, nativeManifest, destDir, res);
        }

        // Find best INF file
        String infPath = null;
        int bestScore = -1;
        for (ZipFileEntry f : files) {
            if (!f.name.toLowerCase(Locale.ROOT).endsWith(".inf")) continue;
            String ln = f.name.toLowerCase(Locale.ROOT);
            int score = 1;
            if (ln.endsWith("install.inf")) score = 10;
            else if (ln.endsWith("setup.inf")) score = 8;
            if (score > bestScore) { bestScore = score; infPath = f.name; }
        }

        Map<String, String> roleToZipEntry = new HashMap<>();
        String infTitle = null;
        if (infPath != null) {
            for (ZipFileEntry f : files) {
                if (f.name.equals(infPath)) {
                    Map<String, InfParser.Section> sections = InfParser.parse(new ByteArrayInputStream(f.bytes));
                    InfParser.Section strings = sections.get("strings");
                    if (strings != null) {
                        for (String titleKey : new String[]{"schemename", "scheme_name", "themename", "title"}) {
                            List<String> vals = strings.values.get(titleKey);
                            if (vals != null && !vals.isEmpty() && !vals.get(0).isEmpty()) {
                                infTitle = vals.get(0);
                                break;
                            }
                        }
                    }
                    Map<String, String> entries = InfParser.findCursorEntries(sections);
                    String infDir = parentPath(infPath);
                    for (Map.Entry<String, String> e : entries.entrySet()) {
                        CursorRoles.Role role = CursorRoles.fromInfName(e.getKey());
                        if (role == null) continue;
                        String rel = normalizePath(e.getValue());
                        String zipPath = resolveRelative(infDir, rel);
                        String matchedZip = findMatchingZipEntry(files, zipPath, rel);
                        if (matchedZip != null) {
                            // Prefer earlier-specified roles (e.g. Wait before AppStarting fallback)
                            if (!roleToZipEntry.containsKey(role.key)) {
                                roleToZipEntry.put(role.key, matchedZip);
                            }
                        } else {
                            res.warnings.add("INF 中的 " + e.getKey() + " 对应文件未在压缩包找到: " + rel);
                        }
                    }
                }
            }
        }

        // Fallback by filename for roles not yet mapped
        for (ZipFileEntry f : files) {
            String lower = f.name.toLowerCase(Locale.ROOT);
            if (!lower.endsWith(".cur") && !lower.endsWith(".ani")) continue;
            String zipBase = basename(lower);
            String key = CursorRoles.guessFromFileName(zipBase);
            if (key != null) {
                CursorRoles.Role r = CursorRoles.byKey(key);
                // Only fill fallback for roles not present in INF, or fill exact non-generic names
                if (!roleToZipEntry.containsKey(key)) {
                    // Prefer files near the INF directory
                    roleToZipEntry.put(key, f.name);
                }
            } else {
                res.skippedCount++;
            }
        }

        // Decode and copy selected files into theme dir (flat names: <roleKey>.ani / .cur)
        for (Map.Entry<String, String> e : roleToZipEntry.entrySet()) {
            String roleKey = e.getKey();
            String zipEntryName = e.getValue();
            byte[] content = null;
            for (ZipFileEntry f : files) {
                if (f.name.equals(zipEntryName)) { content = f.bytes; break; }
            }
            if (content == null) continue;
            String lowerZip = zipEntryName.toLowerCase(Locale.ROOT);
            String ext;
            if (lowerZip.endsWith(".ani")) ext = ".ani";
            else if (lowerZip.endsWith(".cur")) ext = ".cur";
            else if (lowerZip.endsWith(".png")) ext = ".png";
            else if (lowerZip.endsWith(".gif")) ext = ".gif";
            else continue;
            String savedName = roleKey + ext;
            try {
                CursorImage img = null;
                if (".cur".equals(ext) || ".ani".equals(ext)) {
                    img = AniCurParser.parse(content);
                } else {
                    // PNG/GIF are decoded on-device (BitmapFactory / Movie); pure-Java host
                    // tests only validate the container here. Accept if signature is valid.
                    if (".png".equals(ext) && !(content.length > 8 && (content[0] & 0xFF) == 0x89 && content[1] == 'P'))
                        throw new IOException("无效 PNG 文件");
                    if (".gif".equals(ext) && !(content.length > 6 && content[0] == 'G' && content[1] == 'I' && content[2] == 'F'))
                        throw new IOException("无效 GIF 文件");
                }
                File out = new File(destDir, savedName);
                FileOutputStream fos = new FileOutputStream(out);
                fos.write(content);
                fos.close();
                res.roleToFileName.put(roleKey, savedName);
                if (img != null) res.decoded.put(roleKey, img);
                res.matchedCount++;
            } catch (Exception ex) {
                res.warnings.add("解析 " + basename(zipEntryName) + " 失败: " + ex.getMessage());
            }
        }

        if (res.matchedCount == 0) throw new IOException("没有匹配到任何可识别的光标角色（可能文件名非标准且缺少 INF）");
        res.packName = infTitle != null ? infTitle : inferPackName(files);
        return res;
    }

    /**
     * Native CursorPack import. Manifest example:
     * {"format":"cursorpack","version":1,"name":"Theme name","roles":{
     *   "Arrow":"cursors/Arrow.cur","Wait":"cursors/Wait.gif"}}
     * Missing roles fall back to the system icon.
     */
    private static ImportResult importNativePack(List<ZipFileEntry> files, String manifestName,
                                                 File destDir, ImportResult res) throws IOException {
        String json = null;
        for (ZipFileEntry f : files) {
            if (f.name.equals(manifestName)) {
                json = new String(f.bytes, StandardCharsets.UTF_8);
                break;
            }
        }
        if (json == null) throw new IOException("缺少 cursorpack.json 清单");
        Map<String, Object> root;
        try {
            root = MiniJson.parseObject(json);
        } catch (Exception e) {
            throw new IOException("cursorpack.json 不是合法 JSON: " + e.getMessage());
        }
        String fmt = String.valueOf(root.getOrDefault("format", ""));
        if (!"cursorpack".equals(fmt)) throw new IOException("清单 format 必须为 cursorpack");
        String title = String.valueOf(root.getOrDefault("name", ""));
        Object rolesObj = root.get("roles");
        if (!(rolesObj instanceof Map)) throw new IOException("清单 roles 为空");
        @SuppressWarnings("unchecked")
        Map<String, Object> roles = (Map<String, Object>) rolesObj;
        if (roles.isEmpty()) throw new IOException("清单 roles 为空");

        for (Map.Entry<String, Object> roleEntry : roles.entrySet()) {
            String roleName = roleEntry.getKey();
            String relPath = String.valueOf(roleEntry.getValue());
            CursorRoles.Role role = CursorRoles.fromInfName(roleName);
            if (role == null) role = CursorRoles.byKey(roleName);
            if (role == null) {
                res.warnings.add("未知角色: " + roleName);
                continue;
            }
            String entryName = null;
            String want = normalizePath(relPath);
            for (ZipFileEntry f : files) {
                if (f.name.equalsIgnoreCase(want) || f.name.equalsIgnoreCase("cursors/" + want)
                        || f.name.toLowerCase(Locale.ROOT).endsWith("/" + want.toLowerCase(Locale.ROOT))) {
                    entryName = f.name;
                    break;
                }
            }
            if (entryName == null) {
                res.warnings.add("清单中的文件不存在: " + relPath);
                continue;
            }
            byte[] content = null;
            for (ZipFileEntry f : files) if (f.name.equals(entryName)) { content = f.bytes; break; }
            String lower = entryName.toLowerCase(Locale.ROOT);
            String ext = lower.endsWith(".ani") ? ".ani" : lower.endsWith(".cur") ? ".cur"
                    : lower.endsWith(".png") ? ".png" : lower.endsWith(".gif") ? ".gif" : null;
            if (ext == null) { res.warnings.add("不支持的文件类型: " + relPath); continue; }
            try {
                CursorImage img = null;
                if (".cur".equals(ext) || ".ani".equals(ext)) img = AniCurParser.parse(content);
                String savedName = role.key + ext;
                File out = new File(destDir, savedName);
                FileOutputStream fos = new FileOutputStream(out);
                fos.write(content);
                fos.close();
                res.roleToFileName.put(role.key, savedName);
                if (img != null) res.decoded.put(role.key, img);
                res.matchedCount++;
            } catch (Exception ex) {
                res.warnings.add("解析 " + basename(entryName) + " 失败: " + ex.getMessage());
            }
        }
        if (res.matchedCount == 0) throw new IOException("没有导入任何有效角色");
        res.packName = title.isEmpty() ? inferPackName(files) : title;
        return res;
    }

    private static String inferPackName(List<ZipFileEntry> files) {
        if (!files.isEmpty()) {
            String parent = parentPath(files.get(0).name);
            if (!parent.isEmpty()) {
                int slash = parent.indexOf('/');
                return slash >= 0 ? parent.substring(0, slash) : parent;
            }
        }
        return "导入的光标主题";
    }

    private static String resolveRelative(String infDir, String rel) {
        String clean = rel.replace('\\', '/');
        // Strip Windows environment / inf directory variables like %10%, %SystemRoot%, %CUR_DIR%
        clean = clean.replaceAll("%[^%]*%", "");
        while (clean.startsWith("/")) clean = clean.substring(1);
        return infDir.isEmpty() ? clean : infDir + "/" + clean;
    }

    private static String findMatchingZipEntry(List<ZipFileEntry> files, String expectedPath, String rel) {
        String expLower = expectedPath.toLowerCase(Locale.ROOT);
        String relLower = rel.toLowerCase(Locale.ROOT);
        String relBase = basename(relLower);
        // 1. Exact full path match
        for (ZipFileEntry f : files) {
            if (f.name.toLowerCase(Locale.ROOT).equals(expLower)) return f.name;
        }
        // 2. Path suffix match (e.g. pack has outer folder)
        for (ZipFileEntry f : files) {
            String n = f.name.toLowerCase(Locale.ROOT);
            if (n.endsWith("/" + expLower)) return f.name;
        }
        // 3. Match by path-suffix after last "Cursors" segment (handles %10%\Cursors\Pack\file.cur)
        int ci = relLower.lastIndexOf("cursors/");
        if (ci >= 0) {
            String subPath = relLower.substring(ci + 8); // after "cursors/"
            for (ZipFileEntry f : files) {
                if (f.name.toLowerCase(Locale.ROOT).endsWith("/" + subPath)) return f.name;
            }
        }
        // 4. Exact relative filename match (unique)
        String best = null;
        int bestCommon = -1;
        String expDir = parentPath(expectedPath).toLowerCase(Locale.ROOT);
        for (ZipFileEntry f : files) {
            String n = f.name.toLowerCase(Locale.ROOT);
            if (basename(n).equals(relBase)) {
                int common = commonPrefixLen(parentPath(n).toLowerCase(Locale.ROOT), expDir);
                if (common > bestCommon) { bestCommon = common; best = f.name; }
            }
        }
        return best;
    }

    private static int commonPrefixLen(String a, String b) {
        int n = Math.min(a.length(), b.length());
        int i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) i++;
        return i;
    }

    private static byte[] readLimited(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0, n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) throw new IOException("压缩包内单个文件过大（>32MB）");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    public static String normalizePath(String s) {
        String out = s.replace('\\', '/');
        while (out.startsWith("./")) out = out.substring(2);
        return out;
    }

    public static String basename(String path) {
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }

    private static String parentPath(String path) {
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(0, i) : "";
    }

    public static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File c : kids) deleteRecursive(c);
        }
        f.delete();
    }

    public static byte[] readFile(File f) throws IOException {
        FileInputStream fis = new FileInputStream(f);
        try { return AniCurParser.readAll(fis); } finally { fis.close(); }
    }

    public static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
}

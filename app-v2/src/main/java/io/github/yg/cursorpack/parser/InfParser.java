package io.github.yg.cursorpack.parser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Parser for Windows cursor scheme .inf files (e.g. Install.inf / setup.inf).
 * Pure Java for unit testing on host JVM.
 */
public final class InfParser {
    private InfParser() {}

    public static final class Section {
        public final Map<String, List<String>> values = new HashMap<>();
        /** Original key order preserved for scheme list. */
        public final Map<String, String> rawValues = new HashMap<>();
        public List<String> copyFilesFlat = new ArrayList<>();
    }

    public static Map<String, Section> parse(InputStream in) throws IOException {
        // Windows INF files are commonly UTF-16LE (with BOM) or ANSI/GBK/UTF-8.
        byte[] bytes = AniCurParser.readAll(in);
        String text;
        if (bytes.length >= 2 && (bytes[0] & 0xff) == 0xFF && (bytes[1] & 0xff) == 0xFE) {
            text = new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        } else if (bytes.length >= 2 && (bytes[0] & 0xff) == 0xFE && (bytes[1] & 0xff) == 0xFF) {
            text = new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        } else if (looksAscii(bytes)) {
            text = new String(bytes, StandardCharsets.UTF_8);
        } else {
            try {
                text = new String(bytes, Charset.forName("GBK"));
            } catch (Exception e) {
                text = new String(bytes, StandardCharsets.UTF_8);
            }
        }
        return parseText(text);
    }

    private static boolean looksAscii(byte[] b) {
        // Theme names live in [Strings] near the end of the INF; a 2048-byte window
        // misses Chinese names in larger files and caused GBK text to be read as UTF-8
        // (mojibake such as "mon3tr????"). Scan the whole file.
        for (int i = 0; i < b.length; i++) {
            if ((b[i] & 0xFF) >= 0x80) return false;
        }
        return true;
    }

    static Map<String, Section> parseText(String text) {
        Map<String, Section> sections = new HashMap<>();
        Map<String, String> current = null;
        Section currentSec = null;
        String currentKey = null;

        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        StringBuilder regCursorsLines = new StringBuilder();
        String curSectionName = "";
        for (String rawLine : lines) {
            String line = stripComment(rawLine).trim();
            if (line.startsWith("[") && line.endsWith("]")) curSectionName = line.substring(1, line.length()-1).trim().toLowerCase(Locale.ROOT);
            if (line.startsWith("HKCU") && line.toLowerCase(Locale.ROOT).contains("cursors")) {
                regCursorsLines.append(line).append("\n");
            }
            if (line.isEmpty()) continue;
            // Multi-line continuation with trailing backslash (common in INF [Strings])
            if (line.endsWith("\\") && !line.endsWith("\\\\")) {
                line = line.substring(0, line.length() - 1);
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                String name = unquote(line.substring(1, line.length() - 1).trim()).toLowerCase(Locale.ROOT);
                currentSec = new Section();
                current = new HashMap<>();
                sections.put(name, currentSec);
                currentKey = null;
            } else if (current != null && line.contains("=")) {
                int eq = indexOfUnquoted(line, '=');
                if (eq <= 0) continue;
                String key = unquote(line.substring(0, eq).trim());
                String rest = line.substring(eq + 1).trim();
                String[] parts = splitComma(rest);
                List<String> vals = currentSec.values.get(key.toLowerCase(Locale.ROOT));
                if (vals == null) {
                    vals = new ArrayList<>();
                    currentSec.values.put(key.toLowerCase(Locale.ROOT), vals);
                }
                StringBuilder joined = new StringBuilder(currentSec.rawValues.containsKey(key)
                        ? currentSec.rawValues.get(key) : "");
                for (String p : parts) {
                    String v = unquote(p.trim());
                    if (v.startsWith("%") && v.endsWith("%")) {
                        // Keep %strkey% intact for now; resolve later against [Strings]
                    }
                    vals.add(v);
                    if (joined.length() > 0) joined.append(",");
                    joined.append(v);
                }
                currentSec.rawValues.put(key, joined.toString());
                currentKey = key;
            } else if (current != null && currentKey != null) {
                for (String p : splitComma(line)) {
                    String v = unquote(p.trim());
                    if (!v.isEmpty()) {
                        currentSec.values.get(currentKey.toLowerCase(Locale.ROOT)).add(v);
                        String prev = currentSec.rawValues.get(currentKey);
                        currentSec.rawValues.put(currentKey, (prev.isEmpty() ? "" : prev + ",") + v);
                    }
                }
            }
        }

        if (regCursorsLines.length() > 0) {
            Section reg = new Section();
            List<String> entries = new ArrayList<>();
            for (String l : regCursorsLines.toString().split("\n")) {
                if (!l.trim().isEmpty()) entries.add(l.trim());
            }
            reg.values.put("hkcucursorlines", entries);
            sections.put("schemereglines", reg);
        }

        // Resolve %Strings% tokens using [Strings] section
        Section strings = sections.get("strings");
        if (strings != null) {
            for (Section s : sections.values()) {
                for (Map.Entry<String, List<String>> e : s.values.entrySet()) {
                    for (int i = 0; i < e.getValue().size(); i++) {
                        e.getValue().set(i, expandStrings(e.getValue().get(i), strings));
                    }
                }
            }
        }
        return sections;
    }

    private static String expandStrings(String s, Section strings) {
        String out = s;
        int guard = 0;
        while (out.contains("%") && guard++ < 10) {
            int a = out.indexOf('%');
            int b = out.indexOf('%', a + 1);
            if (b <= a) break;
            String key = out.substring(a + 1, b).toLowerCase(Locale.ROOT);
            List<String> vals = strings.values.get(key);
            String rep = vals != null && !vals.isEmpty() ? vals.get(0) : "";
            out = out.substring(0, a) + rep + out.substring(b + 1);
        }
        return out;
    }

    private static int indexOfUnquoted(String s, char c) {
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"') q = !q;
            else if (ch == c && !q) return i;
        }
        return -1;
    }

    private static String[] splitComma(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"') { q = !q; cur.append(ch); }
            else if (ch == ',' && !q) { out.add(cur.toString()); cur.setLength(0); }
            else cur.append(ch);
        }
        out.add(cur.toString());
        return out.toArray(new String[0]);
    }

    static String unquote(String s) {
        String t = s.trim();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            t = t.substring(1, t.length() - 1).replace("\"\"", "\"");
        }
        return t;
    }

    private static String stripComment(String line) {
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') q = !q;
            else if (ch == ';' && !q) return line.substring(0, i);
        }
        return line;
    }

    /** Find cursor mapping entries in common scheme sections. Returns map: infRoleName -> relative path. */
    public static Map<String, String> findCursorEntries(Map<String, Section> sections) {
        Map<String, String> out = new HashMap<>();
        String[] preferred = {"scheme.curs", "scheme.cur", "defaultscheme", "default", "cursors"};
        List<String> candidates = new ArrayList<>();
        for (String k : preferred) if (sections.containsKey(k)) candidates.add(k);
        for (String k : sections.keySet()) {
            if (k.startsWith("scheme") && !k.equals("schemereglines") && !candidates.contains(k)) candidates.add(k);
        }
        if (candidates.isEmpty()) candidates.addAll(sections.keySet());

        for (String name : candidates) {
            Section s = sections.get(name);
            for (Map.Entry<String, List<String>> e : s.values.entrySet()) {
                List<String> vals = e.getValue();
                // In INF, Windows cursor names like Arrow / Wait are direct keys; sometimes case varies
                if (vals.isEmpty()) continue;
                String lastVal = vals.get(vals.size() - 1).trim();
                if (!looksLikeCursorFile(lastVal)) continue;
                // Section "Default" might hold unrelated ini keys — require role-like key
                String key = matchKnownInfKey(e.getKey(), s);
                if (key != null) {
                    out.put(key, lastVal);
                }
            }
        }
        Section regLines = sections.get("schemereglines");
        if (regLines != null) {
            List<String> lines = regLines.values.get("hkcucursorlines");
            if (lines != null) {
                for (String line : lines) {
                    List<String> tokens = java.util.Arrays.asList(splitComma(line));
                    // Expected: HKCU, "Control Panel\Cursors", Arrow, 0x00020000, "%10%\...\file.cur"
                    for (int i = 0; i < tokens.size(); i++) {
                        String roleTok = unquote(tokens.get(i));
                        if (CursorRolesBridge.isCursorRole(roleTok)) {
                            for (int j = i + 1; j < tokens.size(); j++) {
                                String val = unquote(tokens.get(j)).trim();
                                if (looksLikeCursorFile(val)) {
                                    // Prefer direct Scheme.Cur mapping if present, else set
                                    if (!out.containsKey(roleTok)) out.put(roleTok, val);
                                    break;
                                }
                            }
                            break;
                        }
                    }
                }
            }
        }
        return out;
    }

    private static final class CursorRolesBridge {
        static boolean isCursorRole(String s) {
            if (s == null) return false;
            return io.github.yg.cursorpack.model.CursorRoles.fromInfName(s) != null;
        }
    }

    private static String matchKnownInfKey(String lowerKey, Section s) {
        String[] known = {"Arrow", "Help", "AppStarting", "Wait", "Crosshair", "IBeam", "NWPen",
                "No", "SizeNS", "SizeWE", "SizeNWSE", "SizeNESW", "SizeAll", "UpArrow", "Hand",
                "Pin", "Link"};
        for (String k : known) {
            if (k.toLowerCase(Locale.ROOT).equals(lowerKey)) return k;
        }
        // Sometimes key is generic index like 0,1.. and value "Arrow,Arrow.cur"
        if (valsSingleFile(s.values.get(lowerKey))) {
            String v = s.values.get(lowerKey).get(0);
            for (String k : known) {
                if (v.equalsIgnoreCase(k)) return v;
            }
        }
        return null;
    }

    private static boolean valsSingleFile(List<String> vals) {
        return vals != null && vals.size() >= 2;
    }

    private static boolean looksLikeCursorFile(String v) {
        String l = v.toLowerCase(Locale.ROOT).replace("\\", "/");
        return l.endsWith(".cur") || l.endsWith(".ani") || l.endsWith(".ico");
    }
}

package io.github.yg.cursorpack.model;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Theme configuration serialized as key=value properties stored in a single string
 * preference (avoids XML SharedPreferences escaping issues) and written to files.
 */
public final class CursorConfig {
    public static final String PREF_NAME = "cursor_theme_state";
    public static final String PREF_STATE_KEY = "state_props";
    public static final String CONFIG_FILE_NAME = "cursor_theme.cfg";

    public boolean enabled = true;
    /** Directory name under theme storage root, or "@builtin:<name>" for built-in theme. */
    public String themeRef = "@builtin:win11";
    public String themeName = "Windows 11 风格（内置）";
    /** Multiplier applied to target pixel size (1.0 = default cursor size for screen density). */
    public float scale = 1.0f;
    /** Multiplier applied to animation frame duration (smaller = faster). */
    public float speed = 1.0f;
    /** Software frame switching for TYPE_ARROW (native Android skips default arrow animation). */
    public boolean arrowAnimFallback = true;
    /** Include finger touch circle / hover spot overrides if theme has them. */
    public boolean touchIconsEnabled = false;
    public long version = 0;

    /** roleKey -> file name inside theme dir (or "@builtin"). Absence = use original system icon. */
    public final Map<String, String> overrides = new HashMap<>();
    /** roleKey -> "hxRatio,hyRatio" hotspot ratio override, or empty for cursor's own hotspot. */
    public final Map<String, float[]> hotspotOffsets = new HashMap<>();
    /** roleKey -> extra pixel offset dx,dy applied after hotspot scaling */
    public final Map<String, float[]> hotspotPixelOffset = new HashMap<>();

    public CursorConfig copy() {
        CursorConfig c = new CursorConfig();
        c.enabled = enabled;
        c.themeRef = themeRef;
        c.themeName = themeName;
        c.scale = scale;
        c.speed = speed;
        c.arrowAnimFallback = arrowAnimFallback;
        c.touchIconsEnabled = touchIconsEnabled;
        c.version = version;
        c.overrides.putAll(overrides);
        for (Map.Entry<String, float[]> e : hotspotOffsets.entrySet()) c.hotspotOffsets.put(e.getKey(), e.getValue().clone());
        for (Map.Entry<String, float[]> e : hotspotPixelOffset.entrySet()) c.hotspotPixelOffset.put(e.getKey(), e.getValue().clone());
        return c;
    }

    public void applyDefaultsForRoles() {
        // Touch roles are opt-in
    }

    public Properties toProperties() {
        Properties p = new Properties();
        p.setProperty("enabled", String.valueOf(enabled));
        p.setProperty("themeRef", themeRef);
        p.setProperty("themeName", themeName);
        p.setProperty("scale", String.valueOf(scale));
        p.setProperty("speed", String.valueOf(speed));
        p.setProperty("arrowAnimFallback", String.valueOf(arrowAnimFallback));
        p.setProperty("touchIconsEnabled", String.valueOf(touchIconsEnabled));
        p.setProperty("version", String.valueOf(version));
        StringBuilder ov = new StringBuilder();
        for (Map.Entry<String, String> e : overrides.entrySet()) {
            if (ov.length() > 0) ov.append(';');
            ov.append(e.getKey()).append('=').append(e.getValue());
        }
        p.setProperty("overrides", ov.toString());
        StringBuilder hs = new StringBuilder();
        for (Map.Entry<String, float[]> e : hotspotOffsets.entrySet()) {
            float[] v = e.getValue();
            if (hs.length() > 0) hs.append(';');
            hs.append(e.getKey()).append('=').append(v[0]).append(',').append(v[1]);
        }
        p.setProperty("hotspots", hs.toString());
        return p;
    }

    public byte[] toBytes() {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            toProperties().store(bos, "MiCursorThemeConfig");
        } catch (IOException ignored) {}
        return bos.toByteArray();
    }

    public static CursorConfig fromBytes(byte[] data) {
        CursorConfig c = new CursorConfig();
        if (data == null || data.length == 0) return c;
        Properties p = new Properties();
        try {
            p.load(new ByteArrayInputStream(data));
        } catch (IOException e) {
            return c;
        }
        c.enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
        c.themeRef = p.getProperty("themeRef", "@builtin:win11");
        c.themeName = p.getProperty("themeName", "默认");
        c.scale = parseFloat(p.getProperty("scale", "1.0"), 1.0f, 0.3f, 4.0f);
        c.speed = parseFloat(p.getProperty("speed", "1.0"), 1.0f, 0.2f, 5.0f);
        c.arrowAnimFallback = Boolean.parseBoolean(p.getProperty("arrowAnimFallback", "true"));
        c.touchIconsEnabled = Boolean.parseBoolean(p.getProperty("touchIconsEnabled", "false"));
        try { c.version = Long.parseLong(p.getProperty("version", "0")); } catch (Exception ignored) {}

        String ov = p.getProperty("overrides", "");
        if (!ov.isEmpty()) {
            for (String item : ov.split(";")) {
                int eq = item.indexOf('=');
                if (eq > 0) c.overrides.put(item.substring(0, eq), item.substring(eq + 1));
            }
        }
        String hs = p.getProperty("hotspots", "");
        if (!hs.isEmpty()) {
            for (String item : hs.split(";")) {
                int eq = item.indexOf('=');
                if (eq > 0) {
                    String[] parts = item.substring(eq + 1).split(",");
                    if (parts.length == 2) {
                        try {
                            c.hotspotOffsets.put(item.substring(0, eq),
                                    new float[]{Float.parseFloat(parts[0]), Float.parseFloat(parts[1])});
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        }
        return c;
    }

    private static float parseFloat(String s, float def, float min, float max) {
        try {
            float f = Float.parseFloat(s);
            return Math.max(min, Math.min(max, f));
        } catch (Exception e) { return def; }
    }
}

package io.github.yg.cursorpack.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Role table mapping Windows cursor names to Android PointerIcon system type IDs.
 * Pure Java (no Android imports) so it can be unit tested on the host JVM.
 */
public final class CursorRoles {
    public static final int TYPE_NULL = 0;
    public static final int TYPE_NOT_SPECIFIED = 1;
    public static final int TYPE_ARROW = 1000;
    public static final int TYPE_SPOT_HOVER = 2000;
    public static final int TYPE_SPOT_TOUCH = 2001;
    public static final int TYPE_SPOT_ANCHOR = 2002;

    public static final class Role {
        public final String key;
        public final int typeId;
        public final String label;
        public final String[] infNames;
        public final String[] fileHints;
        public final boolean touchRelated;
        public final float defaultHxRatio;
        public final float defaultHyRatio;

        Role(String key, int typeId, String label, String[] infNames, String[] fileHints,
             boolean touchRelated, float hx, float hy) {
            this.key = key;
            this.typeId = typeId;
            this.label = label;
            this.infNames = infNames;
            this.fileHints = fileHints;
            this.touchRelated = touchRelated;
            this.defaultHxRatio = hx;
            this.defaultHyRatio = hy;
        }
    }

    public static final List<Role> ROLES = new ArrayList<>();
    public static final Map<String, Role> BY_KEY = new LinkedHashMap<>();
    public static final Map<Integer, Role> BY_TYPE = new LinkedHashMap<>();

    private static void add(String key, int type, String label, float hx, float hy,
                            boolean touch, String[] inf, String[] hints) {
        Role r = new Role(key, type, label, inf, hints, touch, hx, hy);
        ROLES.add(r);
        BY_KEY.put(key, r);
        BY_TYPE.put(type, r);
    }

    static {
        add("arrow", TYPE_ARROW, "箭头（默认指针）", 0.12f, 0.08f, false,
                new String[]{"Arrow"}, new String[]{"arrow", "normal", "default", "pointer", "left_ptr"});
        add("hand", 1002, "手型（可点击）", 0.25f, 0.12f, false,
                new String[]{"Hand"}, new String[]{"hand", "link", "pointing"});
        add("text", 1008, "文本输入（I 形）", 0.5f, 0.5f, false,
                new String[]{"IBeam"}, new String[]{"ibeam", "text", "beam"});
        add("wait", 1004, "等待 / 忙（支持原生动画）", 0.5f, 0.5f, false,
                new String[]{"Wait"}, new String[]{"wait", "busy", "working", "loading", "spin"});
        add("crosshair", 1007, "十字准星", 0.5f, 0.5f, false,
                new String[]{"Crosshair"}, new String[]{"crosshair", "cross"});
        add("help", 1003, "帮助（问号箭头）", 0.12f, 0.08f, false,
                new String[]{"Help"}, new String[]{"help", "question"});
        add("context_menu", 1001, "上下文菜单", 0.12f, 0.08f, false,
                new String[]{"Pin", "Person"}, new String[]{"context", "menu", "pin", "person"});
        add("cell", 1006, "单元格", 0.5f, 0.5f, false,
                new String[0], new String[]{"cell"});
        add("vertical_text", 1009, "竖排文本", 0.5f, 0.5f, false,
                new String[0], new String[]{"verticaltext", "vert_text"});
        add("alias", 1010, "别名 / 快捷方式", 0.15f, 0.15f, false,
                new String[0], new String[]{"alias", "link_shortcut"});
        add("copy", 1011, "复制", 0.15f, 0.15f, false,
                new String[0], new String[]{"copy", "dnd_copy"});
        add("no_drop", 1012, "禁止（No）", 0.5f, 0.5f, false,
                new String[]{"No"}, new String[]{"no", "unavailable", "not_allowed", "nodrop", "forbidden"});
        add("all_scroll", 1013, "移动 / 四向缩放（SizeAll）", 0.5f, 0.5f, false,
                new String[]{"SizeAll"}, new String[]{"sizeall", "all", "move", "fleur", "scroll"});
        add("horiz_resize", 1014, "水平缩放（SizeWE）", 0.5f, 0.5f, false,
                new String[]{"SizeWE"}, new String[]{"sizewe", "sizeh", "horiz", "ew", "resize_h"});
        add("vert_resize", 1015, "垂直缩放（SizeNS）", 0.5f, 0.5f, false,
                new String[]{"SizeNS"}, new String[]{"sizens", "sizev", "vert", "ns", "resize_v"});
        add("diag_resize_1", 1016, "对角缩放（SizeNESW）", 0.5f, 0.5f, false,
                new String[]{"SizeNESW"}, new String[]{"sizenesw", "nesw", "bd_double_arrow"});
        add("diag_resize_2", 1017, "对角缩放（SizeNWSE）", 0.5f, 0.5f, false,
                new String[]{"SizeNWSE"}, new String[]{"sizenwse", "nwse", "fd_double_arrow"});
        add("zoom_in", 1018, "放大（Zoom In）", 0.25f, 0.25f, false,
                new String[0], new String[]{"zoomin", "zoom_in", "magnify"});
        add("zoom_out", 1019, "缩小（Zoom Out）", 0.25f, 0.25f, false,
                new String[0], new String[]{"zoomout", "zoom_out"});
        add("grab", 1020, "可抓取（Grab）", 0.25f, 0.2f, false,
                new String[0], new String[]{"grab", "grabbable", "openhand"});
        add("grabbing", 1021, "抓取中（Grabbing）", 0.25f, 0.2f, false,
                new String[0], new String[]{"grabbing", "closedhand", "grasp"});
        add("handwriting", 1022, "手写笔（NWPen）", 0.12f, 0.88f, false,
                new String[]{"NWPen"}, new String[]{"pen", "nwp", "handwriting", "write"});
        // Touch related (off by default — affects finger touch circle, not mouse)
        add("spot_hover", TYPE_SPOT_HOVER, "触控板悬停点（触控相关）", 0.5f, 0.5f, true,
                new String[0], new String[]{"hover"});
        add("spot_touch", TYPE_SPOT_TOUCH, "手指触控圆点（触控相关）", 0.5f, 0.5f, true,
                new String[0], new String[]{"spot", "touch"});
    }

    private CursorRoles() {}

    public static Role byKey(String key) {
        return BY_KEY.get(key);
    }

    public static Role fromInfName(String infName) {
        if (infName == null) return null;
        String n = infName.trim().toLowerCase(Locale.ROOT).replace("_", "").replace(" ", "");
        for (Role r : ROLES) {
            for (String s : r.infNames) {
                if (s.toLowerCase(Locale.ROOT).equals(n)) return r;
            }
        }
        // Special handling: UpArrow falls back to arrow if nothing else
        if ("uparrow".equals(n)) return BY_KEY.get("arrow");
        return null;
    }

    /** Match by filename inside a zip when INF is missing. */
    public static String guessFromFileName(String fileName) {
        if (fileName == null) return null;
        String base = fileName;
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) base = base.substring(slash + 1);
        String lower = base.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".ani")) lower = lower.substring(0, lower.length() - 4);
        else if (lower.endsWith(".cur")) lower = lower.substring(0, lower.length() - 4);
        String compact = lower.replace("_", "").replace("-", "").replace(" ", "");

        // Exact canonical filename token table (checked FIRST so e.g. "normal_select" never maps to "no")
        String[][] exact = {
            {"normalselect", "arrow"}, {"normal", "arrow"}, {"arrow", "arrow"}, {"default", "arrow"},
            {"defaultselect", "arrow"}, {"pointer", "arrow"}, {"leftptr", "arrow"}, {"uparrow", "arrow"},
            {"arrowanimated", "arrow"}, {"normalpointer", "arrow"},
            {"linkselect", "hand"}, {"link", "hand"}, {"hand", "hand"}, {"pointinghand", "hand"},
            {"textselect", "text"}, {"ibeam", "text"}, {"beam", "text"}, {"text", "text"},
            {"busy", "wait"}, {"wait", "wait"}, {"workinginbackground", "wait"}, {"loading", "wait"},
            {"appstarting", "wait"}, {"spin", "wait"},
            {"precisionselect", "crosshair"}, {"precision", "crosshair"}, {"crosshair", "crosshair"}, {"cross", "crosshair"},
            {"helpselect", "help"}, {"help", "help"}, {"question", "help"},
            {"unavailable", "no_drop"}, {"unavailableselect", "no_drop"}, {"no", "no_drop"},
            {"notallowed", "no_drop"}, {"nodrop", "no_drop"}, {"dndnone", "no_drop"},
            {"move", "all_scroll"}, {"sizeall", "all_scroll"}, {"allscroll", "all_scroll"}, {"all", "all_scroll"},
            {"horizontalresize", "horiz_resize"}, {"sizewe", "horiz_resize"}, {"sizewe", "horiz_resize"}, {"sizeweh", "horiz_resize"},
            {"verticalresize", "vert_resize"}, {"sizens", "vert_resize"},
            {"diagonalresizenesw", "diag_resize_1"}, {"sizenesw", "diag_resize_1"},
            {"diagonalresizenwse", "diag_resize_2"}, {"sizenwse", "diag_resize_2"},
            {"handwriting", "handwriting"}, {"pen", "handwriting"}, {"nwp", "handwriting"},
            {"personselect", "context_menu"}, {"pinselect", "context_menu"},
            {"locationselect", "context_menu"}, {"person", "context_menu"}, {"pin", "context_menu"}
        };
        for (String[] pair : exact) {
            if (compact.equals(pair[0])) return pair[1];
        }

        // Substring hints ordered specific -> generic; short ambiguous tokens ("no", "text") excluded here
        String[] order = {
            "handwriting", "vertical_text", "crosshair", "context_menu", "no_drop", "text", "help",
            "wait", "all_scroll", "horiz_resize", "vert_resize", "diag_resize_1", "diag_resize_2",
            "zoom_in", "zoom_out", "grabbing", "grab", "hand", "cell", "alias", "copy",
            "spot_hover", "spot_touch", "arrow"
        };
        for (String key : order) {
            Role r = BY_KEY.get(key);
            for (String hint : r.fileHints) {
                String h = hint.toLowerCase(Locale.ROOT);
                if (h.length() < 4) continue; // only hints >=4 chars safe for substring matching
                if (compact.contains(h) || lower.contains(h)) return r.key;
            }
        }
        if (compact.startsWith("arrow")) return "arrow";
        return null;
    }

    /** Normalize AOSP special type ids to the theme lookup key. Returns null if not themed. */
    public static String keyForType(int type) {
        if (type == TYPE_NOT_SPECIFIED) return "arrow";
        Role r = BY_TYPE.get(type);
        return r != null ? r.key : null;
    }

    public static List<String> allKeys() {
        return Arrays.asList("arrow", "hand", "text", "wait", "crosshair", "help",
                "context_menu", "cell", "vertical_text", "alias", "copy", "no_drop",
                "all_scroll", "horiz_resize", "vert_resize", "diag_resize_1", "diag_resize_2",
                "zoom_in", "zoom_out", "grab", "grabbing", "handwriting", "spot_hover", "spot_touch");
    }
}

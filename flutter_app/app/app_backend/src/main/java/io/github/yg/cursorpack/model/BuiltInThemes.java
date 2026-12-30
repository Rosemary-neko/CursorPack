package io.github.yg.cursorpack.model;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Built-in ready-to-use cursor sets rendered with Android Canvas so the module
 * works immediately after enabling, and provides an animated busy cursor.
 */
public final class BuiltInThemes {
    public static final class Entry {
        public final String ref;
        public final String name;
        public Entry(String ref, String name) { this.ref = ref; this.name = name; }
    }

    public static final Entry[] BUILTINS = {
        new Entry("@builtin:win11", "Windows 11 简洁白（含旋转加载动画）"),
        new Entry("@builtin:classic", "经典黑白像素箭头"),
        new Entry("@builtin:dark", "暗夜纯黑指针"),
        new Entry("@builtin:neon", "霓虹青发光（动效演示）")
    };

    private BuiltInThemes() {}

    public static String nameForRef(String ref) {
        for (Entry e : BUILTINS) if (e.ref.equals(ref)) return e.name;
        return "内置主题";
    }

    /** Produce normalized CursorImage-like bitmap list + hotspot for a role in a built-in theme. */
    public static final class BuiltBitmaps {
        public final int w, h;
        public final float hx, hy;
        public final int durationMs;
        public final Bitmap[] frames;
        BuiltBitmaps(int w, int h, float hx, float hy, int durationMs, Bitmap[] frames) {
            this.w = w; this.h = h; this.hx = hx; this.hy = hy;
            this.durationMs = durationMs; this.frames = frames;
        }
    }

    /**
     * Render built-in role at target pixel canvas size (already scaled).
     * Returns null if the built-in theme does not define that role.
     */
    public static BuiltBitmaps render(String ref, String roleKey, int baseSizePx) {
        // target canvas size: arrow ~ 1.1x base, others ~1.0x
        int S = Math.max(12, Math.round(baseSizePx * (roleKey.equals("arrow") ? 1.05f : 1.0f)));
        String style = ref.startsWith("@builtin:") ? ref.substring(9) : "win11";

        if ("win11".equals(style)) {
            switch (roleKey) {
                case "arrow": {
                    Bitmap b = renderWin11Arrow(S, Color.WHITE, Color.parseColor("#E6202020"), 1.8f);
                    return one(S, S, S * 0.14f, S * 0.10f, b);
                }
                case "hand": {
                    Bitmap b = renderWin11Hand(S);
                    return one(S, S, S * 0.30f, S * 0.14f, b);
                }
                case "text":
                    return one(S, S, S * 0.5f, S * 0.5f, renderIBeam(S, Color.WHITE, Color.BLACK));
                case "wait": {
                    int N = 12;
                    Bitmap[] frames = new Bitmap[N];
                    for (int i = 0; i < N; i++) frames[i] = renderSpinner(S, (360f / N) * i, Color.parseColor("#3B6DFF"), Color.parseColor("#DCE6FF"));
                    return new BuiltBitmaps(S, S, S * 0.5f, S * 0.5f, 75, frames);
                }
                case "crosshair":
                    return one(S, S, S * 0.5f, S * 0.5f, renderCrosshair(S, Color.WHITE, Color.BLACK));
                case "no_drop":
                    return one(S, S, S * 0.5f, S * 0.5f, renderProhibit(S, Color.parseColor("#EF4444"), Color.WHITE));
                case "all_scroll":
                    return one(S, S, S * 0.5f, S * 0.5f, renderMove(S, Color.WHITE, Color.BLACK));
                case "horiz_resize":
                    return one(S, S, S * 0.5f, S * 0.5f, renderResize(S, 0, Color.WHITE, Color.BLACK));
                case "vert_resize":
                    return one(S, S, S * 0.5f, S * 0.5f, renderResize(S, 90, Color.WHITE, Color.BLACK));
                // Android Canvas positive rotation is clockwise.
                // diag_resize_1 = SizeNESW / TYPE_TOP_RIGHT (NE-SW, "/") -> -45 (CCW)
                // diag_resize_2 = SizeNWSE / TYPE_TOP_LEFT  (NW-SE, "\") -> +45 (CW)
                case "diag_resize_1":
                    return one(S, S, S * 0.5f, S * 0.5f, renderResize(S, -45, Color.WHITE, Color.BLACK));
                case "diag_resize_2":
                    return one(S, S, S * 0.5f, S * 0.5f, renderResize(S, 45, Color.WHITE, Color.BLACK));
            }
            return null;
        }

        if ("classic".equals(style)) {
            switch (roleKey) {
                case "arrow":
                    return one(S, S, S * 0.12f, S * 0.08f, renderClassicArrow(S));
                case "text":
                    return one(S, S, S * 0.5f, S * 0.5f, renderIBeam(S, Color.WHITE, Color.BLACK));
                case "wait": {
                    int N = 8;
                    Bitmap[] frames = new Bitmap[N];
                    for (int i = 0; i < N; i++) frames[i] = renderHourglass(S, i * 45f);
                    return new BuiltBitmaps(S, S, S * 0.5f, S * 0.5f, 110, frames);
                }
                case "crosshair":
                    return one(S, S, S * 0.5f, S * 0.5f, renderCrosshair(S, Color.WHITE, Color.BLACK));
            }
            return null;
        }

        if ("dark".equals(style)) {
            switch (roleKey) {
                case "arrow":
                    return one(S, S, S * 0.14f, S * 0.10f, renderWin11Arrow(S, Color.parseColor("#202124"), Color.WHITE, 1.8f));
                case "text":
                    return one(S, S, S * 0.5f, S * 0.5f, renderIBeam(S, Color.BLACK, Color.WHITE));
                case "wait": {
                    int N = 12;
                    Bitmap[] frames = new Bitmap[N];
                    for (int i = 0; i < N; i++) frames[i] = renderSpinner(S, (360f / N) * i, Color.parseColor("#222222"), Color.parseColor("#888888"));
                    return new BuiltBitmaps(S, S, S * 0.5f, S * 0.5f, 80, frames);
                }
                case "hand": {
                    Bitmap b = renderWin11Hand(S);
                    // Tint dark for dark theme via PorterDuff
                    Bitmap dark = tint(b, Color.parseColor("#202124"));
                    return one(S, S, S * 0.30f, S * 0.14f, dark);
                }
            }
            return null;
        }

        if ("neon".equals(style)) {
            switch (roleKey) {
                case "arrow":
                    return one(S, S, S * 0.14f, S * 0.10f, renderWin11Arrow(S, Color.parseColor("#00F5FF"), Color.parseColor("#003B44"), 2.4f));
                case "wait": {
                    int N = 12;
                    Bitmap[] frames = new Bitmap[N];
                    for (int i = 0; i < N; i++) frames[i] = renderSpinner(S, (360f / N) * i, Color.parseColor("#00F5FF"), Color.parseColor("#0A3A40"));
                    return new BuiltBitmaps(S, S, S * 0.5f, S * 0.5f, 70, frames);
                }
                case "text":
                    return one(S, S, S * 0.5f, S * 0.5f, renderIBeam(S, Color.parseColor("#00F5FF"), Color.parseColor("#003B44")));
            }
        }
        return null;
    }

    private static BuiltBitmaps one(int w, int h, float hx, float hy, Bitmap b) {
        return new BuiltBitmaps(w, h, hx, hy, 0, new Bitmap[]{b});
    }

    private static Bitmap tint(Bitmap src, int color) {
        Bitmap out = src.copy(Bitmap.Config.ARGB_8888, true);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        // Preserve alpha shape: draw src in color
        Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
        sp.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
        c.drawBitmap(src, 0, 0, sp);
        return out;
    }

    private static Path arrowPath(float s) {
        Path p = new Path();
        // Normalized polygon of classic arrow (tip at 0.14, 0.1)
        float[][] pts = {
            {0.14f, 0.08f}, {0.14f, 0.80f}, {0.32f, 0.63f}, {0.46f, 0.92f},
            {0.60f, 0.85f}, {0.46f, 0.56f}, {0.70f, 0.56f}
        };
        p.moveTo(pts[0][0] * s, pts[0][1] * s);
        for (int i = 1; i < pts.length; i++) p.lineTo(pts[i][0] * s, pts[i][1] * s);
        p.close();
        return p;
    }

    private static Bitmap renderWin11Arrow(int S, int fill, int stroke, float strokeW) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillP.setColor(fill);
        Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokeP.setStyle(Paint.Style.STROKE);
        strokeP.setStrokeJoin(Paint.Join.ROUND);
        strokeP.setColor(stroke);
        strokeP.setStrokeWidth(Math.max(1.5f, S * 0.06f * (strokeW / 1.8f)));
        Path p = arrowPath(S * 0.92f);
        c.save();
        c.translate(S * 0.02f, S * 0.02f);
        c.drawPath(p, strokeP);
        c.drawPath(p, fillP);
        c.restore();
        return b;
    }

    private static Bitmap renderClassicArrow(int S) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Path p = arrowPath(S * 0.85f);
        Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(Math.max(2f, S * 0.13f));
        outline.setStrokeJoin(Paint.Join.MITER);
        outline.setColor(Color.BLACK);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.WHITE);
        c.save();
        c.translate(S * 0.03f, S * 0.02f);
        c.drawPath(p, outline);
        c.drawPath(p, fill);
        c.restore();
        return b;
    }

    private static Bitmap renderWin11Hand(int S) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(S * 0.065f);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setColor(Color.BLACK);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.WHITE);
        Path p = new Path();
        p.moveTo(0.28f * S, 0.18f * S);
        p.lineTo(0.40f * S, 0.18f * S);
        p.lineTo(0.40f * S, 0.45f * S);
        p.lineTo(0.50f * S, 0.44f * S);
        p.lineTo(0.72f * S, 0.50f * S);
        p.quadTo(0.82f * S, 0.54f * S, 0.80f * S, 0.68f * S);
        p.lineTo(0.75f * S, 0.90f * S);
        p.lineTo(0.34f * S, 0.90f * S);
        p.lineTo(0.24f * S, 0.72f * S);
        p.lineTo(0.16f * S, 0.60f * S);
        p.quadTo(0.14f * S, 0.50f * S, 0.22f * S, 0.48f * S);
        p.lineTo(0.28f * S, 0.54f * S);
        p.close();
        c.drawPath(p, stroke);
        c.drawPath(p, fill);
        return b;
    }

    private static Bitmap renderIBeam(int S, int inner, int outer) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint po = new Paint(Paint.ANTI_ALIAS_FLAG);
        po.setColor(outer);
        po.setStrokeWidth(Math.max(2f, S * 0.17f));
        po.setStrokeCap(Paint.Cap.ROUND);
        Paint pi = new Paint(Paint.ANTI_ALIAS_FLAG);
        pi.setColor(inner);
        pi.setStrokeWidth(Math.max(1f, S * 0.085f));
        pi.setStrokeCap(Paint.Cap.ROUND);
        float l = S * 0.24f, r = S * 0.76f, t = S * 0.14f, bt = S * 0.86f, mid = S * 0.5f;
        c.drawLine(l, t, r, t, po); c.drawLine(l, bt, r, bt, po); c.drawLine(mid, t, mid, bt, po);
        c.drawLine(l, t, r, t, pi); c.drawLine(l, bt, r, bt, pi); c.drawLine(mid, t, mid, bt, pi);
        return b;
    }

    private static Bitmap renderCrosshair(int S, int inner, int outer) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint po = new Paint(Paint.ANTI_ALIAS_FLAG);
        po.setColor(outer);
        po.setStrokeWidth(Math.max(3f, S * 0.20f));
        Paint pi = new Paint(Paint.ANTI_ALIAS_FLAG);
        pi.setColor(inner);
        pi.setStrokeWidth(Math.max(1.5f, S * 0.09f));
        float m = S * 0.5f, pad = S * 0.12f, gap = S * 0.12f;
        for (Paint p : new Paint[]{po, pi}) {
            c.drawLine(pad, m, m - gap, m, p);
            c.drawLine(m + gap, m, S - pad, m, p);
            c.drawLine(m, pad, m, m - gap, p);
            c.drawLine(m, m + gap, m, S - pad, p);
        }
        return b;
    }

    private static Bitmap renderProhibit(int S, int fill, int mark) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(fill);
        c.drawCircle(S * 0.5f, S * 0.5f, S * 0.42f, p);
        Paint w = new Paint(Paint.ANTI_ALIAS_FLAG);
        w.setColor(mark);
        w.setStrokeWidth(S * 0.12f);
        w.setStrokeCap(Paint.Cap.ROUND);
        float d = S * 0.26f;
        c.drawLine(S * 0.5f - d, S * 0.5f - d, S * 0.5f + d, S * 0.5f + d, w);
        return b;
    }

    private static Bitmap renderMove(int S, int fill, int stroke) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        for (int rot = 0; rot < 360; rot += 90) {
            c.save();
            c.rotate(rot, S * 0.5f, S * 0.5f);
            Path p = new Path();
            p.moveTo(S * 0.5f, S * 0.06f);
            p.lineTo(S * 0.70f, S * 0.28f);
            p.lineTo(S * 0.58f, S * 0.28f);
            p.lineTo(S * 0.58f, S * 0.5f);
            p.lineTo(S * 0.42f, S * 0.5f);
            p.lineTo(S * 0.42f, S * 0.28f);
            p.lineTo(S * 0.30f, S * 0.28f);
            p.close();
            Paint po = new Paint(Paint.ANTI_ALIAS_FLAG);
            po.setColor(stroke); po.setStyle(Paint.Style.STROKE); po.setStrokeWidth(S * 0.05f);
            Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG); pf.setColor(fill);
            c.drawPath(p, po); c.drawPath(p, pf);
            c.restore();
        }
        return b;
    }

    private static Bitmap renderResize(int S, float deg, int fill, int stroke) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.rotate(deg, S * 0.5f, S * 0.5f);
        Path p = new Path();
        p.moveTo(S * 0.10f, S * 0.5f);
        p.lineTo(S * 0.34f, S * 0.28f);
        p.lineTo(S * 0.34f, S * 0.43f);
        p.lineTo(S * 0.66f, S * 0.43f);
        p.lineTo(S * 0.66f, S * 0.28f);
        p.lineTo(S * 0.90f, S * 0.5f);
        p.lineTo(S * 0.66f, S * 0.72f);
        p.lineTo(S * 0.66f, S * 0.57f);
        p.lineTo(S * 0.34f, S * 0.57f);
        p.lineTo(S * 0.34f, S * 0.72f);
        p.close();
        Paint po = new Paint(Paint.ANTI_ALIAS_FLAG);
        po.setColor(stroke); po.setStyle(Paint.Style.STROKE); po.setStrokeWidth(S * 0.05f); po.setStrokeJoin(Paint.Join.ROUND);
        Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG); pf.setColor(fill);
        c.drawPath(p, po); c.drawPath(p, pf);
        return b;
    }

    private static Bitmap renderSpinner(int S, float angleDeg, int accent, int track) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        RectF oval = new RectF(S * 0.16f, S * 0.16f, S * 0.84f, S * 0.84f);
        Paint po = new Paint(Paint.ANTI_ALIAS_FLAG);
        po.setStyle(Paint.Style.STROKE);
        po.setStrokeWidth(S * 0.11f);
        po.setColor(track);
        c.drawArc(oval, 0, 360, false, po);
        Paint pa = new Paint(Paint.ANTI_ALIAS_FLAG);
        pa.setStyle(Paint.Style.STROKE);
        pa.setStrokeCap(Paint.Cap.ROUND);
        pa.setStrokeWidth(S * 0.11f);
        pa.setColor(accent);
        c.drawArc(oval, angleDeg - 90, 115, false, pa);
        return b;
    }

    private static Bitmap renderHourglass(int S, float rot) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.rotate(rot, S * 0.5f, S * 0.5f);
        Path p = new Path();
        p.moveTo(S * 0.28f, S * 0.16f); p.lineTo(S * 0.72f, S * 0.16f);
        p.lineTo(S * 0.54f, S * 0.5f); p.lineTo(S * 0.72f, S * 0.84f);
        p.lineTo(S * 0.28f, S * 0.84f); p.lineTo(S * 0.46f, S * 0.5f);
        p.close();
        Paint po = new Paint(Paint.ANTI_ALIAS_FLAG);
        po.setColor(Color.BLACK); po.setStyle(Paint.Style.STROKE); po.setStrokeWidth(S * 0.06f);
        Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG); pf.setColor(Color.WHITE);
        c.drawPath(p, pf); c.drawPath(p, po);
        return b;
    }

    /** Default overrides map populated when user selects a built-in theme. */
    public static Map<String, String> defaultOverrides(String ref) {
        Map<String, String> m = new LinkedHashMap<>();
        for (CursorRoles.Role r : CursorRoles.ROLES) {
            if (r.touchRelated) continue;
            // Built-in renders only defined roles; use a probe at 64px to check non-null without leaking bitmaps? No, probe via style name list.
            if (hasRole(ref, r.key)) m.put(r.key, "@builtin");
        }
        return m;
    }

    public static boolean hasRole(String ref, String roleKey) {
        if (ref.endsWith("classic")) {
            return "arrow".equals(roleKey) || "text".equals(roleKey) || "wait".equals(roleKey) || "crosshair".equals(roleKey);
        }
        if (ref.endsWith("dark")) {
            return "arrow".equals(roleKey) || "text".equals(roleKey) || "wait".equals(roleKey) || "hand".equals(roleKey);
        }
        if (ref.endsWith("neon")) {
            return "arrow".equals(roleKey) || "wait".equals(roleKey) || "text".equals(roleKey);
        }
        return render(ref, roleKey, 32) != null;
    }
}

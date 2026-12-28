package io.github.yg.cursorpack.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.yg.cursorpack.hook.HookEntry;
import io.github.yg.cursorpack.hook.PrefsPaths;
import io.github.yg.cursorpack.model.BuiltInThemes;
import io.github.yg.cursorpack.model.CursorConfig;
import io.github.yg.cursorpack.model.CursorRoles;
import io.github.yg.cursorpack.model.ThemeStore;
import io.github.yg.cursorpack.parser.AniCurParser;
import io.github.yg.cursorpack.parser.CursorImage;
import io.github.yg.cursorpack.parser.ThemePackImporter;

public class MainActivity extends Activity {
    private static final int REQ_ZIP = 1001;
    private static final int REQ_SINGLE = 1002;
    private static final int REQ_EXPORT = 1003;
    private static final String TAG_PKG = "io.github.yg.cursorpack";

    private CursorConfig config;
    private File themeRoot; // only used for legacy/custom external files
    private LinearLayout rootList;
    private TextView statusView;
    private CursorPreviewView previewView;
    private Spinner themeSpinner;
    private final List<String[]> themeOptions = new ArrayList<>();
    private boolean updatingSpinner = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, TextView> roleSourceLabels = new HashMap<>();
    private final Map<String, ImageView> roleIconViews = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        config = ThemeStore.loadSavedConfig(this);
        if (config == null) {
            config = new CursorConfig();
            config.themeRef = "@builtin:win11";
            config.themeName = BuiltInThemes.nameForRef(config.themeRef);
            config.overrides.putAll(BuiltInThemes.defaultOverrides(config.themeRef));
            save(false);
        }

        buildUi();
        refreshAll();
    }

    private void buildUi() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.parseColor("#F4F6FB"));

        // Header bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(Color.parseColor("#1A237E"));
        int pad = dp(16);
        header.setPadding(pad, dp(14), pad, dp(14));
        TextView title = new TextView(this);
        title.setText("澎湃指针工坊");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(null, 1);
        header.addView(title);
        statusView = new TextView(this);
        statusView.setTextColor(Color.parseColor("#C5CAE9"));
        statusView.setTextSize(12);
        statusView.setPadding(0, dp(4), 0, 0);
        header.addView(statusView);
        page.addView(header);

        ScrollView sv = new ScrollView(this);
        rootList = new LinearLayout(this);
        rootList.setOrientation(LinearLayout.VERTICAL);
        rootList.setPadding(dp(12), dp(10), dp(12), dp(40));
        sv.addView(rootList);
        page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(page);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(14));
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(10));
        c.setLayoutParams(lp);
        return c;
    }

    private TextView sectionTitle(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setTextColor(Color.parseColor("#1A237E"));
        t.setTypeface(null, 1);
        t.setPadding(0, 0, 0, dp(6));
        return t;
    }

    private Button btn(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setOnClickListener(l);
        return b;
    }

    private void refreshAll() {
        rootList.removeAllViews();
        roleSourceLabels.clear();
        roleIconViews.clear();

        // Activation status check: self-injection flag is reliable when LSPosed enabled module.
        boolean active = HookEntry.moduleLoadedInSelf;
        statusView.setText((active ? "✅ LSPosed 已注入模块进程（已激活）" : "⚠ 模块未注入自身进程（请在 LSPosed 中启用模块并勾选作用域）")
                + "  |  Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + ")");
        statusView.setTextColor(active ? Color.parseColor("#A5D6A7") : Color.parseColor("#FFD54F"));

        // Card 1: Activation & Scope guide
        LinearLayout c0 = card();
        c0.addView(sectionTitle("① LSPosed 激活与推荐应用"));
        TextView tip = new TextView(this);
        tip.setText("本模块已在清单声明推荐作用域 xposedscope = android（即「Android 系统 / system」）。\n"
                + "首次在 LSPosed 勾选启用本模块时，管理器会自动提示「选择推荐的应用？」——点「确定」即可自动勾选系统框架。\n"
                + "注意：首次勾选系统框架后 LSPosed 会提示需要重启一次才能注入 system_server；之后换主题、换样式、改热点无需重启。");
        tip.setTextSize(13);
        tip.setTextColor(Color.parseColor("#333333"));
        tip.setLineSpacing(dp(3), 1f);
        c0.addView(tip);
        LinearLayout row0 = new LinearLayout(this);
        row0.addView(btn("打开 LSPosed 管理器", new View.OnClickListener() {
            @Override public void onClick(View v) { openLsposed(); }
        }));
        row0.addView(btn("作用域详细说明", new View.OnClickListener() {
            @Override public void onClick(View v) { showScopeHelp(); }
        }));
        c0.addView(row0);
        rootList.addView(c0);

        // Card 2: Global switches & theme
        LinearLayout c1 = card();
        c1.addView(sectionTitle("② 主题与全局开关"));

        final CheckBox cbEnable = new CheckBox(this);
        cbEnable.setText("启用指针主题替换");
        cbEnable.setChecked(config.enabled);
        cbEnable.setOnCheckedChangeListener((b, checked) -> { config.enabled = checked; save(true); });
        c1.addView(cbEnable);

        final CheckBox cbArrow = new CheckBox(this);
        cbArrow.setText("启用箭头动画兜底（原生不播放默认箭头多帧，需软件切帧）");
        cbArrow.setTextSize(13);
        cbArrow.setChecked(config.arrowAnimFallback);
        cbArrow.setOnCheckedChangeListener((b, checked) -> { config.arrowAnimFallback = checked; save(true); });
        c1.addView(cbArrow);

        final CheckBox cbTouch = new CheckBox(this);
        cbTouch.setText("同时替换触控圆点/触控板悬停图标（默认关闭）");
        cbTouch.setTextSize(13);
        cbTouch.setChecked(config.touchIconsEnabled);
        cbTouch.setOnCheckedChangeListener((b, checked) -> { config.touchIconsEnabled = checked; save(true); });
        c1.addView(cbTouch);

        c1.addView(new TextView(this));
        TextView lblTheme = new TextView(this);
        lblTheme.setText("当前主题：");
        lblTheme.setTextSize(14);
        c1.addView(lblTheme);

        themeOptions.clear();
        for (BuiltInThemes.Entry e : BuiltInThemes.BUILTINS) themeOptions.add(new String[]{e.ref, e.name});
        List<String[]> custom = listCustomThemesFromPrefsDir();
        themeOptions.addAll(custom);

        List<String> names = new ArrayList<>();
        int selectedIdx = 0;
        for (int i = 0; i < themeOptions.size(); i++) {
            names.add(themeOptions.get(i)[1]);
            if (themeOptions.get(i)[0].equals(config.themeRef)) selectedIdx = i;
        }
        themeSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        themeSpinner.setAdapter(adapter);
        themeSpinner.setSelection(selectedIdx);
        updatingSpinner = true;
        ui.post(new Runnable() {
            @Override public void run() { updatingSpinner = false; }
        });
        themeSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (updatingSpinner) return;
                String ref = themeOptions.get(pos)[0];
                String name = themeOptions.get(pos)[1];
                if (ref.equals(config.themeRef)) return;
                config.themeRef = ref;
                config.themeName = name;
                config.overrides.clear();
                if (ref.startsWith("@builtin:")) {
                    config.overrides.putAll(BuiltInThemes.defaultOverrides(ref));
                } else {
                    // Load available roles from files in theme dir
                    File d = dirForThemeRef(ref);
                    if (d != null) {
                        for (CursorRoles.Role r : CursorRoles.ROLES) {
                            for (String ext : new String[]{".ani", ".cur"}) {
                                File f = new File(d, r.key + ext);
                                if (f.exists() && f.canRead()) { config.overrides.put(r.key, r.key + ext); break; }
                            }
                        }
                    }
                }
                save(true);
                refreshAll();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        c1.addView(themeSpinner);

        LinearLayout impRow = new LinearLayout(this);
        impRow.setOrientation(LinearLayout.HORIZONTAL);
        Button bZip = btn("导入 Windows 主题包 (.zip)", new View.OnClickListener() {
            @Override public void onClick(View v) { pickZip(); }
        });
        impRow.addView(bZip, new LinearLayout.LayoutParams(0, -2, 1f));
        Button bExport = btn("导出当前包", new View.OnClickListener() {
            @Override public void onClick(View v) { exportTheme(); }
        });
        LinearLayout.LayoutParams lpE = new LinearLayout.LayoutParams(0, -2, 0.55f);
        lpE.setMargins(dp(6), 0, 0, 0);
        impRow.addView(bExport, lpE);
        c1.addView(impRow);

        // Scale & speed sliders
        addSlider(c1, "大小倍率：" + String.format("%.2fx", config.scale), 30, 300, (int) (config.scale * 100), new OnVal() {
            @Override public void onVal(int v) {
                config.scale = v / 100f;
                save(true);
            }
        });
        addSlider(c1, "动画速度：" + String.format("%.2fx", config.speed), 20, 300, (int) (config.speed * 100), new OnVal() {
            @Override public void onVal(int v) {
                config.speed = v / 100f;
                save(true);
            }
        });
        rootList.addView(c1);

        // Card 3: Live preview
        LinearLayout c2 = card();
        LinearLayout pHead = new LinearLayout(this);
        pHead.setGravity(Gravity.CENTER_VERTICAL);
        pHead.addView(sectionTitle("③ 实时预览（红十字 = 点击热点）"), new LinearLayout.LayoutParams(0, -2, 1f));
        pHead.addView(btn("刷新预览", new View.OnClickListener() {
            @Override public void onClick(View v) { updatePreview(); }
        }));
        c2.addView(pHead);
        previewView = new CursorPreviewView(this);
        previewView.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(150)));
        c2.addView(previewView);
        TextView pNote = new TextView(this);
        pNote.setText("提示：预览区展示当前已覆盖的前 5 个角色（箭头/手/文本/等待/十字）。实机鼠标移动时默认箭头动画使用限帧软件切帧（≥90ms/帧），等待/手/文本等角色使用 Android 原生多帧动画。");
        pNote.setTextSize(12);
        pNote.setTextColor(Color.GRAY);
        c2.addView(pNote);
        rootList.addView(c2);

        // Card 4: Per-role customization
        LinearLayout c3 = card();
        c3.addView(sectionTitle("④ 光标角色逐项设置（22 鼠标角色 + 触控点）"));
        TextView rNote = new TextView(this);
        rNote.setText("未覆盖的角色保持系统原样。点「换图标」可单独导入 Windows .cur（静态）或 .ani（多帧动画）文件；点「热点」可微调对齐。");
        rNote.setTextSize(12);
        rNote.setTextColor(Color.parseColor("#555555"));
        rNote.setPadding(0, 0, 0, dp(6));
        c3.addView(rNote);

        for (final CursorRoles.Role r : CursorRoles.ROLES) {
            LinearLayout rr = new LinearLayout(this);
            rr.setOrientation(LinearLayout.HORIZONTAL);
            rr.setGravity(Gravity.CENTER_VERTICAL);
            rr.setPadding(0, dp(6), 0, dp(6));

            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(48), dp(48));
            ivLp.setMargins(0, 0, dp(10), 0);
            rr.addView(iv, ivLp);
            roleIconViews.put(r.key, iv);

            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            TextView nameT = new TextView(this);
            nameT.setText(r.label + (r.touchRelated ? "" : ""));
            nameT.setTextSize(14);
            nameT.setTypeface(null, 1);
            mid.addView(nameT);
            TextView srcT = new TextView(this);
            srcT.setTextSize(11);
            srcT.setTextColor(Color.parseColor("#666666"));
            srcT.setText(describeRoleSource(r.key));
            mid.addView(srcT);
            roleSourceLabels.put(r.key, srcT);
            rr.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

            Button bSwap = btn("换图标", new View.OnClickListener() {
                @Override public void onClick(View v) { pickSingleForRole(r.key); }
            });
            rr.addView(bSwap);
            Button bHot = btn("热点", new View.OnClickListener() {
                @Override public void onClick(View v) { showHotspotDialog(r); }
            });
            LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(-2, -2);
            lpB.setMargins(dp(4), 0, 0, 0);
            rr.addView(bHot, lpB);
            if (config.overrides.containsKey(r.key)) {
                Button bClr = btn("清", new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        config.overrides.remove(r.key);
                        config.hotspotOffsets.remove(r.key);
                        save(true);
                        refreshAll();
                    }
                });
                rr.addView(bClr, lpB);
            }
            c3.addView(rr);
        }
        rootList.addView(c3);
        updatePreview();
    }

    private interface OnVal { void onVal(int v); }

    private void addSlider(LinearLayout parent, String label, int min, int max, int cur, final OnVal cb) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, dp(8), 0, 0);
        parent.addView(t);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(cur - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) {
                    cb.onVal(p + min);
                    t.setText(label.split("：")[0] + "：" + String.format("%.2fx", (p + min) / 100f));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { refreshAllPreviewOnly(); }
        });
        parent.addView(sb);
    }

    private void refreshAllPreviewOnly() {
        updatePreview();
        updateRoleRows();
    }

    private void updateRoleRows() {
        for (CursorRoles.Role r : CursorRoles.ROLES) {
            TextView t = roleSourceLabels.get(r.key);
            if (t != null) t.setText(describeRoleSource(r.key));
            ImageView iv = roleIconViews.get(r.key);
            if (iv != null) iv.setImageBitmap(makeThumb(r.key));
        }
    }

    private Bitmap makeThumb(String key) {
        try {
            Bitmap[] frames = resolveRoleBitmaps(key);
            if (frames != null && frames.length > 0 && frames[0] != null) {
                Bitmap b = frames[0];
                if (b.getWidth() != dp(48) || b.getHeight() != dp(48)) {
                    Bitmap sq = Bitmap.createBitmap(dp(48), dp(48), Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas c = new android.graphics.Canvas(sq);
                    float ratio = Math.min((dp(40f)) / b.getWidth(), (dp(40f)) / b.getHeight());
                    int tw = Math.round(b.getWidth() * ratio), th = Math.round(b.getHeight() * ratio);
                    Bitmap s2 = Bitmap.createScaledBitmap(b, tw, th, true);
                    c.drawBitmap(s2, (dp(48) - tw) / 2f, (dp(48) - th) / 2f, null);
                    return sq;
                }
                return b;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private String describeRoleSource(String key) {
        String f = config.overrides.get(key);
        if (f == null) return "跟随系统默认";
        if ("@builtin".equals(f)) return "内置主题 · " + config.themeName;
        CursorImage img = readRoleCursorImage(key);
        if (img != null) {
            return (img.isAnimated() ? "动画 " + img.frameCount() + " 帧 / " + img.durationMs + "ms" : "静态光标")
                    + " · " + img.width + "×" + img.height + " · 热点(" + (int) img.hotSpotX + "," + (int) img.hotSpotY + ")";
        }
        return "已覆盖: " + f;
    }

    private void updatePreview() {
        if (previewView == null) return;
        String[] keys = {"arrow", "hand", "text", "wait", "crosshair"};
        List<CursorPreviewView.Model> list = new ArrayList<>();
        for (String k : keys) {
            CursorPreviewView.Model m = new CursorPreviewView.Model();
            try {
                String r = config.overrides.get(k);
                if (r == null) {
                    // Show system default icon bitmap for reference
                    PointerIconHolder pih = getSystemBitmap(k);
                    m.frames = pih.bitmaps;
                    m.hotX = pih.hx; m.hotY = pih.hy; m.durationMs = 100;
                } else {
                    Bitmap[] fs = resolveRoleBitmaps(k);
                    m.frames = fs;
                    if (fs != null && fs.length > 0) {
                        float[] h = hotspotForPreview(k, fs[0].getWidth(), fs[0].getHeight());
                        m.hotX = h[0]; m.hotY = h[1];
                    }
                    m.durationMs = previewDuration(k);
                }
            } catch (Throwable t) {
                m.frames = new Bitmap[]{makeThumb("arrow")};
                m.hotX = 8; m.hotY = 6; m.durationMs = 100;
            }
            if (m.frames != null && m.frames[0] != null) list.add(m);
        }
        previewView.setModels(list);
        updateRoleRows();
    }

    private static class PointerIconHolder { Bitmap[] bitmaps; float hx, hy; }

    private PointerIconHolder getSystemBitmap(String key) {
        PointerIconHolder h = new PointerIconHolder();
        int type = CursorRoles.BY_KEY.get(key).typeId;
        try {
            android.view.PointerIcon pi = android.view.PointerIcon.getSystemIcon(this, type);
            Bitmap pb = null;
            float hx0 = 0, hy0 = 0;
            if (pi != null) {
                java.lang.reflect.Field fb = pi.getClass().getDeclaredField("mBitmap"); fb.setAccessible(true);
                java.lang.reflect.Field fx = pi.getClass().getDeclaredField("mHotSpotX"); fx.setAccessible(true);
                java.lang.reflect.Field fy = pi.getClass().getDeclaredField("mHotSpotY"); fy.setAccessible(true);
                pb = (Bitmap) fb.get(pi);
                hx0 = fx.getFloat(pi);
                hy0 = fy.getFloat(pi);
            }
            if (pb != null) {
                h.bitmaps = new Bitmap[]{pb};
                h.hx = hx0;
                h.hy = hy0;
                return h;
            }
        } catch (Throwable ignored) {}
        BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render("@builtin:win11", key, dp(40));
        if (bb != null) { h.bitmaps = bb.frames; h.hx = bb.hx; h.hy = bb.hy; }
        return h;
    }

    private Bitmap[] resolveRoleBitmaps(String key) {
        String ref = config.overrides.get(key);
        if (ref == null) return null;
        if ("@builtin".equals(ref)) {
            String themeRef = config.themeRef.startsWith("@builtin:") ? config.themeRef : "@builtin:win11";
            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(themeRef, key, Math.round(dp(52) * config.scale));
            return bb != null ? bb.frames : null;
        }
        CursorImage img = readRoleCursorImage(key);
        if (img == null) return null;
        int tw = Math.max(16, Math.round(img.width * (dp(52) / 48f) * config.scale));
        int th = Math.max(16, Math.round(tw * ((float) img.height / img.width)));
        Bitmap[] out = new Bitmap[img.frameCount()];
        for (int i = 0; i < img.frameCount(); i++) {
            Bitmap b = Bitmap.createBitmap(img.frames[i], img.width, img.height, Bitmap.Config.ARGB_8888);
            if (b.getWidth() != tw || b.getHeight() != th) b = Bitmap.createScaledBitmap(b, tw, th, true);
            out[i] = b;
        }
        return out;
    }

    private float[] hotspotForPreview(String key, int w, int h) {
        String ref = config.overrides.get(key);
        float hx = w * 0.2f, hy = h * 0.2f;
        if (ref != null && !"@builtin".equals(ref)) {
            CursorImage img = readRoleCursorImage(key);
            if (img != null && img.width > 0) {
                float r = (float) w / img.width;
                hx = img.hotSpotX * r; hy = img.hotSpotY * r;
            }
        } else {
            String tref = config.themeRef.startsWith("@builtin:") ? config.themeRef : "@builtin:win11";
            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(tref, key, 64);
            if (bb != null) { hx = bb.hx * w / bb.w; hy = bb.hy * h / bb.h; }
        }
        float[] off = config.hotspotOffsets.get(key);
        if (off != null) { hx += off[0] * w; hy += off[1] * h; }
        return new float[]{Math.max(0, Math.min(w - 1f, hx)), Math.max(0, Math.min(h - 1f, hy))};
    }

    private int previewDuration(String key) {
        String ref = config.overrides.get(key);
        if ("@builtin".equals(ref)) {
            String tref = config.themeRef.startsWith("@builtin:") ? config.themeRef : "@builtin:win11";
            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(tref, key, 32);
            if (bb != null && bb.durationMs > 0) return Math.round(bb.durationMs / config.speed);
        } else {
            CursorImage img = readRoleCursorImage(key);
            if (img != null && img.durationMs > 0) return Math.max(30, Math.round(img.durationMs / config.speed));
        }
        return 90;
    }

    private CursorImage readRoleCursorImage(String key) {
        String ref = config.overrides.get(key);
        if (ref == null || "@builtin".equals(ref)) return null;
        File d = dirForThemeRef(config.themeRef);
        if (d == null) return null;
        File f = new File(d, ref);
        if (!f.isFile()) {
            // role default name fallback
            for (String ext : new String[]{".ani", ".cur"}) {
                File cand = new File(d, key + ext);
                if (cand.isFile()) { f = cand; break; }
            }
        }
        if (!f.isFile()) return null;
        try {
            return AniCurParser.parse(ThemeStore.readFile(f));
        } catch (Throwable t) { return null; }
    }

    private void showHotspotDialog(final CursorRoles.Role role) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final TextView info = new TextView(this);
        float[] off = config.hotspotOffsets.get(role.key);
        final float curX = off != null ? off[0] : 0f, curY = off != null ? off[1] : 0f;
        info.setText(String.format("水平偏移: %.2f%%（右正左负）\n垂直偏移: %.2f%%（下正上负）\n（相对图标宽度/高度的比例偏移）", curX * 100, curY * 100));
        box.addView(info);

        final EditText etX = new EditText(this);
        etX.setHint("水平偏移百分比，如 0");
        etX.setText(String.format("%.2f", curX * 100));
        box.addView(etX);
        final EditText etY = new EditText(this);
        etY.setHint("垂直偏移百分比，如 0");
        etY.setText(String.format("%.2f", curY * 100));
        box.addView(etY);

        new AlertDialog.Builder(this)
            .setTitle(role.label + " - 热点微调")
            .setView(box)
            .setPositiveButton("保存", (d, w) -> {
                try {
                    float nx = Float.parseFloat(etX.getText().toString().trim()) / 100f;
                    float ny = Float.parseFloat(etY.getText().toString().trim()) / 100f;
                    config.hotspotOffsets.put(role.key, new float[]{nx, ny});
                    save(true);
                    refreshAllPreviewOnly();
                    toast("已保存热点微调");
                } catch (Exception e) { toast("数字格式错误"); }
            })
            .setNeutralButton("重置", (d, w) -> {
                config.hotspotOffsets.remove(role.key);
                save(true);
                refreshAllPreviewOnly();
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private void showScopeHelp() {
        new AlertDialog.Builder(this)
            .setTitle("为什么作用域勾「Android 系统」就够了？")
            .setMessage("鼠标指针的最终绘制由系统底层（system_server 的 InputManagerService / PointerChoreographer）完成，与具体某个 App 无关。\n\n"
                    + "本模块只在 system_server 内替换系统光标资源，并声明了 xposedscope 推荐列表。LSPosed 首次启用时会询问「选择推荐的应用？」——推荐项里就已经包含 Android 系统（显示为「系统框架」）。\n\n"
                    + "不需要勾选「系统界面」或全部应用，勾选越多越拖慢开机。")
            .setPositiveButton("知道了", null)
            .show();
    }

    private void openLsposed() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage("org.lsposed.manager");
            if (i != null) { startActivity(i); return; }
        } catch (Throwable ignored) {}
        try {
            startActivity(new Intent("org.lsposed.manager.OPEN_MANAGER"));
        } catch (Throwable t) {
            toast("未找到 LSPosed 管理器，请手动打开 LSPosed");
        }
    }

    // ===================== File Import / Export =====================

    private void pickZip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        String[] types = {"application/zip", "application/x-zip-compressed", "application/octet-stream"};
        i.putExtra(Intent.EXTRA_MIME_TYPES, types);
        try { startActivityForResult(i, REQ_ZIP); } catch (Exception e) { toast("无法打开文件选择器"); }
    }

    private void pickSingleForRole(String roleKey) {
        pendingSingleRole = roleKey;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/x-win-bitmap", "application/octet-stream", "image/png"});
        startActivityForResult(i, REQ_SINGLE);
    }

    private String pendingSingleRole;

    private void exportTheme() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, "MyCursorTheme.zip");
        startActivityForResult(i, REQ_EXPORT);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_ZIP) handleImportZip(uri);
        else if (requestCode == REQ_SINGLE) handleImportSingle(uri, pendingSingleRole);
        else if (requestCode == REQ_EXPORT) handleExport(uri);
    }

    private void handleImportZip(final Uri uri) {
        toast("正在解析主题包…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    InputStream raw = getContentResolver().openInputStream(uri);
                    String displayName = queryDisplayName(uri);
                    final String id = "t" + System.currentTimeMillis() % 100000000L;
                    File dest = new File(PrefsPaths.ctFilesRoot(MainActivity.this), id);
                    ThemePackImporter.ImportResult r;
                    try {
                        r = ThemePackImporter.importZip(raw, dest);
                    } finally {
                        if (raw != null) raw.close();
                    }
                    String title = (r.packName != null && !r.packName.isEmpty()) ? r.packName : displayName;
                    PrefsPathsWriteName(dest, title);
                    final String ref = ThemeStore.makeCustomRef(id);
                    final Map<String, String> ov = new LinkedHashMap<>();
                    for (Map.Entry<String, String> e : r.roleToFileName.entrySet()) {
                        ov.put(e.getKey(), e.getValue());
                    }
                    final int matched = r.matchedCount;
                    final List<String> warnings = r.warnings;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            config.themeRef = ref;
                            config.themeName = title;
                            config.enabled = true;
                            config.overrides.clear();
                            config.overrides.putAll(ov);
                            save(true);
                            refreshAll();
                            toast("导入成功：" + matched + " 个光标角色");
                            if (!warnings.isEmpty()) {
                                new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("部分文件提示")
                                    .setMessage(android.text.TextUtils.join("\n", warnings))
                                    .setPositiveButton("好", null).show();
                            }
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override public void run() { toast("导入失败：" + t.getMessage()); }
                    });
                }
            }
        }).start();
    }

    private static void PrefsPathsWriteName(File dir, String name) {
        try {
            FileOutputStream fos = new FileOutputStream(new File(dir, "name.txt"));
            fos.write(name.getBytes(StandardCharsets.UTF_8));
            fos.close();
            // Ensure readable perms on all files
            chmodTree(dir, 0755, 0644);
        } catch (Throwable ignored) {}
    }

    private static void chmodTree(File f, int dmode, int fmode) {
        try {
            if (f.isDirectory()) {
                android.system.Os.chmod(f.getAbsolutePath(), dmode);
                File[] kids = f.listFiles();
                if (kids != null) for (File k : kids) chmodTree(k, dmode, fmode);
            } else {
                android.system.Os.chmod(f.getAbsolutePath(), fmode);
            }
        } catch (Throwable ignored) {}
    }

    private void handleImportSingle(Uri uri, final String roleKey) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            byte[] bytes = ThemeStore.readAllBytes(in);
            if (in != null) in.close();
            // If PNG given, wrap into CursorImage via decode and write PNG? Keep native format for cur/ani:
            final Bitmap bDecoded;
            final CursorImage img;
            if (bytes.length > 4 && bytes[0] == (byte)0x89 && bytes[1] == 'P') {
                Bitmap b = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (b == null) { toast("PNG 解码失败"); return; }
                bDecoded = b;
                int w = b.getWidth(), h = b.getHeight();
                int[] px = new int[w * h];
                b.getPixels(px, 0, w, 0, 0, w, h);
                img = new CursorImage(w, h, w * 0.1f, h * 0.1f, 0, new int[][]{px});
            } else {
                // Parse validates format now and gives early error feedback
                final CursorImage parsed = AniCurParser.parse(bytes);
                saveSingleBytesToManualTheme(roleKey, bytes, parsed.isAnimated());
                return;
            }
            Bitmap b = bDecoded;
            // PNG static path: save PNG file and mark overrides with png
            File dir = new File(PrefsPaths.ctFilesRoot(this), "manual");
            dir.mkdirs();
            File out = new File(dir, roleKey + ".png");
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(bytes); fos.close();
            config.overrides.put(roleKey, roleKey + ".png");
            // Note: PNG support in HookEntry via AniCurParser won't read .png; convert PNG to CUR bytes now!
            byte[] curBytes = pngToCurBytes(b);
            out = new File(dir, roleKey + ".cur");
            fos = new FileOutputStream(out); fos.write(curBytes); fos.close();
            config.overrides.put(roleKey, roleKey + ".cur");
            config.themeRef = ThemeStore.makeCustomRef("manual");
            config.themeName = "自定义混搭";
            save(true);
            refreshAll();
            toast("已替换 " + roleKey);
        } catch (final Throwable t) {
            toast("导入失败: " + t.getMessage());
        }
    }

    private void saveSingleBytesToManualTheme(String roleKey, byte[] bytes, boolean isAni) throws Exception {
        File dir = new File(PrefsPaths.ctFilesRoot(this), "manual");
        dir.mkdirs();
        for (String ext : new String[]{".ani", ".cur", ".png"}) new File(dir, roleKey + ext).delete();
        String ext = isAni ? ".ani" : ".cur";
        File out = new File(dir, roleKey + ext);
        FileOutputStream fos = new FileOutputStream(out);
        fos.write(bytes); fos.close();
        // If themeRef isn't manual, we copy existing overrides into manual so mixed customizations keep working
        if (!("@custom:manual").equals(config.themeRef)) {
            File oldDir = dirForThemeRef(config.themeRef);
            if (oldDir != null && oldDir.isDirectory() && !oldDir.getAbsolutePath().equals(dir.getAbsolutePath())) {
                File[] kids = oldDir.listFiles();
                if (kids != null) for (File k : kids) {
                    if (k.isFile() && !k.getName().equals("name.txt")) {
                        java.nio.file.Files.copy(k.toPath(), new File(dir, k.getName()).toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            Map<String, String> kept = new HashMap<>(config.overrides);
            config.themeRef = ThemeStore.makeCustomRef("manual");
            config.themeName = "自定义混搭";
            config.overrides.clear();
            config.overrides.putAll(kept);
        }
        config.overrides.put(roleKey, roleKey + ext);
        config.enabled = true;
        save(true);
        chmodTree(PrefsPaths.ctFilesRoot(this), 0755, 0644);
        refreshAll();
        toast("已应用自定义光标：" + (isAni ? "动态 .ani" : "静态 .cur"));
    }

    private static byte[] pngToCurBytes(Bitmap b) throws IOException {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int andStride = ((w + 31) / 32) * 4;
        java.io.ByteArrayOutputStream xor = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream and = new java.io.ByteArrayOutputStream();
        for (int y = h - 1; y >= 0; y--) {
            for (int x = 0; x < w; x++) {
                int p = px[y * w + x];
                xor.write(p & 0xff);
                xor.write((p >> 8) & 0xff);
                xor.write((p >> 16) & 0xff);
                xor.write((p >> 24) & 0xff);
            }
            for (int x = 0; x < andStride; x++) and.write(0);
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream d = new java.io.DataOutputStream(out);
        // Little-endian writer helper
        writeLE16(out, 0); writeLE16(out, 2); writeLE16(out, 1);
        out.write(w % 256); out.write(h % 256); out.write(0); out.write(0);
        writeLE16(out, Math.round(w * 0.1f)); writeLE16(out, Math.round(h * 0.1f));
        writeLE32(out, 40 + xor.size() + and.size());
        writeLE32(out, 6 + 16);
        writeLE32(out, 40); writeLE32(out, w); writeLE32(out, h * 2);
        writeLE16(out, 1); writeLE16(out, 32); writeLE32(out, 0);
        writeLE32(out, xor.size() + and.size());
        writeLE32(out, 0); writeLE32(out, 0); writeLE32(out, 0); writeLE32(out, 0);
        out.write(xor.toByteArray()); out.write(and.toByteArray());
        return out.toByteArray();
    }
    private static void writeLE16(java.io.ByteArrayOutputStream o, int v) { o.write(v & 0xff); o.write((v >> 8) & 0xff); }
    private static void writeLE32(java.io.ByteArrayOutputStream o, int v) {
        o.write(v & 0xff); o.write((v >> 8) & 0xff); o.write((v >> 16) & 0xff); o.write((v >> 24) & 0xff);
    }

    private void handleExport(final Uri outUri) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    OutputStream os = getContentResolver().openOutputStream(outUri);
                    ZipOutputStream zos = new ZipOutputStream(os);
                    StringBuilder inf = new StringBuilder("[Version]\r\nsignature=\"$CHICAGO$\"\r\n\r\n[Scheme.Cur]\r\n");
                    String[][] pairs = {{"Arrow", "arrow"}, {"Hand", "hand"}, {"IBeam", "text"}, {"Wait", "wait"},
                            {"Crosshair", "crosshair"}, {"Help", "help"}, {"No", "no_drop"}, {"SizeAll", "all_scroll"},
                            {"SizeWE", "horiz_resize"}, {"SizeNS", "vert_resize"}};
                    String folder = "CursorPack";
                    StringBuilder body = new StringBuilder();
                    for (String[] p : pairs) {
                        String fn = config.overrides.get(p[1]);
                        File d = dirForThemeRef(config.themeRef);
                        if (fn != null && !"@builtin".equals(fn) && d != null) {
                            File f = new File(d, fn);
                            if (f.isFile()) {
                                String ext = fn.endsWith(".ani") ? ".ani" : ".cur";
                                String entryName = folder + "/" + p[0] + ext;
                                zos.putNextEntry(new ZipEntry(entryName));
                                zos.write(ThemeStore.readFile(f));
                                zos.closeEntry();
                                body.append(p[0]).append(" = ").append(p[0]).append(ext).append("\r\n");
                            }
                        }
                    }
                    StringBuilder finalInf = new StringBuilder();
                    finalInf.append("[Version]\r\nsignature=\"$CHICAGO$\"\r\n\r\n[DefaultInstall]\r\nCopyFiles = Scheme.Cur\r\n\r\n[Scheme.Cur]\r\n")
                            .append(body);
                    ByteArrayOutputStream infOut = new ByteArrayOutputStream();
                    infOut.write(0xFF); infOut.write(0xFE);
                    infOut.write(finalInf.toString().getBytes(StandardCharsets.UTF_16LE));
                    zos.putNextEntry(new ZipEntry(folder + "/Install.inf"));
                    zos.write(infOut.toByteArray());
                    zos.closeEntry();
                    zos.finish();
                    zos.close();
                    ui.post(new Runnable() {
                        @Override public void run() { toast("主题包已导出"); }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override public void run() { toast("导出失败: " + e.getMessage()); }
                    });
                }
            }
        }).start();
    }

    // ===================== Persistence Helpers =====================

    private List<String[]> listCustomThemesFromPrefsDir() {
        List<String[]> out = new ArrayList<>();
        File root = PrefsPaths.ctFilesRoot(this);
        File[] dirs = root.listFiles();
        if (dirs != null) {
            java.util.Arrays.sort(dirs);
            for (File d : dirs) {
                if (!d.isDirectory() || d.getName().equals("manual")) continue;
                String name = d.getName();
                File meta = new File(d, "name.txt");
                try {
                    if (meta.exists()) {
                        byte[] b = new byte[(int) Math.min(256, meta.length())];
                        FileInputStream fis = new FileInputStream(meta);
                        int n = fis.read(b); fis.close();
                        if (n > 0) name = new String(b, 0, n, StandardCharsets.UTF_8);
                    }
                } catch (Throwable ignored) {}
                out.add(new String[]{ThemeStore.makeCustomRef(d.getName()), name});
            }
        }
        boolean hasManual = new File(root, "manual").isDirectory();
        if (hasManual) out.add(new String[]{ThemeStore.makeCustomRef("manual"), "自定义混搭（手动挑选）"});
        return out;
    }

    private File dirForThemeRef(String ref) {
        if (ref == null || ref.startsWith("@builtin:")) return null;
        File ctRoot = PrefsPaths.ctFilesRoot(this);
        if (ref.startsWith("@custom:")) return new File(ctRoot, ref.substring(8));
        if (ref.startsWith("/")) return new File(ref);
        return new File(ctRoot, ref.replaceAll("[^a-zA-Z0-9_-]", "_"));
    }

    private void save(boolean relax) {
        config.enabled = config.enabled;
        ThemeStore.saveConfig(this, config, false);
        // Ensure theme root dir and prefs XML are readable by system_server (uid 1000)
        try {
            File pd = PrefsPaths.prefsDir(this);
            pd.setReadable(true, false);
            pd.setExecutable(true, false);
            try { android.system.Os.chmod(pd.getAbsolutePath(), 0711); } catch (Throwable ignored) {}
            File pf = ThemeStore.getPrefsFile(this);
            if (pf != null && pf.exists()) {
                pf.setReadable(true, false);
                try { android.system.Os.chmod(pf.getAbsolutePath(), 0644); } catch (Throwable ignored) {}
            }
            chmodTree(PrefsPaths.ctFilesRoot(this), 0755, 0644);
        } catch (Throwable ignored) {}
    }

    private String queryDisplayName(Uri uri) {
        try {
            android.database.Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null) return n;
                    }
                } finally { c.close(); }
            }
        } catch (Throwable ignored) {}
        return uri.getLastPathSegment();
    }

    private void toast(String msg) { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}

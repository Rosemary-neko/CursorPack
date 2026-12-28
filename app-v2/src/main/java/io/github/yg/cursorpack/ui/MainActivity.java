package io.github.yg.cursorpack.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import io.github.yg.cursorpack.model.ModuleStatus;
import io.github.yg.cursorpack.model.BuiltInThemes;
import io.github.yg.cursorpack.model.CursorConfig;
import io.github.yg.cursorpack.model.CursorRoles;
import io.github.yg.cursorpack.parser.AniCurParser;
import io.github.yg.cursorpack.parser.CursorImage;
import io.github.yg.cursorpack.parser.ThemePackImporter;

public class MainActivity extends Activity {
    private static final int REQ_ZIP = 1001;
    private static final int REQ_SINGLE = 1002;
    private static final int REQ_EXPORT = 1003;
    private static final int REQ_EXPORT_NATIVE = 1004;

    private RemoteStore store;
    private CursorConfig config;
    private int cPrimary, cOnPrimary, cPrimaryContainer, cOnPrimaryContainer;
    private int cSurface, cSurfaceVariant, cOutline, cOnSurface, cOnSurfaceVariant, cBackground;
    private int cTertiaryContainer, cOnTertiaryContainer, cError;
    private boolean dark;
    private LinearLayout rootList;
    private TextView statusView;
    private CursorPreviewView previewView;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService saveExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean throttledSavePending = false;
    private boolean previewImagesLoading = false;
    private final java.util.Set<String> previewImageFailed = new java.util.HashSet<>();
    private int previewGeneration = 0;
    private final Runnable throttledSaveRunnable = new Runnable() {
        @Override public void run() {
            throttledSavePending = false;
            saveAsync();
        }
    };
    private final Map<String, TextView> roleLabels = new HashMap<>();
    private final Map<String, ImageView> roleIcons = new HashMap<>();
    private String pendingSingleRole;
    private boolean spinnerGuard = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            store = new RemoteStore(getFilesDir());
            config = store.loadConfig();
            if (config.overrides.isEmpty() && config.themeRef.startsWith("@builtin:")) {
                config.overrides.putAll(BuiltInThemes.defaultOverrides(config.themeRef));
            }
            registerServiceListener();
            initMaterialPalette();
            buildUi();
            refreshAll();
        } catch (Throwable t) {
            TextView tv = new TextView(this);
            tv.setText("界面初始化异常：" + t);
            setContentView(tv);
            t.printStackTrace();
        }
    }

    private void registerServiceListener() {
        try {
            // Ensure our XposedProvider is instantiated; lspd watches provider start to push binder
            getContentResolver().call(Uri.parse("content://io.github.yg.cursorpack.XposedService"), "ping", null, null);
        } catch (Throwable ignored) {}
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override public void onServiceBind(XposedService service) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            store.setService(service);
                            try {
                                config = store.loadConfig();
                                refreshAll();
                            } catch (Throwable t) { toast("读取远端配置出错: " + t.getMessage()); }
                        }
                    });
                }
                @Override public void onServiceDied(XposedService service) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            store.setService(null);
                            updateStatusOnly();
                        }
                    });
                }
            });
        } catch (Throwable t) {
            toast("注册 LSPosed 服务监听失败: " + t.getMessage());
        }
    }

    private void updateStatusOnly() {
        if (statusView == null) return;
        boolean active = ModuleStatus.moduleLoadedInSelf;
        if (store != null && store.isReady()) {
            statusView.setText("● 已激活 · 保存后立即生效");
            statusView.setTextColor(0xFF1B7F3B);
            statusView.setBackground(rounded(0xFFD7F5DD, 100));
        } else if (active) {
            statusView.setText("● 已注入，正在连接远程服务…");
            statusView.setTextColor(0xFF1B7F3B);
            statusView.setBackground(rounded(0xFFD7F5DD, 100));
        } else {
            statusView.setText("● 未激活 · 请启用模块并勾选系统框架");
            statusView.setTextColor(0xFFB3261E);
            statusView.setBackground(rounded(0xFFFFDAD6, 100));
        }
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        GradientDrawable bg = rounded(cSurface, 20);
        bg.setStroke(dp(1), 0x1F000000);
        c.setBackground(bg);
        c.setElevation(dp(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(16));
        c.setLayoutParams(lp);
        return c;
    }

    private TextView sectionTitle(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setTextColor(cOnPrimaryContainer);
        t.setTypeface(null, 1);
        t.setPadding(0, 0, 0, dp(12));
        return t;
    }

    private Button btn(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setTextColor(cOnPrimaryContainer);
        b.setBackground(rounded(cPrimaryContainer, 100));
        b.setElevation(0);
        b.setStateListAnimator(null);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setOnClickListener(l);
        applyRipple(b, 0x33000000);
        return b;
    }

    private Button primaryBtn(String text, View.OnClickListener l) {
        Button b = btn(text, l);
        b.setTextColor(cOnPrimary);
        b.setBackground(rounded(cPrimary, 100));
        applyRipple(b, 0x33FFFFFF);
        return b;
    }

    /** Material 3 + Material You: take dynamic colors from the current system wallpaper. */
    private void initMaterialPalette() {
        try {
            cBackground = resColor("system_neutral1_10", 0xFFF7F9FC);
            cSurface = resColor("system_neutral1_0", 0xFFFFFFFF);
            cSurfaceVariant = resColor("system_neutral2_100", 0xFFE7EAF0);
            cOnSurface = resColor("system_neutral1_900", 0xFF1B1D21);
            cOnSurfaceVariant = resColor("system_neutral2_700", 0xFF5A5F68);
            cOutline = resColor("system_neutral2_500", 0xFF9AA0A8);
            cPrimary = resColor("system_accent1_600", 0xFF3F51B5);
            cOnPrimary = resColor("system_accent1_0", 0xFFFFFFFF);
            cPrimaryContainer = resColor("system_accent1_100", 0xFFDDE1FF);
            cOnPrimaryContainer = resColor("system_accent1_900", 0xFF1A237E);
            cTertiaryContainer = resColor("system_accent3_100", 0xFFE6E0F5);
            cOnTertiaryContainer = resColor("system_accent3_900", 0xFF2D2A3D);
            cError = resColor("system_error_600", 0xFFBA1A1A);
            dark = false;
        } catch (Throwable t) {
            cBackground = 0xFFF4F6FB; cSurface = 0xFFFFFFFF; cSurfaceVariant = 0xFFE8EBF2;
            cOnSurface = 0xFF1B1D21; cOnSurfaceVariant = 0xFF5A5F68; cOutline = 0xFF9AA0A8;
            cPrimary = 0xFF3F51B5; cOnPrimary = 0xFFFFFFFF; cPrimaryContainer = 0xFFDDE1FF;
            cOnPrimaryContainer = 0xFF1A237E; cTertiaryContainer = 0xFFE6E0F5;
            cOnTertiaryContainer = 0xFF2D2A3D; cError = 0xFFBA1A1A;
        }
    }

    private int resColor(String name, int fallback) {
        try {
            int id = getResources().getIdentifier(name, "color", "android");
            if (id != 0) return getColor(id);
        } catch (Throwable ignored) {}
        return fallback;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private void applyRipple(View v, int rippleColor) {
        GradientDrawable content = (GradientDrawable) v.getBackground();
        if (content != null) {
            try {
                v.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null));
            } catch (Throwable ignored) {}
        }
    }

    private void buildUi() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(cBackground);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(cBackground);
        header.setPadding(dp(24), dp(24), dp(24), dp(14));
        TextView title = new TextView(this);
        title.setText("光标工坊");
        title.setTextColor(cOnSurface);
        title.setTextSize(28);
        title.setTypeface(null, 1);
        header.addView(title);
        TextView sub = new TextView(this);
        sub.setText("CursorPack · 鼠标指针主题");
        sub.setTextColor(cOnSurfaceVariant);
        sub.setTextSize(13);
        sub.setPadding(0, dp(4), 0, dp(10));
        header.addView(sub);
        statusView = new TextView(this);
        statusView.setTextSize(12);
        statusView.setPadding(dp(14), dp(8), dp(14), dp(8));
        header.addView(statusView);
        page.addView(header);

        ScrollView sv = new ScrollView(this);
        rootList = new LinearLayout(this);
        rootList.setOrientation(LinearLayout.VERTICAL);
        rootList.setPadding(dp(16), dp(14), dp(16), dp(56));
        sv.addView(rootList);
        page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(page);
    }

    private void refreshAll() {
        rootList.removeAllViews();
        roleLabels.clear();
        roleIcons.clear();
        updateStatusOnly();

        // Card 1: scope & LSPosed
        LinearLayout c0 = card();
        c0.addView(sectionTitle("① LSPosed 作用域与生效说明"));
        LinearLayout r0 = new LinearLayout(this);
        LinearLayout.LayoutParams lpB0 = new LinearLayout.LayoutParams(-2, -2);
        lpB0.setMargins(0, 0, dp(10), 0);
        r0.addView(btn("打开 LSPosed", new View.OnClickListener() {
            @Override public void onClick(View v) { openLsposed(); }
        }), lpB0);
        r0.addView(btn("请求勾选系统框架", new View.OnClickListener() {
            @Override public void onClick(View v) { requestScopeSystem(); }
        }));
        LinearLayout.LayoutParams r0Lp = new LinearLayout.LayoutParams(-1, -2);
        r0Lp.setMargins(0, dp(4), 0, dp(8));
        c0.addView(r0, r0Lp);

        LinearLayout rRoot = new LinearLayout(this);
        rRoot.setOrientation(LinearLayout.HORIZONTAL);
        rRoot.addView(btn("检测 Root", new View.OnClickListener() {
            @Override public void onClick(View v) { runRoot("id", "Root 可用"); }
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams lpRoot = new LinearLayout.LayoutParams(0, -2, 1.2f);
        lpRoot.setMargins(dp(10), 0, 0, 0);
        rRoot.addView(btn("重启系统界面(Root)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirmRootAction("重启系统界面",
                        "将用 Root 杀死 com.android.systemui 进程，系统界面会自动重启。\n注意：鼠标指针由 system_server 绘制，重启系统界面不会改变指针，只用于界面刷新。",
                        "kill -9 $(pidof com.android.systemui)", "已发送重启系统界面命令");
            }
        }), lpRoot);
        LinearLayout.LayoutParams lpRoot2 = new LinearLayout.LayoutParams(0, -2, 1.4f);
        lpRoot2.setMargins(dp(10), 0, 0, 0);
        rRoot.addView(btn("软重启system_server(Root)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirmRootAction("软重启 system_server",
                        "将用 Root 杀死 system_server 进程，系统会自动软重启（黑屏几秒到十几秒）。\nLSPosed 会重新注入模块，鼠标指针主题随之生效。需要 Root 权限。",
                        "kill -9 $(pidof system_server)", "已发送软重启 system_server 命令");
            }
        }), lpRoot2);
        LinearLayout.LayoutParams rRootLp = new LinearLayout.LayoutParams(-1, -2);
        rRootLp.setMargins(0, 0, 0, dp(10));
        c0.addView(rRoot, rRootLp);

        LinearLayout rReboot = new LinearLayout(this);
        rReboot.addView(primaryBtn("重启手机(Root)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirmRootAction("重启手机",
                        "将用 Root 执行 reboot，完整重启手机。重启后 LSPosed 会注入 system_server，主题生效。",
                        "reboot", "已发送重启命令");
            }
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        c0.addView(rReboot);
        rootList.addView(c0);

        // Card 2: switches & themes
        LinearLayout c1 = card();
        c1.addView(sectionTitle("② 主题与全局开关"));
        final CheckBox cbEnable = new CheckBox(this);
        cbEnable.setText("启用指针主题替换");
        cbEnable.setTextColor(cOnSurface);
        cbEnable.setButtonTintList(ColorStateList.valueOf(cPrimary));
        cbEnable.setChecked(config.enabled);
        cbEnable.setOnCheckedChangeListener((b, chk) -> {
            config.enabled = chk;
            saveAsync();
        });
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(-1, -2);
        cbLp.setMargins(0, dp(4), 0, dp(4));
        c1.addView(cbEnable, cbLp);

        final CheckBox cbArrow = new CheckBox(this);
        cbArrow.setText("启用箭头动画兜底（原生不播默认箭头动画，用软件切帧）");
        cbArrow.setTextSize(13);
        cbArrow.setTextColor(cOnSurface);
        cbArrow.setButtonTintList(ColorStateList.valueOf(cPrimary));
        cbArrow.setChecked(config.arrowAnimFallback);
        cbArrow.setOnCheckedChangeListener((b, chk) -> { config.arrowAnimFallback = chk; saveAsync(); });
        c1.addView(cbArrow, new LinearLayout.LayoutParams(-1, -2));

        final CheckBox cbTouch = new CheckBox(this);
        cbTouch.setText("同时替换触控圆点/触控板悬停点（默认关）");
        cbTouch.setTextSize(13);
        cbTouch.setTextColor(cOnSurface);
        cbTouch.setButtonTintList(ColorStateList.valueOf(cPrimary));
        cbTouch.setChecked(config.touchIconsEnabled);
        cbTouch.setOnCheckedChangeListener((b, chk) -> { config.touchIconsEnabled = chk; saveAsync(); });
        c1.addView(cbTouch, new LinearLayout.LayoutParams(-1, -2));

        TextView lbl = new TextView(this);
        lbl.setText("内置预设主题：");
        lbl.setTextSize(14);
        lbl.setPadding(0, dp(12), 0, dp(4));
        c1.addView(lbl);

        List<String> names = new ArrayList<>();
        int sel = 0;
        for (int i = 0; i < BuiltInThemes.BUILTINS.length; i++) {
            names.add(BuiltInThemes.BUILTINS[i].name);
            if (BuiltInThemes.BUILTINS[i].ref.equals(config.themeRef)) sel = i;
        }
        final Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setBackground(rounded(cSurfaceVariant, 12));
        sp.setMinimumHeight(dp(48));
        sp.setPadding(dp(8), dp(4), dp(8), dp(4));
        sp.setSelection(sel, false);
        final boolean[] userPicked = {false};
        // Programmatic setSelection during rebuild also fires onItemSelected asynchronously.
        // Only accept a selection after a real touch/key interaction; otherwise rebuilding UI
        // would switch back and forth forever between the built-in and imported themes.
        sp.setOnTouchListener((v, event) -> {
            int a = event.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_UP) userPicked[0] = true;
            return false;
        });
        sp.setOnKeyListener((v, keyCode, event) -> { userPicked[0] = true; return false; });
        sp.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (!userPicked[0]) return;
                userPicked[0] = false;
                String ref = BuiltInThemes.BUILTINS[pos].ref;
                if (ref.equals(config.themeRef)) return;
                config.themeRef = ref;
                config.themeName = BuiltInThemes.BUILTINS[pos].name;
                config.overrides.clear();
                config.overrides.putAll(BuiltInThemes.defaultOverrides(ref));
                // Do not delete imported pack files here: keep them so switching back is instant.
                saveAsync();
                refreshAll();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(-1, -2);
        spLp.setMargins(0, dp(2), 0, dp(8));
        c1.addView(sp, spLp);

        // Imported theme library: each imported zip keeps its own files so switching back and
        // forth is instant and never overwrites another pack.
        final List<RemoteStore.ThemeEntry> importedThemes = store.loadImportedThemes();
        if (!importedThemes.isEmpty()) {
            TextView libLbl = new TextView(this);
            libLbl.setText("已导入主题包（点击切换，立即生效）：");
            libLbl.setTextSize(14);
            libLbl.setPadding(0, dp(14), 0, dp(4));
            c1.addView(libLbl);
            final Spinner libSp = new Spinner(this);
            List<String> libNames = new ArrayList<>();
            int libSel = 0;
            for (int i = 0; i < importedThemes.size(); i++) {
                libNames.add(importedThemes.get(i).name);
                if (config.themeRef.equals("@remote:" + importedThemes.get(i).id)) libSel = i;
            }
            ArrayAdapter<String> libAd = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, libNames);
            libAd.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            libSp.setAdapter(libAd);
            libSp.setBackground(rounded(cSurfaceVariant, 12));
            libSp.setMinimumHeight(dp(48));
            libSp.setPadding(dp(8), dp(4), dp(8), dp(4));
            libSp.setSelection(libSel, false);
            final boolean[] libPicked = {false};
            libSp.setOnTouchListener((v, event) -> {
                int a = event.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_UP) libPicked[0] = true;
                return false;
            });
            libSp.setOnKeyListener((v, keyCode, event) -> { libPicked[0] = true; return false; });
            libSp.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                    if (!libPicked[0]) return;
                    libPicked[0] = false;
                    RemoteStore.ThemeEntry te = importedThemes.get(pos);
                    String newRef = "@remote:" + te.id;
                    if (newRef.equals(config.themeRef)) return;
                    config.themeRef = newRef;
                    config.themeName = te.name;
                    config.enabled = true;
                    config.overrides.clear();
                    config.overrides.putAll(te.roleFiles);
                    synchronized (previewImages) { previewImages.clear(); previewImageFailed.clear(); previewGeneration++; }
                    saveAsync();
                    refreshAll();
                    toast("已切换到 " + te.name + "，立即生效");
                }
                @Override public void onNothingSelected(android.widget.AdapterView<?> p) {}
            });
            LinearLayout.LayoutParams libSpLp = new LinearLayout.LayoutParams(-1, -2);
            libSpLp.setMargins(0, dp(2), 0, dp(8));
            c1.addView(libSp, libSpLp);
        }

        LinearLayout imp = new LinearLayout(this);
        imp.addView(primaryBtn("导入主题包 (.zip：Windows / CursorPack)", new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(REQ_ZIP); }
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 0.6f);
        lp.setMargins(dp(10), 0, 0, 0);
        imp.addView(btn("导出当前搭配", new View.OnClickListener() {
            @Override public void onClick(View v) { exportZip(); }
        }), lp);
        LinearLayout.LayoutParams impLp = new LinearLayout.LayoutParams(-1, -2);
        impLp.setMargins(0, dp(4), 0, dp(10));
        c1.addView(imp, impLp);
        LinearLayout imp2 = new LinearLayout(this);
        imp2.addView(btn("导出 CursorPack 原生主题包", new View.OnClickListener() {
            @Override public void onClick(View v) { exportNativeZip(); }
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams imp2Lp = new LinearLayout.LayoutParams(-1, -2);
        imp2Lp.setMargins(0, 0, 0, dp(6));
        c1.addView(imp2, imp2Lp);

        addSlider(c1, "大小倍率", config.scale, 0.3f, 3.0f, new OnFloatVal() {
            @Override public void onVal(float v) { config.scale = v; }
        });
        addSlider(c1, "动画速度", config.speed, 0.2f, 3.0f, new OnFloatVal() {
            @Override public void onVal(float v) { config.speed = v; }
        });
        rootList.addView(c1);

        // Card 3: preview
        LinearLayout c2 = card();
        LinearLayout ph = new LinearLayout(this);
        ph.setGravity(Gravity.CENTER_VERTICAL);
        TextView pvTitle = sectionTitle("③ 实时预览（按实际指针像素大小 1:1，红十字 = 热点）");
        pvTitle.setPadding(0, 0, 0, dp(4));
        ph.addView(pvTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        ph.addView(btn("刷新预览", new View.OnClickListener() {
            @Override public void onClick(View v) { updatePreview(); }
        }));
        LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(-1, -2);
        phLp.setMargins(0, 0, 0, dp(8));
        c2.addView(ph, phLp);
        previewView = new CursorPreviewView(this);
        previewView.setBackground(rounded(cSurfaceVariant, 14));
        previewView.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(176)));
        c2.addView(previewView);
        rootList.addView(c2);

        // Card 4: roles
        LinearLayout c3 = card();
        c3.addView(sectionTitle("④ 光标角色逐项设置（支持 .cur / .ani）"));
        for (final CursorRoles.Role r : CursorRoles.ROLES) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(10), 0, dp(10));
            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(48), dp(48));
            ivLp.setMargins(0, 0, dp(12), 0);
            row.addView(iv, ivLp);
            roleIcons.put(r.key, iv);

            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            TextView nt = new TextView(this);
            nt.setText(r.label);
            nt.setTextColor(cOnSurface);
            nt.setTextSize(13);
            nt.setTypeface(null, 1);
            mid.addView(nt);
            TextView st = new TextView(this);
            st.setTextSize(11);
            st.setTextColor(cOnSurfaceVariant);
            st.setText(roleDesc(r.key));
            mid.addView(st);
            roleLabels.put(r.key, st);
            row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

            row.addView(btn("换图标", new View.OnClickListener() {
                @Override public void onClick(View v) { pendingSingleRole = r.key; pickFile(REQ_SINGLE); }
            }));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-2, -2);
            bLp.setMargins(dp(8), 0, 0, 0);
            row.addView(btn("热点", new View.OnClickListener() {
                @Override public void onClick(View v) { showHotspotDialog(r); }
            }), bLp);
            row.addView(btn("清", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    List<String> rem = new ArrayList<>();
                    rem.add(r.key);
                    config.overrides.remove(r.key);
                    config.hotspotOffsets.remove(r.key);
                    new Thread(() -> {
                        try {
                            store.deleteRoleFile(r.key);
                            store.saveConfig(config, rem);
                        } catch (Exception e) { ui.post(() -> toast("保存失败: " + e.getMessage())); }
                    }).start();
                    refreshAll();
                }
            }), bLp);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            rowLp.setMargins(0, 0, 0, dp(4));
            c3.addView(row, rowLp);
        }
        rootList.addView(c3);
        updatePreview();
    }

    private interface OnFloatVal { void onVal(float v); }

    private void addSlider(LinearLayout parent, String label, float cur, float min, float max, final OnFloatVal cb) {
        final TextView t = new TextView(this);
        t.setText(String.format("%s：%.2fx", label, cur));
        t.setTextSize(13);
        t.setTextColor(cOnSurface);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(-1, -2);
        tLp.setMargins(0, dp(10), 0, 0);
        parent.addView(t, tLp);
        SeekBar sb = new SeekBar(this);
        sb.setProgressTintList(ColorStateList.valueOf(cPrimary));
        sb.setThumbTintList(ColorStateList.valueOf(cPrimary));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(cSurfaceVariant));
        sb.setMax(100);
        sb.setProgress(Math.round((cur - min) / (max - min) * 100f));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                float v = min + (max - min) * p / 100f;
                v = Math.round(v * 100f) / 100f;
                t.setText(String.format("%s：%.2fx", label, v));
                if (user) {
                    cb.onVal(v);
                    updatePreviewFast();
                    saveThrottled();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                ui.removeCallbacks(throttledSaveRunnable);
                throttledSavePending = false;
                updatePreview();
                saveAsync();
            }
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(-1, -2);
        sbLp.setMargins(0, dp(2), 0, dp(4));
        parent.addView(sb, sbLp);
    }

    private String roleDesc(String key) {
        String r = config.overrides.get(key);
        if (r == null) return "跟随系统默认";
        if ("@builtin".equals(r)) return "内置主题 · " + config.themeName;
        CursorImage img = loadLocalDecodedForPreview(key);
        if (img != null) return (img.isAnimated() ? "动画 " + img.frameCount() + "帧/" + img.durationMs + "ms" : "静态光标")
                + " · " + img.width + "×" + img.height;
        return "已覆盖（远端文件）: " + r;
    }

    private void showHotspotDialog(final CursorRoles.Role role) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), 0);
        final TextView info = new TextView(this);
        float[] off = config.hotspotOffsets.get(role.key);
        final float cx = off != null ? off[0] * 100 : 0f, cy = off != null ? off[1] * 100 : 0f;
        info.setText("相对图标宽/高的百分比偏移（正数向右/向下移动图像，即向左/向上移动点击点）");
        box.addView(info);
        final EditText ex = new EditText(this); ex.setText(String.format("%.2f", cx)); ex.setHint("水平偏移 %");
        final EditText ey = new EditText(this); ey.setText(String.format("%.2f", cy)); ey.setHint("垂直偏移 %");
        box.addView(ex); box.addView(ey);
        new AlertDialog.Builder(this).setTitle(role.label).setView(box)
            .setPositiveButton("保存", (d, w) -> {
                try {
                    config.hotspotOffsets.put(role.key, new float[]{Float.parseFloat(ex.getText().toString())/100f,
                            Float.parseFloat(ey.getText().toString())/100f});
                    saveAsync();
                    updatePreview();
                } catch (Exception e) { toast("数字格式不对"); }
            })
            .setNeutralButton("重置", (d, w) -> { config.hotspotOffsets.remove(role.key); saveAsync(); updatePreview(); })
            .setNegativeButton("取消", null).show();
    }

    private void requestScopeSystem() {
        if (!store.isReady()) { toast("LSPosed 远程服务未连接，请直接进 LSPosed 手动勾「系统框架」"); return; }
        try {
            List<String> list = new ArrayList<>();
            list.add("system");
            store.getService().requestScope(list, new XposedService.OnScopeEventListener() {
                @Override public void onScopeRequestApproved(List<String> approved) {
                    ui.post(() -> toast("已请求勾选系统框架"));
                }
                @Override public void onScopeRequestFailed(String reason) {
                    ui.post(() -> toast("作用域请求未通过，请手动勾选系统框架"));
                }
            });
        } catch (Throwable t) {
            toast("请在 LSPosed 中手动勾选「系统框架」");
        }
    }

    private void openLsposed() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage("org.lsposed.manager");
            if (i != null) { startActivity(i); return; }
        } catch (Throwable ignored) {}
        try { startActivity(new Intent("org.lsposed.manager.OPEN_MANAGER")); } catch (Throwable t) { toast("请手动打开 LSPosed"); }
    }

    private void confirmRootAction(String title, String message, final String cmd, final String okMsg) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setPositiveButton("执行", (d, w) -> runRoot(cmd, okMsg))
                .setNegativeButton("取消", null).show();
    }

    private void runRoot(final String cmd, final String okMsg) {
        new Thread(() -> {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) out.append(line).append('\n');
                BufferedReader er = new BufferedReader(new InputStreamReader(p.getErrorStream()));
                String eline;
                while ((eline = er.readLine()) != null) out.append(eline).append('\n');
                int code = p.waitFor();
                ui.post(() -> toast(code == 0 ? okMsg : "执行返回 " + code + " " + out.toString().trim()));
            } catch (Exception e) {
                ui.post(() -> toast("Root 执行失败: " + e.getMessage()));
            }
        }).start();
    }

    private void saveThrottled() {
        if (throttledSavePending) return;
        throttledSavePending = true;
        ui.postDelayed(throttledSaveRunnable, 80);
    }

    private void saveAsync() {
        final List<String> none = new ArrayList<>();
        final CursorConfig snapshot = config.copy();
        saveExecutor.execute(() -> {
            try { store.saveConfig(snapshot, none); }
            catch (Exception e) { ui.post(() -> toast(e.getMessage())); }
        });
    }

    private void saveAsyncWithCleanup() {
        // Kept for compatibility; never delete imported pack files when switching themes.
        saveAsync();
    }

    // ===================== File picker & import =====================

    private void pickFile(int req) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, req); } catch (Exception e) { toast("无法打开文件选择器"); }
    }

    private void exportZip() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, "CursorPack.zip");
        try { startActivityForResult(i, REQ_EXPORT); } catch (Exception e) { toast("无法打开导出器"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_ZIP) importZip(uri);
        else if (req == REQ_SINGLE) importSingle(uri, pendingSingleRole);
        else if (req == REQ_EXPORT) doExport(uri);
        else if (req == REQ_EXPORT_NATIVE) doExportNative(uri);
    }

    private void importZip(final Uri uri) {
        if (!store.isReady()) { toast("请先在 LSPosed 启用本模块并打开本 App 一次以连接远程服务"); return; }
        toast("正在导入主题包…");
        new Thread(() -> {
            try {
                // Extract zip into a private temp folder first (pure Java importer), then upload each matched file to RemoteFiles
                InputStream raw = getContentResolver().openInputStream(uri);
                java.io.File tmp = new java.io.File(getCacheDir(), "import_" + System.currentTimeMillis());
                ThemePackImporter.ImportResult r;
                try {
                    r = ThemePackImporter.importZip(raw, tmp);
                } finally { if (raw != null) raw.close(); }

                final String themeId = "t" + System.currentTimeMillis();
                final Map<String, String> uploaded = new LinkedHashMap<>();
                final Map<String, CursorImage> decoded = new HashMap<>();
                for (Map.Entry<String, String> e : r.roleToFileName.entrySet()) {
                    java.io.File f = new java.io.File(tmp, e.getValue());
                    byte[] bytes = readAll(f);
                    String remoteName = store.uploadRoleFile(themeId, e.getKey(), bytes);
                    uploaded.put(e.getKey(), remoteName);
                    decoded.put(e.getKey(), r.decoded.get(e.getKey()));
                }
                final String themeTitle = r.packName != null && !r.packName.isEmpty() ? r.packName : "导入的主题";
                final RemoteStore.ThemeEntry te = new RemoteStore.ThemeEntry();
                te.id = themeId;
                te.name = themeTitle;
                te.roleFiles.putAll(uploaded);
                store.saveImportedTheme(te);
                ui.post(() -> {
                    config.themeRef = "@remote:" + themeId;
                    config.themeName = themeTitle;
                    config.enabled = true;
                    config.overrides.clear();
                    config.overrides.putAll(uploaded);
                    // Store local preview cache for previews
                    saveLocalPreviewImages(uploaded, decoded);
                    saveAsync();
                    refreshAll();
                    toast("成功导入 " + uploaded.size() + " 个角色，已立即生效");
                });
                // Clean temp dir
                deleteDir(tmp);
            } catch (final Throwable t) {
                ui.post(() -> toast("导入失败: " + t.getMessage()));
            }
        }).start();
    }

    private final Map<String, CursorImage> previewImages = new HashMap<>();

    private void saveLocalPreviewImages(Map<String, String> uploaded, Map<String, CursorImage> decoded) {
        synchronized (previewImages) {
            previewImages.clear();
            previewImages.putAll(decoded);
            previewImageFailed.clear();
        }
    }

    private CursorImage cachedPreviewImage(String key) {
        synchronized (previewImages) { return previewImages.get(key); }
    }

    private CursorImage loadLocalDecodedForPreview(String key) {
        synchronized (previewImages) {
            CursorImage pi = previewImages.get(key);
            if (pi != null) return pi;
            if (previewImageFailed.contains(key)) return null;
        }
        String ref = config.overrides.get(key);
        if (ref == null || "@builtin".equals(ref)) return null;
        if (!store.isReady()) return null;
        try {
            byte[] b = store.downloadRemoteFile(ref);
            CursorImage img = AniCurParser.parse(b);
            synchronized (previewImages) {
                previewImages.put(key, img);
                previewImageFailed.remove(key);
            }
            return img;
        } catch (Exception e) {
            synchronized (previewImages) { previewImageFailed.add(key); }
            return null;
        }
    }

    private void importSingle(final Uri uri, final String roleKey) {
        if (!store.isReady()) { toast("LSPosed 远程服务未连接，请确认模块已启用"); return; }
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                byte[] bytes = readAll(in);
                in.close();
                final CursorImage img;
                final byte[] toUpload;
                if (bytes.length > 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') {
                    Bitmap b = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    int[] px = new int[b.getWidth() * b.getHeight()];
                    b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
                    img = new CursorImage(b.getWidth(), b.getHeight(), b.getWidth()*0.1f, b.getHeight()*0.1f, 0, new int[][]{px});
                    toUpload = bytes;
                } else {
                    img = AniCurParser.parse(bytes);
                    toUpload = bytes;
                }
                String remoteName = store.uploadRoleFile(roleKey, toUpload);
                ui.post(() -> {
                    // Switch away from pure builtin so custom upload takes effect; other roles keep builtin fallback
                    if (config.themeRef.startsWith("@builtin:") && !"@custom:mix".equals(config.themeRef)) {
                        config.themeRef = "@custom:mix";
                    }
                    config.overrides.put(roleKey, remoteName);
                    previewImages.put(roleKey, img);
                    saveAsync();
                    refreshAll();
                    toast("已更新该角色光标");
                });
            } catch (final Throwable t) {
                ui.post(() -> toast("光标解析失败: " + t.getMessage()));
            }
        }).start();
    }

    private void exportNativeZip() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, "CursorPack-theme.zip");
        try { startActivityForResult(i, REQ_EXPORT_NATIVE); } catch (Exception e) { toast("无法打开导出器"); }
    }

    private void doExportNative(final Uri uri) {
        new Thread(() -> {
            try {
                JSONObject root = new JSONObject();
                root.put("format", "cursorpack");
                root.put("version", 1);
                root.put("name", config.themeName == null || config.themeName.isEmpty() ? "CursorPack Theme" : config.themeName);
                JSONObject roles = new JSONObject();
                ZipOutputStream zos = new ZipOutputStream(getContentResolver().openOutputStream(uri));
                for (CursorRoles.Role r : CursorRoles.ROLES) {
                    String fn = config.overrides.get(r.key);
                    if (fn == null || "@builtin".equals(fn) || !fn.startsWith("r_")) continue;
                    byte[] b;
                    try { b = store.downloadRemoteFile(fn); } catch (Exception e) { continue; }
                    String ext = fn.endsWith(".ani") ? ".ani" : fn.endsWith(".cur") ? ".cur"
                            : fn.endsWith(".png") ? ".png" : fn.endsWith(".gif") ? ".gif" : ".cur";
                    String roleName = infNameForRole(r.key);
                    String path = "cursors/" + roleName + ext;
                    zos.putNextEntry(new ZipEntry(path));
                    zos.write(b);
                    zos.closeEntry();
                    roles.put(roleName, path);
                }
                root.put("roles", roles);
                zos.putNextEntry(new ZipEntry("cursorpack.json"));
                zos.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                zos.finish();
                zos.close();
                ui.post(() -> toast("已导出 CursorPack 原生主题包"));
            } catch (Exception e) {
                ui.post(() -> toast("导出失败: " + e.getMessage()));
            }
        }).start();
    }

    private static String infNameForRole(String key) {
        CursorRoles.Role r = CursorRoles.byKey(key);
        if (r != null && r.infNames.length > 0) return r.infNames[0];
        return key;
    }

    private void doExport(final Uri uri) {
        new Thread(() -> {
            try {
                OutputStream os = getContentResolver().openOutputStream(uri);
                ZipOutputStream zos = new ZipOutputStream(os);
                String[][] pairs = {{"Arrow","arrow"},{"Hand","hand"},{"IBeam","text"},{"Wait","wait"},{"Crosshair","crosshair"},{"Help","help"},{"No","no_drop"},{"SizeAll","all_scroll"},{"SizeWE","horiz_resize"},{"SizeNS","vert_resize"},{"SizeNESW","diag_resize_1"},{"SizeNWSE","diag_resize_2"},{"Pin","context_menu"},{"NWPen","handwriting"},{"UpArrow","alias"},{"Person","context_menu"},{"Copy","copy"},{"Cell","cell"},{"VerticalText","vertical_text"},{"ZoomIn","zoom_in"},{"ZoomOut","zoom_out"},{"Grab","grab"},{"Grabbing","grabbing"}};
                StringBuilder inf = new StringBuilder("[Version]\r\nsignature=\"$CHICAGO$\"\r\n\r\n[DefaultInstall]\r\nCopyFiles = Scheme.Cur\r\n\r\n[Scheme.Cur]\r\n");
                for (String[] p : pairs) {
                    String fn = config.overrides.get(p[1]);
                    if (fn != null && fn.startsWith("r_")) {
                        byte[] b = store.downloadRemoteFile(fn);
                        String ext = fn.endsWith(".ani") ? ".ani" : ".cur";
                        zos.putNextEntry(new ZipEntry("Pack/" + p[0] + ext));
                        zos.write(b); zos.closeEntry();
                        inf.append(p[0]).append(" = ").append(p[0]).append(ext).append("\r\n");
                    }
                }
                zos.putNextEntry(new ZipEntry("Pack/Install.inf"));
                String s = inf.toString();
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                bos.write(0xFF); bos.write(0xFE);
                bos.write(s.getBytes(StandardCharsets.UTF_16LE));
                zos.write(bos.toByteArray());
                zos.closeEntry();
                zos.finish(); zos.close();
                ui.post(() -> toast("已导出 Windows 格式主题包"));
            } catch (Exception e) {
                ui.post(() -> toast("导出失败: " + e.getMessage()));
            }
        }).start();
    }

    // ===================== Preview helpers =====================

    private void updatePreviewFast() {
        if (previewView == null) return;
        String[] keys = {"arrow", "hand", "text", "wait", "crosshair"};
        List<CursorPreviewView.Model> models = new ArrayList<>();
        for (String k : keys) {
            CursorPreviewView.Model m = new CursorPreviewView.Model();
            try {
                Bitmap[] fs = roleBitmapsForPreview(k, false);
                m.frames = fs;
                if (fs != null && fs.length > 0) {
                    float[] h = previewHotspot(k, fs[0].getWidth(), fs[0].getHeight());
                    m.hotX = h[0]; m.hotY = h[1];
                }
                m.durationMs = previewDurationMs(k);
            } catch (Throwable t) { m.frames = null; }
            if (m.frames != null && m.frames[0] != null) models.add(m);
        }
        previewView.setModels(models);
    }

    private boolean hasMissingPreviewImages() {
        for (String k : new String[]{"arrow", "hand", "text", "wait", "crosshair"}) {
            String r = config.overrides.get(k);
            if (r != null && !"@builtin".equals(r)
                    && cachedPreviewImage(k) == null && !isPreviewFailed(k)) return true;
        }
        return false;
    }

    private boolean isPreviewFailed(String key) {
        synchronized (previewImages) { return previewImageFailed.contains(key); }
    }

    private boolean preloadPreviewImagesIfNeeded() {
        if (!store.isReady() || !hasMissingPreviewImages()) return false;
        if (previewImagesLoading) return true;
        previewImagesLoading = true;
        final int gen = previewGeneration;
        new Thread(() -> {
            for (CursorRoles.Role r : CursorRoles.ROLES) {
                try { loadLocalDecodedForPreview(r.key); } catch (Throwable ignored) {}
            }
            ui.post(() -> {
                previewImagesLoading = false;
                if (gen == previewGeneration) updatePreview();
            });
        }).start();
        return true;
    }

    private void updatePreview() {
        if (previewView == null) return;
        // Loading remote cursor files must never happen on the UI thread. If any preview
        // image is still missing, load it in the background and refresh when ready.
        if (preloadPreviewImagesIfNeeded()) return;
        updatePreviewFast();
        // Update thumbnails on background thread to avoid blocking UI on remote files
        new Thread(() -> {
            final Map<String, Bitmap> thumbs = new HashMap<>();
            for (CursorRoles.Role r : CursorRoles.ROLES) {
                Bitmap b = makeRoleThumb(r.key);
                thumbs.put(r.key, b);
            }
            ui.post(() -> {
                for (Map.Entry<String, Bitmap> e : thumbs.entrySet()) {
                    ImageView iv = roleIcons.get(e.getKey());
                    if (iv != null) iv.setImageBitmap(e.getValue());
                    TextView lbl = roleLabels.get(e.getKey());
                    if (lbl != null) lbl.setText(roleDesc(e.getKey()));
                }
            });
        }).start();
    }

    private int previewDurationMs(String key) {
        String r = config.overrides.get(key);
        CursorImage img = r != null && !"@builtin".equals(r) ? cachedPreviewImage(key) : null;
        if (img != null && img.durationMs > 0) return Math.max(10, Math.round(img.durationMs / Math.max(0.2f, config.speed)));
        if ("@builtin".equals(r)) {
            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(config.themeRef, key, 32);
            if (bb != null && bb.durationMs > 0) return Math.max(10, Math.round(bb.durationMs / Math.max(0.2f, config.speed)));
        }
        return 90;
    }

    /** Same base cursor size as ModernHookEntry.estimateBaseSize(), in physical pixels. */
    private int actualTargetWidth() {
        float density = getResources().getDisplayMetrics().density;
        int base = Math.max(28, Math.min(84, Math.round(density * 18f)));
        return Math.max(12, Math.round(base * config.scale));
    }

    private Bitmap[] roleBitmapsForPreview(String key) {
        return roleBitmapsForPreview(key, true);
    }

    private Bitmap[] roleBitmapsForPreview(String key, boolean allowLoad) {
        String r = config.overrides.get(key);
        int baseW = actualTargetWidth();
        if ("@builtin".equals(r) || r == null) {
            String tref = config.themeRef.startsWith("@builtin:") ? config.themeRef : "@builtin:win11";
            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(tref, key, baseW);
            return bb != null ? bb.frames : null;
        }
        CursorImage img = allowLoad ? loadLocalDecodedForPreview(key) : cachedPreviewImage(key);
        if (img == null) return null;
        int tw = baseW;
        int th = Math.max(12, Math.round(img.height * ((float) tw / img.width)));
        Bitmap[] out = new Bitmap[img.frameCount()];
        for (int i = 0; i < out.length; i++) {
            Bitmap raw = Bitmap.createBitmap(img.frames[i], img.width, img.height, Bitmap.Config.ARGB_8888);
            out[i] = Bitmap.createScaledBitmap(raw, tw, th, false);
            raw.recycle();
        }
        return out;
    }

    private float[] previewHotspot(String key, int w, int h) {
        String r = config.overrides.get(key);
        float hx = w * 0.15f, hy = h * 0.1f;
        if (r != null && !"@builtin".equals(r)) {
            CursorImage img = cachedPreviewImage(key);
            if (img != null && img.width > 0) {
                float ratio = (float) w / img.width;
                hx = img.hotSpotX * ratio; hy = img.hotSpotY * ratio;
            }
        } else {
            int targetW = actualTargetWidth();
            BuiltInThemes.BuiltBitmaps bb = BuiltInThemes.render(config.themeRef.startsWith("@builtin:") ? config.themeRef : "@builtin:win11", key, targetW);
            if (bb != null) { hx = bb.hx * w / bb.w; hy = bb.hy * h / bb.h; }
        }
        float[] off = config.hotspotOffsets.get(key);
        if (off != null) { hx += off[0] * w; hy += off[1] * h; }
        return new float[]{Math.max(0, Math.min(w - 1f, hx)), Math.max(0, Math.min(h - 1f, hy))};
    }

    private Bitmap makeRoleThumb(String key) {
        try {
            Bitmap[] bms = roleBitmapsForPreview(key, true);
            if (bms == null || bms.length == 0 || bms[0] == null) return null;
            Bitmap b = bms[0];
            int S = dp(48);
            Bitmap sq = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(sq);
            float ratio = (S * 0.88f) / Math.max(b.getWidth(), b.getHeight());
            int tw = Math.max(1, Math.round(b.getWidth() * ratio)), th = Math.max(1, Math.round(b.getHeight() * ratio));
            Bitmap s2 = Bitmap.createScaledBitmap(b, tw, th, false);
            c.drawBitmap(s2, (S - tw) / 2f, (S - th) / 2f, null);
            return sq;
        } catch (Throwable t) { return null; }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) != -1) bos.write(b, 0, n);
        return bos.toByteArray();
    }

    private static byte[] readAll(java.io.File f) throws Exception {
        InputStream in = new java.io.FileInputStream(f);
        try { return readAll(in); } finally { in.close(); }
    }

    private static void deleteDir(java.io.File f) {
        if (f.isDirectory()) {
            java.io.File[] c = f.listFiles();
            if (c != null) for (java.io.File k : c) deleteDir(k);
        }
        f.delete();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}

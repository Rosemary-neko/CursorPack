package io.github.yg.cursorpack.hook;

import android.content.Context;

import java.io.File;
import java.lang.reflect.Method;

/** Locates the real SharedPreferences directory (including LSPosed's redirected prefs dir). */
public final class PrefsPaths {
    private PrefsPaths() {}

    public static File prefsDir(Context ctx) {
        Context c = ctx;
        while (c instanceof android.content.ContextWrapper) {
            try {
                Class<?> clz = c.getClass();
                while (clz != null) {
                    try {
                        Method m = clz.getDeclaredMethod("getPreferencesDir");
                        m.setAccessible(true);
                        Object r = m.invoke(c);
                        if (r instanceof File) return (File) r;
                        break;
                    } catch (NoSuchMethodException e) {
                        clz = clz.getSuperclass();
                    }
                }
            } catch (Throwable ignored) {}
            c = ((android.content.ContextWrapper) c).getBaseContext();
        }
        return new File(ctx.getApplicationInfo().dataDir, "shared_prefs");
    }

    public static File ctFilesRoot(Context ctx) {
        File d = new File(prefsDir(ctx), "ct_files");
        d.mkdirs();
        try {
            android.system.Os.chmod(d.getAbsolutePath(), 0755);
            File pd = prefsDir(ctx);
            android.system.Os.chmod(pd.getAbsolutePath(), 0755);
        } catch (Throwable ignored) {}
        return d;
    }
}

package com.codezxmax.umbral;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Apps instaladas, entradas del TV (HDMI, AV) e imágenes para la interfaz. */
final class Apps {

    private static final LruCache<String, byte[]> IMAGES = new LruCache<String, byte[]>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, byte[] value) {
            return value.length;
        }
    };

    private Apps() { }

    static void clearCache() {
        IMAGES.evictAll();
    }

    /** Apps que se pueden abrir, ordenadas por nombre. Primero las hechas para TV. */
    static JSONArray list(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, JSONObject> found = new LinkedHashMap<>();
        collect(c, pm, Intent.CATEGORY_LEANBACK_LAUNCHER, true, found);
        collect(c, pm, Intent.CATEGORY_LAUNCHER, false, found);
        List<JSONObject> apps = new ArrayList<>(found.values());
        Collections.sort(apps, byLabel());
        JSONArray out = new JSONArray();
        for (JSONObject o : apps) out.put(o);
        return out;
    }

    private static void collect(Context c, PackageManager pm, String category, boolean tv,
                                Map<String, JSONObject> found) {
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(query, 0)) {
            ActivityInfo ai = ri.activityInfo;
            String pkg = ai.packageName;
            if (pkg.equals(c.getPackageName()) || found.containsKey(pkg)) continue;
            JSONObject o = new JSONObject();
            try {
                o.put("pkg", pkg);
                o.put("label", String.valueOf(ri.loadLabel(pm)));
                o.put("tv", tv);
                o.put("banner", tv && (ai.banner != 0 || ai.applicationInfo.banner != 0));
            } catch (JSONException ignored) {
                continue;
            }
            found.put(pkg, o);
        }
    }

    /** Entradas físicas del TV (HDMI, AV...). Vacío si el equipo no tiene. */
    static JSONArray inputs(Context c) {
        JSONArray out = new JSONArray();
        TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) return out;
        List<TvInputInfo> all;
        try {
            all = tim.getTvInputList();
        } catch (RuntimeException e) {
            return out;
        }
        List<JSONObject> list = new ArrayList<>();
        for (TvInputInfo in : all) {
            if (!in.isPassthroughInput() || in.getParentId() != null || in.isHidden(c)) continue;
            CharSequence label = in.loadCustomLabel(c);
            if (label == null || label.length() == 0) label = in.loadLabel(c);
            JSONObject o = new JSONObject();
            try {
                o.put("id", in.getId());
                o.put("label", String.valueOf(label));
                o.put("type", in.getType());
            } catch (JSONException ignored) {
                continue;
            }
            list.add(o);
        }
        Collections.sort(list, byLabel());
        for (JSONObject o : list) out.put(o);
        return out;
    }

    private static Comparator<JSONObject> byLabel() {
        final Collator collator = Collator.getInstance(Locale.forLanguageTag("es"));
        return (a, b) -> collator.compare(a.optString("label"), b.optString("label"));
    }

    /** Banner (16:9) o ícono de una app, en PNG. null si no tiene. */
    static byte[] image(Context c, String pkg, boolean banner) {
        String key = (banner ? "b:" : "i:") + pkg;
        byte[] cached = IMAGES.get(key);
        if (cached != null) return cached;
        byte[] guardado = leerDeDisco(c, pkg, banner);
        if (guardado != null) {
            IMAGES.put(key, guardado);
            return guardado;
        }
        PackageManager pm = c.getPackageManager();
        Drawable d = null;
        try {
            Intent tv = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (banner) {
                if (tv != null) d = pm.getActivityBanner(tv);
                if (d == null) d = pm.getApplicationBanner(pkg);
            } else {
                Intent launch = tv != null ? tv : pm.getLaunchIntentForPackage(pkg);
                if (launch != null) d = pm.getActivityIcon(launch);
                if (d == null) d = pm.getApplicationIcon(pkg);
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
        if (d == null) return null;
        byte[] png = toPng(d, banner);
        IMAGES.put(key, png);
        guardarEnDisco(c, pkg, banner, png);
        return png;
    }

    /* Copia en disco de cada ícono y banner: al volver a abrir la app, el menú aparece al tiro
       sin tener que dibujarlos de nuevo. Se renueva cuando la app se actualiza. */

    private static File archivo(Context c, String pkg, boolean banner) {
        long version;
        try {
            version = c.getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
        return new File(new File(c.getCacheDir(), "iconos"), (banner ? "b_" : "i_") + pkg + "_" + version + ".png");
    }

    private static byte[] leerDeDisco(Context c, String pkg, boolean banner) {
        File f = archivo(c, pkg, banner);
        if (f == null || !f.isFile()) return null;
        try {
            return Certificado.leer(f);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void guardarEnDisco(Context c, String pkg, boolean banner, byte[] png) {
        File f = archivo(c, pkg, banner);
        if (f == null) return;
        File dir = f.getParentFile();
        if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) return;
        String prefijo = (banner ? "b_" : "i_") + pkg + "_";
        File[] viejos = dir.listFiles((d, n) -> n.startsWith(prefijo) && !n.equals(f.getName()));
        if (viejos != null) for (File v : viejos) v.delete();
        File tmp = new File(dir, f.getName() + ".tmp");
        try {
            Certificado.escribir(tmp, png);
            if (!tmp.renameTo(f)) tmp.delete();
        } catch (IOException | RuntimeException e) {
            tmp.delete();
        }
    }

    private static byte[] toPng(Drawable d, boolean banner) {
        int w = d.getIntrinsicWidth();
        int h = d.getIntrinsicHeight();
        if (w <= 0 || h <= 0) {
            w = banner ? 320 : 192;
            h = banner ? 180 : 192;
        }
        float scale = Math.min(1f, (banner ? 640f : 256f) / Math.max(w, h));
        w = Math.max(1, Math.round(w * scale));
        h = Math.max(1, Math.round(h * scale));
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, w, h);
        d.draw(new Canvas(bmp));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        bmp.recycle();
        return out.toByteArray();
    }
}

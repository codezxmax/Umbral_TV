package com.codezxmax.umbral;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.Html;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fotos de paisajes para el modo AFK: "imágenes destacadas" de Wikimedia Commons, que tienen
 * licencia libre. Se guardan unas cuantas en la tele (así funciona sin internet) y se renuevan
 * cada 3 días. En pantalla se muestra siempre el autor y la licencia de cada foto.
 */
final class Fondos {

    private static final String[] CATEGORIAS = {
            "Featured pictures of landscapes",
            "Featured pictures of mountains",
            "Featured pictures of coasts",
            "Featured pictures of volcanoes",
            "Featured pictures of islands",
    };
    private static final int CUANTAS = 14;
    private static final long CADA_MS = 3L * 24 * 3600 * 1000;
    private static final long MAX_FOTO = 8L * 1024 * 1024;
    private static final ExecutorService HILO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "umbral-fondos");
        t.setDaemon(true);
        return t;
    });

    private Fondos() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("umbral-fondos", Context.MODE_PRIVATE);
    }

    private static File carpeta(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), "fondos");
    }

    /** Fotos guardadas, como las lee la página: [{url, autor, licencia}]. */
    static String json(Context c) {
        JSONArray out = new JSONArray();
        try {
            JSONArray lista = new JSONArray(prefs(c).getString("lista", "[]"));
            for (int i = 0; i < lista.length(); i++) {
                JSONObject f = lista.getJSONObject(i);
                if (!new File(carpeta(c), f.getString("archivo")).isFile()) continue;
                out.put(new JSONObject()
                        .put("url", "/fondo/" + f.getString("archivo"))
                        .put("autor", f.optString("autor", ""))
                        .put("licencia", f.optString("licencia", "")));
            }
        } catch (JSONException ignorado) {
            // lista dañada: se arma de nuevo en la próxima actualización
        }
        return out.toString();
    }

    /** Archivo de una foto guardada, para entregarlo a la página; null si el nombre no es válido. */
    static File archivo(Context c, String nombre) {
        if (nombre == null || !nombre.matches("f\\d{1,2}\\.jpg")) return null;
        File f = new File(carpeta(c), nombre);
        return f.isFile() ? f : null;
    }

    /** Renueva las fotos si pasaron 3 días (o si no hay ninguna). */
    static void actualizar(Context c, boolean forzar) {
        Context app = c.getApplicationContext();
        HILO.execute(() -> {
            SharedPreferences p = prefs(app);
            boolean hay = !"[]".equals(json(app));
            if (!forzar && hay && System.currentTimeMillis() - p.getLong("hora", 0) < CADA_MS) return;
            try {
                renovar(app);
            } catch (IOException | JSONException | RuntimeException e) {
                // sin internet o Commons ocupado: quedan las fotos que ya había
            }
        });
    }

    private static void renovar(Context c) throws IOException, JSONException {
        Random azar = new Random();
        List<JSONObject> candidatas = new ArrayList<>();
        Set<String> vistas = new HashSet<>();
        for (int intento = 0; intento < 3 && candidatas.size() < CUANTAS * 2; intento++) {
            String categoria = CATEGORIAS[azar.nextInt(CATEGORIAS.length)];
            String desde = intento < 2 ? String.valueOf((char) ('A' + azar.nextInt(26))) : "";
            buscar(c, categoria, desde, candidatas, vistas);
        }
        if (candidatas.isEmpty()) return;
        Collections.shuffle(candidatas, azar);

        File dir = carpeta(c);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no se pudo crear " + dir);
        JSONArray lista = new JSONArray();
        Set<String> nuevas = new HashSet<>();
        int n = 0;
        for (JSONObject f : candidatas) {
            if (lista.length() >= CUANTAS) break;
            String nombre = "f" + n + ".jpg";
            try {
                Http.bajar(c, f.getString("url"), new File(dir, nombre), MAX_FOTO);
            } catch (IOException e) {
                continue;
            }
            lista.put(new JSONObject().put("archivo", nombre)
                    .put("autor", f.optString("autor")).put("licencia", f.optString("licencia")));
            nuevas.add(nombre);
            n++;
        }
        if (lista.length() == 0) return;
        prefs(c).edit().putString("lista", lista.toString()).putLong("hora", System.currentTimeMillis()).apply();
        File[] todas = dir.listFiles();
        if (todas != null) {
            for (File f : todas) if (!nuevas.contains(f.getName()) && !f.delete()) f.deleteOnExit();
        }
    }

    /** Pide a Commons hasta 50 archivos de una categoría y se queda con las fotos apaisadas y grandes. */
    private static void buscar(Context c, String categoria, String desde, List<JSONObject> out, Set<String> vistas)
            throws IOException, JSONException {
        String url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2"
                + "&generator=categorymembers&gcmtype=file&gcmlimit=50&gcmsort=sortkey"
                + "&gcmtitle=" + URLEncoder.encode("Category:" + categoria, "UTF-8")
                + (desde.isEmpty() ? "" : "&gcmstartsortkeyprefix=" + desde)
                + "&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiurlwidth=1920"
                + "&iiextmetadatafilter=Artist%7CLicenseShortName";
        JSONObject r = new JSONObject(new String(Http.get(c, url, 2 * 1024 * 1024), StandardCharsets.UTF_8));
        JSONObject q = r.optJSONObject("query");
        JSONArray paginas = q == null ? null : q.optJSONArray("pages");
        if (paginas == null) return;
        for (int i = 0; i < paginas.length(); i++) {
            JSONObject pag = paginas.getJSONObject(i);
            JSONArray infos = pag.optJSONArray("imageinfo");
            if (infos == null || infos.length() == 0) continue;
            JSONObject info = infos.getJSONObject(0);
            int w = info.optInt("width");
            int h = info.optInt("height");
            String foto = info.optString("thumburl", "");
            if (!"image/jpeg".equals(info.optString("mime")) || w < 1920 || h <= 0 || foto.isEmpty()) continue;
            double proporcion = (double) w / h;
            if (proporcion < 1.3 || proporcion > 2.1) continue;
            if (!vistas.add(foto)) continue;
            JSONObject meta = info.optJSONObject("extmetadata");
            out.add(new JSONObject()
                    .put("url", foto)
                    .put("autor", limpiar(valor(meta, "Artist"), 60))
                    .put("licencia", limpiar(valor(meta, "LicenseShortName"), 40)));
        }
    }

    private static String valor(JSONObject meta, String clave) {
        if (meta == null) return "";
        JSONObject o = meta.optJSONObject(clave);
        return o == null ? "" : o.optString("value", "");
    }

    /** El autor viene en HTML (a veces con enlaces): se deja solo el texto. */
    private static String limpiar(String html, int maximo) {
        String t = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().replaceAll("\\s+", " ").trim();
        return t.length() > maximo ? t.substring(0, maximo - 1) + "…" : t;
    }
}

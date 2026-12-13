package com.codezxmax.umbral;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Clima para el menú y el modo AFK, desde Open-Meteo (gratis, sin cuentas; datos CC BY 4.0).
 * La ciudad se elige desde el control del celular. Mientras no haya una, se adivina por la
 * zona horaria de la tele (por ejemplo America/Santiago → Santiago).
 */
final class Clima {

    private static final long CADA_MS = 30 * 60 * 1000L;
    private static final ExecutorService HILO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "umbral-clima");
        t.setDaemon(true);
        return t;
    });

    private Clima() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("umbral-clima", Context.MODE_PRIVATE);
    }

    /** Último clima guardado, en el formato que lee la página (o "null"). */
    static String json(Context c) {
        return prefs(c).getString("datos", "null");
    }

    /** Ciudad elegida: {nombre, lat, lon, auto}, o null. */
    static JSONObject ciudad(Context c) {
        try {
            String s = prefs(c).getString("ciudad", null);
            return s == null ? null : new JSONObject(s);
        } catch (JSONException e) {
            return null;
        }
    }

    static void elegir(Context c, String nombre, double lat, double lon, Runnable listo) {
        try {
            JSONObject o = new JSONObject().put("nombre", nombre).put("lat", lat).put("lon", lon).put("auto", false);
            prefs(c).edit().putString("ciudad", o.toString()).putLong("hora", 0).apply();
        } catch (JSONException ignorado) {
            return;
        }
        actualizar(c, true, listo);
    }

    /** Pide el clima si pasó media hora desde la última vez (o siempre, si forzar). */
    static void actualizar(Context c, boolean forzar, Runnable listo) {
        Context app = c.getApplicationContext();
        HILO.execute(() -> {
            SharedPreferences p = prefs(app);
            if (!forzar && System.currentTimeMillis() - p.getLong("hora", 0) < CADA_MS) return;
            try {
                JSONObject ciudad = ciudad(app);
                if (ciudad == null) {
                    ciudad = porZonaHoraria(app);
                    if (ciudad == null) return;
                    p.edit().putString("ciudad", ciudad.toString()).apply();
                }
                String url = String.format(Locale.ROOT,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                                + "&current=temperature_2m,weather_code,is_day"
                                + "&daily=weather_code,temperature_2m_max,temperature_2m_min"
                                + "&hourly=precipitation,precipitation_probability,weather_code"
                                + "&timezone=auto&forecast_days=5",
                        ciudad.getDouble("lat"), ciudad.getDouble("lon"));
                JSONObject r = new JSONObject(new String(Http.get(app, url, 256 * 1024), StandardCharsets.UTF_8));
                JSONObject actual = r.getJSONObject("current");
                JSONObject diario = r.getJSONObject("daily");
                JSONArray fechas = diario.getJSONArray("time");
                JSONArray dias = new JSONArray();
                for (int i = 0; i < fechas.length(); i++) {
                    dias.put(new JSONObject()
                            .put("fecha", fechas.getString(i))
                            .put("codigo", diario.getJSONArray("weather_code").optInt(i, 3))
                            .put("max", diario.getJSONArray("temperature_2m_max").optDouble(i, 0))
                            .put("min", diario.getJSONArray("temperature_2m_min").optDouble(i, 0)));
                }
                JSONObject datos = new JSONObject()
                        .put("ciudad", ciudad.optString("nombre"))
                        .put("actual", new JSONObject()
                                .put("temp", actual.optDouble("temperature_2m", 0))
                                .put("codigo", actual.optInt("weather_code", 3))
                                .put("dia", actual.optInt("is_day", 1) == 1))
                        .put("dias", dias)
                        .put("lluvia", lluvia(actual, r.optJSONObject("hourly")))
                        .put("hora", System.currentTimeMillis());
                p.edit().putString("datos", datos.toString()).putLong("hora", System.currentTimeMillis()).apply();
                if (listo != null) listo.run();
            } catch (IOException | JSONException | RuntimeException e) {
                // sin internet o respuesta rara: se reintenta en la próxima vuelta
            }
        });
    }

    /**
     * Hasta cuándo llueve (o desde cuándo va a llover), aproximado por hora:
     * "Lluvia hasta las 18:00 aprox.", "Lluvia desde las 21:00 aprox." o "Sin lluvia en las próximas 12 horas".
     */
    static String lluvia(JSONObject actual, JSONObject horas) {
        try {
            if (horas == null) return "";
            JSONArray tiempos = horas.getJSONArray("time");
            JSONArray mm = horas.optJSONArray("precipitation");
            JSONArray prob = horas.optJSONArray("precipitation_probability");
            JSONArray codigos = horas.optJSONArray("weather_code");
            String ahora = actual.optString("time", "");
            if (ahora.length() < 13) return "";
            int i0 = -1;
            for (int i = 0; i < tiempos.length(); i++) {
                if (tiempos.getString(i).startsWith(ahora.substring(0, 13))) {
                    i0 = i;
                    break;
                }
            }
            if (i0 < 0) return "";
            int fin = Math.min(tiempos.length() - 1, i0 + 24);
            boolean llueve = precipita(actual.optInt("weather_code", 0)) || llueveA(i0, mm, prob, codigos);
            String palabra = palabra(llueve ? actual.optInt("weather_code", 0) : 0, codigos, i0, fin);
            if (llueve) {
                for (int i = i0 + 1; i <= fin; i++) {
                    if (!llueveA(i, mm, prob, codigos)) return palabra + " hasta las " + hora(tiempos, i) + " aprox.";
                }
                return palabra + " todo el día";
            }
            for (int i = i0 + 1; i <= Math.min(fin, i0 + 12); i++) {
                if (llueveA(i, mm, prob, codigos)) {
                    return palabra(codigos.optInt(i, 61), codigos, i, i) + " desde las " + hora(tiempos, i) + " aprox.";
                }
            }
            return "Sin lluvia en las próximas 12 horas";
        } catch (JSONException | RuntimeException e) {
            return "";
        }
    }

    private static boolean llueveA(int i, JSONArray mm, JSONArray prob, JSONArray codigos) {
        double litros = mm == null ? 0 : mm.optDouble(i, 0);
        int probabilidad = prob == null ? 0 : prob.optInt(i, 0);
        int codigo = codigos == null ? 0 : codigos.optInt(i, 0);
        return litros >= 0.1 || (probabilidad >= 50 && precipita(codigo));
    }

    private static boolean precipita(int c) {
        return (c >= 51 && c <= 67) || (c >= 71 && c <= 77) || (c >= 80 && c <= 86) || c >= 95;
    }

    private static String palabra(int codigo, JSONArray codigos, int desde, int hasta) {
        int c = codigo;
        if (!precipita(c) && codigos != null) {
            for (int i = desde; i <= hasta && !precipita(c); i++) c = codigos.optInt(i, 0);
        }
        if ((c >= 71 && c <= 77) || c == 85 || c == 86) return "Nieve";
        if (c >= 95) return "Tormenta";
        if (c >= 51 && c <= 57) return "Llovizna";
        return "Lluvia";
    }

    private static String hora(JSONArray tiempos, int i) throws JSONException {
        String t = tiempos.getString(i);
        return t.length() >= 16 ? t.substring(11, 16) : t;
    }

    /** Busca ciudades por nombre (para elegir desde el celular). */
    static JSONArray buscar(Context c, String texto) throws IOException, JSONException {
        String url = "https://geocoding-api.open-meteo.com/v1/search?count=8&language=es&format=json&name="
                + URLEncoder.encode(texto.trim(), "UTF-8");
        JSONObject r = new JSONObject(new String(Http.get(c, url, 256 * 1024), StandardCharsets.UTF_8));
        JSONArray res = r.optJSONArray("results");
        JSONArray lista = new JSONArray();
        if (res == null) return lista;
        for (int i = 0; i < res.length(); i++) {
            JSONObject o = res.getJSONObject(i);
            StringBuilder detalle = new StringBuilder();
            for (String k : new String[]{"admin1", "country"}) {
                String v = o.optString(k, "");
                if (!v.isEmpty()) detalle.append(detalle.length() > 0 ? ", " : "").append(v);
            }
            lista.put(new JSONObject()
                    .put("nombre", o.optString("name"))
                    .put("detalle", detalle.toString())
                    .put("lat", o.optDouble("latitude"))
                    .put("lon", o.optDouble("longitude")));
        }
        return lista;
    }

    /** America/Santiago → busca "Santiago" y se queda con el resultado de esa misma zona horaria. */
    private static JSONObject porZonaHoraria(Context c) throws IOException, JSONException {
        String zona = TimeZone.getDefault().getID();
        int barra = zona.lastIndexOf('/');
        if (barra < 0 || zona.startsWith("Etc/")) return null;
        String nombre = zona.substring(barra + 1).replace('_', ' ');
        String url = "https://geocoding-api.open-meteo.com/v1/search?count=10&language=es&format=json&name="
                + URLEncoder.encode(nombre, "UTF-8");
        JSONObject r = new JSONObject(new String(Http.get(c, url, 256 * 1024), StandardCharsets.UTF_8));
        JSONArray res = r.optJSONArray("results");
        if (res == null || res.length() == 0) return null;
        JSONObject elegido = res.getJSONObject(0);
        for (int i = 0; i < res.length(); i++) {
            if (zona.equals(res.getJSONObject(i).optString("timezone"))) {
                elegido = res.getJSONObject(i);
                break;
            }
        }
        return new JSONObject()
                .put("nombre", elegido.optString("name", nombre))
                .put("lat", elegido.getDouble("latitude"))
                .put("lon", elegido.getDouble("longitude"))
                .put("auto", true);
    }
}

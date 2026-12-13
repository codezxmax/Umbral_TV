package com.codezxmax.umbral;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Mantiene encendida la depuración de la tele mientras el control por depuración está activo. Algunas teles la
 * apagan solas (al apagarse, al instalar algo o sin razón): Umbral TV recuerda cómo estaban sus ajustes cuando
 * funcionaba y los vuelve a dejar así. Para eso se da a sí mismo, por la depuración, el permiso de cambiar ajustes
 * del sistema (WRITE_SECURE_SETTINGS). Solo vuelve a encender: nunca apaga nada.
 */
final class Depuracion {

    static final String PERMISO = "android.permission.WRITE_SECURE_SETTINGS";

    private Depuracion() {
    }

    static boolean puedeCambiar(Context c) {
        return c.checkSelfPermission(PERMISO) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Ajustes que encienden la depuración: los de Android y los que algunas marcas agregan para la depuración
     * por red. Nunca los de esperar a un depurador o de cuánto dura el permiso.
     */
    static boolean esDeDepuracion(String clave) {
        String k = clave.toLowerCase(Locale.ROOT);
        if (k.equals("debug_app") || k.contains("wait_for_debugger") || k.contains("allowed_connection_time")
                || k.contains("debug_view") || k.contains("adb_keys")) {
            return false;
        }
        if (k.equals("development_settings_enabled") || k.contains("adb")) return true;
        return k.contains("debug") && (k.contains("net") || k.contains("tcp") || k.contains("wifi") || k.contains("remote")
                || k.contains("port") || k.contains("usb"));
    }

    /** De la salida de "settings list global|secure", los ajustes de depuración encendidos ("clave=valor"). */
    static JSONObject encendidos(String lista) {
        JSONObject o = new JSONObject();
        if (lista == null) return o;
        for (String linea : lista.split("\n")) {
            int igual = linea.indexOf('=');
            if (igual <= 0) continue;
            String k = linea.substring(0, igual).trim();
            String v = linea.substring(igual + 1).trim();
            if (!esDeDepuracion(k) || apagado(v)) continue;
            try {
                o.put(k, v);
            } catch (JSONException ignorado) {
                // no pasa con textos
            }
        }
        return o;
    }

    /**
     * Si la tele apagó algún ajuste de depuración que estaba encendido cuando funcionaba, lo vuelve a encender.
     * Devuelve qué hizo, para el historial.
     */
    static String revivir(Context c, JSONObject recordados) {
        if (!puedeCambiar(c)) return "sin permiso para cambiar ajustes (se pide la próxima vez que conecte)";
        JSONObject global = recordados.optJSONObject("global");
        JSONObject seguro = recordados.optJSONObject("secure");
        if (global == null || global.length() == 0) {
            // Todavía no se alcanzó a recordar: lo mínimo de Android.
            global = new JSONObject();
            try {
                global.put(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, "1").put(Settings.Global.ADB_ENABLED, "1");
            } catch (JSONException ignorado) {
                // no pasa
            }
        }
        List<String> cambios = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        restaurar(cr, global, false, cambios);
        if (seguro != null) restaurar(cr, seguro, true, cambios);
        return cambios.isEmpty() ? "los ajustes de depuración siguen encendidos"
                : "encendido de nuevo: " + android.text.TextUtils.join(", ", cambios);
    }

    private static void restaurar(ContentResolver cr, JSONObject ajustes, boolean seguro, List<String> cambios) {
        Iterator<String> claves = ajustes.keys();
        while (claves.hasNext()) {
            String k = claves.next();
            String v = ajustes.optString(k, "");
            if (!esDeDepuracion(k) || apagado(v)) continue;
            try {
                String actual = seguro ? Settings.Secure.getString(cr, k) : Settings.Global.getString(cr, k);
                if (actual != null && !apagado(actual)) continue;   // sigue encendido (o con otro valor válido)
                boolean ok = seguro ? Settings.Secure.putString(cr, k, v) : Settings.Global.putString(cr, k, v);
                if (ok) cambios.add(k + "=" + v);
            } catch (RuntimeException e) {
                cambios.add(k + " (no se pudo: " + e.getMessage() + ")");
            }
        }
    }

    /** Apaga y vuelve a prender la depuración: reinicia el servicio de la tele que atiende al control. */
    static boolean reiniciar(Context c) {
        if (!puedeCambiar(c)) return false;
        ContentResolver cr = c.getContentResolver();
        try {
            if (!"1".equals(Settings.Global.getString(cr, Settings.Global.ADB_ENABLED))) return false;
            Settings.Global.putString(cr, Settings.Global.ADB_ENABLED, "0");
            Thread.sleep(1500);
            Settings.Global.putString(cr, Settings.Global.ADB_ENABLED, "1");
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Settings.Global.putString(cr, Settings.Global.ADB_ENABLED, "1");
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Cómo están ahora los ajustes principales, para el historial. */
    static String resumen(Context c) {
        ContentResolver cr = c.getContentResolver();
        String dev = valor(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED);
        String usb = valor(cr, Settings.Global.ADB_ENABLED);
        String red = valor(cr, "adb_wifi_enabled");
        return "opciones de desarrollador " + dev + " · depuración " + usb + " · inalámbrica " + red
                + (puedeCambiar(c) ? "" : " · sin permiso para cambiarlos");
    }

    private static String valor(ContentResolver cr, String k) {
        try {
            String v = Settings.Global.getString(cr, k);
            return v == null ? "—" : v;
        } catch (RuntimeException e) {
            return "?";
        }
    }

    private static boolean apagado(String v) {
        return v == null || v.isEmpty() || v.equals("0") || v.equalsIgnoreCase("false") || v.equalsIgnoreCase("null");
    }
}

package com.codezxmax.umbral;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Autocompletado del control remoto:
 *  - perfiles con PIN (por ejemplo, el perfil de Netflix con código): el PIN se guarda cifrado con
 *    una llave del Keystore de la tele y nunca vuelve al celular; la tele lo escribe sola,
 *  - textos guardados (correos, búsquedas frecuentes) y el historial de lo escrito.
 */
final class Perfiles {

    private static final String LLAVE = "umbral-perfiles";
    private static final int MAX_HISTORIAL = 40;

    private Perfiles() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("umbral-perfiles", Context.MODE_PRIVATE);
    }

    private static JSONArray leer(Context c, String clave) {
        try {
            return new JSONArray(prefs(c).getString(clave, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    /* ---------- perfiles con PIN ---------- */

    /** Perfiles sin el PIN: [{id, nombre, app}]. */
    static synchronized JSONArray lista(Context c) {
        JSONArray out = new JSONArray();
        JSONArray todos = leer(c, "perfiles");
        for (int i = 0; i < todos.length(); i++) {
            JSONObject p = todos.optJSONObject(i);
            if (p == null) continue;
            try {
                out.put(new JSONObject().put("id", p.optString("id")).put("nombre", p.optString("nombre"))
                        .put("app", p.optString("app")).put("largo", p.optInt("largo", 4)));
            } catch (JSONException ignorado) {
                // no pasa con estos valores
            }
        }
        return out;
    }

    /** Guarda un perfil. Devuelve null si salió bien, o un mensaje. */
    static synchronized String guardar(Context c, String nombre, String app, String pin) {
        String n = nombre == null ? "" : nombre.trim();
        if (n.isEmpty()) return "Ponle un nombre al perfil.";
        if (n.length() > 40) n = n.substring(0, 40);
        if (pin == null || !pin.matches("\\d{4,8}")) return "El código del perfil son de 4 a 8 números.";
        String cifrado = cifrar(pin);
        if (cifrado == null) return "Esta tele no permite guardar códigos de forma segura.";
        JSONArray todos = leer(c, "perfiles");
        if (todos.length() >= 30) return "Ya hay 30 perfiles guardados.";
        try {
            todos.put(new JSONObject().put("id", UUID.randomUUID().toString()).put("nombre", n)
                    .put("app", app == null ? "" : app).put("pin", cifrado).put("largo", pin.length()));
        } catch (JSONException e) {
            return "No se pudo guardar.";
        }
        prefs(c).edit().putString("perfiles", todos.toString()).apply();
        return null;
    }

    static synchronized void borrar(Context c, String id) {
        JSONArray todos = leer(c, "perfiles");
        JSONArray quedan = new JSONArray();
        for (int i = 0; i < todos.length(); i++) {
            JSONObject p = todos.optJSONObject(i);
            if (p != null && !p.optString("id").equals(id)) quedan.put(p);
        }
        prefs(c).edit().putString("perfiles", quedan.toString()).apply();
    }

    /** El PIN de un perfil, para que la tele lo escriba. null si no existe o no se pudo leer. */
    static synchronized String pin(Context c, String id) {
        JSONArray todos = leer(c, "perfiles");
        for (int i = 0; i < todos.length(); i++) {
            JSONObject p = todos.optJSONObject(i);
            if (p != null && p.optString("id").equals(id)) return descifrar(p.optString("pin"));
        }
        return null;
    }

    /* ---------- textos guardados e historial ---------- */

    static synchronized JSONArray textos(Context c) {
        return leer(c, "textos");
    }

    static synchronized String guardarTexto(Context c, String texto) {
        String t = texto == null ? "" : texto.trim();
        if (t.isEmpty()) return "No hay nada que guardar.";
        if (t.length() > 200) return "El texto es demasiado largo (máximo 200 caracteres).";
        JSONArray todos = leer(c, "textos");
        for (int i = 0; i < todos.length(); i++) {
            JSONObject o = todos.optJSONObject(i);
            if (o != null && t.equals(o.optString("v"))) return null;
        }
        if (todos.length() >= 50) return "Ya hay 50 textos guardados.";
        try {
            todos.put(new JSONObject().put("id", UUID.randomUUID().toString()).put("v", t));
        } catch (JSONException e) {
            return "No se pudo guardar.";
        }
        prefs(c).edit().putString("textos", todos.toString()).apply();
        return null;
    }

    static synchronized void borrarTexto(Context c, String id) {
        JSONArray todos = leer(c, "textos");
        JSONArray quedan = new JSONArray();
        for (int i = 0; i < todos.length(); i++) {
            JSONObject o = todos.optJSONObject(i);
            if (o != null && !o.optString("id").equals(id)) quedan.put(o);
        }
        prefs(c).edit().putString("textos", quedan.toString()).apply();
    }

    static synchronized JSONArray historial(Context c) {
        return leer(c, "historial");
    }

    /** Lo último que se escribió primero, sin repetidos. */
    static synchronized void recordar(Context c, String texto) {
        String t = texto == null ? "" : texto.trim();
        if (t.length() < 2 || t.length() > 200) return;
        JSONArray viejo = leer(c, "historial");
        JSONArray nuevo = new JSONArray().put(t);
        for (int i = 0; i < viejo.length() && nuevo.length() < MAX_HISTORIAL; i++) {
            String v = viejo.optString(i);
            if (!v.isEmpty() && !v.equals(t)) nuevo.put(v);
        }
        prefs(c).edit().putString("historial", nuevo.toString()).apply();
    }

    static synchronized void olvidarHistorial(Context c) {
        prefs(c).edit().remove("historial").apply();
    }

    /* ---------- cifrado con el Keystore de Android (AES-GCM) ---------- */

    private static SecretKey llave() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(LLAVE)) {
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(LLAVE,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            return g.generateKey();
        }
        return (SecretKey) ks.getKey(LLAVE, null);
    }

    private static String cifrar(String texto) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, llave());
            byte[] iv = c.getIV();
            byte[] datos = c.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            byte[] todo = new byte[1 + iv.length + datos.length];
            todo[0] = (byte) iv.length;
            System.arraycopy(iv, 0, todo, 1, iv.length);
            System.arraycopy(datos, 0, todo, 1 + iv.length, datos.length);
            return Base64.encodeToString(todo, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private static String descifrar(String guardado) {
        try {
            byte[] todo = Base64.decode(guardado, Base64.NO_WRAP);
            int largoIv = todo[0];
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, llave(), new GCMParameterSpec(128, todo, 1, largoIv));
            return new String(c.doFinal(todo, 1 + largoIv, todo.length - 1 - largoIv), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}

package com.codezxmax.umbral;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/** Datos guardados de Umbral TV: nombre, PIN (solo su hash), bloqueo, modo AFK y código del control remoto. */
final class Store {

    static final String DEFAULT_PIN = "1234";
    private static final String DEFAULT_NAME = "Usuario";
    private static final int MAX_FAILS = 5;
    private static final long WAIT_MS = 30_000L;

    // Intentos fallidos: viven en memoria y se reinician si el proceso se cierra.
    private static int fails;
    private static long waitUntil;

    private Store() { }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("umbral", Context.MODE_PRIVATE);
    }

    /** La primera vez crea el PIN inicial (1234). */
    static synchronized void init(Context c) {
        SharedPreferences p = prefs(c);
        if (p.contains("hash")) return;
        String salt = newSalt();
        p.edit()
                .putString("salt", salt)
                .putString("hash", hash(salt, DEFAULT_PIN))
                .putInt("len", DEFAULT_PIN.length())
                .putBoolean("pinDefault", true)
                .putString("name", DEFAULT_NAME)
                .putBoolean("locked", true)
                .apply();
    }

    static String name(Context c) {
        return prefs(c).getString("name", DEFAULT_NAME);
    }

    static void setName(Context c, String name) {
        if (name == null) return;
        String n = name.trim();
        if (n.isEmpty()) return;
        if (n.length() > 24) n = n.substring(0, 24);
        prefs(c).edit().putString("name", n).apply();
    }

    static int pinLength(Context c) {
        return prefs(c).getInt("len", DEFAULT_PIN.length());
    }

    static boolean pinIsDefault(Context c) {
        return prefs(c).getBoolean("pinDefault", true);
    }

    /** Cuántas veces ha arrancado el sistema: cambia cada vez que el TV se reinicia. */
    private static int bootCount(Context c) {
        return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    /** Bloqueada si alguien la bloqueó, si se apagó la pantalla o si el TV se reinició. */
    static boolean isLocked(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean("locked", true)) return true;
        int boot = bootCount(c);
        return boot != -1 && boot != p.getInt("boot", -2);
    }

    static void lock(Context c) {
        prefs(c).edit().putBoolean("locked", true).apply();
    }

    /** @return 0 si el PIN es correcto, -1 si no, o los segundos que hay que esperar. */
    static synchronized int tryPin(Context c, String pin) {
        long now = SystemClock.elapsedRealtime();
        if (waitUntil > now) return (int) ((waitUntil - now + 999) / 1000);
        if (matches(c, pin)) {
            fails = 0;
            prefs(c).edit().putBoolean("locked", false).putInt("boot", bootCount(c)).apply();
            return 0;
        }
        fails++;
        if (fails >= MAX_FAILS) {
            fails = 0;
            waitUntil = now + WAIT_MS;
            return (int) (WAIT_MS / 1000);
        }
        return -1;
    }

    static boolean checkPin(Context c, String pin) {
        return matches(c, pin);
    }

    static synchronized boolean changePin(Context c, String current, String next) {
        if (next == null || !next.matches("\\d{4,6}") || !matches(c, current)) return false;
        String salt = newSalt();
        prefs(c).edit()
                .putString("salt", salt)
                .putString("hash", hash(salt, next))
                .putInt("len", next.length())
                .putBoolean("pinDefault", false)
                .apply();
        return true;
    }

    /** Minutos sin tocar el control antes del modo AFK en Umbral TV (0 = nunca). */
    static int afkMinutos(Context c) {
        return prefs(c).getInt("afk", 5);
    }

    static void setAfkMinutos(Context c, int minutos) {
        prefs(c).edit().putInt("afk", Math.max(0, Math.min(120, minutos))).apply();
    }

    /** El control de apps por depuración (ADB) está activado desde el celular. */
    static boolean adbActivo(Context c) {
        return prefs(c).getBoolean("adb", false);
    }

    static void setAdbActivo(Context c, boolean activo) {
        prefs(c).edit().putBoolean("adb", activo).apply();
    }

    /** La tele ya aceptó alguna vez la llave de Umbral TV («Permitir siempre»). */
    static boolean adbLlaveConocida(Context c) {
        return prefs(c).getBoolean("adbLlave", false);
    }

    static void setAdbLlaveConocida(Context c, boolean si) {
        prefs(c).edit().putBoolean("adbLlave", si).apply();
    }

    /** Ajustes de depuración que estaban encendidos la última vez que funcionó (JSON {global, secure}). */
    static String adbAjustes(Context c) {
        return prefs(c).getString("adbAjustes", "{}");
    }

    static void setAdbAjustes(Context c, String json) {
        prefs(c).edit().putString("adbAjustes", json).apply();
    }

    /** Últimos cambios del control por depuración, con fecha y hora (sobrevive a reinicios). */
    static synchronized String historialAdb(Context c) {
        return prefs(c).getString("adbHistorial", "");
    }

    static synchronized void anotarAdb(Context c, String linea) {
        String h = prefs(c).getString("adbHistorial", "");
        String[] lineas = (h.isEmpty() ? linea : h + "\n" + linea).split("\n");
        int desde = Math.max(0, lineas.length - 16);
        StringBuilder b = new StringBuilder();
        for (int i = desde; i < lineas.length; i++) {
            if (b.length() > 0) b.append('\n');
            b.append(lineas[i]);
        }
        prefs(c).edit().putString("adbHistorial", b.toString()).apply();
    }

    /** Código secreto del QR del control remoto. Se crea la primera vez. */
    static synchronized String tokenRemoto(Context c) {
        String t = prefs(c).getString("remoto", null);
        return t != null ? t : nuevoTokenRemoto(c);
    }

    /** Código nuevo: los celulares que tenían el anterior quedan desconectados. */
    static synchronized String nuevoTokenRemoto(Context c) {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        String t = hex(b);
        prefs(c).edit().putString("remoto", t).apply();
        return t;
    }

    /**
     * Cómo le llegó la última pregunta al Asistente en esta tele: "intent" (la búsqueda de Android) o "voz" (dictada
     * por el control remoto de Google). Vacío si todavía no se sabe. Se prueba primero lo que funcionó.
     */
    static String asistenteVia(Context c) {
        return prefs(c).getString("asistenteVia", "");
    }

    static void setAsistenteVia(Context c, String via) {
        prefs(c).edit().putString("asistenteVia", via).remove("asistenteInicio").apply();
    }

    /** Inicio de Google que activó una versión anterior de Umbral para el Asistente, para volver a desactivarlo (o null). */
    static String inicioPrestado(Context c) {
        return prefs(c).getString("inicioPrestado", null);
    }

    static void setInicioPrestado(Context c, String paquete) {
        // commit: si Umbral se cae justo después, al volver sabe que tiene que desactivarlo
        if (paquete == null) prefs(c).edit().remove("inicioPrestado").commit();
        else prefs(c).edit().putString("inicioPrestado", paquete).commit();
    }

    /** Nombre fijo de la tele en la red ("umbral-7f3a"): no cambia aunque la tele cambie de Wi-Fi o de IP. */
    static synchronized String nombreRed(Context c) {
        String n = prefs(c).getString("nombreRed", null);
        if (n != null && n.matches("umbral-[0-9a-f]{4}")) return n;
        byte[] b = new byte[2];
        new SecureRandom().nextBytes(b);
        n = "umbral-" + hex(b);
        prefs(c).edit().putString("nombreRed", n).apply();
        return n;
    }

    private static boolean matches(Context c, String pin) {
        if (pin == null) return false;
        SharedPreferences p = prefs(c);
        String salt = p.getString("salt", null);
        String stored = p.getString("hash", null);
        if (salt == null || stored == null) return false;
        return MessageDigest.isEqual(
                hash(salt, pin).getBytes(StandardCharsets.UTF_8),
                stored.getBytes(StandardCharsets.UTF_8));
    }

    private static String newSalt() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return hex(b);
    }

    private static String hash(String salt, String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hex(md.digest((salt + ":" + pin).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            s.append(Character.forDigit((b >> 4) & 0xF, 16));
            s.append(Character.forDigit(b & 0xF, 16));
        }
        return s.toString();
    }
}

package com.codezxmax.umbral;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.session.MediaController;
import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lo que alimenta la tarjeta "Continuar viendo" del menú:
 *  - lo último que se reprodujo (título, subtítulo e imagen), si Android deja leer las sesiones de medios;
 *  - si no, la última app que se abrió.
 * Todo queda en la tele.
 */
final class Continuar {

    private static final long VIGENCIA_MS = 3L * 24 * 3600 * 1000;
    private static final ExecutorService HILO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "umbral-continuar");
        t.setDaemon(true);
        return t;
    });

    /** Sesión de medios más reciente, para "Reproducir" (solo mientras la app la mantenga viva). */
    static volatile MediaController sesion;

    private Continuar() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("umbral-continuar", Context.MODE_PRIVATE);
    }

    static File archivoArte(Context c) {
        return new File(c.getFilesDir(), "continuar.jpg");
    }

    /** Guarda lo que se está reproduciendo. La imagen se escribe solo si cambió el contenido. */
    static void guardar(Context c, String pkg, String titulo, String subtitulo, Bitmap arte) {
        Context app = c.getApplicationContext();
        String firma = pkg + "|" + titulo + "|" + subtitulo;
        SharedPreferences p = prefs(app);
        long ahora = System.currentTimeMillis();
        if (firma.equals(p.getString("firma", null))) {
            if (ahora - p.getLong("hora", 0) > 60000) p.edit().putLong("hora", ahora).apply();
            return;
        }
        Bitmap copia = arte != null ? reducir(arte) : null;
        HILO.execute(() -> {
            boolean conArte = false;
            if (copia != null) {
                File f = archivoArte(app);
                File tmp = new File(f.getPath() + ".tmp");
                try (FileOutputStream o = new FileOutputStream(tmp)) {
                    conArte = copia.compress(Bitmap.CompressFormat.JPEG, 86, o);
                } catch (IOException | RuntimeException e) {
                    conArte = false;
                }
                conArte = conArte && tmp.renameTo(f);
            }
            prefs(app).edit()
                    .putString("firma", firma)
                    .putString("pkg", pkg)
                    .putString("titulo", titulo)
                    .putString("subtitulo", subtitulo == null ? "" : subtitulo)
                    .putBoolean("arte", conArte)
                    .putLong("hora", System.currentTimeMillis())
                    .apply();
            MainActivity.ejecutar("umbral.continuarCambio()");
        });
    }

    /** La última app que estuvo en pantalla (para cuando no hay nada reproduciéndose). */
    static void ultimaApp(Context c, String pkg) {
        SharedPreferences p = prefs(c);
        if (pkg.equals(p.getString("ultima", null)) && System.currentTimeMillis() - p.getLong("ultimaHora", 0) < 60000) return;
        p.edit().putString("ultima", pkg).putLong("ultimaHora", System.currentTimeMillis()).apply();
    }

    /** JSON para la interfaz, o "null" si no hay nada reciente. */
    static String json(Context c) {
        SharedPreferences p = prefs(c);
        long ahora = System.currentTimeMillis();
        try {
            JSONObject o = new JSONObject();
            String pkg = p.getString("pkg", null);
            long hora = p.getLong("hora", 0);
            String ultima = p.getString("ultima", null);
            long ultimaHora = p.getLong("ultimaHora", 0);
            boolean hayMedio = pkg != null && ahora - hora < VIGENCIA_MS && instalada(c, pkg);
            // Si después de ver algo se abrió otra app, manda la app más reciente.
            if (hayMedio && ultima != null && !ultima.equals(pkg) && ultimaHora > hora + 60000) hayMedio = false;
            if (hayMedio) {
                o.put("fuente", "sesion");
                o.put("pkg", pkg);
                o.put("app", etiqueta(c, pkg));
                o.put("titulo", p.getString("titulo", ""));
                o.put("subtitulo", p.getString("subtitulo", ""));
                if (p.getBoolean("arte", false) && archivoArte(c).isFile()) o.put("arte", "/continuar.jpg?v=" + hora);
                MediaController s = sesion;
                o.put("enVivo", s != null && pkg.equals(s.getPackageName()));
                return o.toString();
            }
            if (ultima != null && ahora - ultimaHora < VIGENCIA_MS && instalada(c, ultima)) {
                o.put("fuente", "app");
                o.put("pkg", ultima);
                o.put("app", etiqueta(c, ultima));
                o.put("titulo", etiqueta(c, ultima));
                o.put("subtitulo", "");
                return o.toString();
            }
        } catch (JSONException | RuntimeException e) {
            // nada que mostrar
        }
        return "null";
    }

    /** "Reproducir": vuelve a la app (a su reproductor, si la sesión sigue viva) y le pide que siga. */
    static boolean reanudar(Context c, String pkg) {
        MediaController s = sesion;
        if (s != null && pkg != null && pkg.equals(s.getPackageName())) {
            try {
                PendingIntent pi = s.getSessionActivity();
                boolean abierta = false;
                if (pi != null) {
                    try {
                        if (Build.VERSION.SDK_INT >= 34) {
                            // Android 14+: hay que permitir que la app abra su pantalla con nuestro permiso
                            ActivityOptions o = ActivityOptions.makeBasic();
                            o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                            pi.send(c, 0, null, null, null, null, o.toBundle());
                        } else {
                            pi.send();
                        }
                        abierta = true;
                    } catch (PendingIntent.CanceledException | RuntimeException ignorado) {
                        // se abre la app normal
                    }
                }
                if (!abierta) abierta = abrir(c, pkg);
                s.getTransportControls().play();
                return abierta;
            } catch (RuntimeException e) {
                // la sesión ya no existe
            }
        }
        return abrir(c, pkg);
    }

    private static boolean abrir(Context c, String pkg) {
        if (pkg == null) return false;
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean instalada(Context c, String pkg) {
        try {
            c.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    private static String etiqueta(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return pkg;
        }
    }

    /** Copia de a lo más 1280×720 (las sesiones a veces traen imágenes enormes). */
    private static Bitmap reducir(Bitmap b) {
        try {
            int w = b.getWidth();
            int h = b.getHeight();
            if (w <= 0 || h <= 0) return null;
            float f = Math.min(1f, Math.min(1280f / w, 720f / h));
            // Copia propia en ARGB_8888 (la de la app puede ser de hardware o reciclarse después).
            Bitmap copia = b.copy(Bitmap.Config.ARGB_8888, false);
            if (copia == null || f >= 1f) return copia;
            Bitmap chica = Bitmap.createScaledBitmap(copia, Math.max(1, Math.round(w * f)), Math.max(1, Math.round(h * f)), true);
            if (chica != copia) copia.recycle();
            return chica;
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }
}

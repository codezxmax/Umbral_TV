package com.codezxmax.umbral;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Actualizaciones: revisa el version.json del último release publicado y, si hay una versión
 * más nueva, la descarga, comprueba su suma SHA-256 y la instala. Android además exige que venga
 * firmada con la misma llave que la versión instalada.
 *
 * Apenas se detecta una versión nueva, se instala sola y sin preguntar:
 *  1. en Android 12 o más nuevo, con el instalador de Android, pidiéndole que no pregunte (una app se
 *     puede actualizar a sí misma así);
 *  2. si no se puede (Android 11 o anterior, o una tele que igual quiere preguntar), por el control por
 *     depuración, si está activo: copia el APK a la tele y corre "pm install" ahí mismo;
 *  3. si no hay ninguna de las dos, queda la ventana de Android, que se abre en el menú de Umbral TV.
 */
final class Updater {

    interface Failure {
        void failed(String message);
    }

    static final String EXTRA_SIN_PREGUNTAR = "com.codezxmax.umbral.SIN_PREGUNTAR";

    // El servicio revisa cada 2 minutos; el margen evita que una revisión se salte por segundos.
    private static final long CHECK_EVERY_MS = 100 * 1000L;
    private static final long MAX_APK_BYTES = 100L * 1024 * 1024;
    private static final int MAX_INTENTOS = 3;
    /** Tras mandar "pm install" por la depuración, Android cierra Umbral TV en segundos; si no, algo falló. */
    private static final long ESPERA_DEPURACION_MS = 150 * 1000L;
    private static final String DESCARGA = "actualizacion.apk";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    static volatile boolean busy;

    private Updater() { }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("umbral-actualizaciones", Context.MODE_PRIVATE);
    }

    static int currentCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    static String currentName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** La versión nueva que se puede instalar, o null si ya está al día. */
    static JSONObject pending(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getInt("code", 0) <= currentCode(c)) return null;
        JSONObject o = new JSONObject();
        try {
            o.put("name", p.getString("name", ""));
            o.put("notes", p.getString("notes", ""));
        } catch (JSONException ignored) {
            return null;
        }
        return o;
    }

    /** ¿Todavía no se abrió sola la ventana de instalación de esta versión? (si se cancela, no insiste) */
    static boolean autoPermitida(Context c) {
        SharedPreferences p = prefs(c);
        return p.getInt("auto", 0) != p.getInt("code", 0);
    }

    static void marcarAuto(Context c) {
        SharedPreferences p = prefs(c);
        p.edit().putInt("auto", p.getInt("code", 0)).apply();
    }

    /** Revisa si hay versión nueva: como mucho cada 2 minutos, o al tiro si force es true. */
    static void check(Context c, boolean force, Runnable done) {
        final Context app = c.getApplicationContext();
        final SharedPreferences p = prefs(app);
        if (!force && System.currentTimeMillis() - p.getLong("checked", 0) < CHECK_EVERY_MS) return;
        IO.execute(() -> {
            try {
                JSONObject j = new JSONObject(download(app.getString(R.string.update_url)));
                p.edit()
                        .putLong("checked", System.currentTimeMillis())
                        .putInt("code", j.getInt("versionCode"))
                        .putString("name", j.optString("versionName"))
                        .putString("apk", j.getString("apk"))
                        .putString("sha256", j.getString("sha256").toLowerCase(Locale.ROOT))
                        .putString("notes", j.optString("notas"))
                        .apply();
            } catch (IOException | JSONException | RuntimeException e) {
                // Sin internet o sin versiones publicadas todavía: se reintenta más tarde.
            } finally {
                if (done != null) done.run();
            }
        });
    }

    /* ---------- sin preguntar ---------- */

    /** Instala la versión nueva sin preguntar nada, si esta tele lo permite. Se llama apenas se detecta. */
    static void autoInstalar(Context c) {
        final Context app = c.getApplicationContext();
        if (busy) return;
        if (pending(app) == null) {
            borrarDescarga(app);
            return;
        }
        if (porAndroid(app)) {
            busy = true;
            IO.execute(() -> {
                try {
                    installNow(app, true);
                } catch (Exception e) {
                    busy = false;   // sin internet, por ejemplo: se reintenta en la próxima revisión
                }
            });
            return;
        }
        final Acciones acciones = Acciones.activa();
        if (acciones == null || !porDepuracion(app, acciones)) return;
        busy = true;
        final boolean abrir = MainActivity.visible;
        final SharedPreferences p = prefs(app);
        final int code = p.getInt("code", 0);
        IO.execute(() -> {
            boolean ventana = false;
            try {
                File apk = descargar(app);
                acciones.instalarPorDepuracion(apk, abrir);
                int veces = p.getInt("adbCode", 0) == code ? p.getInt("adbVeces", 0) + 1 : 1;
                p.edit().putInt("adbCode", code).putInt("adbVeces", veces)
                        .putLong("adbEn", System.currentTimeMillis()).apply();
                avisar(app);
                // Android cierra Umbral TV en unos segundos para cambiarlo por la versión nueva.
            } catch (Adb.SinPermiso e) {
                // La tele aceptó la llave solo una vez (sin «Permitir siempre»): con esta versión, la ventana.
                p.edit().putInt("adbCode", code).putInt("adbVeces", MAX_INTENTOS).apply();
                ventana = true;
            } catch (Exception e) {
                // sin internet o sin conexión con la depuración: se reintenta en la próxima revisión
            }
            busy = false;
            if (ventana) MainActivity.autoActualizar();
        });
    }

    /** true si la versión nueva se está instalando o se va a instalar sin preguntar: no hace falta la ventana. */
    static boolean sinVentana(Context c) {
        Context app = c.getApplicationContext();
        if (instalando(app) || porAndroid(app)) return true;
        Acciones a = Acciones.activa();
        return a != null && porDepuracion(app, a);
    }

    /** Ya está descargando, o ya mandó a instalar y falta que Android cierre Umbral TV. */
    static boolean instalando(Context c) {
        return busy || esperandoDepuracion(prefs(c));
    }

    /** Android 12 o más nuevo deja que una app se actualice a sí misma sin preguntar, salvo que la tele diga que no. */
    private static boolean porAndroid(Context app) {
        if (Build.VERSION.SDK_INT < 31 || !app.getPackageManager().canRequestPackageInstalls()) return false;
        SharedPreferences p = prefs(app);
        return p.getInt("sinSilencio", 0) != p.getInt("code", 0);
    }

    private static boolean porDepuracion(Context app, Acciones a) {
        SharedPreferences p = prefs(app);
        boolean estaVersion = p.getInt("adbCode", 0) == p.getInt("code", 0);
        if (estaVersion && (p.getInt("adbVeces", 0) >= MAX_INTENTOS || esperandoDepuracion(p))) return false;
        return a.puedeInstalarPorDepuracion();
    }

    private static boolean esperandoDepuracion(SharedPreferences p) {
        return p.getInt("adbCode", 0) == p.getInt("code", 0)
                && System.currentTimeMillis() - p.getLong("adbEn", 0) < ESPERA_DEPURACION_MS;
    }

    /** La tele igual quiere que alguien confirme: con esta versión ya no se insiste por ese camino. */
    static void sinSilencio(Context c, int sesion) {
        Context app = c.getApplicationContext();
        if (sesion >= 0) {
            try {
                app.getPackageManager().getPackageInstaller().abandonSession(sesion);
            } catch (RuntimeException ignorado) {
                // ya no existe
            }
        }
        SharedPreferences p = prefs(app);
        p.edit().putInt("sinSilencio", p.getInt("code", 0)).apply();
        busy = false;
        autoInstalar(app);              // por la depuración, si está activa
        MainActivity.autoActualizar();  // si no, la ventana de Android cuando se esté en el menú
    }

    /** El instalador de Android falló sin preguntar: después de unas veces, esta versión va por otro camino. */
    static void falloSinPreguntar(Context c) {
        SharedPreferences p = prefs(c);
        int code = p.getInt("code", 0);
        int fallas = p.getInt("piCode", 0) == code ? p.getInt("piFallas", 0) + 1 : 1;
        SharedPreferences.Editor e = p.edit().putInt("piCode", code).putInt("piFallas", fallas);
        if (fallas >= MAX_INTENTOS) e.putInt("sinSilencio", code);
        e.apply();
    }

    /** En la tele (si se está en el menú) y en los celulares conectados: Umbral TV se va a reiniciar. */
    private static void avisar(Context app) {
        MainActivity.ejecutar("umbral.actualizandoSola()");
        Acciones a = Acciones.activa();
        if (a != null) a.avisarActualizacion(prefs(app).getString("name", ""));
    }

    /* ---------- con la ventana de Android ---------- */

    /** Descarga la versión nueva y abre el instalador. false si ya hay una descarga en curso. */
    static boolean install(Context c, Failure onFailure) {
        if (busy) return false;
        busy = true;
        final Context app = c.getApplicationContext();
        IO.execute(() -> {
            try {
                installNow(app, false);
            } catch (Exception e) {
                busy = false;
                onFailure.failed(e.getMessage() != null ? e.getMessage() : "No se pudo actualizar");
            }
        });
        return true;
    }

    private static void installNow(Context c, boolean sinPreguntar) throws Exception {
        SharedPreferences p = prefs(c);
        String url = p.getString("apk", null);
        String expected = p.getString("sha256", null);
        if (url == null || expected == null || p.getInt("code", 0) <= currentCode(c)) {
            throw new IOException("No hay una versión nueva");
        }

        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(id);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            HttpURLConnection conn = open(url);
            try (InputStream in = new DigestInputStream(new BufferedInputStream(conn.getInputStream()), md);
                 OutputStream out = session.openWrite("umbral.apk", 0, -1)) {
                copiar(in, out);
                session.fsync(out);
            } finally {
                conn.disconnect();
            }
            if (!expected.equals(hex(md.digest()))) {
                throw new IOException("La descarga no coincide con la versión publicada");
            }
            if (sinPreguntar) avisar(c);
            Intent callback = new Intent(c, UpdateReceiver.class);
            callback.putExtra(EXTRA_SIN_PREGUNTAR, sinPreguntar);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pi = PendingIntent.getBroadcast(c, id, callback, flags);
            session.commit(pi.getIntentSender());
            session.close();
        } catch (Exception e) {
            session.abandon();
            throw e;
        }
    }

    /* ---------- descarga ---------- */

    /** Descarga la versión nueva a un archivo de la app, comprobando su suma SHA-256. */
    private static File descargar(Context c) throws Exception {
        SharedPreferences p = prefs(c);
        String url = p.getString("apk", null);
        String expected = p.getString("sha256", null);
        if (url == null || expected == null || p.getInt("code", 0) <= currentCode(c)) {
            throw new IOException("No hay una versión nueva");
        }
        File listo = new File(c.getCacheDir(), DESCARGA);
        if (listo.isFile() && expected.equals(sha256(listo))) return listo;   // ya estaba descargada
        File parte = new File(c.getCacheDir(), DESCARGA + ".parte");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        HttpURLConnection conn = open(url);
        try (InputStream in = new DigestInputStream(new BufferedInputStream(conn.getInputStream()), md);
             OutputStream out = new FileOutputStream(parte)) {
            copiar(in, out);
        } finally {
            conn.disconnect();
        }
        if (!expected.equals(hex(md.digest()))) {
            parte.delete();
            throw new IOException("La descarga no coincide con la versión publicada");
        }
        if (listo.exists() && !listo.delete()) throw new IOException("No se pudo reemplazar la descarga anterior");
        if (!parte.renameTo(listo)) throw new IOException("No se pudo guardar la descarga");
        return listo;
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(new FileInputStream(f), md)) {
            byte[] buf = new byte[64 * 1024];
            while (in.read(buf) > 0) {
                // solo se calcula la suma
            }
        }
        return hex(md.digest());
    }

    private static void borrarDescarga(Context c) {
        new File(c.getCacheDir(), DESCARGA).delete();
        new File(c.getCacheDir(), DESCARGA + ".parte").delete();
    }

    private static void copiar(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_APK_BYTES) throw new IOException("El archivo descargado es demasiado grande");
            out.write(buf, 0, n);
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("Solo se descargan versiones por https");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(30_000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "Umbral");
        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            conn.disconnect();
            throw new IOException("El servidor respondió " + code);
        }
        return conn;
    }

    private static String download(String url) throws IOException {
        HttpURLConnection conn = open(url);
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 64 * 1024) throw new IOException("version.json demasiado grande");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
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

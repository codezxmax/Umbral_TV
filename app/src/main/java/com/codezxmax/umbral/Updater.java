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
 * más nueva, la descarga, comprueba su suma SHA-256 y se la entrega al instalador de Android.
 * Android además exige que venga firmada con la misma llave que la versión instalada.
 */
final class Updater {

    interface Failure {
        void failed(String message);
    }

    // El servicio revisa cada 2 minutos; el margen evita que una revisión se salte por segundos.
    private static final long CHECK_EVERY_MS = 100 * 1000L;
    private static final long MAX_APK_BYTES = 100L * 1024 * 1024;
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

    /** ¿Todavía no se abrió sola la instalación de esta versión? (si se cancela, no insiste) */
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

    /** Descarga la versión nueva y abre el instalador. false si ya hay una descarga en curso. */
    static boolean install(Context c, Failure onFailure) {
        if (busy) return false;
        busy = true;
        final Context app = c.getApplicationContext();
        IO.execute(() -> {
            try {
                installNow(app);
            } catch (Exception e) {
                busy = false;
                onFailure.failed(e.getMessage() != null ? e.getMessage() : "No se pudo actualizar");
            }
        });
        return true;
    }

    private static void installNow(Context c) throws Exception {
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
                byte[] buf = new byte[64 * 1024];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_APK_BYTES) throw new IOException("El archivo descargado es demasiado grande");
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            } finally {
                conn.disconnect();
            }
            if (!expected.equals(hex(md.digest()))) {
                throw new IOException("La descarga no coincide con la versión publicada");
            }
            Intent callback = new Intent(c, UpdateReceiver.class);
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

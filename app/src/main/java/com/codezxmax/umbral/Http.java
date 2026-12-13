package com.codezxmax.umbral;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Descargas por HTTPS para el clima y las fotos del modo AFK. */
final class Http {

    private Http() {
    }

    /** Wikimedia pide que cada programa se identifique con su nombre y una forma de contacto. */
    static String agente(Context c) {
        return "UmbralTV/" + Updater.currentName(c) + " (https://github.com/codezxmax/Umbral_TV)";
    }

    static byte[] get(Context c, String url, int maximo) throws IOException {
        HttpURLConnection con = abrir(c, url);
        try (InputStream in = con.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) {
                o.write(b, 0, n);
                if (o.size() > maximo) throw new IOException("respuesta demasiado grande");
            }
            return o.toByteArray();
        } finally {
            con.disconnect();
        }
    }

    /** Descarga a un archivo temporal y lo renombra al final, para no dejar archivos a medias. */
    static void bajar(Context c, String url, File destino, long maximo) throws IOException {
        HttpURLConnection con = abrir(c, url);
        File tmp = new File(destino.getPath() + ".tmp");
        try (InputStream in = con.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
            byte[] b = new byte[16384];
            long total = 0;
            for (int n; (n = in.read(b)) > 0; ) {
                total += n;
                if (total > maximo) throw new IOException("archivo demasiado grande");
                o.write(b, 0, n);
            }
            o.getFD().sync();
        } catch (IOException e) {
            if (tmp.exists() && !tmp.delete()) tmp.deleteOnExit();
            throw e;
        } finally {
            con.disconnect();
        }
        if (!tmp.renameTo(destino)) {
            if (!tmp.delete()) tmp.deleteOnExit();
            throw new IOException("no se pudo guardar " + destino.getName());
        }
    }

    private static HttpURLConnection abrir(Context c, String url) throws IOException {
        URL u = new URL(url);
        if (!"https".equals(u.getProtocol())) throw new IOException("solo https");
        HttpURLConnection con = (HttpURLConnection) u.openConnection();
        con.setConnectTimeout(10000);
        con.setReadTimeout(20000);
        con.setRequestProperty("User-Agent", agente(c));
        int codigo = con.getResponseCode();
        if (codigo != HttpURLConnection.HTTP_OK) {
            con.disconnect();
            throw new IOException("HTTP " + codigo);
        }
        return con;
    }
}

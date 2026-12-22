package com.codezxmax.umbral;

import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

/**
 * Entrega la interfaz (assets/web) a los WebView del menú y del protector de pantalla,
 * y los archivos del control para el celular (assets/control) al servidor remoto.
 */
final class Recursos {

    static final String HOST = "appassets.androidplatform.net";

    private Recursos() {
    }

    /** Respuesta para una dirección https://appassets.androidplatform.net/... del WebView. */
    static WebResourceResponse servir(Context c, Uri uri) {
        if (!HOST.equals(uri.getHost())) return estado(403, "Forbidden");
        String ruta = uri.getPath();
        if (ruta == null || ruta.isEmpty() || "/".equals(ruta)) ruta = "/index.html";
        if (ruta.contains("..")) return estado(404, "Not Found");
        if (ruta.startsWith("/banner/")) return png(Apps.image(c, ruta.substring(8), true));
        if (ruta.startsWith("/icon/")) return png(Apps.image(c, ruta.substring(6), false));
        if (ruta.equals("/continuar.jpg")) {
            File f = Continuar.archivoArte(c);
            try {
                return new WebResourceResponse("image/jpeg", null, new FileInputStream(f));
            } catch (IOException e) {
                return estado(404, "Not Found");
            }
        }
        if (ruta.startsWith("/fondo/")) {
            File f = Fondos.archivo(c, ruta.substring(7));
            if (f == null) return estado(404, "Not Found");
            try {
                return new WebResourceResponse("image/jpeg", null, new FileInputStream(f));
            } catch (IOException e) {
                return estado(404, "Not Found");
            }
        }
        String asset = "web" + ruta;
        try {
            return new WebResourceResponse(tipo(asset), "utf-8", c.getAssets().open(asset));
        } catch (IOException e) {
            return estado(404, "Not Found");
        }
    }

    /** Archivos de la página del control remoto. Comparte la marca y las fuentes con la interfaz de la tele. */
    static byte[] archivoControl(Context c, String ruta) {
        if (ruta.contains("..")) return null;
        String asset;
        if (ruta.startsWith("fuentes/") || ruta.equals("img/marca.svg")) asset = "web/" + ruta;
        else asset = "control/" + ruta;
        try (InputStream in = c.getAssets().open(asset)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            if (!ruta.equals("index.html")) return o.toByteArray();
            // La página lleva la versión de la tele: el celular la guarda y sabe cuándo renovarla.
            return new String(o.toByteArray(), StandardCharsets.UTF_8).replace("{v}", Updater.currentName(c))
                    .getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static WebResourceResponse png(byte[] datos) {
        if (datos == null) return estado(404, "Not Found");
        return new WebResourceResponse("image/png", null, new ByteArrayInputStream(datos));
    }

    private static WebResourceResponse estado(int codigo, String razon) {
        return new WebResourceResponse("text/plain", "utf-8", codigo, razon,
                new HashMap<>(), new ByteArrayInputStream(new byte[0]));
    }

    private static String tipo(String nombre) {
        if (nombre.endsWith(".html")) return "text/html";
        if (nombre.endsWith(".css")) return "text/css";
        if (nombre.endsWith(".js")) return "application/javascript";
        if (nombre.endsWith(".svg")) return "image/svg+xml";
        if (nombre.endsWith(".png")) return "image/png";
        if (nombre.endsWith(".jpg")) return "image/jpeg";
        if (nombre.endsWith(".woff2")) return "font/woff2";
        if (nombre.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }
}

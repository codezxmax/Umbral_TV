package com.codezxmax.umbral;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.service.dreams.DreamService;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Protector de pantalla de Android con el modo AFK de Umbral TV: fotos, clima y frases.
 * Android lo muestra cuando la tele queda sin uso (no durante un video) y lo cierra al tocar el control.
 * Se elige en Configuración > Preferencias del dispositivo > Protector de pantalla (instalar.bat ya lo deja elegido).
 */
public class ProtectorPantalla extends DreamService {

    private WebView web;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Puente(), "Umbral");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;   // no se navega a ningún lado
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return Recursos.servir(ProtectorPantalla.this, request.getUrl());
            }
        });
        setContentView(web);
        web.loadUrl("https://" + Recursos.HOST + "/index.html?afk");
        Clima.actualizar(this, false, null);
    }

    @Override
    public void onDetachedFromWindow() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDetachedFromWindow();
    }

    /** Lo único que necesita el modo AFK: nombre y versión, clima y fotos. */
    public final class Puente {
        @JavascriptInterface
        public String state() {
            JSONObject o = new JSONObject();
            try {
                o.put("name", Store.name(ProtectorPantalla.this));
                o.put("version", Updater.currentName(ProtectorPantalla.this));
                o.put("locked", true);
            } catch (JSONException ignorado) {
                // no pasa
            }
            return o.toString();
        }

        @JavascriptInterface
        public String clima() {
            return Clima.json(ProtectorPantalla.this);
        }

        @JavascriptInterface
        public String fondos() {
            return Fondos.json(ProtectorPantalla.this);
        }
    }
}

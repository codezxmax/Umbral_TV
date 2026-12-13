package com.codezxmax.umbral;

import android.content.ComponentName;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mira qué se está reproduciendo (título, imagen y app) en las sesiones de medios de Android, para la
 * tarjeta "Continuar viendo". Android solo entrega las sesiones a un servicio de notificaciones
 * habilitado; instalar.bat lo habilita. No lee ni guarda las notificaciones.
 */
public final class Reproduccion extends NotificationListenerService {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<MediaController, MediaController.Callback> vigiladas = new HashMap<>();
    private MediaSessionManager sesiones;
    private final MediaSessionManager.OnActiveSessionsChangedListener cambio = this::revisar;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        try {
            sesiones = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            ComponentName yo = new ComponentName(this, Reproduccion.class);
            sesiones.addOnActiveSessionsChangedListener(cambio, yo, handler);
            revisar(sesiones.getActiveSessions(yo));
        } catch (RuntimeException e) {
            // sin permiso: la tarjeta muestra la última app abierta
        }
    }

    @Override
    public void onListenerDisconnected() {
        try {
            if (sesiones != null) sesiones.removeOnActiveSessionsChangedListener(cambio);
            for (Map.Entry<MediaController, MediaController.Callback> e : vigiladas.entrySet()) {
                e.getKey().unregisterCallback(e.getValue());
            }
        } catch (RuntimeException ignorado) {
            // ya no importa
        }
        vigiladas.clear();
        Continuar.sesion = null;
        super.onListenerDisconnected();
    }

    private void revisar(List<MediaController> lista) {
        if (lista == null) return;
        for (MediaController c : lista) {
            if (getPackageName().equals(c.getPackageName())) continue;
            boolean nueva = true;
            for (MediaController v : vigiladas.keySet()) {
                if (v.getSessionToken().equals(c.getSessionToken())) {
                    nueva = false;
                    break;
                }
            }
            if (nueva) {
                MediaController.Callback cb = new MediaController.Callback() {
                    @Override
                    public void onMetadataChanged(MediaMetadata m) {
                        anotar(c, m, c.getPlaybackState());
                    }

                    @Override
                    public void onPlaybackStateChanged(PlaybackState s) {
                        anotar(c, c.getMetadata(), s);
                    }

                    @Override
                    public void onSessionDestroyed() {
                        vigiladas.remove(c);
                        if (Continuar.sesion == c) Continuar.sesion = null;
                    }
                };
                try {
                    c.registerCallback(cb, handler);
                    vigiladas.put(c, cb);
                } catch (RuntimeException ignorado) {
                    continue;
                }
            }
            anotar(c, c.getMetadata(), c.getPlaybackState());
        }
    }

    /** Guarda lo que suena o se ve, si tiene título y se está reproduciendo (o quedó en pausa). */
    private void anotar(MediaController c, MediaMetadata m, PlaybackState s) {
        try {
            if (m == null || s == null) return;
            int e = s.getState();
            if (e != PlaybackState.STATE_PLAYING && e != PlaybackState.STATE_PAUSED && e != PlaybackState.STATE_BUFFERING) return;
            String titulo = texto(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
            if (titulo.isEmpty()) return;
            String sub = texto(m, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ARTIST,
                    MediaMetadata.METADATA_KEY_ALBUM);
            if (sub.equals(titulo)) sub = "";
            Bitmap arte = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (arte == null) arte = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (arte == null) arte = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            Continuar.sesion = c;
            Continuar.guardar(this, c.getPackageName(), titulo, sub, arte);
        } catch (RuntimeException ignorado) {
            // una app con datos raros no debe tumbar el servicio
        }
    }

    private static String texto(MediaMetadata m, String... claves) {
        for (String k : claves) {
            CharSequence t = m.getText(k);
            if (t != null && t.toString().trim().length() > 0) return t.toString().trim();
        }
        return "";
    }
}

package com.codezxmax.umbral;

import android.accessibilityservice.AccessibilityService;
import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Control desde el celular. Corre dentro del servicio de Umbral TV, así funciona aunque se esté
 * viendo otra app. Cada botón del celular se resuelve así:
 *  1. con el control de Google vinculado (ControlTV), la tecla llega a cualquier app;
 *  2. con el control por depuración activado (ControlAdb), también, con "input keyevent";
 *  3. si no, lo que Android permite sin nada de eso: atrás, inicio, reproducción, volumen, abrir apps y
 *     enlaces, y las flechas dentro de Umbral TV (y en cualquier app desde Android 13).
 */
final class Acciones implements ServidorRemoto.Manejador, ControlTV.Oyente {

    static final int PUERTO = 8642;

    private static volatile Acciones activa;

    static Acciones activa() {
        return activa;
    }

    private static final Map<String, Integer> TECLAS = new HashMap<>();

    static {
        TECLAS.put("arriba", KeyEvent.KEYCODE_DPAD_UP);
        TECLAS.put("abajo", KeyEvent.KEYCODE_DPAD_DOWN);
        TECLAS.put("izquierda", KeyEvent.KEYCODE_DPAD_LEFT);
        TECLAS.put("derecha", KeyEvent.KEYCODE_DPAD_RIGHT);
        TECLAS.put("ok", KeyEvent.KEYCODE_DPAD_CENTER);
        TECLAS.put("atras", KeyEvent.KEYCODE_BACK);
        TECLAS.put("inicio", KeyEvent.KEYCODE_HOME);
        TECLAS.put("menu", KeyEvent.KEYCODE_MENU);
        TECLAS.put("play", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        TECLAS.put("anterior", KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        TECLAS.put("siguiente", KeyEvent.KEYCODE_MEDIA_NEXT);
        TECLAS.put("retroceder", KeyEvent.KEYCODE_MEDIA_REWIND);
        TECLAS.put("adelantar", KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
        TECLAS.put("detener", KeyEvent.KEYCODE_MEDIA_STOP);
        TECLAS.put("vol+", KeyEvent.KEYCODE_VOLUME_UP);
        TECLAS.put("vol-", KeyEvent.KEYCODE_VOLUME_DOWN);
        TECLAS.put("silencio", KeyEvent.KEYCODE_VOLUME_MUTE);
        TECLAS.put("power", KeyEvent.KEYCODE_POWER);
        TECLAS.put("buscar", KeyEvent.KEYCODE_SEARCH);
        TECLAS.put("borrar", KeyEvent.KEYCODE_DEL);
        TECLAS.put("enter", KeyEvent.KEYCODE_ENTER);
        TECLAS.put("ajustes", KeyEvent.KEYCODE_SETTINGS);
        TECLAS.put("entrada", KeyEvent.KEYCODE_TV_INPUT);
        TECLAS.put("guia", KeyEvent.KEYCODE_GUIDE);
        TECLAS.put("info", KeyEvent.KEYCODE_INFO);
        TECLAS.put("canal+", KeyEvent.KEYCODE_CHANNEL_UP);
        TECLAS.put("canal-", KeyEvent.KEYCODE_CHANNEL_DOWN);
        TECLAS.put("subtitulos", KeyEvent.KEYCODE_CAPTIONS);
        for (int i = 0; i <= 9; i++) TECLAS.put(String.valueOf(i), KeyEvent.KEYCODE_0 + i);
    }

    private static final String SIN_CONTROL_APPS =
            "Para manejar las apps de la tele, activa el control de apps en Ajustes del celular.";

    private final UmbralService servicio;
    private final Context app;
    private final File carpeta;
    private ServidorRemoto servidor;
    private ControlTV control;
    private ControlAdb adb;
    private volatile String enPantalla = "";
    private volatile long ultimaActividad;
    private volatile boolean avisarConexion;   // anunciar "Listo" solo cuando la persona lo activó
    private final java.util.concurrent.atomic.AtomicBoolean asistenteLibre = new java.util.concurrent.atomic.AtomicBoolean(true);
    private NombreLocal nombreLocal;
    private WifiManager.MulticastLock candado;
    private ConnectivityManager.NetworkCallback vigiaRed;
    private final Handler principal = new Handler(Looper.getMainLooper());
    private final Runnable redNueva = () -> {
        NombreLocal n = nombreLocal;
        if (n != null) n.reiniciar();
    };

    Acciones(UmbralService servicio) {
        this.servicio = servicio;
        this.app = servicio.getApplicationContext();
        this.carpeta = new File(app.getFilesDir(), "control-tv");
    }

    void iniciar() {
        ServidorRemoto srv = new ServidorRemoto(ruta -> Recursos.archivoControl(app, ruta), this, () -> Store.tokenRemoto(app));
        servidor = srv;
        // Se abre fuera del hilo principal: si algo falla, la tele sigue funcionando sin el control del celular.
        Thread t = new Thread(() -> {
            try {
                srv.iniciar(PUERTO);
            } catch (IOException | RuntimeException e) {
                // sin control desde el celular
            }
        }, "umbral-remoto-inicio");
        t.setDaemon(true);
        t.start();
        control = new ControlTV(carpeta, "Umbral TV", this::hosts, this);
        control.iniciar();
        adb = new ControlAdb(this::hosts, () -> Certificado.cargarOCrear(carpeta, "Umbral TV"),
                () -> app.getApplicationInfo().sourceDir, "umbral-tv@tele", this::adbCambio);
        adb.iniciar(Store.adbActivo(app));
        iniciarNombre();
        activa = this;
    }

    void detener() {
        if (activa == this) activa = null;
        try {
            if (servidor != null) servidor.detener();
            if (control != null) control.detener();
            if (adb != null) adb.detener();
        } catch (RuntimeException e) {
            // se está cerrando igual
        }
        detenerNombre();
    }

    /* ---------- nombre fijo en la red ---------- */

    /**
     * La tele contesta "umbral-xxxx.local" con la IP que tenga en ese momento: si cambia de Wi-Fi o de IP, el
     * celular la sigue encontrando por ese nombre. Si algo falla, el control sigue funcionando con la IP.
     */
    private void iniciarNombre() {
        try {
            NombreLocal n = new NombreLocal(Store.nombreRed(app) + ".local", NombreLocal.PUERTO_MDNS, () -> Red.ipLocal(app));
            nombreLocal = n;
            WifiManager wifi = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                // Sin esto el Wi-Fi de algunas teles bota las preguntas que llegan a todo el grupo.
                WifiManager.MulticastLock l = wifi.createMulticastLock("umbral-nombre");
                l.setReferenceCounted(false);
                l.acquire();
                candado = l;
            }
            n.iniciar();
        } catch (RuntimeException e) {
            // sin nombre fijo
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network red) {
                    redCambio();
                }

                @Override
                public void onLinkPropertiesChanged(Network red, LinkProperties propiedades) {
                    redCambio();
                }
            };
            cm.registerDefaultNetworkCallback(cb);
            vigiaRed = cb;
        } catch (RuntimeException e) {
            // se reanuncia igual en la próxima pregunta
        }
    }

    /** Otra red u otra IP: se espera a que se asiente y se avisa la dirección nueva. */
    private void redCambio() {
        principal.removeCallbacks(redNueva);
        principal.postDelayed(redNueva, 1500);
    }

    private void detenerNombre() {
        principal.removeCallbacks(redNueva);
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && vigiaRed != null) cm.unregisterNetworkCallback(vigiaRed);
        } catch (RuntimeException e) {
            // ya no estaba
        }
        vigiaRed = null;
        if (nombreLocal != null) nombreLocal.detener();
        nombreLocal = null;
        try {
            if (candado != null && candado.isHeld()) candado.release();
        } catch (RuntimeException e) {
            // ya estaba suelto
        }
        candado = null;
    }

    /** "umbral-7f3a.local", o null si no hay nombre fijo. */
    private String nombreFijo() {
        NombreLocal n = nombreLocal;
        return n == null || !n.escuchando() ? null : n.nombre();
    }

    private List<String> hosts() {
        List<String> l = new ArrayList<>();
        l.add("127.0.0.1");
        String ip = Red.ipLocal(app);
        if (ip != null) l.add(ip);
        return l;
    }

    /* ---------- lo que muestra la tele en "Control remoto" ---------- */

    String infoParaTele() {
        JSONObject o = new JSONObject();
        try {
            List<String> ips = Red.ips(app);
            String ip = Red.ipLocal(app);
            if (servidor == null || servidor.puerto() < 0) {
                o.put("error", "El control desde el celular todavía se está abriendo. Prueba en unos segundos.");
            } else if (ip == null) {
                o.put("error", "La tele no está conectada a una red. Conéctala al wifi de la casa.");
            } else {
                int puerto = servidor.puerto();
                o.put("url", "http://" + ip + ":" + puerto + "/#t=" + Store.tokenRemoto(app));
                String fijo = nombreFijo();
                if (fijo != null) o.put("fija", "http://" + fijo + ":" + puerto);
                JSONArray otras = new JSONArray();
                for (String otra : ips) if (!otra.equals(ip)) otras.put("http://" + otra + ":" + puerto);
                o.put("otras", otras);
                o.put("conectados", servidor.conectados());
                o.put("avanzado", avanzado());
                o.put("avanzadoDetalle", control.detalle());
                o.put("adb", estadoAdb());
                o.put("adbDetalle", adb.detalle());
            }
        } catch (JSONException | RuntimeException ignorado) {
            // lo que alcanzó a armarse
        }
        return o.toString();
    }

    void nuevoToken() {
        Store.nuevoTokenRemoto(app);
        if (servidor != null) servidor.cerrarTodas();
    }

    /** El servicio avisa qué app quedó en pantalla. */
    void enPantalla(String paquete) {
        if (paquete == null || paquete.equals(enPantalla)) return;
        enPantalla = paquete;
        difundir(estado());
    }

    /* ---------- servidor ---------- */

    @Override
    public void abierta(ServidorRemoto.Sesion s) {
        s.enviar(estado());
        s.enviar(ajustes());
        s.enviar(apps());
        s.enviar(perfiles());
        s.enviar(textos());
        difundir(estado());
    }

    @Override
    public void cerrada(ServidorRemoto.Sesion s) {
        difundir(estado());
    }

    @Override
    public byte[] icono(String paquete) {
        try {
            return Apps.image(app, paquete, false);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public void mensaje(ServidorRemoto.Sesion s, String texto) {
        JSONObject m;
        try {
            m = new JSONObject(texto);
        } catch (JSONException e) {
            return;
        }
        String t = m.optString("t");
        // Avisa a la interfaz que hay actividad (para el modo AFK), sin llenarla de llamadas en cada tecla.
        long ahora = SystemClock.uptimeMillis();
        if (!t.equals("ping") && ahora - ultimaActividad > 3000) {
            ultimaActividad = ahora;
            MainActivity.ejecutar("umbral.actividad()");
        }
        switch (t) {
            case "ping":
                s.enviar("{\"t\":\"pong\"}");
                break;
            case "tecla":
                tecla(s, m.optString("k"));
                break;
            case "texto":
                escribir(s, m.optString("v"));
                break;
            case "borrar":
                borrar(s, m.optInt("n", 1));
                break;
            case "listo":
                if (MainActivity.visible && MainActivity.tecladoPanel) {
                    // Contraseña del Wi-Fi: Enter conecta y no queda en el historial del teclado.
                    MainActivity.ejecutar("umbral.textoListo()");
                    break;
                }
                Perfiles.recordar(app, m.optString("v"));
                tecla(s, "enter");
                s.enviar(textos());
                break;
            case "app":
                abrirApp(s, m.optString("pkg"));
                break;
            case "enlace":
                abrirEnlace(s, m.optString("url"));
                break;
            case "vincular":
                vincular(s);
                break;
            case "codigo":
                codigo(s, m.optString("v"));
                break;
            case "adb-activar":
                avisarConexion = true;
                Store.setAdbActivo(app, true);
                adb.activar();
                aviso(s, "Mira la tele: si pregunta «¿Permitir la depuración?», marca «Permitir siempre» y acepta con el control de la tele.");
                difundir(estado());
                break;
            case "animaciones":
                animaciones(s, m.optString("v"));
                break;
            case "adb-desactivar":
                Store.setAdbActivo(app, false);
                adb.desactivar();
                difundir(estado());
                break;
            case "perfil-guardar":
                aviso(s, siError(Perfiles.guardar(app, m.optString("nombre"), m.optString("app"), m.optString("pin")),
                        "Perfil guardado. El código queda solo en la tele."));
                difundir(perfiles());
                break;
            case "perfil-borrar":
                Perfiles.borrar(app, m.optString("id"));
                difundir(perfiles());
                break;
            case "perfil-usar":
                usarPerfil(s, m.optString("id"));
                break;
            case "texto-guardar":
                aviso(s, siError(Perfiles.guardarTexto(app, m.optString("v")), "Texto guardado."));
                difundir(textos());
                break;
            case "texto-borrar":
                Perfiles.borrarTexto(app, m.optString("id"));
                difundir(textos());
                break;
            case "historial-borrar":
                Perfiles.olvidarHistorial(app);
                difundir(textos());
                break;
            case "ciudad-buscar":
                buscarCiudad(s, m.optString("q"));
                break;
            case "ciudad":
                Clima.elegir(app, m.optString("nombre"), m.optDouble("lat"), m.optDouble("lon"), () -> {
                    MainActivity.ejecutar("umbral.climaCambio()");
                    difundir(ajustes());
                });
                difundir(ajustes());
                break;
            case "afk":
                Store.setAfkMinutos(app, m.optInt("min", 5));
                MainActivity.ejecutar("umbral.sync()");
                difundir(ajustes());
                break;
            case "afk-ahora":
                servicio.mostrarAfk();
                break;
            case "bloquear":
                Store.lock(app);
                servicio.mostrarBloqueo();
                difundir(estado());
                break;
            case "umbral":
                servicio.irAlInicio();
                break;
            case "configuracion":
                servicio.abrirAjustes(m.optString("pantalla", ""));
                break;
            case "asistente":
                asistente(s, m.optString("q", ""), m.optString("id", ""));
                break;
            default:
                break;
        }
    }

    /* ---------- teclas ---------- */

    private boolean manejaApps() {
        return control.conectado() || adb.conectado();
    }

    private void tecla(ServidorRemoto.Sesion s, String k) {
        Integer codigo = TECLAS.get(k);
        if (codigo == null) return;
        if (control.conectado() && control.tecla(codigo)) return;

        AudioManager audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        switch (k) {
            case "atras":
                servicio.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                return;
            case "inicio":
                servicio.irAlInicio();
                return;
            case "play":
            case "anterior":
            case "siguiente":
            case "retroceder":
            case "adelantar":
            case "detener":
                long t = SystemClock.uptimeMillis();
                audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, codigo, 0));
                audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, codigo, 0));
                return;
            case "vol+":
            case "vol-":
            case "silencio":
                int dir = k.equals("vol+") ? AudioManager.ADJUST_RAISE
                        : k.equals("vol-") ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_TOGGLE_MUTE;
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
                return;
            case "power":
                if (adb.tecla(codigo)) return;
                if (Build.VERSION.SDK_INT >= 28 && servicio.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) return;
                aviso(s, SIN_CONTROL_APPS);
                return;
            case "buscar":
                if (adb.tecla(codigo)) return;
                if (Store.isLocked(app)) return;
                if (iniciar(new Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH))) return;
                break;
            default:
                break;
        }
        // Dentro de Umbral TV la tecla va directo a la interfaz (lo más rápido).
        if (MainActivity.tecla(codigo)) return;
        if (adb.tecla(codigo)) return;
        if (Build.VERSION.SDK_INT >= 33) {
            int accion = -1;
            if (codigo == KeyEvent.KEYCODE_DPAD_UP) accion = AccessibilityService.GLOBAL_ACTION_DPAD_UP;
            else if (codigo == KeyEvent.KEYCODE_DPAD_DOWN) accion = AccessibilityService.GLOBAL_ACTION_DPAD_DOWN;
            else if (codigo == KeyEvent.KEYCODE_DPAD_LEFT) accion = AccessibilityService.GLOBAL_ACTION_DPAD_LEFT;
            else if (codigo == KeyEvent.KEYCODE_DPAD_RIGHT) accion = AccessibilityService.GLOBAL_ACTION_DPAD_RIGHT;
            else if (codigo == KeyEvent.KEYCODE_DPAD_CENTER) accion = AccessibilityService.GLOBAL_ACTION_DPAD_CENTER;
            if (accion != -1 && servicio.performGlobalAction(accion)) return;
        }
        aviso(s, SIN_CONTROL_APPS);
    }

    private void escribir(ServidorRemoto.Sesion s, String v) {
        if (v == null || v.isEmpty()) return;
        if (MainActivity.visible && MainActivity.tecladoPanel) {
            // La contraseña del Wi-Fi en la configuración de Umbral: va directo a su teclado.
            MainActivity.ejecutar("umbral.texto(" + JSONObject.quote(v) + ")");
            return;
        }
        if (control.conectado()) {
            if (!control.texto(v)) aviso(s, "La tele no recibió el texto. Revisa que haya un campo para escribir.");
            return;
        }
        if (adb.texto(v)) return;
        aviso(s, "Para escribir en la tele, activa el control de apps en Ajustes del celular.");
    }

    private void borrar(ServidorRemoto.Sesion s, int n) {
        int veces = Math.max(1, Math.min(300, n));
        if (MainActivity.visible && MainActivity.tecladoPanel) {
            MainActivity.ejecutar("umbral.borrar(" + veces + ")");
            return;
        }
        if (control.conectado()) {
            for (int i = 0; i < veces; i++) control.tecla(KeyEvent.KEYCODE_DEL);
            return;
        }
        if (adb.tecla(KeyEvent.KEYCODE_DEL)) {
            for (int i = 1; i < veces; i++) adb.tecla(KeyEvent.KEYCODE_DEL);
            return;
        }
        aviso(s, "Para borrar en la tele, activa el control de apps en Ajustes del celular.");
    }

    private void usarPerfil(ServidorRemoto.Sesion s, String id) {
        if (Store.isLocked(app)) {
            aviso(s, "La tele está bloqueada: escribe primero el PIN de Umbral TV.");
            return;
        }
        if (!manejaApps() && !adb.activo()) {
            aviso(s, "Para escribir el código del perfil, activa el control de apps en Ajustes del celular.");
            return;
        }
        String pin = Perfiles.pin(app, id);
        if (pin == null) {
            aviso(s, "No se pudo leer el código de ese perfil. Bórralo y guárdalo de nuevo.");
            return;
        }
        boolean ok = true;
        for (int i = 0; i < pin.length(); i++) {
            int codigo = KeyEvent.KEYCODE_0 + (pin.charAt(i) - '0');
            if (control.conectado()) {
                ok &= control.tecla(codigo);
                SystemClock.sleep(160);
            } else {
                ok &= adb.tecla(codigo);
            }
        }
        aviso(s, ok ? "Código escrito en la tele." : "No se pudo escribir el código. Revisa el control de apps en Ajustes.");
    }

    /* ---------- apps y enlaces ---------- */

    private void abrirApp(ServidorRemoto.Sesion s, String paquete) {
        if (Store.isLocked(app)) {
            aviso(s, "La tele está bloqueada: escribe primero el PIN de Umbral TV.");
            return;
        }
        PackageManager pm = app.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(paquete);
        if (i == null) i = pm.getLaunchIntentForPackage(paquete);
        if (i == null) {
            aviso(s, "Esa app no está instalada en la tele.");
            return;
        }
        if (!iniciar(i)) aviso(s, "No se pudo abrir la app.");
    }

    private void abrirEnlace(ServidorRemoto.Sesion s, String url) {
        if (Store.isLocked(app)) {
            aviso(s, "La tele está bloqueada: escribe primero el PIN de Umbral TV.");
            return;
        }
        String u = url == null ? "" : url.trim();
        if (!u.matches("(?i)https?://\\S+")) {
            aviso(s, "Pega un enlace que empiece con http:// o https://");
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
        String l = u.toLowerCase(Locale.ROOT);
        if (l.contains("youtube.com/") || l.contains("youtu.be/")) {
            Intent yt = new Intent(i).setPackage("com.google.android.youtube.tv");
            if (iniciar(yt)) {
                aviso(s, "Abriendo en YouTube…");
                return;
            }
        }
        if (iniciar(i)) {
            aviso(s, "Abriendo en la tele…");
        } else if (control.conectado() && control.abrirEnlace(u)) {
            aviso(s, "Abriendo en la tele…");
        } else {
            aviso(s, "Ninguna app de la tele puede abrir ese enlace.");
        }
    }

    /**
     * Asistente de Google de la tele. Con texto (escrito o dicho en el celular) se lo pregunta, como hace
     * Android TV con "am start -a android.search.action.GLOBAL_SEARCH --es query"; sin texto lo abre
     * escuchando, como el botón del micrófono del control. Después mira qué quedó en pantalla y le cuenta
     * al celular si resultó, con un diagnóstico si no.
     */
    private void asistente(ServidorRemoto.Sesion s, String q, String id) {
        if (Store.isLocked(app)) {
            respuestaAsistente(s, id, false, "La tele está bloqueada: escribe el PIN para usar el Asistente.", "");
            return;
        }
        if (!asistenteLibre.compareAndSet(true, false)) {
            respuestaAsistente(s, id, false, "Espera un poco: la tele todavía está abriendo el Asistente.", "");
            return;
        }
        String texto = q == null ? "" : q.replaceAll("\\s+", " ").trim();
        final String pregunta = texto.length() > 300 ? texto.substring(0, 300) : texto;
        Thread t = new Thread(() -> {
            try {
                probarAsistente(s, id, pregunta);
            } catch (RuntimeException e) {
                respuestaAsistente(s, id, false, "No se pudo abrir el Asistente: " + e.getMessage(), "");
            } finally {
                asistenteLibre.set(true);
            }
        }, "umbral-asistente");
        t.setDaemon(true);
        t.start();
    }

    private void probarAsistente(ServidorRemoto.Sesion s, String id, String q) {
        boolean conTexto = !q.isEmpty();
        StringBuilder intentos = new StringBuilder();
        String antes = servicio.ventanaActual();
        servicio.permitirAsistente();
        MainActivity.ejecutar("umbral.actividad()");   // si Umbral está en modo AFK, que despierte

        // 1. Directo desde Umbral TV
        Intent directo = conTexto
                ? new Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).putExtra(SearchManager.QUERY, q)
                : new Intent(Intent.ACTION_ASSIST);
        String quien = resolver(directo);
        String esperado = quien.contains("/") ? quien.substring(0, quien.indexOf('/')) : "";
        intentos.append(conTexto ? "GLOBAL_SEARCH" : "ASSIST").append(" → ").append(quien);
        if (iniciar(directo)) {
            String quedo = esperarAsistente(antes, esperado);
            intentos.append(" → ").append(quedo).append('\n');
            if (resulto(quedo)) {
                respuestaAsistente(s, id, true, conTexto ? "La tele le preguntó al Asistente: «" + q + "»"
                        : "El Asistente quedó escuchando en la tele: háblale al control de la tele.", "");
                return;
            }
        } else {
            intentos.append(" → no se pudo abrir\n");
        }

        // 2. Como lo hace adb (si el control por depuración está activo): Android lo deja sí o sí
        if (adb != null && adb.puedeInstalar()) {
            servicio.permitirAsistente();
            antes = servicio.ventanaActual();
            String cmd = conTexto
                    ? "am start -a android.search.action.GLOBAL_SEARCH --es query " + ControlAdb.comillas(q)
                    : "input keyevent " + KeyEvent.KEYCODE_SEARCH;
            try {
                String r = adb.comando(cmd, 6000).trim();
                intentos.append("adb: ").append(cmd.startsWith("am") ? "am start GLOBAL_SEARCH" : "tecla Buscar");
                if (!r.isEmpty()) intentos.append(" (").append(r.replaceAll("\\s+", " ")).append(')');
                String quedo = esperarAsistente(antes, esperado);
                intentos.append(" → ").append(quedo).append('\n');
                if (resulto(quedo)) {
                    respuestaAsistente(s, id, true, conTexto ? "La tele le preguntó al Asistente: «" + q + "»"
                            : "El Asistente quedó escuchando en la tele: háblale al control de la tele.", "");
                    return;
                }
            } catch (Exception e) {
                intentos.append("adb: ").append(e.getMessage()).append('\n');
            }
        } else {
            intentos.append("adb: control por depuración apagado\n");
        }

        respuestaAsistente(s, id, false,
                "La tele no mostró el Asistente. En «Ver detalles» está lo que pasó.",
                diagnosticoAsistente(intentos.toString()));
    }

    /**
     * Espera a que se vea el Asistente (otra ventana, o la de la app que lo atiende). Devuelve "paquete/clase"
     * de lo que quedó, o por qué no resultó.
     */
    private String esperarAsistente(String antes, String esperado) {
        long fin = SystemClock.uptimeMillis() + 3500;
        String propio = app.getPackageName() + "/";
        while (SystemClock.uptimeMillis() < fin) {
            String ahora = servicio.ventanaActual();
            boolean cambio = !ahora.equals(antes) || (!esperado.isEmpty() && ahora.startsWith(esperado + "/"));
            if (cambio && !ahora.isEmpty() && !ahora.startsWith(propio)) {
                SystemClock.sleep(1500);   // si Umbral lo tapa enseguida, no cuenta
                String despues = servicio.ventanaActual();
                return despues.startsWith(propio) ? "lo tapó Umbral (" + ahora + ")" : despues;
            }
            SystemClock.sleep(150);
        }
        return "no cambió (" + servicio.ventanaActual() + ")";
    }

    private boolean resulto(String quedo) {
        return !quedo.startsWith("no cambió") && !quedo.startsWith("lo tapó") && quedo.contains("/");
    }

    /** Qué app abre ese pedido en esta tele, o "nadie". */
    private String resolver(Intent i) {
        try {
            android.content.pm.ResolveInfo ri = app.getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri == null || ri.activityInfo == null) return "nadie";
            return ri.activityInfo.packageName + "/" + ri.activityInfo.name;
        } catch (RuntimeException e) {
            return "?";
        }
    }

    private String diagnosticoAsistente(String intentos) {
        StringBuilder d = new StringBuilder();
        d.append("Umbral TV ").append(Updater.currentName(app)).append(" · Android ").append(Build.VERSION.RELEASE)
                .append(" (").append(Build.VERSION.SDK_INT).append(") · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        try {
            SearchManager sm = (SearchManager) app.getSystemService(Context.SEARCH_SERVICE);
            android.content.ComponentName g = sm != null ? sm.getGlobalSearchActivity() : null;
            d.append("Búsqueda global: ").append(g != null ? g.flattenToShortString() : "ninguna").append('\n');
        } catch (RuntimeException e) {
            d.append("Búsqueda global: ?\n");
        }
        d.append("GLOBAL_SEARCH: ").append(resolver(new Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH))).append('\n');
        d.append("ASSIST: ").append(resolver(new Intent(Intent.ACTION_ASSIST))).append('\n');
        d.append("VOICE_COMMAND: ").append(resolver(new Intent(Intent.ACTION_VOICE_COMMAND))).append('\n');
        d.append("Asistente: ").append(ajusteSeguro("assistant")).append(" · voz: ").append(ajusteSeguro("voice_interaction_service")).append('\n');
        d.append("Inicios de Google: ").append(servicio.iniciosDeGoogle()).append('\n');
        d.append("Control por depuración: ").append(adb != null && adb.puedeInstalar() ? "activo" : "apagado").append('\n');
        d.append("Intentos:\n").append(intentos);
        d.append("Ventanas:\n");
        for (String v : servicio.ultimasVentanas()) d.append("  ").append(v).append('\n');
        return d.toString().trim();
    }

    private String ajusteSeguro(String nombre) {
        try {
            String v = android.provider.Settings.Secure.getString(app.getContentResolver(), nombre);
            return v == null || v.isEmpty() ? "—" : v;
        } catch (RuntimeException e) {
            return "?";
        }
    }

    private static void respuestaAsistente(ServidorRemoto.Sesion s, String id, boolean ok, String texto, String detalle) {
        try {
            s.enviar(new JSONObject().put("t", "asistente-resultado").put("id", id == null ? "" : id)
                    .put("ok", ok).put("v", texto).put("detalle", detalle).toString());
        } catch (JSONException ignorado) {
            // no pasa con estos valores
        }
    }

    private boolean iniciar(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            app.startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    /* ---------- vinculación con el control de Google ---------- */

    private void vincular(ServidorRemoto.Sesion s) {
        if (control.estado() == ControlTV.Estado.CONECTADO) {
            aviso(s, "El control de Google ya está vinculado.");
            return;
        }
        control.vincular();
        aviso(s, "Mira la tele: en unos segundos aparece un código de 6 caracteres.");
    }

    private void codigo(ServidorRemoto.Sesion s, String v) {
        String error = control.codigo(v);
        aviso(s, error != null ? error : "¡Listo! Quedó vinculado: en unos segundos el celular maneja todas las apps.");
        difundir(estado());
    }

    @Override
    public void estado(ControlTV.Estado e) {
        difundir(estado());
    }

    @Override
    public void app(String paquete) {
        // La tele avisa qué app tiene el teclado; para la pantalla ya está el servicio.
    }

    @Override
    public void vinculacion(boolean ok, String detalle) {
        if (!ok) difundir(avisoJson("No se pudo pedir el código: " + detalle));
        difundir(estado());
    }

    private void adbCambio(ControlAdb.Estado e) {
        if (e == ControlAdb.Estado.PERMISO) {
            difundir(avisoJson("La tele está preguntando «¿Permitir la depuración?»: marca «Permitir siempre» y acepta con el control de la tele."));
        } else if (e == ControlAdb.Estado.CONECTADO && avisarConexion) {
            avisarConexion = false;
            difundir(avisoJson(adb.rapido() ? "Listo: ya puedes manejar todas las apps desde el celular, en modo rápido."
                    : "Listo: ya puedes manejar todas las apps desde el celular."));
        } else if (e == ControlAdb.Estado.SIN_DEPURACION && adb != null && adb.activo()) {
            difundir(avisoJson("La tele no tiene la depuración por red encendida. Mira cómo activarla en Ajustes del celular."));
        }
        difundir(estado());
    }

    /* ---------- actualizaciones ---------- */

    /** ¿Se puede instalar una versión nueva por la depuración, sin preguntar nada? */
    boolean puedeInstalarPorDepuracion() {
        return adb != null && adb.puedeInstalar();
    }

    void instalarPorDepuracion(File apk, boolean abrirDespues) throws IOException, GeneralSecurityException {
        if (adb == null) throw new IOException("sin control por depuración");
        adb.instalar(apk, abrirDespues);
    }

    /** ¿Hay control por depuración conectado, para lo que una app no puede hacer sola? */
    boolean depuracionLista() {
        return adb != null && adb.puedeInstalar();
    }

    /** Comando en la shell de la tele (por una conexión aparte); devuelve lo que imprimió. */
    String comandoDepuracion(String cmd, long esperaMs) throws IOException, GeneralSecurityException {
        if (adb == null) throw new IOException("sin control por depuración");
        return adb.comando(cmd, esperaMs);
    }

    /** Escala de las animaciones de la tele ("0", "0.5" o "1"), por la depuración. */
    boolean cambiarAnimaciones(String escala) {
        return adb != null && adb.conectado() && adb.animaciones(escala);
    }

    /** Avisa a los celulares conectados: Umbral TV se reinicia para actualizarse y el control vuelve solo. */
    void avisarActualizacion(String version) {
        difundir(avisoJson("Umbral TV se está actualizando" + (version == null || version.isEmpty() ? "" : " a la " + version)
                + ". El control vuelve solo en unos segundos."));
    }

    /** Velocidad de toda la tele: la escala de sus animaciones (0, 0.5 o 1). */
    private void animaciones(ServidorRemoto.Sesion s, String escala) {
        if (!adb.conectado()) {
            aviso(s, "Para cambiar esto, activa primero el control de apps por depuración.");
            return;
        }
        if (!adb.animaciones(escala)) return;
        aviso(s, escala.equals("0") ? "Listo: la tele quedó sin animaciones."
                : escala.equals("0.5") ? "Listo: animaciones al doble de rápido." : "Listo: animaciones normales.");
    }

    private void buscarCiudad(ServidorRemoto.Sesion s, String q) {
        if (q == null || q.trim().length() < 2) return;
        try {
            s.enviar(new JSONObject().put("t", "ciudades").put("lista", Clima.buscar(app, q)).toString());
        } catch (IOException | JSONException | RuntimeException e) {
            aviso(s, "No se pudo buscar la ciudad. Revisa que la tele tenga internet.");
        }
    }

    /* ---------- mensajes para el celular ---------- */

    private String avanzado() {
        if (control == null) return "conectando";
        switch (control.estado()) {
            case CONECTADO:
                return "vinculado";
            case SIN_VINCULAR:
                return "sin-vincular";
            case ESPERANDO_CODIGO:
                return "esperando";
            case NO_DISPONIBLE:
                return "no-disponible";
            default:
                return "conectando";
        }
    }

    private String estadoAdb() {
        if (adb == null) return "apagado";
        switch (adb.estado()) {
            case CONECTANDO:
                return "conectando";
            case PERMISO:
                return "permiso";
            case CONECTADO:
                return "conectado";
            case SIN_DEPURACION:
                return "sin-depuracion";
            case ERROR:
                return "error";
            default:
                return "apagado";
        }
    }

    private String estado() {
        JSONObject o = new JSONObject();
        try {
            o.put("t", "estado");
            o.put("nombre", Store.name(app));
            o.put("bloqueado", Store.isLocked(app));
            o.put("avanzado", avanzado());
            o.put("avanzadoDetalle", control == null ? "" : control.detalle());
            o.put("adb", estadoAdb());
            o.put("adbDetalle", adb == null ? "" : adb.detalle());
            o.put("adbRapido", adb != null && adb.rapido());
            o.put("manejaApps", control != null && adb != null && manejaApps());
            o.put("app", enPantalla);
            o.put("appNombre", nombreApp(enPantalla));
            o.put("version", Updater.currentName(app));
            o.put("conectados", servidor == null ? 0 : servidor.conectados());
            String fijo = nombreFijo();
            if (fijo != null) o.put("local", fijo);
            String ip = Red.ipLocal(app);
            if (ip != null) o.put("ip", ip);
        } catch (JSONException | RuntimeException ignorado) {
            // lo que alcanzó a armarse
        }
        return o.toString();
    }

    private String ajustes() {
        JSONObject o = new JSONObject();
        try {
            o.put("t", "ajustes");
            o.put("afk", Store.afkMinutos(app));
            JSONObject c = Clima.ciudad(app);
            if (c != null) o.put("ciudad", c.optString("nombre")).put("ciudadAuto", c.optBoolean("auto"));
        } catch (JSONException | RuntimeException ignorado) {
            // lo que alcanzó a armarse
        }
        return o.toString();
    }

    private String apps() {
        try {
            return new JSONObject().put("t", "apps").put("lista", Apps.list(app)).toString();
        } catch (JSONException | RuntimeException e) {
            return "{\"t\":\"apps\",\"lista\":[]}";
        }
    }

    private String perfiles() {
        try {
            return new JSONObject().put("t", "perfiles").put("lista", Perfiles.lista(app)).toString();
        } catch (JSONException | RuntimeException e) {
            return "{\"t\":\"perfiles\",\"lista\":[]}";
        }
    }

    private String textos() {
        try {
            return new JSONObject().put("t", "textos").put("lista", Perfiles.textos(app))
                    .put("historial", Perfiles.historial(app)).toString();
        } catch (JSONException | RuntimeException e) {
            return "{\"t\":\"textos\",\"lista\":[],\"historial\":[]}";
        }
    }

    private String nombreApp(String paquete) {
        if (paquete == null || paquete.isEmpty()) return "";
        if (paquete.equals(app.getPackageName())) return "Umbral TV";
        try {
            PackageManager pm = app.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(paquete, 0)).toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return paquete;
        }
    }

    private static String siError(String error, String bien) {
        return error != null ? error : bien;
    }

    private static String avisoJson(String texto) {
        try {
            return new JSONObject().put("t", "aviso").put("v", texto).toString();
        } catch (JSONException e) {
            return "{\"t\":\"aviso\",\"v\":\"\"}";
        }
    }

    private static void aviso(ServidorRemoto.Sesion s, String texto) {
        s.enviar(avisoJson(texto));
    }

    private void difundir(String texto) {
        if (servidor != null) servidor.difundir(texto);
    }
}

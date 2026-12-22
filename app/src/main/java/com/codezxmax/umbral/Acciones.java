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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Control desde el celular. Corre dentro del servicio de Umbral TV, así funciona aunque se esté
 * viendo otra app. Cada botón del celular se resuelve por el camino más corto que haya:
 *  1. con Umbral TV en pantalla, directo a su interfaz; Inicio y Atrás, por el servicio de Umbral TV;
 *  2. con el control de Google vinculado (ControlTV), la tecla llega a cualquier app;
 *  3. con el control por depuración activado (ControlAdb), también;
 *  4. si no, lo que Android permite sin nada de eso: reproducción, volumen, abrir apps y enlaces, y las
 *     flechas en cualquier app desde Android 13.
 */
final class Acciones implements ServidorRemoto.Manejador, ControlTV.Oyente, Mantener.Salida {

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

    /** Las que entiende la interfaz de Umbral TV. */
    private static final java.util.Set<String> DE_UMBRAL = new java.util.HashSet<>(java.util.Arrays.asList(
            "arriba", "abajo", "izquierda", "derecha", "ok", "atras", "borrar", "enter",
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9"));

    /** Por dónde sale una tecla que se mantiene apretada, y cada cuánto hay que repetirla (0: Android la repite solo). */
    private static final class Camino implements Mantener.Via {
        final int cada;
        final boolean toque;

        Camino(int cada, boolean toque) {
            this.cada = cada;
            this.toque = toque;
        }

        @Override
        public int cadaMs() {
            return cada;
        }

        @Override
        public boolean tocaPrimero() {
            return toque;
        }
    }

    private static final Camino UMBRAL = new Camino(60, false);
    private static final Camino GOOGLE = new Camino(0, false);
    /** Mientras no se sepa si esta tele deja teclas apretadas: un toque normal y, si la mantienen, recién apretarla. */
    private static final Camino GOOGLE_A_PRUEBA = new Camino(0, true);
    /** Sin forma de dejarla apretada: un toque tras otro. */
    private static final Camino GOOGLE_TOQUES = new Camino(120, false);
    private static final Camino TOQUES = new Camino(80, false);
    private static final Camino TOQUES_LENTOS = new Camino(180, false);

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
    private final AtomicBoolean asistenteLibre = new AtomicBoolean(true);
    private NombreLocal nombreLocal;
    private WifiManager.MulticastLock candado;
    private ConnectivityManager.NetworkCallback vigiaRed;
    /** Mantiene despierto el Wi-Fi de la tele mientras un celular está conectado. */
    private WifiManager.WifiLock wifiDespierto;
    private volatile boolean pantalla = true;
    private final Handler principal = new Handler(Looper.getMainLooper());
    private final Mantener mantener = new Mantener(this);
    /** Lo que no puede hacer esperar a las teclas ni a la pantalla: armar listas y consultarle cosas a Android. */
    private final ExecutorService trabajo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "umbral-trabajo");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean estadoPendiente = new AtomicBoolean();
    private final Map<String, String> nombres = new ConcurrentHashMap<>();
    private volatile String version;
    /** La última tecla mandada por el control de Google (código y hora), para saber cuánto demora en llegar. */
    private volatile long[] ultimaGoogle = {0, 0};
    private final int[] demorasGoogle = new int[30];
    private int nDemorasGoogle;
    private final SabeMantener sabeMantener = new SabeMantener();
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
        adb.recordarPermiso(() -> Store.adbLlaveConocida(app), () -> Store.setAdbLlaveConocida(app, true));
        adb.iniciar(Store.adbActivo(app));
        iniciarNombre();
        vigilarDepuracion();
        if (Store.adbActivo(app)) principal.postDelayed(() -> revivirDepuracion("al partir Umbral TV"), 4000);
        // La lista de apps queda armada antes de que alguien la pida (el menú o el celular).
        principal.postDelayed(() -> trabajar(() -> Apps.lista(app)), 2500);
        activa = this;
    }

    private void trabajar(Runnable r) {
        try {
            trabajo.execute(() -> {
                try {
                    r.run();
                } catch (RuntimeException ignorado) {
                    // lo que falle aquí no corta lo que viene
                }
            });
        } catch (RejectedExecutionException e) {
            // el servicio se está cerrando
        }
    }

    void detener() {
        if (activa == this) activa = null;
        // Soltar una tecla manda un mensaje por la red: no se puede en el hilo principal.
        Thread m = new Thread(mantener::detener, "umbral-mantener-cierre");
        m.setDaemon(true);
        m.start();
        trabajo.shutdownNow();
        try {
            if (servidor != null) servidor.detener();
            if (control != null) control.detener();
            if (adb != null) adb.detener();
        } catch (RuntimeException e) {
            // se está cerrando igual
        }
        cuidarWifi(true);
        detenerNombre();
        if (vigiaDepuracion != null) {
            try {
                app.getContentResolver().unregisterContentObserver(vigiaDepuracion);
            } catch (RuntimeException ignorado) {
                // ya no estaba
            }
            vigiaDepuracion = null;
        }
        Voz v;
        synchronized (this) {
            v = voz;
            voz = null;
        }
        if (v != null) {
            // Si justo está armando un audio, se espera en otro hilo (no en el principal).
            Thread t = new Thread(v::apagar, "umbral-voz-apagar");
            t.setDaemon(true);
            t.start();
        }
    }

    /* ---------- Wi-Fi despierto ---------- */

    /** La tele se prendió o quedó en espera. */
    void pantalla(boolean prendida) {
        pantalla = prendida;
        cuidarWifi(false);
    }

    /**
     * Para ahorrar, el Wi-Fi de la tele duerme entre un paquete y otro, y ahí las teclas llegan tarde o se corta.
     * Con la tele prendida y un celular conectado, se le pide que no lo haga.
     */
    private synchronized void cuidarWifi(boolean soltar) {
        try {
            boolean quiero = !soltar && pantalla && servidor != null && servidor.conectados() > 0;
            if (wifiDespierto == null) {
                WifiManager wifi = quiero ? (WifiManager) app.getSystemService(Context.WIFI_SERVICE) : null;
                if (wifi == null) return;
                wifiDespierto = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "umbral-control");
                wifiDespierto.setReferenceCounted(false);
            }
            if (quiero && !wifiDespierto.isHeld()) wifiDespierto.acquire();
            else if (!quiero && wifiDespierto.isHeld()) wifiDespierto.release();
        } catch (RuntimeException e) {
            // el control funciona igual, con el Wi-Fi como lo maneje la tele
        }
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
        avisarEstado();
    }

    /** Se instaló, actualizó o borró una app: la lista de los celulares conectados se renueva sola. */
    void appsCambiaron() {
        nombres.clear();
        trabajar(() -> difundir(apps()));
    }

    /**
     * Manda el estado a los celulares desde otro hilo, juntando los cambios seguidos: lo piden cosas que pasan en el
     * hilo principal, por donde también pasan las teclas de la tele.
     */
    private void avisarEstado() {
        if (servidor == null || servidor.conectados() == 0 || !estadoPendiente.compareAndSet(false, true)) return;
        trabajar(() -> {
            estadoPendiente.set(false);
            difundir(estado());
        });
    }

    /* ---------- servidor ---------- */

    @Override
    public void abierta(ServidorRemoto.Sesion s) {
        cuidarWifi(false);
        s.enviar(estado());
        s.enviar(ajustes());
        // Las listas van aparte: mientras se arman, las teclas ya se atienden.
        trabajar(() -> {
            s.enviar(apps());
            s.enviar(perfiles());
            s.enviar(textos());
            difundir(estado());
        });
    }

    @Override
    public void cerrada(ServidorRemoto.Sesion s) {
        mantener.soltar(s);
        cuidarWifi(false);
        avisarEstado();
    }

    @Override
    public byte[] icono(String paquete) {
        try {
            return Apps.iconoCelular(app, paquete);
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
        // Primero lo que no puede esperar. Las teclas llegan solas a la interfaz de Umbral, sin avisarle nada más.
        switch (t) {
            case "ping":
                s.enviar("{\"t\":\"pong\",\"n\":" + m.optLong("n") + "}");
                return;
            case "tecla":
                tecla(s, m.optString("k"));
                return;
            case "baja":
                mantener.apretar(s, m.optString("k"), m.optLong("n"));
                return;
            case "sigue":
                mantener.sigue(s, m.optLong("n"));
                return;
            case "sube":
                mantener.soltar(s, m.optLong("n"));
                return;
            default:
                break;
        }
        // Avisa a la interfaz que hay actividad (para el modo AFK).
        long ahora = SystemClock.uptimeMillis();
        if (ahora - ultimaActividad > 3000) {
            ultimaActividad = ahora;
            MainActivity.ejecutar("umbral.actividad()");
        }
        switch (t) {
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
                tecla(s, "enter");
                String escrito = m.optString("v");
                trabajar(() -> {
                    Perfiles.recordar(app, escrito);
                    s.enviar(textos());
                });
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
                ultimoRevivir = -1_000_000L;   // si la tele la apagó, se prende antes de conectar
                revivirDepuracion("al tocar Activar en el celular");
                adb.activar();
                aviso(s, "Mira la tele: si pregunta «¿Permitir la depuración?», marca «Permitir siempre» y elige «Permitir». Ojo: al bajar puede quedar en «Cancelar».");
                avisarEstado();
                break;
            case "animaciones":
                animaciones(s, m.optString("v"));
                break;
            case "adb-desactivar":
                Store.setAdbActivo(app, false);
                adb.desactivar();
                avisarEstado();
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
                avisarEstado();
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
            case "asistente-diagnostico":
                diagnosticoPedido(s, m.optString("id", ""));
                break;
            case "voz-inicio":
                vozInicio(s, m.optString("id", ""));
                break;
            case "voz-audio":
                vozAudio(m.optString("id", ""), m.optString("a", ""));
                break;
            case "voz-fin":
                vozFin(m.optString("id", ""), false);
                break;
            default:
                break;
        }
    }

    /* ---------- teclas ---------- */

    private boolean manejaApps() {
        return control.conectado() || adb.conectado();
    }

    /** Aprieta y suelta una tecla. Devuelve si salió por algún lado. */
    private boolean tecla(ServidorRemoto.Sesion s, String k) {
        Integer codigo = TECLAS.get(k);
        if (codigo == null) return false;
        if (DE_UMBRAL.contains(k) && MainActivity.tecla(codigo)) return true;
        // Inicio y Atrás los hace el propio servicio, sin dar la vuelta por el control de Google. Con la tele en espera
        // sí van por él, porque además la despiertan.
        if (pantalla || !control.conectado()) {
            if (k.equals("inicio")) {
                servicio.irAlInicio();
                return true;
            }
            if (k.equals("atras") && servicio.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) return true;
        }
        if (porGoogle(codigo)) return true;

        AudioManager audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        switch (k) {
            case "play":
            case "anterior":
            case "siguiente":
            case "retroceder":
            case "adelantar":
            case "detener":
                long t = SystemClock.uptimeMillis();
                audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, codigo, 0));
                audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, codigo, 0));
                return true;
            case "vol+":
            case "vol-":
            case "silencio":
                int dir = k.equals("vol+") ? AudioManager.ADJUST_RAISE
                        : k.equals("vol-") ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_TOGGLE_MUTE;
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
                return true;
            case "power":
                if (adb.tecla(codigo)) return true;
                if (Build.VERSION.SDK_INT >= 28 && servicio.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) return true;
                aviso(s, SIN_CONTROL_APPS);
                return false;
            case "buscar":
                if (adb.tecla(codigo)) return true;
                if (Store.isLocked(app)) return false;
                if (iniciar(new Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH))) return true;
                break;
            default:
                break;
        }
        if (adb.tecla(codigo)) return true;
        if (Build.VERSION.SDK_INT >= 33) {
            int accion = -1;
            if (codigo == KeyEvent.KEYCODE_DPAD_UP) accion = AccessibilityService.GLOBAL_ACTION_DPAD_UP;
            else if (codigo == KeyEvent.KEYCODE_DPAD_DOWN) accion = AccessibilityService.GLOBAL_ACTION_DPAD_DOWN;
            else if (codigo == KeyEvent.KEYCODE_DPAD_LEFT) accion = AccessibilityService.GLOBAL_ACTION_DPAD_LEFT;
            else if (codigo == KeyEvent.KEYCODE_DPAD_RIGHT) accion = AccessibilityService.GLOBAL_ACTION_DPAD_RIGHT;
            else if (codigo == KeyEvent.KEYCODE_DPAD_CENTER) accion = AccessibilityService.GLOBAL_ACTION_DPAD_CENTER;
            if (accion != -1 && servicio.performGlobalAction(accion)) return true;
        }
        aviso(s, SIN_CONTROL_APPS);
        return false;
    }

    private boolean porGoogle(int codigo) {
        if (!control.conectado()) return false;
        ultimaGoogle = new long[]{codigo, SystemClock.uptimeMillis()};
        return control.tecla(codigo);
    }

    /** El servicio vio pasar una tecla: si es la que se acaba de mandar por el control de Google, se sabe cuánto demoró. */
    void llegoTecla(int codigo, long hora) {
        sabeMantener.bajo(codigo, hora);
        long[] p = ultimaGoogle;
        long demora = hora - p[1];
        if (p[0] != codigo || demora < 0 || demora > 2000) return;
        ultimaGoogle = new long[]{0, 0};
        synchronized (demorasGoogle) {
            demorasGoogle[nDemorasGoogle++ % demorasGoogle.length] = (int) demora;
        }
    }

    /** El servicio vio soltarse una tecla que estuvo "largo" ms apretada. */
    void seSolto(int codigo, long hora, long largo) {
        sabeMantener.subio(codigo, hora, largo);
    }

    private String demoraGoogle() {
        int[] d;
        synchronized (demorasGoogle) {
            d = java.util.Arrays.copyOf(demorasGoogle, Math.min(nDemorasGoogle, demorasGoogle.length));
        }
        if (d.length == 0) return "";
        java.util.Arrays.sort(d);
        return d[d.length / 2] + " ms (peor " + d[d.length - 1] + ")";
    }

    /** Lo que demora cada tramo dentro de la tele, para saber dónde se va el tiempo. */
    private String tiempos() {
        List<String> l = new ArrayList<>();
        String g = demoraGoogle();
        SabeMantener.Respuesta r = sabeMantener.respuesta();
        if (!g.isEmpty()) {
            l.add("control de Google " + g + (r == SabeMantener.Respuesta.SI ? ", deja teclas apretadas"
                    : r == SabeMantener.Respuesta.NO ? ", no deja teclas apretadas" : ""));
        }
        String t = servicio.demoraTeclas();
        if (!t.isEmpty()) l.add("teclas de la tele " + t);
        if (!MainActivity.ritmo.isEmpty()) l.add("menú " + MainActivity.ritmo);
        return l.isEmpty() ? "todavía sin medir" : android.text.TextUtils.join(" · ", l);
    }

    /* ---------- teclas que se mantienen apretadas (Mantener) ---------- */

    @Override
    public Mantener.Via apretar(Object celular, String k) {
        Integer codigo = TECLAS.get(k);
        if (codigo == null) return null;
        if (DE_UMBRAL.contains(k) && MainActivity.apretar(codigo, 0)) return UMBRAL;
        SabeMantener.Respuesta r = sabeMantener.respuesta();
        if (r == SabeMantener.Respuesta.SI) {
            if (dejarApretada(codigo)) return GOOGLE;
        } else if (porGoogle(codigo)) {
            return r == SabeMantener.Respuesta.NO ? GOOGLE_TOQUES : GOOGLE_A_PRUEBA;
        }
        if (!tecla((ServidorRemoto.Sesion) celular, k)) return null;
        return adb.activo() && !adb.rapido() ? TOQUES_LENTOS : TOQUES;
    }

    @Override
    public void repetir(Mantener.Via via, Object celular, String k, int vez) {
        if (via == UMBRAL) MainActivity.apretar(TECLAS.get(k), vez);
        else if (adb.pendientes() < 2) tecla((ServidorRemoto.Sesion) celular, k);   // si va atrasada, no se le juntan más
    }

    @Override
    public void sostener(Mantener.Via via, String k) {
        dejarApretada(TECLAS.get(k));
    }

    private boolean dejarApretada(int codigo) {
        if (!control.conectado()) return false;
        long ahora = SystemClock.uptimeMillis();
        ultimaGoogle = new long[]{codigo, ahora};
        sabeMantener.apretar(codigo, ahora);
        return control.apretar(codigo);
    }

    @Override
    public void soltar(Mantener.Via via, String k) {
        int codigo = TECLAS.get(k);
        if (via == UMBRAL) {
            MainActivity.soltar(codigo);
        } else if (via == GOOGLE || via == GOOGLE_A_PRUEBA) {
            long ahora = SystemClock.uptimeMillis();
            sabeMantener.soltar(codigo, ahora);
            control.soltar(codigo);
            // Por si esta tele no hiciera caso del aviso de soltar: un toque normal también la suelta.
            principal.postDelayed(() -> {
                if (sabeMantener.quedoPegada(codigo, ahora)) trabajar(() -> control.tecla(codigo));
            }, 600);
        }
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
        String bien = conTexto ? "La tele le preguntó al Asistente: «" + q + "»"
                : "El Asistente quedó escuchando en la tele: háblale al control de la tele.";
        String dictado = "La tele le dictó al Asistente: «" + q + "»";
        StringBuilder intentos = new StringBuilder(hora() + " «" + q + "»\n");
        ultimoPedido = intentos;
        String desde = new java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT).format(new java.util.Date());
        MainActivity.ejecutar("umbral.actividad()");   // si Umbral está en modo AFK, que despierte

        Intent directo = conTexto
                ? new Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).putExtra(SearchManager.QUERY, q)
                : new Intent(Intent.ACTION_ASSIST);
        String quien = resolver(directo);
        String esperado = quien.contains("/") ? quien.substring(0, quien.indexOf('/')) : "";
        boolean depuracion = depuracionLista();
        boolean puedeDictar = conTexto && control != null && control.aceptaVoz();

        // 0. En esta tele el Asistente ya mostró que solo atiende al micrófono del control: se le dicta directo.
        boolean dictarPrimero = puedeDictar && "voz".equals(Store.asistenteVia(app));
        if (dictarPrimero) {
            progresoAsistente(s, id, "Dictándole al Asistente…");
            if (dictar(q, intentos)) {
                respuestaAsistente(s, id, true, dictado, "");
                return;
            }
        }

        // 1. Directo desde Umbral TV: la búsqueda de Android (o el Asistente escuchando)
        if (lanzar(directo, quien, esperado, conTexto, intentos)) {
            if (conTexto) Store.setAsistenteVia(app, "intent");
            respuestaAsistente(s, id, true, bien, "");
            return;
        }

        // 2. Como el micrófono de la app Google TV: la tele se lo dice en voz alta por el control remoto de Google.
        if (conTexto && !dictarPrimero) {
            if (puedeDictar) {
                progresoAsistente(s, id, "Dictándole al Asistente…");
                if (dictar(q, intentos)) {
                    Store.setAsistenteVia(app, "voz");
                    respuestaAsistente(s, id, true, dictado, "");
                    return;
                }
            } else {
                intentos.append("voz: ").append(sinVoz()).append('\n');
            }
        }

        // 3. Por la depuración, como lo haría adb. Con texto, la búsqueda; sin texto, la tecla del Asistente y la
        //    sesión de voz directa.
        if (!depuracion) {
            intentos.append("adb: control por depuración apagado\n");
        } else if (conTexto) {
            if (lanzarPorAdb("am start -a android.search.action.GLOBAL_SEARCH --es query " + ControlAdb.comillas(q),
                    "am start GLOBAL_SEARCH", esperado, 6000, intentos)) {
                respuestaAsistente(s, id, true, bien, "");
                return;
            }
        } else {
            if (lanzarPorAdb("input keyevent " + KeyEvent.KEYCODE_ASSIST, "tecla Asistente", esperado, 6000, intentos)) {
                respuestaAsistente(s, id, true, bien, "");
                return;
            }
            progresoAsistente(s, id, "Probando otra forma de abrir el Asistente…");
            if (Build.VERSION.SDK_INT >= 30
                    && lanzarPorAdb("cmd voiceinteraction show", "cmd voiceinteraction show", esperado, 12000, intentos)) {
                respuestaAsistente(s, id, true, bien, "");
                return;
            }
        }

        progresoAsistente(s, id, "Revisando qué pasó en la tele…");
        String detalle = diagnosticoAsistente(intentos.toString(), depuracion ? registroAsistente(desde) : "");
        if (conTexto && (control == null || !control.conectado())) {
            // En teles como esta el Asistente solo atiende al micrófono del control: falta vincular el de Google.
            respuestaAsistente(s, id, false, "En esta tele el Asistente solo escucha al micrófono del control. "
                    + "Para dictarle desde el celular, vincula una vez el control de Google: toca el botón y escribe "
                    + "el código que aparezca en la tele.", detalle, "vincular");
            return;
        }
        respuestaAsistente(s, id, false, conTexto && control != null && !control.aceptaVoz()
                ? "La tele no mostró el Asistente, y no recibe voz por el control de Google. Usa el botón del "
                + "Asistente del control de la tele. En «Ver detalles» está lo que pasó."
                : "La tele no mostró el Asistente. En «Ver detalles» está lo que pasó.", detalle);
    }

    /** La voz de la tele, para dictarle al Asistente (se enciende la primera vez). */
    private Voz voz;

    /**
     * La tele dice el pedido con su voz y se lo manda al Asistente por el control remoto de Google, como el micrófono
     * de la app Google TV. Resulta si la tele abrió la sesión de voz y recibió el audio.
     */
    private boolean dictar(String q, StringBuilder intentos) {
        Voz v;
        synchronized (this) {
            if (voz == null) voz = new Voz(app);
            v = voz;
        }
        byte[] pcm = v.decir(q);
        if (pcm == null) {
            intentos.append("voz: ").append(v.error()).append('\n');
            return false;
        }
        servicio.permitirAsistente();
        String r = control.hablar(pcm);
        intentos.append("voz por el control de Google (").append(pcm.length / 16).append(" ms, ").append(v.descripcion())
                .append(") → ").append(r == null ? "la tele la recibió" : r);
        if (r == null) {
            SystemClock.sleep(800);
            intentos.append(" · en pantalla: ").append(servicio.ventanaActual());
        }
        intentos.append('\n');
        return r == null;
    }

    /** Por qué no se le puede dictar al Asistente por el control de Google. */
    private String sinVoz() {
        if (control == null) return "el control de Google no partió";
        if (!control.conectado()) return "el control de Google no está vinculado (" + avanzado() + ")";
        return "la tele no recibe voz por el control de Google";
    }

    /** Lo pide Umbral TV mismo y espera a ver si aparece. */
    private boolean lanzar(Intent pedido, String quien, String esperado, boolean conTexto, StringBuilder intentos) {
        servicio.permitirAsistente();
        String antes = servicio.ventanaActual();
        intentos.append(conTexto ? "GLOBAL_SEARCH" : "ASSIST").append(" → ").append(quien);
        if (!iniciar(new Intent(pedido))) {
            intentos.append(" → no se pudo abrir\n");
            return false;
        }
        String quedo = esperarAsistente(antes, esperado);
        intentos.append(" → ").append(quedo).append('\n');
        return resulto(quedo);
    }

    /** Un comando por la depuración, como si se escribiera en adb, y espera a ver si aparece el Asistente. */
    private boolean lanzarPorAdb(String cmd, String nombre, String esperado, long esperaMs, StringBuilder intentos) {
        servicio.permitirAsistente();
        String antes = servicio.ventanaActual();
        try {
            String r = adb.comando(cmd, esperaMs).trim();
            intentos.append("adb: ").append(nombre);
            if (!r.isEmpty()) intentos.append(" (").append(una(r)).append(')');
            String quedo = esperarAsistente(antes, esperado);
            intentos.append(" → ").append(quedo).append('\n');
            return resulto(quedo);
        } catch (Exception e) {
            intentos.append("adb: ").append(nombre).append(": ").append(e.getMessage()).append('\n');
            return false;
        }
    }

    /* ---------- el inicio de Google que activaron la 0.8.4 y la 0.8.5 ---------- */

    private final Object prestamo = new Object();
    private volatile boolean devolviendo;

    /** Vuelve a desactivar el inicio de Google que quedó activado y deja a Umbral TV como inicio de la tele. */
    private boolean devolverInicio() {
        synchronized (prestamo) {
            String paquete = Store.inicioPrestado(app);
            if (paquete == null) return true;
            try {
                String r = adb.comando("pm disable-user --user 0 " + paquete, 8000).trim();
                String inicio = app.getPackageName() + "/.MainActivity";
                adb.comando("cmd package set-home-activity " + inicio, 8000);
                adb.comando("cmd role add-role-holder android.app.role.HOME " + app.getPackageName(), 8000);
                if (!r.contains("disabled")) return false;
                Store.setInicioPrestado(app, null);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    /** Lo pide el servicio al partir o al prender la pantalla. Si la depuración todavía no está lista, reintenta un rato. */
    void devolverInicioLuego() {
        if (Store.inicioPrestado(app) == null || devolviendo) return;
        devolviendo = true;
        Thread t = new Thread(() -> {
            try {
                for (int i = 0; i < 36 && Store.inicioPrestado(app) != null; i++) {
                    if (depuracionLista() && devolverInicio()) return;
                    SystemClock.sleep(5000);
                }
            } finally {
                devolviendo = false;
            }
        }, "umbral-inicio-devolver");
        t.setDaemon(true);
        t.start();
    }

    private static String una(String r) {
        String u = r.replaceAll("\\s+", " ").trim();
        return u.length() > 160 ? u.substring(0, 160) + "…" : u;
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

    /** registro: lo que anotó la tele durante el pedido; vacío para leer el de los últimos dos minutos. */
    private String diagnosticoAsistente(String intentos, String registro) {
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
        d.append("VOICE_COMMAND: ").append(resolver(new Intent(Intent.ACTION_VOICE_COMMAND)))
                .append(" · WEB_SEARCH: ").append(resolver(new Intent(Intent.ACTION_WEB_SEARCH)))
                .append(" · voz web: ").append(resolver(new Intent(android.speech.RecognizerIntent.ACTION_WEB_SEARCH))).append('\n');
        d.append("Asistente: ").append(ajusteSeguro("assistant")).append(" · voz: ").append(ajusteSeguro("voice_interaction_service"))
                .append(" · reconocimiento: ").append(ajusteSeguro("voice_recognition_service")).append('\n');
        d.append("Control de Google: ").append(avanzado()).append(control != null && !control.detalle().isEmpty() ? " · " + control.detalle() : "").append('\n');
        d.append("Inicios de Google: ").append(servicio.iniciosDeGoogle()).append('\n');
        d.append("Voz por el control de Google: ").append(control != null && control.aceptaVoz() ? "sí" : sinVoz())
                .append(" · lo que funcionó: ").append(Store.asistenteVia(app).isEmpty() ? "nada todavía" : Store.asistenteVia(app));
        synchronized (this) {
            if (voz != null) d.append(" · voz de la tele: ").append(voz.descripcion());
        }
        d.append('\n');
        d.append("Tiempos: ").append(tiempos()).append('\n');
        d.append("Configuración inicial: ").append(ajusteSeguro("user_setup_complete")).append('\n');
        boolean depuracion = depuracionLista();
        d.append("Control por depuración: ").append(depuracion ? "activo" : "apagado").append('\n');
        if (!intentos.isEmpty()) {
            d.append("Intentos:\n").append(intentos);
        } else if (ultimoPedido.length() > 0) {
            d.append("Último pedido:\n").append(ultimoPedido);
        }
        if (!ultimaVoz.isEmpty()) d.append("Última voz del celular: ").append(ultimaVoz).append('\n');
        d.append("Depuración ahora: ").append(Depuracion.resumen(app)).append(" · llave aceptada antes: ")
                .append(Store.adbLlaveConocida(app) ? "sí" : "no").append('\n');
        if (!propiedadesAdb.isEmpty()) d.append("Propiedades: ").append(propiedadesAdb).append('\n');
        String historial = Store.historialAdb(app);
        if (!historial.isEmpty()) d.append("Historial de la depuración:\n").append(sangria(historial)).append('\n');
        d.append("Ventanas:\n");
        for (String v : servicio.ultimasVentanas()) d.append("  ").append(v).append('\n');
        List<String> teclas = servicio.ultimasTeclas();
        d.append("Teclas del control:").append(teclas.isEmpty() ? " ninguna especial\n" : "\n");
        for (String t : teclas) d.append("  ").append(t).append('\n');
        if (depuracion) {
            d.append("Desactivadas: ").append(paquetesDesactivados()).append('\n');
            d.append("App de Google: ").append(versionAsistente()).append('\n');
            d.append("Servicio de voz:\n").append(sangria(comandoCorto("dumpsys voiceinteraction | head -n 40 | cut -c 1-150"))).append('\n');
            if (registro.isEmpty()) {
                registro = registroAsistente(new java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
                        .format(new java.util.Date(System.currentTimeMillis() - 120_000)));
            }
            d.append("Registro:\n").append(registro).append('\n');
        }
        return d.toString().trim();
    }

    /** Versión de la app de Google de la tele (la del Asistente). */
    private String versionAsistente() {
        try {
            String v = app.getPackageManager().getPackageInfo(ASISTENTE, 0).versionName;
            return ASISTENTE + " " + v;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return ASISTENTE + " no está";
        }
    }

    private static final String ASISTENTE = "com.google.android.katniss";

    /** Un comando corto por la depuración; devuelve lo que imprimió o el error. */
    private String comandoCorto(String cmd) {
        try {
            String r = adb.comando(cmd, 8000).trim();
            return r.isEmpty() ? "(nada)" : r;
        } catch (Exception e) {
            return "no se pudo: " + e.getMessage();
        }
    }

    private static String sangria(String texto) {
        StringBuilder b = new StringBuilder();
        for (String linea : texto.split("\n")) {
            if (!linea.trim().isEmpty()) b.append("  ").append(linea.replaceAll("\\s+$", "")).append('\n');
        }
        return b.toString().replaceAll("\\s+$", "");
    }

    /** Apps desactivadas en la tele (por la depuración). */
    private String paquetesDesactivados() {
        try {
            String r = adb.comando("pm list packages -d", 8000);
            List<String> l = new ArrayList<>();
            for (String linea : r.split("\n")) {
                String p = linea.trim();
                if (p.startsWith("package:")) l.add(p.substring(8));
            }
            if (l.isEmpty()) return "ninguna";
            java.util.Collections.sort(l);
            String todo = android.text.TextUtils.join(", ", l.subList(0, Math.min(l.size(), 30)));
            return l.size() > 30 ? todo + " (y " + (l.size() - 30) + " más)" : todo;
        } catch (Exception e) {
            return "? (" + e.getMessage() + ")";
        }
    }

    /**
     * Lo que anotó la tele desde ese momento ("MM-dd HH:mm:ss.SSS"): todo lo de los procesos del Asistente, y lo
     * que Android abrió, cerró o rechazó. Sin el ruido de otras apps.
     */
    private String registroAsistente(String desde) {
        if (!depuracionLista()) return "  (sin control por depuración)";
        try {
            StringBuilder pids = new StringBuilder();
            for (String linea : adb.comando("ps -A -o PID,NAME", 6000).split("\n")) {
                String l = linea.trim();
                if (!l.contains("katniss")) continue;
                String pid = l.split("\\s+")[0];
                if (pid.matches("\\d+")) pids.append(pids.length() > 0 ? "|" : "").append(pid);
            }
            String logcat = "logcat -d -v time -T " + ControlAdb.comillas(desde) + " 2>/dev/null | grep -E ";
            String ruido = " | grep -vE 'Finsky|Icing|Wifi|Passpoint|Avrcp|PackageCache|BroadcastQueue'";
            // Lo de Android: qué se abrió, qué no, y el servicio de voz.
            String sistema = adb.comando(logcat + ControlAdb.comillas("ActivityTaskManager|WindowManager|VoiceInteract|SearchManager|Assist")
                    + ruido + " | tail -n 14 | cut -c 1-200", 12000).trim();
            // Todo lo que anotó el Asistente (sus procesos), que es lo que dice por qué no se mostró.
            String propio = pids.length() == 0 ? "" : adb.comando(logcat + ControlAdb.comillas("\\( *(" + pids + ")\\)")
                    + ruido + " | tail -n 24 | cut -c 1-200", 12000).trim();
            String r = (sistema + "\n" + propio).trim();
            if (r.isEmpty()) return "  (vacío)";
            return sangria(r);
        } catch (Exception e) {
            return "  no se pudo leer: " + e.getMessage();
        }
    }

    /** El celular pidió el diagnóstico del Asistente (desde la hoja del Asistente). */
    private void diagnosticoPedido(ServidorRemoto.Sesion s, String id) {
        Thread t = new Thread(() -> {
            String d;
            try {
                d = diagnosticoAsistente("", "");
            } catch (RuntimeException e) {
                d = "No se pudo armar el diagnóstico: " + e.getMessage();
            }
            try {
                s.enviar(new JSONObject().put("t", "asistente-diagnostico").put("id", id == null ? "" : id)
                        .put("detalle", d).toString());
            } catch (JSONException ignorado) {
                // no pasa con estos valores
            }
        }, "umbral-asistente-diagnostico");
        t.setDaemon(true);
        t.start();
    }

    /** Cómo va el pedido, para que el celular no lo dé por perdido mientras la tele sigue probando. */
    private static void progresoAsistente(ServidorRemoto.Sesion s, String id, String texto) {
        try {
            s.enviar(new JSONObject().put("t", "asistente-progreso").put("id", id == null ? "" : id).put("v", texto).toString());
        } catch (JSONException ignorado) {
            // no pasa con estos valores
        }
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
        respuestaAsistente(s, id, ok, texto, detalle, "");
    }

    /** accion: lo que el celular ofrece hacer al toque ("vincular": vincular el control de Google). */
    private static void respuestaAsistente(ServidorRemoto.Sesion s, String id, boolean ok, String texto, String detalle, String accion) {
        try {
            s.enviar(new JSONObject().put("t", "asistente-resultado").put("id", id == null ? "" : id)
                    .put("ok", ok).put("v", texto).put("detalle", detalle).put("accion", accion).toString());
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
        avisarEstado();
    }

    @Override
    public void estado(ControlTV.Estado e) {
        avisarEstado();
    }

    @Override
    public void app(String paquete) {
        // La tele avisa qué app tiene el teclado; para la pantalla ya está el servicio.
    }

    @Override
    public void vinculacion(boolean ok, String detalle) {
        if (!ok) difundir(avisoJson("No se pudo pedir el código: " + detalle));
        avisarEstado();
    }

    @Override
    public void vozTerminada(int sesion) {
        synchronized (vozCelular) {
            if (sesion != vozSesion || vozDe == null) return;
            avisarVoz(vozDe, "voz-fin", vozId, "");   // el Asistente ya no escucha: el celular deja de grabar
            limpiarVoz("la cerró el Asistente");
        }
    }

    /* ---------- voz en vivo: el micrófono del celular le habla al Asistente de la tele ---------- */

    private final Object vozCelular = new Object();
    private ServidorRemoto.Sesion vozDe;
    private String vozId = "";
    private int vozSesion = -1;
    private final java.io.ByteArrayOutputStream vozResto = new java.io.ByteArrayOutputStream();
    private long vozDesde;
    private long vozUltimo;
    private int vozTrozos;
    /** Cómo terminó la última vez que se le habló desde el celular (para el diagnóstico). */
    private volatile String ultimaVoz = "";
    /** Lo que se probó en el último pedido al Asistente (para el diagnóstico). */
    private volatile StringBuilder ultimoPedido = new StringBuilder();
    private static final long VOZ_MAX_MS = 20_000;
    private static final long VOZ_SILENCIO_MS = 4_000;

    /** El celular quiere hablarle al Asistente: la tele lo abre escuchando el control de Google. */
    private void vozInicio(ServidorRemoto.Sesion s, String id) {
        if (Store.isLocked(app)) {
            avisarVoz(s, "voz-error", id, "La tele está bloqueada: escribe el PIN para usar el Asistente.");
            return;
        }
        if (control == null || !control.aceptaVoz()) {
            boolean vincular = control == null || !control.conectado();
            avisarVoz(s, "voz-error", id, vincular
                    ? "Para que el Asistente de la tele te escuche por el celular, vincula una vez el control de Google."
                    : "Esta tele no recibe voz por el control de Google. Usa el botón del Asistente del control de la tele.",
                    vincular ? "vincular" : "");
            return;
        }
        Thread t = new Thread(() -> {
            servicio.permitirAsistente();
            MainActivity.ejecutar("umbral.actividad()");
            synchronized (vozCelular) {
                cerrarVoz("empezó otra");   // si quedaba una abierta
            }
            int sesion;
            try {
                sesion = control.abrirVoz();
            } catch (IOException e) {
                ultimaVoz = hora() + " no se abrió: " + e.getMessage();
                avisarVoz(s, "voz-error", id, "La tele no abrió el Asistente: " + e.getMessage() + ".");
                return;
            }
            synchronized (vozCelular) {
                vozDe = s;
                vozId = id;
                vozSesion = sesion;
                vozTrozos = 0;
                vozResto.reset();
                vozDesde = vozUltimo = SystemClock.uptimeMillis();
            }
            avisarVoz(s, "voz-lista", id, "");
            vigilarVoz(id);
        }, "umbral-voz");
        t.setDaemon(true);
        t.start();
    }

    /** Audio del celular (PCM de 16 bits, mono, 8 kHz, en base64): va a la tele de a medio segundo. */
    private void vozAudio(String id, String a) {
        byte[] pcm;
        try {
            pcm = android.util.Base64.decode(a, android.util.Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            return;
        }
        synchronized (vozCelular) {
            if (vozSesion < 0 || !id.equals(vozId)) return;
            vozUltimo = SystemClock.uptimeMillis();
            vozResto.write(pcm, 0, pcm.length);
            while (vozResto.size() >= ControlTV.VOZ_TROZO) {
                byte[] todo = vozResto.toByteArray();
                if (!control.mandarVoz(vozSesion, java.util.Arrays.copyOf(todo, ControlTV.VOZ_TROZO))) {
                    avisarVoz(vozDe, "voz-error", vozId, "Se cortó el control de Google.");
                    limpiarVoz("se cortó el control de Google");
                    return;
                }
                vozTrozos++;
                vozResto.reset();
                vozResto.write(todo, ControlTV.VOZ_TROZO, todo.length - ControlTV.VOZ_TROZO);
            }
        }
    }

    /** El celular dejó de grabar (o pasó mucho rato): el Asistente busca lo que oyó. */
    private void vozFin(String id, boolean porTiempo) {
        synchronized (vozCelular) {
            if (vozSesion < 0 || !id.equals(vozId)) return;
            ServidorRemoto.Sesion s = vozDe;
            cerrarVoz(porTiempo ? "por tiempo" : "la cerró el celular");
            if (porTiempo) avisarVoz(s, "voz-fin", id, "");
        }
    }

    /** Manda lo que quedaba, cierra la sesión de voz y olvida la del celular. Con vozCelular tomado. */
    private void cerrarVoz(String motivo) {
        if (vozSesion < 0) return;
        byte[] resto = vozResto.toByteArray();
        if (resto.length > 0 && control.mandarVoz(vozSesion, resto)) vozTrozos++;
        control.cerrarVoz(vozSesion);
        limpiarVoz(motivo);
    }

    private void limpiarVoz(String motivo) {
        if (vozSesion >= 0) {
            ultimaVoz = String.format(Locale.ROOT, "%s sesión %d · %d trozos (%.1f s de audio) · %s", hora(), vozSesion,
                    vozTrozos, vozTrozos * 0.512, motivo);
        }
        vozSesion = -1;
        vozId = "";
        vozDe = null;
        vozResto.reset();
    }

    /** Si el celular se calla (se cortó o se cerró la página) o pasa demasiado rato, se cierra la sesión. */
    private void vigilarVoz(String id) {
        Thread t = new Thread(() -> {
            while (true) {
                SystemClock.sleep(500);
                synchronized (vozCelular) {
                    if (vozSesion < 0 || !id.equals(vozId)) return;
                    long ahora = SystemClock.uptimeMillis();
                    if (ahora - vozUltimo < VOZ_SILENCIO_MS && ahora - vozDesde < VOZ_MAX_MS) continue;
                }
                vozFin(id, true);
                return;
            }
        }, "umbral-voz-vigia");
        t.setDaemon(true);
        t.start();
    }

    private static String hora() {
        return new java.text.SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new java.util.Date());
    }

    private static void avisarVoz(ServidorRemoto.Sesion s, String tipo, String id, String texto) {
        avisarVoz(s, tipo, id, texto, "");
    }

    private static void avisarVoz(ServidorRemoto.Sesion s, String tipo, String id, String texto, String accion) {
        if (s == null) return;
        try {
            s.enviar(new JSONObject().put("t", tipo).put("id", id == null ? "" : id).put("v", texto)
                    .put("accion", accion).toString());
        } catch (JSONException ignorado) {
            // no pasa con estos valores
        }
    }

    private void adbCambio(ControlAdb.Estado e) {
        String detalle = adb == null ? "" : adb.detalle();
        anotarAdb(e.name().toLowerCase(Locale.ROOT).replace('_', ' ') + (detalle.isEmpty() || e == ControlAdb.Estado.CONECTADO ? "" : " (" + detalle + ")"));
        // Con el control de Google vinculado, la depuración es opcional: no se insiste con avisos.
        boolean google = control != null && control.conectado();
        if (e == ControlAdb.Estado.PERMISO) {
            difundir(avisoJson("La tele está preguntando «¿Permitir la depuración?»: marca «Permitir siempre» y elige «Permitir». Ojo: al bajar puede quedar en «Cancelar»."));
        } else if (e == ControlAdb.Estado.CONECTADO) {
            if (avisarConexion) {
                avisarConexion = false;
                difundir(avisoJson(adb.rapido() ? "Listo: ya puedes manejar todas las apps desde el celular, en modo rápido."
                        : "Listo: ya puedes manejar todas las apps desde el celular."));
            }
            prepararDepuracion();
        } else if (e == ControlAdb.Estado.SIN_DEPURACION && adb != null && adb.activo()) {
            if (!google) difundir(avisoJson("La tele apagó la depuración. Umbral TV intenta prenderla sola; si no puede, mira cómo en Ajustes del celular."));
            revivirDepuracion("la depuración no responde");
        } else if (e == ControlAdb.Estado.OLVIDO && !google) {
            difundir(avisoJson("La tele olvidó el permiso de depuración. Si lo necesitas, toca Reintentar en Ajustes › Control de apps y acepta en la tele marcando «Permitir siempre»."));
        }
        avisarEstado();
    }

    /* ---------- que la depuración no se apague ---------- */

    private volatile long ultimoRevivir = -1_000_000L;
    private volatile long ultimoReinicioAdbd = -10_000_000L;
    private android.database.ContentObserver vigiaDepuracion;
    private volatile String propiedadesAdb = "";

    private void anotarAdb(String que) {
        String hora = new java.text.SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT).format(new java.util.Date());
        long encendida = SystemClock.elapsedRealtime() / 60000;
        Store.anotarAdb(app, hora + " " + que + " · tele prendida hace " + encendida + " min");
    }

    /**
     * Ya conectada: se da permiso para volver a prender la depuración si la tele la apaga, y recuerda cómo están
     * sus ajustes ahora que funciona.
     */
    private void prepararDepuracion() {
        Thread t = new Thread(() -> {
            try {
                if (!Depuracion.puedeCambiar(app)) {
                    String r = adb.comando("pm grant " + app.getPackageName() + " " + Depuracion.PERMISO, 8000).trim();
                    anotarAdb(Depuracion.puedeCambiar(app) ? "Umbral TV puede volver a prender la depuración"
                            : "la tele no dio permiso para volver a prender la depuración" + (r.isEmpty() ? "" : " (" + una(r) + ")"));
                }
                String filtro = " | grep -iE 'adb|develop|debug'";
                JSONObject recordados = new JSONObject()
                        .put("global", Depuracion.encendidos(adb.comando("settings list global" + filtro, 8000)))
                        .put("secure", Depuracion.encendidos(adb.comando("settings list secure" + filtro, 8000)));
                Store.setAdbAjustes(app, recordados.toString());
                propiedadesAdb = una(adb.comando("getprop | grep -iE 'adb|usb.config'", 8000));
            } catch (Exception e) {
                anotarAdb("no se alcanzó a preparar: " + e.getMessage());
            }
        }, "umbral-depuracion");
        t.setDaemon(true);
        t.start();
    }

    /**
     * La tele apagó la depuración (o no contesta): si Umbral TV tiene permiso, vuelve a dejar los ajustes como
     * estaban cuando funcionaba y reintenta. Como mucho cada minuto y medio.
     */
    private void revivirDepuracion(String motivo) {
        if (!Store.adbActivo(app)) return;
        long ahora = SystemClock.elapsedRealtime();
        if (ahora - ultimoRevivir < 90_000L) return;
        ultimoRevivir = ahora;
        Thread t = new Thread(() -> {
            JSONObject recordados;
            try {
                recordados = new JSONObject(Store.adbAjustes(app));
            } catch (JSONException e) {
                recordados = new JSONObject();
            }
            String antes = Depuracion.resumen(app);
            String r = Depuracion.revivir(app, recordados);
            anotarAdb(motivo + " · " + antes + " → " + r);
            if (r.startsWith("encendido")) {
                SystemClock.sleep(3000);
                if (adb != null) adb.reintentar();
            } else if (Depuracion.puedeCambiar(app) && !motivo.startsWith("al partir")
                    && adb != null && adb.estado() == ControlAdb.Estado.SIN_DEPURACION
                    && SystemClock.elapsedRealtime() - ultimoReinicioAdbd > 30 * 60_000L) {
                // Los ajustes siguen prendidos pero no contesta: se reinicia la depuración de la tele, una vez.
                ultimoReinicioAdbd = SystemClock.elapsedRealtime();
                boolean ok = Depuracion.reiniciar(app);
                anotarAdb(ok ? "se reinició la depuración de la tele" : "no se pudo reiniciar la depuración");
                if (ok) {
                    SystemClock.sleep(3000);
                    adb.reintentar();
                }
            }
        }, "umbral-depuracion-revivir");
        t.setDaemon(true);
        t.start();
    }

    /** Si la tele apaga la depuración mientras se usa, se nota al tiro (no al minuto siguiente). */
    private void vigilarDepuracion() {
        try {
            android.content.ContentResolver cr = app.getContentResolver();
            android.database.ContentObserver o = new android.database.ContentObserver(principal) {
                @Override
                public void onChange(boolean propio) {
                    if (!Store.adbActivo(app)) return;
                    String usb = android.provider.Settings.Global.getString(cr, android.provider.Settings.Global.ADB_ENABLED);
                    String dev = android.provider.Settings.Global.getString(cr, android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED);
                    if ("0".equals(usb) || "0".equals(dev)) revivirDepuracion("la tele apagó la depuración");
                }
            };
            cr.registerContentObserver(android.provider.Settings.Global.getUriFor(android.provider.Settings.Global.ADB_ENABLED), false, o);
            cr.registerContentObserver(android.provider.Settings.Global.getUriFor(
                    android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED), false, o);
            vigiaDepuracion = o;
        } catch (RuntimeException e) {
            // se revisa igual cuando la depuración deja de contestar
        }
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
            case OLVIDO:
                return "olvido";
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
            if (version == null) version = Updater.currentName(app);
            o.put("version", version);
            o.put("conectados", servidor == null ? 0 : servidor.conectados());
            o.put("voz", control != null && control.aceptaVoz());
            o.put("tiempos", tiempos());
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
            return "{\"t\":\"apps\",\"lista\":" + Apps.lista(app) + "}";
        } catch (RuntimeException e) {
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
        String sabido = nombres.get(paquete);
        if (sabido != null) return sabido;
        try {
            PackageManager pm = app.getPackageManager();
            String nombre = pm.getApplicationLabel(pm.getApplicationInfo(paquete, 0)).toString();
            nombres.put(paquete, nombre);
            return nombre;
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

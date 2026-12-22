package com.codezxmax.umbral;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Servicio de accesibilidad de Umbral. Android lo arranca solo al prender el TV y:
 *  - muestra el inicio de sesión al encender y al volver del modo de espera,
 *  - hace que el botón Inicio del control abra Umbral en vez del inicio de Android TV,
 *  - si el inicio de Android TV aparece (por ejemplo, al salir de Netflix), vuelve a Umbral,
 *  - mientras la sesión esté bloqueada, vuelve a Umbral si se abre otra app,
 *  - atiende el control desde el celular (Acciones) y, con la tele prendida, revisa cada 2 minutos
 *    si hay una versión nueva, el clima y las fotos del modo AFK.
 * Se desactiva en Ajustes > Accesibilidad > Umbral TV.
 */
public class UmbralService extends AccessibilityService {

    /** Inicios de Google: si aparecen, se reemplazan por Umbral. */
    private static final Set<String> STOCK_LAUNCHERS = new HashSet<>(Arrays.asList(
            "com.google.android.tvlauncher",
            "com.google.android.leanbacklauncher",
            "com.google.android.apps.tv.launcherx",
            "com.google.android.tungsten.setupwraith"));

    /** Ventanas que pueden aparecer sobre el bloqueo sin que se cierren. */
    private static final Set<String> ALWAYS_ALLOWED = new HashSet<>(Arrays.asList(
            "android",
            "com.android.systemui",
            "com.google.android.katniss",          // Asistente de Google
            "com.google.android.backdrop",         // protector de pantalla
            "com.google.android.tv.remote.service"));

    private static final String ASSISTANT = "com.google.android.katniss";
    private static final long MIN_GAP_MS = 700;
    private static final long FRESH_BOOT_MS = 10 * 60 * 1000L;
    /** Si después de abrir Umbral el inicio de Android TV sigue adelante, se vuelve a intentar. */
    private static final long CHECK_MS = 900;
    private static final int MAX_RETRIES = 3;
    private static final long REVISAR_MS = 2 * 60 * 1000L;
    /** Muestra el código al vincular: no es algo para continuar viendo. */
    private static final String REMOTO_GOOGLE = "com.google.android.tv.remote.service";

    private volatile Set<String> otherHomes = new HashSet<>();   // "paquete/clase" de otros inicios
    private volatile Set<String> allowed = new HashSet<>();
    private volatile Set<String> keyboards = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String previous;
    private volatile Set<String> lanzables = new HashSet<>();   // apps de la lista de apps (para "Continuar")
    private boolean onStockHome;   // lo último que apareció es un inicio que no es Umbral
    private int retries;
    private long lastShown;
    private boolean registered;
    private Acciones acciones;
    private volatile boolean pantallaEncendida = true;
    /** Umbral le pidió algo al Asistente: hasta entonces no tapa lo que muestre para eso (uptime ms). */
    private volatile long asistenteHasta;
    /** Primeros segundos después de pedírselo: se espera a ver qué queda antes de volver a Umbral. */
    private volatile long asistenteEspera;
    /** Ventana que se ve ahora, "paquete/clase". */
    private volatile String ventana = "";
    /** Últimos cambios de ventana (para el diagnóstico del Asistente). */
    private final ArrayDeque<Object[]> ventanas = new ArrayDeque<>();
    private static final long ASISTENTE_MS = 90_000;
    private static final long ASISTENTE_ESPERA_MS = 8_000;
    /** Últimas teclas especiales del control (no de escribir): para saber qué manda el botón del Asistente. */
    private final ArrayDeque<String> teclas = new ArrayDeque<>();
    /** Lo que demoran las últimas teclas en llegar hasta aquí: Android se las muestra a este servicio antes que a la app. */
    private final int[] demoras = new int[30];
    private int nDemoras;

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                pantallaEncendida = false;
                if (acciones != null) acciones.pantalla(false);
                Store.lock(c);
                show(MainActivity.EXTRA_LOCK, true);   // queda lista para cuando se prenda
            } else {
                pantallaEncendida = true;
                if (acciones != null) acciones.pantalla(true);
                if (Store.isLocked(c)) show(MainActivity.EXTRA_LOCK, true);   // primero lo que se ve
                // Si una versión anterior dejó activado el inicio de Google para el Asistente, se desactiva.
                if (Store.inicioPrestado(c) != null && acciones != null) acciones.devolverInicioLuego();
                refrescarLuego();
                handler.post(revisar);
            }
        }
    };

    /** Se instaló, actualizó o borró una app (llegan varios avisos seguidos: se espera a que terminen). */
    private final BroadcastReceiver paquetes = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Apps.clearCache();
            handler.removeCallbacks(appsNuevas);
            handler.postDelayed(appsNuevas, 1500);
        }
    };

    private final Runnable appsNuevas = () -> {
        refrescarLuego();
        if (acciones != null) acciones.appsCambiaron();
    };

    /** Con la tele prendida: versión nueva, clima y fotos (cada uno decide si ya toca pedirlo). */
    private final Runnable revisar = new Runnable() {
        @Override
        public void run() {
            handler.removeCallbacks(this);
            try {
                if (pantallaEncendida) {
                    Updater.check(UmbralService.this, false, () -> handler.post(() -> {
                        if (Updater.pending(UmbralService.this) == null) return;
                        MainActivity.ejecutar("umbral.sync()");
                        Updater.autoInstalar(UmbralService.this);   // al tiro, aunque se esté viendo otra app
                        MainActivity.autoActualizar();
                    }));
                    Clima.actualizar(UmbralService.this, false, () -> MainActivity.ejecutar("umbral.climaCambio()"));
                    Fondos.actualizar(UmbralService.this, false);
                }
            } catch (RuntimeException ignorado) {
                // se reintenta en la próxima vuelta
            }
            handler.postDelayed(this, REVISAR_MS);
        }
    };

    private final Runnable check = new Runnable() {
        @Override
        public void run() {
            if (!onStockHome || MainActivity.visible || retries >= MAX_RETRIES) return;
            retries++;
            show(currentExtra(), true);
            handler.postDelayed(this, CHECK_MS);
        }
    };

    /** Pasada la espera del Asistente: si lo que quedó es el inicio de Android TV (y no una búsqueda), vuelve Umbral. */
    private final Runnable trasAsistente = () -> {
        String v = ventana;
        int barra = v.indexOf('/');
        String pkg = barra > 0 ? v.substring(0, barra) : v;
        String cls = barra > 0 ? v.substring(barra + 1) : "";
        boolean inicio = STOCK_LAUNCHERS.contains(pkg) || otherHomes.contains(v);
        if (inicio && !esBusqueda(cls)) {
            show(currentExtra(), false);
            retries = 0;
            handler.removeCallbacks(check);
            handler.postDelayed(check, CHECK_MS);
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        Store.init(this);
        refresh();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        IntentFilter fp = new IntentFilter();
        fp.addAction(Intent.ACTION_PACKAGE_ADDED);
        fp.addAction(Intent.ACTION_PACKAGE_REMOVED);
        fp.addAction(Intent.ACTION_PACKAGE_CHANGED);
        fp.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED);
            registerReceiver(paquetes, fp, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screen, f);
            registerReceiver(paquetes, fp);
        }
        registered = true;
        // El control del celular nunca debe tumbar el servicio que cuida el PIN.
        try {
            acciones = new Acciones(this);
            acciones.iniciar();
            if (Store.inicioPrestado(this) != null) acciones.devolverInicioLuego();
        } catch (RuntimeException e) {
            acciones = null;
        }
        handler.post(revisar);
        // Recién prendido el TV: mostrar el inicio de sesión de inmediato.
        if (SystemClock.elapsedRealtime() < FRESH_BOOT_MS && Store.isLocked(this)) {
            show(MainActivity.EXTRA_LOCK, true);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence p = e.getPackageName();
        if (p == null) return;
        String pkg = p.toString();
        CharSequence cls = e.getClassName();
        String clase = cls != null ? cls.toString() : "";
        anotar(pkg, clase);
        if (isOverlay(pkg)) return;   // teclados y avisos del sistema no cambian nada
        ventana = pkg + "/" + clase;
        boolean inicioAjeno = STOCK_LAUNCHERS.contains(pkg) || otherHomes.contains(pkg + "/" + clase);
        String prev = previous;
        previous = pkg;
        if (acciones != null) {
            try {
                acciones.enPantalla(pkg);
            } catch (RuntimeException ignorado) {
                // solo informa al celular
            }
        }

        if (pkg.equals(getPackageName())) {
            onStockHome = false;
            handler.removeCallbacks(check);
            return;
        }

        onStockHome = inicioAjeno;
        if (onStockHome) {
            // Una búsqueda por voz que el inicio de Android TV muestre después del Asistente se deja,
            // y también lo que muestre justo después de que Umbral le pidió algo al Asistente.
            long ahora = SystemClock.uptimeMillis();
            if ((ASSISTANT.equals(prev) && clase.toLowerCase(Locale.ROOT).contains("search"))
                    || (ahora < asistenteHasta && esBusqueda(clase))) {
                onStockHome = false;
                return;
            }
            if (ahora < asistenteEspera) {
                handler.removeCallbacks(trasAsistente);
                handler.postDelayed(trasAsistente, asistenteEspera - ahora + 300);
                return;
            }
            // Cada vez que aparezca el inicio de Android TV se vuelve a Umbral, y se revisa
            // que haya quedado adelante por si Android lo tapó durante la animación.
            show(currentExtra(), false);
            retries = 0;
            handler.removeCallbacks(check);
            handler.postDelayed(check, CHECK_MS);
            return;
        }

        handler.removeCallbacks(check);
        if (Store.isLocked(this) && !allowed.contains(pkg)) {
            show(MainActivity.EXTRA_LOCK, false);
            return;
        }
        // La última app que se usó, para la tarjeta "Continuar" del menú.
        if (lanzables.contains(pkg) && !pkg.startsWith("com.android.tv.settings") && !pkg.equals(REMOTO_GOOGLE)) {
            try {
                Continuar.ultimaApp(this, pkg);
            } catch (RuntimeException ignorado) {
                // no es importante
            }
        }
    }

    /** Botón Inicio del control: abre Umbral. */
    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            int demora = (int) Math.min(9999, SystemClock.uptimeMillis() - event.getEventTime());
            synchronized (demoras) {
                demoras[nDemoras++ % demoras.length] = demora;
            }
            if (acciones != null) acciones.llegoTecla(event.getKeyCode(), event.getEventTime());
            if (teclaEspecial(event.getKeyCode())) anotarTecla(event);
        } else if (event.getAction() == KeyEvent.ACTION_UP && acciones != null) {
            acciones.seSolto(event.getKeyCode(), event.getEventTime(), event.getEventTime() - event.getDownTime());
        }
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            show(currentExtra(), true);
        }
        return true;
    }

    @Override
    public void onInterrupt() {
        // nada que interrumpir
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(check);
        handler.removeCallbacks(trasAsistente);
        handler.removeCallbacks(revisar);
        handler.removeCallbacks(appsNuevas);
        if (acciones != null) {
            acciones.detener();
            acciones = null;
        }
        if (registered) {
            for (BroadcastReceiver r : new BroadcastReceiver[]{screen, paquetes}) {
                try {
                    unregisterReceiver(r);
                } catch (IllegalArgumentException ignored) {
                    // ya no estaba
                }
            }
            registered = false;
        }
        super.onDestroy();
    }

    /* ---------- para el control desde el celular (se llaman desde otros hilos) ---------- */

    void irAlInicio() {
        if (MainActivity.alInicio()) return;
        handler.postAtFrontOfQueue(() -> show(currentExtra(), true));
    }

    /**
     * Configuración de Umbral TV: dentro del menú si Umbral está en pantalla; si no, encima de lo que se
     * esté viendo (PanelActivity). pantalla: "", "wifi", "bt"…
     */
    void abrirAjustes(String pantalla) {
        handler.post(() -> {
            if (Store.isLocked(this)) {
                show(MainActivity.EXTRA_LOCK, true);
                return;
            }
            String p = pantalla == null ? "" : pantalla;
            if (MainActivity.visible) {
                MainActivity.ejecutar("umbral.ajustes(" + org.json.JSONObject.quote(p) + ")");
                return;
            }
            Intent i = new Intent(this, PanelActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(PanelActivity.EXTRA_PANTALLA, p);
            try {
                startActivity(i);
            } catch (RuntimeException ignored) {
                // no se pudo abrir encima: queda el menú
                show(currentExtra(), true);
            }
        });
    }

    void mostrarBloqueo() {
        handler.post(() -> show(MainActivity.EXTRA_LOCK, true));
    }

    void mostrarAfk() {
        handler.post(() -> {
            show(currentExtra(), true);
            handler.postDelayed(() -> MainActivity.ejecutar("umbral.afk()"), 700);
            handler.postDelayed(() -> MainActivity.ejecutar("umbral.afk()"), 1600);
        });
    }

    private String currentExtra() {
        return Store.isLocked(this) ? MainActivity.EXTRA_LOCK : MainActivity.EXTRA_HOME;
    }

    private void show(String extra, boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && (MainActivity.visible || now - lastShown < MIN_GAP_MS)) return;
        lastShown = now;
        // Si Umbral es el inicio predeterminado se abre como inicio: así Android vuelve solo a
        // Umbral cuando se cierra una app. Si no, se abre directo.
        Intent i = isDefaultHome(this)
                ? new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                : new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(extra, true);
        try {
            startActivity(i);
        } catch (RuntimeException ignored) {
            // si no se pudo abrir, lo reintenta la revisión
        }
    }

    private static boolean esBusqueda(String clase) {
        String c = clase.toLowerCase(Locale.ROOT);
        return c.contains("search") || c.contains("assist") || c.contains("voice") || c.contains("result")
                || c.contains("katniss");
    }

    /**
     * Teclas de funciones del control (Asistente, Buscar, Netflix, Guía, colores…), para saber qué manda el botón del
     * Asistente. Nunca las de escribir (letras, números, símbolos), ni las flechas, Atrás o el volumen.
     */
    private static boolean teclaEspecial(int k) {
        if (k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) return false;
        if (k >= KeyEvent.KEYCODE_A && k <= KeyEvent.KEYCODE_Z) return false;
        if (k >= KeyEvent.KEYCODE_COMMA && k <= KeyEvent.KEYCODE_AT) return false;   // símbolos, espacio, Enter, borrar
        if (k >= KeyEvent.KEYCODE_NUMPAD_0 && k <= KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN) return false;
        if (k >= KeyEvent.KEYCODE_DPAD_UP && k <= KeyEvent.KEYCODE_DPAD_CENTER) return false;
        switch (k) {
            case KeyEvent.KEYCODE_STAR:
            case KeyEvent.KEYCODE_POUND:
            case KeyEvent.KEYCODE_PLUS:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return false;
            default:
                return true;
        }
    }

    private void anotarTecla(KeyEvent e) {
        String linea = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + " "
                + KeyEvent.keyCodeToString(e.getKeyCode()) + " (control " + e.getDeviceId() + ", código " + e.getScanCode() + ")";
        synchronized (teclas) {
            teclas.addLast(linea);
            while (teclas.size() > 10) teclas.removeFirst();
        }
    }

    private void anotar(String pkg, String clase) {
        synchronized (ventanas) {
            ventanas.addLast(new Object[]{System.currentTimeMillis(), pkg + "/" + clase});
            while (ventanas.size() > 14) ventanas.removeFirst();
        }
    }

    /* ---------- Asistente de Google (lo pide el celular) ---------- */

    /** Umbral va a pedirle algo al Asistente: por un rato no se tapa con Umbral lo que la tele muestre para eso. */
    void permitirAsistente() {
        long ahora = SystemClock.uptimeMillis();
        asistenteHasta = ahora + ASISTENTE_MS;
        asistenteEspera = ahora + ASISTENTE_ESPERA_MS;
    }

    /** Últimas teclas especiales del control, con la hora. */
    List<String> ultimasTeclas() {
        synchronized (teclas) {
            return new ArrayList<>(teclas);
        }
    }

    /** "paquete/clase" de lo que se ve ahora en la tele. */
    String ventanaActual() {
        return ventana;
    }

    /** Últimos cambios de ventana, con la hora. */
    List<String> ultimasVentanas() {
        SimpleDateFormat hora = new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT);
        List<String> l = new ArrayList<>();
        synchronized (ventanas) {
            for (Object[] v : ventanas) l.add(hora.format(new Date((Long) v[0])) + " " + v[1]);
        }
        return l;
    }

    /** Lo que demoran las teclas de la tele en llegar a este servicio: la del medio y la peor. "" si no hay ninguna. */
    String demoraTeclas() {
        int[] d;
        synchronized (demoras) {
            d = Arrays.copyOf(demoras, Math.min(nDemoras, demoras.length));
        }
        if (d.length == 0) return "";
        Arrays.sort(d);
        return d[d.length / 2] + " ms (peor " + d[d.length - 1] + ")";
    }

    /** Inicios de Google instalados y si están activos (para el diagnóstico). */
    String iniciosDeGoogle() {
        PackageManager pm = getPackageManager();
        StringBuilder b = new StringBuilder();
        for (String pkg : STOCK_LAUNCHERS) {
            try {
                boolean activo = pm.getApplicationInfo(pkg, 0).enabled;
                if (b.length() > 0) b.append(", ");
                b.append(pkg).append(activo ? " (activo)" : " (desactivado)");
            } catch (PackageManager.NameNotFoundException ignorado) {
                // no está
            }
        }
        return b.length() == 0 ? "ninguno" : b.toString();
    }

    private boolean isOverlay(String pkg) {
        return "android".equals(pkg) || "com.android.systemui".equals(pkg) || keyboards.contains(pkg);
    }

    /** Lo mismo que refresh(), sin hacer esperar a la pantalla ni a las teclas: le pregunta a Android por todas las apps. */
    private void refrescarLuego() {
        Thread t = new Thread(() -> {
            try {
                refresh();
            } catch (RuntimeException ignorado) {
                // queda lo que se sabía
            }
        }, "umbral-refrescar");
        t.setDaemon(true);
        t.start();
    }

    /** Recalcula qué otros inicios hay instalados y qué ventanas se permiten sobre el bloqueo. */
    private synchronized void refresh() {
        PackageManager pm = getPackageManager();

        // Apps que se abren desde la lista de apps (como "TV" o las entradas HDMI de algunas
        // marcas): aunque también se declaren como inicio, no se reemplazan.
        Set<String> launchable = new HashSet<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) launchable.add(ri.activityInfo.packageName);
        }
        lanzables = launchable;

        Set<String> inicios = new HashSet<>();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : pm.queryIntentActivities(home, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai.packageName.equals(getPackageName()) || launchable.contains(ai.packageName)) continue;
            String cls = ai.targetActivity != null ? ai.targetActivity : ai.name;
            inicios.add(ai.packageName + "/" + cls);
        }
        otherHomes = inicios;

        Set<String> teclados = new HashSet<>();
        String ime = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        ComponentName imeName = ime != null ? ComponentName.unflattenFromString(ime) : null;
        if (imeName != null) teclados.add(imeName.getPackageName());
        keyboards = teclados;

        Set<String> permitidas = new HashSet<>(ALWAYS_ALLOWED);
        permitidas.addAll(teclados);
        permitidas.add(getPackageName());
        allowed = permitidas;
    }

    /** ¿Está activado este servicio en Ajustes > Accesibilidad? */
    static boolean isEnabled(Context c) {
        String list = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(list)) return false;
        ComponentName me = new ComponentName(c, UmbralService.class);
        for (String s : list.split(":")) {
            if (me.equals(ComponentName.unflattenFromString(s))) return true;
        }
        return false;
    }

    /** ¿Android abre Umbral cuando va al inicio (botón Inicio, al cerrar una app, al prender)? */
    static boolean isDefaultHome(Context c) {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = c.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && c.getPackageName().equals(ri.activityInfo.packageName);
    }
}

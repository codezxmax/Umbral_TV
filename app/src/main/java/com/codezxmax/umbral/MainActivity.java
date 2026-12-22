package com.codezxmax.umbral;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.bluetooth.BluetoothAdapter;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.lang.ref.WeakReference;

/**
 * Pantalla de Umbral TV (inicio de sesión + menú). También se declara como pantalla de inicio
 * del TV. La interfaz es la página de assets/web, servida dentro de la app (sin internet).
 */
public class MainActivity extends Activity {

    static final String EXTRA_LOCK = "umbral.lock";
    static final String EXTRA_HOME = "umbral.home";

    /** Dominio reservado por Android para contenido local de un WebView; nunca sale a la red. */
    private static final String HOST = Recursos.HOST;
    private static final int BACKGROUND = 0xFF070A1D;

    /** true mientras Umbral está en primer plano. */
    static volatile boolean visible;
    /** true mientras el panel de configuración muestra el teclado (lo escrito en el celular va ahí). */
    static volatile boolean tecladoPanel;
    private static final int PEDIR_INICIO = 7;
    private static final int PEDIR_PERMISOS = 8;

    private static WeakReference<MainActivity> actual = new WeakReference<>(null);

    /** Cuánto demora la interfaz en dibujar cada movimiento, según la página ("" si todavía no se sabe). */
    static volatile String ritmo = "";
    /** Para las teclas del celular: no esperan el turno del próximo cuadro. */
    private static final Handler TECLAS = Build.VERSION.SDK_INT >= 28
            ? Handler.createAsync(Looper.getMainLooper()) : new Handler(Looper.getMainLooper());

    private WebView web;
    private boolean ready;
    /** La ventana de Umbral recibe las teclas (no hay un aviso, un diálogo ni el Asistente encima). */
    private volatile boolean conFoco;
    private long apretadaDesde;
    private long ultimaSenal;
    /** En el panel: Android puso una ventana suya encima (permisos, Bluetooth, desinstalar) y se vuelve al panel. */
    private volatile boolean esperandoVentana;

    /** Ejecuta código en la página si Umbral TV está en pantalla. Se puede llamar desde cualquier hilo. */
    static void ejecutar(String codigo) {
        MainActivity a = actual.get();
        if (a != null && visible) a.js(codigo);
    }

    /**
     * Una tecla del control del celular, directo a la interfaz de Umbral TV: es lo más rápido, porque no pasa por el
     * servicio de Google ni por el sistema. false si Umbral no está recibiendo las teclas.
     */
    static boolean tecla(int codigo) {
        return apretar(codigo, 0) && soltar(codigo);
    }

    /** La deja apretada; vez cuenta las repeticiones (0 = recién apretada). */
    static boolean apretar(int codigo, int vez) {
        MainActivity a = actual.get();
        if (a == null || !visible || !a.conFoco) return false;
        TECLAS.post(() -> a.despachar(codigo, KeyEvent.ACTION_DOWN, vez));
        return true;
    }

    static boolean soltar(int codigo) {
        MainActivity a = actual.get();
        if (a == null) return false;
        TECLAS.post(() -> a.despachar(codigo, KeyEvent.ACTION_UP, 0));
        return true;
    }

    /** Botón Inicio con Umbral ya en pantalla: vuelve arriba sin abrirlo de nuevo. false si hay que abrirlo. */
    static boolean alInicio() {
        MainActivity a = actual.get();
        if (a == null || !visible || !a.conFoco || a.esPanel()) return false;
        a.js("umbral.sync()");
        a.js("umbral.home()");
        return true;
    }

    private void despachar(int codigo, int accion, int vez) {
        if (web == null) return;
        long ahora = SystemClock.uptimeMillis();
        if (accion == KeyEvent.ACTION_DOWN && vez == 0) {
            apretadaDesde = ahora;
            hayAlguien(ahora);
        }
        if (codigo == KeyEvent.KEYCODE_BACK) {
            if (accion == KeyEvent.ACTION_UP) js("umbral.back()");
            return;
        }
        web.dispatchKeyEvent(new KeyEvent(apretadaDesde, ahora, accion, codigo, vez, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
    }

    /**
     * Android no ve estas teclas, así que podría creer que no hay nadie y mostrar el protector o apagar la tele. Al
     * mantener la pantalla prendida un momento y soltarla, su cuenta empieza de nuevo.
     */
    private void hayAlguien(long ahora) {
        if (ahora - ultimaSenal < 30_000) return;
        ultimaSenal = ahora;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TECLAS.postDelayed(() -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON), 2000);
    }

    @Override
    public void onWindowFocusChanged(boolean foco) {
        super.onWindowFocusChanged(foco);
        conFoco = foco;
    }

    /** Si hay versión nueva: la instala sin preguntar o, si esta tele no lo permite, abre la ventana en el menú. */
    static void autoActualizar() {
        MainActivity a = actual.get();
        if (a != null) a.runOnUiThread(a::intentarActualizar);
    }

    private void intentarActualizar() {
        if (Updater.pending(this) == null) return;
        Updater.autoInstalar(this);   // sin preguntar, si esta tele lo permite
        if (!visible || esPanel() || Store.isLocked(this) || Updater.sinVentana(this) || !Updater.autoPermitida(this)) return;
        // Ventana de Android (una vez por versión; si se cancela, queda el botón del menú).
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) return;
        Updater.marcarAuto(this);
        js("umbral.actualizandoSola()");
        Updater.install(this, message -> js("umbral.updateFailed(" + JSONObject.quote(message) + ")"));
    }

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Store.lock(c);
            if (esPanel()) {
                finish();
                return;
            }
            js("umbral.sync()");
        }
    };

    /** PanelActivity la cambia: la configuración encima de lo que se esté viendo. */
    boolean esPanel() {
        return false;
    }

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Apps.clearCache();
            js("umbral.reloadApps()");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        actual = new WeakReference<>(this);
        Store.init(this);
        if (Acciones.activa() == null) Apps.clearCache();   // sin el servicio, nadie avisó si cambiaron las apps
        getWindow().getDecorView().setBackgroundColor(esPanel() ? Color.TRANSPARENT : BACKGROUND);
        createWebView();

        register(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        register(packages, pf);
    }

    private void createWebView() {
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);   // chrome://inspect desde el PC
        }
        web = new WebView(this);
        web.setBackgroundColor(esPanel() ? Color.TRANSPARENT : BACKGROUND);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setTextZoom(100);
        s.setMediaPlaybackRequiresUserGesture(true);

        web.addJavascriptInterface(new Bridge(this), "Umbral");
        web.setWebViewClient(new Client());
        setContentView(web);
        web.requestFocus();
        ready = false;
        web.loadUrl("https://" + HOST + "/index.html" + (esPanel() ? "?panel" : ""));
    }

    private void register(BroadcastReceiver r, IntentFilter f) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(r, f);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (esPanel()) {
            js("umbral.ajustes(" + JSONObject.quote(pantallaPanel()) + ")");
            return;
        }
        boolean homeKey = intent.getBooleanExtra(EXTRA_HOME, false)
                || (Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_HOME));
        js("umbral.sync()");
        if (homeKey) js("umbral.home()");
    }

    @Override
    protected void onResume() {
        super.onResume();
        actual = new WeakReference<>(this);
        visible = true;
        esperandoVentana = false;
        js("umbral.sync()");
        intentarActualizar();
        Updater.check(this, false, () -> runOnUiThread(() -> {
            js("umbral.sync()");
            intentarActualizar();
        }));
    }

    @Override
    protected void onPause() {
        visible = false;
        tecladoPanel = false;
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // La configuración encima de otra app no queda escondida: si se pasó a otra cosa, se cierra.
        if (esPanel() && !esperandoVentana && !isFinishing()) finish();
    }

    @Override
    protected void onDestroy() {
        if (actual.get() == this) actual.clear();
        unregister(screenOff);
        unregister(packages);
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private void unregister(BroadcastReceiver r) {
        try {
            unregisterReceiver(r);
        } catch (IllegalArgumentException ignored) {
            // no estaba registrado
        }
    }

    /** Atrás nunca cierra Umbral: se la pasamos a la interfaz (borra un número, vuelve arriba...). */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP) js("umbral.back()");
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** Ejecuta código en la página (si ya cargó). Se puede llamar desde cualquier hilo. */
    void js(final String code) {
        runOnUiThread(() -> {
            if (web != null && ready) web.evaluateJavascript("window.umbral && " + code + ";", null);
        });
    }

    /* ---------- acciones pedidas por la interfaz ---------- */

    boolean launchApp(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        return i != null && start(i);
    }

    boolean openInput(String inputId) {
        Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
        return start(new Intent(Intent.ACTION_VIEW, uri));
    }

    void openSystemScreen(String action) {
        if (!start(new Intent(action)) && !Settings.ACTION_SETTINGS.equals(action)) {
            start(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    /** Búsqueda de la tele: la del Asistente, o la búsqueda global de Android. */
    boolean openSearch() {
        return start(new Intent(Intent.ACTION_ASSIST))
                || start(new Intent(android.app.SearchManager.INTENT_ACTION_GLOBAL_SEARCH));
    }

    /**
     * Pide a Android que Umbral sea el inicio predeterminado. Muchas teles no tienen esa pantalla;
     * entonces la página explica que basta con abrir instalar.bat de nuevo.
     */
    void fixHome() {
        runOnUiThread(() -> {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager roles = getSystemService(RoleManager.class);
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)
                        && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                    try {
                        startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), PEDIR_INICIO);
                        return;
                    } catch (ActivityNotFoundException ignored) {
                        // la tele no tiene esa pantalla
                    }
                }
            }
            if (!start(new Intent(Settings.ACTION_HOME_SETTINGS))) js("umbral.homeHelp()");
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PEDIR_INICIO) return;
        js("umbral.sync()");
        if (!UmbralService.isDefaultHome(this)) js("umbral.homeHelp()");
    }

    void checkUpdate() {
        Updater.check(this, true, () -> js("umbral.updateChecked()"));
    }

    String installUpdate() {
        if (Updater.pending(this) == null) return "nada";
        if (Updater.instalando(this)) return "ocupado";
        Updater.autoInstalar(this);   // sin preguntar, si esta tele lo permite
        if (Updater.busy) return "ok";
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            // Android pide autorizar a Umbral para instalar apps (instalar.bat ya lo deja listo).
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
            if (!start(i)) start(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            return "permiso";
        }
        boolean started = Updater.install(this,
                message -> js("umbral.updateFailed(" + JSONObject.quote(message) + ")"));
        return started ? "ok" : "ocupado";
    }

    /* ---------- configuración ---------- */

    /** Pantalla con la que se pidió abrir el panel ("" = inicio de la configuración). */
    String pantallaPanel() {
        String p = getIntent() != null ? getIntent().getStringExtra(PanelActivity.EXTRA_PANTALLA) : null;
        return p == null ? "" : p;
    }

    /** Bloquear desde el panel: en vez de lo que se veía aparece el inicio de sesión de Umbral. */
    void mostrarBloqueo() {
        runOnUiThread(() -> {
            start(new Intent(this, MainActivity.class).putExtra(EXTRA_LOCK, true));
            finish();
        });
    }

    /** Atrás en el inicio de la configuración: si está encima de otra app, se cierra y vuelve a ella. */
    void cerrarPanel() {
        if (esPanel()) runOnUiThread(this::finish);
    }

    /** Pantallas de los ajustes de Android que la configuración de Umbral no reemplaza. */
    boolean abrirAjusteAndroid(String cual) {
        String c = cual == null ? "" : cual;
        Intent i;
        if (c.startsWith("app:")) {
            i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.substring(4)));
        } else {
            String accion;
            switch (c) {
                case "wifi": accion = Settings.ACTION_WIFI_SETTINGS; break;
                case "bt": accion = Settings.ACTION_BLUETOOTH_SETTINGS; break;
                case "pantalla": accion = Settings.ACTION_DISPLAY_SETTINGS; break;
                case "sonido": accion = Settings.ACTION_SOUND_SETTINGS; break;
                case "fecha": accion = Settings.ACTION_DATE_SETTINGS; break;
                case "ubicacion": accion = Settings.ACTION_LOCATION_SOURCE_SETTINGS; break;
                case "apps": accion = Settings.ACTION_APPLICATION_SETTINGS; break;
                case "almacenamiento": accion = Settings.ACTION_INTERNAL_STORAGE_SETTINGS; break;
                default: accion = Settings.ACTION_SETTINGS; break;
            }
            i = new Intent(accion);
        }
        return start(i) || start(new Intent(Settings.ACTION_SETTINGS));
    }

    /** Android pregunta si se desinstala (ventana del sistema). */
    boolean desinstalar(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.equals(getPackageName())) return false;
        esperandoVentana = true;
        return start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg)));
    }

    void pedirPermisos(String[] permisos) {
        esperandoVentana = true;
        runOnUiThread(() -> requestPermissions(permisos, PEDIR_PERMISOS));
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permisos, int[] resultados) {
        super.onRequestPermissionsResult(request, permisos, resultados);
        if (request == PEDIR_PERMISOS) js("umbral.ajustesRefrescar()");
    }

    /** Desde Android 13 una app no puede prender el Bluetooth: se lo pide a Android con su ventana. */
    void pedirEncenderBluetooth() {
        esperandoVentana = true;
        runOnUiThread(() -> {
            if (!start(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))) {
                esperandoVentana = false;
                abrirAjusteAndroid("bt");
            }
        });
    }

    private boolean start(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    void editName() {
        runOnUiThread(() -> {
            final EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            input.setText(Store.name(this));
            input.setSelection(input.getText().length());

            int pad = Math.round(24 * getResources().getDisplayMetrics().density);
            FrameLayout box = new FrameLayout(this);
            box.setPadding(pad, pad / 2, pad, 0);
            box.addView(input);

            AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Tu nombre")
                    .setView(box)
                    .setPositiveButton("Guardar", (d, which) -> {
                        Store.setName(this, input.getText().toString());
                        js("umbral.sync()");
                    })
                    .setNegativeButton("Cancelar", null)
                    .create();
            Window w = dialog.getWindow();
            if (w != null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            dialog.show();
            input.requestFocus();
        });
    }

    /* ---------- servir la interfaz desde assets ---------- */

    private final class Client extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return !HOST.equals(request.getUrl().getHost());   // no se navega a ningún otro sitio
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            return Recursos.servir(MainActivity.this, request.getUrl());
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            ready = true;
            js("umbral.sync()");
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // El motor web se cayó (por ejemplo, por falta de memoria): se arma de nuevo.
            ViewGroup parent = (ViewGroup) view.getParent();
            if (parent != null) parent.removeView(view);
            view.destroy();
            if (view == web) {
                web = null;
                createWebView();
            }
            return true;
        }
    }
}

package com.codezxmax.umbral;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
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
    private static final int PEDIR_INICIO = 7;

    private static WeakReference<MainActivity> actual = new WeakReference<>(null);

    private WebView web;
    private boolean ready;

    /** Ejecuta código en la página si Umbral TV está en pantalla. Se puede llamar desde cualquier hilo. */
    static void ejecutar(String codigo) {
        MainActivity a = actual.get();
        if (a != null && visible) a.js(codigo);
    }

    /** Una tecla del control del celular para la interfaz de Umbral TV. false si no está en pantalla. */
    static boolean tecla(int codigo) {
        MainActivity a = actual.get();
        if (a == null || !visible) return false;
        a.runOnUiThread(() -> {
            if (a.web == null) return;
            long t = SystemClock.uptimeMillis();
            a.web.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, codigo, 0));
            a.web.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, codigo, 0));
        });
        return true;
    }

    /** Si hay versión nueva: la instala sin preguntar o, si esta tele no lo permite, abre la ventana en el menú. */
    static void autoActualizar() {
        MainActivity a = actual.get();
        if (a != null) a.runOnUiThread(a::intentarActualizar);
    }

    private void intentarActualizar() {
        if (Updater.pending(this) == null) return;
        Updater.autoInstalar(this);   // sin preguntar, si esta tele lo permite
        if (!visible || Store.isLocked(this) || Updater.sinVentana(this) || !Updater.autoPermitida(this)) return;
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
            js("umbral.sync()");
        }
    };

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
        getWindow().getDecorView().setBackgroundColor(BACKGROUND);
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
        web.setBackgroundColor(BACKGROUND);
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
        web.loadUrl("https://" + HOST + "/index.html");
    }

    private void register(BroadcastReceiver r, IntentFilter f) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(r, f);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        boolean homeKey = intent.getBooleanExtra(EXTRA_HOME, false)
                || (Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_HOME));
        js("umbral.sync()");
        if (homeKey) js("umbral.home()");
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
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
        super.onPause();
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

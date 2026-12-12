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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;

/**
 * Pantalla de Umbral (inicio de sesión + menú). También se declara como pantalla de inicio
 * del TV. La interfaz es la página de assets/web, servida dentro de la app (sin internet).
 */
public class MainActivity extends Activity {

    static final String EXTRA_LOCK = "umbral.lock";
    static final String EXTRA_HOME = "umbral.home";

    /** Dominio reservado por Android para contenido local de un WebView; nunca sale a la red. */
    private static final String HOST = "appassets.androidplatform.net";
    private static final int BACKGROUND = 0xFF111214;

    /** true mientras Umbral está en primer plano. */
    static volatile boolean visible;
    private static final int PEDIR_INICIO = 7;

    private WebView web;
    private boolean ready;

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
        Updater.check(this, false, () -> js("umbral.sync()"));
    }

    @Override
    protected void onPause() {
        visible = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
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
        start(new Intent(action));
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
            return serve(request.getUrl());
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

    private WebResourceResponse serve(Uri uri) {
        if (!HOST.equals(uri.getHost())) return status(403, "Forbidden");
        String path = uri.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) path = "/index.html";
        if (path.startsWith("/banner/")) return png(Apps.image(this, path.substring(8), true));
        if (path.startsWith("/icon/")) return png(Apps.image(this, path.substring(6), false));
        if (path.contains("..")) return status(404, "Not Found");
        String asset = "web" + path;
        try {
            return new WebResourceResponse(mime(asset), "utf-8", getAssets().open(asset));
        } catch (IOException e) {
            return status(404, "Not Found");
        }
    }

    private static WebResourceResponse png(byte[] data) {
        if (data == null) return status(404, "Not Found");
        return new WebResourceResponse("image/png", null, new ByteArrayInputStream(data));
    }

    private static WebResourceResponse status(int code, String reason) {
        return new WebResourceResponse("text/plain", "utf-8", code, reason,
                new HashMap<>(), new ByteArrayInputStream(new byte[0]));
    }

    private static String mime(String name) {
        if (name.endsWith(".html")) return "text/html";
        if (name.endsWith(".css")) return "text/css";
        if (name.endsWith(".js")) return "application/javascript";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }
}

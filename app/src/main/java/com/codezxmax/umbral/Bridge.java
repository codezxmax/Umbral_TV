package com.codezxmax.umbral;

import android.provider.Settings;
import android.webkit.JavascriptInterface;

import org.json.JSONException;
import org.json.JSONObject;

/** Lo que la interfaz web puede pedirle a Android, como window.Umbral.metodo(). */
public final class Bridge {

    private final MainActivity activity;

    Bridge(MainActivity activity) {
        this.activity = activity;
    }

    @JavascriptInterface
    public String state() {
        JSONObject o = new JSONObject();
        try {
            o.put("name", Store.name(activity));
            o.put("locked", Store.isLocked(activity));
            o.put("pinLength", Store.pinLength(activity));
            o.put("pinDefault", Store.pinIsDefault(activity));
            o.put("service", UmbralService.isEnabled(activity));
            o.put("home", UmbralService.isDefaultHome(activity));
            o.put("afk", Store.afkMinutos(activity));
            o.put("version", Updater.currentName(activity));
            JSONObject update = Updater.pending(activity);
            if (update != null) o.put("update", update);
        } catch (JSONException ignored) {
            // no pasa con estos valores
        }
        return o.toString();
    }

    @JavascriptInterface
    public int tryPin(String pin) {
        return Store.tryPin(activity, pin);
    }

    @JavascriptInterface
    public boolean checkPin(String pin) {
        return Store.checkPin(activity, pin);
    }

    @JavascriptInterface
    public boolean changePin(String current, String next) {
        return Store.changePin(activity, current, next);
    }

    @JavascriptInterface
    public void lock() {
        Store.lock(activity);
        if (activity.esPanel()) activity.mostrarBloqueo();   // encima de otra app: aparece el PIN de Umbral
    }

    @JavascriptInterface
    public String apps() {
        return Apps.lista(activity);
    }

    @JavascriptInterface
    public String inputs() {
        return Apps.inputs(activity).toString();
    }

    @JavascriptInterface
    public boolean launch(String pkg) {
        return !Store.isLocked(activity) && activity.launchApp(pkg);
    }

    @JavascriptInterface
    public boolean openInput(String id) {
        return !Store.isLocked(activity) && activity.openInput(id);
    }

    @JavascriptInterface
    public void openSettings() {
        if (!Store.isLocked(activity)) activity.openSystemScreen(Settings.ACTION_SETTINGS);
    }

    @JavascriptInterface
    public void openNetwork() {
        if (!Store.isLocked(activity)) activity.openSystemScreen(Settings.ACTION_WIFI_SETTINGS);
    }

    /** Búsqueda de Android TV (la del Asistente); si no hay, los ajustes de búsqueda no existen y no pasa nada. */
    @JavascriptInterface
    public boolean openSearch() {
        return !Store.isLocked(activity) && activity.openSearch();
    }

    /** Tarjeta "Continuar viendo": lo último que se reprodujo o la última app, o "null". */
    @JavascriptInterface
    public String continuar() {
        return Store.isLocked(activity) ? "null" : Continuar.json(activity);
    }

    /** Botón "Reproducir" de la tarjeta. */
    @JavascriptInterface
    public boolean reanudar(String pkg) {
        return !Store.isLocked(activity) && Continuar.reanudar(activity, pkg);
    }

    @JavascriptInterface
    public void openAccessibility() {
        if (!Store.isLocked(activity)) activity.openSystemScreen(Settings.ACTION_ACCESSIBILITY_SETTINGS);
    }

    /** La página cuenta cuánto demora en dibujar cada movimiento, y si tuvo que pasar al modo liviano. */
    @JavascriptInterface
    public void ritmo(int ms, boolean liviano) {
        MainActivity.ritmo = ms + " ms por movimiento" + (liviano ? " (modo liviano)" : "");
    }

    /** Clima guardado (Open-Meteo), o "null". */
    @JavascriptInterface
    public String clima() {
        return Clima.json(activity);
    }

    /** Fotos del modo AFK guardadas en la tele. */
    @JavascriptInterface
    public String fondos() {
        return Fondos.json(activity);
    }

    /** Dirección del QR y estado del control desde el celular. */
    @JavascriptInterface
    public String remoto() {
        Acciones a = Acciones.activa();
        return a != null ? a.infoParaTele()
                : "{\"error\":\"El control desde el celular funciona con el servicio de Umbral TV activo (Accesibilidad).\"}";
    }

    /** Código nuevo para el QR: desconecta a los celulares que tenían el anterior. */
    @JavascriptInterface
    public void nuevoToken() {
        Acciones a = Acciones.activa();
        if (a != null && !Store.isLocked(activity)) a.nuevoToken();
    }

    /** Pide dejar a Umbral como inicio predeterminado (o explica cómo hacerlo). */
    @JavascriptInterface
    public void fixHome() {
        if (!Store.isLocked(activity)) activity.fixHome();
    }

    @JavascriptInterface
    public void editName() {
        if (!Store.isLocked(activity)) activity.editName();
    }

    /** Busca una versión nueva ahora; al terminar llama a umbral.updateChecked() en la página. */
    @JavascriptInterface
    public void checkUpdate() {
        if (!Store.isLocked(activity)) activity.checkUpdate();
    }

    /** "ok" (descargando), "permiso" (falta autorizar instalar apps), "ocupado" o "nada". */
    @JavascriptInterface
    public String installUpdate() {
        return Store.isLocked(activity) ? "nada" : activity.installUpdate();
    }

    /* ---------- Configuración (panel de ajustes) ---------- */

    private boolean libre() {
        return !Store.isLocked(activity);
    }

    /** Resumen: Wi-Fi, Bluetooth, volumen, espacio, animaciones y datos de la tele. */
    @JavascriptInterface
    public String ajustes() {
        return Ajustes.estado(activity);
    }

    /** Pantalla con la que se abrió el panel sobre otra app ("" = el inicio de la configuración). */
    @JavascriptInterface
    public String panel() {
        return activity.pantallaPanel();
    }

    @JavascriptInterface
    public void cerrarPanel() {
        activity.cerrarPanel();
    }

    /** La página avisa si el teclado de la contraseña está en pantalla: lo que se escriba en el celular va ahí. */
    @JavascriptInterface
    public void tecladoActivo(boolean activo) {
        MainActivity.tecladoPanel = activo;
    }

    @JavascriptInterface
    public String wifiRedes() {
        return libre() ? Ajustes.wifiRedes(activity) : "[]";
    }

    @JavascriptInterface
    public String wifiBuscar() {
        return libre() ? Ajustes.wifiBuscar(activity) : "no";
    }

    @JavascriptInterface
    public String wifiConectar(String ssid, String seguridad, String clave) {
        return libre() ? Ajustes.wifiConectar(activity, ssid, seguridad, clave) : "no";
    }

    @JavascriptInterface
    public String wifiEncender(boolean on) {
        return libre() ? Ajustes.wifiEncender(activity, on) : "no";
    }

    @JavascriptInterface
    public String btBuscar(boolean on) {
        return libre() ? Ajustes.btBuscar(activity, on) : "no";
    }

    @JavascriptInterface
    public boolean btVincular(String mac) {
        return libre() && Ajustes.btVincular(activity, mac);
    }

    @JavascriptInterface
    public String btOlvidar(String mac) {
        return libre() ? Ajustes.btOlvidar(activity, mac) : "no";
    }

    @JavascriptInterface
    public String btEncender(boolean on) {
        if (!libre()) return "no";
        String r = Ajustes.btEncender(activity, on);
        if ("dialogo".equals(r)) activity.pedirEncenderBluetooth();
        return r;
    }

    /** cambio: 1 sube, -1 baja, 2 silencia o quita el silencio, 0 solo lee. */
    @JavascriptInterface
    public String volumen(int cambio) {
        try {
            return Ajustes.volumen(activity, libre() ? cambio : 0).toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    /** Escala de las animaciones de toda la tele: "0", "0.5" o "1" (con el control por depuración). */
    @JavascriptInterface
    public boolean animaciones(String escala) {
        Acciones a = Acciones.activa();
        return libre() && a != null && a.cambiarAnimaciones(escala);
    }

    @JavascriptInterface
    public void setAfk(int minutos) {
        if (libre()) Store.setAfkMinutos(activity, minutos);
    }

    /** Abre una pantalla de los ajustes de Android: wifi, bt, pantalla, sonido, fecha, apps, app:paquete… */
    @JavascriptInterface
    public boolean ajusteAndroid(String cual) {
        return libre() && activity.abrirAjusteAndroid(cual);
    }

    @JavascriptInterface
    public boolean desinstalar(String pkg) {
        return libre() && activity.desinstalar(pkg);
    }

    @JavascriptInterface
    public boolean reiniciar() {
        return libre() && Ajustes.reiniciar();
    }

    /** "ok", "depuracion" (se dan solos) o "dialogo" (Android pregunta). tipo: "wifi" o "bt". */
    @JavascriptInterface
    public String pedirPermisos(String tipo) {
        return libre() ? Ajustes.pedirPermisos(activity, tipo) : "no";
    }

    @JavascriptInterface
    public String activarUbicacion() {
        return libre() ? Ajustes.activarUbicacion(activity) : "no";
    }
}

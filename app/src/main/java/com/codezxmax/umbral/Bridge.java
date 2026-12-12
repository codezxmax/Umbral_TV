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
    }

    @JavascriptInterface
    public String apps() {
        return Apps.list(activity).toString();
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
    public void openAccessibility() {
        if (!Store.isLocked(activity)) activity.openSystemScreen(Settings.ACTION_ACCESSIBILITY_SETTINGS);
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
}

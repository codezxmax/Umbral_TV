package com.codezxmax.umbral;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Servicio de accesibilidad de Umbral. Android lo arranca solo al prender el TV y:
 *  - muestra el inicio de sesión al encender y al volver del modo de espera,
 *  - hace que el botón Inicio del control abra Umbral en vez del inicio de Android TV,
 *  - mientras la sesión esté bloqueada, vuelve a Umbral si se abre otra app.
 * Se desactiva en Ajustes > Accesibilidad > Umbral.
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

    private final Set<String> otherHomes = new HashSet<>();   // "paquete/clase" de otros inicios
    private final Set<String> allowed = new HashSet<>();
    private final Set<String> keyboards = new HashSet<>();
    private String previous;
    private long lastShown;
    private boolean registered;

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                Store.lock(c);
                show(MainActivity.EXTRA_LOCK, true);   // queda lista para cuando se prenda
            } else {
                refresh();
                if (Store.isLocked(c)) show(MainActivity.EXTRA_LOCK, true);
            }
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
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen, f);
        registered = true;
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
        String prev = previous;
        if (!isOverlay(pkg)) previous = pkg;
        if (pkg.equals(getPackageName())) return;

        CharSequence cls = e.getClassName();
        boolean stockHome = STOCK_LAUNCHERS.contains(pkg)
                || (cls != null && otherHomes.contains(pkg + "/" + cls));
        // Se llegó al inicio de Android TV desde otra app (p. ej. con Atrás): mostrar Umbral.
        // Si viene del Asistente se deja, para no cortar los resultados de búsqueda por voz.
        if (stockHome && !pkg.equals(prev) && !ASSISTANT.equals(prev)) {
            show(Store.isLocked(this) ? MainActivity.EXTRA_LOCK : MainActivity.EXTRA_HOME, false);
            return;
        }
        if (Store.isLocked(this) && !allowed.contains(pkg)) {
            show(MainActivity.EXTRA_LOCK, false);
        }
    }

    /** Botón Inicio del control: abre Umbral. */
    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            show(Store.isLocked(this) ? MainActivity.EXTRA_LOCK : MainActivity.EXTRA_HOME, true);
        }
        return true;
    }

    @Override
    public void onInterrupt() {
        // nada que interrumpir
    }

    @Override
    public void onDestroy() {
        if (registered) {
            try {
                unregisterReceiver(screen);
            } catch (IllegalArgumentException ignored) {
                // ya no estaba
            }
            registered = false;
        }
        super.onDestroy();
    }

    private void show(String extra, boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && (MainActivity.visible || now - lastShown < MIN_GAP_MS)) return;
        lastShown = now;
        Intent i = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(extra, true);
        try {
            startActivity(i);
        } catch (RuntimeException ignored) {
            // si no se pudo abrir, no se insiste
        }
    }

    private boolean isOverlay(String pkg) {
        return "android".equals(pkg) || "com.android.systemui".equals(pkg) || keyboards.contains(pkg);
    }

    /** Recalcula qué otros inicios hay instalados y qué ventanas se permiten sobre el bloqueo. */
    private void refresh() {
        otherHomes.clear();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : getPackageManager().queryIntentActivities(home, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai.packageName.equals(getPackageName())) continue;
            String cls = ai.targetActivity != null ? ai.targetActivity : ai.name;
            otherHomes.add(ai.packageName + "/" + cls);
        }

        keyboards.clear();
        String ime = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        ComponentName imeName = ime != null ? ComponentName.unflattenFromString(ime) : null;
        if (imeName != null) keyboards.add(imeName.getPackageName());

        allowed.clear();
        allowed.addAll(ALWAYS_ALLOWED);
        allowed.addAll(keyboards);
        allowed.add(getPackageName());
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
}

package com.codezxmax.umbral;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Configuración de la tele desde Umbral TV: Wi-Fi, Bluetooth, volumen y datos del sistema.
 * Lo que Android deja hacer a una app se hace directo. Lo que no (conectar el Wi-Fi desde Android 10,
 * prender el Bluetooth desde Android 13, reiniciar) va por el control por depuración si está activo,
 * y si tampoco se puede, la página abre la pantalla de Android que corresponde.
 */
final class Ajustes {

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Map<String, JSONObject> CERCA = new ConcurrentHashMap<>();
    private static volatile boolean buscandoBt;
    private static BroadcastReceiver receptorBt;
    private static Method estaConectado;

    private Ajustes() {
    }

    /* ---------- resumen para el panel ---------- */

    static String estado(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("wifi", wifi(c));
            o.put("bt", bt(c));
            o.put("volumen", volumen(c, 0));
            o.put("almacenamiento", almacenamiento());
            o.put("animaciones", animaciones(c));
            o.put("depuracion", depuracion());
            o.put("conectar", modoConectar());
            o.put("android", Build.VERSION.RELEASE);
            o.put("sdk", Build.VERSION.SDK_INT);
            o.put("modelo", (Build.MANUFACTURER + " " + Build.MODEL).trim());
            o.put("afk", Store.afkMinutos(c));
        } catch (JSONException | RuntimeException ignorado) {
            // se manda lo que se alcanzó a leer
        }
        return o.toString();
    }

    private static boolean depuracion() {
        Acciones a = Acciones.activa();
        return a != null && a.depuracionLista();
    }

    /** Cómo se puede conectar a una red nueva: "directo" (Android 9 o antes), "depuracion" o "android". */
    static String modoConectar() {
        if (Build.VERSION.SDK_INT <= 28) return "directo";
        if (Build.VERSION.SDK_INT >= 30 && depuracion()) return "depuracion";
        return "android";
    }

    /* ---------- permisos ---------- */

    static boolean tiene(Context c, String permiso) {
        return c.checkSelfPermission(permiso) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean permisoWifi(Context c) {
        return tiene(c, Manifest.permission.ACCESS_FINE_LOCATION)
                || (Build.VERSION.SDK_INT < 29 && tiene(c, Manifest.permission.ACCESS_COARSE_LOCATION));
    }

    static boolean permisoBt(Context c) {
        return Build.VERSION.SDK_INT < 31 || tiene(c, Manifest.permission.BLUETOOTH_CONNECT);
    }

    static boolean permisoBtBuscar(Context c) {
        return Build.VERSION.SDK_INT >= 31 ? tiene(c, Manifest.permission.BLUETOOTH_SCAN) : permisoWifi(c);
    }

    static String[] permisos(String tipo) {
        if ("bt".equals(tipo)) {
            if (Build.VERSION.SDK_INT >= 31) {
                return new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN};
            }
            return new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
        }
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    /**
     * Pide los permisos que faltan: con el control por depuración se dan solos (pm grant); si no, Android
     * muestra su ventana. Devuelve "ok" (ya estaban), "depuracion" o "dialogo".
     */
    static String pedirPermisos(MainActivity act, String tipo) {
        List<String> faltan = new ArrayList<>();
        for (String p : permisos(tipo)) if (!tiene(act, p)) faltan.add(p);
        if (faltan.isEmpty()) return "ok";
        Acciones a = Acciones.activa();
        if (a != null && a.depuracionLista()) {
            StringBuilder cmd = new StringBuilder();
            for (String p : faltan) cmd.append("pm grant ").append(act.getPackageName()).append(' ').append(p).append(" 2>/dev/null; ");
            IO.execute(() -> {
                try {
                    a.comandoDepuracion(cmd.toString(), 10000);
                } catch (Exception ignorado) {
                    // queda la ventana de Android
                }
                refrescar();
            });
            return "depuracion";
        }
        act.pedirPermisos(faltan.toArray(new String[0]));
        return "dialogo";
    }

    /** Android 9 o más nuevo pide la ubicación encendida para mostrar las redes Wi-Fi cercanas. */
    static boolean ubicacionActiva(Context c) {
        if (Build.VERSION.SDK_INT >= 28) {
            LocationManager lm = c.getSystemService(LocationManager.class);
            return lm == null || lm.isLocationEnabled();
        }
        return Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.LOCATION_MODE, 0) != 0;
    }

    static String activarUbicacion(MainActivity act) {
        Acciones a = Acciones.activa();
        if (a != null && a.depuracionLista()) {
            IO.execute(() -> {
                try {
                    a.comandoDepuracion("cmd location set-location-enabled true 2>/dev/null || settings put secure location_mode 3", 8000);
                } catch (Exception ignorado) {
                    // queda la pantalla de Android
                }
                refrescar();
            });
            return "depuracion";
        }
        act.abrirAjusteAndroid("ubicacion");
        return "android";
    }

    /* ---------- Wi-Fi ---------- */

    private static WifiManager wifiManager(Context c) {
        return (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    /** "wifi", "cable", "otra" o "" según cómo sale a internet la tele. */
    static String transporte(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) return "";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "cable";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
            return "otra";
        } catch (RuntimeException e) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    static JSONObject wifi(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        WifiManager wm = wifiManager(c);
        o.put("disponible", wm != null);
        o.put("permiso", permisoWifi(c));
        o.put("ubicacion", ubicacionActiva(c));
        String t = transporte(c);
        o.put("red", t);
        o.put("ip", Red.ipLocal(c));
        if (wm == null) return o;
        o.put("on", wm.isWifiEnabled());
        WifiInfo wi = wm.getConnectionInfo();
        if (wi != null && wi.getSupplicantState() == SupplicantState.COMPLETED) {
            o.put("conectada", true);
            o.put("ssid", limpiarSsid(wi.getSSID()));
            o.put("nivel", nivel(wi.getRssi()));
            o.put("banda", banda(wi.getFrequency()));
        } else {
            o.put("conectada", false);
        }
        return o;
    }

    static String limpiarSsid(String s) {
        if (s == null || "<unknown ssid>".equals(s) || "0x".equals(s)) return "";
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) return s.substring(1, s.length() - 1);
        return s;
    }

    /** Señal de 0 a 4 rayas. */
    static int nivel(int rssi) {
        if (rssi >= -55) return 4;
        if (rssi >= -66) return 3;
        if (rssi >= -77) return 2;
        if (rssi >= -88) return 1;
        return 0;
    }

    static String banda(int mhz) {
        if (mhz >= 5925) return "6 GHz";
        if (mhz >= 4900) return "5 GHz";
        if (mhz >= 2400) return "2,4 GHz";
        return "";
    }

    static String seguridad(String capacidades) {
        String c = capacidades == null ? "" : capacidades.toUpperCase(Locale.ROOT);
        if (c.contains("EAP")) return "empresa";
        if (c.contains("SAE") && !c.contains("PSK")) return "wpa3";
        if (c.contains("PSK") || c.contains("WPA")) return "wpa";
        if (c.contains("WEP")) return "wep";
        if (c.contains("OWE")) return "owe";
        return "abierta";
    }

    /** Pide una búsqueda de redes. "ok", "permiso", "ubicacion" o "apagado". */
    @SuppressWarnings("deprecation")
    static String wifiBuscar(Context c) {
        if (!permisoWifi(c)) return "permiso";
        if (!ubicacionActiva(c)) return "ubicacion";
        WifiManager wm = wifiManager(c);
        if (wm == null || !wm.isWifiEnabled()) return "apagado";
        try {
            wm.startScan();   // Android limita cuántas veces seguidas se puede: si no, quedan las de la última búsqueda
        } catch (RuntimeException ignorado) {
            // sin búsqueda nueva
        }
        return "ok";
    }

    /** Las redes que se ven, una por nombre (la de mejor señal), de la mejor a la peor. */
    @SuppressWarnings("deprecation")
    static String wifiRedes(Context c) {
        JSONArray out = new JSONArray();
        WifiManager wm = wifiManager(c);
        if (wm == null || !permisoWifi(c)) return out.toString();
        List<ScanResult> todas;
        try {
            todas = wm.getScanResults();
        } catch (SecurityException e) {
            return out.toString();
        }
        String actual = "";
        try {
            JSONObject w = wifi(c);
            if (w.optBoolean("conectada")) actual = w.optString("ssid");
        } catch (JSONException ignorado) {
            // sin red actual
        }
        Map<String, ScanResult> mejor = new HashMap<>();
        if (todas != null) {
            for (ScanResult r : todas) {
                String ssid = r.SSID;
                if (ssid == null || ssid.trim().isEmpty() || ssid.startsWith("\u0000")) continue;
                ScanResult antes = mejor.get(ssid);
                if (antes == null || r.level > antes.level) mejor.put(ssid, r);
            }
        }
        List<ScanResult> lista = new ArrayList<>(mejor.values());
        lista.sort((a, b) -> b.level - a.level);
        try {
            for (ScanResult r : lista) {
                JSONObject o = new JSONObject();
                o.put("ssid", r.SSID);
                o.put("nivel", nivel(r.level));
                o.put("banda", banda(r.frequency));
                o.put("seguridad", seguridad(r.capabilities));
                o.put("conectada", r.SSID.equals(actual));
                out.put(o);
                if (out.length() >= 40) break;
            }
        } catch (JSONException ignorado) {
            // lista incompleta
        }
        return out.toString();
    }

    /**
     * Conecta a una red: "ok" (ya se pidió), "esperando" (va por la depuración), "android" (esta tele no lo
     * deja: hay que elegirla en el Wi-Fi de Android) o "error:motivo".
     */
    @SuppressWarnings("deprecation")
    static String wifiConectar(Context c, String ssid, String seg, String clave) {
        if (ssid == null || ssid.isEmpty()) return "error:Falta el nombre de la red";
        String s = seg == null ? "wpa" : seg;
        String k = clave == null ? "" : clave;
        if ("empresa".equals(s)) return "android";
        if (Build.VERSION.SDK_INT <= 28) {
            WifiManager wm = wifiManager(c);
            if (wm == null) return "android";
            WifiConfiguration w = new WifiConfiguration();
            w.SSID = "\"" + ssid + "\"";
            if ("abierta".equals(s) || "owe".equals(s)) {
                w.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            } else if ("wep".equals(s)) {
                w.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                w.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN);
                w.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED);
                w.wepKeys[0] = k.matches("[0-9A-Fa-f]{10}|[0-9A-Fa-f]{26}") ? k : "\"" + k + "\"";
                w.wepTxKeyIndex = 0;
            } else {
                w.preSharedKey = "\"" + k + "\"";
            }
            try {
                int id = wm.addNetwork(w);
                if (id == -1) return "android";
                wm.disconnect();
                boolean ok = wm.enableNetwork(id, true);
                wm.reconnect();
                return ok ? "ok" : "android";
            } catch (RuntimeException e) {
                return "android";
            }
        }
        Acciones a = Acciones.activa();
        if (Build.VERSION.SDK_INT >= 30 && a != null && a.depuracionLista() && !"wep".equals(s)) {
            String tipo = "abierta".equals(s) ? "open" : "owe".equals(s) ? "owe" : "wpa3".equals(s) ? "wpa3" : "wpa2";
            String cmd = "cmd wifi connect-network " + ControlAdb.comillas(ssid) + " " + tipo
                    + (tipo.startsWith("wpa") ? " " + ControlAdb.comillas(k) : "");
            IO.execute(() -> {
                try {
                    String r = a.comandoDepuracion(cmd, 15000);
                    String l = r == null ? "" : r.toLowerCase(Locale.ROOT);
                    if (l.contains("fail") || l.contains("exception") || l.contains("error") || l.contains("unknown")) {
                        aviso("La tele no pudo conectarse a " + ssid + ". Revisa la contraseña.");
                    }
                } catch (Exception e) {
                    aviso("No se pudo pedir la conexión: " + e.getMessage());
                }
                refrescar();
            });
            return "esperando";
        }
        return "android";
    }

    /** Prende o apaga el Wi-Fi: "ok", "esperando" (por la depuración) o "android". */
    @SuppressWarnings("deprecation")
    static String wifiEncender(Context c, boolean on) {
        WifiManager wm = wifiManager(c);
        if (wm == null) return "android";
        if (Build.VERSION.SDK_INT <= 28) {
            try {
                return wm.setWifiEnabled(on) ? "ok" : "android";
            } catch (RuntimeException e) {
                return "android";
            }
        }
        return porDepuracion("svc wifi " + (on ? "enable" : "disable"), null) ? "esperando" : "android";
    }

    /* ---------- Bluetooth ---------- */

    private static BluetoothAdapter adaptador(Context c) {
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm != null ? bm.getAdapter() : null;
    }

    @SuppressLint("MissingPermission")
    static JSONObject bt(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        BluetoothAdapter ad = adaptador(c);
        o.put("disponible", ad != null);
        if (ad == null) return o;
        boolean permiso = permisoBt(c);
        o.put("permiso", permiso);
        o.put("permisoBuscar", permisoBtBuscar(c));
        boolean on = false;
        try {
            on = ad.isEnabled();
        } catch (SecurityException ignorado) {
            // sin permiso
        }
        o.put("on", on);
        o.put("buscando", buscandoBt);
        JSONArray emparejados = new JSONArray();
        Set<String> conocidos = new HashSet<>();
        int conectados = 0;
        if (permiso && on) {
            try {
                Set<BluetoothDevice> lista = ad.getBondedDevices();
                if (lista != null) {
                    for (BluetoothDevice d : lista) {
                        JSONObject x = dispositivo(d);
                        if (x.optBoolean("conectado")) conectados++;
                        conocidos.add(d.getAddress());
                        emparejados.put(x);
                    }
                }
            } catch (SecurityException e) {
                o.put("permiso", false);
            }
        }
        o.put("emparejados", emparejados);
        o.put("conectados", conectados);
        JSONArray cerca = new JSONArray();
        for (Map.Entry<String, JSONObject> e : CERCA.entrySet()) {
            if (!conocidos.contains(e.getKey())) cerca.put(e.getValue());
        }
        o.put("cerca", cerca);
        return o;
    }

    @SuppressLint("MissingPermission")
    private static JSONObject dispositivo(BluetoothDevice d) throws JSONException {
        JSONObject x = new JSONObject();
        String nombre = null;
        int vinculo = BluetoothDevice.BOND_NONE;
        try {
            nombre = d.getName();
            vinculo = d.getBondState();
        } catch (SecurityException ignorado) {
            // sin permiso: queda la dirección
        }
        x.put("nombre", nombre != null && !nombre.trim().isEmpty() ? nombre : d.getAddress());
        x.put("mac", d.getAddress());
        x.put("tipo", tipo(d));
        x.put("conectado", conectado(d));
        x.put("vinculando", vinculo == BluetoothDevice.BOND_BONDING);
        x.put("vinculado", vinculo == BluetoothDevice.BOND_BONDED);
        return x;
    }

    @SuppressLint("MissingPermission")
    private static String tipo(BluetoothDevice d) {
        BluetoothClass k;
        try {
            k = d.getBluetoothClass();
        } catch (SecurityException e) {
            return "otro";
        }
        if (k == null) return "otro";
        int clase = k.getDeviceClass();
        switch (k.getMajorDeviceClass()) {
            case BluetoothClass.Device.Major.AUDIO_VIDEO:
                return "audio";
            case BluetoothClass.Device.Major.PERIPHERAL:
                int sub = clase & 0x3C;   // control remoto, joystick, gamepad...
                if (sub == 0x0C) return "control";
                if (sub == 0x04 || sub == 0x08) return "mando";
                if ((clase & 0xC0) == 0x40) return "teclado";
                if ((clase & 0xC0) == 0x80) return "mouse";
                return "control";
            case BluetoothClass.Device.Major.PHONE:
                return "celular";
            case BluetoothClass.Device.Major.COMPUTER:
                return "pc";
            default:
                return "otro";
        }
    }

    /** BluetoothDevice.isConnected() no es pública: si Android no deja usarla, queda como "vinculado". */
    private static boolean conectado(BluetoothDevice d) {
        try {
            if (estaConectado == null) estaConectado = BluetoothDevice.class.getMethod("isConnected");
            return Boolean.TRUE.equals(estaConectado.invoke(d));
        } catch (Throwable e) {
            return false;
        }
    }

    /** Busca dispositivos cerca (unos 12 segundos) o deja de buscar. "ok", "permiso", "apagado" o "no". */
    @SuppressLint("MissingPermission")
    static String btBuscar(Context c, boolean on) {
        BluetoothAdapter ad = adaptador(c);
        if (ad == null) return "no";
        if (!permisoBt(c) || !permisoBtBuscar(c)) return "permiso";
        try {
            if (!ad.isEnabled()) return "apagado";
            if (!on) {
                ad.cancelDiscovery();
                buscandoBt = false;
                return "ok";
            }
            registrarReceptor(c.getApplicationContext());
            CERCA.clear();
            if (ad.isDiscovering()) ad.cancelDiscovery();
            buscandoBt = ad.startDiscovery();
            return buscandoBt ? "ok" : "no";
        } catch (SecurityException e) {
            return "permiso";
        }
    }

    private static synchronized void registrarReceptor(Context app) {
        if (receptorBt != null) return;
        receptorBt = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                String accion = i.getAction();
                if (BluetoothDevice.ACTION_FOUND.equals(accion)) {
                    @SuppressWarnings("deprecation")
                    BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if (d != null) {
                        try {
                            CERCA.put(d.getAddress(), dispositivo(d));
                        } catch (JSONException ignorado) {
                            // se salta
                        }
                    }
                } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(accion)) {
                    buscandoBt = false;
                }
                refrescar();
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        // Los envía la app de Bluetooth de Android (no el sistema): con NOT_EXPORTED no llegarían.
        // Son avisos protegidos, así que ninguna otra app puede mandarlos.
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receptorBt, f, Context.RECEIVER_EXPORTED);
        else app.registerReceiver(receptorBt, f);
    }

    /** Vincula un dispositivo de la lista "cerca". Android puede mostrar un código para confirmar. */
    @SuppressLint("MissingPermission")
    static boolean btVincular(Context c, String mac) {
        BluetoothAdapter ad = adaptador(c);
        if (ad == null || !permisoBt(c) || mac == null) return false;
        try {
            try {
                ad.cancelDiscovery();
            } catch (SecurityException ignorado) {
                // sigue igual
            }
            buscandoBt = false;
            return ad.getRemoteDevice(mac).createBond();
        } catch (IllegalArgumentException | SecurityException e) {
            return false;
        }
    }

    /** Olvida un dispositivo vinculado: "ok" o "android" (esta tele no deja: se hace en los ajustes). */
    static String btOlvidar(Context c, String mac) {
        BluetoothAdapter ad = adaptador(c);
        if (ad == null || mac == null) return "android";
        try {
            BluetoothDevice d = ad.getRemoteDevice(mac);
            Object r = d.getClass().getMethod("removeBond").invoke(d);
            return Boolean.TRUE.equals(r) ? "ok" : "android";
        } catch (Throwable e) {
            return "android";
        }
    }

    /** Prende o apaga el Bluetooth: "ok", "esperando" (por la depuración), "dialogo" o "android". */
    @SuppressWarnings("deprecation")
    @SuppressLint("MissingPermission")
    static String btEncender(Context c, boolean on) {
        BluetoothAdapter ad = adaptador(c);
        if (ad == null) return "no";
        if (Build.VERSION.SDK_INT < 33 && permisoBt(c)) {
            try {
                if (on ? ad.enable() : ad.disable()) return "ok";
            } catch (SecurityException ignorado) {
                // sigue con otra forma
            }
        }
        if (porDepuracion("svc bluetooth " + (on ? "enable" : "disable"), null)) return "esperando";
        return on ? "dialogo" : "android";
    }

    /* ---------- sonido, espacio y sistema ---------- */

    /** cambio: 1 sube, -1 baja, 2 silencia o quita el silencio, 0 solo lee. */
    static JSONObject volumen(Context c, int cambio) throws JSONException {
        JSONObject o = new JSONObject();
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return o;
        int s = AudioManager.STREAM_MUSIC;
        try {
            if (cambio == 1) am.adjustStreamVolume(s, AudioManager.ADJUST_RAISE, 0);
            else if (cambio == -1) am.adjustStreamVolume(s, AudioManager.ADJUST_LOWER, 0);
            else if (cambio == 2) am.adjustStreamVolume(s, AudioManager.ADJUST_TOGGLE_MUTE, 0);
        } catch (SecurityException ignorado) {
            // la tele no deja cambiarlo
        }
        o.put("nivel", am.getStreamVolume(s));
        o.put("max", am.getStreamMaxVolume(s));
        o.put("silencio", am.isStreamMute(s));
        o.put("fijo", am.isVolumeFixed());
        return o;
    }

    static JSONObject almacenamiento() throws JSONException {
        JSONObject o = new JSONObject();
        try {
            StatFs f = new StatFs(Environment.getDataDirectory().getPath());
            o.put("libre", f.getAvailableBytes());
            o.put("total", f.getTotalBytes());
        } catch (IllegalArgumentException ignorado) {
            // sin datos
        }
        return o;
    }

    static String animaciones(Context c) {
        float v = Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        if (v == 0f) return "0";
        return v <= 0.5f ? "0.5" : "1";
    }

    /** Reinicia la tele (solo con el control por depuración). */
    static boolean reiniciar() {
        return porDepuracion("svc power reboot", null);
    }

    /* ---------- utilidades ---------- */

    /** Corre un comando por la depuración, en segundo plano. false si no hay control por depuración. */
    private static boolean porDepuracion(String cmd, String siFalla) {
        Acciones a = Acciones.activa();
        if (a == null || !a.depuracionLista()) return false;
        IO.execute(() -> {
            try {
                a.comandoDepuracion(cmd, 10000);
            } catch (Exception e) {
                if (siFalla != null) aviso(siFalla);
            }
            refrescar();
        });
        return true;
    }

    private static void aviso(String texto) {
        MainActivity.ejecutar("umbral.ajustesAviso(" + JSONObject.quote(texto) + ")");
    }

    private static void refrescar() {
        MainActivity.ejecutar("umbral.ajustesRefrescar()");
    }
}

package com.codezxmax.umbral;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.interfaces.RSAPublicKey;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Control de apps por depuración: mantiene una conexión ADB con la propia tele y le manda teclas y texto.
 * Sirve en teles sin el servicio de control remoto de Google, o mientras no está vinculado.
 * Se usa solo si la persona lo activa desde el celular; la tele pide permiso una vez.
 *
 * Modo rápido: apenas conecta arranca Inyector en la shell de la tele y le manda cada tecla por una
 * línea; llega en milisegundos. Si esa tele no lo permite, usa "input keyevent" (más lento).
 */
final class ControlAdb {

    /** OLVIDO: la tele ya había aceptado esta llave y la olvidó; se espera a que la persona toque Reintentar. */
    enum Estado { APAGADO, CONECTANDO, PERMISO, CONECTADO, SIN_DEPURACION, ERROR, OLVIDO }

    interface Oyente {
        void estado(Estado e);
    }

    interface Llaves {
        Certificado obtener() throws GeneralSecurityException, IOException;
    }

    static final int PUERTO = 5555;
    static final String CLASE_INYECTOR = "com.codezxmax.umbral.Inyector";
    private static final int ESPERA_PERMISO_MS = 90000;
    private static final String LISTO = "UMBRAL-INYECTOR-LISTO";
    private static final String ERROR_INYECTOR = "UMBRAL-INYECTOR-ERROR";
    private static final String FIN_INYECTOR = "UMB_INY_42_FIN";
    static final String RUTA_ACTUALIZACION = "/data/local/tmp/umbral-actualizacion.apk";
    private static final String REGISTRO_ACTUALIZACION = "/data/local/tmp/umbral-actualizacion.txt";

    /** Una orden pendiente: una tecla, un texto o la escala de las animaciones. */
    private static final class Orden {
        final int tecla;
        final String texto;
        final String animacion;

        Orden(int tecla, String texto, String animacion) {
            this.tecla = tecla;
            this.texto = texto;
            this.animacion = animacion;
        }

        boolean esTecla() {
            return texto == null && animacion == null;
        }
    }

    private final Supplier<List<String>> hosts;
    private final Llaves llaves;
    private final Supplier<String> apk;
    private final String nombre;
    private final Oyente oyente;
    private final int puerto;
    private final LinkedBlockingDeque<Orden> cola = new LinkedBlockingDeque<>(300);
    private final Object espera = new Object();

    private volatile boolean activo;
    private volatile boolean vivo;
    private volatile boolean rapido;
    private volatile boolean sinInyector;   // esta tele no lo deja correr: no se vuelve a intentar
    private volatile Estado estado = Estado.APAGADO;
    private volatile String detalle = "";
    private volatile Adb adb;
    private Thread hilo;
    /** La persona pidió conectar: esta vez sí se puede mostrar «¿Permitir la depuración?» en la tele. */
    private volatile boolean avisoPermitido;
    private volatile java.util.function.BooleanSupplier llaveConocida = () -> false;
    private volatile Runnable alAceptar = () -> { };

    ControlAdb(Supplier<List<String>> hosts, Llaves llaves, Supplier<String> apk, String nombre, Oyente oyente) {
        this(hosts, llaves, apk, nombre, oyente, PUERTO);
    }

    ControlAdb(Supplier<List<String>> hosts, Llaves llaves, Supplier<String> apk, String nombre, Oyente oyente, int puerto) {
        this.hosts = hosts;
        this.llaves = llaves;
        this.apk = apk;
        this.nombre = nombre;
        this.oyente = oyente;
        this.puerto = puerto;
    }

    /** Arranca el hilo. Si "activo", se conecta de inmediato. */
    synchronized void iniciar(boolean activo) {
        this.activo = activo;
        if (vivo) return;
        vivo = true;
        hilo = new Thread(this::bucle, "umbral-control-adb");
        hilo.setDaemon(true);
        hilo.setPriority(Thread.MAX_PRIORITY);   // manda las teclas
        hilo.start();
    }

    void detener() {
        vivo = false;
        Adb a = adb;
        if (a != null) a.close();
        despertar();
    }

    /**
     * Con esto, al volver a conectarse sola (al prender la tele, tras una actualización o un corte) no muestra
     * «¿Permitir la depuración?» si la tele ya había aceptado la llave: si la olvidó, espera a que la persona toque
     * Reintentar, en vez de sorprenderla con el aviso mientras ve algo.
     */
    void recordarPermiso(java.util.function.BooleanSupplier conocida, Runnable aceptada) {
        llaveConocida = conocida;
        alAceptar = aceptada;
    }

    /** La persona lo activó (o pidió reintentar): conectar ahora, y si hace falta, que la tele pregunte. */
    void activar() {
        activo = true;
        avisoPermitido = true;
        if (estado != Estado.CONECTADO) {
            detalle = "";
            cambiar(Estado.CONECTANDO);
        }
        despertar();
    }

    /** Volver a intentar pronto (por ejemplo, después de prender de nuevo la depuración), sin mostrar avisos. */
    void reintentar() {
        if (activo && estado != Estado.CONECTADO && estado != Estado.OLVIDO && estado != Estado.ERROR) despertar();
    }

    void desactivar() {
        activo = false;
        cola.clear();
        Adb a = adb;
        if (a != null) a.close();
        cambiar(Estado.APAGADO);
        despertar();
    }

    boolean activo() {
        return activo;
    }

    Estado estado() {
        return estado;
    }

    String detalle() {
        return detalle;
    }

    boolean conectado() {
        return estado == Estado.CONECTADO;
    }

    /** true si las teclas van por el inyector (casi sin espera). */
    boolean rapido() {
        return rapido && conectado();
    }

    /** Encola una tecla de Android (KeyEvent.KEYCODE_*). false si no hay conexión ni se está conectando. */
    boolean tecla(int codigo) {
        if (!usable()) return false;
        return cola.offer(new Orden(codigo, null, null));
    }

    /** Teclas que todavía no salen: si se juntan, la tele no alcanza a seguir el ritmo. */
    int pendientes() {
        return cola.size();
    }

    /** Escribe texto en el campo enfocado. */
    boolean texto(String t) {
        if (!usable()) return false;
        if (t == null || t.isEmpty()) return true;
        return cola.offer(new Orden(0, t, null));
    }

    /** Escala de las animaciones de toda la tele: "0", "0.5" o "1". */
    boolean animaciones(String escala) {
        if (!usable() || !(escala.equals("0") || escala.equals("0.5") || escala.equals("1"))) return false;
        return cola.offer(new Orden(0, null, escala));
    }

    private boolean usable() {
        return activo && (estado == Estado.CONECTADO || estado == Estado.CONECTANDO);
    }

    /* ---------- actualizaciones ---------- */

    /** Se puede instalar por aquí sin preguntar nada: activado, conectado y con la llave ya aceptada. */
    boolean puedeInstalar() {
        return activo && estado == Estado.CONECTADO;
    }

    /**
     * Instala una versión nueva de Umbral TV sin preguntar: copia el APK a la tele por la depuración y deja
     * corriendo "pm install" aparte; Android cierra Umbral TV y lo vuelve a abrir ya actualizado.
     * Usa conexiones aparte y solo la llave que la tele ya aceptó: nunca muestra el aviso de depuración.
     */
    void instalar(File apk, boolean abrirDespues) throws IOException, GeneralSecurityException {
        if (!puedeInstalar()) throw new IOException("el control por depuración no está conectado");
        Certificado c = llaves.obtener();
        try (Adb a = conectarSinAviso(c); InputStream in = new FileInputStream(apk)) {
            a.enviarArchivo(in, RUTA_ACTUALIZACION, 0100644, 30000);
        }
        try (Adb a = conectarSinAviso(c)) {
            a.abrirShell();
            if (!a.ejecutar(comandoInstalar(abrirDespues), 8000)) throw new IOException("la tele no respondió");
        }
    }

    /**
     * Corre un comando en la shell de la tele, por una conexión aparte, y devuelve lo que imprimió.
     * Para lo que una app no puede hacer sola (conectar el Wi-Fi, prender el Bluetooth, reiniciar).
     */
    String comando(String cmd, long esperaMs) throws IOException, GeneralSecurityException {
        if (!puedeInstalar()) throw new IOException("el control por depuración no está conectado");
        Certificado c = llaves.obtener();
        try (Adb a = conectarSinAviso(c)) {
            a.abrirServicio("shell:" + cmd);
            return a.esperarCierre(esperaMs);
        }
    }

    /** Entre comillas simples para la shell de la tele: nada de lo que venga adentro se interpreta. */
    static String comillas(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /**
     * "pm install" en segundo plano y sin hacer caso al corte: sigue aunque se cierre Umbral TV, que es quien
     * abrió esta shell y lo primero que Android cierra al instalar la versión nueva.
     */
    static String comandoInstalar(boolean abrirDespues) {
        return "( (trap '' HUP; pm install -r " + RUTA_ACTUALIZACION + " > " + REGISTRO_ACTUALIZACION + " 2>&1; rm -f "
                + RUTA_ACTUALIZACION + (abrirDespues ? "; am start -n com.codezxmax.umbral/.MainActivity" : "")
                + ") </dev/null >/dev/null 2>&1 & )";
    }

    private Adb conectarSinAviso(Certificado c) throws IOException, GeneralSecurityException {
        IOException ultimo = null;
        for (String host : hosts.get()) {
            try {
                return Adb.conectar(host, puerto, c.llave, (RSAPublicKey) c.cert.getPublicKey(), nombre, 0, null, false);
            } catch (Adb.SinPermiso e) {
                throw e;
            } catch (IOException e) {
                ultimo = e;
            }
        }
        throw ultimo != null ? ultimo : new Adb.SinDepuracion("la tele no tiene red");
    }

    /* ---------- hilo ---------- */

    private void bucle() {
        long pausa = 2000;
        while (vivo) {
            if (!activo) {
                dormir(60 * 60 * 1000L);
                continue;
            }
            Adb a = null;
            boolean pedir = avisoPermitido || !llaveConocida.getAsBoolean();
            try {
                a = conectar(pedir);
                if (!activo || !vivo) continue;   // la apagaron mientras esperaba el permiso
                adb = a;
                pausa = 2000;
                detalle = "";
                avisoPermitido = false;
                try {
                    alAceptar.run();
                } catch (RuntimeException ignorado) {
                    // solo se recuerda
                }
                rapido = iniciarInyector(a);
                cambiar(Estado.CONECTADO);
                atender(a);
            } catch (Adb.SinDepuracion e) {
                detalle = e.getMessage();
                cambiar(Estado.SIN_DEPURACION);
                cola.clear();
                dormir(60 * 1000L);
                continue;
            } catch (Adb.SinPermiso e) {
                // Sin aviso: la tele olvidó la llave. Con aviso: nadie lo aceptó. En los dos casos se espera a la
                // persona (Reintentar), para no volver a mostrar el aviso cada tanto mientras ve algo.
                detalle = e.getMessage();
                avisoPermitido = false;
                cambiar(pedir ? Estado.ERROR : Estado.OLVIDO);
                cola.clear();
                dormir(6 * 60 * 60 * 1000L);
                continue;
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                detalle = String.valueOf(e.getMessage());
            } finally {
                adb = null;
                rapido = false;
                if (a != null) a.close();
            }
            if (!vivo || !activo) continue;
            cambiar(Estado.CONECTANDO);
            dormir(pausa);
            pausa = Math.min(pausa * 2, 30000);
        }
    }

    private Adb conectar(boolean pedirPermiso) throws IOException, GeneralSecurityException {
        Certificado c = llaves.obtener();
        IOException ultimo = null;
        boolean sinDepuracion = true;
        for (String host : hosts.get()) {
            try {
                Adb a = Adb.conectar(host, puerto, c.llave, (RSAPublicKey) c.cert.getPublicKey(), nombre,
                        ESPERA_PERMISO_MS, () -> cambiar(Estado.PERMISO), pedirPermiso);
                try {
                    a.abrirShell();
                } catch (IOException e) {
                    a.close();
                    throw e;
                }
                return a;
            } catch (Adb.SinDepuracion e) {
                ultimo = e;
            } catch (Adb.SinPermiso e) {
                throw e;
            } catch (IOException e) {
                sinDepuracion = false;
                ultimo = e;
            }
        }
        if (ultimo == null) throw new Adb.SinDepuracion("la tele no tiene red");
        if (sinDepuracion) throw new Adb.SinDepuracion(ultimo.getMessage());
        throw ultimo;
    }

    /**
     * Arranca el inyector en la shell. true si quedó listo; false si esta tele no lo permite
     * (la shell queda libre para usar "input"). IOException si la shell quedó tomada.
     */
    private boolean iniciarInyector(Adb a) throws IOException {
        if (sinInyector) return false;
        String ruta = apk == null ? null : apk.get();
        if (ruta == null || ruta.isEmpty() || ruta.indexOf('\'') >= 0) return false;
        a.olvidarSalida();
        a.escribirTexto("CLASSPATH='" + ruta + "' app_process /system/bin " + CLASE_INYECTOR
                + "; echo UMB_INY_$((6*7))_FIN\n");
        String r = a.esperarSalida(10000, LISTO, ERROR_INYECTOR, FIN_INYECTOR);
        if (LISTO.equals(r)) return true;
        if (r == null) {
            // Sigue partiendo o se colgó: se le pide que termine para recuperar la shell.
            a.escribirTexto("q\n");
            if (a.esperarSalida(5000, FIN_INYECTOR) == null) throw new IOException("el inyector no respondió");
        }
        sinInyector = true;
        detalle = "Esta tele no permite el modo rápido: se usa input, que es más lento.";
        return false;
    }

    private void atender(Adb a) throws IOException {
        long ultimo = System.currentTimeMillis();
        while (vivo && activo && a.abierto()) {
            Orden o;
            try {
                o = cola.pollFirst(1, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                return;
            }
            if (o == null) {
                if (System.currentTimeMillis() - ultimo > 30000) {
                    ultimo = System.currentTimeMillis();
                    latido(a);
                }
                continue;
            }
            List<Orden> lote = new ArrayList<>();
            lote.add(o);
            Orden sig;
            if (rapido) {
                // Todo lo que esté esperando sale en un solo envío.
                while (lote.size() < 60 && (sig = cola.peekFirst()) != null) lote.add(cola.pollFirst());
            } else if (o.esTecla()) {
                // Junta las teclas: un solo "input keyevent" es mucho más rápido que varios.
                while (lote.size() < 20 && (sig = cola.peekFirst()) != null && sig.esTecla()) lote.add(cola.pollFirst());
            }
            try {
                if (rapido) {
                    if (a.salidaContiene(FIN_INYECTOR)) {
                        // El inyector se cerró: se sigue con "input" en esta conexión.
                        rapido = false;
                        for (int i = lote.size() - 1; i >= 0; i--) cola.offerFirst(lote.get(i));
                        continue;
                    }
                    StringBuilder b = new StringBuilder();
                    for (Orden x : lote) lineas(x, b);
                    a.escribirTexto(b.toString());
                } else {
                    a.ejecutar(comandoLento(lote), 8000);
                }
            } catch (Adb.NoEnviado e) {
                for (int i = lote.size() - 1; i >= 0; i--) cola.offerFirst(lote.get(i));   // salen al reconectar
                throw e;
            }
            ultimo = System.currentTimeMillis();
        }
        if (!a.abierto()) throw new IOException("se cortó la conexión con la tele");
    }

    /** Sin nada que hacer por un rato: revisa que la conexión (y el inyector) sigan vivos. */
    private void latido(Adb a) throws IOException {
        if (rapido) {
            a.olvidarSalida();
            a.escribirTexto("p\n");
            if (a.esperarSalida(5000, "pong") == null) throw new IOException("el inyector no responde");
        } else {
            a.ejecutar("true", 5000);
        }
    }

    private static void lineas(Orden o, StringBuilder b) {
        if (o.animacion != null) {
            b.append("a ").append(o.animacion).append('\n');
        } else if (o.texto != null) {
            // En partes cortas: la terminal de la tele tiene un largo máximo por línea.
            String t = o.texto;
            for (int i = 0; i < t.length(); ) {
                int fin = Math.min(t.length(), i + 120);
                if (fin < t.length() && Character.isHighSurrogate(t.charAt(fin - 1))) fin--;
                b.append("t ").append(ServidorRemoto.base64(t.substring(i, fin).getBytes(StandardCharsets.UTF_8))).append('\n');
                i = fin;
            }
        } else {
            b.append("k ").append(o.tecla).append('\n');
        }
    }

    private static String comandoLento(List<Orden> lote) {
        Orden o = lote.get(0);
        if (o.animacion != null) {
            String e = o.animacion;
            return "settings put global window_animation_scale " + e + "; settings put global transition_animation_scale "
                    + e + "; settings put global animator_duration_scale " + e;
        }
        if (o.texto != null) return "input text '" + textoSeguro(o.texto) + "'";
        StringBuilder b = new StringBuilder("input keyevent");
        for (Orden t : lote) b.append(' ').append(t.tecla);
        return b.toString();
    }

    /* ---------- utilidades ---------- */

    /**
     * Para el modo lento: deja solo lo que "input text" sabe escribir, sin nada que la shell pueda
     * interpretar: letras sin tilde, números y algunos signos; los espacios van como %s.
     */
    static String textoSeguro(String t) {
        if (t == null) return "";
        String sinTildes = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < sinTildes.length(); i++) {
            char c = sinTildes.charAt(i);
            if (c == ' ') b.append("%s");
            else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || "@._-+=,:;!?/#*()".indexOf(c) >= 0) b.append(c);
        }
        return b.toString();
    }

    private void cambiar(Estado e) {
        if (estado == e) return;
        estado = e;
        try {
            oyente.estado(e);
        } catch (RuntimeException ignorado) {
            // el oyente no debe cortar la conexión
        }
    }

    private void dormir(long ms) {
        synchronized (espera) {
            try {
                espera.wait(ms);
            } catch (InterruptedException ignorado) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void despertar() {
        synchronized (espera) {
            espera.notifyAll();
        }
    }
}

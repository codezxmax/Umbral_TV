package com.codezxmax.umbral;

import java.io.IOException;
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
 */
final class ControlAdb {

    enum Estado { APAGADO, CONECTANDO, PERMISO, CONECTADO, SIN_DEPURACION, ERROR }

    interface Oyente {
        void estado(Estado e);
    }

    interface Llaves {
        Certificado obtener() throws GeneralSecurityException, IOException;
    }

    static final int PUERTO = 5555;
    private static final int ESPERA_PERMISO_MS = 90000;

    /** Una orden pendiente: teclas (se juntan en un solo "input keyevent") o texto. */
    private static final class Orden {
        final int tecla;
        final String texto;

        Orden(int tecla, String texto) {
            this.tecla = tecla;
            this.texto = texto;
        }
    }

    private final Supplier<List<String>> hosts;
    private final Llaves llaves;
    private final String nombre;
    private final Oyente oyente;
    private final int puerto;
    private final LinkedBlockingDeque<Orden> cola = new LinkedBlockingDeque<>(200);
    private final Object espera = new Object();

    private volatile boolean activo;
    private volatile boolean vivo;
    private volatile Estado estado = Estado.APAGADO;
    private volatile String detalle = "";
    private volatile Adb adb;
    private Thread hilo;

    ControlAdb(Supplier<List<String>> hosts, Llaves llaves, String nombre, Oyente oyente) {
        this(hosts, llaves, nombre, oyente, PUERTO);
    }

    ControlAdb(Supplier<List<String>> hosts, Llaves llaves, String nombre, Oyente oyente, int puerto) {
        this.hosts = hosts;
        this.llaves = llaves;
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
        hilo.start();
    }

    void detener() {
        vivo = false;
        Adb a = adb;
        if (a != null) a.close();
        despertar();
    }

    /** La persona lo activó (o pidió reintentar): conectar ahora. */
    void activar() {
        activo = true;
        if (estado != Estado.CONECTADO) {
            detalle = "";
            cambiar(Estado.CONECTANDO);
        }
        despertar();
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

    /** Encola una tecla de Android (KeyEvent.KEYCODE_*). false si no hay conexión ni se está conectando. */
    boolean tecla(int codigo) {
        if (!usable()) return false;
        return cola.offer(new Orden(codigo, null));
    }

    /** Escribe texto en el campo enfocado. Solo letras sin tilde, números y signos comunes (limitación de "input text"). */
    boolean texto(String t) {
        if (!usable()) return false;
        String limpio = textoSeguro(t);
        if (limpio.isEmpty()) return true;
        return cola.offer(new Orden(0, limpio));
    }

    private boolean usable() {
        return activo && (estado == Estado.CONECTADO || estado == Estado.CONECTANDO);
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
            try {
                a = conectar();
                if (!activo || !vivo) continue;   // la apagaron mientras esperaba el permiso
                adb = a;
                pausa = 2000;
                detalle = "";
                cambiar(Estado.CONECTADO);
                atender(a);
            } catch (Adb.SinDepuracion e) {
                detalle = e.getMessage();
                cambiar(Estado.SIN_DEPURACION);
                cola.clear();
                dormir(60 * 1000L);
                continue;
            } catch (Adb.SinPermiso e) {
                detalle = e.getMessage();
                cambiar(Estado.ERROR);
                cola.clear();
                dormir(10 * 60 * 1000L);   // hasta que la persona toque "Reintentar"
                continue;
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                detalle = String.valueOf(e.getMessage());
            } finally {
                adb = null;
                if (a != null) a.close();
            }
            if (!vivo || !activo) continue;
            cambiar(Estado.CONECTANDO);
            dormir(pausa);
            pausa = Math.min(pausa * 2, 30000);
        }
    }

    private Adb conectar() throws IOException, GeneralSecurityException {
        Certificado c = llaves.obtener();
        IOException ultimo = null;
        boolean sinDepuracion = true;
        for (String host : hosts.get()) {
            try {
                Adb a = Adb.conectar(host, puerto, c.llave, (RSAPublicKey) c.cert.getPublicKey(), nombre,
                        ESPERA_PERMISO_MS, () -> cambiar(Estado.PERMISO));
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
                    a.ejecutar("true", 5000);   // nada que hacer: para notar si se cortó la conexión
                }
                continue;
            }
            // Junta las teclas que llegaron mientras tanto: un solo "input keyevent" es mucho más rápido
            List<Orden> lote = new ArrayList<>();
            lote.add(o);
            Orden sig;
            while (o.texto == null && lote.size() < 20 && (sig = cola.peekFirst()) != null && sig.texto == null) {
                lote.add(cola.pollFirst());
            }
            String cmd;
            if (o.texto != null) {
                cmd = "input text '" + o.texto + "'";
            } else {
                StringBuilder b = new StringBuilder("input keyevent");
                for (Orden t : lote) b.append(' ').append(t.tecla);
                cmd = b.toString();
            }
            try {
                a.ejecutar(cmd, 8000);
            } catch (Adb.NoEnviado e) {
                for (int i = lote.size() - 1; i >= 0; i--) cola.offerFirst(lote.get(i));   // salen al reconectar
                throw e;
            }
            ultimo = System.currentTimeMillis();
        }
        if (!a.abierto()) throw new IOException("se cortó la conexión con la tele");
    }

    /* ---------- utilidades ---------- */

    /**
     * Deja solo lo que "input text" sabe escribir, sin nada que la shell pueda interpretar:
     * letras sin tilde, números y algunos signos; los espacios van como %s.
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

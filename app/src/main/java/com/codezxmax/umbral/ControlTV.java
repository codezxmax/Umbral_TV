package com.codezxmax.umbral;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Cliente del servicio de control remoto que traen las teles con Android TV (el mismo que usa la app
 * Google TV del celular). Con él, Umbral TV aprieta botones y escribe en cualquier app.
 *  - Puerto 6467: vinculación, una sola vez, con el código de 6 caracteres que muestra la tele.
 *  - Puerto 6466: teclas, texto, enlaces y voz, con el certificado que la tele aprendió al vincular.
 * El protocolo sigue a androidtvremote2 (Apache-2.0): github.com/tronikos/androidtvremote2
 */
final class ControlTV {

    enum Estado { CONECTANDO, CONECTADO, SIN_VINCULAR, ESPERANDO_CODIGO, NO_DISPONIBLE }

    interface Oyente {
        void estado(Estado e);

        /** App que tiene el teclado de la tele (la tele lo avisa al enfocar un campo de texto). */
        void app(String paquete);

        /** Resultado de pedir el código: true si la tele ya lo muestra; si no, por qué. */
        default void vinculacion(boolean ok, String detalle) {
        }

        /** La tele cerró una sesión de voz (el Asistente dejó de escuchar). */
        default void vozTerminada(int sesion) {
        }
    }

    /** PING | KEY | IME | VOICE | POWER | VOLUME | APP_LINK */
    private static final int FUNCIONES = 1 | 2 | 4 | 8 | 32 | 64 | 512;
    private static final int VOZ = 8;
    private static final int TECLA_BUSCAR = 84;             // KeyEvent.KEYCODE_SEARCH: con VOICE, abre la sesión de voz
    /** Audio por mensaje: 8 KB, medio segundo (512 ms) a 8 kHz. Lo mínimo que espera la tele, como androidtvremote2. */
    static final int VOZ_TROZO = 8 * 1024;
    private static final long VOZ_TROZO_MS = 512;
    private static final long VOZ_ESPERA_MS = 3000;
    private static final int APRETAR = 1;            // RemoteDirection.START_LONG
    private static final int SOLTAR = 2;             // RemoteDirection.END_LONG
    private static final int CORTA = 3;              // RemoteDirection.SHORT
    private static final int SIN_MENSAJES_MS = 20000; // la tele hace ping cada 5 s
    private static final long VINCULADA_MS = 12_000;  // recién vinculada, un rechazo no es definitivo

    private final File carpeta;
    private final String nombre;
    private final Supplier<List<String>> hosts;
    private final Oyente oyente;
    private final int puertoControl;
    private final int puertoVincular;
    private final Object espera = new Object();
    private final Object salida = new Object();

    private volatile boolean vivo;
    private volatile Estado estado = Estado.CONECTANDO;
    private volatile String detalle = "";
    private Thread hilo;
    private Thread hiloVinculacion;
    private Certificado cert;
    private SSLSocketFactory fabrica;

    private volatile SSLSocket control;
    private OutputStream controlOut;
    private volatile int funciones = FUNCIONES;
    private volatile int imeContador;
    private volatile int campoContador;
    private boolean tieneImeContador;
    private boolean tieneCampoContador;

    private volatile SSLSocket vinculando;
    /** Cuándo la tele aceptó el código (System.nanoTime), o 0. */
    private volatile long recienVinculada;

    private final Object voz = new Object();
    private boolean vozPedida;
    private boolean vozLlego;
    private int vozSesion;

    ControlTV(File carpeta, String nombre, Supplier<List<String>> hosts, Oyente oyente) {
        this(carpeta, nombre, hosts, oyente, 6466, 6467);
    }

    ControlTV(File carpeta, String nombre, Supplier<List<String>> hosts, Oyente oyente,
              int puertoControl, int puertoVincular) {
        this.carpeta = carpeta;
        this.nombre = nombre;
        this.hosts = hosts;
        this.oyente = oyente;
        this.puertoControl = puertoControl;
        this.puertoVincular = puertoVincular;
    }

    synchronized void iniciar() {
        if (vivo) return;
        vivo = true;
        hilo = new Thread(this::bucle, "umbral-control-tv");
        hilo.setDaemon(true);
        hilo.start();
    }

    void detener() {
        vivo = false;
        SSLSocket a = control;
        SSLSocket b = vinculando;
        vinculando = null;
        despertar();
        // Cerrar TLS manda un aviso por la red: no se puede hacer desde el hilo principal de Android.
        Thread t = new Thread(() -> {
            cerrar(a);
            cerrar(b);
        }, "umbral-control-tv-cierre");
        t.setDaemon(true);
        t.start();
    }

    Estado estado() {
        return estado;
    }

    /** Lo último que salió mal, para mostrarlo en el celular. Vacío si todo va bien. */
    String detalle() {
        return detalle;
    }

    boolean conectado() {
        return estado == Estado.CONECTADO && control != null;
    }

    /* ---------- lo que se puede mandar ---------- */

    /** Tecla de Android (KeyEvent.KEYCODE_*). false si no hay conexión. */
    boolean tecla(int codigo) {
        return tecla(codigo, CORTA);
    }

    /** La deja apretada: Android la repite solo, como con el control físico, hasta soltar(). */
    boolean apretar(int codigo) {
        return tecla(codigo, APRETAR);
    }

    boolean soltar(int codigo) {
        return tecla(codigo, SOLTAR);
    }

    private boolean tecla(int codigo, int como) {
        if (!conectado()) return false;
        return enviarControl(Proto.nuevo().mensaje(10, Proto.nuevo().numero(1, codigo).numero(2, como)).listo());
    }

    /** Escribe el texto donde está el cursor del campo enfocado en la tele. */
    boolean texto(String texto) {
        if (texto == null || texto.isEmpty()) return false;
        // Igual que androidtvremote2: inicio y fin = largo - 1. La tele inserta el texto donde está el cursor.
        int n = texto.codePointCount(0, texto.length()) - 1;
        Proto objeto = Proto.nuevo().numero(1, n).numero(2, n).texto(3, texto);
        Proto edicion = Proto.nuevo().numero(1, 1).mensaje(2, objeto);
        Proto lote = Proto.nuevo().numero(1, imeContador).numero(2, campoContador).mensaje(3, edicion);
        return enviarControl(Proto.nuevo().mensaje(21, lote).listo());
    }

    /** La tele acepta voz por este control (lo dice al conectarse), como el micrófono de la app Google TV. */
    boolean aceptaVoz() {
        return conectado() && (funciones & VOZ) != 0;
    }

    /**
     * Abre una sesión de voz, como apretar el micrófono de la app Google TV: aprieta Buscar y la tele abre el
     * Asistente escuchando este control. Devuelve el número de la sesión. Espera a la tele: se llama desde otro hilo.
     */
    int abrirVoz() throws IOException {
        if (!conectado()) throw new IOException("el control de Google no está vinculado");
        if ((funciones & VOZ) == 0) throw new IOException("esta tele no recibe voz por el control remoto");
        synchronized (voz) {
            vozPedida = true;
            vozLlego = false;
        }
        try {
            if (!tecla(TECLA_BUSCAR)) throw new IOException("no se pudo apretar Buscar");
            int sesion;
            synchronized (voz) {
                long fin = System.currentTimeMillis() + VOZ_ESPERA_MS;
                while (!vozLlego) {
                    long falta = fin - System.currentTimeMillis();
                    if (falta <= 0) throw new IOException("la tele no abrió la sesión de voz");
                    try {
                        voz.wait(falta);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException("se interrumpió");
                    }
                }
                sesion = vozSesion;
            }
            if (sesion < 0) throw new IOException("la tele no quiso abrir la sesión de voz (" + sesion + ")");
            if (!enviarControl(Proto.nuevo().mensaje(30, Proto.nuevo().numero(1, sesion)).listo())) {
                throw new IOException("se cortó la conexión");
            }
            return sesion;
        } finally {
            synchronized (voz) {
                vozPedida = false;
            }
        }
    }

    /** Audio de la sesión: PCM de 16 bits, mono, 8 kHz, de hasta 8 KB (si trae menos, se rellena con silencio). */
    boolean mandarVoz(int sesion, byte[] pcm) {
        byte[] t = pcm.length < VOZ_TROZO ? java.util.Arrays.copyOf(pcm, VOZ_TROZO) : pcm;
        return enviarControl(Proto.nuevo().mensaje(31, Proto.nuevo().numero(1, sesion).bytes(2, t)).listo());
    }

    /** Termina la sesión de voz: el Asistente deja de escuchar y busca lo que oyó. */
    boolean cerrarVoz(int sesion) {
        return enviarControl(Proto.nuevo().mensaje(32, Proto.nuevo().numero(1, sesion)).listo());
    }

    /**
     * Le dice al Asistente un audio ya grabado, como si alguien le hablara al micrófono del control: al ritmo en que
     * se habla (medio segundo por mensaje), porque el Asistente escucha en vivo. Devuelve null si la tele lo recibió
     * todo, o por qué no. Tarda lo que dura el audio: se llama desde otro hilo.
     */
    String hablar(byte[] pcm) {
        int sesion;
        try {
            sesion = abrirVoz();
        } catch (IOException e) {
            return e.getMessage();
        }
        try {
            Thread.sleep(300);   // que el Asistente alcance a abrir el micrófono
            long inicio = System.currentTimeMillis();
            int n = 0;
            for (int i = 0; i < pcm.length; i += VOZ_TROZO, n++) {
                long falta = inicio + n * VOZ_TROZO_MS * 9 / 10 - System.currentTimeMillis();   // apenas más rápido que en vivo
                if (falta > 0) Thread.sleep(falta);
                if (!mandarVoz(sesion, java.util.Arrays.copyOfRange(pcm, i, Math.min(pcm.length, i + VOZ_TROZO)))) {
                    return "se cortó la conexión";
                }
            }
            Thread.sleep(400);
            return cerrarVoz(sesion) ? null : "se cortó la conexión";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cerrarVoz(sesion);
            return "se interrumpió";
        }
    }

    /** Abre un enlace en la tele (https://..., o market://launch?id=paquete para abrir una app). */
    boolean abrirEnlace(String enlace) {
        return enviarControl(Proto.nuevo().mensaje(90, Proto.nuevo().texto(1, enlace)).listo());
    }

    private boolean enviarControl(byte[] mensaje) {
        synchronized (salida) {
            if (!conectado() || controlOut == null) return false;
            try {
                Proto.enviar(controlOut, mensaje);
                return true;
            } catch (IOException e) {
                cerrar(control);
                return false;
            }
        }
    }

    /* ---------- conexión de control ---------- */

    private enum Resultado { RECHAZADO, SIN_SERVICIO, CORTADO, CORTADO_TRAS_CONECTAR }

    private void bucle() {
        long pausa = 2000;
        int fallas = 0;
        while (vivo) {
            if (estado == Estado.ESPERANDO_CODIGO) {
                dormir(1000);
                continue;
            }
            Resultado r;
            try {
                preparar();
                r = conectarControl();
            } catch (GeneralSecurityException | IOException | RuntimeException e) {
                detalle = "No se pudo preparar la conexión: " + e;
                r = Resultado.CORTADO;
            }
            if (!vivo) break;
            if (estado == Estado.ESPERANDO_CODIGO) continue;
            switch (r) {
                case RECHAZADO:
                    fallas = 0;
                    if (recienVinculada != 0 && System.nanoTime() - recienVinculada < VINCULADA_MS * 1_000_000L) {
                        dormir(1000);   // acaba de aceptar el código: puede demorar en guardarlo
                        break;
                    }
                    cambiar(Estado.SIN_VINCULAR);
                    pausa = 2000;
                    dormir(10 * 60 * 1000L);   // se despierta antes al terminar de vincular
                    break;
                case SIN_SERVICIO:
                    fallas = 0;
                    cambiar(Estado.NO_DISPONIBLE);
                    dormir(60 * 1000L);
                    break;
                case CORTADO_TRAS_CONECTAR:
                    fallas = 0;
                    cambiar(Estado.CONECTANDO);
                    pausa = 1000;
                    dormir(pausa);
                    break;
                default:
                    // Si nunca se vinculó y la tele corta una y otra vez, lo más probable es que pida vincular.
                    if (++fallas >= 3 && !vinculadaAntes()) {
                        fallas = 0;
                        cambiar(Estado.SIN_VINCULAR);
                        dormir(10 * 60 * 1000L);
                        break;
                    }
                    if (estado != Estado.SIN_VINCULAR && estado != Estado.NO_DISPONIBLE) cambiar(Estado.CONECTANDO);
                    dormir(pausa);
                    pausa = Math.min(pausa * 2, 30000);
                    break;
            }
        }
    }

    private Resultado conectarControl() throws IOException {
        boolean respondio = false;
        for (String host : hosts.get()) {
            if (!vivo || estado == Estado.ESPERANDO_CODIGO) return Resultado.CORTADO;
            Socket plano = conectar(host, puertoControl);
            if (plano == null) {
                detalle = "Nadie responde en " + host + ":" + puertoControl + ".";
                continue;
            }
            respondio = true;
            SSLSocket s = null;
            try {
                s = (SSLSocket) fabrica.createSocket(plano, host, puertoControl, true);
                s.setUseClientMode(true);
                s.setSoTimeout(SIN_MENSAJES_MS);
                s.startHandshake();
                if (!servidorConocido(s)) {
                    cerrar(s);
                    detalle = "La tele cambió su certificado: hay que vincular de nuevo.";
                    return Resultado.RECHAZADO;
                }
                return atender(s);
            } catch (SSLException e) {
                cerrar(s != null ? s : plano);
                detalle = "La tele no reconoce a Umbral TV (" + e.getMessage() + ").";
                return Resultado.RECHAZADO;      // la tele no conoce este certificado: falta vincular
            } catch (IOException e) {
                cerrar(s != null ? s : plano);
                detalle = "Se cortó la conexión con " + host + ":" + puertoControl + " (" + e.getMessage() + ").";
                if (!vinculadaAntes()) return Resultado.RECHAZADO;
            }
        }
        return respondio ? Resultado.CORTADO : Resultado.SIN_SERVICIO;
    }

    private Resultado atender(SSLSocket s) throws IOException {
        InputStream in = s.getInputStream();
        synchronized (salida) {
            control = s;
            controlOut = s.getOutputStream();
            tieneImeContador = false;
            tieneCampoContador = false;
        }
        boolean llego = false;
        try {
            while (vivo) {
                byte[] m;
                try {
                    m = Proto.recibir(in, 1 << 20);
                } catch (SocketTimeoutException e) {
                    break;
                }
                if (m == null) break;
                llego = true;
                manejar(m);
            }
            if (conectado()) return Resultado.CORTADO_TRAS_CONECTAR;
            detalle = "La tele cerró la conexión sin responder.";
            // Sin ningún mensaje y sin haberse vinculado nunca: la tele rechazó el certificado.
            return llego || vinculadaAntes() ? Resultado.CORTADO : Resultado.RECHAZADO;
        } catch (SSLException e) {
            // Con TLS 1.3 el rechazo del certificado llega recién al leer.
            if (!conectado() && !llego) detalle = "La tele no reconoce a Umbral TV (" + e.getMessage() + ").";
            return conectado() || llego ? Resultado.CORTADO_TRAS_CONECTAR : Resultado.RECHAZADO;
        } catch (IOException e) {
            if (conectado()) return Resultado.CORTADO_TRAS_CONECTAR;
            detalle = "Se cortó la conexión de control (" + e.getMessage() + ").";
            return llego || vinculadaAntes() ? Resultado.CORTADO : Resultado.RECHAZADO;
        } finally {
            synchronized (salida) {
                control = null;
                controlOut = null;
            }
            cerrar(s);
        }
    }

    private void manejar(byte[] m) throws IOException {
        byte[] sub;
        if ((sub = Proto.sub(m, 1)) != null) {                       // remote_configure
            funciones = (int) (FUNCIONES & Proto.numero(sub, 1, FUNCIONES));
            Proto info = Proto.nuevo().numero(3, 1).texto(4, "1").texto(5, "atvremote").texto(6, "1.0.0");
            responder(Proto.nuevo().mensaje(1, Proto.nuevo().numero(1, funciones).mensaje(2, info)));
        } else if (Proto.tiene(m, 2)) {                               // remote_set_active
            responder(Proto.nuevo().mensaje(2, Proto.nuevo().numero(1, funciones)));
        } else if (Proto.tiene(m, 8)) {                               // remote_ping_request
            long v = Proto.numero(Proto.sub(m, 8), 1, 0);
            responder(Proto.nuevo().mensaje(9, Proto.nuevo().numero(1, v)));
        } else if ((sub = Proto.sub(m, 20)) != null) {                // remote_ime_key_inject
            byte[] app = Proto.sub(sub, 1);
            byte[] campo = Proto.sub(sub, 2);
            imeContador = (int) Proto.numero(app, 1, 0);
            campoContador = (int) Proto.numero(campo, 1, 0);
            tieneImeContador = imeContador != 0;
            tieneCampoContador = campoContador != 0;
            String paquete = Proto.texto(app, 12);
            if (paquete != null && !paquete.isEmpty()) avisarApp(paquete);
        } else if ((sub = Proto.sub(m, 22)) != null) {                // remote_ime_show_request
            byte[] campo = Proto.sub(sub, 2);
            if (campo != null) {
                campoContador = (int) Proto.numero(campo, 1, 0);
                tieneCampoContador = true;
            }
        } else if ((sub = Proto.sub(m, 21)) != null) {                // remote_ime_batch_edit
            if (!tieneImeContador) imeContador = (int) Proto.numero(sub, 1, 0);
            if (!tieneCampoContador) campoContador = (int) Proto.numero(sub, 2, 0);
        } else if ((sub = Proto.sub(m, 30)) != null) {                // remote_voice_begin: la tele abrió la sesión de voz
            synchronized (voz) {
                if (vozPedida) {
                    vozSesion = (int) Proto.numero(sub, 1, 0);
                    vozLlego = true;
                    voz.notifyAll();
                }
            }
        } else if ((sub = Proto.sub(m, 32)) != null) {                // remote_voice_end: el Asistente dejó de escuchar
            try {
                oyente.vozTerminada((int) Proto.numero(sub, 1, 0));
            } catch (RuntimeException ignorado) {
                // solo es un aviso
            }
        } else if (Proto.tiene(m, 40)) {                              // remote_start: lista para recibir
            marcarVinculada();
            detalle = "";
            cambiar(Estado.CONECTADO);
        }
    }

    private void responder(Proto p) throws IOException {
        synchronized (salida) {
            if (controlOut == null) throw new IOException("sin conexión");
            Proto.enviar(controlOut, p.listo());
        }
    }

    /* ---------- vinculación ---------- */

    /** Pide a la tele que muestre un código. Al rato el estado pasa a ESPERANDO_CODIGO. */
    synchronized void vincular() {
        if (hiloVinculacion != null && hiloVinculacion.isAlive()) return;
        hiloVinculacion = new Thread(this::pedirCodigo, "umbral-vincular");
        hiloVinculacion.setDaemon(true);
        hiloVinculacion.start();
    }

    private void pedirCodigo() {
        cerrar(vinculando);
        vinculando = null;
        try {
            preparar();
        } catch (GeneralSecurityException | IOException | RuntimeException e) {
            detalle = "No se pudo crear el certificado de Umbral TV: " + e;
            cambiar(Estado.SIN_VINCULAR);
            avisarVinculacion(false, detalle);
            return;
        }
        boolean respondio = false;
        for (String host : hosts.get()) {
            Socket plano = conectar(host, puertoVincular);
            if (plano == null) {
                detalle = "Nadie responde en " + host + ":" + puertoVincular + ".";
                continue;
            }
            respondio = true;
            SSLSocket s = null;
            try {
                s = (SSLSocket) fabrica.createSocket(plano, host, puertoVincular, true);
                s.setUseClientMode(true);
                s.setSoTimeout(10000);
                s.startHandshake();
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                Proto.enviar(out, externo(10, Proto.nuevo().texto(1, "atvremote").texto(2, nombre)));
                esperar(in, 11);
                Proto hex6 = Proto.nuevo().numero(1, 3).numero(2, 6);   // hexadecimal, 6 símbolos
                Proto.enviar(out, externo(20, Proto.nuevo().mensaje(1, hex6).numero(3, 1)));
                esperar(in, 20);
                Proto.enviar(out, externo(30, Proto.nuevo().mensaje(1, hex6).numero(2, 1)));
                esperar(in, 31);
                vinculando = s;
                detalle = "";
                cambiar(Estado.ESPERANDO_CODIGO);   // la tele ya muestra el código
                avisarVinculacion(true, "");
                return;
            } catch (IOException | RuntimeException e) {
                cerrar(s != null ? s : plano);
                detalle = "La tele no mostró el código (" + host + ":" + puertoVincular + ": " + e.getMessage() + ").";
            }
        }
        cambiar(respondio ? Estado.SIN_VINCULAR : Estado.NO_DISPONIBLE);
        avisarVinculacion(false, respondio ? detalle
                : "Esta tele no tiene el servicio de control remoto de Google (" + detalle + ")");
    }

    /**
     * Termina de vincular con el código que muestra la tele.
     * Devuelve null si salió bien, o un mensaje para mostrar en el celular.
     */
    String codigo(String escrito) {
        SSLSocket s = vinculando;
        if (s == null || estado != Estado.ESPERANDO_CODIGO) {
            return "Primero toca Vincular para que la tele muestre un código.";
        }
        String c = escrito == null ? "" : escrito.toUpperCase(Locale.ROOT).replaceAll("[^0-9A-F]", "");
        if (c.length() != 6) return "El código tiene 6 caracteres (números y letras de la A a la F).";
        byte[] secreto;
        try {
            secreto = secreto(cert, s.getSession().getPeerCertificates()[0], c);
        } catch (GeneralSecurityException | IOException | RuntimeException e) {
            return "No se pudo leer el certificado de la tele. Toca Vincular otra vez.";
        }
        if (secreto == null) return "El código no coincide. Revisa las letras y los números.";
        try {
            s.setSoTimeout(10000);
            Proto.enviar(s.getOutputStream(), externo(40, Proto.nuevo().bytes(1, secreto)));
            esperar(s.getInputStream(), 41);
        } catch (IOException e) {
            cerrar(s);
            vinculando = null;
            cambiar(Estado.SIN_VINCULAR);
            return "La tele no aceptó el código. Toca Vincular para intentarlo de nuevo.";
        }
        cerrar(s);
        vinculando = null;
        borrarHuella();
        recienVinculada = System.nanoTime();
        cambiar(Estado.CONECTANDO);
        despertar();
        return null;
    }

    /**
     * SHA-256 de módulo y exponente del cliente y de la tele, más los 4 últimos caracteres del código.
     * El primer byte tiene que coincidir con los 2 primeros caracteres; si no, el código está mal (null).
     */
    static byte[] secreto(Certificado cliente, Certificate tele, String codigo) throws GeneralSecurityException {
        RSAPublicKey c = (RSAPublicKey) cliente.cert.getPublicKey();
        RSAPublicKey t = (RSAPublicKey) tele.getPublicKey();
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        h.update(Certificado.sinSigno(c.getModulus()));
        h.update(Certificado.sinSigno(c.getPublicExponent()));
        h.update(Certificado.sinSigno(t.getModulus()));
        h.update(Certificado.sinSigno(t.getPublicExponent()));
        h.update(hex(codigo.substring(2)));
        byte[] r = h.digest();
        return (r[0] & 0xFF) == Integer.parseInt(codigo.substring(0, 2), 16) ? r : null;
    }

    private static byte[] externo(int campo, Proto contenido) {
        return Proto.nuevo().numero(1, 2).numero(2, 200).mensaje(campo, contenido).listo();
    }

    private static byte[] esperar(InputStream in, int campo) throws IOException {
        byte[] m = Proto.recibir(in, 1 << 16);
        if (m == null) throw new EOFException("la tele cerró la conexión");
        long st = Proto.numero(m, 2, 200);
        if (st != 200) throw new IOException("la tele respondió " + st);
        byte[] sub = Proto.sub(m, campo);
        if (sub == null) throw new IOException("respuesta inesperada de la tele");
        return sub;
    }

    /* ---------- certificado y huella de la tele ---------- */

    private synchronized void preparar() throws GeneralSecurityException, IOException {
        if (fabrica != null) return;
        cert = Certificado.cargarOCrear(carpeta, nombre);
        fabrica = cert.fabrica();
    }

    /** La primera conexión de control después de vincular guarda la huella de la tele; las demás la comparan. */
    private boolean servidorConocido(SSLSocket s) {
        try {
            String suya = Certificado.huella(s.getSession().getPeerCertificates()[0]);
            File f = new File(carpeta, "control-tv.tele");
            if (!f.isFile()) {
                Certificado.escribir(f, suya.getBytes(StandardCharsets.US_ASCII));
                return true;
            }
            return suya.equals(new String(Certificado.leer(f), StandardCharsets.US_ASCII).trim());
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            return false;
        }
    }

    private void borrarHuella() {
        File f = new File(carpeta, "control-tv.tele");
        if (f.isFile() && !f.delete()) f.deleteOnExit();
    }

    /** true si alguna vez la tele aceptó la conexión de control (se vinculó bien). */
    private boolean vinculadaAntes() {
        return new File(carpeta, "control-tv.ok").isFile();
    }

    private void marcarVinculada() {
        try {
            if (!vinculadaAntes()) Certificado.escribir(new File(carpeta, "control-tv.ok"), new byte[]{'1'});
        } catch (IOException ignorado) {
            // solo afecta cómo se interpreta un corte
        }
    }

    /* ---------- utilidades ---------- */

    private void cambiar(Estado e) {
        if (estado == e) return;
        estado = e;
        try {
            oyente.estado(e);
        } catch (RuntimeException ignorado) {
            // un oyente con problemas no corta la conexión
        }
    }

    private void avisarVinculacion(boolean ok, String texto) {
        try {
            oyente.vinculacion(ok, texto);
        } catch (RuntimeException ignorado) {
            // ídem
        }
    }

    private void avisarApp(String paquete) {
        try {
            oyente.app(paquete);
        } catch (RuntimeException ignorado) {
            // ídem
        }
    }

    private static Socket conectar(String host, int puerto) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, puerto), 3000);
            s.setTcpNoDelay(true);   // cada tecla sale al tiro, sin esperar a juntar más datos
            return s;
        } catch (IOException | RuntimeException e) {
            cerrar(s);
            return null;
        }
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }

    private void dormir(long ms) {
        synchronized (espera) {
            try {
                espera.wait(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void despertar() {
        synchronized (espera) {
            espera.notifyAll();
        }
    }

    private static void cerrar(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (IOException | RuntimeException ignorado) {
            // ya estaba cerrado
        }
    }
}

package com.codezxmax.umbral;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Nombre fijo de la tele en la red de la casa: contesta "umbral-xxxx.local" (mDNS, RFC 6762) con la IP que la tele
 * tenga en ese momento. Así el control del celular la sigue encontrando aunque la tele se cambie de Wi-Fi o de IP.
 * iPhone resuelve los nombres .local desde siempre, y Android desde fines de 2021.
 */
final class NombreLocal {

    static final int PUERTO_MDNS = 5353;
    private static final String GRUPO_V4 = "224.0.0.251";
    private static final String GRUPO_V6 = "ff02::fb";
    private static final int TIPO_A = 1;
    private static final int TIPO_AAAA = 28;
    private static final int TIPO_TODO = 255;
    private static final int CLASE_IN = 1;
    /** Respuestas a consultas directas (las de Android): la RFC pide 10 segundos como máximo. */
    private static final int TTL_DIRECTO = 10;
    private static final int TTL_GRUPO = 120;

    private final String nombre;
    private final int puerto;
    private final Supplier<String> ipPrincipal;
    private volatile MulticastSocket socket;
    private volatile boolean activo;
    private volatile boolean escuchando;

    /** nombre: "umbral-7f3a.local". ipPrincipal: la IPv4 de la red activa (o null). */
    NombreLocal(String nombre, int puerto, Supplier<String> ipPrincipal) {
        this.nombre = nombre.toLowerCase(Locale.ROOT);
        this.puerto = puerto;
        this.ipPrincipal = ipPrincipal;
    }

    String nombre() {
        return nombre;
    }

    /** Está contestando (abrió el puerto y se unió al grupo): recién ahí se muestra el nombre fijo. */
    boolean escuchando() {
        return escuchando;
    }

    synchronized void iniciar() {
        if (activo) return;
        activo = true;
        arrancar();
    }

    /** La red cambió (otro Wi-Fi, otra IP): se une de nuevo al grupo y avisa la IP nueva. */
    synchronized void reiniciar() {
        if (!activo) return;
        cerrar(socket);
        socket = null;
        escuchando = false;
        arrancar();
    }

    synchronized void detener() {
        activo = false;
        cerrar(socket);
        socket = null;
        escuchando = false;
    }

    private void arrancar() {
        Thread t = new Thread(this::atender, "umbral-nombre-local");
        t.setDaemon(true);
        t.start();
    }

    private void atender() {
        MulticastSocket s = null;
        try {
            s = new MulticastSocket(null);
            s.setReuseAddress(true);   // Android también puede estar escuchando en 5353
            s.bind(new InetSocketAddress(puerto));
            unirse(s);
            s.setTimeToLive(255);
            synchronized (this) {
                if (!activo) return;
                MulticastSocket viejo = socket;
                socket = s;
                escuchando = true;
                if (viejo != null && viejo != s) cerrar(viejo);
            }
            final MulticastSocket esta = s;
            Thread aviso = new Thread(() -> anunciar(esta), "umbral-nombre-aviso");   // sin hacer esperar a nadie
            aviso.setDaemon(true);
            aviso.start();
            byte[] buf = new byte[1500];
            while (activo && socket == s) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                s.receive(p);
                atender(s, p);
            }
        } catch (IOException | RuntimeException e) {
            // se cerró por un cambio de red o porque se detuvo: reiniciar() abre otro
        } finally {
            synchronized (this) {
                if (socket == s) {
                    socket = null;
                    escuchando = false;
                }
            }
            cerrar(s);
        }
    }

    /** Se une al grupo mDNS en cada red de la tele (Wi-Fi, cable). */
    private static void unirse(MulticastSocket s) {
        boolean alguno = false;
        try {
            InetAddress v4 = InetAddress.getByName(GRUPO_V4);
            InetAddress v6 = InetAddress.getByName(GRUPO_V6);
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback() || !nif.supportsMulticast()) continue;
                boolean con4 = false;
                boolean con6 = false;
                for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
                    if (ia.getAddress() instanceof Inet4Address) con4 = true;
                    else if (ia.getAddress() instanceof Inet6Address && ia.getAddress().isLinkLocalAddress()) con6 = true;
                }
                if (con4) alguno |= unir(s, v4, nif);
                if (con6) unir(s, v6, nif);
            }
            if (!alguno) s.joinGroup(v4);
        } catch (IOException | RuntimeException ignorado) {
            // sin grupo: igual contesta lo que le pregunten directo
        }
    }

    private static boolean unir(MulticastSocket s, InetAddress grupo, NetworkInterface nif) {
        try {
            s.joinGroup(new InetSocketAddress(grupo, 0), nif);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Al empezar (y tras un cambio de red) avisa dos veces la IP, como pide la RFC, para que nadie use la vieja. */
    private void anunciar(MulticastSocket s) {
        try {
            byte[] ip = ipDe(ipPrincipal.get());
            if (ip == null) return;
            byte[] aviso = paraGrupo(nombre, ip);
            InetAddress grupo = InetAddress.getByName(GRUPO_V4);
            for (int i = 0; i < 2 && activo && socket == s; i++) {
                if (i > 0) Thread.sleep(1000);
                s.send(new DatagramPacket(aviso, aviso.length, grupo, PUERTO_MDNS));
            }
        } catch (IOException | InterruptedException | RuntimeException ignorado) {
            // se avisa en la próxima pregunta
        }
    }

    private void atender(MulticastSocket s, DatagramPacket p) {
        boolean directo = p.getPort() != PUERTO_MDNS;   // consulta de una sola vez (la de Android): se contesta directo
        Respuesta r = responder(p.getData(), p.getLength(), nombre, ipPara(p.getAddress()), directo);
        if (r == null) return;
        try {
            if (directo || p.getAddress() instanceof Inet6Address) {
                s.send(new DatagramPacket(r.datos, r.datos.length, p.getAddress(), p.getPort()));
            } else {
                s.send(new DatagramPacket(r.datos, r.datos.length, InetAddress.getByName(GRUPO_V4), PUERTO_MDNS));
                if (r.unicast) s.send(new DatagramPacket(r.datos, r.datos.length, p.getAddress(), p.getPort()));
            }
        } catch (IOException | RuntimeException ignorado) {
            // se volverá a preguntar
        }
    }

    /** La IPv4 de la tele que está en la misma red que quien pregunta; si no, la de la red activa. */
    private byte[] ipPara(InetAddress origen) {
        if (origen instanceof Inet4Address) {
            byte[] o = origen.getAddress();
            try {
                for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    if (!nif.isUp() || nif.isLoopback()) continue;
                    for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
                        InetAddress a = ia.getAddress();
                        if (a instanceof Inet4Address && mismaRed(a.getAddress(), o, ia.getNetworkPrefixLength())) {
                            return a.getAddress();
                        }
                    }
                }
            } catch (SocketException | RuntimeException ignorado) {
                // se usa la principal
            }
        }
        return ipDe(ipPrincipal.get());
    }

    static boolean mismaRed(byte[] a, byte[] b, int prefijo) {
        if (a.length != b.length || prefijo <= 0 || prefijo > a.length * 8) return false;
        for (int bit = 0; bit < prefijo; bit++) {
            int mascara = 0x80 >> (bit % 8);
            if ((a[bit / 8] & mascara) != (b[bit / 8] & mascara)) return false;
        }
        return true;
    }

    private static byte[] ipDe(String ip) {
        if (ip == null || !ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return null;
        try {
            return InetAddress.getByName(ip).getAddress();   // es una IP escrita: no consulta nada
        } catch (IOException e) {
            return null;
        }
    }

    /* ---------- paquetes DNS ---------- */

    static final class Respuesta {
        final byte[] datos;
        final boolean unicast;   // la pregunta pidió respuesta directa (bit QU)

        Respuesta(byte[] datos, boolean unicast) {
            this.datos = datos;
            this.unicast = unicast;
        }
    }

    /**
     * Si el paquete pregunta por este nombre, arma la respuesta; si no, null. directo: consulta de una sola
     * vez (puerto distinto de 5353), que se contesta con el mismo id y repitiendo la pregunta.
     */
    static Respuesta responder(byte[] q, int largo, String nombre, byte[] ipv4, boolean directo) {
        if (largo < 12) return null;
        int banderas = u16(q, 2);
        if ((banderas & 0x8000) != 0 || ((banderas >> 11) & 0xF) != 0) return null;   // respuesta, u otra cosa
        int preguntas = u16(q, 4);
        int pos = 12;
        for (int i = 0; i < preguntas; i++) {
            int[] fin = new int[1];
            String n = leerNombre(q, largo, pos, fin);
            if (n == null || fin[0] + 4 > largo) return null;
            int tipo = u16(q, fin[0]);
            int clase = u16(q, fin[0] + 2);
            pos = fin[0] + 4;
            if (!n.equalsIgnoreCase(nombre)) continue;
            int c = clase & 0x7FFF;
            if (c != CLASE_IN && c != TIPO_TODO) continue;
            boolean conIp = (tipo == TIPO_A || tipo == TIPO_TODO) && ipv4 != null;
            if (directo && (conIp || tipo == TIPO_AAAA)) {
                // AAAA: se contesta "no hay" de inmediato, para que el celular no se quede esperando
                return new Respuesta(directa(q, nombre, tipo, conIp ? ipv4 : null), false);
            }
            if (!directo && conIp) return new Respuesta(paraGrupo(nombre, ipv4), (clase & 0x8000) != 0);
        }
        return null;
    }

    /** Respuesta a una consulta de una sola vez: mismo id, la pregunta repetida y la IP (si hay). */
    private static byte[] directa(byte[] q, String nombre, int tipo, byte[] ipv4) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(q[0]);
        b.write(q[1]);
        escribir16(b, 0x8400);                 // respuesta con autoridad
        escribir16(b, 1);
        escribir16(b, ipv4 != null ? 1 : 0);
        escribir16(b, 0);
        escribir16(b, 0);
        escribirNombre(b, nombre);
        escribir16(b, tipo);
        escribir16(b, CLASE_IN);
        if (ipv4 != null) {
            escribir16(b, 0xC00C);             // el mismo nombre de la pregunta
            escribir16(b, TIPO_A);
            escribir16(b, CLASE_IN);
            escribir32(b, TTL_DIRECTO);
            escribir16(b, 4);
            b.write(ipv4, 0, 4);
        }
        return b.toByteArray();
    }

    /** Respuesta para todo el grupo (también el aviso al empezar): reemplaza lo que otros tengan guardado. */
    static byte[] paraGrupo(String nombre, byte[] ipv4) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        escribir16(b, 0);
        escribir16(b, 0x8400);
        escribir16(b, 0);
        escribir16(b, 1);
        escribir16(b, 0);
        escribir16(b, 0);
        escribirNombre(b, nombre);
        escribir16(b, TIPO_A);
        escribir16(b, 0x8000 | CLASE_IN);     // "cache flush": la IP anterior ya no vale
        escribir32(b, TTL_GRUPO);
        escribir16(b, 4);
        b.write(ipv4, 0, 4);
        return b.toByteArray();
    }

    /** Lee un nombre (con punteros de compresión). fin[0] queda donde sigue el paquete. null si viene mal. */
    static String leerNombre(byte[] q, int largo, int pos, int[] fin) {
        StringBuilder n = new StringBuilder();
        int p = pos;
        int saltos = 0;
        boolean salto = false;
        while (true) {
            if (p >= largo) return null;
            int l = q[p] & 0xFF;
            if (l == 0) {
                if (!salto) fin[0] = p + 1;
                return n.toString();
            }
            if ((l & 0xC0) == 0xC0) {
                if (p + 1 >= largo || ++saltos > 16) return null;
                if (!salto) fin[0] = p + 2;
                salto = true;
                p = ((l & 0x3F) << 8) | (q[p + 1] & 0xFF);
                continue;
            }
            if ((l & 0xC0) != 0 || p + 1 + l > largo) return null;
            if (n.length() > 0) n.append('.');
            n.append(new String(q, p + 1, l, StandardCharsets.UTF_8));
            p += 1 + l;
        }
    }

    private static void escribirNombre(ByteArrayOutputStream b, String nombre) {
        for (String parte : nombre.split("\\.")) {
            byte[] d = parte.getBytes(StandardCharsets.UTF_8);
            b.write(d.length);
            b.write(d, 0, d.length);
        }
        b.write(0);
    }

    private static int u16(byte[] q, int p) {
        return ((q[p] & 0xFF) << 8) | (q[p + 1] & 0xFF);
    }

    private static void escribir16(ByteArrayOutputStream b, int v) {
        b.write((v >> 8) & 0xFF);
        b.write(v & 0xFF);
    }

    private static void escribir32(ByteArrayOutputStream b, int v) {
        escribir16(b, (v >> 16) & 0xFFFF);
        escribir16(b, v & 0xFFFF);
    }

    private static void cerrar(MulticastSocket s) {
        if (s != null) s.close();
    }
}

package com.codezxmax.umbral;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;

/**
 * Cliente mínimo de ADB: Umbral TV se conecta a la depuración por red de la propia tele (127.0.0.1:5555)
 * y aprieta teclas en cualquier app con "input keyevent", igual que "adb shell input keyevent" desde un PC.
 * La primera vez la tele pregunta si permite la depuración desde esta llave.
 *
 * Protocolo: packages/modules/adb/protocol.txt de AOSP. Cada mensaje tiene 24 bytes en little endian
 * (comando, arg0, arg1, largo, suma de los bytes, comando ^ 0xFFFFFFFF) y después los datos.
 */
final class Adb implements Closeable {

    static final int CNXN = 0x4e584e43;
    static final int AUTH = 0x48545541;
    static final int OPEN = 0x4e45504f;
    static final int OKAY = 0x59414b4f;
    static final int CLSE = 0x45534c43;
    static final int WRTE = 0x45545257;

    private static final int VERSION = 0x01000000;   // con suma de verificación: la entienden todos los adbd
    private static final int MAX_DATOS = 4096;
    private static final int TOKEN = 1;
    private static final int FIRMA = 2;
    private static final int LLAVE = 3;
    private static final byte[] VACIO = new byte[0];

    /** DigestInfo de SHA-1: adbd verifica la firma como si el token fuera un hash SHA-1 (RSA_sign con NID_sha1). */
    private static final byte[] PREFIJO_SHA1 = {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    /** La tele no tiene la depuración por red encendida (nadie escucha en el puerto). */
    static final class SinDepuracion extends IOException {
        SinDepuracion(String m) {
            super(m);
        }
    }

    /** Nadie aceptó en la tele el aviso "¿Permitir la depuración?". */
    static final class SinPermiso extends IOException {
        SinPermiso(String m) {
            super(m);
        }
    }

    /** La orden no alcanzó a salir: se puede volver a mandar sin riesgo de repetirla. */
    static final class NoEnviado extends IOException {
        NoEnviado(String m) {
            super(m);
        }
    }

    interface Permiso {
        /** La tele está mostrando "¿Permitir la depuración?" y espera que alguien acepte con el control. */
        void pidiendo();
    }

    static final class Mensaje {
        final int comando;
        final int arg0;
        final int arg1;
        final byte[] datos;

        Mensaje(int comando, int arg0, int arg1, byte[] datos) {
            this.comando = comando;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.datos = datos;
        }
    }

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final Object escritura = new Object();
    private final Semaphore libre = new Semaphore(0);   // se puede mandar el próximo WRTE
    private final StringBuilder salida = new StringBuilder();
    private final int local = 1;
    private volatile int remoto;
    private volatile boolean abierto = true;
    private int maxDatos = MAX_DATOS;
    private int marcas;

    private Adb(Socket socket) throws IOException {
        this.socket = socket;
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
    }

    /**
     * Se conecta y se autentica. Si la tele no conoce la llave, manda la llave pública y espera hasta
     * esperaPermisoMs a que alguien acepte en la tele (aviso.pidiendo() se llama en ese momento).
     */
    static Adb conectar(String host, int puerto, PrivateKey llave, RSAPublicKey publica, String nombre,
                        int esperaPermisoMs, Permiso aviso) throws IOException, GeneralSecurityException {
        return conectar(host, puerto, llave, publica, nombre, esperaPermisoMs, aviso, true);
    }

    /**
     * Igual, pero con pedirPermiso en false nunca manda la llave pública: si la tele no la tiene aceptada,
     * falla con SinPermiso sin mostrar el aviso «¿Permitir la depuración?» en la pantalla.
     */
    static Adb conectar(String host, int puerto, PrivateKey llave, RSAPublicKey publica, String nombre,
                        int esperaPermisoMs, Permiso aviso, boolean pedirPermiso)
            throws IOException, GeneralSecurityException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, puerto), 2500);
        } catch (IOException e) {
            cerrar(s);
            throw new SinDepuracion(host + ":" + puerto + " no responde (" + e.getMessage() + ")");
        }
        Adb a = new Adb(s);
        boolean mandoLlave = false;
        try {
            s.setTcpNoDelay(true);
            s.setSoTimeout(8000);
            a.mandar(CNXN, VERSION, MAX_DATOS, "host::\0".getBytes(StandardCharsets.US_ASCII));
            boolean firmo = false;
            while (true) {
                Mensaje m = a.leer();
                if (m.comando == CNXN) {
                    if (m.arg1 > 0) a.maxDatos = Math.max(256, Math.min(MAX_DATOS, m.arg1));
                    s.setSoTimeout(0);
                    return a;
                }
                if (m.comando != AUTH || m.arg0 != TOKEN) {
                    throw new IOException("adbd respondió " + nombre(m.comando));
                }
                if (!firmo) {
                    firmo = true;
                    a.mandar(AUTH, FIRMA, 0, firmar(llave, m.datos));
                } else if (!pedirPermiso) {
                    throw new SinPermiso("la tele no tiene aceptada esta llave");
                } else if (!mandoLlave) {
                    mandoLlave = true;
                    a.mandar(AUTH, LLAVE, 0, llavePublica(publica, nombre));
                    if (aviso != null) aviso.pidiendo();
                    s.setSoTimeout(esperaPermisoMs);
                } else {
                    throw new SinPermiso("la tele no aceptó la llave");
                }
            }
        } catch (SocketTimeoutException e) {
            a.close();
            if (mandoLlave) throw new SinPermiso("nadie aceptó el aviso de depuración en la tele");
            throw new IOException("adbd no respondió", e);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            a.close();
            throw e;
        }
    }

    /** Abre una shell en la tele. Los comandos van por ahí, uno detrás de otro. */
    void abrirShell() throws IOException {
        abrirServicio("shell:");
    }

    /** Abre un servicio de adbd en esta conexión: "shell:" para comandos, "sync:" para copiar archivos. */
    void abrirServicio(String servicio) throws IOException {
        mandar(OPEN, local, 0, (servicio + "\0").getBytes(StandardCharsets.UTF_8));   // un Wi-Fi puede llamarse "Muñoz"
        socket.setSoTimeout(8000);
        try {
            while (true) {
                Mensaje m = leer();
                if (m.comando == OKAY && m.arg1 == local) {
                    remoto = m.arg0;
                    break;
                }
                if (m.comando == CLSE) throw new IOException("adbd no abrió " + servicio);
            }
            socket.setSoTimeout(0);
        } catch (IOException e) {
            close();
            throw e;
        }
        libre.release();
        Thread t = new Thread(this::leerSiempre, "umbral-adb");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Manda una línea a la shell y espera a que termine (hasta esperaMs).
     * Devuelve false si no alcanzó a terminar en ese tiempo (el comando igual quedó enviado).
     */
    boolean ejecutar(String comando, long esperaMs) throws IOException {
        int n = ++marcas;
        // La shell imprime UMB_<n*7>_OK al terminar. El eco de la línea muestra la cuenta sin hacer,
        // así que solo calza cuando el comando de verdad terminó.
        String fin = "UMB_" + (n * 7) + "_OK";
        escribir((comando + "; echo UMB_$((" + n + "*7))_OK\n").getBytes(StandardCharsets.UTF_8));   // NoEnviado si no salió
        long limite = System.currentTimeMillis() + esperaMs;
        synchronized (salida) {
            while (true) {
                if (salida.indexOf(fin) >= 0) return true;
                if (!abierto) throw new IOException("se cortó la conexión con adbd");
                long falta = limite - System.currentTimeMillis();
                if (falta <= 0) return false;
                try {
                    salida.wait(falta);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
    }

    boolean abierto() {
        return abierto;
    }

    /**
     * Copia un archivo a la tele, como "adb push" (servicio "sync:", SYNC.TXT de AOSP): un pedido SEND con
     * "ruta,modo", el contenido en pedidos DATA de hasta 64 KB y DONE con la fecha; adbd responde OKAY o FAIL.
     * Usa la conexión entera: después hay que cerrarla.
     */
    void enviarArchivo(InputStream datos, String ruta, int modo, long esperaMs) throws IOException {
        abrirServicio("sync:");
        byte[] destino = (ruta + "," + modo).getBytes(StandardCharsets.UTF_8);
        byte[] pedido = new byte[8 + destino.length];
        System.arraycopy(pedidoSync("SEND", destino.length), 0, pedido, 0, 8);
        System.arraycopy(destino, 0, pedido, 8, destino.length);
        escribir(pedido);
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = llenar(datos, buf)) > 0) {
            byte[] parte = new byte[8 + n];
            System.arraycopy(pedidoSync("DATA", n), 0, parte, 0, 8);
            System.arraycopy(buf, 0, parte, 8, n);
            escribir(parte);
        }
        escribir(pedidoSync("DONE", (int) (System.currentTimeMillis() / 1000L)));
        String r = esperarSalida(esperaMs, "OKAY", "FAIL");
        if (!"OKAY".equals(r)) {
            throw new IOException(r == null ? "la tele no confirmó la copia" : "la tele rechazó la copia: " + textoSalida());
        }
        try {
            escribir(pedidoSync("QUIT", 0));
        } catch (IOException ignorado) {
            // el archivo ya quedó copiado
        }
    }

    /**
     * Para un servicio "shell:comando": espera hasta esperaMs a que el comando termine (adbd cierra el
     * canal) y devuelve lo que imprimió. Si no alcanza a terminar, devuelve lo que lleva.
     */
    String esperarCierre(long esperaMs) {
        long limite = System.currentTimeMillis() + esperaMs;
        synchronized (salida) {
            while (abierto) {
                long falta = limite - System.currentTimeMillis();
                if (falta <= 0) break;
                try {
                    salida.wait(falta);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return salida.toString();
        }
    }

    private static byte[] pedidoSync(String id, int valor) {
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .put(id.getBytes(StandardCharsets.US_ASCII)).putInt(valor).array();
    }

    /** Lee hasta llenar buf (o hasta que se acabe el archivo). */
    private static int llenar(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int r = in.read(buf, total, buf.length - total);
            if (r < 0) break;
            total += r;
        }
        return total;
    }

    private String textoSalida() {
        synchronized (salida) {
            return salida.toString().replaceAll("\\p{Cntrl}", "").trim();
        }
    }

    /** Manda texto tal cual a la shell (o al programa que esté corriendo en ella). */
    void escribirTexto(String texto) throws IOException {
        escribir(texto.getBytes(StandardCharsets.UTF_8));   // NoEnviado si no salió
    }

    /** Olvida lo que imprimió la shell hasta ahora (para buscar marcas nuevas). */
    void olvidarSalida() {
        synchronized (salida) {
            salida.setLength(0);
        }
    }

    boolean salidaContiene(String marca) {
        synchronized (salida) {
            return salida.indexOf(marca) >= 0;
        }
    }

    /** Espera hasta ms a que la salida contenga alguna de las marcas. Devuelve la que apareció, o null. */
    String esperarSalida(long ms, String... marcas) {
        long limite = System.currentTimeMillis() + ms;
        synchronized (salida) {
            while (true) {
                for (String m : marcas) if (salida.indexOf(m) >= 0) return m;
                long falta = limite - System.currentTimeMillis();
                if (falta <= 0 || !abierto) return null;
                try {
                    salida.wait(falta);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
    }

    @Override
    public void close() {
        abierto = false;
        cerrar(socket);
        synchronized (salida) {
            salida.notifyAll();
        }
        libre.release();
    }

    /* ---------- mensajes ---------- */

    /** Manda los datos en partes; cada parte espera el OKAY de la anterior. */
    private void escribir(byte[] datos) throws IOException {
        for (int i = 0; i < datos.length; i += maxDatos) {
            boolean primera = i == 0;
            try {
                if (!libre.tryAcquire(6, TimeUnit.SECONDS)) {
                    throw primera ? new NoEnviado("adbd no confirmó lo anterior") : new IOException("adbd dejó de confirmar");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw primera ? new NoEnviado("interrumpido") : new IOException("interrumpido");
            }
            if (!abierto) throw primera ? new NoEnviado("se cortó la conexión con adbd") : new IOException("se cortó la conexión con adbd");
            int n = Math.min(maxDatos, datos.length - i);
            byte[] parte = new byte[n];
            System.arraycopy(datos, i, parte, 0, n);
            try {
                mandar(WRTE, local, remoto, parte);
            } catch (IOException e) {
                throw primera ? new NoEnviado(e.getMessage()) : e;
            }
        }
    }

    private void leerSiempre() {
        try {
            while (abierto) {
                Mensaje m = leer();
                if (m.comando == WRTE && m.arg1 == local) {
                    synchronized (salida) {
                        salida.append(new String(m.datos, StandardCharsets.UTF_8));
                        if (salida.length() > 8192) salida.delete(0, salida.length() - 4096);
                        salida.notifyAll();
                    }
                    mandar(OKAY, local, remoto, VACIO);
                } else if (m.comando == OKAY && m.arg1 == local) {
                    libre.release();
                } else if (m.comando == CLSE) {
                    break;
                }
            }
        } catch (IOException | RuntimeException e) {
            // se cortó
        }
        close();
    }

    void mandar(int comando, int arg0, int arg1, byte[] datos) throws IOException {
        byte[] m = armar(comando, arg0, arg1, datos);
        synchronized (escritura) {
            out.write(m);
            out.flush();
        }
    }

    static byte[] armar(int comando, int arg0, int arg1, byte[] datos) {
        int suma = 0;
        for (byte b : datos) suma += b & 0xFF;
        ByteBuffer b = ByteBuffer.allocate(24 + datos.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(comando).putInt(arg0).putInt(arg1).putInt(datos.length).putInt(suma).putInt(~comando);
        b.put(datos);
        return b.array();
    }

    Mensaje leer() throws IOException {
        byte[] h = leerTodo(24);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        int comando = b.getInt();
        int arg0 = b.getInt();
        int arg1 = b.getInt();
        int largo = b.getInt();
        b.getInt();   // suma: los adbd nuevos mandan 0
        int magia = b.getInt();
        if (magia != ~comando) throw new IOException("mensaje de adbd inválido");
        if (largo < 0 || largo > 1024 * 1024) throw new IOException("mensaje de adbd demasiado grande");
        return new Mensaje(comando, arg0, arg1, largo == 0 ? VACIO : leerTodo(largo));
    }

    private byte[] leerTodo(int n) throws IOException {
        byte[] d = new byte[n];
        int leidos = 0;
        while (leidos < n) {
            int r = in.read(d, leidos, n - leidos);
            if (r < 0) throw new EOFException("adbd cerró la conexión");
            leidos += r;
        }
        return d;
    }

    /* ---------- llave ---------- */

    /** Firma PKCS#1 v1.5 del token tal como la espera adbd. */
    static byte[] firmar(PrivateKey llave, byte[] token) throws GeneralSecurityException {
        try {
            Signature s = Signature.getInstance("NONEwithRSA");
            s.initSign(llave);
            s.update(PREFIJO_SHA1);
            s.update(token);
            return s.sign();
        } catch (NoSuchAlgorithmException e) {
            // Relleno a mano: 00 01 FF..FF 00 + DigestInfo + token
            int k = 256;
            byte[] bloque = new byte[k];
            int datos = PREFIJO_SHA1.length + token.length;
            bloque[1] = 1;
            for (int i = 2; i < k - datos - 1; i++) bloque[i] = (byte) 0xFF;
            System.arraycopy(PREFIJO_SHA1, 0, bloque, k - datos, PREFIJO_SHA1.length);
            System.arraycopy(token, 0, bloque, k - token.length, token.length);
            Cipher c = Cipher.getInstance("RSA/ECB/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, llave);
            return c.doFinal(bloque);
        }
    }

    /**
     * Llave pública en el formato de Android (adb_keys): largo en palabras, -1/n[0] mod 2^32, módulo,
     * R² mod n y exponente, todo en little endian; en base64, seguido de un nombre.
     */
    static byte[] llavePublica(RSAPublicKey k, String nombre) {
        BigInteger n = k.getModulus();
        if (n.bitLength() > 2048) throw new IllegalArgumentException("la llave tiene que ser RSA de 2048 bits");
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32)).mod(r32);
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(n0inv.intValue());
        b.put(littleEndian(n, 256));
        b.put(littleEndian(rr, 256));
        b.putInt(k.getPublicExponent().intValue());
        return (ServidorRemoto.base64(b.array()) + " " + nombre + "\0").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] littleEndian(BigInteger v, int largo) {
        byte[] be = v.toByteArray();
        byte[] le = new byte[largo];
        for (int i = 0; i < largo && i < be.length; i++) le[i] = be[be.length - 1 - i];
        return le;
    }

    static String nombre(int comando) {
        byte[] b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(comando).array();
        return new String(b, StandardCharsets.US_ASCII);
    }

    private static void cerrar(Socket s) {
        try {
            s.close();
        } catch (IOException | RuntimeException ignorado) {
            // ya estaba cerrado
        }
    }
}

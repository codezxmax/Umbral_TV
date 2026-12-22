package com.codezxmax.umbral;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;

/**
 * Servidor web chico que corre en la tele para el control desde el celular:
 *  - entrega la página del control (archivos de assets/control),
 *  - /icono/<paquete> entrega el ícono de una app,
 *  - /ws abre un WebSocket por donde van las teclas, el texto y el estado (con &probar=1 solo confirma que
 *    la tele contesta en esa dirección y se cierra al tiro).
 * Todo lo que no es la página pide el código del QR (?t=...). Solo se escucha en la red de la casa.
 */
final class ServidorRemoto {

    interface Archivos {
        /** Contenido de un archivo de la página, o null si no existe. */
        byte[] leer(String ruta);
    }

    interface Manejador {
        void abierta(Sesion s);

        void mensaje(Sesion s, String texto);

        void cerrada(Sesion s);

        /** Imagen con el ícono de una app (PNG o WebP), o null. */
        byte[] icono(String paquete);
    }

    static final int MAX_MENSAJE = 64 * 1024;
    /** Cada cuánto la tele le pregunta al celular si sigue ahí. Contesta el navegador solo, aunque la página esté dormida. */
    private static final long PULSO_MS = 15_000;
    /** Sin nada del celular en este rato, la conexión se da por perdida. */
    private static final long PERDIDA_MS = 60_000;
    /** Lo mismo, si ese celular ya abrió otra conexión: lo más seguro es que la anterior haya quedado muerta. */
    private static final long REEMPLAZO_MS = 8_000;
    /** Uno cada medio segundo: si el puerto de siempre está ocupado, casi siempre es el servidor anterior cerrándose. */
    private static final int INTENTOS_PUERTO = 12;
    /** Entre un archivo y otro, el celular reutiliza la conexión; si no pide nada más en este rato, se cierra. */
    private static final int OCIO_MS = 5000;
    private static final int MAX_PEDIDOS = 100;

    private final Archivos archivos;
    private final Manejador manejador;
    private final Supplier<String> token;
    private final CopyOnWriteArrayList<Sesion> sesiones = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<String, Texto> textos = new ConcurrentHashMap<>();
    /** Todas las conexiones abiertas, también las que esperan otro pedido: al detenerse se cierran. */
    private final Set<Socket> abiertos = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor hilos = new ThreadPoolExecutor(2, 64, 30, TimeUnit.SECONDS,
            new SynchronousQueue<>(), r -> {
                Thread t = new Thread(r, "umbral-remoto");
                t.setDaemon(true);
                return t;
            });
    private ServerSocket servidor;
    private volatile boolean vivo;

    ServidorRemoto(Archivos archivos, Manejador manejador, Supplier<String> token) {
        this.archivos = archivos;
        this.manejador = manejador;
        this.token = token;
    }

    /**
     * Empieza a escuchar y devuelve el puerto. Insiste unos segundos con el preferido, porque es el que conocen los
     * celulares; si sigue ocupado, usa el primero libre que venga después. Puede demorar: no llamar del hilo principal.
     */
    int iniciar(int preferido) throws IOException {
        for (int i = 0; i < INTENTOS_PUERTO; i++) {
            try {
                return abrir(preferido, preferido);
            } catch (BindException e) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException x) {
                    throw new IOException(x);
                }
            }
        }
        return abrir(preferido, preferido + 9);
    }

    private synchronized int abrir(int desde, int hasta) throws IOException {
        if (vivo) return servidor.getLocalPort();
        if (hilos.isShutdown()) throw new IOException("el servidor ya se detuvo");
        IOException ultimo = null;
        for (int p = desde; p <= hasta; p++) {
            ServerSocket s = new ServerSocket();
            try {
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(p), 16);
                servidor = s;
                break;
            } catch (IOException e) {
                ultimo = e;
                s.close();
            }
        }
        if (servidor == null) throw ultimo;
        vivo = true;
        Thread t = new Thread(this::aceptar, "umbral-remoto-escucha");
        t.setDaemon(true);
        t.start();
        Thread v = new Thread(this::vigilar, "umbral-remoto-pulso");
        v.setDaemon(true);
        v.start();
        return servidor.getLocalPort();
    }

    synchronized void detener() {
        vivo = false;
        if (servidor != null) {
            try {
                servidor.close();
            } catch (IOException ignorado) {
                // ya estaba cerrado
            }
            servidor = null;
        }
        cerrarTodas();
        for (Socket c : abiertos) cerrar(c);
        hilos.shutdownNow();
    }

    int puerto() {
        ServerSocket s = servidor;
        return s == null ? -1 : s.getLocalPort();
    }

    int conectados() {
        return sesiones.size();
    }

    void difundir(String texto) {
        for (Sesion s : sesiones) s.enviar(texto);
    }

    /** Desconecta todos los celulares (por ejemplo, al cambiar el código del QR). */
    void cerrarTodas() {
        for (Sesion s : sesiones) s.cerrar();
    }

    /** Le toma el pulso a cada celular y suelta las conexiones que ya no contestan. */
    private void vigilar() {
        while (vivo) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
            long ahora = ahora();
            for (Sesion s : sesiones) {
                if (ahora - s.ultimo > PERDIDA_MS || (s.dudaDesde > s.ultimo && ahora - s.dudaDesde > REEMPLAZO_MS)) s.cerrar();
                else if (ahora - s.ultimoPulso >= PULSO_MS) s.pulso();
            }
        }
    }

    /** Reloj que no salta si cambia la hora (ms). */
    private static long ahora() {
        return System.nanoTime() / 1_000_000L;
    }

    private void aceptar() {
        while (vivo) {
            Socket c;
            try {
                c = servidor.accept();
            } catch (IOException e) {
                if (!vivo) return;
                try {
                    Thread.sleep(200);   // sin conexiones disponibles por un momento: no girar en vacío
                } catch (InterruptedException x) {
                    return;
                }
                continue;
            }
            try {
                hilos.execute(() -> atender(c));
            } catch (RejectedExecutionException e) {
                cerrar(c);   // demasiadas conexiones a la vez
            }
        }
    }

    /* ---------- HTTP ---------- */

    /** Un archivo de texto de la página, listo para mandar: normal, comprimido y con su marca de versión. */
    private static final class Texto {
        final byte[] datos;
        final byte[] gzip;
        final String marca;

        Texto(byte[] datos) {
            this.datos = datos;
            CRC32 crc = new CRC32();
            crc.update(datos, 0, datos.length);
            marca = "W/\"" + Long.toHexString(crc.getValue()) + "-" + Integer.toHexString(datos.length) + "\"";
            byte[] z = null;
            try {
                ByteArrayOutputStream b = new ByteArrayOutputStream(datos.length / 3 + 64);
                try (GZIPOutputStream g = new GZIPOutputStream(b)) {
                    g.write(datos);
                }
                if (b.size() < datos.length) z = b.toByteArray();
            } catch (IOException e) {
                // se manda sin comprimir
            }
            gzip = z;
        }
    }

    private void atender(Socket c) {
        abiertos.add(c);
        try {
            if (!vivo) return;
            c.setTcpNoDelay(true);
            // Con un búfer: sin él, cada letra de la cabecera es una lectura aparte del socket.
            InputStream in = new BufferedInputStream(c.getInputStream(), 8192);
            OutputStream out = c.getOutputStream();
            for (int n = 0; n < MAX_PEDIDOS && vivo; n++) {
                c.setSoTimeout(n == 0 ? 10000 : OCIO_MS);
                if (!pedido(c, in, out)) return;
            }
        } catch (IOException | RuntimeException e) {
            // el celular cortó o mandó algo raro
        } finally {
            abiertos.remove(c);
            cerrar(c);
        }
    }

    /** Atiende un pedido. Devuelve si la conexión sigue abierta para el próximo. */
    private boolean pedido(Socket c, InputStream in, OutputStream out) throws IOException {
        String cabecera = leerCabecera(in);
        if (cabecera == null) return false;
        String[] lineas = cabecera.split("\r\n");
        String[] pedido = lineas[0].split(" ");
        if (pedido.length < 3) {
            responder(out, 400, "text/plain", "Pedido inválido".getBytes(StandardCharsets.UTF_8), null, null, false);
            return false;
        }
        Map<String, String> h = new HashMap<>();
        for (int i = 1; i < lineas.length; i++) {
            int dos = lineas[i].indexOf(':');
            if (dos > 0) h.put(lineas[i].substring(0, dos).trim().toLowerCase(Locale.ROOT), lineas[i].substring(dos + 1).trim());
        }
        String metodo = pedido[0];
        String destino = pedido[1];
        int q = destino.indexOf('?');
        String ruta = URLDecoder.decode(q < 0 ? destino : destino.substring(0, q), "UTF-8");
        Map<String, String> params = parametros(q < 0 ? "" : destino.substring(q + 1));

        if (!metodo.equals("GET") && !metodo.equals("HEAD")) {
            // Puede traer un cuerpo que no se lee: esta conexión no sirve para otro pedido.
            responder(out, 405, "text/plain", "Método no permitido".getBytes(StandardCharsets.UTF_8), null, null, false);
            return false;
        }
        boolean solo = metodo.equals("HEAD");
        boolean seguir = pedido[2].equals("HTTP/1.1") && !"close".equalsIgnoreCase(h.get("connection"))
                && !h.containsKey("content-length") && !h.containsKey("transfer-encoding");

        if (ruta.equals("/ws")) {
            if (!tokenValido(params.get("t"))) {
                responder(out, 403, "text/plain", "Escanea de nuevo el código QR de la tele".getBytes(StandardCharsets.UTF_8), null, null, false);
                return false;
            }
            String llave = h.get("sec-websocket-key");
            if (llave == null || !"websocket".equalsIgnoreCase(h.get("upgrade"))) {
                responder(out, 400, "text/plain", "Falta Upgrade: websocket".getBytes(StandardCharsets.UTF_8), null, null, false);
                return false;
            }
            websocket(c, in, out, llave, "1".equals(params.get("probar")));
            return false;
        }

        if (ruta.startsWith("/icono/")) {
            String paquete = ruta.substring(7);
            byte[] img = tokenValido(params.get("t")) && paquete.matches("[A-Za-z0-9_.]{1,200}")
                    ? manejador.icono(paquete) : null;
            if (img == null) responder(out, 404, "text/plain", new byte[0], null, null, seguir);
            else responder(out, 200, esWebp(img) ? "image/webp" : "image/png", solo ? null : img, "private, max-age=604800", null, seguir);
            return seguir;
        }

        if (ruta.equals("/manifest.webmanifest")) {
            String t = params.get("t");
            if (!tokenValido(t) || !t.matches("[0-9a-fA-F]{8,128}")) {
                responder(out, 403, "text/plain", new byte[0], null, null, seguir);
                return seguir;
            }
            byte[] m = manifiesto(t).getBytes(StandardCharsets.UTF_8);
            responder(out, 200, tipo("manifest.webmanifest"), solo ? null : m, null, null, seguir);
            return seguir;
        }

        String archivo = ruta.equals("/") ? "index.html" : ruta.substring(1);
        boolean raro = archivo.contains("..") || archivo.contains("\\");
        String tipo = tipo(archivo);
        if (!raro && esTexto(tipo)) {
            Texto t = texto(archivo);
            if (t != null) {
                // La página queda guardada en el celular y abre sin esperar a la red; si la tele se actualizó, la propia
                // página lo nota al conectar y se renueva. Lo demás lleva la versión en la dirección (?v=): no caduca.
                String cache = params.containsKey("v") ? "public, max-age=31536000, immutable"
                        : archivo.equals("index.html") ? "private, max-age=604800" : "no-cache";
                String extra = "ETag: " + t.marca + "\r\nVary: Accept-Encoding\r\n";
                if (coincide(h.get("if-none-match"), t.marca)) {
                    responder(out, 304, tipo, null, cache, extra, seguir);
                    return seguir;
                }
                String acepta = h.get("accept-encoding");
                boolean z = t.gzip != null && acepta != null && acepta.toLowerCase(Locale.ROOT).contains("gzip");
                responder(out, 200, tipo, solo ? null : z ? t.gzip : t.datos, cache,
                        z ? extra + "Content-Encoding: gzip\r\n" : extra, seguir);
                return seguir;
            }
        }
        byte[] datos = raro ? null : archivos.leer(archivo);
        if (datos == null) {
            responder(out, 404, "text/plain", "No existe".getBytes(StandardCharsets.UTF_8), null, null, seguir);
            return seguir;
        }
        responder(out, 200, tipo, solo ? null : datos, "public, max-age=2592000", null, seguir);
        return seguir;
    }

    /** Los archivos de la página no cambian mientras Umbral TV está abierto: se leen y comprimen una vez. */
    private Texto texto(String archivo) {
        Texto t = textos.get(archivo);
        if (t != null) return t;
        byte[] d = archivos.leer(archivo);
        if (d == null) return null;
        t = new Texto(d);
        textos.put(archivo, t);
        return t;
    }

    private static boolean esTexto(String tipo) {
        return tipo.startsWith("text/") || tipo.startsWith("application/javascript") || tipo.startsWith("image/svg")
                || tipo.startsWith("application/json");
    }

    private static boolean esWebp(byte[] d) {
        return d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F' && d[8] == 'W' && d[9] == 'E';
    }

    private static boolean coincide(String pedidas, String marca) {
        if (pedidas == null) return false;
        for (String p : pedidas.split(",")) if (p.trim().equals(marca)) return true;
        return false;
    }

    /** Manifiesto con el código adentro: el control agregado a la pantalla de inicio abre ya conectado. */
    static String manifiesto(String t) {
        return "{\"name\":\"Umbral TV · Control\",\"short_name\":\"Umbral TV\",\"lang\":\"es\","
                + "\"id\":\"/\",\"start_url\":\"/#t=" + t + "\",\"scope\":\"/\",\"display\":\"standalone\","
                + "\"orientation\":\"portrait\",\"background_color\":\"#0d1220\",\"theme_color\":\"#0d1220\","
                + "\"icons\":[{\"src\":\"/icono-192.png\",\"sizes\":\"192x192\",\"type\":\"image/png\"},"
                + "{\"src\":\"/icono-512.png\",\"sizes\":\"512x512\",\"type\":\"image/png\"}]}";
    }

    private boolean tokenValido(String dado) {
        String esperado = token.get();
        if (dado == null || esperado == null || esperado.isEmpty()) return false;
        return MessageDigest.isEqual(dado.getBytes(StandardCharsets.UTF_8), esperado.getBytes(StandardCharsets.UTF_8));
    }

    private static String leerCabecera(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(512);
        int fin = 0;
        while (b.size() < 16384) {
            int c = in.read();
            if (c < 0) return null;
            b.write(c);
            fin = (c == '\r' || c == '\n') ? fin + 1 : 0;
            if (fin == 4) return new String(b.toByteArray(), StandardCharsets.ISO_8859_1).trim();
        }
        throw new IOException("cabecera demasiado larga");
    }

    private static Map<String, String> parametros(String q) {
        Map<String, String> m = new HashMap<>();
        for (String par : q.split("&")) {
            if (par.isEmpty()) continue;
            int i = par.indexOf('=');
            try {
                if (i < 0) m.put(URLDecoder.decode(par, "UTF-8"), "");
                else m.put(URLDecoder.decode(par.substring(0, i), "UTF-8"), URLDecoder.decode(par.substring(i + 1), "UTF-8"));
            } catch (IOException | IllegalArgumentException ignorado) {
                // parámetro mal escrito
            }
        }
        return m;
    }

    /** Todo en un solo envío. cuerpo null: solo la cabecera (HEAD y 304). */
    private static void responder(OutputStream out, int codigo, String tipo, byte[] cuerpo, String cache, String extra,
                                  boolean seguir) throws IOException {
        String texto = codigo == 200 ? "OK" : codigo == 304 ? "Not Modified" : codigo == 403 ? "Forbidden"
                : codigo == 404 ? "Not Found" : codigo == 405 ? "Method Not Allowed" : "Bad Request";
        StringBuilder s = new StringBuilder(512);
        s.append("HTTP/1.1 ").append(codigo).append(' ').append(texto).append("\r\n");
        s.append("Content-Type: ").append(tipo).append("\r\n");
        if (codigo != 304) s.append("Content-Length: ").append(cuerpo == null ? 0 : cuerpo.length).append("\r\n");
        s.append("Cache-Control: ").append(cache != null ? cache : "no-store").append("\r\n");
        if (extra != null) s.append(extra);
        s.append("X-Content-Type-Options: nosniff\r\n");
        s.append("Referrer-Policy: no-referrer\r\n");
        if (tipo.startsWith("text/html")) {
            s.append("Content-Security-Policy: default-src 'self'; connect-src 'self' ws: wss:; img-src 'self' data:; ")
                    .append("style-src 'self'; script-src 'self'; base-uri 'none'; frame-ancestors 'none'\r\n");
        }
        s.append(seguir ? "Connection: keep-alive\r\n\r\n" : "Connection: close\r\n\r\n");
        byte[] cabeza = s.toString().getBytes(StandardCharsets.ISO_8859_1);
        int largo = cuerpo == null ? 0 : cuerpo.length;
        byte[] todo = java.util.Arrays.copyOf(cabeza, cabeza.length + largo);
        if (largo > 0) System.arraycopy(cuerpo, 0, todo, cabeza.length, largo);
        out.write(todo);
        out.flush();
    }

    static String tipo(String archivo) {
        String a = archivo.toLowerCase(Locale.ROOT);
        if (a.endsWith(".html")) return "text/html; charset=utf-8";
        if (a.endsWith(".css")) return "text/css; charset=utf-8";
        if (a.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (a.endsWith(".webmanifest")) return "application/manifest+json; charset=utf-8";
        if (a.endsWith(".svg")) return "image/svg+xml";
        if (a.endsWith(".png")) return "image/png";
        if (a.endsWith(".woff2")) return "font/woff2";
        if (a.endsWith(".json")) return "application/json; charset=utf-8";
        return "application/octet-stream";
    }

    /* ---------- WebSocket ---------- */

    private void websocket(Socket c, InputStream in, OutputStream out, String llave, boolean prueba) throws IOException {
        String acepta;
        try {
            byte[] sha = MessageDigest.getInstance("SHA-1")
                    .digest((llave + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.ISO_8859_1));
            acepta = base64(sha);
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + acepta + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
        if (prueba) {
            // El celular solo quería saber si llega a la tele por su nombre fijo: se cierra al tiro, sin sesión.
            out.write(new byte[]{(byte) 0x88, 2, 0x03, (byte) 0xE8});
            out.flush();
            return;
        }
        c.setSoTimeout((int) PERDIDA_MS + 15_000);   // por si acaso: de esto se encarga vigilar()

        String ip = c.getInetAddress() != null ? c.getInetAddress().getHostAddress() : "";
        Sesion s = new Sesion(c, out, ip);
        // Con la tele cargada (abriendo una app, por ejemplo), las teclas pasan antes que el resto.
        Thread.currentThread().setPriority(Thread.MAX_PRIORITY);
        for (Sesion otra : sesiones) if (otra.ip.equals(ip)) otra.dudar();
        sesiones.add(s);
        try {
            manejador.abierta(s);
            ByteArrayOutputStream partes = new ByteArrayOutputStream();
            while (true) {
                int b0 = in.read();
                if (b0 < 0) return;
                s.ultimo = ahora();
                int b1 = leerByte(in);
                boolean fin = (b0 & 0x80) != 0;
                int op = b0 & 0x0F;
                long largo = b1 & 0x7F;
                if (largo == 126) largo = (leerByte(in) << 8) | leerByte(in);
                else if (largo == 127) {
                    largo = 0;
                    for (int i = 0; i < 8; i++) largo = (largo << 8) | leerByte(in);
                }
                if ((b1 & 0x80) == 0 || largo > MAX_MENSAJE) return;   // el cliente siempre enmascara
                byte[] mascara = leerTodo(in, 4);
                byte[] datos = leerTodo(in, (int) largo);
                for (int i = 0; i < datos.length; i++) datos[i] ^= mascara[i & 3];

                if (op == 0x8) {          // cerrar
                    s.marco(0x8, new byte[0]);
                    return;
                } else if (op == 0x9) {   // ping
                    s.marco(0xA, datos);
                } else if (op == 0x1 || op == 0x0 || op == 0x2) {
                    if (op != 0x0) partes.reset();
                    partes.write(datos, 0, datos.length);
                    if (partes.size() > MAX_MENSAJE) return;
                    if (fin) {
                        String texto = new String(partes.toByteArray(), StandardCharsets.UTF_8);
                        partes.reset();
                        try {
                            manejador.mensaje(s, texto);
                        } catch (RuntimeException e) {
                            // un mensaje con problemas no corta la conexión
                        }
                    }
                }
            }
        } catch (SocketException | EOFException e) {
            // se fue el celular
        } finally {
            Thread.currentThread().setPriority(Thread.NORM_PRIORITY);
            sesiones.remove(s);
            s.cerrar();
            manejador.cerrada(s);
        }
    }

    /** java.util.Base64 recién existe en Android 8. */
    static String base64(byte[] d) {
        final String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder s = new StringBuilder((d.length + 2) / 3 * 4);
        for (int i = 0; i < d.length; i += 3) {
            int n = (d[i] & 0xFF) << 16;
            if (i + 1 < d.length) n |= (d[i + 1] & 0xFF) << 8;
            if (i + 2 < d.length) n |= d[i + 2] & 0xFF;
            s.append(abc.charAt((n >> 18) & 63)).append(abc.charAt((n >> 12) & 63));
            s.append(i + 1 < d.length ? abc.charAt((n >> 6) & 63) : '=');
            s.append(i + 2 < d.length ? abc.charAt(n & 63) : '=');
        }
        return s.toString();
    }

    private static int leerByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException();
        return b;
    }

    private static byte[] leerTodo(InputStream in, int n) throws IOException {
        byte[] d = new byte[n];
        int leidos = 0;
        while (leidos < n) {
            int r = in.read(d, leidos, n - leidos);
            if (r < 0) throw new EOFException();
            leidos += r;
        }
        return d;
    }

    /**
     * Un celular conectado. Los mensajes se mandan desde un hilo propio: enviar() se puede llamar
     * desde cualquier hilo, también el principal de Android, que no puede usar la red.
     */
    static final class Sesion {
        final String ip;
        private final Socket socket;
        private final OutputStream out;
        private final LinkedBlockingQueue<byte[]> cola = new LinkedBlockingQueue<>(512);
        private final Thread envio;
        private volatile boolean abierta = true;
        private volatile long ultimo = ahora();        // lo último que llegó del celular
        private volatile long ultimoPulso = ultimo;
        private volatile long dudaDesde = Long.MIN_VALUE;

        Sesion(Socket socket, OutputStream out, String ip) {
            this.socket = socket;
            this.out = out;
            this.ip = ip;
            envio = new Thread(this::mandarCola, "umbral-remoto-envio");
            envio.setDaemon(true);
            envio.start();
        }

        void enviar(String texto) {
            if (!abierta) return;
            if (!cola.offer(armar(0x1, texto.getBytes(StandardCharsets.UTF_8)))) cerrar();   // no está leyendo
        }

        /** Ping del protocolo: lo contesta el navegador, no la página. */
        private void pulso() {
            ultimoPulso = ahora();
            if (abierta && !cola.offer(armar(0x9, new byte[0]))) cerrar();
        }

        /** El mismo celular abrió otra conexión: si esta no contesta pronto, se suelta. */
        private void dudar() {
            dudaDesde = ahora();
            pulso();
        }

        /** Manda un marco de inmediato. Solo desde el hilo de la conexión (pong y cierre). */
        void marco(int op, byte[] datos) throws IOException {
            escribir(armar(op, datos));
        }

        private void mandarCola() {
            try {
                while (abierta) escribir(cola.take());
            } catch (IOException | InterruptedException | RuntimeException e) {
                // se cortó la conexión o se cerró la sesión
            }
            cerrar();
        }

        private synchronized void escribir(byte[] marco) throws IOException {
            if (!abierta) return;
            out.write(marco);
            out.flush();
        }

        private static byte[] armar(int op, byte[] datos) {
            ByteArrayOutputStream b = new ByteArrayOutputStream(datos.length + 10);
            b.write(0x80 | op);
            if (datos.length < 126) {
                b.write(datos.length);
            } else if (datos.length < 65536) {
                b.write(126);
                b.write(datos.length >> 8);
                b.write(datos.length & 0xFF);
            } else {
                b.write(127);
                for (int i = 7; i >= 0; i--) b.write((int) (((long) datos.length >> (8 * i)) & 0xFF));
            }
            b.write(datos, 0, datos.length);
            return b.toByteArray();
        }

        void cerrar() {
            abierta = false;
            envio.interrupt();
            ServidorRemoto.cerrar(socket);
        }
    }

    private static void cerrar(Socket s) {
        try {
            s.close();
        } catch (IOException | RuntimeException ignorado) {
            // ya estaba cerrado
        }
    }
}

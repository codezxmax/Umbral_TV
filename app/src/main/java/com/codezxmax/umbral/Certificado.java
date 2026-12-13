package com.codezxmax.umbral;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Llave y certificado propios de Umbral TV para conectarse al servicio de control remoto de la tele.
 * Se crean una vez (RSA de 2048 bits, autofirmado) y se guardan en la carpeta privada de la app.
 * La tele los recuerda después de la vinculación.
 */
final class Certificado {

    private static final char[] CLAVE = "umbral".toCharArray();   // solo protege el KeyStore en memoria

    final PrivateKey llave;
    final X509Certificate cert;

    private Certificado(PrivateKey llave, X509Certificate cert) {
        this.llave = llave;
        this.cert = cert;
    }

    /** Carga la llave guardada en la carpeta, o crea una nueva si no hay. */
    static synchronized Certificado cargarOCrear(File carpeta, String nombre) throws GeneralSecurityException, IOException {
        File fLlave = new File(carpeta, "control-tv.llave");
        File fCert = new File(carpeta, "control-tv.cert");
        if (fLlave.isFile() && fCert.isFile()) {
            try {
                PrivateKey llave = KeyFactory.getInstance("RSA")
                        .generatePrivate(new PKCS8EncodedKeySpec(leer(fLlave)));
                return new Certificado(llave, leerCert(leer(fCert)));
            } catch (GeneralSecurityException | IOException e) {
                // archivos dañados: se crean de nuevo (habrá que vincular otra vez)
            }
        }
        Certificado c = generar(nombre);
        if (!carpeta.isDirectory() && !carpeta.mkdirs()) throw new IOException("no se pudo crear " + carpeta);
        escribir(fLlave, c.llave.getEncoded());
        escribir(fCert, c.cert.getEncoded());
        return c;
    }

    static Certificado generar(String nombre) throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048, new SecureRandom());
        KeyPair par = g.generateKeyPair();

        byte[] algoritmo = der(0x30, OID_SHA256_RSA, new byte[]{0x05, 0x00});
        byte[] nombreX500 = der(0x30, der(0x31, der(0x30, OID_CN, der(0x0C, nombre.getBytes(StandardCharsets.UTF_8)))));
        long ahora = System.currentTimeMillis();
        byte[] vigencia = der(0x30, fecha(ahora - 24L * 3600 * 1000), fecha(ahora + 20L * 365 * 24 * 3600 * 1000));
        byte[] serie = der(0x02, positivo(new BigInteger(63, new SecureRandom()).add(BigInteger.ONE)));
        byte[] tbs = der(0x30,
                der(0xA0, der(0x02, new byte[]{2})),   // versión 3
                serie, algoritmo, nombreX500, vigencia, nombreX500,
                par.getPublic().getEncoded());          // SubjectPublicKeyInfo ya viene en DER

        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(par.getPrivate());
        s.update(tbs);
        byte[] firma = s.sign();
        byte[] bits = new byte[firma.length + 1];   // BIT STRING: primer byte = bits sin usar (0)
        System.arraycopy(firma, 0, bits, 1, firma.length);
        byte[] cert = der(0x30, tbs, algoritmo, der(0x03, bits));
        return new Certificado(par.getPrivate(), leerCert(cert));
    }

    /** Conexiones TLS con este certificado. La tele usa un certificado autofirmado: se acepta el que traiga. */
    SSLSocketFactory fabrica() throws GeneralSecurityException, IOException {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setKeyEntry("umbral", llave, CLAVE, new Certificate[]{cert});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, CLAVE);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), new TrustManager[]{CUALQUIERA}, new SecureRandom());
        return ctx.getSocketFactory();
    }

    /** Huella SHA-256 de un certificado, en hexadecimal. */
    static String huella(Certificate c) throws GeneralSecurityException {
        byte[] h = MessageDigest.getInstance("SHA-256").digest(c.getEncoded());
        StringBuilder sb = new StringBuilder();
        for (byte b : h) sb.append(String.format(Locale.ROOT, "%02x", b));
        return sb.toString();
    }

    /** Número sin signo y sin ceros a la izquierda, como lo usa el protocolo de vinculación. */
    static byte[] sinSigno(BigInteger v) {
        byte[] b = v.toByteArray();
        int i = 0;
        while (i < b.length - 1 && b[i] == 0) i++;
        return i == 0 ? b : Arrays.copyOfRange(b, i, b.length);
    }

    /* ---------- DER mínimo para el certificado ---------- */

    private static final byte[] OID_SHA256_RSA = {0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B};
    private static final byte[] OID_CN = {0x06, 0x03, 0x55, 0x04, 0x03};

    private static byte[] der(int etiqueta, byte[]... partes) {
        ByteArrayOutputStream contenido = new ByteArrayOutputStream();
        for (byte[] p : partes) contenido.write(p, 0, p.length);
        byte[] c = contenido.toByteArray();
        ByteArrayOutputStream o = new ByteArrayOutputStream(c.length + 6);
        o.write(etiqueta);
        int n = c.length;
        if (n < 0x80) {
            o.write(n);
        } else if (n < 0x100) {
            o.write(0x81);
            o.write(n);
        } else if (n < 0x10000) {
            o.write(0x82);
            o.write(n >> 8);
            o.write(n & 0xFF);
        } else {
            o.write(0x83);
            o.write(n >> 16);
            o.write((n >> 8) & 0xFF);
            o.write(n & 0xFF);
        }
        o.write(c, 0, c.length);
        return o.toByteArray();
    }

    /** INTEGER positivo: con un 0 delante si el primer bit está encendido. */
    private static byte[] positivo(BigInteger v) {
        return v.toByteArray();
    }

    private static byte[] fecha(long ms) {
        Date d = new Date(ms);
        SimpleDateFormat anio = new SimpleDateFormat("yyyy", Locale.ROOT);
        anio.setTimeZone(TimeZone.getTimeZone("UTC"));
        boolean utc = Integer.parseInt(anio.format(d)) < 2050;
        SimpleDateFormat f = new SimpleDateFormat(utc ? "yyMMddHHmmss'Z'" : "yyyyMMddHHmmss'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return der(utc ? 0x17 : 0x18, f.format(d).getBytes(StandardCharsets.US_ASCII));
    }

    private static X509Certificate leerCert(byte[] der) throws GeneralSecurityException {
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
    }

    static byte[] leer(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }

    static void escribir(File f, byte[] datos) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(datos);
            o.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new IOException("no se pudo guardar " + f);
    }

    private static final X509TrustManager CUALQUIERA = new X509TrustManager() {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
            // no se usa: Umbral TV es el cliente
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
            // la tele usa un certificado autofirmado; ControlTV compara su huella tras vincular
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    };
}

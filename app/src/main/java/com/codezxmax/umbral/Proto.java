package com.codezxmax.umbral;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Lo justo de protobuf para hablar con el servicio de control remoto de Android TV:
 * escribir y leer campos numéricos y de largo variable, y mensajes precedidos por su largo.
 */
final class Proto {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    static Proto nuevo() {
        return new Proto();
    }

    Proto numero(int campo, long valor) {
        clave(campo, 0);
        varint(out, valor);
        return this;
    }

    Proto bytes(int campo, byte[] valor) {
        clave(campo, 2);
        varint(out, valor.length);
        out.write(valor, 0, valor.length);
        return this;
    }

    Proto texto(int campo, String valor) {
        return bytes(campo, valor.getBytes(StandardCharsets.UTF_8));
    }

    Proto mensaje(int campo, Proto m) {
        return bytes(campo, m.listo());
    }

    byte[] listo() {
        return out.toByteArray();
    }

    private void clave(int campo, int tipo) {
        varint(out, ((long) campo << 3) | tipo);
    }

    /** Los int32 negativos van como 64 bits, igual que en protobuf. */
    private static void varint(ByteArrayOutputStream o, long v) {
        while ((v & ~0x7FL) != 0) {
            o.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        o.write((int) v);
    }

    /* ---------- lectura ---------- */

    /** Un campo de un mensaje: su número y su valor (número o bytes, según el tipo). */
    static final class Campo {
        final int numero;
        final long valor;
        final byte[] datos;

        Campo(int numero, long valor, byte[] datos) {
            this.numero = numero;
            this.valor = valor;
            this.datos = datos;
        }
    }

    static List<Campo> campos(byte[] b) throws IOException {
        List<Campo> lista = new ArrayList<>();
        int[] i = {0};
        while (i[0] < b.length) {
            long clave = leerVarint(b, i);
            int numero = (int) (clave >>> 3);
            int tipo = (int) (clave & 7);
            switch (tipo) {
                case 0:
                    lista.add(new Campo(numero, leerVarint(b, i), null));
                    break;
                case 1:
                    saltar(b, i, 8);
                    break;
                case 2: {
                    long largo = leerVarint(b, i);
                    if (largo < 0 || largo > b.length - i[0]) throw new IOException("campo cortado");
                    byte[] d = new byte[(int) largo];
                    System.arraycopy(b, i[0], d, 0, d.length);
                    i[0] += d.length;
                    lista.add(new Campo(numero, 0, d));
                    break;
                }
                case 5:
                    saltar(b, i, 4);
                    break;
                default:
                    throw new IOException("tipo de campo desconocido: " + tipo);
            }
        }
        return lista;
    }

    /** Primer campo con ese número que traiga bytes (un submensaje o un texto), o null. */
    static byte[] sub(byte[] mensaje, int numero) throws IOException {
        if (mensaje == null) return null;
        for (Campo c : campos(mensaje)) if (c.numero == numero && c.datos != null) return c.datos;
        return null;
    }

    static long numero(byte[] mensaje, int numero, long siNoEsta) throws IOException {
        if (mensaje == null) return siNoEsta;
        for (Campo c : campos(mensaje)) if (c.numero == numero && c.datos == null) return c.valor;
        return siNoEsta;
    }

    static String texto(byte[] mensaje, int numero) throws IOException {
        byte[] d = sub(mensaje, numero);
        return d == null ? null : new String(d, StandardCharsets.UTF_8);
    }

    static boolean tiene(byte[] mensaje, int numero) throws IOException {
        if (mensaje == null) return false;
        for (Campo c : campos(mensaje)) if (c.numero == numero) return true;
        return false;
    }

    private static long leerVarint(byte[] b, int[] i) throws IOException {
        long r = 0;
        for (int s = 0; s < 64; s += 7) {
            if (i[0] >= b.length) throw new IOException("número cortado");
            int c = b[i[0]++] & 0xFF;
            r |= (long) (c & 0x7F) << s;
            if ((c & 0x80) == 0) return r;
        }
        throw new IOException("número demasiado largo");
    }

    private static void saltar(byte[] b, int[] i, int n) throws IOException {
        if (b.length - i[0] < n) throw new IOException("campo cortado");
        i[0] += n;
    }

    /* ---------- mensajes en un socket: largo (varint) + mensaje ---------- */

    static void enviar(OutputStream o, byte[] mensaje) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(mensaje.length + 5);
        varint(b, mensaje.length);
        b.write(mensaje, 0, mensaje.length);
        o.write(b.toByteArray());
        o.flush();
    }

    /** Lee un mensaje completo; null si la conexión se cerró antes de empezar. */
    static byte[] recibir(InputStream in, int maximo) throws IOException {
        long largo = 0;
        for (int s = 0; ; s += 7) {
            int c = in.read();
            if (c < 0) {
                if (s == 0) return null;
                throw new EOFException();
            }
            largo |= (long) (c & 0x7F) << s;
            if ((c & 0x80) == 0) break;
            if (s > 28) throw new IOException("largo inválido");
        }
        if (largo > maximo) throw new IOException("mensaje demasiado grande: " + largo);
        byte[] d = new byte[(int) largo];
        int leidos = 0;
        while (leidos < d.length) {
            int n = in.read(d, leidos, d.length - leidos);
            if (n < 0) throw new EOFException();
            leidos += n;
        }
        return d;
    }

    private Proto() {
    }
}

package com.codezxmax.umbral;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Audio para el micrófono del control remoto de Google: PCM de 16 bits, mono, 8 kHz. Lee el WAV que arma la voz
 * de la tele, lo pasa a esa frecuencia y lo deja listo para dictárselo al Asistente.
 */
final class Audio {

    static final int FRECUENCIA = 8000;
    private static final int SILENCIO_ANTES_MS = 250;
    private static final int SILENCIO_DESPUES_MS = 900;   // para que el Asistente note que se terminó de hablar

    private Audio() {
    }

    /** Muestras de 16 bits de un WAV PCM, en mono. frecuencia[0] queda con su frecuencia de muestreo. */
    static short[] leerWav(byte[] wav, int[] frecuencia) throws IOException {
        if (wav.length < 12 || !"RIFF".equals(ascii(wav, 0)) || !"WAVE".equals(ascii(wav, 8))) {
            throw new IOException("no es un WAV");
        }
        ByteBuffer b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        int canales = 0;
        int bits = 0;
        int formato = 0;
        int p = 12;
        while (p + 8 <= wav.length) {
            String id = ascii(wav, p);
            long largo = b.getInt(p + 4) & 0xFFFFFFFFL;
            int datos = p + 8;
            if ("fmt ".equals(id) && datos + 16 <= wav.length) {
                formato = b.getShort(datos) & 0xFFFF;
                canales = b.getShort(datos + 2) & 0xFFFF;
                frecuencia[0] = b.getInt(datos + 4);
                bits = b.getShort(datos + 14) & 0xFFFF;
            } else if ("data".equals(id)) {
                // Algunas voces escriben el largo en 0 (o de más) porque lo van grabando: se lee hasta el final.
                long fin = largo == 0 || datos + largo > wav.length ? wav.length : datos + largo;
                if (formato != 1 || bits != 16 || canales < 1 || frecuencia[0] <= 0) {
                    throw new IOException("formato no soportado: " + formato + ", " + bits + " bits, " + canales + " canales");
                }
                int n = (int) ((fin - datos) / (2L * canales));
                short[] s = new short[n];
                for (int i = 0; i < n; i++) {
                    int suma = 0;
                    for (int c = 0; c < canales; c++) suma += b.getShort(datos + (i * canales + c) * 2);
                    s[i] = (short) (suma / canales);
                }
                return s;
            }
            p = (int) Math.min(Integer.MAX_VALUE, datos + largo + (largo & 1));   // los trozos van alineados a 2 bytes
        }
        throw new IOException("el WAV no trae audio");
    }

    /** Cambia la frecuencia de muestreo, con un filtro pasa bajos (sinc con ventana) para que no queden chirridos. */
    static short[] remuestrear(short[] s, int de, int a) {
        if (de == a || s.length == 0) return s.clone();
        double paso = (double) de / a;
        int n = (int) Math.floor(s.length / paso);
        short[] r = new short[n];
        double corte = Math.min(1.0, (double) a / de) * 0.9;   // fracción de la frecuencia de Nyquist de la entrada
        int medio = 16;
        double ancho = medio / corte;                              // más ancho cuanto más se baja la frecuencia
        for (int i = 0; i < n; i++) {
            double t = i * paso;
            int desde = (int) Math.ceil(t - ancho);
            int hasta = (int) Math.floor(t + ancho);
            double suma = 0;
            double pesos = 0;
            for (int k = Math.max(0, desde); k <= Math.min(s.length - 1, hasta); k++) {
                double x = t - k;
                double w = corte * sinc(corte * x) * hann(x / ancho);
                suma += s[k] * w;
                pesos += w;
            }
            double v = pesos != 0 ? suma / pesos : 0;
            r[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(v)));
        }
        return r;
    }

    /**
     * Lo deja como lo manda el micrófono de un control: a 8 kHz, con el volumen parejo y un poco de silencio antes y
     * después. Devuelve los bytes (16 bits, little endian).
     */
    static byte[] paraAsistente(short[] s, int frecuencia) {
        short[] r = remuestrear(s, frecuencia, FRECUENCIA);
        int pico = 1;
        for (short v : r) pico = Math.max(pico, Math.abs((int) v));
        double ganancia = Math.min(8.0, 26000.0 / pico);
        int antes = FRECUENCIA * SILENCIO_ANTES_MS / 1000;
        int despues = FRECUENCIA * SILENCIO_DESPUES_MS / 1000;
        ByteBuffer b = ByteBuffer.allocate((antes + r.length + despues) * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < antes; i++) b.putShort((short) 0);
        for (short v : r) b.putShort((short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(v * ganancia))));
        for (int i = 0; i < despues; i++) b.putShort((short) 0);
        return b.array();
    }

    private static double sinc(double x) {
        if (Math.abs(x) < 1e-9) return 1;
        double px = Math.PI * x;
        return Math.sin(px) / px;
    }

    private static double hann(double x) {
        return Math.abs(x) >= 1 ? 0 : 0.5 + 0.5 * Math.cos(Math.PI * x);
    }

    private static String ascii(byte[] b, int p) {
        return p + 4 <= b.length ? new String(b, p, 4, StandardCharsets.US_ASCII) : "";
    }
}

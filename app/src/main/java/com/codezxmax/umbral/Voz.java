package com.codezxmax.umbral;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * La voz de la tele (su texto a voz): convierte lo que se le pide al Asistente en audio, para dictárselo por el
 * control remoto de Google como si alguien le hablara al micrófono. Se usa desde otro hilo (espera a la voz).
 */
final class Voz {

    private static final long INICIO_MS = 8000;
    private static final long AUDIO_MS = 15000;

    private final Context app;
    private TextToSpeech tts;
    private CountDownLatch iniciada;
    private volatile int inicio = 1;   // 1 mientras arranca; después TextToSpeech.SUCCESS o ERROR
    private String idioma = "";
    private String motor = "";
    private volatile String error = "";

    Voz(Context app) {
        this.app = app;
    }

    /** Por qué no resultó lo último. */
    String error() {
        return error;
    }

    /** La voz que se usa, para el diagnóstico. */
    String descripcion() {
        return motor.isEmpty() ? "sin voz" : motor + " · " + idioma;
    }

    /** PCM de 16 bits, mono, 8 kHz con el texto dicho en español; null si no se pudo (el motivo queda en error()). */
    synchronized byte[] decir(String texto) {
        error = "";
        if (!preparar()) return null;
        File f = new File(app.getCacheDir(), "asistente-voz.wav");
        if (f.exists() && !f.delete()) {
            error = "no se pudo preparar el audio";
            return null;
        }
        String id = "umbral-" + System.nanoTime();
        CountDownLatch hecho = new CountDownLatch(1);
        boolean[] bien = {false};
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String u) {
                // empezó a armar el audio
            }

            @Override
            public void onDone(String u) {
                if (!id.equals(u)) return;
                bien[0] = true;
                hecho.countDown();
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onError(String u) {
                if (!id.equals(u)) return;
                error = "la voz de la tele falló";
                hecho.countDown();
            }

            @Override
            public void onError(String u, int codigo) {
                if (!id.equals(u)) return;
                error = "la voz de la tele falló (" + codigo + ")";
                hecho.countDown();
            }
        });
        try {
            if (tts.synthesizeToFile(texto, new Bundle(), f, id) != TextToSpeech.SUCCESS) {
                error = "la voz de la tele no aceptó el texto";
                return null;
            }
            if (!hecho.await(AUDIO_MS, TimeUnit.MILLISECONDS)) {
                error = "la voz de la tele tardó demasiado";
                return null;
            }
            if (!bien[0]) {
                if (error.isEmpty()) error = "la voz de la tele falló";
                return null;
            }
            int[] frecuencia = new int[1];
            short[] muestras = Audio.leerWav(leer(f), frecuencia);
            if (muestras.length == 0) {
                error = "la voz de la tele no dijo nada";
                return null;
            }
            return Audio.paraAsistente(muestras, frecuencia[0]);
        } catch (IOException e) {
            error = "no se pudo leer el audio de la voz: " + e.getMessage();
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "se interrumpió";
            return null;
        } finally {
            if (f.exists() && !f.delete()) f.deleteOnExit();
        }
    }

    synchronized void apagar() {
        if (tts != null) {
            try {
                tts.shutdown();
            } catch (RuntimeException ignorado) {
                // ya estaba apagada
            }
            tts = null;
        }
    }

    /** Enciende la voz (la primera vez) y elige español. */
    private boolean preparar() {
        if (tts != null && inicio == TextToSpeech.SUCCESS) return true;
        if (tts == null) {
            CountDownLatch l = new CountDownLatch(1);
            iniciada = l;
            inicio = 1;
            try {
                tts = new TextToSpeech(app, estado -> {
                    inicio = estado;
                    l.countDown();
                });
            } catch (RuntimeException e) {
                error = "la tele no tiene voz (texto a voz): " + e.getMessage();
                tts = null;
                return false;
            }
        }
        try {
            iniciada.await(INICIO_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (inicio != TextToSpeech.SUCCESS) {
            error = inicio == 1 ? "la voz de la tele no respondió" : "la tele no tiene voz (texto a voz)";
            apagar();
            return false;
        }
        try {
            String m = tts.getDefaultEngine();
            motor = m == null ? "?" : m;
        } catch (RuntimeException e) {
            motor = "?";
        }
        elegirIdioma();
        return true;
    }

    private void elegirIdioma() {
        Locale[] preferidos = {new Locale("es", "CL"), new Locale("es", "US"), new Locale("es", "MX"),
                new Locale("es", "ES"), new Locale("es")};
        for (Locale l : preferidos) {
            try {
                if (tts.isLanguageAvailable(l) >= TextToSpeech.LANG_AVAILABLE && tts.setLanguage(l) >= TextToSpeech.LANG_AVAILABLE) {
                    idioma = l.toString();
                    return;
                }
            } catch (RuntimeException ignorado) {
                // se prueba el siguiente
            }
        }
        idioma = "sin español (" + Locale.getDefault() + ")";
    }

    private static byte[] leer(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream((int) Math.max(1024, f.length()));
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }
}

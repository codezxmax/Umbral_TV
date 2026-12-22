package com.codezxmax.umbral;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Teclas que se mantienen apretadas desde el celular (flechas, volumen, adelantar, borrar).
 *
 * El celular avisa cuando aprieta y cuando suelta, y mientras tanto confirma cada poco que sigue apretando. La tele
 * repite la tecla sola, a su ritmo, como con el control físico: no viaja un mensaje por cada repetición y se detiene
 * apenas se suelta. Si el aviso de soltar no llega (un corte, un Wi-Fi lento), se suelta sola: nunca queda pegada.
 */
final class Mantener {

    /** Por dónde se aprietan las teclas en la tele. */
    interface Salida {
        /** Aprieta la tecla. Devuelve la vía por la que salió, para soltarla por la misma, o null si no se pudo. */
        Via apretar(Object celular, String tecla);

        /** Otra vez la misma tecla, sin haberla soltado. Solo para las vías que no repiten solas. */
        void repetir(Via via, Object celular, String tecla, int vez);

        /** Lo que empezó como un toque se está manteniendo: ahora sí, dejarla apretada. Solo si la vía tocaPrimero(). */
        void sostener(Via via, String tecla);

        void soltar(Via via, String tecla);
    }

    interface Via {
        /** Cada cuánto hay que repetir la tecla; 0 si Android la repite solo mientras está apretada. */
        int cadaMs();

        /** apretar() manda un toque completo, y la tecla se deja apretada recién cuando se nota que la mantienen. */
        boolean tocaPrimero();
    }

    /**
     * Android empieza a repetir a los 400 ms. Si antes de eso el celular no confirma que sigue apretando, fue un toque
     * y el aviso de soltar viene atrasado: se suelta igual, para que un Wi-Fi lento no mueva de más.
     */
    static final long SIN_CONFIRMAR_MS = 320;
    /** El celular confirma cada 150 ms: se perdonan dos confirmaciones atrasadas. */
    static final long CONFIRMADA_MS = 450;
    /**
     * Con dos confirmaciones (300 ms según el celular) ya no es un toque. Con una sola todavía puede serlo: el aviso de
     * soltar puede venir detrás, atrasado.
     */
    static final int CONFIRMACIONES = 2;
    /** Lo mismo que espera Android antes de repetir. */
    static final long ESPERA_MS = 400;

    private static final class Apretada {
        final String tecla;
        final long numero;
        Via via;
        long desde;
        long limite;
        long proxima;
        int vez;
        int confirmaciones;
        boolean sostenida;   // quedó apretada: hay que soltarla. Un toque ya se soltó solo
        boolean suelta;

        Apretada(String tecla, long numero) {
            this.tecla = tecla;
            this.numero = numero;
        }
    }

    private final Salida salida;
    private final Map<Object, Apretada> apretadas = new HashMap<>();
    private final ScheduledThreadPoolExecutor reloj = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r, "umbral-mantener");
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY);
        return t;
    });

    Mantener(Salida salida) {
        this.salida = salida;
        reloj.setRemoveOnCancelPolicy(true);
    }

    /**
     * El celular apretó una tecla; "numero" la distingue de las anteriores. Cada celular mantiene una a la vez: si
     * tenía otra, se suelta, y lo que llegue después sobre esa ya no cuenta.
     */
    synchronized void apretar(Object celular, String tecla, long numero) {
        soltar(celular);
        Apretada a = new Apretada(tecla, numero);
        if (!bajar(celular, a, SIN_CONFIRMAR_MS)) return;
        apretadas.put(celular, a);
        programar(celular, a);
    }

    /** El celular confirma que la sigue apretando. */
    synchronized void sigue(Object celular, long numero) {
        Apretada a = apretadas.get(celular);
        if (a == null || a.numero != numero) return;
        a.confirmaciones++;
        if (a.suelta) {
            // Se había soltado sola porque la confirmación llegó tarde: si no era un toque, se vuelve a apretar.
            if (a.confirmaciones < CONFIRMACIONES || !bajar(celular, a, CONFIRMADA_MS)) return;
            programar(celular, a);
        } else {
            a.limite = ahora() + CONFIRMADA_MS;
            if (!a.sostenida && ahora() >= a.desde + ESPERA_MS) sostener(celular, a);
        }
    }

    synchronized void soltar(Object celular, long numero) {
        Apretada a = apretadas.get(celular);
        if (a != null && a.numero == numero) soltar(celular);
    }

    /** El celular se desconectó: se suelta lo que tuviera apretado. */
    synchronized void soltar(Object celular) {
        Apretada a = apretadas.remove(celular);
        if (a != null && !a.suelta) subir(a);
    }

    synchronized void detener() {
        for (Apretada a : apretadas.values()) if (!a.suelta) subir(a);
        apretadas.clear();
        reloj.shutdownNow();
    }

    private boolean bajar(Object celular, Apretada a, long plazo) {
        a.via = salida.apretar(celular, a.tecla);
        if (a.via == null) return false;
        a.suelta = false;
        a.sostenida = !a.via.tocaPrimero();
        a.vez = 0;
        a.desde = ahora();
        a.limite = a.desde + plazo;
        a.proxima = a.desde + ESPERA_MS;
        return true;
    }

    private void sostener(Object celular, Apretada a) {
        if (a.confirmaciones < CONFIRMACIONES) return;
        a.sostenida = true;
        salida.sostener(a.via, a.tecla);
        programar(celular, a);
    }

    private void subir(Apretada a) {
        a.suelta = true;
        if (a.sostenida) salida.soltar(a.via, a.tecla);
    }

    private void programar(Object celular, Apretada a) {
        long cuando = !a.sostenida ? a.proxima : a.via.cadaMs() == 0 ? a.limite : Math.min(a.limite, a.proxima);
        try {
            reloj.schedule(() -> revisar(celular, a), Math.max(1, cuando - ahora()), TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            subir(a);   // se está cerrando
        }
    }

    private synchronized void revisar(Object celular, Apretada a) {
        if (apretadas.get(celular) != a || a.suelta) return;
        if (!a.sostenida) {
            sostener(celular, a);   // si todavía no está confirmada, lo hará la próxima confirmación
            return;
        }
        long t = ahora();
        if (t >= a.limite) {
            subir(a);
            return;
        }
        int cada = a.via.cadaMs();
        if (cada > 0 && t >= a.proxima) {
            salida.repetir(a.via, celular, a.tecla, ++a.vez);
            a.proxima = t + cada;
        }
        programar(celular, a);
    }

    private static long ahora() {
        return System.nanoTime() / 1_000_000L;
    }
}

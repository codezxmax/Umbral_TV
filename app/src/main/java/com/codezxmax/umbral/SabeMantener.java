package com.codezxmax.umbral;

/**
 * Averigua si el control de Google de esta tele sabe dejar una tecla apretada. El protocolo lo permite, pero cada tele
 * trae su versión del servicio. Se parte con toques normales y, la primera vez que alguien mantiene una tecla, se mira
 * lo que ve llegar Android: si baja con el aviso de apretar y sube con el de soltar, desde ahí se usa siempre.
 */
final class SabeMantener {

    enum Respuesta { NO_SE_SABE, SI, NO }

    /** Si en este tiempo Android no la vio llegar, se perdió. */
    private static final long PERDIDA_MS = 600;
    /** Menos que esto no alcanza para saber si quedó apretada o fue un toque. */
    private static final long MANTENIDA_MS = 250;
    private static final int FALLAS = 2;

    private volatile Respuesta respuesta = Respuesta.NO_SE_SABE;
    private int codigo;
    private long desde;
    private long hasta;
    private boolean llego;
    private boolean revisada = true;
    private int fallas;

    Respuesta respuesta() {
        return respuesta;
    }

    /** Se va a mandar el aviso de apretar. */
    synchronized void apretar(int codigo, long ahora) {
        if (!revisada && !llego && ahora - desde > PERDIDA_MS) falla();
        this.codigo = codigo;
        desde = ahora;
        hasta = 0;
        llego = false;
        revisada = false;
    }

    /** Se va a mandar el aviso de soltar. */
    synchronized void soltar(int codigo, long ahora) {
        if (revisada || codigo != this.codigo) return;
        hasta = ahora;
        if (!llego && ahora - desde > PERDIDA_MS) falla();
    }

    /** Android vio bajar una tecla. */
    synchronized void bajo(int codigo, long hora) {
        if (!revisada && codigo == this.codigo && hora >= desde) llego = true;
    }

    /**
     * El aviso de soltar mandado en "soltada" no hizo efecto: Android la vio bajar y todavía no la ve subir. Cuenta
     * como falla, y hay que soltarla de otra forma.
     */
    synchronized boolean quedoPegada(int codigo, long soltada) {
        if (revisada || !llego || hasta != soltada || codigo != this.codigo) return false;
        falla();
        return true;
    }

    /** Android vio subir una tecla que estuvo "largo" ms apretada. */
    synchronized void subio(int codigo, long hora, long largo) {
        if (revisada || !llego || codigo != this.codigo || hora < desde) return;
        if (hasta == 0) {
            falla();   // subió sola: para esta tele fue un toque
            return;
        }
        revisada = true;
        fallas = 0;
        long pedido = hasta - desde;
        if (pedido >= MANTENIDA_MS && largo >= pedido / 2) respuesta = Respuesta.SI;
    }

    private void falla() {
        revisada = true;
        if (++fallas >= FALLAS) respuesta = Respuesta.NO;
    }
}

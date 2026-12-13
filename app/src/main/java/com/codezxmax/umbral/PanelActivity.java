package com.codezxmax.umbral;

/**
 * La configuración de Umbral TV encima de lo que se esté viendo: la misma página, con el fondo
 * transparente y solo el panel de la derecha. Atrás en su inicio la cierra y vuelve a la app de antes.
 */
public class PanelActivity extends MainActivity {

    static final String EXTRA_PANTALLA = "umbral.pantalla";

    @Override
    boolean esPanel() {
        return true;
    }
}

package com.codezxmax.umbral;

import android.content.ClipData;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Base64;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

/**
 * Inyector rápido de teclas. NO corre dentro de la app: ControlAdb lo arranca en la shell de la tele
 * (el usuario "shell" de la depuración) con app_process, igual que hacen scrcpy o Shizuku.
 * Queda abierto leyendo órdenes, así cada tecla llega en milisegundos en vez de lanzar un proceso
 * nuevo por tecla como "input keyevent" (que en una tele lenta tarda medio segundo o más).
 *
 * Órdenes, una por línea:
 *   k CÓDIGO      aprieta y suelta una tecla (KeyEvent.KEYCODE_*)
 *   t BASE64      escribe ese texto (UTF-8)
 *   a ESCALA      escala de las animaciones de la tele: 0, 0.5 o 1
 *   p             responde "pong" (para saber que sigue vivo)
 *   q             termina
 */
public final class Inyector {

    private static final int ASINCRONO = 0;   // InputManager.INJECT_INPUT_EVENT_MODE_ASYNC

    private static Object entrada;
    private static Method inyectar;
    private static KeyCharacterMap teclado;

    private static Object portapapeles;
    private static Method ponerClip;
    private static long ultimoPegado;

    private Inyector() {
    }

    public static void main(String[] args) {
        try {
            Class<?> c;
            try {
                c = Class.forName("android.hardware.input.InputManagerGlobal");   // Android 14 en adelante
            } catch (ClassNotFoundException e) {
                c = Class.forName("android.hardware.input.InputManager");
            }
            entrada = c.getDeclaredMethod("getInstance").invoke(null);
            inyectar = entrada.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
        } catch (Throwable e) {
            System.out.println("UMBRAL-INYECTOR-ERROR " + e);
            System.out.flush();
            System.exit(1);
            return;
        }
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
        } catch (Throwable ignorado) {
            // con la prioridad normal funciona igual
        }
        System.out.println("UMBRAL-INYECTOR-LISTO");
        System.out.flush();

        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String linea;
            while ((linea = r.readLine()) != null) {
                linea = linea.trim();
                if (linea.isEmpty()) continue;
                try {
                    char orden = linea.charAt(0);
                    String dato = linea.length() > 2 ? linea.substring(2).trim() : "";
                    if (orden == 'k') {
                        tecla(Integer.parseInt(dato));
                    } else if (orden == 't') {
                        texto(new String(Base64.decode(dato, Base64.DEFAULT), StandardCharsets.UTF_8));
                    } else if (orden == 'a') {
                        animaciones(dato);
                    } else if (orden == 'p') {
                        System.out.println("pong");
                        System.out.flush();
                    } else if (orden == 'q') {
                        break;
                    }
                } catch (RuntimeException e) {
                    // una orden rara no debe cortar el inyector
                }
            }
        } catch (Throwable e) {
            // se cerró la entrada: termina
        }
        System.exit(0);
    }

    private static void tecla(int codigo) {
        if (codigo <= 0 || codigo > 400) return;
        long ahora = SystemClock.uptimeMillis();
        KeyEvent abajo = new KeyEvent(ahora, ahora, KeyEvent.ACTION_DOWN, codigo, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
        enviar(abajo);
        enviar(KeyEvent.changeAction(abajo, KeyEvent.ACTION_UP));
    }

    /**
     * Escribe como un teclado físico: cada letra con su tecla, las tildes y la ñ con la tecla de acento
     * (´ y después a = á) y lo que ningún teclado tiene (emojis, ç, ¿) pegándolo desde el portapapeles.
     */
    private static void texto(String t) {
        if (teclado == null) teclado = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
        StringBuilder sinTecla = new StringBuilder();
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            i += Character.charCount(cp);
            KeyEvent[] eventos = teclas(cp);
            if (eventos == null) {
                sinTecla.appendCodePoint(cp);
                continue;
            }
            if (sinTecla.length() > 0) {
                pegar(sinTecla.toString());
                sinTecla.setLength(0);
            }
            for (KeyEvent e : eventos) {
                e.setSource(InputDevice.SOURCE_KEYBOARD);
                enviar(e);
            }
        }
        if (sinTecla.length() > 0) pegar(sinTecla.toString());
    }

    /** Las teclas que escriben esa letra; null si el teclado no la tiene. */
    private static KeyEvent[] teclas(int cp) {
        if (cp > 0xFFFF) return null;
        char c = (char) cp;
        KeyEvent[] e = teclado.getEvents(new char[]{c});
        if (e != null) return e;
        if (c < 128) return new KeyEvent[0];   // control raro: se omite
        String partes = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
        if (partes.length() != 2) return null;
        // primero la tecla de acento y después la letra
        return teclado.getEvents(new char[]{partes.charAt(1), partes.charAt(0)});
    }

    /** Deja el texto en el portapapeles y aprieta Pegar en el campo con foco. */
    private static void pegar(String t) {
        // el pegado anterior tiene que alcanzar a leer el portapapeles antes de cambiarlo
        long falta = ultimoPegado + 300 - SystemClock.uptimeMillis();
        if (falta > 0) SystemClock.sleep(falta);
        try {
            if (ponerClip == null) {
                IBinder b = (IBinder) Class.forName("android.os.ServiceManager")
                        .getMethod("getService", String.class).invoke(null, "clipboard");
                portapapeles = Class.forName("android.content.IClipboard$Stub")
                        .getMethod("asInterface", IBinder.class).invoke(null, b);
                Method elegido = null;
                for (Method m : portapapeles.getClass().getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (m.getName().equals("setPrimaryClip") && p.length >= 2 && p[0] == ClipData.class
                            && p[1] == String.class
                            && (elegido == null || p.length < elegido.getParameterTypes().length)) {
                        elegido = m;
                    }
                }
                if (elegido == null) return;
                ponerClip = elegido;
            }
            // según la versión: (clip, paquete[, etiqueta][, usuario][, dispositivo])
            Class<?>[] p = ponerClip.getParameterTypes();
            Object[] datos = new Object[p.length];
            datos[0] = ClipData.newPlainText(null, t);
            datos[1] = "com.android.shell";
            for (int i = 2; i < p.length; i++) datos[i] = p[i] == int.class ? (Object) 0 : null;
            ponerClip.invoke(portapapeles, datos);
        } catch (Throwable e) {
            return;   // sin portapapeles no se pega nada (y no se pega algo viejo)
        }
        tecla(KeyEvent.KEYCODE_PASTE);
        ultimoPegado = SystemClock.uptimeMillis();
    }

    private static void animaciones(String escala) {
        if (!escala.equals("0") && !escala.equals("0.5") && !escala.equals("1")) return;
        for (String clave : new String[]{"window_animation_scale", "transition_animation_scale", "animator_duration_scale"}) {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/settings", "put", "global", clave, escala});
                p.waitFor();
            } catch (Exception ignorado) {
                // sigue con la siguiente
            }
        }
        System.out.println("UMBRAL-ANIMACIONES " + escala);
        System.out.flush();
    }

    private static void enviar(KeyEvent e) {
        try {
            inyectar.invoke(entrada, e, ASINCRONO);
        } catch (Throwable ignorado) {
            // la tele no aceptó el evento
        }
    }
}

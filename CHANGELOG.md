# Cambios

## 0.3.0

- Ahora se llama **Umbral TV**, con ícono nuevo en la app, el banner y la lista de apps de la tele.
- Diseño nuevo: fondo azul con luces, tarjetas de vidrio y letras nuevas.
- **Control desde el celular**, Android o iPhone: en *Sistema › Control remoto* escanea el código QR. Trae cruz y touchpad, teclado que escribe al instante en la tele con sugerencias, apps, enlaces, volumen y reproducción.
- Para usar el celular dentro de Netflix, YouTube y las demás apps, se vincula una sola vez con el código que muestra la tele.
- **Perfiles con código**: guarda el PIN de un perfil, por ejemplo de Netflix, y la tele lo escribe sola. Queda cifrado en la tele.
- **Modo AFK**: después de unos minutos sin uso muestra paisajes, el clima con el pronóstico, hasta qué hora va a llover (aprox.) y frases motivadoras. También funciona como protector de pantalla de la tele: `instalar.bat` lo deja elegido, o elígelo en *Preferencias del dispositivo › Protector de pantalla*.
- Busca versiones nuevas cada 2 minutos y se instala sola cuando estás en el menú.

## 0.2.1

- Al salir de Netflix u otra app ya no queda el inicio antiguo de Android TV: siempre vuelve Umbral.
- `instalar.bat` deja a Umbral como inicio predeterminado también en Android 10 o más nuevo, y ofrece desactivar el inicio antiguo (se puede revertir).
- Si Umbral deja de ser el inicio predeterminado, el menú avisa y ofrece arreglarlo.

## 0.2.0

- Umbral avisa cuando sale una versión nueva y la instala desde el menú (aviso arriba o *Sistema › Actualizar*).
- `instalar.bat` descarga ADB y Umbral si no los encuentra en su carpeta.
- Las versiones publicadas tienen una firma nueva. Si tienes la 0.1, `instalar.bat` la reemplaza y el PIN vuelve a 1234.
- El nombre inicial ahora es «Usuario»; se cambia en *Sistema › Tu nombre*.

## 0.1.0

- Inicio de sesión con PIN al prender la tele y al volver del modo de espera.
- Menú propio con las apps, las entradas HDMI y los ajustes. El botón Inicio del control abre Umbral.

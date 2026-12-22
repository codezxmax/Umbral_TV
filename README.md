<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="112" alt="Ícono de Umbral TV">
</p>

<h1 align="center">Umbral TV</h1>

<p align="center">
  Inicio de sesión con PIN, menú de apps propio y control desde el celular para Android TV.
</p>

<p align="center">
  <a href="https://github.com/codezxmax/Umbral_TV/releases/latest"><img alt="Última versión" src="https://img.shields.io/github/v/release/codezxmax/Umbral_TV?label=versi%C3%B3n&color=7cbcff"></a>
  <img alt="Android TV 7.0 o superior" src="https://img.shields.io/badge/Android%20TV-7.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Control desde Android y iPhone" src="https://img.shields.io/badge/control-Android%20%7C%20iPhone-b69cff">
  <a href="LICENSE"><img alt="Licencia Apache 2.0" src="https://img.shields.io/badge/licencia-Apache%202.0-D22128?logo=apache&logoColor=white"></a>
</p>

<p align="center">
  <img src="docs/inicio-de-sesion.jpg" width="49%" alt="Pantalla de inicio de sesión">
  <img src="docs/menu.jpg" width="49%" alt="Menú de apps">
</p>

## ✨ Qué hace

- 🔒 **Pide tu PIN** al prender la tele y al volver del modo de espera.
- 🏠 **Toma el botón Inicio**: el control abre Umbral TV en vez del inicio de Android TV.
- 📺 **Reúne todo en un menú**: tus apps, las entradas HDMI y los ajustes, con el clima de tu ciudad.
- ⚙️ **Configuración propia**: Wi-Fi, Bluetooth, volumen y apps en un panel a la derecha, también encima de lo que estés viendo.
- ▶️ **Continuar viendo**: vuelve a lo último que viste con un botón.
- 📱 **Se maneja desde el celular**, Android o iPhone, escaneando un código QR. Sin instalar nada, y con el Asistente de Google a mano. Se acomoda a celulares chicos, plegables y tablets, también de lado.
- 🔑 **Escribe por ti los códigos de perfil**, por ejemplo el PIN de un perfil de Netflix.
- 🌄 **Modo AFK**: paisajes, el clima, cuándo llueve y frases motivadoras cuando nadie usa la tele.
- 🔄 **Se actualiza solo**, sin preguntar, apenas sale una versión nueva.

## 📥 Instalar

> [!TIP]
> Solo necesitas un PC con Windows conectado a la misma red que la tele. No hace falta cable.

1. **Activa la depuración en la tele.** En *Configuración › Preferencias del dispositivo › Información*, presiona OK 7 veces sobre **Compilación**. Después, en *Opciones para desarrolladores*, activa **Depuración por USB** (y **Depuración de red**, si aparece).
2. **Anota la IP de la tele**, que aparece en *Configuración › Red e Internet*.
3. **Descarga [`UmbralTV-instalador.zip`](https://github.com/codezxmax/Umbral_TV/releases/latest/download/UmbralTV-instalador.zip)**, descomprímelo y abre `instalar.bat`. Si no tienes ADB, el instalador lo descarga.
4. **Acepta en la tele** el aviso que pide permitir la depuración.

El PIN inicial es **1234**. Cámbialo en *Sistema › Cambiar PIN*.

<details>
<summary>💾 Instalar sin PC</summary>
<br>

Copia [`umbral.apk`](https://github.com/codezxmax/Umbral_TV/releases/latest/download/umbral.apk) a un pendrive, instálalo en la tele con un explorador de archivos y activa **Umbral TV** en *Configuración › Preferencias del dispositivo › Accesibilidad*.

</details>

## 📱 Control desde el celular

<p align="center">
  <img src="docs/control-celular.png" width="88%" alt="Control remoto en el celular: cruz, teclado y control de apps">
</p>

<p align="center">
  <img src="docs/control-horizontal.png" width="72%" alt="El control con el celular de lado: la cruz a la izquierda y los botones a la derecha">
</p>

1. En la tele, entra a **Sistema › Control remoto**. Aparece un código QR.
2. **Escanéalo con la cámara del celular.** Se abre el control en el navegador; el celular tiene que estar en el mismo wifi que la tele.
3. Para tenerlo a mano, agrégalo a la pantalla de inicio: en iPhone con *Compartir › Agregar a inicio*, y en Android con *⋮ › Agregar a la pantalla principal*.

⚡ **Abre al instante:** la página del control queda guardada en el celular, así que abre aunque el Wi-Fi ande lento, y se renueva sola cuando Umbral TV se actualiza.

🧭 **Dirección fija:** la tele también responde a un nombre que no cambia, como `umbral-7f3a.local` (aparece en la ventana del QR y en *Configuración › Control desde el celular*). El control se pasa solo a ese nombre, así que sigue funcionando aunque la tele se cambie de Wi-Fi o le toque otra IP, sin escanear el QR de nuevo. Funciona en iPhone y en Android con el sistema al día; si el celular no reconoce el nombre, el control sigue con la IP. El celular tiene que estar en la misma red que la tele, y sin VPN.

| Pestaña | Qué tiene |
| --- | --- |
| 🎮 **Control** | Cruz o touchpad, Atrás, Inicio, Menú, reproducción, volumen, números, Asistente de Google y Buscar. Las flechas, el volumen, adelantar y retroceder se pueden mantener apretados, como en el control físico. |
| ⌨️ **Teclado** | Lo que escribes aparece al instante en la tele, con sugerencias de lo que ya buscaste y textos guardados, como un correo. |
| 🧩 **Apps** | Abre cualquier app de la tele, o un enlace de YouTube u otra página. |
| 🔑 **Perfiles** | Guarda el código de un perfil y la tele lo escribe sola cuando lo pide. |
| ⚙️ **Ajustes** | Abrir la configuración de la tele, control de apps (por depuración o vinculando la tele), la ciudad del clima, el tiempo del modo AFK y bloquear la tele. |

### 🎙️ Asistente de Google

Toca **Asistente** en el control del celular y pídele algo: «películas de terror», «¿qué tiempo hará mañana?». La tele se lo pregunta al Asistente de Google y muestra la respuesta. Funciona en teles que traen el Asistente de Google. La tele confirma en el celular si el Asistente apareció; si no, la hoja muestra qué pasó, con detalles para copiar.

🗣️ En algunas teles el Asistente solo atiende al micrófono del control. Ahí lo que escribes se lo **dicta** la tele: lo dice con su voz y se lo manda por el control remoto de Google, igual que el micrófono de la app Google TV. Para eso hay que vincular una vez el control de Google (*Ajustes › Control de apps › Vinculando la tele*); si falta, la hoja del Asistente lo ofrece con un botón.

- 🎤 **Hablándole al celular:** tocas el micrófono y hablas, o lo mantienes apretado mientras hablas. Con el control de Google vinculado, tu voz va directo al Asistente de la tele, como con la app Google TV, y se corta sola cuando terminas de hablar. Chrome para Android no presta el micrófono a páginas de tu red sin HTTPS, como la del control, así que se activa una sola vez: si todavía no está activado, al tocar el micrófono aparecen los pasos. Con la dirección fija, ese paso no se repite aunque la tele cambie de IP.
- ⌨️ **Escribiendo o dictando:** con el micrófono del teclado del celular. Funciona en cualquier celular, también en iPhone.
- 📺 **Con el control de la tele:** **Abrir en la tele** lo deja escuchando, para hablarle al micrófono del control. El botón del Asistente del control físico lo atiende la tele: Umbral TV solo toma los botones Inicio y Atrás.

Si el Asistente no aparece, toca **Diagnóstico de la tele** en la hoja del Asistente y copia lo que muestra.

### 🕹️ Control de apps

Para moverte y escribir **dentro de Netflix, YouTube y las demás apps**, activa en el celular *Ajustes › Control de apps* una de estas dos opciones (con una basta):

- **Por depuración (recomendado):** usa la depuración por red de la tele, la misma que usa `instalar.bat`. Toca **Activar** y, cuando la tele pregunte «¿Permitir la depuración?», marca **Permitir siempre** y elige **Permitir** (ojo: al bajar, puede quedar en *Cancelar*). Se hace una sola vez. En el **modo rápido** cada tecla llega al instante.
- **Vinculando la tele:** si tu tele trae el control remoto de Google, toca **Vincular** y escribe el código de 6 caracteres que aparece en la tele.

Sin ninguna de las dos igual funcionan las apps, los enlaces, el volumen, la reproducción y el menú de Umbral TV.

### ⚡ Velocidad

- **Respuesta del control:** *Ajustes › Velocidad* muestra en cuántos milisegundos te contesta la tele. Bajo 100 ms casi no se nota.
- **Animaciones de la tele:** con el control por depuración activo, ahí mismo eliges las de todo el sistema: **Normal**, **Rápida** (el doble de rápido) o **Al instante**. `instalar.bat` las deja en Rápida.
- **Menú de Umbral TV:** mide cuánto demora esa tele en dibujar cada movimiento y, si le cuesta, pasa solo a un modo liviano, sin animaciones ni brillos.

<p align="center">
  <img src="docs/control-remoto.jpg" width="70%" alt="Código QR del control remoto en la tele">
</p>

## ▶️ Continuar viendo

Arriba de tus apps aparece lo último que viste, con su imagen y el botón **Reproducir**. Umbral TV lo sabe por las sesiones de reproducción de Android (lo mismo que usa la tarjeta «Reproduciendo» de la tele); `instalar.bat` le da ese permiso. Si la tele no lo permite, la tarjeta muestra la última app que usaste.

## ⚙️ Configuración

<p align="center">
  <img src="docs/configuracion.jpg" width="49%" alt="Configuración de Umbral TV en un panel a la derecha del menú">
  <img src="docs/configuracion-wifi.jpg" width="49%" alt="Contraseña del Wi-Fi con el teclado de la pantalla">
</p>

Se abre con el botón ⚙️ de arriba del menú, en *Sistema › Configuración* o desde el celular, en *Ajustes › Configuración de la tele*. Si estás viendo algo, el panel aparece encima, sin cerrar la app, y **Atrás** vuelve a lo que veías.

| Sección | Qué tiene |
| --- | --- |
| 📶 **Wi-Fi y red** | Prende o apaga el Wi-Fi, muestra las redes cercanas con su señal y se conecta con la contraseña escrita en el teclado de la pantalla o en el celular. |
| 🎧 **Bluetooth** | Prende o apaga el Bluetooth y busca, vincula u olvida controles, audífonos y parlantes. |
| 🔊 **Pantalla y sonido** | Volumen, velocidad de la tele, tiempo del modo AFK y accesos a la imagen y el sonido de Android. |
| 🧩 **Apps** | Abre, revisa o desinstala cualquier app. |
| 🛡️ **Umbral TV** | Tu nombre, el PIN, bloquear la tele y el estado del servicio. |
| 📱 **Control desde el celular** | El código QR y un código nuevo. |
| ℹ️ **Sistema** | Versión y actualizaciones, fecha y hora, reiniciar la tele y el espacio libre. |

> [!NOTE]
> Android no deja que una app haga todo sola. **Conectarse a una red nueva** funciona directo en Android 9 o anterior y, en Android 11 o más nuevo, con el **control por depuración** activo (*Ajustes › Control de apps* en el celular). Lo mismo pasa con prender o apagar el Wi-Fi desde Android 10, el Bluetooth desde Android 13 y reiniciar la tele. Cuando no se puede, se abre la pantalla de Android que corresponde. Conectar o desconectar algo ya vinculado por Bluetooth también se hace en Android.

## 🌄 Modo AFK

<p align="center">
  <img src="docs/modo-afk.jpg" width="80%" alt="Modo AFK con el clima y una frase">
</p>

Si nadie usa Umbral TV por unos minutos (5 al principio; se cambia desde el celular), la pantalla pasa a modo AFK. Va rotando entre:

- 🏞️ **Fotos de paisajes** de Wikimedia Commons, con el nombre del autor y la licencia de cada una.
- 🌤️ **El clima** de tu ciudad: temperatura, pronóstico de 4 días y **hasta qué hora va a llover (aprox.)**, o desde cuándo.
- ⛰️ **Paisajes dibujados** según la hora y el clima, con lluvia o nieve cuando corresponde.
- 💬 **Frases motivadoras** que van cambiando.

Cualquier tecla del control lo cierra. El modo AFK también funciona como **protector de pantalla** de la tele: `instalar.bat` lo deja elegido, o lo puedes elegir en *Preferencias del dispositivo › Protector de pantalla*.

## 🔄 Actualizaciones

Mientras la tele está prendida, Umbral TV revisa **cada 2 minutos** si hay una versión nueva. Apenas la encuentra, la descarga, comprueba que sea idéntica a la publicada y **se instala sola, sin preguntar**, aunque estés viendo otra app:

- En **Android 12 o más nuevo**, con el instalador de Android.
- En **Android 11 o anterior**, con el **control por depuración** activo (*Ajustes › Control de apps* en el celular).

Si la tele no permite ninguna de las dos, Android pide confirmar con **Instalar** la próxima vez que abras el menú. También puedes buscar a mano en *Sistema › Actualizar*.

## 🔐 Privacidad

- Umbral TV no tiene cuentas ni publicidad. Solo se conecta a internet para buscar actualizaciones (GitHub), el clima (Open-Meteo, al que solo le pasa tu ciudad) y las fotos del modo AFK (Wikimedia Commons).
- El control del celular funciona solo dentro de tu red y pide el código del QR. *Nuevo código* desconecta a todos los celulares que lo tenían.
- El celular guarda la página del control y la lista de apps de la tele, para abrir al instante. Lo que escribes y los códigos de perfil quedan solo en la tele.
- La tele anuncia su nombre fijo (`umbral-….local`) solo dentro de tu red, como lo hacen las impresoras y los parlantes. Ese nombre no abre nada sin el código del QR.
- El control por depuración solo manda teclas y texto a la tele, instala las versiones nuevas de Umbral TV (Android exige que vengan con la misma firma) y hace lo que le pidas en la configuración: cambiar la velocidad de las animaciones, conectar el Wi-Fi, prender o apagar el Wi-Fi y el Bluetooth, darle a Umbral TV los permisos que le faltan o reiniciar la tele. Su llave queda en la carpeta privada de la app.
- Mientras el control por depuración está activo, Umbral TV se da permiso para cambiar ajustes del sistema, solo para volver a prender la depuración si la tele la apaga sola. Nunca apaga nada; si desactivas el control en el celular, deja de hacerlo.
- Lo que le pides al Asistente lo procesa Google en la tele, igual que si se lo dijeras al control. Si le hablas al celular, la voz la transcribe el navegador del celular (Chrome usa el servicio de voz de Google). Umbral TV no lo guarda.
- La contraseña del Wi-Fi va directo a Android: Umbral TV no la guarda y, si la escribes en el celular, no queda en las sugerencias del teclado.
- Umbral TV pide la ubicación solo porque Android la exige para mostrar las redes Wi-Fi y los dispositivos Bluetooth cercanos. No la usa para nada más.
- «Continuar viendo» solo guarda el título, la imagen y la app de lo último que se reprodujo. No lee ni guarda tus notificaciones.
- Los códigos de perfil se guardan cifrados con una llave que no sale de la tele, y nunca se envían al celular.
- Usa el permiso de accesibilidad para saber qué app está abierta, atender el botón Inicio y cumplir algunas teclas que mandas desde el celular. No lee lo que muestra la pantalla.

## 🧩 Cómo funciona

| Parte | Qué hace |
| --- | --- |
| `MainActivity` | Muestra la interfaz a pantalla completa y se declara como pantalla de inicio. |
| `Ajustes` y `PanelActivity` | La configuración: Wi-Fi, Bluetooth, volumen, espacio y datos de la tele. Encima de otra app se abre como un panel transparente. |
| `UmbralService` | Muestra el inicio de sesión al encender, toma el botón Inicio y revisa actualizaciones, clima y fotos. |
| `ServidorRemoto` y `Acciones` | Entregan el control al celular y cumplen lo que pide: teclas, texto, apps, perfiles y ajustes. |
| `Mantener` y `SabeMantener` | Repiten las teclas que se mantienen apretadas en el celular, las sueltan si se corta la red y averiguan si el control de Google de esa tele sabe dejarlas apretadas. |
| `Voz` y `Audio` | Dicen lo que le pides al Asistente con la voz de la tele, para dictárselo por el control de Google. |
| `NombreLocal` | Contesta el nombre fijo de la tele en la red (mDNS), para que el celular la encuentre aunque cambie de Wi-Fi o de IP. |
| `ControlTV` | Se vincula con el servicio de control remoto de Android TV para usar el teclado y las flechas en cualquier app. |
| `ControlAdb` y `Adb` | El control de apps por depuración: se conecta a la depuración por red de la propia tele y manda teclas y texto. |
| `Depuracion` | Vuelve a prender la depuración si la tele la apaga sola. |
| `Inyector` | El modo rápido: queda abierto en la tele, con permisos de depuración, y crea cada tecla al instante. |
| `Reproduccion` y `Continuar` | Saben qué se está reproduciendo para la tarjeta «Continuar viendo». |
| `Perfiles` | Guarda cifrados los códigos de perfil, los textos guardados y lo que buscaste. |
| `Clima` y `Fondos` | Traen el pronóstico y las fotos del modo AFK. |
| `ProtectorPantalla` | El modo AFK como protector de pantalla de Android TV. |
| `Updater` | Busca, descarga, comprueba e instala las versiones nuevas. |
| `assets/web/` y `assets/control/` | La interfaz de la tele y la del celular, hechas con HTML, CSS y JavaScript. |

## 🛠️ Si algo sale mal

- **El celular no maneja Netflix o YouTube:** activa *Ajustes › Control de apps* en el celular. Si dice que la depuración por red está apagada, actívala en *Opciones para desarrolladores* de la tele.
- **«Vincular» dice que no está disponible:** tu tele no trae el control remoto de Google. Usa el control por depuración.
- **La configuración no muestra redes Wi-Fi:** elige *Permitir ver las redes* o *Activar la ubicación* en *Configuración › Wi-Fi y red*; Android las pide para buscar redes.
- **Elegir una red abre el Wi-Fi de Android:** en Android 11 o más nuevo, activa el control por depuración (*Ajustes › Control de apps* en el celular) para conectar desde Umbral TV.
- **El celular no abre el control:** revisa que esté en el mismo wifi que la tele. La ventana del QR muestra otras direcciones para probar.
- **La depuración se apaga sola:** algunas teles la apagan al apagarse, al instalar algo o sin razón. Umbral TV recuerda cómo estaba cuando funcionaba y la vuelve a prender sola. Si la tele además olvida el permiso, Umbral TV no te sorprende con el aviso: espera a que toques **Reintentar** en *Ajustes › Control de apps*. Al aceptar, marca **Permitir siempre**. Con el control de Google vinculado, la depuración es opcional: solo sirve para que las actualizaciones se instalen sin preguntar.
- **El Asistente no aparece en la tele:** vincula el control de Google (*Ajustes › Control de apps › Vinculando la tele*), para que la tele le dicte lo que pides. Si igual no aparece, copia el **Diagnóstico de la tele** de la hoja del Asistente.
- **El control del celular responde lento:** mira *Ajustes › Velocidad* en el celular. Sobre 200 ms, el Wi-Fi está demorando las teclas: acerca la tele o el celular al router, o usa la red de 5 GHz en los dos.
- **El control del celular se desconecta:** vuelve solo en unos segundos y manda lo último que tocaste. Si dice «La tele no contesta», revisa que esté prendida y que el celular esté en el mismo Wi-Fi, sin VPN. Solo hay que escanear el QR de nuevo si dice que el código cambió.
- **La tele se cambió de Wi-Fi y el control quedó desconectado:** pon el celular en la misma red que la tele y espera unos segundos; vuelve solo por la dirección fija. Si tu celular no reconoce nombres `.local` (o tiene una VPN activa), escanea el QR otra vez.
- **Al salir de una app aparece el inicio antiguo:** abre `instalar.bat` otra vez y acepta desactivar el inicio antiguo.
- **Olvidaste el PIN:** `adb shell pm clear com.codezxmax.umbral` (vuelve a 1234).
- **Quieres volver al inicio de siempre:** `adb shell pm enable com.google.android.tvlauncher` y después `adb uninstall com.codezxmax.umbral`

## 📄 Licencia

Umbral TV es software libre bajo la [licencia Apache 2.0](LICENSE). Puedes usarlo y modificarlo, también con fines comerciales. Si lo compartes, incluye la licencia y el archivo [NOTICE](NOTICE) e indica qué archivos cambiaste. La licencia no da permiso para usar los nombres Umbral TV ni CodezxMax como marca, y el software se entrega tal cual, sin garantías.

Incluye trabajo de terceros, con sus créditos en [NOTICE](NOTICE): el protocolo de control remoto adaptado de [androidtvremote2](https://github.com/tronikos/androidtvremote2) (Apache 2.0), [qrcode-generator](https://github.com/kazuhikoarase/qrcode-generator) (MIT) y las fuentes Space Grotesk e Inter (OFL 1.1).

---

<p align="center">Hecho por <a href="https://github.com/codezxmax">CodezxMax</a></p>

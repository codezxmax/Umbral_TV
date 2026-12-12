<p align="center">
  <img src="app/src/main/res/mipmap-xxhdpi/ic_launcher.png" width="96" alt="Ícono de Umbral">
</p>

<h1 align="center">Umbral</h1>

<p align="center">
  Inicio de sesión con PIN y menú de apps propio para Android TV.
</p>

<p align="center">
  <a href="https://github.com/codezxmax/Umbral/releases/latest"><img alt="Última versión" src="https://img.shields.io/github/v/release/codezxmax/Umbral?label=versi%C3%B3n&color=4c8dff"></a>
  <img alt="Android TV 7.0 o superior" src="https://img.shields.io/badge/Android%20TV-7.0%2B-3DDC84?logo=android&logoColor=white">
  <a href="LICENSE"><img alt="Licencia Apache 2.0" src="https://img.shields.io/badge/licencia-Apache%202.0-D22128?logo=apache&logoColor=white"></a>
</p>

<p align="center">
  <img src="docs/inicio-de-sesion.png" width="49%" alt="Pantalla de inicio de sesión">
  <img src="docs/menu.png" width="49%" alt="Menú de apps">
</p>

## ✨ Qué hace

- 🔒 **Pide tu PIN** al prender la tele y al volver del modo de espera.
- 🏠 **Toma el botón Inicio**: el control abre Umbral en vez del inicio de Android TV.
- 📺 **Reúne todo en un menú**: tus apps, las entradas HDMI y los ajustes, pensado para usarse con el control.
- 🔄 **Se actualiza desde el menú** cuando sale una versión nueva.
- 🛡️ **Cuida tu PIN**: nunca lo guarda tal cual, y después de 5 intentos fallidos hay que esperar 30 segundos.

## 📥 Instalar

> [!TIP]
> Solo necesitas un PC con Windows conectado a la misma red que la tele. No hace falta cable.

1. **Activa la depuración en la tele.** En *Configuración › Preferencias del dispositivo › Información*, presiona OK 7 veces sobre **Compilación**. Después, en *Opciones para desarrolladores*, activa **Depuración por USB** (y **Depuración de red**, si aparece).
2. **Anota la IP de la tele**, que aparece en *Configuración › Red e Internet*.
3. **Descarga [`Umbral-instalador.zip`](https://github.com/codezxmax/Umbral/releases/latest/download/Umbral-instalador.zip)**, descomprímelo y abre `instalar.bat`. Si no tienes ADB, el instalador lo descarga.
4. **Acepta en la tele** el aviso que pide permitir la depuración.

El PIN inicial es **1234**. Cámbialo en *Sistema › Cambiar PIN*.

<details>
<summary>💾 Instalar sin PC</summary>
<br>

Copia [`umbral.apk`](https://github.com/codezxmax/Umbral/releases/latest/download/umbral.apk) a un pendrive, instálalo en la tele con un explorador de archivos y activa **Umbral** en *Configuración › Preferencias del dispositivo › Accesibilidad*.

</details>

## 🔄 Actualizaciones

Umbral revisa cada 6 horas si hay una versión nueva. Cuando la hay, muestra un aviso en el menú: elige **Actualizar** y, si Android lo pide, confirma con el control. Antes de instalarla, comprueba que el archivo descargado sea idéntico al publicado. También puedes buscar a mano en *Sistema › Actualizar*.

## 🔐 Privacidad

- Umbral no tiene cuentas ni publicidad, y no envía tus datos a ninguna parte. Solo se conecta a GitHub para buscar actualizaciones.
- Usa el permiso de accesibilidad para saber qué app se abre y para atender el botón Inicio. No lee lo que muestra la pantalla.

## 🧩 Cómo funciona

| Parte | Qué hace |
| --- | --- |
| `MainActivity` | Muestra la interfaz a pantalla completa y se declara como pantalla de inicio. |
| `UmbralService` | Muestra el inicio de sesión al encender, toma el botón Inicio y, con la sesión bloqueada, vuelve a Umbral si se abre otra app. |
| `Store` | Guarda tu nombre y el hash del PIN. |
| `Updater` | Busca, descarga, comprueba e instala las versiones nuevas. |
| `assets/web/` | La interfaz, hecha con HTML, CSS y JavaScript. |

## 🛠️ Si algo sale mal

- **Al salir de una app aparece el inicio antiguo:** abre `instalar.bat` otra vez y acepta desactivar el inicio antiguo.
- **Olvidaste el PIN:** `adb shell pm clear com.codezxmax.umbral` (vuelve a 1234).
- **Quieres volver al inicio de siempre:** `adb shell pm enable com.google.android.tvlauncher` y después `adb uninstall com.codezxmax.umbral`

## 📄 Licencia

Umbral es software libre bajo la [licencia Apache 2.0](LICENSE). Puedes usarlo y modificarlo, también con fines comerciales. Si lo compartes, incluye la licencia y el archivo [NOTICE](NOTICE) e indica qué archivos cambiaste. La licencia no da permiso para usar los nombres Umbral ni CodezxMax como marca, y el software se entrega tal cual, sin garantías.

---

<p align="center">Hecho por <a href="https://github.com/codezxmax">CodezxMax</a></p>

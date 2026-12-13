@echo off
setlocal EnableDelayedExpansion
title Instalar Umbral TV en la tele
cd /d "%~dp0"

set "PKG=com.codezxmax.umbral"
set "SVC=%PKG%/%PKG%.UmbralService"
set "APK=%~dp0umbral.apk"
set "APKURL=https://github.com/codezxmax/Umbral_TV/releases/latest/download/umbral.apk"
set "PT=%~dp0platform-tools"
set "PTZIP=%TEMP%\platform-tools-umbral.zip"
set "PTURL=https://dl.google.com/android/repository/platform-tools-latest-windows.zip"
set "TMPF=%TEMP%\umbral-adb.txt"

rem ---------- Umbral TV: el umbral.apk de esta carpeta, o la ultima version publicada ----------
if exist "%APK%" goto :apk_listo
echo Descargando la ultima version de Umbral TV...
curl.exe -fsSL -o "%APK%" "%APKURL%" 2>nul
if not exist "%APK%" powershell -NoProfile -Command "Invoke-WebRequest -UseBasicParsing -Uri '%APKURL%' -OutFile '%APK%'"
if exist "%APK%" goto :apk_listo
echo No encuentro umbral.apk ni pude descargarlo. Revisa tu conexion a internet.
pause
exit /b 1
:apk_listo

rem ---------- ADB: el que ya tengas instalado, o el oficial de Google descargado en esta carpeta ----------
set "ADB="
where adb > "%TMPF%" 2>nul
if not errorlevel 1 for /f "usebackq delims=" %%p in ("%TMPF%") do if not defined ADB set "ADB=%%p"
if not defined ADB if exist "%PT%\adb.exe" set "ADB=%PT%\adb.exe"
if defined ADB goto :adb_listo

echo Descargando ADB (herramientas oficiales de Google, unos 15 MB)...
curl.exe -fsSL -o "%PTZIP%" "%PTURL%" 2>nul
if not exist "%PTZIP%" powershell -NoProfile -Command "Invoke-WebRequest -UseBasicParsing -Uri '%PTURL%' -OutFile '%PTZIP%'"
if not exist "%PTZIP%" goto :sin_adb
tar.exe -xf "%PTZIP%" -C "%~dp0." 2>nul
if not exist "%PT%\adb.exe" powershell -NoProfile -Command "Expand-Archive -Force -Path '%PTZIP%' -DestinationPath '%~dp0.'"
del "%PTZIP%" >nul 2>nul
if not exist "%PT%\adb.exe" goto :sin_adb
set "ADB=%PT%\adb.exe"

:adb_listo
echo.
echo Antes de seguir, en la tele:
echo   1. Configuracion ^> Preferencias del dispositivo ^> Informacion:
echo      presiona OK 7 veces sobre "Compilacion".
echo   2. Preferencias del dispositivo ^> Opciones para desarrolladores:
echo      activa "Depuracion por USB" (y "Depuracion de red" si aparece).
echo   3. Configuracion ^> Red e Internet ^> tu red: anota la "Direccion IP".
echo.

:conectar
set "IP="
set /p "IP=IP de la tele (por ejemplo 192.168.1.45): "
if not defined IP goto :conectar
set "DEV=%IP%:5555"
"%ADB%" connect %DEV% >nul 2>nul

:estado
"%ADB%" -s %DEV% get-state > "%TMPF%" 2>&1
set "STATE="
for /f "usebackq delims=" %%s in ("%TMPF%") do if not defined STATE set "STATE=%%s"
if /i "!STATE!"=="device" goto :conectado
if not "!STATE:unauthorized=!"=="!STATE!" (
  echo.
  echo En la tele aparece "Permitir depuracion?": marca "Permitir siempre" y presiona Aceptar.
  pause
  goto :estado
)
echo No pude conectarme a %IP%. Revisa la IP y que la depuracion este activa en la tele.
echo Si tu tele tiene una opcion "Depuracion de red" o "ADB por red", activala tambien.
echo.
goto :conectar

:conectado
echo.
echo Instalando Umbral TV...
"%ADB%" -s %DEV% install -r "%APK%" > "%TMPF%" 2>&1
type "%TMPF%"
findstr /c:"INSTALL_FAILED_UPDATE_INCOMPATIBLE" "%TMPF%" >nul
if errorlevel 1 goto :revisar_instalacion
echo.
echo En la tele hay un Umbral TV firmado con otra llave. Lo desinstalo y lo instalo de nuevo.
echo El PIN vuelve a 1234.
"%ADB%" -s %DEV% uninstall %PKG% >nul 2>nul
"%ADB%" -s %DEV% install -r "%APK%" > "%TMPF%" 2>&1
type "%TMPF%"
:revisar_instalacion
findstr /c:"Success" "%TMPF%" >nul
if errorlevel 1 goto :fallo_instalar

rem Activa el servicio de Umbral TV sin borrar otros servicios de accesibilidad que ya existan
"%ADB%" -s %DEV% shell settings get secure enabled_accessibility_services > "%TMPF%" 2>nul
set "CUR="
for /f "usebackq delims=" %%a in ("%TMPF%") do if not defined CUR set "CUR=%%a"
if /i "!CUR!"=="null" set "CUR="
set "NEW=!CUR!"
if not defined CUR (
  set "NEW=%SVC%"
) else (
  if "!CUR:%PKG%=!"=="!CUR!" set "NEW=!CUR!:%SVC%"
)
"%ADB%" -s %DEV% shell settings put secure enabled_accessibility_services '!NEW!'
"%ADB%" -s %DEV% shell settings put secure accessibility_enabled 1

rem Permite que Umbral TV instale sus propias actualizaciones
"%ADB%" -s %DEV% shell appops set %PKG% REQUEST_INSTALL_PACKAGES allow >nul 2>nul

rem Modo AFK como protector de pantalla de la tele (se cambia en Preferencias del dispositivo > Protector de pantalla)
"%ADB%" -s %DEV% shell settings put secure screensaver_components %PKG%/.ProtectorPantalla >nul 2>nul
"%ADB%" -s %DEV% shell settings put secure screensaver_enabled 1 >nul 2>nul
"%ADB%" -s %DEV% shell settings put secure screensaver_activate_on_sleep 1 >nul 2>nul

rem Tele mas rapida: animaciones del sistema al doble de velocidad (se cambia desde el celular,
rem en Ajustes > Velocidad de la tele, o en Opciones para desarrolladores)
"%ADB%" -s %DEV% shell settings put global window_animation_scale 0.5 >nul 2>nul
"%ADB%" -s %DEV% shell settings put global transition_animation_scale 0.5 >nul 2>nul
"%ADB%" -s %DEV% shell settings put global animator_duration_scale 0.5 >nul 2>nul

rem "Continuar viendo": permite a Umbral TV ver que se esta reproduciendo (titulo e imagen)
"%ADB%" -s %DEV% shell cmd notification allow_listener %PKG%/%PKG%.Reproduccion >nul 2>nul

rem Configuracion de Umbral TV: ver las redes Wi-Fi cercanas y los dispositivos Bluetooth
"%ADB%" -s %DEV% shell pm grant %PKG% android.permission.ACCESS_FINE_LOCATION >nul 2>nul
"%ADB%" -s %DEV% shell pm grant %PKG% android.permission.ACCESS_COARSE_LOCATION >nul 2>nul
"%ADB%" -s %DEV% shell pm grant %PKG% android.permission.BLUETOOTH_CONNECT >nul 2>nul
"%ADB%" -s %DEV% shell pm grant %PKG% android.permission.BLUETOOTH_SCAN >nul 2>nul

rem Si la tele apaga sola la depuracion, Umbral TV la vuelve a prender
"%ADB%" -s %DEV% shell pm grant %PKG% android.permission.WRITE_SECURE_SETTINGS >nul 2>nul

rem ---------- Umbral TV como inicio de la tele ----------
rem set-home-activity sirve hasta Android 9; desde Android 10 el inicio se elige con "role".
"%ADB%" -s %DEV% shell cmd package set-home-activity %PKG%/.MainActivity >nul 2>nul
"%ADB%" -s %DEV% shell cmd role add-role-holder android.app.role.HOME %PKG% >nul 2>nul
call :es_inicio
if "!INICIO!"=="si" goto :inicio_listo

echo.
echo Android TV todavia puede volver a su inicio antiguo, por ejemplo al salir de Netflix.
echo Para que siempre aparezca Umbral TV puedo desactivar ese inicio. Se puede revertir cuando quieras.
:preguntar_inicio
set "RESP="
set /p "RESP=Desactivar el inicio antiguo de Android TV? (S/N): "
if /i "!RESP!"=="N" goto :inicio_listo
if /i not "!RESP!"=="S" goto :preguntar_inicio
for %%L in (com.google.android.tvlauncher com.google.android.leanbacklauncher) do (
  "%ADB%" -s %DEV% shell pm disable-user --user 0 %%L >nul 2>nul
)
"%ADB%" -s %DEV% shell cmd package set-home-activity %PKG%/.MainActivity >nul 2>nul
"%ADB%" -s %DEV% shell cmd role add-role-holder android.app.role.HOME %PKG% >nul 2>nul
call :es_inicio
if "!INICIO!"=="si" (
  echo Listo: el inicio antiguo quedo desactivado y Umbral TV es el inicio de la tele.
  echo Para reactivarlo: adb shell pm enable com.google.android.tvlauncher
) else (
  echo No pude dejar a Umbral TV como inicio. Igual vuelve a Umbral TV gracias a su servicio.
)

:inicio_listo
if "!INICIO!"=="si" (
  "%ADB%" -s %DEV% shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >nul 2>nul
) else (
  "%ADB%" -s %DEV% shell am start -n %PKG%/.MainActivity >nul 2>nul
)
del "%TMPF%" >nul 2>nul

echo.
echo Listo: Umbral TV quedo instalado y abierto en la tele.
echo Si es la primera vez, el PIN es 1234. Cambialo en Sistema ^> Cambiar PIN.
echo Control desde el celular: en Sistema ^> Control remoto escanea el codigo QR.
echo Para manejar todas las apps desde el celular: en el celular, Ajustes ^> Control de apps ^> Activar,
echo y en la tele acepta "Permitir la depuracion" marcando "Permitir siempre".
echo Umbral TV se actualiza solo: revisa cada 2 minutos si hay una version nueva.
echo Las animaciones de la tele quedaron al doble de velocidad.
pause
exit /b 0

:sin_adb
echo No pude descargar ADB. Revisa tu conexion a internet y vuelve a abrir este archivo.
pause
exit /b 1

:fallo_instalar
echo No se pudo instalar. Revisa que la depuracion siga activa y vuelve a abrir este archivo.
pause
exit /b 1

rem ---------- Deja INICIO=si si Android abre Umbral TV al ir al inicio ----------
:es_inicio
set "INICIO=no"
"%ADB%" -s %DEV% shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME > "%TMPF%" 2>nul
findstr /c:"%PKG%/" "%TMPF%" >nul && set "INICIO=si"
exit /b 0

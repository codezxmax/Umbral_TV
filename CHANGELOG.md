# Cambios

## 0.9.0

- **Las teclas del celular reaccionan antes:** con Umbral TV en pantalla van directo a su menú, sin dar la vuelta por el servicio de Google. Inicio y Atrás tampoco la dan. Y al retomar el celular, la primera tecla ya no espera a que la tele arme la lista de apps.
- **Mantener apretado, como con el control físico:** las flechas, el volumen, adelantar, retroceder y borrar los repite la propia tele mientras los mantienes. Avanza más rápido y se detiene al soltar; antes viajaba un mensaje por cada repetición. Si se corta la red, la tele suelta la tecla sola. Dentro de las apps, Umbral TV comprueba la primera vez si el servicio de Google de tu tele sabe dejar teclas apretadas; si no, manda toques seguidos.
- **El control abre al instante:** la página queda guardada en el celular, así que abre aunque el Wi-Fi ande lento o la tele no conteste, y conecta apenas puede. Cuando Umbral TV se actualiza, la página se renueva sola: ya no hay que cerrarla y abrirla de nuevo.
- **Al desbloquear el celular no hay que esperar:** si la conexión no contesta al tiro, se abre otra en paralelo y se queda la primera que responda. Para reconectar se usa primero la IP, que es más rápida que preguntar el nombre de la tele.
- **Se acomoda a cada pantalla:** todos los botones caben sin deslizar en celulares chicos, plegables y tablets. Con el celular de lado, la cruz queda a la izquierda y los botones a la derecha.
- **El menú de la tele se adapta a su velocidad:** cada movimiento redibuja menos. Si a la tele le cuesta, pasa sola a un modo liviano, sin animaciones ni brillos. También cabe en pantallas más anchas o más cuadradas que 16:9.
- **Touchpad:** un deslizamiento largo da todos los pasos que corresponden, y si dejas el dedo quieto sigue en esa dirección.
- En *Ajustes › Velocidad* del celular aparece cuánto demora la tele en contestar, y el diagnóstico trae los tiempos dentro de la tele.
- Los íconos de las apps en el celular pesan mucho menos, y la lista se actualiza sola al instalar o borrar una app en la tele.
- **Permiso de depuración:** la tele pregunta solo cuando tocas *Activar* o *Reintentar* en el celular, nunca al encender. Y se explica mejor cómo aceptarlo, porque al bajar el foco queda en «Cancelar».
- Al vincular el control de Google, si la tele demora en guardar el permiso ya no vuelve a «Sin vincular». Y «Continuar» ya no muestra la ventana del código.

## 0.8.9

- **El control del celular ya no se pierde tan fácil:** el celular y la tele comprueban cada pocos segundos que la conexión siga viva. Antes, si el Wi-Fi se cortaba sin avisar, el control podía decir «Conectado» sin estarlo.
- **Al desbloquear el celular** se comprueba la conexión al tiro y, si murió, se abre otra. Lo que toques mientras tanto se guarda unos segundos y se manda apenas vuelve; si no alcanza a llegar, el celular lo dice.
- Para reconectar se prueban a la vez la dirección fija y la IP, sin recargar la página, y se reintenta cada 3 segundos como máximo (antes, hasta 10).
- El Wi-Fi de la tele ya no se duerme para ahorrar mientras un celular está conectado y la pantalla está prendida.
- Al actualizarse, Umbral TV espera a que se libere su puerto de siempre en vez de cambiarse a otro, donde el celular no lo encontraba.
- Los avisos distinguen entre «la tele no contesta» y «el código cambió»: solo en el segundo caso hay que escanear el QR de nuevo.

## 0.8.8

- **La depuración ya no hay que prenderla a cada rato:** si la tele la apaga (al apagarse, al instalar algo o sin razón), Umbral TV la vuelve a prender sola, como estaba cuando funcionaba. Para eso, la primera vez que conecta se da permiso de cambiar ajustes del sistema; solo vuelve a encender, nunca apaga nada.
- **Sin el aviso «¿Permitir la depuración?» cada tanto:** al reconectarse sola, Umbral TV ya no lo muestra. Si la tele olvidó el permiso, el celular lo dice y el aviso aparece solo cuando tocas **Reintentar**. Antes, si nadie aceptaba, volvía a preguntar cada 10 minutos.
- Con el control de Google vinculado, la depuración aparece como opcional en el celular y ya no llegan avisos cuando se apaga.
- El diagnóstico de la tele trae el historial de la depuración: cuándo se apagó, qué se volvió a prender y hace cuánto se había prendido la tele.
- En *Ajustes › Control de apps* del celular, los estados «Activo» y «Vinculado» ya no se ven como el botón OK.

## 0.8.7

- **Háblale al Asistente de la tele con el celular:** con el control de Google vinculado, el micrófono de la hoja del Asistente manda tu voz directo al Asistente de la tele, como la app Google TV. Se corta sola cuando terminas de hablar, y lo que dices mientras la tele abre el Asistente no se pierde.
- Lo que escribes se le dicta al Asistente al ritmo en que se habla, porque escucha en vivo (antes le llegaba todo de golpe).
- El diagnóstico de la tele muestra lo que se probó en el último pedido y cómo terminó la última vez que le hablaste por el celular.

## 0.8.6

- **El Asistente, dictado por el control de Google:** en teles como la Caixun, el Asistente no atiende la búsqueda de Android, pero sí al micrófono del control. Ahora la tele dice lo que pediste con su voz y se lo manda al Asistente por el control remoto de Google, igual que el micrófono de la app Google TV. Funciona con lo que escribes, dictas con el teclado o le hablas al celular. La tele recuerda qué forma resultó y la prueba primero.
- Si para eso falta vincular el control de Google, la hoja del Asistente lo dice y ofrece un botón que pide el código en la tele y lleva a escribirlo.
- Ya no se activa el inicio de Google para el Asistente: el botón del control físico funciona sin él. Si la 0.8.4 o la 0.8.5 lo dejó activado, se vuelve a desactivar.

## 0.8.5

- **Asistente:** si no aparece, la tele prueba dos formas más de abrirlo con el control por depuración: la tecla del Asistente (como el botón del control) y la sesión de voz directa. La prueba con el inicio de Google espera a que la tele note el cambio antes de volver a preguntar.
- El diagnóstico trae lo que anotó el Asistente mientras se le pedía, el estado de su servicio de voz, su versión y las teclas especiales del control.

## 0.8.4

- **Asistente con el inicio de Google desactivado:** en algunas teles el Asistente muestra lo que encuentra dentro del inicio de Google, que `instalar.bat` desactiva si se lo pides, y sin él no aparece nada. Si el Asistente no aparece, Umbral TV activa ese inicio (con el control por depuración) y vuelve a preguntar. Si así funciona, lo recuerda: desde ahí lo activa solo mientras usas el Asistente y lo vuelve a desactivar al salir. Tu inicio sigue siendo Umbral TV.
- Mientras la tele prueba, el celular muestra en qué va y espera más antes de darlo por perdido.
- **Diagnóstico de la tele** en la hoja del Asistente: junta lo que sabe la tele (ventanas, teclas especiales del control, apps desactivadas y su registro) para copiarlo.

## 0.8.3

- **Dirección fija para el control del celular:** la tele responde en tu red a un nombre que no cambia, como `umbral-7f3a.local`, y el control se pasa solo a él. Si la tele se cambia de Wi-Fi o le toca otra IP, el celular vuelve a conectarse sin escanear el QR de nuevo, mientras esté en la misma red. Funciona en iPhone y en Android con el sistema al día; si el celular no reconoce el nombre, el control sigue usando la IP.
- Si el control no logra conectar, prueba la otra dirección que conoce (el nombre fijo o la última IP) antes de pedir el QR, también en el control agregado a la pantalla de inicio.
- La ventana del QR y *Configuración › Control desde el celular* muestran la dirección fija. Al conectar la tele a otro Wi-Fi, el aviso recuerda que el control vuelve solo.

## 0.8.2

- **Asistente más confiable:** Umbral TV ya no tapa la búsqueda que muestra el Asistente (en algunas teles la muestra el inicio de Android TV) y, con el control por depuración activo, si el Asistente no aparece lo vuelve a pedir como lo hace adb.
- La tele confirma en el celular si el Asistente apareció. Si no, la hoja del Asistente dice qué pasó y trae los detalles para copiarlos.
- El micrófono de la hoja del Asistente siempre se ve: si el navegador todavía no lo presta, al tocarlo aparecen los pasos para activarlo.

## 0.8.1

- **Háblale al Asistente con el celular:** en la hoja del Asistente, toca el micrófono y habla, o mantenlo apretado mientras hablas. Funciona en los navegadores que prestan el micrófono a la página del control; en Chrome para Android se activa una sola vez y la hoja explica cómo. En los demás, se sigue dictando con el micrófono del teclado.

## 0.8.0

- **Asistente de Google en el control del celular:** el botón **Asistente** abre una hoja donde escribes lo que quieres, o lo dictas con el micrófono del teclado del celular, y la tele se lo pregunta al Asistente. **Abrir en la tele** lo deja escuchando el micrófono del control de la tele.

## 0.7.0

- **Configuración propia de Umbral TV:** un panel a la derecha con Wi-Fi y red, Bluetooth, pantalla y sonido, apps, Umbral TV, control desde el celular y sistema. Se abre con el botón ⚙️ del menú, en *Sistema › Configuración* o desde el celular (*Ajustes › Configuración de la tele*). Si estás viendo algo, aparece encima y Atrás vuelve a lo que veías.
- **Wi-Fi:** redes cercanas con su señal, prender y apagar, y conectar con la contraseña escrita en el teclado de la pantalla o en el celular, sin que quede en las sugerencias. En Android 11 o más nuevo, conectar desde Umbral TV necesita el control por depuración; si no está, se abre el Wi-Fi de Android.
- **Bluetooth:** lo vinculado, buscar y vincular controles, audífonos y parlantes, y olvidarlos.
- **Pantalla y sonido:** volumen, velocidad de la tele y tiempo del modo AFK desde la misma tele.
- **Apps:** abrir, ver la información o desinstalar cualquier app.
- **Sistema:** versión, buscar actualizaciones, fecha y hora, espacio libre y reiniciar la tele (con el control por depuración).
- *Tu nombre* pasó a *Configuración › Umbral TV*.
- `instalar.bat` da los permisos de ubicación y Bluetooth que Android pide para buscar redes y dispositivos.

## 0.6.0

- **Actualizaciones sin confirmar:** apenas Umbral TV encuentra una versión nueva, se instala solo, aunque estés viendo otra app. En Android 12 o más nuevo lo hace el instalador de Android; en versiones anteriores, el control por depuración, si está activo. Si la tele no permite ninguno de los dos, sigue pidiendo confirmar en el menú.
- El celular avisa cuando Umbral TV se está actualizando, y el control vuelve solo al terminar.

## 0.5.0

- **Control del celular mucho más rápido:** el control por depuración deja abierto en la tele un programa que recibe las teclas (como hace scrcpy). Cada tecla llega en milisegundos en vez de medio segundo, y el teclado ahora escribe tildes y ñ.
- **Velocidad de la tele:** en el celular, *Ajustes › Velocidad de la tele* acelera las animaciones de todo el sistema (Normal, Rápida o Al instante). `instalar.bat` las deja al doble de rápido.
- **Menú más liviano:** sin fondos animados, con menos sombras y movimiento inmediato entre filas. Los íconos de las apps quedan guardados, así el menú aparece al tiro.
- El control de Google manda cada tecla al instante, sin esperar a juntar más.

## 0.4.0

- Diseño nuevo del menú y del PIN: avatar ilustrado, clima a color, barra de avisos, apps en un carrusel con foco naranjo, entradas en botones y teclas cuadradas.
- **Continuar viendo**: el menú muestra lo último que viste (título e imagen) con un botón para seguir. Si la tele no lo permite, muestra la última app que usaste.
- **Control de apps por depuración**: el celular ahora maneja Netflix, YouTube y cualquier app usando la depuración por red de la tele. Se activa en *Ajustes › Control de apps* del celular y la tele pregunta una sola vez.
- Vincular con el control de Google está siempre disponible y avisa qué falló si no resulta.
- El código QR usa la dirección de la red activa de la tele y muestra otras por si el celular no abre.
- Botones nuevos arriba del menú: control desde el celular, red, búsqueda y ajustes.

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

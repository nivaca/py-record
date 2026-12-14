# py-record 1.0: descripción

## Análisis

py-record es una app de Android que graba música del micrófono del teléfono, o de un micrófono o una interfaz de audio conectados a él, sin efectos, sin ganancia automática y sin compresión ni limitador. El requisito de partida fue ese: grabar con la mejor calidad que dé el teléfono, ajustable, y sin nada entre el micrófono y el archivo.

El problema está en que el teléfono está hecho para llamar. Si una app abre el micrófono de la manera corriente, Android puede ponerle un control automático de ganancia, que sube el nivel en los pasajes suaves y lo baja en los fuertes, una supresión de ruido y una cancelación de eco; algunos teléfonos añaden otros. Para la voz ayudan. A la música le aplastan la dinámica.

De ahí salieron los demás requisitos: elegir la entrada (el micrófono del teléfono, uno USB, el de unos auriculares, una entrada de línea); escribir WAV de 16 o 24 bits o de 32 bits de coma flotante, o FLAC sin pérdida; ofrecer solo las frecuencias y los canales que admite cada entrada; medidores de nivel con aviso de saturación; decir lo que Android hace de verdad con el sonido; pausar; seguir grabando con la pantalla apagada; no perder una grabación si algo falla; y una lista para reproducir, renombrar, compartir y borrar lo grabado.

## Diseño

Lo componen unos pocos módulos en Kotlin. `Recorder` abre la entrada con `AudioRecord`, apaga los efectos y lee las muestras en un hilo de prioridad de audio; otro hilo las escribe, para que una memoria lenta no retrase la lectura. `Wav` y `Flac` escriben los archivos sobre una interfaz mínima, `Sink`, que en el teléfono es el descriptor del MediaStore y en las pruebas un archivo temporal. `Samples` mide los picos y convierte a enteros para FLAC. `Engine` es el grabador único de la app, y `RecordService`, un servicio en primer plano de tipo micrófono, lo mantiene vivo. `Presets` tiene los preajustes; `Library` guarda y lista los archivos; `Actions` reproduce, renombra y comparte una grabación, desde la lista o desde la ventana; `Inputs` sabe qué entradas hay y qué admiten; `MainActivity`, `MeterView`, `Dialogs` y `RecordingsActivity` son la interfaz.

La decisión principal fue la fuente: `UNPROCESSED`, que Android define sin ningún procesamiento, donde el teléfono la tiene, y si no `VOICE_RECOGNITION`, que por las reglas de Android no lleva ganancia automática. En las dos se crean sobre la sesión de grabación los tres efectos que Android deja tocar y se apagan. No hay ganancia digital, normalización, dither ni limitador en ninguna parte.

La otra fue preguntar después, cada segundo, cómo graba de verdad la entrada (`getActiveRecordingConfiguration`): su propio formato, los efectos activos, si Android la silenció. La ventana lo dice. Como Android no sabe si sus dos canales son en realidad un solo micrófono copiado (así resultó el Moto g55 en la primera prueba), la app compara los canales, y si son iguales durante tres segundos de sonido avisa que la entrada es mono.

Para no elegir la frecuencia, la profundidad y los canales uno por uno, los ajustes empiezan con cinco preajustes en FLAC (música HQ, voz HQ, música normal, voz normal y voz LQ), que se ajustan a la entrada como cualquier otra elección; tocar un valor a mano los vuelve personalizados. La configuración se guarda como JSON en las preferencias de la app.

## Implementación

Está escrito en Kotlin, sin AndroidX ni código nativo; lleva solo la biblioteca estándar de Kotlin. Son unas 3.800 líneas en la app, 860 en sus pruebas y 2.090 en las herramientas.

### El WAV

Las muestras van al archivo byte por byte, como las da Android. La cabecera se reescribe cada dos segundos con los tamaños de lo grabado, para que un archivo cortado se pueda leer. Desde el principio reserva un bloque `JUNK` de 28 bytes que se vuelve `ds64` si la grabación pasa de 4 GB: el archivo pasa a ser RF64 (EBU Tech 3306) sin mover nada.

### El codificador FLAC

Es propio, escrito a partir del RFC 9639, porque el de Android no trata igual los 24 bits en todos los teléfonos. Por bloque de 4096 cuadros prueba los predictores fijos de orden 0 a 4, guarda el residuo con códigos de Rice por particiones, quita los bits bajos que siempre son cero y, en estéreo, elige la forma más corta de guardar los dos canales. Escribe la suma MD5 al final.

### Las caídas

Mientras se graba, el archivo está pendiente en el MediaStore. Si la app o el teléfono fallan, la próxima vez que se abre la app lo arregla: en WAV, los tamaños de lo que hay, en cuadros enteros; en FLAC, busca el último cuadro entero por sus CRC, corta lo demás y pone el total en STREAMINFO.

### Los medidores

Una barra por canal en dBFS, de −60 a 0, que sube al instante y baja despacio, con marca del pico y un recuadro con el pico más alto, que dice CLIP en rojo hasta que se tocan. De fábrica solo se muestran mientras graba, y antes el micrófono queda cerrado; un ajuste los deja escuchar también antes, para colocar el teléfono.

### La ventana

Mientras graba, un «● GRABANDO» rojo late sobre el tiempo, también rojo; en la pausa, «❚❚ EN PAUSA» en ámbar, y el botón Pausa solo aparece entonces. Grabar pide un toque, y parar otro; un ajuste, apagado de fábrica, hace que parar pida mantener pulsado el botón, porque un toque por error en medio de una interpretación es fácil (el espacio y la notificación paran enseguida). En la versión 1.0 esa pulsación larga era obligatoria. Sin grabar, el centro muestra la última grabación con Reproducir, Cambiar el nombre y Compartir. La línea del formato abre un menú con los preajustes. Los avisos son líneas cortas, ⓘ o ⚠ en ámbar, y un toque los muestra completos. En la lista, cada grabación suena en una barra al pie. Un detalle de Android: tras tocar la pantalla, la ventana recibe solo la liberación de la primera tecla, así que la app actúa sobre ella si no vio la pulsación.

## Validación

Hay 40 pruebas en Kotlin, en la JVM, y 21 en Python. Las del WAV revisan la cabecera de cada formato, las muestras byte por byte, el byte de relleno, el bloque INFO, el paso a RF64 y el arreglo de un archivo cortado; si `ffprobe` está instalado, lee cada archivo. Las de FLAC comprueban, con un decodificador propio de las pruebas y con el programa `flac` de referencia, que cada archivo se decodifica en las mismas muestras, con su total y su MD5: ruido al tope, un seno, silencio, bits desperdiciados, estéreo correlacionado, bloques finales cortos, frecuencias sin código propio; y que un archivo cortado en cuatro lugares se arregla. Otras revisan los medidores, la configuración, los preajustes, los nombres y las etiquetas, que cada texto tenga su español y que las licencias coincidan. Las de Python revisan las herramientas de publicación. `tools/test.sh` corre todas a la vez.

La app se probó también en el emulador de Android 16: la ventana en vertical y en horizontal, clara y oscura, en inglés y en español; los medidores antes de grabar; los ajustes; una grabación WAV con pausa, leída por `ffprobe`; grabaciones FLAC comprobadas por `flac` con su MD5; Pausa, Seguir y Parar desde la notificación; la app matada a media grabación y el archivo recuperado; la lista, con su reproductor, cambio de nombre, y selección de varias grabaciones para compartirlas o borrarlas juntas; y cada cambio de la ventana (el toque que no para, la pulsación larga que sí, el menú de preajustes, los avisos completos, la tarjeta tras una toma). El emulador no tiene fuente sin procesar ni micrófono real, así que la app se probó luego en un Moto g55 (Android 16): Android confirmó que la grabación no lleva ningún efecto ni conversión de frecuencia, que el micrófono da 16 bits y que sus «dos canales» son uno solo copiado. Queda por probar con una interfaz USB.

## Plataforma

Funciona en Android 10 o posterior, en cualquier teléfono con micrófono; los enteros de 24 bits piden Android 12. Pide el micrófono; en Android 13 y posteriores, mostrar su notificación (se puede negar); y leer audio, solo para listar las grabaciones hechas antes de reinstalar la app. No necesita internet ni lo usa.

### Licencias

Es software libre, bajo la Licencia Pública General de GNU, versión 3 o posterior. Lleva la biblioteca estándar de Kotlin 2.2.10, bajo la licencia Apache 2.0, compatible con la GPL 3. Los textos completos van en `LICENSES/` y en la app (menú > Licencias), y `docs/TERCEROS_es.md` dice lo que se tomó de py-metronome para Android (la compilación y las herramientas de publicación) y los documentos que siguen los formatos.

## Ambiente

Fue desarrollado en diciembre de 2026 en Fedora Linux, con el SDK de Android, Gradle y su emulador. El código está en GitHub (https://github.com/nivaca/py-record), y cada versión publica allí su APK firmado, con su firma OpenPGP, `SHA256SUMS` y la clave pública; también está en el repositorio de F-Droid del autor (https://nivaca.codeberg.page/fdroid/repo) y se puede seguir con Obtainium. El código de cada versión se guarda en Zenodo (DOI de concepto 10.5281/zenodo.25029231, que lleva siempre a la más nueva). Se instala abriendo el APK en el teléfono, y se compila con `./gradlew assembleRelease` o, para probarlo, `./gradlew installDebug`.

Las grabaciones quedan en `Música/py-record` del teléfono. La configuración se guarda en las preferencias de la app. El autor, Nicolas Vaughan, recibe comentarios en nicolasvaughan@proton.me.

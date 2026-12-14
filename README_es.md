py-record
=========

Una app de Android que graba música del micrófono del teléfono, o de uno
conectado (USB, auriculares), tal como llega: sin efectos, sin ganancia
automática, sin compresión ni limitador. Escribe WAV (16 bits, 24 bits o
32 bits de coma flotante) o FLAC sin pérdida, a las frecuencias de muestreo
que admite la entrada misma.

*Read in English: [README.md](README.md).*

Los teléfonos están hechos para llamar, y casi todas las apps de grabación
toman lo que el teléfono le da a una llamada: una ganancia que sube y baja
el nivel por su cuenta, supresión de ruido, a veces un limitador. Para la
música eso es ruinoso. py-record le pide a Android la entrada *sin
procesar*, que según sus propias reglas no lleva nada de eso, apaga lo que
el teléfono haya puesto de todos modos en la grabación y escribe las
muestras en el archivo sin tocarlas. Después le pregunta a Android cómo
graba de verdad, y lo dice en la pantalla: si la entrada va a otra
frecuencia y Android la convierte, si algún efecto sigue activo, si el
teléfono no tiene entrada sin procesar.


Capturas de pantalla
--------------------

<p>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Grabando, con los niveles y los avisos"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="La ventana, con la última grabación"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Las grabaciones, una sonando"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="Los ajustes"></a>
</p>


Instalación
-----------

Pide Android 10 o posterior. Pide el micrófono; en Android 13 y
posteriores, mostrar su notificación mientras graba (se puede negar); y,
una vez, leer audio, solo para listar las grabaciones hechas antes de
reinstalar la app. No usa internet. El APK firmado de cada versión está en
las [versiones de GitHub](https://github.com/nivaca/py-record/releases).

[![Obtenerlo con Obtainium](docs/img/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.nivaca.pyrecord%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fnivaca%2Fpy-record%22%2C%22author%22%3A%22nivaca%22%2C%22name%22%3A%22py-record%22%7D)

Con [Obtainium](https://github.com/ImranR98/Obtainium) el teléfono instala
la versión más nueva y luego cada una sobre la anterior. La insignia añade
la app a Obtainium con un toque, si Obtainium está instalado (el enlace pasa
por la página de redirección de Obtainium, que tiene analítica); sin ella,
se añade a mano en Obtainium, con la dirección
`https://github.com/nivaca/py-record`.

También está en mi repositorio de F-Droid, con los mismos APK firmados, así
que uno actualiza al otro: en F-Droid (o Droid-ify, Neo Store), añada el
repositorio `https://nivaca.codeberg.page/fdroid/repo`, cuya clave tiene la
huella `E930B855E234BD2DE4F083D454DA0195549005D91A89309F9A3E5510D71E2E46`;
la página <https://nivaca.codeberg.page/fdroid/> lo añade con un toque.

Cada versión se guarda también en Zenodo, con el código y los mismos
archivos firmados: [10.5281/zenodo.25029231](https://doi.org/10.5281/zenodo.25029231)
(este DOI lleva siempre a la versión más nueva).


Qué hace
--------

- Graba del micrófono del teléfono, o de un micrófono o una interfaz de
  audio USB, del micrófono de unos auriculares, de una entrada de línea;
  la entrada se elige en Ajustes, o se deja a Android.
- WAV, con las muestras byte por byte como las da Android: 16 bits,
  24 bits (Android 12 y posteriores) o 32 bits de coma flotante. Al pasar
  de 4 GB el archivo se vuelve RF64, así que una grabación larga nunca se
  corta.
- FLAC, sin pérdida, de 16 o 24 bits, cerca de la mitad del tamaño del
  WAV. El codificador es de py-record, y las pruebas comprueban que cada
  archivo se decodifica en las mismas muestras, también con el programa
  `flac` de referencia.
- Cinco preajustes, todos en FLAC: música HQ (la frecuencia más alta de
  la entrada, 24 bits, estéreo), voz HQ (48 kHz, 24 bits, mono), música
  normal (44,1 kHz, 16 bits, estéreo), voz normal (32 kHz, 16 bits, mono)
  y voz LQ (16 kHz, 16 bits, mono). Cada uno se ajusta a lo que admite la
  entrada; cambiar un valor a mano lo vuelve personalizado.
- Solo se ofrecen las frecuencias y los canales que la entrada elegida
  dice admitir: una frecuencia a la que no va haría que Android convirtiera
  el sonido. La primera vez elige la frecuencia más alta del micrófono del
  teléfono, 24 bits y estéreo, si el teléfono los tiene.
- Sin ganancia digital, sin normalización, sin dither, sin limitador, sin
  compresión, en ninguna parte. Para ajustar el nivel, se mueve el
  teléfono o se gira la ganancia de la interfaz.
- Medidores de nivel por canal, en dBFS, con una marca del pico y el pico
  más alto en un recuadro al lado; si una muestra llega al tope, el
  recuadro dice CLIP en rojo y se queda así hasta que se tocan los
  medidores. Los medidores se muestran solo mientras graba, y antes el micrófono
  queda cerrado; un ajuste los deja escuchar también antes de grabar,
  para colocar el teléfono.
- Lo que Android hace de verdad, debajo de los medidores: la entrada y la
  fuente en uso, el formato propio de la entrada, los efectos activos o
  apagados, y un aviso si Android convierte la frecuencia, silencia la
  entrada (una llamada), o si la memoria no da abasto.
- Una marca clara del estado: “● GRABANDO” en rojo, que late, sobre un
  tiempo rojo mientras graba, y “❚❚ EN PAUSA” en ámbar en la pausa. Pausa
  solo aparece mientras graba.
- Un toque empieza a grabar y otro la para. Un ajuste (apagado de
  fábrica) hace que parar pida mantener pulsado el botón, y así un toque
  en mal sitio no corta una toma; el espacio y el Parar de la
  notificación siguen parando enseguida.
- Un toque en la línea del formato abre los preajustes; los avisos de
  debajo son líneas cortas (ⓘ si informan, ⚠ en ámbar si hay un problema),
  y un toque los muestra completos.
- Sin grabar, el centro de la ventana muestra la última grabación, con
  Reproducir, Cambiar el nombre y Compartir.
- Pausa y reanudación dentro del mismo archivo.
- Sigue grabando con la pantalla apagada o fuera de la app, con una
  notificación que muestra el tiempo y tiene Pausa y Parar. Quitar la app
  de las recientes no la para: perder una toma es peor.
- Los archivos van a `Música/py-record`, con su fecha y hora por nombre
  (`2026-12-09 18-42-05.flac`), y dentro la fecha, el formato y la entrada
  (LIST/INFO en WAV, comentarios Vorbis en FLAC). La cabecera se reescribe
  cada dos segundos; si el teléfono o la app fallan, la grabación se
  arregla y se conserva la próxima vez que se abre la app.
- Una lista de las grabaciones, con su duración, su tamaño y su formato,
  para reproducirlas, cambiarles el nombre, compartirlas y borrarlas; cada
  una suena en una barra al pie de la lista, y un toque largo empieza a
  seleccionar varias, para compartirlas o borrarlas juntas.
- Con un teclado, el espacio graba y para, y la P pausa.
- En inglés y en español, según el teléfono (o según se elija en Ajustes,
  en Android 13 y posteriores). En vertical y en horizontal, clara y
  oscura.


Compilación
-----------

Pide un JDK (17 o posterior) y el SDK de Android con la plataforma 36; no
tiene código nativo. Escriba la ruta del SDK en `local.properties`
(`sdk.dir=/home/yo/Android/Sdk`), o defina `ANDROID_HOME`. Con el teléfono
conectado y la depuración por USB activa:

    ./gradlew installDebug
    adb shell am start -n io.github.nivaca.pyrecord/.MainActivity

`tools/test.sh` corre todas las pruebas a la vez: las del código en Kotlin,
en la JVM (los archivos WAV y FLAC, los medidores, la configuración, los
textos), y las de las herramientas de publicación, en Python. Con `flac` y
`ffprobe` instalados, las pruebas revisan también los archivos con ellos.


Versiones y firmas
------------------

`./gradlew assembleRelease` hace el APK de publicación, reducido con R8, y
lo copia a `dist/py-record-VERSIÓN.apk`, en lugar de los anteriores. Solo
sale firmado si existe el archivo `keystore.properties` en la raíz del
proyecto, con las claves `storeFile`, `storePassword`, `keyAlias` y
`keyPassword`; la clave y ese archivo no están en git. Sin ellos, el APK
sale sin firmar, como en el servidor de compilación de F-Droid.

La copia de `dist/` lleva también una firma OpenPGP,
`dist/py-record-VERSIÓN.apk.asc`, si gpg tiene la clave secreta del
proyecto (la de todos mis programas; su mitad pública es
[GPG-KEY-py-record.asc](GPG-KEY-py-record.asc)). La variable
`PY_RECORD_GPG_KEY` nombra otra clave; sin la clave, la compilación lo dice
y deja solo la firma de Android. Para comprobar una versión:

    gpg --import GPG-KEY-py-record.asc
    gpg --verify py-record-VERSIÓN.apk.asc py-record-VERSIÓN.apk
    gpg --verify SHA256SUMS.asc SHA256SUMS && sha256sum -c SHA256SUMS
    apksigner verify --print-certs py-record-VERSIÓN.apk

El SHA-256 del certificado de Android es
`8353c5958eba9224c4fb9658bc0e5a646336edd3fc2036156f68b726da3f428e`.

Una versión nueva se publica con una sola orden, después de escribir lo
nuevo bajo `## Unreleased` en `CHANGELOG.md` y `## Sin publicar` en
`CHANGELOG_es.md`:

    python3 tools/release.py [--version X.Y] [--dry-run] [--yes]

Primero corre todas las pruebas, y se detiene si una falla. Sube
`versionCode` y `versionName` (de 1.0 a 1.1, salvo que `--version` diga
otra cosa; la primera vez, publica la versión escrita en
`app/build.gradle.kts`), pone en esas dos secciones la versión y la fecha
de hoy, pone la versión en `docs/` y escribe las notas para las tiendas.
Confirma los cambios (`vX.Y`), firma la etiqueta y compila el APK firmado
desde ella, como pide F-Droid; si la compilación falla, deshace la
confirmación y la etiqueta. Escribe `dist/SHA256SUMS` y su firma
`SHA256SUMS.asc`, y comprueba cada firma, y la de la etiqueta, como lo haría
quien la baja, solo con la clave pública; si una falla, no publica nada.
Luego sube `main` y la etiqueta a `origin` (GitHub), hace allí la versión
con el APK, `SHA256SUMS`, sus `.asc` y la clave pública, con notas sacadas
del registro de cambios, pone el APK en mi repositorio de F-Droid y publica
el código de la etiqueta en Zenodo. Pregunta antes de cambiar nada, y
`--dry-run` solo dice lo que haría. Necesita `gh`, `gpg` con la clave del
proyecto, un `main` limpio y `keystore.properties`. Si se detiene después
de etiquetar, correrlo otra vez publica lo que falte.


F-Droid
-------

La descripción, el icono, las capturas y las notas de cada versión para
F-Droid están en `fastlane/metadata/android/` (en inglés y en español;
las capturas, en inglés). La receta de
compilación para el repositorio de F-Droid es
`fdroid/io.github.nivaca.pyrecord.yml`: compila la etiqueta `vVERSIÓN`
desde la carpeta `app` y encuentra las versiones nuevas por sus etiquetas.
`tools/check_reproducible.py [VERSIÓN]` comprueba, como lo haría F-Droid,
que la etiqueta vuelve a dar el APK de la versión, salvo la firma.


Documentación
-------------

- Cómo se hizo: [docs/DESCRIPCIÓN_es.md](docs/DESCRIPCIÓN_es.md) (en
  inglés, [docs/DESCRIPTION.md](docs/DESCRIPTION.md)).
- El software libre que usa, los documentos que siguen sus formatos y lo
  que tomó de mis otros programas: [docs/TERCEROS_es.md](docs/TERCEROS_es.md).
- Los cambios de cada versión: [CHANGELOG_es.md](CHANGELOG_es.md).


Licencia
--------

py-record es software libre: puede redistribuirlo y modificarlo bajo los
términos de la Licencia Pública General de GNU publicada por la Free
Software Foundation, ya sea la versión 3 de la licencia o (a su elección)
cualquier versión posterior (`GPL-3.0-or-later`; véase [LICENSE](LICENSE)).

El APK lleva también la [biblioteca estándar de Kotlin](https://kotlinlang.org)
2.2.10, © JetBrains y colaboradores, bajo la licencia Apache 2.0. Los textos
completos de las dos licencias están en [`LICENSES/`](LICENSES), y en la
app misma (menú > Licencias).

Nicolas Vaughan, nicolasvaughan@proton.me

Software libre que usa py-record
================================

*(English: [THIRD-PARTY.md](THIRD-PARTY.md))*

py-record es software libre, bajo la Licencia Pública General de GNU,
versión 3 o posterior (GPL-3.0-or-later). Esta página dice lo que el APK
lleva de otros, lo que se tomó de los otros programas del autor, los
documentos que siguen sus formatos de archivo y las herramientas que lo
compilan, lo prueban y lo publican. Las licencias van como identificadores
SPDX, tal como las declara cada proyecto.


Lo que lleva el APK
-------------------

| Software | Versión | Licencia | Derechos | Para qué |
|---|---|---|---|---|
| [Biblioteca estándar de Kotlin](https://kotlinlang.org) | 2.2.10 | Apache-2.0 | © JetBrains s.r.o. y colaboradores de Kotlin | El lenguaje de la app |

La licencia Apache 2.0 permite usarla en un programa bajo la GPL 3. Su
texto completo, y el de la GPL, están en [`LICENSES/`](../LICENSES) y en la
app (menú > Licencias). Todo lo demás que usa la app (el micrófono, el
MediaStore, el reproductor de la lista de grabaciones, la ventana) es parte
de Android. El codificador FLAC es de py-record; no usa ninguna biblioteca.


Lo que tomó de otros programas
------------------------------

Todos son programas del mismo autor, Nicolas Vaughan, bajo la GPL 3 o
posterior.

| Programa | Lo que se tomó |
|---|---|
| [py-metronome para Android](https://github.com/nivaca/py-metronome-android) | La forma de la app: una ventana sin AndroidX, clara u oscura según el teléfono, el idioma elegido para la app sola, las licencias en la app, un servicio en primer plano con su notificación y su bloqueo; la compilación (Gradle, R8, la copia del APK firmado a `dist/` con su firma OpenPGP), el lanzador de pruebas (`tools/test.sh`), las herramientas de publicación (`tools/release.py`, `tools/zenodo.py`, `tools/store_notes.py`, `tools/check_reproducible.py`) y la receta de F-Droid. Código copiado y adaptado. |
| [py-tuner para Android](https://github.com/nivaca/py-tuner-android) | Por medio de py-metronome para Android, donde se escribieron primero: las mismas herramientas de compilación y publicación. |


Documentos que sigue
--------------------

Para estos no se copió ni se leyó código; py-record sigue las
descripciones publicadas de los formatos.

| Documento | Para qué |
|---|---|
| [RFC 9639](https://www.rfc-editor.org/rfc/rfc9639), *Free Lossless Audio Codec (FLAC)* | Los archivos FLAC: los metadatos, los cuadros, los predictores fijos, los códigos de Rice, los modos estéreo, los CRC |
| Las descripciones de RIFF y WAVE de Microsoft (*Multimedia Programming Interface and Data Specifications 1.0*, 1991) | Los archivos WAV y su bloque LIST/INFO |
| [EBU Tech 3306](https://tech.ebu.ch/publications/tech3306), *RF64: An extended File Format for Audio* | Los WAV de más de 4 GB |


Herramientas que lo compilan y lo prueban
-----------------------------------------

| Software | Licencia | Para qué |
|---|---|---|
| [Gradle](https://gradle.org) y su envoltorio (`gradle/wrapper/`, en el código) | Apache-2.0 | Compila la app |
| [Android Gradle Plugin](https://developer.android.com/build) y el SDK de Android (build-tools, plataforma 36, el emulador) | Apache-2.0 (el SDK, bajo la Android Software Development Kit License) | Compila, reduce (R8), firma y revisa el APK; lo corre en un emulador |
| [Compilador de Kotlin](https://kotlinlang.org) | Apache-2.0 | Compila la app |
| [JUnit](https://junit.org/junit4/) 4.13.2 | EPL-1.0 | Las pruebas del código en Kotlin |
| [JSON-java](https://github.com/stleary/JSON-java) (org.json) 20250517 | Dominio público | El JSON de la configuración en las pruebas en la JVM (en Android, el sistema tiene el suyo) |
| [FLAC](https://xiph.org/flac/) (el programa `flac`) | GPL-2.0-or-later (el programa; libFLAC es BSD-3-Clause) | Las pruebas decodifican los FLAC de py-record con el decodificador de referencia, si está instalado |
| [FFmpeg](https://ffmpeg.org) (`ffprobe`) | LGPL-2.1-or-later | Las pruebas leen con él los WAV de py-record, si está instalado |
| [Python](https://www.python.org) | PSF-2.0 | Las herramientas de publicación y sus pruebas |
| [GnuPG](https://gnupg.org) | GPL-3.0-or-later | Firma el APK, `SHA256SUMS` y la etiqueta |
| [gh](https://cli.github.com) | MIT | Hace las versiones en GitHub |
| [fdroidserver](https://gitlab.com/fdroid/fdroidserver) | AGPL-3.0-or-later | Hace el repositorio de F-Droid propio |
| [Inkscape](https://inkscape.org) | GPL-2.0-or-later | Dibuja el icono de las tiendas a partir de su SVG |

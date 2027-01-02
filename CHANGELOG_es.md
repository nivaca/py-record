# Registro de cambios

Los cambios de py-record, una grabadora de música para Android. El código
está en [GitHub](https://github.com/nivaca/py-record).

## 1.2 — 2027-01-01

- El repositorio de F-Droid está ahora en
  `https://nicolasvaughan.org/fdroid/repo`, en GitHub Pages; la dirección
  anterior, en Codeberg, ya no se actualiza. La clave es la misma, pero hay
  que volver a añadirlo en F-Droid.
- `tools/zenodo.py` reúne el depósito en `build/zenodo/` y ya no en
  `dist/`, donde queda solo la versión; `upload --resume` termina un
  borrador cuya subida se cortó y sube solo los archivos que faltan.
- Los documentos de `docs/` dan la dirección actual del repositorio de F-Droid.

## 1.1 — 2026-12-13

- Parar con una pulsación larga es ahora un ajuste, apagado de fábrica:
  de entrada, un toque en el botón de parar vuelve a parar.

## 1.0 — 2026-12-09

La primera versión.

- Graba música del micrófono del teléfono, o de una entrada USB, de
  auriculares o de línea, sin efectos, sin ganancia automática y sin
  compresión ni limitador: la fuente sin procesar donde el teléfono la
  tiene, y el control automático de ganancia, la supresión de ruido y la
  cancelación de eco apagados.
- WAV (16 bits, 24 bits o 32 bits de coma flotante, RF64 al pasar de
  4 GB) o FLAC sin pérdida (16 o 24 bits), a las frecuencias y con los
  canales que admite la entrada.
- Medidores de nivel con marca del pico y aviso de saturación, y lo que
  Android hace de verdad con el sonido (su propio formato, una frecuencia
  convertida, efectos, dos canales que son en realidad un solo micrófono).
- Cinco preajustes (música HQ, voz HQ, música normal, voz normal, voz LQ),
  ajustados a lo que admite la entrada.
- Los medidores se muestran solo mientras graba, así que antes el
  micrófono queda cerrado; un ajuste los deja escuchar antes, para colocar
  el teléfono.
- Pausa, y grabación con la pantalla apagada, con una notificación.
- Un “● GRABANDO” que late y un tiempo rojo mientras graba, una marca en
  ámbar en la pausa; para parar hay que mantener pulsado el botón.
- Los preajustes en un menú bajo la línea del formato; avisos cortos,
  completos con un toque; la última grabación en el centro de la ventana,
  con Reproducir, Cambiar el nombre y Compartir; unos ajustes más cortos,
  en dos grupos.
- Los archivos en Música/py-record, arreglados después de una caída; una
  lista para reproducirlos, cambiarles el nombre, compartirlos y borrarlos,
  de uno en uno o varios a la vez, con un reproductor al pie.
- En inglés y en español; en vertical y en horizontal, clara y oscura.

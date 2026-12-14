py-record
=========

An Android app that records music from the phone's microphone, or from one
plugged in (USB, headset), as it comes: no effects, no automatic gain, no
compression or limiting. It writes WAV (16-bit, 24-bit or 32-bit float) or
lossless FLAC, at the sample rates the input itself takes.

*Leer en español: [README_es.md](README_es.md).*

Phones are made for calls, and most recording apps take what the phone
gives a call: a gain that rides the level up and down, noise suppression,
sometimes a limiter. For music that is ruinous. py-record asks Android for
the *unprocessed* input, which by Android's own rules has none of that,
turns off whatever the phone may still have put on the recording, and
writes the samples to the file without touching them. Then it asks Android
how it really records, and says so on the screen: if the input runs at
another sample rate and Android converts it, if some effect is still on, if
the phone has no unprocessed input at all.


Screenshots
-----------

<p>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Recording, with the levels and the notes"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="The window, with the last recording"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="The recordings, one of them playing"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="The settings"></a>
</p>


Installing
----------

It needs Android 10 or later. It asks for the microphone; on Android 13 and
later, to show its notification while it records (which can be refused);
and, once, to read audio, only to list the recordings made before the app
was installed again. It does not use the internet. The signed APK of each
version is in the [releases on GitHub](https://github.com/nivaca/py-record/releases).

[![Get it on Obtainium](docs/img/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.nivaca.pyrecord%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fnivaca%2Fpy-record%22%2C%22author%22%3A%22nivaca%22%2C%22name%22%3A%22py-record%22%7D)

With [Obtainium](https://github.com/ImranR98/Obtainium) the phone installs the
newest release and then each new one over the old. The badge adds the app to
Obtainium in one touch, if Obtainium is installed (the link passes through
Obtainium's own redirect page, which has analytics); without it, add the app
in Obtainium by hand, with the address `https://github.com/nivaca/py-record`.

It is also in my own F-Droid repository, with the same signed APKs, so each
one updates the other: in F-Droid (or Droid-ify, Neo Store), add the
repository `https://nivaca.codeberg.page/fdroid/repo`, whose key has the
fingerprint `E930B855E234BD2DE4F083D454DA0195549005D91A89309F9A3E5510D71E2E46`;
the page <https://nivaca.codeberg.page/fdroid/> adds it in one touch.

Every release is also kept on Zenodo, with the source and the same signed
files: [10.5281/zenodo.25029231](https://doi.org/10.5281/zenodo.25029231)
(this DOI always leads to the newest version).


What it does
------------

- Records from the phone's microphone, or from a USB microphone or audio
  interface, a headset microphone, a line input; the input is chosen in
  Settings, or left to Android.
- WAV, with the samples byte for byte as Android gives them: 16-bit,
  24-bit (Android 12 and later) or 32-bit float. Past 4 GB the file
  becomes RF64, so a long recording is never cut.
- FLAC, lossless, at 16 or 24 bits, about half the size of WAV. Its
  encoder is py-record's own, and the tests check that every file decodes
  back to the same samples, also with the reference `flac` program.
- Five presets, all in FLAC: HQ music (the input's highest sample rate,
  24-bit, stereo), HQ voice (48 kHz, 24-bit, mono), normal music (44.1 kHz,
  16-bit, stereo), normal voice (32 kHz, 16-bit, mono) and LQ voice
  (16 kHz, 16-bit, mono). Each is fitted to what the input takes; changing
  a value by hand makes it Custom.
- Only the sample rates and channels the chosen input says it takes are
  offered: a rate it does not run at would make Android convert the sound.
  The first time, it chooses the highest rate of the phone's microphone,
  24 bits and stereo, where the phone has them.
- No digital gain, no normalising, no dither, no limiter, no compression,
  anywhere. To set the level, move the phone, or turn the gain of the
  interface.
- Level meters for each channel, in dBFS, with a mark of the peak, and
  the highest peak in a box beside them; if a sample reaches full scale,
  the box says CLIP in red and stays so until the meters are touched. The
  meters show only while recording, and the microphone stays closed
  before; a setting lets them listen before recording too, to place the
  phone.
- What Android really does, under the meters: the input and the source in
  use, the input's own format, any effect that is on or that was turned
  off, and a warning if Android converts the sample rate, silences the
  input (a call), or if the storage could not keep up.
- A clear mark of the state: a pulsing red "● REC" over a red time while
  recording, an amber "❚❚ PAUSED" while paused. Pause shows only while
  recording.
- A touch starts recording and another stops it. A setting (off at first)
  makes stopping ask a long press, so that a take is not cut by a touch in
  the wrong place; Space and the notification's Stop still stop at once.
- A touch on the format line opens the presets; the notes under it are
  short lines (ⓘ for information, ⚠ in amber for a problem), and a touch
  shows them in full.
- While nothing records, the middle of the window shows the last
  recording, with Play, Rename and Share.
- Pause and resume within the same file.
- It keeps recording with the screen off or the app left, with a
  notification that shows the time and has Pause and Stop. Swiping the app
  away does not stop it: a lost take is worse.
- The files go to `Music/py-record`, named by their date and time
  (`2026-12-09 18-42-05.flac`), with the date, the format and the input
  written inside (WAV LIST/INFO, FLAC Vorbis comments). The header is
  written again every two seconds; if the phone or the app fails, the
  recording is mended and kept the next time the app opens.
- A list of the recordings, with their length, size and format, to play,
  rename, share and delete them; a recording plays in a bar at the bottom
  of the list, and a long touch starts selecting several, to share or
  delete them together.
- With a keyboard, Space records and stops, and P pauses.
- In English and Spanish, as the phone is set (or as chosen in Settings, on
  Android 13 and later). Portrait and landscape, light and dark.


Building
--------

It needs a JDK (17 or newer) and the Android SDK with platform 36; there is
no native code. Write the path of the SDK in `local.properties`
(`sdk.dir=/home/me/Android/Sdk`), or set `ANDROID_HOME`. With the phone
connected and USB debugging on:

    ./gradlew installDebug
    adb shell am start -n io.github.nivaca.pyrecord/.MainActivity

`tools/test.sh` runs all the tests at once: those of the Kotlin code, on the
JVM (the WAV and FLAC files, the meters, the settings, the texts), and those
of the release tools, in Python. With `flac` and `ffprobe` installed, the
tests also check the files with them.


Releases and signing
--------------------

`./gradlew assembleRelease` makes the release APK, shrunk with R8, and copies
it to `dist/py-record-VERSION.apk`, replacing the older ones there. It is
signed only if the file `keystore.properties` exists in the root of the
project, with the keys `storeFile`, `storePassword`, `keyAlias` and
`keyPassword`; the key and that file are not in git. Without them, the
release APK comes out unsigned, as on F-Droid's build server.

The copy in `dist/` is also signed with OpenPGP, as
`dist/py-record-VERSION.apk.asc`, when gpg has the secret key of the project
(the one of all my programs; its public half is
[GPG-KEY-py-record.asc](GPG-KEY-py-record.asc)). The variable
`PY_RECORD_GPG_KEY` names another key; without the key, the build says so
and leaves only the Android signature. To check a release:

    gpg --import GPG-KEY-py-record.asc
    gpg --verify py-record-VERSION.apk.asc py-record-VERSION.apk
    gpg --verify SHA256SUMS.asc SHA256SUMS && sha256sum -c SHA256SUMS
    apksigner verify --print-certs py-record-VERSION.apk

The Android certificate's SHA-256 is
`8353c5958eba9224c4fb9658bc0e5a646336edd3fc2036156f68b726da3f428e`.

A new version is published with one command, after writing what is new
under `## Unreleased` in `CHANGELOG.md` and `## Sin publicar` in
`CHANGELOG_es.md`:

    python3 tools/release.py [--version X.Y] [--dry-run] [--yes]

It runs all the tests first, and stops if one fails. It raises
`versionCode` and `versionName` (1.0 to 1.1, unless `--version` says
otherwise; the first time, it releases the version written in
`app/build.gradle.kts`), gives those two sections the version and today's
date, puts the version in `docs/`, and writes the notes for the stores. It
commits (`vX.Y`), signs the tag, and builds the signed APK from the tag, as
F-Droid needs; if the build fails, it undoes the commit and the tag. It
writes `dist/SHA256SUMS` and its signature `SHA256SUMS.asc`, and checks every
signature, and the tag's, as a user would, with only the public key; if one
fails, nothing is published. Then it pushes `main` and the tag to `origin`
(GitHub), makes the release there with the APK, `SHA256SUMS`, their `.asc`
and the public key, with notes taken from the changelog, puts the APK in my
F-Droid repository, and publishes the source of the tag on Zenodo. It asks
before changing anything, and `--dry-run` only says what it would do. It
needs `gh`, `gpg` with the key of the project, a clean `main` and
`keystore.properties`. If it stops after tagging, running it again
publishes what is missing.


F-Droid
-------

The description, the icon, the screenshots and the notes of each version
for F-Droid are in `fastlane/metadata/android/` (in English and Spanish;
the screenshots in English). The build recipe for
F-Droid's own repository is `fdroid/io.github.nivaca.pyrecord.yml`: it
builds the tag `vVERSION` from the folder `app`, and finds new versions by
their tags. `tools/check_reproducible.py [VERSION]` checks, as F-Droid
would, that the tag builds again into the APK of the release, apart from
the signature.


Documentation
-------------

- How it was made: [docs/DESCRIPTION.md](docs/DESCRIPTION.md) (in Spanish,
  [docs/DESCRIPCIÓN_es.md](docs/DESCRIPCIÓN_es.md)).
- The open-source software it uses, the documents its formats follow, and
  what it took from my other programs:
  [docs/THIRD-PARTY.md](docs/THIRD-PARTY.md).
- The changes of each version: [CHANGELOG.md](CHANGELOG.md).


License
-------

py-record is free software: you can redistribute it and/or modify it under
the terms of the GNU General Public License as published by the Free
Software Foundation, either version 3 of the License, or (at your option)
any later version (`GPL-3.0-or-later`; see [LICENSE](LICENSE)).

The APK also carries the [Kotlin standard library](https://kotlinlang.org)
2.2.10, © JetBrains and contributors, under the Apache License 2.0. The full
texts of both licences are in [`LICENSES/`](LICENSES), and in the app itself
(menu > Licences).

Nicolas Vaughan, nicolasvaughan@proton.me

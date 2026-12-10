Open-source software used by py-record
======================================

*(Español: [TERCEROS_es.md](TERCEROS_es.md))*

py-record is free software, under the GNU General Public License, version 3
or later (GPL-3.0-or-later). This page lists what the APK carries from
others, what was taken from the author's other programs, the documents its
file formats follow, and the tools that build, test and publish it.
Licences are given as SPDX identifiers, as each project declares them.


What the APK carries
--------------------

| Software | Version | Licence | Copyright | What it is for |
|---|---|---|---|---|
| [Kotlin standard library](https://kotlinlang.org) | 2.2.10 | Apache-2.0 | © JetBrains s.r.o. and Kotlin contributors | The language of the app |

The Apache License 2.0 allows its use in a program under the GPL 3. Its full
text, and that of the GPL, are in [`LICENSES/`](../LICENSES) and in the app
(menu > Licences). Everything else the app uses (the microphone, the
MediaStore, the player of the recordings list, the window) is part of
Android. The FLAC encoder is py-record's own; it uses no library.


What it took from other programs
--------------------------------

All of these are programs by the same author, Nicolas Vaughan, under the
GPL 3 or later.

| Program | What was taken |
|---|---|
| [py-metronome for Android](https://github.com/nivaca/py-metronome-android) | The shape of the app: a window without AndroidX, light or dark as the phone, the language chosen for the app alone, the licences shown in the app, a foreground service with its notification and wake lock; the build (Gradle, R8, the copy of the signed APK to `dist/` with its OpenPGP signature), the test runner (`tools/test.sh`), the release tools (`tools/release.py`, `tools/zenodo.py`, `tools/store_notes.py`, `tools/check_reproducible.py`) and the F-Droid recipe. Code copied and adapted. |
| [py-tuner for Android](https://github.com/nivaca/py-tuner-android) | Through py-metronome for Android, where they were first written: the same build and release tools. |


Documents it follows
--------------------

No code was copied or read for these; py-record follows the published
descriptions of the formats.

| Document | What for |
|---|---|
| [RFC 9639](https://www.rfc-editor.org/rfc/rfc9639), *Free Lossless Audio Codec (FLAC)* | The FLAC files: the metadata, the frames, the fixed predictors, the Rice codes, the stereo modes, the CRCs |
| Microsoft's RIFF and WAVE descriptions (*Multimedia Programming Interface and Data Specifications 1.0*, 1991) | The WAV files and their LIST/INFO chunk |
| [EBU Tech 3306](https://tech.ebu.ch/publications/tech3306), *RF64: An extended File Format for Audio* | WAV files of more than 4 GB |


Tools that build and test it
----------------------------

| Software | Licence | What for |
|---|---|---|
| [Gradle](https://gradle.org) and its wrapper (`gradle/wrapper/`, in the source) | Apache-2.0 | Builds the app |
| [Android Gradle Plugin](https://developer.android.com/build) and the Android SDK (build-tools, platform 36, the emulator) | Apache-2.0 (the SDK under the Android Software Development Kit License) | Builds, shrinks (R8), signs and checks the APK; runs it in an emulator |
| [Kotlin compiler](https://kotlinlang.org) | Apache-2.0 | Compiles the app |
| [JUnit](https://junit.org/junit4/) 4.13.2 | EPL-1.0 | The tests of the Kotlin code |
| [JSON-java](https://github.com/stleary/JSON-java) (org.json) 20250517 | Public Domain | The JSON of the settings in the tests on the JVM (on Android, the system has its own) |
| [FLAC](https://xiph.org/flac/) (the `flac` command) | GPL-2.0-or-later (the command; libFLAC is BSD-3-Clause) | The tests decode py-record's FLAC files with the reference decoder, when it is installed |
| [FFmpeg](https://ffmpeg.org) (`ffprobe`) | LGPL-2.1-or-later | The tests read py-record's WAV files with it, when it is installed |
| [Python](https://www.python.org) | PSF-2.0 | The tools of the release and their tests |
| [GnuPG](https://gnupg.org) | GPL-3.0-or-later | Signs the APK, `SHA256SUMS` and the tag |
| [gh](https://cli.github.com) | MIT | Makes the releases on GitHub |
| [fdroidserver](https://gitlab.com/fdroid/fdroidserver) | AGPL-3.0-or-later | Makes the own F-Droid repository |
| [Inkscape](https://inkscape.org) | GPL-2.0-or-later | Draws the icon of the stores from its SVG |

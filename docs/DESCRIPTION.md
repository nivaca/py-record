How py-record was made
======================

py-record is an Android app that records music from the phone's
microphone, or from a microphone or audio interface plugged into it, with
no effects, no automatic gain and no compression or limiting. Nicolas
Vaughan made it in December 2026. It has no desktop version behind it, as
my other Android apps have, but it was built in the same way as they are,
and it took its build and its release tools from py-metronome for Android;
the current one is 1.1. Here I explain how it was made, in nine stages.

py-record is free software, under the GNU General Public License, version
3 or later. It carries only the Kotlin standard library (Apache License
2.0); everything else it uses is part of Android, and its FLAC encoder is
its own. `docs/THIRD-PARTY.md` lists this, with the documents its file
formats follow and the tools that build and test the app.

Nicolas Vaughan is Associate Professor of Literature at the School of Arts
and Humanities of the Universidad de los Andes, Bogotá, Colombia.


1. What "no effects" means on a phone
-------------------------------------

The wish was plain: to record music with the phone, at the best quality
the phone can give, and with nothing between the microphone and the file.
No effects, and above all no compression and no limiting. The difficulty
is that a phone is made for calls. When an app opens the microphone in the
ordinary way, Android may put on it an automatic gain control, which rides
the level up in the quiet passages and down in the loud ones, a noise
suppressor and an echo canceller; and some phones add more of their own.
For speech this is a help. For music it flattens the dynamics and eats the
soft notes.

Android has an answer, though it is not the default. The audio source
`UNPROCESSED` is defined as the microphone's signal with no processing at
all, and a phone that offers it must say so
(`PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`). Where it is missing, the
source `VOICE_RECOGNITION` comes next: Android's rules require it to have no
automatic gain and no noise reduction, since a recogniser needs the voice
as it is. So py-record uses the first where the phone has it, and the
second where it does not. On both, it also creates the three effects that
Android lets an app reach (`AutomaticGainControl`, `NoiseSuppressor`,
`AcousticEchoCanceler`) on its own recording session and turns them off:
if the phone had put one there, it is now off, and the app knows it was
on.

The rest of the rule was on my side. There is no digital gain anywhere in
the app, no normalising, no dither, no limiter. To set the level one moves
the phone, or turns the gain of the interface. I chose Kotlin without
AndroidX and without native code, as in my other Android apps: the APK is
small and the whole path of the samples is in a few files I can read.


2. The WAV files
----------------

A WAV file is the samples behind a short header, and that suits the rule
well: the bytes that `AudioRecord` gives are written to the file as they
come, little-endian as Android gives them and as WAV stores them, with no
conversion at all. The formats are those Android can record: 16-bit and
24-bit integers (the second only from Android 12) and 32-bit float. The
header has the format, the sizes, and a LIST/INFO chunk with the title,
the date, the program and a comment with the format and the input.

Two things needed some care. A recording can be cut by a crash, a full
storage or a phone that dies, and a WAV whose sizes say zero is useless to
most programs. So the header is written again every two seconds with the
sizes so far. And a WAV cannot pass 4 GB, since its sizes have 32 bits; at
96 kHz, 24-bit stereo, that is a little more than two hours. The header
therefore reserves, from the start, a `JUNK` chunk of 28 bytes; if the
recording passes the limit, the file becomes RF64 (EBU Tech 3306): the
`RIFF` becomes `RF64`, the 32-bit sizes become −1, and the `JUNK` becomes a
`ds64` chunk with the real sizes in 64 bits. Nothing has to move.


3. A FLAC encoder of its own
----------------------------

FLAC was wanted beside WAV: it is lossless, every sample comes back
exactly, and it takes about half the space. Android has a FLAC encoder,
but what it does with 24-bit input is not the same on every phone, and I
did not want the quality of a recording to depend on the phone's
firmware. So py-record has its own encoder, written from the description
of the format in RFC 9639, without looking at any other encoder's code.

It is a simple encoder, near what `flac -2` does. For each block of 4096
frames and each channel, it tries the fixed predictors of order 0 to 4,
keeps the one whose residual is smallest, and writes the residual with
Rice codes, in partitions that each have their own parameter (with 5-bit
parameters when 24-bit audio needs them). If that saves nothing, the
samples go as they are. It finds the low bits that are always zero, as in
a 24-bit recording of an input that gives 16 bits, and does not store
them. In stereo it measures the four ways of storing two channels (left
and right, left and side, side and right, mid and side) and keeps the
smallest. STREAMINFO is written again every two seconds, like the WAV
header, and at the end with the MD5 of all the samples.

To trust it, I wrote for the tests a small decoder of my own, which shares
no code with the encoder, and the tests also give every file to the
reference `flac` program, which must test it and decode it to the same
samples. The cases are noise at full scale (where a residual computed
wrongly would overflow), a sine, silence, wasted bits, correlated stereo,
short last blocks and sample rates without a code of their own. A first
run of the tests failed in all of them at once, because the small class
that appends to the file counted each write twice and left gaps: the
tests found it before the phone did.

After a crash a FLAC file ends in a half-written frame. To mend it, the
app looks in the last megabyte for the places where a frame may start (the
sync code, and a header whose CRC-8 is right), and then for the last frame
that ends exactly where the file ends, or where another frame begins, with
its CRC-16 right; the rest is cut, and STREAMINFO gets the true number of
samples. My first version cut a frame as soon as a false sync code inside
it failed its CRC, which could cut a good last frame; the second one only
cuts at a frame boundary that is proved.


4. Asking Android what it really does
-------------------------------------

Turning things off is only half of it. Android can still convert the
sound: if the app asks for 96 kHz and the microphone runs at 48 kHz, the
system resamples; if it asks for stereo from one microphone, the system
copies the channel. None of this shows in the samples. But since Android
10 a recording can be asked how it is really made
(`getActiveRecordingConfiguration`): the format of the device itself, which
effects are on (from Android 11), and whether the system has silenced the
input, as it does when a call takes the microphone. py-record asks this
every second and writes under the meters what it finds: the input and the
source in use, a warning if the rate is converted, a note if the input
gives 16 bits and the file has 24 (nothing is lost, but it is good to
know), the effects that were on and were turned off, those that would not
turn off.

The first trial on a real phone, a Moto g55, added one more note. Android
reported a stereo input, and the meters always showed the same level on
both channels. A few seconds of recording, compared sample by sample, gave
the answer: the two channels were one microphone, copied, identical to the
last bit except in the first twenty milliseconds, where they differed by
one step while the input settled. Android has no way to say this, so
py-record now compares the channels itself, after the first quarter
second, and if they are the same for three seconds of sound, it says that
the input is mono and that recording in mono loses nothing.

For the same reason the settings offer, for each input, only the sample
rates and channel counts it says it takes (`AudioDeviceInfo`), and the
first start chooses the highest rate of the phone's microphone, 24 bits
and stereo where the phone has them. The inputs offered are the phone's
microphones, USB devices, wired headsets, line inputs and Bluetooth (with
a note that it gives call quality); an input is remembered by its type,
name and address, so that a USB interface is found again when it is
plugged back.


5. The window
-------------

The window has the time recorded in large figures, the size of the file
and the time left on the storage; the meters; the format, the input and
the notes; and three buttons, Pause, Record (a large red circle that
becomes a square) and Recordings. The meters are a bar per channel in dBFS
from −60 to 0, green, amber from −12 and red from −3, which rises at once
and falls slowly, with a mark of the peak that stays a moment, and a box
with the highest peak; when a sample reaches full scale the box says CLIP
in red and stays so until the meters are touched, since a clip that blinks
for a tenth of a second is not seen. At first the meters also ran before
recording, with the window open, so that the phone could be placed. On the
phone this meant that Android showed the microphone in use as soon as the
app was opened, and the meters moved while nothing was being kept; so now,
by default, they show only while recording, and before that the
microphone is not opened at all. A setting brings back the meters before
recording, for placing the phone.

The emulator's microphone gave a signal of about −72 dBFS, below the bars.
That showed that the box should say the true peak even under the floor of
the bars, and it does now. In landscape the meters had no room under the
texts, so the window has a second layout with two columns.

On the phone, the stop button turned out too much like the record button:
both were a red disk, one with a white dot and one with a white square,
and at a glance they were the same. While recording, the button is now a
dark blue disk with a white square.

Choosing the sample rate, the depth and the channels one by one is a lot
to ask before each recording, so the settings begin with five presets, all
in FLAC: HQ music (the input's highest rate, 24-bit, stereo), HQ voice
(48 kHz, 24-bit, mono), normal music (44.1 kHz, 16-bit, stereo, the
quality of a CD), normal voice (32 kHz, 16-bit, mono) and LQ voice
(16 kHz, 16-bit, mono). A preset is fitted to the input like any other
choice, so on a microphone that stops at 48 kHz HQ music records at 48 kHz;
changing one of its values by hand turns it into Custom. The main window
shows the preset's name before the format. For the voice presets the
settings now know three lower rates, 16, 22.05 and 32 kHz, offered only
where the input takes them.

When all this worked, I went over the window once more as someone who
records would use it, and changed ten things, one at a time. With the
meters hidden before recording, the middle of the window was empty; it
now holds a card with the last recording, and Play, Rename and Share,
which also is what one wants right after a take. Recording had to be seen
from across the room, so a red "● REC" pulses over the time, which turns
red too, and a pause shows "❚❚ PAUSED" in amber; the Pause button is gone
while nothing records. A single touch on the stop button ended a take,
and a touch by mistake in the middle of a performance is easy, so stopping
now asks to hold the button, with a vibration; Space and the
notification still stop at once. The format line opens a menu of the
presets, with the full settings at the end. The notes were whole
sentences in a grey block; each is now a short line, ⓘ for information
and ⚠ in amber for a problem, and a touch shows them in full. In the list
a recording plays in a bar at the bottom instead of a dialog that covered
everything, and the settings fall under two headings, Recording and App,
with each help text behind an ⓘ, so that the dialog almost fits on one
screen.

Three small faults came up on the way. The first press of Space after the
screen was touched did nothing: in touch mode Android gives the window
only the release of that key, not the press, so the app now acts on the
release when it did not see the press. And a selected row in the list had
the theme's accent behind it, on which the text could not be read; it
has now a pale blue in the light theme and a dark one in the dark. The
third: after a recording was deleted from outside the app, "Saved: …"
still named it under the buttons; the line is now cleared when the window
reads the folder again and that file is gone.


6. Recording with the screen off
--------------------------------

The recording belongs to a single engine for the whole app, and a
foreground service of type microphone keeps it alive while it records,
with a partial wake lock and a notification with the time, Pause and
Stop. Swiping the app away from the recent ones does not stop it, unlike
py-metronome: losing a take is worse than an app that goes on.

The samples are read in a thread of audio priority, in blocks of 20 ms,
and written in another thread, so that a slow card never makes the reading
late. Between them there is a pool of buffers that can grow to some twenty
seconds; if even that is not enough, the frames lost are counted and the
window says so. Pause keeps reading, so that the meters go on, but writes
nothing, and the file goes on from the same place.


7. Where the files go
---------------------

The recordings go to `Music/py-record`, through Android's MediaStore, so
that file managers, other apps and a computer over USB see them, and no
permission to write is needed. Each file is named by its date and time,
and is "pending" while it is written, hidden from the others. At the end
it is published; if nothing was recorded, it is deleted.

If the app or the phone fails, the file stays pending. The next time the
app opens, it looks for its pending files, mends each one (the WAV sizes
of what is really there, in whole frames; the FLAC cut after its last
whole frame) and publishes it, and the window says which ones were
recovered. I tried this in the emulator by killing the app in the middle
of a FLAC recording: the file came back with 68 whole blocks, and `flac`
tested it as sound.

The list of recordings reads the length and format of each file from its
own header, rather than wait for the system's media scanner. A touch plays
it. A long touch starts a selection, as in other Android lists: then each
touch adds or removes a recording, and the bar at the top shares or
deletes all of them at once (with a single confirmation from Android for
those the app no longer owns), selects them all, or renames the one
chosen. The chooser of the sharing first showed a number instead of the
first file's name; the files now go with it as clip data, so that it can
read their names. Files made
before the app was installed again are no longer the app's own: listing
them needs the permission to read audio, asked once, and changing them
needs Android's own confirmation, which the app asks for.


8. Building and releasing
-------------------------

The build and the release are those of py-metronome for Android, copied
and adapted: Gradle, R8, the release APK copied to `dist/` with its
OpenPGP signature, `tools/test.sh` running the Kotlin and Python tests at
once, `tools/release.py` (the tests, the version, a signed tag, the APK
built from the tag, `SHA256SUMS` and the check of every signature with
only the public key, the release on GitHub, my F-Droid repository and
Zenodo), the store notes from the changelog, and the F-Droid recipe. The
signing key of the APK is new, made for this app.

The first release, 1.0, came out on 9 December 2026: a new repository on
GitHub, the APK and its signatures there, py-record added as the seventh
app of my F-Droid repository, and the source of the tag on Zenodo, whose
concept DOI, 10.5281/zenodo.25029231, leads always to the newest version.


9. After the first release
--------------------------

After 1.0 I made the long press to stop a choice rather than a rule. It
is now a setting, "Hold the button to stop", in the App group of the
settings, and it is off at first; with it off, a touch stops, as in the
first builds. With it on, the button behaves as in 1.0: a touch only
shows the hint, and a long press stops.


Testing
-------

There are 40 tests in Kotlin, run on the JVM, and 21 in Python. Those of
the WAV files check the header of each format, the samples written byte
for byte, the pad byte after odd data, the INFO chunk, the passage to RF64
(with a lowered limit, to avoid writing 4 GB), and the mending of a file
cut in the middle of a frame; when `ffprobe` is installed, it reads each
file. Those of FLAC check, with the tests' own decoder and with the
reference `flac`, that every file decodes to the same samples, with the
right total and MD5, in the cases told in stage 3; that the compression is
real; that the tags are written; that STREAMINFO gives the frames written
so far; and that a file cut at four places is mended to its last whole
frame. Others check the meters (the peak of each channel, two channels told
apart by one step, the clip exactly
at full scale and not before, 24-bit signs, decibels), the settings and
their JSON, the presets, the setting to stop with a long press, the names and tags, that every text has its Spanish with the
same parts to fill in, and that the licences of the app and of the
documents agree. The tests in Python check the release tools
(`tools/zenodo.py`).

The app was also run in Android's emulator (Android 16, a phone of
1080 × 2400): the window in portrait and landscape, light and dark, in
English and Spanish; the meters listening before recording; the settings,
with only 48 kHz offered for the emulator's microphone; a WAV recording
with a pause, read by `ffprobe` as 24-bit stereo with its tags and the low
byte of every sample at zero, from a 16-bit input; FLAC recordings tested
by `flac` with their MD5; Pause, Resume and Stop from the notification;
the app killed while recording and the file recovered; the list, with
the player bar, renaming and deleting; and each of the ten changes to the
window (a tap that does not stop, a hold that does, the preset menu, the
notes in full, the card after a take, renaming from it). The emulator has no unprocessed source and
no real microphone, so the app was then tried on a phone, a Moto g55 with
Android 16. Android's own report of the recording showed no effect at all
and no conversion of the sample rate; the microphone gives 16 bits, and
its two channels are one (stage 4). A USB interface is still to be tried.

Without the texts of `LICENSES/`, the documentation and Gradle's wrapper,
py-record has 70 files of its own (code, layouts, texts, build files, the
store texts, tests and tools) with about 7,950 lines: 3,800 of Kotlin in
the app, 860 in its tests and 2,090 in the tools.

# Changelog

All notable changes to py-record, a recorder of music for Android. The
source is on [GitHub](https://github.com/nivaca/py-record).

## 1.2 — 2027-01-01

- The F-Droid repository is now at `https://nicolasvaughan.org/fdroid/repo`,
  on GitHub Pages; the old address on Codeberg is no longer updated. Its key
  is the same, but it has to be added again in F-Droid.
- `tools/zenodo.py` collects the deposit in `build/zenodo/`, no longer in
  `dist/`, which keeps only the release; `upload --resume` finishes a
  draft whose upload was cut, and sends only the files that are missing.
- The documents in `docs/` give the present address of the F-Droid repository.

## 1.1 — 2026-12-13

- Stopping with a long press is now a setting, off at first: by default a
  touch on the stop button stops again.

## 1.0 — 2026-12-09

The first version.

- Records music from the phone's microphone, or from a USB, headset or
  line input, with no effects, no automatic gain and no compression or
  limiting: the unprocessed source where the phone has it, and the
  automatic gain, noise suppressor and echo canceller turned off.
- WAV (16-bit, 24-bit or 32-bit float, RF64 past 4 GB) or lossless FLAC
  (16 or 24 bits), at the sample rates and channels the input takes.
- Level meters with peak hold and a clip warning, and what Android really
  does with the sound (its own format, a sample rate converted, effects,
  two channels that are really one microphone).
- Five presets (HQ music, HQ voice, normal music, normal voice, LQ voice),
  fitted to what the input takes.
- The meters show only while recording, so the microphone stays closed
  before; a setting lets them listen before, to place the phone.
- Pause, and recording with the screen off, with a notification.
- A pulsing "● REC" and a red time while recording, an amber mark while
  paused; stopping asks to hold the button.
- The presets in a menu under the format line; short notes, in full on a
  touch; the last recording in the middle of the window, with Play,
  Rename and Share; a shorter settings dialog, in two groups.
- The files in Music/py-record, mended after a crash; a list to play,
  rename, share and delete them, one or several at a time, with a player
  at the bottom.
- In English and Spanish; portrait and landscape, light and dark.

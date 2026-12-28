<img src="docs/logo.png" width="96" align="right" alt="Skipjack Tuner logo">

# Skipjack Tuner

A chromatic tuner for Android, for stringed instruments: guitar (standard, drop
and open tunings, 7-string), bass (4 and 5 strings), ukulele, mandolin, violin,
viola, cello and double bass. It's the tuner from
[NeckScape-Navigator](../NeckScape-Navigator) on its own, so it opens straight to
the needle.

## What it does

- **Finds the string by itself**, or tap a string to tune just that one and hear
  its note. A needle shows the cents, and each string is ticked once it holds in
  tune. A note far from every string (a fretted one) is named as itself.
- **Keeps up with the peg.** The tuner measures how fast the pitch is moving as well as
  where it is, from how each partial's phase bends within a frame, so while a string is
  turned the needle shows where it is now, not where it was a tenth of a second ago. With
  a peg turned 40 cents in half a second, the needle is typically 8 cents behind instead
  of 20, and there almost as soon as the turning stops instead of a quarter of a second
  later. A string at rest reads as steadily as before (`theory/PitchSpeed.kt`,
  `theory/TurningString.kt`).
- **Reads low and stiff strings true.** Pitch detection matches the harmonic
  series in a Hann-windowed FFT (a longer frame for the low instruments), places
  each partial by its phase change between two frames, and fits a stiff string's
  f0 and inharmonicity to up to 40 partials. A weak or missing fundamental (a
  phone microphone on a low E or a bass string) still reads true, a bright low
  string doesn't read sharp, and a mandolin fretted at the 12th reads as the note
  you hear.
- **Keeps to the string just plucked** while another rings on. Two strings a fourth
  or a fifth apart share a harmonic series, so a guitar's open B and E sounding
  together can read as its low E. The tuner keeps what was sounding before each new
  note and leaves it out, unless that string is plucked again
  (`theory/RingingStrings.kt`). A string plucked an octave or a twelfth over one still
  ringing shares all its harmonics with it: it's told apart as only those get louder,
  where the ringing string's others fade. A new note is shown once two readings agree, so a
  pluck's first moments no longer flash a wrong one.
- **Holds a dying note's octave.** A string's odd harmonics often go first, and what's
  left looks like the note an octave up. A note read steadily is kept until a pluck, a
  louder sound or a stopped string says another was played (`theory/HeldNote.kt`).
- **Ignores the room.** The gate follows the room's noise floor a third of an
  octave at a time, and the tuner measures the room's steady tones (mains hum, a
  fan, a light's buzz) between notes and leaves them out unless a string is
  louder at the same pitch (*Ignore the room's steady tones*, on by default). A
  sound no louder than the room can carry the note shown but not start or change
  one. Weak low notes are still read once a pluck's attack has passed.
- **A second opinion** comes from [SwiftF0](https://github.com/lars76/swift-f0),
  a small pitch network ported to plain Kotlin (`theory/SwiftF0.kt`). It's too
  coarse to tune by, but where it's sure of a different note the reading is held
  back, which removes up to a third of the wrong readings.
- **A true phase strobe**, under the needle: the sound's phase against
  a reference at the target note, as a mechanical strobe's lamp against its disc, so it
  stands still when in tune and drifts right when sharp, left when flat. Every note
  drifts as fast as an A4 would for the same cents. The note band follows the first
  partial when it's heard clearly, and otherwise fits the first eight partials, placed
  where the string's measured stiffness puts them, so a faint low fundamental still
  reads true. Thinner bands show the 2nd and 4th partials against exact octaves, as a
  strobe's rings do: a stiff string's upper partials run sharp, so they drift while
  the note stands still. A band fades and its stripes blur as it's heard less clearly,
  so a crisp, dark band can be trusted (`theory/Strobe.kt`).
- **Sweeter tuning offsets**: each string's target can move by tenths of a cent (±20),
  kept per instrument type from the top string down, so a 7-string guitar shares a
  6-string's offsets. They start at zero, with no built-in presets, as the published
  figures disagree. You can save your own under a name, for each instrument type, and
  switch between them. The needle and the strobe both use them.
- **Microphone response correction**: load a calibration file (frequency and dB
  pairs, as REW, miniDSP's UMIK, Dayton's iMM-6 and most measurement software write
  them) under *Microphone*, and the tuner lifts what the microphone hears weakly,
  such as a phone's low end, by up to 20 dB. It changes how partials at different
  pitches compare, not where they are, so the pitch read stays the same
  (`theory/MicResponse.kt`).
- **Concert pitch** from A = 415 to 466 Hz in tenths of a hertz (415, 432, 440, 442
  and 443 a tap away), or from another instrument: *Listen*, play any note on it, and
  the tuner works out its A (`theory/PitchMatch.kt`).
- A **sensitivity** slider for how far a sound must stand over the room's noise to
  count as a note (30 dB usually), beside how loud the loudest sound is right now.
- **Motion sensor test**, at the foot of the screen: the string felt instead of heard, by
  the phone's accelerometer with the phone pressed against the instrument, beside what the
  microphone hears. It's an experiment. The sensor gives some 400 readings a second, so it
  can tell only strings under about 190 Hz: a bass, a double bass, most of a cello, a
  guitar's lowest three. Partials over that show folded down, and are used where they
  land. On recorded notes put through a model of the sensor it reads a bass guitar's
  strings within 5 cents 19 times in 20, and a double bass's two times in three; how well
  a phone feels a real one is what the test is for. The readings can be saved as a text
  file, with no sound in it (`theory/MotionPitch.kt`).
- The instrument and its tuning are picked from two menus at the top.
- The screen stays on while the tuner is open, and it shows over the lock
  screen. The instrument and settings are kept between launches.

Accuracy comes first: the tuner is scored on about 3,000 recorded plucked notes
(see *Tuner corpus*), and every change to the detector is measured there.

## Build

```sh
export JAVA_HOME=~/.jdks/jdk-21.0.13+9     # or Android Studio's bundled JDK
./gradlew testDebugUnitTest assembleDebug assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the key named in the untracked
`keystore.properties` (unsigned without it). The debug build installs beside it
as `com.crsnow.skipjack.debug`.

AGP 9.4 (built-in Kotlin) · Kotlin 2.4 · Compose BOM 2026.09 · compileSdk 37 ·
minSdk 26.

### Tuner corpus

`CorpusTest` scores the tuner on real plucked notes from public recordings,
each note's pitch measured offline. The recordings aren't in the repo (a few GB,
each set under its own licence: IDMT's are non-commercial), so it's opt-in:

```sh
CORPUS=~/projects/android/neckscape-corpus     # anywhere outside the repo
python3 -m venv $CORPUS/.venv && $CORPUS/.venv/bin/pip install numpy scipy
# Downloads into $CORPUS/raw: iowa/ from theremin.music.uiowa.edu/MIS.html
# (guitar, and double bass, cello, viola and violin pizzicato, mono files) and
# idmt/ from Zenodo (IDMT-SMT-BASS.zip, record 7188892; IDMT-SMT-GUITAR_V2.zip,
# record 7544110). Room noise from a phone's microphone, as float32 little-endian
# mono at 44.1 kHz, goes in $CORPUS/noise-8pro.f32.
$CORPUS/.venv/bin/python -I tools/tuner_corpus.py $CORPUS     # → $CORPUS/prepared (needs ffmpeg)
./gradlew :app:testDebugUnitTest --tests '*CorpusTest*' --rerun -Pskipjack.corpus=$CORPUS
```

`tools/tuner_corpus.py` splits the recordings into single notes and measures
each one two independent ways (the phase slope of each partial, and a long
zero-padded FFT), dropping notes where they disagree by more than 3 cents. The
test runs every note through a fresh `PitchTracker` as recorded, then as a phone
hears it (bass rolled off below 100 Hz, over the phone's own room noise, at −35
and −50 dBFS), and reports per instrument the readings within 3 and 10 cents,
wrong notes, blanks, wrong readings in the first moments of a pluck, and the
time to settle. Results go in `$CORPUS/results/`. Notes are split 70/30 into
`dev` and `check`: tune on `dev`, and check that `check` agrees. Other
`-Pskipjack.corpus.*` properties score another room's noise (`.noise=<file>`),
sensitivity (`.sensitivity=<dB>`), a lead-in of room before each note
(`.lead=<s>`), ignoring room tones (`.roomtones=ignore`), and the SwiftF0 check
(`.swiftf0=off`, `.vetoearly=<confidence>`, `.veto=<confidence>`). `.every=<n>`
takes every nth note only, and `.notes=<text,…>` those with any of these in their
name, for a quick look: the whole corpus takes minutes.
`-Pskipjack.corpus.strobe=<cents>` scores the strobe instead (`CorpusTest.strobe`,
written to `results/strobe.txt`): each note's target that many cents from its
measured pitch, and over half-second windows where the note band is drawn clearly,
how far the pitch its drift says is from the pitch measured there, beside the 1st
partial's own band and the needle. `.strobetrust=<trust>[:<dB>],…` adds note bands
with other settings of `Strobe.stiffnessTrust` and `Strobe.firstAloneDb`.
`-Pskipjack.corpus.repluck=<s>` scores what's played while a note still rings
(`CorpusTest.replucks`, written to `results/repluck.txt`), that long after its pluck:
the next string, the first one again over it, an octave up or down on the same string,
an octave or a twelfth over it, an octave under it, the same string again, a retuned string, a peg being turned and more (`.kinds=<name,…>` picks
among them), with a list of the notes that read wrong.

### Testing on a phone

`tools/phone_run.py` plays corpus notes over the computer's speakers to the
debug build on a phone connected over adb, then scores both what the app showed
and what its microphone heard:

```sh
$CORPUS/.venv/bin/python -I tools/phone_run.py make $CORPUS run1 --per-group 30   # → $CORPUS/runs/run1/play.wav
# open the debug build (com.crsnow.skipjack.debug), the phone by the speakers
$CORPUS/.venv/bin/python -I tools/phone_run.py play $CORPUS run1 --system-volume 1.0
./gradlew :app:testDebugUnitTest --tests '*CorpusTest*' --rerun -Pskipjack.corpus=$CORPUS/runs/run1
```

The debug build logs every analysis to logcat (tag `SkipjackTuner`) and, while
a file `files/record-mic` exists, saves what the microphone hears
(`AndroidTunerLog`). It also has *Record the microphone* under *Microphone*,
which saves a WAV of a room's noise for the corpus's phone conditions.

## Layout

- `theory/` — plain Kotlin, unit-tested on the JVM: `Pitch.kt` (the detector,
  tracker and readings), `RingingStrings.kt` (which note to read when two strings
  sound), `HeldNote.kt` (keeping a fading note's octave), `PitchSpeed.kt` and
  `TurningString.kt` (how fast a pitch is moving, and where that puts it now),
  `SwiftF0.kt` (the second opinion), `PitchMatch.kt` (another instrument's concert
  pitch), `Instruments.kt` (what it tunes), `MicResponse.kt` (a microphone calibration
  file), `MotionPitch.kt` (a pitch from the motion sensor), `Tuning.kt`, `Note.kt`,
  `PluckSynth.kt` (the reference tones).
- `ui/` — three layers kept apart:
  - `TunerEngine.kt` orchestrates: the microphone feeding the tracker and the
    strobe on its own thread, publishing what they read as state.
  - `TunerSettings.kt` holds the settings: `TunerSettingsRepository` (the one
    place that knows how they're stored) and `TunerViewModel` (what the screen
    is set to, saved as it changes).
  - `Tuner.kt` draws the screen from those two and nothing else.
  - The motion sensor test is kept apart the same way: `MotionEngine.kt` sets the sensor's
    pitches beside the microphone's, and `MotionTest.kt` draws them.
- `MainActivity.kt` wires the platform in: `AndroidAudioInput.kt` (the
  unprocessed bottom microphone where a phone has one), `AndroidAudioOutput.kt`,
  `AndroidMotionInput.kt` (the accelerometer), `AndroidTunerLog.kt` (debug builds
  only), and the preferences behind the repository.
- `tools/` — `tuner_corpus.py`, `phone_run.py`, `swiftf0_export.py` (writes the
  SwiftF0 weights and a test fixture from the published model), `icon.py`.

## Logo

A skipjack tuna's head, mouth open, on teal. `tools/icon.py` holds the shapes and
writes the adaptive icon's three vector drawables (background, foreground, and
the one-colour layer for themed icons) and SVG; `docs/logo.png` is the part a
launcher shows, at 512 px. Edit the shapes there and re-run it, not the XML:

```sh
python3 tools/icon.py /tmp/skipjack-icon app/src/main/res
```

## Relation to NeckScape-Navigator

Skipjack started from NeckScape-Navigator 1.11.0 (commit 09788af), whose history
holds how the tuner got here. NeckScape keeps its own tuner, so the two copies of
`theory/Pitch.kt`, `theory/RingingStrings.kt`, `theory/HeldNote.kt`,
`theory/PitchSpeed.kt`, `theory/TurningString.kt` and `theory/SwiftF0.kt` are
separate: a detector change made in one should be carried to the other and scored
on the corpus in both.

## Licences

MIT for this code (`LICENSE`). SwiftF0's weights are MIT too; see
`THIRD_PARTY_NOTICES.md`.

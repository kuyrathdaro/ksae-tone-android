# Instructions for coding agents

Android app for Ksae Tone, written in Kotlin with Jetpack Compose. One `:app` module with three
tabs: choose a song, play it and follow its chords; tune a guitar; or open a tool, such as the
chord library, which also checks how you play a chord.

- `audio/` decodes a song to mono samples at the rate the model needs, records the microphone, and
  synthesizes Acoustic/Electric Karplus–Strong guitar tones and scale playback (`TunerSounds.kt`), optional recorded
  guitar samples from `app/src/main/assets/guitar_sounds/` (`GuitarSampleBank.kt`), and metronome
  clicks (`Metronome.kt`).
- `chords/` turns those samples into timed chords (`OnnxChordDetector.kt` supports both legacy
  25-class models and structured `root_logits`/`quality_logits`/`bass_logits` Basic/Rich models;
  `RemoteChordAnalyzer.kt` adds `Auto` / `Offline` / `Online` routing to `ksae-tone-ai`'s FastAPI
  `GET /health` and `POST /analyze` with Key, BPM, intro detection, and waveform preview;
  `OtaModelManager.kt` downloads OTA offline models from `GET /latest.json` with SHA-256 checks;
  `SongRequestClient.kt` connects to `GET /api/quota`, `GET /api/wishes/public`, and `POST /api/wishes`).
  It also has the finger shapes of the chord library, transpose/capo helpers (`ChordTranspose.kt`),
  A–B section loop state (`SongLoop.kt`), cached recent songs (`RecentSong.kt`),
  chord-progression drills (`ChordTrainer.kt`), ear-training quizzes (`EarTrainer.kt`), and
  `NoteDetector`, which finds the notes of a strum by comparing spectra, without a model.
- `SongViewModel` connects the two to playback (with speed, capo, A–B loop, skip MV intro, and
  cached recent songs), and `SongScreen` draws the result with waveform preview, Key/BPM caption,
  live fretboard diagram, and next-chord preview.
- `ToolsScreen` is the menu of tools: `ChordLibraryScreen` (sliders of `ChordPicker.kt` above the
  finger diagram of `ChordLayout.kt`), `ChordTrainerScreen` (hands-free progression drills),
  `ScaleExplorerScreen` (interactive horizontal fretboard using `Scale.kt`), `EarTrainerScreen`
  (chord and interval ear training), `MetronomeScreen` (sample-accurate click track with tap tempo,
  time signatures, and strumming pattern presets), and `SongRequestsScreen` (daily quota and public
  request queue).
- `tuner/` finds the pitch of a plucked string and draws the headstock and pitch display.
  The headstocks and pegs are pictures in `res/drawable-nodpi/`, made by `art/headstocks.py`.
  `TunerScreen` connects them.
- `MicrophoneAccess.kt` asks for the microphone, for the tuner and the chord check. The sound is
  never stored or sent anywhere.
- `GuitarSettings` keeps what the user has set, and `AppLanguage.kt` handles System / English /
  Khmer (`values-km/`) language switching. The settings page opens from the gear on every tab.
- `art/logo.py` draws the app's logo and makes the launcher icon. Change the logo there, not in the
  files it makes. The guitars do not have the logo on them.

The chord-detection model is trained in
[ksae-tone-ai](https://github.com/kuyrathdaro/ksae-tone-ai). Its README describes the
model's input and output. To use a release, put its `model.onnx` and `config.json` in
`app/src/main/assets/chord_model/`. Without them the app shows made-up sample chords, and the
screen says so. Keep that notice whenever chords do not come from the song.

## Set up and check

You need the Android SDK with platform 37, found through `ANDROID_HOME` or `sdk.dir` in
`local.properties`. Gradle runs on Java 25, which it downloads if it is missing. Optional API URLs
for `debug` and `release` builds can be set in `local.properties` via `ksae.api.debug` (defaults to
`http://10.0.2.2:8000`) and `ksae.api.release` (defaults to empty / HTTPS only).

```sh
sh ./gradlew :app:assembleDebug              # build debug (com.ksaetone.app.debug)
sh ./gradlew :app:testDebugUnitTest          # tests in app/src/test, no device needed
sh ./gradlew :app:lintDebug                  # Android lint
sh ./gradlew :app:assembleRelease            # optimized release build (com.ksaetone.app)
sh ./gradlew :app:connectedDebugAndroidTest  # tests in app/src/androidTest, on a device or emulator
```

- `gradlew` is not marked executable in git, so start it with `sh`. On Windows, use `gradlew.bat`.
- Run the build, unit tests and lint before you open a pull request. There is no CI to catch a
  miss. If you could not run one of them, say so in the pull request.

## Working rules

- Changes reach `main` only through a pull request.
- Merge only when the repository owner has said so in their own typed words.
- Do not deploy anything yet.
- Never put tokens or secrets, such as signing keys and their passwords, in the repository.
  `.gitignore` does not cover keystore files.
- Do not delete anything automatically, and do not write code that does.

## Conventions

- Dependency and plugin versions go in `gradle/libs.versions.toml`, not in the build files.
- Repositories are declared only in `settings.gradle.kts`. Declaring one in a module fails the build.
- The app supports Android 8.0 (API 26) and up, so guard newer APIs with a version check.
- The app is always dark, with the amber of the logo as its only accent. Green and red are kept for
  right and wrong, such as in tune and out of tune. All are in `ui/theme/Color.kt`.
- Release builds are optimized with R8. Code reached only by reflection or from native code may
  need a rule in `app/src/main/keepRules/`.
- Text that users see goes in `app/src/main/res/values/strings.xml`.
- Kotlin follows the official code style. The shared settings are in `.idea/codeStyles/`.

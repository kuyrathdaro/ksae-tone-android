# Instructions for coding agents

Android app for Pleng Chords, written in Kotlin with Jetpack Compose. It is still the Android
Studio starter project: one `:app` module with one screen, `MainActivity`.

The chord-detection model is trained in
[pleng-chords-ai](https://github.com/kuyrathdaro/pleng-chords-ai). Its README describes the
model's input and output.

## Set up and check

You need the Android SDK with platform 37, found through `ANDROID_HOME` or `sdk.dir` in
`local.properties`. Gradle runs on Java 25, which it downloads if it is missing.

```sh
sh ./gradlew :app:assembleDebug              # build
sh ./gradlew :app:testDebugUnitTest          # tests in app/src/test, no device needed
sh ./gradlew :app:lintDebug                  # Android lint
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
- The app supports Android 8.0 (API 26) and up, so guard newer APIs with a version check, as
  `Theme.kt` does.
- Release builds are optimized with R8. Code reached only by reflection or from native code may
  need a rule in `app/src/main/keepRules/`.
- Text that users see goes in `app/src/main/res/values/strings.xml`.
- Kotlin follows the official code style. The shared settings are in `.idea/codeStyles/`.

# Contributing to GNSS Spoof Detector

Thanks for helping. Bug reports, reports from real spoofing, translations and code are all
welcome.

## Reporting a bug or a detection

Open an issue with the app version (Settings → About), phone model and Android version, and
what the Status and History pages showed. For a missed or false alarm, say roughly how far
and how fast the position moved.

## Privacy

Do not post real coordinates, screenshots of the Status page with a real position, or
anything else that shows where you are or were. Distances, durations and the texts of the
History page are enough.

## Building and testing

See [README.md](README.md#build-from-source). Before opening a pull request:

```bash
./gradlew :core:test :app:lintDebug :app:assembleDebug
```

- `core` stays plain Kotlin/JVM: no `android.*` imports.
- No `INTERNET` permission and no network access of any kind.
- Nothing writes a position to storage, a log or the history. `SpoofEvent` (the history
  file) holds times, codes and distances only; add fields, never rename or reuse them.
- Test positions are public points (city centres), never a recorded one.
- Every user-visible text goes into string resources (see below).
- Keep the code style of the surrounding code (Kotlin official style).

## Translations

1. Copy `app/src/main/res/values/strings.xml` to `app/src/main/res/values-<code>/strings.xml`
   (for example `values-de`, `values-pt-rBR`) and translate the texts. Keep the format
   arguments (`%1$s`, `%1$d`) and the names unchanged; translate every `<plurals>` item your
   language needs.
2. Copy `fastlane/metadata/android/en-US/` to `fastlane/metadata/android/<locale>/` and
   translate `title.txt` (max 30 characters), `short_description.txt` (max 80) and
   `full_description.txt` (max 4000).
3. Build once (`./gradlew :app:lintDebug`): lint reports missing or broken strings. The
   language list for Android's per-app language settings is generated from the resource
   folders.

## License

By contributing you agree that your contribution is licensed under the
[GNU General Public License v3.0 or later](LICENSE).

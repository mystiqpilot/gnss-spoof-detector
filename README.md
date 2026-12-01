# GNSS Spoof Detector

**A loud alarm when your phone's GPS is spoofed.**

[Українською](README.uk.md)

When GNSS is spoofed, the phone's GPS jumps to another place, often to another continent (Lima, Peru is a
common one), and every navigation app follows it without a word. GNSS Spoof Detector watches the receiver in
the background and sounds an alarm when the position jumps farther than anything could have travelled. Every
detection goes into a history: when it started, how long it lasted and how far the position jumped.

It works from the GPS receiver alone: no internet, no mobile network, no extra hardware. The app has no
internet permission, and it never stores a position.

## What it does

Four pages in the bottom bar: Status, Timeline, History and Settings.

- **Checks.** Each one has a switch in Settings.

  | Check | Objects when |
  |---|---|
  | Teleport | the position is farther from the last believed one than anything can travel: faster than 360 km/h (or 1.5 × the speed the receiver itself reports), and from 10 minutes on faster than an airliner. The jump must be more than 300 m beyond both accuracies and last 3 s, so a one-fix outlier is no alarm. |
  | Known decoy areas | the position is inside an area spoofers send receivers to: Lima, Peru, 150 km around the city centre. This catches a phone whose very first fix is already the decoy. |
  | GPS time | the receiver's time moves by more than 30 s against the phone's monotonic clock, or is more than 10 minutes off the phone clock. |

- **Alarm.** The phone's alarm tone at alarm volume (also in silent mode), vibration, and a full-screen alarm
  over the lock screen, until you silence it or for the time set in Settings. "Test alarm" shows what it looks
  and sounds like.
- **"GPS is right now".** Closes an event as a false alarm and makes the current position the reference.
- **Timeline.** The last 24 hours as a picture, on a 24-hour dial or on a line: when the GPS was spoofed and when
  the app was watching it. Optional statistics show which time of day is spoofed most: for each quarter of an
  hour, the share of the watched time in which the GPS was spoofed, over the last 30 days.
- **History.** For each event: start, duration, the checks that objected, the jump distance and how long the
  jump took. No coordinates. Share it as text, delete single events or clear it.
- **Next to a mock location app.** When another app replaces the phone's GPS (Star Nav, for one), the checks
  read the receiver's own NMEA sentences instead, on phones that let them through.
- Light and dark theme, English and Ukrainian.

## Requirements

- Android 8.0 or newer.
- The precise location permission and notifications. On Android 14 and newer the alarm over the lock screen
  also needs "full-screen notifications"; the Status page shows a notice with a button when one is missing.

## Install

Download the APK from [GitHub Releases](../../releases/latest): one file for every phone.

GitHub Releases are signed with the certificate (SHA-256)
`94:3A:C8:75:CC:82:E9:F2:B7:AE:B3:08:28:87:46:C8:00:48:6F:EC:16:39:45:89:78:05:6E:DC:CB:64:4B:84`.
A build from another source has another key: to switch, uninstall, then install the other build (the history
is lost).

## Privacy

No internet permission, so nothing can leave the phone: no accounts, analytics, ads or crash reporting.
Positions are held in memory only while monitoring runs and are never written to storage; the history keeps
times, the checks that objected and jump distances, and the Timeline keeps the times the app was watching the GPS. "Open in maps" hands the position on screen to a maps app
only when you tap it. Details: [PRIVACY.md](PRIVACY.md).

## Limits

Use it as an aid, not as proof that the GPS is right.

- A spoofer that drags the position away slowly, at a speed a vehicle could have, is not detected.
- No position is kept between runs, so spoofing that began while monitoring was off is caught only inside a
  known decoy area or by the time check.
- Jamming (no position at all) is shown as "No GPS fix" and raises no alarm.
- Monitoring does not start by itself after a reboot: open the app.
- Version 0.1.0 has been checked on Android emulators with simulated position jumps. Reports from real
  spoofing are welcome.

## Build from source

Requirements: JDK 21, Android SDK with platform 37.2 (`compileSdk 37.2`), build tools 36.1.

```bash
./gradlew :core:test            # unit tests (JVM)
./gradlew :app:lintDebug        # lint
./gradlew :app:assembleDebug    # debug APK
./gradlew :app:assembleRelease  # release APK
```

Release signing reads `storeFile`, `storePassword`, `keyAlias` and `keyPassword` from `keystore.properties` in
the repository root (never commit it) or the variables `GSD_STORE_FILE`, `GSD_STORE_PASSWORD`,
`GSD_KEY_ALIAS`, `GSD_KEY_PASSWORD`; without them release builds use the local debug key.

| Module | What |
|---|---|
| `core/` | Plain Kotlin/JVM: the detector, the history, the timeline and its statistics, the NMEA reader; unit tests |
| `app/` | The Android app (Jetpack Compose): the monitoring service, the alarm, the four pages |

## Translations

App strings: `app/src/main/res/values*/strings.xml`; store texts: `fastlane/metadata/android/<locale>/`. See
[CONTRIBUTING.md](CONTRIBUTING.md#translations).

## Credits

- The teleport check and the NMEA reader come from [Star Nav](https://github.com/mystiqpilot/star-nav), which
  serves a Starlink dish's position as the phone's GPS while GNSS is jammed or spoofed.
- Icons from Google's Material icons (Apache-2.0).

## License

[GNU General Public License v3.0 or later](LICENSE).

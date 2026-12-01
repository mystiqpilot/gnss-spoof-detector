# Privacy policy — GNSS Spoof Detector

Last updated: 2026-12-01

GNSS Spoof Detector is an open-source Android app that watches the phone's GPS and sounds an alarm when the
position is spoofed. This policy covers every build of the app.

## Summary

The app does not collect, sell or share personal data. It has no internet permission, so it cannot send
anything anywhere: no accounts, analytics, advertising, crash reporting or tracking, and nothing goes to the
developer. It never writes a position to the phone's storage.

## What the app processes, and where it stays

| Data | Why | Where it goes |
|---|---|---|
| Precise location from the phone's GPS receiver (position, accuracy, speed, the receiver's time), and the receiver's NMEA sentences while another app mocks the GPS | To decide whether the position is spoofed, and to show the current position on the Status page | Processed on the phone, in memory only, while monitoring is on. Never written to storage, a log or the history, and dropped when monitoring stops. |
| The history of detections: start and end time, which checks objected, how far the position jumped and in how many seconds, the name of a known decoy area, how far the receiver's time was off, whether you silenced the alarm or marked it as false | The History page | The app's private storage. No coordinates. |
| The record of when the app was watching the GPS: the start and end time of each stretch in which the receiver gave fixes, for the last 35 days | The Timeline page: where the app was watching, and the share of that time in which the GPS was spoofed | The app's private storage. Times only, no coordinates. |
| App settings (switches and numbers) | Your configuration | The app's private storage. No coordinates. |

The app reads the GPS receiver only. It does not use Android's network location (cell towers, Wi-Fi), the
mobile network or the internet.

No position is kept between runs: after a restart the checks start from the first new fix.

The history holds at most 500 events. You can delete single events or clear the history on the History page;
clearing it also clears the record of watched time. Uninstalling the app removes everything. Backups to Google
Drive and device-to-device transfers are disabled for the app's data.

## Sharing

Nothing leaves the phone unless you send it yourself:

- **Share** (History page) hands the history as plain text (times, checks, distances; no coordinates) to the
  app you pick in Android's share sheet.
- **Open in maps** (Status page) hands the position shown on screen to a maps app, as an Android `geo:` link,
  only when you tap it. That app then handles the position under its own privacy policy.

## Permissions

- **Precise location** (`ACCESS_FINE_LOCATION`, with `ACCESS_COARSE_LOCATION` as Android requires): to read the
  phone's GPS receiver.
- **Foreground service — location**: keeps the checks running while the screen is off, with a visible
  notification.
- **Notifications** and **full-screen notifications**: the monitoring notification and the alarm, also over
  the lock screen.
- **Vibration**: the alarm.

The app does not request internet access or background location access.

## Children

The app is not directed at children.

## Changes

Changes to this policy are published with the app's source code in this repository.

## Contact

Questions or concerns: open an issue in this repository.

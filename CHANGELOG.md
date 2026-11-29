# Changelog

All notable changes to this project are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

## [0.1.0] - 2026-11-30

First release.

### Added
- Monitoring of the phone's GPS in the background, with a notification that shows the state: GPS looks right,
  spoofing detected, no fix, location switched off, or another app replaces the GPS.
- Three checks, each with a switch: Teleport (the position jumps farther than anything can travel), Known decoy
  areas (Lima, Peru) and GPS time (the receiver's time jumps, or is more than 10 minutes off the phone clock).
- The alarm: the phone's alarm tone at alarm volume, vibration and a full-screen alarm over the lock screen. It
  stops ringing after 1, 2 or 5 minutes, or never; "Test alarm" rings for 20 s.
- "GPS is right now" closes an event as a false alarm and makes the current position the reference.
- A history of detections: start, duration, the checks that objected, the jump distance and how long the jump
  took. It can be shared as text.
- While another app mocks the phone's GPS, the checks read the receiver's own NMEA sentences, on phones that let
  them through.
- Light and dark theme, English and Ukrainian.

### Privacy
- No internet permission. The checks use the GPS receiver alone: no network location, no mobile network.
- Positions are held in memory only while monitoring runs. Nothing writes one to storage: the history keeps
  times, checks and distances, no coordinates.

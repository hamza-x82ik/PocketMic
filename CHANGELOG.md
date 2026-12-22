# Changelog

This project follows [Semantic Versioning](https://semver.org/).

## Unreleased

### Added

- Protocol version 1 with shared test fixtures.
- Windows receiver: TLS server, pairing, jitter buffer, clock-drift correction,
  WASAPI output, Wi-Fi and Bluetooth transports, tray app and console program.
- Android app: microphone service, pairing by QR code or by hand, reconnection,
  Wi-Fi and Bluetooth modes, level meter, sensitivity.
- Automated tests on both sides, end-to-end scenarios, and tests of the real app
  on an Android 13 emulator.
- An unsigned Microsoft Store package with an automatic test on GitHub. Nothing is
  submitted.
- Guides: testing on real devices, Store preparation, privacy policy, risk review.

### Fixed

- Pressing Start right after Stop could end the new session.
- Settings and pairing now survive a power cut during saving.
- The sound could stay off after a very quick reconnect.

# Duovaaz

*Duo* + *awaaz* (آواز, Urdu for voice or sound).

Use your Android phone as a wireless microphone for a Windows PC, over your own
Wi-Fi, a phone hotspot or Bluetooth. No account, no cloud, no internet needed.

> **Status: in development, not ready for daily use.** The code for the features
> below exists, builds and passes its automated tests, but nothing has been
> verified on a physical phone and laptop yet. There is no release to download.
> See [STATUS.md](STATUS.md) for exactly what has and has not been checked.

| Phone | Windows |
|---|---|
| ![Phone screens with sample data](docs/ui/phone-main-dark.png) | ![Windows window with sample data](docs/ui/windows-main-dark.png) |

The pictures show the real screens with made-up sample data, not a running connection.

## Why

A laptop microphone breaks, and the usual phone-as-microphone apps work on the
first day and fail on the second. Duovaaz is a small, open alternative built
around one goal: it should still connect tomorrow.

## Features

| Feature | State |
|---|---|
| Wi-Fi and hotspot streaming, encrypted | Implemented, automated tests, physical test pending |
| QR code or manual pairing, one trusted phone | Implemented, automated tests, physical test pending |
| Automatic reconnection, no delayed old speech | Implemented, automated tests, physical test pending |
| Finds the laptop again when its address changes | Implemented, physical test pending |
| Mute, sensitivity, live level meter | Implemented, physical test pending |
| Light and dark theme, large text, contrast themes, reduced motion | Implemented, checked in pictures, physical test pending |
| Works with the screen locked | Implemented, physical test pending |
| Bluetooth Classic mode without any network | Implemented, physical test pending |
| Windows tray app with self-test and diagnostics | Implemented, physical test pending |
| Noise and echo reduction using the phone's own filters | Implemented, physical test pending |
| Signed downloads | Planned. A Microsoft Store package and signed phone releases are prepared, nothing is published |
| Phone as a wireless speaker, sound in both directions | Planned, not started. See the [roadmap](docs/ROADMAP.md) |
| iOS, macOS, Linux, internet streaming | Not planned |

## How it works

```mermaid
flowchart LR
    subgraph Phone
        M[Microphone] --> G[Sensitivity] --> Q[100 ms queue]
    end
    Q -- "TLS over Wi-Fi or Bluetooth" --> J
    subgraph Windows PC
        J[Jitter buffer] --> R[Clock correction] --> V[Volume and limiter] --> C[CABLE Input]
        C --> O[CABLE Output]
    end
    O --> A[Discord, Zoom, ChatGPT, ...]
```

Windows apps cannot see a phone directly. Duovaaz plays the phone's sound into
[VB-CABLE](https://vb-audio.com/Cable/), a separate virtual sound cable. Voice
apps then use **CABLE Output** as their microphone. VB-CABLE is not part of this
project and is not included.

This project was called PocketMic before 23 December 2026. Other apps called PocketMic are
not related to it. See [docs/RENAMING.md](docs/RENAMING.md).

More detail: [ARCHITECTURE.md](ARCHITECTURE.md) and [protocol/v1.md](protocol/v1.md).

## Technology

- **Phone:** Kotlin, AudioRecord, a foreground service, Jetpack Compose. Android 8 or newer.
- **PC:** C# on .NET 10, WASAPI through NAudio, Windows Forms. Windows 10 version 2004 or newer, 64-bit.
- **Link:** TLS with a pinned certificate over TCP or Bluetooth RFCOMM, 16-bit PCM.

## Installation

There are no releases yet. Build both programs yourself (see below). An unsigned test build of
the Windows app is in the newest successful run under
[Actions](https://github.com/hamza-x82ik/PocketMic/actions) (sign in to GitHub first). The phone
app will come with [signed releases](docs/ANDROID_RELEASES.md). Then follow [docs/INSTALL.md](docs/INSTALL.md).

Windows **Smart App Control** blocks unsigned programs. If it is on, a Duovaaz
you built yourself will probably not start. See [docs/SIGNING.md](docs/SIGNING.md).

## Usage

1. Start Duovaaz on the PC. It selects **CABLE Input** by itself.
2. Choose **Pair phone** and scan the code with the Duovaaz app. This is needed only once.
3. Press **Start** on the phone. You can lock the screen now.
4. In your voice app, select **CABLE Output** as the microphone.

## Building

| Part | Needs | Command |
|---|---|---|
| Windows | .NET 10 SDK | `dotnet build windows/PocketMic.slnx -c Release` |
| Android | JDK 21, Android SDK | `cd android` then `./gradlew :app:assembleDebug` |

`scripts/setup-android-sdk.ps1` installs the Android SDK into this folder after
you accept Google's terms. Tests are described in [TESTING.md](TESTING.md).

## Roadmap

1. Verify Wi-Fi mode on real hardware, including the next-day test.
2. Verify Bluetooth mode without any network.
3. Signed builds and a first release. See [docs/STORE.md](docs/STORE.md) and [docs/ANDROID_RELEASES.md](docs/ANDROID_RELEASES.md).
4. Later: the phone as a wireless speaker, then both directions. See [docs/ROADMAP.md](docs/ROADMAP.md).

## Privacy

This program will not transfer any information to other networked systems unless
specifically requested by the user or the person installing or operating it.
Sound goes only from your phone to your paired PC. It is never recorded.
See the [privacy policy](docs/PRIVACY.md), [SECURITY.md](SECURITY.md) and the [risk review](docs/RISKS.md).

## Problems?

See [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) and [KNOWN_ISSUES.md](KNOWN_ISSUES.md).

## Contributing and license

Contributions are welcome, see [CONTRIBUTING.md](CONTRIBUTING.md). Duovaaz is
released under the [MIT License](LICENSE). Libraries it uses are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

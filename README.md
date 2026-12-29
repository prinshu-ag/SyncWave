<img src="docs/icon.png" width="80" alt="SyncWave waveform">

# SyncWave

Play one track across nearby Android phones. A host shares audio over a trusted local network, and each phone schedules playback against the same timeline.

**Android 10+ · Early access · Built by Priyanshu Agrawal**

[Download for Android](https://prinshu-ag.github.io/SyncWave/) · [Releases](https://github.com/prinshu-ag/SyncWave/releases) · [Report a problem](https://github.com/prinshu-ag/SyncWave/issues) · [How it works](ARCHITECTURE.md)

## Try it with a friend

[Get SyncWave.apk from the beta release](https://github.com/prinshu-ag/SyncWave/releases/tag/v0.1-beta.1) on both phones. This is an experimental debug build for trusted devices. It predates the playback service manifest fix on main. Switching to a release key later may require uninstalling the beta, which clears app data.

1. Put both phones on a trusted network allowing device-to-device traffic. Disable client isolation if you administer the network. Use built-in speakers first.
2. Host chooses Create room and the private IPv4 address for Wi-Fi or hotspot. Guests choose Join room and scan the private QR. Manual entry is IP:port:key. Discovery supplies the address and port, and the host provides the key.
3. Select music on the host. Use the system picker for supported MP3, AAC/M4A or WAV. Pick multiple files to create a queue. Select a queue entry or use Previous and Next to prepare it.
4. Wait for readiness. Choose Play together. Pause and seek from the host. Guests can open Now playing, adjust their own volume, or leave. The host can end the room.
5. Only use authorized sources. Direct remote audio buffers the entire HTTPS file. Stream PCM WAV progressively buffers canonical WAV. Both paths cap each track at 128 MiB. No DRM, catalog scraping, third-party credentials, playlists or indefinite radio.

Keep the room QR private. It contains a shared credential. Only share tracks you have permission to distribute. Use a trusted network and avoid sharing personal files. A guest receives a copy of the track. The room protocol has not had an independent security audit.

## Why schedule playback?

Pressing play at the same time on two screens is hard. Sending a single play message still leaves different network and decoder delays. SyncWave samples round trips and clock offsets, waits for each player to prepare, then sends a future playback time. It monitors player positions and adjusts playback as they drift. Device speaker latency can still introduce echo.

| Component | Implementation |
| --- | --- |
| Interface | Kotlin, Jetpack Compose and Material 3 |
| Room discovery | Android NSD, QR invites and manual connection |
| Transport | TCP, framed messages and chunked audio |
| Playback | MediaPlayer, readiness checks and manual timing adjustment |

The developer confirmed playback on two phones using an earlier build. The code accommodates one host and four guests. Five-phone performance and speaker timing remain unmeasured. See [testing](TESTING.md) for the click experiment.

## Build on Windows

Use JDK 17 or 21, Android SDK Platform 35, Build Tools 35.0.0 and Platform Tools. Set ANDROID_HOME to your SDK. The wrapper uses Gradle 8.14.3.

~~~powershell
.\test.ps1 sockets
.\gradlew.bat :app:assembleDebug
~~~

The test command needs a JDK. The debug APK lands in app/build/outputs/apk/debug/. For distribution, build a release and keep the signing key outside this repository.

When filing an issue, include both phone models, Android versions, network type and the action that triggered the problem. Omit private invites, audio files and personal data.

# Verification

## Local automated checks
Run in the project directory with javac and java on PATH.

```powershell
.\test.ps1
.\test.ps1 sockets
java -ea -cp build/check Clicks 600
.\gradlew.bat :app:assembleDebug
```

The default suite compiles shared Java sources for Java 17, tests timing with synthetic delay, positive and negative offsets, drift, scheduling, speed limits, readiness predicates, retry intervals, chunk bounds, PCM validation and timestamps. It sends UTF-8 frames in both directions through memory pipes in two sessions. It generates build/clicks-30s.wav. Clicks 600 generates build/clicks-600s.wav. Both are original quiet 2 ms pulses once per second at 48 kHz.

The portable suite passed with encrypted in-memory frames and TCP loopback reconnection. The developer confirmed playback on two Android phones on an earlier build. The current release candidate requires a fresh device check. No acoustic latency has been measured.

## Installing after a successful build
Enable developer options and USB debugging on both devices. Approve the PC on each phone. Use Android SDK Platform Tools. Example with ANDROID_HOME set.

```powershell
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
& $adb devices -l
& $adb -s HOST_SERIAL install -r app\build\outputs\apk\debug\app-debug.apk
& $adb -s GUEST_SERIAL install -r app\build\outputs\apk\debug\app-debug.apk
& $adb -s HOST_SERIAL push build\clicks-30s.wav /sdcard/Music/
& $adb -s HOST_SERIAL push build\clicks-600s.wav /sdcard/Music/
```

Replace HOST_SERIAL and GUEST_SERIAL with actual IDs. Repeat installation for up to four guests. Turn off USB debugging after testing. Follow README for room flow.

## Physical test matrix
- Realme Narzo 70 Pro plus another phone, then swap roles. Test private Wi-Fi and a phone hotspot. Check discovery, QR, manual entry, invalid key, guest departure, and room close.
- Only the host has the files. Try WAV clicks, permitted MP3, M4A, unsupported data, oversized files, multiple selections and track changes during transfer. Confirm guest preparation before play. Verify guest cache cleanup after exit.
- Test a permitted direct HTTPS file. Serve the generated WAV from an authorized trusted HTTPS origin to test progressive mode. Throttle transfer and seek within and beyond buffered data. Record stalls and decoder errors.
- Pause, resume, seek, switch tracks, manually resync, change speaker advance, lock screens, minimize, rotate, unplug headphones, change output and interrupt audio focus with a call.
- Disconnect one guest during transfer and playback. Restore Wi-Fi and check reconnect, clock acquisition, readiness and current position. Repeat with weak Wi-Fi and five phones. Record battery use, skipped audio and reconnect time.
- Play the 600-second test end to end. Repeat after tuning each phone. Keep the dashboard measurements separate from the acoustic measurements.

## Measuring actual sound
Use a third recording device with two simultaneous microphone channels on one clock, one mic close to each speaker at equal distances. Start at low volume. Disable processing and avoid clipping. Record each phone alone first to identify leakage and channel skew, then both together. Use 48 kHz uncompressed recording or higher. Avoid independent recorders with unsynchronized clocks.

In a waveform editor measure the sample index of the same direct click onset on each channel. Subtract host index from guest index, multiply by 1000 and divide by recording rate. At 48 kHz, 960 samples equal 20 ms. Positive means the guest is late. Increase guest advance by the measured median signed error and restart. Repeat at the beginning, midpoint and end. Report median signed, median absolute, 95th percentile absolute, maximum error and missing clicks per device pair, audio route, OS, network, app build and calibration setting. A single microphone cannot reliably identify which phone is late when pulses overlap. Targets below 20 ms and eventually below 10 ms remain unverified.
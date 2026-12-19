# Cine Player

A video player for Android 11+ that combines VLC's playback engine with MX Player style controls.

- Plays almost anything (libVLC 3.7.8): MKV, MP4, AVI, WMV, FLV, WebM, TS, MOV; H.264, HEVC, VP9, MPEG-4, MPEG-2, WMV;
  AC-3, DTS, AAC, Opus, MP3, FLAC; SRT, ASS/SSA, VTT and embedded subtitles. Hardware decoding with a one-tap switch to software.
- Library by folder or as one list, natural sorting, search, "Continue watching", resume where you left off.
- Gestures: swipe left side for brightness, right side for volume (with boost to 200%), swipe sideways to seek,
  double tap left/right to jump 10 s (keep tapping to go further), double tap the middle to pause, hold for 2x speed,
  pinch to zoom and move, screen lock.
- Speed 0.25x to 4x, audio and subtitle track choice, subtitle and audio delay, load a subtitle file, aspect ratios,
  rotation lock, sleep timer, picture-in-picture, background audio with notification and headset controls, network streams.
- Private folder: videos are moved into the app's own storage (hidden from gallery, file managers and other apps),
  opened with a PIN (PBKDF2-hashed) or fingerprint, with screenshots blocked. Move them back any time.

Build: `./gradlew :videoplayer:assembleRelease` (one APK per CPU type; arm64-v8a is the one for nearly all phones).
CI (`.github/workflows/video-player.yml`) runs unit tests, plays sample files of each format on an Android 14 emulator,
tests the gestures and the private folder, then publishes `VideoPlayer.apk` to the `video-player` release.

# PodPlayer

An open-source Android music player with a classic click-wheel interface.
Plays the music stored on your phone, keeps playing in the background (media notification + lock-screen controls).

*Fan project. Not affiliated with, endorsed by, or sponsored by Apple Inc.*

## Models

10 generations, ~28 colors: 1G, 3G, 4G (+U2), mini (5 colors), photo (+U2), video (white/black),
nano 1G, nano 2G (5 colors), classic (silver/black), nano 3G (5 colors).

Pick model and color in **Settings > Model / Color**; animation speed in **Settings > Animation**.

## v1.0 highlights

Lyrics read from the file's tags (MP3 / FLAC / M4A), star ratings, auto playlists + On-The-Go, equalizer, sleep timer,
Hold switch, Vietnamese UI. See `CHANGELOG.md` and `docs/LYRICS.md`.

## v0.9 highlights

Brushed-metal body, flatter wheel, smoother Cover Flow, faster list scrolling. PC workflow: `docs/PC_WORKFLOW.md`.

## v0.8 highlights

Package `com.baos.podplayer`, first-start Setup, Scan Folders (choose what to scan), credits with open-source libraries (About > hold MENU). See `CHANGELOG.md`.

## v0.6 highlights

Animations with adjustable speed, model/color pickers inside the menu, About with storage, hidden Breakout. See `CHANGELOG.md`.

## v0.5 highlights

Cover Flow, album-art menu pane, scan screen, folder filtering, click/tick sound FX,
media-notification controls (seek bar, prev/play/next, Stop). See `CHANGELOG.md`.

## Controls

- Drag your finger around the wheel to scroll. Tap the center to select.
- Tap MENU / ⏮ / ⏭ / ⏯ on the wheel (or the separate buttons on 1G and 3G).
- Now Playing: press center to cycle Volume, Scrub, Rating (stars), Lyrics. Rotate acts on the current mode.
- Hold the center button on a song: add it to On-The-Go. The switch on the top edge is HOLD (locks the controls).
- Android Back works like MENU.

## Build

**GitHub (no setup):** push this repo to GitHub. Open the *Actions* tab, the *Build APK (debug)* workflow
produces `PodPlayer-debug-apk` (download it).

**Signed release:** follow `docs/RELEASING.md` (create a keystore, add 4 secrets, push a tag like `v0.5.0`).

**Android Studio:** open the folder, let it sync, press Run. (JDK 17, Android SDK 34.)

**Command line:** `gradle assembleDebug` (Gradle 8.7+), APK is in `app/build/outputs/apk/debug/`.

## Stack

Kotlin, Jetpack Compose, Media3 (ExoPlayer + MediaSessionService), MediaStore. No ads, no tracking, no network.

## Screenshots

Add your own screenshots to `docs/screens/` and link them here (the app can be photographed in every model and color).

## Troubleshooting

- Cover Flow tilts the wrong way on your device: flip `CF_TILT_SIGN` in `Screens.kt`.
- No album art: art needs Android 10+ and artwork embedded in files / present in MediaStore.

## Add a model

Everything about a model is one entry in `IpodModels.kt` (body shape, screen palette, wheel layout, colors).

## License

MIT

---

## Tiếng Việt

Ứng dụng nghe nhạc mã nguồn mở cho Android, giao diện click wheel kiểu iPod đời cũ, hỗ trợ nghe nền.
Đẩy repo lên GitHub, vào tab **Actions** -> workflow **Build APK** -> tải file `PodPlayer-apk`.

# PodPlayer

An open-source Android music player with a classic click-wheel interface.
Plays the music stored on your phone, keeps playing in the background (media notification + lock-screen controls).

*Fan project. Not affiliated with, endorsed by, or sponsored by Apple Inc.*

## Models

11 generations, ~33 colors: 1G, 3G, 4G (+U2), mini (5 colors), photo (+U2), video (white/black),
nano 1G, nano 2G (5 colors), classic (silver/black), nano 3G (5 colors), shuffle 2G (no screen, 5 colors).

Switch model with the `‹ ›` arrows at the top, tap the model name to change color.

## Controls

- Drag your finger around the wheel to scroll. Tap the center to select.
- Tap MENU / ⏮ / ⏭ / ⏯ on the wheel (or the separate buttons on 1G and 3G).
- Now Playing: rotate = volume, press center = scrub mode, rotate = seek.
- Shuffle: rotate = volume, center = play/pause, MENU = volume up, bottom = volume down.
- Android Back works like MENU.

## Build

**GitHub (no setup):** push this repo to GitHub. Open the *Actions* tab, the *Build APK* workflow
produces `PodPlayer-apk` (download it). Push a tag such as `v1.0.0` to also get it under *Releases*.

**Android Studio:** open the folder, let it sync, press Run. (JDK 17, Android SDK 34.)

**Command line:** `gradle assembleDebug` (Gradle 8.7+), APK is in `app/build/outputs/apk/debug/`.

## Stack

Kotlin, Jetpack Compose, Media3 (ExoPlayer + MediaSessionService), MediaStore. No ads, no tracking, no network.

## Add a model

Everything about a model is one entry in `IpodModels.kt` (body shape, screen palette, wheel layout, colors).

## License

MIT

---

## Tiếng Việt

Ứng dụng nghe nhạc mã nguồn mở cho Android, giao diện click wheel kiểu iPod đời cũ, hỗ trợ nghe nền.
Đẩy repo lên GitHub, vào tab **Actions** -> workflow **Build APK** -> tải file `PodPlayer-apk`.

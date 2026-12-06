# Changelog

## 1.0.0
- **Lyrics from the audio file's own tags** (no .lrc needed): MP3 (ID3 USLT and SYLT), FLAC (Vorbis comment), M4A. Synced lyrics follow the music and the current line is highlighted; LRC text stored inside a tag is detected too. UTF-8 and UTF-16 tags are handled, so Vietnamese text is fine
- Now Playing: the center button cycles Volume, Scrub, Rating (0-5 stars) and Lyrics
- Playlists: Recently Played, Most Played, Top Rated (4+ stars) and On-The-Go (hold the center button on a song to add it). Play counts and ratings are stored locally in a small database
- Equalizer with 11 presets, applied in the playback service
- Sleep Timer (15 to 90 minutes), keeps working with the screen off
- Hold switch on the top edge locks the wheel and buttons
- Vietnamese interface (Setup / Settings > Language, follows the phone language by default) and correct sorting of accented titles
- Sad face screen when there is nothing to play (no music, folders not selected, or no permission)
- Adaptive launcher icon
- 0.9 changes carried over: brushed-metal body, smoother Cover Flow, Gradle wrapper, PC workflow docs

## 0.9.0
Based on a second screen recording of the reference app (iPod classic, black).
- Brushed-metal bodies: dark edges with one bright vertical streak, thin edge highlight
- Flatter, darker click wheel with a domed center button; lighter-weight MENU label and larger glyphs
- Cover Flow: spring animation that keeps its velocity during fast scrolling; geometry closer to the reference (58 degree tilt, tighter side covers)
- Long lists (over 40 rows) scroll faster when the wheel turns faster
- Lighter album-art thumbnails and a bigger cache
- Gradle wrapper (`./gradlew`) and `docs/PC_WORKFLOW.md` + `scripts/podupdate.sh` for working from a PC

## 0.8.0 (0.7 was skipped)
- **New package name: `com.baos.podplayer`.** This is a different app id, so Android treats it as a new app: uninstall the old one first.
- First start now opens a **Setup** page that gathers everything: Model, Color, Animation, Clicker and Scan Folders, then "Start listening"
- **Scan Folders** replaces Exclude Directories: you tick the folders to scan (sensible pre-selection, Select all / none). New folders found later are pre-selected too
- Credits: on About, hold MENU for the developer credit and the list of open-source libraries used (see THIRD_PARTY_NOTICES.md)
- About: hold the center button for the Breakout easter egg (unchanged)

## 0.6.0
- Animations: sliding page transitions, gliding selection bar, smooth progress/volume bars, model/color cross-fade, smoother Cover Flow
- Settings > Animation: Off / Fast / Normal / Slow / Very Slow
- Removed the iPod shuffle model and the model/color bar at the top: pick Model and Color from Settings (lists inside the iPod menu)
- About page: songs, capacity, available storage (with usage bar), version, model, device
- Easter egg: Breakout (hold the center button on About). Wheel = paddle, center = launch/pause, MENU = exit

## 0.5.0
Based on a screen recording of a reference iPod-classic app.
- Cover Flow (3D tilted covers + reflection) under Music > Cover Flow
- Main menu with album-art pane, "Finding songs..." scan screen, Exclude Directories (check/cross list, sensible defaults on first scan), Rescan Library
- Sound FX: original tick (wheel rotation) and click (buttons / center) samples, Settings > Clicker
- Notification / lock-screen media card: seek bar, previous, play/pause, next, Stop, album art
- Signed release builds (see docs/RELEASING.md) and a tag-triggered release workflow
- Default model is now iPod classic (black)

## 0.1.0
- First version: 11 iPod models, click wheel, background playback

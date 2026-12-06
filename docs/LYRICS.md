# Lyrics inside audio files

PodPlayer reads lyrics straight from the tags of the audio file. Nothing is downloaded.

| Format | Where the lyrics live | Synced? |
|---|---|---|
| MP3 | ID3v2 frame `SYLT` (synchronized) or `USLT` (plain) | `SYLT` = yes. `USLT` that contains `[mm:ss.xx]` LRC text = yes |
| FLAC | Vorbis comment `LYRICS`, `UNSYNCEDLYRICS` or `SYNCEDLYRICS` | only if the text is LRC |
| M4A / AAC | atom `lyr` | only if the text is LRC |

Use it: Now Playing, press the center button until the screen shows lyrics, turn the wheel to scroll.
For synced lyrics the current line is highlighted and follows the song; turning the wheel pauses the auto-follow for 5 seconds.

## Check whether a file has lyrics

```bash
pkg install ffmpeg              # Termux (or: sudo apt install ffmpeg)
ffprobe -hide_banner song.mp3 2>&1 | grep -i lyrics
```

A `lyrics` line in the output means the file has an embedded plain-text `USLT`. ffprobe does not list synchronized `SYLT` lyrics, so a file can still have lyrics even when nothing shows up here: open it in the app to be sure.

## Add lyrics to your files

Tools that can write `USLT`/`SYLT`: Mp3tag (Windows, or Wine on Linux), MusicBrainz Picard, Kid3, Poweramp tag editor,
`ffmpeg -i in.mp3 -metadata lyrics="..." -c copy out.mp3`.

Not supported: ID3 tags that use whole-tag unsynchronisation (ID3v2.3), compressed/encrypted frames, Ogg/Opus.

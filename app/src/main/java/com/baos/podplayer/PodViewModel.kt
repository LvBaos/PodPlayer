package com.baos.podplayer

import android.app.Application
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val APP_VERSION = "1.0.0"

/** Open-source libraries used by the app (shown in About > hold MENU, and in THIRD_PARTY_NOTICES.md). */
val LIBRARIES = listOf(
    "Kotlin + Coroutines" to "Apache-2.0",
    "Jetpack Compose" to "Apache-2.0",
    "AndroidX Activity" to "Apache-2.0",
    "AndroidX Lifecycle" to "Apache-2.0",
    "AndroidX Core" to "Apache-2.0",
    "AndroidX Media3" to "Apache-2.0",
    "Google Guava" to "Apache-2.0",
)

/** Animation speed presets (Settings > Animation). Scale multiplies every animation duration; 0 = no animation. */
val ANIM_NAMES = listOf("Off", "Fast", "Normal", "Slow", "Very Slow")
private val ANIM_SCALES = floatArrayOf(0f, 0.5f, 1f, 1.8f, 3f)

val SLEEP_OPTIONS = listOf(0, 15, 30, 45, 60, 90)

private fun defaultLang(): String = if (Locale.getDefault().language == "vi") "vi" else "en"

enum class Kind { MENU, NOW, COVER, ABOUT, GAME }

/** Now Playing wheel mode: the center button cycles through them. */
enum class NpMode { NORMAL, SCRUB, STARS, LYRICS }

class Item(
    val label: String,
    val value: String? = null,
    val chevron: Boolean = true,
    val badge: Boolean? = null,   // true = green check, false = red cross
    val track: Track? = null,     // set on song rows: holding the center button adds it to On-The-Go
    val onSelect: () -> Unit,
)

class Page(
    val title: String,
    val kind: Kind = Kind.MENU,
    val pane: Boolean = false,        // album-art pane next to this menu (main menu only)
    val needsMusic: Boolean = false,  // shows the sad face when the library is empty
    itemsFn: () -> List<Item> = { emptyList() },
) {
    val items: List<Item> by derivedStateOf(itemsFn)
    var selected by mutableIntStateOf(0)
    var top by mutableIntStateOf(0)
}

class NowPlaying(
    val mediaId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val index: Int,
    val count: Int,
)

class Album(val name: String, val artist: String, val tracks: List<Track>)

@OptIn(UnstableApi::class)
class PodViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("pod", Context.MODE_PRIVATE)
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var controller: MediaController? = null
    private var volumeJob: Job? = null
    private val collator: Collator = Collator.getInstance(Locale("vi"))
    private val db = StatsDb(app)
    val sfx = Sfx(app)
    val game = BreakoutGame()

    // ---- look & settings ----
    var modelIndex by mutableIntStateOf(prefs.getInt("model", 8).coerceIn(0, MODELS.lastIndex))
        private set
    var colorIndex by mutableIntStateOf(prefs.getInt("color", 1))
        private set
    var clickSound by mutableStateOf(prefs.getBoolean("click", true))
    var animIndex by mutableIntStateOf(prefs.getInt("anim", 2).coerceIn(0, ANIM_NAMES.lastIndex))
        private set
    var lang by mutableStateOf(prefs.getString("lang", null) ?: defaultLang())
        private set
    var locked by mutableStateOf(prefs.getBoolean("hold", false))
        private set
    var eqIndex by mutableIntStateOf(prefs.getInt("eq", 0).coerceIn(0, EQ_PRESETS.lastIndex))
        private set
    var sleepMin by mutableIntStateOf(0)
        private set
    private var sleepEndAt = 0L

    val model: IpodModel get() = MODELS[modelIndex]
    val color: ModelColor get() = model.colors[colorIndex.coerceIn(0, model.colors.lastIndex)]

    /** Duration in ms for an animation whose "Normal" length is [base]. */
    fun animMs(base: Int): Int = (base * ANIM_SCALES[animIndex]).toInt()

    /** Translates a (static) UI string. */
    fun tr(s: String): String = if (lang == "vi") (VI[s] ?: s) else s

    private fun minLabel(m: Int): String = if (lang == "vi") "$m phút" else "$m min"

    /** +1 when the last navigation went deeper, -1 when it went back (used for slide direction). */
    var navDir = 1

    // ---- library ----
    var allTracks by mutableStateOf<List<Track>>(emptyList())
        private set
    /** Folders the user chose to scan (Setup / Settings > Scan Folders). */
    var scanSel by mutableStateOf<Set<String>>(prefs.getStringSet("scan_dirs", emptySet())?.toSet() ?: emptySet())
        private set
    private var knownDirs: Set<String> = prefs.getStringSet("known_dirs", emptySet())?.toSet() ?: emptySet()
    var scanning by mutableStateOf(true)
        private set

    val tracks: List<Track> by derivedStateOf { allTracks.filter { it.dir in scanSel } }
    private val byId: Map<Long, Track> by derivedStateOf { tracks.associateBy { it.id } }
    val albums: List<Album> by derivedStateOf {
        tracks.groupBy { it.album }
            .toSortedMap(Comparator<String> { a, b -> collator.compare(a, b) })
            .map { (name, list) ->
                val sorted = list.sortedBy { it.trackNo }
                Album(name, sorted.first().artist, sorted)
            }
    }

    // ---- play stats / ratings / On-The-Go ----
    var stats by mutableStateOf<Map<Long, Stat>>(emptyMap())
        private set
    var otg by mutableStateOf<List<Long>>(
        (prefs.getString("otg", "") ?: "").split(',').mapNotNull { it.toLongOrNull() },
    )
        private set
    private var countedId = -1L

    // ---- player state ----
    var isPlaying by mutableStateOf(false)
        private set
    var now by mutableStateOf<NowPlaying?>(null)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var npMode by mutableStateOf(NpMode.NORMAL)
        private set
    var volume by mutableFloatStateOf(0f)
        private set
    var volumeVisible by mutableStateOf(false)
        private set
    var lyrics by mutableStateOf<Lyrics?>(null)
        private set
    var lyricScroll by mutableIntStateOf(0)
        private set
    var lyricManualUntil = 0L
        private set
    private var lyricsFor = -1L

    val rating: Int get() = now?.let { stats[it.mediaId]?.rating } ?: 0

    var visibleRows = 7
    private var lastRotateAt = 0L
    val stack = mutableStateListOf<Page>()

    init {
        stack.add(if (prefs.getBoolean("setup_done", false)) mainPage() else setupPage())
        readVolume()
        connect()
        viewModelScope.launch {
            stats = withContext(Dispatchers.IO) { db.loadAll() }
        }
        viewModelScope.launch {
            while (true) {
                controller?.let { c ->
                    positionMs = c.currentPosition
                    durationMs = if (c.duration == C.TIME_UNSET) 0L else c.duration
                }
                countPlay()
                if (sleepEndAt != 0L && System.currentTimeMillis() >= sleepEndAt) {
                    sleepEndAt = 0L
                    sleepMin = 0
                }
                delay(400)
            }
        }
    }

    // ---------------- settings ----------------
    fun setModel(i: Int) {
        modelIndex = i.coerceIn(0, MODELS.lastIndex)
        colorIndex = 0
        prefs.edit().putInt("model", modelIndex).putInt("color", 0).apply()
    }

    fun setColor(i: Int) {
        colorIndex = i.coerceIn(0, model.colors.lastIndex)
        prefs.edit().putInt("color", colorIndex).apply()
    }

    fun setAnim(i: Int) {
        animIndex = i.coerceIn(0, ANIM_NAMES.lastIndex)
        prefs.edit().putInt("anim", animIndex).apply()
    }

    fun setLang(l: String) {
        lang = l
        prefs.edit().putString("lang", l).apply()
    }

    fun toggleLock() {
        locked = !locked
        prefs.edit().putBoolean("hold", locked).apply()
    }

    fun setEq(i: Int) {
        eqIndex = i.coerceIn(0, EQ_PRESETS.lastIndex)
        prefs.edit().putInt("eq", eqIndex).apply()
        sendEq()
    }

    private fun sendEq() {
        val args = Bundle()
        args.putInt("preset", eqIndex)
        controller?.sendCustomCommand(SessionCommand(PlaybackService.ACTION_EQ, Bundle.EMPTY), args)
    }

    fun setSleep(minutes: Int) {
        sleepMin = minutes
        sleepEndAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        val args = Bundle()
        args.putInt("minutes", minutes)
        controller?.sendCustomCommand(SessionCommand(PlaybackService.ACTION_SLEEP, Bundle.EMPTY), args)
    }

    // ---------------- wheel input ----------------
    fun rotate(dir: Int) {
        val p = stack.last()
        when (p.kind) {
            Kind.NOW -> when (npMode) {
                NpMode.NORMAL -> changeVolume(dir)
                NpMode.SCRUB -> seekBy(dir * 5000L)
                NpMode.STARS -> rate(dir)
                NpMode.LYRICS -> scrollLyrics(dir)
            }
            Kind.GAME -> game.move(dir)
            Kind.ABOUT -> Unit
            else -> {
                val n = p.items.size
                // long lists: turning the wheel faster skips more rows per tick
                val t = SystemClock.uptimeMillis()
                val gap = t - lastRotateAt
                lastRotateAt = t
                val mult = if (n > 40) (if (gap < 30L) 4 else if (gap < 60L) 2 else 1) else 1
                if (n > 0) {
                    p.selected = (p.selected + dir * mult).coerceIn(0, n - 1)
                    if (p.selected < p.top) p.top = p.selected
                    else if (p.selected >= p.top + visibleRows) p.top = p.selected - visibleRows + 1
                }
            }
        }
    }

    fun center() {
        val p = stack.last()
        when (p.kind) {
            Kind.NOW -> npMode = when (npMode) {
                NpMode.NORMAL -> NpMode.SCRUB
                NpMode.SCRUB -> NpMode.STARS
                NpMode.STARS -> NpMode.LYRICS
                NpMode.LYRICS -> NpMode.NORMAL
            }
            Kind.GAME -> game.action()
            Kind.ABOUT -> Unit
            else -> p.items.getOrNull(p.selected)?.let { it.onSelect() }
        }
    }

    /** Holding the center button: About = Breakout, on a song row = add to On-The-Go. */
    fun canHold(): Boolean {
        val p = stack.last()
        return p.kind == Kind.ABOUT || (p.kind == Kind.MENU && p.items.getOrNull(p.selected)?.track != null)
    }

    fun centerHold() {
        val p = stack.last()
        if (p.kind == Kind.ABOUT) {
            game.reset()
            push(Page("Breakout", Kind.GAME))
        } else {
            val t = p.items.getOrNull(p.selected)?.track
            if (t != null) addOtg(t)
        }
    }

    fun canHoldMenu(): Boolean = stack.last().kind == Kind.ABOUT

    /** Secret: holding MENU on the About page opens the credits. */
    fun menuHold() {
        if (stack.last().kind == Kind.ABOUT) push(creditsPage())
    }

    fun menuBtn() {
        if (npMode != NpMode.NORMAL) npMode = NpMode.NORMAL else pop()
    }

    fun playZone() {
        if (stack.last().kind == Kind.GAME) game.action() else togglePlay()
    }

    fun next() {
        if (stack.last().kind == Kind.GAME) game.move(3) else controller?.seekToNext()
    }

    fun prev() {
        if (stack.last().kind == Kind.GAME) game.move(-3) else controller?.seekToPrevious()
    }

    // ---------------- library ----------------
    fun loadLibrary() {
        viewModelScope.launch {
            scanning = true
            val list = withContext(Dispatchers.IO) { Library.load(getApplication<Application>()) }
            val dirs = list.map { it.dir }.distinct()
            val fresh = dirs.filter { it !in knownDirs }
            if (fresh.isNotEmpty()) {
                // new folders are pre-selected unless they look like ringtones / recordings / chat apps
                scanSel = scanSel + fresh.filter { !Library.DEFAULT_EXCLUDE.containsMatchIn(it) }
                knownDirs = knownDirs + fresh
                prefs.edit()
                    .putStringSet("scan_dirs", HashSet(scanSel))
                    .putStringSet("known_dirs", HashSet(knownDirs))
                    .apply()
            }
            allTracks = list
            scanning = false
        }
    }

    private fun setScan(sel: Set<String>) {
        scanSel = sel
        prefs.edit().putStringSet("scan_dirs", HashSet(sel)).apply()
    }

    private fun toggleDir(dir: String) {
        setScan(if (dir in scanSel) scanSel - dir else scanSel + dir)
    }

    private fun finishSetup() {
        prefs.edit().putBoolean("setup_done", true).apply()
        navDir = 1
        stack.clear()
        stack.add(mainPage())
    }

    // ---------------- stats / rating / On-The-Go ----------------
    private fun updateStat(id: Long, f: (Stat) -> Stat) {
        val s = f(stats[id] ?: Stat(0, 0L, 0))
        stats = stats + (id to s)
        viewModelScope.launch(Dispatchers.IO) { db.save(id, s) }
    }

    /** A play counts once the track has been heard for 30 s (or half of it, for short tracks). */
    private fun countPlay() {
        val n = now ?: return
        if (n.mediaId < 0L) return
        if (positionMs < 1500L) {
            countedId = -1L
            return
        }
        if (n.mediaId != countedId && isPlaying && positionMs >= minOf(30_000L, durationMs / 2)) {
            countedId = n.mediaId
            updateStat(n.mediaId) { it.copy(plays = it.plays + 1, last = System.currentTimeMillis()) }
        }
    }

    private fun rate(delta: Int) {
        val id = now?.mediaId ?: return
        if (id < 0L) return
        updateStat(id) { it.copy(rating = (it.rating + delta).coerceIn(0, 5)) }
    }

    private fun addOtg(t: Track) {
        if (t.id in otg) return
        otg = otg + t.id
        prefs.edit().putString("otg", otg.joinToString(",")).apply()
        Toast.makeText(getApplication<Application>(), tr("Added to On-The-Go"), Toast.LENGTH_SHORT).show()
    }

    private fun clearOtg() {
        otg = emptyList()
        prefs.edit().putString("otg", "").apply()
    }

    private fun scrollLyrics(dir: Int) {
        val ly = lyrics ?: return
        if (ly.lines.isEmpty()) return
        val manual = SystemClock.uptimeMillis() < lyricManualUntil
        val base = if (manual || ly.times == null) lyricScroll else (ly.activeIndex(positionMs) - 1).coerceAtLeast(0)
        lyricScroll = (base + dir).coerceIn(0, ly.lines.lastIndex)
        lyricManualUntil = SystemClock.uptimeMillis() + 5000L
    }

    // ---------------- playback ----------------
    private fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else if (c.mediaItemCount > 0) {
            c.play()
        } else if (tracks.isNotEmpty()) {
            playQueue(tracks.shuffled(), 0, openNowPlaying = false)
        }
    }

    private fun playQueue(list: List<Track>, start: Int, openNowPlaying: Boolean = true) {
        val c = controller ?: return
        if (list.isEmpty()) return
        c.setMediaItems(list.map { it.toItem() }, start, 0L)
        c.prepare()
        c.play()
        if (openNowPlaying && stack.last().kind != Kind.NOW) push(Page("Now Playing", Kind.NOW))
    }

    private fun Track.toItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(
                    ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId),
                )
                .build(),
        )
        .build()

    private fun seekBy(deltaMs: Long) {
        val c = controller ?: return
        val dur = if (c.duration == C.TIME_UNSET) 0L else c.duration
        val target = (c.currentPosition + deltaMs).coerceIn(0L, dur)
        c.seekTo(target)
        positionMs = target
    }

    private fun readVolume() {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    private fun changeVolume(dir: Int) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val v = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) + dir).coerceIn(0, max)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
        volume = v.toFloat() / max
        volumeVisible = true
        volumeJob?.cancel()
        volumeJob = viewModelScope.launch {
            delay(1500)
            volumeVisible = false
        }
    }

    private fun connect() {
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        refresh()
                    }
                })
                controller = c
                sendEq()
                refresh()
            } catch (e: Exception) {
                controller = null
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun refresh() {
        val c = controller ?: return
        isPlaying = c.isPlaying
        repeatMode = c.repeatMode
        shuffle = c.shuffleModeEnabled
        val mi = c.currentMediaItem
        val np = if (mi == null) null else NowPlaying(
            mediaId = mi.mediaId.toLongOrNull() ?: -1L,
            title = mi.mediaMetadata.title?.toString() ?: "Unknown",
            artist = mi.mediaMetadata.artist?.toString() ?: "Unknown Artist",
            album = mi.mediaMetadata.albumTitle?.toString() ?: "Unknown Album",
            index = c.currentMediaItemIndex + 1,
            count = c.mediaItemCount,
        )
        now = np
        if (np == null) {
            lyricsFor = -1L
            lyrics = null
        } else if (np.mediaId != lyricsFor && np.mediaId >= 0L) {
            // new track: read the lyrics embedded in its tags
            val id = np.mediaId
            lyricsFor = id
            lyrics = null
            lyricScroll = 0
            lyricManualUntil = 0L
            viewModelScope.launch {
                val ly = withContext(Dispatchers.IO) {
                    LyricsReader.read(
                        getApplication<Application>(),
                        ContentUris.withAppendedId(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id),
                    )
                }
                if (lyricsFor == id) lyrics = ly
            }
        }
    }

    override fun onCleared() {
        controller?.release()
        controller = null
        sfx.release()
        db.close()
        super.onCleared()
    }

    // ---------------- navigation / menus ----------------
    private fun push(p: Page) {
        navDir = 1
        stack.add(p)
    }

    private fun pop() {
        if (stack.size > 1) {
            navDir = -1
            npMode = NpMode.NORMAL
            stack.removeAt(stack.lastIndex)
        }
    }

    /** Pre-select (and scroll to) the current choice when a picker list opens. */
    private fun withSelection(p: Page, index: Int): Page {
        p.selected = index
        p.top = (index - visibleRows + 1).coerceAtLeast(0)
        return p
    }

    private fun emptyItems(key: String = "No music found") = listOf(Item(tr(key), chevron = false) {})

    private fun mainPage() = Page("Menu", pane = true) {
        listOf(
            Item(tr("Music")) { push(musicPage()) },
            Item(tr("Settings")) { push(settingsPage()) },
            Item(tr("Shuffle Songs")) {
                if (tracks.isNotEmpty()) playQueue(tracks.shuffled(), 0)
            },
            Item(tr("Now Playing")) {
                if (stack.last().kind != Kind.NOW) push(Page("Now Playing", Kind.NOW))
            },
        )
    }

    private fun musicPage() = Page("Music", needsMusic = true) {
        listOf(
            Item(tr("Cover Flow")) { push(Page("Cover Flow", Kind.COVER, needsMusic = true) { coverItems() }) },
            Item(tr("Playlists")) { push(playlistsPage()) },
            Item(tr("Artists")) { push(artistsPage()) },
            Item(tr("Albums")) { push(albumsPage()) },
            Item(tr("Songs")) { push(songsPage("Songs", tracks)) },
        )
    }

    private fun coverItems(): List<Item> =
        albums.map { a -> Item(a.name) { push(songsPage(a.name, a.tracks)) } }

    private fun listPage(title: String, needsMusic: Boolean, listFn: () -> List<Track>) =
        Page(title, needsMusic = needsMusic) {
            val list = listFn()
            if (list.isEmpty()) emptyItems(if (needsMusic) "No music found" else "Empty")
            else list.mapIndexed { i, t -> Item(t.title, chevron = false, track = t) { playQueue(list, i) } }
        }

    private fun songsPage(title: String, list: List<Track>) = listPage(title, true) { list }

    private fun playlistsPage() = Page("Playlists", needsMusic = true) {
        listOf(
            Item(tr("Recently Played")) { push(listPage("Recently Played", false) { recentList() }) },
            Item(tr("Most Played")) { push(listPage("Most Played", false) { mostList() }) },
            Item(tr("Top Rated")) { push(listPage("Top Rated", false) { ratedList() }) },
            Item(tr("On-The-Go")) { push(otgPage()) },
        )
    }

    private fun recentList(): List<Track> =
        tracks.filter { (stats[it.id]?.last ?: 0L) > 0L }
            .sortedByDescending { stats[it.id]?.last ?: 0L }
            .take(25)

    private fun mostList(): List<Track> =
        tracks.filter { (stats[it.id]?.plays ?: 0) > 0 }
            .sortedByDescending { stats[it.id]?.plays ?: 0 }
            .take(25)

    private fun ratedList(): List<Track> =
        tracks.filter { (stats[it.id]?.rating ?: 0) >= 4 }
            .sortedWith(
                compareByDescending<Track> { stats[it.id]?.rating ?: 0 }
                    .thenByDescending { stats[it.id]?.plays ?: 0 },
            )

    private fun otgPage() = Page("On-The-Go") {
        val list = otg.mapNotNull { byId[it] }
        if (list.isEmpty()) {
            emptyItems("Empty")
        } else {
            list.mapIndexed { i, t -> Item(t.title, chevron = false, track = t) { playQueue(list, i) } } +
                Item(tr("Clear Playlist"), chevron = false) { clearOtg() }
        }
    }

    private fun artistsPage() = Page("Artists", needsMusic = true) {
        val groups = tracks.groupBy { it.artist }
            .toSortedMap(Comparator<String> { a, b -> collator.compare(a, b) })
            .entries.toList()
        if (groups.isEmpty()) emptyItems()
        else groups.map { g -> Item(g.key) { push(songsPage(g.key, g.value)) } }
    }

    private fun albumsPage() = Page("Albums", needsMusic = true) {
        val list = albums
        if (list.isEmpty()) emptyItems()
        else list.map { a -> Item(a.name) { push(songsPage(a.name, a.tracks)) } }
    }

    private fun scanPage() = Page("Scan Folders") {
        val dirs = allTracks.map { it.dir }.distinct().sortedWith(Comparator<String> { a, b -> collator.compare(a, b) })
        if (dirs.isEmpty()) emptyItems()
        else listOf(
            Item(tr("Select all"), chevron = false) { setScan(dirs.toSet()) },
            Item(tr("Select none"), chevron = false) { setScan(emptySet()) },
        ) + dirs.map { d ->
            Item(d.removePrefix("/storage/emulated/0"), chevron = false, badge = d in scanSel) { toggleDir(d) }
        }
    }

    private fun modelsPage() = Page("Model") {
        MODELS.mapIndexed { i, m ->
            Item(m.name, chevron = false, badge = if (i == modelIndex) true else null) {
                setModel(i)
                pop()
            }
        }
    }

    private fun colorsPage() = Page("Color") {
        model.colors.mapIndexed { i, c ->
            Item(c.name, chevron = false, badge = if (i == colorIndex) true else null) {
                setColor(i)
                pop()
            }
        }
    }

    private fun animPage() = Page("Animation") {
        ANIM_NAMES.mapIndexed { i, n ->
            Item(tr(n), chevron = false, badge = if (i == animIndex) true else null) { setAnim(i) }
        }
    }

    private fun langPage() = Page("Language") {
        listOf(
            Item("English", chevron = false, badge = if (lang == "en") true else null) {
                setLang("en")
                pop()
            },
            Item("Tiếng Việt", chevron = false, badge = if (lang == "vi") true else null) {
                setLang("vi")
                pop()
            },
        )
    }

    private fun eqPage() = Page("Equalizer") {
        EQ_PRESETS.mapIndexed { i, n ->
            Item(tr(n), chevron = false, badge = if (i == eqIndex) true else null) { setEq(i) }
        }
    }

    private fun sleepPage() = Page("Sleep Timer") {
        SLEEP_OPTIONS.map { m ->
            Item(if (m == 0) tr("Off") else minLabel(m), chevron = false, badge = if (m == sleepMin) true else null) {
                setSleep(m)
            }
        }
    }

    private fun langItem() = Item(tr("Language"), if (lang == "vi") "Tiếng Việt" else "English") {
        push(withSelection(langPage(), if (lang == "vi") 1 else 0))
    }

    /** Items shared by the first-start Setup and by Settings. */
    private fun commonItems(): List<Item> = listOf(
        Item(tr("Model"), model.name) { push(withSelection(modelsPage(), modelIndex)) },
        Item(tr("Color"), color.name) { push(withSelection(colorsPage(), colorIndex)) },
        Item(tr("Animation"), tr(ANIM_NAMES[animIndex])) { push(withSelection(animPage(), animIndex)) },
        Item(tr("Clicker"), tr(if (clickSound) "On" else "Off"), false) {
            clickSound = !clickSound
            prefs.edit().putBoolean("click", clickSound).apply()
        },
        Item(tr("Scan Folders"), scanSel.size.toString()) { push(scanPage()) },
    )

    /** First start: everything in one place, then "Start listening". */
    private fun setupPage() = Page("Setup") {
        listOf(langItem()) + commonItems() + Item(tr("Start listening"), chevron = false) { finishSetup() }
    }

    private fun settingsPage() = Page("Settings") {
        listOf(langItem()) + commonItems() + listOf(
            Item(tr("Equalizer"), tr(EQ_PRESETS[eqIndex])) { push(withSelection(eqPage(), eqIndex)) },
            Item(tr("Sleep Timer"), if (sleepMin == 0) tr("Off") else minLabel(sleepMin)) {
                push(withSelection(sleepPage(), SLEEP_OPTIONS.indexOf(sleepMin).coerceAtLeast(0)))
            },
            Item(
                tr("Repeat"),
                tr(
                    when (repeatMode) {
                        Player.REPEAT_MODE_ONE -> "One"
                        Player.REPEAT_MODE_ALL -> "All"
                        else -> "Off"
                    },
                ),
                false,
            ) {
                repeatMode = when (repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                controller?.repeatMode = repeatMode
            },
            Item(tr("Shuffle"), tr(if (shuffle) "On" else "Off"), false) {
                shuffle = !shuffle
                controller?.shuffleModeEnabled = shuffle
            },
            Item(tr("Rescan Library"), chevron = false) { loadLibrary() },
            Item(tr("About")) { push(Page("About", Kind.ABOUT)) },
        )
    }

    private fun creditsPage() = Page("Credits") {
        listOf(
            Item("Developer", "baos", false) {},
            Item("thank you for using", chevron = false) {},
            Item("our shit apps ;)", chevron = false) {},
            Item(tr("Open source libraries"), chevron = false) {},
        ) + LIBRARIES.map { lib -> Item(lib.first, lib.second, false) {} }
    }
}

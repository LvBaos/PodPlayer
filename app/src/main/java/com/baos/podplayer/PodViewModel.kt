package com.baos.podplayer

import android.app.Application
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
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
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val APP_VERSION = "0.9.0"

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

enum class Kind { MENU, NOW, COVER, ABOUT, GAME }

class Item(
    val label: String,
    val value: String? = null,
    val chevron: Boolean = true,
    val badge: Boolean? = null,   // true = green check, false = red cross
    val onSelect: () -> Unit,
)

class Page(
    val title: String,
    val kind: Kind = Kind.MENU,
    val pane: Boolean = false,   // show the album-art pane next to this menu (main menu only)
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
    val sfx = Sfx(app)
    val game = BreakoutGame()

    // ---- look ----
    var modelIndex by mutableIntStateOf(prefs.getInt("model", 8).coerceIn(0, MODELS.lastIndex))
        private set
    var colorIndex by mutableIntStateOf(prefs.getInt("color", 1))
        private set
    var clickSound by mutableStateOf(prefs.getBoolean("click", true))
    var animIndex by mutableIntStateOf(prefs.getInt("anim", 2).coerceIn(0, ANIM_NAMES.lastIndex))
        private set

    val model: IpodModel get() = MODELS[modelIndex]
    val color: ModelColor get() = model.colors[colorIndex.coerceIn(0, model.colors.lastIndex)]

    /** Duration in ms for an animation whose "Normal" length is [base]. */
    fun animMs(base: Int): Int = (base * ANIM_SCALES[animIndex]).toInt()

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
    val albums: List<Album> by derivedStateOf {
        tracks.groupBy { it.album }
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)
            .map { (name, list) ->
                val sorted = list.sortedBy { it.trackNo }
                Album(name, sorted.first().artist, sorted)
            }
    }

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
    var scrubbing by mutableStateOf(false)
        private set
    var volume by mutableFloatStateOf(0f)
        private set
    var volumeVisible by mutableStateOf(false)
        private set

    var visibleRows = 7
    private var lastRotateAt = 0L
    val stack = mutableStateListOf<Page>()

    init {
        stack.add(if (prefs.getBoolean("setup_done", false)) mainPage() else setupPage())
        readVolume()
        connect()
        viewModelScope.launch {
            while (true) {
                controller?.let { c ->
                    positionMs = c.currentPosition
                    durationMs = if (c.duration == C.TIME_UNSET) 0L else c.duration
                }
                delay(400)
            }
        }
    }

    // ---------------- look settings ----------------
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

    // ---------------- wheel input ----------------
    fun rotate(dir: Int) {
        val p = stack.last()
        when (p.kind) {
            Kind.NOW -> if (scrubbing) seekBy(dir * 5000L) else changeVolume(dir)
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
            Kind.NOW -> scrubbing = !scrubbing
            Kind.GAME -> game.action()
            Kind.ABOUT -> Unit
            else -> p.items.getOrNull(p.selected)?.let { it.onSelect() }
        }
    }

    /** Secret: holding the center button on the About page opens Breakout. */
    fun canHold(): Boolean = stack.last().kind == Kind.ABOUT

    fun centerHold() {
        if (stack.last().kind == Kind.ABOUT) {
            game.reset()
            push(Page("Breakout", Kind.GAME))
        }
    }

    fun canHoldMenu(): Boolean = stack.last().kind == Kind.ABOUT

    /** Secret: holding MENU on the About page opens the credits. */
    fun menuHold() {
        if (stack.last().kind == Kind.ABOUT) push(creditsPage())
    }

    fun menuBtn() {
        if (scrubbing) scrubbing = false else pop()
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
            val list = withContext(Dispatchers.IO) { Library.load(getApplication()) }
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
        now = if (mi == null) null else NowPlaying(
            mediaId = mi.mediaId.toLongOrNull() ?: -1L,
            title = mi.mediaMetadata.title?.toString() ?: "Unknown",
            artist = mi.mediaMetadata.artist?.toString() ?: "Unknown Artist",
            album = mi.mediaMetadata.albumTitle?.toString() ?: "Unknown Album",
            index = c.currentMediaItemIndex + 1,
            count = c.mediaItemCount,
        )
    }

    override fun onCleared() {
        controller?.release()
        controller = null
        sfx.release()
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
            stack.removeAt(stack.lastIndex)
        }
    }

    /** Pre-select (and scroll to) the current choice when a picker list opens. */
    private fun withSelection(p: Page, index: Int): Page {
        p.selected = index
        p.top = (index - visibleRows + 1).coerceAtLeast(0)
        return p
    }

    private fun emptyItems() = listOf(Item("No music found", chevron = false) {})

    private fun mainPage() = Page("Menu", pane = true) {
        listOf(
            Item("Music") { push(musicPage()) },
            Item("Settings") { push(settingsPage()) },
            Item("Shuffle Songs") {
                if (tracks.isNotEmpty()) playQueue(tracks.shuffled(), 0)
            },
            Item("Now Playing") {
                if (stack.last().kind != Kind.NOW) push(Page("Now Playing", Kind.NOW))
            },
        )
    }

    private fun musicPage() = Page("Music") {
        listOf(
            Item("Cover Flow") { push(Page("Cover Flow", Kind.COVER) { coverItems() }) },
            Item("Artists") { push(artistsPage()) },
            Item("Albums") { push(albumsPage()) },
            Item("Songs") { push(songsPage("Songs", tracks)) },
        )
    }

    private fun coverItems(): List<Item> =
        albums.map { a -> Item(a.name) { push(songsPage(a.name, a.tracks)) } }

    private fun songsPage(title: String, list: List<Track>) = Page(title) {
        if (list.isEmpty()) emptyItems()
        else list.mapIndexed { i, t -> Item(t.title, chevron = false) { playQueue(list, i) } }
    }

    private fun artistsPage() = Page("Artists") {
        val groups = tracks.groupBy { it.artist }.toSortedMap(String.CASE_INSENSITIVE_ORDER).entries.toList()
        if (groups.isEmpty()) emptyItems()
        else groups.map { g -> Item(g.key) { push(songsPage(g.key, g.value)) } }
    }

    private fun albumsPage() = Page("Albums") {
        val list = albums
        if (list.isEmpty()) emptyItems()
        else list.map { a -> Item(a.name) { push(songsPage(a.name, a.tracks)) } }
    }

    private fun scanPage() = Page("Scan Folders") {
        val dirs = allTracks.map { it.dir }.distinct().sorted()
        if (dirs.isEmpty()) emptyItems()
        else listOf(
            Item("Select all", chevron = false) { setScan(dirs.toSet()) },
            Item("Select none", chevron = false) { setScan(emptySet()) },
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
            Item(n, chevron = false, badge = if (i == animIndex) true else null) { setAnim(i) }
        }
    }

    /** Items shared by the first-start Setup and by Settings. */
    private fun commonItems(): List<Item> = listOf(
        Item("Model", model.name) { push(withSelection(modelsPage(), modelIndex)) },
        Item("Color", color.name) { push(withSelection(colorsPage(), colorIndex)) },
        Item("Animation", ANIM_NAMES[animIndex]) { push(withSelection(animPage(), animIndex)) },
        Item("Clicker", if (clickSound) "On" else "Off", false) {
            clickSound = !clickSound
            prefs.edit().putBoolean("click", clickSound).apply()
        },
        Item("Scan Folders", scanSel.size.toString()) { push(scanPage()) },
    )

    /** First start: everything in one place, then "Start listening". */
    private fun setupPage() = Page("Setup") {
        commonItems() + Item("Start listening", chevron = false) { finishSetup() }
    }

    private fun settingsPage() = Page("Settings") {
        commonItems() + listOf(
            Item(
                "Repeat",
                when (repeatMode) {
                    Player.REPEAT_MODE_ONE -> "One"
                    Player.REPEAT_MODE_ALL -> "All"
                    else -> "Off"
                },
                false,
            ) {
                repeatMode = when (repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                controller?.repeatMode = repeatMode
            },
            Item("Shuffle", if (shuffle) "On" else "Off", false) {
                shuffle = !shuffle
                controller?.shuffleModeEnabled = shuffle
            },
            Item("Rescan Library", chevron = false) { loadLibrary() },
            Item("About") { push(Page("About", Kind.ABOUT)) },
        )
    }

    private fun creditsPage() = Page("Credits") {
        listOf(
            Item("Developer", "baos", false) {},
            Item("thank you for using", chevron = false) {},
            Item("our shit apps ;)", chevron = false) {},
            Item("Open source libraries", chevron = false) {},
        ) + LIBRARIES.map { lib -> Item(lib.first, lib.second, false) {} }
    }
}

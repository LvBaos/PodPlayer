package io.github.podplayer

import android.app.Application
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.media.AudioManager
import android.net.Uri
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

enum class Kind { MENU, NOW, COVER }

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

    // ---- look ----
    var modelIndex by mutableIntStateOf(prefs.getInt("model", 8).coerceIn(0, MODELS.lastIndex))
        private set
    var colorIndex by mutableIntStateOf(prefs.getInt("color", 1))
        private set
    var clickSound by mutableStateOf(prefs.getBoolean("click", true))

    val model: IpodModel get() = MODELS[modelIndex]
    val color: ModelColor get() = model.colors[colorIndex.coerceIn(0, model.colors.lastIndex)]

    // ---- library ----
    var allTracks by mutableStateOf<List<Track>>(emptyList())
        private set
    var excluded by mutableStateOf<Set<String>>(prefs.getStringSet("excluded", emptySet())?.toSet() ?: emptySet())
        private set
    var scanning by mutableStateOf(true)
        private set

    val tracks: List<Track> by derivedStateOf { allTracks.filter { it.dir !in excluded } }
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
    val stack = mutableStateListOf<Page>()

    init {
        stack.add(mainPage())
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

    // ---------------- model switching ----------------
    fun setModel(i: Int) {
        modelIndex = (i + MODELS.size) % MODELS.size
        colorIndex = 0
        prefs.edit().putInt("model", modelIndex).putInt("color", 0).apply()
        if (model.screen == null && now == null && tracks.isNotEmpty()) {
            playQueue(tracks.shuffled(), 0, openNowPlaying = false)
        }
    }

    fun nextModel() = setModel(modelIndex + 1)
    fun prevModel() = setModel(modelIndex - 1)

    fun nextColor() {
        colorIndex = (colorIndex + 1) % model.colors.size
        prefs.edit().putInt("color", colorIndex).apply()
    }

    // ---------------- wheel input ----------------
    fun rotate(dir: Int) {
        val p = stack.last()
        when {
            model.screen == null -> changeVolume(dir)
            p.kind == Kind.NOW -> if (scrubbing) seekBy(dir * 5000L) else changeVolume(dir)
            else -> {
                val n = p.items.size
                if (n > 0) {
                    p.selected = (p.selected + dir).coerceIn(0, n - 1)
                    if (p.selected < p.top) p.top = p.selected
                    else if (p.selected >= p.top + visibleRows) p.top = p.selected - visibleRows + 1
                }
            }
        }
    }

    fun center() {
        if (model.screen == null) {
            togglePlay()
            return
        }
        val p = stack.last()
        if (p.kind == Kind.NOW) {
            scrubbing = !scrubbing
        } else {
            p.items.getOrNull(p.selected)?.let { it.onSelect() }
        }
    }

    fun menuBtn() {
        when {
            model.screen == null -> changeVolume(1)
            scrubbing -> scrubbing = false
            else -> pop()
        }
    }

    fun playZone() {
        if (model.screen == null) changeVolume(-1) else togglePlay()
    }

    fun next() {
        controller?.seekToNext()
    }

    fun prev() {
        controller?.seekToPrevious()
    }

    // ---------------- library ----------------
    fun loadLibrary() {
        viewModelScope.launch {
            scanning = true
            val list = withContext(Dispatchers.IO) { Library.load(getApplication()) }
            if (!prefs.getBoolean("excl_init", false)) {
                val auto = list.map { it.dir }.distinct()
                    .filter { Library.DEFAULT_EXCLUDE.containsMatchIn(it) }
                excluded = excluded + auto
                prefs.edit()
                    .putStringSet("excluded", HashSet(excluded))
                    .putBoolean("excl_init", true)
                    .apply()
            }
            allTracks = list
            scanning = false
        }
    }

    private fun toggleDir(dir: String) {
        excluded = if (dir in excluded) excluded - dir else excluded + dir
        prefs.edit().putStringSet("excluded", HashSet(excluded)).apply()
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
        stack.add(p)
    }

    private fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    private fun emptyItems() = listOf(Item("No music found", chevron = false) {})

    private fun mainPage() = Page("Menu") {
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
            Item("Cover Flow") { push(coverFlowPage()) },
            Item("Artists") { push(artistsPage()) },
            Item("Albums") { push(albumsPage()) },
            Item("Songs") { push(songsPage("Songs", tracks)) },
        )
    }

    private fun coverFlowPage() = Page("Cover Flow", Kind.COVER) {
        albums.map { a -> Item(a.name) { push(songsPage(a.name, a.tracks)) } }
    }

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

    private fun excludePage() = Page("Exclude Directories") {
        val dirs = allTracks.map { it.dir }.distinct().sorted()
        if (dirs.isEmpty()) emptyItems()
        else dirs.map { d ->
            Item(d.removePrefix("/storage/emulated/0"), chevron = false, badge = d !in excluded) { toggleDir(d) }
        }
    }

    private fun settingsPage() = Page("Settings") {
        listOf(
            Item("Model", model.name, false) { nextModel() },
            Item("Color", color.name, false) { nextColor() },
            Item("Clicker", if (clickSound) "On" else "Off", false) {
                clickSound = !clickSound
                prefs.edit().putBoolean("click", clickSound).apply()
            },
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
            Item("Exclude Directories") { push(excludePage()) },
            Item("Rescan Library", chevron = false) { loadLibrary() },
            Item("About") { push(aboutPage()) },
        )
    }

    private fun aboutPage() = Page("About") {
        listOf(
            Item("PodPlayer 0.5.0", chevron = false) {},
            Item("Open source - MIT", chevron = false) {},
            Item("Fan project, not made by Apple", chevron = false) {},
        )
    }
}

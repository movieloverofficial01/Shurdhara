package com.surdhara

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Mute = Color(0xFFAAAAAA)
private val MiniBg = Color(0xFF212121)
private val Red = Color(0xFFFF0033)
private val artCache = LruCache<String, ImageBitmap>(80)

class Song(val id: Long, val title: String, val artist: String, val album: String, val uri: Uri)
class Album(val name: String, val artist: String, val songs: List<Song>)

class Now(
    val playing: Boolean = false, val title: String = "", val artist: String = "",
    val id: String = "", val shuffle: Boolean = false, val repeat: Boolean = false,
)

fun snap(p: Player?) = if (p == null) Now() else Now(
    p.isPlaying, p.mediaMetadata.title?.toString() ?: "", p.mediaMetadata.artist?.toString() ?: "",
    p.currentMediaItem?.mediaId ?: "", p.shuffleModeEnabled, p.repeatMode == Player.REPEAT_MODE_ONE,
)

fun loadSongs(ctx: Context): List<Song> {
    val out = mutableListOf<Song>()
    val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM)
    ctx.contentResolver.query(uri, cols, "${MediaStore.Audio.Media.IS_MUSIC}!=0", null, "${MediaStore.Audio.Media.TITLE} ASC")?.use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val artist = c.getString(2)?.takeIf { it != "<unknown>" } ?: "অজানা শিল্পী"
            out += Song(id, c.getString(1) ?: "গান", artist, c.getString(3) ?: "অজানা অ্যালবাম", ContentUris.withAppendedId(uri, id))
        }
    }
    return out
}

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        future.addListener({ controller = future.get() }, ContextCompat.getMainExecutor(this))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, background = Color.Black, surface = Color.Black)) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) { App(controller) }
            }
        }
    }

    override fun onDestroy() {
        controller?.release()
        super.onDestroy()
    }
}

@Composable
fun App(player: Player?) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("surdhara", Context.MODE_PRIVATE) }
    var songs by remember { mutableStateOf(listOf<Song>()) }
    var liked by remember { mutableStateOf(prefs.getStringSet("liked", emptySet())!!.toSet()) }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var full by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(snap(player)) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }

    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) songs = loadSongs(ctx) }
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED) songs = loadSongs(ctx) else launcher.launch(perm)
    }
    DisposableEffect(player) {
        val l = object : Player.Listener { override fun onEvents(p: Player, e: Player.Events) { now = snap(p) } }
        player?.addListener(l); now = snap(player)
        onDispose { player?.removeListener(l) }
    }
    LaunchedEffect(player) {
        while (true) { pos = player?.currentPosition ?: 0L; dur = (player?.duration ?: 0L).coerceAtLeast(0L); delay(500) }
    }

    fun play(list: List<Song>, index: Int) {
        val p = player ?: return
        p.setMediaItems(list.map {
            MediaItem.Builder().setMediaId(it.id.toString()).setUri(it.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).setArtist(it.artist).build()).build()
        }, index, 0L)
        p.prepare(); p.play()
    }
    fun like(s: Song) {
        liked = if (s.id.toString() in liked) liked - s.id.toString() else liked + s.id.toString()
        prefs.edit().putStringSet("liked", liked).apply()
    }
    fun toggle() { if (now.playing) player?.pause() else player?.play() }

    val cur = songs.find { it.id.toString() == now.id }
    val names = listOf("হোম", "খুঁজুন", "লাইব্রেরি")

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3A2B4D), Color.Black), endY = 1000f)))
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> Home(songs, liked, now.id, { l, i -> player?.shuffleModeEnabled = false; play(l, i) }) { l ->
                    player?.shuffleModeEnabled = true; play(l, l.indices.random())
                }
                1 -> Column {
                    Text("খুঁজুন", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 14.dp, 16.dp, 6.dp))
                    OutlinedTextField(query, { query = it }, placeholder = { Text("গান বা শিল্পীর নাম লিখুন") },
                        singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    val r = songs.filter { query.isNotBlank() && "${it.title} ${it.artist}".contains(query, true) }
                    SongList(r, liked, now.id, { play(r, it) }) { like(it) }
                }
                else -> Column {
                    Text("লাইব্রেরি", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 14.dp, 16.dp, 6.dp))
                    SongList(songs, liked, now.id, { play(songs, it) }) { like(it) }
                }
            }
        }
        if (now.title.isNotEmpty()) Column(Modifier.fillMaxWidth().background(MiniBg).clickable { full = true }) {
            Row(Modifier.padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(cur?.uri, now.title, Modifier.size(56.dp), 4.dp)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(now.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(now.artist, fontSize = 15.sp, color = Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PlayPause(now.playing, 30.dp) { toggle() }
            }
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                Box(Modifier.fillMaxWidth(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(Color.White))
            }
        }
        NavigationBar(containerColor = Color.Black) {
            listOf(Icons.Filled.Home, Icons.Filled.Search, Icons.Filled.Favorite).forEachIndexed { i, ic ->
                NavigationBarItem(tab == i, { tab = i }, icon = { Icon(ic, null) }, label = { Text(names[i]) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent, unselectedIconColor = Mute, unselectedTextColor = Mute))
            }
        }
    }

    if (full) Column(Modifier.fillMaxSize().background(Color(0xFF121212)).systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("⌄", fontSize = 30.sp, color = Mute, modifier = Modifier.align(Alignment.Start).clickable { full = false })
        Spacer(Modifier.height(16.dp))
        Art(cur?.uri, now.title, Modifier.fillMaxWidth().aspectRatio(1f), 8.dp)
        Spacer(Modifier.height(24.dp))
        Text(now.title, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now.artist, color = Mute)
        Slider(if (dur > 0) pos.toFloat() / dur else 0f, { player?.seekTo((it * dur).toLong()) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmt(pos), fontSize = 13.sp, color = Mute); Text(fmt(dur), fontSize = 13.sp, color = Mute)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Ctl("⇄", if (now.shuffle) Color.White else Mute) { player?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
            Ctl("⏮") { player?.seekToPrevious() }
            Box(Modifier.size(68.dp).clip(CircleShape).background(Color.White), Alignment.Center) {
                PlayPause(now.playing, 30.dp, Color.Black) { toggle() }
            }
            Ctl("⏭") { player?.seekToNext() }
            Ctl("⟳", if (now.repeat) Color.White else Mute) { player?.let { it.repeatMode = if (it.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE } }
        }
    }
}

@Composable
fun Home(songs: List<Song>, liked: Set<String>, nowId: String, onPlay: (List<Song>, Int) -> Unit, onShuffle: (List<Song>) -> Unit) {
    var chip by remember { mutableIntStateOf(0) }
    val base = if (chip == 1) songs.filter { it.id.toString() in liked } else songs
    val albums = remember(base) { base.groupBy { it.album }.map { (n, l) -> Album(n, l.first().artist, l) } }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.padding(16.dp, 14.dp, 16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(Red), Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text("সুরধারা", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(listOf("সব", "পছন্দের", "শাফল")) { i, label ->
                    val sel = i == chip && i < 2
                    Text(label, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = if (sel) Color.Black else Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) Color.White else Color(0x33FFFFFF))
                            .clickable { if (i == 2) { if (songs.isNotEmpty()) onShuffle(songs) } else chip = i }
                            .padding(horizontal = 20.dp, vertical = 12.dp))
                }
            }
        }
        if (base.isEmpty()) item {
            Text(if (songs.isEmpty()) "ফোনে কোনো গান পাওয়া যায়নি। গান কপি করে অ্যাপ আবার খুলুন।" else "কোনো গানে ♥ দিলে এখানে দেখা যাবে।",
                color = Mute, modifier = Modifier.padding(24.dp))
        } else {
            item { Section("আপনার জন্য অ্যালবাম") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(albums) { a ->
                        Card(a.songs.first().uri, a.name, "অ্যালবাম • ${a.artist}", false) { onPlay(a.songs, 0) }
                    }
                }
            }
            item { Section("সব গান") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(base) { i, s -> Card(s.uri, s.title, s.artist, nowId == s.id.toString()) { onPlay(base, i) } }
                }
            }
        }
    }
}

@Composable
fun Section(t: String) = Text(t, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 28.dp, 16.dp, 14.dp))

@Composable
fun Card(uri: Uri, title: String, sub: String, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(160.dp).clickable(onClick = onClick)) {
        Art(uri, title, Modifier.size(160.dp), 6.dp)
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (active) Red else Color.White)
        Text(sub, fontSize = 15.sp, color = Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SongList(list: List<Song>, liked: Set<String>, nowId: String, onPlay: (Int) -> Unit, onLike: (Song) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        itemsIndexed(list) { i, s ->
            Row(Modifier.fillMaxWidth().clickable { onPlay(i) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(s.uri, s.title, Modifier.size(54.dp), 4.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (nowId == s.id.toString()) Red else Color.White)
                    Text(s.artist, fontSize = 13.sp, color = Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("♥", fontSize = 22.sp, color = if (s.id.toString() in liked) Color(0xFFFF6B8B) else Mute,
                    modifier = Modifier.clickable { onLike(s) }.padding(8.dp))
            }
        }
    }
}

@Composable
fun PlayPause(playing: Boolean, size: Dp, tint: Color = Color.White, onClick: () -> Unit) {
    Box(Modifier.size(size + 20.dp).clip(CircleShape).clickable(onClick = onClick), Alignment.Center) {
        if (playing) Row(horizontalArrangement = Arrangement.spacedBy(size / 6)) {
            repeat(2) { Box(Modifier.size(size / 4, size * 0.75f).background(tint)) }
        } else Icon(Icons.Filled.PlayArrow, null, tint = tint, modifier = Modifier.size(size + 6.dp))
    }
}

@Composable
fun Ctl(label: String, tint: Color = Color.White, onClick: () -> Unit) =
    Text(label, fontSize = 26.sp, color = tint, modifier = Modifier.clickable(onClick = onClick).padding(10.dp))

@Composable
fun Art(uri: Uri?, title: String, modifier: Modifier, radius: Dp = 6.dp) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(uri?.let { artCache.get(it.toString()) }, uri) {
        if (uri == null || Build.VERSION.SDK_INT < 29) { value = null; return@produceState }
        value = artCache.get(uri.toString()) ?: withContext(Dispatchers.IO) {
            try {
                ctx.contentResolver.loadThumbnail(uri, Size(400, 400), null).asImageBitmap().also { artCache.put(uri.toString(), it) }
            } catch (e: Exception) { null }
        }
    }
    val h = title.fold(0) { a, c -> (a * 31 + c.code) % 360 }.toFloat()
    Box(modifier.clip(RoundedCornerShape(radius)).background(
        Brush.linearGradient(listOf(Color.hsv(h, .6f, .75f), Color.hsv((h + 50) % 360, .7f, .5f)))), Alignment.Center) {
        val b = bmp
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(title.take(1).ifEmpty { "♪" }, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

fun fmt(ms: Long): String { val s = ms / 1000; return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }

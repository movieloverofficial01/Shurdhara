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
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay

private val Bg = Color(0xFF1A1223)
private val Panel = Color(0xFF251A33)
private val Panel2 = Color(0xFF31234A)
private val Acc = Color(0xFFFFB547)
private val Mute = Color(0xFFA999C4)

class Song(val id: Long, val title: String, val artist: String, val uri: Uri)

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
    val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
    ctx.contentResolver.query(uri, cols, "${MediaStore.Audio.Media.IS_MUSIC}!=0", null, "${MediaStore.Audio.Media.TITLE} ASC")?.use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val artist = c.getString(2)?.takeIf { it != "<unknown>" } ?: "অজানা শিল্পী"
            out += Song(id, c.getString(1) ?: "গান", artist, ContentUris.withAppendedId(uri, id))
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
            MaterialTheme(colorScheme = darkColorScheme(primary = Acc, background = Bg, surface = Panel)) {
                Surface(Modifier.fillMaxSize(), color = Bg) { App(controller) }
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

    val shown = when (tab) {
        1 -> songs.filter { query.isBlank() || "${it.title} ${it.artist}".contains(query, true) }
        2 -> songs.filter { it.id.toString() in liked }
        else -> songs
    }
    val names = listOf("হোম", "খুঁজুন", "লাইব্রেরি")

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Text(names[tab], fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(18.dp, 14.dp, 18.dp, 6.dp))
        if (tab == 1) OutlinedTextField(query, { query = it }, placeholder = { Text("গান বা শিল্পীর নাম লিখুন") },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp))
        if (tab == 0 && songs.isNotEmpty()) Row(Modifier.padding(18.dp, 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ player?.shuffleModeEnabled = true; play(songs, songs.indices.random()) }, colors = ButtonDefaults.buttonColors(containerColor = Acc, contentColor = Color(0xFF2A1700))) { Text("শাফল করে চালান") }
            FilledTonalButton({ player?.shuffleModeEnabled = false; play(songs, 0) }) { Text("ক্রমানুসারে") }
        }
        if (shown.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), Alignment.TopCenter) {
            Text(if (songs.isEmpty()) "ফোনে কোনো গান পাওয়া যায়নি। গান কপি করে অ্যাপ আবার খুলুন।" else "কিছু পাওয়া যায়নি।", color = Mute)
        } else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 18.dp)) {
            items(shown, key = { it.id }) { s ->
                Row(Modifier.fillMaxWidth().clickable { play(shown, shown.indexOf(s)) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(s.title, 50)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (now.id == s.id.toString()) Acc else Color.Unspecified)
                        Text(s.artist, fontSize = 13.sp, color = Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("♥", fontSize = 22.sp, color = if (s.id.toString() in liked) Color(0xFFFF6B8B) else Mute,
                        modifier = Modifier.clickable { like(s) }.padding(8.dp))
                }
            }
        }
        if (now.title.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(12.dp)).background(Panel2)
            .clickable { full = true }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(now.title, 42)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now.artist, fontSize = 13.sp, color = Mute, maxLines = 1)
            }
            Ctl(if (now.playing) "⏸" else "▶") { if (now.playing) player?.pause() else player?.play() }
            Ctl("⏭") { player?.seekToNext() }
        }
        NavigationBar(containerColor = Panel) {
            listOf("⌂", "⌕", "♫").forEachIndexed { i, ic ->
                NavigationBarItem(tab == i, { tab = i }, icon = { Text(ic, fontSize = 22.sp) }, label = { Text(names[i]) })
            }
        }
    }

    if (full) Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("⌄", fontSize = 30.sp, color = Mute, modifier = Modifier.align(Alignment.Start).clickable { full = false })
        Spacer(Modifier.height(16.dp))
        Cover(now.title, 300)
        Spacer(Modifier.height(24.dp))
        Text(now.title, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now.artist, color = Mute)
        Slider(if (dur > 0) pos.toFloat() / dur else 0f, { player?.seekTo((it * dur).toLong()) }, colors = SliderDefaults.colors(thumbColor = Acc, activeTrackColor = Acc))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmt(pos), fontSize = 13.sp, color = Mute); Text(fmt(dur), fontSize = 13.sp, color = Mute)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Ctl("⇄", if (now.shuffle) Acc else Mute) { player?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
            Ctl("⏮") { player?.seekToPrevious() }
            Box(Modifier.size(68.dp).clip(CircleShape).background(Acc).clickable { if (now.playing) player?.pause() else player?.play() }, Alignment.Center) {
                Text(if (now.playing) "⏸" else "▶", fontSize = 28.sp, color = Color(0xFF2A1700))
            }
            Ctl("⏭") { player?.seekToNext() }
            Ctl("⟳", if (now.repeat) Acc else Mute) { player?.let { it.repeatMode = if (it.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE } }
        }
    }
}

@Composable
fun Ctl(label: String, tint: Color = Color.White, onClick: () -> Unit) =
    Text(label, fontSize = 26.sp, color = tint, modifier = Modifier.clickable(onClick = onClick).padding(10.dp))

@Composable
fun Cover(title: String, size: Int) {
    val h = title.fold(0) { a, c -> (a * 31 + c.code) % 360 }.toFloat()
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size / 6).dp)).background(
        Brush.linearGradient(listOf(Color.hsv(h, .6f, .75f), Color.hsv((h + 50) % 360, .7f, .5f)))), Alignment.Center) {
        Text(title.take(1).ifEmpty { "♪" }, fontSize = (size / 2.5).sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

fun fmt(ms: Long): String { val s = ms / 1000; return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }

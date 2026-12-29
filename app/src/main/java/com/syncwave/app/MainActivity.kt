package com.syncwave.app

import android.os.Bundle
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import kotlin.math.*

class MainActivity : ComponentActivity() {
    private val room by viewModels<Room>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App(room) }
    }
}

private val mist = Color(0xFFBDC3DC)
private val sky = Color(0xFF75CCFF)
private val violet = Color(0xFFB6A1FF)
private val card = Color(0xFF191D34)

@Composable private fun Wave() {
    Canvas(Modifier.fillMaxWidth().height(124.dp)) {
        val step = size.width / 49
        repeat(49) { i ->
            val h = size.height * (.035f + .41f * sin(i * PI / 48).toFloat() *
                abs(cos(i * .38f)) * (.55f + .45f * abs(sin(i * 5f))))
            val x = (i+.5f)*step
            drawLine(lerp(violet, sky, i/48f), Offset(x,center.y-h), Offset(x,center.y+h),
                step*.54f, StrokeCap.Round)
        }
    }
}
@Composable private fun Action(label: String, enabled: Boolean = true, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min=54.dp),
        shape = RoundedCornerShape(18.dp)) { Text(label, fontWeight = FontWeight.Bold) }
}
@Composable private fun Field(label: String, value: String, change: (String)->Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
}
@Composable private fun Panel(content: @Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().background(card, RoundedCornerShape(24.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}
private fun qr(text: String): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512)
    return Bitmap.createBitmap(IntArray(512*512) {
        if (matrix[it%512,it/512]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    },512,512,Bitmap.Config.ARGB_8888).asImageBitmap()
}
private fun time(ms: Int) = "%d:%02d".format(ms/60000, ms/1000%60)

@Composable private fun App(r: Room) {
    val accent = if (r.blue) sky else violet
    val addresses = remember(r.screen) { addresses() }
    var input by rememberSaveableInput()
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { input = it; r.open(input, false) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (r.active && r.host && files.isNotEmpty()) {
            val start = r.queue.size
            files.take(50).forEach { r.queue.add(Song(it.lastPathSegment?.substringAfterLast('/') ?: "Local audio", it.toString())) }
            r.select(start)
        }
    }
    fun back() {
        r.nearby.run { if (!r.active) stop() }
        r.screen = if (r.active) "Room" else "Home"
    }
    BackHandler(r.screen !in listOf("Home","Room","Welcome")) { back() }
    val context = androidx.compose.ui.platform.LocalContext.current
    BackHandler(r.screen == "Room") { (context as? ComponentActivity)?.moveTaskToBack(true) }
    LaunchedEffect(Unit) { if (r.screen == "Welcome") { delay(950); r.screen = "Home" } }
    MaterialTheme(colorScheme = darkColorScheme(primary = accent, onPrimary = Color(0xFF17112D),
        surface = card, onSurface = Color.White, onBackground = Color.White)) {
        Crossfade(r.screen, label="Page") { page ->
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF171831),Color(0xFF090D19))))
                .safeDrawingPadding().verticalScroll(rememberScrollState()).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (page !in listOf("Home","Welcome","Room")) TextButton(onClick = { back() }) {
                    Text(if (r.active) "‹  Room" else "‹  Home")
                }
                Text("S Y N C W A V E    /    LOCAL AUDIO", color=sky, fontSize=12.sp, fontWeight=FontWeight.Bold)
                Text(when(page) {
                    "Home","Welcome" -> "SyncWave"
                    "Room" -> r.roomName
                    "Playing" -> "Now playing"
                    else -> page
                }, fontSize=34.sp, fontWeight=FontWeight.Bold)
                if (r.status.isNotBlank()) Text(r.status, color=mist)
                when(page) {
                    "Welcome","Home" -> {
                        Text("Multiple Phones. One Speaker.", color=mist, fontSize=19.sp)
                        Wave()
                        if (page == "Home") {
                            Action("Create room") { r.screen="Create room" }
                            Action("Join room") { r.nearby.browse(); r.screen="Join room" }
                            Text(addresses.joinToString().ifBlank { "Connect to Wi-Fi or start a hotspot" }, color=mist)
                            TextButton(onClick={ r.screen="Settings" }) { Text("Settings") }
                        }
                    }
                    "Create room" -> {
                        Field("Display name",r.name) { r.name=it.take(32) }
                        Field("Room name",r.roomName) { r.roomName=it.take(40) }
                        Text("Connect friends to the same Wi-Fi or hotspot. Choose its local address.",color=mist)
                        addresses.forEach { ip -> Action("Start room  ·  $ip") { r.open(ip,true) } }
                        if (addresses.isEmpty()) Text("No private IPv4 address. Connect and reopen this page.")
                    }
                    "Join room" -> {
                        Field("Display name",r.name) { r.name=it.take(32) }
                        Text("Camera access is used only to read an invite.",color=mist)
                        Action("Scan QR code") { scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)) }
                        Text("Nearby rooms",color=accent)
                        r.nearby.rooms.forEach { (name,address) ->
                            TextButton(onClick={ input=address }) { Text("$name  ·  ${address.dropLast(1)}") }
                        }
                        Text("Select a room and append its private key, or paste the whole invite.",color=mist)
                        Field("IP:port:key",input) { input=it.take(128) }
                        Action("Connect",input.isNotBlank()) { r.open(input,false) }
                    }
                    "Room" -> {
                        if (r.host && r.invite.isNotEmpty()) {
                            Panel {
                                Text("Host   ·   Room ${r.invite.substringAfterLast(':').take(6)}", color=accent)
                                Image(remember(r.invite){ qr(r.invite) }, "Private invite", Modifier.size(190.dp).align(Alignment.CenterHorizontally))
                                SelectionContainer { Text(r.invite, fontSize=14.sp) }
                                Text("Share privately with up to four friends.",color=mist)
                            }
                        }
                        Panel { Text("Devices",color=sky); Text(r.participants.ifBlank { "Waiting for connection" }) }
                        if (r.host) Action("Select music") { r.screen="Library" }
                        Action("Now playing") { r.screen="Playing" }
                        Action("Synchronization") { r.screen="Synchronization" }
                        TextButton(onClick={ r.screen="Settings" }) { Text("Settings") }
                        TextButton(onClick={ r.leave() }) { Text(if (r.host) "End room" else "Leave room", color=Color(0xFFFFA5B6)) }
                    }
                    "Library" -> {
                        var url by rememberSaveableInput()
                        var search by rememberSaveableInput()
                        Action("Choose local audio") { picker.launch(arrayOf("audio/*")) }
                        Panel {
                            Text("Only share audio you have permission to redistribute. Direct files up to 128 MiB.", color=mist)
                            Field("Authorized HTTPS audio",url) { url=it }
                            Action("Load remote audio", url.startsWith("https://")) {
                                r.queue.add(Song("Online audio",url)); r.select(r.queue.lastIndex)
                            }
                            Action("Stream PCM WAV", url.startsWith("https://")) {
                                r.queue.add(Song("WAV stream",url,true)); r.select(r.queue.lastIndex)
                            }
                        }
                        Field("Search queue",search) { search=it }
                        r.queue.forEachIndexed { i,song ->
                            if (song.title.contains(search,true)) Panel {
                                TextButton(onClick={ r.select(i) }) { Text("${i+1}   ${song.title}") }
                                if (i != r.index) TextButton(onClick={
                                    r.queue.removeAt(i); if (i < r.index) r.index--
                                }) { Text("Remove") }
                            }
                        }
                    }
                    "Playing" -> {
                        val art = r.info.art
                        if (art != null) Image(art.asImageBitmap(), "Album art", Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(26.dp)), contentScale=ContentScale.Crop)
                        else Wave()
                        Text(r.info.title.ifBlank { "Waiting for audio" }, fontSize=24.sp,fontWeight=FontWeight.Bold)
                        Text(r.info.artist, color=mist)
                        Text("Buffer ${r.progress}%   ·   ${if (r.ready) "Ready" else "Waiting"}",color=sky)
                        var seek by remember { mutableStateOf<Float?>(null) }
                        Slider(seek ?: r.position.toFloat(), { seek=it },
                            enabled=r.host && r.ready && !r.pending, valueRange=0f..maxOf(1,r.duration).toFloat(),
                            onValueChangeFinished={
                                seek?.let { r.control(if (r.playing) "PLAY_AT" else "SEEK_AT",it.toInt()) }
                                seek=null
                            })
                        Text("${time(seek?.toInt() ?: r.position)}   /   ${time(r.duration)}")
                        if (r.host) {
                            Action(if (r.playing) "Pause" else "Play together", (r.ready || r.playing) && !r.pending) {
                                r.control(if (r.playing) "PAUSE_AT" else "PLAY_AT")
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                TextButton(onClick={r.select(r.index-1)},enabled=r.index>0) { Text("Previous") }
                                TextButton(onClick={r.screen="Library"}) { Text("Queue") }
                                TextButton(onClick={r.select(r.index+1)},enabled=r.index<r.queue.lastIndex) { Text("Next") }
                            }
                        }
                        Text("This phone’s volume")
                        Slider(r.volume,{r.volume=it})
                        Text(r.participants)
                        Action("Synchronization") { r.screen="Synchronization" }
                    }
                    "Synchronization" -> {
                        Panel {
                            Text("Software estimates only", color=sky)
                            Text("Physical speaker timing has not been measured.", color=mist)
                            Text(r.stats)
                            Text(r.participants)
                        }
                        Calibration(r)
                        if (r.host) Action("Resync and play",r.ready && !r.pending) { r.control("RESYNC") }
                    }
                    "Settings" -> {
                        if (!r.active) Field("Display name",r.name) { r.name=it.take(32); r.save() }
                        Text("Start window  ${r.lead} ms")
                        Slider(r.lead.toFloat(),{ r.lead=it.roundToInt(); r.save() },valueRange=2000f..5000f,steps=5)
                        Calibration(r)
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(r.blue,{r.blue=it;r.save()}); Text("Electric blue accents")
                        }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(r.autoRetry,{r.autoRetry=it;r.save()}); Text("Reconnect automatically")
                        }
                        Action("Clear temporary files",!r.active) { r.clearCache(); r.status="Cache cleared" }
                        Text("SyncWave 0.1   ·   Private local listening\nNetwork access connects devices and retrieves authorized URLs. A foreground service keeps the room active.",color=mist)
                    }
                }
            }
        }
    }
}
@Composable private fun Calibration(r: Room) {
    Text("Speaker advance   ${r.advance} ms")
    Text("Increase if this phone sounds late. Apply before the next start.",color=mist)
    Slider(r.advance.toFloat(), { r.advance=it.roundToInt();r.save() },valueRange=-200f..200f)
}
@Composable private fun rememberSaveableInput() =
    androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

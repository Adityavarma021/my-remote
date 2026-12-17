package com.adbhi.myremote

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val Bg = Color(0xFF0B0D10)
val Surface1 = Color(0xFF14171C)
val Surface2 = Color(0xFF1B1F26)
val Line = Color(0xFF262B33)
val Ink = Color(0xFFF2F4F7)
val Muted = Color(0xFF9AA3AF)
val Accent = Color(0xFF8AA4FF)
val Danger = Color(0xFFF87171)
val Good = Color(0xFF4ADE80)
val Amber = Color(0xFFF5B14C)

class MainActivity : ComponentActivity() {
    private val vm: RemoteViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent, onPrimary = Bg, background = Bg, surface = Surface1,
                    onSurface = Ink, onBackground = Ink, surfaceVariant = Surface2
                )
            ) { App(vm) }
        }
    }

    // Phone volume buttons control the TV while the remote is open.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (vm.screen == Screen.Remote && vm.connected) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> { vm.key(Keys.VOL_UP); return true }
                KeyEvent.KEYCODE_VOLUME_DOWN -> { vm.key(Keys.VOL_DOWN); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
fun App(vm: RemoteViewModel) {
    Box(Modifier.fillMaxSize().background(Bg).systemBarsPadding()) {
        when (vm.screen) {
            Screen.Setup -> SetupScreen(vm)
            Screen.Remote -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    if (vm.tab == Tab.Remote) RemoteScreen(vm) else KidsScreen(vm)
                    if (vm.tab == Tab.Remote && vm.kidsOn && vm.lockReason != null) LockOverlay(vm)
                }
                BottomBar(vm)
            }
        }
        val msg = vm.message
        if (msg != null) {
            LaunchedEffect(msg) { delay(2600); vm.message = null }
            Text(
                msg, color = Ink, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Color(0xFF2A2F38))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}

// ======================= shared bits =======================

@Composable
fun PressButton(
    desc: String,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    repeat: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val action by rememberUpdatedState(onPress)
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .graphicsLayer { val s = if (pressed) 0.93f else 1f; scaleX = s; scaleY = s }
            .semantics { role = Role.Button; contentDescription = desc; onClick { action(); true } }
            .pointerInput(repeat) {
                detectTapGestures(onPress = {
                    pressed = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    action()
                    val job = if (repeat) scope.launch {
                        delay(450)
                        while (true) { action(); delay(110) }
                    } else null
                    tryAwaitRelease()
                    job?.cancel()
                    pressed = false
                })
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
fun RoundKey(icon: ImageVector, desc: String, onPress: () -> Unit, size: Int = 56, tint: Color = Ink, bg: Color = Surface1, repeat: Boolean = false) {
    PressButton(desc, onPress, Modifier.size(size.dp).clip(CircleShape).background(bg).border(1.dp, Line, CircleShape), repeat) {
        Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.42f).dp))
    }
}

@Composable
fun InfoCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content
    )
}

fun fmtMin(m: Int): String = if (m >= 60) "${m / 60}h" + (if (m % 60 > 0) " ${m % 60}m" else "") else "${m}m"
fun fmtClock(m: Int): String {
    val h = m / 60; val mm = m % 60
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "%d:%02d %s".format(h12, mm, if (h < 12) "AM" else "PM")
}

// ======================= setup =======================

@Composable
fun SetupScreen(vm: RemoteViewModel) {
    var ip by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(Icons.Rounded.SettingsRemote, null, tint = Accent, modifier = Modifier.size(44.dp))
        Text("Connect your TV", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Keep your phone and the Sony Bravia on the same Wi-Fi. Your TV should appear below.", color = Muted, fontSize = 15.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
            Text("Searching your Wi-Fi…", color = Muted, fontSize = 13.sp)
        }
        vm.devices.forEach { tv ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Surface2)
                    .border(1.dp, Line, RoundedCornerShape(18.dp)).clickable { vm.beginPair(tv) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Rounded.Tv, null, tint = Accent, modifier = Modifier.size(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(tv.name, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(tv.host, color = Muted, fontSize = 13.sp)
                }
                Text("Pair", color = Accent, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("TV not showing? Enter its IP address", color = Muted, fontSize = 13.sp)
        Text("On the TV: Settings › Network & Internet › your Wi-Fi shows the IP address.", color = Muted, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                ip, { ip = it }, label = { Text("e.g. 192.168.1.20") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.weight(1f)
            )
            Button(onClick = { vm.addManual(ip) }, modifier = Modifier.height(56.dp)) { Text("Pair") }
        }
    }

    val tv = vm.pairingTv
    if (tv != null) {
        var pin by remember(tv) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vm.cancelPair() },
            title = { Text("Enter the code on your TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (vm.pairBusy && pin.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Asking ${tv.name} for a code…", color = Muted)
                        }
                    } else {
                        Text("A 6-character code is showing on ${tv.name}.", color = Muted)
                    }
                    OutlinedTextField(
                        pin, { pin = it.uppercase().filter { c -> c in "0123456789ABCDEF" }.take(6) },
                        singleLine = true, label = { Text("Code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
                    )
                    vm.pinError?.let { Text(it, color = Danger, fontSize = 13.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.submitPin(pin) }, enabled = pin.length == 6 && !vm.pairBusy) { Text("Pair") }
            },
            dismissButton = { TextButton(onClick = { vm.cancelPair() }) { Text("Cancel") } }
        )
    }
}

// ======================= remote =======================

@Composable
fun RemoteScreen(vm: RemoteViewModel) {
    var touchpad by remember { mutableStateOf(false) }
    var showKeyboard by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { vm.tapRetry() }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (vm.connected) Good else Amber))
                    Text(vm.status, color = Muted, fontSize = 12.sp)
                }
                Text(vm.tvName, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Box {
                RoundKey(Icons.Rounded.MoreVert, "TV options", { showMenu = true }, size = 44)
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(text = { Text("Reconnect") }, onClick = { showMenu = false; vm.tapRetry() })
                    DropdownMenuItem(text = { Text("TV input") }, onClick = { showMenu = false; vm.key(Keys.INPUT) })
                    DropdownMenuItem(text = { Text("TV settings") }, onClick = { showMenu = false; vm.key(Keys.SETTINGS) })
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    DropdownMenuItem(text = { Text("TV theme & wallpaper") }, onClick = {
                        showMenu = false
                        val url = vm.tvLookUrl
                        if (url != null) {
                            try {
                                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                            } catch (e: Exception) { }
                        }
                    })
                    DropdownMenuItem(text = { Text("Pair a different TV") }, onClick = { showMenu = false; vm.forgetTv() })
                }
            }
            Spacer(Modifier.width(10.dp))
            RoundKey(Icons.Rounded.PowerSettingsNew, "Power", { vm.key(Keys.POWER) }, size = 48, tint = Danger, bg = Color(0xFF1E1416))
        }

        // mode toggle
        Row(
            Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(14.dp)).background(Surface1)
                .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(4.dp)
        ) {
            listOf("D-pad" to false, "Touchpad" to true).forEach { (label, tp) ->
                val on = touchpad == tp
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                        .background(if (on) Color(0xFF252A33) else Color.Transparent).clickable { touchpad = tp },
                    contentAlignment = Alignment.Center
                ) { Text(label, color = if (on) Ink else Muted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
            }
        }

        // apps
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            APPS.take(5).forEach { app ->
                val blocked = vm.kidsOn && app.pkg in vm.blocked
                Column(
                    Modifier.width(62.dp).clickable { vm.openApp(app) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Surface2).border(1.dp, Line, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(app.label.take(1), color = if (blocked) Muted else Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        if (blocked) Icon(Icons.Rounded.Lock, "Blocked", tint = Amber, modifier = Modifier.size(16.dp).align(Alignment.BottomEnd).padding(2.dp))
                    }
                    Text(app.label, color = Muted, fontSize = 11.sp, maxLines = 1)
                }
            }
        }

        // d-pad or touchpad
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (touchpad) Touchpad(vm) else DPad(vm)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
            RoundKey(Icons.Rounded.ArrowBack, "Back", { vm.key(Keys.BACK) })
            RoundKey(Icons.Rounded.Home, "Home", { vm.key(Keys.HOME) })
            RoundKey(Icons.Rounded.Menu, "Menu", { vm.key(Keys.MENU) })
        }

        // volume
        Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PressButton("Mute", { vm.key(Keys.MUTE) },
                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(if (vm.muted) Accent else Surface1).border(1.dp, Line, RoundedCornerShape(16.dp))) {
                Icon(Icons.Rounded.VolumeOff, null, tint = if (vm.muted) Bg else Ink)
            }
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(Surface1).border(1.dp, Line, RoundedCornerShape(16.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PressButton("Volume down", { vm.key(Keys.VOL_DOWN) }, Modifier.size(56.dp), repeat = true) { Icon(Icons.Rounded.Remove, null, tint = Ink) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (vm.volume >= 0) (if (vm.muted) "Muted" else "Volume ${vm.volume}") else "Volume", color = Muted, fontSize = 12.sp)
                    val frac = if (vm.volume >= 0 && !vm.muted) vm.volume.toFloat() / vm.volumeMax else 0f
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)), color = Accent, trackColor = Line)
                }
                PressButton("Volume up", { vm.key(Keys.VOL_UP) }, Modifier.size(56.dp), repeat = true) { Icon(Icons.Rounded.Add, null, tint = Ink) }
            }
        }

        // media
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            RoundKey(Icons.Rounded.Keyboard, "Type on TV", { showKeyboard = true }, size = 52, tint = Muted)
            RoundKey(Icons.Rounded.FastRewind, "Rewind", { vm.key(Keys.REWIND) }, size = 52, bg = Color.Transparent)
            PressButton("Play or pause", { vm.key(Keys.PLAY_PAUSE) }, Modifier.size(64.dp).clip(CircleShape).background(Ink)) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Bg, modifier = Modifier.size(30.dp))
            }
            RoundKey(Icons.Rounded.FastForward, "Fast forward", { vm.key(Keys.FAST_FORWARD) }, size = 52, bg = Color.Transparent)
            RoundKey(Icons.Rounded.Input, "TV input", { vm.key(Keys.INPUT) }, size = 52, tint = Muted)
        }
    }

    if (showKeyboard) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showKeyboard = false },
            title = { Text("Type on TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Open a search box on the TV first.", color = Muted, fontSize = 13.sp)
                    OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Text") })
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { vm.key(Keys.DEL) }) { Text("Delete") }
                        OutlinedButton(onClick = { vm.key(Keys.ENTER) }) { Text("Enter") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.sendText(text); text = "" }) { Text("Send") } },
            dismissButton = { TextButton(onClick = { showKeyboard = false }) { Text("Close") } }
        )
    }
}

@Composable
fun DPad(vm: RemoteViewModel) {
    Box(
        Modifier.size(260.dp).clip(CircleShape).background(Surface1).border(1.dp, Line, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        val arrow = Modifier.size(78.dp).clip(CircleShape)
        PressButton("Up", { vm.key(Keys.UP) }, arrow.align(Alignment.TopCenter), repeat = true) { Icon(Icons.Rounded.KeyboardArrowUp, null, tint = Ink, modifier = Modifier.size(34.dp)) }
        PressButton("Down", { vm.key(Keys.DOWN) }, arrow.align(Alignment.BottomCenter), repeat = true) { Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Ink, modifier = Modifier.size(34.dp)) }
        PressButton("Left", { vm.key(Keys.LEFT) }, arrow.align(Alignment.CenterStart), repeat = true) { Icon(Icons.Rounded.KeyboardArrowLeft, null, tint = Ink, modifier = Modifier.size(34.dp)) }
        PressButton("Right", { vm.key(Keys.RIGHT) }, arrow.align(Alignment.CenterEnd), repeat = true) { Icon(Icons.Rounded.KeyboardArrowRight, null, tint = Ink, modifier = Modifier.size(34.dp)) }
        PressButton("OK", { vm.key(Keys.OK) }, Modifier.size(104.dp).clip(CircleShape).background(Accent)) {
            Text("OK", color = Bg, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Touchpad(vm: RemoteViewModel) {
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(28.dp)).background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(28.dp))
            .semantics { contentDescription = "Touchpad: swipe to move, tap to select" }
            .pointerInput(Unit) { detectTapGestures(onTap = { vm.key(Keys.OK) }) }
            .pointerInput("drag") {
                var ax = 0f
                var ay = 0f
                val step = 70f
                detectDragGestures(onDragEnd = { ax = 0f; ay = 0f }) { change, d ->
                    change.consume()
                    ax += d.x; ay += d.y
                    while (ax > step) { vm.key(Keys.RIGHT); ax -= step; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    while (ax < -step) { vm.key(Keys.LEFT); ax += step; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    while (ay > step) { vm.key(Keys.DOWN); ay -= step; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    while (ay < -step) { vm.key(Keys.UP); ay += step; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.TouchApp, null, tint = Accent, modifier = Modifier.size(36.dp))
            Text("Swipe to move", color = Ink, fontWeight = FontWeight.SemiBold)
            Text("Tap to select", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
fun BottomBar(vm: RemoteViewModel) {
    Row(
        Modifier.fillMaxWidth().height(68.dp).background(Color(0xFF101318)),
        horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(Triple(Tab.Remote, "Remote", Icons.Rounded.SettingsRemote), Triple(Tab.Kids, "Kids", Icons.Rounded.Shield)).forEach { (t, label, icon) ->
            val on = vm.tab == t
            Column(
                Modifier.width(96.dp).clip(RoundedCornerShape(14.dp)).clickable { vm.tab = t }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, null, tint = if (on) Accent else Muted)
                Text(label, color = if (on) Accent else Muted, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

// ======================= kids mode =======================

@Composable
fun PinPad(title: String, subtitle: String, onDone: (String) -> Boolean) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(Icons.Rounded.Lock, null, tint = Accent, modifier = Modifier.size(36.dp))
        Text(title, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(if (error) "Wrong PIN, try again" else subtitle, color = if (error) Danger else Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(4) { i ->
                Box(Modifier.size(16.dp).clip(CircleShape).background(if (i < pin.length) Accent else Line))
            }
        }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            keys.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { k ->
                        if (k.isEmpty()) Spacer(Modifier.size(width = 76.dp, height = 60.dp))
                        else Box(
                            Modifier.size(width = 76.dp, height = 60.dp).clip(RoundedCornerShape(18.dp))
                                .background(if (k == "⌫") Color.Transparent else Surface1)
                                .clickable {
                                    error = false
                                    if (k == "⌫") pin = pin.dropLast(1)
                                    else if (pin.length < 4) {
                                        pin += k
                                        if (pin.length == 4) {
                                            if (!onDone(pin)) { error = true }
                                            pin = ""
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) { Text(k, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}

@Composable
fun LockOverlay(vm: RemoteViewModel) {
    Column(
        Modifier.fillMaxSize().background(Bg.copy(alpha = 0.97f)).clickable(enabled = false) {},
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.Bedtime, null, tint = Accent, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(10.dp))
        Text("TV time is over", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(vm.lockReason ?: "", color = Muted, fontSize = 15.sp)
        PinPad("Parent PIN", "Enter to add 15 minutes") { p ->
            if (vm.checkPin(p)) { vm.addTime(15); true } else false
        }
    }
}

@Composable
fun KidsScreen(vm: RemoteViewModel) {
    when {
        vm.kidsPin == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            PinPad("Set a parent PIN", "You'll need it to change Kids mode or add time") { p -> vm.setPin(p); true }
        }
        vm.kidsOn && !vm.kidsUnlocked -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            PinPad("Kids mode is on", "Enter the parent PIN to change settings") { p ->
                if (vm.checkPin(p)) { vm.kidsUnlocked = true; true } else false
            }
        }
        else -> KidsSettings(vm)
    }
}

@Composable
fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit, enabled: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onMinus, enabled = enabled) { Icon(Icons.Rounded.Remove, "Less", tint = if (enabled) Ink else Line) }
        Text(value, color = if (enabled) Ink else Muted, fontWeight = FontWeight.SemiBold, modifier = Modifier.widthIn(min = 72.dp), textAlign = TextAlign.Center)
        IconButton(onClick = onPlus, enabled = enabled) { Icon(Icons.Rounded.Add, "More", tint = if (enabled) Ink else Line) }
    }
}

@Composable
fun KidsSettings(vm: RemoteViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Kids mode", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (vm.kidsOn) Accent else Surface1).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(Icons.Rounded.Shield, null, tint = if (vm.kidsOn) Bg else Ink, modifier = Modifier.size(30.dp))
            Column(Modifier.weight(1f)) {
                Text(if (vm.kidsOn) "Kids mode is on" else "Kids mode is off", color = if (vm.kidsOn) Bg else Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Blocks apps, limits TV time and volume", color = if (vm.kidsOn) Bg else Muted, fontSize = 13.sp)
            }
            Switch(checked = vm.kidsOn, onCheckedChange = { vm.setKidsMode(it) })
        }

        InfoCard {
            val total = vm.limitMin + vm.extraMin
            val usedMin = vm.usedSec / 60
            Text("Today", color = Muted, fontSize = 13.sp)
            Text("${fmtMin(usedMin)} of ${fmtMin(total)}", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(
                progress = { (usedMin.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), color = Accent, trackColor = Line
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (vm.blockedToday > 0) "Blocked apps opened ${vm.blockedToday}× today" else "No blocked apps opened today",
                    color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { vm.addTime(15) }) { Text("+15 min") }
            }
        }

        InfoCard {
            Text("Rules", color = Muted, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Timer, null, tint = Accent)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Daily TV limit", color = Ink, fontWeight = FontWeight.SemiBold)
                    Text("TV turns off when time is up", color = Muted, fontSize = 12.sp)
                }
                Stepper(fmtMin(vm.limitMin), { vm.changeLimit(-15) }, { vm.changeLimit(15) })
            }
            HorizontalDivider(color = Line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, null, tint = Accent)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Bedtime", color = Ink, fontWeight = FontWeight.SemiBold)
                    Text("TV off until 6 AM", color = Muted, fontSize = 12.sp)
                }
                Switch(checked = vm.bedtimeOn, onCheckedChange = { vm.toggleBedtime() })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Stepper(fmtClock(vm.bedtimeMin), { vm.changeBedtime(-15) }, { vm.changeBedtime(15) }, vm.bedtimeOn)
            }
            HorizontalDivider(color = Line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VolumeUp, null, tint = Accent)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Volume cap", color = Ink, fontWeight = FontWeight.SemiBold)
                    Text("Turns it back down if kids go louder", color = Muted, fontSize = 12.sp)
                }
                Switch(checked = vm.volCapOn, onCheckedChange = { vm.toggleCap() })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Stepper("Max ${vm.volCap}", { vm.changeCap(-5) }, { vm.changeCap(5) }, vm.volCapOn)
            }
        }

        InfoCard {
            Text("Apps", color = Muted, fontSize = 13.sp)
            APPS.forEach { app ->
                val allowed = app.pkg !in vm.blocked
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Surface2),
                        contentAlignment = Alignment.Center
                    ) { Text(app.label.take(1), color = Ink, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.label, color = Ink, fontWeight = FontWeight.SemiBold)
                        Text(if (allowed) "Allowed" else "Blocked", color = if (allowed) Good else Amber, fontSize = 12.sp)
                    }
                    Switch(checked = allowed, onCheckedChange = { vm.toggleBlocked(app.pkg) })
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { vm.kidsPin = null }) { Text("Change PIN") }
            if (vm.kidsOn) OutlinedButton(onClick = { vm.kidsUnlocked = false }) { Text("Lock settings") }
        }
        Text(
            "Kids mode works while this phone is connected to the TV. Keep the app open in the background at home.",
            color = Muted, fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))
    }
}

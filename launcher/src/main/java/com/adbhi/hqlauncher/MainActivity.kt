package com.adbhi.hqlauncher

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalTime

enum class Screen { Home, AllApps, Themes, Kids }
enum class PinGoal { SetThenStartKids, ExitKids, AddTime, Change }

class MainActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)
    private val homeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(applicationContext)
        setContent { Root(resumeTick.intValue, homeTick.intValue) }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue = resumeTick.intValue + 1
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while we're already showing: go back to the main screen.
        homeTick.intValue = homeTick.intValue + 1
    }
}

@Composable
fun Root(resumeTick: Int, homeTick: Int) {
    val ctx = LocalContext.current
    val rev = Store.rev.intValue
    val skin = remember(rev) { Store.skin }
    val kids = remember(rev) { Store.kidsActive }

    var apps by remember { mutableStateOf<List<TvApp>>(emptyList()) }
    LaunchedEffect(resumeTick) { apps = withContext(Dispatchers.IO) { Apps.load(ctx) } }

    var screen by remember { mutableStateOf(Screen.Home) }
    LaunchedEffect(homeTick) { screen = Screen.Home }

    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(10_000); value = System.currentTimeMillis() }
    }
    val locked = remember(rev, now, resumeTick) { Store.isLocked() }

    var pinGoal by remember { mutableStateOf<PinGoal?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) { if (toast != null) { delay(2600); toast = null } }

    fun open(pkg: String) {
        if (!Apps.launch(ctx, pkg)) toast = "Couldn't open that app"
    }

    fun startKids() {
        Store.kidsActive = true
        KidsGuard.start(ctx)
    }

    BackHandler(enabled = pinGoal == null) { if (screen != Screen.Home) screen = Screen.Home }
    BackHandler(enabled = pinGoal != null) { pinGoal = null }

    MaterialTheme(colorScheme = darkColorScheme(primary = skin.accent, background = skin.bg, surface = skin.surface)) {
        Box(Modifier.fillMaxSize().background(skin.bg)) {
            when {
                locked -> LockScreen(skin) { pinGoal = PinGoal.AddTime }
                kids -> KidsHome(skin, apps, rev, ::open) { pinGoal = PinGoal.ExitKids }
                screen == Screen.AllApps -> AllAppsScreen(skin, apps, rev, ::open) { added -> toast = if (added) "Pinned to Home" else "Removed from Home" }
                screen == Screen.Themes -> ThemesScreen(skin, rev) { toast = it }
                screen == Screen.Kids -> KidsSettings(
                    skin, apps, rev,
                    onStart = { if (Store.pin == null) pinGoal = PinGoal.SetThenStartKids else startKids() },
                    onChangePin = { pinGoal = PinGoal.Change },
                )
                else -> HomeScreen(skin, apps, rev, now, ::open,
                    go = { screen = it },
                    onKids = { if (Store.pin == null) pinGoal = PinGoal.SetThenStartKids else startKids() },
                    onSearch = {
                        if (!Apps.startIntent(ctx, Intent("android.search.action.GLOBAL_SEARCH"), Intent(Intent.ACTION_ASSIST))) toast = "Search isn't available"
                    },
                    onSettings = { Apps.startIntent(ctx, Intent(Settings.ACTION_SETTINGS)) },
                )
            }

            pinGoal?.let { goal ->
                PinPad(skin, if (goal == PinGoal.SetThenStartKids || goal == PinGoal.Change) "Choose a 4-digit parent PIN" else "Parent PIN") { code ->
                    when (goal) {
                        PinGoal.SetThenStartKids -> { Store.pin = code; pinGoal = null; startKids(); true }
                        PinGoal.Change -> { Store.pin = code; pinGoal = null; toast = "PIN changed"; true }
                        PinGoal.ExitKids -> if (code == Store.pin) {
                            Store.kidsActive = false; KidsGuard.stop(ctx); pinGoal = null; screen = Screen.Home; true
                        } else false
                        PinGoal.AddTime -> if (code == Store.pin) {
                            Store.addExtra(15); pinGoal = null; toast = "15 more minutes"; true
                        } else false
                    }
                }
            }

            toast?.let {
                Text(
                    it, color = skin.ink, fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp)
                        .background(skin.surface, RoundedCornerShape(24.dp))
                        .border(1.dp, skin.accent, RoundedCornerShape(24.dp))
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Home

@Composable
fun HomeScreen(
    skin: Skin, apps: List<TvApp>, rev: Int, now: Long,
    open: (String) -> Unit, go: (Screen) -> Unit, onKids: () -> Unit, onSearch: () -> Unit, onSettings: () -> Unit,
) {
    val byPkg = apps.associateBy { it.pkg }
    val pinned = remember(rev, apps) { Store.pinned.mapNotNull { byPkg[it] } }
    val first = remember { FocusRequester() }
    LaunchedEffect(pinned.isNotEmpty()) { if (pinned.isNotEmpty()) { delay(150); runCatching { first.requestFocus() } } }

    val time = LocalTime.now()
    val greeting = when (time.hour) { in 5..11 -> "GOOD MORNING"; in 12..16 -> "GOOD AFTERNOON"; else -> "GOOD EVENING" }

    Box(Modifier.fillMaxSize()) {
        WallpaperLayer(skin, kids = false, rev = rev)
        if (skin.hud) HudLayer(skin, listOf("${apps.size} apps", "Kids mode off", "Bedtime ${fmtClock(Store.bedMin)}"))

        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
            TopBar(skin, now, onKids)
            Spacer(Modifier.height(30.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(22.dp).height(2.dp).background(skin.accent))
                Spacer(Modifier.width(8.dp))
                Text(greeting, color = skin.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            }
            Text(
                "WHAT ARE WE\nWATCHING?", color = skin.ink, fontSize = 50.sp, lineHeight = 50.sp,
                fontWeight = FontWeight.Black, letterSpacing = 1.sp, modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.weight(1f))
            Text("YOUR APPS", color = skin.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            if (pinned.isEmpty()) {
                Text("Open All apps and hold OK on an app to pin it here.", color = skin.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 34.dp))
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 6.dp)) {
                    itemsIndexed(pinned, key = { _, a -> a.pkg }) { i, a ->
                        AppTile(a, skin, 150.dp, 84.dp, onClick = { open(a.pkg) }, requester = if (i == 0) first else null)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                DockButton(skin, Icons.Rounded.Apps, "All apps") { go(Screen.AllApps) }
                DockButton(skin, Icons.Rounded.Search, "Search", onSearch)
                DockButton(skin, Icons.Rounded.Shield, "Kids mode") { go(Screen.Kids) }
                DockButton(skin, Icons.Rounded.Palette, "Themes") { go(Screen.Themes) }
                DockButton(skin, Icons.Rounded.Settings, "Settings", onSettings)
            }
        }
    }
}

@Composable
fun TopBar(skin: Skin, now: Long, onKids: () -> Unit) {
    val t = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault())
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HexMark(skin)
        Spacer(Modifier.width(10.dp))
        Text("HQ", color = skin.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 5.sp)
        Spacer(Modifier.width(10.dp))
        Text(
            skin.name.uppercase(), color = skin.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
            modifier = Modifier.border(1.dp, skin.accent, RoundedCornerShape(3.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.background(skin.bg.copy(alpha = 0.8f), RoundedCornerShape(30.dp)).border(1.dp, skin.line, RoundedCornerShape(30.dp))
                .padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.End) {
                Text(fmtClock(t.hour * 60 + t.minute), color = skin.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(t.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM")), color = skin.muted, fontSize = 10.sp)
            }
            Spacer(Modifier.width(12.dp))
            TvBox(skin, "Kids profile", onKids, Modifier.size(36.dp), shape = CircleShape) {
                Icon(Icons.Rounded.Face, null, tint = skin.accent2, modifier = Modifier.align(Alignment.Center).size(20.dp))
            }
        }
    }
}

@Composable
fun HexMark(skin: Skin) {
    androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
        val w = size.width; val h = size.height
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(w / 2, 0f); lineTo(w, h * 0.25f); lineTo(w, h * 0.75f); lineTo(w / 2, h); lineTo(0f, h * 0.75f); lineTo(0f, h * 0.25f); close()
        }
        drawPath(p, skin.accent, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        drawCircle(skin.accent, w * 0.18f)
    }
}

@Composable
fun DockButton(skin: Skin, icon: ImageVector, label: String, onClick: () -> Unit) {
    TvBox(skin, label, onClick, Modifier.height(38.dp), shape = RoundedCornerShape(8.dp), grow = 1.06f, background = skin.surface.copy(alpha = 0.9f)) {
        Row(Modifier.align(Alignment.Center).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = skin.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text(label, color = skin.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

// ---------------------------------------------------------------- All apps

@Composable
fun AllAppsScreen(skin: Skin, apps: List<TvApp>, rev: Int, open: (String) -> Unit, onPinned: (Boolean) -> Unit) {
    val pins = remember(rev) { Store.pinned.toSet() }
    val pinBadge: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = { Corner(skin, Icons.Rounded.PushPin) }
    val first = remember { FocusRequester() }
    LaunchedEffect(apps.isNotEmpty()) { if (apps.isNotEmpty()) { delay(150); runCatching { first.requestFocus() } } }
    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        Header(skin, "ALL APPS", "${apps.size} INSTALLED · HOLD OK TO PIN TO HOME")
        LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 16.dp, horizontal = 8.dp),
        ) {
            itemsIndexed(apps, key = { _, a -> a.pkg }) { i, a ->
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    AppTile(
                        a, skin, 160.dp, 90.dp,
                        onClick = { open(a.pkg) },
                        onLong = { onPinned(Store.togglePin(a.pkg)) },
                        requester = if (i == 0) first else null,
                        badge = if (a.pkg in pins) pinBadge else null,
                    )
                }
            }
        }
    }
}

@Composable
fun androidx.compose.foundation.layout.BoxScope.Corner(skin: Skin, icon: ImageVector) {
    Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).background(skin.accent, CircleShape)) {
        Icon(icon, null, tint = skin.bg, modifier = Modifier.align(Alignment.Center).size(12.dp))
    }
}

@Composable
fun Header(skin: Skin, title: String, sub: String) {
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(bottom = 6.dp)) {
        Icon(Icons.Rounded.ArrowBack, null, tint = skin.muted, modifier = Modifier.size(18.dp).padding(bottom = 2.dp))
        Spacer(Modifier.width(10.dp))
        Text(title, color = skin.ink, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Spacer(Modifier.width(14.dp))
        Text(sub, color = skin.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 6.dp))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(skin.line))
}

// ---------------------------------------------------------------- Themes

@Composable
fun ThemesScreen(skin: Skin, rev: Int, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    var forKids by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            toast(if (bytes != null && Store.saveWallpaper(Store.skinId, forKids, bytes)) "Wallpaper set" else "Couldn't use that picture")
        }
    }
    val address = remember { WebControl.address() }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        Header(skin, "THEMES", "SAME LAYOUT · PICK YOUR LOOK")
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(top = 22.dp)) {
            SKINS.forEachIndexed { i, s ->
                TvBox(skin, "${s.name} theme", { Store.skinId = s.id }, Modifier.size(196.dp, 120.dp), requester = if (i == 0) first else null, background = s.bg) {
                    Box(Modifier.align(Alignment.TopStart).padding(14.dp).size(42.dp, 6.dp).background(s.accent, RoundedCornerShape(3.dp)))
                    Box(Modifier.align(Alignment.TopStart).padding(start = 62.dp, top = 14.dp).size(22.dp, 6.dp).background(s.accent2, RoundedCornerShape(3.dp)))
                    Text(s.name.uppercase(), color = s.ink, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
                        modifier = Modifier.align(Alignment.BottomStart).padding(14.dp))
                    if (s.id == skin.id) Corner(s, Icons.Rounded.Check)
                }
            }
        }
        Text("WALLPAPER · ${skin.name.uppercase()}", color = skin.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
            modifier = Modifier.padding(top = 30.dp, bottom = 10.dp))
        Text(
            if (address != null) "From your phone: open $address in the browser (same Wi-Fi)." else "Connect the TV to Wi-Fi to set a wallpaper from your phone.",
            color = skin.ink, fontSize = 16.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 16.dp)) {
            DockButton(skin, Icons.Rounded.Add, "Pick for home (USB / storage)") {
                forKids = false
                runCatching { picker.launch(arrayOf("image/*")) }.onFailure { toast("This TV has no file picker. Use your phone instead.") }
            }
            DockButton(skin, Icons.Rounded.Face, "Pick for kids") {
                forKids = true
                runCatching { picker.launch(arrayOf("image/*")) }.onFailure { toast("This TV has no file picker. Use your phone instead.") }
            }
            DockButton(skin, Icons.Rounded.Remove, "Remove wallpaper") { Store.clearWallpaper(skin.id, false); toast("Wallpaper removed") }
        }
        Text("Each theme keeps its own wallpaper.", color = skin.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp))
    }
}

// ---------------------------------------------------------------- Kids

@Composable
fun KidsSettings(skin: Skin, apps: List<TvApp>, rev: Int, onStart: () -> Unit, onChangePin: () -> Unit) {
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    val allowed = remember(rev) { Store.kidsApps }
    val canBlock = remember(rev) { KidsGuard.hasUsageAccess(ctx) }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        Header(skin, "KIDS MODE", "RULES FOR THE KIDS' PROFILE")
        Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TvBox(skin, "Start kids mode", onStart, Modifier.height(44.dp), requester = first, background = skin.accent, grow = 1.05f) {
                Text("START KIDS MODE", color = skin.bg, fontWeight = FontWeight.Black, letterSpacing = 1.sp, fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 20.dp))
            }
            Stepper(skin, "Daily TV time", fmtMin(Store.limitMin), { Store.limitMin = Store.limitMin - 15 }, { Store.limitMin = Store.limitMin + 15 })
            DockButton(skin, Icons.Rounded.Bedtime, if (Store.bedOn) "Bedtime: on" else "Bedtime: off") { Store.bedOn = !Store.bedOn }
            if (Store.bedOn) Stepper(skin, "Bedtime", fmtClock(Store.bedMin), { Store.bedMin = Store.bedMin - 15 }, { Store.bedMin = Store.bedMin + 15 })
            DockButton(skin, Icons.Rounded.Lock, if (Store.pin == null) "Set PIN" else "Change PIN", onChangePin)
        }
        if (!canBlock) {
            Text(
                "Blocking apps needs a one-time setup: run the setup script from your laptop (see README).",
                color = skin.accent2, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp),
            )
        }
        Text("ALLOWED APPS · PRESS OK TO ALLOW OR BLOCK", color = skin.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
            modifier = Modifier.padding(top = 20.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(6),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(vertical = 12.dp, horizontal = 6.dp),
        ) {
            itemsIndexed(apps, key = { _, a -> a.pkg }) { _, a ->
                val ok = a.pkg in allowed
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    AppTile(a, skin, 130.dp, 73.dp, onClick = { Store.toggleKidsApp(a.pkg) }, dim = !ok,
                        badge = { Corner(skin, if (ok) Icons.Rounded.Check else Icons.Rounded.Lock) })
                }
            }
        }
    }
}

@Composable
fun Stepper(skin: Skin, label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    Row(
        Modifier.height(44.dp).border(1.dp, skin.line, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvBox(skin, "Less $label", minus, Modifier.size(32.dp), shape = CircleShape) {
            Icon(Icons.Rounded.Remove, null, tint = skin.ink, modifier = Modifier.align(Alignment.Center).size(16.dp))
        }
        Column(Modifier.padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = skin.muted, fontSize = 9.sp)
            Text(value, color = skin.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        TvBox(skin, "More $label", plus, Modifier.size(32.dp), shape = CircleShape) {
            Icon(Icons.Rounded.Add, null, tint = skin.ink, modifier = Modifier.align(Alignment.Center).size(16.dp))
        }
    }
}

@Composable
fun KidsHome(skin: Skin, apps: List<TvApp>, rev: Int, open: (String) -> Unit, onParent: () -> Unit) {
    val allowed = remember(rev, apps) { apps.filter { it.pkg in Store.kidsApps } }
    val first = remember { FocusRequester() }
    LaunchedEffect(allowed.isNotEmpty()) { delay(150); runCatching { first.requestFocus() } }
    val left = Store.leftMin
    val limit = Store.limitMin + Store.extraMin

    Box(Modifier.fillMaxSize()) {
        WallpaperLayer(skin, kids = true, rev = rev)
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 26.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text("KIDS MODE", color = skin.bg, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp,
                    modifier = Modifier.background(skin.accent, RoundedCornerShape(3.dp)).padding(horizontal = 9.dp, vertical = 4.dp))
                Spacer(Modifier.weight(1f))
                Column(
                    Modifier.width(220.dp).background(skin.bg.copy(alpha = 0.9f), RoundedCornerShape(12.dp))
                        .border(1.dp, skin.line, RoundedCornerShape(12.dp)).padding(14.dp),
                ) {
                    Text("TV TIME LEFT", color = skin.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text(fmtMin(left).uppercase(), color = skin.ink, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).background(skin.line, RoundedCornerShape(3.dp))) {
                        val frac = if (limit > 0) (left.toFloat() / limit).coerceIn(0f, 1f) else 0f
                        Box(Modifier.fillMaxWidth(frac).height(6.dp).background(skin.accent, RoundedCornerShape(3.dp)))
                    }
                    if (Store.bedOn) Text("Bedtime at ${fmtClock(Store.bedMin)}", color = skin.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Text("HI, CHAMP!", color = skin.ink, fontSize = 46.sp, fontWeight = FontWeight.Black)
            if (allowed.isEmpty()) {
                Text("No apps allowed yet. Ask a parent.", color = skin.muted, fontSize = 16.sp, modifier = Modifier.padding(vertical = 40.dp))
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(vertical = 14.dp, horizontal = 8.dp)) {
                    itemsIndexed(allowed, key = { _, a -> a.pkg }) { i, a ->
                        AppTile(a, skin, 220.dp, 124.dp, onClick = { open(a.pkg) }, requester = if (i == 0) first else null)
                    }
                }
            }
            Row { DockButton(skin, Icons.Rounded.Lock, "Parent", onParent) }
        }
    }
}

@Composable
fun LockScreen(skin: Skin, onPin: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    val bedtime = Store.isBedtime()
    Column(
        Modifier.fillMaxSize().background(skin.bg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.Bedtime, null, tint = skin.accent, modifier = Modifier.size(48.dp))
        Text(if (bedtime) "IT'S BEDTIME" else "TV TIME IS OVER", color = skin.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
            modifier = Modifier.padding(top = 14.dp))
        Text("SEE YOU TOMORROW", color = skin.ink, fontSize = 56.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 6.dp))
        Text("${fmtMin(Store.usedMin)} watched today.", color = skin.muted, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(28.dp))
        TvBox(skin, "Parent PIN, add 15 minutes", onPin, Modifier.height(46.dp), requester = first, grow = 1.05f) {
            Row(Modifier.align(Alignment.Center).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = skin.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Parent PIN · add 15 min", color = skin.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------------------------------------------------------- PIN pad

/** [onCode] returns true if the code was accepted. Number keys on the remote work too. */
@Composable
fun PinPad(skin: Skin, title: String, onCode: (String) -> Boolean) {
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }

    fun press(d: String) {
        wrong = false
        if (code.length >= 4) return
        code += d
        if (code.length == 4) {
            if (!onCode(code)) { wrong = true; code = "" }
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)).onPreviewKeyEvent { ev ->
            val kc = ev.nativeKeyEvent.keyCode
            if (ev.type == KeyEventType.KeyUp && kc in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9) {
                press((kc - AndroidKeyEvent.KEYCODE_0).toString()); true
            } else false
        },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(300.dp).background(skin.surface, RoundedCornerShape(16.dp)).border(1.dp, skin.line, RoundedCornerShape(16.dp)).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = skin.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(4) { i ->
                    Box(Modifier.size(14.dp).background(if (i < code.length) skin.accent else skin.line, CircleShape))
                }
            }
            Text(if (wrong) "Wrong PIN, try again" else "Use the number keys or the pad", color = if (wrong) skin.accent else skin.muted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "⌫")
            for (row in keys.chunked(3)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 5.dp)) {
                    for (k in row) {
                        val label = when (k) { "C" -> "Clear"; "⌫" -> "Delete"; else -> k }
                        TvBox(skin, label, {
                            when (k) {
                                "C" -> { code = ""; wrong = false }
                                "⌫" -> { code = code.dropLast(1); wrong = false }
                                else -> press(k)
                            }
                        }, Modifier.size(64.dp, 44.dp), requester = if (k == "1") first else null) {
                            Text(k, color = skin.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                        }
                    }
                }
            }
        }
    }
}

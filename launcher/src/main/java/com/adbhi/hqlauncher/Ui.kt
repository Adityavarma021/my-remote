package com.adbhi.hqlauncher

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Something you can reach with the remote's arrows and press with OK.
 * Hold OK for [onLong] (pin an app, for example).
 */
@Composable
fun TvBox(
    skin: Skin,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    onLong: (() -> Unit)? = null,
    requester: FocusRequester? = null,
    grow: Float = 1.08f,
    background: Color = skin.surface,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val click = onClick
    var focused by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) grow else 1f, tween(140), label = "grow")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(if (focused) 16.dp else 0.dp, shape, clip = false, ambientColor = skin.accent, spotColor = skin.accent)
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { ev ->
                val k = ev.key
                if (k != Key.DirectionCenter && k != Key.Enter && k != Key.NumPadEnter) return@onKeyEvent false
                when (ev.type) {
                    KeyEventType.KeyDown -> {
                        if (ev.nativeKeyEvent.repeatCount > 0 && onLong != null && !longFired) {
                            longFired = true
                            onLong()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        if (!longFired) onClick()
                        longFired = false
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .semantics {
                role = Role.Button
                contentDescription = label
                this.onClick(label = null, action = { click(); true })
            }
            .clip(shape)
            .background(background)
            .border(if (focused) 3.dp else 1.dp, if (focused) skin.accent else skin.line, shape),
    ) { content(focused) }
}

/** An app's own banner (or icon and name, for phone-style apps). */
@Composable
fun AppTile(
    app: TvApp,
    skin: Skin,
    width: Dp,
    height: Dp,
    onClick: () -> Unit,
    onLong: (() -> Unit)? = null,
    requester: FocusRequester? = null,
    badge: (@Composable BoxScope.() -> Unit)? = null,
    dim: Boolean = false,
) {
    TvBox(
        skin = skin, label = app.label, onClick = onClick, onLong = onLong, requester = requester,
        modifier = Modifier.size(width, height), background = Color(0xFF15181E),
    ) {
        val alpha = if (dim) 0.35f else 1f
        if (app.banner != null) {
            Image(app.banner, null, Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }, contentScale = ContentScale.Crop)
        } else {
            Column(
                Modifier.fillMaxSize().padding(8.dp).graphicsLayer { this.alpha = alpha },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                app.icon?.let { Image(it, null, Modifier.size(height * 0.45f)) }
                Text(app.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, textAlign = TextAlign.Center)
            }
        }
        badge?.invoke(this)
    }
}

/** The wallpaper you picked for this skin, with dark fades so text stays readable. */
@Composable
fun WallpaperLayer(skin: Skin, kids: Boolean, rev: Int) {
    val bmp by produceState<android.graphics.Bitmap?>(null, skin.id, kids, rev) {
        value = withContext(Dispatchers.IO) { Store.loadWallpaper(skin.id, kids) }
    }
    Box(Modifier.fillMaxSize()) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to skin.bg, 0.3f to skin.bg.copy(alpha = 0.9f), 0.72f to Color.Transparent),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.45f to Color.Transparent, 0.75f to skin.bg.copy(alpha = 0.95f), 1f to skin.bg),
            ),
        )
    }
}

/** Neon skin only: grid, corner brackets and the spinning status ring. */
@Composable
fun HudLayer(skin: Skin, lines: List<String>) {
    val t = rememberInfiniteTransition(label = "hud")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Restart), label = "spin")
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 24.dp.toPx()
            val c = skin.line.copy(alpha = 0.35f)
            var x = 0f
            while (x < size.width) { drawLine(c, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
            var y = 0f
            while (y < size.height) { drawLine(c, Offset(0f, y), Offset(size.width, y), 1f); y += step }
            val m = 10.dp.toPx(); val l = 24.dp.toPx(); val w = 2.dp.toPx()
            val a = skin.accent.copy(alpha = 0.85f)
            for ((cx, cy, dx, dy) in listOf(
                listOf(m, m, 1f, 1f), listOf(size.width - m, m, -1f, 1f),
                listOf(m, size.height - m, 1f, -1f), listOf(size.width - m, size.height - m, -1f, -1f),
            )) {
                drawLine(a, Offset(cx, cy), Offset(cx + l * dx, cy), w)
                drawLine(a, Offset(cx, cy), Offset(cx, cy + l * dy), w)
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(top = 64.dp, end = 60.dp).size(160.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                drawCircle(skin.accent.copy(alpha = 0.3f), r - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
                rotate(spin) {
                    for (i in 0 until 3) {
                        drawArc(
                            skin.accent.copy(alpha = 0.7f), i * 120f, 80f, false,
                            topLeft = Offset(10.dp.toPx(), 10.dp.toPx()),
                            size = Size(size.width - 20.dp.toPx(), size.height - 20.dp.toPx()),
                            style = Stroke(2.dp.toPx()),
                        )
                    }
                }
                rotate(-spin * 1.5f) {
                    drawArc(
                        skin.accent2.copy(alpha = 0.5f), 0f, 300f, false,
                        topLeft = Offset(22.dp.toPx(), 22.dp.toPx()),
                        size = Size(size.width - 44.dp.toPx(), size.height - 44.dp.toPx()),
                        style = Stroke(3.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f, 8f))),
                    )
                }
            }
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("SYSTEM", color = skin.muted, fontSize = 9.sp, letterSpacing = 3.sp)
                Text("ONLINE", color = skin.accent2, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                lines.forEach { Text(it, color = skin.muted, fontSize = 9.sp) }
            }
        }
    }
}

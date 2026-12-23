package com.hk1box.tgtv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hk1box.tgtv.tg.Images

val Bg = Color(0xFF0E1014)
val Surface = Color(0xFF1A1E26)
val SurfaceFocused = Color(0xFF2A3140)
val Accent = Color(0xFF5AB3F0)
val TextDim = Color(0xFF8A93A6)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Bg,
            surface = Surface,
            onSurface = Color.White,
            onBackground = Color.White,
        ),
        content = content,
    )
}

/**
 * Clickable for both touch and remote control: on focus (D-pad) it grows slightly and gets a
 * bright border, so the selection is visible from the sofa.
 */
fun Modifier.focusCard(
    shape: Shape = RoundedCornerShape(10.dp),
    scaleOnFocus: Float = 1.04f,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) scaleOnFocus else 1f, label = "focusScale")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) onFocus?.invoke()
        }
        .border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
        .clip(shape)
        .background(if (focused) SurfaceFocused else Surface)
        .clickable(onClick = onClick)
}

/** A Telegram photo/thumbnail: blurred inline preview first, then the downloaded image. */
@Composable
fun TgImage(fileId: Int, mini: ByteArray?, modifier: Modifier = Modifier, maxPx: Int = 640) {
    val miniBmp = remember(fileId, mini) { Images.mini(fileId xor 0x5a5a, mini) }
    val bmp by produceState<ImageBitmap?>(Images.cached(fileId), fileId) {
        if (value == null) value = Images.load(fileId, maxPx)
    }
    val show = bmp ?: miniBmp
    if (show != null) {
        Image(show, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(Color(0xFF242A35)))
    }
}

/** Round letter avatar when a chat has no photo. */
@Composable
fun LetterAvatar(title: String, modifier: Modifier = Modifier) {
    val colors = listOf(0xFFE57373, 0xFFF0A35A, 0xFF9575CD, 0xFF4DB6AC, 0xFF5AB3F0, 0xFFF06292, 0xFF81C784)
    val c = Color(colors[(title.hashCode() and 0x7fffffff) % colors.size])
    Box(modifier.background(c), contentAlignment = Alignment.Center) {
        Text(title.trim().take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    }
}

/** Selectable tab-like chip. */
@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .focusCard(RoundedCornerShape(20.dp), 1.08f, onClick = onClick)
            .background(if (selected) Accent.copy(alpha = 0.35f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

/** Requests focus once, e.g. to put the remote-control cursor somewhere sensible. */
@Composable
fun InitialFocus(requester: androidx.compose.ui.focus.FocusRequester, key: Any? = Unit) {
    LaunchedEffect(key) { runCatching { requester.requestFocus() } }
}

fun formatDuration(sec: Int): String {
    if (sec <= 0) return ""
    val h = sec / 3600; val m = sec % 3600 / 60; val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    else -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
}

fun formatDate(unix: Int): String {
    if (unix == 0) return ""
    val d = java.util.Date(unix * 1000L)
    val now = java.util.Calendar.getInstance()
    val c = java.util.Calendar.getInstance().apply { time = d }
    val fmt = if (c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)) "M月d日" else "yyyy年M月d日"
    return java.text.SimpleDateFormat(fmt, java.util.Locale.CHINA).format(d)
}

/** One-line search box; works with the on-screen keyboard (tablet) and the TV input method. */
@Composable
fun SearchField(value: String, hint: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    InitialFocus(focus)
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(hint) },
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        modifier = modifier.fillMaxWidth().focusRequester(focus),
    )
}

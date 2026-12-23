package com.hk1box.tgtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hk1box.tgtv.player.PlayerActivity
import com.hk1box.tgtv.tg.ChatItem
import com.hk1box.tgtv.tg.VideoItem
import com.hk1box.tgtv.tg.VideoPager
import com.hk1box.tgtv.tg.Playlist
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@Composable
fun VideoGridScreen(chat: ChatItem) {
    val context = LocalContext.current
    var searching by rememberSaveable(chat.id) { mutableStateOf(false) }
    var query by rememberSaveable(chat.id) { mutableStateOf("") }
    var appliedQuery by rememberSaveable(chat.id) { mutableStateOf("") }

    LaunchedEffect(query) {
        delay(600)
        appliedQuery = query.trim()
    }

    val pager = remember(chat.id, appliedQuery) { VideoPager(chat.id, appliedQuery) }
    val items = pager.items
    var loading by remember(pager) { mutableStateOf(false) }
    var finished by remember(pager) { mutableStateOf(false) }
    var error by remember(pager) { mutableStateOf<String?>(null) }
    val grid = rememberLazyGridState()
    val firstItem = remember { FocusRequester() }
    val searchChip = remember { FocusRequester() }

    val nearEnd by remember(pager) {
        derivedStateOf {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= grid.layoutInfo.totalItemsCount - 12
        }
    }
    // Load pages while the list is scrolled near its end.
    LaunchedEffect(pager) {
        while (!pager.finished) {
            loading = true
            try {
                pager.loadMore()
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                loading = false
                break
            }
            loading = false
            snapshotFlow { nearEnd }.first { it }
        }
        finished = true
    }
    // Back from the player: put the focus on the video that was playing last.
    val playedFocus = remember { FocusRequester() }
    var playedId by remember { mutableStateOf(0L) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumes by remember { mutableStateOf(0) }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) resumes++ }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(resumes) {
        val id = Playlist.lastPlayedMessageId
        if (Playlist.pager !== pager || id == 0L) return@LaunchedEffect
        val idx = items.indexOfFirst { it.messageId == id }
        if (idx < 0) return@LaunchedEffect
        playedId = id
        runCatching { grid.scrollToItem(idx) }
        delay(80)
        runCatching { playedFocus.requestFocus() }
    }
    LaunchedEffect(pager, items.isNotEmpty()) {
        delay(80) // let the grid attach first
        if (items.isNotEmpty() && !searching) runCatching { firstItem.requestFocus() }
        else if (items.isEmpty() && !searching) runCatching { searchChip.requestFocus() }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(chat.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.size(16.dp))
            Chip(if (searching) "关闭搜索" else "搜索本对话", searching, Modifier.focusRequester(searchChip)) {
                searching = !searching
                if (!searching) query = ""
            }
        }
        if (searching) SearchField(query, "按文字搜索视频", Modifier.padding(horizontal = 24.dp)) { query = it }

        when {
            items.isEmpty() && (loading || !finished) && error == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error?.let { "加载失败：$it" } ?: if (appliedQuery.isEmpty()) "这个对话里没有视频" else "没有找到",
                    color = TextDim, fontSize = 18.sp)
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(220.dp),
                state = grid,
                contentPadding = PaddingValues(24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(items, key = { _, v -> v.messageId }) { i, v ->
                    val m = when {
                        v.messageId == playedId -> Modifier.focusRequester(playedFocus)
                        i == 0 -> Modifier.focusRequester(firstItem)
                        else -> Modifier
                    }
                    VideoCard(v, m) {
                        Playlist.pager = pager
                        Playlist.startIndex = i
                        PlayerActivity.start(context, v.fileId, v.title)
                    }
                }
                if (loading || error != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        if (error != null) Text("加载失败：$error", color = Color(0xFFFF8A80))
                        else CircularProgressIndicator(color = Accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoCard(v: VideoItem, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.focusCard(RoundedCornerShape(10.dp), 1.06f, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            TgImage(v.thumbFileId, v.mini, Modifier.fillMaxSize())
            val badge = formatDuration(v.duration).ifEmpty { formatSize(v.size) }
            if (badge.isNotEmpty()) Text(
                badge, color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .background(Color(0xAA000000), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(v.title.ifEmpty { "视频" }, color = Color.White, fontSize = 15.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, minLines = 2)
            Text(
                listOf(formatDate(v.date), if (v.duration > 0) formatSize(v.size) else "").filter { it.isNotEmpty() }.joinToString(" · "),
                color = TextDim, fontSize = 13.sp, maxLines = 1,
            )
        }
    }
}

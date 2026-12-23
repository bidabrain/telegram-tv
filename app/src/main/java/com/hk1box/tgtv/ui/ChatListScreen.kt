package com.hk1box.tgtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hk1box.tgtv.tg.ChatItem
import com.hk1box.tgtv.tg.ChatKind
import com.hk1box.tgtv.tg.Chats
import com.hk1box.tgtv.tg.Tg
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val kinds: Set<ChatKind>) {
    ALL("全部", setOf(ChatKind.SAVED, ChatKind.CHANNEL, ChatKind.GROUP, ChatKind.PRIVATE)),
    CHANNEL("频道", setOf(ChatKind.CHANNEL)),
    GROUP("群组", setOf(ChatKind.GROUP)),
    PRIVATE("私聊", setOf(ChatKind.PRIVATE)),
    SAVED("收藏夹", setOf(ChatKind.SAVED)),
}

@Composable
fun ChatListScreen(lastOpened: Long, onOpen: (ChatItem) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<ChatItem>?>(null) }
    var askLogout by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val version by Tg.chatsVersion.collectAsState()
    val firstTab = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        loadError = runCatching { Chats.loadAll() }.exceptionOrNull()?.message
    }
    // Throttle re-sorting while TDLib streams in updates.
    var shown by remember { mutableStateOf(Chats.snapshot()) }
    LaunchedEffect(version) {
        delay(300)
        shown = Chats.snapshot()
    }
    LaunchedEffect(query, searching) {
        if (!searching || query.isBlank()) { results = null; return@LaunchedEffect }
        delay(400)
        results = Chats.search(query.trim())
    }
    val lastRow = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(100)
        // Back from a chat: put the remote-control focus on it again, otherwise on the first tab.
        if (lastOpened == 0L || !runCatching { lastRow.requestFocus() }.isSuccess) runCatching { firstTab.requestFocus() }
    }

    val list = (results ?: shown).filter { it.kind in tab.kinds }

    Column(Modifier.fillMaxSize().background(Bg)) {
        LazyRow(
            Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(Tab.entries.size) { i ->
                val t = Tab.entries[i]
                Chip(t.label, t == tab, if (i == 0) Modifier.focusRequester(firstTab) else Modifier) { tab = t }
            }
            item { Spacer(Modifier.size(24.dp)) }
            item { Chip(if (searching) "关闭搜索" else "搜索", searching) { searching = !searching; if (!searching) query = "" } }
            item { Chip("退出登录", false) { askLogout = true } }
        }
        if (searching) {
            SearchField(query, "搜索对话、频道、群组", Modifier.padding(horizontal = 24.dp)) { query = it }
        }
        loadError?.let { Text("加载对话失败：$it", color = Color(0xFFFF8A80), modifier = Modifier.padding(horizontal = 24.dp)) }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (searching && query.isNotBlank()) "没有找到" else "加载中…", color = TextDim, fontSize = 18.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(300.dp),
                state = rememberLazyGridState(),
                contentPadding = PaddingValues(24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(list, key = { it.id }) {
                    ChatRow(it, if (it.id == lastOpened) Modifier.focusRequester(lastRow) else Modifier) { onOpen(it) }
                }
            }
        }
    }

    if (askLogout) {
        AlertDialog(
            onDismissRequest = { askLogout = false },
            title = { Text("退出登录？") },
            text = { Text("退出后需要重新扫码登录，本机缓存的视频也会被清除。") },
            confirmButton = { TextButton({ askLogout = false; Tg.logOut() }) { Text("退出") } },
            dismissButton = { TextButton({ askLogout = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ChatRow(c: ChatItem, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().height(76.dp).focusCard(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val avatar = Modifier.size(52.dp).clip(CircleShape)
        when {
            c.kind == ChatKind.SAVED -> Box(avatar.background(Accent), contentAlignment = Alignment.Center) {
                Text("★", color = Color.White, fontSize = 24.sp)
            }
            c.photoFileId != 0 -> TgImage(c.photoFileId, c.mini, avatar, maxPx = 160)
            else -> LetterAvatar(c.title, avatar)
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, color = Color.White, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val sub = buildString {
                append(when (c.kind) {
                    ChatKind.CHANNEL -> "频道"; ChatKind.GROUP -> "群组"; ChatKind.PRIVATE -> "私聊"; ChatKind.SAVED -> "收藏夹"; else -> ""
                })
                if (c.archived) append(" · 已归档")
                formatDate(c.lastDate).takeIf { it.isNotEmpty() }?.let { append(" · ").append(it) }
            }
            Text(sub, color = TextDim, fontSize = 14.sp, maxLines = 1)
        }
    }
}

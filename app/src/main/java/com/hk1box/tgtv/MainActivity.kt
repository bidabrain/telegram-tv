package com.hk1box.tgtv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hk1box.tgtv.tg.ChatItem
import com.hk1box.tgtv.tg.Chats
import com.hk1box.tgtv.tg.Tg
import com.hk1box.tgtv.ui.AppTheme
import com.hk1box.tgtv.ui.Bg
import com.hk1box.tgtv.ui.ChatListScreen
import com.hk1box.tgtv.ui.LoginScreen
import com.hk1box.tgtv.ui.VideoGridScreen
import org.drinkless.tdlib.TdApi

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) { Root() }
            }
        }
    }
}

@Composable
private fun Root() {
    if (!Tg.configured) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "这个安装包编译时没有配置 Telegram api_id / api_hash。\n请按 telegram-tv/README.md 配置后重新编译。",
                color = Color.White, fontSize = 20.sp, textAlign = TextAlign.Center,
            )
        }
        return
    }
    val auth by Tg.auth.collectAsState()
    if (auth !is TdApi.AuthorizationStateReady) {
        LoginScreen(auth)
        return
    }
    // Two-level navigation: chat list → videos of one chat. The player is its own activity.
    var openChatId by rememberSaveable { mutableStateOf(0L) }
    val chat: ChatItem? = if (openChatId != 0L) Tg.chats[openChatId]?.let { Chats.item(it) } else null
    val holder = rememberSaveableStateHolder()
    var lastOpened by rememberSaveable { mutableStateOf(0L) }
    if (chat == null) {
        holder.SaveableStateProvider("chats") {
            ChatListScreen(lastOpened, onOpen = { openChatId = it.id; lastOpened = it.id })
        }
    } else {
        BackHandler { openChatId = 0L }
        VideoGridScreen(chat)
    }
}

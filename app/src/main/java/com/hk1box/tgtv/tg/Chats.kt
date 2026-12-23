package com.hk1box.tgtv.tg

import org.drinkless.tdlib.TdApi

enum class ChatKind { SAVED, CHANNEL, GROUP, PRIVATE, OTHER }

data class ChatItem(
    val id: Long,
    val title: String,
    val kind: ChatKind,
    val photoFileId: Int,
    val mini: ByteArray?,
    val lastDate: Int,
    val order: Long,
    val archived: Boolean,
)

object Chats {
    /** Loads the main and archive chat lists into [Tg.chats] (TDLib sends them as updates). */
    suspend fun loadAll() {
        for (list in listOf(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
            for (i in 0 until 30) { // up to ~3000 chats per list
                try {
                    Tg.send(TdApi.LoadChats(list, 100))
                } catch (e: TgException) {
                    if (e.error.code == 404) break // whole list loaded
                    throw e
                }
            }
        }
    }

    fun kindOf(chat: TdApi.Chat): ChatKind = when (val t = chat.type) {
        is TdApi.ChatTypePrivate -> if (t.userId == Tg.myUserId && Tg.myUserId != 0L) ChatKind.SAVED else ChatKind.PRIVATE
        is TdApi.ChatTypeBasicGroup -> ChatKind.GROUP
        is TdApi.ChatTypeSupergroup -> if (t.isChannel) ChatKind.CHANNEL else ChatKind.GROUP
        else -> ChatKind.OTHER
    }

    fun item(chat: TdApi.Chat): ChatItem = synchronized(chat) {
        val main = chat.positions.firstOrNull { it.list is TdApi.ChatListMain }
        val arch = chat.positions.firstOrNull { it.list is TdApi.ChatListArchive }
        val kind = kindOf(chat)
        ChatItem(
            id = chat.id,
            title = if (kind == ChatKind.SAVED) "收藏夹" else chat.title.ifBlank { "（无名称）" },
            kind = kind,
            photoFileId = if (kind == ChatKind.SAVED) 0 else chat.photo?.small?.id ?: 0,
            mini = chat.photo?.minithumbnail?.data,
            lastDate = chat.lastMessage?.date ?: 0,
            order = main?.order ?: arch?.order ?: 0L,
            archived = main == null && arch != null,
        )
    }

    /** All known chats in list order: Saved Messages first, then the main list, then the archive. */
    fun snapshot(): List<ChatItem> = Tg.chats.values
        .map { item(it) }
        .filter { it.kind != ChatKind.OTHER && (it.order != 0L || it.kind == ChatKind.SAVED) }
        .sortedWith(
            compareBy<ChatItem> { if (it.kind == ChatKind.SAVED) 0 else if (it.archived) 2 else 1 }
                .thenByDescending { it.order }
        )

    /** Local search in titles/usernames, then the server (public channels/groups not joined yet). */
    suspend fun search(query: String): List<ChatItem> {
        val ids = LinkedHashSet<Long>()
        runCatching { ids += Tg.send(TdApi.SearchChats(query, null, 100)).chatIds.toList() }
        runCatching { ids += Tg.send(TdApi.SearchChatsOnServer(query, null, 50)).chatIds.toList() }
        return ids.mapNotNull { id ->
            val chat = Tg.chats[id] ?: runCatching { Tg.send(TdApi.GetChat(id)) }.getOrNull()
            chat?.let { item(it) }?.takeIf { it.kind != ChatKind.OTHER }
        }
    }
}

package com.hk1box.tgtv.tg

import kotlinx.coroutines.sync.withLock
import org.drinkless.tdlib.TdApi

data class VideoItem(
    val chatId: Long,
    val messageId: Long,
    val date: Int,
    val title: String,
    val duration: Int, // seconds, 0 if unknown (videos sent as files)
    val width: Int,
    val height: Int,
    val fileId: Int,
    val size: Long,
    val mime: String,
    val thumbFileId: Int,
    val mini: ByteArray?,
)

private val VIDEO_EXT = setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "flv", "3gp", "mpg", "mpeg", "wmv")

fun videoOf(m: TdApi.Message): VideoItem? {
    return when (val c = m.content) {
        is TdApi.MessageVideo -> {
            val v = c.video
            VideoItem(
                chatId = m.chatId, messageId = m.id, date = m.date,
                title = titleOf(c.caption?.text, v.fileName),
                duration = v.duration, width = v.width, height = v.height,
                fileId = v.video.id, size = fileSize(v.video), mime = v.mimeType,
                thumbFileId = v.thumbnail?.file?.id ?: 0, mini = v.minithumbnail?.data,
            )
        }
        is TdApi.MessageDocument -> {
            val d = c.document
            val ext = d.fileName.substringAfterLast('.', "").lowercase()
            if (!d.mimeType.startsWith("video/") && ext !in VIDEO_EXT) return null
            VideoItem(
                chatId = m.chatId, messageId = m.id, date = m.date,
                title = titleOf(c.caption?.text, d.fileName),
                duration = 0, width = 0, height = 0,
                fileId = d.document.id, size = fileSize(d.document), mime = d.mimeType,
                thumbFileId = d.thumbnail?.file?.id ?: 0, mini = d.minithumbnail?.data,
            )
        }
        else -> null
    }
}

fun fileSize(f: TdApi.File): Long = if (f.size > 0) f.size else f.expectedSize

private fun titleOf(caption: String?, fileName: String?): String {
    val line = caption?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
    return when {
        !line.isNullOrEmpty() -> line
        !fileName.isNullOrBlank() -> fileName
        else -> ""
    }
}

/**
 * Pages through the videos of one chat, newest first. Telegram searches plain videos and
 * documents separately, so two server-side searches are merged by message id.
 */
class VideoPager(private val chatId: Long, private val query: String) {
    /** Everything loaded so far, newest first. Shared by the grid and the player's playlist. */
    val items = androidx.compose.runtime.mutableStateListOf<VideoItem>()
    private val mutex = kotlinx.coroutines.sync.Mutex()

    /** Loads the next page into [items] (call from the main thread). Returns how many were added. */
    suspend fun loadMore(): Int = mutex.withLock {
        if (finished) return@withLock 0
        val page = next()
        items += page
        page.size
    }

    private class Stream(val filter: TdApi.SearchMessagesFilter) {
        var from = 0L
        var done = false
        var lowest = Long.MAX_VALUE // smallest message id fetched so far
        val buffer = ArrayList<VideoItem>()
    }

    private val streams = listOf(Stream(TdApi.SearchMessagesFilterVideo()), Stream(TdApi.SearchMessagesFilterDocument()))
    private val seen = HashSet<Long>()

    val finished: Boolean get() = streams.all { it.done && it.buffer.isEmpty() }

    /** Returns the next items (may be empty only when [finished]). */
    private suspend fun next(): List<VideoItem> {
        repeat(8) {
            for (s in streams) if (!s.done && s.buffer.size < 20) fetch(s)
            // Everything newer than the oldest message any unfinished stream has reached is complete.
            val bound = streams.filter { !it.done }.maxOfOrNull { it.lowest } ?: Long.MIN_VALUE
            val out = streams.flatMap { s -> s.buffer.filter { it.messageId >= bound } }
                .sortedByDescending { it.messageId }
            if (out.isNotEmpty() || finished) {
                for (s in streams) s.buffer.removeAll { it.messageId >= bound }
                return out
            }
        }
        return emptyList()
    }

    private suspend fun fetch(s: Stream) {
        val r = Tg.send(TdApi.SearchChatMessages().apply {
            this.chatId = this@VideoPager.chatId
            topicId = null
            query = this@VideoPager.query
            senderId = null
            fromMessageId = s.from
            offset = 0
            limit = 50
            filter = s.filter
        })
        for (m in r.messages) {
            s.lowest = minOf(s.lowest, m.id)
            val v = videoOf(m) ?: continue
            if (seen.add(v.messageId)) s.buffer += v
        }
        s.from = r.nextFromMessageId
        if (r.messages.isEmpty() || r.nextFromMessageId == 0L) s.done = true
    }
}

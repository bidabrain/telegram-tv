package com.hk1box.tgtv.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.hk1box.tgtv.tg.Tg
import com.hk1box.tgtv.tg.fileSize
import org.drinkless.tdlib.TdApi
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/**
 * Streams a Telegram file while TDLib downloads it: each open() asks TDLib to download from
 * the requested offset (so seeking jumps the download there), and read() returns whatever part
 * of the file is already on disk from the current position, waiting for more when needed.
 *
 * URI: tg://file/<fileId>
 */
@UnstableApi
class TdlibDataSource : BaseDataSource(/* isNetwork = */ true) {

    companion object {
        /** Files opened for playback, so the player can stop their downloads when it closes. */
        val openedFiles: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    }

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = TdlibDataSource()
    }

    private var uri: Uri? = null
    private var fileId = 0
    private var size = 0L
    private var position = 0L
    private var remaining = 0L
    private var path = ""
    private var raf: RandomAccessFile? = null
    private var opened = false
    private var lastRequest = 0L

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        fileId = dataSpec.uri.lastPathSegment?.toIntOrNull()
            ?: throw DataSourceException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        openedFiles += fileId
        transferInitializing(dataSpec)
        val f = Tg.sendSync(TdApi.GetFile(fileId))
        size = fileSize(f)
        position = dataSpec.position
        if (size > 0 && position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        remaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            size > 0 -> size - position
            else -> C.LENGTH_UNSET.toLong()
        }
        requestDownload(force = true)
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    private fun requestDownload(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastRequest < 2000) return
        lastRequest = now
        // Highest priority; limit 0 = download from the offset to the end of the file.
        val f = Tg.sendSync(TdApi.DownloadFile(fileId, 32, position, 0, false))
        updatePath(f)
    }

    private fun updatePath(f: TdApi.File) {
        if (f.local.path.isNotEmpty() && f.local.path != path) {
            raf?.close()
            raf = null
            path = f.local.path
        }
        if (size <= 0) size = fileSize(f)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (size > 0 && position >= size) return C.RESULT_END_OF_INPUT
        val want = if (remaining == C.LENGTH_UNSET.toLong()) length.toLong() else minOf(length.toLong(), remaining)
        val deadline = System.currentTimeMillis() + 60_000
        while (true) {
            if (Thread.interrupted()) throw InterruptedIOException()
            val avail = Tg.sendSync(TdApi.GetFileDownloadedPrefixSize(fileId, position)).size
            if (avail > 0) {
                if (path.isEmpty()) updatePath(Tg.sendSync(TdApi.GetFile(fileId)))
                val n = readLocal(buffer, offset, minOf(want, avail).toInt())
                if (n > 0) {
                    position += n
                    if (remaining != C.LENGTH_UNSET.toLong()) remaining -= n
                    bytesTransferred(n)
                    return n
                }
            }
            val f = Tg.sendSync(TdApi.GetFile(fileId))
            updatePath(f)
            if (f.local.isDownloadingCompleted && size > 0 && position >= size) return C.RESULT_END_OF_INPUT
            if (!f.local.isDownloadingActive || f.local.downloadOffset > position) requestDownload(force = false)
            if (System.currentTimeMillis() > deadline) {
                throw DataSourceException(IOException("下载超时"), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
            }
            try {
                Thread.sleep(40)
            } catch (e: InterruptedException) {
                throw InterruptedIOException()
            }
        }
    }

    private fun readLocal(buffer: ByteArray, offset: Int, length: Int): Int {
        if (path.isEmpty()) return 0
        val r = raf ?: RandomAccessFile(path, "r").also { raf = it }
        r.seek(position)
        return r.read(buffer, offset, length).coerceAtLeast(0)
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        raf?.close()
        raf = null
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

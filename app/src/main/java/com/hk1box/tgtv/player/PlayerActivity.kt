package com.hk1box.tgtv.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import com.hk1box.tgtv.tg.Playlist
import com.hk1box.tgtv.tg.Tg
import com.hk1box.tgtv.tg.VideoItem
import com.hk1box.tgtv.tg.VideoPager
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * Full-screen player. Touch: the standard Media3 controls. Remote control while the controls
 * are hidden: OK = play/pause, left/right = -10 s / +10 s, up/down = show the controls.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : Activity() {

    companion object {
        private const val EXTRA_FILE = "file"
        private const val EXTRA_TITLE = "title"
        private const val SEEK_MS = 10_000L

        fun start(context: Context, fileId: Int, title: String) {
            context.startActivity(
                Intent(context, PlayerActivity::class.java)
                    .putExtra(EXTRA_FILE, fileId)
                    .putExtra(EXTRA_TITLE, title)
            )
        }
    }

    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private var fileId = 0
    private var resumeAt = C.TIME_UNSET
    private var resumeIndex = -1
    private lateinit var titleView: TextView
    private val scope = MainScope()
    private var pager: VideoPager? = null
    private var queued = 0 // how many of pager.items are in the player's playlist
    private var loadingMore = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fileId = intent.getIntExtra(EXTRA_FILE, 0)
        resumeAt = savedInstanceState?.getLong("pos", C.TIME_UNSET) ?: C.TIME_UNSET
        resumeIndex = savedInstanceState?.getInt("index", -1) ?: -1
        pager = Playlist.pager?.takeIf { p -> p.items.getOrNull(Playlist.startIndex)?.fileId == fileId }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        view = PlayerView(this).apply {
            setShowNextButton(true)
            setShowPreviousButton(true)
            controllerShowTimeoutMs = 4000
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            keepScreenOn = true
        }
        titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            maxLines = 2
            setPadding(48, 32, 48, 48)
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC000000.toInt(), 0))
            text = intent.getStringExtra(EXTRA_TITLE) ?: ""
        }
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { titleView.visibility = it })
        setContentView(FrameLayout(this).apply {
            addView(view)
            addView(titleView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        })
        // Left/right on the focused progress bar also jumps 10 s per press.
        view.findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.setKeyTimeIncrement(SEEK_MS)
    }

    override fun onStart() {
        super.onStart()
        val p = ExoPlayer.Builder(this)
            .setRenderersFactory(DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setLoadControl(
                // Telegram data arrives in chunks; buffer a bit more than the default.
                DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 120_000, 1_500, 3_000).build()
            )
            .setMediaSourceFactory(ProgressiveMediaSource.Factory(TdlibDataSource.Factory()))
            .setSeekBackIncrementMs(SEEK_MS)
            .setSeekForwardIncrementMs(SEEK_MS)
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@PlayerActivity, "播放出错：${error.errorCodeName}\n${error.cause?.message ?: ""}", Toast.LENGTH_LONG).show()
                // Continuous play: skip a video that cannot be played.
                if (p.hasNextMediaItem()) {
                    p.seekToNextMediaItem()
                    p.prepare()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                onItemChanged(p)
            }
        })

        // Playlist: every video loaded in the grid, starting at the one that was clicked; more are
        // loaded as playback nears the end. Without a grid list (e.g. after the process was
        // restarted) just the one video.
        val pg = pager
        val list = pg?.items?.toList() ?: emptyList()
        if (pg != null && list.isNotEmpty()) {
            queued = list.size
            val start = if (resumeIndex in list.indices) resumeIndex else Playlist.startIndex
            p.setMediaItems(list.map { mediaItem(it) }, start, if (resumeAt != C.TIME_UNSET) resumeAt else 0L)
        } else {
            p.setMediaItem(MediaItem.Builder().setUri("tg://file/$fileId").build(), if (resumeAt != C.TIME_UNSET) resumeAt else 0L)
        }
        p.playWhenReady = true
        p.prepare()
        view.player = p
        player = p
        onItemChanged(p)
    }

    private fun mediaItem(v: VideoItem): MediaItem = MediaItem.Builder()
        .setUri("tg://file/${v.fileId}")
        .setMediaId(v.messageId.toString())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(v.title).build())
        .build()

    private fun onItemChanged(p: Player) {
        val item = p.currentMediaItem ?: return
        item.mediaId.toLongOrNull()?.let { Playlist.lastPlayedMessageId = it }
        item.mediaMetadata.title?.let { titleView.text = it }
        // Near the end of what is queued: load the next page of the chat and append it.
        val pg = pager ?: return
        if (!loadingMore && !pg.finished && p.currentMediaItemIndex >= p.mediaItemCount - 3) {
            loadingMore = true
            scope.launch {
                try {
                    pg.loadMore()
                    val all = pg.items
                    val pl = player
                    if (pl != null && all.size > queued) {
                        pl.addMediaItems(all.subList(queued, all.size).map { mediaItem(it) })
                        queued = all.size
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                } finally {
                    loadingMore = false
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        player?.let { resumeAt = it.currentPosition; resumeIndex = it.currentMediaItemIndex; it.release() }
        player = null
        view.player = null
        // Stop downloading what we are no longer watching (the downloaded parts stay cached).
        for (id in TdlibDataSource.openedFiles) Tg.sendAsync(TdApi.CancelDownloadFile(id, false))
        TdlibDataSource.openedFiles.clear()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("pos", player?.currentPosition ?: resumeAt)
        outState.putInt("index", player?.currentMediaItemIndex ?: resumeIndex)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val p = player
        if (p != null && event.action == KeyEvent.ACTION_DOWN) when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (p.hasNextMediaItem()) p.seekToNextMediaItem(); view.showController(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (p.hasPreviousMediaItem()) p.seekToPreviousMediaItem(); view.showController(); return true }
        }
        if (p != null && !view.isControllerFullyVisible && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.repeatCount == 0) {
                        if (p.isPlaying) p.pause() else p.play()
                        view.showController()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> { p.seekBack(); flashController(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { p.seekForward(); flashController(); return true }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                    view.showController(); return true
                }
            }
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && view.isControllerFullyVisible) {
            view.hideController()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN && view.isControllerFullyVisible) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Shows the progress bar after a seek without stealing focus from the next key press. */
    private fun flashController() {
        view.showController()
        view.findViewById<View>(androidx.media3.ui.R.id.exo_progress)?.requestFocus()
    }
}

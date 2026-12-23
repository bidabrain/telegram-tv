package com.hk1box.tgtv.tg

/** Hands the grid's video list to the player (same process), and the last played video back. */
object Playlist {
    var pager: VideoPager? = null
    var startIndex = 0
    @Volatile var lastPlayedMessageId = 0L
}

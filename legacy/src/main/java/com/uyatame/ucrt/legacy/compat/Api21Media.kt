package com.uyatame.ucrt.legacy.compat

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import com.uyatame.ucrt.legacy.LegacyApp

/** Android 5.0 から: ロック画面・ボタンの操作(MediaSession) */
@android.annotation.TargetApi(21) // 呼ぶ側で Android の版を確かめてから使う(lint に知らせる印)
object Api21Media {
    private var session: MediaSession? = null
    private var lastMeta = ""

    private fun session(ctx: Context): MediaSession {
        session?.let { return it }
        val s = MediaSession(ctx.applicationContext, "UCRT Legacy")
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = LegacyApp.app.player.resume()
            override fun onPause() = LegacyApp.app.player.pause()
            override fun onSkipToNext() = LegacyApp.app.player.next()
            override fun onSkipToPrevious() = LegacyApp.app.player.prev()
            override fun onStop() = LegacyApp.app.player.pause()
            override fun onSeekTo(pos: Long) = LegacyApp.app.player.seek(pos)
        })
        @Suppress("DEPRECATION")
        s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        session = s
        return s
    }

    fun update(ctx: Context, title: String, artist: String, album: String, durMs: Long, posMs: Long, playing: Boolean, art: Bitmap?) {
        val s = session(ctx)
        val key = "$title/$artist/$album/$durMs/${art?.let { System.identityHashCode(it) } ?: 0}"
        if (key != lastMeta) {
            lastMeta = key
            val m = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, durMs)
            if (art != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
            s.setMetadata(m.build())
        }
        // 再生・一時停止も位置も前回の続きのままなら送らない(Bluetooth の機器や車へ同じ知らせを送らないように)
        if (!stateGate.changed(key, playing, posMs)) { if (!s.isActive) s.isActive = true; return }
        val st = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO,
            )
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, posMs, if (playing) 1f else 0f)
            .build()
        s.setPlaybackState(st)
        if (!s.isActive) s.isActive = true
    }

    /**
     * 通知を Android 標準のメディアの形にする(ジャケット・ボタン 3 つ。ロック画面にも出る)。
     * compact: 小さく畳んだときに出すボタンの番号
     */
    fun style(ctx: Context, b: android.app.Notification.Builder) {
        b.setStyle(android.app.Notification.MediaStyle().setMediaSession(session(ctx).sessionToken).setShowActionsInCompactView(0, 1, 2))
        // UCRT のロック画面を使っていて、確実に出せるときは、システムのロック画面に再生の通知を出さない(二重にならないように。本家と同じ)
        b.setVisibility(
            if (com.uyatame.ucrt.legacy.LockGuard.enabled && com.uyatame.ucrt.legacy.LockGuard.canStartFromBackground(ctx)) android.app.Notification.VISIBILITY_SECRET
            else android.app.Notification.VISIBILITY_PUBLIC,
        )
    }

    private val stateGate = com.uyatame.ucrt.player.PlaybackStateGate()

    fun stop() {
        stateGate.reset()
        val s = session ?: return
        s.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_STOPPED, 0, 0f).build())
        s.isActive = false
    }
}

package com.uyatame.ucrt

import com.uyatame.ucrt.fluent.FluentIcons
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import com.uyatame.ucrt.fluent.Icon
import com.uyatame.ucrt.fluent.IconButton
import com.uyatame.ucrt.fluent.FluentTheme
import com.uyatame.ucrt.fluent.Surface
import com.uyatame.ucrt.fluent.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.player.ExternalMedia

/**
 * ほかの音楽アプリ(ストリーミングサービスなど)で再生中の曲。ストリーミングのタブに出し、タップで再生画面を開く
 * (onOpen を渡せば、その画面を開く。Spotify の機能を使っているときの Spotify の再生画面など)
 */
@Composable
fun ExternalNowPlayingCard(vm: MainViewModel, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null) {
    val n = ExternalMedia.now ?: return
    Surface(
        onClick = { if (onOpen != null) onOpen() else vm.externalPlayerOpen = true },
        shape = RoundedCornerShape(themedCorner(16.dp)),
        color = FluentTheme.colors.brandBackgroundTint,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ExternalArt(n, Modifier.size(56.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    S(R.string.playing_in_app, n.appName), style = FluentTheme.typography.caption2,
                    color = FluentTheme.colors.brandForegroundTint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(n.title, style = FluentTheme.typography.body2Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (n.artist.isNotEmpty()) {
                    Text(
                        n.artist, style = FluentTheme.typography.caption1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = FluentTheme.colors.brandForegroundTint,
                    )
                }
            }
            if (n.canPrev) IconButton({ ExternalMedia.previous() }) { Icon(AppIcons.SkipPrevious, S(R.string.previous_track)) }
            IconButton({ ExternalMedia.playPause() }) {
                Icon(if (n.playing) AppIcons.Pause else FluentIcons.Play, if (n.playing) S(R.string.pause) else S(R.string.play))
            }
            if (n.canNext) IconButton({ ExternalMedia.next() }) { Icon(AppIcons.SkipNext, S(R.string.next_track)) }
        }
    }
}

@Composable
private fun ExternalArt(n: ExternalMedia.NowPlaying, modifier: Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(themedCorner(10.dp))).background(FluentTheme.colors.background5),
        contentAlignment = Alignment.Center,
    ) {
        val art = n.art
        if (art != null) Image(art, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        else Icon(AppIcons.MusicNote, null, tint = FluentTheme.colors.foreground2)
    }
}

package com.uyatame.ucrt

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.uyatame.ucrt.fluent.FluentIcons

/**
 * アプリで使うアイコン。Fluent UI System Icons にあるものはそれを使い、
 * 無いもの(AirPlay・ハイレゾの印)だけアプリ独自の形にする
 */
object AppIcons {
    private fun icon(name: String, path: String, evenOdd: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = com.uyatame.ucrt.fluent.FluentIcons.anchorMoves(addPathNodes(path)),
                pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = SolidColor(Color.Black),
            )
            .build()

    val Pause: ImageVector get() = FluentIcons.Pause
    val Cast: ImageVector get() = FluentIcons.Cast
    val CastConnected: ImageVector get() = FluentIcons.CastConnected
    val SkipNext: ImageVector get() = FluentIcons.Next
    val SkipPrevious: ImageVector get() = FluentIcons.Previous
    val Eject: ImageVector get() = FluentIcons.Eject
    val Album: ImageVector get() = FluentIcons.Album
    val MusicNote: ImageVector get() = FluentIcons.MusicNote
    /** ストリーミングのタブ */
    val Cloud: ImageVector get() = FluentIcons.Cloud
    val Download: ImageVector get() = FluentIcons.Download
    val Upload: ImageVector get() = FluentIcons.Upload
    val Library: ImageVector get() = FluentIcons.Library
    val Shuffle: ImageVector get() = FluentIcons.Shuffle
    val Repeat: ImageVector get() = FluentIcons.Repeat
    val RepeatOne: ImageVector get() = FluentIcons.RepeatOne
    val Grid: ImageVector get() = FluentIcons.Grid
    val ListView: ImageVector get() = FluentIcons.ListView
    val Tune: ImageVector get() = FluentIcons.Tune
    val Smartphone: ImageVector get() = FluentIcons.Smartphone
    val Headphones: ImageVector get() = FluentIcons.Headphones
    val Usb: ImageVector get() = FluentIcons.Usb
    val Bluetooth: ImageVector get() = FluentIcons.Bluetooth
    val Speaker: ImageVector get() = FluentIcons.Speaker
    /** AirPlay (画面+三角。Flaticon 系の標準的な AirPlay マーク) */
    val AirPlay: ImageVector = ImageVector.Builder("AirPlay", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = addPathNodes("M5,3.5h14a2.5,2.5 0 0 1 2.5,2.5v9A2.5,2.5 0 0 1 19,17.5H5A2.5,2.5 0 0 1 2.5,15V6A2.5,2.5 0 0 1 5,3.5zM5.5,6.5h13V14h-13z"),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.Black),
        )
        .addPath(
            pathData = addPathNodes("M12,11.5L18.2,21H5.8z"),
            fill = SolidColor(Color.Black),
        )
        .build()
    val Queue: ImageVector get() = FluentIcons.Queue
    val PlaylistAdd: ImageVector get() = FluentIcons.PlaylistAdd
    val PlayNext: ImageVector get() = FluentIcons.PlayNext
    val Lyrics: ImageVector get() = FluentIcons.Lyrics
    val Timer: ImageVector get() = FluentIcons.Timer
    val Network: ImageVector get() = FluentIcons.Network
    val Folder: ImageVector get() = FluentIcons.Folder
    val Genre: ImageVector get() = FluentIcons.Genre
    val History: ImageVector get() = FluentIcons.History
    val NewAdded: ImageVector get() = FluentIcons.NewAdded
    val Trending: ImageVector get() = FluentIcons.Trending
    val HiRes = icon(
        "HiRes",
        "M19,4H5c-1.11,0 -2,0.9 -2,2v12c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2zM11,15H9.5v-2h-2v2H6V9h1.5v2.5h2V9H11v6zM18,14c0,0.55 -0.45,1 -1,1h-0.75v1.5h-1.5V15H14c-0.55,0 -1,-0.45 -1,-1v-4c0,-0.55 0.45,-1 1,-1h3c0.55,0 1,0.45 1,1v4zM14.5,13.5h2v-3h-2v3z",
        evenOdd = true,
    )
    val Volume: ImageVector get() = FluentIcons.Volume
    val DragHandle: ImageVector get() = FluentIcons.DragHandle
    val Bars: ImageVector get() = FluentIcons.Bars
    /** 「アプリ」のタブ(9 つの点の格子。ホーム画面として使うとき) */
    val Apps: ImageVector get() = FluentIcons.Apps
    /** アップサンプルのタブ(波形) */
    val Upsample: ImageVector get() = FluentIcons.Upsample
}

package com.uyatame.ucrt

import android.app.Application

/** アプリ全体の初期化(どの画面・サービス・ウィジェットよりも先に動く) */
class UcrtApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Strings.init(this)
        // 曲情報の書き換えなどで、保存場所の URI から実際のファイルを求められるようにする
        FileUris.resolver = { com.uyatame.ucrt.library.StorageAccess.fileOf(it) }
        // 周波数の変換に SoX Resampler を使えるようにする(使うかは設定。部品が無いビルドでは内蔵の変換のまま)
        com.uyatame.ucrt.player.Soxr.install()
        // 浮かぶ歌詞(設定でオンのときだけ出す)のために、アプリの画面が見えているかを数える
        FloatingLyrics.install(this)
        // AirPlay 受信機 (Phase 2: 発見まで。失敗してもアプリの起動は止めない)
        // AirPlay 受信機は設定 (ストリーミングのタブ) に従って MainViewModel が起動する
    }
}

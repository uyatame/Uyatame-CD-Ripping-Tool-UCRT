package com.uyatame.ucrt.data

import com.uyatame.ucrt.R
import com.uyatame.ucrt.S

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

// 設定のファイルが壊れていても起動できるよう、壊れていれば初期値に戻す
val Context.dataStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler {
        androidx.datastore.preferences.core.emptyPreferences()
    },
)

/** test0.12.1 までの「Calm ダーク」のテーマの id(いつも暗い)。今は themeMode の「ダーク」で表す */
internal const val OLD_DARK_THEME = "sumi"

/** 使う明るさ(0 = 自動、1 = ライト、2 = ダーク)。前の版や書き出した設定で「Calm ダーク」だった場合はダーク */
internal fun effectiveThemeMode(storedTheme: String?, mode: Int): Int = if (storedTheme == OLD_DARK_THEME) 2 else mode.coerceIn(0, 2)

data class AppSettings(
    val format: AudioFormat = AudioFormat.FLAC,
    val flacLevel: Int = 5,
    val aacKbps: Int = 256,
    val mp3Kbps: Int = 320,
    val mp3Quality: Int = 2,
    /** FLAC・MP3 の変換に FFmpeg を使う(動かない端末では、アプリ内蔵の変換を使う) */
    val useFfmpeg: Boolean = true,
    val speedX: Int = 0,
    val sectorsPerRead: Int = 13,
    val retries: Int = 5,
    val useC2: Boolean = false,
    val abortOnError: Boolean = false,
    val offsetSamples: Int = 0,
    /** ドライブの読み取りオフセットを、AccurateRip のドライブ一覧から自動で決める(手で変えたらオフ) */
    val offsetAuto: Boolean = true,
    /** 確実に読むモード(2 回読んで一致を確かめる。時間は約 2 倍) */
    val secureRip: Boolean = false,
    /** AccurateRip で、取り込んだ曲が正しく読めたかを確かめる */
    val arVerify: Boolean = true,
    /** 全曲を取り込んだあと、CUETools DB(CTDB)で照合し、違っていれば直す */
    val ctdbVerify: Boolean = true,
    /** CTDB でも直せず AccurateRip とも合わなかった曲の、C2 で位置の分かる短い欠けを、前後の波形から補う(標準はオフ) */
    val gapFill: Boolean = false,
    /** 取り込みの記録(.log)をアルバムのフォルダに保存する */
    val saveRipLog: Boolean = true,
    /** CUE シート(.cue)をアルバムのフォルダに保存する */
    val saveCue: Boolean = false,
    val ejectAfter: Boolean = false,
    val outputUri: String? = null,
    val libraryFolders: Set<String> = emptySet(),
    val folderMode: Int = 0,
    val fileNameMode: Int = 0,
    val autoMeta: Boolean = true,
    val useGnudb: Boolean = true,
    val contactEmail: String = "",
    val autoOpenDisc: Boolean = true,
    val saveCover: Boolean = true,
    val embedCover: Boolean = true,
    val cdPlaySpeed: Int = 4,
    val keepScreenOn: Boolean = true,
    val themeMode: Int = 0,
    /** タブレットモード: 0 = 自動(画面の短い辺が 600dp 以上)、1 = オン、2 = オフ */
    val tabletMode: Int = 0,
    /** 一覧(ライブラリ・再生リストなど)にジャケットを表示する */
    val listArt: Boolean = true,
    /** ダイナミックカラー(壁紙の色)。標準はオフ(Calm の落ち着いた青を使う) */
    val dynamicColor: Boolean = false,
    /** ダイナミックカラーを使わないときのテーマの色(ARGB。0 = 標準の青) */
    val themeColor: Int = 0,
    /** 文字の色(ARGB。0 = テーマの標準の色) */
    val textColor: Int = 0,
    /** UI のテーマ(UiThemes の id。組み込み・読み込んだもの) */
    val uiTheme: String = "classic",
    /** 画面下のナビゲーションバーを隠す(画面の下の端からスワイプすると一時的に出る) */
    val hideNavBar: Boolean = false,
    /** 曲ごとに埋め込まれたジャケットがあれば、曲の一覧と再生画面でそちらを出す */
    val trackArt: Boolean = true,
    /** ほかの音楽アプリ(ストリーミングサービスなど)の再生を表示・操作する(「通知へのアクセス」の許可も要る) */
    val externalMedia: Boolean = true,
    /** ストリーミングのタブで Spotify の機能(ログインしてライブラリを探し、公式 Spotify アプリで再生)を使う */
    val spotifyEnabled: Boolean = false,
    /** AirPlay 受信 (iPhone・iPad・Mac から受け取って UCRT で再生する) */
    val airplayEnabled: Boolean = false,
    /** AirPlay の送り先に出る受信機の名前 */
    val airplayName: String = "UCRT",
    /** AirPlay 2 として受ける(iPhone の新しい送り方。TCP で先まで受けるので途切れにくい)。false なら AirPlay 1 の互換モード */
    val airplay2: Boolean = true,
    /** USB DAC 直接出力の音切れ対策(試験的。端末の省電力で転送が遅れるのを防ぐ) */
    val usbStabilize: Boolean = true,
    /** ほかのアプリに音を取られて止めたあと、戻ってきたら自動で続きを再生する */
    val autoResume: Boolean = true,
    /** リスト(アルバム・アーティスト・プレイリストなど)を最後まで再生したら、次のリストを続けて再生する */
    val autoNextList: Boolean = false,
    /** ジャケットを右へスワイプしたとき: 0 = 戻るボタンと同じ(3 秒より後なら頭出し)、1 = いつも前の曲へ */
    val swipePrevMode: Int = 0,
    /** Android Auto(試験的)で、車の画面にライブラリを出す */
    val androidAuto: Boolean = true,
    /** DAC を常に起こしておく(ほかのアプリの再生にも効く。試験的) */
    val dacKeepAlive: Boolean = false,
    /** 起こしておく機器: 0 = 自動、1 = USB DAC、2 = イヤホン端子 */
    val dacKeepAliveTarget: Int = 0,
    /** アップサンプルのタブの設定(DSRE・DSD 変換) */
    val upSpec: com.uyatame.ucrt.convert.ConvertSpec = com.uyatame.ucrt.convert.ConvertSpec(),
    /** アップサンプルの書き出し先のフォルダ(SAF のツリー。null なら未設定) */
    val upOutUri: String? = null,
    /** 保存した DSRE のプリセット(JSON の配列) */
    val dsrePresets: String = "[]",
    /** 再生画面の操作ボタンの並び(R: リピート、P: 前、X: 再生、N: 次、S: シャッフル) */
    val controlOrder: String = "SPXNR",
    /** お気に入りの並び: 0 = 追加した順、1 = 曲名・アルバム名、2 = アーティスト、3 = アルバム(曲)・年(アルバム) */
    val favSort: Int = 0,
    /** 細かい音量(通常の出力で、アプリの中の音量を 0.5 dB ごとに変える) */
    val fineVolume: Boolean = false,
    /** ステータスバー(上の時計など)も隠して全画面にする */
    val hideStatusBar: Boolean = false,
    /** アプリの中の音量の段階(0〜200。200 = 0 dB) */
    val appVolumeStep: Int = 200,
    /** 本体の音量ボタンで USB DAC の音量を変える幅(1・2・4) */
    val usbVolumeStep: Int = 4,
    /** 音量ボタンで USB DAC の音量を変える(オフなら端末の音量) */
    val dacVolumeKeys: Boolean = true,
    /** 再生の画面のスペクトラムアナライザー(初めはオフ) */
    val spectrum: Boolean = false,
    /** 見せ方(SpectrumStyle) */
    val spectrumStyle: Int = 0,
    /** 声の帯域を強めて見せる */
    val spectrumVocal: Boolean = false,
    /** 計算する間隔(ミリ秒。8〜200) */
    val spectrumRefreshMs: Int = 24,
    /** 色(0 = 再生の画面の強調の色に合わせる) */
    val spectrumColor: Int = 0,
    /** 表示を遅らせる時間(ミリ秒。Bluetooth などで音が遅れて聞こえるときの補正。0〜500) */
    val spectrumDelayMs: Int = 0,
    /** スペクトラムの場所に出すもの(MeterShow: 0 = スペクトラム、1 = VU メーター、2 = 両方) */
    val meterShow: Int = 0,
    /** VU メーターの見せ方(0 = 針、1 = バー) */
    val vuStyle: Int = 0,
    /** 針の動き(0 = VU、1 = ピーク) */
    val vuMode: Int = 0,
    /** 0 VU にする音の大きさ(-dBFS。18 なら -18 dBFS) */
    val vuRefDb: Int = 18,
    /** バーを赤にする音の大きさ(-dBFS。6 なら -6 dBFS を超えた所) */
    val vuRedDb: Int = 6,
    /** バーのピークホールド */
    val vuHold: Boolean = true,
    /** 針の VU メーターの文字盤(0 = 暖色、1 = 寒色、2 = 白盤) */
    val vuFace: Int = 3,
    /** Calm の再生画面のメーターの場所(0 = ジャケットと並べる、1 = ジャケットと入れ替え、2 = 下の帯) */
    val meterPlace: Int = 0,
    /** ジャケットと並べるときの並べ方(0 = 上下に分ける、1 = ジャケットに重ねる、2 = ジャケット＋バー) */
    val meterArrange: Int = 0,
    /** 再生画面の時間の右側を残り時間にする(false = 曲の長さ) */
    val timeRemain: Boolean = false,
    /** 再生画面の背景(0 = アンビエント: ジャケットの基調色を暗くした地、1 = 和紙、2 = ジャケット、3 = なし: テーマの地の色) */
    val playerBg: Int = 0,
    /** ほかの画面(ホーム・ライブラリ・設定など)の背景(0 = 和紙、1 = なし) */
    val appBg: Int = 0,
    /** ライブラリのトップ(0 = アルバムの壁とチップ、1 = カテゴリーのアイコン) */
    val libTop: Int = 0,
    /** アルバムの壁の列数(2 か 3) */
    val albumCols: Int = 2,
    /** アルバムのジャケットに再生ボタンを重ねる */
    val coverPlay: Boolean = false,
    /** ホームアプリのときのドックのアプリ(「パッケージ/クラス」をカンマでつなぐ。空 = 電話・メッセージ・ブラウザ・カメラ) */
    val dockApps: String = "",
    val bitPerfect: Boolean = false,
    val usbDirect: Boolean = false,
    /** -1 = 自動(USB から音量を変えられる DAC は 50、変えられない DAC は 100) */
    val usbVolume: Int = -1,
    val dsdMode: Int = 0,
    val dsdSwap: Boolean = false,
    /** 内蔵 DAC(イヤホンジャックなど)に DoP で DSD を送ってみる(実験的。機種によっては雑音になるので、初めはオフ) */
    val builtinDop: Boolean = false,
    /** DAC ごとの、DSD と PCM の切り替えの待ち時間("vid:pid=ミリ秒" を「,」でつないだもの。無い DAC は標準の 1.2 秒) */
    val dsdSettleByDac: String = "",
    /** ロック画面(システムのロックの上に、再生画面を重ねて出す)。初めはオフ */
    val lockScreen: Boolean = false,
    /** ロック画面を解除するスワイプの向き: 0 = 上, 1 = 下, 2 = 左, 3 = 右 */
    val lockSwipe: Int = 0,
    /** ロック画面の出し方: 0 = 自動(直接 → だめならフルスクリーン通知)、1 = 直接だけ、2 = フルスクリーン通知だけ */
    val lockLaunch: Int = 0,
    /** 一時停止中もロック画面を出すか */
    val lockWhenPaused: Boolean = true,
    /** ロック画面の時計の場所: 0 = 上、1 = 下、2 = 出さない */
    val lockClock: Int = 0,
    /** ロック画面の時計の色(0 = 白) */
    val lockClockColor: Int = 0,
    /** ロック画面の向き(0 = 端末の設定に合わせる、1 = 縦、2 = 横、3 = 端末の向きに合わせて回す) */
    val lockOrientation: Int = 0,
    /** ロック画面のタブレットモード(0 = 自動(画面の短い辺が 600dp 以上)、1 = オン、2 = オフ)。オンなら、縦でもジャケットと操作を左右に並べる */
    val lockTablet: Int = 0,
    /** 端末がロックされていなくてもロック画面を出す(端末にロックをかけない DAP の使い方) */
    val lockAlways: Boolean = true,
    /** サイレントモード(通知音・着信音などを止める): 0 = オフ、1 = ホーム画面にしている間だけ、2 = いつも */
    val silentMode: Int = 0,
    /** 出力先(空なら自動。"種類|アドレス") */
    val outputDevice: String = "",
    val eqEnabled: Boolean = false,
    val eqPreset: Int = 0,
    val eqGains: String = "",
    val eqPreamp: Float = 0f,
    val eqAutoPreamp: Boolean = true,
    val libraryList: Boolean = false,
    /** フォルダの見せ方(0 = アルバムでまとめる(今まで)、1 = エクスプローラー(フォルダとファイル)) */
    val folderView: Int = 0,
    /** アルバムの発売年の並び: true = 古い順、false = 新しい順 */
    val albumYearAsc: Boolean = false,
    /** 一覧ごとの並べ替え(ListSorts の書き方。空 = どれも標準の並び) */
    val listSorts: String = "",
    /** 最近の検索語(新しい順に 5 件まで。改行で区切る) */
    val recentSearches: String = "",
    /** 下のメニュー(タブ)に出す画面(NavTabs の書き方。空 = 標準) */
    val navTabs: String = "",
    /** ナビゲーションの出し方(0 = 自動: ホームアプリのときはサイドメニュー / 1 = 下部バー / 2 = サイドメニュー) */
    val navStyle: Int = 0,
    /** 下部バーのアイコンの下に名前を出す */
    val navLabels: Boolean = false,
    val verboseLog: Boolean = false,
    /** ライブラリのトップに並べるカテゴリーの順番(カンマ区切り。先頭の "-" は非表示) */
    val libTiles: String = "",
    /** ギャップレス再生 */
    val gapless: Boolean = true,
    /** クロスフェードの長さ(秒。0 = しない) */
    val crossfadeSec: Int = 0,
    /** スリープタイマーで止めるとき、8 秒かけて音を小さくする */
    val sleepFade: Boolean = true,
    /** 同じアルバムの曲が続くときは、クロスフェードしない(ライブ盤などの曲間をそのままつなぐ) */
    val crossfadeKeepAlbum: Boolean = true,
    /** 再生の速さ(% 。100 = そのまま。50〜200) */
    val playSpeed: Int = 100,
    /** 聴いた曲を ListenBrainz に記録する */
    val lbEnabled: Boolean = false,
    /** ListenBrainz のユーザートークン(この端末の中だけに保存する) */
    val lbToken: String = "",
    /** ReplayGain(曲ごとの音の大きさをそろえる)。rgMode: 0 = 曲ごと、1 = アルバムごと。rgPreamp: 足す量(dB) */
    val rgEnabled: Boolean = false,
    val rgMode: Int = 0,
    val rgPreamp: Int = 0,
    val rgNoClip: Boolean = true,
    /** 値が無い曲を、再生している間に裏で解析する */
    val rgAuto: Boolean = false,
    /** ソースダイレクト: オンなら、イコライザーと DAR を使わずに音源のまま出す */
    val sourceDirect: Boolean = false,
    /** 起動したときに、新しい版が出ていないか確かめる */
    val updateCheck: Boolean = true,
    /** 「この版は通知しない」にした版 */
    val updateSkip: String = "",
    /** イコライザーの帯域(パラメトリック EQ。空なら以前の 10 バンドの eqGains から作る) */
    val eqBands: String = "",
    /** イコライザーの種類: 0 = シンプル(10 バンド)、1 = PRO(パラメトリック) */
    val eqMode: Int = 0,
    /** シンプルの 10 バンドの値(dB、カンマ区切り) */
    val eqSimpleGains: String = "",
    /** 保存したイコライザー(1 行に 1 つ。EqCustom.encode の形) */
    val eqCustom: String = "",
    /** DAR: 0 = オフ, 1 = PCM アップサンプリング, 2 = DSD に変換 */
    val darMode: Int = 0,
    /** 周波数の変換の方式: 0 = 内蔵、1 = SoX Resampler 高品質、2 = SoX Resampler 最高品質(部品が無ければ内蔵) */
    val resampler: Int = 0,
    /** SoX の変換の位相: 0 = 直線位相、1 = 中間位相、2 = 最小位相(内蔵の変換はいつも直線位相) */
    val resamplerPhase: Int = 0,
    /** SoX の急峻なフィルター(通過帯域を 20 kHz 近くまで平らに) */
    val resamplerSteep: Boolean = false,
    /** 再生画面でジャケットを隠す(背景と操作だけを出す。スワイプ・タップはそのまま) */
    val playerHideArt: Boolean = false,
    /** 見た目: 0 = Calm、1 = Liquid Glass */
    val look: Int = 0,
    /** ガラスの濃さ: 色付き(false = クリア) */
    val glassTinted: Boolean = false,
    /** 透明度を下げる */
    val glassReduce: Boolean = false,
    /** コントラストを上げる */
    val glassContrast: Boolean = false,
    /** 動きを減らす */
    val glassStill: Boolean = false,
    /** 傾きで光を動かす */
    val glassTilt: Boolean = true,
    /** 省電力と取り込み中は軽くする */
    val glassSave: Boolean = true,
    /** DAR の PCM アップサンプリングの上限: 0 = DAC の最大, 1 = 2 倍, 2 = 4 倍, 3 = 8 倍, 4 = 16 倍 */
    val darPcm: Int = 0,
    /** DAR の DSD 変換の周波数: 0 = DSD64, 1 = DSD128, 2 = DSD256 */
    val darDsd: Int = 0,
    /** DAR の DSD 変換で、48 kHz 系の音源を 48 kHz 系の DSD のまま送る(オフなら 44.1 kHz 系の DSD に合わせる。対応していない DAC が多いため) */
    val darDsd48: Boolean = false,
    /** DAR の PCM アップサンプリングを整数倍だけで行う(通常の出力で、整数倍にできない出力先なら仕方なく合わせる) */
    val darInteger: Boolean = true,
    /** 再生画面に出さないもの(名前を「,」でつなぐ。空 = すべて出す。PlayerShow) */
    val playerHide: String = "",
    /** 再生画面の上に、出力先と音量のボタンを出す(オフなら閉じると「⋮」だけにして、音質表示を広げる) */
    val playerTopButtons: Boolean = true,
    /** 曲名と再生バーの間に、歌詞を 1 行出す */
    val lyricLine: Boolean = true,
    /** 歌詞の訳と読み: 0 = 出さない、1 = 全画面の歌詞だけ、2 = 1 行の歌詞にも */
    val lyricSubs: Int = 1,
    /** 上の音質表示に、取り込みの照合の結果(AccurateRip・CTDB)を出す */
    val ripStatus: Boolean = true,
    /** 曲名の下に、DR・ラウドネス・ピークを出す(出す曲は裏で測る) */
    val trackStats: Boolean = false,
    /** 同じ曲の別の版があるとき、聴き比べの切り替えを出す */
    val abCompare: Boolean = false,
    /** ほかのアプリの上に歌詞の小窓を出す */
    val floatLyrics: Boolean = false,
    /** 歌詞の小窓を固定する(触っても動かず、下のアプリを操作できる) */
    val floatLyricsLock: Boolean = false,
    /** 歌詞の小窓の文字の大きさ: 0 = 小、1 = 中、2 = 大 */
    val floatLyricsSize: Int = 1,
    /** 使わない機能(名前を「,」でつなぐ。空 = すべて使う。Features) */
    val featuresOff: String = "",
    /** 最初の設定(保存先・ライブラリ・許可の案内)を終えたか */
    val setupDone: Boolean = false,
    /** 見終えた案内の版(SetupGuide。0 = まだ見ていない) */
    val setupSeen: Int = 0,
    /** 保存された設定を読み終えたか(読む前の初期値と区別する) */
    val loaded: Boolean = false,
    /** 保存された設定が 1 つでもあるか(なければ、入れたばかりの端末) */
    val anyPrefs: Boolean = false,
)

/** イコライザーの帯域(保存されていなければ、以前の 10 バンドの設定から作る) */
val AppSettings.eqBandList: List<com.uyatame.ucrt.player.EqBand>
    get() = if (eqBands.isNotEmpty()) com.uyatame.ucrt.player.ParamEq.decode(eqBands)
    else com.uyatame.ucrt.player.ParamEq.fromGains(com.uyatame.ucrt.player.EqBands.decode(eqGains))

/** シンプルのイコライザーの 10 バンドの値(保存されていなければ、以前の 10 バンドの設定) */
val AppSettings.eqSimpleList: FloatArray
    get() = com.uyatame.ucrt.player.EqBands.decode(eqSimpleGains.ifEmpty { eqGains })

/** 今の種類(シンプル・PRO)で実際に掛けるイコライザーの帯域 */
val AppSettings.eqCurrentBands: List<com.uyatame.ucrt.player.EqBand>
    get() = if (eqMode == 0) com.uyatame.ucrt.player.ParamEq.fromGains(eqSimpleList) else eqBandList

/** 実際にイコライザーを掛けるか(ソースダイレクトのときは掛けない) */
val AppSettings.eqActive: Boolean get() = eqEnabled && !sourceDirect

/** 実際に使う DAR の方式(ソースダイレクトのときはオフ) */
val AppSettings.darEffective: Int get() = if (sourceDirect) 0 else darMode

/** 実際に使う ReplayGain(0 = 使わない、1 = 曲ごと、2 = アルバムごと。ソースダイレクトでは使わない) */
val AppSettings.rgEffective: Int get() = if (sourceDirect || !rgEnabled) 0 else rgMode + 1

/** 出力方式: 0 = 通常, 2 = ビットパーフェクト(USB DAC 直接出力)。以前の版の bitPerfect もこちらに移す */
val AppSettings.outputMode: Int get() = if (usbDirect || bitPerfect) 2 else 0

fun AppSettings.presetIndex(): Int = QUALITY_PRESETS.indexOfFirst { p ->
    p.format == format && when (format) {
        AudioFormat.FLAC -> p.flacLevel == flacLevel
        AudioFormat.AAC -> p.aacKbps == aacKbps
        AudioFormat.MP3 -> p.mp3Kbps == mp3Kbps
        AudioFormat.WAV -> true
    }
}

fun AppSettings.qualityLabel(): String = when (format) {
    AudioFormat.FLAC -> S(R.string.flac_lossless)
    AudioFormat.AAC -> "AAC ${aacKbps}kbps"
    AudioFormat.MP3 -> "MP3 ${mp3Kbps}kbps"
    AudioFormat.WAV -> S(R.string.wav_uncompressed)
}

object Keys {
    val format = intPreferencesKey("format")
    val flacLevel = intPreferencesKey("flacLevel")
    val aacKbps = intPreferencesKey("aacKbps")
    val mp3Kbps = intPreferencesKey("mp3Kbps")
    val mp3Quality = intPreferencesKey("mp3Quality")
    val useFfmpeg = booleanPreferencesKey("useFfmpeg")
    val speedX = intPreferencesKey("speedX")
    val sectorsPerRead = intPreferencesKey("sectorsPerRead")
    val retries = intPreferencesKey("retries")
    val useC2 = booleanPreferencesKey("useC2")
    val abortOnError = booleanPreferencesKey("abortOnError")
    val offsetSamples = intPreferencesKey("offsetSamples")
    val offsetAuto = booleanPreferencesKey("offsetAuto")
    val secureRip = booleanPreferencesKey("secureRip")
    val arVerify = booleanPreferencesKey("arVerify")
    val ctdbVerify = booleanPreferencesKey("ctdbVerify")
    val gapFill = booleanPreferencesKey("gapFill")
    val saveRipLog = booleanPreferencesKey("saveRipLog")
    val saveCue = booleanPreferencesKey("saveCue")
    val ejectAfter = booleanPreferencesKey("ejectAfter")
    val outputUri = stringPreferencesKey("outputUri")
    val libraryFolders = stringSetPreferencesKey("libraryFolders")
    val folderMode = intPreferencesKey("folderMode")
    val fileNameMode = intPreferencesKey("fileNameMode")
    val autoMeta = booleanPreferencesKey("autoMeta")
    val useGnudb = booleanPreferencesKey("useGnudb")
    val contactEmail = stringPreferencesKey("contactEmail")
    val autoOpenDisc = booleanPreferencesKey("autoOpenDisc")
    val saveCover = booleanPreferencesKey("saveCover")
    val embedCover = booleanPreferencesKey("embedCover")
    val cdPlaySpeed = intPreferencesKey("cdPlaySpeed")
    val keepScreenOn = booleanPreferencesKey("keepScreenOn")
    val themeMode = intPreferencesKey("themeMode")
    val tabletMode = intPreferencesKey("tabletMode")
    val listArt = booleanPreferencesKey("listArt")
    val dynamicColor = booleanPreferencesKey("dynamicColor")
    val themeColor = intPreferencesKey("themeColor")
    val textColor = intPreferencesKey("textColor")
    val uiTheme = stringPreferencesKey("uiTheme")
    val hideNavBar = booleanPreferencesKey("hideNavBar")
    val trackArt = booleanPreferencesKey("trackArt")
    val externalMedia = booleanPreferencesKey("externalMedia")
    val spotifyEnabled = booleanPreferencesKey("spotifyEnabled")
    val airplayEnabled = booleanPreferencesKey("airplayEnabled")
    val airplayName = stringPreferencesKey("airplayName")
    val airplay2 = booleanPreferencesKey("airplay2")
    val usbStabilize = booleanPreferencesKey("usbStabilize")
    val autoResume = booleanPreferencesKey("autoResume")
    val autoNextList = booleanPreferencesKey("autoNextList")
    val swipePrevMode = intPreferencesKey("swipePrevMode")
    val androidAuto = booleanPreferencesKey("androidAuto")
    val dacKeepAlive = booleanPreferencesKey("dacKeepAlive")
    val dacKeepAliveTarget = intPreferencesKey("dacKeepAliveTarget")
    val spectrum = booleanPreferencesKey("spectrum")
    val controlOrder = stringPreferencesKey("controlOrder")
    val favSort = intPreferencesKey("favSort")
    val fineVolume = booleanPreferencesKey("fineVolume")
    val hideStatusBar = booleanPreferencesKey("hideStatusBar")
    val appVolumeStep = intPreferencesKey("appVolumeStep")
    val usbVolumeStep = intPreferencesKey("usbVolumeStep")
    val dacVolumeKeys = booleanPreferencesKey("dacVolumeKeys")
    val upSpec = stringPreferencesKey("upSpec")
    val upOutUri = stringPreferencesKey("upOutUri")
    val dsrePresets = stringPreferencesKey("dsrePresets")
    val spectrumStyle = intPreferencesKey("spectrumStyle")
    val spectrumVocal = booleanPreferencesKey("spectrumVocal")
    val spectrumRefreshMs = intPreferencesKey("spectrumRefreshMs")
    val spectrumColor = intPreferencesKey("spectrumColor")
    val spectrumDelayMs = intPreferencesKey("spectrumDelayMs")
    val meterShow = intPreferencesKey("meterShow")
    val vuStyle = intPreferencesKey("vuStyle")
    val vuMode = intPreferencesKey("vuMode")
    val vuRefDb = intPreferencesKey("vuRefDb")
    val vuRedDb = intPreferencesKey("vuRedDb")
    val vuHold = booleanPreferencesKey("vuHold")
    val vuFace = intPreferencesKey("vuFace")
    val meterPlace = intPreferencesKey("meterPlace")
    val meterArrange = intPreferencesKey("meterArrange")
    val timeRemain = booleanPreferencesKey("timeRemain")
    val playerBg = intPreferencesKey("playerBg")
    val appBg = intPreferencesKey("appBg")
    val libTop = intPreferencesKey("libTop")
    val albumCols = intPreferencesKey("albumCols")
    val coverPlay = booleanPreferencesKey("coverPlay")
    val dockApps = stringPreferencesKey("dockApps")
    val bitPerfect = booleanPreferencesKey("bitPerfect")
    val usbDirect = booleanPreferencesKey("usbDirect")
    val usbVolume = intPreferencesKey("usbVolume")
    val dsdMode = intPreferencesKey("dsdMode")
    val dsdSwap = booleanPreferencesKey("dsdSwap")
    val builtinDop = booleanPreferencesKey("builtinDop")
    val dsdSettleByDac = stringPreferencesKey("dsdSettleByDac")
    val lockScreen = booleanPreferencesKey("lockScreen")
    val lockSwipe = intPreferencesKey("lockSwipe")
    val lockLaunch = intPreferencesKey("lockLaunch")
    val lockWhenPaused = booleanPreferencesKey("lockWhenPaused")
    val lockClock = intPreferencesKey("lockClock")
    val lockClockColor = intPreferencesKey("lockClockColor")
    val lockOrientation = intPreferencesKey("lockOrientation")
    val lockTablet = intPreferencesKey("lockTablet")
    val lockAlways = booleanPreferencesKey("lockAlways")
    val silentMode = intPreferencesKey("silentMode")
    val outputDevice = stringPreferencesKey("outputDevice")
    val eqEnabled = booleanPreferencesKey("eqEnabled")
    val eqPreset = intPreferencesKey("eqPreset")
    val eqGains = stringPreferencesKey("eqGains")
    val eqPreamp = androidx.datastore.preferences.core.floatPreferencesKey("eqPreamp")
    val eqAutoPreamp = booleanPreferencesKey("eqAutoPreamp")
    val libraryList = booleanPreferencesKey("libraryList")
    val folderView = intPreferencesKey("folderView")
    val albumYearAsc = booleanPreferencesKey("albumYearAsc")
    val listSorts = stringPreferencesKey("listSorts")
    val recentSearches = stringPreferencesKey("recentSearches")
    val navTabs = stringPreferencesKey("navTabs")
    val navStyle = intPreferencesKey("navStyle")
    val navLabels = booleanPreferencesKey("navLabels")
    val verboseLog = booleanPreferencesKey("verboseLog")
    val libTiles = stringPreferencesKey("libTiles")
    val gapless = booleanPreferencesKey("gapless")
    val crossfadeSec = intPreferencesKey("crossfadeSec")
    val sleepFade = booleanPreferencesKey("sleepFade")
    val crossfadeKeepAlbum = booleanPreferencesKey("crossfadeKeepAlbum")
    val playSpeed = intPreferencesKey("playSpeed")
    val lbEnabled = booleanPreferencesKey("lbEnabled")
    val lbToken = stringPreferencesKey("lbToken")
    val rgEnabled = booleanPreferencesKey("rgEnabled")
    val rgMode = intPreferencesKey("rgMode")
    val rgPreamp = intPreferencesKey("rgPreamp")
    val rgAuto = booleanPreferencesKey("rgAuto")
    val rgNoClip = booleanPreferencesKey("rgNoClip")
    val sourceDirect = booleanPreferencesKey("sourceDirect")
    val updateCheck = booleanPreferencesKey("updateCheck")
    val updateSkip = stringPreferencesKey("updateSkip")
    val eqBands = stringPreferencesKey("eqBands")
    val eqMode = intPreferencesKey("eqMode")
    val eqSimpleGains = stringPreferencesKey("eqSimpleGains")
    val eqCustom = stringPreferencesKey("eqCustom")
    val darMode = intPreferencesKey("darMode")
    val resampler = intPreferencesKey("resampler")
    val resamplerPhase = intPreferencesKey("resamplerPhase")
    val resamplerSteep = booleanPreferencesKey("resamplerSteep")
    val playerHideArt = booleanPreferencesKey("playerHideArt")
    val playerTopButtons = booleanPreferencesKey("playerTopButtons")
    val lyricLine = booleanPreferencesKey("lyricLine")
    val lyricSubs = intPreferencesKey("lyricSubs")
    val ripStatus = booleanPreferencesKey("ripStatus")
    val trackStats = booleanPreferencesKey("trackStats")
    val abCompare = booleanPreferencesKey("abCompare")
    val floatLyrics = booleanPreferencesKey("floatLyrics")
    val floatLyricsLock = booleanPreferencesKey("floatLyricsLock")
    val floatLyricsSize = intPreferencesKey("floatLyricsSize")
    /** 前の版(test0.11〜0.12)のガラスの 4 段。引き継ぎのときだけ読む */
    val oldGlassLevel = intPreferencesKey("glassLevel")
    val look = intPreferencesKey("look")
    val glassTinted = booleanPreferencesKey("glassTinted")
    val glassReduce = booleanPreferencesKey("glassReduce")
    val glassContrast = booleanPreferencesKey("glassContrast")
    val glassStill = booleanPreferencesKey("glassStill")
    val glassTilt = booleanPreferencesKey("glassTilt")
    val glassSave = booleanPreferencesKey("glassSave")
    /** 前の版の「省電力のときは控えめ」「取り込み中は控えめ」。引き継ぎのときだけ読む */
    val oldGlassPowerSave = booleanPreferencesKey("glassPowerSave")
    val oldGlassWhileBusy = booleanPreferencesKey("glassWhileBusy")
    /** 前の版(test0.9 まで)の見た目: 1 = リキッドグラス。ガラスの移行にだけ使う */
    val oldAppearance = intPreferencesKey("appearance")
    val darPcm = intPreferencesKey("darPcm")
    val darDsd = intPreferencesKey("darDsd")
    val darDsd48 = booleanPreferencesKey("darDsd48")
    val darInteger = booleanPreferencesKey("darInteger")
    val setupDone = booleanPreferencesKey("setupDone")
    val setupSeen = intPreferencesKey("setupSeen")
    val featuresOff = stringPreferencesKey("featuresOff")
    val playerHide = stringPreferencesKey("playerHide")
}

/** 設定を読む。型の合わない値(壊れたプロファイルを読み込んだなど)があれば、それだけ初期値にする(起動のたびに落ちないように) */
internal fun parseSettings(p: Preferences): AppSettings = try {
    toSettings(p)
} catch (e: ClassCastException) {
    toSettings(dropMismatched(p))
}

/** 決まった型と違う値を除いた設定 */
internal fun dropMismatched(p: Preferences): Preferences {
    val out = p.toMutablePreferences()
    for ((k, v) in p.asMap()) {
        @Suppress("UNCHECKED_CAST")
        val key = k as Preferences.Key<Any>
        val ok = try { toSettings(androidx.datastore.preferences.core.emptyPreferences().toMutablePreferences().apply { this[key] = v }); true } catch (e: ClassCastException) { false }
        if (!ok) out.remove(key)
    }
    return out
}

private fun toSettings(p: Preferences): AppSettings {
    val d = AppSettings()
    return AppSettings(
        format = AudioFormat.entries.getOrElse(p[Keys.format] ?: d.format.ordinal) { d.format },
        flacLevel = p[Keys.flacLevel] ?: d.flacLevel,
        aacKbps = p[Keys.aacKbps] ?: d.aacKbps,
        mp3Kbps = p[Keys.mp3Kbps] ?: d.mp3Kbps,
        mp3Quality = p[Keys.mp3Quality] ?: d.mp3Quality,
        useFfmpeg = p[Keys.useFfmpeg] ?: d.useFfmpeg,
        speedX = p[Keys.speedX] ?: d.speedX,
        sectorsPerRead = p[Keys.sectorsPerRead] ?: d.sectorsPerRead,
        retries = p[Keys.retries] ?: d.retries,
        useC2 = p[Keys.useC2] ?: d.useC2,
        abortOnError = p[Keys.abortOnError] ?: d.abortOnError,
        offsetSamples = p[Keys.offsetSamples] ?: d.offsetSamples,
        // 前の版で自分でオフセットを決めていた人は、自動にしない
        offsetAuto = p[Keys.offsetAuto] ?: (p[Keys.offsetSamples] == null),
        secureRip = p[Keys.secureRip] ?: d.secureRip,
        arVerify = p[Keys.arVerify] ?: d.arVerify,
        ctdbVerify = p[Keys.ctdbVerify] ?: d.ctdbVerify,
        gapFill = p[Keys.gapFill] ?: d.gapFill,
        saveRipLog = p[Keys.saveRipLog] ?: d.saveRipLog,
        saveCue = p[Keys.saveCue] ?: d.saveCue,
        ejectAfter = p[Keys.ejectAfter] ?: d.ejectAfter,
        outputUri = p[Keys.outputUri],
        libraryFolders = p[Keys.libraryFolders] ?: emptySet(),
        folderMode = p[Keys.folderMode] ?: d.folderMode,
        fileNameMode = p[Keys.fileNameMode] ?: d.fileNameMode,
        autoMeta = p[Keys.autoMeta] ?: d.autoMeta,
        useGnudb = p[Keys.useGnudb] ?: d.useGnudb,
        contactEmail = p[Keys.contactEmail] ?: d.contactEmail,
        autoOpenDisc = p[Keys.autoOpenDisc] ?: d.autoOpenDisc,
        saveCover = p[Keys.saveCover] ?: d.saveCover,
        embedCover = p[Keys.embedCover] ?: d.embedCover,
        cdPlaySpeed = p[Keys.cdPlaySpeed] ?: d.cdPlaySpeed,
        keepScreenOn = p[Keys.keepScreenOn] ?: d.keepScreenOn,
        themeMode = effectiveThemeMode(p[Keys.uiTheme], p[Keys.themeMode] ?: d.themeMode),
        tabletMode = p[Keys.tabletMode] ?: d.tabletMode,
        listArt = p[Keys.listArt] ?: d.listArt,
        dynamicColor = p[Keys.dynamicColor] ?: d.dynamicColor,
        themeColor = p[Keys.themeColor] ?: d.themeColor,
        // 外した組み込みのテーマ(Stage・Instrument・Glass・Calm ダーク)を選んでいたら、Calm にする
        uiTheme = (p[Keys.uiTheme] ?: d.uiTheme).let { if (it == "stage" || it == "instrument" || it == "glass" || it == OLD_DARK_THEME) d.uiTheme else it },
        textColor = p[Keys.textColor] ?: d.textColor,
        hideNavBar = p[Keys.hideNavBar] ?: d.hideNavBar,
        trackArt = p[Keys.trackArt] ?: d.trackArt,
        externalMedia = p[Keys.externalMedia] ?: d.externalMedia,
        spotifyEnabled = p[Keys.spotifyEnabled] ?: d.spotifyEnabled,
        airplayEnabled = p[Keys.airplayEnabled] ?: d.airplayEnabled,
        airplayName = p[Keys.airplayName] ?: d.airplayName,
        airplay2 = p[Keys.airplay2] ?: d.airplay2,
        usbStabilize = p[Keys.usbStabilize] ?: d.usbStabilize,
        autoResume = p[Keys.autoResume] ?: d.autoResume,
        autoNextList = p[Keys.autoNextList] ?: d.autoNextList,
        swipePrevMode = p[Keys.swipePrevMode] ?: d.swipePrevMode,
        androidAuto = p[Keys.androidAuto] ?: d.androidAuto,
        dacKeepAlive = p[Keys.dacKeepAlive] ?: d.dacKeepAlive,
        dacKeepAliveTarget = p[Keys.dacKeepAliveTarget] ?: d.dacKeepAliveTarget,
        spectrum = p[Keys.spectrum] ?: d.spectrum,
        controlOrder = p[Keys.controlOrder] ?: d.controlOrder,
        favSort = (p[Keys.favSort] ?: d.favSort).coerceIn(0, 3),
        fineVolume = p[Keys.fineVolume] ?: d.fineVolume,
        hideStatusBar = p[Keys.hideStatusBar] ?: d.hideStatusBar,
        appVolumeStep = (p[Keys.appVolumeStep] ?: d.appVolumeStep).coerceIn(0, 200),
        usbVolumeStep = (p[Keys.usbVolumeStep] ?: d.usbVolumeStep).let { if (it in setOf(1, 2, 4)) it else 4 },
        dacVolumeKeys = p[Keys.dacVolumeKeys] ?: d.dacVolumeKeys,
        upSpec = com.uyatame.ucrt.convert.decodeConvertSpec(p[Keys.upSpec]),
        upOutUri = p[Keys.upOutUri],
        dsrePresets = p[Keys.dsrePresets] ?: d.dsrePresets,
        spectrumStyle = (p[Keys.spectrumStyle] ?: d.spectrumStyle).coerceIn(0, 4),
        spectrumVocal = p[Keys.spectrumVocal] ?: d.spectrumVocal,
        spectrumRefreshMs = (p[Keys.spectrumRefreshMs] ?: d.spectrumRefreshMs).coerceIn(8, 200),
        spectrumColor = p[Keys.spectrumColor] ?: d.spectrumColor,
        spectrumDelayMs = (p[Keys.spectrumDelayMs] ?: d.spectrumDelayMs).coerceIn(0, 500),
        meterShow = (p[Keys.meterShow] ?: d.meterShow).coerceIn(0, 2),
        vuStyle = (p[Keys.vuStyle] ?: d.vuStyle).coerceIn(0, 1),
        vuMode = (p[Keys.vuMode] ?: d.vuMode).coerceIn(0, 1),
        vuRefDb = (p[Keys.vuRefDb] ?: d.vuRefDb).coerceIn(0, 30),
        vuRedDb = (p[Keys.vuRedDb] ?: d.vuRedDb).coerceIn(0, 30),
        vuHold = p[Keys.vuHold] ?: d.vuHold,
        vuFace = (p[Keys.vuFace] ?: d.vuFace).coerceIn(0, 3),
        meterPlace = (p[Keys.meterPlace] ?: d.meterPlace).coerceIn(0, 2),
        meterArrange = (p[Keys.meterArrange] ?: d.meterArrange).coerceIn(0, 2),
        timeRemain = p[Keys.timeRemain] ?: d.timeRemain,
        playerBg = (p[Keys.playerBg] ?: d.playerBg).coerceIn(0, 3),
        appBg = (p[Keys.appBg] ?: d.appBg).coerceIn(0, 1),
        libTop = (p[Keys.libTop] ?: d.libTop).coerceIn(0, 1),
        albumCols = (p[Keys.albumCols] ?: d.albumCols).coerceIn(2, 3),
        coverPlay = p[Keys.coverPlay] ?: d.coverPlay,
        dockApps = p[Keys.dockApps] ?: d.dockApps,
        bitPerfect = p[Keys.bitPerfect] ?: d.bitPerfect,
        usbDirect = p[Keys.usbDirect] ?: d.usbDirect,
        usbVolume = p[Keys.usbVolume] ?: d.usbVolume,
        dsdMode = p[Keys.dsdMode] ?: d.dsdMode,
        dsdSwap = p[Keys.dsdSwap] ?: d.dsdSwap,
        builtinDop = p[Keys.builtinDop] ?: d.builtinDop,
        dsdSettleByDac = p[Keys.dsdSettleByDac] ?: d.dsdSettleByDac,
        lockScreen = p[Keys.lockScreen] ?: d.lockScreen,
        lockSwipe = (p[Keys.lockSwipe] ?: d.lockSwipe).coerceIn(0, 3),
        lockLaunch = (p[Keys.lockLaunch] ?: d.lockLaunch).coerceIn(0, 2),
        lockWhenPaused = p[Keys.lockWhenPaused] ?: d.lockWhenPaused,
        lockClock = (p[Keys.lockClock] ?: d.lockClock).coerceIn(0, 2),
        lockClockColor = p[Keys.lockClockColor] ?: d.lockClockColor,
        lockOrientation = (p[Keys.lockOrientation] ?: d.lockOrientation).coerceIn(0, 3),
        lockTablet = (p[Keys.lockTablet] ?: d.lockTablet).coerceIn(0, 2),
        lockAlways = p[Keys.lockAlways] ?: d.lockAlways,
        silentMode = (p[Keys.silentMode] ?: d.silentMode).coerceIn(0, 2),
        outputDevice = p[Keys.outputDevice] ?: d.outputDevice,
        eqEnabled = p[Keys.eqEnabled] ?: d.eqEnabled,
        eqPreset = p[Keys.eqPreset] ?: d.eqPreset,
        eqGains = p[Keys.eqGains] ?: d.eqGains,
        eqPreamp = p[Keys.eqPreamp] ?: d.eqPreamp,
        eqAutoPreamp = p[Keys.eqAutoPreamp] ?: d.eqAutoPreamp,
        libraryList = p[Keys.libraryList] ?: d.libraryList,
        folderView = (p[Keys.folderView] ?: d.folderView).coerceIn(0, 1),
        albumYearAsc = p[Keys.albumYearAsc] ?: d.albumYearAsc,
        listSorts = p[Keys.listSorts] ?: d.listSorts,
        recentSearches = p[Keys.recentSearches] ?: d.recentSearches,
        navTabs = p[Keys.navTabs] ?: d.navTabs,
        navStyle = p[Keys.navStyle] ?: d.navStyle,
        navLabels = p[Keys.navLabels] ?: d.navLabels,
        verboseLog = p[Keys.verboseLog] ?: d.verboseLog,
        libTiles = p[Keys.libTiles] ?: d.libTiles,
        gapless = p[Keys.gapless] ?: d.gapless,
        crossfadeSec = (p[Keys.crossfadeSec] ?: d.crossfadeSec).coerceIn(0, 12),
        sleepFade = p[Keys.sleepFade] ?: d.sleepFade,
        crossfadeKeepAlbum = p[Keys.crossfadeKeepAlbum] ?: d.crossfadeKeepAlbum,
        playSpeed = (p[Keys.playSpeed] ?: d.playSpeed).coerceIn(50, 200),
        lbEnabled = p[Keys.lbEnabled] ?: d.lbEnabled,
        lbToken = p[Keys.lbToken] ?: d.lbToken,
        rgEnabled = p[Keys.rgEnabled] ?: d.rgEnabled,
        rgMode = p[Keys.rgMode] ?: d.rgMode,
        rgPreamp = p[Keys.rgPreamp] ?: d.rgPreamp,
        rgAuto = p[Keys.rgAuto] ?: d.rgAuto,
        rgNoClip = p[Keys.rgNoClip] ?: d.rgNoClip,
        sourceDirect = p[Keys.sourceDirect] ?: d.sourceDirect,
        updateCheck = p[Keys.updateCheck] ?: d.updateCheck,
        updateSkip = p[Keys.updateSkip] ?: d.updateSkip,
        eqBands = p[Keys.eqBands] ?: d.eqBands,
        // 以前の版で PRO のイコライザーを作っていた人は、そのまま PRO で始める
        eqMode = p[Keys.eqMode] ?: if ((p[Keys.eqBands] ?: "").isNotEmpty()) 1 else 0,
        eqSimpleGains = p[Keys.eqSimpleGains] ?: d.eqSimpleGains,
        eqCustom = p[Keys.eqCustom] ?: d.eqCustom,
        darMode = p[Keys.darMode] ?: d.darMode,
        resampler = p[Keys.resampler] ?: d.resampler,
        resamplerPhase = p[Keys.resamplerPhase] ?: d.resamplerPhase,
        resamplerSteep = p[Keys.resamplerSteep] ?: d.resamplerSteep,
        playerHideArt = p[Keys.playerHideArt] ?: d.playerHideArt,
        playerTopButtons = p[Keys.playerTopButtons] ?: d.playerTopButtons,
        lyricLine = p[Keys.lyricLine] ?: d.lyricLine,
        lyricSubs = (p[Keys.lyricSubs] ?: d.lyricSubs).coerceIn(0, 2),
        ripStatus = p[Keys.ripStatus] ?: d.ripStatus,
        trackStats = p[Keys.trackStats] ?: d.trackStats,
        abCompare = p[Keys.abCompare] ?: d.abCompare,
        floatLyrics = p[Keys.floatLyrics] ?: d.floatLyrics,
        floatLyricsLock = p[Keys.floatLyricsLock] ?: d.floatLyricsLock,
        floatLyricsSize = (p[Keys.floatLyricsSize] ?: d.floatLyricsSize).coerceIn(0, 2),
        look = (p[Keys.look] ?: d.look).coerceIn(0, 1),
        glassTinted = p[Keys.glassTinted] ?: d.glassTinted,
        glassReduce = p[Keys.glassReduce] ?: d.glassReduce,
        glassContrast = p[Keys.glassContrast] ?: d.glassContrast,
        glassStill = p[Keys.glassStill] ?: d.glassStill,
        glassTilt = p[Keys.glassTilt] ?: d.glassTilt,
        glassSave = p[Keys.glassSave] ?: d.glassSave,
        darPcm = p[Keys.darPcm] ?: d.darPcm,
        darDsd = p[Keys.darDsd] ?: d.darDsd,
        darDsd48 = p[Keys.darDsd48] ?: d.darDsd48,
        darInteger = p[Keys.darInteger] ?: d.darInteger,
        featuresOff = p[Keys.featuresOff] ?: "",
        playerHide = p[Keys.playerHide] ?: "",
        setupDone = p[Keys.setupDone] ?: false,
        setupSeen = p[Keys.setupSeen] ?: 0,
        loaded = true,
        anyPrefs = p.asMap().isNotEmpty(),
    )
}

class SettingsRepository(private val context: Context) {
    val flow: Flow<AppSettings> = context.dataStore.data.catch { e ->
        // 読み込めないときは初期値で動かす(落ちないように)
        if (e is java.io.IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw e
    }.map { p -> parseSettings(p) }

    /**
     * 見た目の引き継ぎ(1 回だけ)。前の版の 4 段は、オフ → Calm、控えめ → Liquid Glass(色付き)、標準・強め → Liquid Glass(クリア)。
     * もっと前の版でガラスを使っていた人(見た目がリキッドグラス、テーマが Glass、または自作テーマの app.glass が true)も Liquid Glass へ。
     * それ以外(新しく入れた人も)は Calm
     */
    suspend fun migrateGlass() {
        context.dataStore.edit { p ->
            if (p[Keys.look] != null) return@edit
            val theme = p[Keys.uiTheme].orEmpty()
            val old = p[Keys.oldGlassLevel]
                ?: if (p[Keys.oldAppearance] == 1 || theme == "glass" || userThemeGlass(theme)) 2 else 0
            val (liquid, tinted) = com.uyatame.ucrt.glass.GlassMath.fromOldLevel(old)
            p[Keys.look] = if (liquid) 1 else 0
            if (tinted) p[Keys.glassTinted] = true
            // 「軽くする」は 1 つにまとめた。前に両方とも切っていた人だけ、切ったままにする
            if (p[Keys.oldGlassPowerSave] == false && p[Keys.oldGlassWhileBusy] == false) p[Keys.glassSave] = false
            p.remove(Keys.oldGlassLevel); p.remove(Keys.oldGlassPowerSave); p.remove(Keys.oldGlassWhileBusy)
        }
    }

    /** 自作テーマ(filesDir/themes/<id>.json)の app.glass が true か */
    private fun userThemeGlass(id: String): Boolean {
        if (id.isEmpty() || !id.matches(Regex("[a-z0-9_-]{1,48}"))) return false
        return runCatching {
            val f = java.io.File(java.io.File(context.filesDir, "themes"), "$id.json")
            if (!f.isFile || f.length() > 256 * 1024) return false
            val o = org.json.JSONObject(f.readText())
            o.optJSONObject("app")?.optBoolean("glass", false) == true || o.optBoolean("glass", false)
        }.getOrDefault(false)
    }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.dataStore.edit {
            it[key] = value
            // 明るさを選び直したら、前の「Calm ダーク」の指定は消す(残ると、いつまでも暗いままになる)
            if (key == Keys.themeMode && it[Keys.uiTheme] == OLD_DARK_THEME) it.remove(Keys.uiTheme)
        }
    }

    /** 出力先をまとめて切り替える(途中の状態で出力が作り直されないよう、1 回で書き込む) */
    suspend fun setOutput(usbDirect: Boolean, device: String?) {
        context.dataStore.edit {
            it[Keys.usbDirect] = usbDirect
            if (!usbDirect) it[Keys.bitPerfect] = false
            if (device != null) it[Keys.outputDevice] = device
        }
    }

    suspend fun resetDrive() {
        context.dataStore.edit {
            it.remove(Keys.speedX); it.remove(Keys.retries); it.remove(Keys.abortOnError)
            it.remove(Keys.offsetSamples); it.remove(Keys.sectorsPerRead); it.remove(Keys.useC2); it.remove(Keys.cdPlaySpeed)
            it.remove(Keys.offsetAuto); it.remove(Keys.secureRip)
        }
    }

    suspend fun updateFolders(f: (Set<String>) -> Set<String>): Set<String> {
        var out = emptySet<String>()
        context.dataStore.edit {
            out = f(it[Keys.libraryFolders] ?: emptySet())
            it[Keys.libraryFolders] = out
        }
        return out
    }

    suspend fun setPreset(p: QualityPreset) {
        context.dataStore.edit {
            it[Keys.format] = p.format.ordinal
            it[Keys.flacLevel] = p.flacLevel
            it[Keys.aacKbps] = p.aacKbps
            it[Keys.mp3Kbps] = p.mp3Kbps
        }
    }
}

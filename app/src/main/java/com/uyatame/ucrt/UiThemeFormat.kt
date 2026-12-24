package com.uyatame.ucrt


/**
 * UI のテーマ(見た目の仕上げ)。test0.10 からは組み込みの Calm と Calm ダークだけで、どちらも標準の値を使う
 * (自作のテーマの読み込み・書き出しはなくした)
 */
data class UiTheme(
    /** 英小文字・数字・「-」「_」だけ。同じ id のテーマを読み込むと上書きする */
    val id: String,
    val name: String,
    val author: String = "",
    val description: String = "",
    val builtin: Boolean = false,
    /** 再生画面の差し色(ARGB。0 = 今までの色) */
    val accent: Int = 0,
    /** アプリ全体のテーマの色(ARGB。0 = 設定の色・ダイナミックカラーのまま) */
    val seed: Int = 0,
    /** アプリ全体の角の丸み(dp。-1 = 標準) */
    val corner: Int = -1,
    /** 再生画面の上の切り替え: underline(下線) / pill(丸い面) / segmented(区切りの枠) */
    val tabs: String = "underline",
    /** ジャケットの角の丸み(dp) */
    val artCorner: Int = 12,
    /** ジャケットのまわりに細い額縁 */
    val artFrame: Boolean = false,
    /** ジャケットのまわりを差し色でほんのり光らせる */
    val artGlow: Boolean = false,
    /** 形式・出力先・EQ の表示: outline(枠線) / filled(半透明の塗り) / dark(暗い塗り) / panel(1 枚の表示窓にまとめる) */
    val info: String = "outline",
    /** 前・再生・次のボタン: outline(丸い枠) / solid(再生だけ塗り) / capsule(1 本の帯) / square(角丸の四角) */
    val controls: String = "outline",
    /** 再生バー: default / thin(細いつまみ) / ticks(目盛り付き) */
    val seek: String = "default",
    /** 曲名の太さ(400〜900) */
    val titleWeight: Int = 700,
    /** 背景のぼかしの強さ(1〜10。0 = 設定のまま) */
    val blurLevel: Int = 0,
    // ---- アプリ全体(ライブラリ・ディスク・アップサンプル・ストリーミング・設定など、すべての画面) ----
    /** 下のタブ: bar(標準) / pill(選んだタブを横長の丸い面に) / floating(浮いた丸いバー) / line(平らな面と上の線) */
    val nav: String = "bar",
    /** カード(設定の区切り・アップサンプル・ディスクの情報など): filled(塗り) / outlined(枠線) / flat(面なし・区切り線) / panel(枠付きの表示窓) */
    val card: String = "filled",
    /** カードの見出し: accent(差し色) / caps(小さく字間を空ける) / bold(大きく太く) */
    val sectionTitle: String = "accent",
    /** 一覧の行(曲・アルバム・アーティストなど): plain(標準) / tinted(行ごとに薄い面) / divided(区切り線) */
    val listRow: String = "plain",
    /** 一覧などのジャケットの角の丸み(dp。-1 = 画面ごとの標準) */
    val coverCorner: Int = -1,
    /** ミニプレーヤー・取り込み中などの帯: bar(標準) / floating(浮いた丸いカード) / line(平らな面と上の線) */
    val bars: String = "bar",
    /** 画面の見出しの太さ(400〜900) */
    val headlineWeight: Int = 400,
    /** 画面の背景: plain / tint(上の方をテーマの色で薄く染める) */
    val background: String = "plain",
    /** 画面の見出し: plain(標準) / large(大きく太く、下に差し色の短い線) / caps(字間を空け、下に細い線) */
    val header: String = "plain",
    /** ボタンの形: default(標準。Fluent 2 の角 4dp) / round(丸い端) / soft(角丸) / square(小さな角) */
    val button: String = "default",
    /** アイコンの台(ライブラリのカテゴリー・設定の項目・頭文字の丸など): default(画面ごとの標準) / circle / soft / square */
    val tile: String = "default",
    /** 進み具合のバー(取り込み・変換・ミニプレーヤー): default / thick(太く丸い) / blocks(区切った四角) */
    val progress: String = "default",
    /** リキッドグラス(下のタブ・ミニプレーヤーなどを、中身の上に浮かぶガラスにする)。設定の「見た目」をリキッドグラスにするのと同じ */
    val glass: Boolean = false,
)

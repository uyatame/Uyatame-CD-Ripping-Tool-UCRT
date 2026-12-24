# USB CD Ripping Tool (UCRT)

[![Build](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/uyatame/Uyatame-CD-Ripping-Tool-UCRT)](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/releases/latest)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)

外付けのUSB光学ドライブを使って、Androidで音楽CDのリッピングと再生ができるアプリです。root化は不要です。

An Android app for ripping and playing audio CDs with a USB optical drive. No root required. ([English](#english))

<p>
  <img src="docs/screenshots/player.png" width="200" alt="再生画面">
  <img src="docs/screenshots/library.png" width="200" alt="ライブラリ">
  <img src="docs/screenshots/album.png" width="200" alt="アルバム">
  <img src="docs/screenshots/settings.png" width="200" alt="設定">
</p>

左から、再生画面（Liquid Glass）、ライブラリ（Calm）、アルバム（Liquid Glass）、設定（Calm）。画像の曲名・アーティスト名・ジャケットは架空のものです。

## 主な機能

### CDの取り込みと作成

- FLAC / AAC / MP3 / WAVでの取り込み。MusicBrainzから曲情報とジャケットを取得して埋め込みます
- 読み取りの確認と修復: AccurateRipとCUETools DB（CTDB）での照合、CTDBでの修復、C2エラー検出、リトライ、読み取りオフセット補正
- 音楽CDのコピー、ライブラリの曲からのCD作成（CD-R / CD-RW、SAO / TAO）

### 再生と音質

- FLAC / ALAC / WAV / AIFF / WavPack / APE / MP3 / AAC / Ogg Vorbis / Opus、DSD（DSF / DFF）の再生
- USB DACへのビットパーフェクト出力（独自のUSB Audioドライバー、UAC1 / UAC2、最大768kHz / 32bit）
- ネイティブDSD（DSD512まで）、DoP
- アップサンプリング（DAR）、イコライザー（10バンド / 最大16バンドのパラメトリック）、ReplayGain、ソースダイレクト
- ギャップレス再生、クロスフェード、再生速度の変更
- PCM⇔DSDの一括変換、DSREによる高域補完、イヤホン・ヘッドホンのエージング

### AirPlayとネットワーク

- **AirPlayの受信**: iPhone・iPad・Macの音をUCRTで鳴らせます（AirPlay 2 / AirPlay 1）。UCRTのボタンで、送信元の再生・一時停止・曲送りもできます
- AirPlay対応スピーカーへの送信（試験的）、Chromecastへのキャスト（試験的）
- NAS上の曲の再生（SMB / SFTP / FTP / WebDAV）
- 他の音楽アプリの再生コントロール、Spotify連携

### ライブラリと見た目

- 見た目は「Calm」と「Liquid Glass」から選択（ライト / ダーク）
- 歌詞の表示・編集（LRC、埋め込み歌詞、LRCLIB）、CUEシート、タグ編集、スマートプレイリスト
- スペクトラムアナライザー、VUメーター、ロック画面、ウィジェット
- 日本語 / 英語

詳しくは [docs/features.md](docs/features.md) を参照してください。

## 使い始める

1. [Releases](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/releases/latest) からAPKをダウンロードしてインストールします
2. USB光学ドライブを端末につなぎ、USBの使用を許可します
3. 音楽CDを入れて「ディスク」を開き、曲情報を確認して取り込みます

端末に入っている曲は、「ライブラリ」で「音楽フォルダーを追加」を選ぶと表示されます。ドライブがなくても、音楽プレイヤーとして使えます。

## UCRTとUCRT Legacy

通常はUCRT（Android 6.0以上）を使ってください。Android 4.0〜5.1の古い端末向けに、軽量版のUCRT Legacyも用意しています。

Legacyでは、AirPlay、ストリーミング、アップサンプルなどが使えません。パッケージ名が違うので、両方を同時にインストールできます。

## 動作環境

- Android 6.0以上（6.0〜7.1は試験的に対応）Legacyは4.0以上
- USB OTG（USBホスト）対応の端末
- USB接続の光学ドライブ（Bulk-Only Transport対応のもの）
  - 動作確認済み: Pioneer BDR-XS07JL
  - 端末からの給電だけで動かないドライブは、セルフパワーのUSBハブを使ってください

Android 11以前では、USB DAC直接出力以外の出力は192kHzまでです。

## ダウンロード

[Releases](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/releases/latest) からAPKをダウンロードしてください。

- UCRT: `UCRT_vX.Y.Z.apk`
- UCRT Legacy: `UCRT_Legacy_vX.Y.Z.apk`

Google Play以外からのインストールになるため、Playプロテクトの警告が出ることがあります。
更新履歴は [CHANGELOG.md](CHANGELOG.md) にあります。

## ビルド

JDK 17とAndroid SDK（platform 37）が必要です。

```bash
./gradlew assembleRelease
./gradlew testDebugUnitTest   # 単体テスト
```

Termuxでのビルド、署名、リリースの手順は [docs/build.md](docs/build.md) にまとめています。

## 通信とプライバシー

通信するのは次の場合だけです。利用状況の収集や広告はありません。

- 曲情報・ジャケットの取得（MusicBrainz / Cover Art Archive）
- 取り込みの照合（AccurateRip / CUETools DB）
- 歌詞の検索・登録（LRCLIB）
- 聴いた曲の記録（ListenBrainz。設定した場合のみ）
- 新しいバージョンの確認とダウンロード（GitHub。設定でオフにできます）
- Spotify連携
- 自分で設定したNASへの接続
- キャスト、AirPlay（同じWi-Fiの中だけ）

詳しくは [docs/privacy.md](docs/privacy.md) を参照してください。Spotify連携の設定方法は [docs/spotify.md](docs/spotify.md) にあります（Spotify Premiumが必要です）。

## コントリビューター

- [CrossDarkrix](https://github.com/CrossDarkrix): DSRE、アイコンの切り替え、スペクトラムアナライザー（[#11](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/pull/11)）、384kHz再生の不具合修正（[#12](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/pull/12)）
- [yuna1107-k](https://github.com/yuna1107-k): Spotifyタブ、アンビエントモードのぼかしの強さの設定、Premiumが必要な機能の説明（[#9](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/pull/9)）

バグ報告や機能の要望は [Issues](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/issues) へお願いします。

## ライセンス

[GPL-3.0](LICENSE) で公開しています。
使用しているライブラリのライセンスは [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) と、アプリの「設定 → このアプリについて」で確認できます。

リッピングした音源は、私的使用の範囲でご利用ください。

Spotify、Qobuz、Amazon Musicなどの名称は、各社の商標または登録商標です。本アプリはこれらのサービスとは関係ありません。

---

## English

USB CD Ripping Tool (UCRT) rips and plays audio CDs on Android using a USB optical drive.

- Rip to FLAC / AAC / MP3 / WAV with tags and cover art (MusicBrainz), with retries, C2 error detection, read offset correction, AccurateRip and CUETools DB verification, and CUETools DB repair
- Copy CDs or burn library tracks to CD-R / CD-RW
- Plays FLAC, ALAC, WAV, AIFF, WavPack, APE, MP3, AAC, Ogg Vorbis, Opus and DSD (DSF / DFF), with built-in bit-exact decoders for the lossless formats
- Bit-perfect output to USB DACs via its own USB Audio driver (UAC1 / UAC2), native DSD and DoP
- Upsampling, parametric EQ, ReplayGain, PCM ⇔ DSD batch conversion
- NAS playback (SMB / SFTP / FTP / WebDAV), lyrics, CUE sheets, tag editing
- Two looks: "Calm" and "Liquid Glass" (light and dark)
- **AirPlay receiver**: play audio from an iPhone, iPad or Mac through UCRT (AirPlay 2 / AirPlay 1)
- AirPlay sending and Chromecast (both experimental), Spotify integration

**UCRT** requires Android 6.0+. **UCRT Legacy** is a lighter build for Android 4.0–5.1 (no AirPlay). Download APKs from [Releases](https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/releases/latest). Requires USB OTG.

Build with `./gradlew assembleRelease` (JDK 17, Android SDK). Licensed under GPL-3.0.

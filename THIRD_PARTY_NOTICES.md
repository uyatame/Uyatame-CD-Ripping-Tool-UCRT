# Third-party notices

このアプリは、以下のソフトウェアとデータを利用しています。ライセンスの全文は `app/src/main/assets/licenses/` にあり、アプリ内でも確認できます。

| 名前 | 用途 | ライセンス |
|---|---|---|
| [jump3r](https://codeberg.org/sciss/jump3r) 1.0.5（LAME 3.98.4のJava移植） | MP3エンコード | LGPL v2.1以降 |
| [smbj](https://github.com/hierynomus/smbj) 0.13.0 | NASへの接続（SMB） | Apache-2.0 |
| [sshj](https://github.com/hierynomus/sshj) 0.38.0 | NASへの接続（SFTP） | Apache-2.0 |
| [Bouncy Castle](https://www.bouncycastle.org/) 1.78.1 | smbj・sshjの暗号、AirPlayの認証（Ed25519・X25519・ChaCha20-Poly1305・HKDF） | MIT |
| [GoAirPlay](https://github.com/CrossDarkrix/GoAirPlay)（CrossDarkrix） | AirPlayの受信と送信の処理（GoからKotlinに移植） | MIT |
| playfair（[EstebanKubata/playfair](https://github.com/EstebanKubata/playfair)。[shairplay](https://github.com/juhovh/shairplay)・[UxPlay](https://github.com/FDH2/UxPlay)に含まれるもの） | AirPlayのFairPlayの鍵の計算（GoAirPlayを経由した移植。アルゴリズムと表） | GPL-3.0 |
| [ks-airplay-receiver](https://github.com/ian-white83/ks-airplay-receiver)（ian-white83） | AirPlay 2の受信（HomeKitのペアリング・SRP・暗号化した通信・バッファ再生の受け方。JavaからKotlinに移植） | GPL-3.0以降 |
| [shairport-sync](https://github.com/mikebrady/shairport-sync)（Mike Brady ほか） | AirPlay 2の受信の手順・機能の値・音声の暗号の形・送信元の操作（MediaRemote）の手順（読んで参考にし、Kotlinで書き起こし） | MIT |
| [pyatv](https://github.com/postlund/pyatv)（Pierre Ståhl ほか） | MediaRemoteの命令の形（定義を読んで参考にし、Kotlinで書き起こし） | MIT |
| [OkHttp](https://square.github.io/okhttp/) 4.12.0 | NASへの接続（WebDAV） | Apache-2.0 |
| [SLF4J](https://www.slf4j.org/) 2.0.9 | smbj・sshjのログ（出力しない版） | MIT |
| [FFmpeg](https://github.com/FFmpeg/FFmpeg) 8.1.3（LAME 3.100を組み込み） | CDの取り込みのFLAC・MP3の変換（改変せず、独立したプログラムとして同梱）。内蔵のAACデコーダーの符号表と、HE-AAC（SBR・パラメトリックステレオ）の処理（libavcodecのaacsbr・aacpsをKotlinに移植） | LGPL v2.1以降 |
| [SoX Resampler Library（libsoxr）](https://sourceforge.net/projects/soxr/) 0.1.3 | 周波数の変換（設定で選んだとき。改変せず、本アプリのリポジトリのtools/soxr/build.shでビルドした共有ライブラリ（lib/&lt;ABI&gt;/libsoxr.so）として同梱し、JNAで呼び出し） | LGPL v2.1以降 |
| [minimp3](https://github.com/lieff/minimp3) | 内蔵のMP3デコーダー（Kotlinに移植） | CC0 1.0 |
| [JNA](https://github.com/java-native-access/jna) 5.14.0 | USB DAC直接出力（usbfsの呼び出し） | Apache License 2.0（Apache-2.0 / LGPL-2.1のデュアルライセンスから選択） |
| [Spotify App Remote SDK](https://github.com/spotify/android-sdk) 0.8.0 | 公式Spotifyアプリでの再生の操作（ビルド時にGitHubのリリースから取得し、SHA-256を確認して使用） | Apache License 2.0 |
| [Backdrop（AndroidLiquidGlass）](https://github.com/Kyant0/AndroidLiquidGlass)（Copyright 2025 Kyant） | Liquid Glassの、ガラスの縁で後ろを曲げる計算（AGSL。ライブラリは組み込まず、計算の部分を本アプリに合わせて書き直し） | Apache-2.0 |
| [Gson](https://github.com/google/gson) 2.10.1 | Spotify App Remote SDKが使うJSONの処理 | Apache License 2.0 |
| Kotlin / kotlinx.coroutines | 言語・非同期処理 | Apache License 2.0 |
| AndroidX（Core, Activity, Lifecycle, DataStore, DocumentFile） | Androidの基盤 | Apache License 2.0 |
| Jetpack Compose | 画面 | Apache License 2.0 |
| [Fluent UI System Icons](https://github.com/microsoft/fluentui-system-icons) / [Fluent UI Android](https://github.com/microsoft/fluentui-android) | アイコンの形（SVGのパスをそのまま使用）と、色・文字の大きさ・角の丸みなどの値（デザイントークン）。画面の部品はFluent 2にならって本アプリで作成 | MIT |
| [ISRG Root X1 / X2](https://letsencrypt.org/certificates/)（Let's Encryptのルート証明書） | UCRT Legacyだけ: Android 7.0以前でMusicBrainzなどにつなぐときの証明書の確認（公開されている証明書をそのまま同梱） | 公開の証明書（ライセンスの定めなし） |
| [CUETools](https://github.com/gchudov/cuetools.net)（Gregory S. Chudov ほか） | CUETools DB（CTDB）での照合と修復の仕組み（Reed-Solomon の値の並べ方・オフセットの探し方・CRC の範囲。仕様を読んでKotlinで書き起こし） | GPL-2.0以降 |
| [CUETools DB](http://db.cuetools.net) | 取り込みの照合と修復の値（ディスクのTOCで問い合わせ） | データベースの利用 |
| [MusicBrainz](https://musicbrainz.org) | 曲情報 | CC0 1.0（コアデータ） |
| [Cover Art Archive](https://coverartarchive.org) | ジャケット画像 | 各画像の権利者による |

## jump3r（LGPL）について

jump3rは改変せず、独立したライブラリ（Maven: `de.sciss:jump3r:1.0.5`）として利用しています。ソースコードは上記のリポジトリとMaven Centralから入手できます。LGPLに基づき、このプロジェクトのソースコードから、ライブラリを差し替えたアプリをビルドできます。

## 本アプリ独自の実装

FLACエンコーダー、MP4・ID3タグの処理、USB光学ドライブの制御（SCSI/MMC）、USBオーディオ（UAC1/UAC2）ドライバー、DSD（DSF/DSDIFF）の読み込み・DoP・PCM変換、ID3v2の読み取り、`javax.sound.sampled` 互換クラスは本アプリ独自の実装で、本アプリと同じGPL v3で提供しています。AAC-LCのデコーダー（MP4・ADTSの読み込みを含む）と、Ogg Vorbisのデコーダーも本アプリ独自の実装です（AACの規格の符号表と、HE-AACのSBR・パラメトリックステレオはFFmpegのものを使用・移植。Vorbisは仕様のとおりに作り、細かい計算は[stb_vorbis](https://github.com/nothings/stb)（パブリックドメイン）と同じにしています）。AACのエンコードと、多くの形式の曲の再生には、Android OS内蔵のコーデックを使用しています。

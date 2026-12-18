# Spotify連携

ストリーミングの「Spotify」をオンにすると、Spotifyのライブラリを検索して、端末の公式Spotifyアプリで再生できます。

音は公式Spotifyアプリから出力されるため、UCRTのUSB DAC直接出力・イコライザー・DARは使われません（Spotifyは、他のアプリが音声データを受け取ることを認めていません）。

## 必要なもの

- Spotify Premium
- [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) での自分用アプリの登録

## 設定方法

1. Developer Dashboardでアプリを作成し、使用するAPIとして「Web API」と「Android」を選択します
2. 次の値を登録します
   - Redirect URI: `ucrt-spotify://callback`
   - Androidのパッケージ名: `com.uyatame.cdripper`
   - SHA-1フィンガープリント: UCRTの「ストリーミング → Spotify」に表示される値（APKに署名した鍵によって変わります）
3. UCRTのSpotifyの画面にクライアントIDを入力して、ログインします

クライアントIDとトークンは端末内にのみ保存します。ログインにはPKCEを使うため、クライアントシークレットは不要です。

## Premiumがない場合

2026年2月からのSpotifyの規約により、開発モードのアプリは、Developer Dashboardで登録した本人がPremiumに加入していないと、ログインもWeb APIも使えません。UCRTは各自がアプリを登録する仕組みのため、**Premiumに加入していないとSpotify連携にはログインできません**。

Premiumのユーザーが登録したアプリのUser Managementに追加してもらえば、無料アカウントでもログインできます（登録者本人を含めて5人まで）。その場合に使える機能は次のとおりです。

| 機能 | Premium | 無料（Premiumユーザーのアプリに追加） | 無料（自分で登録） |
|---|---|---|---|
| ログイン | ○ | ○ | × |
| 検索、ライブラリ・プレイリストの閲覧 | ○ | ○ | × |
| お気に入り・保存・フォロー、プレイリストの編集 | ○ | ○ | × |
| 再生・一時停止・曲送り | ○ | △ 無料プランの制限あり（シャッフル再生、スキップ回数など） | × |
| 曲を選んで再生、アルバム・プレイリストの途中から再生 | ○ | △ 選んだ曲から再生されない場合あり | × |
| キューへの追加、Spotify Connectの切り替え、音量 | ○ | ×（Web APIの再生操作はPremium限定） | × |
| 次に再生される曲の表示 | ○ | 不明 | × |
| 他の音楽アプリの再生コントロールでの表示・操作 | ○ | ○ | ○（アプリ登録・ログイン不要） |

無料アカウントの△と「不明」はSpotifyのドキュメントに基づく内容で、実機では確認していません。

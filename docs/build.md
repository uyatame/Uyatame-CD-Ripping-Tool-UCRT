# ビルド

## PC（Android Studio / コマンドライン）

JDK 17とAndroid SDK（platform 37）が必要です。Android Studioで開いてビルドするか、プロジェクトのルートで次のコマンドを実行してください。必要なバージョンのGradleはGradle Wrapperが自動でダウンロードします。

```bash
./gradlew assembleRelease        # Windowsでは gradlew.bat assembleRelease
```

## Termux（Android端末上）

```bash
pkg install git openjdk-17 gradle aapt2
git clone https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT.git ~/UyatameCdRipper
cd ~/UyatameCdRipper
echo "android.aapt2FromMavenOverride=$PREFIX/bin/aapt2" >> ~/.gradle/gradle.properties
echo "sdk.dir=$HOME/android-sdk" > local.properties   # Android SDK（platform 37）のパス
gradle assembleRelease --no-daemon
```

2回目以降は `tools/termux-build.sh` で、ソースの更新、ビルド、ダウンロードフォルダーへのAPKのコピーをまとめて実行できます。次のエイリアスを登録しておくと、`ucrt` と入力するだけでビルドできます。

```bash
echo "alias ucrt='bash ~/UyatameCdRipper/tools/termux-build.sh'" >> ~/.bashrc && source ~/.bashrc
```

## テスト

内蔵デコーダー（FLAC / ALAC / WavPack / APE / AIFF）の出力が元のデータとビット単位で一致するか、英語と日本語の文字列リソースがそろっているかなどを単体テストで確認しています。

```bash
./gradlew testDebugUnitTest
```

pushとプルリクエストのたびに、GitHub Actionsでテストとビルドが実行されます。

## 署名

プロジェクトのルートに `keystore.properties` を置くと、その鍵でリリースビルドに署名します。ファイルがない場合はデバッグ鍵で署名します。`keystore.properties` と鍵ファイルはコミットしないでください。

デバッグ版は、リポジトリに入っている共通のデバッグ鍵（`keystores/debug.keystore`、パスワードは `android`）で署名します。どこでビルドしても同じ署名になるので、ほかの環境でビルドしたデバッグ版の上にそのまま上書きでインストールできます。この鍵は公開用ではありません。

```properties
storeFile=/path/to/ucrt-release.jks
storePassword=********
keyAlias=ucrt
keyPassword=********
```

## ブランチとリリース

- 最新のソースは `main` ブランチにあります
- リリースは `main` に `v0.9.0` のようなタグを付けて作成し、APKをReleasesに添付しています
- v0.9.0からは、UCRT Legacyも同じリリースに含めています（バージョン番号も共通）。それ以前のLegacyは `legacy-v0.2.0` のような別のタグです
- `-alpha` などが付いたバージョンはプレリリースです

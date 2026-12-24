import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipInputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** 画面の画像のテストを入れるか(-Pscreenshots) */
val screenshots = providers.gradleProperty("screenshots").isPresent

android {
    namespace = "com.uyatame.ucrt"
    // Android 17(API 37)の SDK でビルドする(今後 Android 17 の新しい機能を使えるように。ユーザーの指示)。
    // Android Gradle Plugin 8.9 は正式には 36 までなので、gradle.properties で警告を止めている
    compileSdk = 37

    defaultConfig {
        // アプリ ID は公開済みの版から変えない(変えると別のアプリ扱いになり、上書き更新や設定の引き継ぎができなくなる)
        applicationId = "com.uyatame.cdripper"
        // Android 6.0 から(Android 6.0・7.x は試験的な対応)。Android 4.0〜5.1 は別のアプリ(legacy)で対応する
        minSdk = 23
        targetSdk = 37
        versionCode = 49
        // 次にリリースする版。テスト用のビルド(tools/termux-build.sh)では、後ろに ".test<テスト版>" が付く
        versionName = "0.10.0" + (findProperty("testVersion")?.let { ".test$it" } ?: "")
    }

    // 公開用の署名鍵。keystore.properties(Git には含めない)があればそれで署名し、無ければデバッグ鍵で署名する
    val keyProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    signingConfigs {
        // デバッグ版の署名鍵は、どこでビルドしても同じになるようリポジトリに入れたものを使う(上書き更新できるように)。公開用の鍵ではない
        getByName("debug") {
            storeFile = rootProject.file("keystores/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (keyProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8 で使っていないコードを除き、処理を軽くする(test0.7.0 から)。名前の付け替え(難読化)はしない。
            // 名前やリフレクションで呼ばれる部品(JNA・Bouncy Castle・sshj・smbj・jump3r・Spotify など)を残す設定は proguard-rules.pro
            isMinifyEnabled = true
            // 使っていない画像や文言の削除は、名前で探す画面の部品があるかもしれないので、まだしない
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    lint { checkReleaseBuilds = false }
    // 画面の部品の見た目を、PC 上の単体テストで画像にして確かめる(Robolectric。端末なしで描ける)
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric が Android の部品を取ってくる場所(-ProbolectricRepo=... で変えられる。Maven Central が混んでいるとき用)
        unitTests.all { t ->
            providers.gradleProperty("robolectricRepo").orNull?.let { t.systemProperty("robolectric.dependency.repo.url", it) }
        }
    }
    // 画面の画像のテスト(src/screenshotTest)は、-Pscreenshots を付けたときだけ入れる
    // (Robolectric は初回に Android の部品(約 150 MB)を取ってくるので、ふだんのビルドでは使わない)
    if (screenshots) sourceSets.getByName("test").java.srcDir("src/screenshotTest/java")
    // app と legacy で共通のソースと文言(core。どちらのアプリにもそのまま入る)
    sourceSets["main"].java.srcDir("../core/src/main/java")
    sourceSets["main"].res.srcDir("../core/src/main/res")
    // テスト版(tools/termux-build.sh が -PtestVersion を渡したビルド)にだけ、動作を確かめるための調査用のコードを入れる。
    // リリース版には、同じ名前の「何もしない」部品(notesttools)が入る(リリースのビルドに、調査用のコードを入れないため)
    sourceSets["main"].java.srcDir(if (findProperty("testVersion") != null) "src/testtools/java" else "src/notesttools/java")
    // 取り込みの変換に使う FFmpeg(fetchFfmpeg が取ってくる lib/<ABI>/libffmpeg.so)
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("ffmpeg/jniLibs").get().asFile)
    // 周波数の変換に使う SoX Resampler(fetchSoxr が取ってくる lib/<ABI>/libsoxr.so。取れなければ入らない)
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("soxr/jniLibs").get().asFile)
    // FFmpeg はプログラムとして実行するので、インストール時に lib を展開させる(展開しないと実行できない)
    packaging {
        jniLibs { useLegacyPackaging = true }
        // ネットワーク(NAS)の部品(smbj・sshj・BouncyCastle)に入っている、重なるファイル
        resources.excludes += setOf("META-INF/versions/**", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/*.kotlin_module.bak", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// Spotify App Remote SDK(https://github.com/spotify/android-sdk のリリース v0.8.0)
val spotifyAarName = "spotify-app-remote-release-0.8.0.aar"
val spotifyAarUrl = "https://github.com/spotify/android-sdk/releases/download/v0.8.0-appremote_v2.1.0-auth/$spotifyAarName"
val spotifyAarSha256 = "b5a6dd880eaf01f63a871cba9ef7af77c341f8a94ffc8fdf2e9021f9a9d4c198"
val spotifyAar = layout.buildDirectory.file("spotify/$spotifyAarName")

fun sha256Hex(b: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

val fetchSpotifySdk = tasks.register("fetchSpotifySdk") {
    val out = spotifyAar
    outputs.file(out)
    doLast {
        val f = out.get().asFile
        if (f.exists() && sha256Hex(f.readBytes()) == spotifyAarSha256) return@doLast
        logger.lifecycle("Spotify App Remote SDK を取得: $spotifyAarUrl")
        val bytes = downloadText(spotifyAarUrl)
        val got = sha256Hex(bytes)
        check(got == spotifyAarSha256) { "Spotify App Remote SDK の SHA-256 が一致しません: $got" }
        f.parentFile.mkdirs()
        f.writeBytes(bytes)
    }
}

// CD の取り込みの変換(FLAC・MP3)に使う FFmpeg。tools/ffmpeg/build.sh を GitHub Actions(.github/workflows/ffmpeg.yml)で
// ビルドしてこのリポジトリのリリースに置いたもの。ビルド時に取得し、SHA-256 を確かめてから APK に入れる(リポジトリには入れない)
val ffmpegRelease = "ffmpeg-8.1.3-2"
val ffmpegUrl = "https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/releases/download/$ffmpegRelease/ucrt-ffmpeg.zip"
val ffmpegSha256 = "7f3aa514273aaadc051caad86f6255a8d55c9be57260fbe6070a3fc341043dd6"
val ffmpegDir = layout.buildDirectory.dir("ffmpeg")

val fetchFfmpeg = tasks.register("fetchFfmpeg") {
    val out = ffmpegDir
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile
        val zip = File(dir, "$ffmpegRelease.zip")
        if (!zip.exists() || sha256Hex(zip.readBytes()) != ffmpegSha256) {
            logger.lifecycle("FFmpeg を取得: $ffmpegUrl")
            val bytes = downloadText(ffmpegUrl)
            val got = sha256Hex(bytes)
            check(got == ffmpegSha256) { "FFmpeg の SHA-256 が一致しません: $got" }
            dir.mkdirs()
            zip.writeBytes(bytes)
        }
        val libs = File(dir, "jniLibs")
        libs.deleteRecursively()
        ZipInputStream(zip.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                // lib/<ABI>/libffmpeg.so だけを取り出す
                val m = Regex("^lib/([A-Za-z0-9_-]+)/libffmpeg\\.so$").find(e.name) ?: continue
                val f = File(libs, "${m.groupValues[1]}/libffmpeg.so")
                f.parentFile.mkdirs()
                f.outputStream().use { z.copyTo(it) }
            }
        }
        check(File(libs, "arm64-v8a/libffmpeg.so").exists()) { "FFmpeg の中身が足りません" }
    }
}
tasks.named("preBuild") { dependsOn(fetchFfmpeg) }

// 周波数の変換に使う SoX Resampler Library(libsoxr、LGPL-2.1)。tools/soxr/build.sh を GitHub Actions(.github/workflows/soxr.yml)で
// ビルドしてこのリポジトリのリリースに置いたもの。ビルド時に取得し、SHA-256 を確かめてから APK に入れる(リポジトリには入れない)。
// 取れなかった(リリースがまだ無い・つながらない)ときは入れずにビルドを続ける(アプリは内蔵の変換を使う)。
// 手元の zip を使うときは -PsoxrZip=<zip のパス>(SHA-256 は同じように確かめる)
val soxrRelease = "soxr-0.1.3-1"
val soxrUrl = "https://github.com/uyatame/Uyatame-CD-Ripping-Tool-UCRT/releases/download/$soxrRelease/ucrt-soxr.zip"
val soxrSha256 = "fa364711172d1e178241a7f68406f4f8b48d873b425d2c38a7969c32770f0985"
val soxrDir = layout.buildDirectory.dir("soxr")

val fetchSoxr = tasks.register("fetchSoxr") {
    val out = soxrDir
    val local = findProperty("soxrZip")?.toString()
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile
        val zip = File(dir, "$soxrRelease.zip")
        val libs = File(dir, "jniLibs")
        if (!zip.exists() || sha256Hex(zip.readBytes()) != soxrSha256) {
            val bytes = try {
                if (local != null) File(local).readBytes() else {
                    logger.lifecycle("SoX Resampler を取得: $soxrUrl")
                    downloadText(soxrUrl)
                }
            } catch (e: Exception) {
                logger.warn("SoX Resampler を取得できませんでした(入れずにビルドします): ${e.message}")
                libs.deleteRecursively()
                return@doLast
            }
            val got = sha256Hex(bytes)
            check(got == soxrSha256) { "SoX Resampler の SHA-256 が一致しません: $got" }
            dir.mkdirs()
            zip.writeBytes(bytes)
        }
        libs.deleteRecursively()
        ZipInputStream(zip.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                // lib/<ABI>/libsoxr.so だけを取り出す
                val m = Regex("^lib/([A-Za-z0-9_-]+)/libsoxr\\.so$").find(e.name) ?: continue
                val f = File(libs, "${m.groupValues[1]}/libsoxr.so")
                f.parentFile.mkdirs()
                f.outputStream().use { z.copyTo(it) }
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchSoxr) }

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.ui:ui")
    // 画面の部品は Fluent 2 にならった自前のもの(app/src/main/java/com/uyatame/ucrt/fluent)。foundation だけで作る
    implementation("androidx.compose.foundation:foundation")
    // 起動を速くする: Compose などが持っている「よく使う処理の一覧」(ベースラインプロファイル)を、
    // Play ストアを通さずに入れたときも Android に渡して、先に機械語にしておいてもらう
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.datastore:datastore-preferences:1.1.4")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // MP3エンコーダ: jump3r(LAME 3.98.4 Java移植版) LGPL v2.1+
    implementation("de.sciss:jump3r:1.0.5")
    // USB DAC 直接出力: usbfs の ioctl を呼ぶために使う JNA(Apache-2.0 / LGPL-2.1 のデュアルライセンス。Apache-2.0 を選択)
    implementation("net.java.dev.jna:jna:5.14.0@aar")
    // Spotify: 公式 Spotify アプリでの再生を操作する App Remote SDK(Apache-2.0)。Maven で配られていないので、
    // ビルド時に GitHub のリリースから取得して、ファイルの SHA-256 を確かめてから使う(リポジトリには入れない)
    implementation(files(spotifyAar).builtBy(fetchSpotifySdk))
    // Spotify へのログイン(Apache-2.0)。Spotify アプリが入っていれば Spotify アプリで許可するので、App Remote も使えるようになる
    implementation("com.spotify.android:auth:5.0.0")
    // App Remote SDK が Spotify アプリとのやり取りに使う JSON ライブラリ(Apache-2.0)
    implementation("com.google.code.gson:gson:2.10.1")
    // ネットワーク(NAS): SMB(smbj)、SFTP(sshj)、WebDAV(OkHttp)。FTP は自前
    implementation("com.hierynomus:smbj:0.13.0")
    implementation("com.hierynomus:sshj:0.38.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.78.1")
    implementation("org.slf4j:slf4j-nop:2.0.9")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // 単体テスト(PC 上で動かす。内蔵デコーダーや文言のリソースなどを確かめる)
    testImplementation("junit:junit:4.13.2")
    // 単体テストで本物の org.json を使う(Android の単体テストでは、何もしない代用品になるため)
    testImplementation("org.json:json:20240303")
    // 画面の部品を PC 上で描いて画像にするテスト(Robolectric・Compose のテスト用部品)。-Pscreenshots のときだけ
    if (screenshots) {
        testImplementation("org.robolectric:robolectric:4.14.1")
        testImplementation(platform("androidx.compose:compose-bom:2025.04.01"))
        testImplementation("androidx.compose.ui:ui-test-junit4")
        debugImplementation("androidx.compose.ui:ui-test-manifest")
    }
}

// ---------------------------------------------------------------
// ライセンス全文の同梱: 公式サイトから原文をそのまま取得して assets に入れる
// (初回ビルド時のみダウンロード。取得済みなら再取得しない)
// ---------------------------------------------------------------
val licenseDir = layout.projectDirectory.dir("src/main/assets/licenses")
val licenseSources = mapOf(
    "LGPL-2.1.txt" to "https://www.gnu.org/licenses/old-licenses/lgpl-2.1.txt",
    "Apache-2.0.txt" to "https://www.apache.org/licenses/LICENSE-2.0.txt",
)
val optionalLicenseSources = mapOf(
    "CC0-1.0.txt" to "https://creativecommons.org/publicdomain/zero/1.0/legalcode.txt",
)

fun downloadText(url: String): ByteArray {
    val conn = URI(url).toURL().openConnection()
    conn.connectTimeout = 20000
    conn.readTimeout = 60000
    conn.setRequestProperty("User-Agent", "UCRT-build")
    return conn.getInputStream().use { it.readBytes() }
}

val fetchLicenses = tasks.register("fetchLicenses") {
    outputs.dir(licenseDir)
    doLast {
        val dir = licenseDir.asFile
        dir.mkdirs()
        licenseSources.forEach { (name, url) ->
            val f = File(dir, name)
            if (!f.exists() || f.length() < 1000) {
                logger.lifecycle("ライセンス全文を取得: $url")
                // 通常はプロジェクトに同梱済み。無い場合だけ取得し、失敗してもビルドは止めない
                runCatching { downloadText(url) }
                    .onSuccess { if (it.size >= 1000) f.writeBytes(it) }
                    .onFailure { logger.warn("ライセンス全文を取得できませんでした: $url (${it.message})") }
            }
        }
        optionalLicenseSources.forEach { (name, url) ->
            val f = File(dir, name)
            if (!f.exists() || f.length() < 500) {
                runCatching { downloadText(url) }
                    .onSuccess { if (it.size >= 500) f.writeBytes(it) }
                    .onFailure { logger.warn("任意のライセンス文を取得できませんでした: $url") }
            }
        }
    }
}

tasks.named("preBuild") { dependsOn(fetchLicenses) }

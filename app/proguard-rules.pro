# UCRT のリリース版の R8(使っていないコードを除き、処理を軽くする)の設定。
# Android の標準の設定(proguard-android-optimize.txt)と、各ライブラリが持っている設定に、ここの設定を足して使う。
#
# 方針
# - 名前の付け替え(難読化)はしない。UCRT はソースを公開している(GPL-3.0)ので隠す意味がなく、
#   名前を残せばログやエラーの文(e.javaClass.simpleName など)がそのまま読める。
#   名前で部品を探すライブラリ(JNA、Bouncy Castle など)も、名前が変わって壊れることがなくなる。
# - 使っていないコードの削除と最適化はする(APK が小さくなり、起動と処理が軽くなる)。
# - 名前(文字列)やリフレクションで呼ばれるものは、下で丸ごと残す。

-dontobfuscate

# 例外の行番号をログに残す(難読化しないので、行番号の対応表がなくても読める)
-keepattributes SourceFile,LineNumberTable
# リフレクションで型や注釈を読むライブラリ(Gson、smbj のイベントの仕組みなど)のために残す
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,Exceptions

# ---------------------------------------------------------------
# JNA(USB DAC への直接出力で usbfs の ioctl を呼ぶ)
# ネイティブ側(libjnidispatch.so)が、クラスやフィールドを名前で探して読み書きする。
# 消したり変えたりすると、USB DAC の直接出力が起動時に落ちる
# ---------------------------------------------------------------
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { *; }
# 構造体(soxr の品質の指定など)はクラスごと残す(フィールドを名前で読むため。注釈も消さない)
-keep class * extends com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Library { *; }
-keep class * implements com.sun.jna.Callback { *; }
-dontwarn com.sun.jna.**

# ---------------------------------------------------------------
# Bouncy Castle(NAS の SFTP・SMB の暗号)
# 暗号の部品(アルゴリズム)を、クラスの名前の文字列から作る。丸ごと残す
# ---------------------------------------------------------------
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# ---------------------------------------------------------------
# NAS: sshj(SFTP)、smbj(SMB)と、それらが使う部品
# 暗号・鍵の種類の部品を名前から作ったり、注釈の付いたメソッドをリフレクションで呼んだりする
# ---------------------------------------------------------------
-keep class net.schmizz.** { *; }
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class net.i2p.crypto.eddsa.** { *; }
-keep class com.jcraft.jzlib.** { *; }
-dontwarn net.schmizz.**
-dontwarn com.hierynomus.**
-dontwarn net.engio.mbassy.**
-dontwarn net.i2p.crypto.eddsa.**
-dontwarn com.jcraft.jzlib.**

# ログの部品(slf4j)。何も出さない実装(slf4j-nop)を名前で探して読み込む
-keep class org.slf4j.** { *; }
-dontwarn org.slf4j.**

# ---------------------------------------------------------------
# MP3 エンコーダ(jump3r)
# core の Mp3Sink が、LameEncoder と javax.sound.sampled.AudioFormat(アプリに同梱した互換クラス)を
# リフレクションで作って呼ぶ(コンストラクター・メソッド・定数を名前で探す)
# ---------------------------------------------------------------
-keep class de.sciss.jump3r.** { *; }
-keep class javax.sound.sampled.** { *; }
-dontwarn de.sciss.jump3r.**

# ---------------------------------------------------------------
# Spotify(App Remote SDK とログイン)
# Spotify アプリとのやり取りの JSON を Gson でリフレクションを使って読み書きする
# ---------------------------------------------------------------
-keep class com.spotify.** { *; }
-dontwarn com.spotify.**
-keep class com.google.gson.** { *; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-dontwarn com.google.gson.**

# ---------------------------------------------------------------
# 設定の保存(DataStore)の中の protobuf(ライブラリの設定にもあるが、念のため)
# ---------------------------------------------------------------
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# ---------------------------------------------------------------
# ライブラリが参照しているが Android に無い(使わない)部品。
# 実際には呼ばれない(LDAP、Kerberos、PC 用の画面や音声の部品、注釈など)ので、警告を止める
# ---------------------------------------------------------------
-dontwarn javax.naming.**
-dontwarn javax.el.**
-dontwarn javax.sound.**
-dontwarn javax.security.auth.kerberos.**
-dontwarn javax.annotation.**
-dontwarn javax.lang.model.**
-dontwarn javax.script.**
-dontwarn javax.management.**
-dontwarn org.ietf.jgss.**
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn java.lang.management.**
-dontwarn sun.**
-dontwarn com.sun.**
-dontwarn com.fasterxml.jackson.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.jetbrains.annotations.**
-dontwarn edu.umd.cs.findbugs.annotations.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

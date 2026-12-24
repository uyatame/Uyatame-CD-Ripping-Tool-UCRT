package com.uyatame.ucrt.player.dsd

import android.content.Context
import android.net.Uri
import com.uyatame.ucrt.meta.Cover
import com.uyatame.ucrt.rip.Id3Tags
import com.uyatame.ucrt.rip.Id3v2
import com.uyatame.ucrt.tags.Id3Data
import com.uyatame.ucrt.tags.Id3Keep
import com.uyatame.ucrt.tags.Id3Reader
import com.uyatame.ucrt.tags.TagExtra
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** DSD ファイルの曲情報の読み書き */
object DsdTags {
    class Result(val info: DsdInfo, val tags: Id3Data?)

    /** 曲情報と基本情報を読む。読めなければ null */
    fun read(ctx: Context, uri: Uri): Result? {
        val f = RandomFile.open(ctx, uri) ?: return null
        return f.use {
            val info = runCatching { DsdFile.parse(it) }.getOrNull() ?: return null
            var tags: Id3Data? = null
            if (info.id3Offset >= 0 && info.id3Length in 10..(64L shl 20)) {
                tags = runCatching { Id3Reader.parse(it.read(info.id3Offset, info.id3Length.toInt())) }.getOrNull()
            }
            if (tags == null && (info.diinTitle != null || info.diinArtist != null)) {
                tags = Id3Data(title = info.diinTitle, artist = info.diinArtist)
            }
            Result(info, tags)
        }
    }

    fun picture(ctx: Context, uri: Uri): ByteArray? = read(ctx, uri)?.tags?.picture

    /** タグを書き換えられる形式か(DSF のみ) */
    fun writable(name: String): Boolean = name.substringAfterLast('.', "").lowercase() == "dsf"

    /**
     * DSF のタグ(ファイル末尾の ID3v2)をその場で書き換える。音声データには触れない。
     * ジャンル・歌詞・コメントなど、書き換えない項目は残す(cover が null なら画像も)
     */
    fun writeDsf(ctx: Context, uri: Uri, t: Id3Tags, cover: Cover?, extra: TagExtra = TagExtra()) {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "rw") ?: throw IOException("cannot open")
        // ParcelFileDescriptor は Android 4.1 より前は Closeable でないので use は使わない(legacy で動くように)
        try {
            val p = pfd
            // 読み込み用と書き込み用のチャンネルを同じファイルから作る
            val rd = FileInputStream(p.fileDescriptor).channel
            rd.use { _ -> FileOutputStream(p.fileDescriptor).channel.use { ch -> writeTo(rd, ch, t, cover, extra) } }
        } finally {
            runCatching { pfd.close() }
        }
    }

    /** rd と ch は同じファイルの読み込み用と書き込み用 */
    internal fun writeTo(rd: FileChannel, ch: FileChannel, t: Id3Tags, cover: Cover?, extra: TagExtra) {
        val head = ByteBuffer.allocate(92).order(ByteOrder.LITTLE_ENDIAN)
        readAll(rd, head, 0)
        head.flip()
        if (head.limit() < 92 || String(head.array(), 0, 4, Charsets.ISO_8859_1) != "DSD ") throw IOException("not DSF")
        val meta = head.getLong(20)
        val fmtSize = head.getLong(32)
        if (fmtSize !in 52..(1L shl 20)) throw IOException("bad DSF fmt")
        val dataHead = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        readAll(rd, dataHead, 28 + fmtSize)
        dataHead.flip()
        // data チャンクが見つからなければ書かない(おかしな位置にタグを書いてファイルを壊さないように)
        if (dataHead.limit() < 12 || String(dataHead.array(), 0, 4, Charsets.ISO_8859_1) != "data") throw IOException("bad DSF data")
        val dataSize = dataHead.getLong(4)
        val size = ch.size()
        if (dataSize < 12 || dataSize > size) throw IOException("bad DSF data")
        val dataEnd = 28 + fmtSize + dataSize
        // タグの位置が音声データより前・ファイルの外を指していたら信用しない(音声データを壊さないため)
        val tagPos = if (meta in dataEnd..size) meta else maxOf(dataEnd, size)
        var old: ByteArray? = null
        if (size > tagPos) {
            val b = ByteBuffer.allocate((size - tagPos).coerceAtMost(64L shl 20).toInt())
            readAll(rd, b, tagPos)
            old = b.array()
        }
        val kept = Id3Keep.from(old, cover == null, extra.id3Ids())
        val tag = Id3Keep.merge(Id3v2.build(t, cover, kept.rawApic), kept.frames + extra.id3Frames())
        // (先に書いてから、余りを切る。途中で書けなくなっても、前のタグより先に音声を失わない)
        writeAll(ch, ByteBuffer.wrap(tag), tagPos)
        ch.truncate(tagPos + tag.size)
        val total = tagPos + tag.size
        val upd = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        upd.putLong(total)
        upd.putLong(tagPos)
        upd.flip()
        writeAll(ch, upd, 12)
    }

    /** 1 回で全部読めるとは限らないので、終わりまで繰り返す */
    private fun readAll(ch: FileChannel, b: ByteBuffer, at: Long) {
        var p = at
        while (b.hasRemaining()) {
            val r = ch.read(b, p)
            if (r <= 0) break
            p += r
        }
    }

    private fun writeAll(ch: FileChannel, b: ByteBuffer, at: Long) {
        var p = at
        while (b.hasRemaining()) p += ch.write(b, p)
    }
}

package com.uyatame.ucrt.player

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.uyatame.ucrt.rip.RipLogReader

/** 曲と同じフォルダにある UCRT の取り込みログから、照合の結果を読む。log は画面に出すログの文 */
class RipStatus(val result: RipLogReader.Result, val log: String) {
    companion object {
        private const val MAX_LOG = 2L shl 20

        /** UCRT で取り込んだ曲でなければ(ログが無い・ログにこの曲が無い)null。ファイルを読むので、画面のスレッドの外で呼ぶ */
        fun load(ctx: Context, item: PlayItem): RipStatus? = runCatching {
            val uri = item.uri ?: return null
            if (uri.scheme != "content" || com.uyatame.ucrt.library.Cue.isCue(uri.toString())) return null
            val folder = item.folderId?.takeIf { it.isNotEmpty() } ?: return null
            val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return null
            val tree = DocumentsContract.buildTreeDocumentUri(uri.authority, DocumentsContract.getTreeDocumentId(uri))
            val ids = ArrayList<String>()
            ctx.contentResolver.query(
                DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(1)?.endsWith(".log", ignoreCase = true) == true && c.getLong(2) <= MAX_LOG) ids += c.getString(0)
                }
            }
            for (id in ids) {
                val doc: Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                val bytes = ctx.contentResolver.openInputStream(doc)?.use { s ->
                    // (大きさを知らせてこない保存先もあるので、読みながらも上限を見る)
                    val out = java.io.ByteArrayOutputStream()
                    val b = ByteArray(16384)
                    while (out.size() <= MAX_LOG) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n) }
                    out.toByteArray().takeIf { it.size <= MAX_LOG }
                } ?: continue
                val text = String(bytes, Charsets.UTF_8)
                RipLogReader.find(text, name)?.let { return RipStatus(it, text) }
            }
            null
        }.getOrNull()
    }
}

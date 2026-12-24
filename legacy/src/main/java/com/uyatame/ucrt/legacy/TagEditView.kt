package com.uyatame.ucrt.legacy

import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.uyatame.ucrt.R
import com.uyatame.ucrt.S
import com.uyatame.ucrt.legacy.ui.Btn
import com.uyatame.ucrt.legacy.ui.Icons
import com.uyatame.ucrt.legacy.ui.MATCH
import com.uyatame.ucrt.legacy.ui.Pal
import com.uyatame.ucrt.legacy.ui.ProgressBarView
import com.uyatame.ucrt.legacy.ui.Type
import com.uyatame.ucrt.legacy.ui.WRAP
import com.uyatame.ucrt.legacy.ui.add
import com.uyatame.ucrt.legacy.ui.addDivider
import com.uyatame.ucrt.legacy.ui.button
import com.uyatame.ucrt.legacy.ui.card
import com.uyatame.ucrt.legacy.ui.dp
import com.uyatame.ucrt.legacy.ui.enabled
import com.uyatame.ucrt.legacy.ui.field
import com.uyatame.ucrt.legacy.ui.hbox
import com.uyatame.ucrt.legacy.ui.icon
import com.uyatame.ucrt.legacy.ui.iconButton
import com.uyatame.ucrt.legacy.ui.setIcon
import com.uyatame.ucrt.legacy.ui.tap
import com.uyatame.ucrt.legacy.ui.text
import com.uyatame.ucrt.legacy.ui.vbox
import com.uyatame.ucrt.tags.TagExtra

/** 曲情報の編集画面の 1 曲分(入力中の値。本家の TrackForm) */
class TrackForm(
    val number: String,
    var title: String,
    var artist: String,
    val length: String,
    val detailSupported: Boolean,
    var composer: String = "",
    var lyricist: String = "",
    var comment: String = "",
    var lyrics: String = "",
    /** 何曲目か・何枚目か(入力中の値。空なら書き換えない。CD の画面では使わない) */
    var trackNo: String = "",
    var discNo: String = "",
) {
    var open = false
    val hasDetail: Boolean get() = composer.isNotBlank() || lyricist.isNotBlank() || comment.isNotBlank() || lyrics.isNotBlank()

    fun extra(genre: String): TagExtra =
        if (!detailSupported) TagExtra() else TagExtra(genre.trim(), composer.trim(), lyricist.trim(), comment.trim(), lyrics.trim())
}

/**
 * 曲情報の編集画面の全体(本家の TagForm)。
 * numbers: トラック番号・曲数・ディスク番号・枚数も入力できるか(ライブラリ。CD は目次で決まるので、何枚目かと枚数だけ)
 */
class TagForm(
    var album: String, var albumArtist: String, var date: String, var genre: String, val tracks: List<TrackForm>,
    val numbers: Boolean = false,
    /** 曲数(全体) */
    var trackTotal: String = "",
    /** 何枚目か(CD の画面。ライブラリでは曲ごと) */
    var discNo: String = "",
    /** 枚数(全体) */
    var discTotal: String = "",
)

/** 何曲目かの表示 */
fun trackLabel(n: Int): String = S(R.string.track_n, n)

/** 曲の長さの表示(ミリ秒) */
fun lengthText(ms: Long): String = if (ms <= 0) "" else "%d:%02d".format(ms / 60000, ms / 1000 % 60)

/**
 * 曲情報の編集画面(画面いっぱい。本家の TagEditorPage)。ライブラリと CD の画面で使う。
 * 上の帯に「戻る」と「保存」、その下にアルバムの情報、曲ごとの曲名・アーティストと、開くと詳しい情報
 */
class TagEditView(
    private val act: LegacyActivity,
    title: String,
    private val form: TagForm,
    private val onCancel: () -> Unit,
    private val onSave: () -> Unit,
    private val dateLabel: String = S(R.string.year),
    private val note: String? = null,
    /** ジャケットとその変更のボタン(上に置く) */
    private val cover: View? = null,
    /** 開いたときに見せる曲(何番目か。曲のメニューから開いたとき、その曲までスクロールする。-1 なら上から) */
    private val focus: Int = -1,
) {
    val view: LinearLayout = vbox(act)
    private val progress = ProgressBarView(act, -1f, 4)
    private lateinit var saveBtn: View
    private val list = vbox(act)
    private var genreField: EditText? = null
    private val trackViews = ArrayList<() -> Unit>()
    private val cards = ArrayList<View>()
    private lateinit var sc: ScrollView
    /** 自動でスクロールした位置(利用者が動かしていなければ、作り直したあともその曲に合わせ直す) */
    private var autoY = -1

    /** 曲の詳しい情報を読み込んでいる間 */
    var loading = false
        set(v) {
            field = v
            progress.visibility = if (v) View.VISIBLE else View.GONE
            saveBtn.enabled(!v)
            genreField?.isEnabled = !v
            trackViews.forEach { it() }
        }

    init {
        val bar = hbox(act)
        bar.setPadding(dp(4), dp(4), dp(8), dp(4))
        bar.add(iconButton(act, Icons.ArrowBack, S(R.string.cancel), Pal.onSurface) { onCancel() }, w = 48, h = 48)
        bar.add(text(act, title, Type.TitleLarge), w = 0, weight = 1f, l = 4)
        saveBtn = button(act, S(R.string.save), Btn.Filled) { act.hideKeyboard(view); onSave() }
        bar.add(saveBtn, w = WRAP)
        view.add(bar)
        progress.visibility = View.GONE
        view.add(progress)
        sc = ScrollView(act)
        sc.isFillViewport = true
        list.setPadding(dp(16), dp(8), dp(16), dp(48))
        sc.addView(list)
        view.add(sc, h = 0, weight = 1f)
        build()
        scrollToFocus()
    }

    /** 開いた曲のカードまでスクロールする(並べ終えてから) */
    private fun scrollToFocus() {
        val c = cards.getOrNull(focus) ?: return
        sc.post {
            val y = (c.top - dp(8)).coerceAtLeast(0)
            sc.scrollTo(0, y)
            autoY = sc.scrollY
        }
    }

    private fun watch(e: EditText, set: (String) -> Unit) {
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { set(s?.toString().orEmpty()) }
        })
    }

    private fun input(value: String, label: String, singleLine: Boolean = true, set: (String) -> Unit): EditText {
        val f = field(act, value, label, singleLine)
        watch(f, set)
        return f
    }

    private fun labeledInput(parent: LinearLayout, value: String, label: String, w: Int = MATCH, weight: Float = 0f, singleLine: Boolean = true, set: (String) -> Unit): EditText {
        val col = vbox(act)
        col.add(text(act, label, Type.LabelMedium, Pal.primary), l = 4, b = 4)
        val f = input(value, label, singleLine, set)
        col.add(f)
        parent.add(col, w = w, weight = weight)
        return f
    }

    /** 番号の欄(数字だけ) */
    private fun numberInput(parent: LinearLayout, value: String, label: String, set: (String) -> Unit) {
        val f = labeledInput(parent, value, label, w = 0, weight = 1f) { set(it.filter { ch -> ch.isDigit() }) }
        f.inputType = android.text.InputType.TYPE_CLASS_NUMBER
    }

    private fun build() {
        cover?.let { list.add(it, b = 8) }
        if (note != null) list.add(text(act, note, Type.BodySmall, Pal.error, lines = 0), b = 8)
        // アルバムの情報(ここで入れた値は、全曲に書き込む)
        list.add(text(act, S(R.string.tag_album_common), Type.TitleMedium), b = 8)
        labeledInput(list, form.album, S(R.string.album)) { form.album = it }
        list.add(View(act), h = 8)
        labeledInput(list, form.albumArtist, S(R.string.album_artist)) { form.albumArtist = it; trackViews.forEach { f -> f() } }
        list.add(View(act), h = 8)
        val row = hbox(act, Gravity.TOP)
        labeledInput(row, form.date, dateLabel, w = 0, weight = 1f) { form.date = it }
        row.add(View(act), w = 8, h = 1)
        genreField = labeledInput(row, form.genre, S(R.string.genre), w = 0, weight = 1f) { form.genre = it }
        list.add(row)
        // 曲数・何枚目か・枚数
        list.add(View(act), h = 8)
        val nums = hbox(act, Gravity.TOP)
        if (form.numbers) numberInput(nums, form.trackTotal, S(R.string.tag_track_total)) { form.trackTotal = it }
        else numberInput(nums, form.discNo, S(R.string.tag_disc_no)) { form.discNo = it }
        nums.add(View(act), w = 8, h = 1)
        numberInput(nums, form.discTotal, S(R.string.tag_disc_total)) { form.discTotal = it }
        list.add(nums)
        list.add(View(act), h = 8)
        // 曲ごとの欄を、全曲まとめて入れる(本家と同じ)
        if (form.tracks.size > 1) list.add(bulkCard(), b = 8)
        list.addDivider()
        list.add(text(act, S(R.string.mb_tracks), Type.TitleMedium), t = 8)
        list.add(text(act, S(R.string.tag_detail_hint), Type.BodySmall, Pal.onSurfaceVariant, lines = 0), b = 10)
        cards.clear()
        form.tracks.forEach { t -> trackCard(t).also { cards += it; list.add(it, b = 10) } }
    }

    private fun trackCard(t: TrackForm): View {
        val c = card(act, Pal.containerHighest)
        c.setPadding(dp(12), dp(12), dp(12), dp(12))
        c.add(text(act, t.number + if (t.length.isNotEmpty()) S(R.string.legacy_paren, t.length) else "", Type.LabelLarge, Pal.primary), b = 6)
        // 何曲目か・何枚目か(ライブラリ)
        if (form.numbers) {
            val nr = hbox(act, Gravity.TOP)
            numberInput(nr, t.trackNo, S(R.string.tag_track_no)) { t.trackNo = it }
            nr.add(View(act), w = 8, h = 1)
            numberInput(nr, t.discNo, S(R.string.tag_disc_no)) { t.discNo = it }
            c.add(nr, b = 6)
        }
        labeledInput(c, t.title, S(R.string.title)) { t.title = it }
        c.add(View(act), h = 6)
        val artist = labeledInput(c, t.artist, S(R.string.artist)) { t.artist = it }
        // 詳しい情報(開いたときだけ出す)
        val head = hbox(act)
        head.setPadding(0, dp(10), 0, dp(6))
        val label = text(act, "", Type.BodyMedium, Pal.primary)
        head.add(label, w = 0, weight = 1f)
        val arrow = icon(act, Icons.ArrowDown, Pal.onSurfaceVariant, 20)
        head.add(arrow, w = 20, h = 20)
        c.add(head)
        val detail = vbox(act)
        val r = hbox(act, Gravity.TOP)
        labeledInput(r, t.composer, S(R.string.composer), w = 0, weight = 1f) { t.composer = it }
        r.add(View(act), w = 8, h = 1)
        labeledInput(r, t.lyricist, S(R.string.lyricist), w = 0, weight = 1f) { t.lyricist = it }
        detail.add(r, b = 6)
        labeledInput(detail, t.comment, S(R.string.comment)) { t.comment = it }
        detail.add(View(act), h = 6)
        val ly = labeledInput(detail, t.lyrics, S(R.string.lyrics), singleLine = false) { t.lyrics = it }
        ly.minLines = 4
        ly.maxLines = 14
        if (t.lyrics.trimStart().startsWith("[")) ly.typeface = android.graphics.Typeface.MONOSPACE
        detail.add(text(act, S(R.string.lyrics_hint), Type.BodySmall, Pal.onSurfaceVariant, lines = 0), t = 4)
        c.add(detail)
        val fields = ArrayList<EditText>()
        fun collect(v: View) { if (v is EditText) fields += v else if (v is android.view.ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i)) }
        collect(detail)
        fun update() {
            artist.hint = form.albumArtist
            label.text = when {
                !t.detailSupported -> S(R.string.tag_detail_unsupported)
                t.hasDetail && !t.open -> S(R.string.tag_detail) + S(R.string.legacy_paren, summary(t))
                else -> S(R.string.tag_detail)
            }
            label.setTextColor(if (t.detailSupported) Pal.primary else Pal.onSurfaceVariant)
            arrow.visibility = if (t.detailSupported) View.VISIBLE else View.GONE
            arrow.setIcon(if (t.open) Icons.ArrowUp else Icons.ArrowDown, Pal.onSurfaceVariant, 20)
            detail.visibility = if (t.open && t.detailSupported) View.VISIBLE else View.GONE
            fields.forEach { it.isEnabled = !loading }
        }
        head.tap(8f) { if (t.detailSupported && !loading) { t.open = !t.open; update() } }
        trackViews += { update() }
        update()
        return c
    }

    /** まとめて入力のカードを開いているか */
    private var bulkOpen = false
    private var bArtist: String? = null
    private var bComposer = ""
    private var bLyricist = ""
    private var bComment = ""
    private var bDisc = ""

    /**
     * 全曲にまとめて入力するカード。曲ごとの欄(アーティスト・作曲・作詞・コメント・何枚目か)を、全曲に同じ値で入れる。
     * 「全曲に適用」を押したときだけ書き換え、曲の欄を作り直す
     */
    private fun bulkCard(): View {
        val c = card(act, Pal.containerHighest)
        c.setPadding(dp(12), dp(12), dp(12), dp(12))
        val head = hbox(act)
        val tcol = vbox(act)
        tcol.add(text(act, S(R.string.tag_bulk), Type.TitleMedium))
        tcol.add(text(act, S(R.string.tag_bulk_desc), Type.BodySmall, Pal.onSurfaceVariant, lines = 0))
        head.add(tcol, w = 0, weight = 1f)
        head.add(icon(act, if (bulkOpen) Icons.ArrowUp else Icons.ArrowDown, Pal.onSurfaceVariant, 24), w = 24, h = 24)
        head.tap(8f) { bulkOpen = !bulkOpen; reload() }
        c.add(head)
        if (!bulkOpen) return c
        fun row(value: String, label: String, number: Boolean = false, set: (String) -> Unit, apply: () -> Unit) {
            val r = hbox(act, Gravity.BOTTOM)
            val f = labeledInput(r, value, label, w = 0, weight = 1f) { set(if (number) it.filter { ch -> ch.isDigit() } else it) }
            if (number) f.inputType = android.text.InputType.TYPE_CLASS_NUMBER
            r.add(button(act, S(R.string.tag_apply_all), Btn.Tonal) { act.hideKeyboard(view); apply(); reload() }, w = WRAP, l = 8)
            c.add(r, t = 8)
        }
        val artist = bArtist ?: form.tracks.firstOrNull()?.artist.orEmpty()
        row(artist, S(R.string.artist), set = { bArtist = it }) { val v = bArtist ?: artist; form.tracks.forEach { t -> t.artist = v } }
        c.add(button(act, S(R.string.tag_bulk_artist_from_album), Btn.Text) {
            if (form.albumArtist.isNotBlank()) { form.tracks.forEach { t -> t.artist = form.albumArtist }; reload() }
        }, w = WRAP, t = 4)
        row(bComposer, S(R.string.composer), set = { bComposer = it }) { form.tracks.filter { it.detailSupported }.forEach { t -> t.composer = bComposer } }
        row(bLyricist, S(R.string.lyricist), set = { bLyricist = it }) { form.tracks.filter { it.detailSupported }.forEach { t -> t.lyricist = bLyricist } }
        row(bComment, S(R.string.comment), set = { bComment = it }) { form.tracks.filter { it.detailSupported }.forEach { t -> t.comment = bComment } }
        if (form.numbers) {
            row(bDisc, S(R.string.tag_disc_no), number = true, set = { bDisc = it }) { form.tracks.forEach { t -> t.discNo = bDisc } }
            c.add(button(act, S(R.string.tag_renumber), Btn.Text) {
                form.tracks.forEachIndexed { i, t -> t.trackNo = (i + 1).toString() }
                form.trackTotal = form.tracks.size.toString()
                reload()
            }, w = WRAP, t = 4)
        }
        return c
    }

    /** 読み込んだ詳しい情報を入れて作り直す(form の値で) */
    fun reload() {
        trackViews.clear()
        val keep = autoY >= 0 && sc.scrollY == autoY
        list.removeAllViews()
        build()
        loading = loading
        if (keep) scrollToFocus()
    }

    private fun summary(t: TrackForm): String = buildList {
        if (t.composer.isNotBlank()) add(S(R.string.composer))
        if (t.lyricist.isNotBlank()) add(S(R.string.lyricist))
        if (t.comment.isNotBlank()) add(S(R.string.comment))
        if (t.lyrics.isNotBlank()) add(S(R.string.lyrics))
    }.joinToString(S(R.string.separator).trim().ifEmpty { "・" })
}

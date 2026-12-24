package com.uyatame.ucrt.library

/**
 * 一覧ごとの並べ替え(どの順か・逆の順か)を 1 つの文字に入れて覚えておく。
 * 書き方は "albums=2,songs=1r,artists=0r"(数字が並べ替えの番号、r が付くと逆の順)。
 * 読めない部分は無視する(壊れた値でも、標準の並びに戻るだけ)
 */
object ListSorts {
    private const val MAX_SORT = 15

    /** その一覧の並べ替え(番号, 逆の順か)。覚えていなければ (0, false) */
    fun get(spec: String, key: String): Pair<Int, Boolean> {
        for (part in spec.split(',')) {
            val eq = part.indexOf('=')
            if (eq <= 0 || part.substring(0, eq) != key) continue
            var v = part.substring(eq + 1)
            val rev = v.endsWith("r")
            if (rev) v = v.dropLast(1)
            val n = v.toIntOrNull()?.takeIf { it in 0..MAX_SORT } ?: 0
            return n to rev
        }
        return 0 to false
    }

    /** 並べ替えを書き換えた文字(ほかの一覧の分はそのまま) */
    fun put(spec: String, key: String, sort: Int, rev: Boolean): String {
        require(key.isNotEmpty() && ',' !in key && '=' !in key) { "bad key" }
        val rest = spec.split(',').filter { p -> p.isNotEmpty() && p.substringBefore('=') != key }
        val mine = if (sort == 0 && !rev) emptyList() else listOf("$key=${sort.coerceIn(0, MAX_SORT)}${if (rev) "r" else ""}")
        return (rest + mine).joinToString(",")
    }

    /** チップを押したとき: 選んでいる並べ替えなら逆の順に切り替え、ほかのなら選び直して標準の向きにする */
    fun tap(spec: String, key: String, sort: Int): String {
        val (cur, rev) = get(spec, key)
        return if (cur == sort) put(spec, key, sort, !rev) else put(spec, key, sort, false)
    }
}

/**
 * ジャンルの一覧の行(ジャンル, 曲の数, アルバムの数)。名前順(不明のジャンルは最後)。
 * アルバムは名前ではなくアルバムごとに数える(同じ名前の別のアルバムを 1 つにしない)
 */
fun genreRows(albums: List<LibAlbum>): List<Triple<String, Int, Int>> {
    val songs = HashMap<String, Int>()
    val keys = HashMap<String, HashSet<String>>()
    for (a in albums) for (t in a.tracks) {
        songs[t.genre] = (songs[t.genre] ?: 0) + 1
        keys.getOrPut(t.genre) { HashSet() }.add(a.key)
    }
    return songs.map { (g, n) -> Triple(g, n, keys[g]?.size ?: 0) }
        .map { it to it.first.lowercase() }
        .sortedWith(compareBy({ it.first.first.isEmpty() }, { it.second })).map { it.first }
}

/** ジャンルの並べ替え(0 = 名前、1 = アルバムの数の多い順。rev で逆の順)。不明のジャンルはいつも最後 */
fun sortGenres(byName: List<Triple<String, Int, Int>>, sort: Int, rev: Boolean): List<Triple<String, Int, Int>> {
    val known = byName.filter { it.first.isNotEmpty() }
    val unknown = byName.filter { it.first.isEmpty() }
    val l = if (sort == 1) known.sortedByDescending { it.third } else known
    return (if (rev) l.asReversed() else l) + unknown
}

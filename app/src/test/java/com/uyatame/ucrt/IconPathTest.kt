package com.uyatame.ucrt

import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.addPathNodes
import com.uyatame.ucrt.fluent.FluentIcons
import org.junit.Assert.assertEquals
import org.junit.Test

/** アイコンの 2 つ目の輪郭が、SVG と同じ位置(閉じた輪郭の始まりが起点)になること */
class IconPathTest {
    @Test fun moveAfterCloseStartsAtSubpathStart() {
        val n = FluentIcons.anchorMoves(addPathNodes("M3 3.75a.75.75 0 0 1 1.5 0v16.5a.75.75 0 0 1-1.5 0zm18 1c0-1.4-1.58-2.24-2.74-1.44z"))
        val i = n.indexOf(PathNode.Close)
        assertEquals(PathNode.MoveTo(3f, 3.75f), n[i + 1])
        assertEquals(PathNode.RelativeMoveTo(18f, 1f), n[i + 2])
    }

    @Test fun relativeSubpathsKeepTheirStart() {
        // 閉じない輪郭のあとの m は今の点から。そのあとの z の起点も合っていること
        val n = FluentIcons.anchorMoves(addPathNodes("M1 1h2v2m1 1h2v2zm5 5h1z"))
        assertEquals(PathNode.MoveTo(4f, 4f), n[n.indexOf(PathNode.Close) + 1])
    }
}

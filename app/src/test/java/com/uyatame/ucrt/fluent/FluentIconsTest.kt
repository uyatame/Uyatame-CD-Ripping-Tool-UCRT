package com.uyatame.ucrt.fluent

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fluent のアイコンが、どれも形(パス)を持って作れること */
class FluentIconsTest {
    @Test
    fun everyIconHasAPath() {
        val getters = FluentIcons::class.java.declaredMethods.filter { it.name.startsWith("get") && it.returnType == ImageVector::class.java }
        assertTrue(getters.size >= 60)
        for (g in getters) {
            val v = g.invoke(FluentIcons) as ImageVector
            val paths = (v.root as VectorGroup).filterIsInstance<VectorPath>()
            assertTrue("${g.name}: パスが無い", paths.isNotEmpty())
            for (p in paths) assertTrue("${g.name}: パスが空", p.pathData.size > 2)
        }
    }
}

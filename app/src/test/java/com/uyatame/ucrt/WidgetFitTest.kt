package com.uyatame.ucrt

import com.uyatame.ucrt.widget.WidgetArt
import com.uyatame.ucrt.widget.WidgetArt.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetFitTest {
    @Test fun unknownSizeShowsEverything() {
        for (s in Shape.values()) {
            val f = WidgetArt.fit(s, 0, 0)
            assertTrue(f.art && f.artist && f.prev)
        }
        assertEquals(1f, WidgetArt.fit(Shape.WIDE, 0, 0).let { it.artW / it.artH }, 0f)
    }

    @Test fun buttonsAlwaysFit() {
        for (w in 110..500 step 5) for (h in 40..300 step 5) {
            val wide = WidgetArt.fit(Shape.WIDE, w, h)
            val rest = w - 26 - if (wide.art) wide.artW.toInt() else 0
            assertTrue("$w x $h", rest >= 44 + 40 + if (wide.prev) 40 else 0)
            val tall = WidgetArt.fit(Shape.TALL, w, h)
            assertTrue("$w x $h", w - 24 >= 40 + 36 + if (tall.prev) 36 else 0)
            assertTrue(tall.artH > 0)
        }
    }

    @Test fun artKeepsTheShapeOfItsFrame() {
        // 高さが 200dp を超えると、幅は 200dp で止まる(正方形ではなくなる)
        val f = WidgetArt.fit(Shape.WIDE, 400, 260)
        assertEquals(200f, f.artW, 0f)
        assertEquals(260f, f.artH, 0f)
        assertFalse(WidgetArt.fit(Shape.WIDE, 180, 110).art)
    }

    @Test fun slimKeepsRoomForTitleAndButtons() {
        for (w in 110..500 step 5) for (h in 40..120 step 5) {
            val f = WidgetArt.fit(Shape.SLIM, w, h)
            if (f.art) assertTrue("$w x $h: ${f.artW}", f.artW in 40f..96f && w - f.artW >= 160f)
        }
        assertFalse(WidgetArt.fit(Shape.SLIM, 180, 60).art)
        assertTrue(WidgetArt.fit(Shape.SLIM, 320, 60).art)
    }
}

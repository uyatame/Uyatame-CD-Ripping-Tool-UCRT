package com.uyatame.ucrt.player

import org.junit.Assert.assertEquals
import org.junit.Test

class RoundToBitsTest {
    @Test fun roundsToNearest24BitStep() {
        val step = 1.0 / 8388608.0
        // 0.6 LSB は 1 LSB に(以前の切り捨てでは 0 になっていた)
        assertEquals(1 shl 8, roundToBits(0.6 * step, 24))
        assertEquals(0, roundToBits(0.4 * step, 24))
        assertEquals(-(1 shl 8), roundToBits(-0.6 * step, 24))
    }

    @Test fun keeps24BitSourcesExact() {
        for (n in intArrayOf(1, -1, 12345, -8388608, 8388607)) {
            assertEquals(n shl 8, roundToBits(n / 8388608.0, 24))
        }
    }

    @Test fun clampsAtFullScale() {
        assertEquals(8388607 shl 8, roundToBits(1.0, 24))
        assertEquals(Int.MIN_VALUE, roundToBits(-1.5, 24))
        assertEquals(Int.MAX_VALUE, roundToBits(2.0, 32))
    }

    @Test fun lowBitsAreZeroForTwentyFourBitDacs() {
        val v = roundToBits(0.123456789, 24)
        assertEquals(0, v and 0xFF)
    }
}

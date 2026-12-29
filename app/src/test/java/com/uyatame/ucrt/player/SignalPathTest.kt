package com.uyatame.ucrt.player

import com.uyatame.ucrt.player.SignalPath.Stage
import com.uyatame.ucrt.player.SignalPath.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** シグナルパスの図の組み立て */
class SignalPathTest {
    private fun path(codec: String, rate: Int, bits: Int, c: OutChain?, eq: Boolean = false, vol: Boolean = false, cast: Boolean = false, rg: Boolean = false) =
        SignalPath.build(SignalPath.Input(codec, rate, bits, c, cast, rg, eq, false, vol))

    private fun SignalPath.Path.stages() = nodes.map { it.stage }

    @Test fun usbWithUpsampling() {
        val p = path("FLAC", 44100, 16, OutChain(OutRoute.USB, 44100, 176400, 24, OutConv.PCM, filter = "SoX VHQ"))
        assertEquals(listOf(Stage.SOURCE, Stage.DECODE, Stage.DAR, Stage.OUTPUT, Stage.DEVICE), p.stages())
        assertEquals(5, p.active)
        assertEquals(listOf(Stage.EQ, Stage.VOLUME), p.bypassed)
        assertEquals(listOf("16 / 44.1", "16 / 44.1", "24 / 176.4", "24 / 176.4"), p.links.map { it.fmt?.pill })
        assertEquals(listOf(false, false, true, true), p.links.map { it.converted })
        assertEquals(listOf(Tone.CD, Tone.CD, Tone.HIRES, Tone.HIRES), p.links.map { it.fmt?.tone })
        assertEquals(listOf(Stage.DAR), p.dsp)
    }

    @Test fun lossyStaysLossyAfterUpsampling() {
        val p = path("MP3", 44100, 0, OutChain(OutRoute.USB, 44100, 176400, 32, OutConv.PCM))
        assertTrue(p.links.all { it.fmt?.tone == Tone.LOSSY })
        assertEquals("44.1kHz", p.links[0].fmt?.pill)
    }

    @Test fun bitPerfectUsbHasNoDsp() {
        val p = path("FLAC", 96000, 24, OutChain(OutRoute.USB, 96000, 96000, 24))
        assertTrue(p.dsp.isEmpty())
        assertEquals(3, p.bypassed.size)
        assertFalse(p.links.any { it.converted })
    }

    @Test fun fiioNativeDsd() {
        val p = path("DSD", 5644800, 1, OutChain(OutRoute.FIIO_DSD, 5644800, 5644800, 1, dsd = 128))
        assertEquals(listOf(Stage.SOURCE, Stage.READ, Stage.OUTPUT, Stage.DEVICE), p.stages())
        assertTrue(p.links.all { it.fmt?.pill == "DSD128" && !it.converted && it.fmt?.tone == Tone.DSD })
    }

    @Test fun dsdPlayedAsPcmShowsTheConversion() {
        val p = path("DSD", 2822400, 1, OutChain(OutRoute.MIXER, 176400, 176400, OutChain.FLOAT, mixerRate = 48000))
        assertEquals(listOf(Stage.SOURCE, Stage.DSD_TO_PCM, Stage.MIXER, Stage.DEVICE), p.stages())
        assertEquals(listOf(Stage.DSD_TO_PCM), p.dsp)
        assertTrue(p.links[1].converted)
        // 高い周波数のまま出る通り道のある機種もあるので、ミキサーの先は決めつけない
        assertNull(p.links.last().fmt)
    }

    @Test fun phoneMixerResamples() {
        val p = path("FLAC", 44100, 16, OutChain(OutRoute.MIXER, 44100, 44100, OutChain.FLOAT, mixerRate = 48000), eq = true, vol = true, rg = true)
        assertEquals(listOf(Stage.SOURCE, Stage.DECODE, Stage.EQ, Stage.REPLAY_GAIN, Stage.VOLUME, Stage.MIXER, Stage.DEVICE), p.stages())
        assertEquals(listOf(Stage.DAR), p.bypassed)
        assertTrue(p.resampled)
        assertEquals("48kHz", p.links.last().fmt?.pill)
        assertTrue(p.links.last().converted)
    }

    @Test fun mixerSlowerThanTheTrackIsNotGuessed() {
        val p = path("FLAC", 96000, 24, OutChain(OutRoute.MIXER, 96000, 96000, OutChain.FLOAT, mixerRate = 48000))
        assertFalse(p.resampled)
        assertNull(p.links.last().fmt)
    }

    /** 再生の速さは、DAR で周波数を変えたあと、出力の所で掛かる */
    @Test fun speedComesAfterTheConversion() {
        val p = SignalPath.build(SignalPath.Input("FLAC", 44100, 16, OutChain(OutRoute.MIXER, 44100, 176400, OutChain.FLOAT, OutConv.PCM), false, false, true, true, true))
        assertEquals(listOf(Stage.SOURCE, Stage.DECODE, Stage.EQ, Stage.VOLUME, Stage.DAR, Stage.SPEED, Stage.MIXER, Stage.DEVICE), p.stages())
    }

    @Test fun volumeIsShownWhereItIsApplied() {
        fun order(r: OutRoute, conv: OutConv) = path("FLAC", 44100, 16, OutChain(r, 44100, 176400, 24, conv, dsd = if (conv == OutConv.DSD) 256 else 0), vol = true).stages()
        fun volumeFirst(l: List<Stage>) = l.indexOf(Stage.VOLUME) < l.indexOf(Stage.DAR)
        assertTrue(volumeFirst(order(OutRoute.USB_DSD, OutConv.DSD)))
        assertTrue(volumeFirst(order(OutRoute.FIIO_DSD, OutConv.DSD)))
        assertTrue(volumeFirst(order(OutRoute.MIXER, OutConv.PCM)))
        assertFalse(volumeFirst(order(OutRoute.USB, OutConv.PCM)))
    }

    @Test fun pcmToDsd() {
        val p = path("FLAC", 44100, 16, OutChain(OutRoute.USB_DSD, 44100, 11289600, 1, OutConv.DSD, dsd = 256))
        assertEquals("DSD256", p.links.last().fmt?.pill)
        assertEquals("DSD256 / 11.2896MHz", p.links.last().fmt?.full)
    }

    @Test fun unknownsAndCastDoNotCrash() {
        for (codec in listOf("", "FLAC", "DSD", "AAC")) for (rate in listOf(0, 1, 44100, 2822400)) for (c in listOf(null) + OutRoute.entries.map { OutChain(it, 44100, 48000, 0) }) {
            for (cast in listOf(false, true)) {
                val p = path(codec, rate, 0, c, cast = cast)
                assertEquals(p.nodes.size - 1, p.links.size)
                p.links.forEach { it.fmt?.pill; it.fmt?.full; it.fmt?.tone }
            }
        }
        assertEquals("×4", SignalPath.ratio(44100, 176400))
        assertEquals("×4.35", SignalPath.ratio(44100, 192000))
    }
}

package com.uyatame.ucrt.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * アップサンプリングの流れ作業: スレッドの数がコアの数を超えないこと、段をまとめても音が変わらないことを確かめる。
 */
class UpsamplePipelineTest {

    @Test
    fun threadsNeverExceedCores() {
        for (cores in 4..16) {
            val max = UpsamplePipeline.threadsFor(cores)
            assertTrue("cores=$cores", max < cores)
            for (factor in intArrayOf(2, 4, 8, 16, 32)) {
                val stages = Upsampler.plan(factor, 1).size
                val g = UpsamplePipeline.groupCount(stages, max)
                assertTrue("cores=$cores x$factor", 2 * g + 1 <= max)
                assertTrue(g in 1..stages)
            }
        }
        // 8 コアで ×16(4 段): 以前は 9 本。今は左右 3 本ずつ + 出力 1 本 = 7 本
        assertEquals(3, UpsamplePipeline.groupCount(4, UpsamplePipeline.threadsFor(8)))
        // 段が少なければ、まとめない
        assertEquals(3, UpsamplePipeline.groupCount(3, 99))
    }

    @Test
    fun splitKeepsOrderAndBalancesLoad() {
        val costs = UpsamplePipeline.stageCosts(Upsampler.plan(16, 1))
        assertEquals(4, costs.size)
        for (g in 1..4) {
            val parts = UpsamplePipeline.split(costs, g)
            assertEquals(g, parts.size)
            // すべての段が、順番どおりに 1 回ずつ入っている
            assertEquals((0 until 4).toList(), parts.flatMap { it.toList() })
        }
        // 3 つに分けるなら、いちばん重い組がいちばん軽くなる分け方
        val three = UpsamplePipeline.split(costs, 3)
        val worst = three.maxOf { r -> r.sumOf { costs[it] } }
        var best = Long.MAX_VALUE
        for (a in 1..2) for (b in a + 1..3) {
            val w = maxOf(costs.sliceArray(0 until a).sum(), costs.sliceArray(a until b).sum(), costs.sliceArray(b until 4).sum())
            best = minOf(best, w)
        }
        assertEquals(best, worst)
        assertEquals(listOf(0..3), UpsamplePipeline.split(costs, 1))
        assertEquals(listOf(0..0, 1..1, 2..2, 3..3), UpsamplePipeline.split(costs, 4))
    }

    /** 流れ作業の出力が、1 スレッドの Upsampler とまったく同じになる(段をまとめたときも) */
    @Test
    fun groupedPipelineMatchesSingleThread() {
        for (factor in intArrayOf(2, 8, 16)) {
            for (maxThreads in intArrayOf(3, 5, 7, 99)) {
                val frames = 256
                val blocks = 12
                val rnd = java.util.Random(factor * 31L + maxThreads)
                val input = Array(blocks) { FloatArray(frames * 2) { rnd.nextFloat() * 2 - 1 } }

                val ref = Upsampler(factor, 2)
                val expected = ArrayList<Float>()
                val tmp = FloatArray(frames * factor * 2)
                for (b in input) {
                    ref.process(b, frames, tmp)
                    for (v in tmp) expected.add(v)
                }

                val got = ArrayList<Float>()
                val done = CountDownLatch(1)
                val pipe = UpsamplePipeline(factor, maxThreads) { buf, n, _ ->
                    synchronized(got) {
                        for (i in 0 until n * 2) got.add(buf[i])
                        if (got.size >= expected.size) done.countDown()
                    }
                }
                try {
                    assertTrue(2 * pipe.stageGroups + 1 <= maxOf(3, maxThreads))
                    assertEquals(2 * pipe.stageGroups + 1, pipe.threadCount)
                    for (b in input) assertTrue(pipe.submit(b, frames, 1f) { false })
                    assertTrue("x$factor max=$maxThreads timeout", done.await(20, TimeUnit.SECONDS))
                } finally {
                    pipe.close()
                }
                synchronized(got) {
                    assertEquals(expected.size, got.size)
                    for (i in expected.indices) {
                        assertEquals("x$factor max=$maxThreads [$i]", expected[i], got[i], 1e-6f)
                    }
                }
            }
        }
    }
}

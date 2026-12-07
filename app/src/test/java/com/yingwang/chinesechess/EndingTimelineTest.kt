package com.yingwang.chinesechess

import com.yingwang.chinesechess.ui.EndingTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The end of a game moves as the approved motion sample does (EndingTimeline): the stroke 0.15
 * to 0.85 s, the name 0.7 to 1.15 s, both gone 2.0 to 2.5 s; then the sky over 0.9 s, the title,
 * the reason and the dock after it, everything at rest by the end.
 */
class EndingTimelineTest {

    private val eps = 1e-4f

    private fun steps(from: Float, to: Float) = (0..200).map { from + (to - from) * it / 200f }

    @Test
    fun smoothRunsFromZeroToOneAndNeverBack() {
        assertEquals(0f, EndingTimeline.smooth(-1f), 0f)
        assertEquals(0f, EndingTimeline.smooth(0f), 0f)
        assertEquals(0.5f, EndingTimeline.smooth(0.5f), eps)
        assertEquals(1f, EndingTimeline.smooth(1f), 0f)
        assertEquals(1f, EndingTimeline.smooth(3f), 0f)
        steps(-0.5f, 1.5f).zipWithNext().forEach { (a, b) -> assertTrue(EndingTimeline.smooth(a) <= EndingTimeline.smooth(b)) }
    }

    @Test
    fun theStrokeSweepsInThenDissolves() {
        assertEquals(0f, EndingTimeline.strokeReveal(0.15f), eps)
        assertEquals(0.5f, EndingTimeline.strokeReveal(0.5f), eps)
        assertEquals(1f, EndingTimeline.strokeReveal(0.85f), eps)
        assertEquals(1f, EndingTimeline.strokeAlpha(2.0f), eps)
        assertEquals(0.5f, EndingTimeline.strokeAlpha(2.25f), eps)
        assertEquals(0f, EndingTimeline.strokeAlpha(2.5f), eps)
    }

    @Test
    fun theNameRisesInAfterTheStrokeHoldsAndGoesWithIt() {
        assertEquals(0f, EndingTimeline.nameAlpha(0.7f), eps)
        assertEquals(1f, EndingTimeline.nameLift(0.7f), eps)
        assertEquals(1f, EndingTimeline.nameAlpha(1.15f), eps)
        assertEquals(0f, EndingTimeline.nameLift(1.15f), eps)
        for (t in steps(1.15f, 2.0f)) assertEquals("held at $t", 1f, EndingTimeline.nameAlpha(t), eps)
        assertEquals(0f, EndingTimeline.nameAlpha(EndingTimeline.NAME_END), eps)
        // The stroke is well in before the name shows.
        assertTrue(EndingTimeline.strokeReveal(0.7f) > 0.7f)
    }

    @Test
    fun theResultComesInSkyFirstThenTheWordsThenTheDock() {
        assertEquals(0f, EndingTimeline.skyOpen(0f), eps)
        assertEquals(1f, EndingTimeline.skyOpen(0.9f), eps)
        assertEquals(0f, EndingTimeline.titleIn(0.65f), eps)
        assertEquals(1f, EndingTimeline.titleIn(1.15f), eps)
        assertEquals(0f, EndingTimeline.reasonIn(0.77f), eps)
        assertEquals(1f, EndingTimeline.reasonIn(1.27f), eps)
        assertEquals(0f, EndingTimeline.dockIn(0.95f), eps)
        assertEquals(1f, EndingTimeline.dockIn(1.45f), eps)
        for (r in steps(0f, EndingTimeline.RESULT_LENGTH)) {
            assertTrue(EndingTimeline.titleIn(r) <= EndingTimeline.skyOpen(r))
            assertTrue(EndingTimeline.reasonIn(r) <= EndingTimeline.titleIn(r))
            assertTrue(EndingTimeline.dockIn(r) <= EndingTimeline.titleIn(r))
        }
    }

    @Test
    fun withANameTheResultStartsAsItDissolvesAndEverythingEndsAtRest() {
        assertEquals(3.8f, EndingTimeline.total(withName = true), eps)
        assertEquals(1.45f, EndingTimeline.total(withName = false), eps)
        assertEquals(0f, EndingTimeline.resultTime(EndingTimeline.RESULT_START, withName = true), eps)
        assertTrue(EndingTimeline.resultTime(1f, withName = true) < 0f)
        assertEquals(1f, EndingTimeline.resultTime(1f, withName = false), eps)
        // The name is mostly gone, not yet entirely, when the sky starts to open.
        val start = EndingTimeline.RESULT_START
        assertTrue(EndingTimeline.nameAlpha(start) in 0.01f..0.3f)
        for (withName in listOf(true, false)) {
            val end = EndingTimeline.total(withName)
            val r = EndingTimeline.resultTime(end, withName)
            for (part in listOf(EndingTimeline.skyOpen(r), EndingTimeline.titleIn(r), EndingTimeline.reasonIn(r), EndingTimeline.dockIn(r))) {
                assertEquals(1f, part, eps)
            }
        }
        // With a name, it is gone by the end; without one it is never shown.
        val end = EndingTimeline.total(withName = true)
        assertEquals(0f, EndingTimeline.nameAlpha(end), eps)
        assertEquals(0f, EndingTimeline.strokeAlpha(end), eps)
    }
}

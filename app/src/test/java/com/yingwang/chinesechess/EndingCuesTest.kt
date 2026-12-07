package com.yingwang.chinesechess

import com.yingwang.chinesechess.ui.EndingCue
import com.yingwang.chinesechess.ui.EndingCue.BRUSH
import com.yingwang.chinesechess.ui.EndingCue.RESULT
import com.yingwang.chinesechess.ui.EndingCues
import com.yingwang.chinesechess.ui.EndingTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The end of a game's sounds (EndingCues), read off the presentation's own time: the brush as
 * the stroke starts to sweep in, never late; the result as the sky begins to open, or at once at
 * rest; each once at most, whatever taps, late frames, settling or rebuilding happen.
 */
class EndingCuesTest {

    private val frame = 1f / 60

    private val withName = EndingTimeline.total(true)
    private val noName = EndingTimeline.total(false)

    /** Frames from [from] to [to], as the animator shows them, [to] included. */
    private fun frames(from: Float, to: Float): List<Float> =
        generateSequence(from) { it + frame }.takeWhile { it < to }.toList() + to

    /** The sounds played over [times], with the time each was played at. */
    private fun play(cues: EndingCues, times: List<Float>): List<Pair<EndingCue, Float>> =
        times.flatMap { t -> cues.due(t).map { it to t } }

    private fun cuesOf(played: List<Pair<EndingCue, Float>>) = played.map { it.first }

    @Test
    fun theSoundsAreWhereThePicturesMove() {
        // The stroke starts to sweep in at STROKE_START and is in after STROKE_SWEEP.
        assertEquals(0f, EndingTimeline.strokeReveal(EndingTimeline.STROKE_START), 0f)
        assertTrue(EndingTimeline.strokeReveal(EndingTimeline.STROKE_START + 0.02f) > 0f)
        assertEquals(1f, EndingTimeline.strokeReveal(EndingTimeline.STROKE_START + EndingTimeline.STROKE_SWEEP), 1e-4f)
        // The sky starts to open as the result starts.
        assertEquals(0f, EndingTimeline.skyOpen(EndingTimeline.resultTime(EndingTimeline.RESULT_START, true)), 0f)
        assertTrue(EndingTimeline.skyOpen(EndingTimeline.resultTime(EndingTimeline.RESULT_START + 0.02f, true)) > 0f)
    }

    @Test
    fun withANameTheBrushComesWithTheStrokeAndTheResultWithTheSky() {
        val played = play(EndingCues(withName = true, sounding = true), frames(0f, withName))
        assertEquals(listOf(BRUSH, RESULT), cuesOf(played))
        val (_, brushAt) = played[0]
        val (_, resultAt) = played[1]
        assertTrue("brush at $brushAt", brushAt >= EndingTimeline.STROKE_START && brushAt < EndingTimeline.STROKE_START + frame * 1.01f)
        assertTrue("result at $resultAt", resultAt >= EndingTimeline.RESULT_START && resultAt < EndingTimeline.RESULT_START + frame * 1.01f)
    }

    @Test
    fun withoutANameOnlyTheResultAtTheFirstFrame() {
        val played = play(EndingCues(withName = false, sounding = true), frames(0f, noName))
        assertEquals(listOf(RESULT to 0f), played)
    }

    @Test
    fun openedAtRestOnlyTheResultOnce() {
        // Animations off: the overlay shows the finished result, without the name.
        val cues = EndingCues(withName = false, sounding = true)
        assertEquals(listOf(RESULT), cues.due(noName))
        assertEquals(emptyList<EndingCue>(), cues.due(noName))
        assertFalse(cues.resultPending)
    }

    @Test
    fun aTapBeforeTheStrokeMovesOnWithoutTheBrush() {
        val cues = EndingCues(withName = true, sounding = true)
        val played = play(cues, frames(0f, 0.1f) + frames(EndingTimeline.RESULT_START, withName))
        assertEquals(listOf(RESULT to EndingTimeline.RESULT_START), played)
    }

    @Test
    fun aTapDuringTheNameJumpsToTheResultWhichPlaysOnce() {
        for (tapAt in listOf(0.5f, 0.9f, 1.5f, 2.3f)) {
            val cues = EndingCues(withName = true, sounding = true)
            val played = cuesOf(play(cues, frames(0f, tapAt) + frames(EndingTimeline.RESULT_START, withName)))
            val brush = if (tapAt >= EndingTimeline.STROKE_START) listOf(BRUSH) else emptyList()
            assertEquals("tap at $tapAt", brush + RESULT, played)
        }
    }

    @Test
    fun theJumpTheOverlayMakesStillPlaysTheResultOnce() {
        // The tap sets the animator's fraction to RESULT_START / total; the value it gives back
        // may fall a hair short of RESULT_START, leaving the result to the next frame.
        val jumped = EndingTimeline.RESULT_START / withName * withName
        val cues = EndingCues(withName = true, sounding = true)
        val played = cuesOf(play(cues, frames(0f, 0.3f) + frames(jumped, withName)))
        assertEquals(listOf(BRUSH, RESULT), played)
    }

    @Test
    fun aTapWhileTheResultComesInFinishesItWithoutAnotherSound() {
        val cues = EndingCues(withName = true, sounding = true)
        val played = cuesOf(play(cues, frames(0f, 2.8f) + listOf(withName, withName)))
        assertEquals(listOf(BRUSH, RESULT), played)
    }

    @Test
    fun aBrushReachedLateIsDroppedNotPlayedOverTheResult() {
        val cues = EndingCues(withName = true, sounding = true)
        val played = cuesOf(play(cues, listOf(0f, EndingTimeline.STROKE_START + EndingTimeline.STROKE_SWEEP) + frames(1f, withName)))
        assertEquals(listOf(RESULT), played)
    }

    @Test
    fun rebuiltAtRestItIsSilent() {
        for (name in listOf(true, false)) {
            val cues = EndingCues(withName = name, sounding = false)
            assertFalse(cues.resultPending)
            assertEquals(emptyList<Pair<EndingCue, Float>>(), play(cues, frames(0f, EndingTimeline.total(name)) + EndingTimeline.total(name)))
        }
    }

    @Test
    fun settledOrTakenAwayNothingMoreSounds() {
        // The app going to the background ends the animator at its last frame; a dismissal
        // cancels it. Neither plays what was not yet reached.
        val cues = EndingCues(withName = true, sounding = true)
        assertEquals(listOf(BRUSH), cuesOf(play(cues, frames(0f, 1f))))
        assertTrue(cues.resultPending)
        cues.silence()
        assertFalse(cues.resultPending)
        assertEquals(emptyList<EndingCue>(), cuesOf(play(cues, frames(1f, withName) + withName)))
    }

    @Test
    fun theResultIsPendingUntilItPlays() {
        val cues = EndingCues(withName = true, sounding = true)
        play(cues, frames(0f, 2.3f))
        assertTrue(cues.resultPending)
        play(cues, frames(2.3f, 2.4f))
        assertFalse(cues.resultPending)
    }
}

package com.yingwang.chinesechess

import com.yingwang.chinesechess.model.Position
import com.yingwang.chinesechess.ui.BoardTap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A move on the board is made when the finger lifts where it went down, not on the press:
 * a slip, a second finger or a back swipe from the screen edge must not play one.
 */
class BoardTapTest {

    private val target = Position(5, 4)
    private val next = Position(5, 5)

    @Test
    fun aMoveIsMadeWhenTheFingerLiftsWhereItWentDown() {
        val tap = BoardTap()
        tap.down(target, isMove = true)
        // A tremble that stays on the same intersection is still the same tap.
        tap.moveTo(target)
        assertEquals(target, tap.lift(target))
    }

    @Test
    fun liftingOnAnotherPointMakesNoMove() {
        val tap = BoardTap()
        tap.down(target, isMove = true)
        assertNull(tap.lift(next))
        tap.down(target, isMove = true)
        assertNull(tap.lift(null))
    }

    @Test
    fun aFingerThatSlidesOffDropsTheMoveEvenIfItComesBack() {
        val tap = BoardTap()
        tap.down(target, isMove = true)
        tap.moveTo(next)
        tap.moveTo(target)
        assertNull(tap.lift(target))
        tap.down(target, isMove = true)
        tap.moveTo(null)
        assertNull(tap.lift(target))
    }

    @Test
    fun aCancelledGestureMakesNoMove() {
        // The system takes the gesture (a back swipe) or a second finger comes down.
        val tap = BoardTap()
        tap.down(target, isMove = true)
        tap.cancel()
        assertNull(tap.pressed)
        assertNull(tap.lift(target))
    }

    @Test
    fun aPressThatPicksUpOrPutsDownIsNeverAMove() {
        val tap = BoardTap()
        tap.down(target, isMove = false)
        assertEquals(target, tap.pressed)
        assertNull(tap.lift(target))
    }

    @Test
    fun aLiftEndsTheTap() {
        val tap = BoardTap()
        tap.down(target, isMove = true)
        assertEquals(target, tap.lift(target))
        assertNull(tap.pressed)
        assertNull(tap.lift(target))
    }
}

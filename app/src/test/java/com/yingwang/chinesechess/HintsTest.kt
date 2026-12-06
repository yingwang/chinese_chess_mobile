package com.yingwang.chinesechess

import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.Position
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hints of a game (Hints): which moves were played as a hint said, after a hint asked for
 * twice, a take-back, and a game saved and resumed.
 */
class HintsTest {

    /** Red's a-file chariot steps out, black's likewise, and both step back. */
    private val moves: List<Move> = run {
        val board = Board.createInitialBoard()
        listOf(
            Position(9, 0) to Position(8, 0), Position(0, 0) to Position(1, 0),
            Position(8, 0) to Position(9, 0), Position(1, 0) to Position(0, 0)
        ).map { (from, to) -> Move(from, to, board.getPiece(from)!!, null).also { board.makeMoveInPlace(it) } }
    }

    /** Red's other chariot, out instead. */
    private val elsewhere = Move(Position(9, 8), Position(8, 8), Board.createInitialBoard().getPiece(Position(9, 8))!!, null)

    @Test
    fun theMovesPlayedAsAHintSaidAreTheHints() {
        // Hints in positions 0, 1 and 3, and one past the game; the second was not taken.
        val hints = Hints().apply {
            record(0, moves[0])
            record(1, elsewhere)
            record(3, moves[3])
            record(6, moves[0])
        }
        assertEquals(setOf(0, 3), hints.followed(moves))
        assertEquals(emptySet<Int>(), Hints().followed(moves))
        hints.clear()
        assertEquals(emptySet<Int>(), hints.followed(moves))
    }

    @Test
    fun aHintAskedForTwiceCountsBothWays() {
        // A search against the clock gave another move the second time: playing either is
        // playing a hint.
        val first = Hints().apply { record(0, moves[0]); record(0, elsewhere) }
        assertEquals(setOf(0), first.followed(moves))
        val second = Hints().apply { record(0, elsewhere); record(0, moves[0]) }
        assertEquals(setOf(0), second.followed(moves))
    }

    @Test
    fun aTakeBackForgetsTheHintsForThePositionsItUndid() {
        val hints = Hints().apply {
            record(0, moves[0])
            record(2, moves[2])
            record(3, moves[3])
        }
        // Two moves taken back: the hint for the position now on the board stays.
        hints.keepUpTo(2)
        assertEquals(setOf(0, 2), hints.followed(moves))
    }

    @Test
    fun theHintsAreSavedWithTheGame() {
        val hints = Hints().apply {
            record(0, moves[0])
            record(0, elsewhere)
            record(3, moves[3])
        }
        val saved = JSONObject()
        hints.writeTo(saved)
        val resumed = Hints().apply { record(1, moves[1]) }
        resumed.readFrom(JSONObject(saved.toString()))
        assertEquals(setOf(0, 3), resumed.followed(moves))
        // The other hint for the first position came back too.
        assertEquals(setOf(0), resumed.followed(listOf(elsewhere)))

        // A save from before hints were kept has none.
        resumed.readFrom(JSONObject().put("moves", JSONArray()))
        assertTrue(resumed.followed(moves).isEmpty())

        // An entry that cannot be read is passed over, and the rest are kept.
        val damaged = JSONObject().put(
            Hints.KEY,
            JSONArray()
                .put(JSONArray().put(0).put(9).put(0))
                .put("hint")
                .put(JSONArray().put(1).put(10).put(0).put(9).put(0))
                .put(JSONArray().put(-1).put(9).put(0).put(8).put(0))
                .put(JSONArray().put(3).put(1).put(0).put(0).put(0))
        )
        resumed.readFrom(damaged)
        assertEquals(setOf(3), resumed.followed(moves))
    }
}

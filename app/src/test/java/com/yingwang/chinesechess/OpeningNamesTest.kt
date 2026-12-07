package com.yingwang.chinesechess

import com.yingwang.chinesechess.ai.OpeningNames
import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.Fen
import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The opening's name (OpeningNames), from red's first move and black's first replies. Moves are
 * written as the engine writes them, file a to i and rank 0 (red's back rank) to 9: h2e2 is
 * 炮二平五, h9g7 is 马8进7.
 */
class OpeningNamesTest {

    /** [uci] played from the usual start, each checked legal. */
    private fun play(start: Board, vararg uci: String): List<Move> {
        val board = start.copy()
        return uci.map { u ->
            val from = Position(9 - (u[1] - '0'), u[0] - 'a')
            val to = Position(9 - (u[3] - '0'), u[2] - 'a')
            val move = board.getAllLegalMoves().single { it.from == from && it.to == to }
            board.makeMoveInPlace(move)
            move
        }
    }

    private fun name(vararg uci: String): String? {
        val start = Board.createInitialBoard()
        return OpeningNames.name(start, play(start, *uci))
    }

    @Test
    fun redsFirstMoveNamesTheFamily() {
        assertEquals("中炮", name("h2e2"))
        assertEquals("中炮", name("b2e2"))
        assertEquals("仙人指路", name("g3g4"))
        assertEquals("仙人指路", name("c3c4"))
        assertEquals("飞相局", name("g0e2"))
        assertEquals("飞相局", name("c0e2"))
        assertEquals("起马局", name("h0g2"))
        assertEquals("起马局", name("b0c2"))
        assertEquals("边马局", name("h0i2"))
        assertEquals("边马局", name("b0a2"))
        assertEquals("过宫炮", name("h2d2"))
        assertEquals("过宫炮", name("b2f2"))
        assertEquals("士角炮", name("h2f2"))
        assertEquals("士角炮", name("b2d2"))
    }

    @Test
    fun centralCannonAgainstScreenHorses() {
        assertEquals("中炮对屏风马", name("h2e2", "h9g7", "h0g2", "b9c7"))
        // Reached from 卒7进1 too, both horses up within black's first three moves.
        assertEquals("中炮对屏风马", name("h2e2", "g6g5", "h0g2", "h9g7", "i0h0", "b9c7"))
        // One horse up is not enough yet.
        assertEquals("中炮", name("h2e2", "h9g7"))
        assertEquals("中炮", name("h2e2", "h9g7", "h0g2"))
    }

    @Test
    fun sameAndOppositeDirectionCannons() {
        assertEquals("顺炮", name("h2e2", "h7e7"))
        assertEquals("顺炮", name("b2e2", "b7e7"))
        assertEquals("列炮", name("h2e2", "b7e7"))
        assertEquals("列炮", name("b2e2", "h7e7"))
    }

    @Test
    fun centralCannonAgainstReversePalaceHorses() {
        assertEquals("中炮对反宫马", name("h2e2", "b9c7", "h0g2", "h7f7", "i0h0", "h9g7"))
    }

    @Test
    fun centralCannonAgainstSingleHorse() {
        assertEquals("中炮对单提马", name("h2e2", "b9c7", "h0g2", "h9i7"))
    }

    @Test
    fun centralCannonAgainstAPawn() {
        assertEquals("中炮对进卒", name("h2e2", "g6g5"))
        assertEquals("中炮对进卒", name("b2e2", "c6c5"))
    }

    @Test
    fun pawnOpeningReplies() {
        assertEquals("仙人指路对卒底炮", name("c3c4", "b7c7"))
        assertEquals("仙人指路对卒底炮", name("g3g4", "h7g7"))
        assertEquals("对兵局", name("c3c4", "g6g5"))
        assertEquals("对兵局", name("g3g4", "c6c5"))
        assertEquals("仙人指路", name("c3c4", "b9c7"))
    }

    @Test
    fun elephantAgainstCentralCannon() {
        assertEquals("飞相对中炮", name("c0e2", "h7e7"))
        assertEquals("飞相对中炮", name("g0e2", "b7e7"))
        assertEquals("飞相局", name("c0e2", "h9g7"))
    }

    @Test
    fun noNameWithoutAKnownStart() {
        // A first move none of the openings begins with.
        assertNull(name("i0i1"))
        assertNull(name())
        // A study's set position, whatever is played from it.
        val study = Fen.parse("3k5/9/9/9/9/9/9/9/4C4/4K4 w")
        assertNull(OpeningNames.name(study, play(study, "e1e2")))
    }
}

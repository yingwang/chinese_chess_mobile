package com.yingwang.chinesechess

import com.yingwang.chinesechess.ai.ChessAI
import com.yingwang.chinesechess.model.Fen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The built-in search that plays when Pikafish cannot: its time limit holds in every part of
 * the search, it still has a move when the time is gone, and a search cut short leaves nothing
 * in its table that the whole search would not have put there.
 */
class ChessAITest {

    // A middle game with few pieces, so two plies are quick; no red move gives check.
    private val position = "r2aka3/9/1c2b2n1/p1p3p1p/9/2P3P2/P7P/1C2B2N1/9/R2AKA3 w"

    @Test
    fun aLegalMoveComesBackEvenWhenTheTimeIsGoneAtOnce() = runBlocking<Unit> {
        val board = Fen.parse(position)
        val legal = board.getAllLegalMoves()
        // Every look at the clock finds it ten seconds on. The given moves keep the opening book out.
        var now = 0L
        val ai = ChessAI(maxDepth = 3, timeLimit = 2000, quiescenceDepth = 2, clock = { now.also { now += 10_000 } })
        val move = ai.findBestMove(board, allowedMoves = legal)
        assertNotNull(move)
        assertTrue("$move is not legal", move!! in legal)
    }

    @Test
    fun aSearchCutShortStoresOnlyWhatItFinished() = runBlocking<Unit> {
        val board = Fen.parse(position)
        val legal = board.getAllLegalMoves()
        val children = legal.map { move ->
            board.makeMove(move).also { it.currentPlayer = board.currentPlayer.opposite() }
        }
        // Only the second iteration stores these (the first reaches them as leaves). A reply to a
        // check would be stored by both, and the whole search may overwrite it; leave those out.
        val quiet = children.filter { !it.isInCheck(it.currentPlayer) }
        assertTrue(quiet.size > 10)

        // The whole two-ply search, on a clock that never moves. One ply of captures after it, so
        // the stop can also fall in the quiescence search, which never looked at the clock.
        val whole = ChessAI(maxDepth = 2, timeLimit = 1000, quiescenceDepth = 1, clock = { 0L })
        whole.findBestMove(board, allowedMoves = legal)

        // The same search, stopped at another point of its second iteration each time: the clock
        // reads 0 for the first [reads] looks and is far past the limit after that. Up to the stop
        // the two run alike, so whatever the cut search stored must be what the whole one stored:
        // an interrupted node used to be stored as exact with its partial score, or with the 0 a
        // stopped child returns.
        var cutShort = 0
        for (reads in 3..63 step 4) {
            var looks = 0
            val ai = ChessAI(maxDepth = 2, timeLimit = 1000, quiescenceDepth = 1,
                clock = { if (++looks > reads) 10_000L else 0L })
            val move = ai.findBestMove(board, allowedMoves = legal)
            assertTrue("stopped after $reads looks: $move is not legal", move != null && move in legal)
            for (child in quiet) {
                val entry = ai.cachedEntry(child) ?: continue
                assertEquals("stopped after $reads looks: ${Fen.format(child)}", whole.cachedEntry(child), entry)
            }
            if (quiet.any { ai.cachedEntry(it) == null && whole.cachedEntry(it) != null }) cutShort++
        }
        // Some of those searches were indeed stopped part way; otherwise this tested nothing.
        assertTrue(cutShort > 0)
    }
}

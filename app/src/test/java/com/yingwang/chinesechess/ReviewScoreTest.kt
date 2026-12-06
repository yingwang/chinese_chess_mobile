package com.yingwang.chinesechess

import com.yingwang.chinesechess.ai.PikafishEngine
import com.yingwang.chinesechess.ai.Review
import com.yingwang.chinesechess.ai.ReviewScore
import com.yingwang.chinesechess.ai.ReviewScore.Axis
import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.Fen
import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The review card's numbers (ReviewScore), from made-up readings of short games. */
class ReviewScoreTest {

    private val initial get() = Board.createInitialBoard()

    /** A reading from red's side, in centipawns. */
    private fun red(cp: Int) = PikafishEngine.Score(cp = cp, mate = null)

    /** A reading from red's side as moves to mate: positive when red mates. */
    private fun redMate(moves: Int) = PikafishEngine.Score(cp = null, mate = moves)

    private fun level(positions: Int) = List(positions) { red(0) }

    private fun play(start: Board, vararg steps: Pair<Position, Position>): List<Move> {
        val board = start.copy()
        return steps.map { (from, to) ->
            Move(from, to, board.getPiece(from) ?: error("No piece on $from"), board.getPiece(to)).also { board.makeMoveInPlace(it) }
        }
    }

    /**
     * [plies] moves in which red's a-file chariot steps from the back rank and back, and black's
     * likewise: legal from the usual start, and from the endings below, and nothing is taken.
     */
    private fun shuffle(start: Board, plies: Int): List<Move> {
        val board = start.copy()
        return List(plies) {
            val (home, out) = if (board.currentPlayer == PieceColor.RED) Position(9, 0) to Position(8, 0)
            else Position(0, 0) to Position(1, 0)
            val from = if (board.getPiece(home) != null) home else out
            val to = if (from == home) out else home
            Move(from, to, board.getPiece(from)!!, null).also { board.makeMoveInPlace(it) }
        }
    }

    private fun score(
        start: Board,
        moves: List<Move>,
        readings: List<PikafishEngine.Score?>,
        best: List<Move?> = moves,
        verdicts: Map<Int, Review.Verdict> = emptyMap(),
        player: PieceColor = PieceColor.RED
    ) = ReviewScore.score(start, moves, readings, best, verdicts, player)

    private fun drop(from: PikafishEngine.Score, to: PikafishEngine.Score) = Review.share(from) - Review.share(to)

    @Test
    fun theCurveHalvesForEveryMistakesWorthOfCostPerMove() {
        assertEquals(100.0, ReviewScore.curve(0.0), 1e-9)
        assertEquals(50.0, ReviewScore.curve(Review.MISTAKE), 1e-9)
        assertEquals(25.0, ReviewScore.curve(2 * Review.MISTAKE), 1e-9)
        assertEquals(87.1, ReviewScore.curve(0.02), 0.05)
        assertEquals(70.7, ReviewScore.curve(0.05), 0.05)
        assertTrue(ReviewScore.curve(1.0) in 0.0..0.1)
    }

    @Test
    fun aLevelGameOfTheEnginesMovesScoresFullMarksInTheOpeningAndNothingElse() {
        val moves = shuffle(initial, 20)
        val card = score(initial, moves, level(21))
        assertEquals(10, card.movesIn(Axis.OPENING))
        assertEquals(100.0, card[Axis.OPENING]!!, 1e-9)
        // Level all along and never in check: no defence or attack to speak of, no later phase.
        for (axis in listOf(Axis.MIDDLEGAME, Axis.ENDGAME, Axis.DEFENCE, Axis.ATTACK)) {
            assertNull("$axis", card[axis])
            assertEquals("$axis", 0, card.movesIn(axis))
        }
        assertEquals(100.0, card.total!!, 1e-9)
        assertEquals(10, card.good)
        assertEquals(0, card.mistakes)
        assertEquals(0, card.blunders)
    }

    @Test
    fun theOpeningIsTheFirstTenRoundsAndTheTotalTheMeanOfTheAxesThereAre() {
        val moves = shuffle(initial, 24)
        // Red's move in round 11 gives away two pawns; round 12 is played from there.
        val readings = List(25) { i -> red(if (i <= 20) 0 else -200) }
        val card = score(initial, moves, readings)
        assertEquals(10, card.movesIn(Axis.OPENING))
        assertEquals(2, card.movesIn(Axis.MIDDLEGAME))
        assertEquals(100.0, card[Axis.OPENING]!!, 1e-9)
        assertEquals(ReviewScore.curve(drop(red(0), red(-200)) / 2), card[Axis.MIDDLEGAME]!!, 1e-9)
        // Two pawns down is a worse position: that move is defence, and it held.
        assertEquals(1, card.movesIn(Axis.DEFENCE))
        assertEquals(100.0, card[Axis.DEFENCE]!!, 1e-9)
        assertNull(card[Axis.ENDGAME])
        assertNull(card[Axis.ATTACK])
        val shown = listOf(card[Axis.OPENING]!!, card[Axis.MIDDLEGAME]!!, card[Axis.DEFENCE]!!)
        assertEquals(shown.average(), card.total!!, 1e-9)
        // Every move but the one that gave the pawns away was the engine's, and asked something.
        assertEquals(11, card.good)
    }

    @Test
    fun theEndgameStartsWhenHalfTheAttackingForceIsGone() {
        assertEquals(16, ReviewScore.force(initial))
        val eight = Fen.parse("3k5/9/rnc6/9/9/9/9/RNC6/9/4K4 w")
        val nine = Fen.parse("3k5/9/rnc6/9/9/9/9/RNCC5/9/4K4 w")
        assertEquals(8, ReviewScore.force(eight))
        assertEquals(9, ReviewScore.force(nine))
        assertEquals(Axis.ENDGAME, ReviewScore.phase(eight, round = 3, usualStart = true))
        assertEquals(Axis.OPENING, ReviewScore.phase(nine, round = 3, usualStart = true))
        assertEquals(Axis.OPENING, ReviewScore.phase(nine, round = 10, usualStart = true))
        assertEquals(Axis.MIDDLEGAME, ReviewScore.phase(nine, round = 11, usualStart = true))
        assertEquals(Axis.MIDDLEGAME, ReviewScore.phase(nine, round = 1, usualStart = false))
    }

    @Test
    fun anEndingIsAllEndgameWithNoOpening() {
        // Chariot and horse against chariot and cannon: an attacking force of six.
        val start = Fen.parse("r2aka2c/9/9/9/4P4/9/9/9/9/R2AKA2N w")
        assertEquals(6, ReviewScore.force(start))
        val moves = shuffle(start, 6)
        val card = score(start, moves, level(7))
        assertEquals(3, card.movesIn(Axis.ENDGAME))
        assertEquals(100.0, card[Axis.ENDGAME]!!, 1e-9)
        assertNull(card[Axis.OPENING])
        assertNull(card[Axis.MIDDLEGAME])
    }

    @Test
    fun aGameFromASetPositionHasNoOpeningEvenWithAllThePieces() {
        // The usual pieces, but black to move: not the usual start.
        val start = Fen.parse("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR b")
        val moves = shuffle(start, 4)
        val card = score(start, moves, level(5), player = PieceColor.BLACK)
        assertEquals(0, card.movesIn(Axis.OPENING))
        assertEquals(2, card.movesIn(Axis.MIDDLEGAME))
    }

    @Test
    fun defenceIsPlayFromWorsePositionsAndAttackFromBetterOnes() {
        val moves = shuffle(initial, 4)
        // Red plays its first move three pawns down and holds; its second three pawns up, and
        // lets half a pawn go.
        val readings = listOf(red(-300), red(-300), red(300), red(250), red(250))
        val card = score(initial, moves, readings)
        assertEquals(1, card.movesIn(Axis.DEFENCE))
        assertEquals(100.0, card[Axis.DEFENCE]!!, 1e-9)
        assertEquals(1, card.movesIn(Axis.ATTACK))
        assertEquals(ReviewScore.curve(drop(red(300), red(250))), card[Axis.ATTACK]!!, 1e-9)
        assertEquals(2, card.movesIn(Axis.OPENING))
        assertEquals(ReviewScore.curve(drop(red(300), red(250)) / 2), card[Axis.OPENING]!!, 1e-9)
    }

    @Test
    fun aMoveOutOfCheckIsDefenceAndAForcedOneNoGoodMove() {
        // Red's general in check from the chariot on its file, with one square to go to.
        val start = Fen.parse("5k3/9/9/9/9/3r5/9/9/9/3K5 w")
        assertTrue(start.isInCheck(PieceColor.RED))
        assertEquals(1, start.getAllLegalMoves().size)
        val moves = play(start, Position(9, 3) to Position(9, 4))
        val card = score(start, moves, level(2))
        assertEquals(1, card.movesIn(Axis.DEFENCE))
        assertEquals(100.0, card[Axis.DEFENCE]!!, 1e-9)
        assertEquals(1, card.movesIn(Axis.ENDGAME))
        assertEquals(0, card.good)
    }

    @Test
    fun movesInADecidedGameAreNotScoredButThrowingAWinAwayIs() {
        val moves = shuffle(initial, 6)
        val lost = score(initial, moves, List(7) { red(-2000) })
        assertTrue(lost.moves.all { it == 0 })
        assertTrue(lost.scores.all { it == null })
        assertNull(lost.total)
        assertEquals(0, lost.good)
        val won = score(initial, moves, List(7) { red(2000) })
        assertNull(won.total)
        assertEquals(0, won.good)

        // Twenty pawns up, then level after red's second move: that one is scored, the one
        // before it (still decided) is not, and the one after it (level) is.
        val thrown = score(initial, moves, listOf(red(2000), red(2000), red(2000), red(0), red(0), red(0), red(0)))
        val cost = drop(red(2000), red(0))
        assertTrue("cost $cost", cost > 0.49)
        assertEquals(2, thrown.movesIn(Axis.OPENING))
        assertEquals(ReviewScore.curve(cost / 2), thrown[Axis.OPENING]!!, 1e-9)
        assertEquals(1, thrown.movesIn(Axis.ATTACK))
        assertEquals(ReviewScore.curve(cost), thrown[Axis.ATTACK]!!, 1e-9)
    }

    @Test
    fun mateScoresStayOnTheScale() {
        val moves = shuffle(initial, 4)
        // Red had a mate in three and walked into a mate in two: the whole game, and no more.
        // After that it is mated in one whatever it plays, which is not scored.
        val walkedIn = score(initial, moves, listOf(redMate(3), redMate(-2), redMate(-1), redMate(-1), redMate(-1)))
        assertEquals(1, walkedIn.movesIn(Axis.OPENING))
        assertEquals(1, walkedIn.movesIn(Axis.ATTACK))
        val opening = walkedIn[Axis.OPENING]!!
        assertTrue("opening $opening", !opening.isNaN() && opening >= 0.0 && opening < 0.2)
        assertEquals(opening, walkedIn.total!!, 1e-9)

        // A mate delivered (the side mated reads as mated in one, as the review has it) and a
        // mate in three played as a mate in five both cost nothing, and are not scored.
        val mated = score(initial, moves.take(1), listOf(redMate(1), redMate(1)))
        assertNull(mated.total)
        val slower = score(initial, moves.take(1), listOf(redMate(3), redMate(5)))
        assertNull(slower.total)

        // Black mated in three throws it to a draw: the same whole-game cost, from black's side.
        val black = score(initial, moves.take(3), listOf(red(0), redMate(-3), red(0), red(0)), player = PieceColor.BLACK)
        assertEquals(1, black.movesIn(Axis.ATTACK))
        assertEquals(ReviewScore.curve(drop(redMate(3), red(0))), black[Axis.ATTACK]!!, 1e-9)
    }

    @Test
    fun mistakesAndBlundersAreTheConfirmedOnesOfThePlayersOwnMoves() {
        val moves = shuffle(initial, 6)
        val verdicts = mapOf(
            0 to Review.Verdict.MISTAKE, 1 to Review.Verdict.BLUNDER, 2 to Review.Verdict.BLUNDER,
            4 to Review.Verdict.MISTAKE, 9 to Review.Verdict.BLUNDER
        )
        val redCard = score(initial, moves, level(7), verdicts = verdicts)
        assertEquals(2, redCard.mistakes)
        assertEquals(1, redCard.blunders)
        val blackCard = score(initial, moves, level(7), verdicts = verdicts, player = PieceColor.BLACK)
        assertEquals(0, blackCard.mistakes)
        assertEquals(1, blackCard.blunders)
    }

    @Test
    fun aGoodMoveIsTheEnginesOwnAndCostsNothing() {
        val moves = shuffle(initial, 4)
        val elsewhere = Move(Position(9, 8), Position(8, 8), initial.getPiece(Position(9, 8))!!, null)
        // The engine wanted the other chariot out first: only red's second move is its own.
        assertEquals(1, score(initial, moves, level(5), best = listOf(elsewhere, null, moves[2], null)).good)
        // The engine's move both times, but the searches put the first at 5% of the game.
        val disputed = score(initial, moves, listOf(red(0), red(-55), red(0), red(0), red(0)))
        assertTrue(drop(red(0), red(-55)) > ReviewScore.GOOD_COST)
        assertEquals(1, disputed.good)
    }

    @Test
    fun takingBackOnTheSquareJustTakenOnIsNoGoodMove() {
        // Red's cannon takes the horse; black's chariot takes the cannon back.
        val moves = play(initial, Position(7, 1) to Position(0, 1), Position(0, 0) to Position(0, 1))
        assertTrue(moves.all { it.capturedPiece != null })
        val readings = listOf(red(0), red(0), red(0))
        assertEquals(1, score(initial, moves, readings).good)
        assertEquals(0, score(initial, moves, readings, player = PieceColor.BLACK).good)
    }

    @Test
    fun playingBlackScoresBlacksMovesFromBlacksSide() {
        val moves = shuffle(initial, 4)
        // Red throws four pawns away with its first move; black lets three of them go back
        // with its second.
        val readings = listOf(red(0), red(-400), red(-400), red(-400), red(-100))
        val black = score(initial, moves, readings, player = PieceColor.BLACK)
        val blackCost = drop(red(400), red(100))
        assertEquals(2, black.movesIn(Axis.OPENING))
        assertEquals(ReviewScore.curve(blackCost / 2), black[Axis.OPENING]!!, 1e-9)
        // Four pawns up both times: attack.
        assertEquals(2, black.movesIn(Axis.ATTACK))
        assertEquals(ReviewScore.curve(blackCost / 2), black[Axis.ATTACK]!!, 1e-9)
        assertNull(black[Axis.DEFENCE])

        // The same game for red: its own moves, its own side.
        val redCard = score(initial, moves, readings)
        assertEquals(ReviewScore.curve(drop(red(0), red(-400)) / 2), redCard[Axis.OPENING]!!, 1e-9)
        assertEquals(1, redCard.movesIn(Axis.DEFENCE))
        assertNull(redCard[Axis.ATTACK])
    }

    @Test
    fun aMoveWithoutAReadingIsLeftOut() {
        val moves = shuffle(initial, 4)
        val card = score(initial, moves, listOf(red(0), null, red(0), red(0), red(0)))
        assertEquals(1, card.movesIn(Axis.OPENING))
        assertEquals(1, card.good)
        // Readings that stop short of the moves leave the rest out too.
        assertEquals(1, score(initial, moves, listOf(red(0), red(0))).movesIn(Axis.OPENING))
    }

    @Test
    fun aMoveThatSeemsToGainCostsNothing() {
        val moves = shuffle(initial, 2)
        val card = score(initial, moves, listOf(red(0), red(300), red(300)))
        assertEquals(100.0, card[Axis.OPENING]!!, 1e-9)
    }

    @Test
    fun aGameWithoutMovesHasNoScores() {
        val card = score(initial, emptyList(), listOf(red(0)), best = listOf(null))
        assertTrue(card.scores.all { it == null })
        assertNull(card.total)
        assertEquals(0, card.good)
        assertEquals(0, card.mistakes)
        assertEquals(0, card.blunders)
    }

    @Test
    fun aShortGame() {
        // 炮二平五 马8进7 马二进三 车9平8, then 车一平二 into a two-pawn drop.
        val moves = play(
            initial,
            Position(7, 7) to Position(7, 4), Position(0, 7) to Position(2, 6),
            Position(9, 7) to Position(7, 6), Position(0, 8) to Position(0, 7),
            Position(9, 8) to Position(9, 7)
        )
        val readings = listOf(red(20), red(30), red(25), red(40), red(35), red(-165))
        val other = Move(Position(9, 1), Position(7, 2), initial.getPiece(Position(9, 1))!!, null)
        val best = listOf(moves[0], moves[1], other, moves[3], moves[4], null)
        val verdicts = mapOf(4 to Review.Verdict.MISTAKE)
        val card = score(initial, moves, readings, best, verdicts)
        // Two moves gain on the shallow reading and cost nothing; the third gives two pawns away.
        assertEquals(3, card.movesIn(Axis.OPENING))
        assertEquals(ReviewScore.curve(drop(red(35), red(-165)) / 3), card[Axis.OPENING]!!, 1e-9)
        assertEquals(card[Axis.OPENING]!!, card.total!!, 1e-9)
        // 炮二平五 was the engine's move; 马二进三 was not; the rook move cost too much.
        assertEquals(1, card.good)
        assertEquals(1, card.mistakes)
        assertEquals(0, card.blunders)
    }
}

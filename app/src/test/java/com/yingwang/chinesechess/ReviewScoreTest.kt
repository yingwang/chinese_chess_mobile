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
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.exp

/**
 * The review card's numbers (ReviewScore), from made-up readings of short games, and from the
 * engine's readings of simulated ones (review_calibration.json), which the rule was set on.
 */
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
        player: PieceColor = PieceColor.RED,
        studyMoves: Int? = null,
        lost: Boolean = false,
        playerMillis: Long? = null
    ) = ReviewScore.score(start, moves, readings, best, verdicts, player, studyMoves, lost, playerMillis)

    /** The share of the game that going from one reading to the other costs red, as a good move is judged. */
    private fun drop(from: PikafishEngine.Score, to: PikafishEngine.Score) = Review.share(from) - Review.share(to)

    /** The accuracy of a scored move, by its player's centipawns before it and after it. */
    private fun accuracy(before: Int, after: Int) = ReviewScore.accuracy(before, after)!!

    private fun combine(vararg accuracies: Double) = ReviewScore.combine(accuracies.toList())!!

    private val phases = listOf(Axis.OPENING, Axis.MIDDLEGAME, Axis.ENDGAME)

    /** How many of the player's moves the card scored: each counts in exactly one phase. */
    private fun scored(card: ReviewScore.Card) = phases.sumOf { card.movesIn(it) }

    /**
     * The readings of a game in which each move of red's is played from a level position and
     * gives away so many centipawns ([gaveAway], a move to a round), black's move putting the
     * game level again: two plies to a round, and the position after the last.
     */
    private fun levelBut(vararg gaveAway: Int): List<PikafishEngine.Score> =
        gaveAway.flatMap { listOf(red(0), red(-it)) } + red(0)

    @Test
    fun aMovesAccuracyFallsWithWhatItGaveAway() {
        assertEquals(100.0, accuracy(0, 0), 1e-9)
        // From a level position: 15 centipawns, 30, a pawn's 50, a horse's 340.
        assertEquals(81.9, accuracy(0, -15), 0.05)
        assertEquals(53.6, accuracy(0, -30), 0.05)
        assertEquals(30.9, accuracy(0, -50), 0.05)
        assertTrue(accuracy(0, -340) in 0.0..1.0)
        // The drop on value(), less the slack, leaves 1/e of the accuracy for every FALL of it.
        val gaveAway = ReviewScore.value(120) - ReviewScore.value(40)
        assertEquals(100.0 * exp(-(gaveAway - ReviewScore.SLACK) / ReviewScore.FALL), accuracy(120, 40), 1e-9)
        assertTrue(accuracy(120, 40) < accuracy(120, 60) && accuracy(120, 60) < accuracy(120, 100))
    }

    @Test
    fun aCentipawnIsWorthLessTheFurtherFromLevel() {
        assertEquals(0.0, ReviewScore.value(0), 1e-9)
        assertEquals(15.0, ReviewScore.value(15), 0.05)
        assertEquals(132.2, ReviewScore.value(150), 0.05)
        assertEquals(389.4, ReviewScore.value(1000), 0.05)
        assertEquals(-ReviewScore.value(340), ReviewScore.value(-340), 1e-9)
        // A horse hung when 600 behind still costs most of the move: the share of the game it
        // costs there, under 7%, would not.
        assertTrue(drop(red(-600), red(-940)) < 0.07)
        assertEquals(19.1, accuracy(-600, -940), 0.05)
        // 100 centipawns let go in a won game cost little; from a level one, nearly everything.
        assertEquals(71.7, accuracy(800, 700), 0.05)
        assertEquals(8.6, accuracy(0, -100), 0.05)
    }

    @Test
    fun aScoreIsHalfwayBetweenTheMeanAndTheHarmonicMeanOfItsMoves() {
        assertNull(ReviewScore.combine(emptyList()))
        assertEquals(100.0, combine(100.0), 1e-9)
        assertEquals(100.0, combine(100.0, 100.0, 100.0), 1e-9)
        assertEquals(60.0, combine(60.0, 60.0), 1e-9)
        // A mean of 60, a harmonic mean of 2 / (1/80 + 1/40) = 53.3.
        assertEquals(56.67, combine(80.0, 40.0), 0.005)
        // In the harmonic mean a move at 0 counts as FLOOR: a mean of 50, and 2 / (1/100 + 1/10).
        assertEquals((50.0 + 2 / (1 / 100.0 + 1 / 10.0)) / 2, combine(100.0, 0.0), 1e-9)
        assertEquals(34.09, combine(100.0, 0.0), 0.005)
        assertEquals(combine(100.0, 0.0), combine(0.0, 100.0), 1e-9)
        assertEquals(5.0, combine(0.0), 1e-9)
        // One move in ten thrown away: the mean alone would say 90.
        assertEquals(71.3, combine(*DoubleArray(9) { 100.0 }, 0.0), 0.05)
    }

    @Test
    fun aLevelGameOfTheEnginesMovesScoresFullMarksOnEveryAxis() {
        val moves = shuffle(initial, 20)
        val card = score(initial, moves, level(21))
        // Ten moves, all in the first ten rounds with every piece on the board: the last three
        // stand as the ending and the three before them as the middlegame.
        assertEquals(listOf(4, 3, 3), phases.map { card.movesIn(it) })
        // 技巧 is of all ten positions. No time is given here, so 速度 has no score of its own and
        // stands at the total, as it does in every test that gives none.
        assertEquals(0, card.movesIn(Axis.SPEED))
        assertEquals(10, card.movesIn(Axis.SKILL))
        for (axis in Axis.values()) assertEquals("$axis", 100.0, card[axis]!!, 1e-9)
        assertEquals(100.0, card.total!!, 1e-9)
        assertEquals(10, card.good)
        assertEquals(0, card.mistakes)
        assertEquals(0, card.blunders)
    }

    @Test
    fun theOpeningIsTheFirstTenRounds() {
        val moves = shuffle(initial, 24)
        // Only red's moves of rounds 10 and 11 have readings: two scored moves, too few to split
        // into thirds, each in the phase of the position it was played from.
        val readings = List(25) { i -> if (i in 18..21) red(0) else null }
        val card = score(initial, moves, readings)
        assertEquals(1, card.movesIn(Axis.OPENING))
        assertEquals(1, card.movesIn(Axis.MIDDLEGAME))
        assertEquals(0, card.movesIn(Axis.ENDGAME))
        // The same with round 9 in place of round 11: both in the opening.
        val earlier = score(initial, moves, List(25) { i -> if (i in 16..19) red(0) else null })
        assertEquals(listOf(2, 0, 0), phases.map { earlier.movesIn(it) })
    }

    @Test
    fun theTotalIsOfAllTheMovesNotOfTheAxes() {
        val moves = shuffle(initial, 24)
        // Red's move in round 11 gives 200 centipawns away; round 12 is played from there.
        val readings = List(25) { i -> red(if (i <= 20) 0 else -200) }
        // Red took nine minutes over its twelve moves.
        val card = score(initial, moves, readings, playerMillis = 540_000L)
        val slip = accuracy(0, -200)
        assertTrue("slip $slip", slip < 2.0)
        // Twelve moves, ten in the opening rounds and two after them, none in an endgame. The last
        // four stand as the ending, the slip among them; that takes both moves of the middlegame,
        // so the four in the middle stand as it.
        assertEquals(listOf(4, 4, 4), phases.map { card.movesIn(it) })
        assertEquals(100.0, card[Axis.OPENING]!!, 1e-9)
        assertEquals(100.0, card[Axis.MIDDLEGAME]!!, 1e-9)
        assertEquals(combine(100.0, 100.0, slip, 100.0), card[Axis.ENDGAME]!!, 1e-9)
        assertEquals(53.03, card[Axis.ENDGAME]!!, 0.005)
        // 速度: twelve moves at 45 seconds each.
        assertEquals(12, card.movesIn(Axis.SPEED))
        assertEquals(50.0, card[Axis.SPEED]!!, 1e-9)
        // 技巧: every move was the engine's.
        assertEquals(12, card.movesIn(Axis.SKILL))
        assertEquals(100.0, card[Axis.SKILL]!!, 1e-9)
        // The total is of the twelve moves, each once: eleven that gave nothing away, and the
        // slip. The mean of the axes would count the four moves of each phase as one, and the
        // time, which the total does not ask about.
        assertEquals(combine(*DoubleArray(11) { 100.0 }, slip), card.total!!, 1e-9)
        assertEquals(74.45, card.total!!, 0.005)
        val axes = card.scores.map { it!! }.average()
        assertEquals(80.61, axes, 0.01)
        assertTrue("axes $axes, total ${card.total}", axes - card.total!! > 3.0)
        // The same total whatever the time was, and with none known.
        assertEquals(card.total!!, score(initial, moves, readings, playerMillis = 60_000L).total!!, 0.0)
        assertEquals(card.total!!, score(initial, moves, readings).total!!, 0.0)
        // Every move but the one that gave the 200 away was the engine's, and asked something.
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
    fun anEndingOfTwoMovesIsAllEndgameAndThePhasesItLacksStandAtTheTotal() {
        // Chariot and horse against chariot and cannon: an attacking force of six.
        val start = Fen.parse("r2aka2c/9/9/9/4P4/9/9/9/9/R2AKA2N w")
        assertEquals(6, ReviewScore.force(start))
        // Red's second move gives 30 centipawns away. Two scored moves are not split into thirds.
        val card = score(start, shuffle(start, 4), levelBut(0, 30))
        val total = combine(100.0, accuracy(0, -30))
        assertEquals(73.32, total, 0.005)
        assertEquals(total, card.total!!, 1e-9)
        assertEquals(2, card.movesIn(Axis.ENDGAME))
        assertEquals(total, card[Axis.ENDGAME]!!, 1e-9)
        for (axis in listOf(Axis.OPENING, Axis.MIDDLEGAME)) {
            assertEquals("$axis", 0, card.movesIn(axis))
            assertEquals("$axis", total, card[axis]!!, 1e-9)
        }
        // One round more, and each phase has a move of its own: the first third stands as the
        // opening and the second as the middlegame, the 30 centipawns in it.
        val longer = score(start, shuffle(start, 6), levelBut(0, 30, 0))
        assertEquals(listOf(1, 1, 1), phases.map { longer.movesIn(it) })
        assertEquals(100.0, longer[Axis.OPENING]!!, 1e-9)
        assertEquals(accuracy(0, -30), longer[Axis.MIDDLEGAME]!!, 1e-9)
        assertEquals(100.0, longer[Axis.ENDGAME]!!, 1e-9)
    }

    @Test
    fun aGameFromASetPositionHasNoOpeningOfItsOwnEvenWithAllThePieces() {
        // The usual pieces, but black to move: not the usual start.
        val start = Fen.parse("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR b")
        val moves = shuffle(start, 4)
        val card = score(start, moves, level(5), player = PieceColor.BLACK)
        assertEquals(0, card.movesIn(Axis.OPENING))
        assertEquals(2, card.movesIn(Axis.MIDDLEGAME))
        // With three scored moves its first third stands as its opening, and its last as the
        // ending it did not reach.
        val longer = score(start, shuffle(start, 6), level(7), player = PieceColor.BLACK)
        assertEquals(listOf(1, 1, 1), phases.map { longer.movesIn(it) })
    }

    @Test
    fun aPhaseWithNoMoveTakesAThirdOfTheScoredMoves() {
        val (o, m, e) = phases
        // All in the opening: the last of four is the ending, the one before it the middlegame.
        assertEquals(listOf(o, o, m, e), ReviewScore.phases(listOf(o, o, o, o)))
        // A game that ended before an endgame was reached is cut in three: its last third is its ending.
        assertEquals(listOf(o, o, m, m, e, e), ReviewScore.phases(listOf(o, o, o, m, m, m)))
        // A game from a set position: its first third is its opening.
        assertEquals(listOf(o, m, e), ReviewScore.phases(listOf(m, m, e)))
        // Neither an opening nor an ending: thirds, the first rounded up (3k < 7 for k up to 2).
        assertEquals(listOf(o, o, o, m, m, e, e), ReviewScore.phases(List(7) { m }))
        assertEquals(listOf(o, m, e), ReviewScore.phases(listOf(e, e, e)))
        // The opening went straight into an endgame: cut in three too, so no opening move
        // comes after a middlegame one.
        assertEquals(listOf(o, o, m, m, e, e), ReviewScore.phases(listOf(o, o, o, o, o, e)))
        assertEquals(listOf(o, o, m, m, e, e), ReviewScore.phases(listOf(o, e, e, e, e, e)))
        // A game with all three is left as it is.
        assertEquals(listOf(o, m, e, e), ReviewScore.phases(listOf(o, m, e, e)))
        assertEquals(listOf(o, m, m, m, m, e), ReviewScore.phases(listOf(o, m, m, m, m, e)))
        // Fewer than three scored moves are left as they are too.
        assertEquals(listOf(o, o), ReviewScore.phases(listOf(o, o)))
        assertEquals(listOf(m, e), ReviewScore.phases(listOf(m, e)))
        assertEquals(listOf(e), ReviewScore.phases(listOf(e)))
        assertEquals(emptyList<Axis>(), ReviewScore.phases(emptyList()))
    }

    @Test
    fun theCardSplitsAGameThatLacksAPhaseIntoThirds() {
        // Four rounds from the usual start, red's moves giving away nothing, 15, 30 and 50
        // centipawns: the first two stay in the opening, the third stands as the middlegame and
        // the fourth as the ending.
        val four = score(initial, shuffle(initial, 8), levelBut(0, 15, 30, 50))
        assertEquals(listOf(2, 1, 1), phases.map { four.movesIn(it) })
        assertEquals(combine(100.0, accuracy(0, -15)), four[Axis.OPENING]!!, 1e-9)
        assertEquals(90.52, four[Axis.OPENING]!!, 0.005)
        assertEquals(accuracy(0, -30), four[Axis.MIDDLEGAME]!!, 1e-9)
        assertEquals(accuracy(0, -50), four[Axis.ENDGAME]!!, 1e-9)
        // No phase is left to take the total, nor 技巧; 速度 is, no time being given here.
        assertEquals(listOf(2, 1, 1, 0, 4), four.moves)

        // Rounds 8 to 13, the only ones with readings: three moves in the opening and three in
        // the middlegame, none in an endgame. Cut in three by the order played: two, two and two.
        val six = score(
            initial, shuffle(initial, 26),
            List<PikafishEngine.Score?>(14) { null } + levelBut(0, 0, 0, 15, 30, 50).dropLast(1) + null
        )
        assertEquals(listOf(2, 2, 2), phases.map { six.movesIn(it) })
        assertEquals(100.0, six[Axis.OPENING]!!, 1e-9)
        assertEquals(combine(100.0, accuracy(0, -15)), six[Axis.MIDDLEGAME]!!, 1e-9)
        assertEquals(90.52, six[Axis.MIDDLEGAME]!!, 0.005)
        assertEquals(combine(accuracy(0, -30), accuracy(0, -50)), six[Axis.ENDGAME]!!, 1e-9)
        assertEquals(40.73, six[Axis.ENDGAME]!!, 0.005)

        // A set position with an attacking force of nine: red's second move takes the cannon
        // and leaves eight, so its third is played in an endgame. The first stands as the opening.
        val start = Fen.parse("3k5/9/rnc6/9/9/9/9/2R6/9/1NC1K1C2 w")
        val moves = play(
            start,
            Position(9, 4) to Position(8, 4), Position(0, 3) to Position(1, 3),
            Position(7, 2) to Position(2, 2), Position(1, 3) to Position(0, 3),
            Position(8, 4) to Position(9, 4)
        )
        assertTrue(moves[2].capturedPiece != null)
        val set = score(start, moves, levelBut(15, 30, 50).dropLast(1))
        assertEquals(listOf(1, 1, 1), phases.map { set.movesIn(it) })
        assertEquals(accuracy(0, -15), set[Axis.OPENING]!!, 1e-9)
        assertEquals(accuracy(0, -30), set[Axis.MIDDLEGAME]!!, 1e-9)
        assertEquals(accuracy(0, -50), set[Axis.ENDGAME]!!, 1e-9)
    }

    @Test
    fun speedHalvesForEveryFortyFiveSecondsAMoveTookOnAverage() {
        fun speed(millis: Long, moves: Int) = ReviewScore.speed(millis, moves)!!
        // No time known, or no move made.
        assertNull(ReviewScore.speed(0, 10))
        assertNull(ReviewScore.speed(-5000, 10))
        assertNull(ReviewScore.speed(60000, 0))
        assertNull(ReviewScore.speed(60000, -1))
        // Ten moves in fifty seconds: five seconds a move.
        assertEquals(92.59, speed(50_000, 10), 0.005)
        // 45 seconds a move is half marks, and 90 half of that.
        assertEquals(50.0, speed(45_000, 1), 0.0)
        assertEquals(50.0, speed(450_000, 10), 0.0)
        assertEquals(25.0, speed(90_000, 1), 1e-9)
        assertEquals(25.0, speed(1_800_000, 20), 1e-9)
        assertEquals(45.0, ReviewScore.SPEED_HALF, 0.0)
        // 10 seconds a move, 20, 30 and a minute.
        assertEquals(85.7, speed(10_000, 1), 0.05)
        assertEquals(73.5, speed(20_000, 1), 0.05)
        assertEquals(63.0, speed(30_000, 1), 0.05)
        assertEquals(39.7, speed(60_000, 1), 0.05)
        // It is the average that counts: forty moves in 800 seconds are 20 seconds a move too.
        assertEquals(speed(20_000, 1), speed(800_000, 40), 1e-9)
        // No pace is full marks, and ten minutes a move leaves next to nothing.
        assertTrue(speed(1, 1) < 100.0 && speed(1, 1) > 99.99)
        assertTrue(speed(600_000, 1) > 0.0 && speed(600_000, 1) < 0.01)
    }

    @Test
    fun theCardsSpeedIsOfAllThePlayersMovesAndChangesNothingElse() {
        // Five rounds from the usual start. Red's moves of rounds 2 and 4 have no reading after
        // them and are not scored; its move of round 3 gives 30 centipawns away.
        val moves = shuffle(initial, 10)
        val readings = List(11) { i ->
            when (i) {
                3, 7 -> null
                5 -> red(-30)
                else -> red(0)
            }
        }
        // No time known: 速度 has no score of its own, and takes the total.
        val plain = score(initial, moves, readings)
        assertEquals(3, scored(plain))
        assertEquals(combine(100.0, accuracy(0, -30), 100.0), plain.total!!, 1e-9)
        assertEquals(81.09, plain.total!!, 0.005)
        assertEquals(0, plain.movesIn(Axis.SPEED))
        assertEquals(plain.total!!, plain[Axis.SPEED]!!, 0.0)

        // A hundred seconds on red's clock: 20 seconds a move over all five of its moves, the
        // two that were not scored among them. Over the three scored it would be 33 seconds a
        // move, and 59.8.
        val timed = score(initial, moves, readings, playerMillis = 100_000L)
        assertEquals(5, timed.movesIn(Axis.SPEED))
        assertEquals(ReviewScore.speed(100_000L, 5)!!, timed[Axis.SPEED]!!, 0.0)
        assertEquals(73.49, timed[Axis.SPEED]!!, 0.005)
        // The total is the one it was, and so is everything else on the card.
        assertEquals(plain.total!!, timed.total!!, 0.0)
        assertEquals(81.09, timed.total!!, 0.005)
        for (axis in Axis.values().filter { it != Axis.SPEED }) {
            assertEquals("$axis", plain[axis]!!, timed[axis]!!, 0.0)
            assertEquals("$axis", plain.movesIn(axis), timed.movesIn(axis))
        }
        assertEquals(plain.good, timed.good)
        assertEquals(plain.judged, timed.judged)
        // Slower, and only 速度 is lower: 90 seconds a move.
        val slow = score(initial, moves, readings, playerMillis = 450_000L)
        assertEquals(25.0, slow[Axis.SPEED]!!, 1e-9)
        assertEquals(plain.total!!, slow.total!!, 0.0)
        // A clock at nothing is no time known.
        val unclocked = score(initial, moves, readings, playerMillis = 0L)
        assertEquals(0, unclocked.movesIn(Axis.SPEED))
        assertEquals(plain.total!!, unclocked[Axis.SPEED]!!, 0.0)
        assertEquals(plain, unclocked)

        // Playing black counts black's moves: four of the nine here, in three minutes, are 45
        // seconds a move. Red's five in the same time are 36 seconds a move.
        val nine = shuffle(initial, 9)
        val black = score(initial, nine, level(10), player = PieceColor.BLACK, playerMillis = 180_000L)
        assertEquals(4, black.movesIn(Axis.SPEED))
        assertEquals(50.0, black[Axis.SPEED]!!, 1e-9)
        assertEquals(100.0, black.total!!, 1e-9)
        val redOfIt = score(initial, nine, level(10), playerMillis = 180_000L)
        assertEquals(5, redOfIt.movesIn(Axis.SPEED))
        assertEquals(57.4, redOfIt[Axis.SPEED]!!, 0.05)
        assertEquals(100.0, redOfIt.total!!, 1e-9)

        // A game in which no move was scored (won before and after every one of them) has no
        // total, and nothing for the other axes to take: 速度 alone has a score.
        val won = score(initial, moves, List(11) { red(2000) }, playerMillis = 100_000L)
        assertNull(won.total)
        assertEquals(listOf(0, 0, 0, 5, 0), won.moves)
        assertEquals(73.49, won[Axis.SPEED]!!, 0.005)
        for (axis in Axis.values().filter { it != Axis.SPEED }) assertNull("$axis", won[axis])
        // Time on the clock with no move made is no speed.
        val unmoved = score(initial, emptyList(), listOf(red(0)), best = listOf(null), playerMillis = 5_000L)
        assertTrue(unmoved.scores.all { it == null })
        assertEquals(0, unmoved.movesIn(Axis.SPEED))
    }

    @Test
    fun skillIsHowOftenTheEnginesFirstChoiceWasPlayedAndSixInTenIsFullMarks() {
        assertNull(ReviewScore.skill(0, 0))
        assertEquals(100.0, ReviewScore.skill(3, 5)!!, 1e-9)
        assertEquals(33.33, ReviewScore.skill(1, 5)!!, 0.005)
        assertEquals(0.0, ReviewScore.skill(0, 5)!!, 0.0)
        assertEquals(83.33, ReviewScore.skill(1, 2)!!, 0.005)
        // More than six in ten is full marks too, and no more.
        assertEquals(100.0, ReviewScore.skill(4, 5)!!, 0.0)
        assertEquals(100.0, ReviewScore.skill(5, 5)!!, 0.0)

        // On the card: five moves of red's in a level game, where the engine would have played
        // them or the other chariot.
        val moves = shuffle(initial, 10)
        val elsewhere = Move(Position(9, 8), Position(8, 8), initial.getPiece(Position(9, 8))!!, null)
        fun best(vararg engines: Boolean) = moves.mapIndexed { i, move ->
            if (i % 2 == 1) null else if (engines[i / 2]) move else elsewhere
        }
        val three = score(initial, moves, level(11), best = best(true, false, true, false, true))
        assertEquals(5, three.movesIn(Axis.SKILL))
        assertEquals(100.0, three[Axis.SKILL]!!, 1e-9)
        val one = score(initial, moves, level(11), best = best(false, false, true, false, false))
        assertEquals(5, one.movesIn(Axis.SKILL))
        assertEquals(33.33, one[Axis.SKILL]!!, 0.005)
        val none = score(initial, moves, level(11), best = best(false, false, false, false, false))
        assertEquals(0.0, none[Axis.SKILL]!!, 0.0)
        // Nothing was given away either time: 技巧 does not ask what a move cost.
        assertEquals(100.0, one.total!!, 1e-9)
        assertEquals(100.0, none.total!!, 1e-9)
        // The engine's move is the same from and to: the same chariot to another square is not it.
        val further = Move(Position(9, 0), Position(7, 0), initial.getPiece(Position(9, 0))!!, null)
        assertEquals(0.0, score(initial, moves.take(2), level(3), best = listOf(further, null))[Axis.SKILL]!!, 0.0)

        // A position with no engine's move known is not counted: one found of the two that are.
        val known = score(initial, moves, level(11), best = listOf(moves[0], null, null, null, elsewhere) + List(5) { null })
        assertEquals(2, known.movesIn(Axis.SKILL))
        assertEquals(83.33, known[Axis.SKILL]!!, 0.005)
        // Nor is a move that was not scored: red's first here, with no reading after it.
        val unread = score(
            initial, moves.take(4), listOf(red(0), null, red(0), red(0), red(0)), best = listOf(elsewhere, null, moves[2], null)
        )
        assertEquals(1, unread.movesIn(Axis.SKILL))
        assertEquals(100.0, unread[Axis.SKILL]!!, 1e-9)
        // Black's card counts black's positions.
        val black = score(initial, moves, level(11), best = moves.take(4) + List(6) { elsewhere }, player = PieceColor.BLACK)
        assertEquals(5, black.movesIn(Axis.SKILL))
        assertEquals(66.67, black[Axis.SKILL]!!, 0.005)
    }

    @Test
    fun aForcedMoveIsNoGoodMoveAndDoesNotCountForSkill() {
        // Red's general in check from the chariot on its file, with one square to go to.
        val start = Fen.parse("5k3/9/9/9/9/3r5/9/9/9/3K5 w")
        assertTrue(start.isInCheck(PieceColor.RED))
        assertEquals(1, start.getAllLegalMoves().size)
        val moves = play(start, Position(9, 3) to Position(9, 4))
        // The engine's move, there being no other, read 30 centipawns lower after it.
        val card = score(start, moves, listOf(red(0), red(-30)))
        assertEquals(1, card.movesIn(Axis.ENDGAME))
        assertEquals(accuracy(0, -30), card.total!!, 1e-9)
        // Counted, it would make 技巧 100. It is not, and 技巧 stands at the total.
        assertEquals(0, card.movesIn(Axis.SKILL))
        assertEquals(card.total!!, card[Axis.SKILL]!!, 1e-9)
        assertEquals(53.6, card[Axis.SKILL]!!, 0.05)
        assertEquals(0, card.good)
    }

    @Test
    fun movesInAGameWonOrDeadLostAreNotScoredButThrowingAWinAwayIs() {
        val moves = shuffle(initial, 6)
        // Dead lost before and after, from LOST on; won before and after, from WON on.
        for (cp in listOf(-ReviewScore.LOST, -2500, ReviewScore.WON, 2000)) {
            val card = score(initial, moves, List(7) { red(cp) })
            assertTrue("$cp", card.moves.all { it == 0 })
            assertTrue("$cp", card.scores.all { it == null })
            assertNull("$cp", card.total)
        }
        assertEquals(0, score(initial, moves, List(7) { red(2000) }).good)
        assertEquals(0, score(initial, moves, List(7) { red(-2000) }).good)
        // A centipawn short of either, every move is scored.
        for (cp in listOf(-ReviewScore.LOST + 1, ReviewScore.WON - 1)) {
            val card = score(initial, moves, List(7) { red(cp) })
            assertEquals("$cp", 3, scored(card))
            assertEquals("$cp", 100.0, card.total!!, 1e-9)
        }

        // 2000 centipawns up, then level after red's second move: that one is scored, the one
        // before it (won, and still won) is not, and the one after it (level) is.
        val thrown = score(initial, moves, listOf(red(2000), red(2000), red(2000), red(0), red(0), red(0), red(0)))
        // More than WON is no more than WON.
        val away = accuracy(2000, 0)
        assertEquals(accuracy(ReviewScore.WON, 0), away, 1e-9)
        assertTrue("away $away", away < 0.01)
        assertEquals(2, thrown.movesIn(Axis.OPENING))
        assertEquals(combine(away, 100.0), thrown[Axis.OPENING]!!, 1e-9)
        assertEquals(34.1, thrown[Axis.OPENING]!!, 0.05)
        // 技巧 is of the two positions: the move not scored is not counted there either.
        assertEquals(2, thrown.movesIn(Axis.SKILL))
        assertEquals(combine(away, 100.0), thrown.total!!, 1e-9)

        // A bad game made a dead lost one is scored too: only the moves after it are not.
        val sunk = score(initial, moves, listOf(red(-1500), red(-1500), red(-1500), red(-2500), red(-2500), red(-2500), red(-2500)))
        assertEquals(14.2, accuracy(-1500, -2500), 0.05)
        assertEquals(2, sunk.movesIn(Axis.OPENING))
        assertEquals(combine(100.0, accuracy(-1500, -2500)), sunk.total!!, 1e-9)
    }

    @Test
    fun aMateWalkedIntoOrThrownAwayCostsEverythingAndASlowerMateNothing() {
        val moves = shuffle(initial, 6)
        // Red had a mate in three and walked into a mate in two: its whole accuracy. After that
        // it is mated whatever it plays, which is not scored.
        val walkedIn = score(initial, moves.take(4), listOf(redMate(3), redMate(-2), redMate(-1), redMate(-1), redMate(-1)))
        assertEquals(1, walkedIn.movesIn(Axis.OPENING))
        val opening = walkedIn[Axis.OPENING]!!
        // One move at 0: halfway between its mean and the harmonic mean's floor.
        assertEquals(ReviewScore.FLOOR / 2, opening, 1e-6)
        assertEquals(opening, walkedIn.total!!, 1e-9)

        // From a position 500 centipawns down, which is bad and no more: walking into the mate
        // costs everything there too. The first move held and the last was played mated.
        val fromBehind = score(
            initial, moves, listOf(red(-500), red(-500), red(-500), redMate(-2), redMate(-2), redMate(-1), redMate(-1))
        )
        assertTrue(accuracy(-500, -29800) < 1e-3)
        assertEquals(2, fromBehind.movesIn(Axis.OPENING))
        assertEquals(combine(100.0, accuracy(-500, -29800)), fromBehind.total!!, 1e-9)
        assertEquals(34.1, fromBehind.total!!, 0.05)
        // From a dead lost one it costs nothing more, and nothing is scored.
        val fromDeadLost = score(
            initial, moves, listOf(red(-2500), red(-2500), red(-2500), redMate(-2), redMate(-2), redMate(-1), redMate(-1))
        )
        assertNull(fromDeadLost.total)

        // A mate delivered (the side mated reads as mated in one, as the review has it) and a
        // mate in three played as a mate in five are won before and after, and are not scored.
        val mated = score(initial, moves.take(1), listOf(redMate(1), redMate(1)))
        assertNull(mated.total)
        val slower = score(initial, moves.take(1), listOf(redMate(3), redMate(5)))
        assertNull(slower.total)

        // Black with a mate in three throws it to a level game: a won game thrown away, from
        // black's side.
        val black = score(initial, moves.take(3), listOf(red(0), redMate(-3), red(0), red(0)), player = PieceColor.BLACK)
        assertEquals(1, scored(black))
        assertEquals(combine(accuracy(ReviewScore.WON, 0)), black[Axis.OPENING]!!, 1e-9)
        assertEquals(5.0, black.total!!, 0.005)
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
        // In a game the review marks the deeper search's verdicts as they came.
        assertEquals(verdicts, redCard.judged)
        assertEquals(verdicts, blackCard.judged)
    }

    @Test
    fun aConfirmedMistakeScoresFiftyAtMostAndABlunderTwenty() {
        val moves = shuffle(initial, 6)
        // The shallow readings show nothing lost; the deeper search took red's first move for a
        // mistake and its second for a blunder, and outranks them. Black's are not red's.
        val verdicts = mapOf(0 to Review.Verdict.MISTAKE, 2 to Review.Verdict.BLUNDER, 3 to Review.Verdict.BLUNDER)
        val card = score(initial, moves, level(7), verdicts = verdicts)
        assertEquals(3, scored(card))
        // Three moves, one to a phase: the mistake, the blunder, and the one nothing was said of.
        assertEquals(50.0, card[Axis.OPENING]!!, 1e-9)
        assertEquals(20.0, card[Axis.MIDDLEGAME]!!, 1e-9)
        assertEquals(100.0, card[Axis.ENDGAME]!!, 1e-9)
        // A mean of 56.7, a harmonic mean of 3 / (1/50 + 1/20 + 1/100) = 37.5.
        assertEquals(combine(50.0, 20.0, 100.0), card.total!!, 1e-9)
        assertEquals(47.08, card.total!!, 0.005)
        assertEquals(1, card.mistakes)
        assertEquals(1, card.blunders)
        val black = score(initial, moves, level(7), verdicts = verdicts, player = PieceColor.BLACK)
        assertEquals(combine(100.0, 20.0, 100.0), black.total!!, 1e-9)

        // Where the shallow readings make it worse than that, they stand.
        val readings = listOf(red(0), red(-110), red(-110), red(-110), red(-110), red(-110), red(-110))
        val worse = score(initial, moves, readings, verdicts = mapOf(0 to Review.Verdict.MISTAKE))
        assertTrue(accuracy(0, -110) < 10.0)
        assertEquals(combine(accuracy(0, -110), 100.0, 100.0), worse.total!!, 1e-9)
        // A verdict short of a mistake takes nothing off, and a move not scored stays so.
        assertEquals(100.0, score(initial, moves, level(7), verdicts = mapOf(0 to Review.Verdict.INACCURACY)).total!!, 1e-9)
        assertNull(score(initial, moves, List(7) { red(2000) }, verdicts = mapOf(0 to Review.Verdict.BLUNDER)).total)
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
        // Red throws 400 centipawns away with its first move; black lets 300 of them go back
        // with its second.
        val readings = listOf(red(0), red(-400), red(-400), red(-400), red(-100))
        val black = score(initial, moves, readings, player = PieceColor.BLACK)
        val letGo = accuracy(400, 100)
        assertEquals(1.2, letGo, 0.05)
        assertEquals(2, black.movesIn(Axis.OPENING))
        assertEquals(combine(100.0, letGo), black[Axis.OPENING]!!, 1e-9)
        // 技巧 is of black's two positions.
        assertEquals(2, black.movesIn(Axis.SKILL))
        assertEquals(34.4, black.total!!, 0.05)

        // The same game for red: its own moves, its own side.
        val redCard = score(initial, moves, readings)
        assertEquals(combine(accuracy(0, -400), 100.0), redCard[Axis.OPENING]!!, 1e-9)
        assertEquals(34.1, redCard.total!!, 0.05)
    }

    @Test
    fun aMoveWithoutAReadingIsLeftOut() {
        val moves = shuffle(initial, 4)
        val card = score(initial, moves, listOf(red(0), null, red(0), red(0), red(0)))
        assertEquals(1, card.movesIn(Axis.OPENING))
        assertEquals(1, card.movesIn(Axis.SKILL))
        assertEquals(1, card.good)
        // Readings that stop short of the moves leave the rest out too.
        assertEquals(1, score(initial, moves, listOf(red(0), red(0))).movesIn(Axis.OPENING))
    }

    @Test
    fun aSeemingLossWithinTheSlackCostsNothing() {
        val moves = shuffle(initial, 4)
        // The engine's moves both times, read 8 centipawns worse after each than before it: what
        // two shallow searches may disagree by.
        val card = score(initial, moves, listOf(red(0), red(-8), red(-8), red(-16), red(-16)))
        assertEquals(100.0, accuracy(0, -8), 0.0)
        assertEquals(2, card.movesIn(Axis.OPENING))
        assertEquals(100.0, card[Axis.OPENING]!!, 1e-9)
        assertEquals(100.0, card.total!!, 1e-9)
        // A centipawn more is past the slack, and costs a little.
        assertEquals(97.2, accuracy(0, -9), 0.05)
        val past = score(initial, moves, listOf(red(0), red(-9), red(-9), red(-9), red(-9)))
        assertEquals(combine(accuracy(0, -9), 100.0), past.total!!, 1e-9)
        assertTrue(past.total!! < 99.0)
    }

    @Test
    fun aMoveThatSeemsToGainCostsNothingAndMakesUpForNoOtherMovesLoss() {
        val moves = shuffle(initial, 4)
        val gained = score(initial, moves.take(2), listOf(red(0), red(300), red(300)))
        assertEquals(100.0, gained[Axis.OPENING]!!, 1e-9)
        assertEquals(100.0, accuracy(0, 300), 0.0)

        // Red's first move seems to gain 300 centipawns, and its second gives 110 away: the
        // score is that of a move that gave nothing away and one that gave 110, as it is when
        // the first move reads level.
        val slip = accuracy(0, -110)
        assertEquals(6.8, slip, 0.05)
        val swung = score(initial, moves, listOf(red(0), red(300), red(0), red(-110), red(-110)))
        val flat = score(initial, moves, listOf(red(0), red(0), red(0), red(-110), red(-110)))
        assertEquals(2, swung.movesIn(Axis.OPENING))
        assertEquals(combine(100.0, slip), swung[Axis.OPENING]!!, 1e-9)
        assertEquals(flat.total!!, swung.total!!, 1e-9)
        assertEquals(35.8, swung.total!!, 0.05)
    }

    @Test
    fun thePhaseIsThatOfThePositionTheMoveWasPlayedFrom() {
        // An attacking force of nine; red's chariot takes the cannon and leaves eight.
        val start = Fen.parse("3k5/9/rnc6/9/9/9/9/2R6/9/1NC1K1C2 w")
        assertEquals(9, ReviewScore.force(start))
        val moves = play(
            start,
            Position(7, 2) to Position(2, 2), Position(0, 3) to Position(1, 3), Position(9, 4) to Position(8, 4)
        )
        assertTrue(moves[0].capturedPiece != null)
        val card = score(start, moves, level(4))
        // The capture was played in the middlegame; the move after it in the endgame it made.
        assertEquals(1, card.movesIn(Axis.MIDDLEGAME))
        assertEquals(1, card.movesIn(Axis.ENDGAME))
        assertEquals(0, card.movesIn(Axis.OPENING))
    }

    // A study (jzm-096 in endgames.json): red to mate in two, 兵三进一 象7进9 兵三平四.
    private val study get() = Fen.parse("3ak4/4aPP2/b8/9/9/9/9/9/9/4K4 w")
    private val pawnUp = Position(1, 6) to Position(0, 6)
    private val elephant = Position(2, 0) to Position(0, 2)
    private val mate = Position(0, 6) to Position(0, 5)
    private val kingAside = Position(9, 4) to Position(9, 3)

    // A longer study stands in as this ending, its chariots stepping out and back (shuffle): the
    // card reads a study by its readings and the moves it gives, not by the moves played.
    private val ending get() = Fen.parse("r2aka2c/9/9/9/4P4/9/9/9/9/R2AKA2N w")

    @Test
    fun aSolvedStudyScoresItsMoves() {
        val moves = play(study, pawnUp, elephant, mate)
        val end = study.copy().also { board -> moves.forEach { board.makeMoveInPlace(it) } }
        assertTrue(end.getAllLegalMoves().isEmpty())
        // Mate in two, mate in one, and the side mated as the review reads it.
        val readings = listOf(redMate(2), redMate(1), redMate(1), redMate(1))
        // Read as a game, every move is played in a won game and nothing is scored.
        assertNull(score(study, moves, readings).total)

        // Red took ten seconds over its two moves.
        val card = score(study, moves, readings, studyMoves = 2, playerMillis = 10_000L)
        assertEquals(2, card.movesIn(Axis.ENDGAME))
        assertEquals(100.0, card[Axis.ENDGAME]!!, 1e-9)
        // 速度 is of the time and the two moves, as in a game: five seconds a move.
        assertEquals(2, card.movesIn(Axis.SPEED))
        assertEquals(92.59, card[Axis.SPEED]!!, 0.005)
        // 技巧 is of both positions: each move was the engine's.
        assertEquals(2, card.movesIn(Axis.SKILL))
        assertEquals(100.0, card[Axis.SKILL]!!, 1e-9)
        // A study has no opening and no middlegame: those stand at the total.
        for (axis in listOf(Axis.OPENING, Axis.MIDDLEGAME)) {
            assertEquals("$axis", 0, card.movesIn(axis))
            assertEquals("$axis", card.total!!, card[axis]!!, 1e-9)
        }
        assertEquals(100.0, card.total!!, 1e-9)
        assertEquals(2, card.good)
        assertEquals(0, card.blunders)
    }

    @Test
    fun aSolvedStudyLosesNothingToMisreadings() {
        val moves = play(study, pawnUp, elephant, mate)
        // The reading after the first move has no mate in it, and the deeper search took that
        // move for a blunder and the mate for a mistake: the study was solved all the same.
        val card = score(
            study, moves, listOf(redMate(2), red(200), redMate(1), redMate(1)),
            verdicts = mapOf(0 to Review.Verdict.BLUNDER, 2 to Review.Verdict.MISTAKE), studyMoves = 2
        )
        assertEquals(2, card.movesIn(Axis.ENDGAME))
        assertEquals(100.0, card.total!!, 1e-9)
        assertEquals(0, card.mistakes)
        assertEquals(0, card.blunders)
        assertEquals(2, card.good)
        // Nor does the review mark either move: it says what the card says.
        assertTrue(card.judged.isEmpty())
    }

    @Test
    fun aStudyFailedOnItsLastMoveHasThatMoveAsItsBlunder() {
        val moves = play(study, pawnUp, elephant, kingAside)
        val card = score(study, moves, listOf(redMate(2), redMate(1), redMate(1), redMate(2)), studyMoves = 2)
        // A move that kept the mate and the one that lost it: 100 and 0.
        assertEquals(2, card.movesIn(Axis.ENDGAME))
        assertEquals(combine(100.0, 0.0), card[Axis.ENDGAME]!!, 1e-9)
        assertEquals(34.09, card[Axis.ENDGAME]!!, 0.005)
        // 技巧: the engine's move was found in one of the two positions. The move that lost the
        // study did not find it, though the engine's move given here is the move played.
        assertEquals(2, card.movesIn(Axis.SKILL))
        assertEquals(83.33, card[Axis.SKILL]!!, 0.005)
        assertEquals(combine(100.0, 0.0), card.total!!, 1e-9)
        assertEquals(1, card.good)
        assertEquals(0, card.mistakes)
        assertEquals(1, card.blunders)
        assertEquals(mapOf(2 to Review.Verdict.BLUNDER), card.judged)
    }

    @Test
    fun aStudyLostToAPerpetualCheckIsLostOnTheLastOwnMove() {
        // Red's chariot checks the king from one file and the next, and the king steps between
        // them, until the position comes round a third time: 长将, and red has lost.
        val start = Fen.parse("4k4/9/9/9/9/5R3/9/9/9/3K5 w")
        val checks = Position(5, 5) to Position(5, 4)
        val back = Position(5, 4) to Position(5, 5)
        val aside = Position(0, 4) to Position(0, 5)
        val home = Position(0, 5) to Position(0, 4)
        val moves = play(start, checks, aside, back, home, checks, aside, back, home)
        val hashes = mutableListOf(start.getPositionHash())
        val end = start.copy()
        for (move in moves) {
            end.makeMoveInPlace(move)
            hashes.add(end.getPositionHash())
        }
        val result = GameController.resultOf(end, hashes, start, moves)
        assertEquals(GameController.GameResult.PerpetualCheck(PieceColor.BLACK), result)
        assertTrue(end.getAllLegalMoves().isNotEmpty())

        // A mate in three read all along, with eight moves to play it in: no reading has the mate
        // gone and the moves have not run out, so only the result says the study was lost.
        val readings = List(9) { redMate(3) }
        val unaware = score(start, moves, readings, studyMoves = 8)
        assertEquals(0, unaware.blunders)
        assertEquals(100.0, unaware.total!!, 1e-9)

        val card = score(start, moves, readings, studyMoves = 8, lost = result!!.winner != PieceColor.RED)
        val three = combine(100.0, 100.0, 100.0, 0.0)
        assertEquals(52.9, three, 0.05)
        assertEquals(4, card.movesIn(Axis.ENDGAME))
        assertEquals(three, card[Axis.ENDGAME]!!, 1e-9)
        // Four scored moves, but a study: it is not split into thirds, and its opening and
        // middlegame stand at the total.
        for (axis in listOf(Axis.OPENING, Axis.MIDDLEGAME)) {
            assertEquals("$axis", 0, card.movesIn(axis))
            assertEquals("$axis", three, card[axis]!!, 1e-9)
        }
        // 技巧: the engine's move found in three positions of four, which is over six in ten.
        assertEquals(4, card.movesIn(Axis.SKILL))
        assertEquals(100.0, card[Axis.SKILL]!!, 1e-9)
        assertEquals(three, card.total!!, 1e-9)
        assertEquals(1, card.blunders)
        assertEquals(0, card.mistakes)
        assertEquals(3, card.good)
        assertEquals(mapOf(6 to Review.Verdict.BLUNDER), card.judged)
        // A game is not judged by its study's goal: there the result changes nothing.
        assertEquals(score(start, moves, readings), score(start, moves, readings, lost = true))
    }

    @Test
    fun aStudyLostToASlowerMateIsLostOnTheMoveThatSlowedIt() {
        val moves = play(study, kingAside, elephant, pawnUp)
        // After the king's move the mate is three moves off, with one left to play.
        val readings = listOf(redMate(2), redMate(3), redMate(2), redMate(2))
        val card = score(study, moves, readings, verdicts = mapOf(0 to Review.Verdict.MISTAKE), studyMoves = 2)
        // The king's move is the blunder, whatever the deeper search said; the move after it,
        // in a study already lost, is not scored. One move at 0 scores half the floor.
        assertEquals(1, card.movesIn(Axis.ENDGAME))
        assertEquals(combine(0.0), card[Axis.ENDGAME]!!, 1e-9)
        assertEquals(5.0, card.total!!, 1e-9)
        // 技巧 is of the one position, the engine's move not found in it.
        assertEquals(1, card.movesIn(Axis.SKILL))
        assertEquals(0.0, card[Axis.SKILL]!!, 0.0)
        assertEquals(0, card.mistakes)
        assertEquals(1, card.blunders)
        assertEquals(0, card.good)

        // A reading after the king's move with no mate in it says as much: a mate in one is in
        // sight of any reading.
        val blind = score(study, moves, List(4) { red(3000) }, best = List(4) { null }, studyMoves = 2)
        assertEquals(1, blind.movesIn(Axis.ENDGAME))
        assertEquals(combine(0.0), blind[Axis.ENDGAME]!!, 1e-9)
        assertEquals(1, blind.blunders)
        // No engine's move is known there: 技巧 has no position of its own and stands at the total.
        assertEquals(0, blind.movesIn(Axis.SKILL))
        assertEquals(5.0, blind[Axis.SKILL]!!, 1e-9)
    }

    @Test
    fun aStudyNotOverYetIsLostOnlyWhereTheReadingsSaySo() {
        val slow = score(study, play(study, kingAside), listOf(redMate(2), redMate(3)), studyMoves = 2)
        assertEquals(1, slow.blunders)
        assertEquals(combine(0.0), slow[Axis.ENDGAME]!!, 1e-9)

        val right = score(study, play(study, pawnUp), listOf(redMate(2), redMate(1)), studyMoves = 2)
        assertEquals(0, right.blunders)
        assertEquals(100.0, right.total!!, 1e-9)
        // With more moves to go than a reading sees a mate in, one that does not see it (and has
        // red 200 centipawns down, for a sacrifice on the way) is no sign of it gone.
        val unseen = score(ending, shuffle(ending, 2), listOf(red(3000), red(-200), red(-200)), studyMoves = 6)
        assertEquals(0, unseen.blunders)
        assertEquals(100.0, unseen[Axis.ENDGAME]!!, 1e-9)
    }

    @Test
    fun aLongStudyIsLostWhereTheMateIsSeenToGoNotWhereItIsOutOfSight() {
        // Mate in six. The deep reading before red's first move sees it; the shallow one after it
        // does not, and has red 200 centipawns down. The same with the second move. Before the
        // third the mate in four is seen again, and after it there is none: with three moves to
        // go, a mate gone, not one out of sight. The moves after it are in a study already lost.
        val moves = shuffle(ending, 12)
        val readings = listOf(redMate(6), red(-200), redMate(5), red(300), redMate(4)) + List(8) { red(300) }
        // Red took four and a half minutes over its six moves.
        val card = score(ending, moves, readings, studyMoves = 6, playerMillis = 270_000L)
        val lost = combine(100.0, 100.0, 0.0)
        assertEquals(45.8, lost, 0.05)
        assertEquals(3, card.movesIn(Axis.ENDGAME))
        assertEquals(lost, card[Axis.ENDGAME]!!, 1e-9)
        // Three scored moves would be split into thirds in a game. A study's are not.
        assertEquals(0, card.movesIn(Axis.OPENING))
        assertEquals(0, card.movesIn(Axis.MIDDLEGAME))
        assertEquals(lost, card[Axis.OPENING]!!, 1e-9)
        assertEquals(lost, card[Axis.MIDDLEGAME]!!, 1e-9)
        // 速度 is of all six moves red made, the three after the study was lost among them: 45
        // seconds a move.
        assertEquals(6, card.movesIn(Axis.SPEED))
        assertEquals(50.0, card[Axis.SPEED]!!, 1e-9)
        // The engine's move found in two positions of three.
        assertEquals(3, card.movesIn(Axis.SKILL))
        assertEquals(100.0, card[Axis.SKILL]!!, 1e-9)
        assertEquals(lost, card.total!!, 1e-9)
        assertEquals(0, card.mistakes)
        assertEquals(1, card.blunders)
        assertEquals(2, card.good)
    }

    @Test
    fun anAxisWithNoMoveOfItsOwnStandsAtTheTotal() {
        // Two rounds from the usual start, too few to split into thirds, and no engine's move
        // known. Red's first move gives away fifty centipawns, its second nothing.
        val moves = shuffle(initial, 4)
        val card = score(initial, moves, levelBut(50, 0), best = List(5) { null })
        val total = combine(accuracy(0, -50), 100.0)
        assertEquals(56.32, total, 0.005)
        assertEquals(total, card.total!!, 1e-9)
        assertEquals(2, card.movesIn(Axis.OPENING))
        assertEquals(total, card[Axis.OPENING]!!, 1e-9)
        // No time is known either, so 速度 stands at the total with the phases not reached and 技巧.
        for (axis in listOf(Axis.MIDDLEGAME, Axis.ENDGAME, Axis.SPEED, Axis.SKILL)) {
            assertEquals("$axis", 0, card.movesIn(axis))
            assertEquals("$axis", total, card[axis]!!, 1e-9)
        }
        // Five corners, none of them missing.
        assertTrue(card.scores.all { it != null })
        // With the time known, a minute and a half for the two moves, 速度 has its own score.
        val timed = score(initial, moves, levelBut(50, 0), best = List(5) { null }, playerMillis = 90_000L)
        assertEquals(listOf(2, 0, 0, 2, 0), timed.moves)
        assertEquals(50.0, timed[Axis.SPEED]!!, 1e-9)
        assertEquals(total, timed.total!!, 1e-9)
        // With a third round every phase has a move, and 速度 and 技巧 alone stand at the total.
        val longer = score(initial, shuffle(initial, 6), levelBut(50, 0, 0), best = List(7) { null })
        assertEquals(listOf(1, 1, 1, 0, 0), longer.moves)
        assertEquals(longer.total!!, longer[Axis.SPEED]!!, 1e-9)
        assertEquals(longer.total!!, longer[Axis.SKILL]!!, 1e-9)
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
        // 炮二平五 马8进7 马二进三 车9平8, then 车一平二 into a drop of 200 centipawns.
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
        // Red took a minute over its three moves.
        val card = score(initial, moves, readings, best, verdicts, playerMillis = 60_000L)
        // Two moves gain a little on the shallow reading, and make up for nothing of what the
        // third gives away, which is far more than a confirmed mistake has to.
        assertEquals(3, scored(card))
        val slip = accuracy(35, -165)
        assertTrue("slip $slip", slip < 1.0)
        assertEquals(combine(100.0, 100.0, slip), card.total!!, 1e-9)
        assertEquals(45.97, card.total!!, 0.01)
        // Three moves, one to a phase; 速度 is of the three at 20 seconds each, and 技巧 has the
        // engine's move in two positions of three.
        assertEquals(100.0, card[Axis.OPENING]!!, 1e-9)
        assertEquals(100.0, card[Axis.MIDDLEGAME]!!, 1e-9)
        assertEquals(combine(slip), card[Axis.ENDGAME]!!, 1e-9)
        assertEquals(73.49, card[Axis.SPEED]!!, 0.005)
        assertEquals(listOf(1, 1, 1, 3, 3), card.moves)
        assertEquals(100.0, card[Axis.SKILL]!!, 1e-9)
        // 炮二平五 was the engine's move; 马二进三 was not; the rook move cost too much.
        assertEquals(1, card.good)
        assertEquals(1, card.mistakes)
        assertEquals(0, card.blunders)
    }

    // The rule's numbers were set on the readings below (review_calibration.json): 39 games in
    // which red was a model of a player, each reviewed as the app reviews a game (Pikafish and
    // the network the app ships, every position at depth 8, the moves that looked like mistakes
    // again at depth 12). A game's "cp" is red's reading of every position as
    // WeakPlay.comparable has it, and red moved first. Its "kind" is how red and black played:
    // - random: red moved at random, black was the engine at depth 10;
    // - weakopp-random: red moved at random, black played as the 新手 level does (WeakPlay at
    //   depth 4 with six candidates and a spread of 100);
    // - club: red picked as WeakPlay does at depth 5 (six candidates, a spread of 60), with 6%
    //   of its moves at random; black was the engine at depth 10;
    // - blunder1: red gave 250 centipawns or more away with one early move and otherwise picked
    //   among the engine's best three at depth 8; black was the engine at depth 10;
    // - engine: both sides were the engine at depth 10.
    private class Simulated(val kind: String, val readings: List<Int>)

    private val simulated: List<Simulated> by lazy {
        val games = JSONArray(javaClass.getResourceAsStream("/review_calibration.json")!!.bufferedReader().readText())
        List(games.length()) { g ->
            val game = games.getJSONObject(g)
            assertEquals("w", game.getString("side"))
            val cp = game.getJSONArray("cp")
            Simulated(game.getString("kind"), List(cp.length()) { cp.getInt(it) })
        }
    }

    /**
     * The accuracies of one side's moves in a simulated game, as score() takes them: the
     * mover's own reading before the move and after it, red's from the even positions and
     * black's from the odd ones. No deeper verdicts.
     */
    private fun accuracies(game: Simulated, player: PieceColor): List<Double> {
        val side = if (player == PieceColor.RED) 1 else -1
        val first = if (player == PieceColor.RED) 0 else 1
        return (first until game.readings.size - 1 step 2).mapNotNull { i ->
            ReviewScore.accuracy(side * game.readings[i], side * game.readings[i + 1])
        }
    }

    /** The total of a simulated game for one side. */
    private fun total(game: Simulated, player: PieceColor) = ReviewScore.combine(accuracies(game, player))!!

    private fun totals(kind: String, player: PieceColor = PieceColor.RED) =
        simulated.filter { it.kind == kind }.map { total(it, player) }

    @Test
    fun movesMadeAtRandomScoreLow() {
        assertEquals(12, totals("random").size)
        assertEquals(6, totals("weakopp-random").size)
        for (kind in listOf("random", "weakopp-random")) {
            val totals = totals(kind)
            assertTrue("$kind mean ${totals.average()}", totals.average() <= 45.0)
            assertTrue("$kind highest ${totals.max()}", totals.all { it <= 60.0 })
        }
    }

    @Test
    fun aClubPlayerScoresInTheMiddleAndOneBlunderLeavesAGoodScore() {
        val club = totals("club")
        assertEquals(10, club.size)
        assertTrue("club mean ${club.average()}", club.average() in 55.0..80.0)
        val blunder = totals("blunder1")
        assertEquals(6, blunder.size)
        assertTrue("blunder1 mean ${blunder.average()}", blunder.average() in 70.0..92.0)
    }

    @Test
    fun theEngineScoresNearFullMarks() {
        val engine = totals("engine")
        assertEquals(5, engine.size)
        assertTrue("engine lowest ${engine.min()}", engine.all { it >= 95.0 })
        // The engine at depth 10 as black, winning against the random mover and the club player.
        for (kind in listOf("random", "club")) {
            val black = totals(kind, PieceColor.BLACK)
            assertTrue("black in $kind lowest ${black.min()}", black.all { it >= 85.0 })
            assertTrue("black in $kind mean ${black.average()}", black.average() >= 95.0)
        }
    }

    @Test
    fun theSimulatedGamesScoreAsTheyDidWhenTheRuleWasSet() {
        // The lowest total, the mean and the highest of each kind, as the prototype of the rule
        // gave them, to a point.
        fun check(kind: String, player: PieceColor, lowest: Double, mean: Double, highest: Double) {
            val totals = totals(kind, player)
            val what = "$kind, $player"
            println(String.format(Locale.ROOT, "review calibration: %-22s %5.1f %5.1f %5.1f", what, totals.min(), totals.average(), totals.max()))
            assertEquals("$what lowest", lowest, totals.min(), 1.0)
            assertEquals("$what mean", mean, totals.average(), 1.0)
            assertEquals("$what highest", highest, totals.max(), 1.0)
        }
        check("random", PieceColor.RED, 25.0, 40.0, 54.0)
        check("weakopp-random", PieceColor.RED, 21.0, 35.0, 51.0)
        check("club", PieceColor.RED, 57.0, 68.0, 76.0)
        check("blunder1", PieceColor.RED, 73.0, 81.0, 90.0)
        check("engine", PieceColor.RED, 98.0, 99.0, 100.0)
        check("random", PieceColor.BLACK, 87.0, 98.0, 100.0)
        check("club", PieceColor.BLACK, 91.0, 97.0, 100.0)
    }

    @Test
    fun theCardOfASimulatedGameHasThatTotalAndEveryAxisItsOwnScore() {
        // The same readings through score(), on moves that stand in for the game's (the total
        // does not ask which axes a move counted in), with 20 seconds on the player's clock for
        // every move they made: the card's total is the one checked above, for either side, and
        // the time has no part in it. The moves are all played with every piece on the board,
        // and yet no axis is left to borrow the total.
        var withUnscored = 0
        for ((g, game) in simulated.withIndex()) {
            val plies = game.readings.size - 1
            val moves = shuffle(initial, plies)
            val readings = game.readings.map { cp ->
                when {
                    cp > 20000 -> redMate((30000 - cp) / 100)
                    cp < -20000 -> redMate(-(30000 + cp) / 100)
                    else -> red(cp)
                }
            }
            for (player in listOf(PieceColor.RED, PieceColor.BLACK)) {
                // Red moved first: all the moves the player made, scored or not.
                val made = if (player == PieceColor.RED) (plies + 1) / 2 else plies / 2
                val card = score(initial, moves, readings, player = player, playerMillis = 20_000L * made)
                val what = "game $g (${game.kind}), $player"
                assertEquals(what, total(game, player), card.total!!, 1e-9)
                val count = accuracies(game, player).size
                assertTrue(what, count >= 3)
                assertEquals(what, count, scored(card))
                // 速度 is of all the moves made, at 20 seconds each, however they were played.
                if (made > count) withUnscored++
                assertEquals(what, made, card.movesIn(Axis.SPEED))
                assertEquals(what, 73.49, card[Axis.SPEED]!!, 0.005)
                assertEquals(what, count, card.movesIn(Axis.SKILL))
                assertTrue("$what: ${card.moves}", card.moves.all { it > 0 })
                // With no time known the total is the same, and 速度 takes it.
                val untimed = score(initial, moves, readings, player = player)
                assertEquals(what, card.total!!, untimed.total!!, 0.0)
                assertEquals(what, 0, untimed.movesIn(Axis.SPEED))
                assertEquals(what, untimed.total!!, untimed[Axis.SPEED]!!, 0.0)
            }
        }
        // In more than half of these some of the player's moves were not scored: 速度 counted them.
        assertTrue("with moves not scored: $withUnscored", withUnscored >= 39)
    }
}

package com.yingwang.chinesechess.ai

import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.Fen
import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.PieceType
import kotlin.math.asinh
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The numbers on the review card (本局评测): five scores from 0 to 100 for how the player
 * played, a total, and how many good moves, mistakes and blunders they made.
 *
 * Only the player's own moves are scored, each with an accuracy from 100 (it gave nothing
 * away) down to 0 ([accuracy]), from the review's two readings of it in centipawns for the
 * player: of the position before the move, and of the position after it. Past [WON] the game
 * is won and more is no better, so a reading counts as that at most, a mate for the player
 * too. A mate against the player counts as it reads, far below any material: walking into one
 * from a position still playable, or merely bad, costs everything.
 *
 * What the move gave away is the drop between the two readings on [value], not on the share
 * of the game the evaluation bar shows ([Review.share]). The share curve flattens once a side
 * is behind, so everything thrown away after that would cost nothing. And a move played at
 * random gives away only 50 to 130 centipawns by the engine's reading, a few percent of the
 * game on that curve, which the mean over a game thinned out further: scored on it, moves
 * made at random came to about 80. [value] is linear near level play and logarithmic far from
 * it, so a move that hangs a piece still costs when the player is already behind, yet a
 * wobble in a won game costs little. The first [SLACK] of a drop is not counted, being what
 * two shallow searches may disagree by. A move that seems to gain scores 100, as any move
 * does that gave nothing away, and makes up for nothing another move lost. Past the slack the
 * accuracy falls to 1/e of itself for every [FALL] given away: from a level position a move
 * that loses 15 centipawns scores 82, 30 scores 54, 50 (a pawn) scores 31 and 340 (a horse)
 * under 1.
 *
 * A move the deeper search confirmed as a mistake scores [MISTAKE_CAP] at most, and a blunder
 * [BLUNDER_CAP], whatever the shallow readings make of it: the deeper search outranks them.
 *
 * A move is not scored when the game was won before it and is still won after it (both
 * readings at [WON]), or was dead lost before it and is still dead lost after it (both at
 * -[LOST] or under, a mate against the player among them): nothing played there shows how the
 * player plays, and in a long game such moves would crowd out the ones that decided it. A
 * move that throws a won game away is scored as usual, and so is one that walks into a mate.
 * A mate in 3 played as a mate in 5 is won before and after, and is not scored.
 *
 * The total, and the score of a phase of the game, is the accuracies of its moves put together
 * ([combine]): halfway between their plain mean and their harmonic mean. In the plain mean a
 * few moves that threw the game away are lost among the many that did not; the harmonic mean
 * leans towards the worst of them. An accuracy counts as [FLOOR] at least in the harmonic
 * mean, so that one move at 0 does not take the whole score there.
 *
 * The numbers above ([WON], [LOST], [SCALE], [SLACK], [FALL], [FLOOR]) were set on 39
 * simulated games, reviewed as the app reviews a game: the same engine at the same depths
 * (2026-12-06; ReviewScoreTest keeps their readings and checks these totals). A player moving
 * at random scores 21 to 54, 39 on average, where the rule before this one gave 55 to 82. One
 * who picks among the engine's best few moves at a shallow depth, with a careless move now
 * and then, scores 57 to 76; one who gives a piece away once and plays well otherwise, 73 to
 * 90; the engine itself, 98 to 100.
 *
 * An endgame study is judged by its goal instead, the mate within the moves it gives
 * ([score]'s studyMoves), and not by the readings: every study is a forced mate, decided from
 * its first move, and the review's searches, which do not see a long mate and read a
 * sacrifice on the way to it as a loss, would charge correct moves for their own misreadings.
 * Its moves score 100 up to the one that lost it (none, in a study solved: every move of it
 * kept the mate in time), which scores 0 and is its one 败着; the moves after it, in a study
 * already lost, are not scored. See [lostAt]. 技巧 is worked out from those moves as it is in a
 * game; the move that lost the study counts for it as one where the engine's move was not
 * found, whatever was played. 速度 is from the time and the moves made, as it is in a game.
 *
 * The five axes. 开局, 中局, 残局 and 技巧 are from the player's own scored moves, 速度 from the
 * time the player took over all their moves:
 * - 开局, 中局, 残局 split the moves by the position each was played from, and each is the
 *   accuracies of its moves put together. 残局 once the attacking force on the board, both
 *   sides together, is down to [ENDGAME_FORCE] (a chariot counts two, a horse or a cannon one;
 *   the start has sixteen), half of what the game began with; otherwise 开局 in the first
 *   [OPENING_ROUNDS] rounds of a game from the usual start, and 中局 after them. Not every game
 *   has all three that way, so a phase left with no move takes a third of the scored moves, by
 *   the order they were played in ([phases]): a game that ended before an endgame was reached
 *   has its last third as its ending, one from a set position its first third as its opening,
 *   and one with neither of those and no middlegame the third between them. A move still
 *   counts in exactly one phase.
 * - 速度: how fast the player moved ([speed]). The time their side used in the game, divided by
 *   the number of moves they made, scored or not, is the average time a move, and the score
 *   is 100 halved for every [SPEED_HALF] seconds of it: 5 seconds a move gives about 93, 10
 *   gives 86, 20 gives 73, 30 gives 63 and 60 gives 40. It says how fast the moves were made
 *   and nothing of how good they were, and it does not enter the total.
 * - 技巧: how often the move played was the engine's first choice ([skill]), among the scored
 *   moves played from a position that had more than one legal move and where the engine's move
 *   is known. [SKILL_FULL] of them is full marks: on simulated games a stronger engine's own
 *   moves are the review's first choice only 55 to 66 times in 100, so six in ten scores 100,
 *   and so does more. Moves made at random are its first choice about 5 times in 100.
 * An axis that still has no score of its own takes the total as its score, so the card always
 * draws five corners and never a line: a phase not reached in a game with fewer than three
 * scored moves, which is not split into thirds; 开局 and 中局 in a study, which keeps the phases
 * its positions have; 技巧 when no position counted for it; 速度 when the time the player used
 * is not known. How many moves an axis has of its own is in [Card.moves], and the card draws a
 * borrowed number in a quieter colour. When no move was scored at all there is no total to
 * take and the card has no score at all, 速度 included: one corner alone would be a line. The
 * total is not the mean of the axes:
 * it puts together the accuracies of all the scored moves, each move once, and 速度 has no part
 * in it.
 *
 * 失误 and 败着 are the moves the deeper search confirmed ([Review.Verdict.MISTAKE] and
 * [Review.Verdict.BLUNDER]), the ones the review marks on its graph. A study, whose moves are
 * not judged by the readings, has one at most: the move that lost it, a 败着, and the review
 * marks that one alone ([Card.judged]). A 好棋 is the engine's own move played in a position
 * that asked something: not decided (the player's share not within [DECIDED] of 0 or of 1; in
 * a study, before the move that lost it), with more than one legal move, and not taking back
 * on the square where a piece was just taken; outside a study it must also cost under
 * [GOOD_COST] of the game ([Review.cost]: the engine's move should cost nothing; more means
 * the two searches disagree about it).
 *
 * A move played as a hint said is scored like any other: the card does not ask where a move
 * came from.
 */
object ReviewScore {
    enum class Axis { OPENING, MIDDLEGAME, ENDGAME, SPEED, SKILL }

    /** Rounds of a game from the usual start that are its opening. */
    const val OPENING_ROUNDS = 10

    /** Attacking force ([force]) at or under which a position is an endgame; the start has 16. */
    const val ENDGAME_FORCE = 8

    /**
     * The share of the positions counted for 技巧 in which the engine's first choice was played
     * that scores 100 ([skill]).
     */
    const val SKILL_FULL = 0.6

    /**
     * The average time a move, in seconds, that halves 速度 ([speed]): 45 seconds a move scores
     * 50, and 90 scores 25.
     */
    const val SPEED_HALF = 45.0

    /** A share this close to 0 or 1 is a decided game (about 1050 centipawns): no 好棋 there. */
    const val DECIDED = 0.02

    /** The most of the game ([Review.cost]) a move may cost and still be a good move. */
    const val GOOD_COST = 0.02

    /** Centipawns for the mover from which the game is won: a reading counts as this at most. */
    const val WON = 1000

    /** Centipawns against the mover from which the game is dead lost. */
    const val LOST = 2000

    /** Centipawns around which [value] turns from linear to logarithmic. */
    const val SCALE = 150.0

    /** What two shallow searches may disagree by, on [value]: a drop this small costs nothing. */
    const val SLACK = 8.0

    /** The drop on [value], past the [SLACK], that takes an accuracy to 1/e of itself. */
    const val FALL = 35.0

    /** The least an accuracy counts as in the harmonic mean of [combine]. */
    const val FLOOR = 10.0

    /** The most a move scores that the deeper search confirmed as a mistake. */
    const val MISTAKE_CAP = 50.0

    /** The most a move scores that the deeper search confirmed as a blunder. */
    const val BLUNDER_CAP = 20.0

    /**
     * Moves to a mate that every reading the review takes sees: its shallowest search goes
     * 8 plies (GameController's REVIEW_DEPTH), and a mate in 3 takes 5. A reading that shows
     * no mate this near has none; one further off it may simply not see yet.
     */
    const val SEEN_MATE = 3

    data class Card(
        /**
         * The score of each axis, in [Axis] order: its own, or the [total] where it has none of
         * its own ([moves] is 0 there); null where it has none of its own and no move was scored
         * at all, so that there is no total to take either.
         */
        val scores: List<Double?>,
        /**
         * How many of the player's moves each axis's own score is of, in [Axis] order: the moves
         * of a phase; for 速度 all the moves the player made, scored or not; for 技巧 the positions
         * counted. 0 where the axis has no score of its own.
         */
        val moves: List<Int>,
        /**
         * All the scored moves put together ([combine]), each once; null when none was scored.
         * 速度 has no part in it.
         */
        val total: Double?,
        val good: Int,
        val mistakes: Int,
        val blunders: Int,
        /**
         * The moves judged mistakes and blunders, by the position each was played from, for the
         * review to mark the moves the card counts: in a game the deeper search's verdicts as
         * they came; in a study the move that lost it, a blunder, and none in a study solved.
         * [mistakes] and [blunders] count the player's own among them.
         */
        val judged: Map<Int, Review.Verdict>
    ) {
        operator fun get(axis: Axis): Double? = scores[axis.ordinal]
        fun movesIn(axis: Axis): Int = moves[axis.ordinal]
    }

    /**
     * What [centipawns] are worth to the side they are for: the same near level play, and less
     * and less for each one more the further from it (150 is worth 132, 1000 worth 389), alike
     * on both sides of level.
     */
    fun value(centipawns: Int): Double = SCALE * asinh(centipawns / SCALE)

    /**
     * A move's accuracy, from 100 (it gave nothing away) down to 0, by the readings [before]
     * and [after] it, both in centipawns for its player (mates as [WeakPlay.comparable] has
     * them); null for a move that is not scored: one played in a game won, or dead lost,
     * before it and still so after it.
     */
    fun accuracy(before: Int, after: Int): Double? {
        val had = min(before, WON)
        val kept = min(after, WON)
        if (had == WON && kept == WON) return null
        if (had <= -LOST && kept <= -LOST) return null
        val gaveAway = max(0.0, value(had) - value(kept) - SLACK)
        return 100.0 * exp(-gaveAway / FALL)
    }

    /**
     * One score for the moves with these [accuracies]: halfway between their mean and their
     * harmonic mean, in which each counts as [FLOOR] at least; null when there are none. One
     * move at 0 among nine at 100 gives 71, and a move at 100 with one at 0 gives 34.
     */
    fun combine(accuracies: List<Double>): Double? {
        if (accuracies.isEmpty()) return null
        val harmonic = accuracies.size / accuracies.sumOf { 1.0 / max(it, FLOOR) }
        return (accuracies.average() + harmonic) / 2
    }

    /**
     * 速度 of a player who made [moves] moves in [millis] milliseconds of their own time: 100
     * halved for every [SPEED_HALF] seconds a move took on average, so 5 seconds a move gives
     * 92.6, 45 gives 50 and 90 gives 25; null when the time is not known (0 or less) or no move
     * was made.
     */
    fun speed(millis: Long, moves: Int): Double? {
        if (millis <= 0 || moves <= 0) return null
        val average = millis / 1000.0 / moves
        return 100.0 * 0.5.pow(average / SPEED_HALF)
    }

    /**
     * 技巧 when the engine's first choice was played in [found] of the [counted] positions: 100
     * for [SKILL_FULL] of them or more, and in proportion under that (three of five give 100,
     * one of five 33.3); null when none was counted.
     */
    fun skill(found: Int, counted: Int): Double? =
        if (counted == 0) null else min(100.0, 100.0 * found / counted / SKILL_FULL)

    /** Chariots count two, horses and cannons one, for both sides together. */
    fun force(position: Board): Int {
        val pieces = position.getAllPieces()
        return 2 * pieces.count { it.type == PieceType.CHARIOT } +
            pieces.count { it.type == PieceType.HORSE || it.type == PieceType.CANNON }
    }

    /** The phase of a move played in [round] from [position], in a game from the usual start or not. */
    fun phase(position: Board, round: Int, usualStart: Boolean): Axis = when {
        force(position) <= ENDGAME_FORCE -> Axis.ENDGAME
        usualStart && round <= OPENING_ROUNDS -> Axis.OPENING
        else -> Axis.MIDDLEGAME
    }

    /**
     * The phase each scored move of a game counts in, from the phase of the position each was
     * played from ([natural], by [phase], in the order played). A game that has moves in all
     * three phases keeps them. One with three scored moves or more that lacks a phase (it ended
     * before an endgame was reached, it went from the opening straight into an ending, it began
     * from a set position) is cut in three by the order played instead: move k of n, from 0, is
     * in the opening when 3k < n, in the endgame when 3k >= 2n, in the middlegame between them.
     * So its last third is its ending and its first its opening, every phase has a move, and
     * no opening move comes after a middlegame one. With fewer than three scored moves the
     * phases are left as they are. A study is not put through this ([score]).
     */
    fun phases(natural: List<Axis>): List<Axis> {
        val n = natural.size
        val complete = Axis.OPENING in natural && Axis.MIDDLEGAME in natural && Axis.ENDGAME in natural
        if (n < 3 || complete) return natural
        return List(n) { k ->
            when {
                3 * k < n -> Axis.OPENING
                3 * k >= 2 * n -> Axis.ENDGAME
                else -> Axis.MIDDLEGAME
            }
        }
    }

    /**
     * The card for [player]'s moves in the game played from [start] by [moves]. [redScores] are
     * the review's readings of each position, one more than there are moves, from red's side
     * (GameController.Analysis.evals, a side that has been mated reading as mated in one); a null
     * leaves the moves into and out of that position unscored, outside a study (whose moves are
     * not scored by them, see [lostAt]). [best] is the engine's move in each position, null where
     * it is not known (a position 技巧 does not count), and [verdicts] the moves the deeper search
     * confirmed, by the position each was played from. For an
     * endgame study [studyMoves] is the number of moves it gives the player to mate in, and
     * [lost] says the game's result went against the player (its winner is not the player: they
     * checked or chased perpetually, or it was drawn by repetition), which neither the board nor
     * the moves left to play would show. Only a study uses it. [playerMillis] is the time the
     * player's side has used in the game, in milliseconds (GameController.clockTime), which 速度
     * is worked out from with the number of moves the player made; null when it is not known,
     * and 速度 then has no score of its own. It changes nothing else on the card.
     */
    fun score(
        start: Board,
        moves: List<Move>,
        redScores: List<PikafishEngine.Score?>,
        best: List<Move?>,
        verdicts: Map<Int, Review.Verdict>,
        player: PieceColor,
        studyMoves: Int? = null,
        lost: Boolean = false,
        playerMillis: Long? = null
    ): Card {
        val usualStart = Fen.format(start) == Fen.format(Board.createInitialBoard())
        // The player's scored moves in the order played: the accuracy of each, and the phase of
        // the position it was played from.
        val accuracies = mutableListOf<Double>()
        val natural = mutableListOf<Axis>()
        // 技巧: the positions counted, and those the engine's move was played in.
        var counted = 0
        var found = 0
        // 速度: all the moves the player made, scored or not.
        var made = 0
        var good = 0
        val lostAt = studyMoves?.let { lostAt(start, moves, redScores, player, it, lost) }
        val position = start.copy()
        for ((i, move) in moves.withIndex()) {
            val mover = position.currentPlayer
            if (move.piece.color == player) {
                made++
                val before = redScores.getOrNull(i)?.let { forSide(it, mover) }
                val after = redScores.getOrNull(i + 1)?.let { forSide(it, mover.opposite()) }
                val known = best.getOrNull(i)
                val engines = known != null && known.from == move.from && known.to == move.to
                val choice = position.getAllLegalMoves().size > 1
                val asked = engines && choice && !retakes(moves, i)
                fun count(accuracy: Double, kept: Boolean = true) {
                    accuracies += accuracy
                    natural += phase(position, i / 2 + 1, usualStart)
                    if (choice && known != null) {
                        counted++
                        if (engines && kept) found++
                    }
                }
                if (studyMoves != null) {
                    // Up to the move that lost it, if one did: that one scores nothing, and did
                    // not find the engine's move whatever it was; the ones before it in full.
                    if (lostAt == null || i <= lostAt) {
                        val slip = i == lostAt
                        count(if (slip) 0.0 else 100.0, kept = !slip)
                        if (!slip && asked) good++
                    }
                } else if (before != null && after != null) {
                    val held = Review.share(before)
                    // The reading after the move is the opponent's: the player's is its opposite.
                    val read = accuracy(WeakPlay.comparable(before), -WeakPlay.comparable(after))
                    val cap = when (verdicts[i]) {
                        Review.Verdict.MISTAKE -> MISTAKE_CAP
                        Review.Verdict.BLUNDER -> BLUNDER_CAP
                        else -> 100.0
                    }
                    if (read != null) count(min(read, cap))
                    if (asked && held > DECIDED && held < 1 - DECIDED && Review.cost(before, after) < GOOD_COST) good++
                }
            }
            position.makeMoveInPlace(move)
        }
        // A study keeps the phases its positions have.
        val phases = if (studyMoves == null) phases(natural) else natural
        // No speed either in a game with no move scored: one corner alone would be a line.
        val pace = playerMillis?.takeIf { accuracies.isNotEmpty() }?.let { speed(it, made) }
        // Each axis's own score, and how many moves it is of.
        val own = Axis.values().map { axis ->
            when (axis) {
                Axis.SPEED -> pace to (if (pace != null) made else 0)
                Axis.SKILL -> skill(found, counted) to counted
                else -> accuracies.filterIndexed { k, _ -> phases[k] == axis }.let { combine(it) to it.size }
            }
        }
        // A study is not judged by the share the deeper search judged its moves by.
        val judged = if (studyMoves == null) verdicts else listOfNotNull(lostAt).associateWith { Review.Verdict.BLUNDER }
        fun confirmed(verdict: Review.Verdict) = judged.count { (i, v) ->
            v == verdict && moves.getOrNull(i)?.piece?.color == player
        }
        val total = combine(accuracies)
        return Card(
            // An axis with no score of its own stands at the total: five corners, whatever was played.
            scores = own.map { (score, _) -> score ?: total },
            moves = own.map { (_, of) -> of },
            total = total,
            good = good,
            mistakes = confirmed(Review.Verdict.MISTAKE),
            blunders = confirmed(Review.Verdict.BLUNDER),
            judged = judged
        )
    }

    /**
     * The move that lost a study of [studyMoves] moves for [player] to mate in, by the
     * readings ([score]'s): null when none did, as in a study solved, where every move kept the
     * mate in time, whatever a reading made of it.
     *
     * A move lost the study when the mate in the moves left was known to be there before it
     * (as it is at the start, and again wherever a reading shows it) and the reading after it
     * has the mate gone ([gone]). A study lost with no such move found (its moves ran out, the player was mated, or
     * its result went against them, [lost]: a perpetual check loses with the mate perhaps still
     * on the board) was lost on the player's own last move: the mate was still not there when
     * it was played.
     */
    private fun lostAt(
        start: Board,
        moves: List<Move>,
        redScores: List<PikafishEngine.Score?>,
        player: PieceColor,
        studyMoves: Int,
        lost: Boolean
    ): Int? {
        val end = start.copy().also { board -> moves.forEach { board.makeMoveInPlace(it) } }
        val over = end.getAllLegalMoves().isEmpty()
        if (over && moves.lastOrNull()?.piece?.color == player) return null
        var played = 0
        var inTime = true
        val position = start.copy()
        for ((i, move) in moves.withIndex()) {
            val mover = position.currentPlayer
            position.makeMoveInPlace(move)
            if (move.piece.color != player) continue
            val left = studyMoves - played++
            val before = redScores.getOrNull(i)?.let { forSide(it, mover) }
            val after = redScores.getOrNull(i + 1)?.let { forSide(it, mover.opposite()) }
            if (before?.mate?.let { it in 1..left } == true) inTime = true
            if (inTime && after != null && gone(after, left)) return i
            inTime = after?.mate?.let { it < 0 && -it <= left - 1 } == true
        }
        val failed = lost || over || played >= studyMoves
        return if (failed) moves.indices.lastOrNull { moves[it].piece.color == player } else null
    }

    /**
     * Whether the reading [after] a move of a study, from the opponent's side, has the study's
     * mate gone, with [left] of its moves to go before the move: the opponent mates; or, with
     * so few to go that a mate in time is in sight of any reading ([SEEN_MATE]), it shows none
     * in time. With more to go, a reading that shows no mate, or a slower one, may only not see
     * the mate yet: a long study's mate is beyond the review's searches at first, and a
     * sacrifice on the way to it reads as a loss.
     */
    private fun gone(after: PikafishEngine.Score, left: Int): Boolean {
        val mate = after.mate
        return when {
            mate != null && mate > 0 -> true
            left - 1 > SEEN_MATE -> false
            else -> mate == null || -mate > left - 1
        }
    }

    /** A red-side reading as [side] sees it. */
    private fun forSide(red: PikafishEngine.Score, side: PieceColor): PikafishEngine.Score =
        if (side == PieceColor.RED) red else PikafishEngine.Score(cp = red.cp?.let { -it }, mate = red.mate?.let { -it })

    /** Move [i] takes on the square where the move before it took a piece: the obvious reply. */
    private fun retakes(moves: List<Move>, i: Int): Boolean {
        val previous = moves.getOrNull(i - 1) ?: return false
        return moves[i].capturedPiece != null && previous.capturedPiece != null && previous.to == moves[i].to
    }
}

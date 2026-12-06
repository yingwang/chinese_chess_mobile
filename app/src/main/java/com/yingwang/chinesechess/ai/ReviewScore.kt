package com.yingwang.chinesechess.ai

import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.Fen
import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.PieceType
import kotlin.math.max
import kotlin.math.pow

/**
 * The numbers on the review card (本局评测): five scores from 0 to 100 for how the player
 * played, their total, and how many good moves, mistakes and blunders they made.
 *
 * Only the player's own moves are scored, each by what it cost them ([Review.cost]): the share
 * of the game they held before it less the share they held after it. The two readings come
 * from separate shallow searches, good to a few percent either way, so a move may seem to
 * gain; such a gain counts down to [NOISE] at most, and evens out what the axis's other
 * misread moves cost before the axis's average is held at zero. Clamping each move at zero
 * instead would keep the misreadings that cost and drop the ones that gain, and the engine's
 * own moves would score some ten points short of 100, more in sharp middlegames than in quiet
 * endings. A move the deeper search confirmed as a mistake or a blunder is no misreading: it
 * counts in full, and nothing evens it out.
 *
 * A move is not scored when the game was decided before it (the player's share under
 * [DECIDED] or over 1 - [DECIDED], about ten pawns either way) and is still decided the same
 * way after it: on the share curve nothing played there costs anything, so in a long lost
 * game such moves would pull every score up to 100. A move that throws a won game away is
 * scored as usual. Mates sit at the ends of the same curve, so a mate missed or walked into
 * costs at most the whole game, never more, and a mate in 3 played as a mate in 5 costs
 * nothing.
 *
 * An endgame study is judged by its goal instead, the mate within the moves it gives
 * ([score]'s studyMoves), and not by the share: every study is a forced mate, decided from
 * its first move, and the review's searches, which do not see a long mate and read a
 * sacrifice on the way to it as a loss, would charge correct moves for their own misreadings.
 * Its moves cost nothing up to the one that lost it (none, in a study solved: every move of it
 * kept the mate in time), which costs at least [Review.BLUNDER] and is its one 败着; the moves
 * after it, in a study already lost, are not scored. See [lostAt]. The player of a study is the
 * one mating, so its moves count in 攻杀, and in 防守 only out of check.
 *
 * The five axes, each from the average cost of the moves that belong to it, put through [curve]:
 * - 开局, 中局, 残局 split the moves by the position each was played from. 残局 once the
 *   attacking force on the board, both sides together, is down to [ENDGAME_FORCE] (a chariot
 *   counts two, a horse or a cannon one; the start has sixteen), half of what the game began
 *   with; otherwise 开局 in the first [OPENING_ROUNDS] rounds of a game from the usual start,
 *   and 中局 after them. A game from a set position (an endgame study) has no opening.
 * - 防守: moves played from a worse position (the player's share under [WORSE], about a pawn
 *   down) or out of check.
 * - 攻杀: moves played from a better position (the share over [BETTER]): how well an
 *   advantage was kept and pressed home.
 * A move counts in one phase, and in 防守 or 攻杀 when it qualifies (both, out of check while
 * ahead). An axis no move counted in has no score (the card shows "—", not a number made up
 * for it), and is left out of the total, which is the plain mean of the axes that have one:
 * the ring is the average of the numbers around the radar.
 *
 * 失误 and 败着 are the moves the deeper search confirmed ([Review.Verdict.MISTAKE] and
 * [Review.Verdict.BLUNDER]), the ones the review marks on its graph. A study, whose moves are
 * not judged by the share, has one at most: the move that lost it, a 败着, and the review marks
 * that one alone ([Card.judged]). A 好棋 is the
 * engine's own move played in a position that asked something: not decided (in a study, before
 * the move that lost it), with more than one legal move, and not taking back on the square
 * where a piece was just taken; outside a study it must also cost under [GOOD_COST] (the
 * engine's move should cost nothing; more means the two searches disagree about it).
 *
 * A move played as a hint said (the hinted ones) is the engine's, not the player's: it is left
 * out of the card altogether, neither scored nor counted.
 */
object ReviewScore {
    enum class Axis { OPENING, MIDDLEGAME, ENDGAME, DEFENCE, ATTACK }

    /** Rounds of a game from the usual start that are its opening. */
    const val OPENING_ROUNDS = 10

    /** Attacking force ([force]) at or under which a position is an endgame; the start has 16. */
    const val ENDGAME_FORCE = 8

    /** A share under this before the move is a worse position (about 110 centipawns down). */
    const val WORSE = 0.40

    /** A share over this before the move is a better position. */
    const val BETTER = 0.60

    /** A share this close to 0 or 1 is a decided game (about 1050 centipawns). */
    const val DECIDED = 0.02

    /** The most a move may cost and still be a good move. */
    const val GOOD_COST = 0.02

    /**
     * The most one move may seem to gain, as a cost below zero: what the two shallow searches
     * may misread by. A larger swing (the search finding a mate one move late) counts as this.
     */
    const val NOISE = Review.INACCURACY

    /** Average cost per move that halves a score: a mistake's worth ([Review.MISTAKE]). */
    const val HALF_COST = Review.MISTAKE

    /**
     * Moves to a mate that every reading the review takes sees: its shallowest search goes
     * 8 plies (GameController's REVIEW_DEPTH), and a mate in 3 takes 5. A reading that shows
     * no mate this near has none; one further off it may simply not see yet.
     */
    const val SEEN_MATE = 3

    data class Card(
        /** The score of each axis, in [Axis] order; null where none of the player's moves counted. */
        val scores: List<Double?>,
        /** How many of the player's moves each axis averaged, in [Axis] order. */
        val moves: List<Int>,
        /** The mean of the scores there are; null when there is none. */
        val total: Double?,
        val good: Int,
        val mistakes: Int,
        val blunders: Int,
        /**
         * The moves judged mistakes and blunders, by the position each was played from, for the
         * review to mark the moves the card counts: in a game the deeper search's verdicts as
         * they came; in a study the move that lost it, a blunder, and none in a study solved.
         * [mistakes] and [blunders] count the player's own among them, the hinted ones aside.
         */
        val judged: Map<Int, Review.Verdict>
    ) {
        operator fun get(axis: Axis): Double? = scores[axis.ordinal]
        fun movesIn(axis: Axis): Int = moves[axis.ordinal]
    }

    /**
     * 100 for an average cost of nothing (or less: an average gain is held at zero), halved for
     * every [HALF_COST] of the game lost per move on average: 0.02 gives 87, 0.05 gives 71,
     * 0.10 gives 50, 0.25 gives 18.
     */
    fun curve(averageCost: Double): Double = 100.0 * 0.5.pow(max(0.0, averageCost) / HALF_COST)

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
     * The card for [player]'s moves in the game played from [start] by [moves]. [redScores] are
     * the review's readings of each position, one more than there are moves, from red's side
     * (GameController.Analysis.evals, a side that has been mated reading as mated in one); a null
     * leaves the moves into and out of that position unscored, outside a study (whose moves are
     * not scored by them, see [lostAt]). [best] is the engine's move in
     * each position, and [verdicts] the moves the deeper search confirmed, by the position each
     * was played from. [hinted] are the moves, by the same index, played as a hint said. For an
     * endgame study [studyMoves] is the number of moves it gives the player to mate in, and
     * [lost] says the game's result went against the player (its winner is not the player: they
     * checked or chased perpetually, or it was drawn by repetition), which neither the board nor
     * the moves left to play would show. Only a study uses it.
     */
    fun score(
        start: Board,
        moves: List<Move>,
        redScores: List<PikafishEngine.Score?>,
        best: List<Move?>,
        verdicts: Map<Int, Review.Verdict>,
        player: PieceColor,
        hinted: Set<Int> = emptySet(),
        studyMoves: Int? = null,
        lost: Boolean = false
    ): Card {
        val usualStart = Fen.format(start) == Fen.format(Board.createInitialBoard())
        // Per axis, what the moves cost that may be misread either way, and what those the
        // deeper search confirmed (or the one that lost a study) cost, which nothing evens out.
        val read = Axis.values().map { mutableListOf<Double>() }
        val firm = Axis.values().map { mutableListOf<Double>() }
        var good = 0
        val lostAt = studyMoves?.let { lostAt(start, moves, redScores, player, hinted, it, lost) }
        val position = start.copy()
        for ((i, move) in moves.withIndex()) {
            val mover = position.currentPlayer
            if (move.piece.color == player && i !in hinted) {
                val before = redScores.getOrNull(i)?.let { forSide(it, mover) }
                val after = redScores.getOrNull(i + 1)?.let { forSide(it, mover.opposite()) }
                val raw = if (before != null && after != null) Review.cost(before, after) else null
                val engines = best.getOrNull(i)?.let { it.from == move.from && it.to == move.to } == true &&
                    !retakes(moves, i) && position.getAllLegalMoves().size > 1
                fun count(cost: Double, confirmed: Boolean, defence: Boolean, attack: Boolean) {
                    val axes = if (confirmed) firm else read
                    axes[phase(position, i / 2 + 1, usualStart).ordinal] += cost
                    if (defence || position.isInCheck(mover)) axes[Axis.DEFENCE.ordinal] += cost
                    if (attack) axes[Axis.ATTACK.ordinal] += cost
                }
                if (studyMoves != null) {
                    // Up to the move that lost it, if one did: that one costs a blunder at least,
                    // the ones before it nothing. Its player is the one mating: 攻杀.
                    if (lostAt == null || i <= lostAt) {
                        val slip = i == lostAt
                        count(if (slip) max(raw ?: 0.0, Review.BLUNDER) else 0.0, slip, defence = false, attack = true)
                        if (!slip && engines) good++
                    }
                } else if (before != null && after != null && raw != null) {
                    val held = Review.share(before)
                    val kept = 1.0 - Review.share(after)
                    val decided = (held <= DECIDED && kept <= DECIDED) || (held >= 1 - DECIDED && kept >= 1 - DECIDED)
                    val confirmed = verdicts[i] == Review.Verdict.MISTAKE || verdicts[i] == Review.Verdict.BLUNDER
                    if (!decided) count(max(raw, -NOISE), confirmed, defence = held < WORSE, attack = held > BETTER)
                    if (engines && held > DECIDED && held < 1 - DECIDED && raw < GOOD_COST) good++
                }
            }
            position.makeMoveInPlace(move)
        }
        val scores = Axis.values().map { axis ->
            val misread = read[axis.ordinal]
            val confirmed = firm[axis.ordinal]
            val count = misread.size + confirmed.size
            if (count == 0) null else curve((max(0.0, misread.sum()) + confirmed.sum()) / count)
        }
        // A study is not judged by the share the deeper search judged its moves by.
        val judged = if (studyMoves == null) verdicts else listOfNotNull(lostAt).associateWith { Review.Verdict.BLUNDER }
        fun confirmed(verdict: Review.Verdict) = judged.count { (i, v) ->
            v == verdict && i !in hinted && moves.getOrNull(i)?.piece?.color == player
        }
        return Card(
            scores = scores,
            moves = Axis.values().map { read[it.ordinal].size + firm[it.ordinal].size },
            total = scores.filterNotNull().takeIf { it.isNotEmpty() }?.average(),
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
     * has the mate gone ([gone]). A move played as a hint said is the engine's and is passed
     * over. A study lost with no such move found (its moves ran out, the player was mated, or
     * its result went against them, [lost]: a perpetual check loses with the mate perhaps still
     * on the board) was lost on the player's own last move: the mate was still not there when
     * it was played.
     */
    private fun lostAt(
        start: Board,
        moves: List<Move>,
        redScores: List<PikafishEngine.Score?>,
        player: PieceColor,
        hinted: Set<Int>,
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
            if (inTime && i !in hinted && after != null && gone(after, left)) return i
            inTime = after?.mate?.let { it < 0 && -it <= left - 1 } == true
        }
        val failed = lost || over || played >= studyMoves
        return if (failed) moves.indices.lastOrNull { moves[it].piece.color == player && it !in hinted } else null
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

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
 * gain; such a gain counts down to [NOISE] at most, and an axis averages what its moves cost
 * and gained before its average is held at zero. Clamping each move at zero instead would
 * keep the misreadings that cost and drop the ones that gain, and the engine's own moves would
 * score some ten points short of 100, more in sharp middlegames than in quiet endings.
 *
 * A move is not scored when the game was decided before it (the player's share under
 * [DECIDED] or over 1 - [DECIDED], about ten pawns either way) and is still decided the same
 * way after it: on the share curve nothing played there costs anything, so in a long lost
 * game such moves would pull every score up to 100. A move that throws a won game away is
 * scored as usual. Mates sit at the ends of the same curve, so a mate missed or walked into
 * costs at most the whole game, never more, and a mate in 3 played as a mate in 5 costs
 * nothing.
 *
 * An endgame study is the exception: every one is a forced mate, decided from its first move,
 * and its goal is the mate within the moves it gives ([score]'s studyMoves). Its moves are
 * scored until the move that lets the mate go past the moves left, a 败着 that costs at least
 * [Review.BLUNDER]; the moves after it, in a study already lost, are not scored. See [slips].
 * The player of a study is the one mating, so its moves count in 攻杀, and in 防守 only out of
 * check, whatever a reading that does not yet see the mate makes of the position.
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
 * [Review.Verdict.BLUNDER]), the ones the review marks on its graph, and in a study the move
 * that lost it. A 好棋 is the engine's own move played in a position that asked something: not
 * decided (in a study, not yet lost), with more than one legal move, not taking back on the
 * square where a piece was just taken, and costing under [GOOD_COST] (the engine's move should
 * cost nothing; more means the two searches disagree about it).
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

    data class Card(
        /** The score of each axis, in [Axis] order; null where none of the player's moves counted. */
        val scores: List<Double?>,
        /** How many of the player's moves each axis averaged, in [Axis] order. */
        val moves: List<Int>,
        /** The mean of the scores there are; null when there is none. */
        val total: Double?,
        val good: Int,
        val mistakes: Int,
        val blunders: Int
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
     * leaves the moves into and out of that position unscored. [best] is the engine's move in
     * each position, and [verdicts] the moves the deeper search confirmed, by the position each
     * was played from. [hinted] are the moves, by the same index, played as a hint said. For an
     * endgame study [studyMoves] is the number of moves it gives the player to mate in.
     */
    fun score(
        start: Board,
        moves: List<Move>,
        redScores: List<PikafishEngine.Score?>,
        best: List<Move?>,
        verdicts: Map<Int, Review.Verdict>,
        player: PieceColor,
        hinted: Set<Int> = emptySet(),
        studyMoves: Int? = null
    ): Card {
        val usualStart = Fen.format(start) == Fen.format(Board.createInitialBoard())
        val costs = Axis.values().map { mutableListOf<Double>() }
        var good = 0
        val outcome = studyMoves?.let { outcome(start, moves, player, it) }
        val lastMove = moves.indexOfLast { it.piece.color == player }
        // In a study: the player's moves so far, whether the mate in the moves left was known
        // to be there before the next one (as it is at the start), and the move that lost it.
        var played = 0
        var inTime = true
        var lostAt: Int? = null
        val position = start.copy()
        for ((i, move) in moves.withIndex()) {
            val mover = position.currentPlayer
            if (move.piece.color != player) {
                position.makeMoveInPlace(move)
                continue
            }
            val before = redScores.getOrNull(i)?.let { forSide(it, mover) }
            val after = redScores.getOrNull(i + 1)?.let { forSide(it, mover.opposite()) }
            val own = i !in hinted
            // A study still to play for: judged by its goal, not by the share.
            val study = studyMoves != null && lostAt == null
            if (studyMoves != null && outcome != null && lostAt == null) {
                val left = studyMoves - played
                if (before?.mate?.let { it in 1..left } == true) inTime = true
                val mates = position.copy().also { it.makeMoveInPlace(move) }.getAllLegalMoves().isEmpty()
                if (!mates && slips(outcome, left, inTime, before, after, last = i == lastMove)) lostAt = i
                inTime = mates || after?.mate?.let { it < 0 && -it <= left - 1 } == true
            }
            played++
            if (own && before != null && after != null && (studyMoves == null || study)) {
                val held = Review.share(before)
                val kept = 1.0 - Review.share(after)
                val raw = Review.cost(before, after)
                val slip = lostAt == i
                val cost = if (slip) max(raw, Review.BLUNDER) else max(raw, -NOISE)
                val decided = !study &&
                    ((held <= DECIDED && kept <= DECIDED) || (held >= 1 - DECIDED && kept >= 1 - DECIDED))
                if (!decided) {
                    // A study's player is the one mating, whatever a reading short of the mate says.
                    costs[phase(position, i / 2 + 1, usualStart).ordinal] += cost
                    if ((!study && held < WORSE) || position.isInCheck(mover)) costs[Axis.DEFENCE.ordinal] += cost
                    if (study || held > BETTER) costs[Axis.ATTACK.ordinal] += cost
                }
                val engine = best.getOrNull(i)
                val asked = if (study) !slip else held > DECIDED && held < 1 - DECIDED
                if (engine != null && engine.from == move.from && engine.to == move.to &&
                    asked && raw < GOOD_COST && !retakes(moves, i) && position.getAllLegalMoves().size > 1
                ) good++
            }
            position.makeMoveInPlace(move)
        }
        val scores = costs.map { if (it.isEmpty()) null else curve(it.average()) }
        // The move that lost a study is a 败着 whatever the deeper search made of it.
        val judged = verdicts + listOfNotNull(lostAt).associateWith { Review.Verdict.BLUNDER }
        fun confirmed(verdict: Review.Verdict) = judged.count { (i, v) ->
            v == verdict && i !in hinted && moves.getOrNull(i)?.piece?.color == player
        }
        return Card(
            scores = scores,
            moves = costs.map { it.size },
            total = scores.filterNotNull().takeIf { it.isNotEmpty() }?.average(),
            good = good,
            mistakes = confirmed(Review.Verdict.MISTAKE),
            blunders = confirmed(Review.Verdict.BLUNDER)
        )
    }

    /** How a study went, by its moves: mated in time, out of moves without mate, or neither yet. */
    private enum class Outcome { SOLVED, FAILED, OPEN }

    private fun outcome(start: Board, moves: List<Move>, player: PieceColor, studyMoves: Int): Outcome {
        val end = start.copy().also { board -> moves.forEach { board.makeMoveInPlace(it) } }
        return when {
            moves.lastOrNull()?.piece?.color == player && end.getAllLegalMoves().isEmpty() -> Outcome.SOLVED
            moves.count { it.piece.color == player } >= studyMoves -> Outcome.FAILED
            else -> Outcome.OPEN
        }
    }

    /**
     * Whether a move of a study, one that does not mate, with [left] of the study's moves to go
     * before it, is the one that lost it. Never in a study that was solved: every move of it
     * kept the mate in time, whatever a shallow reading made of it. Otherwise a move played
     * with the mate known to be in time ([inTime]) after which the reading ([after], from the
     * opponent's side) has it gone: a mate further off than the moves left, a mate the other
     * way, or, with no mate in sight, a mistake's worth of the game lost ([before] is the
     * player's reading). A failed study with no such move lost on its [last] one: the moves ran
     * out on it, the mate still not there. A reading that merely does not see a mate is no sign
     * of one gone: a long study's mate is beyond the review search at first.
     */
    private fun slips(
        outcome: Outcome,
        left: Int,
        inTime: Boolean,
        before: PikafishEngine.Score?,
        after: PikafishEngine.Score?,
        last: Boolean
    ): Boolean {
        if (outcome == Outcome.SOLVED) return false
        val gone = after != null && when (val mate = after.mate) {
            null -> before != null && Review.cost(before, after) >= Review.MISTAKE
            else -> mate >= 0 || -mate > left - 1
        }
        return (inTime && gone) || (outcome == Outcome.FAILED && (last || left <= 1))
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

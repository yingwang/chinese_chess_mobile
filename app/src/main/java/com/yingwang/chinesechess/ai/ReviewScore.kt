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

/**
 * The numbers on the review card (本局评测): five scores from 0 to 100 for how the player
 * played, their total, and how many good moves, mistakes and blunders they made.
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
 * A score is the accuracies of its moves put together ([combine]): halfway between their
 * plain mean and their harmonic mean. In the plain mean a few moves that threw the game away
 * are lost among the many that did not; the harmonic mean leans towards the worst of them. An
 * accuracy counts as [FLOOR] at least in the harmonic mean, so that one move at 0 does not
 * take the whole score there.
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
 * already lost, are not scored. See [lostAt]. The player of a study is the one mating, so its
 * moves count in 攻杀, and in 防守 only out of check.
 *
 * The five axes, each the accuracies of the moves that belong to it put together:
 * - 开局, 中局, 残局 split the moves by the position each was played from. 残局 once the
 *   attacking force on the board, both sides together, is down to [ENDGAME_FORCE] (a chariot
 *   counts two, a horse or a cannon one; the start has sixteen), half of what the game began
 *   with; otherwise 开局 in the first [OPENING_ROUNDS] rounds of a game from the usual start,
 *   and 中局 after them. A game from a set position (an endgame study) has no opening.
 * - 防守: moves played from a worse position (the player's share under [WORSE], about 110
 *   centipawns down) or out of check.
 * - 攻杀: moves played from a better position (the share over [BETTER]): how well an
 *   advantage was kept and pressed home.
 * A move counts in one phase, and in 防守 or 攻杀 when it qualifies (both, out of check while
 * ahead). An axis no move counted in (no endgame was reached, the player was never behind)
 * takes the total as its score, so the card always draws five corners and never a line; how
 * many moves an axis has of its own is in [Card.moves], and the card draws a borrowed number
 * in a quieter colour. The total is not the mean of the axes: it puts together the accuracies of all the
 * scored moves, each move once, whichever axes it counted in, so an axis that one good move
 * counted in weighs no more than that move.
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
    enum class Axis { OPENING, MIDDLEGAME, ENDGAME, DEFENCE, ATTACK }

    /** Rounds of a game from the usual start that are its opening. */
    const val OPENING_ROUNDS = 10

    /** Attacking force ([force]) at or under which a position is an endgame; the start has 16. */
    const val ENDGAME_FORCE = 8

    /** A share under this before the move is a worse position (about 110 centipawns down). */
    const val WORSE = 0.40

    /** A share over this before the move is a better position. */
    const val BETTER = 0.60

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
         * The score of each axis, in [Axis] order: of the moves that counted in it, or the
         * [total] where none did ([moves] is 0 there); null only when no move was scored at all.
         */
        val scores: List<Double?>,
        /** How many of the player's moves each axis put together, in [Axis] order. */
        val moves: List<Int>,
        /** All the scored moves put together ([combine]), each once; null when none was scored. */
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
     * was played from. For an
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
        studyMoves: Int? = null,
        lost: Boolean = false
    ): Card {
        val usualStart = Fen.format(start) == Fen.format(Board.createInitialBoard())
        // The accuracies of the scored moves: of all of them, each once, and of each axis's.
        val all = mutableListOf<Double>()
        val byAxis = Axis.values().map { mutableListOf<Double>() }
        var good = 0
        val lostAt = studyMoves?.let { lostAt(start, moves, redScores, player, it, lost) }
        val position = start.copy()
        for ((i, move) in moves.withIndex()) {
            val mover = position.currentPlayer
            if (move.piece.color == player) {
                val before = redScores.getOrNull(i)?.let { forSide(it, mover) }
                val after = redScores.getOrNull(i + 1)?.let { forSide(it, mover.opposite()) }
                val engines = best.getOrNull(i)?.let { it.from == move.from && it.to == move.to } == true &&
                    !retakes(moves, i) && position.getAllLegalMoves().size > 1
                fun count(accuracy: Double, defence: Boolean, attack: Boolean) {
                    all += accuracy
                    byAxis[phase(position, i / 2 + 1, usualStart).ordinal] += accuracy
                    if (defence || position.isInCheck(mover)) byAxis[Axis.DEFENCE.ordinal] += accuracy
                    if (attack) byAxis[Axis.ATTACK.ordinal] += accuracy
                }
                if (studyMoves != null) {
                    // Up to the move that lost it, if one did: that one scores nothing, the ones
                    // before it in full. Its player is the one mating: 攻杀.
                    if (lostAt == null || i <= lostAt) {
                        val slip = i == lostAt
                        count(if (slip) 0.0 else 100.0, defence = false, attack = true)
                        if (!slip && engines) good++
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
                    if (read != null) count(min(read, cap), defence = held < WORSE, attack = held > BETTER)
                    if (engines && held > DECIDED && held < 1 - DECIDED && Review.cost(before, after) < GOOD_COST) good++
                }
            }
            position.makeMoveInPlace(move)
        }
        // A study is not judged by the share the deeper search judged its moves by.
        val judged = if (studyMoves == null) verdicts else listOfNotNull(lostAt).associateWith { Review.Verdict.BLUNDER }
        fun confirmed(verdict: Review.Verdict) = judged.count { (i, v) ->
            v == verdict && moves.getOrNull(i)?.piece?.color == player
        }
        val total = combine(all)
        return Card(
            // An axis with no move of its own stands at the total: five corners, whatever was played.
            scores = byAxis.map { combine(it) ?: total },
            moves = byAxis.map { it.size },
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

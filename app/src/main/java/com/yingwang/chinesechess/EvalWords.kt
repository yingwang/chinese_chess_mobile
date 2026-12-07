package com.yingwang.chinesechess

import com.yingwang.chinesechess.model.PieceColor
import kotlin.math.abs

/**
 * How the position stands, in the words a player would say, for the label at the end of the
 * evaluation bar and the review panel's lines that used the same label: 均势, then 稍好, 占优, 大优
 * and 胜势 for the side ahead as the engine's reading grows, or a short mate by its moves. It used
 * to be the reading itself in pawns (红优 0.3), which read as a number rather than as chess. Once
 * the game is over they give its result instead ([result]), and the bar goes over to the winner
 * ([resultShare]). Apart from the activity, so the tests can check the thresholds.
 */
internal object EvalWords {
    /** Under this many centipawns either way the game is level: the opening position's +0.3 too. */
    const val EVEN_BELOW = 35
    /** From [EVEN_BELOW] up to this, slightly better (稍好). */
    const val SLIGHT_BELOW = 100
    /** From [SLIGHT_BELOW] up to this, better (占优). */
    const val BETTER_BELOW = 250
    /** From [BETTER_BELOW] up to this, much better (大优); from here on, winning (胜势). */
    const val MUCH_BELOW = 500

    /** A label: its string, and for a mate the moves to it, which the string takes (0 otherwise). */
    data class Words(val text: Int, val mateIn: Int = 0)

    /**
     * The words for a reading from red's side: [mateRed] moves to a mate (positive for red's),
     * named when it is no more than [mateLimit] (a longer one would give the game away) and
     * winning otherwise; else [cpRed] centipawns, level with neither.
     */
    fun of(cpRed: Int?, mateRed: Int?, mateLimit: Int): Words {
        mateRed?.let { mate ->
            return when {
                mate > 0 && mate <= mateLimit -> Words(R.string.eval_red_mates, mate)
                mate < 0 && -mate <= mateLimit -> Words(R.string.eval_black_mates, -mate)
                mate > 0 -> Words(R.string.eval_red_winning)
                else -> Words(R.string.eval_black_winning)
            }
        }
        val cp = cpRed ?: 0
        val red = cp > 0
        val size = abs(cp)
        return Words(
            when {
                size < EVEN_BELOW -> R.string.eval_even
                size < SLIGHT_BELOW -> if (red) R.string.eval_red_slight else R.string.eval_black_slight
                size < BETTER_BELOW -> if (red) R.string.eval_red_better else R.string.eval_black_better
                size < MUCH_BELOW -> if (red) R.string.eval_red_much else R.string.eval_black_much
                else -> if (red) R.string.eval_red_winning else R.string.eval_black_winning
            }
        )
    }

    /** A game's result for the bar: the side that won it, null for a draw. */
    data class Result(val winner: PieceColor?)

    /**
     * Whether the bar gives the game's result rather than a reading: the game is [over] and its
     * last position is the one on the board, not an earlier one stepped back to in a replay
     * ([replaying], at [index] of [length] moves).
     */
    fun showsResult(over: Boolean, replaying: Boolean, index: Int, length: Int): Boolean =
        over && (!replaying || index >= length)

    /**
     * The label once the game is over: 红方胜 or 黑方胜 for [winner], 和棋 for a draw. The last
     * reading was of the position before the move that ended it (红方一步杀 under a mate), and a
     * mated position is not read again.
     */
    fun result(winner: PieceColor?): Words = Words(
        when (winner) {
            PieceColor.RED -> R.string.eval_red_wins
            PieceColor.BLACK -> R.string.eval_black_wins
            null -> R.string.draw_short
        }
    )

    /** Red's share of the bar once the game is over: all of it for red's win, none for black's, half for a draw. */
    fun resultShare(winner: PieceColor?): Float = when (winner) {
        PieceColor.RED -> 1f
        PieceColor.BLACK -> 0f
        null -> 0.5f
    }

    /** Every label [of] and [result] can give with [mateLimit], so the label's place can be as wide as the widest. */
    fun all(mateLimit: Int): List<Words> = listOf(
        R.string.eval_red_wins, R.string.eval_black_wins, R.string.draw_short,
        R.string.eval_even,
        R.string.eval_red_slight, R.string.eval_black_slight,
        R.string.eval_red_better, R.string.eval_black_better,
        R.string.eval_red_much, R.string.eval_black_much,
        R.string.eval_red_winning, R.string.eval_black_winning
    ).map { Words(it) } + (1..mateLimit).flatMap { listOf(Words(R.string.eval_red_mates, it), Words(R.string.eval_black_mates, it)) }
}

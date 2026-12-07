package com.yingwang.chinesechess

import com.yingwang.chinesechess.GameController.GameResult
import com.yingwang.chinesechess.model.PieceColor.BLACK
import com.yingwang.chinesechess.model.PieceColor.RED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The evaluation bar's label is said in words (EvalWords): 均势 under 0.35 of a pawn either way,
 * then 稍好 to 1, 占优 to 2.5, 大优 to 5 and 胜势 beyond, for the side ahead; a mate the engine
 * sees within the limit by its moves, a longer one as 胜势. Once the game is over it gives the
 * result, and the bar is all the winner's.
 */
class EvalWordsTest {

    private fun words(cp: Int?, mate: Int? = null) = EvalWords.of(cp, mate, mateLimit = 3)

    @Test
    fun levelUnderAThirdOfAPawnEitherWay() {
        // The opening position reads about +0.3: level, as players would say.
        assertEquals(R.string.eval_even, words(30).text)
        assertEquals(R.string.eval_even, words(0).text)
        assertEquals(R.string.eval_even, words(34).text)
        assertEquals(R.string.eval_even, words(-34).text)
        // No reading at all is level too.
        assertEquals(R.string.eval_even, words(null).text)
    }

    @Test
    fun eachBandStartsAtItsThreshold() {
        assertEquals(R.string.eval_red_slight, words(35).text)
        assertEquals(R.string.eval_red_slight, words(99).text)
        assertEquals(R.string.eval_red_better, words(100).text)
        assertEquals(R.string.eval_red_better, words(249).text)
        assertEquals(R.string.eval_red_much, words(250).text)
        assertEquals(R.string.eval_red_much, words(499).text)
        assertEquals(R.string.eval_red_winning, words(500).text)
        assertEquals(R.string.eval_red_winning, words(3000).text)
    }

    @Test
    fun blackAheadIsSaidForBlack() {
        assertEquals(R.string.eval_black_slight, words(-35).text)
        assertEquals(R.string.eval_black_better, words(-100).text)
        assertEquals(R.string.eval_black_much, words(-250).text)
        assertEquals(R.string.eval_black_winning, words(-500).text)
    }

    @Test
    fun aShortMateByItsMovesALongOneAsWinning() {
        assertEquals(EvalWords.Words(R.string.eval_red_mates, 1), words(null, 1))
        assertEquals(EvalWords.Words(R.string.eval_red_mates, 3), words(null, 3))
        assertEquals(EvalWords.Words(R.string.eval_black_mates, 2), words(null, -2))
        assertEquals(EvalWords.Words(R.string.eval_red_winning), words(null, 4))
        assertEquals(EvalWords.Words(R.string.eval_black_winning), words(null, -9))
        // A mate outweighs whatever centipawns came with it.
        assertEquals(EvalWords.Words(R.string.eval_black_mates, 1), words(800, -1))
    }

    @Test
    fun everyLabelIsAmongAllSoItsPlaceFitsTheWidest() {
        val all = EvalWords.all(3).toSet()
        for (cp in -1200..1200 step 5) assertTrue("$cp", words(cp) in all)
        for (mate in listOf(-12, -3, -2, -1, 1, 2, 3, 12)) assertTrue("mate $mate", words(null, mate) in all)
        for (winner in listOf(RED, BLACK, null)) assertTrue("result $winner", EvalWords.result(winner) in all)
    }

    @Test
    fun aGameOverIsSaidByItsResultHoweverItEnded() {
        // The last reading before the mating move was a mate in one; the label then says who won.
        assertEquals(R.string.eval_red_mates, words(null, 1).text)
        assertEquals(R.string.eval_red_wins, EvalWords.result(GameResult.Checkmate(RED).winner).text)
        assertEquals(R.string.eval_black_wins, EvalWords.result(GameResult.Checkmate(BLACK).winner).text)
        // 困毙 loses for the side left without a move.
        assertEquals(R.string.eval_black_wins, EvalWords.result(GameResult.Stalemate(BLACK).winner).text)
        // Rulings on a repeated position: 长将 and 长捉 lose, a plain repetition is a draw.
        assertEquals(R.string.eval_red_wins, EvalWords.result(GameResult.PerpetualCheck(RED).winner).text)
        assertEquals(R.string.eval_black_wins, EvalWords.result(GameResult.PerpetualChase(BLACK).winner).text)
        assertEquals(R.string.draw_short, EvalWords.result(GameResult.RepetitionDraw.winner).text)
        // A resignation is the other side's win.
        assertEquals(R.string.eval_red_wins, EvalWords.result(GameResult.Resignation(RED).winner).text)
        assertEquals(0, EvalWords.result(RED).mateIn)
    }

    @Test
    fun theBarIsAllTheWinnersOrLevelForADraw() {
        assertEquals(1f, EvalWords.resultShare(RED), 0f)
        assertEquals(0f, EvalWords.resultShare(BLACK), 0f)
        assertEquals(0.5f, EvalWords.resultShare(null), 0f)
    }

    @Test
    fun theResultIsShownOnTheLastPositionOnly() {
        assertFalse(EvalWords.showsResult(over = false, replaying = false, index = 0, length = 0))
        assertTrue(EvalWords.showsResult(over = true, replaying = false, index = 0, length = 0))
        // In a replay of a finished game, its final position gives the result; an earlier one its reading.
        assertTrue(EvalWords.showsResult(over = true, replaying = true, index = 40, length = 40))
        assertFalse(EvalWords.showsResult(over = true, replaying = true, index = 39, length = 40))
        // A replay of a game still being played never does.
        assertFalse(EvalWords.showsResult(over = false, replaying = true, index = 40, length = 40))
    }
}

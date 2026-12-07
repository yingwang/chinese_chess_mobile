package com.yingwang.chinesechess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The evaluation bar's label is said in words (EvalWords): 均势 under 0.35 of a pawn either way,
 * then 稍好 to 1, 占优 to 2.5, 大优 to 5 and 胜势 beyond, for the side ahead; a mate the engine
 * sees within the limit by its moves, a longer one as 胜势.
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
    }
}

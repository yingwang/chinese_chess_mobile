package com.yingwang.chinesechess

import com.yingwang.chinesechess.GameController.GameResult
import com.yingwang.chinesechess.ai.MatePattern
import com.yingwang.chinesechess.model.PieceColor.BLACK
import com.yingwang.chinesechess.model.PieceColor.RED
import com.yingwang.chinesechess.online.OnlineProtocol
import com.yingwang.chinesechess.online.OnlineProtocol.ResultType
import com.yingwang.chinesechess.ui.EndingMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The end of a game (EndingText): under which sky, with which title and which reason, for every
 * way a game can end on this phone, online and in a study.
 */
class EndingTextTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun strings(folder: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(res, "$folder/strings.xml")).documentElement.childNodes
        return (0 until nodes.length).map { nodes.item(it) }.filterIsInstance<Element>()
            .filter { it.tagName == "string" }.associate { it.getAttribute("name") to it.textContent }
    }

    private val every = listOf(
        GameResult.Checkmate(RED), GameResult.Checkmate(BLACK), GameResult.Stalemate(RED), GameResult.Stalemate(BLACK),
        GameResult.PerpetualCheck(RED), GameResult.PerpetualCheck(BLACK), GameResult.PerpetualChase(RED),
        GameResult.PerpetualChase(BLACK), GameResult.RepetitionDraw, GameResult.Resignation(RED), GameResult.Resignation(BLACK)
    )

    @Test
    fun againstTheAiTheSkyIsThePlayersResult() {
        for (player in listOf(RED, BLACK)) for (result in every) {
            val expected = when (result.winner) {
                null -> EndingMood.DRAW
                player -> EndingMood.WIN
                else -> EndingMood.LOSS
            }
            assertEquals("$result for $player", expected, EndingText.mood(result.winner, player))
        }
    }

    @Test
    fun withNoSideThePlayersAGameWonIsAWin() {
        // Two players at one phone, or two AIs: the win's sky whoever won, the draw's for a draw.
        for (result in every) {
            val expected = if (result.winner == null) EndingMood.DRAW else EndingMood.WIN
            assertEquals("$result", expected, EndingText.mood(result.winner, null))
        }
    }

    @Test
    fun theTitleSaysWonLostOrDrawnAgainstTheAiAndTheWinnerOtherwise() {
        for (player in listOf(RED, BLACK)) for (result in every) {
            val expected = when (result.winner) {
                null -> R.string.online_draw
                player -> R.string.online_you_win
                else -> R.string.online_you_lose
            }
            assertEquals("$result for $player", expected, EndingText.title(result, player))
        }
        for (result in every) {
            val expected = if (result.winner == null) R.string.draw_short else R.string.wins_short
            assertEquals("$result", expected, EndingText.title(result, null))
        }
    }

    @Test
    fun theReasonNamesTheMateWhenItHasANameAndSaysHowOtherwise() {
        assertEquals(R.string.mate_ma_hou_pao, EndingText.reason(GameResult.Checkmate(RED), MatePattern.MA_HOU_PAO))
        assertEquals(R.string.mate_bai_lian_jiang, EndingText.reason(GameResult.Checkmate(BLACK), MatePattern.BAI_LIAN_JIANG))
        assertEquals(R.string.online_reason_checkmate, EndingText.reason(GameResult.Checkmate(RED), null))
        assertEquals(R.string.online_reason_stalemate, EndingText.reason(GameResult.Stalemate(RED), null))
        assertEquals(R.string.online_reason_perpetual, EndingText.reason(GameResult.PerpetualCheck(BLACK), null))
        assertEquals(R.string.online_reason_perpetual_chase, EndingText.reason(GameResult.PerpetualChase(RED), null))
        assertEquals(R.string.online_reason_repetition, EndingText.reason(GameResult.RepetitionDraw, null))
        assertEquals(R.string.online_reason_you_resigned, EndingText.reason(GameResult.Resignation(BLACK), null))
        // Only a mate is called by a mate's name.
        assertEquals(R.string.online_reason_stalemate, EndingText.reason(GameResult.Stalemate(RED), MatePattern.MEN_GONG))
        assertEquals(MatePattern.MEN_GONG, EndingText.mate(GameResult.Checkmate(RED), MatePattern.MEN_GONG))
        assertNull(EndingText.mate(GameResult.Stalemate(RED), MatePattern.MEN_GONG))
        assertNull(EndingText.mate(GameResult.Checkmate(RED), null))
    }

    @Test
    fun onlineTheTitleIsThisPlayersAndTheReasonEveryTypeOfResult() {
        for (me in listOf(RED, BLACK)) {
            assertEquals(R.string.online_you_win, EndingText.onlineTitle(me, me))
            assertEquals(R.string.online_you_lose, EndingText.onlineTitle(me.opposite(), me))
            assertEquals(R.string.online_draw, EndingText.onlineTitle(null, me))
            assertEquals(EndingMood.WIN, EndingText.mood(me, me))
            assertEquals(EndingMood.LOSS, EndingText.mood(me.opposite(), me))
            assertEquals(EndingMood.DRAW, EndingText.mood(null, me))
        }
        fun reason(type: ResultType, winner: com.yingwang.chinesechess.model.PieceColor?, pattern: MatePattern? = null) =
            EndingText.onlineReason(OnlineProtocol.WireResult(type, winner), RED, pattern)
        assertEquals(R.string.mate_shuang_che_cuo, reason(ResultType.CHECKMATE, RED, MatePattern.SHUANG_CHE_CUO))
        assertEquals(R.string.online_reason_checkmate, reason(ResultType.CHECKMATE, BLACK))
        assertEquals(R.string.online_reason_stalemate, reason(ResultType.STALEMATE, RED))
        assertEquals(R.string.online_reason_perpetual, reason(ResultType.PERPETUAL_CHECK, BLACK))
        assertEquals(R.string.online_reason_perpetual_chase, reason(ResultType.PERPETUAL_CHASE, RED))
        assertEquals(R.string.online_reason_repetition, reason(ResultType.REPETITION, null))
        assertEquals(R.string.online_reason_they_resigned, reason(ResultType.RESIGN, RED))
        assertEquals(R.string.online_reason_you_resigned, reason(ResultType.RESIGN, BLACK))
        assertEquals(R.string.online_reason_unknown, reason(ResultType.UNKNOWN, null))
    }

    @Test
    fun aStudySolvedIsAWinAndOneNotSolvedALoss() {
        assertEquals(EndingMood.WIN, EndingText.studyMood(true))
        assertEquals(EndingMood.LOSS, EndingText.studyMood(false))
        assertEquals(R.string.endgame_solved_title, EndingText.studyTitle(true))
        assertEquals(R.string.endgame_failed_title, EndingText.studyTitle(false))
    }

    @Test
    fun theTitlesOverTheSkyAreTheDesignsWithoutTheExclamationMark() {
        val zh = strings("values-zh")
        assertEquals("你赢了", EndingText.bare(zh.getValue("online_you_win")))
        assertEquals("你输了", EndingText.bare(zh.getValue("online_you_lose")))
        assertEquals("和棋", EndingText.bare(zh.getValue("online_draw")))
        assertEquals("红方获胜", EndingText.bare(zh.getValue("wins_short").replace("%1\$s", zh.getValue("red_side"))))
        assertEquals("解出来了", EndingText.bare(zh.getValue("endgame_solved_title")))
        val en = strings("values")
        assertEquals("You win", EndingText.bare(en.getValue("online_you_win")))
        assertEquals("Draw", EndingText.bare(en.getValue("online_draw")))
    }
}

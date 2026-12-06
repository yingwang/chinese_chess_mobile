package com.yingwang.chinesechess

import com.yingwang.chinesechess.GameController.GameMode
import com.yingwang.chinesechess.GameController.GameResult
import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.PieceColor.BLACK
import com.yingwang.chinesechess.model.PieceColor.RED
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Giving up a game against the AI is a resignation, the AI's win (GameController.resignationOf);
 * and a saved game is resumed at launch without a question, so its moves are checked against the
 * position they start from before any is played (GameController.savedMoves).
 */
class ResignAndResumeTest {

    @Test
    fun aGameAgainstTheAiStillOnIsResignedAsTheAisWin() {
        val r = GameController.resignationOf(GameMode.PLAYER_VS_AI, study = false, over = false, aiColor = BLACK)
        assertEquals(BLACK, r?.winner)
        // Playing black, the AI has red.
        assertEquals(RED, GameController.resignationOf(GameMode.PLAYER_VS_AI, false, false, RED)?.winner)
    }

    @Test
    fun nothingElseIsResigned() {
        assertNull(GameController.resignationOf(GameMode.PLAYER_VS_AI, study = false, over = true, aiColor = BLACK))
        assertNull(GameController.resignationOf(GameMode.PLAYER_VS_AI, study = true, over = false, aiColor = BLACK))
        assertNull(GameController.resignationOf(GameMode.PLAYER_VS_PLAYER, false, false, BLACK))
        assertNull(GameController.resignationOf(GameMode.AI_VS_AI, false, false, BLACK))
        assertNull(GameController.resignationOf(GameMode.ONLINE, false, false, BLACK))
    }

    @Test
    fun aResignationIsToldAsOne() {
        assertEquals(R.string.online_reason_you_resigned, GameOverText.reason(GameResult.Resignation(BLACK)))
        assertEquals(R.string.online_you_lose, GameOverText.title(GameResult.Resignation(BLACK), RED))
    }

    private fun move(fr: Int, fc: Int, tr: Int, tc: Int, type: String? = null, color: String? = null): JSONObject {
        val o = JSONObject().put("fromRow", fr).put("fromCol", fc).put("toRow", tr).put("toCol", tc)
        if (type != null) o.put("pieceType", type)
        if (color != null) o.put("pieceColor", color)
        return o
    }

    @Test
    fun movesThatFitTheStartAreRead() {
        // 炮二平五 (the cannon on row 7, column 7 to column 4), then 马8进7 for black.
        val saved = JSONArray().put(move(7, 7, 7, 4)).put(move(0, 7, 2, 6))
        val moves = GameController.savedMoves(Board.createInitialBoard(), saved)
        assertNotNull(moves)
        assertEquals(2, moves!!.size)
        assertEquals(RED, moves[0].piece.color)
        assertEquals(BLACK, moves[1].piece.color)
    }

    @Test
    fun aMoveFromAnEmptySquareIsNotResumed() {
        // Row 4, column 4 is empty at the start.
        assertNull(GameController.savedMoves(Board.createInitialBoard(), JSONArray().put(move(4, 4, 3, 4))))
    }

    @Test
    fun aMoveNamingAnotherPieceIsNotResumed() {
        assertNull(GameController.savedMoves(Board.createInitialBoard(), JSONArray().put(move(7, 7, 7, 4, type = "HORSE", color = "RED"))))
    }

    @Test
    fun aMoveOffTheBoardOrWithAFieldMissingIsNotResumed() {
        assertNull(GameController.savedMoves(Board.createInitialBoard(), JSONArray().put(move(7, 7, 7, 12))))
        assertNull(GameController.savedMoves(Board.createInitialBoard(), JSONArray().put(JSONObject().put("fromRow", 7))))
    }
}

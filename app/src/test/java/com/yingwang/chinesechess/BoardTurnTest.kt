package com.yingwang.chinesechess

import com.yingwang.chinesechess.GameController.GameMode
import com.yingwang.chinesechess.model.PieceColor.BLACK
import com.yingwang.chinesechess.model.PieceColor.RED
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The board is turned round, black at the bottom, whenever the one human player has black
 * (BoardTurn): against the AI as well as online. It used to turn for an online game only.
 */
class BoardTurnTest {

    @Test
    fun blackAgainstTheAiIsTurnedRound() {
        // The AI has red, so the player has black.
        assertTrue(BoardTurn.flipped(GameMode.PLAYER_VS_AI, aiColor = RED, onlineColor = null))
        assertFalse(BoardTurn.flipped(GameMode.PLAYER_VS_AI, aiColor = BLACK, onlineColor = null))
    }

    @Test
    fun onlineFollowsThePlayersOwnSide() {
        assertTrue(BoardTurn.flipped(GameMode.ONLINE, aiColor = RED, onlineColor = BLACK))
        assertFalse(BoardTurn.flipped(GameMode.ONLINE, aiColor = BLACK, onlineColor = RED))
        // Between leaving a room and the next game: no side of one's own, red at the bottom.
        assertFalse(BoardTurn.flipped(GameMode.ONLINE, aiColor = RED, onlineColor = null))
    }

    @Test
    fun twoPlayersOrTwoAisKeepRedAtTheBottom() {
        for (aiColor in listOf(RED, BLACK)) {
            assertFalse(BoardTurn.flipped(GameMode.PLAYER_VS_PLAYER, aiColor, onlineColor = null))
            assertFalse(BoardTurn.flipped(GameMode.AI_VS_AI, aiColor, onlineColor = null))
        }
    }
}

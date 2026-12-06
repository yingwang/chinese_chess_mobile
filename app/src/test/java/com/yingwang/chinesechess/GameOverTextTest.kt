package com.yingwang.chinesechess

import com.yingwang.chinesechess.GameController.GameResult
import com.yingwang.chinesechess.model.PieceColor.BLACK
import com.yingwang.chinesechess.model.PieceColor.RED
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The end of a game against the AI is told from the player's side, won or lost, with how it
 * ended under it (GameOverText); the game used to say only "Black wins!", and not that it was mate.
 */
class GameOverTextTest {

    @Test
    fun theTitleIsThePlayersResult() {
        assertEquals(R.string.online_you_win, GameOverText.title(GameResult.Checkmate(RED), RED))
        assertEquals(R.string.online_you_lose, GameOverText.title(GameResult.Checkmate(BLACK), RED))
        // Playing black, black's win is the player's.
        assertEquals(R.string.online_you_win, GameOverText.title(GameResult.Stalemate(BLACK), BLACK))
        assertEquals(R.string.online_you_lose, GameOverText.title(GameResult.PerpetualCheck(RED), BLACK))
        assertEquals(R.string.online_draw, GameOverText.title(GameResult.RepetitionDraw, RED))
        assertEquals(R.string.online_draw, GameOverText.title(GameResult.RepetitionDraw, BLACK))
    }

    @Test
    fun withoutOneHumanSideTheTitleStaysPlain() {
        // Two players, or two AIs: the line under it names the winning side instead.
        assertEquals(R.string.game_over, GameOverText.title(GameResult.Checkmate(RED), null))
        assertEquals(R.string.game_over, GameOverText.title(GameResult.RepetitionDraw, null))
    }

    @Test
    fun everyEndingSaysHow() {
        assertEquals(R.string.online_reason_checkmate, GameOverText.reason(GameResult.Checkmate(BLACK)))
        assertEquals(R.string.online_reason_stalemate, GameOverText.reason(GameResult.Stalemate(RED)))
        assertEquals(R.string.online_reason_perpetual, GameOverText.reason(GameResult.PerpetualCheck(RED)))
        assertEquals(R.string.online_reason_perpetual_chase, GameOverText.reason(GameResult.PerpetualChase(BLACK)))
        assertEquals(R.string.online_reason_repetition, GameOverText.reason(GameResult.RepetitionDraw))
    }
}

package com.yingwang.chinesechess

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether a saved game had a move from the built-in search (GameController.fallbackPlayed) is
 * kept under a key of its own; saves on players' phones from before it existed must still load,
 * as games that count.
 */
class SavedFallbackTest {

    @Test
    fun aSaveFromBeforeTheKeyReadsAsPlayedByTheEngine() {
        // The keys a 2.6.1 save has.
        val old = JSONObject()
            .put("initialFen", "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR w")
            .put("gameMode", "PLAYER_VS_AI")
            .put("aiColor", "BLACK")
            .put("difficulty", "MASTER")
            .put("challenge", true)
            .put("elapsedMs", 1000L)
            .put("moves", org.json.JSONArray())
        assertFalse(GameController.savedFallbackPlayed(old))
    }

    @Test
    fun theKeyIsReadBack() {
        assertTrue(GameController.savedFallbackPlayed(JSONObject().put(GameController.KEY_FALLBACK_PLAYED, true)))
        assertFalse(GameController.savedFallbackPlayed(JSONObject().put(GameController.KEY_FALLBACK_PLAYED, false)))
    }
}

package com.yingwang.chinesechess

import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.Position
import org.json.JSONArray
import org.json.JSONObject

/**
 * The hints given in a game, by the number of moves played before the position each was for.
 * A position may have had more than one: asked again, a search against the clock need not
 * give the same move. The moves of the game played as one of them said are the hints', not
 * the player's ([followed]), and the review card leaves them out (ai/ReviewScore.kt).
 */
internal class Hints {
    private val given = mutableMapOf<Int, MutableSet<Pair<Position, Position>>>()

    /** [move] was given as the hint for the position after [index] moves. */
    fun record(index: Int, move: Move) {
        given.getOrPut(index) { mutableSetOf() } += move.from to move.to
    }

    fun clear() = given.clear()

    /** Forgets the hints for the positions past the first [moves] moves, those a take-back undid. */
    fun keepUpTo(moves: Int) {
        given.keys.removeAll { it > moves }
    }

    /** The moves of [moves], by index, played as a hint for their position said. */
    fun followed(moves: List<Move>): Set<Int> =
        given.filter { (i, hinted) -> moves.getOrNull(i)?.let { (it.from to it.to) in hinted } == true }.keys

    /** Writes the hints into a saved game, under a key of their own that older versions ignore. */
    fun writeTo(json: JSONObject) {
        val saved = JSONArray()
        for ((index, hinted) in given) {
            for ((from, to) in hinted) saved.put(JSONArray().put(index).put(from.row).put(from.col).put(to.row).put(to.col))
        }
        json.put(KEY, saved)
    }

    /**
     * Puts back the hints of a saved game in place of any there were: none from a save made
     * before they were kept, and none that cannot be read.
     */
    fun readFrom(json: JSONObject) {
        given.clear()
        val saved = json.optJSONArray(KEY) ?: return
        for (n in 0 until saved.length()) {
            val entry = saved.optJSONArray(n) ?: continue
            if (entry.length() != 5) continue
            val index = entry.optInt(0, -1)
            val from = Position(entry.optInt(1, -1), entry.optInt(2, -1))
            val to = Position(entry.optInt(3, -1), entry.optInt(4, -1))
            if (index < 0 || !from.isValid() || !to.isValid()) continue
            given.getOrPut(index) { mutableSetOf() } += from to to
        }
    }

    companion object {
        internal const val KEY = "hints"
    }
}

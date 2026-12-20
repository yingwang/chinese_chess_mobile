package com.yingwang.chinesechess.online

import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.Position
import java.security.SecureRandom
import java.util.Locale
import java.util.Random

/**
 * What the app and the web version (yingwang.github.io/chinese_chess, js/online.js) write to and
 * read from the Realtime Database, kept free of Firebase and Android so it can be tested on the JVM.
 *
 * A room lives at `games/{code}`:
 *
 *     meta     { createdAt, status: waiting|playing|finished, gameCode, hostColor, startedAt }
 *     players  { red: { uid, connected }, black: { uid, connected } }
 *     moves    { 0: { fromRow, fromCol, toRow, toCol, t }, 1: {...}, ... }
 *     result   { type: checkmate|stalemate|perpetualCheck|perpetualChase|repetition|resign,
 *                winner: red|black, t }
 *
 * A stalemate (困毙, no legal move without being in check) loses for the side that cannot move,
 * and carries the winner like a mate. Versions before 2.5.1 (and the web page before then) wrote
 * it without one, as a draw; [completeResult] fills that winner in when such a result is read.
 * A repeated position is judged by the rules of repetition from 2.5.2 (and the web page of the
 * same day): perpetualCheck and perpetualChase carry the winner, repetition is a draw. A type
 * this version does not know, from a newer one, is read as [ResultType.UNKNOWN], a draw with no
 * winner, so the game still ends rather than hang; the web page does the same.
 *
 * Squares are the same on both sides and need no translation: row 0 is black's back rank and
 * row 9 red's, column 0 is the left edge with red at the bottom ([Position], and Position in the
 * web's model.js). A player on black sees the board turned round, but that is only drawing
 * (BoardView.flipped); what goes over the wire is always this orientation.
 *
 * Move n is red's when n is even. `t` is the server's clock when the move was written
 * (ServerValue.TIMESTAMP); both sides compute each side's thinking time from these, so the
 * clocks agree across devices. Moves written by an older web page have no `t`.
 */
object OnlineProtocol {
    /** Legacy 6-character alphabet (no I, L, O, 0 or 1); still accepted when joining old rooms. */
    const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    /** Newly created rooms use 4-digit numeric codes (0000 through 9999). */
    const val CODE_LENGTH = 4
    const val LEGACY_CODE_LENGTH = 6
    const val WEB_URL = "https://yingwang.github.io/chinese_chess/"

    const val STATUS_WAITING = "waiting"
    const val STATUS_PLAYING = "playing"
    const val STATUS_FINISHED = "finished"

    const val STALE_ROOM_MS = 3_600_000L
    const val ABANDONED_PLAYING_MS = 86_400_000L
    const val QUICK_MATCH_MAX_AGE_MS = 300_000L

    private val secureRandom = SecureRandom()
    private val ROOM_PARAM_REGEX = Regex("""[?&]room=([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)
    private val URL_REGEX = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val STANDALONE_4_DIGIT_REGEX = Regex("""(?<![A-Za-z0-9])[0-9]{4}(?![A-Za-z0-9])""")
    private val STANDALONE_6_LEGACY_REGEX =
        Regex("""(?<![A-Za-z0-9])[ABCDEFGHJKMNPQRSTUVWXYZ2-9]{6}(?![A-Za-z0-9])""")

    fun generateCode(random: Random = secureRandom): String =
        String(CharArray(CODE_LENGTH) { ('0'.code + random.nextInt(10)).toChar() })

    /** What the player typed, upper-cased, without spaces or dashes. */
    fun normalizeCode(input: String): String =
        input.trim().uppercase(Locale.ROOT).filterNot { it.isWhitespace() || it == '-' }

    fun isNumericCode(code: String): Boolean =
        code.length == CODE_LENGTH && code.all { it in '0'..'9' }

    fun isLegacyCode(code: String): Boolean =
        code.length == LEGACY_CODE_LENGTH && code.all { it in CODE_ALPHABET }

    fun isValidCode(code: String): Boolean =
        isNumericCode(code) || isLegacyCode(code)

    /**
     * Extracts a valid 4-digit numeric or legacy 6-character room code from raw input,
     * a shared URL (`?room=CODE`), or a full invite share message. Returns null if none is found.
     */
    fun extractCode(input: String?): String? {
        val trimmed = input?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        ROOM_PARAM_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { raw ->
            val code = normalizeCode(raw)
            if (isValidCode(code)) return code
        }

        val whole = normalizeCode(trimmed)
        if (isValidCode(whole)) return whole

        // Strip URLs before scanning prose so port numbers or years in unrelated URLs are ignored.
        val stripped = URL_REGEX.replace(trimmed, " ")
        STANDALONE_4_DIGIT_REGEX.find(stripped)?.value?.takeIf { isNumericCode(it) }?.let { return it }
        STANDALONE_6_LEGACY_REGEX.find(stripped)?.value?.takeIf { isLegacyCode(it) }?.let { return it }

        return null
    }

    fun isStaleRoom(status: String?, createdAt: Long?, serverNow: Long): Boolean {
        val created = createdAt ?: return false
        val age = serverNow - created
        return (status != STATUS_PLAYING && age > STALE_ROOM_MS) || age > ABANDONED_PLAYING_MS
    }

    /** The web page with the room's code filled in, for the share sheet. */
    fun joinLink(code: String): String = "$WEB_URL?room=${normalizeCode(code)}"

    fun colorKey(color: PieceColor): String = if (color == PieceColor.RED) "red" else "black"

    fun parseColor(value: Any?): PieceColor? = when (value) {
        "red" -> PieceColor.RED
        "black" -> PieceColor.BLACK
        else -> null
    }

    /** The side that makes move [index] (counting from 0). */
    fun moverOf(index: Int): PieceColor = if (index % 2 == 0) PieceColor.RED else PieceColor.BLACK

    data class WireMove(val from: Position, val to: Position, val serverTime: Long? = null)

    /** A move as the database holds it; the caller adds `t` as the server timestamp. */
    fun encodeMove(from: Position, to: Position): MutableMap<String, Any> = mutableMapOf(
        "fromRow" to from.row, "fromCol" to from.col,
        "toRow" to to.row, "toCol" to to.col
    )

    /** One move from the database (numbers arrive as Long), or null if it is not one. */
    fun decodeMove(value: Any?): WireMove? {
        val map = value as? Map<*, *> ?: return null
        fun int(key: String): Int? {
            val n = map[key] as? Number ?: return null
            val d = n.toDouble()
            return if (d == Math.floor(d)) d.toInt() else null
        }
        val from = Position(int("fromRow") ?: return null, int("fromCol") ?: return null)
        val to = Position(int("toRow") ?: return null, int("toCol") ?: return null)
        if (!from.isValid() || !to.isValid() || from == to) return null
        return WireMove(from, to, (map["t"] as? Number)?.toLong())
    }

    /**
     * The moves under `moves`, in order, as far as they run from 0 without a gap or a broken
     * entry. Firebase hands an index-keyed node over as a List when the keys look like an array
     * and as a Map otherwise; both are read the same.
     */
    fun decodeMoves(value: Any?): List<WireMove> {
        val byIndex: (Int) -> Any? = when (value) {
            is List<*> -> { i -> value.getOrNull(i) }
            is Map<*, *> -> { i -> value[i.toString()] }
            else -> return emptyList()
        }
        val moves = mutableListOf<WireMove>()
        while (true) {
            moves += decodeMove(byIndex(moves.size)) ?: break
        }
        return moves
    }

    enum class ResultType(val key: String) {
        CHECKMATE("checkmate"),
        STALEMATE("stalemate"),
        PERPETUAL_CHECK("perpetualCheck"),
        PERPETUAL_CHASE("perpetualChase"),
        REPETITION("repetition"),
        RESIGN("resign"),
        /** A type written by a newer version; never written by this one. */
        UNKNOWN("unknown");

        companion object {
            /** The type for [key]; [UNKNOWN] for a string this version does not know, null for anything else. */
            fun of(key: Any?): ResultType? = when (key) {
                is String -> values().firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
                else -> null
            }
        }
    }

    /**
     * How the game ended; [winner] is null for a draw. A resignation carries the server's time
     * of it (`t`), where both sides stop the clocks; a result reached on the board needs none,
     * the clocks stop at the last move.
     */
    data class WireResult(val type: ResultType, val winner: PieceColor?, val serverTime: Long? = null)

    fun encodeResult(result: WireResult): Map<String, Any> {
        val map = mutableMapOf<String, Any>("type" to result.type.key)
        result.winner?.let { map["winner"] = colorKey(it) }
        return map
    }

    fun decodeResult(value: Any?): WireResult? {
        val map = value as? Map<*, *> ?: return null
        val type = ResultType.of(map["type"]) ?: return null
        // A type this version does not know is a draw with no winner (see the class comment).
        val winner = if (type == ResultType.UNKNOWN) null else parseColor(map["winner"])
        return WireResult(type, winner, (map["t"] as? Number)?.toLong())
    }

    /**
     * [result] with the winner of a stalemate that came without one (written by an older
     * version, which took it for a draw): the side that could not move is the one to move after
     * the last of the game's [moveCount] moves, and the other side has won. Any other result is
     * returned as it is.
     */
    fun completeResult(result: WireResult, moveCount: Int): WireResult =
        if (result.type == ResultType.STALEMATE && result.winner == null) {
            result.copy(winner = moverOf(moveCount).opposite())
        } else result

    /**
     * Whether two results end the game the same way: the same type and winner, whatever the time
     * on them (a resignation read back from the room carries the server's, the one sent does not).
     */
    fun sameOutcome(a: WireResult, b: WireResult): Boolean = a.type == b.type && a.winner == b.winner

    /** What to do with the database's list of moves, held against the moves on the board. */
    sealed class SyncAction {
        /** The same moves on both: nothing to do. */
        object InStep : SyncAction()
        /** The board's moves begin the list; the ones from [from] on are new and are played on. */
        data class PlayOn(val from: Int) : SyncAction()
        /**
         * The two disagree (the database turned down a move of ours, or has moves this board
         * never saw in their place): the board is rebuilt from the list.
         */
        object Rebuild : SyncAction()
    }

    /**
     * Compares the board's moves ([local], from and to of each) with the database's [remote]
     * list. A game this board has already finished ([gameOver]) takes no new moves, so a longer
     * list rebuilds it too; whatever the database holds is what the game is.
     */
    fun syncAction(local: List<Pair<Position, Position>>, remote: List<WireMove>, gameOver: Boolean): SyncAction {
        val prefix = local.size <= remote.size &&
            local.indices.all { local[it].first == remote[it].from && local[it].second == remote[it].to }
        return when {
            !prefix -> SyncAction.Rebuild
            local.size == remote.size -> SyncAction.InStep
            gameOver -> SyncAction.Rebuild
            else -> SyncAction.PlayOn(local.size)
        }
    }

    /**
     * Red's and black's thinking time in milliseconds, from the server's clock: the game began
     * at [startedAt], move i was written at [moveTimes][i], and each interval between them is
     * charged to the side that was on the move. The side to move is charged up to [now]; pass
     * null for [now] once the game is over. An interval with an unknown end (a move without a
     * timestamp, or no start time) is left out rather than guessed.
     */
    fun sideTimes(startedAt: Long?, moveTimes: List<Long?>, now: Long?): Pair<Long, Long> {
        var red = 0L
        var black = 0L
        var since = startedAt
        fun charge(index: Int, until: Long?) {
            val start = since ?: return
            val end = until ?: return
            val spent = (end - start).coerceAtLeast(0L)
            if (moverOf(index) == PieceColor.RED) red += spent else black += spent
        }
        for ((i, t) in moveTimes.withIndex()) {
            charge(i, t)
            since = t
        }
        charge(moveTimes.size, now)
        return red to black
    }
}

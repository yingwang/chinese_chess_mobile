package com.yingwang.chinesechess.online

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.Position
import com.yingwang.chinesechess.online.OnlineProtocol.WireMove
import com.yingwang.chinesechess.online.OnlineProtocol.WireResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * One online game, seen from this player's seat: the Firebase side of playing a friend, in the
 * room layout of [OnlineProtocol] that the web version also reads and writes.
 *
 * Make one with [create], [join] or [resume]; then [start] attaches the listeners, which report
 * on the main thread to [listener]. The database rules (database.rules.json in the web repo) let
 * only the two seated players read the room, so every listener here is attached once seated.
 */
class OnlineSession private constructor(
    val code: String,
    val myColor: PieceColor,
    private val uid: String
) {
    /** Why a room could not be created, joined or picked up again. */
    class OnlineException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause)

    enum class Reason { NETWORK, NOT_FOUND, FULL, FINISHED }

    interface Listener {
        /** The friend took the other seat (also reported on [start] if they already had). */
        fun onOpponentJoined()
        /** Every move of the game so far, in order, each time the list changes. */
        fun onMoves(moves: List<WireMove>)
        /** The friend's connection: null before anyone has taken the other seat. */
        fun onOpponentConnected(connected: Boolean?)
        /** This device's own connection to the database. */
        fun onConnectionChanged(connected: Boolean)
        fun onResult(result: WireResult)
        /** When the game started, by the server's clock (null until both seats are taken). */
        fun onStartedAt(serverTime: Long?)
        /** The room is gone: cancelled, or cleared away after the game. */
        fun onRoomClosed()
    }

    var listener: Listener? = null

    val opponentColor: PieceColor = myColor.opposite()
    private val database = FirebaseDatabase.getInstance()
    private val game: DatabaseReference = database.getReference(ROOMS).child(code)
    private val mySeat: DatabaseReference = game.child("players").child(OnlineProtocol.colorKey(myColor))
    private val opponentSeat: DatabaseReference = game.child("players").child(OnlineProtocol.colorKey(opponentColor))

    /** The server's clock minus this phone's, from Firebase; for the running side's time. */
    private var serverOffset = 0L
    fun serverNow(): Long = System.currentTimeMillis() + serverOffset

    var opponentJoined = false
        private set
    /**
     * The friend has left the room for good, not just lost the connection: their seat keeps its
     * uid but no longer has `connected` (see [leave]). Offline (`connected` false) is not leaving:
     * the app is in the background, or the network dropped, and they will be back for the result.
     */
    var opponentLeft = false
        private set
    /**
     * The friend's seat was taken when the room was read on [resume]. A player coming back to a
     * finished game gets its result at once and may leave before the seat listener has reported
     * ([opponentJoined] still false); without this, [leave] took that room for one nobody joined.
     */
    private var opponentSeatedAtResume = false
    var connected = false
        private set
    var status: String? = null
        private set
    /** When the game started, by the server's clock; null until someone has written it. */
    private var startedAt: Long? = null
    private val attached = mutableListOf<Pair<DatabaseReference, ValueEventListener>>()
    private val handler = Handler(Looper.getMainLooper())
    private var matchRef: DatabaseReference? = null
    var isQuickMatchHost: Boolean = false
        private set

    /**
     * The joiner starts the game, status and start time in one write, just after taking the
     * seat. If it was cut off in between, this player writes them instead (startedAt only if it
     * is still missing, which the rules require), so the clocks run. It waits a little first:
     * the rules accept only one startedAt, and a joiner still on its way would otherwise have
     * its own write turned down.
     */
    private val startIfStalled = Runnable {
        if (attached.isEmpty() || startedAt != null || status == OnlineProtocol.STATUS_FINISHED) return@Runnable
        Log.i(TAG, "room $code: no start time ${START_GRACE_MS / 1000} s after both seats were taken; writing it")
        game.child("meta").updateChildren(
            mapOf("status" to OnlineProtocol.STATUS_PLAYING, "startedAt" to ServerValue.TIMESTAMP)
        ).addOnFailureListener { e -> Log.w(TAG, "start of room $code not written", e) }
    }

    private fun listen(ref: DatabaseReference, onData: (DataSnapshot) -> Unit) {
        val l = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) = onData(snapshot)
            override fun onCancelled(error: DatabaseError) {
                // Reads are refused once the room is deleted (the seats that grant them are gone);
                // the meta listener, readable by anyone signed in, reports that as a closed room.
                Log.w(TAG, "listener on ${ref.path} cancelled: ${error.message}")
            }
        }
        ref.addValueEventListener(l)
        attached += ref to l
    }

    /** Attaches the listeners; call once, when this player has a seat. */
    fun start() {
        if (attached.isNotEmpty()) return
        listen(database.getReference(".info/serverTimeOffset")) { snap ->
            serverOffset = (snap.value as? Number)?.toLong() ?: 0L
            lastServerOffset = serverOffset
        }
        listen(database.getReference(".info/connected")) { snap ->
            connected = snap.value == true
            if (connected) {
                // Presence, as the web does it: online now, offline as soon as the server loses us.
                mySeat.child("connected").onDisconnect().setValue(false)
                mySeat.child("connected").setValue(true)
                if (!opponentJoined) {
                    matchRef?.onDisconnect()?.removeValue()
                }
            }
            listener?.onConnectionChanged(connected)
        }
        listen(game.child("meta")) { snap ->
            if (!snap.exists()) {
                listener?.onRoomClosed()
                return@listen
            }
            status = snap.child("status").value as? String
            startedAt = (snap.child("startedAt").value as? Number)?.toLong()
            listener?.onStartedAt(startedAt)
        }
        listen(opponentSeat) { snap ->
            val joined = snap.child("uid").value is String
            if (joined && !opponentJoined) {
                opponentJoined = true
                clearMatchmakingEntry()
                // The joiner starts the game; the host says so too in case the joiner was cut
                // off in between (the web host does the same), so its first move is taken. The
                // start time follows if it is still missing a moment later (startIfStalled).
                if (status == OnlineProtocol.STATUS_WAITING) {
                    game.child("meta/status").setValue(OnlineProtocol.STATUS_PLAYING)
                }
                if (startedAt == null) handler.postDelayed(startIfStalled, START_GRACE_MS)
                listener?.onOpponentJoined()
            }
            opponentLeft = RoomExit.seatLeft(joined, snap.hasChild("connected"))
            listener?.onOpponentConnected(if (joined) snap.child("connected").value == true else null)
        }
        listen(game.child("moves")) { snap -> listener?.onMoves(OnlineProtocol.decodeMoves(snap.value)) }
        listen(game.child("result")) { snap ->
            OnlineProtocol.decodeResult(snap.value)?.let { listener?.onResult(it) }
        }
    }

    private fun clearMatchmakingEntry() {
        val m = matchRef ?: return
        matchRef = null
        m.onDisconnect().cancel().addOnCompleteListener { m.removeValue() }
    }

    /** Detaches every listener; the room and the seat stay as they are. */
    fun stop() {
        handler.removeCallbacks(startIfStalled)
        for ((ref, l) in attached) ref.removeEventListener(l)
        attached.clear()
    }

    /**
     * Writes move [index] with the server's time on it; [onSuccess] runs once the database has
     * it. The database turns down a move that is not this player's to make; the move listener
     * then shows the list without it, and [onFailure] runs.
     */
    fun sendMove(index: Int, from: Position, to: Position, onSuccess: () -> Unit = {}, onFailure: () -> Unit) {
        val data = OnlineProtocol.encodeMove(from, to)
        data["t"] = ServerValue.TIMESTAMP
        game.child("moves").child(index.toString()).setValue(data)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { e ->
                Log.w(TAG, "move $index refused", e)
                onFailure()
            }
    }

    /**
     * The result, and the room marked finished, in one write. If the other side already wrote
     * the same result this is a no-op; a different one is refused and theirs stands.
     */
    fun sendResult(result: WireResult) {
        val data = OnlineProtocol.encodeResult(result).toMutableMap()
        if (result.type == OnlineProtocol.ResultType.RESIGN) data["t"] = ServerValue.TIMESTAMP
        game.updateChildren(
            mapOf(
                "result" to data,
                "meta/status" to OnlineProtocol.STATUS_FINISHED
            )
        ).addOnFailureListener { e -> Log.w(TAG, "result not written", e) }
    }

    fun resign() = sendResult(WireResult(OnlineProtocol.ResultType.RESIGN, opponentColor))

    /**
     * Leaves the room for good: listeners off, the presence write queued for a lost connection
     * cancelled. A room still waiting for the friend is deleted. A finished one is cleared away by
     * whoever leaves last, i.e. when the friend has left too ([opponentLeft]); it used to go when
     * the friend was merely offline, who then came back to no room and never saw how it ended.
     * Otherwise this seat drops `connected`, which marks it as left (the rules allow no new field
     * under a seat; see [RoomExit]); the friend's app reads that as offline, as before.
     */
    suspend fun leave(roomFinished: Boolean) {
        stop()
        val m = matchRef
        matchRef = null
        try {
            withTimeout(NETWORK_TIMEOUT_MS) {
                if (m != null) {
                    try {
                        m.onDisconnect().cancel().await()
                        m.removeValue().await()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {}
                }
                mySeat.child("connected").onDisconnect().cancel().await()
                if (RoomExit.deletesRoom(opponentJoined || opponentSeatedAtResume, roomFinished, opponentLeft)) {
                    game.removeValue().await()
                } else {
                    try {
                        mySeat.child("connected").removeValue().await()
                    } catch (e: Exception) {
                        // Turned down by the rules: offline at least, as leaving used to write.
                        // Left as it was, the seat would read connected for good, the write that
                        // clears it on disconnect being cancelled above.
                        if (e is CancellationException || !isPermissionDenied(e)) throw e
                        mySeat.child("connected").setValue(false).await()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "leaving room $code", e)
        }
    }

    /** The state of the room when it was picked up again. */
    class Snapshot(val session: OnlineSession, val status: String?, val moves: List<WireMove>, val result: WireResult?)

    /** Result of a Quick Match attempt: either paired immediately or waiting in a new room. */
    data class QuickMatchResult(val session: OnlineSession, val matchedImmediately: Boolean)

    companion object {
        private const val TAG = "OnlineSession"
        private const val ROOMS = "games"
        private const val MATCHMAKING = "matchmaking"
        private const val MAX_CODE_ATTEMPTS = 20
        private const val NETWORK_TIMEOUT_MS = 20_000L
        /** How long the joiner has to write the start of the game before the other player does. */
        private const val START_GRACE_MS = 8_000L

        @Volatile
        private var lastServerOffset = 0L
        private fun estimatedServerNow(): Long = System.currentTimeMillis() + lastServerOffset

        private var screensInSight = 0
        private var used = false

        /**
         * Each screen's onStart (true) and onStop (false). While none is in sight the connection
         * is dropped and the friend sees this player offline; the moves made meanwhile arrive when
         * the app is back. Counted, so a screen stopping behind a newer one does not cut the
         * newer one off; and nothing connects until the player has gone online at all.
         */
        fun screenInSight(inSight: Boolean) {
            screensInSight = (screensInSight + if (inSight) 1 else -1).coerceAtLeast(0)
            if (!used) return
            val database = FirebaseDatabase.getInstance()
            if (screensInSight > 0) database.goOnline() else database.goOffline()
        }

        private suspend fun <T> network(block: suspend () -> T): T = try {
            if (!used) {
                used = true
                FirebaseDatabase.getInstance().goOnline()
            }
            withTimeout(NETWORK_TIMEOUT_MS) { block() }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "timed out", e)
            throw OnlineException(Reason.NETWORK, e)
        } catch (e: CancellationException) {
            // The screen that asked has gone (or the call was called off): no error to show.
            throw e
        } catch (e: OnlineException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "network call failed", e)
            throw OnlineException(Reason.NETWORK, e)
        }

        private fun isPermissionDenied(e: Throwable): Boolean =
            generateSequence(e) { it.cause }.any { it.message?.contains("ermission denied", ignoreCase = true) == true }

        /** The anonymous account the web version also uses: no name, no e-mail, just an id. */
        suspend fun signIn(): String = network {
            val auth = FirebaseAuth.getInstance()
            auth.currentUser?.uid ?: auth.signInAnonymously().await().user?.uid
                ?: throw OnlineException(Reason.NETWORK)
        }

        private fun rooms() = FirebaseDatabase.getInstance().getReference(ROOMS)
        private fun matchmaking() = FirebaseDatabase.getInstance().getReference(MATCHMAKING)

        private suspend fun allocateRoomCode(): String {
            var staleCandidate: String? = null
            for (attempt in 0 until MAX_CODE_ATTEMPTS) {
                val candidate = OnlineProtocol.generateCode()
                val meta = rooms().child(candidate).child("meta").get().await()
                if (!meta.exists()) return candidate
                val status = meta.child("status").value as? String
                val createdAt = (meta.child("createdAt").value as? Number)?.toLong()
                if (OnlineProtocol.isStaleRoom(status, createdAt, estimatedServerNow())) {
                    if (staleCandidate == null) staleCandidate = candidate
                    if (attempt >= 7) return staleCandidate!!
                }
            }
            return staleCandidate ?: throw OnlineException(Reason.NETWORK)
        }

        /** Opens a room with this player on [color] and a fresh 4-digit code; optionally registers in Quick Match. */
        suspend fun create(color: PieceColor, quickMatch: Boolean = false): OnlineSession {
            val uid = signIn()
            return network {
                val code = allocateRoomCode()
                val colorKey = OnlineProtocol.colorKey(color)
                rooms().child(code).setValue(
                    mapOf(
                        "meta" to mapOf(
                            "createdAt" to ServerValue.TIMESTAMP,
                            "status" to OnlineProtocol.STATUS_WAITING,
                            "gameCode" to code,
                            "hostColor" to colorKey
                        ),
                        "players" to mapOf(colorKey to mapOf("uid" to uid, "connected" to true))
                    )
                ).await()
                val session = OnlineSession(code, color, uid)
                if (quickMatch) {
                    val mRef = matchmaking().child(code)
                    mRef.setValue(
                        mapOf(
                            "code" to code,
                            "uid" to uid,
                            "hostColor" to colorKey,
                            "createdAt" to ServerValue.TIMESTAMP
                        )
                    ).await()
                    session.matchRef = mRef
                    session.isQuickMatchHost = true
                }
                session
            }
        }

        /**
         * Takes the free seat in room [rawCode] (accepts 4-digit numeric codes, legacy 6-char codes,
         * or shared invite URLs). Only the room's meta can be read before taking a seat.
         */
        suspend fun join(rawCode: String): OnlineSession {
            val code = OnlineProtocol.extractCode(rawCode) ?: OnlineProtocol.normalizeCode(rawCode)
            if (!OnlineProtocol.isValidCode(code)) throw OnlineException(Reason.NOT_FOUND)
            val uid = signIn()
            return network {
                val meta = rooms().child(code).child("meta").get().await()
                if (!meta.exists()) throw OnlineException(Reason.NOT_FOUND)
                val createdAt = (meta.child("createdAt").value as? Number)?.toLong()
                when (meta.child("status").value as? String) {
                    OnlineProtocol.STATUS_WAITING -> {
                        if (createdAt != null && estimatedServerNow() - createdAt > OnlineProtocol.STALE_ROOM_MS) {
                            throw OnlineException(Reason.NOT_FOUND)
                        }
                    }
                    OnlineProtocol.STATUS_FINISHED -> throw OnlineException(Reason.FINISHED)
                    else -> return@network findOwnSeat(code, uid) ?: throw OnlineException(Reason.FULL)
                }
                val hostColor = OnlineProtocol.parseColor(meta.child("hostColor").value)
                val seat = hostColor?.opposite() ?: PieceColor.BLACK
                try {
                    rooms().child(code).child("players").child(OnlineProtocol.colorKey(seat))
                        .setValue(mapOf("uid" to uid, "connected" to true)).await()
                } catch (e: Exception) {
                    // Taken a moment ago (or by this player, from another device).
                    if (!isPermissionDenied(e)) throw e
                    return@network findOwnSeat(code, uid) ?: throw OnlineException(Reason.FULL, e)
                }
                try {
                    rooms().child(code).child("meta").updateChildren(
                        mapOf("status" to OnlineProtocol.STATUS_PLAYING, "startedAt" to ServerValue.TIMESTAMP)
                    ).await()
                } catch (e: Exception) {
                    // Refused when the host has started the game already, having waited for this
                    // write and given up on it (OnlineSession.startIfStalled): the seat is ours
                    // and the game on, which is all this write was for.
                    if (!isPermissionDenied(e)) throw e
                    val now = rooms().child(code).child("meta").get().await()
                    if (now.child("status").value != OnlineProtocol.STATUS_PLAYING || now.child("startedAt").value !is Number) throw e
                }
                matchmaking().child(code).removeValue()
                OnlineSession(code, seat, uid)
            }
        }

        /**
         * Joins the oldest live Quick Match room (skipping and pruning disconnected or expired
         * ghost entries), or opens a new Quick Match waiting room if none is available.
         */
        suspend fun quickMatch(): QuickMatchResult {
            val uid = signIn()
            data class QueueEntry(val key: String, val uid: String?, val hostColor: String?, val createdAt: Long)

            val entries = network {
                val snap = matchmaking().get().await()
                snap.children.mapNotNull { child ->
                    val key = child.key ?: return@mapNotNull null
                    QueueEntry(
                        key = key,
                        uid = child.child("uid").value as? String,
                        hostColor = child.child("hostColor").value as? String,
                        createdAt = (child.child("createdAt").value as? Number)?.toLong() ?: Long.MAX_VALUE
                    )
                }.sortedBy { it.createdAt }
            }

            for (entry in entries) {
                val candidate = OnlineProtocol.normalizeCode(entry.key)
                if (!OnlineProtocol.isValidCode(candidate)) {
                    matchmaking().child(entry.key).removeValue()
                    continue
                }
                if (entry.uid == uid) continue
                if (entry.createdAt != Long.MAX_VALUE &&
                    estimatedServerNow() - entry.createdAt > OnlineProtocol.QUICK_MATCH_MAX_AGE_MS
                ) {
                    matchmaking().child(entry.key).removeValue()
                    continue
                }
                val live = network {
                    val meta = rooms().child(candidate).child("meta").get().await()
                    val status = meta.child("status").value as? String
                    val metaCreated = (meta.child("createdAt").value as? Number)?.toLong()
                    val hostColorKey = (meta.child("hostColor").value as? String) ?: entry.hostColor
                    if (!meta.exists() ||
                        status != OnlineProtocol.STATUS_WAITING ||
                        (hostColorKey != "red" && hostColorKey != "black") ||
                        (metaCreated != null && estimatedServerNow() - metaCreated > OnlineProtocol.QUICK_MATCH_MAX_AGE_MS)
                    ) {
                        false
                    } else {
                        val conn = rooms().child(candidate)
                            .child("players")
                            .child(hostColorKey)
                            .child("connected")
                            .get()
                            .await()
                        conn.value == true
                    }
                }
                if (!live) {
                    matchmaking().child(entry.key).removeValue()
                    continue
                }
                try {
                    val session = join(candidate)
                    matchmaking().child(entry.key).removeValue()
                    return QuickMatchResult(session, matchedImmediately = true)
                } catch (e: OnlineException) {
                    if (e.reason == Reason.FULL || e.reason == Reason.NOT_FOUND || e.reason == Reason.FINISHED) {
                        matchmaking().child(entry.key).removeValue()
                        continue
                    }
                    throw e
                }
            }

            val color = if (java.security.SecureRandom().nextBoolean()) PieceColor.RED else PieceColor.BLACK
            val session = create(color, quickMatch = true)
            return QuickMatchResult(session, matchedImmediately = false)
        }

        /** This player's seat in [code], if they have one (they can read the room only then). */
        private suspend fun findOwnSeat(code: String, uid: String): OnlineSession? {
            val room = try {
                rooms().child(code).get().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Refused: the room is not this player's. Anything else (offline, say) is worth
                // another try, not "the room is full".
                if (isPermissionDenied(e)) return null
                throw OnlineException(Reason.NETWORK, e)
            }
            for (color in PieceColor.values()) {
                if (room.child("players").child(OnlineProtocol.colorKey(color)).child("uid").value == uid) {
                    return OnlineSession(code, color, uid)
                }
            }
            return null
        }

        /**
         * Picks up the game in room [code] on [color] after the app was away: the room as it is
         * now, or null if it is gone or no longer this player's (signed in afresh, say).
         */
        suspend fun resume(code: String, color: PieceColor): Snapshot? {
            val uid = signIn()
            // Refused means the room is gone or no longer has this player in it; anything else
            // (offline, say) is worth another try, and is thrown as NETWORK.
            val room = network {
                try {
                    rooms().child(code).get().await()
                } catch (e: Exception) {
                    if (isPermissionDenied(e)) null else throw e
                }
            } ?: return null
            if (!room.exists()) return null
            if (room.child("players").child(OnlineProtocol.colorKey(color)).child("uid").value != uid) return null
            val session = OnlineSession(code, color, uid)
            // The friend's seat as the room has it now, until the seat listener reports (see leave).
            val theirSeat = room.child("players").child(OnlineProtocol.colorKey(color.opposite()))
            session.opponentSeatedAtResume = theirSeat.child("uid").value is String
            session.opponentLeft = RoomExit.seatLeft(session.opponentSeatedAtResume, theirSeat.hasChild("connected"))
            return Snapshot(
                session,
                room.child("meta/status").value as? String,
                OnlineProtocol.decodeMoves(room.child("moves").value),
                OnlineProtocol.decodeResult(room.child("result").value)
            )
        }
    }
}

/**
 * Whether leaving clears the room away (OnlineSession.leave), apart from Firebase so the tests
 * can check it. The rules (database.rules.json in the web repo) allow only `uid` and `connected`
 * under a seat, so leaving is marked by a seat that keeps its uid and has no `connected`; a seat
 * never loses it otherwise (presence only sets it true or false).
 */
internal object RoomExit {
    /** A seated player ([seated]) whose seat has no `connected` ([hasConnected] false) has left. */
    fun seatLeft(seated: Boolean, hasConnected: Boolean): Boolean = seated && !hasConnected

    /**
     * Delete the room on leaving: nobody else ever sat in it, or the game is over and the friend
     * has left too. A friend who is only offline keeps the room, to come back to the result.
     */
    fun deletesRoom(opponentJoined: Boolean, roomFinished: Boolean, opponentLeft: Boolean): Boolean =
        !opponentJoined || (roomFinished && opponentLeft)
}

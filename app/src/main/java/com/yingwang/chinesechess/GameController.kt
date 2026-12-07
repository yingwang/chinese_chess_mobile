package com.yingwang.chinesechess

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.yingwang.chinesechess.ai.ChessAI
import com.yingwang.chinesechess.audio.GameAudioManager
import com.yingwang.chinesechess.ai.MatePattern
import com.yingwang.chinesechess.ai.MatePatterns
import com.yingwang.chinesechess.ai.Opening
import com.yingwang.chinesechess.ai.OpeningNames
import com.yingwang.chinesechess.ai.PikafishEngine
import com.yingwang.chinesechess.ai.Review
import com.yingwang.chinesechess.ai.WeakPlay
import com.yingwang.chinesechess.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Controls the game flow and AI interactions
 */
class GameController(
    private val context: Context,
    aiDifficulty: AIDifficulty = AIDifficulty.PROFESSIONAL,
    private val audio: GameAudioManager
) {
    private val difficulty: AIDifficulty = aiDifficulty
    /** Bumped whenever the position is reset, so a search finished against an old game is dropped. */
    private var gameGeneration = 0
    /** One conversation with the engine process at a time. */
    private val engineMutex = Mutex()

    /**
     * Engine view of the position from red's side: centipawns, or moves to mate
     * (positive = red mates). Null when the engine is unavailable.
     */
    data class Evaluation(val cpRed: Int?, val mateRed: Int?)
    /**
     * [candidates] above 1 makes the level choose among that many engine moves instead of
     * always the best (see [com.yingwang.chinesechess.ai.WeakPlay]); [spreadCp] is how far
     * from the best it is willing to stray.
     */
    enum class AIDifficulty(val pikafishDepth: Int, val candidates: Int = 1, val spreadCp: Int = 0) {
        NOVICE(4, candidates = 6, spreadCp = 100),
        LEARNER(4, candidates = 6, spreadCp = 60),
        BEGINNER(3),
        INTERMEDIATE(6),
        ADVANCED(10),
        PROFESSIONAL(15),
        MASTER(20),
        GRANDMASTER(0)        // Pikafish unlimited depth
    }

    enum class GameMode {
        PLAYER_VS_PLAYER,
        PLAYER_VS_AI,
        AI_VS_AI,
        /** Against a friend over the network (MainActivity and online.OnlineSession carry the moves). */
        ONLINE
    }

    /**
     * The clocks of an online game, worked out from the server's time of each move so that both
     * players see the same; replaces the local [GameClock] while one is set.
     */
    interface ClockSource {
        fun elapsed(side: PieceColor): Long
        /** The side whose time is running, or null once the game is over. */
        fun running(): PieceColor?
    }

    private var board = Board.createInitialBoard()
    private var initialBoard = Board.createInitialBoard()
    private var gameMode = GameMode.PLAYER_VS_AI
    /**
     * The side the engine plays. In an online game, the opponent's side: no engine plays it, but
     * everything that asks which side is the player's (the result, the review) reads it the same way.
     */
    private var aiColor = PieceColor.BLACK
    private val online: Boolean get() = gameMode == GameMode.ONLINE
    /** Set for an online game; see [ClockSource]. */
    var onlineClock: ClockSource? = null
    /** The study being solved, if this is endgame practice. */
    private var endgame: EndgameStudy? = null
    private val inEndgame: Boolean get() = endgame != null
    /** Set when the result is announced; cleared by anything that resets or rewinds the game. */
    private var gameOver = false
    /** How the game ended, once it has; null while it goes on (and after a study runs out of moves). */
    private var lastResult: GameResult? = null
    /**
     * Searches that show "thinking" (the AI's move, a hint) still running. Counted, because one
     * can outlive the game it was for while the next one has started.
     */
    private var thinkingCount = 0
    /** A search for the AI's move or a hint is in the engine right now (see [stopForegroundSearch]). */
    private var foregroundSearching = false
    private val fallbackAI: ChessAI = ChessAI(maxDepth = 3, timeLimit = 2000, quiescenceDepth = 2)
    private var pikafishEngine: PikafishEngine? = null
    /** The engine would not start; the built-in search plays for the rest of this controller. */
    private var engineFailed = false
    /** Engines whose process went away mid-game; after [MAX_ENGINE_LOSSES] no other is started. */
    private var enginesLost = 0
    /** Set by [destroy]: an engine still starting then is closed rather than kept. */
    private var destroyed = false
    /**
     * For a game picked up from a save: whether it was a challenge game, as saved with it. Null
     * for a game begun here, and for a save from before 2.6.1, which the setting decides as before.
     */
    var savedChallenge: Boolean? = null
        private set
    /**
     * Whether any AI move of this game came from the built-in 3-ply search ([fallbackAI]) because
     * the engine was unavailable. Every level plays the same then, so a challenge game is not
     * rated. Kept with a saved game; a save from an earlier version reads as false.
     */
    var fallbackPlayed = false
        private set

    private var moveHistory = mutableListOf<Move>()
    private var positionHashes = mutableListOf<Long>()
    private val coroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    /** Each side's thinking time; see [syncClock] for when it runs. */
    private val clock = GameClock(SystemClock::elapsedRealtime)
    private var redScore = 0
    private var blackScore = 0
    private val redCapturedPieces = mutableListOf<Piece>()
    private val blackCapturedPieces = mutableListOf<Piece>()

    // Replay state
    private var replayMode = false
    private var replayIndex = 0
    private var replayMoves = listOf<Move>()

    var onBoardUpdated: ((Board) -> Unit)? = null
    var onEvaluationUpdated: ((Evaluation?) -> Unit)? = null
    var onGameOver: ((GameResult) -> Unit)? = null
    var onAIThinking: ((Boolean) -> Unit)? = null
    var onMoveCompleted: ((Move) -> Unit)? = null
    var onStatsUpdated: ((GameStats) -> Unit)? = null
    var onMoveAnimationRequested: ((Move, Board) -> Unit)? = null
    /** The player made as many moves as the study allows without mating. */
    var onEndgameFailed: ((EndgameStudy) -> Unit)? = null

    data class GameStats(
        val redScore: Int,
        val blackScore: Int,
        val moveNumber: Int,
        val redCapturedPieces: List<Piece> = emptyList(),
        val blackCapturedPieces: List<Piece> = emptyList()
    )

    sealed class GameResult {
        /** The side that won; null for a draw. */
        abstract val winner: PieceColor?
        data class Checkmate(override val winner: PieceColor) : GameResult()
        /**
         * 困毙: the side to move is not in check but has no legal move. In xiangqi that loses,
         * just as being mated does; it is no draw.
         */
        data class Stalemate(override val winner: PieceColor) : GameResult()
        /** 长将: the loser checked with every move of the repeated cycle (see [Repetition]). */
        data class PerpetualCheck(override val winner: PieceColor) : GameResult()
        /** 长捉: the loser chased with every move of the repeated cycle (see [Repetition]). */
        data class PerpetualChase(override val winner: PieceColor) : GameResult()
        object RepetitionDraw : GameResult() {
            override val winner: PieceColor? get() = null
        }
        /**
         * The player gave up a game against the AI (see [resign]): the AI's side wins, with no
         * mate on the board to show it. An online resignation is the room's result, not this.
         */
        data class Resignation(override val winner: PieceColor) : GameResult()
    }

    fun setGameMode(mode: GameMode, aiColor: PieceColor = PieceColor.BLACK) {
        this.gameMode = mode
        this.aiColor = aiColor
    }

    fun startNewGame() {
        gameGeneration++
        interruptBackground()
        stopForegroundSearch()
        notes.clear()
        gameOver = false
        lastResult = null
        savedChallenge = null
        fallbackPlayed = false
        replayMode = false
        endgame = null
        board = Board.createInitialBoard()
        initialBoard = board.copy()
        moveHistory.clear()
        positionHashes.clear()
        positionHashes.add(board.getPositionHash())
        fallbackAI.clearCache()
        clock.reset()
        syncClock()
        redScore = 0
        blackScore = 0
        redCapturedPieces.clear()
        blackCapturedPieces.clear()
        onBoardUpdated?.invoke(board)
        updateStats()
        onEvaluationUpdated?.invoke(null)

        // Trigger AI move if needed
        if (shouldAIMove()) {
            makeAIMove()
        } else {
            refreshEvaluation()
        }
    }

    fun getCurrentBoard(): Board = board

    /** Position the current game started from (standard, or an endgame study). */
    fun getInitialBoard(): Board = initialBoard

    fun getMoveHistory(): List<Move> = moveHistory.toList()

    fun makePlayerMove(move: Move): Boolean {
        // Nothing more is played once the game is over, whatever the mode.
        if (replayMode || gameOver) return false
        // Online, only your own pieces, on your own turn.
        if (online && board.currentPlayer != aiColor.opposite()) return false

        // Validate move
        val legalMoves = board.getAllLegalMoves()
        if (move !in legalMoves) {
            return false
        }

        // A hint still being worked out is for the position this move leaves behind.
        stopForegroundSearch()
        playMove(move)

        // Check game over
        if (checkGameOver()) {
            return true
        }

        val study = endgame
        if (study != null && endgameMovesLeft() <= 0) {
            gameOver = true
            syncClock()
            forgetSavedGame()
            // Its sound is the end of the game's, played by the screen that shows it.
            onEndgameFailed?.invoke(study)
            return true
        }

        // AI's turn; its search reports the evaluation, otherwise ask for one.
        if (shouldAIMove()) {
            makeAIMove()
        } else {
            refreshEvaluation()
        }

        return true
    }

    /**
     * The opponent's move in an online game, as it came over the network. Played like one made
     * on this board (sound, animation, result), if it is legal and theirs to make; false otherwise.
     */
    fun applyRemoteMove(from: Position, to: Position): Boolean {
        if (!online || gameOver || replayMode) return false
        if (board.currentPlayer != aiColor) return false
        val move = board.getAllLegalMoves().firstOrNull { it.from == from && it.to == to } ?: return false
        playMove(move)
        checkGameOver()
        return true
    }

    /**
     * Sets up an online game with [myColor] as the player's side and plays [moves] onto the
     * opening without sound or animation: a new game, or one picked up again after the app
     * was away. Returns how many of the moves were legal and played; it stops at the first that
     * is not.
     */
    fun startOnlineGame(myColor: PieceColor, moves: List<Pair<Position, Position>> = emptyList()): Int {
        gameGeneration++
        interruptBackground()
        stopForegroundSearch()
        notes.clear()
        gameOver = false
        lastResult = null
        savedChallenge = null
        fallbackPlayed = false
        replayMode = false
        endgame = null
        gameMode = GameMode.ONLINE
        aiColor = myColor.opposite()
        board = Board.createInitialBoard()
        initialBoard = board.copy()
        moveHistory.clear()
        positionHashes.clear()
        positionHashes.add(board.getPositionHash())
        redScore = 0
        blackScore = 0
        redCapturedPieces.clear()
        blackCapturedPieces.clear()
        var played = 0
        for ((from, to) in moves) {
            val move = board.getAllLegalMoves().firstOrNull { it.from == from && it.to == to } ?: break
            move.capturedPiece?.let { captured ->
                if (move.piece.color == PieceColor.RED) {
                    redScore += captured.type.baseValue
                    redCapturedPieces.add(captured)
                } else {
                    blackScore += captured.type.baseValue
                    blackCapturedPieces.add(captured)
                }
            }
            board.makeMoveInPlace(move)
            moveHistory.add(move)
            positionHashes.add(board.getPositionHash())
            played++
        }
        clock.reset()
        syncClock()
        onBoardUpdated?.invoke(board)
        updateStats()
        onEvaluationUpdated?.invoke(null)
        return played
    }

    /**
     * After [startOnlineGame] picked a game up again: if its moves already ended it (the app went
     * away before the result was out), announces the result through [onGameOver] as usual.
     */
    fun settleOnlineGame(): Boolean = online && !gameOver && checkGameOver()

    /** An online game ended away from this board (a resignation, or the result the other side wrote). */
    fun endOnlineGame() {
        if (!online) return
        gameOver = true
        syncClock()
    }

    /** The player's side in an online game. */
    fun onlineColor(): PieceColor = aiColor.opposite()

    /** Sound, animation, the move on the board and everything that follows it, but not the result. */
    private fun playMove(move: Move) {
        // Play appropriate sound
        if (move.capturedPiece != null) {
            audio.playCaptureSound()
        } else {
            audio.playMoveSound()
        }

        // Update score and captured pieces if capturing
        if (move.capturedPiece != null) {
            val captureValue = move.capturedPiece.type.baseValue
            if (move.piece.color == PieceColor.RED) {
                redScore += captureValue
                redCapturedPieces.add(move.capturedPiece)
            } else {
                blackScore += captureValue
                blackCapturedPieces.add(move.capturedPiece)
            }
        }

        // Request animation before mutating board state
        onMoveAnimationRequested?.invoke(move, board.copy())

        // Make the move
        board.makeMoveInPlace(move)
        moveHistory.add(move)
        positionHashes.add(board.getPositionHash())
        syncClock()

        // Check for check condition and play sound
        if (board.isInCheck(board.currentPlayer)) {
            audio.playCheckSound()
        }

        onBoardUpdated?.invoke(board)
        onMoveCompleted?.invoke(move)
        updateStats()
    }

    private fun shouldAIMove(): Boolean {
        return when (gameMode) {
            GameMode.PLAYER_VS_PLAYER -> false
            GameMode.PLAYER_VS_AI -> board.currentPlayer == aiColor
            GameMode.AI_VS_AI -> true
            GameMode.ONLINE -> false
        }
    }

    /**
     * The engine, started on first use. Starting runs to the end even if the caller is cancelled
     * meanwhile (the background analysis often is, when the player resumes a game or moves while
     * the engine is still loading): giving up half way left a running engine process behind,
     * about 230 MB each, and the next caller started another.
     */
    private suspend fun ensurePikafish(): PikafishEngine? {
        pikafishEngine?.let { engine ->
            if (engine.isAlive) return engine
            // Its process went away (PikafishEngine.isAlive): another is started, but not for ever.
            engine.close()
            pikafishEngine = null
            enginesLost++
        }
        if (destroyed || engineFailed || enginesLost >= MAX_ENGINE_LOSSES) return null
        return withContext(NonCancellable) {
            val engine = PikafishEngine(context)
            try {
                engine.start()
                if (destroyed) {
                    // The controller went while the engine started; nothing would ever close it.
                    engine.close()
                    null
                } else {
                    pikafishEngine = engine
                    engine
                }
            } catch (e: Exception) {
                Log.e("GameController", "Failed to start Pikafish", e)
                engine.close()
                // Not tried again on every move (an unpacking that failed for want of room would
                // be tried each time); the built-in search plays until the next start of the app.
                engineFailed = true
                null
            }
        }
    }

    fun makeAIMove() {
        if (gameOver || replayMode || !shouldAIMove() || board.isCheckmate() || board.isStalemate()) return
        // Two AIs do not play on while the app is out of sight (moves, sounds and the engine all
        // going on unwatched); the game waits and continues when the app is back (setInForeground).
        if (gameMode == GameMode.AI_VS_AI && !inForeground) {
            aiVsAiPaused = true
            return
        }
        // The AI's turn comes before looking back over the game.
        interruptBackground()
        // Taken now, not when the coroutine starts: a game set up in the same breath (a study, or
        // an online game, begun straight from a replay) must not have this move played in it.
        val generation = gameGeneration
        val sideToMove = board.currentPlayer

        thinking(true)

        coroutineScope.launch {
            try {
                if (generation != gameGeneration) return@launch
                val thinkStart = System.currentTimeMillis()
                val found = searchBestMove(null)
                var move = found.move
                var score = found.score
                // Whether the built-in search stood in for the engine in this turn (see fallbackPlayed).
                var fallback = found.fallback
                // A new game, an undo or a replay came meanwhile: this move is for a board gone.
                if (generation != gameGeneration || board.currentPlayer != sideToMove) return@launch

                // A move that repeats a position a third time ends the game, judged by the
                // rules of repetition (Repetition): a loss for the side that checked or chased
                // all along, otherwise a draw. A repetition that wins is taken whenever one is
                // on offer.
                val legal = board.getAllLegalMoves()
                val winning = legal.firstOrNull { repetitionAfter(it)?.winner == sideToMove }
                if (winning != null) {
                    move = winning
                    score = null
                }
                // Shuffling: the engine happily walks a piece back and forth when nothing is
                // pressing, which reads as dithering. If the chosen move revisits a position
                // or reverses its own last move, search again with those moves off the table
                // and take the alternative when it costs little. A third occurrence of a
                // position is avoided regardless of score: a drawn one while a fresh move
                // exists, a losing one while any move that does not lose exists.
                if (move != null && winning == null && (timesSeenAfter(move) >= 1 || looksLikeShuffling(move, sideToMove))) {
                    val repeated = repetitionAfter(move)
                    val loses = repeated != null && repeated.winner == sideToMove.opposite()
                    val fresh = legal.filter { timesSeenAfter(it) == 0 && !looksLikeShuffling(it, sideToMove) }
                    val candidates = if (fresh.isNotEmpty() || !loses) fresh
                        else legal.filter { it != move && repetitionAfter(it)?.winner != sideToMove.opposite() }
                    val alternative = searchBestMove(candidates)
                    fallback = fallback || alternative.fallback
                    if (alternative.move != null && (repeated != null || acceptableAlternative(score, alternative.score))) {
                        move = alternative.move
                        score = alternative.score
                    }
                }

                if (move != null) {
                    // A reply that lands the instant the player lifts a finger reads as a glitch;
                    // hold it back so every AI move takes at least MIN_THINK_MS.
                    val elapsed = System.currentTimeMillis() - thinkStart
                    if (elapsed < MIN_THINK_MS) delay(MIN_THINK_MS - elapsed)
                    if (generation == gameGeneration && board.currentPlayer == sideToMove) {
                        // Noted before the move is played: a move that ends the game has its
                        // result shown at once, and the result reads this.
                        if (fallback) fallbackPlayed = true
                        // The root score of the search is the engine's view of the line it chose.
                        onEvaluationUpdated?.invoke(toRedPerspective(score, sideToMove))
                        applyAIMove(move)
                    }
                }
            } finally {
                thinking(false)
            }
        }
    }

    private fun thinking(on: Boolean) {
        thinkingCount = (thinkingCount + if (on) 1 else -1).coerceAtLeast(0)
        onAIThinking?.invoke(thinkingCount > 0)
    }

    /**
     * Stops the AI's or a hint's search in hand, so the engine is free at once for what replaced
     * it; the search returns early and its caller sees the game has moved on.
     */
    private fun stopForegroundSearch() {
        if (foregroundSearching) pikafishEngine?.stopSearch()
    }

    private suspend fun <T> foregroundSearch(block: suspend () -> T): T {
        foregroundSearching = true
        try {
            return block()
        } finally {
            foregroundSearching = false
        }
    }

    /**
     * The AI's move from [searchBestMove], with its root score for the side to move when Pikafish
     * produced it; [fallback] when the engine was unavailable and the built-in search found it.
     */
    private class AISearch(val move: Move?, val score: PikafishEngine.Score?, val fallback: Boolean = false)

    /**
     * Engine search, optionally restricted to [candidates]; null means every legal move.
     * Says whether the built-in search had to stand in, so the game can be left unrated.
     */
    private suspend fun searchBestMove(candidates: List<Move>?): AISearch {
        if (candidates != null && candidates.isEmpty()) return AISearch(null, null)
        // An endgame study is only a study against the best defence, whatever the level.
        val depth = when {
            inEndgame -> ENDGAME_DEFENCE_DEPTH
            difficulty.pikafishDepth > 0 -> difficulty.pikafishDepth
            else -> 0
        }
        val timeMs = if (depth == 0) 10000L else 0L  // 棋圣: 10s unlimited
        val fromEngine = engineMutex.withLock {
            val engine = ensurePikafish() ?: return@withLock null
            if (difficulty.candidates > 1 && !inEndgame) {
                val options = foregroundSearch { engine.findCandidates(board, depth, difficulty.candidates, candidates) }
                val choice = WeakPlay.pick(options, difficulty.spreadCp) ?: return@withLock null
                return@withLock choice to options.first { it.first == choice }.second
            }
            val move = foregroundSearch { engine.findBestMove(board, depth = depth, moveTimeMs = timeMs, searchMoves = candidates) }
            if (move != null) move to engine.lastScore else null
        }
        if (fromEngine != null) return AISearch(fromEngine.first, fromEngine.second)
        return AISearch(fallbackAI.findBestMove(board, moveHistory, allowedMoves = candidates), null, fallback = true)
    }

    private fun toRedPerspective(score: PikafishEngine.Score?, sideToMove: PieceColor): Evaluation? {
        if (score == null) return null
        val sign = if (sideToMove == PieceColor.RED) 1 else -1
        return Evaluation(cpRed = score.cp?.let { it * sign }, mateRed = score.mate?.let { it * sign })
    }

    /**
     * Shallow engine evaluation of [target] (the live board by default), published through
     * [onEvaluationUpdated] unless the game moved on while it ran.
     */
    private fun refreshEvaluation(target: Board = board) {
        // No engine help while an online game is being played; a review afterwards is fine.
        if (online && !gameOver) return
        val snapshot = target.copy()
        if (snapshot.isCheckmate() || snapshot.isStalemate()) return
        val generation = gameGeneration
        val moveCount = moveHistory.size
        val replayAt = replayIndex
        coroutineScope.launch {
            val score = engineMutex.withLock {
                // Scrubbing through a replay queues a look at every position passed; only the
                // one still on the board is worth the engine's time.
                if (generation != gameGeneration || moveCount != moveHistory.size || replayAt != replayIndex) return@withLock null
                val engine = ensurePikafish() ?: return@withLock null
                engine.evaluate(snapshot, depth = 10)
            }
            if (generation == gameGeneration && moveCount == moveHistory.size && replayAt == replayIndex) {
                onEvaluationUpdated?.invoke(toRedPerspective(score, snapshot.currentPlayer))
            }
        }
    }

    private suspend fun applyAIMove(finalMove: Move) {
        if (finalMove.capturedPiece != null) audio.playCaptureSound() else audio.playMoveSound()

        val captured = finalMove.capturedPiece
        if (captured != null) {
            val captureValue = captured.type.baseValue
            if (finalMove.piece.color == PieceColor.RED) {
                redScore += captureValue
                redCapturedPieces.add(captured)
            } else {
                blackScore += captureValue
                blackCapturedPieces.add(captured)
            }
        }

        // Request animation before mutating board state
        onMoveAnimationRequested?.invoke(finalMove, board.copy())

        board.makeMoveInPlace(finalMove)
        moveHistory.add(finalMove)
        positionHashes.add(board.getPositionHash())
        syncClock()

        if (board.isInCheck(board.currentPlayer)) audio.playCheckSound()

        onBoardUpdated?.invoke(board)
        onMoveCompleted?.invoke(finalMove)
        updateStats()

        if (!checkGameOver() && gameMode == GameMode.AI_VS_AI) {
            val generation = gameGeneration
            delay(500) // Brief pause for visualization
            // Not if a new game, a replay or a take-back came during the pause: the old game's next
            // move would be played in whatever is on the board now.
            if (generation == gameGeneration) makeAIMove()
        }
    }

    /** How many times the position after [move] has already occurred in this game. */
    private fun timesSeenAfter(move: Move): Int {
        val testBoard = board.copy()
        testBoard.makeMoveInPlace(move)
        val hash = testBoard.getPositionHash()
        return positionHashes.count { it == hash }
    }

    /**
     * How the game would be judged if [move] were played now and repeated a position a third
     * time (see [Repetition]); null if it repeats nothing a third time.
     */
    private fun repetitionAfter(move: Move): GameResult? {
        val testBoard = board.copy()
        testBoard.makeMoveInPlace(move)
        val hash = testBoard.getPositionHash()
        if (positionHashes.count { it == hash } < 2) return null
        return Repetition.judge(initialBoard, moveHistory + move, positionHashes + hash)?.result
    }

    /** True if [move] undoes [side]'s previous move or repeats the one before that. */
    private fun looksLikeShuffling(move: Move, side: PieceColor): Boolean {
        val own = moveHistory.filter { it.piece.color == side }
        val last = own.lastOrNull() ?: return false
        if (last.from == move.to && last.to == move.from) return true
        val twoAgo = own.getOrNull(own.size - 2) ?: return false
        return twoAgo.from == move.from && twoAgo.to == move.to
    }

    /**
     * Whether an alternative to the engine's first choice is worth playing to avoid a
     * repetition: never give up a mate, never walk into one, otherwise within 60 cp.
     * Without scores (fallback search) any alternative is fine.
     */
    private fun acceptableAlternative(best: PikafishEngine.Score?, alt: PikafishEngine.Score?): Boolean {
        if (best == null || alt == null) return true
        best.mate?.let { return it < 0 }          // getting mated anyway: anything goes; mating: keep it
        alt.mate?.let { return it > 0 }           // alternative mates: fine; gets mated: no
        val bestCp = best.cp ?: return true
        val altCp = alt.cp ?: return true
        return altCp >= bestCp - 60
    }

    fun isGameOver(): Boolean = gameOver

    /** How the game ended (see [lastResult]). */
    fun result(): GameResult? = lastResult

    /**
     * The traditional name of the mate the game's last move gave ([MatePatterns]), worked out
     * from the game's own moves, so a replay on the board does not change it. Null while the
     * side to move is not mated, and for a mate that has no name the app knows.
     */
    fun matePattern(): MatePattern? {
        val last = moveHistory.lastOrNull() ?: return null
        return MatePatterns.name(positionAfter(moveHistory.size), last, moveHistory)
    }

    /** The name of the game's opening ([OpeningNames]); null for a study or an opening it does not know. */
    fun opening(): Opening? = OpeningNames.of(initialBoard, moveHistory)

    private fun checkGameOver(): Boolean {
        val result = resultOf(board, positionHashes, initialBoard, moveHistory)
        // Settled before the result is announced: the game-over dialog asks whether the game is
        // over, and the clocks stop on the last move.
        gameOver = result != null
        lastResult = result
        syncClock()
        if (result == null) return false
        // A finished game is not kept to be picked up again, however it ended: the AI's last
        // move can land while the app is in the background, after the save that was made then.
        forgetSavedGame()
        // No sound here: the end of the game that MainActivity shows has its own (EndingOverlay),
        // in step with what is on screen, and a beep here as well made two.
        onGameOver?.invoke(result)
        return true
    }

    /** Drops the saved game, the one on the board being over; an online game is never saved here. */
    private fun forgetSavedGame() {
        if (!online) deleteSavedGame(context)
    }

    /**
     * The player gives up the game against the AI: it ends at once as the AI's win
     * ([GameResult.Resignation]). As with any ending the clocks stop, the saved game goes and no
     * more moves are played, the AI's one in hand included. It is not announced through
     * [onGameOver]: the caller settles it (MainActivity.resignChallengeGame). Null, with nothing
     * done, when there is no such game to give up, so a game is resigned once at most.
     */
    fun resign(): GameResult? {
        val result = resignationOf(gameMode, inEndgame, gameOver, aiColor) ?: return null
        // The AI's move being worked out is for a game now over.
        gameGeneration++
        stopForegroundSearch()
        gameOver = true
        lastResult = result
        syncClock()
        forgetSavedGame()
        // The caller plays the loss's sound (MainActivity.resignChallengeGame).
        // As after a last move: the engine can look back over the game for a review.
        scheduleBackgroundAnalysis()
        return result
    }

    /**
     * Whether there is a move to take back: against the AI, one of the player's own (the AI's
     * opening move alone, when the player has black, is not one).
     */
    fun canUndo(): Boolean {
        if (online || moveHistory.isEmpty()) return false
        if (gameMode != GameMode.PLAYER_VS_AI) return true
        return moveHistory.any { it.piece.color != aiColor }
    }

    fun undoLastMove(): Boolean {
        // Not under a replay: the game behind it would change while the replay shows the old one.
        if (replayMode || !canUndo()) return false
        gameGeneration++
        stopForegroundSearch()
        gameOver = false
        lastResult = null

        // Against the AI, back to the player's last move: the AI's reply goes with it, if it has
        // made one (not when the player's move ended the game or the study). Otherwise one move.
        val movesToUndo = if (gameMode == GameMode.PLAYER_VS_AI && moveHistory.last().piece.color == aiColor) 2 else 1

        repeat(movesToUndo.coerceAtMost(moveHistory.size)) {
            moveHistory.removeAt(moveHistory.size - 1)
        }
        interruptBackground()
        notes.keys.removeAll { it > moveHistory.size }

        // Rebuild board and captured pieces from history
        board = initialBoard.copy()
        positionHashes.clear()
        positionHashes.add(board.getPositionHash())
        redScore = 0
        blackScore = 0
        redCapturedPieces.clear()
        blackCapturedPieces.clear()
        for (move in moveHistory) {
            if (move.capturedPiece != null) {
                val captureValue = move.capturedPiece.type.baseValue
                if (move.piece.color == PieceColor.RED) {
                    redScore += captureValue
                    redCapturedPieces.add(move.capturedPiece)
                } else {
                    blackScore += captureValue
                    blackCapturedPieces.add(move.capturedPiece)
                }
            }
            board.makeMoveInPlace(move)
            positionHashes.add(board.getPositionHash())
        }
        // The clocks keep the time already spent; the side now to move is charged from here on
        // (GameClock).
        syncClock()

        onBoardUpdated?.invoke(board)
        updateStats()
        // With two AIs, the one to move plays on.
        if (shouldAIMove()) makeAIMove() else refreshEvaluation()
        return true
    }

    fun startEndgame(study: EndgameStudy) {
        gameGeneration++
        interruptBackground()
        stopForegroundSearch()
        notes.clear()
        gameOver = false
        lastResult = null
        savedChallenge = null
        fallbackPlayed = false
        replayMode = false
        endgame = study
        board = Fen.parse(study.fen)
        initialBoard = board.copy()
        moveHistory.clear()
        positionHashes.clear()
        positionHashes.add(board.getPositionHash())
        fallbackAI.clearCache()
        redScore = 0
        blackScore = 0
        redCapturedPieces.clear()
        blackCapturedPieces.clear()
        gameMode = GameMode.PLAYER_VS_AI
        aiColor = board.currentPlayer.opposite()
        // A study is timed like any game, from zero on every attempt.
        clock.reset()
        syncClock()
        onBoardUpdated?.invoke(board)
        updateStats()
        onEvaluationUpdated?.invoke(null)
        if (!shouldAIMove()) refreshEvaluation()
    }

    fun getEndgame(): EndgameStudy? = endgame

    /** Moves the player still has to deliver mate in the current study. */
    fun endgameMovesLeft(): Int {
        val study = endgame ?: return 0
        val player = aiColor.opposite()
        return study.mateIn - moveHistory.count { it.piece.color == player }
    }

    /**
     * Sets the study up again and opens its solution in the replay, one move at a time.
     * Leaving the replay leaves the study at its start, ready to try.
     */
    fun showSolution(study: EndgameStudy) {
        startEndgame(study)
        val moves = mutableListOf<Move>()
        val walk = initialBoard.copy()
        for (uci in study.solution) {
            if (uci.length < 4) break
            val from = Position(9 - (uci[1] - '0'), uci[0] - 'a')
            val to = Position(9 - (uci[3] - '0'), uci[2] - 'a')
            val piece = walk.getPiece(from) ?: break
            val move = Move(from, to, piece, walk.getPiece(to))
            moves.add(move)
            walk.makeMoveInPlace(move)
        }
        if (moves.isEmpty()) return
        replayMode = true
        syncClock()
        replayMoves = moves
        replayIndex = 0
        rebuildBoardToIndex(0)
    }

    fun isEndgameMode(): Boolean = inEndgame

    // --- Replay Mode ---

    fun enterReplayMode(): Boolean {
        if (moveHistory.isEmpty()) return false
        // The game holds still while it is looked at: an AI move in flight is dropped and an
        // AI-vs-AI game pauses, so the moves under review do not change (see exitReplayMode).
        gameGeneration++
        interruptBackground()
        stopForegroundSearch()
        replayMode = true
        syncClock()
        replayMoves = moveHistory.toList()
        replayIndex = replayMoves.size
        return true
    }

    fun exitReplayMode() {
        gameGeneration++
        replayMode = false
        replayMoves = emptyList()
        replayIndex = 0
        syncClock()
        onBoardUpdated?.invoke(board)
        // The evaluation shown is of the last position looked at in the replay: cleared, then
        // read again for the game (the AI's move reports its own), so it is not left standing
        // as if it were the game's.
        onEvaluationUpdated?.invoke(null)
        // Pick the game up where it stopped: the AI moves on if it is its turn.
        if (!gameOver && !board.isCheckmate() && !board.isStalemate() && shouldAIMove()) makeAIMove()
        else {
            refreshEvaluation()
            scheduleBackgroundAnalysis()
        }
    }

    fun isInReplayMode() = replayMode

    fun replayStepBack(): Boolean {
        if (!replayMode || replayIndex <= 0) return false
        replayIndex--
        rebuildBoardToIndex(replayIndex)
        return true
    }

    fun replayStepForward(): Boolean {
        if (!replayMode || replayIndex >= replayMoves.size) return false
        replayIndex++
        rebuildBoardToIndex(replayIndex)
        return true
    }

    fun replayToStart() {
        if (!replayMode) return
        replayIndex = 0
        rebuildBoardToIndex(0)
    }

    fun replayToEnd() {
        if (!replayMode) return
        replayIndex = replayMoves.size
        rebuildBoardToIndex(replayIndex)
    }

    fun getReplayIndex(): Int = replayIndex

    fun getReplayLength(): Int = replayMoves.size

    /** Shows the position after [index] moves of the game being replayed. */
    fun replayGoTo(index: Int) {
        if (!replayMode) return
        replayIndex = index.coerceIn(0, replayMoves.size)
        rebuildBoardToIndex(replayIndex)
    }

    fun getReplayInfo(): String =
        if (replayMode) context.getString(R.string.replay_progress, replayIndex, replayMoves.size) else ""

    private fun rebuildBoardToIndex(index: Int) {
        val tempBoard = initialBoard.copy()
        for (i in 0 until index) {
            tempBoard.makeMoveInPlace(replayMoves[i])
        }
        val lastReplayMove = if (index > 0) replayMoves[index - 1] else null
        onBoardUpdated?.invoke(tempBoard)
        if (lastReplayMove != null) {
            onMoveCompleted?.invoke(lastReplayMove)
        }
        refreshEvaluation(tempBoard)
    }

    fun getGameMode(): GameMode = gameMode

    fun getAIColor(): PieceColor = aiColor

    fun getDifficulty(): AIDifficulty = difficulty

    /** Time [side] has used so far in this game. */
    fun clockTime(side: PieceColor): Long =
        onlineClock?.takeIf { online }?.elapsed(side) ?: clock.elapsed(side)

    /** Both sides' time together. */
    fun totalClockTime(): Long = clockTime(PieceColor.RED) + clockTime(PieceColor.BLACK)

    /** The side whose clock runs while the app is in the foreground; null when both are stopped. */
    fun clockTurn(): PieceColor? {
        val source = onlineClock
        if (online && source != null) return if (gameOver) null else source.running()
        return clock.turn
    }

    /**
     * Only the side to move is charged, and nobody once the game is over or while a replay (or a
     * study's solution) is on the board. The pause for the background is separate ([setInForeground]).
     */
    private fun syncClock() {
        val stopped = replayMode || gameOver || board.isCheckmate() || board.isStalemate()
        clock.setTurn(if (stopped) null else board.currentPlayer)
    }

    /**
     * A game nobody has moved in starts its clock afresh: the time spent on the question asked
     * at the first launch is not the first player's thinking.
     */
    fun restartClockIfUnplayed() {
        if (moveHistory.isNotEmpty()) return
        clock.reset()
        syncClock()
    }

    fun isPlayerTurn(): Boolean {
        return when (gameMode) {
            GameMode.PLAYER_VS_PLAYER -> true
            GameMode.PLAYER_VS_AI -> board.currentPlayer != aiColor
            GameMode.AI_VS_AI -> false
            GameMode.ONLINE -> !gameOver && board.currentPlayer != aiColor
        }
    }

    private fun updateStats() {
        val stats = GameStats(
            redScore = redScore,
            blackScore = blackScore,
            moveNumber = moveHistory.size,
            redCapturedPieces = redCapturedPieces.toList(),
            blackCapturedPieces = blackCapturedPieces.toList()
        )
        onStatsUpdated?.invoke(stats)
        // Every change to the game ends here; the engine can look back while the player thinks.
        scheduleBackgroundAnalysis()
    }

    /** Saves the game on the board; [challenge] is whether it is a challenge game (see [savedChallenge]). */
    fun saveGame(context: Context, challenge: Boolean): Boolean {
        // An online game lives in the database and is picked up again from there (OnlineStore).
        if (online) return false
        try {
            val json = JSONObject()
            // The position the game started from, so an endgame study resumes on its own
            // board instead of having its moves replayed onto the opening.
            json.put("initialFen", Fen.format(initialBoard))
            endgame?.let { json.put("endgameId", it.id) }
            json.put("gameMode", gameMode.name)
            json.put("aiColor", aiColor.name)
            json.put("difficulty", difficulty.name)
            // Kept with the game, so a change of the setting afterwards does not make a practice
            // game (hints, take-backs) count, or a challenge game stop counting.
            json.put(KEY_CHALLENGE, challenge)
            // A key of its own, which older versions ignore and older saves lack (read as false).
            json.put(KEY_FALLBACK_PLAYED, fallbackPlayed)
            clock.writeTo(json)
            // The one total that saves before 2.4.8 kept, for an older version reading this one.
            json.put("elapsedMs", clock.total())

            val movesArray = JSONArray()
            for (move in moveHistory) {
                val moveJson = JSONObject()
                moveJson.put("fromRow", move.from.row)
                moveJson.put("fromCol", move.from.col)
                moveJson.put("toRow", move.to.row)
                moveJson.put("toCol", move.to.col)
                moveJson.put("pieceType", move.piece.type.name)
                moveJson.put("pieceColor", move.piece.color.name)
                if (move.capturedPiece != null) {
                    moveJson.put("capturedType", move.capturedPiece.type.name)
                    moveJson.put("capturedColor", move.capturedPiece.color.name)
                }
                movesArray.put(moveJson)
            }
            json.put("moves", movesArray)

            val prefs = context.getSharedPreferences("chess_save", Context.MODE_PRIVATE)
            prefs.edit().putString("saved_game", json.toString()).apply()
            return true
        } catch (e: Exception) {
            return false
        }
    }

    /**
     * Puts the saved game on the board, the AI moving on if it is its turn. False when there is
     * none, or it cannot be read or its moves do not fit ([savedMoves]); part of it may be on the
     * board by then, so the caller starts a new game instead (MainActivity.resumeSavedGame).
     */
    fun loadGame(context: Context): Boolean {
        gameGeneration++
        interruptBackground()
        stopForegroundSearch()
        notes.clear()
        gameOver = false
        lastResult = null
        fallbackPlayed = false
        // The evaluation on show is of the game this one replaces.
        onEvaluationUpdated?.invoke(null)
        try {
            val prefs = context.getSharedPreferences("chess_save", Context.MODE_PRIVATE)
            val jsonStr = prefs.getString("saved_game", null) ?: return false
            val json = JSONObject(jsonStr)

            // Restore game mode
            val savedMode = GameMode.valueOf(json.getString("gameMode"))
            // An online game is never saved here (saveGame): a save that says so is not ours.
            if (savedMode == GameMode.ONLINE) return false
            gameMode = savedMode
            aiColor = PieceColor.valueOf(json.getString("aiColor"))
            // Absent from a save before 2.6.1: the setting decides, as it did then.
            savedChallenge = if (json.has(KEY_CHALLENGE)) json.optBoolean(KEY_CHALLENGE) else null
            fallbackPlayed = savedFallbackPlayed(json)

            // Replay all moves from where the game started
            board = json.optString("initialFen").takeIf { it.isNotEmpty() }?.let { Fen.parse(it) }
                ?: Board.createInitialBoard()
            initialBoard = board.copy()
            endgame = json.optString("endgameId").takeIf { it.isNotEmpty() }?.let { EndgameStudies.byId(context, it) }
            // Read against the starting position before any is played: the game is resumed at
            // launch without a question now, so one whose moves do not fit is not resumed at all.
            // A move from an empty square used to be skipped and the rest played on regardless.
            val moves = savedMoves(initialBoard, json.getJSONArray("moves")) ?: return false
            replayMode = false
            moveHistory.clear()
            positionHashes.clear()
            positionHashes.add(board.getPositionHash())
            redScore = 0
            blackScore = 0
            redCapturedPieces.clear()
            blackCapturedPieces.clear()

            for (move in moves) {
                val capturedPiece = move.capturedPiece
                if (capturedPiece != null) {
                    val captureValue = capturedPiece.type.baseValue
                    if (move.piece.color == PieceColor.RED) {
                        redScore += captureValue
                        redCapturedPieces.add(capturedPiece)
                    } else {
                        blackScore += captureValue
                        blackCapturedPieces.add(capturedPiece)
                    }
                }

                board.makeMoveInPlace(move)
                moveHistory.add(move)
                positionHashes.add(board.getPositionHash())
            }

            // A game that was already over when saved (older versions kept those) comes back over,
            // quietly: its result was announced, and counted, the first time. At launch it is
            // then left for a new game (MainActivity.resumeSavedGame).
            lastResult = resultOf(board, positionHashes, initialBoard, moveHistory)
            gameOver = lastResult != null || (endgame != null && endgameMovesLeft() <= 0)

            // Each clock resumes where it stopped (from zero for a save that has no clocks).
            val (redMs, blackMs) = GameClock.savedTimes(json)
            clock.reset(redMs, blackMs)
            syncClock()
            onBoardUpdated?.invoke(board)
            updateStats()
            if (!shouldAIMove()) refreshEvaluation()

            // Trigger AI move if it's AI's turn
            if (shouldAIMove()) {
                makeAIMove()
            }
            return true
        } catch (e: Exception) {
            return false
        }
    }

    companion object {
        /** Floor on how long an AI move appears to take, so replies never look instant. */
        private const val MIN_THINK_MS = 900L

        /** Depth for scoring each position of a finished game, and for checking its mistakes. */
        private const val REVIEW_DEPTH = 8
        private const val REVIEW_BEST_DEPTH = 12
        /** At most this many suspected mistakes are checked at [REVIEW_BEST_DEPTH], worst first. */
        private const val REVIEW_VERIFY_LIMIT = 6
        /** How long the engine looks at a position the player stops on in a review, as for a hint. */
        private const val DEEP_LOOK_MS = 2000L

        /** Search depth for the defending side of an endgame study. */
        private const val ENDGAME_DEFENCE_DEPTH = 12

        /** Engine processes that may go away before the built-in search takes over for good. */
        private const val MAX_ENGINE_LOSSES = 2

        /** Whether a saved game is a challenge game (see [savedChallenge]). */
        private const val KEY_CHALLENGE = "challenge"
        /** Whether a saved game had a move from the built-in search (see [fallbackPlayed]). */
        internal const val KEY_FALLBACK_PLAYED = "fallbackPlayed"

        /** [fallbackPlayed] as saved with a game; false for a save from before it was kept. */
        internal fun savedFallbackPlayed(json: JSONObject): Boolean = json.optBoolean(KEY_FALLBACK_PLAYED, false)

        /**
         * The moves of a saved game ([saved], as [saveGame] writes them), read from [start], the
         * position it began from: each with the piece that moved and the one it took. Null when
         * they do not fit that position (a square off the board, none or another piece on the
         * square moved from) or a field is missing: not a game to put back on the board.
         * Whether each move is legal is not asked; the engine's were never checked against the
         * app's own rules when played, and a game it played must still load.
         */
        internal fun savedMoves(start: Board, saved: JSONArray): List<Move>? {
            val board = start.copy()
            val moves = ArrayList<Move>(saved.length())
            try {
                for (i in 0 until saved.length()) {
                    val moveJson = saved.getJSONObject(i)
                    val from = Position(moveJson.getInt("fromRow"), moveJson.getInt("fromCol"))
                    val to = Position(moveJson.getInt("toRow"), moveJson.getInt("toCol"))
                    if (!to.isValid()) return null
                    val piece = board.getPiece(from) ?: return null
                    // The save names the piece too; one from before it did has nothing to compare.
                    val type = moveJson.optString("pieceType")
                    val color = moveJson.optString("pieceColor")
                    if (type.isNotEmpty() && type != piece.type.name) return null
                    if (color.isNotEmpty() && color != piece.color.name) return null
                    val move = Move(from, to, piece, board.getPiece(to))
                    board.makeMoveInPlace(move)
                    moves.add(move)
                }
            } catch (e: JSONException) {
                return null
            }
            return moves
        }

        /**
         * The result when the player gives up ([resign]): the AI's win, in a game against it that
         * is still on. Null for anything else: a game already over, a study, two players, two
         * AIs, or an online game, whose resignation goes through its room.
         */
        internal fun resignationOf(mode: GameMode, study: Boolean, over: Boolean, aiColor: PieceColor): GameResult.Resignation? =
            if (mode == GameMode.PLAYER_VS_AI && !study && !over) GameResult.Resignation(aiColor) else null

        /**
         * How the game stands on [board], reached from [start] by [moves] through the positions
         * [positionHashes] (one per position, the last of them [board]'s): over with a result,
         * or null while it goes on. A side with no legal move has lost, in check (mate) or not
         * (困毙). The same position a third time is judged by the moves of the cycle that
         * repeated it ([Repetition]): a loss for the side that checked or chased with every
         * move (长将, 长捉), otherwise a draw.
         */
        fun resultOf(board: Board, positionHashes: List<Long>, start: Board, moves: List<Move>): GameResult? {
            val toMove = board.currentPlayer
            if (board.getAllLegalMoves().isEmpty()) {
                return if (board.isInCheck(toMove)) GameResult.Checkmate(toMove.opposite()) else GameResult.Stalemate(toMove.opposite())
            }
            return Repetition.judge(start, moves, positionHashes)?.result
        }

        /** Difficulty stored with the saved game, so resuming rebuilds the same opponent. */
        fun savedDifficulty(context: Context): AIDifficulty? {
            val prefs = context.getSharedPreferences("chess_save", Context.MODE_PRIVATE)
            val jsonStr = prefs.getString("saved_game", null) ?: return null
            return try {
                AIDifficulty.valueOf(JSONObject(jsonStr).getString("difficulty"))
            } catch (_: Exception) {
                null
            }
        }
    }

    fun hasSavedGame(context: Context): Boolean {
        val prefs = context.getSharedPreferences("chess_save", Context.MODE_PRIVATE)
        return prefs.contains("saved_game")
    }

    fun deleteSavedGame(context: Context) {
        val prefs = context.getSharedPreferences("chess_save", Context.MODE_PRIVATE)
        prefs.edit().remove("saved_game").apply()
    }

    // ── Analysis while the game is played ──
    // While the player thinks the engine would sit idle, so it looks at the positions of the game
    // instead, newest first, at the depth the review checks mistakes with. The review afterwards
    // then has most positions ready, and deeper than a review from scratch could afford. The AI's
    // turn, a hint, a replay and leaving the app all come first: the search in hand is stopped
    // and the engine handed over at once.

    /** Search results by the number of moves played before the position. */
    private val notes = mutableMapOf<Int, Pair<PikafishEngine.Score?, Move?>>()

    private var backgroundJob: Job? = null
    private var backgroundSearching = false
    private var backgroundAllowed = true
    /** Whether the app is in sight (see [setInForeground]). */
    private var inForeground = true
    /** An AI-vs-AI game held still while the app was out of sight; it plays on once the app is back. */
    private var aiVsAiPaused = false

    /**
     * Called as the app goes to the background and comes back: the clocks stop and pick up again
     * where they were, and the engine does no work of its own while the app is out of sight.
     * Two AIs playing each other stop too, and go on from the position on the board on return:
     * they used to play the game out in the background, with every move's sound.
     */
    fun setInForeground(inForeground: Boolean) {
        this.inForeground = inForeground
        clock.setPaused(!inForeground)
        backgroundAllowed = inForeground
        if (inForeground) {
            scheduleBackgroundAnalysis()
            if (aiVsAiPaused) {
                aiVsAiPaused = false
                makeAIMove()
            }
        } else {
            interruptBackground()
            if (gameMode == GameMode.AI_VS_AI && !gameOver && !replayMode) {
                // The move being worked out is dropped (its search stopped, so the engine rests),
                // and so is the next one waiting out the pause between moves: both check the
                // generation before they play (makeAIMove, applyAIMove).
                gameGeneration++
                stopForegroundSearch()
                aiVsAiPaused = true
            }
        }
    }

    private fun positionAfter(index: Int): Board {
        val position = initialBoard.copy()
        for (i in 0 until index.coerceAtMost(moveHistory.size)) position.makeMoveInPlace(moveHistory[i])
        return position
    }

    private fun scheduleBackgroundAnalysis() {
        if (!backgroundAllowed || replayMode || backgroundJob?.isActive == true) return
        if (online && !gameOver) return
        backgroundJob = coroutineScope.launch {
            while (isActive) {
                if (replayMode || (!gameOver && shouldAIMove())) break
                val index = (moveHistory.size downTo 0).firstOrNull { it !in notes } ?: break
                val generation = gameGeneration
                val position = positionAfter(index)
                // No legal move, mate or 困毙: lost, with nothing to search.
                val result = if (position.getAllLegalMoves().isEmpty()) PikafishEngine.Score(cp = null, mate = 0) to null
                else engineMutex.withLock {
                    val engine = ensurePikafish() ?: return@withLock null
                    backgroundSearching = true
                    try {
                        // Kept only from an engine that lived through the search.
                        engine.analyse(position, depth = REVIEW_BEST_DEPTH).takeIf { engine.isAlive }
                    } finally {
                        backgroundSearching = false
                    }
                } ?: break
                if (generation == gameGeneration && index <= moveHistory.size) notes[index] = result
            }
        }
    }

    /** Hands the engine back at once: stops the background search in hand and the loop. */
    private fun interruptBackground() {
        val job = backgroundJob ?: return
        backgroundJob = null
        if (job.isActive) {
            job.cancel()
            if (backgroundSearching) pikafishEngine?.stopSearch()
        }
    }

    /**
     * The move by [player] that cost the most, judged by the engine, with what it should
     * have been. [delta] is how far the position fell in centipawns from the player's side.
     */
    data class Mistake(val index: Int, val played: Move, val better: Move?, val before: Evaluation?, val after: Evaluation?, val delta: Int)

    /**
     * Red-side readings and the engine's move for every position of a game, the moves a deeper
     * search confirmed as mistakes or blunders, and the player's costliest move among those.
     */
    data class Analysis(
        val evals: List<Evaluation?>,
        /** The engine's choice in each position (none in the last). */
        val best: List<Move?>,
        /** Moves confirmed by the deeper search, by the index of the position they were played from. */
        val verdicts: Map<Int, Review.Verdict>,
        val mistake: Mistake?
    )

    private var analysisJob: Job? = null

    /** Stops a review in progress, so the game it belongs to can have the engine back. */
    fun cancelAnalysis() {
        analysisJob?.cancel()
        analysisJob = null
    }

    /**
     * Searches one position, taking the engine for that search alone, so a game picked up again
     * meanwhile (or a hint) waits for one search at most, never for a whole review. Null when
     * the engine is unavailable.
     */
    private suspend fun searchPosition(position: Board, depth: Int = 0, moveTimeMs: Long = 0): Pair<PikafishEngine.Score?, Move?>? {
        // The side to move has no legal move (mate or 困毙) and has lost.
        if (position.getAllLegalMoves().isEmpty()) return PikafishEngine.Score(cp = null, mate = 0) to null
        return engineMutex.withLock {
            val engine = ensurePikafish() ?: return@withLock null
            engine.analyse(position, depth, moveTimeMs).takeIf { engine.isAlive }
        }
    }

    /**
     * Reviews the game on the board. Every position is searched at [REVIEW_DEPTH] for the graph
     * and the engine's move; a search that shallow is good to a few percent of the game, so the
     * moves it takes for mistakes (the [player]'s, or both sides' when [player] is null) are
     * searched again at [REVIEW_BEST_DEPTH], before and after, and only those the deeper look
     * agrees on are named. [onProgress] reports each search, [onDone] the result (null when the
     * engine is unavailable); neither is called once [cancelAnalysis] has stopped the review.
     * Both run off the main thread.
     */
    fun analyzeGame(
        player: PieceColor?,
        onProgress: (verifying: Boolean, done: Int, total: Int) -> Unit,
        onDone: (Analysis?) -> Unit
    ) {
        cancelAnalysis()
        interruptBackground()
        val moves = moveHistory.toList()
        val start = initialBoard.copy()
        // Positions already looked at while the game was played need no search now.
        val noted = notes.toMap()
        analysisJob = coroutineScope.launch {
            // makeMove keeps the side to move (it is for trying moves out); these need the turn to pass.
            val positions = mutableListOf(start.copy())
            for (m in moves) positions.add(positions.last().copy().also { it.makeMoveInPlace(m) })

            val scores = ArrayList<PikafishEngine.Score?>(positions.size)
            val best = ArrayList<Move?>(positions.size)
            val deep = BooleanArray(positions.size) { it in noted }
            val missing = positions.indices.count { !deep[it] }
            var searched = 0
            for ((i, position) in positions.withIndex()) {
                val (score, move) = noted[i] ?: searchPosition(position, depth = REVIEW_DEPTH) ?: run {
                    onDone(null)
                    return@launch
                }
                scores.add(score)
                best.add(move)
                if (!deep[i]) onProgress(false, ++searched, missing)
            }

            // What each move cost its player, as a share of the game (see Review): judged by the
            // share, not centipawns, because in a lost game the biggest centipawn drops come
            // after the game was already gone.
            fun cost(i: Int): Double? {
                val before = scores[i] ?: return null
                val after = scores[i + 1] ?: return null
                return Review.cost(before, after)
            }
            val suspects = moves.indices
                .filter { i -> (player == null || moves[i].piece.color == player) && (cost(i) ?: 0.0) >= Review.MISTAKE }
                .sortedByDescending { cost(it) }
                .take(REVIEW_VERIFY_LIMIT)
            val verdicts = mutableMapOf<Int, Review.Verdict>()
            val confirmed = mutableMapOf<Int, Double>()
            for ((k, i) in suspects.withIndex()) {
                if (!deep[i]) {
                    val before = searchPosition(positions[i], depth = REVIEW_BEST_DEPTH) ?: break
                    before.first?.let { scores[i] = it }
                    before.second?.let { best[i] = it }
                    deep[i] = true
                }
                if (!deep[i + 1]) {
                    val after = searchPosition(positions[i + 1], depth = REVIEW_BEST_DEPTH) ?: break
                    after.first?.let { scores[i + 1] = it }
                    deep[i + 1] = true
                }
                onProgress(true, k + 1, suspects.size)
                val c = cost(i) ?: continue
                val verdict = Review.verdict(c)
                if (verdict == Review.Verdict.MISTAKE || verdict == Review.Verdict.BLUNDER) {
                    verdicts[i] = verdict
                    confirmed[i] = c
                }
            }

            val evals = scores.mapIndexed { i, sc ->
                if (sc?.mate == 0) {
                    // The side to move is mated, or has no move at all: a decided game for the other side.
                    Evaluation(cpRed = null, mateRed = if (positions[i].currentPlayer == PieceColor.RED) -1 else 1)
                } else toRedPerspective(sc, positions[i].currentPlayer)
            }
            val worst = if (player == null) null else confirmed.maxByOrNull { it.value }?.key
            val mistake = worst?.let { index ->
                // After the move it is the opponent's turn, so their score is the player's loss.
                val delta = WeakPlay.comparable(scores[index]!!) + WeakPlay.comparable(scores[index + 1]!!)
                Mistake(
                    index = index,
                    played = moves[index],
                    better = best[index]?.takeIf { it.from != moves[index].from || it.to != moves[index].to },
                    before = evals[index],
                    after = evals[index + 1],
                    delta = delta
                )
            }
            onDone(Analysis(evals, best, verdicts, mistake))
        }
    }

    /**
     * A longer look at the position after [index] moves of the game being replayed, as long as
     * a hint takes: the engine's move there. Null when the engine is unavailable.
     */
    fun deepLook(index: Int, onDone: (Move?) -> Unit): Job {
        val position = initialBoard.copy()
        for (i in 0 until index.coerceAtMost(moveHistory.size)) position.makeMoveInPlace(moveHistory[i])
        return coroutineScope.launch {
            onDone(searchPosition(position, moveTimeMs = DEEP_LOOK_MS)?.second)
        }
    }

    /**
     * The engine's move for the position on the board, through [callback]; null if there is
     * none. Not called at all if the position changed while the hint was worked out (the player
     * moved, or a new game began): the move would be for a board no longer there.
     */
    fun getHint(callback: (Move?) -> Unit) {
        if (replayMode || gameOver || board.isCheckmate() || board.isStalemate()) {
            callback(null)
            return
        }

        val position = board.copy()
        val history = moveHistory.toList()
        val sideToMove = position.currentPlayer
        val index = moveHistory.size
        val generation = gameGeneration
        fun stillCurrent() = generation == gameGeneration && index == moveHistory.size

        thinking(true)
        interruptBackground()
        coroutineScope.launch {
            try {
                val fromEngine = engineMutex.withLock {
                    if (!stillCurrent()) return@withLock null
                    val engine = ensurePikafish() ?: return@withLock null
                    val move = foregroundSearch { engine.findBestMove(position, moveTimeMs = 2000) }
                    if (move != null) move to engine.lastScore else null
                }
                if (!stillCurrent()) return@launch
                if (fromEngine != null) {
                    // A hint is as deep a look as the review takes; keep it for the review.
                    notes[index] = fromEngine.second to fromEngine.first
                    onEvaluationUpdated?.invoke(toRedPerspective(fromEngine.second, sideToMove))
                    callback(fromEngine.first)
                } else {
                    val move = fallbackAI.findBestMove(position, history)
                    if (stillCurrent()) {
                        callback(move)
                    }
                }
            } finally {
                thinking(false)
                scheduleBackgroundAnalysis()
            }
        }
    }

    fun destroy() {
        destroyed = true
        coroutineScope.cancel()
        pikafishEngine?.close()
        pikafishEngine = null
    }
}

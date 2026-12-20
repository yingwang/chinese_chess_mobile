package com.yingwang.chinesechess

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.TextViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.yingwang.chinesechess.GameController.AIDifficulty
import com.yingwang.chinesechess.GameController.GameMode
import com.yingwang.chinesechess.ai.MatePattern
import com.yingwang.chinesechess.ai.Opening
import com.yingwang.chinesechess.ai.PikafishEngine
import com.yingwang.chinesechess.ai.Review
import com.yingwang.chinesechess.ai.ReviewScore
import com.yingwang.chinesechess.audio.GameAudioManager
import com.yingwang.chinesechess.model.Piece
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.online.OnlineProtocol
import com.yingwang.chinesechess.online.OnlineSession
import com.yingwang.chinesechess.online.OnlineStore
import com.yingwang.chinesechess.ui.BoardView
import com.yingwang.chinesechess.ui.ChessSheet
import com.yingwang.chinesechess.ui.EndingCue
import com.yingwang.chinesechess.ui.EndingMood
import com.yingwang.chinesechess.ui.EndingOverlay
import com.yingwang.chinesechess.ui.EvalBarView
import com.yingwang.chinesechess.ui.EvalGraphView
import com.yingwang.chinesechess.ui.ReviewCardView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        /** Mates farther away than this are shown as a plain "winning"/"losing". */
        private const val MATE_HINT_LIMIT = 3
        private const val KEY_DIFFICULTY = "difficulty"
        private const val KEY_CHALLENGE = "challenge"
        private const val KEY_SHOW_EVAL = "show_eval"
        private const val KEY_APPEARANCE = "appearance_mode"
        private const val DEFAULT_APPEARANCE = AppCompatDelegate.MODE_NIGHT_YES
        /** Room the board leaves under itself for the move strip (activity_main.xml). */
        private const val BOARD_RESERVE_DP = 56
        /** How long the player stays on a review position before the engine takes a longer look. */
        private const val DEEP_LOOK_DELAY_MS = 600L
        /** How often the running clock is redrawn; well under a second, so no second is skipped. */
        private const val CLOCK_REFRESH_MS = 200L
        /** How long the online game may be without a connection before the status line says so. */
        private const val RECONNECTING_DELAY_MS = 2500L
    }

    private lateinit var boardView: BoardView

    // Header
    private lateinit var redCard: View
    private lateinit var blackCard: View
    private lateinit var redTurnDot: View
    private lateinit var blackTurnDot: View
    private lateinit var redRoleText: TextView
    private lateinit var blackRoleText: TextView
    private lateinit var redCapturedLayout: LinearLayout
    private lateinit var blackCapturedLayout: LinearLayout
    private lateinit var redClockText: TextView
    private lateinit var blackClockText: TextView
    private lateinit var moveCountText: TextView
    private lateinit var gameModeText: TextView
    private lateinit var evalBar: EvalBarView
    private lateinit var evalText: TextView
    private lateinit var evalRow: View
    private var evaluation: GameController.Evaluation? = null
    private var lastStats: GameController.GameStats? = null

    // Status pill
    private lateinit var statusContainer: View
    private lateinit var statusText: TextView
    private lateinit var aiThinkingIndicator: LinearLayout
    private lateinit var thinkingDot1: View
    private lateinit var thinkingDot2: View
    private lateinit var thinkingDot3: View

    // Review: the panel under the replay bar, and the analysis of the game it shows, kept
    // while the game's moves are unchanged.
    private lateinit var reviewPanel: View
    private lateinit var buttonContainer: View
    private lateinit var reviewInfoText: TextView
    private lateinit var reviewGraph: EvalGraphView
    private var review: GameController.Analysis? = null
    private var reviewedMoves: List<com.yingwang.chinesechess.model.Move>? = null
    private var reviewRunning = false
    private var reviewProgress: String? = null
    /** The review card on screen (showReviewCard), opened again after a change of theme. */
    private var reviewCardDialog: Dialog? = null

    private lateinit var moveHistoryText: TextView
    private lateinit var moveStrip: View
    private lateinit var replayBar: View
    private lateinit var replayProgressText: TextView
    private lateinit var hintButton: MaterialButton
    private lateinit var undoButton: MaterialButton
    private lateinit var moreButton: Button

    private var isMuted = false
    private val settings by lazy { getSharedPreferences("chess_settings", MODE_PRIVATE) }
    private lateinit var audioManager: GameAudioManager
    private lateinit var gameController: GameController
    private var thinkingAnimator: AnimatorSet? = null
    private var aiThinking = false

    /**
     * The hint on the board: the move, and the position (hash and move count) it is for. Drawn
     * as the review's arrow and named in the status line while that position stands. It used to
     * be drawn as the last move's brackets, in place of the opponent's last move, and named only
     * in a 4-second snackbar over the bottom buttons.
     */
    private class Hint(val move: com.yingwang.chinesechess.model.Move, val positionHash: Long, val moveCount: Int)
    private var hint: Hint? = null

    /**
     * Back leaves a replay or review (or a study's solution) for the game, as the replay bar's
     * exit does, instead of leaving the app. Enabled only while one is open (updateReplayBar).
     */
    private val exitReplayOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = exitReplay()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Dark unless the player picks otherwise: the app has always been dark, and players
        // updating from it should not find it turned pale.
        delegate.localNightMode = settings.getInt(KEY_APPEARANCE, DEFAULT_APPEARANCE)
        super.onCreate(savedInstanceState)
        updateSystemBarAppearance()
        setContentView(R.layout.activity_main)
        onBackPressedDispatcher.addCallback(this, exitReplayOnBack)
        // Added later, so it goes first: Back closes the end of a game before it leaves a replay.
        onBackPressedDispatcher.addCallback(this, closeEndingOnBack)

        val rootView = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        audioManager = GameAudioManager(this)
        // Mute used to reset on every launch, so the guqin came back each time.
        isMuted = settings.getBoolean("muted", false)
        audioManager.setMuted(isMuted)
        // A saved game remembers its difficulty; start the controller with it so resuming
        // faces the same opponent. Otherwise the level last chosen, and on the very first
        // launch 初级 until the player says otherwise: starting everyone at 专业 meant a
        // newcomer's first game was a rout.
        val startDifficulty = GameController.savedDifficulty(this) ?: preferredDifficulty() ?: AIDifficulty.BEGINNER
        gameController = GameController(this, startDifficulty, audioManager)
        initViews()
        setupGameControllerCallbacks()
        gameController.startNewGame()
        startClockUpdates()

        // Direct invite deep link (?room=CODE) takes priority on launch.
        if (handleInviteIntent(intent, fromLaunch = true)) return

        // An online game the app was taken away from comes first: go back to its room. Nothing
        // saved on this phone is picked up beside it (rejoinSavedOnlineGame drops it).
        if (rejoinSavedOnlineGame()) return

        // A game left unfinished is put back on the board without a question. A dialog used to
        // ask ("Continue game") over an empty board at every cold start, and its other button
        // deleted the game; New game, in More, is the way to start afresh.
        if (gameController.hasSavedGame(this) && resumeSavedGame()) return

        if (preferredDifficulty() == null) showDifficultyDialog(firstRun = true)
    }

    /**
     * Puts the saved game back on the board at launch, as "Continue" in the dialog that used to
     * ask did; the AI moves on if it is its turn (GameController.loadGame). A save that cannot
     * be read, or holds a game already over (versions before 2.6.1 kept those), is dropped
     * quietly for a new game, as on a launch with nothing saved. Returns whether a game was
     * resumed.
     */
    private fun resumeSavedGame(): Boolean {
        if (gameController.loadGame(this) && !gameController.isGameOver()) {
            updateGameModeDisplay()
            boardView.highlightMove(gameController.getMoveHistory().lastOrNull())
            return true
        }
        gameController.deleteSavedGame(this)
        // Whatever of the save reached the board goes too, its mode and sides included.
        gameController.setGameMode(GameMode.PLAYER_VS_AI, PieceColor.BLACK)
        gameController.startNewGame()
        updateGameModeDisplay()
        return false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInviteIntent(intent, fromLaunch = false)
    }

    override fun onStart() {
        super.onStart()
        OnlineSession.screenInSight(true)
        // A rating earned before the leaderboard existed, offline, or signed out gets on the board.
        Leaderboard.post(this)
    }

    override fun onStop() {
        super.onStop()
        // Out of sight, an online game lets go of its connection; the friend sees this player
        // offline until the app is back, and the moves made meanwhile arrive then.
        OnlineSession.screenInSight(false)
        // The end of a game still moving is finished, to be found at rest on coming back.
        ending?.settle()
    }

    override fun onResume() {
        super.onResume()
        if (!isMuted) audioManager.startBackgroundMusic()
        gameController.setInForeground(true)
    }

    override fun onPause() {
        super.onPause()
        audioManager.pauseBackgroundMusic()
        // The clocks stop and the engine does no work while the app is out of sight; stopped
        // first, so the save has both clocks to the moment the app left.
        gameController.setInForeground(false)
        // A finished game is not kept to be continued; only one still in play is.
        when {
            onlineSession == null && gameController.isGameOver() -> gameController.deleteSavedGame(this)
            gameController.getMoveHistory().isNotEmpty() -> gameController.saveGame(this, challengeGame())
        }
    }

    private fun updateSystemBarAppearance() {
        val light = resources.getBoolean(R.bool.chess_light_system_bars)
        enableEdgeToEdge(
            statusBarStyle = if (light) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = if (light) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::gameController.isInitialized) return
        // Keep the controller, unfinished study and replay position alive when changing theme,
        // font size, bold text, language or keyboard (see configChanges in the manifest). The
        // resources already carry the new configuration here, so inflating the layout again and
        // running the updaters below takes every string, size and the move notation afresh.
        // The dots animated so far are about to be replaced; their animation goes with them, so
        // the one started below (startThinkingAnimation) is for the new dots.
        stopThinkingAnimation()
        setTheme(R.style.Theme_ChineseChess)
        window.setBackgroundDrawableResource(R.drawable.chess_table_background)
        updateSystemBarAppearance()
        setContentView(R.layout.activity_main)
        val root = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
        initViews()
        setupGameControllerCallbacks()
        boardView.setBoard(gameController.getCurrentBoard())
        if (gameController.isInReplayMode()) gameController.replayGoTo(gameController.getReplayIndex())
        else boardView.highlightMove(gameController.getMoveHistory().lastOrNull())
        lastStats?.let { updateGameStats(it) }
        updateScoreLines()
        currentReview()?.let { analysis ->
            reviewGraph.setData(analysis.evals.map { it?.let { value -> value.cpRed to value.mateRed } },
                reviewMarks(analysis), reviewFocus(analysis), gameController.getReplayIndex())
        }
        updateGameModeDisplay()
        updateReplayBar()
        updateStatus()
        applyOnlineUi()
        if (aiThinking) {
            aiThinkingIndicator.visibility = View.VISIBLE
            startThinkingAnimation()
            undoButton.isEnabled = false
            hintButton.isEnabled = false
            statusText.setText(R.string.ai_thinking)
        }
        // The card is drawn in the palette it was opened with; open it again in the new one.
        if (reviewCardDialog?.isShowing == true) showReviewCard()
        // So is the end of a game, and it is laid out on the old screen: built again on the new
        // one, in the new words and palette, at rest (a name still playing is not played again),
        // and silent: its sounds are not played again either.
        endingSpec?.let { showEnding(animate = false, sound = false, spec = it) }
    }

    /** The appearances to pick from, each with its name: light, dark, as the system is. */
    private val appearances = listOf(
        AppCompatDelegate.MODE_NIGHT_NO to R.string.theme_light,
        AppCompatDelegate.MODE_NIGHT_YES to R.string.theme_dark,
        AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM to R.string.theme_system
    )

    /** The name of the appearance set, for Settings' card. */
    private fun appearanceName(): String {
        val mode = settings.getInt(KEY_APPEARANCE, DEFAULT_APPEARANCE)
        return getString((appearances.firstOrNull { it.first == mode } ?: appearances[1]).second)
    }

    /** The three appearances as cards, the one set filled; a tap sets one and closes the sheet. */
    private fun showThemeDialog() {
        val selected = appearances.indexOfFirst { it.first == settings.getInt(KEY_APPEARANCE, DEFAULT_APPEARANCE) }.coerceAtLeast(0)
        val sheet = ChessSheet(this, getString(R.string.theme_title))
        appearances.forEachIndexed { index, (mode, name) ->
            sheet.action(getString(name)) {
                settings.edit().putInt(KEY_APPEARANCE, mode).apply()
                delegate.localNightMode = mode
            }.setChosen(index == selected)
        }
        sheet.show()
    }

    private fun initViews() {
        boardView = findViewById(R.id.boardView)
        redCard = findViewById(R.id.redCard)
        blackCard = findViewById(R.id.blackCard)
        redTurnDot = findViewById(R.id.redTurnDot)
        blackTurnDot = findViewById(R.id.blackTurnDot)
        redRoleText = findViewById(R.id.redRoleText)
        blackRoleText = findViewById(R.id.blackRoleText)
        // The card's width changes with the clock beside the role (a longer time takes more).
        for (role in listOf(redRoleText, blackRoleText)) {
            role.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> showRoleIfItFits(view as TextView) }
        }
        redCapturedLayout = findViewById(R.id.redCapturedPieces)
        blackCapturedLayout = findViewById(R.id.blackCapturedPieces)
        redClockText = findViewById(R.id.redClockText)
        blackClockText = findViewById(R.id.blackClockText)
        moveCountText = findViewById(R.id.moveCountText)
        gameModeText = findViewById(R.id.gameModeText)
        evalBar = findViewById(R.id.evalBar)
        evalText = findViewById(R.id.evalText)
        evalRow = findViewById(R.id.evalRow)
        fixEvalLabelWidth()
        applyEvalVisibility()
        statusContainer = findViewById(R.id.statusContainer)
        statusText = findViewById(R.id.statusText)
        aiThinkingIndicator = findViewById(R.id.aiThinkingIndicator)
        thinkingDot1 = findViewById(R.id.thinkingDot1)
        thinkingDot2 = findViewById(R.id.thinkingDot2)
        thinkingDot3 = findViewById(R.id.thinkingDot3)
        moveHistoryText = findViewById(R.id.moveHistoryText)
        moveStrip = findViewById(R.id.moveStrip)
        replayBar = findViewById(R.id.replayBar)
        replayProgressText = findViewById(R.id.replayProgressText)
        moveStrip.setOnClickListener { showFullHistory() }
        reviewPanel = findViewById(R.id.reviewPanel)
        buttonContainer = findViewById(R.id.buttonContainer)
        reviewInfoText = findViewById(R.id.reviewInfoText)
        reviewGraph = findViewById(R.id.reviewGraph)
        reviewGraph.setOnPickListener { index ->
            if (gameController.isInReplayMode()) {
                gameController.replayGoTo(index)
                updateReplayBar()
            }
        }
        findViewById<View>(R.id.reviewPrevMistake).setOnClickListener { jumpToMistake(-1) }
        findViewById<View>(R.id.reviewNextMistake).setOnClickListener { jumpToMistake(1) }
        boardView.onBlockedTouch = { toast(R.string.replay_blocked) }
        findViewById<View>(R.id.replayStartButton).setOnClickListener { gameController.replayToStart(); updateReplayBar() }
        findViewById<View>(R.id.replayPrevButton).setOnClickListener {
            if (!gameController.replayStepBack()) toast(R.string.replay_at_start)
            updateReplayBar()
        }
        findViewById<View>(R.id.replayNextButton).setOnClickListener {
            if (!gameController.replayStepForward()) toast(R.string.replay_at_end)
            updateReplayBar()
        }
        findViewById<View>(R.id.replayEndButton).setOnClickListener { gameController.replayToEnd(); updateReplayBar() }
        findViewById<View>(R.id.replayExitButton).setOnClickListener { exitReplay() }
        hintButton = findViewById(R.id.hintButton)
        undoButton = findViewById(R.id.undoButton)
        moreButton = findViewById(R.id.moreButton)

        moreButton.setOnClickListener { showMoreDialog() }
        findViewById<View>(R.id.onlineExitButton).setOnClickListener { confirmLeaveOnline() }

        undoButton.setOnClickListener {
            if (onlineSession != null) {
                confirmLeaveOnline()
                return@setOnClickListener
            }
            if (isRatedGame()) {
                toast(R.string.challenge_no_undo)
                return@setOnClickListener
            }
            // A replay is only to look at; the game behind it stays as it is.
            if (gameController.isInReplayMode()) {
                toast(R.string.replay_blocked)
                return@setOnClickListener
            }
            if (!gameController.canUndo()) {
                toast(R.string.undo_none)
                return@setOnClickListener
            }
            AlertDialog.Builder(this, R.style.ChessDialogTheme)
                .setTitle(R.string.undo_confirm_title)
                .setMessage(R.string.undo_confirm_message)
                .setPositiveButton(R.string.ok) { _, _ ->
                    if (gameController.undoLastMove()) {
                        clearHint()
                        boardView.clearSelection()
                        boardView.highlightMove(gameController.getMoveHistory().lastOrNull())
                        toast(R.string.undo_done)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        hintButton.setOnClickListener {
            if (onlineSession != null) {
                confirmResign()
                return@setOnClickListener
            }
            if (isRatedGame()) {
                toast(R.string.challenge_no_hint)
                return@setOnClickListener
            }
            if (gameController.isInReplayMode()) {
                toast(R.string.replay_blocked)
                return@setOnClickListener
            }
            if (gameController.isGameOver()) {
                toast(R.string.online_game_over)
                return@setOnClickListener
            }
            if (!gameController.isPlayerTurn()) {
                toast(R.string.not_your_turn)
                return@setOnClickListener
            }
            gameController.getHint { move ->
                runOnUiThread {
                    if (move != null) {
                        showHint(move)
                    } else {
                        Snackbar.make(boardView, R.string.hint_unavailable, Snackbar.LENGTH_SHORT).show()
                    }
                }
            }
        }

        updateScoreLines()
        moveCountText.text = getString(R.string.round_label, 0)
        updateClocks()
    }

    private fun setupGameControllerCallbacks() {
        gameController.onBoardUpdated = { board ->
            runOnUiThread {
                boardView.setBoard(board)
                updateStatus()
                // No last move to mark on an empty game or at the start of a replay.
                if (gameController.getMoveHistory().isEmpty() ||
                    (gameController.isInReplayMode() && gameController.getReplayIndex() == 0)
                ) {
                    boardView.highlightMove(null)
                }
            }
        }

        gameController.onGameOver = { result ->
            runOnUiThread { showGameOver(result) }
        }

        gameController.onEndgameFailed = {
            runOnUiThread {
                updateStatus()
                showEndgameResult(solved = false)
            }
        }

        gameController.onAIThinking = { isThinking ->
            aiThinking = isThinking
            runOnUiThread {
                aiThinkingIndicator.visibility = if (isThinking) View.VISIBLE else View.GONE
                if (isThinking) startThinkingAnimation() else stopThinkingAnimation()
                undoButton.isEnabled = !isThinking
                hintButton.isEnabled = !isThinking
                statusText.text = if (isThinking) getString(R.string.ai_thinking) else getStatusText()
            }
        }

        gameController.onMoveCompleted = { move ->
            runOnUiThread {
                boardView.highlightMove(move)
                boardView.performHapticFeedback(
                    HapticFeedbackConstants.VIRTUAL_KEY,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                )
            }
        }

        gameController.onStatsUpdated = { stats ->
            runOnUiThread { updateGameStats(stats) }
        }

        gameController.onEvaluationUpdated = { eval ->
            runOnUiThread {
                evaluation = eval
                updateScoreLines()
            }
        }

        gameController.onMoveAnimationRequested = { move, preBoard ->
            runOnUiThread {
                boardView.animateMove(move, preBoard) {
                    boardView.setBoard(gameController.getCurrentBoard())
                }
            }
        }

        boardView.setOnMoveListener { move ->
            if (gameController.isInReplayMode()) {
                toast(R.string.replay_blocked)
                boardView.clearSelection()
                return@setOnMoveListener
            }
            val session = onlineSession
            if (session != null && !session.opponentJoined) {
                toast(R.string.online_waiting_short)
                boardView.clearSelection()
                return@setOnMoveListener
            }
            if (gameController.isGameOver()) {
                toast(R.string.online_game_over)
                boardView.clearSelection()
                return@setOnMoveListener
            }
            if (!gameController.isPlayerTurn()) {
                toast(R.string.not_your_turn)
                boardView.clearSelection()
                return@setOnMoveListener
            }
            if (gameController.makePlayerMove(move)) {
                // The hint was for the position this move leaves, whether or not it was taken.
                clearHint()
                boardView.clearSelection()
                // A move that ends the game holds its result back until the database has taken
                // the move (see showOnlineGameOver): the result must not stand without it.
                val index = gameController.getMoveHistory().size - 1
                if (session != null) session.sendMove(
                    index, move.from, move.to,
                    onSuccess = { runOnUiThread { sendPendingOnlineResult(session, index) } },
                    onFailure = { runOnUiThread { toast(R.string.online_move_failed) } }
                )
            } else {
                toast(R.string.illegal_move)
            }
        }

        updateGameModeDisplay()
    }

    // ── Header and status ──

    private fun sideName(color: PieceColor): String =
        getString(if (color == PieceColor.RED) R.string.red_side else R.string.black_side)

    /** "Red wins" or "Draw". */
    private fun resultShort(winner: PieceColor?): String =
        winner?.let { getString(R.string.wins_short, sideName(it)) } ?: getString(R.string.draw_short)

    private fun updateStatus() {
        // Every change of position comes through here (onBoardUpdated): a hint for an earlier one
        // goes, arrow and words.
        if (hint != null && currentHint() == null) clearHint()
        statusText.text = getStatusText()
        val board = gameController.getCurrentBoard()
        val over = board.isCheckmate() || board.isStalemate() || gameController.isGameOver()
        val redActive = !over && board.currentPlayer == PieceColor.RED
        val blackActive = !over && board.currentPlayer == PieceColor.BLACK
        redCard.setBackgroundResource(if (redActive) R.drawable.player_card_active else R.drawable.player_card)
        blackCard.setBackgroundResource(if (blackActive) R.drawable.player_card_active else R.drawable.player_card)
        redTurnDot.visibility = if (redActive) View.VISIBLE else View.INVISIBLE
        blackTurnDot.visibility = if (blackActive) View.VISIBLE else View.INVISIBLE
        updateClocks()
        // A game that has just ended (a mate, a resignation, a ruling) gives its result there.
        updateScoreLines()
    }

    /** Shows [move] as the hint for the position on the board: the arrow, and its name in the status line. */
    private fun showHint(move: com.yingwang.chinesechess.model.Move) {
        hint = Hint(move, gameController.getCurrentBoard().getPositionHash(), gameController.getMoveHistory().size)
        boardView.showSuggestion(move)
        updateStatus()
    }

    /** The hint, while the position it was given for is still the one being played. */
    private fun currentHint(): Hint? = hint?.takeIf {
        onlineSession == null && !gameController.isInReplayMode() && !gameController.isGameOver() &&
            it.moveCount == gameController.getMoveHistory().size &&
            it.positionHash == gameController.getCurrentBoard().getPositionHash()
    }

    /** Drops the hint and its arrow; in a replay the arrow is the review's, and is left alone. */
    private fun clearHint() {
        if (hint == null) return
        hint = null
        if (!gameController.isInReplayMode()) boardView.showSuggestion(null)
    }

    /**
     * Each card's clock: the time its side has used, the running one (the side to move, while
     * the game is live) in the accent and bold, the other quieter.
     */
    private fun updateClocks() {
        val running = gameController.clockTurn()
        showClock(redClockText, gameController.clockTime(PieceColor.RED), running == PieceColor.RED)
        showClock(blackClockText, gameController.clockTime(PieceColor.BLACK), running == PieceColor.BLACK)
    }

    private fun showClock(view: TextView, ms: Long, running: Boolean) {
        val text = GameClock.format(ms)
        if (view.text.toString() != text) view.text = text
        if (view.isActivated != running) {
            view.isActivated = running
            view.setTypeface(Typeface.SERIF, if (running) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun getStatusText(): String {
        val board = gameController.getCurrentBoard()
        val side = sideName(board.currentPlayer)
        onlineSession?.let { return onlineStatusText(it) }
        val shownHint = currentHint()
        val result = gameController.result()
        return when {
            board.isCheckmate() -> getString(R.string.wins, sideName(board.currentPlayer.opposite()))
            board.isStalemate() -> getString(R.string.stalemate_win_short, sideName(board.currentPlayer.opposite()))
            // A challenge game given up (resignChallengeGame): said as an online resignation is.
            result is GameController.GameResult.Resignation -> getString(GameOverText.reason(result))
            // Ended by repetition (长将, 长捉, or a draw), with moves still on the board.
            result != null -> resultShort(result.winner)
            // A study whose moves ran out without mate.
            gameController.isEndgameMode() && gameController.isGameOver() -> getString(R.string.endgame_failed_title)
            // The hint asked for, until a move is made (also in a study, over its goal).
            shownHint != null -> getString(R.string.hint_suggest, notation(shownHint.move, board))
            board.isInCheck(board.currentPlayer) -> getString(R.string.in_check, side)
            gameController.isEndgameMode() && !gameController.isGameOver() ->
                getString(R.string.endgame_goal, gameController.getEndgame()?.mateIn ?: 0, gameController.endgameMovesLeft())
            else -> getString(R.string.side_to_move, side)
        }
    }

    /**
     * One reading of the position, from red's side, at the end of the evaluation bar; the
     * cards say what each side has taken. They used to show +0.2 and -0.2, the same number
     * twice, above a bar that showed it a third time.
     */
    private fun updateScoreLines() {
        // Once the game is over the bar and its label give the result, the bar all the winner's:
        // the last reading was of the position before the move that ended it (a mate in one), and
        // a mated position is not read again.
        shownResult()?.let { result ->
            evalBar.setRedShare(EvalWords.resultShare(result.winner))
            evalText.visibility = View.VISIBLE
            evalText.text = evalWords(EvalWords.result(result.winner))
            return
        }
        val eval = evaluation
        evalBar.setEvaluation(eval?.cpRed, eval?.mateRed)
        // Without an engine reading the bar keeps the whole width rather than leave a gap.
        // Hidden, not gone, while there is no reading yet: the row keeps its height, so the board
        // under it does not jump when the first evaluation of a game arrives.
        // The placeholder is a real reading's text, since an empty line is shorter than one in
        // Chinese characters.
        evalText.visibility = if (eval == null) View.INVISIBLE else View.VISIBLE
        evalText.text = if (eval == null) getString(R.string.eval_even) else evalSummary(eval)
    }

    /**
     * The result of the game for the evaluation bar, once it is over and its last position is on
     * the board (EvalWords.showsResult): the room's for an online game, the board's otherwise
     * (a mate, 困毙, a ruling on a repeated position, a resignation). Null while the game is on,
     * on an earlier position of a replay, and for a study whose moves ran out, which no side won.
     */
    private fun shownResult(): EvalWords.Result? {
        val over = gameController.isGameOver()
        if (!EvalWords.showsResult(over, gameController.isInReplayMode(), gameController.getReplayIndex(), gameController.getReplayLength())) return null
        onlineResult?.takeIf { onlineSession != null }?.let { return EvalWords.Result(it.winner) }
        return gameController.result()?.let { EvalWords.Result(it.winner) }
    }

    /**
     * The reading in words (EvalWords): 均势, 红方稍好, 黑方大优, 红方胜势... It used to be the number,
     * 红优 0.3. A mate count is a spoiler, so only a short one is spelled out.
     */
    private fun evalSummary(eval: GameController.Evaluation): String =
        evalWords(EvalWords.of(eval.cpRed, eval.mateRed, MATE_HINT_LIMIT))

    private fun evalWords(words: EvalWords.Words): String {
        if (words.mateIn == 0) return getString(words.text)
        // The moves as said: 一, 两, 三 in Chinese, figures in English.
        val moves = resources.getStringArray(R.array.eval_mate_moves).getOrNull(words.mateIn - 1) ?: words.mateIn.toString()
        return getString(words.text, moves)
    }

    /**
     * The label at the end of the evaluation bar is as wide as the widest it can say in this
     * language and font size, so the bar keeps its length whatever the reading (its height is kept
     * by the placeholder, see updateScoreLines). Set again with the views after a change of
     * language or font size.
     */
    private fun fixEvalLabelWidth() {
        val widest = EvalWords.all(MATE_HINT_LIMIT).maxOf { evalText.paint.measureText(evalWords(it)) }
        val width = maxOf(kotlin.math.ceil(widest).toInt() + evalText.paddingLeft + evalText.paddingRight, evalText.minWidth)
        evalText.layoutParams = evalText.layoutParams.apply { this.width = width }
    }

    private fun updateGameStats(stats: GameController.GameStats) {
        lastStats = stats
        updateScoreLines()
        updateClocks()
        // A round is a red move and the black reply, as in the move strip and the record.
        moveCountText.text = getString(R.string.round_label, (stats.moveNumber + 1) / 2)
        updateMoveHistory()
        // Each card shows the pieces its side has taken.
        updateCapturedRow(redCapturedLayout, stats.redCapturedPieces)
        updateCapturedRow(blackCapturedLayout, stats.blackCapturedPieces)
    }

    /**
     * The pieces a side has taken, as one line of text grouped by kind, most valuable first
     * (車×2  炮  卒×3): it stays readable however many there are.
     */
    private fun updateCapturedRow(container: LinearLayout, pieces: List<Piece>) {
        container.removeAllViews()
        if (pieces.isEmpty()) return
        val summary = pieces.groupBy { it.type }.entries.sortedByDescending { it.key.baseValue }
            .joinToString("  ") { (type, group) ->
                type.getDisplayName(group.first().color) + if (group.size > 1) "×${group.size}" else ""
            }
        container.addView(TextView(this).apply {
            text = summary
            typeface = Typeface.SERIF
            // In the colour of the side the pieces belonged to, as on the board.
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    if (pieces.first().color == PieceColor.RED) R.color.chess_red_side else R.color.chess_black_side
                )
            )
            gravity = (if (container.id == R.id.blackCapturedPieces) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            // One line of a fixed height, the text shrinking as captures mount up, so the header
            // (and the board under it) never moves when a piece is taken.
            maxLines = 1
            includeFontPadding = false
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 8, 13, 1, TypedValue.COMPLEX_UNIT_SP)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                resources.getDimensionPixelSize(R.dimen.captured_row_height)
            )
        })
    }

    private fun startThinkingAnimation() {
        // Told "thinking" again each time the count of searches under way changes, not only when
        // it starts (GameController.thinking): one set of blinking dots is enough. A second one
        // started over it was never cancelled, and two more piled up with every AI-vs-AI move.
        if (thinkingAnimator?.isStarted == true) return
        thinkingAnimator?.cancel()
        val dots = listOf(thinkingDot1, thinkingDot2, thinkingDot3)
        val animators = dots.mapIndexed { index, dot ->
            ObjectAnimator.ofFloat(dot, "alpha", 0.3f, 1f, 0.3f).apply {
                duration = 800
                repeatCount = ValueAnimator.INFINITE
                startDelay = index * 200L
            }
        }
        thinkingAnimator = AnimatorSet().apply {
            playTogether(animators.map { it as android.animation.Animator })
            start()
        }
    }

    private fun stopThinkingAnimation() {
        thinkingAnimator?.cancel()
        thinkingAnimator = null
    }

    /** The strip under the board shows only the latest round; the whole game is a tap away. */
    private fun updateMoveHistory() {
        val moves = gameController.getMoveHistory()
        if (moves.isEmpty()) {
            moveHistoryText.text = getString(R.string.history_empty)
            return
        }
        val notations = MoveNotation.formatAll(moves, gameController.getInitialBoard(), westernNotation)
        val lastRoundStart = (moves.size - 1) / 2 * 2
        val round = notations.subList(lastRoundStart, moves.size).joinToString("  ")
        moveHistoryText.text = getString(R.string.history_round, lastRoundStart / 2 + 1, round)
    }

    private fun fullHistoryText(): String {
        val moves = gameController.getMoveHistory()
        if (moves.isEmpty()) return getString(R.string.history_empty)
        val history = StringBuilder()
        val notations = MoveNotation.formatAll(moves, gameController.getInitialBoard(), westernNotation)
        moves.forEachIndexed { index, _ ->
            val moveNum = index / 2 + 1
            if (index % 2 == 0) {
                history.append(String.format(Locale.US, "%2d. %s", moveNum, notations[index]))
            } else {
                history.append("    ").append(notations[index]).append('\n')
            }
        }
        return history.toString().trimEnd()
    }

    private fun showFullHistory() {
        val dp = resources.displayMetrics.density
        val text = TextView(this).apply {
            text = fullHistoryText()
            textSize = 15f
            typeface = Typeface.SERIF
            setLineSpacing(4 * dp, 1f)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.chess_history_text))
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), (8 * dp).toInt())
        }
        val scroll = ScrollView(this).apply { addView(text) }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setTitle(R.string.history_title)
            .setView(scroll)
            .setPositiveButton(R.string.ok, null)
            .setNeutralButton(R.string.replay_title) { _, _ -> toggleReplay() }
            .setNegativeButton(R.string.export) { _, _ -> exportMoveHistory() }
            .show()
    }

    /** Redraws the clocks while the app is in front, the only time they run. */
    private fun startClockUpdates() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    updateClocks()
                    delay(CLOCK_REFRESH_MS)
                }
            }
        }
    }

    private fun difficultyShortName(): String =
        resources.getStringArray(R.array.difficulty_short)[gameController.getDifficulty().ordinal]

    /** Short caption for the header. */
    private fun modeCaption(): String =
        if (gameController.isInReplayMode()) getString(R.string.mode_replay) else gameCaption()

    /** The game on the board, as the header names it outside a replay; also on More's New game card. */
    private fun gameCaption(): String = when {
        gameController.isEndgameMode() -> getString(R.string.mode_endgame)
        else -> when (gameController.getGameMode()) {
            GameMode.ONLINE -> getString(R.string.mode_online, onlineSession?.code ?: "")
            GameMode.PLAYER_VS_PLAYER -> getString(R.string.mode_pvp)
            GameMode.PLAYER_VS_AI -> getString(
                if (isRatedGame()) R.string.mode_challenge else R.string.mode_pvai, difficultyShortName()
            )
            GameMode.AI_VS_AI -> getString(R.string.mode_aivai)
        }
    }

    /** Full description for the exported record. */
    private fun modeDescription(): String = when {
        gameController.isInReplayMode() -> getString(R.string.mode_replay_long)
        gameController.isEndgameMode() -> getString(R.string.mode_endgame_long)
        else -> when (gameController.getGameMode()) {
            GameMode.ONLINE -> getString(
                R.string.mode_online_long, onlineSession?.code ?: "",
                getString(if (gameController.onlineColor() == PieceColor.RED) R.string.red_short else R.string.black_short)
            )
            GameMode.PLAYER_VS_PLAYER -> getString(R.string.mode_pvp_long)
            GameMode.PLAYER_VS_AI -> {
                val playerColor = getString(
                    if (gameController.getAIColor() == PieceColor.RED) R.string.black_short else R.string.red_short
                )
                getString(R.string.mode_pvai_long, playerColor, difficultyShortName())
            }
            GameMode.AI_VS_AI -> getString(R.string.mode_aivai_long)
        }
    }

    private fun updateGameModeDisplay() {
        findViewById<TextView>(R.id.screenTitle).setText(if (gameController.isInReplayMode()) R.string.jade_review_title else R.string.jade_game_title)
        gameModeText.text = modeCaption()
        val (redRole, blackRole) = when (gameController.getGameMode()) {
            GameMode.PLAYER_VS_PLAYER -> R.string.role_player to R.string.role_player
            GameMode.AI_VS_AI -> R.string.role_ai to R.string.role_ai
            GameMode.PLAYER_VS_AI ->
                if (gameController.getAIColor() == PieceColor.RED) R.string.role_ai to R.string.role_player
                else R.string.role_player to R.string.role_ai
            GameMode.ONLINE -> {
                val friend = when {
                    onlineSession?.opponentJoined != true -> R.string.role_friend_waiting
                    opponentConnected == true -> R.string.role_friend_online
                    else -> R.string.role_friend_offline
                }
                if (gameController.onlineColor() == PieceColor.RED) R.string.role_you to friend
                else friend to R.string.role_you
            }
        }
        redRoleText.setText(redRole)
        blackRoleText.setText(blackRole)
        // A new text of the same height is laid out at once without a layout pass, so it is
        // checked here as well as on layout.
        showRoleIfItFits(redRoleText)
        showRoleIfItFits(blackRoleText)
        // Challenge games keep the buttons in place but greyed, so the layout does not jump.
        val locked = isRatedGame()
        hintButton.alpha = if (locked) 0.4f else 1f
        undoButton.alpha = if (locked) 0.4f else 1f
        applyOnlineUi()
        updateStatus()
    }

    /**
     * A card's role ("You", "AI", "Offline"...) in full or not at all: with large system fonts
     * on a narrow card it was cut to a lone "…". Invisible rather than gone, so it keeps its
     * share of the row and the clock beside it does not move.
     */
    private fun showRoleIfItFits(role: TextView) {
        val layout = role.layout ?: return
        val cut = layout.lineCount > 0 && layout.getEllipsisCount(0) > 0
        val visibility = if (cut) View.INVISIBLE else View.VISIBLE
        if (role.visibility != visibility) role.visibility = visibility
    }

    // ── End of a game ──

    /**
     * The result, then something to do next: play again, or review the game. Shown as the end
     * of a game (showEnding, EndingOverlay) in place of the dialog it used to be, with the same
     * words, lines and buttons.
     */
    private fun showGameOver(result: GameController.GameResult) {
        // The status line was drawn with the move, before the result was known (a repeated
        // position leaves no mate on the board to read it from).
        updateStatus()
        if (onlineSession != null) {
            showOnlineGameOver(result)
            return
        }
        val playerColor = gameController.getAIColor().opposite()
        if (gameController.isEndgameMode()) {
            // Leaving the defender without a move (困毙) wins the study as surely as mate.
            val won = (result is GameController.GameResult.Checkmate || result is GameController.GameResult.Stalemate) &&
                result.winner == playerColor
            showEndgameResult(solved = won, result = result)
            return
        }
        val vsAI = gameController.getGameMode() == GameMode.PLAYER_VS_AI && !gameController.isEndgameMode()
        val playerScore = when (result.winner) {
            null -> 0.5
            playerColor -> 1.0
            else -> 0.0
        }
        // Against the AI the player is told they won or lost, with how under it (EndingText), as
        // online; it used to say only "Black wins!", with mate, the usual end, not named. Two
        // players or two AIs are told the winning side ("红方获胜"), with how under it too. A mate
        // with a traditional name (MatePatterns) is called by it, 马后炮 rather than 将死.
        val player = if (vsAI) playerColor else null
        val pattern = EndingText.mate(result, gameController.matePattern())
        // The rating is changed here, once; the lines that say so are built from what it gave.
        val rated = vsAI && isRatedGame()
        // The engine could not play (GameController.fallbackPlayed): every level was the same
        // 3-ply search, so a rating change for the level chosen would be false either way. Not
        // rated, not posted to the leaderboard.
        val unrated = rated && gameController.fallbackPlayed
        val ratingChange = if (rated && !unrated) {
            val change = RatingSystem.recordGame(this, gameController.getDifficulty(), playerScore)
            change to RatingSystem.getStats(this)
        } else null
        if (ratingChange != null) Leaderboard.post(this)
        val reviewable = gameController.getMoveHistory().isNotEmpty()
        showEnding {
            val rating = ratingChange?.let { (change, stats) ->
                val rank = resources.getStringArray(R.array.rank_titles).getOrElse(stats.rankIndex) { stats.rankTitle }
                getString(R.string.rating_summary, stats.rating.toString(), (if (change >= 0) "+" else "") + change, rank).trim()
            }
            EndingOverlay.Spec(
                mood = EndingText.mood(result.winner, player),
                name = pattern?.let { getString(NameText.mate(it)) },
                // The winner's name goes into 红方获胜; the other titles take nothing.
                title = EndingText.bare(getString(EndingText.title(result, player), result.winner?.let { sideName(it) } ?: "")),
                reason = getString(EndingText.reason(result, pattern)),
                extra = if (unrated) getString(R.string.fallback_unrated) else rating,
                buttons = listOfNotNull(
                    EndingOverlay.Button(getString(R.string.close)) { closeEnding() },
                    if (reviewable) endingButton(R.string.review_game) { startReview() } else null,
                    endingButton(R.string.play_again) { beginNewGame { gameController.startNewGame() } }
                )
            )
        }
    }

    // ── The end of a game on screen ──

    /** The end of the game on screen (showEnding), once its pictures are loaded. */
    private var ending: EndingOverlay? = null
    /**
     * What the end of the game on screen shows, kept to build it again in the new resources after
     * a change of configuration; null when none is up or coming up.
     */
    private var endingSpec: (() -> EndingOverlay.Spec)? = null
    /** The pictures for the end on screen and its mood, kept so it is built again without loading them again. */
    private var endingArt: Pair<EndingMood, EndingOverlay.Art>? = null
    /** Counts the ends shown, so pictures that load after theirs was replaced or closed are dropped. */
    private var endingToken = 0
    /** The review card came up while the end was on screen: it is shown when the end is closed. */
    private var reviewCardAfterEnding = false

    /** Back closes the end of the game, as it closed the dialog; enabled only while one is up. */
    private val closeEndingOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeEnding()
    }

    /**
     * Shows the end of a game (EndingOverlay) as [spec] builds it, in place of whatever end was
     * up: the mate's name first when it has one, then the result. Without [animate] (the
     * system's animations off, or after a change of configuration) it opens straight on the
     * result, at rest. With [sound] it plays its sounds as it reaches them (the brush with the
     * stroke, the result's guqin as the sky opens, or at once when it opens at rest); without,
     * it is silent: one built again, or one for a game whose end has already sounded. Its
     * pictures are loaded off the main thread first, so the move that ended the game is not held up.
     */
    private fun showEnding(animate: Boolean = animationsOn(), sound: Boolean = true, spec: () -> EndingOverlay.Spec) {
        if (isFinishing || isDestroyed) return
        val kept = endingArt
        dismissEnding()
        val token = endingToken
        endingSpec = spec
        closeEndingOnBack.isEnabled = true
        val built = spec()
        val stroke = animate && built.name != null
        val art = kept?.takeIf { it.first == built.mood && (!stroke || it.second.stroke != null) }?.second
        if (art != null) {
            endingArt = kept
            attachEnding(built, art, animate, sound)
            return
        }
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.Default) { loadEndingArt(built.mood, stroke) }
            if (token != endingToken || isFinishing || isDestroyed) return@launch
            endingArt = built.mood to loaded
            attachEnding(built, loaded, animate, sound)
        }
    }

    private fun attachEnding(spec: EndingOverlay.Spec, art: EndingOverlay.Art, animate: Boolean, sound: Boolean) {
        // Put up with the app gone to the background (its pictures loaded meanwhile, say): found
        // at rest on coming back, and silent then and now.
        val inSight = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        val overlay = EndingOverlay(this, spec, art) { endingAnchors() }
        overlay.onOutsideTap = { closeEnding() }
        // The result's sound is the one for the sky shown: the human side's result, a win for a
        // decisive game with no side the player's, a solved study or not.
        overlay.onCue = { cue ->
            when (cue) {
                EndingCue.BRUSH -> audioManager.playEndingBrush()
                EndingCue.RESULT -> audioManager.playEndingResult(spec.mood)
            }
        }
        // Over the whole window, the status bar included, which the sky goes behind.
        (window.decorView as ViewGroup).addView(
            overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        ending = overlay
        // The screen under it is not read out while it is up, as under a dialog.
        findViewById<View>(android.R.id.content)?.importantForAccessibility =
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        overlay.play(animate && inSight, sound && inSight)
    }

    /** Takes the end of the game away, if one is up or loading, and nothing more. */
    private fun dismissEnding() {
        endingToken++
        endingSpec = null
        endingArt = null
        closeEndingOnBack.isEnabled = false
        ending?.let { overlay ->
            overlay.release()
            (overlay.parent as? ViewGroup)?.removeView(overlay)
            findViewById<View>(android.R.id.content)?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        ending = null
    }

    /**
     * Close, Back, or a tap off the dock: back to the board, as closing the dialog was. A review
     * card that came up meanwhile is shown now.
     */
    private fun closeEnding() {
        dismissEnding()
        if (reviewCardAfterEnding) {
            reviewCardAfterEnding = false
            showReviewCard()
        }
    }

    /** A button of the end of a game that closes it and then does [action]. */
    private fun endingButton(label: Int, action: () -> Unit) = EndingOverlay.Button(getString(label)) {
        reviewCardAfterEnding = false
        dismissEnding()
        action()
    }

    /** Where the board and the strip under it are, for the end of a game; null until the board is laid out. */
    private fun endingAnchors(): EndingOverlay.Anchors? {
        if (!::boardView.isInitialized || !boardView.isLaidOut || boardView.cell <= 0f) return null
        val at = IntArray(2)
        boardView.getLocationInWindow(at)
        val board = RectF(at[0].toFloat(), at[1].toFloat(), (at[0] + boardView.width).toFloat(), (at[1] + boardView.height).toFloat())
        val belowView = findViewById<View>(R.id.belowBoard)
        val below = if (belowView != null && belowView.isLaidOut && belowView.isShown) {
            belowView.getLocationInWindow(at)
            RectF(at[0].toFloat(), at[1].toFloat(), (at[0] + belowView.width).toFloat(), (at[1] + belowView.height).toFloat())
        } else RectF()
        val top = ViewCompat.getRootWindowInsets(window.decorView)?.getInsets(WindowInsetsCompat.Type.systemBars())?.top ?: 0
        return EndingOverlay.Anchors(board, board.top + boardView.topRankY, boardView.cell, below, top)
    }

    /** Whether the system lets things move: not when its animator duration scale is off. */
    private fun animationsOn(): Boolean {
        val scale = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        return scale > 0f && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())
    }

    /** The sky for [mood] and, with [stroke], the ink stroke for a mate's name; off the main thread. */
    private fun loadEndingArt(mood: EndingMood, stroke: Boolean): EndingOverlay.Art {
        val options = BitmapFactory.Options().apply { inScaled = false }
        val sky = when (mood) {
            EndingMood.WIN -> R.drawable.ending_sky_win
            EndingMood.LOSS -> R.drawable.ending_sky_loss
            EndingMood.DRAW -> R.drawable.ending_sky_draw
        }
        return EndingOverlay.Art(
            BitmapFactory.decodeResource(resources, sky, options),
            if (stroke) BitmapFactory.decodeResource(resources, R.drawable.ending_ink_stroke, options) else null
        )
    }

    /** The human player in this game, if exactly one side is human. */
    private fun humanSide(): PieceColor? = when (gameController.getGameMode()) {
        GameMode.PLAYER_VS_AI, GameMode.ONLINE -> gameController.getAIColor().opposite()
        else -> null
    }

    /**
     * Reviews the game on the board: replay it with the graph of how it went under the board,
     * opening at the player's costliest move (in a study, the one that lost it; [reviewFocus])
     * with the better one drawn. The analysis takes a while, so the replay opens at once, the
     * panel counts the positions searched and fills in when it is ready. The review card comes up
     * over it then, and at once when the game has been reviewed already: it is shown whenever a
     * reviewed game is opened in review, finished or not, not only once at the end of a game.
     */
    private fun startReview() {
        if (onlineGameLive()) {
            toast(R.string.online_after_game)
            return
        }
        if (gameController.getMoveHistory().isEmpty()) {
            toast(R.string.replay_none)
            return
        }
        if (!gameController.isInReplayMode()) gameController.enterReplayMode()
        updateGameModeDisplay()
        currentReview()?.let {
            openReviewAt(it)
            showReviewCard()
            return
        }
        val moves = gameController.getMoveHistory().toList()
        reviewRunning = true
        reviewProgress = null
        updateReplayBar()
        gameController.analyzeGame(
            humanSide(),
            onProgress = { verifying, done, total ->
                runOnUiThread {
                    if (!reviewRunning) return@runOnUiThread
                    reviewProgress = getString(if (verifying) R.string.review_verifying else R.string.review_progress, done, total)
                    if (gameController.isInReplayMode()) reviewInfoText.text = reviewProgress
                }
            },
            onDone = { analysis ->
                runOnUiThread {
                    if (!reviewRunning) return@runOnUiThread
                    reviewRunning = false
                    reviewProgress = null
                    if (analysis == null) {
                        Snackbar.make(boardView, R.string.analysis_unavailable, Snackbar.LENGTH_LONG).show()
                        updateReplayBar()
                        return@runOnUiThread
                    }
                    review = analysis
                    reviewedMoves = moves
                    deepLooks.clear()
                    deepLooksTried.clear()
                    reviewGraph.setData(
                        analysis.evals.map { e -> e?.let { it.cpRed to it.mateRed } },
                        reviewMarks(analysis),
                        reviewFocus(analysis),
                        gameController.getReplayIndex()
                    )
                    if (gameController.isInReplayMode() && currentReview() != null) openReviewAt(analysis) else updateReplayBar()
                    // The card comes up with the results, over the review it sums up.
                    if (gameController.isInReplayMode()) showReviewCard()
                }
            }
        )
    }

    /** Leaving the replay ends a review still being worked out, so the game gets the engine back. */
    private fun stopReview() {
        if (reviewRunning) gameController.cancelAnalysis()
        reviewRunning = false
        reviewProgress = null
        cancelDeepLook()
    }

    /**
     * A new game is never the reviewed one, even with the same moves (a study solved the same
     * way again): its review, and its card, are its own.
     */
    private fun forgetReview() {
        review = null
        reviewedMoves = null
        reviewCardAfterEnding = false
        deepLooks.clear()
        deepLooksTried.clear()
    }

    /**
     * Review → 本局评测: the card for the game on the board, at once when it has been reviewed,
     * otherwise when the review started here (or the one already running) is done, as it comes
     * up after any review (startReview).
     */
    private fun openReviewCard() {
        if (onlineGameLive()) {
            toast(R.string.online_after_game)
            return
        }
        if (gameController.getMoveHistory().isEmpty()) {
            toast(R.string.replay_none)
            return
        }
        if (currentReview() != null) {
            showReviewCard()
            return
        }
        if (!reviewRunning) startReview()
    }

    /**
     * The review card (ReviewCardView) for the reviewed game on the board, scored for the one
     * human side ([humanSide]): none for two players at one phone or two AIs, where no side is
     * the player's. A card of its own over the dimmed screen; a tap or Back closes it.
     */
    private fun showReviewCard() {
        // A review finishing as the activity goes would show it on a window no longer there.
        if (isFinishing || isDestroyed) return
        val analysis = currentReview() ?: return
        val player = humanSide() ?: return
        // Not over the end of the game: the card waits for it to be closed (closeEnding).
        if (endingSpec != null) {
            reviewCardAfterEnding = true
            return
        }
        val card = reviewCard(analysis, player)
        val view = ReviewCardView(this).apply {
            show(card, reviewCardSubtitle(player, gameController.getMoveHistory().size))
        }
        reviewCardDialog?.dismiss()
        val dialog = Dialog(this, R.style.ChessCardDialog)
        val margin = (16 * resources.displayMetrics.density).toInt()
        // A tap around the card closes it, as one on it does. The layers that take those taps
        // are only ways to close it, as Back is, not more items for a screen reader to read.
        fun <T : View> closer(layer: T): T = layer.apply {
            setOnClickListener { dialog.dismiss() }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        // The margin round the card is inside what scrolls: a ScrollView keeps every touch in
        // it to itself, and taps on padding of its own would close nothing. The card's shadow
        // falls on that margin, so it is drawn there rather than cut off at the card's edge.
        val margins = closer(FrameLayout(this)).apply {
            setPadding(margin, margin, margin, margin)
            clipToPadding = false
            addView(view, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL
            ))
        }
        // In a window too short for the card (split screen), it scrolls rather than being cut off.
        val scroller = ScrollView(this).apply {
            addView(margins, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL
            ))
        }
        val frame = closer(FrameLayout(this)).apply {
            addView(scroller, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
            ))
        }
        view.setOnClickListener { dialog.dismiss() }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(frame)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener { if (reviewCardDialog === dialog) reviewCardDialog = null }
        reviewCardDialog = dialog
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    /**
     * The card's numbers ([ReviewScore]) for the game on the board, which [analysis] is of
     * (currentReview), scored for [player].
     */
    private fun reviewCard(analysis: GameController.Analysis, player: PieceColor): ReviewScore.Card =
        ReviewScore.score(
            gameController.getInitialBoard(), gameController.getMoveHistory(),
            analysis.evals.map { e -> e?.let { PikafishEngine.Score(cp = it.cpRed, mate = it.mateRed) } },
            analysis.best, analysis.verdicts, player,
            studyMoves = gameController.getEndgame()?.mateIn,
            // A study lost by 长将 has moves on the board and moves to play: only its result says so.
            lost = gameController.result()?.let { it.winner != player } == true,
            playerMillis = gameController.clockTime(player)
        )

    /**
     * The card's lines under its title: the player's side, the opponent, the moves, the result;
     * then, on a line of their own, the opening and the mate by name, each when it has one
     * (OpeningNames, MatePatterns), and no second line when neither has.
     */
    private fun reviewCardSubtitle(player: PieceColor, plies: Int): String {
        val side = getString(if (player == PieceColor.RED) R.string.review_card_red else R.string.review_card_black)
        val opponent = when {
            gameController.isEndgameMode() -> getString(R.string.mode_endgame)
            gameController.getGameMode() == GameMode.ONLINE -> getString(R.string.review_card_online)
            else -> difficultyShortName()
        }
        val rounds = (plies + 1) / 2
        val length = resources.getQuantityString(R.plurals.review_card_rounds, rounds, rounds)
        fun outcome(winner: PieceColor?) = getString(
            when (winner) {
                null -> R.string.draw_short
                player -> R.string.review_card_won
                else -> R.string.review_card_lost
            }
        )
        // Online, the room's result (a resignation leaves none on the board); here, the game's.
        val roomResult = onlineResult.takeIf { onlineSession != null }
        val result = gameController.result()
        val ending = when {
            roomResult != null -> outcome(roomResult.winner)
            result != null -> outcome(result.winner)
            gameController.isGameOver() && gameController.isEndgameMode() -> getString(R.string.endgame_failed_title)
            else -> getString(R.string.result_unfinished)
        }
        val first = listOf(side, opponent, length, ending).joinToString(" · ")
        val names = listOfNotNull(
            gameController.opening()?.let { getString(NameText.opening(it)) },
            gameController.matePattern()?.let { getString(NameText.mate(it)) }
        )
        return if (names.isEmpty()) first else first + "\n" + names.joinToString(" · ")
    }

    /** Moves the replay to the next marked move after the one on the board, or the one before. */
    private fun jumpToMistake(direction: Int) {
        val analysis = currentReview() ?: return
        val index = gameController.getReplayIndex()
        val marks = reviewMarks(analysis).keys
        val target = if (direction > 0) marks.filter { it > index }.minOrNull()
            else marks.filter { it < index }.maxOrNull()
        if (target == null) toast(R.string.review_no_mistake) else {
            gameController.replayGoTo(target)
            updateReplayBar()
        }
    }

    private fun openReviewAt(analysis: GameController.Analysis) {
        reviewFocus(analysis)?.let { gameController.replayGoTo(it) }
        updateReplayBar()
    }

    /** The analysis of the game on the board, if its moves have not changed since. */
    private fun currentReview(): GameController.Analysis? {
        val analysed = reviewedMoves ?: return null
        val moves = gameController.getMoveHistory()
        if (analysed.size != moves.size) return null
        if (analysed.indices.any { analysed[it].from != moves[it].from || analysed[it].to != moves[it].to }) return null
        return review
    }

    /**
     * The moves to mark on the graph: the review's mistakes and blunders ([reviewVerdicts]).
     * Keyed by the position each was played from, the one whose line under the board explains
     * that move and whose arrow shows the better one.
     */
    private fun reviewMarks(analysis: GameController.Analysis): Map<Int, EvalGraphView.Mark> =
        reviewVerdicts(analysis).mapValues { (_, verdict) ->
            if (verdict == Review.Verdict.BLUNDER) EvalGraphView.Mark.BLUNDER else EvalGraphView.Mark.MISTAKE
        }

    /**
     * The moves the review names mistakes and blunders, by the position each was played from:
     * in a game, those the deeper search confirmed. A study is judged by its mate, as its card
     * judges it ([studyVerdicts]), so the panel and the graph say what the card says.
     */
    private fun reviewVerdicts(analysis: GameController.Analysis): Map<Int, Review.Verdict> =
        studyVerdicts(analysis) ?: analysis.verdicts

    /**
     * In a study, the card's verdicts (ReviewScore.Card.judged): the move that lost it as its one
     * blunder, and none in a study solved, whatever the deeper search made of a sacrifice on the
     * way to the mate. Null in a game, or with no side the player's.
     */
    private fun studyVerdicts(analysis: GameController.Analysis): Map<Int, Review.Verdict>? {
        if (gameController.getEndgame() == null) return null
        val player = humanSide() ?: return null
        return reviewCard(analysis, player).judged
    }

    /**
     * The move the review opens at and bands on the graph, the arrow from it showing the better
     * one: the player's costliest confirmed mistake in a game (Analysis.mistake), the move that
     * lost a study in one, and none in a study solved.
     */
    private fun reviewFocus(analysis: GameController.Analysis): Int? {
        val study = studyVerdicts(analysis) ?: return analysis.mistake?.index
        return study.keys.firstOrNull()
    }

    // A longer look at the position the player stops on: its move replaces the shallow one.
    private val deepLooks = mutableMapOf<Int, com.yingwang.chinesechess.model.Move>()
    private val deepLooksTried = mutableSetOf<Int>()
    private var deepLookJob: kotlinx.coroutines.Job? = null
    private var deepLookIndex: Int? = null
    private val deepLookHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val deepLookStart = Runnable {
        val index = deepLookIndex ?: return@Runnable
        if (!gameController.isInReplayMode() || gameController.getReplayIndex() != index) return@Runnable
        deepLookJob = gameController.deepLook(index) { move ->
            runOnUiThread {
                deepLooksTried += index
                if (move != null) deepLooks[index] = move
                if (deepLookIndex == index) deepLookIndex = null
                if (gameController.isInReplayMode() && gameController.getReplayIndex() == index) updateReviewPanel()
            }
        }
    }

    /** Starts a longer look at [index] once the player has stayed there a moment. */
    private fun scheduleDeepLook(index: Int) {
        if (deepLookIndex == index || index in deepLooksTried) return
        cancelDeepLook()
        deepLookIndex = index
        deepLookHandler.postDelayed(deepLookStart, DEEP_LOOK_DELAY_MS)
    }

    private fun cancelDeepLook() {
        deepLookHandler.removeCallbacks(deepLookStart)
        deepLookJob?.cancel()
        deepLookJob = null
        deepLookIndex = null
    }

    /** Whether the review panel is up: an analysed game, or one being analysed, is being replayed. */
    private fun reviewPanelShown(): Boolean =
        gameController.isInReplayMode() && (currentReview() != null || reviewRunning)

    /**
     * Shows the review panel while an analysed game is replayed, with the line for the position
     * on the board and the engine's move from it drawn as an arrow. The bottom bar makes way
     * for the panel, so the graph has room to read.
     */
    private fun updateReviewPanel() {
        val analysis = currentReview()
        val replaying = gameController.isInReplayMode()
        val show = reviewPanelShown()
        if (show != (reviewPanel.visibility == View.VISIBLE)) {
            reviewPanel.visibility = if (show) View.VISIBLE else View.GONE
            buttonContainer.visibility = if (show) View.GONE else View.VISIBLE
            // The panel's first line says where the game stands, and the cards whose move it is:
            // the status line and the evaluation row above the board only repeated them, and took
            // room the board, made smaller for the panel, could use. Gone while it is up (the
            // evaluation row back afterwards as the setting has it, see applyEvalVisibility).
            statusContainer.visibility = if (show) View.GONE else View.VISIBLE
            applyEvalVisibility()
            // With the bottom bar gone the board's lower edge is the screen's, so it leaves room
            // for the strip and the panel; on a tall phone it keeps its full width anyway.
            val dp = resources.displayMetrics.density
            val reserve = (BOARD_RESERVE_DP * dp).toInt() +
                if (show) resources.getDimensionPixelSize(R.dimen.review_panel_height) + (14 * dp).toInt() else 0
            (boardView.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = reserve
            boardView.requestLayout()
        }
        val index = gameController.getReplayIndex()
        val moreToCome = index < gameController.getReplayLength()
        // Only for the game the analysis (and the longer looks, made with it) was of: another
        // game's arrows at the same move numbers would point anywhere.
        val engineMove = when {
            analysis == null -> null
            index in deepLooks -> deepLooks[index]
            else -> analysis.best.getOrNull(index)
        }
        // Outside a replay the arrow is the hint, while it holds (it is drawn again on a new board
        // after a change of theme or font size).
        boardView.showSuggestion(if (replaying) engineMove?.takeIf { moreToCome } else currentHint()?.move)
        if (!show) return
        if (analysis == null) {
            reviewInfoText.text = reviewProgress ?: getString(R.string.review_running)
            reviewGraph.setData(emptyList(), emptyMap(), null, null)
            return
        }
        reviewGraph.setCurrent(index)
        reviewInfoText.text = reviewLine(analysis, index)
        if (moreToCome) scheduleDeepLook(index) else cancelDeepLook()
    }

    /**
     * The line for the position after [index] moves: the move played from it, named a mistake or
     * blunder only when the review names it so ([reviewVerdicts]: the deeper search confirmed it,
     * or in a study it lost the study), the engine's move when that was different, and how the
     * position went.
     */
    private fun reviewLine(analysis: GameController.Analysis, index: Int): String {
        val moves = gameController.getMoveHistory()
        if (index >= moves.size) {
            // A game reviewed before it is over ends on the position still being played. A game
            // ended by a mate with a traditional name ends on that name (MatePatterns).
            val mate = if (gameController.isGameOver()) gameController.matePattern() else null
            val end = if (mate != null) getString(R.string.review_end, getString(NameText.mate(mate)))
            else getString(
                if (gameController.isGameOver()) R.string.review_end else R.string.review_now,
                analysis.evals.getOrNull(index)?.let { evalSummary(it) } ?: ""
            )
            return if (reviewFocus(analysis) == null && humanSide() != null) end + "\n" + getString(R.string.review_none) else end
        }
        val before = gameController.getInitialBoard().copy()
        for (i in 0 until index) before.makeMoveInPlace(moves[i])
        val move = moves[index]
        val side = getString(if (move.piece.color == PieceColor.RED) R.string.red_short else R.string.black_short)
        val deep = index in deepLooks
        val engineMove = if (deep) deepLooks[index] else analysis.best.getOrNull(index)
        val agrees = engineMove != null && engineMove.from == move.from && engineMove.to == move.to
        val tag = when (reviewVerdicts(analysis)[index]) {
            Review.Verdict.BLUNDER -> getString(R.string.review_tag_blunder)
            Review.Verdict.MISTAKE -> getString(R.string.review_tag_mistake)
            else -> null
        }
        val headline = getString(R.string.review_move, index / 2 + 1, side, notation(move, before)) +
            (tag?.let { " · $it" } ?: "")
        val swing = getString(
            R.string.review_swing,
            analysis.evals.getOrNull(index)?.let { evalSummary(it) } ?: "?",
            analysis.evals.getOrNull(index + 1)?.let { evalSummary(it) } ?: "?"
        )
        val advice = when {
            engineMove == null -> null
            agrees -> getString(if (deep) R.string.review_same_deep else R.string.review_same)
            else -> getString(if (deep) R.string.review_better_deep else R.string.review_better, notation(engineMove, before))
        }
        val thinking = if (!deep && deepLookIndex == index) " · " + getString(R.string.review_deep_running) else ""
        return headline + "\n" + listOfNotNull(advice, swing).joinToString(" · ") + thinking
    }

    // ── Dialogs ──

    /** A game with moves on the board and no result yet. */
    private fun gameInProgress(): Boolean {
        return gameController.getMoveHistory().isNotEmpty() && !gameController.isGameOver()
    }

    /**
     * Runs [action] at once, or after the player agrees to give up the game in progress. Every
     * way to replace that game (New game, a study, a room) comes through here. A challenge game
     * the player has moved in is given up as a loss ([challengeResignable]): the question says so,
     * and the game is resigned and rated before [action] runs, so a losing game can no longer
     * be dropped for free. Anything else is given up as before, uncounted.
     */
    private fun confirmAbandonThen(action: () -> Unit) {
        if (!gameInProgress()) {
            action()
            return
        }
        val resigns = challengeResignable()
        val message = if (resigns) getString(R.string.abandon_message) + "\n" + getString(R.string.abandon_challenge_loss)
        else getString(R.string.abandon_message)
        AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setTitle(R.string.abandon_title)
            .setMessage(message)
            .setPositiveButton(R.string.abandon_confirm) { _, _ ->
                if (resigns) resignChallengeGame()
                action()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /**
     * Whether giving up the game on the board counts as a loss: a challenge game against the AI,
     * still on, in which the player has made a move, and rated at all (not one the fallback engine
     * played in, GameController.fallbackPlayed). Practice, two players, two AIs and studies are
     * given up uncounted, as is a challenge game the player has not yet moved in.
     */
    private fun challengeResignable(): Boolean {
        if (!isRatedGame() || gameController.isGameOver() || gameController.fallbackPlayed) return false
        val player = gameController.getAIColor().opposite()
        return gameController.getMoveHistory().any { it.piece.color == player }
    }

    /**
     * Ends the challenge game on the board as the player's loss and rates it, once, the way a game
     * lost on the board is rated (showGameOver): no dialog, the status line says it was resigned.
     * With no end of the game shown, its sound is played here: the guqin for a loss, which took
     * the place of the game-over beep.
     */
    private fun resignChallengeGame() {
        val result = gameController.resign() ?: return
        audioManager.playEndingResult(EndingText.mood(result.winner, gameController.getAIColor().opposite()))
        RatingSystem.recordGame(this, gameController.getDifficulty(), 0.0)
        Leaderboard.post(this)
        boardView.highlightMove(gameController.getMoveHistory().lastOrNull())
        updateStatus()
    }

    /**
     * New game: a card for each kind of game, what it is on the right (against the computer, one
     * phone, watching, the studies, a room code).
     */
    private fun showNewGameDialog() {
        val sheet = ChessSheet(this, getString(R.string.new_game))
        // The mode and side go to the level sheet and are set on the new game there, once a level
        // is confirmed: set here, they changed the game on the board, which went on with the wrong
        // sides when that dialog was cancelled.
        sheet.action(getString(R.string.play_red_vs_ai), getString(R.string.vs_ai_value)) {
            showDifficultyDialog(GameMode.PLAYER_VS_AI, PieceColor.BLACK)
        }
        sheet.action(getString(R.string.play_black_vs_ai), getString(R.string.vs_ai_value)) {
            showDifficultyDialog(GameMode.PLAYER_VS_AI, PieceColor.RED)
        }
        sheet.action(getString(R.string.two_players), getString(R.string.two_players_value)) {
            beginNewGame {
                // The game given up for this one is not picked up again at the next launch.
                gameController.deleteSavedGame(this)
                gameController.setGameMode(GameMode.PLAYER_VS_PLAYER)
                gameController.startNewGame()
            }
        }
        sheet.action(getString(R.string.watch_ai), getString(R.string.watch_ai_value)) {
            showDifficultyDialog(GameMode.AI_VS_AI, PieceColor.BLACK)
        }
        sheet.action(getString(R.string.endgame_practice),
            getString(R.string.endgame_practice_value, EndgameStudies.all(this).size)) { showEndgameDialog() }
        // The game on the board was given up before this list opened.
        sheet.action(getString(R.string.online_play), getString(R.string.online_play_value)) { showOnlineDialog(confirmed = true) }
        sheet.show()
    }

    /**
     * The studies by length of mate: each a card with its name and the book it comes from, its
     * mate on the right, with a ✓ once solved.
     */
    private fun showEndgameDialog() {
        val studies = EndgameStudies.all(this)
        val solved = EndgameStudies.solved(this)
        val sheet = ChessSheet(
            this, getString(R.string.endgame_select_progress, solved.count { id -> studies.any { it.id == id } }, studies.size)
        )
        for (study in studies) {
            val mate = getString(R.string.endgame_mate_in, study.mateIn)
            sheet.action(
                study.name,
                if (study.id in solved) "✓ $mate" else mate,
                study.source.takeIf { it.isNotEmpty() }?.let { getString(R.string.endgame_source, it) }
            ) { startStudy(study) }
        }
        sheet.show()
    }

    private fun startStudy(study: EndgameStudy) {
        beginNewGame {
            // As with any new game, the one it replaces is not picked up again at the next launch.
            gameController.deleteSavedGame(this)
            gameController.startEndgame(study)
        }
    }

    /**
     * Every new game on this phone goes through here (the online ones through beginOnline and
     * leaveOnline): [start] sets it up on the controller, whose new game leaves any replay of the
     * old one. A review still being worked out for the old game is stopped first; afterwards the
     * replay bar, the review panel and the board's input are set for the new game. A new game
     * begun from a replay used to keep the old replay bar, and a board that took no touches.
     */
    private fun beginNewGame(start: () -> Unit) {
        // The end of the last game goes, however the new one was asked for.
        dismissEnding()
        stopReview()
        forgetReview()
        // Cleared here, not only when the position changes: a new game can open on the very
        // position a hint was given for (the first move of the last game).
        clearHint()
        start()
        boardView.clearSelection()
        boardView.highlightMove(gameController.getMoveHistory().lastOrNull())
        updateGameModeDisplay()
        updateReplayBar()
    }

    /**
     * Solved: next study or the same again. Not solved: again, or see how it goes. Shown as the
     * end of a game (showEnding) with the buttons the dialog had, in its order (neutral,
     * negative, positive); a study ended by a mate with a name ([result]) plays it first.
     */
    private fun showEndgameResult(solved: Boolean, result: GameController.GameResult? = null) {
        val study = gameController.getEndgame() ?: return
        if (solved) EndgameStudies.markSolved(this, study.id)
        val next = EndgameStudies.nextUnsolved(this, study)
        val pattern = result?.let { EndingText.mate(it, gameController.matePattern()) }
        showEnding {
            EndingOverlay.Spec(
                mood = EndingText.studyMood(solved),
                name = pattern?.let { getString(NameText.mate(it)) },
                title = EndingText.bare(getString(EndingText.studyTitle(solved))),
                reason = if (solved) getString(R.string.endgame_solved_message, study.name, study.mateIn)
                else getString(R.string.endgame_failed_message, study.mateIn),
                extra = null,
                buttons = if (solved) listOfNotNull(
                    endingButton(R.string.endgame_retry) { startStudy(study) },
                    next?.let { endingButton(R.string.endgame_next) { startStudy(it) } }
                ) else listOfNotNull(
                    next?.let { endingButton(R.string.endgame_next) { startStudy(it) } },
                    endingButton(R.string.endgame_solution) { showSolution(study) },
                    endingButton(R.string.endgame_retry) { startStudy(study) }
                )
            )
        }
    }

    private fun showSolution(study: EndgameStudy) {
        dismissEnding()
        // The study is set up afresh for its solution: a review of the attempt is over with it.
        stopReview()
        forgetReview()
        gameController.showSolution(study)
        updateGameModeDisplay()
        updateReplayBar()
        Snackbar.make(boardView, R.string.endgame_solution_note, Snackbar.LENGTH_LONG).show()
    }

    private fun updateReplayBar() {
        val replaying = gameController.isInReplayMode()
        // Every way into or out of a replay ends here, so Back follows it.
        exitReplayOnBack.isEnabled = replaying
        replayBar.visibility = if (replaying) View.VISIBLE else View.GONE
        moveStrip.visibility = if (replaying) View.GONE else View.VISIBLE
        // A replayed position is only to look at: no picking up pieces, no stale selection.
        boardView.acceptsInput = !replaying
        if (replaying) {
            boardView.clearSelection()
            replayProgressText.text = getString(
                R.string.replay_counter, gameController.getReplayIndex(), gameController.getReplayLength()
            )
        }
        updateReviewPanel()
    }

    private fun exitReplay() {
        stopReview()
        boardView.showSuggestion(null)
        gameController.exitReplayMode()
        // Back on the live game, mark its last move again, not the one the replay stopped on.
        boardView.highlightMove(gameController.getMoveHistory().lastOrNull())
        updateGameModeDisplay()
        updateReplayBar()
    }

    /**
     * English uses the WXF letters (C2=5); Chinese the four-character notation (炮二平五).
     * Read each time, not cached: the activity now outlives a change of language
     * (onConfigurationChanged), and the notation should follow it.
     */
    private val westernNotation: Boolean get() = resources.getBoolean(R.bool.western_notation)

    private fun notation(move: com.yingwang.chinesechess.model.Move, boardBefore: com.yingwang.chinesechess.model.Board): String =
        if (westernNotation) MoveNotation.formatWestern(move, boardBefore) else MoveNotation.format(move, boardBefore)

    /** The running evaluation is hidden unless the player asks for it: it gives too much away. */
    private val showEval: Boolean get() = settings.getBoolean(KEY_SHOW_EVAL, false)

    private fun applyEvalVisibility() {
        // Never during an online game: the engine's reading would be help. Nor under the review
        // panel, whose first line gives the same reading (see updateReviewPanel).
        evalRow.visibility = if (showEval && !onlineGameLive() && !reviewPanelShown()) View.VISIBLE else View.GONE
    }

    private fun toggleEval() {
        settings.edit().putBoolean(KEY_SHOW_EVAL, !showEval).apply()
        applyEvalVisibility()
    }

    private fun preferredDifficulty(): AIDifficulty? =
        settings.getString(KEY_DIFFICULTY, null)?.let { name -> AIDifficulty.values().firstOrNull { it.name == name } }

    /** Challenge games count towards the rating and allow no hints or take-backs; practice games are the opposite. */
    private val challengeMode: Boolean get() = settings.getBoolean(KEY_CHALLENGE, false)

    /** Whether the game on the board is a challenge game: as it was saved, if it was resumed; else the setting. */
    private fun challengeGame(): Boolean = gameController.savedChallenge ?: challengeMode

    /** Whether hints and undo are withheld in the game on the board. */
    private fun isRatedGame(): Boolean =
        challengeGame() && gameController.getGameMode() == GameMode.PLAYER_VS_AI && !gameController.isEndgameMode()

    /**
     * Picks a level (each a card with a few words on how it plays, the chosen one filled) and
     * practice or challenge (a switch, with a ? that opens what the two mean), rebuilds the
     * controller with them and starts a fresh game in [mode], the AI playing [aiColor]. Nothing
     * changes until Start: cancelled, the game on the board goes on as it was. On the first
     * launch the same sheet asks the player's level; leaving it keeps 初级.
     */
    private fun showDifficultyDialog(
        mode: GameMode = gameController.getGameMode(),
        aiColor: PieceColor = gameController.getAIColor(),
        firstRun: Boolean = false
    ) {
        val names = resources.getStringArray(R.array.difficulty_short)
        val notes = resources.getStringArray(R.array.difficulty_notes_short)
        // The longer line on who each level suits, for a screen reader.
        val described = resources.getStringArray(R.array.difficulty_notes)
        var chosen = (preferredDifficulty() ?: gameController.getDifficulty()).ordinal

        val sheet = ChessSheet(this, getString(if (firstRun) R.string.difficulty_first_title else R.string.difficulty_title))
        val cards = names.indices.map { i ->
            sheet.card(names[i], notes[i], quiet = true).apply {
                contentDescription = getString(R.string.level_description, names[i], described[i])
            }
        }
        cards.forEachIndexed { i, card ->
            card.setChosen(i == chosen)
            card.setOnClickListener {
                chosen = i
                cards.forEachIndexed { k, other -> other.setChosen(k == i) }
            }
        }
        sheet.reveal(cards[chosen])
        val challengeSwitch = sheet.toggle(
            getString(R.string.challenge_mode), challengeMode,
            getString(R.string.challenge_mode_note), getString(R.string.challenge_mode_help)
        )
        sheet.buttons(getString(R.string.cancel), getString(R.string.start_game)) {
            val difficulty = AIDifficulty.values()[chosen]
            settings.edit()
                .putString(KEY_DIFFICULTY, difficulty.name)
                .putBoolean(KEY_CHALLENGE, challengeSwitch.isChecked)
                .apply()

            beginNewGame {
                // A fresh game replaces the one on the board, which is not picked up again at the
                // next launch (nor, its setting changed, resumed as the other kind of game).
                gameController.deleteSavedGame(this@MainActivity)
                gameController.destroy()
                gameController = GameController(this@MainActivity, difficulty, audioManager)
                setupGameControllerCallbacks()

                gameController.setGameMode(mode, aiColor)
                gameController.startNewGame()
            }
        }
        // Cancel, Back or a tap off the sheet: on the first launch the level stays 初级, asked no more.
        sheet.setOnCancelListener {
            if (firstRun) settings.edit().putString(KEY_DIFFICULTY, gameController.getDifficulty().name).apply()
        }
        sheet.setOnDismissListener {
            // The first clock starts once the question is answered, not under it.
            if (firstRun) gameController.restartClockIfUnplayed()
        }
        sheet.show()
    }

    /**
     * More: four cards, each with what it holds or how it stands on the right (the game on the
     * board, review and replay, the leaderboard, the sound), and resign while an online game is
     * being played. Playing a friend and the AI level are both in New game; the leaderboard is in
     * the record.
     */
    private fun showMoreDialog() {
        val sheet = ChessSheet(this, getString(R.string.more))
        sheet.action(getString(R.string.new_game), gameCaption()) {
            if (onlineSession != null) confirmLeaveOnline { showNewGameDialog() }
            else confirmAbandonThen { showNewGameDialog() }
        }
        // While an online game is played Review holds only the export.
        sheet.action(getString(R.string.review_game), if (onlineGameLive()) null else getString(R.string.more_review_value)) {
            showReviewMenu()
        }
        sheet.action(getString(R.string.my_stats), getString(R.string.leaderboard)) { showStatsDialog() }
        sheet.action(getString(R.string.menu_settings), getString(if (isMuted) R.string.more_sound_off else R.string.more_sound_on)) {
            showSettingsMenu()
        }
        if (onlineGameLive() && onlineSession?.opponentJoined == true) {
            sheet.action(getString(R.string.online_resign)) { confirmResign() }
        }
        sheet.show()
    }

    private fun showReviewMenu() {
        val sheet = ChessSheet(this, getString(R.string.review_game))
        if (!onlineGameLive()) {
            sheet.action(getString(R.string.analysis_title)) { startReview() }
            // The card scores the one human side: not offered for two players or two AIs. Its
            // total is on the right once the game has been reviewed.
            humanSide()?.let { player ->
                sheet.action(getString(R.string.review_card_title), reviewTotal(player)) { openReviewCard() }
            }
            sheet.action(getString(R.string.replay_title)) { toggleReplay() }
        }
        sheet.action(getString(R.string.export)) { exportMoveHistory() }
        sheet.show()
    }

    /** The review card's total for the game on the board, as its ring shows it; null before a review. */
    private fun reviewTotal(player: PieceColor): String? {
        val analysis = currentReview() ?: return null
        val total = reviewCard(analysis, player).total ?: return null
        return String.format(resources.configuration.locales[0], "%.1f", total)
    }

    /** Settings: each card a setting by name, as it stands on the right; a tap changes or opens it. */
    private fun showSettingsMenu() {
        val sheet = ChessSheet(this, getString(R.string.menu_settings))
        sheet.action(getString(R.string.sound_setting), getString(if (isMuted) R.string.value_off else R.string.value_on)) {
            toggleMute()
        }
        if (onlineSession == null) {
            sheet.action(getString(R.string.eval_setting), getString(if (showEval) R.string.value_shown else R.string.value_hidden)) {
                toggleEval()
            }
        }
        sheet.action(getString(R.string.theme_title), appearanceName()) { showThemeDialog() }
        sheet.action(getString(R.string.about), versionName()) { showAboutDialog() }
        sheet.show()
    }

    private fun toggleReplay() {
        if (onlineGameLive() && !gameController.isInReplayMode()) {
            toast(R.string.online_after_game)
            return
        }
        if (gameController.isInReplayMode()) {
            exitReplay()
            toast(R.string.replay_exited)
        } else if (gameController.enterReplayMode()) {
            updateGameModeDisplay()
            updateReplayBar()
            // A reviewed game opens with its review panel, and its card over it as in review.
            if (currentReview() != null) showReviewCard()
        } else {
            toast(R.string.replay_none)
        }
    }

    private fun toggleMute() {
        isMuted = !isMuted
        settings.edit().putBoolean("muted", isMuted).apply()
        audioManager.setMuted(isMuted)
        toast(if (isMuted) R.string.muted_toast else R.string.unmuted_toast)
    }

    /**
     * 战绩: the player's title, rating, games, wins, losses and draws, and win rate, a card each,
     * with the leaderboard (Play Games, signing in if need be) and Close under them.
     */
    private fun showStatsDialog() {
        val stats = RatingSystem.getStats(this)
        val sheet = ChessSheet(this, getString(R.string.my_stats))
        sheet.info(getString(R.string.stats_rank), stats.rankTitle)
        sheet.info(getString(R.string.stats_rating), stats.rating.toString())
        sheet.info(getString(R.string.stats_games), resources.getQuantityString(R.plurals.stats_games_count, stats.games, stats.games))
        sheet.info(getString(R.string.stats_results), getString(R.string.stats_results_value, stats.wins, stats.losses, stats.draws))
        sheet.info(getString(R.string.stats_win_rate), stats.winRate)
        sheet.buttons(getString(R.string.leaderboard), getString(R.string.close), onGhost = { Leaderboard.show(this) }) {}
        sheet.show()
    }

    private fun exportMoveHistory() {
        val moves = gameController.getMoveHistory()
        if (moves.isEmpty()) {
            toast(R.string.export_none)
            return
        }

        val sb = StringBuilder()
        sb.appendLine(getString(R.string.export_title))
        sb.appendLine(getString(R.string.export_date, SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())))
        sb.appendLine(getString(R.string.export_mode, modeDescription()))
        sb.appendLine(getString(R.string.export_moves, (moves.size + 1) / 2))
        sb.appendLine(getString(
            R.string.export_time,
            GameClock.format(gameController.clockTime(PieceColor.RED)),
            GameClock.format(gameController.clockTime(PieceColor.BLACK)),
            GameClock.format(gameController.totalClockTime())
        ))
        sb.appendLine("─".repeat(30))
        sb.appendLine()

        val notations = MoveNotation.formatAll(moves, gameController.getInitialBoard(), westernNotation)
        moves.forEachIndexed { index, _ ->
            val moveNum = index / 2 + 1
            if (index % 2 == 0) {
                sb.append(String.format(Locale.US, "%2d. %-10s", moveNum, notations[index]))
            } else {
                sb.appendLine(String.format(Locale.US, "%-10s", notations[index]))
            }
        }
        if (moves.size % 2 == 1) sb.appendLine()

        sb.appendLine()
        sb.appendLine("─".repeat(30))

        val board = gameController.getCurrentBoard()
        val onlineEnd = onlineResult
        val result = when {
            board.isCheckmate() -> getString(R.string.wins_short, sideName(board.currentPlayer.opposite()))
            board.isStalemate() -> getString(R.string.stalemate_win_short, sideName(board.currentPlayer.opposite()))
            onlineSession != null && onlineEnd != null -> resultShort(onlineEnd.winner)
            gameController.result() != null -> resultShort(gameController.result()!!.winner)
            else -> getString(R.string.result_unfinished)
        }
        sb.appendLine(getString(R.string.export_result, result))

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.export_title))
            putExtra(Intent.EXTRA_TEXT, sb.toString())
        }
        startActivity(Intent.createChooser(intent, getString(R.string.export)))
    }

    /** The app's version, as About and Settings' About card show it. */
    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun showAboutDialog() {
        AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setTitle(R.string.about_title)
            // The version only: a last line of hard-coded English ("Difficulty: NOVICE, Engine: ...")
            // followed it in either language; the level is in the header already.
            .setMessage(getString(R.string.about_body, versionName()))
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    // ── Playing a friend online ──
    // The room and its moves are in Firebase (online.OnlineSession), shared with the web version.
    // The board here is the controller's ONLINE mode: your own pieces only, turned round when you
    // play black, no engine, no hints, no take-backs. The hint and undo buttons become resign and
    // leave for the length of the game.

    private var onlineSession: OnlineSession? = null
    /** The moves as the database has them, with the server's time of each (for the clocks). */
    private var onlineMoves: List<OnlineProtocol.WireMove> = emptyList()
    private var onlineStartedAt: Long? = null
    /** Server time the clocks stopped, for a game that ended off the board (a resignation). */
    private var onlineEndedAt: Long? = null
    /** The result this player was shown (its own board's, or the room's). */
    private var onlineResult: OnlineProtocol.WireResult? = null
    /** The result as the room holds it, once written by either side. */
    private var onlineRoomResult: OnlineProtocol.WireResult? = null
    /**
     * The result of a game this player's own move ended, with that move's index: written once
     * the database has taken the move, and dropped if it turned the move down.
     */
    private var pendingOnlineResult: Pair<Int, OnlineProtocol.WireResult>? = null
    /** The friend's connection; null until they have taken their seat. */
    private var opponentConnected: Boolean? = null
    /** Shown in the status line once this phone has been without a connection for a moment. */
    private var onlineReconnecting = false
    private var onlineEntryDialog: AlertDialog? = null
    private var waitingDialog: AlertDialog? = null
    private var preferredHostSide: PieceColor = PieceColor.RED
    /** Going back to the room of an online game the app was taken away from (rejoinSavedOnlineGame). */
    private var rejoining: kotlinx.coroutines.Job? = null
    private val reconnectHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val showReconnecting = Runnable {
        if (onlineSession?.connected == false) {
            onlineReconnecting = true
            updateStatus()
        }
    }

    /** An online game with both players seated and no result yet. */
    private fun onlineGameLive(): Boolean = onlineSession != null && !gameController.isGameOver()

    /** Each side's time from the server's timestamps, so both players' clocks agree. */
    private val onlineClock = object : GameController.ClockSource {
        private fun times(): Pair<Long, Long> {
            val session = onlineSession ?: return 0L to 0L
            val now = when {
                gameController.isGameOver() -> onlineEndedAt
                else -> session.serverNow()
            }
            return OnlineProtocol.sideTimes(onlineStartedAt, onlineMoves.map { it.serverTime }, now)
        }

        override fun elapsed(side: PieceColor): Long = times().let { if (side == PieceColor.RED) it.first else it.second }

        override fun running(): PieceColor? {
            val session = onlineSession ?: return null
            if (!session.opponentJoined || onlineStartedAt == null) return null
            return gameController.getCurrentBoard().currentPlayer
        }
    }

    private val onlineListener = object : OnlineSession.Listener {
        override fun onOpponentJoined() {
            onlineSession?.let { OnlineStore.save(this@MainActivity, it.code, it.myColor) }
            val wasWaiting = waitingDialog != null
            waitingDialog?.dismiss()
            waitingDialog = null
            if (wasWaiting) {
                val msg = if (onlineSession?.isQuickMatchHost == true) {
                    getString(R.string.online_you_play, sideName(onlineSession!!.myColor))
                } else {
                    getString(R.string.online_joined)
                }
                Snackbar.make(boardView, msg, Snackbar.LENGTH_LONG).show()
            }
            updateGameModeDisplay()
        }

        override fun onMoves(moves: List<OnlineProtocol.WireMove>) = syncOnlineMoves(moves)

        override fun onOpponentConnected(connected: Boolean?) {
            opponentConnected = connected
            updateGameModeDisplay()
        }

        override fun onConnectionChanged(connected: Boolean) {
            reconnectHandler.removeCallbacks(showReconnecting)
            if (connected) {
                onlineReconnecting = false
                updateStatus()
            } else {
                reconnectHandler.postDelayed(showReconnecting, RECONNECTING_DELAY_MS)
            }
        }

        override fun onResult(result: OnlineProtocol.WireResult) {
            // An older version writes a stalemate without its winner; the moves say who it is.
            val complete = OnlineProtocol.completeResult(result, onlineMoves.size)
            onlineRoomResult = complete
            // A resignation's server time is where both players' clocks stop.
            complete.serverTime?.let {
                onlineEndedAt = it
                updateClocks()
            }
            val shown = onlineResult
            // Theirs arrived first (a resignation, or a result this board has not reached): its
            // end of the game plays its sound, as one reached on the board does; unless it
            // replaces one that already has (onlineEndSounded), the game's end sounding once.
            val sound = !onlineEndSounded()
            if (shown != null) {
                if (OnlineProtocol.sameOutcome(shown, complete)) return
                // The room took another result than the one this board announced (the friend's
                // got there first, or this one was turned down): the room's is the game's, and
                // the player is told it, as the friend is.
                dismissEnding()
                onlineResult = null
                pendingOnlineResult = null
            }
            endWithRoomResult(complete, sound)
        }

        override fun onStartedAt(serverTime: Long?) {
            onlineStartedAt = serverTime
            updateClocks()
        }

        override fun onRoomClosed() {
            if (gameController.isGameOver()) return
            toast(R.string.online_room_closed)
            leaveOnline(finishedBefore = true)
        }
    }

    private fun extractInviteCode(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return null
        val param = data.getQueryParameter("room")
        val candidate = if (!param.isNullOrBlank()) {
            OnlineProtocol.extractCode(param) ?: OnlineProtocol.normalizeCode(param)
        } else {
            OnlineProtocol.extractCode(data.toString())
        }
        return candidate?.takeIf { OnlineProtocol.isValidCode(it) }
    }

    /**
     * Handles an incoming `?room=CODE` invite link from either cold start ([fromLaunch]) or
     * [onNewIntent]. Consumes the intent URI so orientation/theme changes do not re-trigger it.
     */
    private fun handleInviteIntent(intent: Intent?, fromLaunch: Boolean): Boolean {
        val code = extractInviteCode(intent) ?: return false
        intent?.data = null
        intent?.action = null
        onlineEntryDialog?.dismiss()
        onlineEntryDialog = null

        if (fromLaunch) {
            if (OnlineStore.load(this)?.code == code) {
                return rejoinSavedOnlineGame()
            }
            OnlineStore.clear(this)
            joinRoom(code)
            return true
        }

        if (rejoining?.isActive == true) {
            rejoining?.cancel()
            rejoining = null
        }

        val current = onlineSession
        when {
            current?.code == code -> return true
            current != null -> confirmLeaveOnline { joinRoom(code) }
            else -> confirmAbandonThen { joinRoom(code) }
        }
        return true
    }

    private fun roundedBg(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int = 0,
        strokeWidthPx: Int = 0
    ): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fillColor)
            if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
        }

    private fun readClipboardText(): String? {
        val clipboard = getSystemService(android.content.ClipboardManager::class.java) ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0).coerceToText(this)?.toString()
    }

    private fun copyRoomCode(code: String) {
        val clipboard = getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("room_code", code))
        Toast.makeText(this, getString(R.string.online_code_copied, code), Toast.LENGTH_SHORT).show()
    }

    private fun runOnlineAction(confirmed: Boolean, action: () -> Unit) {
        if (confirmed) action() else confirmAbandonThen(action)
    }

    /**
     * Single-screen online entry:
     * (a) 1-tap Quick Match (no code needed),
     * (b) 1-tap Create Room with lightweight inline Red/Black toggle (default Red),
     * (c) 4-digit numeric keypad auto-join (auto-triggers on 4th digit, plus 1-tap Paste for
     *     full invite URLs or legacy 6-character codes).
     */
    private fun showOnlineDialog(prefill: String = "", confirmed: Boolean = false) {
        // The room of the game picked up at launch counts too, while the way back to it is still
        // being found: a second room begun meanwhile would have both reporting to this screen.
        if (rejoining?.isActive == true) {
            toast(R.string.online_already)
            return
        }
        val active = onlineSession
        if (active != null) {
            if (!active.opponentJoined) showWaitingDialog(active) else toast(R.string.online_already)
            return
        }

        val dp = resources.displayMetrics.density
        val accentColor = ContextCompat.getColor(this, R.color.chess_accent)
        val onAccentColor = ContextCompat.getColor(this, R.color.chess_on_accent)
        val cardBgColor = ContextCompat.getColor(this, R.color.chess_card_bg)
        val strokeColor = ContextCompat.getColor(this, R.color.chess_panel_stroke)
        val btnBgColor = ContextCompat.getColor(this, R.color.chess_button_bg)
        val btnTextColor = ContextCompat.getColor(this, R.color.chess_button_text)
        val textColor = ContextCompat.getColor(this, R.color.chess_text)
        val secondaryTextColor = ContextCompat.getColor(this, R.color.chess_text_secondary)
        val redSideColor = ContextCompat.getColor(this, R.color.chess_red_side)
        val strokePx = (1 * dp).toInt().coerceAtLeast(1)

        var dialogRef: AlertDialog? = null
        var joinSubmitted = false
        var selectedSide = preferredHostSide

        fun submitJoinCode(rawCode: String) {
            if (joinSubmitted) return
            val code = OnlineProtocol.extractCode(rawCode) ?: OnlineProtocol.normalizeCode(rawCode)
            if (!OnlineProtocol.isValidCode(code)) return
            joinSubmitted = true
            dialogRef?.dismiss()
            onlineEntryDialog = null
            runOnlineAction(confirmed) { joinRoom(code) }
        }

        // (a) One-tap Quick Match primary card
        val quickTitle = TextView(this).apply {
            setText(R.string.online_quick_match)
            textSize = 17f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(onAccentColor)
        }
        val quickSub = TextView(this).apply {
            setText(R.string.online_quick_match_sub)
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(ColorUtils.setAlphaComponent(onAccentColor, 215))
            setPadding(0, (2 * dp).toInt(), 0, 0)
        }
        val quickMatchCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundedBg(accentColor, 12 * dp)
            isClickable = true
            isFocusable = true
            setPadding((16 * dp).toInt(), (13 * dp).toInt(), (16 * dp).toInt(), (13 * dp).toInt())
            addView(quickTitle)
            addView(quickSub)
            setOnClickListener {
                dialogRef?.dismiss()
                onlineEntryDialog = null
                runOnlineAction(confirmed) { startQuickMatch() }
            }
        }

        // (b) One-tap Create Friend Room + inline Red/Black toggle
        val redToggle = TextView(this).apply {
            setText(R.string.online_side_red_short)
            textSize = 13f
            gravity = Gravity.CENTER
            minHeight = (38 * dp).toInt()
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
        }
        val blackToggle = TextView(this).apply {
            setText(R.string.online_side_black_short)
            textSize = 13f
            gravity = Gravity.CENTER
            minHeight = (38 * dp).toInt()
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
        }

        fun refreshSideToggle() {
            val redSelected = selectedSide == PieceColor.RED
            redToggle.typeface = Typeface.create(Typeface.SANS_SERIF, if (redSelected) Typeface.BOLD else Typeface.NORMAL)
            redToggle.setTextColor(if (redSelected) onAccentColor else secondaryTextColor)
            redToggle.background = roundedBg(
                fillColor = if (redSelected) redSideColor else Color.TRANSPARENT,
                radiusPx = 8 * dp,
                strokeColor = if (redSelected) redSideColor else strokeColor,
                strokeWidthPx = strokePx
            )
            blackToggle.typeface = Typeface.create(Typeface.SANS_SERIF, if (!redSelected) Typeface.BOLD else Typeface.NORMAL)
            blackToggle.setTextColor(if (!redSelected) onAccentColor else secondaryTextColor)
            blackToggle.background = roundedBg(
                fillColor = if (!redSelected) accentColor else Color.TRANSPARENT,
                radiusPx = 8 * dp,
                strokeColor = if (!redSelected) accentColor else strokeColor,
                strokeWidthPx = strokePx
            )
        }
        refreshSideToggle()

        redToggle.setOnClickListener {
            selectedSide = PieceColor.RED
            preferredHostSide = PieceColor.RED
            refreshSideToggle()
        }
        blackToggle.setOnClickListener {
            selectedSide = PieceColor.BLACK
            preferredHostSide = PieceColor.BLACK
            refreshSideToggle()
        }

        val createBtn = TextView(this).apply {
            setText(R.string.online_friend_room)
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = (40 * dp).toInt()
            setTextColor(btnTextColor)
            background = roundedBg(btnBgColor, 9 * dp, strokeColor, strokePx)
            setPadding((14 * dp).toInt(), (9 * dp).toInt(), (14 * dp).toInt(), (9 * dp).toInt())
            setOnClickListener {
                dialogRef?.dismiss()
                onlineEntryDialog = null
                val side = selectedSide
                runOnlineAction(confirmed) { createRoom(side) }
            }
        }

        val createRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(cardBgColor, 12 * dp, strokeColor, strokePx)
            setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
            addView(
                createBtn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = (8 * dp).toInt()
                }
            )
            addView(
                redToggle,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = (6 * dp).toInt()
                }
            )
            addView(
                blackToggle,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }

        // (c) Auto-Join 4-Digit Numeric Input + Paste helper
        val joinLabel = TextView(this).apply {
            setText(R.string.online_auto_join_label)
            textSize = 12f
            setTextColor(secondaryTextColor)
            setPadding(0, 0, 0, (6 * dp).toInt())
        }
        val errorView = TextView(this).apply {
            textSize = 12f
            setTextColor(redSideColor)
            visibility = View.GONE
            setPadding(0, (6 * dp).toInt(), 0, 0)
        }
        fun showInlineError(resId: Int) {
            errorView.setText(resId)
            errorView.visibility = View.VISIBLE
        }

        fun pasteAndJoin(): Boolean {
            val code = OnlineProtocol.extractCode(readClipboardText())
            return if (code != null) {
                submitJoinCode(code)
                true
            } else {
                showInlineError(R.string.online_clipboard_no_code)
                false
            }
        }

        val codeInput = object : androidx.appcompat.widget.AppCompatEditText(this) {
            override fun onTextContextMenuItem(id: Int): Boolean {
                if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
                    if (pasteAndJoin()) return true
                }
                return super.onTextContextMenuItem(id)
            }

            override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
                val conn = super.onCreateInputConnection(outAttrs) ?: return null
                return object : android.view.inputmethod.InputConnectionWrapper(conn, false) {
                    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                        if (text != null && text.length > 1) {
                            val extracted = OnlineProtocol.extractCode(text.toString())
                            if (extracted != null) {
                                post { submitJoinCode(extracted) }
                                return true
                            }
                        }
                        return super.commitText(text, newCursorPosition)
                    }
                }
            }
        }.apply {
            setHint(R.string.online_join_hint)
            setHintTextColor(ColorUtils.setAlphaComponent(secondaryTextColor, 130))
            textSize = 24f
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE or
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(android.text.InputFilter.LengthFilter(OnlineProtocol.CODE_LENGTH))
            setTextColor(textColor)
            background = roundedBg(Color.TRANSPARENT, 8 * dp, strokeColor, strokePx)
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            if (prefill.isNotEmpty() && prefill.all { it in '0'..'9' } && prefill.length < OnlineProtocol.CODE_LENGTH) {
                setText(prefill)
                setSelection(prefill.length)
            }
        }

        codeInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                errorView.visibility = View.GONE
                val normalized = OnlineProtocol.normalizeCode(s?.toString().orEmpty())
                if (OnlineProtocol.isNumericCode(normalized)) {
                    submitJoinCode(normalized)
                }
            }
        })

        val pasteBtn = TextView(this).apply {
            setText(R.string.online_paste_join)
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = (44 * dp).toInt()
            setTextColor(btnTextColor)
            background = roundedBg(btnBgColor, 9 * dp, strokeColor, strokePx)
            setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
            setOnClickListener { pasteAndJoin() }
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                codeInput,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = (8 * dp).toInt()
                }
            )
            addView(
                pasteBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }

        val joinCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(cardBgColor, 12 * dp, strokeColor, strokePx)
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt())
            addView(joinLabel)
            addView(inputRow)
            addView(errorView)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (10 * dp).toInt(), (20 * dp).toInt(), (4 * dp).toInt())
            addView(
                quickMatchCard,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (10 * dp).toInt()
                }
            )
            addView(
                createRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (10 * dp).toInt()
                }
            )
            addView(
                joinCard,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(container)
        }

        val dialog = AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setTitle(R.string.online_play)
            .setView(scroll)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnDismissListener {
            if (onlineEntryDialog === dialog) onlineEntryDialog = null
        }
        dialogRef = dialog
        onlineEntryDialog = dialog
        dialog.show()
    }

    private fun progressDialog(
        messageRes: Int = R.string.online_connecting,
        onCancel: (() -> Unit)? = null
    ): AlertDialog {
        val builder = AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setMessage(messageRes)
        if (onCancel != null) {
            builder.setCancelable(true)
                .setNegativeButton(R.string.cancel) { _, _ -> onCancel() }
                .setOnCancelListener { onCancel() }
        } else {
            builder.setCancelable(false)
        }
        return builder.show()
    }

    private fun startQuickMatch() {
        var job: kotlinx.coroutines.Job? = null
        val progress = progressDialog(R.string.online_matching) { job?.cancel() }
        job = lifecycleScope.launch {
            try {
                val result = OnlineSession.quickMatch()
                progress.dismiss()
                if (result.matchedImmediately) {
                    beginOnline(result.session, emptyList(), persistImmediately = true)
                    Snackbar.make(
                        boardView,
                        getString(R.string.online_you_play, sideName(result.session.myColor)),
                        Snackbar.LENGTH_LONG
                    ).show()
                } else {
                    beginOnline(result.session, emptyList(), persistImmediately = false)
                    showWaitingDialog(result.session)
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                progress.dismiss()
            } catch (e: OnlineSession.OnlineException) {
                progress.dismiss()
                showOnlineError(e) { startQuickMatch() }
            }
        }
    }

    private fun createRoom(color: PieceColor) {
        var job: kotlinx.coroutines.Job? = null
        val progress = progressDialog(R.string.online_connecting) { job?.cancel() }
        job = lifecycleScope.launch {
            try {
                val session = OnlineSession.create(color, quickMatch = false)
                progress.dismiss()
                beginOnline(session, emptyList(), persistImmediately = true)
                showWaitingDialog(session)
            } catch (_: kotlinx.coroutines.CancellationException) {
                progress.dismiss()
            } catch (e: OnlineSession.OnlineException) {
                progress.dismiss()
                showOnlineError(e) { createRoom(color) }
            }
        }
    }

    /** The room's 4-digit code, large, with one-tap Copy and Share Invite Link actions. */
    private fun showWaitingDialog(session: OnlineSession) {
        waitingDialog?.dismiss()
        val dp = resources.displayMetrics.density
        val accentColor = ContextCompat.getColor(this, R.color.chess_accent)
        val onAccentColor = ContextCompat.getColor(this, R.color.chess_on_accent)
        val btnBgColor = ContextCompat.getColor(this, R.color.chess_button_bg)
        val btnTextColor = ContextCompat.getColor(this, R.color.chess_button_text)
        val strokeColor = ContextCompat.getColor(this, R.color.chess_panel_stroke)
        val strokePx = (1 * dp).toInt().coerceAtLeast(1)

        val codeView = TextView(this).apply {
            text = session.code
            textSize = 42f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.22f
            gravity = Gravity.CENTER
            setTextIsSelectable(true)
            setTextColor(accentColor)
            setPadding(0, (4 * dp).toInt(), 0, (8 * dp).toInt())
        }

        val copyBtn = TextView(this).apply {
            setText(R.string.online_copy_code)
            textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = (40 * dp).toInt()
            setTextColor(btnTextColor)
            background = roundedBg(btnBgColor, 9 * dp, strokeColor, strokePx)
            setPadding((12 * dp).toInt(), (9 * dp).toInt(), (12 * dp).toInt(), (9 * dp).toInt())
            setOnClickListener { copyRoomCode(session.code) }
        }

        val shareBtn = TextView(this).apply {
            setText(R.string.online_share_link)
            textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = (40 * dp).toInt()
            setTextColor(onAccentColor)
            background = roundedBg(accentColor, 9 * dp)
            setPadding((12 * dp).toInt(), (9 * dp).toInt(), (12 * dp).toInt(), (9 * dp).toInt())
            setOnClickListener { shareRoom(session.code) }
        }

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (12 * dp).toInt())
            addView(
                copyBtn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = (8 * dp).toInt()
                }
            )
            addView(
                shareBtn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }

        val messageRes = if (session.isQuickMatchHost) R.string.online_matching_message else R.string.online_room_message
        val message = TextView(this).apply {
            text = getString(messageRes, sideName(session.myColor))
            textSize = 14f
            setLineSpacing(3 * dp, 1f)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.chess_text))
        }
        val waiting = TextView(this).apply {
            setText(if (session.isQuickMatchHost) R.string.online_matching else R.string.online_waiting)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.chess_text_secondary))
            setPadding(0, (12 * dp).toInt(), 0, 0)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((22 * dp).toInt(), (8 * dp).toInt(), (22 * dp).toInt(), 0)
            addView(codeView)
            addView(actionRow)
            addView(message)
            addView(waiting)
        }

        val titleRes = if (session.isQuickMatchHost) R.string.online_matching_title else R.string.online_room_title
        val cancelRes = if (session.isQuickMatchHost) R.string.online_cancel_match else R.string.online_cancel_room

        val dialog = AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setTitle(titleRes)
            .setView(content)
            .setNegativeButton(cancelRes, null)
            .setCancelable(false)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                dialog.dismiss()
                waitingDialog = null
                leaveOnline(finishedBefore = true)
            }
        }
        waitingDialog = dialog
        dialog.show()
    }

    private fun shareRoom(code: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, getString(R.string.online_share_text, code, OnlineProtocol.joinLink(code)))
        }
        startActivity(Intent.createChooser(intent, getString(R.string.online_share_title)))
    }

    private fun joinRoom(rawCode: String) {
        val code = OnlineProtocol.extractCode(rawCode) ?: OnlineProtocol.normalizeCode(rawCode)
        var job: kotlinx.coroutines.Job? = null
        val progress = progressDialog(R.string.online_connecting) { job?.cancel() }
        job = lifecycleScope.launch {
            try {
                val session = OnlineSession.join(code)
                progress.dismiss()
                beginOnline(session, emptyList(), persistImmediately = true)
                Snackbar.make(boardView, getString(R.string.online_you_play, sideName(session.myColor)), Snackbar.LENGTH_LONG).show()
            } catch (_: kotlinx.coroutines.CancellationException) {
                progress.dismiss()
            } catch (e: OnlineSession.OnlineException) {
                progress.dismiss()
                val retryAction: () -> Unit = if (e.reason == OnlineSession.Reason.NETWORK) {
                    { joinRoom(code) }
                } else {
                    { showOnlineDialog(confirmed = true) }
                }
                showOnlineError(e, retryAction)
            }
        }
    }

    private fun showOnlineError(e: OnlineSession.OnlineException, retry: () -> Unit) {
        val message = when (e.reason) {
            OnlineSession.Reason.NOT_FOUND -> R.string.online_not_found
            OnlineSession.Reason.FULL -> R.string.online_full
            OnlineSession.Reason.FINISHED -> R.string.online_finished
            OnlineSession.Reason.NETWORK -> R.string.online_network_error
        }
        AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setTitle(R.string.online_error_title)
            .setMessage(message)
            .setPositiveButton(R.string.online_retry) { _, _ -> retry() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Puts [session]'s game on the board, with [moves] already played, and starts listening. */
    private fun beginOnline(
        session: OnlineSession,
        moves: List<OnlineProtocol.WireMove>,
        persistImmediately: Boolean = true
    ) {
        if (gameController.isInReplayMode()) exitReplay()
        stopReview()
        forgetReview()
        // An online game opens on the same first position a hint may have been given for.
        clearHint()
        // The game on the board is given up for this one, as with any new game.
        gameController.deleteSavedGame(this)
        // One room at a time: one this screen was already in reports to it no more.
        onlineSession?.takeIf { it !== session }?.let { old ->
            old.listener = null
            old.stop()
        }
        onlineSession = session
        onlineMoves = moves
        onlineStartedAt = null
        onlineEndedAt = null
        onlineResult = null
        onlineRoomResult = null
        pendingOnlineResult = null
        dismissEnding()
        opponentConnected = null
        onlineReconnecting = false
        if (persistImmediately || session.opponentJoined) {
            OnlineStore.save(this, session.code, session.myColor)
        } else {
            OnlineStore.clear(this)
        }
        gameController.onlineClock = onlineClock
        gameController.startOnlineGame(session.myColor, moves.map { it.from to it.to })
        boardView.clearSelection()
        boardView.highlightMove(gameController.getMoveHistory().lastOrNull())
        session.listener = onlineListener
        session.start()
        applyEvalVisibility()
        updateGameModeDisplay()
    }

    /**
     * Goes back to the room of an online game the app was taken away from (its process ended,
     * say), if the room is still there: to play on, or, if the game ended meanwhile, to see how.
     * Returns false when there is none to go back to.
     */
    private fun rejoinSavedOnlineGame(): Boolean {
        val saved = OnlineStore.load(this) ?: return false
        gameController.deleteSavedGame(this)
        statusText.text = getString(R.string.online_rejoining, saved.code)
        rejoining = lifecycleScope.launch {
            try {
                val snapshot = OnlineSession.resume(saved.code, saved.color)
                val roomResult = snapshot?.result
                if (snapshot != null && roomResult != null) {
                    // The game ended while the app was away. It used to say only that it had
                    // ended; now the last position is set out and the result shown as it would
                    // have been, and the player leaves the room from that dialog as usual.
                    beginOnline(snapshot.session, snapshot.moves)
                    val complete = OnlineProtocol.completeResult(roomResult, snapshot.moves.size)
                    onlineRoomResult = complete
                    // Ended here, so the clocks stop where the game did: a resignation at its
                    // time, any other ending on the last move (no end time), not at this moment.
                    onlineEndedAt = complete.serverTime
                    gameController.endOnlineGame()
                    endWithRoomResult(complete)
                    return@launch
                }
                if (snapshot == null || snapshot.status == OnlineProtocol.STATUS_FINISHED) {
                    OnlineStore.clear(this@MainActivity)
                    updateStatus()
                    Snackbar.make(boardView, getString(R.string.online_ended_away, saved.code), Snackbar.LENGTH_LONG).show()
                    return@launch
                }
                beginOnline(snapshot.session, snapshot.moves)
                if (snapshot.status == OnlineProtocol.STATUS_WAITING) showWaitingDialog(snapshot.session)
                // The last move may have ended the game before its result was written.
                gameController.settleOnlineGame()
            } catch (e: OnlineSession.OnlineException) {
                AlertDialog.Builder(this@MainActivity, R.style.ChessDialogTheme)
                    .setTitle(getString(R.string.online_rejoin_failed, saved.code))
                    .setMessage(R.string.online_network_error)
                    .setPositiveButton(R.string.online_retry) { _, _ -> rejoinSavedOnlineGame() }
                    .setNegativeButton(R.string.online_leave) { _, _ ->
                        OnlineStore.clear(this@MainActivity)
                        updateStatus()
                    }
                    .setCancelable(false)
                    .show()
            }
        }
        return true
    }

    /**
     * Brings the board in line with the database's list (OnlineProtocol.syncAction): the
     * friend's new moves are played on it one by one; if the two disagree (a move of ours the
     * database turned down, or moves of ours this board never saw), the board is rebuilt from
     * the list. That holds for a game this board thinks is over, too: when the move that ended
     * it was turned down, the game is on again from the position the database has, unless the
     * room holds a result of its own (the friend resigned first, say). Nothing is sent again.
     */
    private fun syncOnlineMoves(moves: List<OnlineProtocol.WireMove>) {
        val session = onlineSession ?: return
        onlineMoves = moves
        val history = gameController.getMoveHistory()
        when (val action = OnlineProtocol.syncAction(history.map { it.from to it.to }, moves, gameController.isGameOver())) {
            OnlineProtocol.SyncAction.InStep -> {
                updateClocks()
                return
            }
            is OnlineProtocol.SyncAction.PlayOn -> {
                var next = action.from
                while (next < moves.size &&
                    OnlineProtocol.moverOf(next) == session.opponentColor &&
                    gameController.applyRemoteMove(moves[next].from, moves[next].to)
                ) next++
                if (next == moves.size) {
                    updateClocks()
                    return
                }
            }
            OnlineProtocol.SyncAction.Rebuild -> {}
        }
        // Whatever this board had announced was for moves the database does not hold; a review
        // of them is closed too. A result the room holds is shown again, silently if the one
        // closed here has sounded.
        val endSounded = onlineEndSounded()
        pendingOnlineResult = null
        onlineResult = null
        onlineEndedAt = null
        dismissEnding()
        if (gameController.isInReplayMode()) exitReplay()
        stopReview()
        val played = gameController.startOnlineGame(session.myColor, moves.map { it.from to it.to })
        if (played < moves.size) android.util.Log.w("MainActivity", "online move $played of room ${session.code} is not legal here")
        boardView.clearSelection()
        boardView.highlightMove(gameController.getMoveHistory().lastOrNull())
        if (history.size > moves.size) toast(R.string.online_move_failed)
        if (!gameController.settleOnlineGame()) onlineRoomResult?.let { endWithRoomResult(it, sound = !endSounded) }
        updateGameModeDisplay()
    }

    /**
     * Ends the game with the result the room holds, where this board has not reached it; its end
     * of the game plays its sound with [sound].
     */
    private fun endWithRoomResult(result: OnlineProtocol.WireResult, sound: Boolean = true) {
        val session = onlineSession ?: return
        if (!gameController.isGameOver()) {
            onlineEndedAt = result.serverTime ?: session.serverNow()
            gameController.endOnlineGame()
        }
        // This player's own resignation is noted as it was when they resigned, without a dialog,
        // and silently: it sounded when they resigned (resignOnline), and this is it shown again.
        val ownResignation = result.type == OnlineProtocol.ResultType.RESIGN && result.winner == session.opponentColor
        showOnlineResult(result, dialog = !ownResignation, sound = sound)
    }

    /**
     * Whether the result announced on this board has played its sound, or never will: its end
     * of the game closed, rebuilt silently or past its result, or a resignation's snackbar. False
     * with none announced, or with its end of the game still on its way to its result.
     */
    private fun onlineEndSounded(): Boolean = onlineResult != null && ending?.resultSoundPending != true

    /** Writes the result held back for move [index] now that the database has the move. */
    private fun sendPendingOnlineResult(session: OnlineSession, index: Int) {
        val (forMove, result) = pendingOnlineResult ?: return
        if (onlineSession !== session || forMove != index) return
        pendingOnlineResult = null
        session.sendResult(result)
    }

    private fun onlineStatusText(session: OnlineSession): String {
        val board = gameController.getCurrentBoard()
        val result = onlineResult
        val mine = board.currentPlayer == session.myColor
        return when {
            result != null -> getString(
                when (result.winner) {
                    null -> R.string.online_draw
                    session.myColor -> R.string.online_you_win
                    else -> R.string.online_you_lose
                }
            )
            gameController.isGameOver() -> getString(R.string.online_game_over)
            !session.opponentJoined -> getString(R.string.online_waiting_short)
            onlineReconnecting -> getString(R.string.online_reconnecting)
            else -> {
                val turn = when {
                    board.isInCheck(board.currentPlayer) -> getString(if (mine) R.string.online_you_in_check else R.string.online_they_in_check)
                    else -> getString(if (mine) R.string.online_your_move else R.string.online_their_move)
                }
                // Said here as well as on the friend's card, where a narrow screen may cut it off.
                if (opponentConnected == false) getString(R.string.online_friend_offline_status, turn) else turn
            }
        }
    }

    /** The board, the buttons and the evaluation row for an online game, or back to normal. */
    private fun applyOnlineUi() {
        val session = onlineSession
        // Black at the bottom for a player on black against the AI too (BoardTurn), not only
        // online. Set again on every new, loaded or changed game (updateGameModeDisplay).
        boardView.flipped = BoardTurn.flipped(gameController.getGameMode(), gameController.getAIColor(), session?.myColor)
        boardView.selectableColor = session?.myColor
        // Destructive online actions have their own locations, never the hint/undo buttons.
        hintButton.visibility = if (session == null) View.VISIBLE else View.GONE
        undoButton.visibility = if (session == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.onlineExitButton).visibility = if (session != null) View.VISIBLE else View.GONE
        applyEvalVisibility()
    }

    private fun confirmResign() {
        val session = onlineSession ?: return
        if (!session.opponentJoined || gameController.isGameOver()) {
            toast(if (gameController.isGameOver()) R.string.online_game_over else R.string.online_waiting_short)
            return
        }
        AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setTitle(R.string.online_resign_title)
            .setMessage(R.string.online_resign_message)
            .setPositiveButton(R.string.online_resign) { _, _ -> resignOnline() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun resignOnline() {
        val session = onlineSession ?: return
        if (gameController.isGameOver()) return
        onlineEndedAt = session.serverNow()
        gameController.endOnlineGame()
        session.resign()
        // Noted in a snackbar, with no end of the game to play it: the guqin for a loss, in place
        // of the game-over beep.
        audioManager.playEndingResult(EndingText.mood(session.opponentColor, session.myColor))
        showOnlineResult(OnlineProtocol.WireResult(OnlineProtocol.ResultType.RESIGN, session.opponentColor), dialog = false)
    }

    /** Leaving a game still being played resigns it; [then] runs once the game is left. */
    private fun confirmLeaveOnline(then: (() -> Unit)? = null) {
        val session = onlineSession ?: return
        if (!session.opponentJoined || gameController.isGameOver()) {
            leaveOnline(finishedBefore = true)
            then?.invoke()
            return
        }
        AlertDialog.Builder(this, R.style.ChessDialogTheme)
            .setTitle(R.string.online_leave_title)
            .setMessage(R.string.online_leave_message)
            .setPositiveButton(R.string.online_leave) { _, _ ->
                resignOnline()
                leaveOnline(finishedBefore = false)
                then?.invoke()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /**
     * Out of the room and back to a game against the engine. A waiting room is deleted; a
     * finished one ([finishedBefore]: the game ended before this player left) too if the friend
     * has left it as well. A friend who is only offline (app in the background, network gone)
     * has not: the room stays for them to come back to the result (OnlineSession.leave).
     */
    private fun leaveOnline(finishedBefore: Boolean) {
        val session = onlineSession ?: return
        onlineSession = null
        session.listener = null
        OnlineStore.clear(this)
        waitingDialog?.dismiss()
        waitingDialog = null
        reconnectHandler.removeCallbacks(showReconnecting)
        // Not tied to this screen: the room should be tidied even if the app closes meanwhile.
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            session.leave(roomFinished = finishedBefore)
        }
        onlineMoves = emptyList()
        onlineResult = null
        onlineRoomResult = null
        pendingOnlineResult = null
        dismissEnding()
        if (gameController.isInReplayMode()) exitReplay()
        stopReview()
        forgetReview()
        gameController.onlineClock = null
        gameController.setGameMode(GameMode.PLAYER_VS_AI, PieceColor.BLACK)
        gameController.startNewGame()
        updateGameModeDisplay()
    }

    /** This board reached the end (mate, stalemate, a repeated position): tell the room, then the player. */
    private fun showOnlineGameOver(result: GameController.GameResult) {
        val session = onlineSession ?: return
        val type = when (result) {
            is GameController.GameResult.Checkmate -> OnlineProtocol.ResultType.CHECKMATE
            is GameController.GameResult.Stalemate -> OnlineProtocol.ResultType.STALEMATE
            is GameController.GameResult.PerpetualCheck -> OnlineProtocol.ResultType.PERPETUAL_CHECK
            is GameController.GameResult.PerpetualChase -> OnlineProtocol.ResultType.PERPETUAL_CHASE
            GameController.GameResult.RepetitionDraw -> OnlineProtocol.ResultType.REPETITION
            // Not reached: an online resignation is written to the room, not played on the board.
            is GameController.GameResult.Resignation -> OnlineProtocol.ResultType.RESIGN
        }
        val wire = OnlineProtocol.WireResult(type, result.winner)
        // The clocks stop on the last move.
        onlineEndedAt = null
        val moves = gameController.getMoveHistory()
        if (moves.size > onlineMoves.size && OnlineProtocol.moverOf(moves.size - 1) == session.myColor) {
            // This player's own move ended it and is about to be sent: the result follows once
            // the database has taken the move, and never if it turns the move down.
            pendingOnlineResult = (moves.size - 1) to wire
        } else {
            // The friend's move ended it (or the moves as the database has them): it holds them.
            boardView.post { session.sendResult(wire) }
        }
        showOnlineResult(wire)
    }

    private fun showOnlineResult(result: OnlineProtocol.WireResult, dialog: Boolean = true, sound: Boolean = true) {
        val session = onlineSession ?: return
        if (onlineResult != null) return
        onlineResult = result
        updateGameModeDisplay()
        updateClocks()
        // A mate is called by its traditional name when it has one, read from the board, which
        // holds the mating move by now (MatePatterns); otherwise 将死, as for any other mate.
        val me = session.myColor
        val pattern = if (result.type == OnlineProtocol.ResultType.CHECKMATE) gameController.matePattern() else null
        if (!dialog) {
            Snackbar.make(boardView, EndingText.onlineReason(result, me, pattern), Snackbar.LENGTH_LONG).show()
            return
        }
        // The end of the game (showEnding), with the dialog's buttons: close, review, leave the room.
        val reviewable = gameController.getMoveHistory().isNotEmpty()
        showEnding(sound = sound) {
            EndingOverlay.Spec(
                mood = EndingText.mood(result.winner, me),
                name = pattern?.let { getString(NameText.mate(it)) },
                title = EndingText.bare(getString(EndingText.onlineTitle(result.winner, me))),
                reason = getString(EndingText.onlineReason(result, me, pattern)),
                extra = null,
                buttons = listOfNotNull(
                    EndingOverlay.Button(getString(R.string.close)) { closeEnding() },
                    if (reviewable) endingButton(R.string.review_game) { startReview() } else null,
                    endingButton(R.string.online_leave) { leaveOnline(finishedBefore = true) }
                )
            )
        }
    }

    private fun toast(resId: Int) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        onlineEntryDialog?.dismiss()
        onlineEntryDialog = null
        waitingDialog?.dismiss()
        waitingDialog = null
        // The room stays; the next start goes back to it (OnlineStore).
        onlineSession?.let { it.listener = null; it.stop() }
        reviewCardDialog?.dismiss()
        dismissEnding()
        stopThinkingAnimation()
        gameController.destroy()
        audioManager.release()
    }
}

/**
 * The words for the end of a game against the AI, as string resources (apart from the activity,
 * so the tests can check them): won, lost or drawn from the player's side as the title, and how
 * under it, in the words an online game uses.
 */
internal object GameOverText {
    /** [player]: the human side in a game against the AI; null otherwise, for the plain "Game over". */
    fun title(result: GameController.GameResult, player: PieceColor?): Int = when {
        player == null -> R.string.game_over
        result.winner == null -> R.string.online_draw
        result.winner == player -> R.string.online_you_win
        else -> R.string.online_you_lose
    }

    /** How the game ended, for a title that already says who won. */
    fun reason(result: GameController.GameResult): Int = when (result) {
        is GameController.GameResult.Checkmate -> R.string.online_reason_checkmate
        is GameController.GameResult.Stalemate -> R.string.online_reason_stalemate
        is GameController.GameResult.PerpetualCheck -> R.string.online_reason_perpetual
        is GameController.GameResult.PerpetualChase -> R.string.online_reason_perpetual_chase
        GameController.GameResult.RepetitionDraw -> R.string.online_reason_repetition
        is GameController.GameResult.Resignation -> R.string.online_reason_you_resigned
    }
}

/**
 * What the end of a game says, and under which sky ([EndingMood]), for EndingOverlay: string
 * resources and moods, apart from the activity so the tests can check them for every ending.
 * The title says who won (won, lost or drawn for the one human side; otherwise the winning side,
 * or a draw); the reason under it says how, a mate by its traditional name when it has one.
 */
internal object EndingText {
    /**
     * Won, lost or drawn, for [player], the one human side; with no side the player's (two
     * players at one phone, two AIs) a game won is shown as won, whoever won it. [winner] is null
     * for a draw.
     */
    fun mood(winner: PieceColor?, player: PieceColor?): EndingMood = when {
        winner == null -> EndingMood.DRAW
        player == null || winner == player -> EndingMood.WIN
        else -> EndingMood.LOSS
    }

    /**
     * The title of a game on this phone. Against the AI, won, lost or drawn for [player]
     * (GameOverText.title); with no side the player's ([player] null), the winning side
     * ([R.string.wins_short], to be given the winner's name, "红方获胜") or a draw.
     */
    fun title(result: GameController.GameResult, player: PieceColor?): Int = when {
        player != null -> GameOverText.title(result, player)
        result.winner == null -> R.string.draw_short
        else -> R.string.wins_short
    }

    /** How a game on this phone ended: a mate by its name ([pattern]) when it has one, as GameOverText.reason otherwise. */
    fun reason(result: GameController.GameResult, pattern: MatePattern?): Int =
        mate(result, pattern)?.let { NameText.mate(it) } ?: GameOverText.reason(result)

    /** The mate's name to play before the result: [pattern], when [result] is a mate. */
    fun mate(result: GameController.GameResult, pattern: MatePattern?): MatePattern? =
        pattern?.takeIf { result is GameController.GameResult.Checkmate }

    /** An online game's title for the player on [me]: won, lost or drawn by the room's result. */
    fun onlineTitle(winner: PieceColor?, me: PieceColor): Int = when (winner) {
        null -> R.string.online_draw
        me -> R.string.online_you_win
        else -> R.string.online_you_lose
    }

    /** How an online game ended, for the player on [me]; a mate by its name ([pattern]) when it has one. */
    fun onlineReason(result: OnlineProtocol.WireResult, me: PieceColor, pattern: MatePattern?): Int = when (result.type) {
        OnlineProtocol.ResultType.CHECKMATE -> pattern?.let { NameText.mate(it) } ?: R.string.online_reason_checkmate
        OnlineProtocol.ResultType.STALEMATE -> R.string.online_reason_stalemate
        OnlineProtocol.ResultType.PERPETUAL_CHECK -> R.string.online_reason_perpetual
        OnlineProtocol.ResultType.PERPETUAL_CHASE -> R.string.online_reason_perpetual_chase
        OnlineProtocol.ResultType.REPETITION -> R.string.online_reason_repetition
        OnlineProtocol.ResultType.RESIGN ->
            if (result.winner == me) R.string.online_reason_they_resigned else R.string.online_reason_you_resigned
        // Written by a newer version: ended, with nothing more this one can say about it.
        OnlineProtocol.ResultType.UNKNOWN -> R.string.online_reason_unknown
    }

    /** An endgame study: solved under the win's sky, not solved under the loss's. */
    fun studyMood(solved: Boolean): EndingMood = if (solved) EndingMood.WIN else EndingMood.LOSS

    fun studyTitle(solved: Boolean): Int = if (solved) R.string.endgame_solved_title else R.string.endgame_failed_title

    /** A title as set over the sky: without the dialog's closing exclamation mark (你赢了！), as designed. */
    fun bare(title: String): String = title.trim().trimEnd('!', '！').trimEnd()
}

/**
 * The string for each mate's name ([MatePattern], from MatePatterns) and each opening's
 * ([Opening], from OpeningNames), apart from the activity so the tests can check them. Each is
 * named after its entry: mate_ma_hou_pao for [MatePattern.MA_HOU_PAO].
 */
internal object NameText {
    fun mate(pattern: MatePattern): Int = when (pattern) {
        MatePattern.DA_DAN_CHUAN_XIN -> R.string.mate_da_dan_chuan_xin
        MatePattern.CHONG_PAO -> R.string.mate_chong_pao
        MatePattern.TIAN_DI_PAO -> R.string.mate_tian_di_pao
        MatePattern.MA_HOU_PAO -> R.string.mate_ma_hou_pao
        MatePattern.MEN_GONG -> R.string.mate_men_gong
        MatePattern.SHUANG_CHE_CUO -> R.string.mate_shuang_che_cuo
        MatePattern.TIE_MEN_SHUAN -> R.string.mate_tie_men_shuan
        MatePattern.WO_CAO_MA -> R.string.mate_wo_cao_ma
        MatePattern.GUA_JIAO_MA -> R.string.mate_gua_jiao_ma
        MatePattern.BA_JIAO_MA -> R.string.mate_ba_jiao_ma
        MatePattern.DIAO_YU_MA -> R.string.mate_diao_yu_ma
        MatePattern.CE_MIAN_HU -> R.string.mate_ce_mian_hu
        MatePattern.BAI_LIAN_JIANG -> R.string.mate_bai_lian_jiang
    }

    fun opening(opening: Opening): Int = when (opening) {
        Opening.ZHONG_PAO -> R.string.opening_zhong_pao
        Opening.XIAN_REN_ZHI_LU -> R.string.opening_xian_ren_zhi_lu
        Opening.FEI_XIANG -> R.string.opening_fei_xiang
        Opening.QI_MA -> R.string.opening_qi_ma
        Opening.BIAN_MA -> R.string.opening_bian_ma
        Opening.GUO_GONG_PAO -> R.string.opening_guo_gong_pao
        Opening.SHI_JIAO_PAO -> R.string.opening_shi_jiao_pao
        Opening.PING_FENG_MA -> R.string.opening_ping_feng_ma
        Opening.SHUN_PAO -> R.string.opening_shun_pao
        Opening.LIE_PAO -> R.string.opening_lie_pao
        Opening.FAN_GONG_MA -> R.string.opening_fan_gong_ma
        Opening.DAN_TI_MA -> R.string.opening_dan_ti_ma
        Opening.JIN_ZU -> R.string.opening_jin_zu
        Opening.ZU_DI_PAO -> R.string.opening_zu_di_pao
        Opening.DUI_BING -> R.string.opening_dui_bing
        Opening.FEI_XIANG_ZHONG_PAO -> R.string.opening_fei_xiang_zhong_pao
    }
}

/** Which way up the board is drawn (apart from the activity, so the tests can check it). */
internal object BoardTurn {
    /**
     * Turned round, black at the bottom, when the one human player has black: online
     * ([onlineColor], this player's side), or against the AI ([aiColor] red). Two players or two
     * AIs keep red at the bottom. It used to turn for an online game only.
     */
    fun flipped(mode: GameMode, aiColor: PieceColor, onlineColor: PieceColor?): Boolean = when (mode) {
        GameMode.ONLINE -> onlineColor == PieceColor.BLACK
        GameMode.PLAYER_VS_AI -> aiColor == PieceColor.RED
        GameMode.PLAYER_VS_PLAYER, GameMode.AI_VS_AI -> false
    }
}

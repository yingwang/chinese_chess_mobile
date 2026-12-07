package com.yingwang.chinesechess.ai

import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.Piece
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.PieceType
import com.yingwang.chinesechess.model.Position
import kotlin.math.abs

/**
 * The classic xiangqi mates that have a name of their own, without the 杀 that usually follows
 * it (马后炮, not 马后炮杀). Each is told by the final position, and for [DA_DAN_CHUAN_XIN] by the
 * last moves too; see [MatePatterns]. The points are given as the mated side sees its palace:
 * its back rank first, files counted as on the board.
 *
 * Listed in the order [MatePatterns] tries them: where a mate fits more than one, the more
 * specific name, or the more famous one, comes first.
 */
enum class MatePattern(val chinese: String) {
    /**
     * 大胆穿心: a chariot boldly takes on the centre point of the palace (as a rule the advisor
     * there) and mates; or it takes there with check, the general takes it back, and the next
     * move mates the general where it now stands.
     */
    DA_DAN_CHUAN_XIN("大胆穿心"),

    /**
     * 重炮: two cannons on one line with the general, the rear one checking with the front one as
     * its screen, so stepping along the line or putting a piece in between does not help.
     */
    CHONG_PAO("重炮"),

    /**
     * 天地炮: one cannon on the centre file and one on the mated side's back rank, both bearing
     * on the general at home: one checks and the other checks too or covers a point it would go to.
     */
    TIAN_DI_PAO("天地炮"),

    /**
     * 马后炮: a cannon checks with its own horse as the screen, the horse on the general's file
     * or rank, one or two points from it, where it also covers the points beside the general.
     */
    MA_HOU_PAO("马后炮"),

    /**
     * 闷宫: a cannon checks a general shut in by its own pieces, an advisor among them: the points
     * it could step to are taken by them, and any still open is on the cannon's line.
     */
    MEN_GONG("闷宫"),

    /**
     * 双车错: two chariots on neighbouring ranks or files, staggered: one checks along its line,
     * the other holds the line next to it, where the general would step.
     */
    SHUANG_CHE_CUO("双车错"),

    /**
     * 铁门栓: with the general on a side file of the palace, a chariot or cannon checks down that
     * file, while the attacking general (facing it) or a chariot or cannon on the centre file
     * bolts the centre point beside it.
     */
    TIE_MEN_SHUAN("铁门栓"),

    /**
     * 卧槽马: a horse checks from the 卧槽 point, one point in front of the mated side's elephant
     * at home (its second rank, on the third or seventh file), from where it reaches the general's
     * home point and the corner chariot's.
     */
    WO_CAO_MA("卧槽马"),

    /** 挂角马: a horse checks from a corner of the palace (士角). */
    GUA_JIAO_MA("挂角马"),

    /**
     * 八角马: the general on a corner of its palace and a horse on the opposite corner, which
     * does not check but covers the points the general would step to, while another piece mates.
     */
    BA_JIAO_MA("八角马"),

    /**
     * 钓鱼马: a horse on the mated side's third rank, third or seventh file, does not check but
     * covers points the general would step to, while a chariot or a pawn gives the mate.
     */
    DIAO_YU_MA("钓鱼马"),

    /**
     * 侧面虎: a horse beside the palace (on the mated side's back two ranks, third or seventh
     * file) does not check but covers points the general would step to, while a chariot mates
     * along a rank or file.
     */
    CE_MIAN_HU("侧面虎"),

    /**
     * 白脸将 (对面笑): the attacking general decides it. A point the mated general would step to
     * is open and attacked by nothing else, but stepping there would face the other general down
     * an open file.
     */
    BAI_LIAN_JIANG("白脸将"),
}

/**
 * Names the mate a game ended in ([MatePattern]), from the final position: which pieces check,
 * what screens a cannon, and what keeps the general from each point next to it (a piece of its
 * own on it, the pieces that would attack it there, the other general across an open file).
 * It is careful rather than generous: a mate none of the patterns fits as described has no name,
 * and the app says 将死 for it as before.
 */
object MatePatterns {

    /**
     * The name of the mate on [finalPosition], whose side to move is mated, reached by
     * [lastMove]; [history] is the game's moves, ending with [lastMove] (it is added if not).
     * Null when the side to move is not mated (困毙 included), or when no pattern fits.
     */
    fun name(finalPosition: Board, lastMove: Move, history: List<Move>): MatePattern? {
        if (!finalPosition.isCheckmate()) return null
        // Seen from the mated side as black at the top: red mated is the board turned round,
        // with the colours swapped, which leaves every rule of play as it was.
        val turn = finalPosition.currentPlayer == PieceColor.RED
        val board = if (turn) turned(finalPosition) else finalPosition
        val played = if (history.lastOrNull() == lastMove) history else history + lastMove
        val moves = if (turn) played.map { turned(it) } else played
        val mate = Mate.of(board) ?: return null
        return MatePattern.values().firstOrNull { mate.fits(it, moves) }
    }

    /** One point the mated general could step to, and what keeps it from going there. */
    private class Flight(
        val square: Position,
        /** A piece of the general's own on the point. */
        val blocker: Piece?,
        /** The attacker's pieces that would attack the general there. */
        val guards: List<Piece>,
        /** The generals would face each other with the general there. */
        val facing: Boolean
    ) {
        val open: Boolean get() = blocker == null
    }

    /** The mate on [board], black (at the top) mated, red mating. */
    private class Mate(
        val board: Board,
        val king: Position,
        val attackers: List<Piece>,
        val checkers: List<Piece>,
        val flights: List<Flight>
    ) {
        fun fits(pattern: MatePattern, moves: List<Move>): Boolean = when (pattern) {
            MatePattern.DA_DAN_CHUAN_XIN -> daDanChuanXin(moves)
            MatePattern.CHONG_PAO -> checkers.any { it.type == PieceType.CANNON && screen(it)?.isRed(PieceType.CANNON) == true }
            MatePattern.TIAN_DI_PAO -> tianDiPao()
            MatePattern.MA_HOU_PAO -> checkers.any { cannon ->
                val horse = screen(cannon)
                cannon.type == PieceType.CANNON && horse != null && horse.isRed(PieceType.HORSE) &&
                    distance(horse.position, king) <= 2 && covers(horse)
            }
            MatePattern.MEN_GONG -> menGong()
            MatePattern.SHUANG_CHE_CUO -> checkers.any { checker ->
                checker.type == PieceType.CHARIOT && attackers.any { other ->
                    other != checker && other.type == PieceType.CHARIOT && covers(other) && when {
                        checker.position.row == king.row -> abs(other.position.row - checker.position.row) == 1
                        else -> abs(other.position.col - checker.position.col) == 1
                    }
                }
            }
            MatePattern.TIE_MEN_SHUAN -> tieMenShuan()
            MatePattern.WO_CAO_MA -> checkers.any { it.type == PieceType.HORSE && it.position in WO_CAO }
            MatePattern.GUA_JIAO_MA -> checkers.any { it.type == PieceType.HORSE && it.position in PALACE_CORNERS }
            MatePattern.BA_JIAO_MA -> king in PALACE_CORNERS &&
                quietHorses().any { it.position == Position(2 - king.row, 8 - king.col) }
            MatePattern.DIAO_YU_MA -> quietHorses().any { it.position in DIAO_YU } &&
                checkers.any { it.type == PieceType.CHARIOT || it.type == PieceType.SOLDIER }
            MatePattern.CE_MIAN_HU -> quietHorses().any { it.position.col in SIDE_FILES && it.position.row <= 1 } &&
                checkers.any { it.type == PieceType.CHARIOT }
            MatePattern.BAI_LIAN_JIANG -> flights.any { it.open && it.facing && it.guards.isEmpty() }
        }

        /** The chariot took on the palace centre and mates, or mates after the general took it back there. */
        private fun daDanChuanXin(moves: List<Move>): Boolean {
            val last = moves.lastOrNull() ?: return false
            if (last.isChariotCaptureOnCentre() && checkers.any { it.position == CENTRE && it.type == PieceType.CHARIOT }) return true
            if (moves.size < 3 || king != CENTRE) return false
            val sacrifice = moves[moves.size - 3]
            val retake = moves[moves.size - 2]
            return sacrifice.isChariotCaptureOnCentre() && retake.piece.type == PieceType.GENERAL &&
                retake.to == CENTRE && retake.capturedPiece?.type == PieceType.CHARIOT
        }

        private fun tianDiPao(): Boolean {
            if (king != HOME) return false
            val cannons = attackers.filter { it.type == PieceType.CANNON }
            val centre = cannons.firstOrNull { it.position.col == HOME.col } ?: return false
            val bottom = cannons.firstOrNull { it.position.row == HOME.row } ?: return false
            fun bears(cannon: Piece) = cannon in checkers || covers(cannon)
            return (centre in checkers || bottom in checkers) && bears(centre) && bears(bottom)
        }

        private fun menGong(): Boolean {
            val cannon = checkers.singleOrNull()?.takeIf { it.type == PieceType.CANNON } ?: return false
            val blocked = flights.filter { !it.open }
            return blocked.size >= 2 && blocked.any { it.blocker?.type == PieceType.ADVISOR } &&
                flights.filter { it.open }.all { cannon in it.guards }
        }

        private fun tieMenShuan(): Boolean {
            if (king.col == HOME.col) return false
            val down = checkers.any { (it.type == PieceType.CHARIOT || it.type == PieceType.CANNON) && it.position.col == king.col }
            val centre = flights.firstOrNull { it.square == Position(king.row, HOME.col) } ?: return false
            return down && centre.open && (centre.facing || centre.guards.any {
                it.position.col == HOME.col && (it.type == PieceType.CHARIOT || it.type == PieceType.CANNON)
            })
        }

        /** The one piece between [cannon] and the general, if it checks along a line. */
        private fun screen(cannon: Piece): Piece? = between(cannon.position, king).singleOrNull()

        /** Horses that do not check but keep the general off a point. */
        private fun quietHorses(): List<Piece> =
            attackers.filter { it.type == PieceType.HORSE && it !in checkers && covers(it) }

        /** [piece] attacks a point the general would otherwise step to. */
        private fun covers(piece: Piece): Boolean = flights.any { it.open && piece in it.guards }

        private fun between(a: Position, b: Position): List<Piece> = when {
            a.row == b.row -> (minOf(a.col, b.col) + 1 until maxOf(a.col, b.col)).mapNotNull { board.getPiece(Position(a.row, it)) }
            a.col == b.col -> (minOf(a.row, b.row) + 1 until maxOf(a.row, b.row)).mapNotNull { board.getPiece(Position(it, a.col)) }
            else -> emptyList()
        }

        companion object {
            fun of(board: Board): Mate? {
                val general = board.getPiecesByColor(PieceColor.BLACK).firstOrNull { it.type == PieceType.GENERAL } ?: return null
                val king = general.position
                val attackers = board.getPiecesByColor(PieceColor.RED)
                val checkers = attackers.filter { attacks(it, board, king) }
                // Facing generals are never a check here: the side that made them face would be the one in check.
                if (checkers.isEmpty()) return null
                val flights = STEPS.map { Position(king.row + it.row, king.col + it.col) }
                    .filter { it.row in 0..2 && it.col in 3..5 }
                    .map { square ->
                        val occupant = board.getPiece(square)
                        if (occupant != null && occupant.color == PieceColor.BLACK) {
                            Flight(square, occupant, emptyList(), false)
                        } else {
                            val there = board.makeMove(Move(king, square, general, occupant))
                            val guards = there.getPiecesByColor(PieceColor.RED).filter { attacks(it, there, square) }
                            Flight(square, null, guards, there.isGeneralsFacing())
                        }
                    }
                return Mate(board, king, attackers, checkers, flights)
            }

            private fun attacks(piece: Piece, board: Board, square: Position): Boolean =
                piece.getLegalMoves(board).any { it.to == square }
        }
    }

    private fun Piece.isRed(type: PieceType): Boolean = color == PieceColor.RED && this.type == type

    private fun Move.isChariotCaptureOnCentre(): Boolean =
        piece.color == PieceColor.RED && piece.type == PieceType.CHARIOT && capturedPiece != null && to == CENTRE

    private fun distance(a: Position, b: Position): Int = abs(a.row - b.row) + abs(a.col - b.col)

    private fun turned(position: Position) = Position(9 - position.row, 8 - position.col)
    private fun turned(piece: Piece) = Piece(piece.type, piece.color.opposite(), turned(piece.position))
    private fun turned(move: Move) = Move(turned(move.from), turned(move.to), turned(move.piece), move.capturedPiece?.let { turned(it) })
    private fun turned(board: Board): Board =
        Board.createFromPieces(board.getAllPieces().map { turned(it) }, board.currentPlayer.opposite())

    /** Black's general at home, and the centre of its palace. */
    private val HOME = Position(0, 4)
    private val CENTRE = Position(1, 4)
    private val PALACE_CORNERS = setOf(Position(0, 3), Position(0, 5), Position(2, 3), Position(2, 5))
    private val WO_CAO = setOf(Position(1, 2), Position(1, 6))
    private val DIAO_YU = setOf(Position(2, 2), Position(2, 6))
    private val SIDE_FILES = setOf(2, 6)
    private val STEPS = listOf(Position(-1, 0), Position(1, 0), Position(0, -1), Position(0, 1))
}

package com.yingwang.chinesechess.ai

import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.Fen
import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.PieceType
import com.yingwang.chinesechess.model.Position

/**
 * The openings [OpeningNames] knows, by their usual Chinese names. The moves are written as red
 * and black write them, each side counting the files from its own right.
 */
enum class Opening(val chinese: String) {
    /** 中炮 (当头炮): red's first move puts a cannon on the centre file, 炮二平五 or 炮八平五. */
    ZHONG_PAO("中炮"),
    /** 仙人指路: red's first move is the third or seventh pawn forward, 兵三进一 or 兵七进一. */
    XIAN_REN_ZHI_LU("仙人指路"),
    /** 飞相局: red's first move is an elephant to the centre, 相三进五 or 相七进五. */
    FEI_XIANG("飞相局"),
    /** 起马局: red's first move is a horse up to its usual point, 马二进三 or 马八进七. */
    QI_MA("起马局"),
    /** 边马局: red's first move is a horse up to the edge, 马二进一 or 马八进九. */
    BIAN_MA("边马局"),
    /** 过宫炮: red's first move crosses a cannon past the centre to the far palace corner file, 炮二平六 or 炮八平四. */
    GUO_GONG_PAO("过宫炮"),
    /** 士角炮 (仕角炮): red's first move puts a cannon on its own palace corner file, 炮二平四 or 炮八平六. */
    SHI_JIAO_PAO("士角炮"),
    /** 中炮对屏风马: 中炮, and both of black's horses up to their usual points (马2进3, 马8进7) within its first three moves. */
    PING_FENG_MA("中炮对屏风马"),
    /** 顺炮: 中炮, answered at once by black's cannon on the same wing to the centre (炮二平五 炮8平5). */
    SHUN_PAO("顺炮"),
    /** 列炮: 中炮, answered at once by black's cannon on the other wing to the centre (炮二平五 炮2平5). */
    LIE_PAO("列炮"),
    /**
     * 中炮对反宫马: 中炮, and within black's first three moves both horses up to their usual points
     * and a cannon to its palace corner file between them (马2进3, 炮8平6, 马8进7).
     */
    FAN_GONG_MA("中炮对反宫马"),
    /** 中炮对单提马: 中炮, and within black's first three moves one horse up to its usual point and the other to the edge. */
    DAN_TI_MA("中炮对单提马"),
    /** 中炮对进卒: 中炮, answered by black's third or seventh pawn forward (卒3进1, 卒7进1). */
    JIN_ZU("中炮对进卒"),
    /** 仙人指路对卒底炮: 仙人指路, answered by a black cannon onto the file of the pawn red moved (兵七进一 炮2平3). */
    ZU_DI_PAO("仙人指路对卒底炮"),
    /** 对兵局: 仙人指路, answered by black's third or seventh pawn forward (兵七进一 卒7进1). */
    DUI_BING("对兵局"),
    /** 飞相对中炮: 飞相局, answered by a black cannon to the centre, from either wing (左中炮 or 右中炮). */
    FEI_XIANG_ZHONG_PAO("飞相对中炮"),
}

/**
 * Names the opening of a game from the usual start, by red's first move and, for the common
 * openings, black's first replies ([Opening]). The most specific name the moves bear out, or the
 * name of red's first move alone; none for a game from a set position or an unusual first move.
 */
object OpeningNames {

    /** The opening's Chinese name, as [of] finds it. */
    fun name(start: Board, moves: List<Move>): String? = of(start, moves)?.chinese

    fun of(start: Board, moves: List<Move>): Opening? {
        if (start.currentPlayer != PieceColor.RED || Fen.format(start) != USUAL_START) return null
        val first = moves.firstOrNull() ?: return null
        val family = family(first) ?: return null
        // Black's first three moves.
        val black = moves.filterIndexed { i, _ -> i % 2 == 1 }.take(3)
        val reply = black.firstOrNull()
        return when (family) {
            Opening.ZHONG_PAO -> centralCannon(first, black)
            Opening.XIAN_REN_ZHI_LU -> when {
                reply == null -> family
                reply.piece.type == PieceType.CANNON && reply.from.row == 2 && reply.to == Position(2, first.to.col) -> Opening.ZU_DI_PAO
                reply.isThirdOrSeventhPawn() -> Opening.DUI_BING
                else -> family
            }
            Opening.FEI_XIANG -> if (reply?.isCannonToCentre() == true) Opening.FEI_XIANG_ZHONG_PAO else family
            else -> family
        }
    }

    /** Red's first move, by the squares it is played from and to. */
    private fun family(move: Move): Opening? {
        val from = move.from
        val to = move.to
        return when (move.piece.type) {
            PieceType.CANNON -> when {
                from.row != 7 || to.row != 7 || from.col !in setOf(1, 7) -> null
                to.col == 4 -> Opening.ZHONG_PAO
                // Across the centre to the far palace corner file, or to the near one.
                to.col == (if (from.col == 7) 3 else 5) -> Opening.GUO_GONG_PAO
                to.col == (if (from.col == 7) 5 else 3) -> Opening.SHI_JIAO_PAO
                else -> null
            }
            PieceType.SOLDIER -> if (from.row == 6 && to.row == 5 && from.col == to.col && from.col in setOf(2, 6)) Opening.XIAN_REN_ZHI_LU else null
            PieceType.ELEPHANT -> if (from.row == 9 && from.col in setOf(2, 6) && to == Position(7, 4)) Opening.FEI_XIANG else null
            PieceType.HORSE -> when {
                from.row != 9 || to.row != 7 || from.col !in setOf(1, 7) -> null
                to.col == (if (from.col == 7) 6 else 2) -> Opening.QI_MA
                to.col == (if (from.col == 7) 8 else 0) -> Opening.BIAN_MA
                else -> null
            }
            else -> null
        }
    }

    /** 中炮 [first], refined by black's first three moves [black]. */
    private fun centralCannon(first: Move, black: List<Move>): Opening {
        val reply = black.firstOrNull() ?: return Opening.ZHONG_PAO
        if (reply.isCannonToCentre()) {
            // The same wing is the same column: red's 二 file is black's 8.
            return if (reply.from.col == first.from.col) Opening.SHUN_PAO else Opening.LIE_PAO
        }
        val horsesUp = black.count { it.isHorseUp(edge = false) }
        val horsesToEdge = black.count { it.isHorseUp(edge = true) }
        val cannonToCorner = black.any {
            it.piece.type == PieceType.CANNON && it.from.row == 2 && it.to.row == 2 &&
                it.from.col in setOf(1, 7) && it.to.col == (if (it.from.col == 7) 5 else 3)
        }
        return when {
            horsesUp == 2 && cannonToCorner -> Opening.FAN_GONG_MA
            horsesUp == 2 -> Opening.PING_FENG_MA
            horsesUp == 1 && horsesToEdge == 1 -> Opening.DAN_TI_MA
            reply.isThirdOrSeventhPawn() -> Opening.JIN_ZU
            else -> Opening.ZHONG_PAO
        }
    }

    /** A black cannon from its starting point to the centre file. */
    private fun Move.isCannonToCentre(): Boolean =
        piece.color == PieceColor.BLACK && piece.type == PieceType.CANNON &&
            from.row == 2 && from.col in setOf(1, 7) && to == Position(2, 4)

    /** Black's third or seventh pawn one point forward from its starting point (卒3进1, 卒7进1). */
    private fun Move.isThirdOrSeventhPawn(): Boolean =
        piece.color == PieceColor.BLACK && piece.type == PieceType.SOLDIER &&
            from.row == 3 && to.row == 4 && from.col == to.col && from.col in setOf(2, 6)

    /** A black horse from its starting point up to its usual point (马2进3, 马8进7), or to the edge (马2进1, 马8进9). */
    private fun Move.isHorseUp(edge: Boolean): Boolean {
        if (piece.color != PieceColor.BLACK || piece.type != PieceType.HORSE || from.row != 0 || to.row != 2) return false
        return when (from.col) {
            1 -> to.col == if (edge) 0 else 2
            7 -> to.col == if (edge) 8 else 6
            else -> false
        }
    }

    private val USUAL_START = Fen.format(Board.createInitialBoard())
}

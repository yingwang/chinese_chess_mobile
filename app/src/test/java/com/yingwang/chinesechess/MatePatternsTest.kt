package com.yingwang.chinesechess

import com.yingwang.chinesechess.ai.MatePattern
import com.yingwang.chinesechess.ai.MatePatterns
import com.yingwang.chinesechess.model.Board
import com.yingwang.chinesechess.model.Fen
import com.yingwang.chinesechess.model.Move
import com.yingwang.chinesechess.model.Piece
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.PieceType
import com.yingwang.chinesechess.model.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The traditional names of mates (MatePatterns): one mate made up for each name, mates that fit
 * none of them and a 困毙 left without one. Black is mated unless a test says otherwise; rows
 * count from black's back rank (row 0) down, as the FEN does.
 */
class MatePatternsTest {

    /**
     * The name for [fen], which must be a mate, reached by the piece now on [to] coming from
     * [from] (taking [captured]) after the moves [before].
     */
    private fun named(
        fen: String, from: Position, to: Position, captured: Piece? = null, before: List<Move> = emptyList()
    ): MatePattern? {
        val board = Fen.parse(fen)
        assertTrue("$fen is a mate", board.isCheckmate())
        val last = Move(from, to, board.getPiece(to)!!.copy(newPosition = from), captured)
        return MatePatterns.name(board, last, before + last)
    }

    private fun at(row: Int, col: Int) = Position(row, col)

    @Test
    fun maHouPao() {
        // The horse two points in front of the general covers both points beside it; the cannon
        // behind the horse checks and holds the point between.
        assertEquals(MatePattern.MA_HOU_PAO, named("4k4/9/4N4/9/9/4C4/9/9/9/4K4 b", at(5, 0), at(5, 4)))
    }

    @Test
    fun maHouPaoAgainstRed() {
        // The same mate the other way round: black's horse and cannon mate red's general.
        assertEquals(MatePattern.MA_HOU_PAO, named("4k4/9/9/9/4c4/9/9/4n4/9/4K4 w", at(4, 0), at(4, 4)))
    }

    @Test
    fun chongPao() {
        // The rear cannon checks through the front one. The general is shut in by its advisors
        // as in 闷宫 too; 重炮 is the more specific name and comes first.
        assertEquals(MatePattern.CHONG_PAO, named("3aka3/9/4C4/9/4C4/9/9/9/9/4K4 b", at(4, 0), at(4, 4)))
    }

    @Test
    fun tianDiPao() {
        // One cannon down the centre file, one along the back rank, each with a pawn as its screen.
        assertEquals(MatePattern.TIAN_DI_PAO, named("4k1P1C/9/9/4P4/9/4C4/9/9/9/3K5 b", at(5, 8), at(0, 8)))
    }

    @Test
    fun menGong() {
        // The cannon checks along the back rank over the advisor beside the general; the other
        // advisor stands in front of it, and the point on the other side is on the cannon's line.
        assertEquals(MatePattern.MEN_GONG, named("4ka2C/4a4/9/9/9/9/9/9/9/5K3 b", at(5, 8), at(0, 8)))
    }

    @Test
    fun shuangCheCuo() {
        // One chariot checks along the back rank, the other holds the rank in front of it.
        assertEquals(MatePattern.SHUANG_CHE_CUO, named("R3k4/8R/9/9/9/9/9/9/9/3K5 b", at(5, 0), at(0, 0)))
    }

    @Test
    fun tieMenShuanWithTheGeneral() {
        // A chariot checks down the side file; red's general bars the centre point. That is a
        // 白脸将 as well, and 铁门栓 is named first.
        assertEquals(MatePattern.TIE_MEN_SHUAN, named("5k3/9/9/9/9/5R3/9/9/9/4K4 b", at(5, 0), at(5, 5)))
    }

    @Test
    fun tieMenShuanWithACannonAndAChariotOnTheCentreFile() {
        assertEquals(MatePattern.TIE_MEN_SHUAN, named("5k3/9/5P3/9/9/4RC3/9/9/9/3K5 b", at(5, 8), at(5, 5)))
    }

    @Test
    fun woCaoMa() {
        // The horse checks from the point in front of black's elephant, with both advisors at home
        // and a pawn on the point in front of the general.
        assertEquals(MatePattern.WO_CAO_MA, named("3aka3/2N6/4P4/9/9/9/9/9/9/4K4 b", at(3, 1), at(1, 2)))
    }

    @Test
    fun guaJiaoMa() {
        // The horse checks from the palace's corner.
        assertEquals(MatePattern.GUA_JIAO_MA, named("3aka3/9/3NP4/9/9/9/9/9/9/4K4 b", at(4, 2), at(2, 3)))
    }

    @Test
    fun baJiaoMa() {
        // General and horse on opposite corners of the palace; the chariot mates along the back rank.
        assertEquals(MatePattern.BA_JIAO_MA, named("R2k5/9/5N3/9/9/9/9/9/9/5K3 b", at(5, 0), at(0, 0)))
    }

    @Test
    fun diaoYuMa() {
        // The horse on black's third rank covers the point beside the general and the one in
        // front of it; the chariot mates along the back rank.
        assertEquals(MatePattern.DIAO_YU_MA, named("4k3R/9/2N6/9/9/9/9/9/9/3K5 b", at(5, 8), at(0, 8)))
    }

    @Test
    fun ceMianHu() {
        // The horse beside the palace holds the points above and below the general; the chariot
        // checks along the rank.
        assertEquals(MatePattern.CE_MIAN_HU, named("9/2N1k3R/9/9/9/9/9/9/9/3K5 b", at(5, 8), at(1, 8)))
    }

    @Test
    fun baiLianJiang() {
        // A pawn checks; the only point left would face red's general down the open file.
        assertEquals(MatePattern.BAI_LIAN_JIANG, named("3k5/R2P5/9/9/9/9/9/9/9/4K4 b", at(2, 3), at(1, 3)))
    }

    @Test
    fun daDanChuanXin() {
        // The chariot takes the advisor on the palace centre and mates, the horse guarding it.
        val advisor = Piece(PieceType.ADVISOR, PieceColor.BLACK, at(1, 4))
        assertEquals(MatePattern.DA_DAN_CHUAN_XIN, named("4k4/4R4/2N6/9/9/9/9/9/9/5K3 b", at(5, 4), at(1, 4), advisor))
    }

    @Test
    fun daDanChuanXinAfterTheGeneralTakesTheChariot() {
        // The chariot took the advisor on the centre with check, the general took it there, and
        // the other chariot mates the general on that point.
        val fen = "3P5/4k3R/9/2N6/9/9/9/9/9/3K5 b"
        val chariot = Piece(PieceType.CHARIOT, PieceColor.RED, at(5, 4))
        val sacrifice = Move(at(5, 4), at(1, 4), chariot, Piece(PieceType.ADVISOR, PieceColor.BLACK, at(1, 4)))
        val retake = Move(at(0, 4), at(1, 4), Piece(PieceType.GENERAL, PieceColor.BLACK, at(0, 4)), chariot.copy(newPosition = at(1, 4)))
        assertEquals(MatePattern.DA_DAN_CHUAN_XIN, named(fen, at(5, 8), at(1, 8), before = listOf(sacrifice, retake)))
        // The same position without those moves before it fits no name.
        assertNull(named(fen, at(5, 8), at(1, 8)))
    }

    @Test
    fun mateThatFitsNoPatternHasNoName() {
        // A chariot along the back rank and a pawn in front of the general.
        assertNull(named("R3k4/9/4P4/9/9/9/9/9/9/4K4 b", at(5, 0), at(0, 0)))
        // A horse checking from neither the 卧槽 point nor a palace corner, two pawns holding the rest.
        assertNull(named("3k1P3/2P6/4N4/9/9/9/9/9/9/5K3 b", at(4, 3), at(2, 4)))
        // A cannon along the back rank with a pawn as its screen: no advisor shuts the general in.
        assertNull(named("4k1P1C/9/4P4/9/9/9/9/9/9/4K4 b", at(5, 8), at(0, 8)))
    }

    @Test
    fun stalemateHasNoName() {
        // 困毙 (GameResultTest): black has no move but is not in check.
        val board = Fen.parse("3k5/2P6/9/9/9/9/9/9/9/4K4 b")
        assertTrue(board.isStalemate())
        val last = Move(at(1, 1), at(1, 2), Piece(PieceType.SOLDIER, PieceColor.RED, at(1, 1)), null)
        assertNull(MatePatterns.name(board, last, listOf(last)))
    }

    @Test
    fun aGameStillOnHasNoName() {
        val board = Board.createInitialBoard()
        val move = board.getAllLegalMoves().first()
        board.makeMoveInPlace(move)
        assertNull(MatePatterns.name(board, move, listOf(move)))
    }
}

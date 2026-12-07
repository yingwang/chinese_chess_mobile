package com.yingwang.chinesechess

import com.yingwang.chinesechess.GameController.GameResult
import com.yingwang.chinesechess.audio.GameAudioManager
import com.yingwang.chinesechess.model.PieceColor
import com.yingwang.chinesechess.model.PieceColor.BLACK
import com.yingwang.chinesechess.model.PieceColor.RED
import com.yingwang.chinesechess.ui.EndingMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Which guqin the end of a game plays (GameAudioManager.resultSample), from the same choice
 * that picks its sky (EndingText.mood, studyMood), and the samples themselves in res/raw.
 */
class EndingSoundTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun sound(winner: PieceColor?, player: PieceColor?) = GameAudioManager.resultSample(EndingText.mood(winner, player))

    @Test
    fun eachResultHasItsOwnSample() {
        assertEquals(R.raw.ending_win, GameAudioManager.resultSample(EndingMood.WIN))
        assertEquals(R.raw.ending_loss, GameAudioManager.resultSample(EndingMood.LOSS))
        assertEquals(R.raw.ending_draw, GameAudioManager.resultSample(EndingMood.DRAW))
    }

    @Test
    fun theSoundFollowsTheEnding() {
        // Against the AI and online: the player's own result.
        for (me in listOf(RED, BLACK)) {
            assertEquals(R.raw.ending_win, sound(GameResult.Checkmate(me).winner, me))
            assertEquals(R.raw.ending_loss, sound(GameResult.Checkmate(me.opposite()).winner, me))
            assertEquals(R.raw.ending_loss, sound(GameResult.PerpetualCheck(me.opposite()).winner, me))
            assertEquals(R.raw.ending_draw, sound(GameResult.RepetitionDraw.winner, me))
            // Giving up (a challenge game, or online): a loss, though no end of the game is shown.
            assertEquals(R.raw.ending_loss, sound(GameResult.Resignation(me.opposite()).winner, me))
        }
        // Two players at one phone, two AIs: a win for a decisive game, whoever won it.
        assertEquals(R.raw.ending_win, sound(RED, null))
        assertEquals(R.raw.ending_win, sound(BLACK, null))
        assertEquals(R.raw.ending_draw, sound(null, null))
        // A study: solved, a win; not solved (mated, moves run out, a repetition), a loss.
        assertEquals(R.raw.ending_win, GameAudioManager.resultSample(EndingText.studyMood(true)))
        assertEquals(R.raw.ending_loss, GameAudioManager.resultSample(EndingText.studyMood(false)))
    }

    /** Channels, sample rate and length in samples (the last page's granule position) of an Ogg Vorbis file. */
    private fun vorbis(file: File): Triple<Int, Int, Long> {
        val bytes = file.readBytes()
        val le = { at: Int, n: Int -> ByteBuffer.wrap(bytes, at, n).order(ByteOrder.LITTLE_ENDIAN) }
        var at = 0
        var first = -1
        var granule = -1L
        while (at < bytes.size) {
            assertEquals("page at $at of $file", "OggS", String(bytes, at, 4, Charsets.US_ASCII))
            val segments = bytes[at + 26].toInt() and 0xFF
            val body = (0 until segments).sumOf { bytes[at + 27 + it].toInt() and 0xFF }
            if (first < 0) first = at + 27 + segments
            granule = le(at + 6, 8).long
            at += 27 + segments + body
        }
        // The identification header: type 1, "vorbis", version, channels, rate.
        assertEquals(1, bytes[first].toInt())
        assertEquals("vorbis", String(bytes, first + 1, 6, Charsets.US_ASCII))
        return Triple(bytes[first + 11].toInt() and 0xFF, le(first + 12, 4).int, granule)
    }

    @Test
    fun theSamplesAreMonoVorbisAtTheApprovedLengths() {
        // The lengths of the approved WAVs (set A), to the sample: nothing cut at either end.
        val lengths = mapOf("ending_brush" to 31752L, "ending_win" to 108045L, "ending_loss" to 101430L, "ending_draw" to 103635L)
        for ((name, samples) in lengths) {
            val file = File(res, "raw/$name.ogg")
            assertTrue("$file", file.isFile)
            val (channels, rate, length) = vorbis(file)
            assertEquals("$name channels", 1, channels)
            assertEquals("$name rate", 44100, rate)
            assertEquals("$name length", samples, length)
            assertTrue("$name is ${file.length()} bytes", file.length() < 32 * 1024)
        }
    }
}

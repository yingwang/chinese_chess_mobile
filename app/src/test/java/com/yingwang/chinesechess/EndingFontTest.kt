package com.yingwang.chinesechess

import org.json.JSONArray
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.nio.ByteBuffer
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Everything the end of a game (EndingOverlay) draws in Jade Chess Kai has its glyphs in the
 * font: the mates' names, the titles, the reasons, the studies' messages with every study's
 * name, and the dock's buttons, in every language; so do the sheets' titles (ui/ChessSheet).
 * The font is a subset of LXGW WenKai; a character left out of it would be drawn in the
 * system's font in the middle of the Kai.
 */
class EndingFontTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    /** The strings drawn in Kai, besides the mates' names (mate_*). */
    private val kaiStrings = listOf(
        "online_you_win", "online_you_lose", "online_draw", "wins_short", "draw_short", "red_side", "black_side",
        "endgame_solved_title", "endgame_failed_title",
        "online_reason_checkmate", "online_reason_stalemate", "online_reason_perpetual", "online_reason_perpetual_chase",
        "online_reason_repetition", "online_reason_you_resigned", "online_reason_they_resigned", "online_reason_unknown",
        "endgame_solved_message", "endgame_failed_message",
        "close", "review_game", "play_again", "online_leave", "endgame_next", "endgame_retry", "endgame_solution",
        // The titles of the sheets (MainActivity: More, New game, the level, Review, Settings,
        // the theme, playing a friend, the side, the studies, the record).
        "more", "new_game", "difficulty_title", "difficulty_first_title", "menu_settings", "theme_title",
        "online_play", "online_pick_side", "endgame_select_progress", "my_stats"
    )

    private fun strings(folder: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(res, "$folder/strings.xml")).documentElement.childNodes
        return (0 until nodes.length).map { nodes.item(it) }.filterIsInstance<Element>()
            .filter { it.tagName == "string" }.associate { it.getAttribute("name") to it.textContent }
    }

    /** The code points the font maps to a glyph, from its cmap's Unicode BMP subtable (format 4). */
    private fun codePoints(font: File): Set<Int> {
        val b = ByteBuffer.wrap(font.readBytes())
        fun u16(at: Int) = b.getShort(at).toInt() and 0xFFFF
        val tables = u16(4)
        val cmap = (0 until tables).map { 12 + 16 * it }.first { String(ByteArray(4) { i -> b.get(it + i) }) == "cmap" }
            .let { b.getInt(it + 8) }
        val sub = (0 until u16(cmap + 2)).map { cmap + 4 + 8 * it }
            .first { u16(it) == 3 && u16(it + 2) == 1 }.let { cmap + b.getInt(it + 4) }
        check(u16(sub) == 4) { "cmap subtable format ${u16(sub)}" }
        val segments = u16(sub + 6) / 2
        val ends = sub + 14
        val starts = ends + 2 * segments + 2
        val deltas = starts + 2 * segments
        val offsets = deltas + 2 * segments
        val mapped = mutableSetOf<Int>()
        for (s in 0 until segments) {
            val start = u16(starts + 2 * s)
            val end = u16(ends + 2 * s)
            val delta = u16(deltas + 2 * s)
            val offset = u16(offsets + 2 * s)
            for (c in start..end) {
                if (c == 0xFFFF) continue
                val glyph = if (offset == 0) (c + delta) and 0xFFFF else {
                    val g = u16(offsets + 2 * s + offset + 2 * (c - start))
                    if (g == 0) 0 else (g + delta) and 0xFFFF
                }
                if (glyph != 0) mapped += c
            }
        }
        return mapped
    }

    @Test
    fun everyCharacterDrawnInKaiIsInTheFont() {
        val font = codePoints(File(res, "font/jade_chess_kai.ttf"))
        val texts = mutableListOf<String>()
        for (folder in listOf("values", "values-zh", "values-b+zh+Hant")) {
            val all = strings(folder)
            for ((name, text) in all) {
                if (name in kaiStrings || name.startsWith("mate_")) texts += text.replace(Regex("%\\d\\$[sd]"), "")
            }
        }
        val assets = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
        val studies = JSONArray(File(assets, "endgames.json").readText())
        for (i in 0 until studies.length()) texts += studies.getJSONObject(i).getString("name")
        // Numbers go into the studies' messages and the titles.
        texts += "0123456789"
        val missing = texts.flatMap { text -> text.filter { !it.isWhitespace() && it.code !in font }.map { "$it in $text" } }
        assertTrue("not in Jade Chess Kai: $missing", missing.isEmpty())
        // And the font is read right: the characters it has always had are there.
        assertTrue("车马炮将帅".all { it.code in font })
    }
}

package com.yingwang.chinesechess.ui

import android.graphics.Color

/** Which sky the end of a game is shown under (EndingOverlay): won, lost or drawn. */
enum class EndingMood { WIN, LOSS, DRAW }

/**
 * The colours of the end of a game ([EndingOverlay]) for one [EndingMood], by day as designed
 * (天光云影, ending-anim/gemini-result/notes.md, Idea 3) and by night, where the sky is
 * darkened and the words over it are light. Held in code rather than as colour resources: each
 * comes in six variants, and the hex values sit here beside the names the design gives them.
 *
 * [wash] tints the whole screen, the board included, as the design's frames do (warm for a
 * win, moonlit for a loss), light enough that the final position stays easy to read; [skyTint]
 * multiplies the sky's painting, white (none) by day.
 */
class EndingPalette(
    val title: Int,
    val reason: Int,
    /** A shadow under the words over the sky, at night only; 0 for none. */
    val textShadow: Int,
    val skyTint: Int,
    val wash: Int,
    val dockTop: Int,
    val dockBottom: Int,
    val dockStroke: Int,
    /** The left button, and any but the last: quiet. */
    val quiet: Pill,
    /** The middle button of three: quiet, with a firmer rim. */
    val quietStrong: Pill,
    /** The last button, on the right: solid, in the mood's colour. */
    val accent: Pill
) {
    class Pill(val fill: Int, val stroke: Int, val text: Int)

    companion object {
        /** The gold of the mate's name (泥金) and its glow, by day and night alike. */
        val NAME_GOLD = Color.parseColor("#F3E3BE")
        val NAME_GLOW = Color.parseColor("#99D4AF6A")
        /** The pale celadon mist over the board while the name shows, by day and by night. */
        val NAME_VEIL = Color.parseColor("#52B8DCDF")
        val NAME_VEIL_NIGHT = Color.parseColor("#591E3634")

        private fun c(hex: String) = Color.parseColor(hex)

        fun of(mood: EndingMood, night: Boolean): EndingPalette = if (night) night(mood) else day(mood)

        private fun day(mood: EndingMood): EndingPalette = when (mood) {
            // Parting dawn clouds: cinnabar on sunlit ivory.
            EndingMood.WIN -> EndingPalette(
                title = c("#8F2921"), reason = c("#5E4A38"), textShadow = 0,
                skyTint = Color.WHITE, wash = c("#33E6BE84"),
                dockTop = c("#EEF3EDDF"), dockBottom = c("#EEE3DCC8"), dockStroke = c("#CFC6B0"),
                quiet = Pill(c("#E8E1D1"), c("#C9BEA8"), c("#574A3B")),
                quietStrong = Pill(c("#E5E3CB"), c("#8C7D53"), c("#3C3522")),
                accent = Pill(c("#923027"), c("#C59562"), c("#FAF3E6"))
            )
            // Moonlit mist: night ink on silver.
            EndingMood.LOSS -> EndingPalette(
                title = c("#1C2A30"), reason = c("#445862"), textShadow = 0,
                skyTint = Color.WHITE, wash = c("#4D8FA3B8"),
                dockTop = c("#EEB4C4CC"), dockBottom = c("#EE98ADB6"), dockStroke = c("#8397A0"),
                quiet = Pill(c("#ABB8C0"), c("#7E8F99"), c("#202E35")),
                quietStrong = Pill(c("#CADDD7"), c("#5C7770"), c("#213832")),
                accent = Pill(c("#274640"), c("#688880"), c("#EAF2EE"))
            )
            // A sea of cloud between two peaks: pine ink on pearl.
            EndingMood.DRAW -> EndingPalette(
                title = c("#263D38"), reason = c("#4C615B"), textShadow = 0,
                skyTint = Color.WHITE, wash = c("#3DB8CDBA"),
                dockTop = c("#EEEAEEE4"), dockBottom = c("#EED7DDD1"), dockStroke = c("#C5C9C0"),
                quiet = Pill(c("#E5E1D3"), c("#C2BDB0"), c("#484942")),
                quietStrong = Pill(c("#DFDFC8"), c("#84815E"), c("#2F3D35")),
                accent = Pill(c("#35645A"), c("#88AEA4"), c("#F4F8F4"))
            )
        }

        /** 墨玉夜山: the same sky at dusk, light words, and the dark panels of the night table. */
        private fun night(mood: EndingMood): EndingPalette {
            val quiet = Pill(c("#3A363C"), c("#5E5862"), c("#ECE8E1"))
            val quietStrong = Pill(c("#403C42"), c("#8D8070"), c("#ECE8E1"))
            val shadow = c("#73000000")
            return when (mood) {
                EndingMood.WIN -> EndingPalette(
                    title = c("#F0BCA8"), reason = c("#DDCDBA"), textShadow = shadow,
                    skyTint = c("#6E655E"), wash = c("#336B5232"),
                    dockTop = c("#F035343A"), dockBottom = c("#F02A292F"), dockStroke = c("#65616A"),
                    quiet = quiet, quietStrong = quietStrong,
                    accent = Pill(c("#9A3A30"), c("#C59562"), c("#FAF3E6"))
                )
                EndingMood.LOSS -> EndingPalette(
                    title = c("#E6EDF0"), reason = c("#BFCBD2"), textShadow = shadow,
                    skyTint = c("#5A626C"), wash = c("#4D2E3D4C"),
                    dockTop = c("#F035343A"), dockBottom = c("#F02A292F"), dockStroke = c("#65616A"),
                    quiet = quiet, quietStrong = quietStrong,
                    accent = Pill(c("#2F5A52"), c("#688880"), c("#EAF2EE"))
                )
                EndingMood.DRAW -> EndingPalette(
                    title = c("#E3EEE7"), reason = c("#C3D2CA"), textShadow = shadow,
                    skyTint = c("#5F6964"), wash = c("#3D34463E"),
                    dockTop = c("#F035343A"), dockBottom = c("#F02A292F"), dockStroke = c("#65616A"),
                    quiet = quiet, quietStrong = quietStrong,
                    accent = Pill(c("#3A6E62"), c("#88AEA4"), c("#F4F8F4"))
                )
            }
        }
    }
}

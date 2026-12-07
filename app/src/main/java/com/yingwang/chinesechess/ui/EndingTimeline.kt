package com.yingwang.chinesechess.ui

/**
 * When each part of the end of a game ([EndingOverlay]) moves, in seconds, as pure functions of
 * the time so the tests can check them. The timings are those of the motion sample the design
 * was approved from (ending-anim/sample/sample.py). Every value runs from 0 to 1 along a
 * smoothstep, so each part eases in and out.
 *
 * Two phases. The name of the mate (青绿飞白), timed from the start of the presentation, played
 * only for a mate with a traditional name: the ink stroke sweeps in from the left over 0.15 to
 * 0.85, the name rises into it in gold over 0.7 to 1.15, and both hold, then dissolve over 2.0 to
 * 2.5. The result (天光云影), timed from its own start, which is [RESULT_START] into a
 * presentation with a name and its very beginning without one: the sky opens from the top over
 * 0 to 0.9, the title comes in over 0.65 to 1.15, the reason a little after it, and the dock
 * with the buttons rises over 0.95 to 1.45.
 */
object EndingTimeline {
    /** When the stroke starts to sweep in from the left (and the brush is heard, [EndingCues]). */
    const val STROKE_START = 0.15f
    /** How long the stroke takes to sweep in. */
    const val STROKE_SWEEP = 0.7f
    /** The end of the name's phase: the stroke and the name are gone. */
    const val NAME_END = 2.5f
    /** When the result starts in a presentation with a name, as the name dissolves. */
    const val RESULT_START = 2.35f
    /** The length of the result's phase. */
    const val RESULT_LENGTH = 1.45f

    /** 0 below 0, 1 above 1, and an S-curve between. */
    fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3 - 2 * c)
    }

    private fun span(t: Float, start: Float, length: Float): Float = smooth((t - start) / length)

    /** How far the stroke has swept in from the left. */
    fun strokeReveal(t: Float): Float = span(t, STROKE_START, STROKE_SWEEP)

    /** How far the stroke and the name have dissolved. */
    fun nameDissolve(t: Float): Float = span(t, 2.0f, 0.5f)

    /** The stroke's opacity. */
    fun strokeAlpha(t: Float): Float = 1f - nameDissolve(t)

    /** How far the name has come in, before it dissolves. */
    fun nameIn(t: Float): Float = span(t, 0.7f, 0.45f)

    /** The name's opacity. */
    fun nameAlpha(t: Float): Float = nameIn(t) * (1f - nameDissolve(t))

    /** The share of the name's lift still to go: 1 when it appears, 0 once it has settled. */
    fun nameLift(t: Float): Float = 1f - nameIn(t)

    /** How far the sky has opened, [r] into the result. */
    fun skyOpen(r: Float): Float = span(r, 0f, 0.9f)

    /** The title's opacity; it also settles from a few points lower. */
    fun titleIn(r: Float): Float = span(r, 0.65f, 0.5f)

    /** The reason's opacity, and that of the lines under it. */
    fun reasonIn(r: Float): Float = span(r, 0.77f, 0.5f)

    /** How far the dock has risen into place, and its opacity. */
    fun dockIn(r: Float): Float = span(r, 0.95f, 0.5f)

    /** The whole presentation's length: with the name, it runs on into the result. */
    fun total(withName: Boolean): Float = if (withName) RESULT_START + RESULT_LENGTH else RESULT_LENGTH

    /** The time into the result at [t] into the presentation; negative while only the name shows. */
    fun resultTime(t: Float, withName: Boolean): Float = if (withName) t - RESULT_START else t
}

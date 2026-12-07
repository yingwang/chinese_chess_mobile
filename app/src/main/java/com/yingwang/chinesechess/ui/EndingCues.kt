package com.yingwang.chinesechess.ui

/** The two sounds of the end of a game ([EndingOverlay]). */
enum class EndingCue {
    /** A loaded brush across xuan paper, as the stroke for the mate's name sweeps in. */
    BRUSH,
    /** The guqin for the result, won, lost or drawn as the sky's [EndingMood], as the sky begins to open. */
    RESULT
}

/**
 * Which of a presentation's sounds are due as it moves, each played once at most. They are read
 * off the time the pictures are drawn at ([EndingTimeline]), so the sound stays with what is on
 * screen whatever the system's animator scale, a late frame or a tap that skips the name.
 *
 * The brush, in a presentation [withName], at the first time seen while the stroke sweeps in
 * (from [EndingTimeline.STROKE_START], over [EndingTimeline.STROKE_SWEEP]), and never later: a
 * time first seen past that (a tap that moved on to the result, a frame that came very late)
 * drops it rather than playing it over the result. The result at the first time seen from the
 * result's start on: the sky beginning to open, or the finished result for a presentation that
 * opens at rest. Nothing at all once [silence]d (the presentation finished in the background or
 * taken away), or for one not [sounding] (rebuilt at rest after a change of configuration).
 */
class EndingCues(private val withName: Boolean, sounding: Boolean) {
    private var brushLeft = sounding && withName
    private var resultLeft = sounding

    /** Whether the result's sound is still to come. */
    val resultPending: Boolean get() = resultLeft

    /** The sounds due [t] seconds into the presentation that have not been played or dropped. */
    fun due(t: Float): List<EndingCue> {
        val cues = ArrayList<EndingCue>(2)
        if (brushLeft && t >= EndingTimeline.STROKE_START) {
            brushLeft = false
            if (t < EndingTimeline.STROKE_START + EndingTimeline.STROKE_SWEEP) cues += EndingCue.BRUSH
        }
        if (resultLeft && EndingTimeline.resultTime(t, withName) >= 0f) {
            resultLeft = false
            cues += EndingCue.RESULT
        }
        return cues
    }

    /** Nothing more is played. */
    fun silence() {
        brushLeft = false
        resultLeft = false
    }
}

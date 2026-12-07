package com.yingwang.chinesechess.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.TextViewCompat
import com.yingwang.chinesechess.R
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The end of a game, laid over the whole window in place of the game-over dialog, the board left
 * in sight. The design is the one the owner chose from Gemini's frames: 青绿飞白 for the name of
 * a mate, then 天光云影 for the result (ending-anim/gemini/notes.md and
 * ending-anim/gemini-result/notes.md, Idea 3 in each).
 *
 * The name, for a mate with a traditional name ([Spec.name]): a dark pine-ink brushstroke with
 * blue-green mountains sweeps across the river from the left, a pale celadon mist over the board
 * with it, and the name rises into it in gold Kai; all dissolve after a moment. The result: the
 * top of the screen, above the board, becomes a sky over mountains for a win, a loss or a draw
 * ([EndingMood]), with the title and the reason in Kai in the clearing; the screen takes a light
 * tint of the sky; and a frosted dock rises over the move strip under the board with the
 * dialog's buttons as pills, the last one solid in the mood's colour. The final position stays
 * readable: the sky fades out just above the board's top rank of pieces, and the stroke is gone
 * before the result arrives.
 *
 * Timing is [EndingTimeline]'s, run by one animator over [play]; without animation (the system's
 * animator scale off, or a configuration change bringing back a presentation already shown) it
 * opens straight on the finished result. Where it goes follows the board: [anchors] says where
 * the board and the strip under it are, and is read again on every layout of the window.
 *
 * Its sounds go by the same clock ([EndingCues], through [onCue]): the brush as the stroke starts
 * to sweep in, the result's guqin as the sky begins to open, each once at most.
 *
 * A tap while the name shows moves on to the result; a tap while the result comes in finishes
 * it; once it is in, a tap off the dock is [onOutsideTap], as a tap outside the dialog closed it.
 * The caller removes the view ([release] first) and takes Back.
 */
@SuppressLint("ViewConstructor")
class EndingOverlay(
    context: Context,
    private val spec: Spec,
    art: Art,
    private val anchors: () -> Anchors?
) : FrameLayout(context) {

    /**
     * What is shown: the [mood]'s sky and colours, the mate's [name] (null for none), the
     * [title], the [reason] under it, any [extra] lines under that (a rating change, say), and
     * the [buttons] left to right.
     */
    class Spec(
        val mood: EndingMood,
        val name: String?,
        val title: String,
        val reason: String,
        val extra: String?,
        val buttons: List<Button>
    )

    class Button(val label: String, val action: () -> Unit)

    /**
     * The sky for the mood (null if it could not be loaded: the words stand on the tint alone),
     * and the stroke for the name (null when there is no name to show; then none is shown).
     */
    class Art(val sky: Bitmap?, val stroke: Bitmap?)

    /**
     * Where things are, in window coordinates: the board view's [board] rect, the y of its top
     * rank of points ([topRankY]) and its [cell] size, the strip under it ([below]; the dock goes
     * over it), and the status bar's height ([topInset]).
     */
    data class Anchors(val board: RectF, val topRankY: Float, val cell: Float, val below: RectF, val topInset: Int)

    /** A tap off the dock once the result is in. */
    var onOutsideTap: (() -> Unit)? = null

    /** A sound due now ([EndingCues]): each comes once at most, and none after [settle] or [release]. */
    var onCue: ((EndingCue) -> Unit)? = null

    /** Whether the result's sound is still to come: false once played, and for a presentation without sound. */
    val resultSoundPending: Boolean get() = cues?.resultPending == true

    private val dp = resources.displayMetrics.density
    private val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val palette = EndingPalette.of(spec.mood, night)
    private val kai: Typeface = ResourcesCompat.getFont(context, R.font.jade_chess_kai) ?: Typeface.SERIF

    private val sky = SkyView(context, art.sky, palette.skyTint)
    private val stroke: StrokeView? = art.stroke?.takeIf { spec.name != null }?.let { StrokeView(context, it) }
    private val name: TextView? = spec.name?.takeIf { stroke != null }?.let { text ->
        TextView(context).apply {
            this.text = text
            typeface = kai
            gravity = Gravity.CENTER
            maxLines = 1
            setTextColor(EndingPalette.NAME_GOLD)
            includeFontPadding = false
            // The design sets it at -2°, along the stroke.
            rotation = -2f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
    private val title = word(spec.title, 36f, palette.title, kai, 0.074f).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val reason = word(spec.reason, 16f, palette.reason, kai, 0.04f).apply { maxLines = 3 }
    private val extra = spec.extra?.let { word(it, 12f, palette.reason, Typeface.SANS_SERIF, 0f) }
    private val words = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(title, LinearLayout.LayoutParams(WRAP, WRAP))
        addView(reason, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = (4 * dp).toInt() })
        extra?.let { addView(it, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = (6 * dp).toInt() }) }
        // Said as it appears (visibility goes from invisible to visible with the title).
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.INVISIBLE
    }
    private val band = Band(context).apply { addView(words) }
    private val dock = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(palette.dockTop, palette.dockBottom)).apply {
            cornerRadius = DOCK_HEIGHT_DP / 2 * dp
            setStroke(max(1, dp.roundToInt()), palette.dockStroke)
        }
        elevation = 3 * dp
        // Taps between the pills stay on the dock rather than closing the presentation.
        isClickable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.INVISIBLE
        spec.buttons.forEachIndexed { index, button ->
            val style = when {
                index == spec.buttons.lastIndex -> palette.accent
                spec.buttons.size >= 3 && index == spec.buttons.lastIndex - 1 -> palette.quietStrong
                else -> palette.quiet
            }
            addView(pill(button, style), LinearLayout.LayoutParams(0, MATCH, 1f))
        }
    }

    private val washPaint = Paint()
    private val mistPaint = Paint()
    private val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val veilColor = if (night) EndingPalette.NAME_VEIL_NIGHT else EndingPalette.NAME_VEIL
    private var veilReveal = 0f
    private var veilFade = 0f
    private var placed: Anchors? = null
    private var withName = false
    private var moving = false
    private var playing = false
    private var started = false
    private var animator: ValueAnimator? = null
    private var cues: EndingCues? = null
    private var time = 0f
    private var washLevel = 0f
    private var mistLevel = 0f
    private var lift = 0f
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { place() }

    init {
        setWillNotDraw(false)
        clipChildren = false
        isClickable = true
        // Its own tap only moves the presentation on or closes it, as Back does; the screen
        // reader has the words and the buttons.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnClickListener { tap() }
        addView(sky, LayoutParams(MATCH, 0))
        stroke?.let { addView(it, LayoutParams(0, 0)) }
        name?.let { addView(it, LayoutParams(0, 0)) }
        addView(band, LayoutParams(MATCH, 0))
        addView(dock, LayoutParams(0, (DOCK_HEIGHT_DP * dp).toInt()))
        show(0f)
    }

    /**
     * Starts the presentation, once: with the name first when there is one and [animate],
     * straight on the finished result without [animate]. It waits for the board's first layout if
     * need be. With [sound], its sounds come through [onCue] as it reaches them: the brush as the
     * stroke sweeps in, the result as the sky begins to open, or at once for a result shown at
     * rest; without, it is silent (rebuilt after a change of configuration, say).
     */
    fun play(animate: Boolean, sound: Boolean) {
        if (playing) return
        moving = animate
        withName = animate && name != null
        cues = EndingCues(withName, sound)
        playing = true
        show(0f)
        if (placed != null) start()
    }

    /**
     * Ends any animation, leaving the finished result (the app going to the background, say),
     * silently: a sound not yet reached is not played, now or later.
     */
    fun settle() {
        cues?.silence()
        if (animator?.isRunning == true) animator?.end()
    }

    /** Stops everything, sounds still to come included; to be called before the view is taken away. */
    fun release() {
        cues?.silence()
        animator?.removeAllUpdateListeners()
        animator?.cancel()
        animator = null
        playing = false
        viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        cues?.silence()
        animator?.removeAllUpdateListeners()
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun start() {
        if (!playing || started) return
        started = true
        val total = EndingTimeline.total(withName)
        if (!moving) {
            show(total)
            cue(total)
            return
        }
        animator = ValueAnimator.ofFloat(0f, total).apply {
            duration = (total * 1000).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                show(t)
                cue(t)
            }
            start()
        }
    }

    /**
     * Plays the sounds due at [t] into the presentation; only for a time it is shown at by its own
     * start or animator, never for one drawn again on a new layout, so each comes once.
     */
    private fun cue(t: Float) {
        val due = cues?.due(t) ?: return
        for (cue in due) onCue?.invoke(cue)
    }

    private fun tap() {
        val running = animator?.takeIf { it.isRunning }
        when {
            running != null && EndingTimeline.resultTime(time, withName) < 0f ->
                running.setCurrentFraction(EndingTimeline.RESULT_START / EndingTimeline.total(withName))
            running != null -> running.end()
            started -> onOutsideTap?.invoke()
        }
    }

    /** Sets every part as it is [t] seconds into the presentation. */
    private fun show(t: Float) {
        time = t
        val nameShows = withName && t < EndingTimeline.NAME_END
        stroke?.apply {
            visibility = if (nameShows) View.VISIBLE else View.GONE
            reveal = EndingTimeline.strokeReveal(t)
            fade = EndingTimeline.strokeAlpha(t)
        }
        // The board under the stroke takes a pale mist as it sweeps in, and loses it with the name.
        val reveal = if (nameShows) EndingTimeline.strokeReveal(t) else 0f
        val fade = if (nameShows) EndingTimeline.strokeAlpha(t) else 0f
        if (reveal != veilReveal || fade != veilFade) {
            veilReveal = reveal
            veilFade = fade
            invalidate()
        }
        name?.apply {
            visibility = if (nameShows) View.VISIBLE else View.GONE
            alpha = EndingTimeline.nameAlpha(t)
            translationY = lift * EndingTimeline.nameLift(t)
        }
        val r = EndingTimeline.resultTime(t, withName)
        val open = EndingTimeline.skyOpen(r)
        sky.open = open
        val titleIn = EndingTimeline.titleIn(r)
        words.visibility = if (titleIn > 0f) View.VISIBLE else View.INVISIBLE
        title.alpha = titleIn
        title.translationY = 6 * dp * (1f - titleIn)
        val reasonIn = EndingTimeline.reasonIn(r)
        reason.alpha = reasonIn
        extra?.alpha = reasonIn
        val dockIn = EndingTimeline.dockIn(r)
        dock.visibility = if (dockIn > 0f) View.VISIBLE else View.INVISIBLE
        dock.alpha = dockIn
        dock.translationY = 14 * dp * (1f - dockIn)
        if (washLevel != open || mistLevel != dockIn) {
            washLevel = open
            mistLevel = dockIn
            invalidate()
        }
    }

    /** Puts every part where the board now is, if it has moved; starts a presentation waiting for it. */
    private fun place() {
        val window = anchors() ?: return
        if (window.board.width() <= 0f || window.cell <= 0f) return
        val here = IntArray(2).also { getLocationInWindow(it) }
        val dx = -here[0].toFloat()
        val dy = -here[1].toFloat()
        val a = Anchors(
            RectF(window.board).apply { offset(dx, dy) }, window.topRankY + dy, window.cell,
            RectF(window.below).apply { offset(dx, dy) }, max(0, window.topInset - here[1])
        )
        if (a == placed) return
        placed = a
        val board = a.board

        // The sky reaches down to the tops of the pieces on the top rank, fading out over the
        // board's top edge and the few points above it.
        val edge = a.topRankY - 0.46f * a.cell
        sky.feather = max(edge - (board.top - 10 * dp), 16 * dp)
        sky.layoutParams = (sky.layoutParams as LayoutParams).apply {
            height = max(0, edge.toInt())
        }
        sky.invalidate()
        // The title and reason in the clearing between the status bar and the board.
        band.layoutParams = (band.layoutParams as LayoutParams).apply {
            topMargin = a.topInset
            height = max(0, (board.top - 4 * dp).toInt() - a.topInset)
        }
        band.setPadding((24 * dp).toInt(), (2 * dp).toInt(), (24 * dp).toInt(), (2 * dp).toInt())
        // A long reason (a study's message) wraps within the clearing between the side peaks,
        // which the design keeps to the middle of the screen, rather than running onto them.
        val screen = if (width > 0) width.toFloat() else board.width()
        val clearing = max(240 * dp, screen * 0.62f).coerceAtMost(screen - 48 * dp).toInt()
        reason.maxWidth = clearing
        extra?.maxWidth = clearing
        // The dock over the strip under the board; under the board itself if there is no strip.
        val dockHeight = (DOCK_HEIGHT_DP * dp).toInt()
        val strip = if (a.below.height() > 0f) a.below else RectF(board.left + 4 * dp, board.bottom + 6 * dp, board.right - 4 * dp, board.bottom + 54 * dp)
        dock.layoutParams = (dock.layoutParams as LayoutParams).apply {
            width = strip.width().toInt()
            height = dockHeight
            leftMargin = strip.left.toInt()
            topMargin = (strip.centerY() - dockHeight / 2f).toInt()
        }
        // The stroke across the river, a little wider than the board, its ink on the river.
        val river = a.topRankY + 4.5f * a.cell
        stroke?.let { view ->
            val w = board.width() * 1.04f
            val h = w * view.bitmap.height / view.bitmap.width
            view.layoutParams = (view.layoutParams as LayoutParams).apply {
                width = w.toInt()
                height = h.toInt()
                leftMargin = (board.centerX() - w / 2f).toInt()
                topMargin = (river - h * 0.57f).toInt()
            }
        }
        name?.let { view -> placeName(view, board, river, a.cell) }
        lift = board.width() * 0.015f
        requestLayout()
        invalidate()
        if (playing && !started) start()
        show(time)
    }

    /**
     * The name in the stroke's dark core, a little left of the board's middle as the design has
     * it: 50 pt Kai on its 1080-pixel screen with +0.14 em between the characters, 44 pt with
     * +0.08 em for four, scaled to the board; smaller if a longer name (in English) would not fit.
     */
    private fun placeName(view: TextView, board: RectF, river: Float, cell: Float) {
        val long = (view.text?.length ?: 0) >= 4
        view.letterSpacing = if (long) 0.08f else 0.14f
        var size = board.width() * (if (long) 116f else 134f) / 1080f
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        val room = board.width() * 0.84f
        val wide = view.paint.measureText(view.text.toString())
        if (wide > room) {
            size *= room / wide
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        }
        view.setShadowLayer(size * 0.1f, 0f, 0f, EndingPalette.NAME_GLOW)
        val w = board.width() * 0.92f
        val h = cell * 3f
        view.layoutParams = (view.layoutParams as LayoutParams).apply {
            width = w.toInt()
            height = h.toInt()
            leftMargin = (board.left + board.width() * 0.46f - w / 2f).toInt()
            topMargin = (river - h / 2f).toInt()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // While the name shows: a pale celadon mist over the board, swept in from the left behind
        // the same soft edge as the stroke, as in the design's frame.
        val board = placed?.board
        if (board != null && veilReveal > 0f && veilFade > 0f) {
            val feather = board.width() * 0.11f
            val edge = board.left - feather + (board.width() + 2 * feather) * veilReveal
            veilPaint.shader = LinearGradient(
                edge, 0f, edge + feather, 0f, veilColor, ColorUtils.setAlphaComponent(veilColor, 0), Shader.TileMode.CLAMP
            )
            veilPaint.alpha = (255 * veilFade).toInt()
            val corner = (placed?.cell ?: 0f) * 0.14f
            canvas.drawRoundRect(board, corner, corner, veilPaint)
        }
        // The sky's light over the whole screen, the board included, as in the design's frames.
        if (washLevel > 0f) {
            washPaint.color = palette.wash
            washPaint.alpha = (Color.alpha(palette.wash) * washLevel).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), washPaint)
        }
        // A little more mist from the dock down, over the buttons that wait under it.
        if (mistLevel > 0f && dock.height > 0) {
            val top = dock.top + dock.height / 2f
            val solid = ColorUtils.setAlphaComponent(palette.wash, (0x55 * mistLevel).toInt())
            mistPaint.shader = LinearGradient(0f, top, 0f, height.toFloat(), Color.TRANSPARENT, solid, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, top, width.toFloat(), height.toFloat(), mistPaint)
        }
    }

    private fun word(text: String, sp: Float, color: Int, face: Typeface, spacing: Float) = TextView(context).apply {
        this.text = text
        typeface = face
        textSize = sp
        letterSpacing = spacing
        gravity = Gravity.CENTER
        setTextColor(color)
        if (palette.textShadow != 0) setShadowLayer(3 * dp, 0f, dp, palette.textShadow)
    }

    /**
     * One of the dock's buttons: a pill 36 dp high, drawn inside a touch area the dock's full
     * height, its label in Kai at 14 sp, fitted down for a long label.
     */
    private fun pill(button: Button, style: EndingPalette.Pill) = TextView(context).apply {
        text = button.label
        typeface = kai
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        letterSpacing = 0.05f
        setTextColor(style.text)
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
        val shape = GradientDrawable().apply {
            cornerRadius = 18 * dp
            setColor(style.fill)
            setStroke(max(1, dp.roundToInt()), style.stroke)
        }
        val ripple = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(style.text, 0x33)), shape, null)
        val inset = ((DOCK_HEIGHT_DP - 36) / 2 * dp).toInt()
        background = InsetDrawable(ripple, (3 * dp).toInt(), inset, (3 * dp).toInt(), inset)
        setPadding((8 * dp).toInt(), inset, (8 * dp).toInt(), inset)
        setOnClickListener { button.action() }
        // Read out as the button it is.
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        })
    }

    /**
     * The clearing for the words: centred three quarters of the way down it, near the board, as
     * the design has them; scaled down if they do not fit.
     */
    private class Band(context: Context) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            getChildAt(0)?.measure(
                MeasureSpec.makeMeasureSpec(max(0, w - paddingLeft - paddingRight), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            )
            setMeasuredDimension(w, h)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val child = getChildAt(0) ?: return
            val room = (b - t) - paddingTop - paddingBottom
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            val left = (r - l - cw) / 2
            val top = paddingTop + if (ch <= room) ((room * 0.74f - ch / 2f).toInt()).coerceIn(0, room - ch) else (room - ch) / 2
            child.layout(left, top, left + cw, top + ch)
            val scale = if (ch > room && ch > 0) max(0f, room.toFloat() / ch) else 1f
            child.pivotX = cw / 2f
            child.pivotY = ch / 2f
            child.scaleX = scale
            child.scaleY = scale
        }
    }

    /**
     * The sky: its painting scaled to the width (or, where that is too short, to the height it
     * has to cover), anchored at the top behind the status bar, and faded out over its last
     * [feather] pixels. As it opens it comes down from the top with a wide soft edge that
     * tightens to the final one, and fades in.
     */
    private class SkyView(context: Context, private val bitmap: Bitmap?, tint: Int) : View(context) {
        var open = 0f
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }
        var feather = 0f
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            if (tint != Color.WHITE) colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY)
        }
        private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        private val matrix = Matrix()

        init {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            val bitmap = bitmap ?: return
            val w = width.toFloat()
            val e = height.toFloat()
            if (open <= 0f || w <= 0f || e <= 0f) return
            // The painting is opaque down to 620 of its 760 rows; that part must reach the edge.
            val scale = max(w / bitmap.width, e / (bitmap.height * OPAQUE_SHARE))
            matrix.setScale(scale, scale)
            matrix.postTranslate((w - bitmap.width * scale) / 2f, 0f)
            val bottom = e * (0.25f + 0.75f * open)
            val soft = feather + (e * 0.6f - feather) * (1f - open)
            paint.alpha = (255 * EndingTimeline.smooth(open / 0.5f)).toInt()
            val save = canvas.saveLayer(0f, 0f, w, e, null)
            canvas.drawBitmap(bitmap, matrix, paint)
            mask.shader = LinearGradient(
                0f, bottom - soft, 0f, bottom,
                intArrayOf(Color.BLACK, 0xB3000000.toInt(), Color.TRANSPARENT), floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, e, mask)
            canvas.restoreToCount(save)
        }
    }

    /**
     * The ink stroke behind the name, revealed from the left behind a soft edge a ninth of its
     * width wide as [reveal] goes from 0 to 1, at [fade] opacity.
     */
    private class StrokeView(context: Context, val bitmap: Bitmap) : View(context) {
        var reveal = 0f
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }
        var fade = 1f
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        private val dst = RectF()

        init {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (reveal <= 0f || fade <= 0f || w <= 0f || h <= 0f) return
            val feather = w * 0.11f
            val edge = -feather + (w + 2 * feather) * reveal
            paint.alpha = (255 * fade).toInt()
            dst.set(0f, 0f, w, h)
            val save = canvas.saveLayer(0f, 0f, w, h, null)
            canvas.drawBitmap(bitmap, null, dst, paint)
            if (edge < w) {
                mask.shader = LinearGradient(edge, 0f, edge + feather, 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, mask)
            }
            canvas.restoreToCount(save)
        }
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        /** The dock's height; the pills in it are 36 dp. */
        const val DOCK_HEIGHT_DP = 52f
        /** The share of the sky's painting above its own faded bottom edge. */
        const val OPAQUE_SHARE = 620f / 760f
    }
}

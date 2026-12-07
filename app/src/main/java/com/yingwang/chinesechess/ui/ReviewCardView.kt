package com.yingwang.chinesechess.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.yingwang.chinesechess.R
import com.yingwang.chinesechess.ai.ReviewScore
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The review card (本局评测), as drawn in the approved second draft: the title in the Kai of the
 * pieces with a line under it (side, level, moves, result; then the opening and the mate by name,
 * on a line of their own, when either has one), the total in a ring at the top
 * right, a five-axis radar (开局 at the top, then clockwise 中局, 残局, 速度, 技巧) over faint
 * nested rings, and three counts at the bottom: good moves in jade, mistakes in amber and
 * blunders in ochre. An axis with no score shows "—" and is left out of the shape, which is
 * left open there rather than bridged across it (see [arrangeShape]).
 *
 * The colours are the review_* tokens, so the card follows the app's day (月白青玉) and night
 * (墨玉夜山) palettes. It is at most [MAX_WIDTH_DP] wide and works out its height from its
 * width: on a narrow phone the radar shrinks (and long English labels with it) rather than
 * the card growing past the screen, and on an unfolded Fold it keeps the shape of a card.
 */
class ReviewCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var card: ReviewScore.Card? = null
    private var subtitle = ""

    private val title = context.getString(R.string.review_card_title)
    private val axisNames = listOf(
        R.string.review_axis_opening, R.string.review_axis_middlegame, R.string.review_axis_endgame,
        R.string.review_axis_speed, R.string.review_axis_skill
    ).map { context.getString(it) }
    private val totalLabel = context.getString(R.string.review_card_total)
    private val noScore = context.getString(R.string.review_card_no_score)
    private val chipLabels = listOf(R.string.review_card_good, R.string.review_card_mistakes, R.string.review_card_blunders)
        .map { context.getString(it) }

    private val dp = resources.displayMetrics.density
    private fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
    private fun color(id: Int) = ContextCompat.getColor(context, id)

    /** Chinese is spaced out a little, as in the draft; English is not. */
    private fun chinese(text: String) = text.isNotEmpty() && text.all { it.code >= 0x2E80 }

    private val textColor = color(R.color.review_card_text)
    private val softText = (textColor and 0x00FFFFFF) or (0x99 shl 24)
    private val nameColor = color(R.color.review_name)
    private val numberColor = color(R.color.review_number)
    private val chipNumberColors = listOf(color(R.color.review_good), color(R.color.review_mistake), color(R.color.review_blunder))

    private val semiBold: Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.SANS_SERIF, 600, false)
        else Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.jade_chess_kai) ?: Typeface.SERIF
        color = textColor
        letterSpacing = if (chinese(title)) 0.08f else 0f
    }
    private val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = softText }
    private val ringTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = RING_STROKE_DP * dp
        color = color(R.color.review_ring_track)
    }
    private val ringArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = RING_STROKE_DP * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val totalPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = semiBold
        color = textColor
        textAlign = Paint.Align.CENTER
    }
    private val totalLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(10.5f)
        color = softText
        textAlign = Paint.Align.CENTER
    }
    private val bandPaints = listOf(R.color.review_band_outer, R.color.review_band_inner).map { id ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(id) }
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * dp
        strokeJoin = Paint.Join.ROUND
        color = color(R.color.review_band_edge)
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * dp
        color = color(R.color.review_axis_line)
    }
    private val strokeColor = color(R.color.review_stroke)
    // The soft glow under the shape, in place of the draft's blur (a blur filter is not drawn
    // by the hardware canvas before Android 9): a few wide, faint strokes.
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        color = (strokeColor and 0x00FFFFFF) or (0x14 shl 24)
    }
    // The draft's solid body under the gradient, the stroke colour at 35%: without it the shape
    // is pale in the middle, the gradient's centre being nearly clear.
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = (strokeColor and 0x00FFFFFF) or (0x59 shl 24)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shapeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * dp
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = strokeColor
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.review_dot) }
    private val dotEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * dp
        color = color(R.color.review_dot_edge)
    }
    private val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = nameColor
        letterSpacing = if (axisNames.all { chinese(it) }) 0.08f else 0f
    }
    private val numberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = semiBold }
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.review_card_chip) }
    private val chipLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor }
    private val chipNumberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = semiBold
        textSize = sp(17f)
        textAlign = Paint.Align.RIGHT
    }

    // Geometry, worked out for the width in arrange().
    private var arrangedWidth = -1
    private var arrangedHeight = 0
    private val cardRect = RectF()
    private var titleText = ""
    private var titleBaseline = 0f
    private var metaLines = listOf("")
    private var metaBaselines = FloatArray(1)
    private val ringCentre = PointF()
    private val ringOval = RectF()
    private var totalText = DASH
    private var totalBaseline = 0f
    private var totalLabelBaseline = 0f
    private val centre = PointF()
    private var radius = 0f
    private val bands = List(4) { Path() }
    private val axes = Path()
    /** The filled part of the scores' shape, and the line along its outer edge. */
    private val area = Path()
    private val outline = Path()
    private val areaBounds = RectF()
    private val vertices = mutableListOf<PointF>()
    private val labelX = FloatArray(5)
    private val nameBaselines = FloatArray(5)
    private val numberBaselines = FloatArray(5)
    private val labelAlign = arrayOfNulls<Paint.Align>(5)
    private val numberTexts = Array(5) { DASH }

    /** Axes whose number is the total's, no move having counted in them: drawn quieter. */
    private val borrowed = BooleanArray(5)
    private val chipRects = List(3) { RectF() }
    private var chipBaseline = 0f
    private val chipTexts = Array(3) { listOf("") }
    private val chipLabelBaselines = FloatArray(3)
    private var chipLineStep = 0f
    private val chipCounts = Array(3) { "0" }

    init {
        // A card's shadow, from its own rounded outline.
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, CORNER_DP * dp)
            }
        }
        elevation = 8f * dp
    }

    /**
     * Shows [card] under [subtitle] (side · level · moves · result), which may have a second
     * line after a line break (opening · mate).
     */
    fun show(card: ReviewScore.Card, subtitle: String) {
        this.card = card
        this.subtitle = subtitle
        val locale = resources.configuration.locales[0]
        totalText = card.total?.let { String.format(locale, "%.1f", it) } ?: DASH
        for (k in 0 until 5) {
            numberTexts[k] = card.scores[k]?.roundToInt()?.toString() ?: DASH
            borrowed[k] = card.scores[k] != null && card.moves[k] == 0
        }
        chipCounts[0] = card.good.toString()
        chipCounts[1] = card.mistakes.toString()
        chipCounts[2] = card.blunders.toString()
        // A dash is read out as a word, not as "em dash".
        fun spoken(text: String) = if (text == DASH) noScore else text
        contentDescription = buildString {
            append(title).append(". ").append(subtitle.replace("\n", ". ")).append(". ").append(totalLabel).append(' ').append(spoken(totalText))
            for (k in 0 until 5) append(". ").append(axisNames[k]).append(' ').append(spoken(numberTexts[k]))
            for (i in 0 until 3) append(". ").append(chipLabels[i]).append(' ').append(chipCounts[i])
        }
        arrangedWidth = -1
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val most = (MAX_WIDTH_DP * dp).roundToInt()
        val width = when (MeasureSpec.getMode(widthMeasureSpec)) {
            MeasureSpec.UNSPECIFIED -> most
            else -> min(MeasureSpec.getSize(widthMeasureSpec), most)
        }
        arrange(width)
        setMeasuredDimension(width, resolveSize(arrangedHeight, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        arrange(w)
        cardRect.set(0f, 0f, w.toFloat(), h.toFloat())
        // Lit from the top centre: an ellipse 1.2 widths across and 0.8 heights down.
        cardPaint.shader = RadialGradient(
            0f, 0f, 1f, intArrayOf(color(R.color.review_card_top), color(R.color.review_card_bottom)),
            floatArrayOf(0f, 0.7f), Shader.TileMode.CLAMP
        ).apply {
            setLocalMatrix(Matrix().apply {
                setScale(1.2f * w, 0.8f * max(h, 1))
                postTranslate(w / 2f, 0f)
            })
        }
    }

    /** Lays the card out for [width]: header, radar and counts, top to bottom. */
    private fun arrange(width: Int) {
        if (width == arrangedWidth || width <= 0) return
        arrangedWidth = width
        val w = width.toFloat()
        val pad = PAD_DP * dp
        val content = w - 2 * pad

        // Header: title and subtitle on the left, the ring on the right, centred on each other.
        val ring = RING_DP * dp
        val headerText = content - ring - 10f * dp
        fitSize(titlePaint, title, headerText, sp(24f), sp(18f))
        titleText = TextUtils.ellipsize(title, titlePaint, headerText, TextUtils.TruncateAt.END).toString()
        arrangeSubtitle(headerText)
        val titleMetrics = titlePaint.fontMetrics
        val metaMetrics = metaPaint.fontMetrics
        val titleHeight = titleMetrics.descent - titleMetrics.ascent
        val metaHeight = metaMetrics.descent - metaMetrics.ascent
        val textBlock = titleHeight + 3f * dp + metaLines.size * metaHeight
        val header = max(ring, textBlock)
        val top = PAD_TOP_DP * dp
        titleBaseline = top + (header - textBlock) / 2 - titleMetrics.ascent
        metaBaselines = FloatArray(metaLines.size) { n ->
            titleBaseline + titleMetrics.descent + 3f * dp - metaMetrics.ascent + n * metaHeight
        }
        ringCentre.set(w - pad - ring / 2, top + header / 2)
        val ringRadius = (RING_DP / 2 - RING_STROKE_DP / 2) * dp
        ringOval.set(ringCentre.x - ringRadius, ringCentre.y - ringRadius, ringCentre.x + ringRadius, ringCentre.y + ringRadius)
        ringArc.shader = LinearGradient(
            ringCentre.x - ring / 2, ringCentre.y - ring / 2, ringCentre.x + ring / 2, ringCentre.y + ring / 2,
            color(R.color.review_ring_start), color(R.color.review_ring_end), Shader.TileMode.CLAMP
        )
        fitSize(totalPaint, totalText, 2 * ringRadius - RING_STROKE_DP * dp - 4f * dp, sp(22f), sp(14f))
        val totalCap = DIGIT_HEIGHT * totalPaint.textSize
        val labelCap = CJK_HEIGHT * totalLabelPaint.textSize
        val ringBlock = totalCap + 4f * dp + labelCap
        totalBaseline = ringCentre.y - ringBlock / 2 + totalCap
        totalLabelBaseline = totalBaseline + 4f * dp + labelCap

        // Radar: as large as the labels at its sides leave room for, up to the draft's size.
        // The labels may reach into the card's side padding, down to LABEL_EDGE_DP from its edge.
        val gap = LABEL_GAP_DP * dp
        val span = w / 2 - LABEL_EDGE_DP * dp
        numberPaint.textSize = sp(19f)
        var nameSize = sp(13f)
        while (true) {
            namePaint.textSize = nameSize
            val digits = numberPaint.measureText("100")
            fun widest(vararg k: Int) = k.maxOf { max(namePaint.measureText(axisNames[it]), digits) }
            radius = min(
                (span - widest(1, 4)) / COS18 - gap,
                (span - widest(2, 3)) / COS54 - gap
            ).coerceAtMost(MAX_RADIUS_DP * dp)
            if (radius >= MIN_RADIUS_DP * dp || nameSize <= sp(10f)) break
            nameSize = max(sp(10f), nameSize - 0.5f * dp)
        }
        radius = radius.coerceAtLeast(MIN_RADIUS_DP * dp / 2)
        val nameMetrics = namePaint.fontMetrics
        val nameHeight = nameMetrics.descent - nameMetrics.ascent
        val numberCap = DIGIT_HEIGHT * numberPaint.textSize
        val labelBlock = nameHeight + 4f * dp + numberCap
        val radarTop = top + header + 8f * dp
        // The top label stands off the radar as in the draft, its number clear of a full score's dot.
        centre.set(w / 2, radarTop + labelBlock + TOP_LABEL_GAP_DP * dp + radius)
        val bottomLabels = centre.y + SIN54 * radius + 8f * dp
        for (k in 0 until 5) {
            val anchor = point(k, radius + gap)
            val blockTop = when (k) {
                0 -> radarTop
                1, 4 -> anchor.y - labelBlock / 2
                else -> bottomLabels
            }
            labelX[k] = anchor.x
            labelAlign[k] = when (k) {
                0 -> Paint.Align.CENTER
                1, 2 -> Paint.Align.LEFT
                else -> Paint.Align.RIGHT
            }
            nameBaselines[k] = blockTop - nameMetrics.ascent
            numberBaselines[k] = blockTop + nameHeight + 4f * dp + numberCap
        }
        for ((i, band) in bands.withIndex()) polygon(band, radius * (1f - i * 0.25f))
        axes.reset()
        for (k in 0 until 5) {
            val end = point(k, radius)
            axes.moveTo(centre.x, centre.y)
            axes.lineTo(end.x, end.y)
        }
        arrangeShape()

        // Counts: three equal chips, the labels shrunk alike in all three if one is too long. A
        // label still too long (English on a narrow phone) goes onto two lines at its last space.
        val chipGap = 10f * dp
        val chipPad = 12f * dp
        val chipWidth = (content - 2 * chipGap) / 3
        val chipTop = bottomLabels + labelBlock + 14f * dp
        val room = FloatArray(3) { i -> chipWidth - 2 * chipPad - chipNumberPaint.measureText(chipCounts[i]) - 6f * dp }
        var lines = chipLabels.map { listOf(it) }
        fun tooLong() = (0 until 3).any { i -> lines[i].any { chipLabelPaint.measureText(it) > room[i] } }
        fun shrinkTo(smallest: Float) {
            while (chipLabelPaint.textSize > smallest && tooLong()) {
                chipLabelPaint.textSize = max(smallest, chipLabelPaint.textSize - 0.5f * dp)
            }
        }
        chipLabelPaint.textSize = sp(13f)
        shrinkTo(sp(11f))
        if (tooLong()) {
            lines = chipLabels.mapIndexed { i, label ->
                val space = label.lastIndexOf(' ')
                if (chipLabelPaint.measureText(label) <= room[i] || space <= 0) listOf(label)
                else listOf(label.substring(0, space), label.substring(space + 1))
            }
            shrinkTo(sp(10f))
        }
        val numberMetrics = chipNumberPaint.fontMetrics
        val labelMetrics = chipLabelPaint.fontMetrics
        val labelLine = labelMetrics.descent - labelMetrics.ascent
        val chipHeight = 2 * 9f * dp + max(numberMetrics.descent - numberMetrics.ascent, lines.maxOf { it.size } * labelLine)
        chipBaseline = chipTop + chipHeight / 2 + DIGIT_HEIGHT * chipNumberPaint.textSize / 2
        chipLineStep = labelLine
        for (i in 0 until 3) {
            val left = pad + i * (chipWidth + chipGap)
            chipRects[i].set(left, chipTop, left + chipWidth, chipTop + chipHeight)
            chipTexts[i] = lines[i].map { TextUtils.ellipsize(it, chipLabelPaint, room[i], TextUtils.TruncateAt.END).toString() }
            // One line sits on the number's baseline, as in the draft; two are centred in the chip.
            chipLabelBaselines[i] = if (lines[i].size == 1) chipBaseline
            else chipTop + chipHeight / 2 - lines[i].size * labelLine / 2 - labelMetrics.ascent
        }
        arrangedHeight = (chipTop + chipHeight + PAD_BOTTOM_DP * dp).roundToInt()
    }

    /**
     * The subtitle in [width]: each of its lines (the first, and the names after a line break
     * when there are any) on one line from 12.5sp down to 11sp; then one more line, broken at a
     * " · " between its parts (English on a narrow phone, or large text), down to 10sp; then, at
     * 10sp, over as many lines as it takes (very large text on a narrow phone). Only a part too
     * long for a line of its own is cut short, so the result at the end stays in sight.
     */
    private fun arrangeSubtitle(width: Float) {
        val paragraphs = subtitle.split('\n')
        metaPaint.textSize = sp(12.5f)
        while (metaPaint.textSize > sp(11f) && paragraphs.any { metaPaint.measureText(it) > width }) {
            metaPaint.textSize = max(sp(11f), metaPaint.textSize - 0.5f * dp)
        }
        // As much on each line as fits, the rest on the next; each paragraph starts a line.
        fun wrap(): List<String> {
            val lines = mutableListOf<String>()
            for (paragraph in paragraphs) {
                val start = lines.size
                for (part in paragraph.split(SEPARATOR)) {
                    val joined = lines.takeIf { it.size > start }?.last()?.let { it + SEPARATOR + part }
                    if (joined != null && metaPaint.measureText(joined) <= width) lines[lines.size - 1] = joined
                    else lines += part
                }
            }
            return lines
        }
        var lines = wrap()
        while (metaPaint.textSize > sp(10f) && (lines.size > paragraphs.size + 1 || lines.any { metaPaint.measureText(it) > width })) {
            metaPaint.textSize = max(sp(10f), metaPaint.textSize - 0.5f * dp)
            lines = wrap()
        }
        metaLines = lines.map { TextUtils.ellipsize(it, metaPaint, width, TextUtils.TruncateAt.END).toString() }
    }

    /**
     * The scores' shape: the polygon through all five when every axis has a score. An axis
     * without one is left open, not bridged: a line from one neighbour to the other would
     * cross it well inside the radar, as if it had scored low. Each run of neighbouring axes
     * with scores is filled from the centre out and outlined along its outer edge alone; a
     * score with no neighbour scored is a spoke from the centre to its dot. The fill is lit
     * from the shape's own centre.
     */
    private fun arrangeShape() {
        area.reset()
        outline.reset()
        vertices.clear()
        val scores = card?.scores ?: return
        val points = (0 until 5).map { k ->
            scores[k]?.let { point(k, radius * (it.toFloat() / 100f).coerceIn(0f, 1f)) }
        }
        vertices += points.filterNotNull()
        if (vertices.size == 5) {
            for (path in listOf(area, outline)) {
                path.moveTo(vertices[0].x, vertices[0].y)
                for (v in vertices.drop(1)) path.lineTo(v.x, v.y)
                path.close()
            }
        } else {
            for (first in 0 until 5) {
                // A run starts at an axis with a score after one without.
                if (points[first] == null || points[(first + 4) % 5] != null) continue
                val run = generateSequence(first) { (it + 1) % 5 }.takeWhile { points[it] != null }.map { points[it]!! }.toList()
                if (run.size < 2) {
                    // Nothing on either side to fill to: a spoke from the centre, so the score
                    // still reads as a length, as the edges of a filled run do.
                    outline.moveTo(centre.x, centre.y)
                    outline.lineTo(run[0].x, run[0].y)
                    continue
                }
                area.moveTo(centre.x, centre.y)
                for (v in run) area.lineTo(v.x, v.y)
                area.close()
                outline.moveTo(run[0].x, run[0].y)
                for (v in run.drop(1)) outline.lineTo(v.x, v.y)
            }
        }
        if (area.isEmpty) return
        area.computeBounds(areaBounds, true)
        fillPaint.shader = RadialGradient(
            0f, 0f, 1f, intArrayOf(color(R.color.review_fill_centre), color(R.color.review_fill_edge)),
            null, Shader.TileMode.CLAMP
        ).apply {
            setLocalMatrix(Matrix().apply {
                setScale(0.6f * max(areaBounds.width(), dp), 0.6f * max(areaBounds.height(), dp))
                postTranslate(areaBounds.centerX(), areaBounds.centerY())
            })
        }
    }

    private fun point(k: Int, r: Float): PointF {
        val angle = -PI / 2 + k * 2 * PI / 5
        return PointF(centre.x + r * cos(angle).toFloat(), centre.y + r * sin(angle).toFloat())
    }

    private fun polygon(path: Path, r: Float) {
        path.reset()
        for (k in 0 until 5) {
            val p = point(k, r)
            if (k == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
    }

    /** The largest size from [largest] down to [smallest] at which [text] fits [width]. */
    private fun fitSize(paint: TextPaint, text: String, width: Float, largest: Float, smallest: Float) {
        paint.textSize = largest
        while (paint.textSize > smallest && paint.measureText(text) > width) {
            paint.textSize = max(smallest, paint.textSize - 0.5f * dp)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val corner = CORNER_DP * dp
        canvas.drawRoundRect(cardRect, corner, corner, cardPaint)

        canvas.drawText(titleText, PAD_DP * dp, titleBaseline, titlePaint)
        for ((n, line) in metaLines.withIndex()) canvas.drawText(line, PAD_DP * dp, metaBaselines[n], metaPaint)
        canvas.drawCircle(ringCentre.x, ringCentre.y, ringOval.width() / 2, ringTrack)
        card?.total?.let { total ->
            val sweep = (360f * total.toFloat() / 100f).coerceIn(0f, 360f)
            if (sweep > 0f) canvas.drawArc(ringOval, -90f, sweep, false, ringArc)
        }
        canvas.drawText(totalText, ringCentre.x, totalBaseline, totalPaint)
        canvas.drawText(totalLabel, ringCentre.x, totalLabelBaseline, totalLabelPaint)

        for ((i, band) in bands.withIndex()) canvas.drawPath(band, bandPaints[i % 2])
        canvas.drawPath(bands[0], edgePaint)
        canvas.drawPath(axes, axisPaint)
        if (!outline.isEmpty) {
            // The glow outside the shape only: inside, the body stands for the draft's blur, and
            // the glow's inner half on top of it would darken a band along the edge.
            canvas.save()
            if (Build.VERSION.SDK_INT >= 26) {
                canvas.clipOutPath(area)
            } else {
                @Suppress("DEPRECATION")
                canvas.clipPath(area, Region.Op.DIFFERENCE)
            }
            for (width in GLOW_WIDTHS_DP) {
                glowPaint.strokeWidth = width * dp
                canvas.drawPath(outline, glowPaint)
            }
            canvas.restore()
            canvas.drawPath(area, bodyPaint)
            canvas.drawPath(area, fillPaint)
            canvas.drawPath(outline, shapeStroke)
        }
        for (v in vertices) {
            canvas.drawCircle(v.x, v.y, DOT_DP * dp, dotPaint)
            canvas.drawCircle(v.x, v.y, DOT_DP * dp, dotEdge)
        }
        for (k in 0 until 5) {
            namePaint.textAlign = labelAlign[k] ?: Paint.Align.CENTER
            numberPaint.textAlign = namePaint.textAlign
            numberPaint.color = if (numberTexts[k] == DASH || borrowed[k]) nameColor else numberColor
            canvas.drawText(axisNames[k], labelX[k], nameBaselines[k], namePaint)
            canvas.drawText(numberTexts[k], labelX[k], numberBaselines[k], numberPaint)
        }

        val chipCorner = 14f * dp
        for (i in 0 until 3) {
            val rect = chipRects[i]
            canvas.drawRoundRect(rect, chipCorner, chipCorner, chipPaint)
            for ((n, line) in chipTexts[i].withIndex()) {
                canvas.drawText(line, rect.left + 12f * dp, chipLabelBaselines[i] + n * chipLineStep, chipLabelPaint)
            }
            chipNumberPaint.color = chipNumberColors[i]
            canvas.drawText(chipCounts[i], rect.right - 12f * dp, chipBaseline, chipNumberPaint)
        }
    }

    companion object {
        private const val DASH = "—"
        /** Between the parts of the subtitle, as MainActivity.reviewCardSubtitle joins them. */
        private const val SEPARATOR = " · "
        private const val MAX_WIDTH_DP = 420f
        private const val PAD_DP = 20f
        private const val PAD_TOP_DP = 20f
        private const val PAD_BOTTOM_DP = 18f
        private const val CORNER_DP = 28f
        private const val RING_DP = 78f
        private const val RING_STROKE_DP = 6f
        private const val MAX_RADIUS_DP = 112f
        private const val MIN_RADIUS_DP = 72f
        /** From a vertex out to where its label is anchored. */
        private const val LABEL_GAP_DP = 24f
        /** From the top label's number down to the radar's top corner. */
        private const val TOP_LABEL_GAP_DP = 20f
        private const val LABEL_EDGE_DP = 12f
        private const val DOT_DP = 4.2f
        private val GLOW_WIDTHS_DP = floatArrayOf(14f, 9f, 5f)
        /** Height of a digit, and of a Chinese character, as a share of the text size. */
        private const val DIGIT_HEIGHT = 0.72f
        private const val CJK_HEIGHT = 0.88f
        private val COS18 = cos(PI / 10).toFloat()
        private val COS54 = cos(3 * PI / 10).toFloat()
        private val SIN54 = sin(3 * PI / 10).toFloat()
    }
}

package com.yingwang.chinesechess.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.yingwang.chinesechess.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The sheet every list of the app opens in, as the owner chose for her apps' menus (乙 · 圆角卡片,
 * no dots, no icons): it rises from the bottom over a dim, a paper panel with rounded top corners,
 * a grip and its title in the Kai of the pieces (Jade Chess Kai, which carries every title's
 * characters), and one rounded card for each item, its name on the left and, when it has one, its
 * value on the right in jade. A chosen item is its whole card filled with jade, in white.
 *
 * A tap on the dim, Back, or the grip and title pulled down close it, as a cancel. An [action]
 * card closes it and then does what it is for. The level picker adds a switch with a small ? that
 * opens a note ([toggle]) and a pair of buttons ([buttons]). The colours are the sheet_* tokens,
 * so it follows the day and night palettes; the sizes are in sp, so it follows the font size, and
 * a list taller than the screen scrolls between the title and the buttons.
 *
 * It is a dialog over the whole window, drawn edge to edge: the panel goes down to the bottom of
 * the screen, its last card clear of the navigation bar, and no wider than [MAX_WIDTH_DP] on an
 * unfolded phone.
 */
class ChessSheet(owner: Context, title: CharSequence) : Dialog(owner, R.style.ChessSheetDialog) {

    private val dp = context.resources.displayMetrics.density
    private fun px(value: Float) = (value * dp).roundToInt()
    private fun color(id: Int) = ContextCompat.getColor(context, id)

    private val root = FrameLayout(context)
    private val scrim = View(context)
    /** The room the panel has: the screen less the status bar and a gap under it. */
    private val holder = FrameLayout(context)
    private val panel = Panel(context, px(MAX_WIDTH_DP))
    private val header = LinearLayout(context)
    private val list = LinearLayout(context)
    private val scroller = ScrollView(context)
    private val footer = LinearLayout(context)

    /** The note of the ? on screen ([showHelp]), and the layer under it whose tap closes it. */
    private var bubble: View? = null
    private var catcher: View? = null
    private var entered = false
    private var leaving = false
    private var removed = false

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        // The window's title, which a screen reader announces as the sheet opens.
        setTitle(title)

        scrim.setBackgroundColor(color(R.color.sheet_scrim))
        // Only a way to close it, as Back is; not an item for a screen reader.
        scrim.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        scrim.setOnClickListener { cancel() }
        root.addView(scrim, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        val corner = px(CORNER_DP).toFloat()
        panel.orientation = LinearLayout.VERTICAL
        panel.background = GradientDrawable().apply {
            setColor(color(R.color.sheet_bg))
            cornerRadii = floatArrayOf(corner, corner, corner, corner, 0f, 0f, 0f, 0f)
        }
        // A tap on the panel between its cards is not one on the dim: it keeps the sheet open.
        panel.isClickable = true
        panel.setPadding(px(14f), px(8f), px(14f), px(BOTTOM_PADDING_DP))

        header.orientation = LinearLayout.VERTICAL
        header.addView(View(context).apply {
            background = GradientDrawable().apply {
                setColor(color(R.color.sheet_grip))
                cornerRadius = px(2f).toFloat()
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(px(36f), px(4f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = px(10f)
        })
        header.addView(TextView(context).apply {
            text = title
            typeface = ResourcesCompat.getFont(context, R.font.jade_chess_kai) ?: Typeface.SERIF
            textSize = 20f
            setTextColor(color(R.color.sheet_title))
            // Chinese is spaced out a little, as in the design; English is not.
            letterSpacing = if (title.isNotEmpty() && title[0].code >= 0x2E80) 0.04f else 0f
            includeFontPadding = false
            ViewCompat.setAccessibilityHeading(this, true)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = px(6f)
            marginEnd = px(6f)
            bottomMargin = px(12f)
        })
        dragToClose(header)
        panel.addView(header, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        list.orientation = LinearLayout.VERTICAL
        scroller.addView(list, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Its own height, unless the panel has no room for it: then it gives way and scrolls, and
        // the title and the buttons keep theirs (LinearLayout takes the shortfall from the weight).
        panel.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        footer.orientation = LinearLayout.VERTICAL
        panel.addView(footer, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        holder.addView(panel, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ))
        root.addView(holder, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            holder.setPadding(bars.left, bars.top + px(TOP_GAP_DP), bars.right, 0)
            panel.setPadding(panel.paddingLeft, panel.paddingTop, panel.paddingRight, px(BOTTOM_PADDING_DP) + bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val window = window ?: return
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        // Behind the system bars, as the game is: the dim covers the status bar and the panel goes
        // down under the navigation bar (its padding keeps the cards clear of it).
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val light = context.resources.getBoolean(R.bool.chess_light_system_bars)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        // Before Android 8 the navigation bar's buttons cannot be drawn dark: on the light panel
        // they keep a dark ground, as the game's own window does (enableEdgeToEdge).
        @Suppress("DEPRECATION")
        window.navigationBarColor = if (light && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) OLD_NAVIGATION_SCRIM else Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            @Suppress("DEPRECATION")
            window.isStatusBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    override fun onStart() {
        super.onStart()
        if (entered) return
        entered = true
        // Rises once laid out, from just below the screen; the dim comes up with it.
        scrim.alpha = 0f
        panel.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                panel.viewTreeObserver.removeOnPreDrawListener(this)
                panel.translationY = panel.height.toFloat()
                panel.animate().translationY(0f).setDuration(ENTER_MS).setInterpolator(DecelerateInterpolator(2f))
                    .setListener(null).start()
                scrim.animate().alpha(1f).setDuration(ENTER_MS).setListener(null).start()
                return true
            }
        })
    }

    /** Slides the panel down and the dim away, then closes; at once if it is not on screen. */
    override fun dismiss() {
        if (leaving) return
        if (!isShowing || !panel.isAttachedToWindow || panel.height == 0 || ownerActivity?.isFinishing == true) {
            remove()
            return
        }
        leaving = true
        hideHelp()
        scrim.animate().alpha(0f).setDuration(EXIT_MS).setListener(null).start()
        panel.animate().translationY(panel.height.toFloat()).setDuration(EXIT_MS)
            .setInterpolator(AccelerateInterpolator(1.5f))
            .setListener(object : AnimatorListenerAdapter() {
                // Also after a cancel (Animator calls both), so the sheet is never left open.
                override fun onAnimationEnd(animation: Animator) {
                    panel.animate().setListener(null)
                    remove()
                }
            }).start()
    }

    private fun remove() {
        if (removed) return
        removed = true
        super.dismiss()
    }

    /** Back closes the note of the ? first, then the sheet. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (bubble != null) hideHelp() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /**
     * Adds a card: [name] on the left, [value] on the right (in jade, or muted for a [quiet] one,
     * the levels' notes), [note] in a smaller line under the name.
     */
    fun card(name: CharSequence, value: CharSequence? = null, note: CharSequence? = null, quiet: Boolean = false): SheetCard {
        val card = SheetCard(context, name, value, note, quiet)
        list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = px(if (quiet) 6f else 7f)
        })
        return card
    }

    /**
     * Adds a card that closes the sheet and then does [action]; once, however quickly it is
     * tapped again while the sheet slides away.
     */
    fun action(name: CharSequence, value: CharSequence? = null, note: CharSequence? = null, action: () -> Unit): SheetCard =
        card(name, value, note).apply {
            setOnClickListener {
                if (leaving || removed) return@setOnClickListener
                dismiss()
                action()
            }
        }

    /**
     * Adds a card that only tells: [name] and its [value], not to be tapped; a screen reader
     * reads the two together.
     */
    fun info(name: CharSequence, value: CharSequence?): SheetCard =
        card(name, value).apply {
            isClickable = false
            isFocusable = false
            ViewCompat.setScreenReaderFocusable(this, true)
        }

    /** Scrolls the list, when it is taller than its room, so that [card] is in sight. */
    fun reveal(card: View) {
        scroller.post {
            val top = card.top - px(12f)
            val bottom = card.bottom + px(12f)
            when {
                top < scroller.scrollY -> scroller.scrollTo(0, max(0, top))
                bottom > scroller.scrollY + scroller.height -> scroller.scrollTo(0, bottom - scroller.height)
            }
        }
    }

    /**
     * Adds, under the list, a card with [name], a small ? after it that opens [help] in a bubble
     * (read out as [helpLabel]), and a switch that starts [checked]; a tap anywhere else on the
     * card turns the switch. Returns the switch, to be read when the sheet is confirmed.
     */
    fun toggle(name: CharSequence, checked: Boolean, help: CharSequence, helpLabel: CharSequence): SheetSwitch {
        val switch = SheetSwitch(context).apply { isChecked = checked }
        val mark = TextView(context).apply {
            text = "?"
            textSize = 11f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(color(R.color.sheet_help_text))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(max(1, (1.2f * dp).roundToInt()), color(R.color.sheet_help_stroke))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        // The mark is small; what takes its tap is the height of the card and wider than the mark.
        val markSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f, context.resources.displayMetrics).roundToInt()
        val markTarget = FrameLayout(context).apply {
            addView(mark, FrameLayout.LayoutParams(markSize, markSize, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = px(6f)
            })
            isClickable = true
            isFocusable = true
            contentDescription = helpLabel
            setOnClickListener { showHelp(mark, help) }
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            minimumHeight = px(CARD_HEIGHT_DP)
            setPadding(px(16f), 0, px(16f), 0)
            background = cardGround(context, filled = false)
            isClickable = true
            isFocusable = true
            setOnClickListener { switch.toggle() }
            addView(TextView(context).apply {
                text = name
                textSize = NAME_SP
                setTextColor(color(R.color.sheet_name))
                setPadding(0, px(8f), 0, px(8f))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(markTarget, LinearLayout.LayoutParams(markSize + px(26f), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(switch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Read out as the switch it holds, which is not read out again on its own.
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Switch::class.java.name
                    info.isCheckable = true
                    @Suppress("DEPRECATION")
                    info.isChecked = switch.isChecked
                }
            }
        }
        switch.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        footer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(6f)
        })
        return switch
    }

    /**
     * Adds the buttons at the bottom: [ghost], a pale pill, and [confirm], a jade one that closes
     * the sheet and then does [onConfirm]. The pale one cancels the sheet as Back would, or, given
     * [onGhost], closes it and does that.
     */
    fun buttons(ghost: CharSequence, confirm: CharSequence, onGhost: (() -> Unit)? = null, onConfirm: () -> Unit) {
        fun pill(text: CharSequence, ground: GradientDrawable, textColor: Int, bold: Boolean) = TextView(context).apply {
            this.text = text
            textSize = NAME_SP
            gravity = Gravity.CENTER
            maxLines = 1
            minHeight = px(44f)
            setPadding(px(8f), px(8f), px(8f), px(8f))
            setTextColor(textColor)
            if (bold) typeface = semiBold()
            ground.cornerRadius = px(22f).toFloat()
            background = RippleDrawable(ColorStateList.valueOf(color(R.color.sheet_card_ripple)), ground, null)
            isClickable = true
            isFocusable = true
        }
        val pale = pill(ghost, GradientDrawable().apply { setColor(color(R.color.sheet_ghost)) },
            color(R.color.sheet_ghost_text), bold = false)
        pale.setOnClickListener {
            if (leaving || removed) return@setOnClickListener
            if (onGhost == null) cancel()
            else {
                dismiss()
                onGhost()
            }
        }
        val go = pill(confirm, GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(color(R.color.sheet_go_start), color(R.color.sheet_go_end))), color(R.color.sheet_on_go), bold = true)
        go.setOnClickListener {
            if (leaving || removed) return@setOnClickListener
            dismiss()
            onConfirm()
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            addView(pale, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = px(5f) })
            addView(go, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = px(5f) })
        }
        footer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(18f)
        })
    }

    /**
     * The note of the ?: a dark bubble above [anchor], across most of the panel, its point at the
     * mark. A tap anywhere, or Back, closes it; the tap does nothing else.
     */
    private fun showHelp(anchor: View, text: CharSequence) {
        if (bubble != null) {
            hideHelp()
            return
        }
        val arrow = px(6f).toFloat()
        val ground = BubbleDrawable(color(R.color.sheet_bubble), px(12f).toFloat(), arrow)
        val view = TextView(context).apply {
            this.text = text
            textSize = 12.5f
            setLineSpacing(0f, 1.25f)
            setTextColor(color(R.color.sheet_bubble_text))
            background = ground
            setPadding(px(12f), px(10f), px(12f), px(10f) + arrow.roundToInt())
            setOnClickListener { hideHelp() }
        }
        val width = min(panel.width - px(32f), px(BUBBLE_MAX_WIDTH_DP))
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val origin = IntArray(2).also { root.getLocationInWindow(it) }
        val at = IntArray(2).also { anchor.getLocationInWindow(it) }
        val panelAt = IntArray(2).also { panel.getLocationInWindow(it) }
        val left = panelAt[0] - origin[0] + (panel.width - width) / 2
        val top = max(0, at[1] - origin[1] - view.measuredHeight - px(4f))
        ground.arrowX = at[0] - origin[0] + anchor.width / 2f - left
        val layer = View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnClickListener { hideHelp() }
        }
        root.addView(layer, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        root.addView(view, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = left
            topMargin = top
        })
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(HELP_FADE_MS).start()
        bubble = view
        catcher = layer
        view.post { view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
    }

    private fun hideHelp() {
        bubble?.let { root.removeView(it) }
        catcher?.let { root.removeView(it) }
        bubble = null
        catcher = null
    }

    /**
     * The grip and the title pull the panel down; let go past a quarter of its height, or with a
     * flick, it closes as a cancel, otherwise it goes back up.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun dragToClose(handle: View) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var startY = 0f
        var dragging = false
        var tracker: VelocityTracker? = null
        handle.setOnTouchListener { _, event ->
            if (leaving) return@setOnTouchListener false
            // On the screen's coordinates: the handle moves with the finger.
            val onScreen = MotionEvent.obtain(event).apply { setLocation(event.rawX, event.rawY) }
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                startY = event.rawY
                dragging = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
            }
            tracker?.addMovement(onScreen)
            onScreen.recycle()
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val pulled = event.rawY - startY
                    if (!dragging && pulled > slop) {
                        dragging = true
                        panel.animate().cancel()
                        scrim.animate().cancel()
                    }
                    if (dragging) {
                        val y = max(0f, pulled - slop)
                        panel.translationY = y
                        scrim.alpha = 1f - min(1f, y / max(1, panel.height))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val velocity = tracker?.let {
                        it.computeCurrentVelocity(1000)
                        it.yVelocity
                    } ?: 0f
                    tracker?.recycle()
                    tracker = null
                    if (dragging) {
                        val far = panel.translationY > panel.height / 4f || velocity > FLING_DP_PER_S * dp
                        if (event.actionMasked == MotionEvent.ACTION_UP && far) cancel()
                        else {
                            panel.animate().translationY(0f).setDuration(EXIT_MS).setInterpolator(DecelerateInterpolator())
                                .setListener(null).start()
                            scrim.animate().alpha(1f).setDuration(EXIT_MS).setListener(null).start()
                        }
                    }
                    dragging = false
                }
            }
            true
        }
    }

    /** At most this wide: on an unfolded phone or a tablet it stays the shape of a phone's sheet. */
    private class Panel(context: Context, private val widest: Int) : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            super.onMeasure(
                if (width > widest) MeasureSpec.makeMeasureSpec(widest, MeasureSpec.EXACTLY) else widthMeasureSpec,
                heightMeasureSpec
            )
        }
    }

    /** A rounded body with a point under it at [arrowX], for the note of the ?. */
    private class BubbleDrawable(color: Int, private val radius: Float, private val arrow: Float) : Drawable() {
        var arrowX = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        private val path = Path()
        private val body = RectF()

        override fun draw(canvas: Canvas) {
            val b = bounds
            body.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom - arrow)
            path.reset()
            path.addRoundRect(body, radius, radius, Path.Direction.CW)
            val x = b.left + arrowX.coerceIn(radius + arrow, max(radius + arrow, b.width() - radius - arrow))
            path.moveTo(x - arrow, body.bottom - 1f)
            path.lineTo(x, body.bottom + arrow)
            path.lineTo(x + arrow, body.bottom - 1f)
            path.close()
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val MAX_WIDTH_DP = 560f
        private const val CORNER_DP = 22f
        /** The least the panel leaves of the screen above it, under the status bar. */
        private const val TOP_GAP_DP = 32f
        private const val BOTTOM_PADDING_DP = 16f
        private const val BUBBLE_MAX_WIDTH_DP = 400f
        internal const val CARD_HEIGHT_DP = 46f
        internal const val QUIET_CARD_HEIGHT_DP = 44f
        internal const val NAME_SP = 15f
        private const val ENTER_MS = 260L
        private const val EXIT_MS = 180L
        private const val HELP_FADE_MS = 150L
        private const val FLING_DP_PER_S = 900f
        /** The dark ground the navigation bar keeps under a light sheet before Android 8. */
        private const val OLD_NAVIGATION_SCRIM = 0x801B1B1B.toInt()

        /** A semi-bold sans, as the chosen card's name and the jade button are set. */
        internal fun semiBold(): Typeface =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Typeface.create(Typeface.SANS_SERIF, 600, false)
            else Typeface.DEFAULT_BOLD

        /** A card's ground: white paper, or [filled] with jade for a chosen one; with its ripple. */
        internal fun cardGround(context: Context, filled: Boolean): Drawable {
            val radius = CARD_CORNER_DP * context.resources.displayMetrics.density
            val shape = if (filled) GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(ContextCompat.getColor(context, R.color.sheet_chosen_start), ContextCompat.getColor(context, R.color.sheet_chosen_end))
            ) else GradientDrawable().apply { setColor(ContextCompat.getColor(context, R.color.sheet_card)) }
            shape.cornerRadius = radius
            val ripple = if (filled) ColorUtils.setAlphaComponent(ContextCompat.getColor(context, R.color.sheet_on_chosen), 0x40)
            else ContextCompat.getColor(context, R.color.sheet_card_ripple)
            return RippleDrawable(ColorStateList.valueOf(ripple), shape, null)
        }

        private const val CARD_CORNER_DP = 14f
    }
}

/**
 * One item of a [ChessSheet]: a rounded card with the name on the left (and a smaller line under
 * it), the value on the right. [setChosen] fills it with jade and sets its words in white.
 */
class SheetCard internal constructor(
    context: Context,
    name: CharSequence,
    value: CharSequence?,
    note: CharSequence?,
    quiet: Boolean
) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private fun px(value: Float) = (value * dp).roundToInt()
    private fun color(id: Int) = ContextCompat.getColor(context, id)

    private val nameView = TextView(context)
    private val noteView: TextView? = note?.let { TextView(context) }
    private val valueView: TextView? = value?.let { TextView(context) }
    private val nameColor = color(R.color.sheet_name)
    private val valueColor = color(if (quiet) R.color.sheet_note else R.color.sheet_value)
    private val noteColor = color(R.color.sheet_note)
    private val onChosen = color(R.color.sheet_on_chosen)
    private val onChosenNote = color(R.color.sheet_on_chosen_note)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        minimumHeight = px(if (quiet) ChessSheet.QUIET_CARD_HEIGHT_DP else ChessSheet.CARD_HEIGHT_DP)
        setPadding(px(16f), px(8f), px(16f), px(8f))
        isClickable = true
        isFocusable = true

        val column = LinearLayout(context).apply { orientation = VERTICAL }
        nameView.text = name
        nameView.textSize = ChessSheet.NAME_SP
        column.addView(nameView)
        noteView?.let {
            it.text = note
            it.textSize = 12f
            column.addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = px(2f) })
        }
        addView(column, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        valueView?.let {
            it.text = value
            it.textSize = if (quiet) 12.5f else 13f
            it.gravity = Gravity.END
            // The name keeps at least half the card, however long the value and the font.
            it.maxWidth = (min(resources.displayMetrics.widthPixels.toFloat(), 560f * dp) / 2).roundToInt()
            addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = px(12f) })
        }
        setChosen(false)
    }

    /** Filled with jade, its words in white, or plain; read out as selected when [chosen]. */
    fun setChosen(chosen: Boolean) {
        isSelected = chosen
        background = ChessSheet.cardGround(context, chosen)
        elevation = if (chosen) 2f * dp else 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) outlineSpotShadowColor = color(R.color.sheet_chosen_end)
        nameView.setTextColor(if (chosen) onChosen else nameColor)
        nameView.typeface = if (chosen) ChessSheet.semiBold() else Typeface.DEFAULT
        valueView?.setTextColor(if (chosen) onChosenNote else valueColor)
        noteView?.setTextColor(if (chosen) onChosenNote else noteColor)
    }
}

/**
 * The switch of a sheet's card, drawn as in the design: a rounded track 40 by 24 with a white
 * thumb, pale when off and jade when on, the thumb sliding across when it turns. A screen reader
 * reads it as a switch.
 */
class SheetSwitch internal constructor(context: Context) : CompoundButton(context) {

    private val dp = resources.displayMetrics.density
    /** Where the thumb is: 0 off, 1 on, between while it slides. Set by setChecked, also from the constructor. */
    private var position = 0f
    private var slide: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()
    private val offColor = ContextCompat.getColor(context, R.color.sheet_switch_off)
    private val onColor = ContextCompat.getColor(context, R.color.sheet_switch_on)
    private val thumbColor = ContextCompat.getColor(context, R.color.sheet_switch_thumb)

    init {
        buttonDrawable = null
        background = null
        position = if (isChecked) 1f else 0f
    }

    // Called by CompoundButton's constructor too, before this class's fields are set: it uses
    // only the position (a number) and the animator (null then).
    override fun setChecked(checked: Boolean) {
        val changed = checked != isChecked
        super.setChecked(checked)
        val target = if (checked) 1f else 0f
        slide?.cancel()
        if (changed && isAttachedToWindow && isLaidOut) {
            slide = ValueAnimator.ofFloat(position, target).apply {
                duration = 160L
                addUpdateListener {
                    position = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            position = target
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // The text view under it lays out its (empty) text, then the switch takes its own size.
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(
            resolveSize((TRACK_WIDTH_DP * dp).roundToInt(), widthMeasureSpec),
            resolveSize((TRACK_HEIGHT_DP * dp).roundToInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val trackWidth = TRACK_WIDTH_DP * dp
        val trackHeight = TRACK_HEIGHT_DP * dp
        track.set((width - trackWidth) / 2, (height - trackHeight) / 2, (width + trackWidth) / 2, (height + trackHeight) / 2)
        paint.color = ColorUtils.blendARGB(offColor, onColor, position)
        canvas.drawRoundRect(track, trackHeight / 2, trackHeight / 2, paint)
        val inset = 3f * dp
        val radius = trackHeight / 2 - inset
        val travel = trackWidth - 2 * (inset + radius)
        paint.color = thumbColor
        canvas.drawCircle(track.left + inset + radius + travel * position, track.centerY(), radius, paint)
    }

    override fun getAccessibilityClassName(): CharSequence = android.widget.Switch::class.java.name

    private companion object {
        const val TRACK_WIDTH_DP = 40f
        const val TRACK_HEIGHT_DP = 24f
    }
}

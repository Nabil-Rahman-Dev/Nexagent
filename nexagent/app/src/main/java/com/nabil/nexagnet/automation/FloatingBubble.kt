package com.nabil.nexagnet.automation

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** The small always-on-top orb that represents the agent once the full app UI is closed. */
private class OrbView(context: Context) : View(context) {
    var state: AgentActivityState = AgentActivityState.IDLE
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    private fun accent(): Int = when (state) {
        AgentActivityState.IDLE -> Color.parseColor("#00B8D4")
        AgentActivityState.LISTENING -> Color.parseColor("#00E676")
        AgentActivityState.THINKING -> Color.parseColor("#B388FF")
        AgentActivityState.SPEAKING -> Color.parseColor("#40C4FF")
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f
        val core = r * 0.62f
        val color = accent()

        // outer glow / pulse
        val pulse = when (state) {
            AgentActivityState.IDLE -> 0.04f * kotlin.math.sin(phase * 2 * Math.PI).toFloat()
            AgentActivityState.LISTENING -> 0.18f * phase
            AgentActivityState.SPEAKING -> 0.10f * kotlin.math.sin(phase * 4 * Math.PI).toFloat()
            AgentActivityState.THINKING -> 0f
        }
        paint.shader = null
        paint.color = color
        paint.alpha = if (state == AgentActivityState.LISTENING) ((1f - phase) * 110).toInt() else 50
        canvas.drawCircle(cx, cy, core + r * (0.22f + pulse), paint)

        // core orb
        paint.alpha = 255
        paint.shader = RadialGradient(
            cx - core * 0.3f, cy - core * 0.3f, core * 1.3f,
            intArrayOf(Color.WHITE, color, Color.parseColor("#0A1F2E")),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, core, paint)
        paint.shader = null

        // thinking spinner arc
        if (state == AgentActivityState.THINKING) {
            ringPaint.color = Color.WHITE
            ringPaint.strokeWidth = r * 0.11f
            val rect = RectF(cx - core - r * 0.1f, cy - core - r * 0.1f, cx + core + r * 0.1f, cy + core + r * 0.1f)
            canvas.drawArc(rect, phase * 360f, 100f, false, ringPaint)
        }
    }
}

class FloatingBubbleController(
    private val context: Context,
    private val onTap: () -> Unit,
    private val onLongPress: () -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("nexagent_bubble", Context.MODE_PRIVATE)

    private var root: LinearLayout? = null
    private var orb: OrbView? = null
    private var label: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private val hideLabel = Runnable { label?.visibility = View.GONE }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    val isShowing: Boolean get() = root != null

    fun show() {
        if (root != null) return
        if (!Settings.canDrawOverlays(context)) return

        val orbView = OrbView(context)
        val labelView = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxWidth = dp(240)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6101820"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#4400E5FF"))
            }
            visibility = View.GONE
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(orbView, LinearLayout.LayoutParams(dp(58), dp(58)))
            addView(
                labelView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            )
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", dp(8))
            y = prefs.getInt("y", dp(220))
        }

        attachTouch(container, lp)
        runCatching { wm.addView(container, lp) }.onFailure { return }
        root = container
        orb = orbView
        label = labelView
        params = lp
    }

    private fun attachTouch(view: View, lp: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var downTime = 0L
        var moved = false
        view.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY
                    startX = lp.x; startY = lp.y
                    downTime = System.currentTimeMillis()
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    if (moved) {
                        lp.x = (startX + dx).toInt().coerceAtLeast(0)
                        lp.y = (startY + dy).toInt().coerceAtLeast(0)
                        runCatching { wm.updateViewLayout(view, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                    } else if (System.currentTimeMillis() - downTime > 600L) {
                        onLongPress()
                    } else {
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }
    }

    fun setState(state: AgentActivityState) {
        handler.post { orb?.state = state }
    }

    fun showText(text: String, durationMs: Long = 7000L) {
        handler.post {
            val l = label ?: return@post
            l.text = text.take(280)
            l.visibility = View.VISIBLE
            handler.removeCallbacks(hideLabel)
            handler.postDelayed(hideLabel, durationMs)
        }
    }

    fun hide() {
        handler.post {
            handler.removeCallbacks(hideLabel)
            root?.let { runCatching { wm.removeView(it) } }
            root = null
            orb = null
            label = null
            params = null
        }
    }
}

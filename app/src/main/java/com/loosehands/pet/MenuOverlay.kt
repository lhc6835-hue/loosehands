package com.loosehands.pet

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.loosehands.pet.engine.Sprites
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 화면 가장자리에 붙어 있는 작은 메뉴 버튼. 누르면 옆에 메뉴가 펼쳐져요(공 꺼내기, 영화관 모드 등).
 * 버튼은 잡고 끌어서 위아래로 옮길 수 있고, 놓으면 가까운 쪽 벽에 착 붙어요.
 */
class MenuOverlay(
    private val ctx: Context,
    private val wm: WindowManager,
    private val prefs: Prefs,
    /** 메뉴를 열 때마다 지금 상태에 맞는 항목을 받아요 */
    private val items: () -> List<Item>,
) {
    class Item(val label: String, val danger: Boolean = false, val action: () -> Unit)

    private val dp = ctx.resources.displayMetrics.density
    private val size = (38 * dp).roundToInt()
    private val edge = (3 * dp).roundToInt()

    private var handle: HandleView? = null
    private val hp = params(size, size)
    private var panel: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    /** 메뉴 바깥을 눌러 닫은 시각. 그 터치가 버튼이었으면 다시 열지 않으려고요 */
    private var closedAt = 0L
    private var snap: ValueAnimator? = null

    private var screenW = 0
    private var top = 0
    private var bottom = 0
    /** 영화관 모드: 흐릿하게(그래도 누를 수 있어요) */
    private var dim = false
    /** 다른 앱에서 타이핑 중: 아예 숨겨요 */
    private var hidden = false

    private val ink = 0xFF3B2A22.toInt()
    private val soft = 0xFF8A6F62.toInt()

    val isShowing get() = handle != null

    fun setBounds(width: Int, topY: Int, bottomY: Int) {
        screenW = width
        top = topY
        bottom = bottomY
        if (handle != null) {
            placeHandle(animate = false)
            closePanel()
        }
    }

    fun show() {
        if (handle != null) return
        val v = HandleView(ctx)
        handle = v
        placeHandle(animate = false, update = false)
        applyLook(update = false)
        try {
            wm.addView(v, hp)
        } catch (_: Exception) {
            handle = null
        }
    }

    fun remove() {
        closePanel()
        snap?.cancel()
        handle?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        handle = null
    }

    fun setDim(on: Boolean) {
        if (dim == on) return
        dim = on
        applyLook(update = true)
    }

    fun setHidden(on: Boolean) {
        if (hidden == on) return
        hidden = on
        if (on) closePanel()
        applyLook(update = true)
    }

    private fun applyLook(update: Boolean) {
        hp.alpha = when {
            hidden -> 0f
            dim -> 0.45f
            else -> 0.95f
        }
        hp.flags = if (hidden) hp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else hp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (update) handle?.let { try { wm.updateViewLayout(it, hp) } catch (_: Exception) {} }
    }

    private fun params(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun sideX(left: Boolean) = if (left) edge else screenW - size - edge

    private fun placeHandle(animate: Boolean, update: Boolean = true) {
        val left = prefs.menuLeft
        val span = (bottom - top - size).coerceAtLeast(1)
        hp.y = top + (prefs.menuY * span).roundToInt()
        val tx = sideX(left)
        snap?.cancel()
        if (!animate || handle == null) {
            hp.x = tx
            if (update) handle?.let { try { wm.updateViewLayout(it, hp) } catch (_: Exception) {} }
            return
        }
        snap = ValueAnimator.ofInt(hp.x, tx).apply {
            duration = 180
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                hp.x = it.animatedValue as Int
                handle?.let { h -> try { wm.updateViewLayout(h, hp) } catch (_: Exception) {} }
            }
            start()
        }
    }

    // ── 메뉴 ────────────────────────────────────────────

    /** 버튼을 누른 순간 메뉴가 열려 있었는지(바깥 터치로 먼저 닫혔어도 열려 있던 걸로 쳐요) */
    private fun wasOpenAtDown() = panel != null || SystemClock.uptimeMillis() - closedAt < 250

    private fun togglePanel(wasOpen: Boolean) {
        if (wasOpen) closePanel() else openPanel()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun openPanel() {
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), px(8), px(6), px(6))
            background = GradientDrawable().apply {
                setColor(0xFFFFFFFF.toInt())
                cornerRadius = 16 * dp
                setStroke(px(1), 0x22000000)
            }
        }
        list.addView(TextView(ctx).apply {
            text = "클로드 펫"
            textSize = 12f
            setTextColor(soft)
            setPadding(px(12), px(2), px(12), px(4))
        })
        for (item in items()) {
            list.addView(TextView(ctx).apply {
                text = item.label
                textSize = 15f
                setTextColor(if (item.danger) 0xFFC0504D.toInt() else ink)
                setPadding(px(12), px(10), px(16), px(10))
                background = RippleDrawable(
                    ColorStateList.valueOf(0x22000000),
                    null,
                    GradientDrawable().apply {
                        setColor(0xFF000000.toInt())
                        cornerRadius = 10 * dp
                    },
                )
                setOnClickListener {
                    closePanel()
                    item.action()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // 바깥을 누르면 닫혀요
        list.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                closePanel()
                closedAt = SystemClock.uptimeMillis()
                true
            } else {
                false
            }
        }
        // 크기를 미리 재서 창 크기를 정해요(열려 있는 동안 창 크기는 안 바뀌어요)
        val maxW = (screenW * 0.8f).roundToInt()
        val maxH = (bottom - top).coerceAtLeast(px(120))
        list.measure(
            View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST),
        )
        val w = list.measuredWidth
        val h = list.measuredHeight
        val p = params(w, h).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            x = if (prefs.menuLeft) hp.x + size + px(6) else hp.x - w - px(6)
            y = (hp.y + size / 2 - h / 2).coerceIn(top + px(4), (bottom - h - px(4)).coerceAtLeast(top))
        }
        try {
            wm.addView(list, p)
            panel = list
            panelParams = p
        } catch (_: Exception) {
        }
    }

    fun closePanel() {
        panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panel = null
        panelParams = null
    }

    private fun px(v: Int) = (v * dp).roundToInt()

    // ── 버튼 ────────────────────────────────────────────

    /** 동그란 버튼 안에 작은 펫 얼굴 */
    @SuppressLint("ViewConstructor")
    private inner class HandleView(context: Context) : View(context) {
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFDFB.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33000000
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * dp
        }
        private val body = Paint().apply { color = PetPainter.BODY }
        private val eye = Paint().apply { color = PetPainter.EYE }

        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var wasOpen = false

        override fun onDraw(canvas: Canvas) {
            val r = width / 2f
            canvas.drawCircle(r, r, r - ring.strokeWidth, bg)
            canvas.drawCircle(r, r, r - ring.strokeWidth, ring)
            // 정면 그림을 작게
            val pose = Sprites.FRONT
            val cols = pose.rows.maxOf { it.length }
            val cell = width * 0.62f / cols
            val ox = r - cols * cell / 2f
            val oy = r - pose.height * cell / 2f + cell * 0.3f
            for ((ri, row) in pose.rows.withIndex()) {
                for ((ci, ch) in row.withIndex()) {
                    val p = when (ch) {
                        'O', 'D' -> body
                        'E' -> eye
                        else -> continue
                    }
                    val l = ox + ci * cell
                    val t = oy + ri * cell
                    canvas.drawRect(l, t, l + cell + 0.5f, t + cell + 0.5f, p)
                }
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snap?.cancel()
                    downX = e.rawX
                    downY = e.rawY
                    startX = hp.x
                    startY = hp.y
                    dragging = false
                    wasOpen = wasOpenAtDown()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && abs(dx) + abs(dy) > 8 * dp) {
                        dragging = true
                        closePanel()
                    }
                    if (dragging) {
                        hp.x = (startX + dx).roundToInt().coerceIn(0, (screenW - size).coerceAtLeast(0))
                        hp.y = (startY + dy).roundToInt().coerceIn(top, (bottom - size).coerceAtLeast(top))
                        try { wm.updateViewLayout(this, hp) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        // 가까운 벽에 붙이고 위치를 기억해요
                        prefs.menuLeft = hp.x + size / 2 < screenW / 2
                        val span = (bottom - top - size).coerceAtLeast(1)
                        prefs.menuY = ((hp.y - top).toFloat() / span).coerceIn(0f, 1f)
                        placeHandle(animate = true)
                    } else {
                        togglePanel(wasOpen)
                    }
                    dragging = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) placeHandle(animate = true)
                    dragging = false
                }
            }
            return true
        }
    }
}

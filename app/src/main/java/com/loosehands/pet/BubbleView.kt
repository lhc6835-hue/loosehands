package com.loosehands.pet

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import com.loosehands.pet.engine.PetPalette
import com.loosehands.pet.engine.Sprites
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin

/**
 * 펫 머리 위에 뜨는 생각 풍선. 점선 테두리에 작은 동그라미 꼬리가 펫 쪽으로 이어져요.
 * 생각 중일 땐 풍선 안에서 작은 펫이 통통 튀고, 대답이 오면 글자가 한 자씩 써져요.
 */
class BubbleView(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val padH = 13 * dp
    private val padV = 9 * dp
    private val tailSpace = 20 * dp
    private val maxTextW = (230 * dp).toInt()
    private val radius = 15 * dp

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3B2A22.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF6E2.toInt() }
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PetPainter.BODY
        style = Paint.Style.STROKE
        strokeWidth = 2 * dp
        pathEffect = DashPathEffect(floatArrayOf(6 * dp, 4 * dp), 0f)
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PetPainter.BODY
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * dp
    }
    private val miniPaint = Paint().apply { color = PetPainter.BODY }
    private val miniEye = Paint().apply { color = PetPainter.EYE }

    /** 펫 색에 맞춰 테두리와 풍선 속 작은 펫 색을 바꿔요 */
    fun setPalette(p: PetPalette) {
        dashed.color = p.body
        ring.color = p.body
        miniPaint.color = p.body
        miniEye.color = p.eye
        invalidate()
    }

    /** 꼬리가 향할 x (이 뷰 기준) */
    var tailX = 0f
    /** 펫이 풍선 위쪽에 있을 때(천장에 매달려 있을 때) 꼬리를 위로 */
    var tailOnTop = false
    var thinking = false
        private set

    private var full = ""
    private var shown = 0f
    private var lastShown = -1
    private var layout: StaticLayout? = null
    private var textW = 0
    private var bubbleH = 0f
    private var clock = 0f
    private val rect = RectF()

    /** 대답 표시를 시작하고, 필요한 창 크기를 돌려줘요. */
    fun showText(text: String): Pair<Int, Int> {
        thinking = false
        full = text
        shown = 0f
        lastShown = -1
        val natural = ceil(Layout.getDesiredWidth(text, textPaint)).toInt()
        textW = min(maxTextW, natural).coerceAtLeast((24 * dp).toInt())
        val l = build(text)
        bubbleH = l.height + padV * 2
        layout = l
        return Pair((textW + padH * 2).toInt() + 2, (bubbleH + tailSpace).toInt() + 2)
    }

    fun showThinking(): Pair<Int, Int> {
        thinking = true
        full = ""
        layout = null
        bubbleH = 58 * dp
        return Pair((86 * dp).toInt(), (bubbleH + tailSpace).toInt())
    }

    val isTyping get() = !thinking && shown < full.length

    fun tick(dt: Float) {
        clock += dt
        if (!thinking && shown < full.length) shown = min(full.length.toFloat(), shown + dt * 26f)
        invalidate()
    }

    private fun build(s: String) = StaticLayout.Builder.obtain(s, 0, s.length, textPaint, textW)
        .setLineSpacing(2 * dp, 1f)
        .setIncludePad(false)
        .build()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val top = if (tailOnTop) tailSpace else 0f
        rect.set(dp, top + dp, w - dp, top + bubbleH - dp)
        c.drawRoundRect(rect, radius, radius, fill)
        c.drawRoundRect(rect, radius, radius, dashed)

        // 꼬리 동그라미 두 개
        val tx = tailX.coerceIn(radius, w - radius)
        val c1y = if (tailOnTop) tailSpace - 6 * dp else bubbleH + 6 * dp
        val c2y = if (tailOnTop) tailSpace - 14 * dp else bubbleH + 14 * dp
        c.drawCircle(tx, c1y, 4.5f * dp, fill)
        c.drawCircle(tx, c1y, 4.5f * dp, ring)
        c.drawCircle(tx + (tailX - tx) * 0.3f, c2y, 2.8f * dp, fill)
        c.drawCircle(tx + (tailX - tx) * 0.3f, c2y, 2.8f * dp, ring)

        if (thinking) {
            drawMiniPet(c, w / 2, top + bubbleH / 2 + 9 * dp)
            return
        }
        val n = shown.toInt()
        if (n != lastShown) {
            lastShown = n
            layout = build(full.substring(0, n))
        }
        val l = layout ?: return
        c.save()
        c.translate(padH, top + padV)
        l.draw(c)
        c.restore()
    }

    /** 생각 풍선 속 작은 펫(정면 스프라이트) */
    private fun drawMiniPet(c: Canvas, cx: Float, baseY: Float) {
        val cell = 3.2f * dp
        val pose = Sprites.FRONT
        val hop = -kotlin.math.abs(sin(clock * 5f)) * 5 * dp
        val left = cx - pose.anchor * cell
        val top = baseY - pose.height * cell + hop
        for ((r, row) in pose.rows.withIndex()) {
            for ((col, ch) in row.withIndex()) {
                if (ch == '.') continue
                val l = left + col * cell
                val t = top + r * cell
                c.drawRect(l, t, l + cell + 0.6f, t + cell + 0.6f, if (ch == 'E') miniEye else miniPaint)
            }
        }
    }
}

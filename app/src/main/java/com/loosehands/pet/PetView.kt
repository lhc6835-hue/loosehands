package com.loosehands.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import com.loosehands.pet.engine.PetEngine

/** 오버레이 창 안에서 펫을 그리는 뷰. 창이 펫을 따라 움직이고, origin은 창의 화면 위치예요. */
class PetView(context: Context, private val engine: PetEngine) : View(context) {
    var originX = 0f
    var originY = 0f

    override fun onDraw(canvas: Canvas) {
        PetPainter.draw(canvas, engine, originX, originY)
    }
}

/**
 * 설정 화면 위쪽에서 펫이 놀고 있는 미리보기.
 * 뷰 자체가 작은 "화면"이라서 펫이 그 안을 돌아다녀요. 눌러보거나 끌어볼 수도 있어요.
 */
class PreviewPetView(context: Context, unitPx: Float) : View(context) {
    val engine = PetEngine().apply { unit = unitPx }
    private var last = 0L
    private var running = false
    private var grabbed = false
    private var lastX = 0f
    private var lastY = 0f
    private var lastT = 0L
    private var vx = 0f
    private var vy = 0f
    private var downT = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            val dt = if (last == 0L) 0.016f else (now - last) / 1e9f
            last = now
            engine.update(dt)
            invalidate()
            postOnAnimation(this)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        engine.setScreen(w.toFloat(), 0f, h - engine.unit * 1.5f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        last = 0L
        postOnAnimation(tick)
    }

    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val near = kotlin.math.abs(x - engine.x) < engine.unit * 7 &&
                    y > engine.y - engine.unit * 11 && y < engine.y + engine.unit * 2
                if (!near) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                downT = event.eventTime
                lastX = x; lastY = y; lastT = event.eventTime
                vx = 0f; vy = 0f
                grabbed = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!grabbed && (kotlin.math.hypot(x - lastX, y - lastY) > engine.unit * 1.5f || event.eventTime - downT > 250)) {
                    grabbed = true
                    engine.beginDrag(lastX, lastY)
                }
                if (grabbed) {
                    val dt = ((event.eventTime - lastT).coerceAtLeast(1)) / 1000f
                    vx = vx * 0.6f + 0.4f * (x - lastX) / dt
                    vy = vy * 0.6f + 0.4f * (y - lastY) / dt
                    engine.dragTo(x, y)
                }
                lastX = x; lastY = y; lastT = event.eventTime
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (grabbed) engine.endDrag(vx, vy) else engine.poke()
                grabbed = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        PetPainter.draw(canvas, engine, 0f, 0f)
    }
}

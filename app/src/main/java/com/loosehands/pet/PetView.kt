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
 * 뷰 자체가 작은 "화면"이라서 펫이 그 안의 바닥/벽/천장을 돌아다녀요.
 * 눌러보고, 문질러서 쓰다듬고, 끌어볼 수도 있어요.
 */
class PreviewPetView(context: Context, unitPx: Float) : View(context) {
    val engine = PetEngine().apply { unit = unitPx }
    private var last = 0L
    private var running = false
    private var tracking = false
    private val gesture = PetGesture(engine) {}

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
        engine.setScreen(w.toFloat(), engine.unit * 1.5f, h - engine.unit * 1.5f)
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
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // 펫 근처를 눌렀을 때만 반응하고, 나머지는 스크롤에 양보해요
            tracking = kotlin.math.hypot(event.x - engine.centerX, event.y - engine.centerY) < engine.unit * 8f
            if (!tracking) return false
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        if (!tracking) return false
        return gesture.onTouch(event.actionMasked, event.x, event.y, event.eventTime)
    }

    override fun onDraw(canvas: Canvas) {
        PetPainter.draw(canvas, engine, 0f, 0f)
    }
}

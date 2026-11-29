package com.loosehands.pet

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import com.loosehands.pet.engine.PetEngine
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sign

/**
 * 펫을 만지는 손동작을 구분해요.
 *  - 톡 누르기 → 말 걸기
 *  - 펫 위에서 손가락을 왔다 갔다 문지르기 → 쓰다듬기
 *  - 꾹 누르고 있거나 멀리 끌어당기기 → 집어 들기(놓으면 던지기)
 *
 * 좌표는 화면 좌표(rawX/rawY)를 넣어주면 돼요.
 */
class PetGesture(private val engine: PetEngine, private val onTap: () -> Unit) {
    companion object {
        private const val LONG_PRESS_MS = 160L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastT = 0L
    private var vx = 0f
    private var vy = 0f
    private var maxDist = 0f
    private var dragging = false
    private var petting = false
    private var reversals = 0

    // 축마다 "지금 어느 쪽으로 얼마나 움직였나"를 따로 기억해서 방향이 바뀌는 순간을 잡아요
    private var dirX = 0
    private var runX = 0f
    private var dirY = 0
    private var runY = 0f

    // 살짝 누르고 있으면(손가락이 조금 떨려도) 바로 집어요
    private val longPress = Runnable {
        if (!petting && maxDist < engine.unit * 3f) startDrag()
    }

    private fun startDrag() {
        if (dragging) return
        dragging = true
        handler.removeCallbacks(longPress)
        engine.beginDrag(downX, downY)
        engine.dragTo(lastX, lastY)
    }

    private fun stroke(sign: Int) {
        reversals++
        // 한 번 왔다 갔다 하면 쓰다듬기로 확정해요
        if (reversals >= 1 || petting) {
            petting = true
            handler.removeCallbacks(longPress)
            engine.petStroke(sign)
        }
    }

    private fun track(d: Float, isX: Boolean) {
        val sg = sign(d).toInt()
        if (sg == 0) return
        val minStroke = engine.unit * 0.6f
        if (isX) {
            if (sg != dirX && dirX != 0) {
                if (runX > minStroke) stroke(sg)
                runX = 0f
            }
            dirX = sg
            runX += abs(d)
        } else {
            if (sg != dirY && dirY != 0) {
                if (runY > minStroke) stroke(sg)
                runY = 0f
            }
            dirY = sg
            runY += abs(d)
        }
    }

    fun onTouch(action: Int, x: Float, y: Float, time: Long): Boolean {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y
                lastX = x; lastY = y; lastT = time
                vx = 0f; vy = 0f
                maxDist = 0f
                dragging = false
                petting = false
                reversals = 0
                dirX = 0; dirY = 0; runX = 0f; runY = 0f
                handler.postDelayed(longPress, LONG_PRESS_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                val dt = (time - lastT).coerceAtLeast(1) / 1000f
                val dx = x - lastX
                val dy = y - lastY
                vx = vx * 0.5f + 0.5f * dx / dt
                vy = vy * 0.5f + 0.5f * dy / dt
                lastX = x; lastY = y; lastT = time
                maxDist = max(maxDist, hypot(x - downX, y - downY))
                if (dragging) {
                    engine.dragTo(x, y)
                } else {
                    if (abs(dx) >= abs(dy)) track(dx, true) else track(dy, false)
                    // 문지르는 게 아니라 한쪽으로 끌면 바로 집어 들어요
                    if (!petting && maxDist > engine.unit * 4.5f) startDrag()
                }
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                when {
                    dragging -> {
                        // 손을 멈췄다가 떼면 던지지 않고 그냥 내려놔요
                        val stale = time - lastT > 80
                        engine.endDrag(if (stale) 0f else vx, if (stale) 0f else vy)
                    }
                    petting -> engine.endPetting()
                    maxDist < engine.unit * 2f -> {
                        engine.poke()
                        onTap()
                    }
                }
                dragging = false
                petting = false
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                if (dragging) engine.endDrag(0f, 0f)
                if (petting) engine.endPetting()
                dragging = false
                petting = false
            }
        }
        return true
    }
}

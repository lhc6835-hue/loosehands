package com.loosehands.pet

import android.view.MotionEvent
import com.loosehands.pet.engine.Ball
import com.loosehands.pet.engine.PetWorld
import kotlin.math.hypot
import kotlin.math.max

/**
 * 공 만지기: 잡고 끌다가 놓으면 그 속도로 던져져요. 톡 누르면 통 튀어 올라요.
 * 좌표는 화면 좌표(오버레이) 또는 뷰 좌표(설정 화면 미리보기)를 그대로 넣어요.
 */
class BallGesture(private val world: PetWorld) {
    private var offX = 0f
    private var offY = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastT = 0L
    private var vx = 0f
    private var vy = 0f
    private var maxDist = 0f
    private var active = false

    fun onTouch(action: Int, x: Float, y: Float, time: Long): Boolean {
        val b: Ball = world.ball ?: return false
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                active = true
                offX = b.x - x
                offY = b.y - y
                downX = x; downY = y
                lastX = x; lastY = y; lastT = time
                vx = 0f; vy = 0f
                maxDist = 0f
                world.grabBall()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!active) return true
                val dt = (time - lastT).coerceAtLeast(1) / 1000f
                vx = vx * 0.4f + 0.6f * (x - lastX) / dt
                vy = vy * 0.4f + 0.6f * (y - lastY) / dt
                lastX = x; lastY = y; lastT = time
                maxDist = max(maxDist, hypot(x - downX, y - downY))
                world.moveBall(x + offX, y + offY)
            }
            MotionEvent.ACTION_UP -> {
                if (!active) return true
                active = false
                if (maxDist < world.unit * 1.5f) {
                    world.popBall()
                } else {
                    // 손을 멈췄다 떼면 그냥 내려놔요
                    val stale = time - lastT > 80
                    world.releaseBall(if (stale) 0f else vx, if (stale) 0f else vy)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (active) world.releaseBall(0f, 0f)
                active = false
            }
        }
        return true
    }
}

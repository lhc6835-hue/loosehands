package com.loosehands.pet

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import com.loosehands.pet.engine.PetEngine
import kotlin.math.hypot
import kotlin.math.max

/**
 * 펫을 만지는 손동작을 구분해요.
 *  - 톡 누르기 → 말 걸기
 *  - 손가락을 조금이라도 움직이거나 잠깐 누르고 있기 → 바로 집어 들기(놓으면 던지기)
 *
 * 좌표는 화면 좌표(rawX/rawY)를 넣어주면 돼요.
 */
class PetGesture(
    private val engine: PetEngine,
    /** 손가락이 닿았을 때/떨어졌을 때(창 크기를 미리 바꿔두려고) */
    private val onPress: (Boolean) -> Unit = {},
    private val onTap: () -> Unit,
) {
    companion object {
        /** 이만큼 누르고 있으면 움직이지 않아도 집어요 */
        private const val HOLD_MS = 160L
        /** 손가락이 이만큼(칸) 움직이면 바로 집어요. 톡 누를 때 생기는 미세한 떨림은 무시할 정도 */
        private const val DRAG_START = 1.5f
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

    private val hold = Runnable { startDrag() }

    private fun startDrag() {
        if (dragging) return
        dragging = true
        handler.removeCallbacks(hold)
        engine.beginDrag(downX, downY)
        engine.dragTo(lastX, lastY)
    }

    fun onTouch(action: Int, x: Float, y: Float, time: Long): Boolean {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y
                lastX = x; lastY = y; lastT = time
                vx = 0f; vy = 0f
                maxDist = 0f
                dragging = false
                onPress(true)
                handler.postDelayed(hold, HOLD_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                val dt = (time - lastT).coerceAtLeast(1) / 1000f
                vx = vx * 0.5f + 0.5f * (x - lastX) / dt
                vy = vy * 0.5f + 0.5f * (y - lastY) / dt
                lastX = x; lastY = y; lastT = time
                maxDist = max(maxDist, hypot(x - downX, y - downY))
                if (!dragging && maxDist > engine.unit * DRAG_START) startDrag()
                if (dragging) engine.dragTo(x, y)
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(hold)
                if (dragging) {
                    // 손을 멈췄다가 떼면 던지지 않고 그냥 내려놔요
                    val stale = time - lastT > 80
                    engine.endDrag(if (stale) 0f else vx, if (stale) 0f else vy)
                } else {
                    engine.poke()
                    onTap()
                }
                dragging = false
                onPress(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(hold)
                if (dragging) engine.endDrag(0f, 0f)
                dragging = false
                onPress(false)
            }
        }
        return true
    }
}

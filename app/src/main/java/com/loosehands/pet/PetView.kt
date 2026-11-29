package com.loosehands.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.loosehands.pet.engine.PetEngine
import com.loosehands.pet.engine.PetPalette
import com.loosehands.pet.engine.PetWorld
import com.loosehands.pet.engine.Sprites
import kotlin.math.hypot

/**
 * 오버레이 창 안에서 펫 한 마리를 그리는 뷰. 창이 펫을 따라 움직여요.
 * 그릴 때는 시스템이 실제로 창을 놓은 위치를 기준으로 그려서, 창 이동이 한두 프레임 늦게
 * 반영되더라도 펫이 엉뚱한 곳에 나타나지 않아요.
 */
class PetView(context: Context, private val engine: PetEngine, var palette: PetPalette) : View(context) {
    private val loc = IntArray(2)
    /** 지금 이 창에 펫을 그릴지(펫마다 창이 두 개라 안 쓰는 창은 비워둬요) */
    var showing = true
    /** 효과(하트, Z)도 이 창에 그릴지(영화관 모드에선 화면 전체 효과 창을 꺼둬서요) */
    var withFx = false

    override fun onDraw(canvas: Canvas) {
        if (!showing) return
        getLocationOnScreen(loc)
        PetPainter.drawPet(canvas, engine, loc[0].toFloat(), loc[1].toFloat(), palette)
        if (withFx) PetPainter.drawParticles(canvas, engine, loc[0].toFloat(), loc[1].toFloat())
    }
}

/**
 * 설정 화면 위쪽에서 펫들이 놀고 있는 미리보기.
 * 뷰 자체가 작은 "화면"이라서 펫들이 그 안의 바닥/벽/천장을 돌아다니고 서로 놀아요.
 * 눌러보고 끌어볼 수도 있어요.
 */
class PreviewPetView(context: Context, private val unitPx: Float) : View(context) {
    private val world = PetWorld()
    private val members = LinkedHashMap<String, Pair<PetEngine, PetPalette>>()
    private var last = 0L
    private var running = false
    private var gesture: PetGesture? = null
    private var ballGesture: BallGesture? = null
    private var wantBall = true
    /** 미리보기 펫들도 배터리/시간에 맞춰 지치거나 졸려해요 */
    private val phone = PhoneWatcher(context, world)

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            val dt = if (last == 0L) 0.016f else (now - last) / 1e9f
            last = now
            world.update(dt)
            invalidate()
            postOnAnimation(this)
        }
    }

    /** 설정에서 펫을 추가/삭제하거나 이름/색을 바꾸면 바로 반영해요 */
    fun setPets(specs: List<PetSpec>) {
        val ids = specs.map { it.id }.toSet()
        val gone = members.keys.filter { it !in ids }
        for (id in gone) members.remove(id)?.let { world.remove(it.first) }
        for (sp in specs) {
            val m = members[sp.id]
            if (m == null) {
                val e = PetEngine().apply {
                    unit = unitPx
                    name = sp.name
                }
                world.add(e)
                members[sp.id] = e to PetPalette(sp.color)
            } else {
                m.first.name = sp.name
                if (m.second.body != sp.color) members[sp.id] = m.first to PetPalette(sp.color)
            }
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        world.unit = unitPx
        world.setScreen(w.toFloat(), unitPx * 1.5f, h - unitPx * 1.5f)
        setBallOut(wantBall)
    }

    /** 미리보기에도 공을 꺼내두거나 치워요 */
    fun setBallOut(out: Boolean) {
        wantBall = out
        if (width == 0) return
        if (out && world.ball == null) world.spawnBall(width * 0.5f, height - unitPx * 4f)
        if (!out) world.removeBall()
        invalidate()
    }

    /** 위에서 공을 던져 넣어요 */
    fun throwBall() {
        if (width == 0) return
        world.throwBallIn()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        last = 0L
        postOnAnimation(tick)
        phone.start()
    }

    override fun onDetachedFromWindow() {
        running = false
        phone.stop()
        super.onDetachedFromWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // 공을 눌렀으면 공부터
            val b = world.ball
            if (b != null && hypot(event.x - b.x, event.y - b.y) < unitPx * 4.5f) {
                ballGesture = BallGesture(world)
                gesture = null
                parent?.requestDisallowInterceptTouchEvent(true)
            } else {
                ballGesture = null
            }
        }
        ballGesture?.let { bg ->
            bg.onTouch(event.actionMasked, event.x, event.y, event.eventTime)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) ballGesture = null
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // 제일 가까운 펫을 잡고, 근처에 펫이 없으면 스크롤에 양보해요
            val e = members.values.map { it.first }
                .minByOrNull { hypot(event.x - it.centerX, event.y - it.centerY) }
                ?.takeIf { hypot(event.x - it.centerX, event.y - it.centerY) < it.unit * 8f }
                ?: return false
            gesture = PetGesture(e, onTap = {})
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        val g = gesture ?: return false
        g.onTouch(event.actionMasked, event.x, event.y, event.eventTime)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) gesture = null
        return true
    }

    override fun onDraw(canvas: Canvas) {
        for ((e, pal) in members.values) PetPainter.draw(canvas, e, 0f, 0f, pal)
        world.ball?.let { PetPainter.drawBall(canvas, it, unitPx, 0f, 0f, height - unitPx * 1.5f) }
    }
}

/** 설정 화면 목록에 쓰는 작은 펫 그림(정면) */
class PetSwatchView(context: Context) : View(context) {
    var color: Int = PetPalette.ORIGINAL
        set(v) {
            field = v
            palette = PetPalette(v)
            invalidate()
        }
    private var palette = PetPalette(color)
    private val paint = Paint()

    override fun onDraw(canvas: Canvas) {
        val pose = Sprites.FRONT
        val cell = minOf(width / 13f, height / 9f)
        val left = (width - 12 * cell) / 2f
        val top = (height - pose.height * cell) / 2f
        for ((r, row) in pose.rows.withIndex()) {
            for ((c, ch) in row.withIndex()) {
                if (ch == '.') continue
                paint.color = if (ch == 'E') palette.eye else palette.body
                val l = left + c * cell
                val t = top + r * cell
                canvas.drawRect(l, t, l + cell + 0.5f, t + cell + 0.5f, paint)
            }
        }
    }
}

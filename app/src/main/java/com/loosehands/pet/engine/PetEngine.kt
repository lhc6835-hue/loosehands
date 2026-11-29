package com.loosehands.pet.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

/**
 * 펫의 움직임과 행동을 전부 계산하는 곳이에요. 안드로이드 코드에 의존하지 않아서
 * PC에서도 그대로 돌려 미리보기 영상을 만들 수 있어요(tools/preview).
 *
 * 펫은 화면 테두리(바닥 → 오른쪽 벽 → 천장 → 왼쪽 벽)를 한 바퀴 이어진 길처럼 돌아다녀요.
 * 각 면에서 "발이 닿는 방향"이 다르니까 그림 전체를 회전시켜서 그려요.
 *  - 바닥 0°, 오른쪽 벽 -90°, 천장 -180°, 왼쪽 벽 -270°(= 90°)
 *  - 길을 따라 +방향으로 가면 항상 펫 입장에서 "오른쪽(facing = 1)"으로 걷는 거예요.
 *
 * 좌표는 화면 픽셀이고, (x, y)는 펫 발바닥 가운데 위치예요.
 * unit은 스프라이트 픽셀 한 칸이 화면에서 차지하는 크기(px)예요.
 */
class PetEngine(private val rnd: Random = Random.Default) {

    companion object {
        const val FLOOR = 0
        const val RIGHT = 1
        const val CEILING = 2
        const val LEFT = 3
        val SURFACE_NAMES = arrayOf("바닥", "오른쪽 벽", "천장", "왼쪽 벽")
    }

    // ── 화면 ────────────────────────────────────────────
    var unit = 12f
    var screenW = 1080f
        private set
    var screenTop = 0f
        private set
    var floorY = 2000f
        private set

    // ── 위치 ────────────────────────────────────────────
    /** 지금 붙어 있는 면 */
    var surface = FLOOR
        private set
    /** 면 위에서의 위치(면이 시작하는 모서리부터 +방향 거리, px) */
    private var s = 0f
    /** 면에서 떨어진 높이(점프할 때) */
    private var lift = 0f
    /** 들려 있거나 떨어지는 중이라 면에 붙어 있지 않음 */
    private var free = false

    var x = 0f
        private set
    var y = 0f
        private set
    /** 몸 가운데(말풍선/창 위치 계산용) */
    var centerX = 0f
        private set
    var centerY = 0f
        private set

    // ── 모양 ────────────────────────────────────────────
    /** 그림 전체 회전(도) */
    val angle = Spring(0f, k = 220f, damping = 26f)
    var facing = 1
        private set
    var pose: Pose = Sprites.FRONT
        private set
    private var eyes = Eyes.OPEN
    /** 몸이 살짝 들썩이는 양(칸 단위, 음수면 위로) */
    var bob = 0f
        private set
    val sx = Spring(1f)
    val sy = Spring(1f)
    val tilt = Spring(0f, k = 170f, damping = 9f)
    /** 기울일 때 회전 중심 높이(칸 단위, 발바닥에서 위로) */
    var tiltPivot = 4f
        private set
    /** 그림자 진하기(0~1)와 위치/각도 */
    var shadow = 1f
        private set
    var shadowX = 0f
        private set
    var shadowY = 0f
        private set
    var shadowAngle = 0f
        private set

    // ── 상태 ────────────────────────────────────────────
    var roaming = true
        private set
    var thinking = false
        set(value) {
            if (value && !field) wakeIfSleeping()
            field = value
        }
    var time = 0f
        private set
    val particles = ArrayList<Particle>()

    private var current: Activity? = null
    private val queue = ArrayDeque<Activity>()
    private var dragging = false
    private var wanderLockUntil = 0f
    private var lastAutoWasIdle = false
    private var placed = false
    private var lastPetted = -999f
    private var walkCarry = 0f

    private var nextBlink = 2f
    private var blinkEnd = 0f
    private var eyeOverride: Eyes? = null
    private var eyeOverrideEnd = 0f

    val isDragging get() = dragging
    val isSleeping get() = current is Sleep
    val isHidden get() = (current as? Peek)?.hiding == true

    // ─────────────────────────────────────────────────────
    // 바깥에서 부르는 함수들
    // ─────────────────────────────────────────────────────

    fun setScreen(width: Float, top: Float, floor: Float) {
        val oldLen = if (placed) len(surface) else 1f
        screenW = width
        screenTop = top
        floorY = floor
        if (!placed) {
            placed = true
            surface = FLOOR
            s = len(FLOOR) / 2f
        } else if (!free) {
            s = (s / oldLen * len(surface)).coerceIn(0f, len(surface))
        } else {
            x = x.coerceIn(0f, width)
            y = y.coerceIn(top, floor)
        }
        sync()
    }

    fun update(dtIn: Float) {
        val dt = dtIn.coerceIn(0f, 0.05f)
        time += dt

        if (dragging) {
            updateDrag(dt)
        } else {
            val cur = current
            if (thinking && cur !is Tinker && (cur == null || cur.interruptible)) {
                cur?.end()
                current = Tinker(duration = 0f, untilDoneThinking = true)
            }
            val act = current ?: nextActivity().also { current = it }
            if (!act.started) {
                act.started = true
                act.start()
            }
            if (act.update(dt)) {
                act.end()
                if (current === act) current = null
                sx.target = 1f
                sy.target = 1f
                tilt.target = 0f
                bob = 0f
            }
        }

        // 스프링은 잘게 나눠서 계산해야 안정적이에요
        var rem = dt
        while (rem > 0f) {
            val h = min(rem, 1f / 120f)
            sx.step(h)
            sy.step(h)
            tilt.step(h)
            angle.step(h)
            rem -= h
        }
        sync()
        updateBlink()
        updateParticles(dt)
    }

    /** 화면에 그릴 눈 상태(깜빡임 포함) */
    val displayEyes: Eyes
        get() {
            val o = eyeOverride
            if (o != null && time < eyeOverrideEnd) return o
            if (eyes == Eyes.OPEN && time < blinkEnd) return Eyes.BLINK
            return eyes
        }

    /** 펫을 톡 건드렸을 때 */
    fun poke() {
        if (dragging) return
        if (wakeIfSleeping()) return
        sy.value = 0.82f
        sx.value = 1.14f
        flashEyes(Eyes.HAPPY, 0.5f)
    }

    /** 쓰다듬는 손길 한 번(손가락이 방향을 바꿀 때마다 불러요). dir은 손이 움직인 방향(-1/1) */
    fun petStroke(dir: Int) {
        if (dragging) return
        val cur = current
        if (cur != null && !cur.interruptible) return
        var p = cur as? Petted
        if (p == null) {
            cur?.end()
            p = Petted().also {
                it.started = true
                it.start()
            }
            current = p
        }
        p.stroke(dir)
    }

    fun endPetting() {
        (current as? Petted)?.release()
    }

    fun beginDrag(px: Float, py: Float) {
        wakeIfSleeping()
        current?.end()
        current = null
        queue.clear()
        dragging = true
        free = true
        lift = 0f
        dragGrabX = x - px
        dragGrabY = y - py
        dragPrevX = x
        dragVx = 0f
        dragTime = 0f
        sy.value = 1.22f
        sx.value = 0.86f
        tiltPivot = 9f
        angle.target = angleNear(0f, angle.value)
        spawnBang()
    }

    fun dragTo(px: Float, py: Float) {
        if (!dragging) return
        x = (px + dragGrabX).coerceIn(0f, screenW)
        y = (py + dragGrabY).coerceIn(screenTop + unit * 9f, floorY)
    }

    fun endDrag(vx: Float, vy: Float) {
        if (!dragging) return
        dragging = false
        tilt.target = 0f
        // 벽이나 천장 가까이에서 놓으면 거기에 착 달라붙어요
        val cx = x
        val cy = y - unit * 4.5f
        val grab = unit * 4.5f
        current = when {
            cx < grab -> Attach(LEFT, cy - screenTop - margin)
            cx > screenW - grab -> Attach(RIGHT, floorY - margin - cy)
            y - unit * 9f < screenTop + grab -> Attach(CEILING, screenW - margin - cx)
            else -> Fall(vx, vy)
        }
    }

    /** 클로드가 보낸 행동 목록을 실행해요 */
    fun command(cmds: List<PetCommand>) {
        val acts = ArrayList<Activity>()
        for (c in cmds) acts.addAll(toActivities(c))
        if (acts.isEmpty()) return
        queue.clear()
        queue.addAll(acts)
        val cur = current
        if (cur != null && !dragging && cur.autonomous && cur.interruptible &&
            (cur as? Tinker)?.untilDoneThinking != true
        ) {
            cur.end()
            current = null
        } else if (cur is Sleep) {
            cur.wake()
        }
    }

    /** 클로드에게 보낼 내 상태 한 줄 */
    fun describe(): String {
        val fx = centerX / screenW
        val fy = (centerY - screenTop) / max(1f, floorY - screenTop)
        val where = if (free) "공중" else SURFACE_NAMES[surface]
        val mode = when {
            isSleeping -> "자는 중"
            isHidden -> "가장자리에 숨어 있는 중"
            !roaming -> "제자리에 머무는 중"
            time < wanderLockUntil -> "부탁받은 자리 근처에 있는 중"
            else -> "자유롭게 돌아다니는 중"
        }
        val petted = if (time - lastPetted < 60f) ", 방금 사용자가 쓰다듬어 줬음" else ""
        return "%s에 있음 (x=%.2f y=%.2f), %s%s".format(where, fx, fy, mode, petted)
    }

    // ─────────────────────────────────────────────────────
    // 렌더링용 픽셀 목록
    // ─────────────────────────────────────────────────────

    private var cachedPose: Pose? = null
    private var cachedEyes: Eyes? = null
    private var cachedCells: List<Cell> = emptyList()

    /** 지금 포즈를 칸 단위 사각형 목록으로. (0,0)이 발바닥 가운데, y는 위쪽이 음수예요. */
    fun cells(): List<Cell> {
        val e = displayEyes
        if (pose !== cachedPose || e != cachedEyes) {
            cachedPose = pose
            cachedEyes = e
            cachedCells = rasterize(pose, e)
        }
        return cachedCells
    }

    // ─────────────────────────────────────────────────────
    // 화면 테두리 기하
    // ─────────────────────────────────────────────────────

    /** 모서리에서 돌아 나가는 반지름. 몸통 반쯤이라 벽에 딱 닿을 때 돌아요. */
    private val margin get() = unit * 6f

    private fun len(sf: Int) = max(1f, if (sf % 2 == 0) screenW - 2 * margin else (floorY - screenTop) - 2 * margin)
    private fun baseAngle(sf: Int) = -90f * sf
    private fun angleNear(base: Float, ref: Float) = base + 360f * ((ref - base) / 360f).roundToInt()
    private fun nx(sf: Int) = when (sf) { RIGHT -> -1f; LEFT -> 1f; else -> 0f }
    private fun ny(sf: Int) = when (sf) { FLOOR -> -1f; CEILING -> 1f; else -> 0f }
    private fun baseX(sf: Int, v: Float) = when (sf) {
        FLOOR -> margin + v
        RIGHT -> screenW
        CEILING -> screenW - margin - v
        else -> 0f
    }
    private fun baseY(sf: Int, v: Float) = when (sf) {
        FLOOR -> floorY
        RIGHT -> floorY - margin - v
        CEILING -> screenTop
        else -> screenTop + margin + v
    }

    private fun sync() {
        if (!free) {
            val bx = baseX(surface, s)
            val by = baseY(surface, s)
            x = bx + nx(surface) * lift
            y = by + ny(surface) * lift
            shadowX = bx
            shadowY = by
            shadowAngle = baseAngle(surface)
        } else {
            shadowX = x
            shadowY = floorY
            shadowAngle = 0f
        }
        val a = Math.toRadians(angle.value.toDouble())
        val k = unit * 4.5f * sy.value
        centerX = x + sin(a).toFloat() * k
        centerY = y - cos(a).toFloat() * k
    }

    /** 펫 기준 좌표(오른쪽 +x, 아래 +y)를 화면 좌표로 */
    private fun localX(lx: Float, ly: Float): Float {
        val a = Math.toRadians(angle.value.toDouble())
        return x + lx * cos(a).toFloat() - ly * sin(a).toFloat()
    }

    private fun localY(lx: Float, ly: Float): Float {
        val a = Math.toRadians(angle.value.toDouble())
        return y + lx * sin(a).toFloat() + ly * cos(a).toFloat()
    }

    private fun rotX(vx: Float, vy: Float): Float {
        val a = Math.toRadians(angle.value.toDouble())
        return vx * cos(a).toFloat() - vy * sin(a).toFloat()
    }

    private fun rotY(vx: Float, vy: Float): Float {
        val a = Math.toRadians(angle.value.toDouble())
        return vx * sin(a).toFloat() + vy * cos(a).toFloat()
    }

    /** 테두리 한 바퀴 위의 위치 */
    private fun perimeterPos(sf: Int, v: Float): Float {
        var o = 0f
        for (i in 0 until sf) o += len(i)
        return o + v
    }

    private val perimeter get() = (0..3).fold(0f) { acc, i -> acc + len(i) }

    // ─────────────────────────────────────────────────────
    // 내부
    // ─────────────────────────────────────────────────────

    private fun Random.range(a: Float, b: Float) = a + nextFloat() * (b - a)

    private fun flashEyes(e: Eyes, seconds: Float) {
        eyeOverride = e
        eyeOverrideEnd = time + seconds
    }

    private fun updateBlink() {
        if (time >= nextBlink) {
            blinkEnd = time + 0.12f
            // 가끔 두 번 연속 깜빡여요
            nextBlink = if (rnd.nextFloat() < 0.2f) time + 0.28f else time + rnd.range(2.2f, 5.5f)
        }
    }

    private fun turn(dir: Int) {
        if (dir == 0 || dir == facing) return
        facing = dir
        sx.value = 0.25f
    }

    private fun wakeIfSleeping(): Boolean {
        val sl = current as? Sleep ?: return false
        sl.wake()
        return true
    }

    private fun nextActivity(): Activity {
        queue.removeFirstOrNull()?.let { return it }
        return autonomous().also { it.autonomous = true }
    }

    private fun autonomous(): Activity {
        if (!lastAutoWasIdle) {
            lastAutoWasIdle = true
            return Idle(rnd.range(1.2f, 3.6f))
        }
        lastAutoWasIdle = false
        val canWander = roaming && time >= wanderLockUntil
        val r = rnd.nextFloat()
        return when {
            canWander && r < 0.38f -> randomTravel()
            r < 0.48f -> Hop(count = if (rnd.nextFloat() < 0.3f) 2 else 1)
            r < 0.59f -> Look()
            r < 0.76f -> Tinker(rnd.range(2.5f, 5f))
            r < 0.82f -> Sleep(rnd.range(8f, 18f))
            canWander && surface != FLOOR && r < 0.88f -> Drop()
            canWander && surface == FLOOR && r < 0.91f -> Peek(null, rnd.range(4f, 8f))
            else -> Idle(rnd.range(2f, 4f))
        }
    }

    /** 테두리 아무 데나 골라서 가기. 바닥을 제일 좋아하고 천장은 가끔 가요. */
    private fun randomTravel(): Activity {
        val r = rnd.nextFloat()
        val sf = when {
            r < 0.45f -> FLOOR
            r < 0.65f -> LEFT
            r < 0.85f -> RIGHT
            else -> CEILING
        }
        var v = rnd.range(0f, len(sf))
        if (sf == surface && abs(v - s) < len(sf) * 0.2f) v = if (s < len(sf) / 2) len(sf) * 0.8f else len(sf) * 0.2f
        val dist = abs(perimeterPos(sf, v) - perimeterPos(surface, s))
        return Travel(sf, v, run = min(dist, perimeter - dist) > screenW * 0.9f && rnd.nextFloat() < 0.4f)
    }

    private fun toActivities(c: PetCommand): List<Activity> {
        val h = floorY - screenTop
        return when (c.type) {
            "move_to" -> listOfNotNull(travelToPoint(c.x?.let { it * screenW } ?: centerX, c.y?.let { screenTop + it * h } ?: centerY))
            "move_by" -> listOfNotNull(travelToPoint(centerX + (c.dx ?: 0f) * screenW, centerY + (c.dy ?: 0f) * h))
            "hop" -> listOf(Hop(count = 1))
            "dance" -> listOf(Hop(count = 4, height = 6f, dance = true))
            "look_around" -> listOf(Look())
            "tinker" -> listOf(Tinker((c.seconds ?: 3f).coerceIn(1f, 60f)))
            "sleep" -> listOf(Sleep(c.seconds?.coerceIn(2f, 3600f) ?: Float.MAX_VALUE))
            "wake_up" -> { wakeIfSleeping(); emptyList() }
            "hide" -> {
                wanderLockUntil = time + 180f
                val left = when (c.side) {
                    "left" -> true
                    "right" -> false
                    else -> centerX < screenW / 2
                }
                listOf(Travel(FLOOR, if (left) 0f else len(FLOOR), run = false), Peek(if (left) "left" else "right", if (roaming) 25f else Float.MAX_VALUE))
            }
            "drop" -> if (surface != FLOOR && !free) listOf(Drop()) else emptyList()
            "surprised" -> listOf(Surprised())
            "greet" -> listOf(Hop(count = 1, height = 5f, happy = true))
            "stay" -> { roaming = false; emptyList() }
            "roam" -> { roaming = true; wanderLockUntil = 0f; emptyList() }
            else -> emptyList()
        }
    }

    /** 화면의 한 점에서 가장 가까운 테두리 자리로 가요. 비슷하면 지금 있는 면을 그대로 써요. */
    private fun travelToPoint(px: Float, py: Float): Activity? {
        wanderLockUntil = time + 180f
        val qx = px.coerceIn(0f, screenW)
        val qy = py.coerceIn(screenTop, floorY)
        val d = floatArrayOf(floorY - qy, screenW - qx, qy - screenTop, qx)
        var best = if (free) FLOOR else surface
        for (i in 0..3) if (d[i] < d[best] - unit) best = i
        val v = when (best) {
            FLOOR -> qx - margin
            RIGHT -> floorY - margin - qy
            CEILING -> screenW - margin - qx
            else -> qy - screenTop - margin
        }.coerceIn(0f, len(best))
        if (best == surface && abs(v - s) < unit) return null
        val dist = abs(perimeterPos(best, v) - perimeterPos(surface, s))
        return Travel(best, v, run = min(dist, perimeter - dist) > screenW * 0.45f)
    }

    // ── 드래그 ──────────────────────────────────────────
    private var dragGrabX = 0f
    private var dragGrabY = 0f
    private var dragPrevX = 0f
    private var dragVx = 0f
    private var dragTime = 0f

    private fun updateDrag(dt: Float) {
        dragTime += dt
        pose = Sprites.ARMS_UP_DANGLE[((time * 7f).toInt()) % 2]
        eyes = if (dragTime < 0.6f) Eyes.TALL else Eyes.OPEN
        bob = 0f
        shadow = 0f
        tiltPivot = 9f
        if (dt > 0f) {
            val v = (x - dragPrevX) / dt
            dragVx += (v - dragVx) * min(1f, dt * 10f)
        }
        dragPrevX = x
        tilt.target = (dragVx / unit * 0.9f).coerceIn(-32f, 32f)
    }

    // ── 파티클 ──────────────────────────────────────────
    private fun updateParticles(dt: Float) {
        val it = particles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            if (p.life >= p.maxLife) {
                it.remove()
                continue
            }
            p.vx += p.gx * dt
            p.vy += p.gy * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
        }
    }

    /** 펫 기준 위치/속도/중력으로 파티클 만들기 */
    private fun emit(lx: Float, ly: Float, lvx: Float, lvy: Float, life: Float, kind: Int, lg: Float = 0f) {
        particles.add(
            Particle(
                localX(lx, ly), localY(lx, ly),
                rotX(lvx, lvy), rotY(lvx, lvy),
                life, kind,
                gx = rotX(0f, lg), gy = rotY(0f, lg),
            ),
        )
    }

    private fun spawnSparks() {
        repeat(3) {
            emit(
                facing * unit * 8.5f * sx.value, -unit * 0.5f,
                rnd.range(-14f, 14f) * unit, rnd.range(-26f, -14f) * unit,
                0.32f, Particle.SPARK, lg = 160f * unit,
            )
        }
    }

    private fun spawnZ() = emit(facing * unit * 3.5f, -unit * 8.5f, unit * 2.2f * facing, -unit * 4.5f, 2.2f, Particle.Z)

    private fun spawnBang() = emit(unit * 4.5f, -unit * 12f, 0f, -unit * 2f, 0.55f, Particle.BANG)

    private fun spawnHeart() = emit(0f, -unit * (pose.height + 3f), 0f, -unit * 4f, 1.1f, Particle.HEART)

    private fun spawnDust() {
        for (d in intArrayOf(-1, 1)) emit(d * unit * 4f, -unit * 0.5f, d * unit * 10f, -unit * 3f, 0.35f, Particle.DUST, lg = 20f * unit)
    }

    // ─────────────────────────────────────────────────────
    // 행동들
    // ─────────────────────────────────────────────────────

    abstract inner class Activity {
        var started = false
        var autonomous = false
        var t = 0f
        /** 중간에 끊어도 되는지(모서리 돌기, 떨어지기 같은 건 끝까지 해야 해요) */
        open val interruptible = true
        open fun start() {}
        /** true를 돌려주면 끝 */
        abstract fun step(dt: Float): Boolean
        fun update(dt: Float): Boolean {
            t += dt
            return step(dt)
        }
        open fun end() {}
    }

    /** 가만히 숨쉬기 */
    inner class Idle(private val duration: Float) : Activity() {
        private val glanceAt = if (rnd.nextFloat() < 0.35f) duration * rnd.range(0.3f, 0.6f) else -1f
        override fun start() {
            tiltPivot = 4f
            shadow = 1f
            lift = 0f
        }
        override fun step(dt: Float): Boolean {
            val glancing = glanceAt >= 0f && t in glanceAt..(glanceAt + 0.7f)
            pose = if (glancing) Sprites.THREE_Q else Sprites.FRONT
            eyes = Eyes.OPEN
            bob = 0f
            sy.target = 1f + 0.018f * sin(t * 2.3f)
            sx.target = 1f - 0.012f * sin(t * 2.3f)
            return t >= duration
        }
    }

    /** 테두리를 따라 목적지까지 가는 길을 짜서 걷기/모서리 돌기를 줄줄이 넣어요 */
    inner class Travel(private val toSf: Int, private val toS: Float, private val run: Boolean) : Activity() {
        override fun step(dt: Float): Boolean {
            val plan = ArrayList<Activity>()
            val target = toS.coerceIn(0f, len(toSf))
            if (toSf == surface) {
                plan.add(Walk(target, run))
            } else {
                val pc = perimeterPos(surface, s)
                val pt = perimeterPos(toSf, target)
                var fwd = pt - pc
                if (fwd < 0f) fwd += perimeter
                val dir = if (fwd <= perimeter - fwd) 1 else -1
                var cur = surface
                var guard = 0
                while (cur != toSf && guard++ < 4) {
                    plan.add(Walk(if (dir > 0) len(cur) else 0f, run, chain = true))
                    plan.add(Corner(dir, run))
                    cur = (cur + dir + 4) % 4
                }
                plan.add(Walk(target, run))
            }
            for (a in plan) a.autonomous = autonomous
            for (a in plan.asReversed()) queue.addFirst(a)
            return true
        }
    }

    /** 지금 면 위에서 걷기 / 뛰기 */
    inner class Walk(
        private val target: Float,
        private val run: Boolean,
        private val chain: Boolean = false,
        private val allowOver: Boolean = false,
    ) : Activity() {
        private var dir = 0
        private var v = 0f
        private var traveled = 0f
        private var turnLeft = 0f
        private var settle = -1f
        private var tgt = 0f
        override fun start() {
            tgt = if (allowOver) target else target.coerceIn(0f, len(surface))
            dir = if (abs(tgt - s) < 0.5f) 0 else sign(tgt - s).toInt()
            turnLeft = when {
                dir != facing -> 0.16f
                walkCarry > 0f -> 0f
                else -> 0.04f
            }
            turn(dir)
            v = walkCarry
            walkCarry = 0f
            tiltPivot = 4f
            shadow = 1f
            lift = 0f
        }
        override fun step(dt: Float): Boolean {
            if (dir == 0) return true
            if (turnLeft > 0f) {
                turnLeft -= dt
                pose = Sprites.THREE_Q
                return false
            }
            if (settle >= 0f) {
                settle += dt
                pose = if (settle < 0.16f) Sprites.THREE_Q else Sprites.FRONT
                bob = 0f
                tilt.target = 0f
                return settle > 0.3f
            }
            val climb = if (surface == FLOOR) 1f else 0.75f
            val maxV = (if (run) 26f else 10f) * unit * climb
            val remaining = abs(tgt - s)
            val targetV = if (chain) maxV else min(maxV, remaining * 5f + unit * 2f)
            v += (targetV - v) * min(1f, dt * 7f)
            val stepLen = min(remaining, v * dt)
            s += dir * stepLen
            traveled += stepLen
            val stride = unit * (if (run) 1.5f else 1.15f)
            val cycle = traveled / stride
            pose = Sprites.SIDE_WALK[floor(cycle).toInt().mod(4)]
            val sn = sin(cycle * PI.toFloat() / 2f)
            bob = -0.35f * sn * sn
            tilt.target = dir * (if (run) 5f else 1.5f)
            if (remaining - stepLen < 0.5f) {
                s = tgt
                if (chain) {
                    walkCarry = v
                    return true
                }
                settle = 0f
                sx.value = 1.1f
                sy.value = 0.9f
            }
            return false
        }
    }

    /** 안쪽 모서리에서 몸을 90도 돌려 옆 면으로 넘어가기 */
    inner class Corner(private val dir: Int, private val run: Boolean) : Activity() {
        override val interruptible = false
        private var from = 0
        private var to = 0
        private var cx = 0f
        private var cy = 0f
        private var a0 = 0f
        private var a1 = 0f
        private var dur = 0.4f
        override fun start() {
            from = surface
            to = if (dir > 0) (from + 1) % 4 else (from + 3) % 4
            val sEnd = if (dir > 0) len(from) else 0f
            cx = baseX(from, sEnd) + nx(from) * margin
            cy = baseY(from, sEnd) + ny(from) * margin
            a0 = angleNear(baseAngle(from), angle.value)
            a1 = a0 + if (dir > 0) -90f else 90f
            dur = if (run) 0.26f else 0.42f
            free = true
            lift = 0f
            shadow = 0f
            tilt.target = 0f
            turn(dir)
        }
        override fun step(dt: Float): Boolean {
            val p = min(1f, t / dur)
            val e = p * p * (3f - 2f * p)
            val a = a0 + (a1 - a0) * e
            angle.value = a
            angle.target = a
            angle.velocity = 0f
            val r = Math.toRadians(a.toDouble())
            x = cx - sin(r).toFloat() * margin
            y = cy + cos(r).toFloat() * margin
            pose = Sprites.SIDE_WALK[(t * 9f).toInt() % 4]
            bob = 0f
            if (p >= 1f) {
                surface = to
                s = if (dir > 0) 0f else len(to)
                free = false
                shadow = 1f
                return true
            }
            return false
        }
    }

    /** 점프: 웅크리기 → 팔 들고 쭉 늘어나며 도약 → 공중 → 찌그러지며 착지 (어느 면에서든) */
    inner class Hop(
        private var count: Int = 1,
        private val height: Float = 8f,
        private val dance: Boolean = false,
        private val happy: Boolean = false,
    ) : Activity() {
        private var phase = 0 // 0 웅크림, 1 공중, 2 착지
        private var pt = 0f
        private var first = true
        private var hearted = false
        private val dur = 0.5f

        override fun start() {
            tiltPivot = 4f
            lift = 0f
            enterCrouch()
        }

        private fun enterCrouch() {
            phase = 0
            pt = 0f
            sx.target = 1.18f
            sy.target = 0.8f
        }

        private fun launch() {
            phase = 1
            pt = 0f
            hearted = false
            sx.target = 1f
            sy.target = 1f
            sx.value = 0.8f
            sy.value = 1.32f
            if (dance) facing = -facing
        }

        override fun step(dt: Float): Boolean {
            if (free) return true
            pt += dt
            when (phase) {
                0 -> {
                    pose = Sprites.FRONT_CROUCH
                    eyes = if (happy || dance) Eyes.HAPPY else Eyes.OPEN
                    shadow = 1f
                    if (pt >= (if (first) 0.14f else 0.07f)) launch()
                }
                1 -> {
                    val p = min(1f, pt / dur)
                    val h = unit * height
                    lift = 4f * h * p * (1f - p)
                    pose = if (p < 0.62f) Sprites.ARMS_UP else Sprites.ARMS_MID
                    eyes = when {
                        happy || dance -> Eyes.HAPPY
                        p < 0.3f -> Eyes.TALL
                        else -> Eyes.OPEN
                    }
                    shadow = (1f - lift / (unit * 14f)).coerceIn(0.25f, 1f)
                    if (dance) tilt.target = sin(p * PI.toFloat()) * 10f * facing
                    // 하트는 제일 높이 올라갔을 때 머리 위에서 퐁
                    if ((dance || happy) && !hearted && p >= 0.5f) {
                        hearted = true
                        spawnHeart()
                    }
                    if (p >= 1f) {
                        lift = 0f
                        phase = 2
                        pt = 0f
                        sx.value = 1.34f
                        sy.value = 0.68f
                        tilt.target = 0f
                        shadow = 1f
                        spawnDust()
                    }
                }
                2 -> {
                    pose = if (pt < 0.1f) Sprites.FRONT_SPLAY else Sprites.FRONT
                    eyes = when {
                        happy || dance -> Eyes.HAPPY
                        pt < 0.14f -> Eyes.TALL
                        else -> Eyes.OPEN
                    }
                    if (pt >= 0.24f) {
                        count--
                        if (count <= 0) return true
                        first = false
                        enterCrouch()
                    }
                }
            }
            return false
        }
        override fun end() {
            lift = 0f
        }
    }

    /** 두리번두리번 */
    inner class Look : Activity() {
        private val seq = listOf(1 to 0.9f, 0 to 0.35f, -1 to 0.9f, 0 to 0.3f)
        private val baseDir = facing
        private var idx = -1
        override fun start() {
            tiltPivot = 4f
            shadow = 1f
        }
        override fun step(dt: Float): Boolean {
            var tt = t
            var i = 0
            while (i < seq.size && tt > seq[i].second) {
                tt -= seq[i].second
                i++
            }
            if (i >= seq.size) return true
            if (i != idx) {
                idx = i
                val d = seq[i].first * baseDir
                if (d != 0) turn(d) else sx.value = 0.8f
            }
            pose = if (seq[i].first == 0) Sprites.FRONT else Sprites.THREE_Q
            eyes = Eyes.OPEN
            return false
        }
    }

    /** 망치로 뚝딱뚝딱 (생각 중일 때도 이걸 해요) */
    inner class Tinker(private val duration: Float, val untilDoneThinking: Boolean = false) : Activity() {
        private var phase = 0 // 0 돌기, 1 망치 들기, 2 두드리기, 3 마무리
        private var pt = 0f
        private var lastFrame = -1
        private var hammerT = 0f
        override fun start() {
            if (rnd.nextFloat() < 0.5f) turn(-facing)
            sx.value = 0.5f
            tiltPivot = 4f
            shadow = 1f
        }
        override fun step(dt: Float): Boolean {
            pt += dt
            when (phase) {
                0 -> {
                    pose = Sprites.THREE_Q
                    eyes = Eyes.OPEN
                    if (pt > 0.22f) {
                        phase = 1; pt = 0f
                        sy.value = 1.12f
                        sx.value = 0.92f
                    }
                }
                1 -> {
                    pose = Sprites.THREE_Q_HAMMER
                    if (pt > 0.42f) {
                        phase = 2; pt = 0f
                        hammerT = 0.26f
                        sx.value = 0.6f
                    }
                }
                2 -> {
                    // 3초마다 잠깐 쉬면서 결과물을 쳐다봐요
                    val restCycle = pt % 3.2f
                    if (restCycle > 2.6f) {
                        pose = Sprites.SIDE_HAMMER[1]
                        eyes = Eyes.OPEN
                        bob = 0f
                    } else {
                        hammerT += dt
                        val c = hammerT % 0.42f
                        val frame = when {
                            c < 0.16f -> 0
                            c < 0.24f -> 1
                            else -> 2
                        }
                        if (frame == 2 && lastFrame != 2) {
                            sy.value = 0.9f
                            sx.value = 1.06f
                            spawnSparks()
                        }
                        lastFrame = frame
                        pose = Sprites.SIDE_HAMMER[frame]
                        bob = if (frame == 0) -0.25f else 0f
                    }
                    val done = if (untilDoneThinking) !thinking else pt >= duration
                    if (done) {
                        phase = 3; pt = 0f
                        sx.value = 0.5f
                        bob = 0f
                    }
                }
                3 -> {
                    pose = Sprites.THREE_Q
                    if (pt > 0.2f) return true
                }
            }
            return false
        }
        override fun end() {
            bob = 0f
        }
    }

    /** 쿨쿨 */
    inner class Sleep(private val duration: Float) : Activity() {
        private var waking = -1f
        private var nextZ = 0.6f
        fun wake() {
            if (waking < 0f) {
                waking = 0f
                sy.target = 1f
                sx.target = 1f
                sy.value = 1.25f
                sx.value = 0.85f
                spawnBang()
            }
        }
        override fun start() {
            tiltPivot = 4f
            shadow = 1f
        }
        override fun step(dt: Float): Boolean {
            if (waking >= 0f) {
                waking += dt
                pose = if (waking < 0.25f) Sprites.ARMS_UP else Sprites.FRONT
                eyes = Eyes.TALL
                return waking > 0.6f
            }
            val settle = min(1f, t / 0.6f)
            pose = Sprites.FRONT_CROUCH
            eyes = Eyes.BLINK
            sy.target = 1f - 0.1f * settle + 0.03f * sin(t * 1.7f)
            sx.target = 1f + 0.06f * settle - 0.015f * sin(t * 1.7f)
            if (t >= nextZ) {
                spawnZ()
                nextZ = t + 1.3f
            }
            if (t >= duration) wake()
            return false
        }
    }

    /** 바닥 끝에서 화면 밖으로 반쯤 숨어서 빼꼼 */
    inner class Peek(private val side: String?, private val duration: Float) : Activity() {
        private var walk: Walk? = null
        var hiding = false
            private set
        private var hideT = 0f
        private var left = true
        override fun start() {
            left = when (side) {
                "left" -> true
                "right" -> false
                else -> s < len(FLOOR) / 2
            }
            val edge = if (left) -margin + unit * 0.5f else len(FLOOR) + margin - unit * 0.5f
            walk = Walk(edge, run = false, allowOver = true).also { it.started = true; it.start() }
        }
        override fun step(dt: Float): Boolean {
            if (surface != FLOOR || free) return true
            val w = walk
            if (w != null) {
                if (w.update(dt)) {
                    walk = null
                    hiding = true
                    turn(if (left) 1 else -1)
                }
                return false
            }
            hideT += dt
            pose = Sprites.THREE_Q
            eyes = Eyes.OPEN
            // 가끔 고개를 쏙 내밀었다 넣어요
            bob = if (sin(hideT * 0.9f) > 0.85f) -0.5f else 0f
            return hideT >= duration
        }
        override fun end() {
            hiding = false
            bob = 0f
            // 화면 밖에 걸쳐 있으면 안쪽으로 한 발 나와요
            if (!free && (s < 0f || s > len(surface))) queue.addFirst(Walk(s.coerceIn(0f, len(surface)), run = false))
        }
    }

    /** 깜짝! */
    inner class Surprised : Activity() {
        override fun start() {
            sy.value = 1.28f
            sx.value = 0.82f
            tiltPivot = 4f
            spawnBang()
        }
        override fun step(dt: Float): Boolean {
            pose = if (t < 0.28f) Sprites.ARMS_UP else Sprites.FRONT
            eyes = Eyes.TALL
            tilt.target = if (t < 0.4f) sin(t * 45f) * 7f else 0f
            return t > 0.8f
        }
    }

    /** 벽이나 천장에서 손을 놓고 바닥으로 떨어지기 */
    inner class Drop : Activity() {
        override val interruptible = false
        override fun start() {
            sy.value = 1.2f
            sx.value = 0.85f
            spawnBang()
        }
        override fun step(dt: Float): Boolean {
            pose = Sprites.ARMS_UP
            eyes = Eyes.TALL
            if (t < 0.3f) return false
            val push = unit * 8f
            current = Fall(nx(surface) * push, ny(surface) * push).also {
                it.started = true
                it.start()
            }
            return false
        }
    }

    /** 내려놓았을 때 떨어지기 */
    inner class Fall(vx0: Float, vy0: Float) : Activity() {
        override val interruptible = false
        private var vx = vx0.coerceIn(-unit * 45f, unit * 45f)
        private var vy = vy0.coerceIn(-unit * 60f, unit * 60f)
        private var landed = -1f
        override fun start() {
            free = true
            lift = 0f
            tiltPivot = 4f
            angle.target = angleNear(0f, angle.value)
        }
        override fun step(dt: Float): Boolean {
            if (landed >= 0f) {
                landed += dt
                pose = if (landed < 0.1f) Sprites.FRONT_SPLAY else Sprites.FRONT
                eyes = if (landed < 0.3f) Eyes.TALL else Eyes.OPEN
                shadow = 1f
                return landed > 0.45f
            }
            vy += 230f * unit * dt
            vx *= (1f - min(1f, dt * 0.8f))
            x += vx * dt
            y += vy * dt
            if (x < margin) { x = margin; vx = -vx * 0.5f }
            if (x > screenW - margin) { x = screenW - margin; vx = -vx * 0.5f }
            if (abs(vx) > unit * 3f) facing = if (vx > 0) 1 else -1
            pose = if (vy < 0f) Sprites.ARMS_UP else Sprites.ARMS_MID
            eyes = Eyes.TALL
            tilt.target = (vx / unit * 0.5f).coerceIn(-20f, 20f)
            shadow = (1f - (floorY - y) / (unit * 30f)).coerceIn(0f, 1f)
            if (y >= floorY) {
                surface = FLOOR
                s = (x - margin).coerceIn(0f, len(FLOOR))
                free = false
                lift = 0f
                val impact = min(1f, vy / (unit * 90f))
                sx.value = 1.15f + 0.3f * impact
                sy.value = 0.82f - 0.2f * impact
                tilt.target = 0f
                landed = 0f
                sync()
                spawnDust()
            }
            return false
        }
    }

    /** 벽/천장 가까이에서 놓았을 때 착 달라붙기 */
    inner class Attach(private val sf: Int, sv: Float) : Activity() {
        override val interruptible = false
        private val v = sv.coerceIn(0f, len(sf))
        private var x0 = 0f
        private var y0 = 0f
        private var stuck = -1f
        override fun start() {
            x0 = x
            y0 = y
            free = true
            angle.target = angleNear(baseAngle(sf), angle.value)
            tiltPivot = 4f
        }
        override fun step(dt: Float): Boolean {
            if (stuck >= 0f) {
                stuck += dt
                pose = Sprites.FRONT
                eyes = Eyes.OPEN
                return stuck > 0.3f
            }
            val p = min(1f, t / 0.18f)
            x = x0 + (baseX(sf, v) - x0) * p
            y = y0 + (baseY(sf, v) - y0) * p
            pose = Sprites.ARMS_UP
            eyes = Eyes.TALL
            shadow = 0f
            if (p >= 1f) {
                surface = sf
                s = v
                free = false
                lift = 0f
                sx.value = 1.2f
                sy.value = 0.8f
                shadow = 1f
                stuck = 0f
                spawnDust()
            }
            return false
        }
    }

    /** 쓰다듬어 줄 때: 눈을 ^^ 하고 손 쪽으로 몸을 기울여요 */
    inner class Petted : Activity() {
        private var last = 0f
        private var strokes = 0
        private var outro = -1f
        fun stroke(dir: Int) {
            last = t
            strokes++
            lastPetted = time
            tilt.target = dir * 9f
            sx.value = 1.1f
            sy.value = 0.88f
            if (strokes % 3 == 1) spawnHeart()
        }
        fun release() {
            if (outro < 0f) outro = 0f
        }
        override fun start() {
            tiltPivot = 1.5f
            shadow = 1f
            lift = 0f
        }
        override fun step(dt: Float): Boolean {
            if (outro < 0f && t - last > 0.9f) outro = 0f
            if (outro >= 0f) {
                outro += dt
                pose = Sprites.FRONT
                eyes = Eyes.HAPPY
                tilt.target = 0f
                sy.target = 1f
                sx.target = 1f
                if (outro > 0.7f) {
                    // 많이 쓰다듬어 주면 신나서 콩
                    if (strokes >= 6) queue.addFirst(Hop(count = 1, height = 5f, happy = true))
                    return true
                }
                return false
            }
            pose = Sprites.FRONT_CROUCH
            eyes = Eyes.HAPPY
            sy.target = 0.93f
            sx.target = 1.05f
            tilt.target *= max(0f, 1f - dt * 3f)
            return false
        }
    }

    // ─────────────────────────────────────────────────────

    private fun rasterize(p: Pose, e: Eyes): List<Cell> {
        val out = ArrayList<Cell>()
        val eyeCells = ArrayList<Cell>()
        val h = p.height
        for ((r, row) in p.rows.withIndex()) {
            val yTop = (r - h).toFloat()
            var c = 0
            while (c < row.length) {
                val kind = kindOf(row[c])
                if (kind < 0) {
                    c++
                    continue
                }
                var end = c + 1
                while (end < row.length && kindOf(row[end]) == kind) end++
                out.add(Cell(c - p.anchor, yTop, (end - c).toFloat(), 1f, kind))
                for (k in c until end) {
                    val ch = row[k]
                    if (ch == 'E' || ch == 'S') eyeCells.addAll(eyeShape(k - p.anchor, yTop, e, ch == 'S'))
                }
                c = end
            }
        }
        out.addAll(eyeCells)
        return out
    }

    private fun kindOf(ch: Char): Int = when (ch) {
        'O', 'E', 'S' -> Cell.BODY
        'D' -> Cell.SHADE
        'g' -> Cell.HANDLE
        'h' -> Cell.HEAD
        else -> -1
    }

    private fun eyeShape(x: Float, y: Float, e: Eyes, back: Boolean): List<Cell> = when (e) {
        Eyes.OPEN -> if (back) listOf(Cell(x, y + 0.38f, 1f, 0.3f, Cell.EYE)) else listOf(Cell(x, y, 1f, 1f, Cell.EYE))
        Eyes.BLINK -> listOf(Cell(x, y + 0.6f, 1f, 0.28f, Cell.EYE))
        Eyes.TALL -> if (back) listOf(Cell(x, y, 1f, 1f, Cell.EYE)) else listOf(Cell(x, y, 1f, 2f, Cell.EYE))
        Eyes.HAPPY -> listOf(
            Cell(x - 0.05f, y + 0.5f, 0.38f, 0.3f, Cell.EYE),
            Cell(x + 0.31f, y + 0.22f, 0.38f, 0.3f, Cell.EYE),
            Cell(x + 0.67f, y + 0.5f, 0.38f, 0.3f, Cell.EYE),
        )
    }
}

enum class Eyes { OPEN, BLINK, TALL, HAPPY }

/** 칸 단위 사각형 하나 */
class Cell(val x: Float, val y: Float, val w: Float, val h: Float, val kind: Int) {
    companion object {
        const val BODY = 0
        const val SHADE = 1
        const val HANDLE = 2
        const val HEAD = 3
        const val EYE = 4
    }
}

class Particle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val maxLife: Float,
    val kind: Int,
    val gx: Float = 0f,
    val gy: Float = 0f,
) {
    var life = 0f
    val progress get() = life / maxLife

    companion object {
        const val SPARK = 0
        const val Z = 1
        const val BANG = 2
        const val HEART = 3
        const val DUST = 4
    }
}

/** 말랑말랑한 스프링. 찌그러짐/늘어남이 부드럽게 원래대로 돌아오게 해줘요. */
class Spring(initial: Float, private val k: Float = 420f, private val damping: Float = 15f) {
    var value = initial
    var target = initial
    var velocity = 0f
    fun step(dt: Float) {
        val a = k * (target - value) - damping * velocity
        velocity += a * dt
        value += velocity * dt
    }
}

/** 클로드가 내려준 행동 하나 */
data class PetCommand(
    val type: String,
    val x: Float? = null,
    val y: Float? = null,
    val dx: Float? = null,
    val dy: Float? = null,
    val side: String? = null,
    val seconds: Float? = null,
)

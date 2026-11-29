package com.loosehands.pet.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

/**
 * 펫의 움직임과 행동을 전부 계산하는 곳이에요. 안드로이드 코드에 의존하지 않아서
 * PC에서도 그대로 돌려 미리보기 영상을 만들 수 있어요(tools/preview).
 *
 * 좌표는 화면 픽셀이고, (x, y)는 펫 발바닥 가운데 위치예요.
 * unit은 스프라이트 픽셀 한 칸이 화면에서 차지하는 크기(px)예요.
 */
class PetEngine(private val rnd: Random = Random.Default) {

    // ── 화면 ────────────────────────────────────────────
    var unit = 12f
    var screenW = 1080f
        private set
    var screenTop = 0f
        private set
    var floorY = 2000f
        private set

    // ── 위치/모양 ───────────────────────────────────────
    var x = 0f
    var y = 0f
    /** 지금 서 있는 높이(바닥 또는 사용자가 올려둔 곳) */
    var perchY = 0f
        private set
    var facing = 1
        private set
    var pose: Pose = Sprites.FRONT
        private set
    private var eyes = Eyes.OPEN
    /** 몸이 살짝 위아래로 들썩이는 양(칸 단위, 음수면 위로) */
    var bob = 0f
        private set
    val sx = Spring(1f)
    val sy = Spring(1f)
    val tilt = Spring(0f, k = 170f, damping = 9f)
    /** 기울일 때 회전 중심 높이(칸 단위, 발바닥에서 위로) */
    var tiltPivot = 4f
        private set
    /** 바닥 그림자 진하기(0~1) */
    var shadow = 1f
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
        val oldFloor = floorY
        screenW = width
        screenTop = top
        floorY = floor
        if (!placed) {
            placed = true
            x = width * 0.5f
            y = floor
            perchY = floor
        } else {
            if (abs(perchY - oldFloor) < 1f) {
                perchY = floor
                if (!dragging) y = floor
            }
            perchY = perchY.coerceIn(minY, floor)
            x = x.coerceIn(-unit * 2, width + unit * 2)
            y = y.coerceIn(minY, floor)
        }
    }

    fun update(dtIn: Float) {
        val dt = dtIn.coerceIn(0f, 0.05f)
        time += dt

        if (dragging) {
            updateDrag(dt)
        } else {
            if (thinking && current !is Tinker) {
                current?.end()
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
            rem -= h
        }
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

    fun beginDrag(px: Float, py: Float) {
        wakeIfSleeping()
        current?.end()
        current = null
        dragging = true
        dragGrabX = x - px
        dragGrabY = y - py
        dragPrevX = x
        dragVx = 0f
        dragTime = 0f
        sy.value = 1.22f
        sx.value = 0.86f
        tiltPivot = 9f
        spawnBang()
    }

    fun dragTo(px: Float, py: Float) {
        if (!dragging) return
        x = px + dragGrabX
        y = min(py + dragGrabY, floorY)
    }

    fun endDrag(vx: Float, vy: Float) {
        if (!dragging) return
        dragging = false
        tilt.target = 0f
        current = Fall(vx, vy)
    }

    /** 클로드가 보낸 행동 목록을 실행해요 */
    fun command(cmds: List<PetCommand>) {
        val acts = ArrayList<Activity>()
        for (c in cmds) acts.addAll(toActivities(c))
        if (acts.isEmpty()) return
        queue.clear()
        queue.addAll(acts)
        val cur = current
        if (cur != null && !dragging && cur.autonomous && (cur as? Tinker)?.untilDoneThinking != true) {
            cur.end()
            current = null
        } else if (cur is Sleep) {
            cur.wake()
        }
    }

    /** 클로드에게 보낼 내 상태 한 줄 */
    fun describe(): String {
        val fx = x / screenW
        val fy = (y - screenTop) / max(1f, floorY - screenTop)
        val where = when {
            fy > 0.98f -> "바닥"
            fy < 0.3f -> "화면 위쪽"
            else -> "화면 중간 높이"
        }
        val side = when {
            fx < 0.2f -> "왼쪽 가장자리 근처"
            fx > 0.8f -> "오른쪽 가장자리 근처"
            fx in 0.4f..0.6f -> "가운데"
            fx < 0.5f -> "왼쪽"
            else -> "오른쪽"
        }
        val mode = when {
            isSleeping -> "자는 중"
            isHidden -> "가장자리에 숨어 있는 중"
            !roaming -> "제자리에 머무는 중"
            time < wanderLockUntil -> "부탁받은 자리 근처에 있는 중"
            else -> "자유롭게 돌아다니는 중"
        }
        return "x=%.2f y=%.2f (%s, %s), %s".format(fx, fy, side, where, mode)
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
    // 내부
    // ─────────────────────────────────────────────────────

    private val minX get() = unit * 5f
    private val maxX get() = screenW - unit * 5f
    private val minY get() = screenTop + unit * 12f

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
        val s = current as? Sleep ?: return false
        s.wake()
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
            canWander && r < 0.36f -> Walk(randomX(), run = rnd.nextFloat() < 0.12f)
            r < 0.50f -> Hop(count = if (rnd.nextFloat() < 0.3f) 2 else 1)
            r < 0.63f -> Look()
            r < 0.82f -> Tinker(rnd.range(2.5f, 5f))
            r < 0.88f -> Sleep(rnd.range(8f, 18f))
            canWander && r < 0.93f -> Peek(null, rnd.range(4f, 8f))
            else -> Idle(rnd.range(2f, 4f))
        }
    }

    private fun randomX(): Float {
        val lo = minX
        val hi = max(lo + 1f, maxX)
        var t = rnd.range(lo, hi)
        if (abs(t - x) < screenW * 0.15f) t = if (x < screenW / 2) min(hi, x + screenW * 0.3f) else max(lo, x - screenW * 0.3f)
        return t
    }

    private fun toActivities(c: PetCommand): List<Activity> {
        val h = floorY - screenTop
        return when (c.type) {
            "move_to" -> listOfNotNull(moveTo(c.x?.let { it * screenW } ?: x, c.y?.let { screenTop + it * h } ?: perchY))
            "move_by" -> listOfNotNull(moveTo(x + (c.dx ?: 0f) * screenW, perchY + (c.dy ?: 0f) * h))
            "hop" -> listOf(Hop(count = 1))
            "dance" -> listOf(Hop(count = 4, height = 6f, dance = true))
            "look_around" -> listOf(Look())
            "tinker" -> listOf(Tinker((c.seconds ?: 3f).coerceIn(1f, 60f)))
            "sleep" -> listOf(Sleep(c.seconds?.coerceIn(2f, 3600f) ?: Float.MAX_VALUE))
            "wake_up" -> { wakeIfSleeping(); emptyList() }
            "hide" -> {
                wanderLockUntil = time + 180f
                listOf(Peek(c.side, if (roaming) 25f else Float.MAX_VALUE))
            }
            "surprised" -> listOf(Surprised())
            "greet" -> listOf(Hop(count = 1, height = 5f, happy = true))
            "stay" -> { roaming = false; emptyList() }
            "roam" -> { roaming = true; wanderLockUntil = 0f; emptyList() }
            else -> emptyList()
        }
    }

    private fun moveTo(tx: Float, ty: Float): Activity? {
        wanderLockUntil = time + 180f
        val cx = tx.coerceIn(minX, maxX)
        val cy = ty.coerceIn(minY, floorY)
        if (abs(cx - x) < unit && abs(cy - perchY) < unit) return null
        return if (abs(cy - perchY) < unit * 3f) {
            Walk(cx, run = abs(cx - x) > screenW * 0.45f)
        } else {
            Hop(toX = cx, toY = cy, count = 1, height = 10f)
        }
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
            p.vy += p.gravity * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
        }
    }

    private fun spawnSparks(px: Float, py: Float) {
        repeat(3) {
            particles.add(
                Particle(
                    px, py,
                    rnd.range(-14f, 14f) * unit, rnd.range(-26f, -14f) * unit,
                    0.32f, Particle.SPARK, gravity = 160f * unit,
                ),
            )
        }
    }

    private fun spawnZ() {
        particles.add(
            Particle(
                x + facing * unit * 3.5f, y - unit * 8.5f,
                unit * 2.2f, -unit * 4.5f, 2.2f, Particle.Z,
            ),
        )
    }

    private fun spawnBang() {
        particles.add(Particle(x + unit * 4.5f, y - unit * 12f, 0f, -unit * 2f, 0.55f, Particle.BANG))
    }

    private fun spawnHeart() {
        particles.add(Particle(x, y - unit * (pose.height + 3f), 0f, -unit * 4f, 1.1f, Particle.HEART))
    }

    private fun spawnDust() {
        for (s in intArrayOf(-1, 1)) {
            particles.add(Particle(x + s * unit * 4f, y - unit * 0.5f, s * unit * 10f, -unit * 3f, 0.35f, Particle.DUST, gravity = 20f * unit))
        }
    }

    // ─────────────────────────────────────────────────────
    // 행동들
    // ─────────────────────────────────────────────────────

    abstract inner class Activity {
        var started = false
        var autonomous = false
        var t = 0f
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

    /** 옆모습으로 걷기 / 뛰기 */
    inner class Walk(private val tx: Float, private val run: Boolean) : Activity() {
        private var dir = 0
        private var v = 0f
        private var traveled = 0f
        private var turnLeft = 0f
        private var settle = -1f
        override fun start() {
            dir = sign(tx - x).toInt()
            turnLeft = if (dir != facing) 0.16f else 0.06f
            turn(dir)
            tiltPivot = 4f
            shadow = 1f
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
            val maxV = (if (run) 26f else 10f) * unit
            val remaining = abs(tx - x)
            val targetV = min(maxV, remaining * 5f + unit * 2f)
            v += (targetV - v) * min(1f, dt * 7f)
            val stepLen = min(remaining, v * dt)
            x += dir * stepLen
            traveled += stepLen
            val stride = unit * (if (run) 1.5f else 1.15f)
            val cycle = traveled / stride
            pose = Sprites.SIDE_WALK[floor(cycle).toInt().mod(4)]
            val s = sin(cycle * PI.toFloat() / 2f)
            bob = -0.35f * s * s
            tilt.target = if (run) dir * 5f else dir * 1.5f
            if (remaining - stepLen < 0.5f) {
                x = tx
                settle = 0f
                sx.value = 1.1f
                sy.value = 0.9f
            }
            return false
        }
    }

    /** 점프: 웅크리기 → 팔 들고 쭉 늘어나며 도약 → 공중 → 찌그러지며 착지 */
    inner class Hop(
        private val toX: Float? = null,
        private val toY: Float? = null,
        private var count: Int = 1,
        private val height: Float = 8f,
        private val dance: Boolean = false,
        private val happy: Boolean = false,
    ) : Activity() {
        private var phase = 0 // 0 웅크림, 1 공중, 2 착지
        private var pt = 0f
        private var x0 = 0f
        private var y0 = 0f
        private var tx = 0f
        private var ty = 0f
        private var dur = 0.5f
        private var first = true
        private var hearted = false

        override fun start() {
            tiltPivot = 4f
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
            x0 = x
            y0 = y
            tx = toX ?: x
            ty = toY ?: perchY
            val dist = abs(tx - x0) + abs(ty - y0)
            dur = (0.5f + 0.35f * dist / max(1f, screenW)).coerceAtMost(1.0f)
            sx.target = 1f
            sy.target = 1f
            sx.value = 0.8f
            sy.value = 1.32f
            hearted = false
            if (dance) facing = -facing
            if (tx != x0) facing = if (tx > x0) 1 else -1
        }

        override fun step(dt: Float): Boolean {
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
                    val h = unit * height + max(0f, y0 - ty) * 0.35f
                    x = x0 + (tx - x0) * p
                    y = y0 + (ty - y0) * p - 4f * h * p * (1f - p)
                    pose = if (p < 0.62f) Sprites.ARMS_UP else Sprites.ARMS_MID
                    eyes = when {
                        happy || dance -> Eyes.HAPPY
                        p < 0.3f -> Eyes.TALL
                        else -> Eyes.OPEN
                    }
                    shadow = (1f - (perchY - y) / (unit * 14f)).coerceIn(0.25f, 1f)
                    if (dance) tilt.target = sin(p * PI.toFloat()) * 10f * facing
                    // 하트는 제일 높이 올라갔을 때 머리 위에서 퐁
                    if ((dance || happy) && !hearted && p >= 0.5f) {
                        hearted = true
                        spawnHeart()
                    }
                    if (p >= 1f) {
                        x = tx
                        y = ty
                        perchY = ty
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
    }

    /** 두리번두리번 */
    inner class Look : Activity() {
        private val seq = listOf(1 to 0.9f, 0 to 0.35f, -1 to 0.9f, 0 to 0.3f)
        private val baseDir = facing
        private var idx = -1
        private var acc = 0f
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
            acc += dt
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
                            spawnSparks(x + facing * unit * 8.5f * sx.value, y - unit * 0.5f)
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

    /** 화면 가장자리에 반쯤 숨어서 빼꼼 */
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
                else -> x < screenW / 2
            }
            val edge = if (left) unit * 0.5f else screenW - unit * 0.5f
            walk = Walk(edge, run = abs(edge - x) > screenW * 0.45f).also { it.started = true; it.start() }
        }
        override fun step(dt: Float): Boolean {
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
            val peek = sin(hideT * 0.9f)
            bob = if (peek > 0.85f) -0.5f else 0f
            return hideT >= duration
        }
        override fun end() {
            hiding = false
            bob = 0f
            // 너무 가장자리에 남지 않게 살짝 안쪽으로
            if (x < minX || x > maxX) queue.addFirst(Walk(x.coerceIn(minX, maxX), run = false))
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

    /** 내려놓았을 때 떨어지기 */
    inner class Fall(vx0: Float, vy0: Float) : Activity() {
        private var vx = vx0.coerceIn(-unit * 45f, unit * 45f)
        private var vy = vy0.coerceIn(-unit * 60f, unit * 60f)
        private var landed = -1f
        override fun start() {
            tiltPivot = 4f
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
            if (x < minX) { x = minX; vx = -vx * 0.5f }
            if (x > maxX) { x = maxX; vx = -vx * 0.5f }
            if (abs(vx) > unit * 3f) facing = if (vx > 0) 1 else -1
            pose = if (vy < 0f) Sprites.ARMS_UP else Sprites.ARMS_MID
            eyes = Eyes.TALL
            tilt.target = (vx / unit * 0.5f).coerceIn(-20f, 20f)
            shadow = (1f - (floorY - y) / (unit * 30f)).coerceIn(0f, 1f)
            if (y >= floorY) {
                y = floorY
                perchY = floorY
                val impact = min(1f, vy / (unit * 90f))
                sx.value = 1.15f + 0.3f * impact
                sy.value = 0.82f - 0.2f * impact
                tilt.target = 0f
                landed = 0f
                spawnDust()
            }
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
    val gravity: Float = 0f,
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

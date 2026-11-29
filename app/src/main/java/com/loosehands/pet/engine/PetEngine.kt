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
        private var uidSeq = 1
    }

    /** 펫마다 다른 번호(친구끼리 구분용) */
    val uid = uidSeq++
    var name = "펫"

    // ── 친구들과 사는 세상(PetWorld)이 연결해 줘요 ─────────
    internal var onPlay: ((PetEngine, String?, String?) -> Unit)? = null
    internal var onGather: ((PetEngine) -> Unit)? = null
    internal var friendsNote: (() -> String)? = null
    internal var onBall: ((PetEngine) -> Unit)? = null
    internal var toyNote: (() -> String)? = null
    internal var phoneNote: (() -> String)? = null
    internal var onCinema: ((Boolean) -> Unit)? = null

    // ── 영화관 모드 ────────────────────────────────────
    /** 영화관 자리(바닥 위 위치). null이면 영화관 모드가 아니에요 */
    private var seat: Float? = null
    val isWatching get() = current is Watch
    val hasSeat get() = seat != null

    // ── 폰 상태(PetWorld가 배터리와 시간을 보고 정해줘요) ─────────
    /** 기운 없음: 0 쌩쌩, 1 배터리가 얼마 없어서 지침, 2 거의 꺼져가서 녹초 */
    var tiredness = 0
        internal set
    /** 밤이라 졸려요 */
    var sleepy = false
        internal set
    /** 걷는 빠르기 배율 */
    private val pace get() = when {
        tiredness >= 2 -> 0.45f
        tiredness == 1 -> 0.6f
        sleepy -> 0.85f
        else -> 1f
    }
    /** 놀고 싶은 정도(0~1). 친구랑 놀기, 공 쫓기 확률에 곱해요 */
    val playfulness get() = when {
        tiredness >= 2 -> 0f
        tiredness == 1 -> 0.3f
        sleepy -> 0.5f
        else -> 1f
    }
    /** 평소 눈: 지치거나 졸리면 반쯤 감겨요 */
    private fun restEyes() = if (tiredness > 0 || sleepy) Eyes.DROWSY else Eyes.OPEN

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
    private var walkCarry = 0f

    private var nextBlink = 2f
    private var blinkEnd = 0f
    private var eyeOverride: Eyes? = null
    private var eyeOverrideEnd = 0f

    val isDragging get() = dragging
    val isSleeping get() = current is Sleep || (current as? SocialAct)?.duet?.kind == Social.SLEEP_TOGETHER
    val isHidden get() = (current as? Peek)?.hiding == true
    val isFree get() = free
    /** 지금 하고 있는 행동 이름(점검/디버그용) */
    val activityName: String get() = (current?.javaClass?.simpleName ?: "-") + ((current as? SocialAct)?.duet?.kind?.let { ":$it" } ?: "")
    /** 들려 있거나, 던져져서 떨어지거나, 벽에 달라붙는 중(빠르게 움직이는 때) */
    val isAirborne get() = dragging || current is Fall || current is Drop || current is Attach
    /** 지금 면 위에서의 위치 */
    val pos get() = s
    /** 테두리 한 바퀴 위에서의 위치 */
    fun ppos() = perimeterPos(surface, s)
    /** 돌아다녀도 되는 상태인지(가만히 있으라고 했거나 부탁받은 자리면 안 돼요) */
    fun canMove() = roaming && time >= wanderLockUntil
    val isAutoWalking get() = (current as? Walk)?.autonomous == true
    val autoSleepRemaining get() = (current as? Sleep)?.takeIf { it.autonomous }?.remaining ?: 0f
    val currentDuet get() = (current as? SocialAct)?.duet
    val canBeInterrupted get() = !dragging && current?.interruptible != false
    val isPlayingBall get() = current is PlayBall
    /** 공놀이에 끼어들 수 있는 상태(혼자 놀거나 자고 있을 때) */
    fun canPlayBall(): Boolean {
        if (dragging || thinking || free || queue.isNotEmpty() || !canMove() || tiredness >= 2 || seat != null) return false
        val c = current ?: return true
        return c.autonomous && c.interruptible && c !is SocialAct && c !is PlayBall
    }
    /** 혼자 놀고 있어서 친구랑 놀 수 있는 상태 */
    val isSocialAvailable: Boolean
        get() {
            if (dragging || thinking || free || queue.isNotEmpty() || tiredness >= 2 || seat != null) return false
            val c = current ?: return true
            return c.autonomous && c.interruptible && c !is SocialAct && c !is Sleep && c !is PlayBall
        }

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
            // 여러 마리가 한자리에 겹쳐 나오지 않게 바닥 아무 데나
            s = len(FLOOR) * rnd.range(0.15f, 0.85f)
        } else if (!free) {
            // 벽 길이가 바뀌면(키보드 등) 비율대로 옮겨요. 숨어 있거나 막 떨어져서 범위 밖이어도
            // 억지로 안쪽으로 끌어당기지 않아요(툭 튀어 보이니까)
            val newLen = len(surface)
            if (abs(newLen - oldLen) > 0.5f) s *= newLen / oldLen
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
                // 하던 길(모서리 돌기 예약 등)은 버려요. 대답이 오면 새로 시킬 테니까요
                queue.clear()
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

    /**
     * 지금 그림을 요약한 숫자. 창 왼쪽 위(ox, oy) 기준으로 그림이 눈에 띄게 달라지면 바뀌어요.
     * 그대로면 창을 다시 그리지 않아요(가만히 있을 때 화면 합성 부담을 줄여서 영상 볼 때 안 버벅이게요).
     */
    fun drawKey(ox: Float, oy: Float): Long {
        var h = System.identityHashCode(pose).toLong()
        h = mixKey(h, if (pose.hasEyes) displayEyes.ordinal else -1)
        h = mixKey(h, facing)
        h = mixKey(h, (sx.value * 512f).roundToInt())
        h = mixKey(h, (sy.value * 512f).roundToInt())
        h = mixKey(h, (tilt.value * 4f).roundToInt())
        h = mixKey(h, (angle.value * 4f).roundToInt())
        h = mixKey(h, (bob * 32f).roundToInt())
        h = mixKey(h, (tiltPivot * 4f).roundToInt())
        h = mixKey(h, ((x - ox) * 2f).roundToInt())
        h = mixKey(h, ((y - oy) * 2f).roundToInt())
        h = mixKey(h, (shadow * 38f).toInt())
        h = mixKey(h, ((shadowX - ox) * 2f).roundToInt())
        h = mixKey(h, ((shadowY - oy) * 2f).roundToInt())
        h = mixKey(h, shadowAngle.roundToInt())
        return h
    }

    private fun mixKey(h: Long, v: Int) = h * 1000003L + v

    /** 펫을 톡 건드렸을 때 */
    fun poke() {
        if (dragging) return
        if (wakeIfSleeping()) return
        (current as? SocialAct)?.let { it.duet.aborted = true }
        sy.value = 0.82f
        sx.value = 1.14f
        flashEyes(Eyes.CLOSED, 0.4f)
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
        enqueue(acts)
    }

    /** 친구 곁으로 오기(다들 모여!) */
    fun comeTo(target: PetEngine, offsetUnits: Float) {
        if (dragging) return
        wanderLockUntil = time + 180f
        val (sf, v) = perimToSurface(target.ppos() + offsetUnits * unit)
        val dist = abs(delta(ppos(), perimeterPos(sf, v)))
        enqueue(listOf(Travel(sf, v, run = dist > screenW * 0.45f), Hop(count = 1, height = 5f, happy = true)))
    }

    /** 그냥 서 있는 중인지(친구랑 겹쳐 있으면 살짝 비켜서려고) */
    val isIdle get() = !dragging && !free && queue.isEmpty() && (current as? Idle)?.autonomous == true

    /** 친구랑 겹쳐 서 있을 때 한 발짝 비켜서기 */
    fun nudge(dir: Int) {
        if (!isIdle) return
        val target = (s + dir * unit * 10f).coerceIn(0f, len(surface))
        current?.end()
        current = Walk(target, run = false).also { it.autonomous = true }
    }

    /** 같이 놀 친구가 없을 때 갸웃 */
    fun shrug() {
        emitQuestion()
        flashEyes(Eyes.BLINK, 0.3f)
    }

    // ── 폰 상태가 바뀌었을 때(PetWorld가 마리마다 조금씩 시간차를 두고 불러요) ──

    /** 영화관 모드: 바닥의 이 x 위치(화면 px)에 앉아서 화면을 봐요 */
    internal fun takeSeat(px: Float) {
        val first = seat == null
        seat = px - margin
        if (!first) return
        // "가만히 있어" 같은 예전 부탁은 잊고 자리로 가요
        roaming = true
        wanderLockUntil = 0f
        val cur = current
        if (dragging || cur == null || !cur.autonomous) return
        if (cur is Sleep) {
            queue.clear()
            cur.wake()
        } else if (cur.interruptible && cur !is SocialAct) {
            queue.clear()
            cur.end()
            current = null
        }
    }

    /** 영화 끝: 일어나서 기지개 */
    internal fun leaveSeat() {
        if (seat == null) return
        seat = null
        if (current is Watch && queue.isEmpty()) queue.add(Stretch(small = false).also { it.autonomous = true })
    }

    /** 충전기를 꽂았어요: 번쩍! 기운이 나서 콩콩 */
    fun onPowerUp() = react(listOf(PowerUp(), Hop(count = 2, height = 7f, happy = true)))

    /** 충전이 다 됐어요 */
    fun onFullCharge() = react(listOf(Hop(count = 1, height = 6f, happy = true)))

    /** 충전기를 뺐어요: 어? */
    fun onUnplugged() {
        if (dragging || free || isSleeping) return
        emitQuestion()
    }

    /** 배터리가 얼마 안 남았어요: 털썩 주저앉아 한숨 */
    fun onLowBattery() = react(listOf(Sigh()))

    /** 한참 꺼져 있던 화면이 켜졌어요: 기지개. 밤에 자고 있으면 그냥 계속 자요 */
    fun onWakeUp(): Boolean {
        if (sleepy && isSleeping) return false
        return react(listOf(Stretch(small = false)))
    }

    /**
     * 혼자 놀고 있을 때만 하던 걸 멈추고 반응해요. 사용자가 시킨 일, 친구랑 노는 중, 들려 있을 땐 안 해요.
     * 자고 있으면 깨서 해요.
     */
    private fun react(acts: List<Activity>): Boolean {
        if (dragging || thinking || free) return false
        val cur = current
        if (cur != null && (!cur.autonomous || cur is SocialAct)) return false
        if (queue.any { !it.autonomous }) return false
        for (a in acts) a.autonomous = true
        queue.clear()
        if (cur is Sleep) {
            cur.wake()
        } else if (cur != null && cur.interruptible) {
            // end()가 뒷정리 걸음(숨었다 나오기 등)을 넣을 수 있어서 그 뒤에 이어 붙여요
            cur.end()
            current = null
        }
        // 모서리 돌기나 점프 중이면 그게 끝나고 바로 해요
        queue.addAll(acts)
        return true
    }

    private fun enqueue(acts: List<Activity>) {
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
            current is Watch -> "영화관 모드라 친구들이랑 바닥에 앉아 화면을 보는 중"
            isSleeping -> "자는 중"
            isHidden -> "가장자리에 숨어 있는 중"
            !roaming -> "제자리에 머무는 중"
            time < wanderLockUntil -> "부탁받은 자리 근처에 있는 중"
            else -> "자유롭게 돌아다니는 중"
        }
        val social = (current as? SocialAct)?.let { ", 지금 ${withJosa(it.partnerName)} ${it.duet.kind.label} 하는 중" } ?: ""
        val friends = friendsNote?.invoke()?.takeIf { it.isNotEmpty() }?.let { " / 친구들: $it" } ?: ""
        val toy = toyNote?.invoke()?.takeIf { it.isNotEmpty() }?.let { " / $it" } ?: ""
        val playing = if (current is PlayBall) ", 지금 공놀이 하는 중" else ""
        val phone = phoneNote?.invoke()?.takeIf { it.isNotEmpty() }?.let { " / $it" } ?: ""
        return "%s에 있음 (x=%.2f y=%.2f), %s%s%s%s%s%s".format(where, fx, fy, mode, social, playing, friends, toy, phone)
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

    /**
     * 지금 그려지는 펫 몸(그림자 포함)이 화면에서 차지하는 사각형 [left, top, right, bottom].
     * 오버레이 창을 이 크기에 딱 맞춰서, 펫 주변 빈 곳은 터치가 아래 앱으로 가게 해요.
     */
    fun bounds(out: FloatArray) {
        var minX = 0f
        var minY = -1f
        var maxX = 0f
        var maxY = 0f
        val cs = cells()
        for (i in cs.indices) {
            val c = cs[i]
            minX = min(minX, c.x)
            maxX = max(maxX, c.x + c.w)
            minY = min(minY, c.y)
            maxY = max(maxY, c.y + c.h)
        }
        val u = unit
        val fs = sx.value * facing
        val ys = sy.value
        val ta = Math.toRadians(tilt.value.toDouble())
        val ct = cos(ta).toFloat()
        val st = sin(ta).toFloat()
        val aa = Math.toRadians(angle.value.toDouble())
        val ca = cos(aa).toFloat()
        val sa = sin(aa).toFloat()
        val pivot = -tiltPivot * u
        // 매 프레임 불리니까 객체를 만들지 않게 out에 바로 넣어요
        out[0] = Float.MAX_VALUE
        out[1] = Float.MAX_VALUE
        out[2] = -Float.MAX_VALUE
        out[3] = -Float.MAX_VALUE
        for (k in 0 until 4) {
            val lx = (if (k % 2 == 0) minX else maxX) * u * fs
            val ly = (if (k < 2) minY else maxY) * u * ys
            // 기울기(피벗 기준) → 들썩임 → 면 회전 → 발 위치
            val dy = ly - pivot
            val tx = lx * ct - dy * st
            val ty = lx * st + dy * ct + pivot + bob * u
            grow(out, x + tx * ca - ty * sa, y + tx * sa + ty * ca)
        }
        // 높이 뛰었을 땐 그림자까지 넣으면 범위가 세로로 길어져서, 가까이 있을 때만 넣어요
        if (shadow > 0.7f) {
            val w = 4.2f * u * abs(sx.value)
            val sa2 = Math.toRadians(shadowAngle.toDouble())
            val dx = cos(sa2).toFloat()
            val dy = sin(sa2).toFloat()
            grow(out, shadowX + dx * w - dy * 0.5f * u, shadowY + dy * w + dx * 0.5f * u)
            grow(out, shadowX - dx * w + dy * 0.5f * u, shadowY - dy * w - dx * 0.5f * u)
        }
    }

    private fun grow(out: FloatArray, px: Float, py: Float) {
        if (px < out[0]) out[0] = px
        if (py < out[1]) out[1] = py
        if (px > out[2]) out[2] = px
        if (py > out[3]) out[3] = py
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

    /** 한 바퀴 위치 → (면, 면 위 위치) */
    private fun perimToSurface(p: Float): Pair<Int, Float> {
        val l = perimeter
        var q = ((p % l) + l) % l
        for (i in 0..3) {
            if (q <= len(i)) return i to q
            q -= len(i)
        }
        return FLOOR to 0f
    }

    /** from에서 to까지 한 바퀴 길 위의 가장 짧은 거리(부호 있음, +는 facing=1 방향) */
    private fun delta(from: Float, to: Float): Float {
        val l = perimeter
        var d = (to - from) % l
        if (d > l / 2f) d -= l
        if (d < -l / 2f) d += l
        return d
    }

    private fun withJosa(n: String): String {
        val last = n.lastOrNull() ?: return n + "랑"
        if (last !in '가'..'힣') return n + "랑"
        return n + if ((last - '가') % 28 != 0) "이랑" else "랑"
    }

    /** 친구와 만날 자리를 정해요. 이 펫이 role 0, other가 role 1. */
    internal fun planDuet(d: Duet, other: PetEngine, force: Boolean): Boolean {
        val gap = d.kind.gap * unit
        val pa = ppos()
        val pb = other.ppos()
        val dd = delta(pa, pb)
        var dir = if (dd >= 0f) 1f else -1f
        var moveA = force || canMove()
        var moveB = d.kind.twoSided && (force || other.canMove())
        if (d.kind == Social.STACK) { moveA = false; moveB = true }
        if (d.kind == Social.SLEEP_TOGETHER) moveB = false
        val sf: Int
        val sA: Float
        val sB: Float
        when {
            moveA && moveB -> {
                val (csf, cv) = perimToSurface(pa + dd / 2f)
                val l = len(csf)
                if (l < gap + unit * 2f) return false
                val c = cv.coerceIn(gap / 2f, l - gap / 2f)
                sf = csf
                sA = c - dir * gap / 2f
                sB = c + dir * gap / 2f
            }
            moveA -> {
                sf = other.surface
                val l = len(sf)
                var v = other.s - dir * gap
                if (v < 0f || v > l) { dir = -dir; v = other.s - dir * gap }
                if (v < 0f || v > l) return false
                sA = v
                sB = other.s
            }
            moveB -> {
                sf = surface
                val l = len(sf)
                var v = s + dir * gap
                if (v < 0f || v > l) { dir = -dir; v = s + dir * gap }
                if (v < 0f || v > l) return false
                sA = s
                sB = v
            }
            else -> {
                if (other.surface != surface) return false
                val g = abs(other.s - s)
                if (g > gap * 1.6f || g < gap * 0.5f) return false
                sf = surface
                sA = s
                sB = other.s
            }
        }
        d.spotSf = sf
        d.spotS[0] = sA
        d.spotS[1] = sB
        return true
    }

    /** 공놀이 시작(공을 쫓아가요) */
    internal fun startBall(b: Ball, kickFirst: Boolean = false) {
        wakeIfSleeping()
        current?.end()
        queue.clear()
        current = PlayBall(b, kickFirst).also { it.autonomous = true }
        lastAutoWasIdle = false
    }

    /** 공을 머리 위에 이고 있을 때 공 가운데 위치 */
    internal fun holdPoint(r: Float, out: FloatArray) {
        val a = Math.toRadians(angle.value.toDouble())
        val h = (pose.height * sy.value - bob) * unit + r * 0.9f
        out[0] = x + sin(a).toFloat() * h
        out[1] = y - cos(a).toFloat() * h
    }

    /** 날아온 공에 맞았을 때 */
    internal fun bonk() {
        if (free || dragging) return
        sy.value = 0.8f
        sx.value = 1.2f
        flashEyes(Eyes.TALL, 0.35f)
        if (rnd.nextFloat() < 0.4f) spawnBang()
    }

    /** 친구와 같이 놀기 시작 */
    internal fun startSocial(d: Duet, role: Int, auto: Boolean) {
        current?.end()
        queue.clear()
        current = SocialAct(d, role).also { it.autonomous = auto }
        lastAutoWasIdle = false
    }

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
        seat?.let { return cinemaNext(it) }
        if (!lastAutoWasIdle) {
            lastAutoWasIdle = true
            return Idle(rnd.range(1.2f, 3.6f))
        }
        lastAutoWasIdle = false
        val canWander = roaming && time >= wanderLockUntil
        val r = rnd.nextFloat()
        if (tiredness >= 2) {
            // 녹초: 바닥으로 내려와서 거의 자요
            return when {
                canWander && surface != FLOOR -> Drop()
                r < 0.75f -> Sleep(rnd.range(25f, 50f))
                r < 0.85f -> Sigh()
                else -> Idle(rnd.range(3f, 6f))
            }
        }
        if (tiredness == 1) {
            // 지침: 조금만 움직이고 자주 쉬어요
            return when {
                canWander && r < 0.16f -> randomTravel()
                r < 0.26f -> Sigh()
                r < 0.36f -> Look()
                r < 0.58f -> Sleep(rnd.range(12f, 25f))
                canWander && surface != FLOOR && r < 0.72f -> Drop()
                else -> Idle(rnd.range(3f, 6f))
            }
        }
        if (sleepy) {
            // 밤: 하품하고 꾸벅꾸벅, 잠을 오래 자요
            return when {
                canWander && r < 0.2f -> randomTravel()
                r < 0.3f -> Stretch(small = true)
                r < 0.38f -> Look()
                r < 0.45f -> Tinker(rnd.range(2f, 4f))
                r < 0.75f -> Sleep(rnd.range(20f, 50f))
                else -> Idle(rnd.range(3f, 6f))
            }
        }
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

    /** 영화관 모드: 자리로 가서 앉아요(부탁받고 비켜 있는 중이면 그 자리에서 봐요) */
    private fun cinemaNext(st: Float): Activity {
        if (free) return Idle(0.3f)
        if (!canMove()) return if (surface == FLOOR) Watch() else Idle(rnd.range(2f, 4f))
        // 벽이나 천장에 있으면 폴짝 떨어져서 내려와요
        if (surface != FLOOR) return Drop()
        val target = st.coerceIn(0f, len(FLOOR))
        if (abs(s - target) > unit * 0.8f) return Walk(target, run = abs(s - target) > screenW * 0.4f)
        return Watch()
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
        // 기운 없거나 졸리면 천장까진 안 올라가요
        val sf2 = if (sf == CEILING && (tiredness > 0 || sleepy)) FLOOR else sf
        var v = rnd.range(0f, len(sf2))
        if (sf2 == surface && abs(v - s) < len(sf2) * 0.2f) v = if (s < len(sf2) / 2) len(sf2) * 0.8f else len(sf2) * 0.2f
        val dist = abs(perimeterPos(sf2, v) - perimeterPos(surface, s))
        val run = tiredness == 0 && !sleepy && min(dist, perimeter - dist) > screenW * 0.9f && rnd.nextFloat() < 0.4f
        return Travel(sf2, v, run = run)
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
            "play" -> listOf(Request { onPlay?.invoke(this, c.game, c.with) ?: shrug() })
            "gather" -> listOf(Request { onGather?.invoke(this) ?: shrug() })
            "ball" -> listOf(Request { onBall?.invoke(this) ?: shrug() })
            "movie_on" -> listOf(Request { onCinema?.invoke(true) ?: shrug() })
            "movie_off" -> listOf(Request { onCinema?.invoke(false) ?: shrug() })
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

    private fun emitNote() = emit(rnd.range(-2f, 2f) * unit, -unit * (pose.height + 2f), unit * 1.5f, -unit * 4f, 1.2f, Particle.NOTE)

    private fun emitQuestion() = emit(unit * 3.5f, -unit * (pose.height + 2.5f), 0f, -unit * 1.5f, 1.0f, Particle.QUESTION)

    /** 친구와 나 사이, 머리 높이쯤에 파티클 */
    private fun emitBetween(other: PetEngine, kind: Int, life: Float) {
        val hx = (localX(0f, -unit * 9f) + other.localX(0f, -unit * 9f)) / 2f
        val hy = (localY(0f, -unit * 9f) + other.localY(0f, -unit * 9f)) / 2f
        particles.add(Particle(hx, hy, rotX(0f, -unit * 3f), rotY(0f, -unit * 3f), life, kind))
    }

    private var nextSweat = 0f

    /** 땀 한 방울: 머리 옆에서 뒤쪽으로 톡 튀어서 떨어져요 */
    private fun sweat() = emit(
        -facing * unit * 3.6f, -unit * (pose.height - 1f),
        -facing * unit * rnd.range(3f, 6f), -unit * rnd.range(2f, 4f),
        0.7f, Particle.SWEAT, lg = 40f * unit,
    )

    /** 땀 삐질삐질(대충 interval초마다 한 방울) */
    private fun dripSweat(interval: Float) {
        if (time < nextSweat) return
        sweat()
        nextSweat = time + interval * rnd.range(0.7f, 1.3f)
    }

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
            eyes = restEyes()
            bob = 0f
            // 지치면 살짝 처져서 느리게 숨쉬어요
            val slump = if (tiredness > 0) 0.05f else 0f
            val br = if (tiredness > 0 || sleepy) 1.5f else 2.3f
            sy.target = 1f - slump + 0.018f * sin(t * br)
            sx.target = 1f + slump * 0.6f - 0.012f * sin(t * br)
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
                    plan.add(Walk(0f, run, chain = true, toEnd = dir))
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
        /** 0이 아니면 숫자 대신 "지금 면의 끝"(1: 끝, -1: 처음)까지 가요. 걷는 중에 벽 길이가 바뀌어도 정확히 끝에 닿아요 */
        private val toEnd: Int = 0,
    ) : Activity() {
        private var dir = 0
        private var v = 0f
        private var traveled = 0f
        private var turnLeft = 0f
        private var settle = -1f
        private var tgt = 0f
        private fun currentTarget(): Float = when {
            toEnd > 0 -> len(surface)
            toEnd < 0 -> 0f
            allowOver -> target
            else -> target.coerceIn(0f, len(surface))
        }

        override fun start() {
            tgt = currentTarget()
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
            // 걷는 중에 키보드로 벽 길이가 바뀌어도 지금 끝을 넘어가지 않게 매번 맞춰요
            tgt = if (toEnd != 0) currentTarget() else if (allowOver) tgt else tgt.coerceIn(0f, len(surface))
            val diff = tgt - s
            // 벽 길이가 바뀌어서 목표를 지나쳤으면 돌아서요(억지로 끌어당기지 않아요)
            val want = if (diff >= 0f) 1 else -1
            if (abs(diff) >= 0.5f && want != dir) {
                dir = want
                turn(dir)
            }
            val climb = if (surface == FLOOR) 1f else 0.75f
            val maxV = (if (run) 26f else 10f) * unit * climb * pace
            val remaining = abs(diff)
            eyes = restEyes()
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
        private val move = CornerMove(dir, run)
        /** 안전장치: 면 끝에 와 있지 않으면(앞 걸음이 중간에 끊긴 경우) 돌지 않아요. 돌면 순간이동해요 */
        private var skip = false
        override fun start() {
            val end = if (dir > 0) len(surface) else 0f
            skip = free || abs(s - end) > unit
            if (!skip) move.begin()
        }
        override fun step(dt: Float) = skip || move.step(dt)
        override fun end() {
            if (!skip) move.finishIfNeeded()
        }
    }

    /** 모서리 돌기 계산(걷기/술래잡기 등에서 같이 써요) */
    private inner class CornerMove(private val dir: Int, private val run: Boolean) {
        private var from = 0
        private var to = 0
        private var a0 = 0f
        private var a1 = 0f
        private var dur = 0.4f
        private var t = 0f
        private var done = false
        fun begin() {
            from = surface
            to = if (dir > 0) (from + 1) % 4 else (from + 3) % 4
            a0 = angleNear(baseAngle(from), angle.value)
            a1 = a0 + if (dir > 0) -90f else 90f
            dur = if (run) 0.26f else 0.42f
            t = 0f
            done = false
            free = true
            lift = 0f
            shadow = 0f
            tilt.target = 0f
            turn(dir)
        }
        fun step(dt: Float): Boolean {
            if (done) return true
            t += dt
            val p = min(1f, t / dur)
            val e = p * p * (3f - 2f * p)
            val a = a0 + (a1 - a0) * e
            angle.value = a
            angle.target = a
            angle.velocity = 0f
            // 모서리 중심은 매 프레임 지금 화면 기준으로 다시 구해요(도는 중에 키보드로 바닥이 바뀌어도 안 튀게)
            val sEnd = if (dir > 0) len(from) else 0f
            val cx = baseX(from, sEnd) + nx(from) * margin
            val cy = baseY(from, sEnd) + ny(from) * margin
            val r = Math.toRadians(a.toDouble())
            x = cx - sin(r).toFloat() * margin
            y = cy + cos(r).toFloat() * margin
            pose = Sprites.SIDE_WALK[(t * 9f).toInt() % 4]
            bob = 0f
            if (p >= 1f) finish()
            return done
        }
        private fun finish() {
            done = true
            angle.value = a1
            angle.target = a1
            angle.velocity = 0f
            surface = to
            s = if (dir > 0) 0f else len(to)
            free = false
            shadow = 1f
        }
        /** 중간에 끊기면 넘어간 걸로 마무리 */
        fun finishIfNeeded() {
            if (!done) finish()
        }
    }

    /** 테두리를 따라 계속 움직이기(끝에 닿으면 알아서 모서리를 돌아요) */
    private inner class Mover {
        private var corner: CornerMove? = null
        private var traveled = 0f
        val inCorner get() = corner != null
        fun step(dir: Int, speed: Float, dt: Float, run: Boolean) {
            val c = corner
            if (c != null) {
                if (c.step(dt)) corner = null
                return
            }
            if (dir == 0) return
            if (facing != dir) turn(dir)
            val climb = if (surface == FLOOR) 1f else 0.75f
            val st = speed * climb * dt
            val l = len(surface)
            traveled += st
            lift = 0f
            shadow = 1f
            if (dir > 0 && s > l) {
                // 이미 끝 너머(숨어 있던 자리)에 있으면 끝까지 걸어 들어온 다음에 돌아요(확 당기면 순간이동해요)
                s = max(l, s - st)
            } else if (dir < 0 && s < 0f) {
                s = min(0f, s + st)
            } else {
                s += dir * st
                // 가는 방향으로 끝을 넘었을 때만 모서리를 돌아요(반대쪽 끝 밖에서 걸어 들어오는 중이면 그냥 걸어요)
                if (dir > 0 && s > l) {
                    s = l
                    corner = CornerMove(1, run).also { it.begin() }
                } else if (dir < 0 && s < 0f) {
                    s = 0f
                    corner = CornerMove(-1, run).also { it.begin() }
                }
            }
            val stride = unit * (if (run) 1.5f else 1.15f)
            val cycle = traveled / stride
            pose = Sprites.SIDE_WALK[floor(cycle).toInt().mod(4)]
            val sn = sin(cycle * PI.toFloat() / 2f)
            bob = -0.35f * sn * sn
        }
        fun finish() {
            corner?.finishIfNeeded()
            corner = null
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

        /** 공중에 떠 있을 땐 끊지 않아요(끊으면 바닥으로 순간이동해요) */
        override val interruptible: Boolean get() = phase != 1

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
                    eyes = if (dance) Eyes.CLOSED else Eyes.OPEN
                    shadow = 1f
                    if (pt >= (if (first) 0.14f else 0.07f)) launch()
                }
                1 -> {
                    val p = min(1f, pt / dur)
                    val h = unit * height
                    lift = 4f * h * p * (1f - p)
                    pose = if (p < 0.62f) Sprites.ARMS_UP else Sprites.ARMS_MID
                    eyes = when {
                        dance -> Eyes.CLOSED
                        happy -> Eyes.TALL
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
                        dance -> Eyes.CLOSED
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
    inner class Tinker(
        private val duration: Float,
        val untilDoneThinking: Boolean = false,
        private val keepFacing: Boolean = false,
    ) : Activity() {
        private var phase = 0 // 0 돌기, 1 망치 들기, 2 두드리기, 3 마무리
        private var pt = 0f
        private var lastFrame = -1
        private var hammerT = 0f
        override fun start() {
            if (!keepFacing && rnd.nextFloat() < 0.5f) turn(-facing)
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
        val remaining get() = if (waking >= 0f) 0f else duration - t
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

    /**
     * 영화관: 뒤돌아 앉아서 화면을 봐요. 가끔 깜짝 놀라거나, 옆을 슬쩍 보거나, 감동하거나, 꾸벅 졸아요.
     * 영상 보는 데 방해 안 되게 대부분은 가만히 있어요.
     */
    inner class Watch : Activity() {
        private var nextEvent = rnd.range(6f, 16f)
        private var event = -1
        private var et = 0f
        private var lookDir = 1

        override fun start() {
            tiltPivot = 4f
            shadow = 1f
            lift = 0f
            sx.value = 1.08f
            sy.value = 0.9f
        }

        override fun step(dt: Float): Boolean {
            val st = seat
            if (surface != FLOOR || free) return true
            // 영화가 끝났거나, 화면이 돌아가서 자리가 멀어졌으면 일어나요(자리는 다시 찾아가요)
            if (st == null) return true
            if (canMove() && abs(s - st.coerceIn(0f, len(FLOOR))) > unit * 3f) return true
            bob = 0f
            eyes = restEyes()
            if (event < 0 && t >= nextEvent) {
                val r = rnd.nextFloat()
                val dozy = sleepy || tiredness > 0
                event = when {
                    dozy && r < 0.55f -> 3
                    r < 0.3f -> 0
                    r < 0.65f -> 1
                    r < 0.85f -> 2
                    else -> 3
                }
                et = 0f
                when (event) {
                    0 -> {
                        // 깜짝!
                        sy.value = 1.22f
                        sx.value = 0.86f
                        emit(unit * 3.5f, -unit * (pose.height + 2.5f), 0f, -unit * 2f, 0.55f, Particle.BANG)
                    }
                    1 -> {
                        lookDir = if (rnd.nextBoolean()) 1 else -1
                        turn(lookDir)
                    }
                    2 -> {
                        // 감동
                        sy.value = 1.08f
                        emit(0f, -unit * (pose.height + 2f), 0f, -unit * 3f, 1.0f, Particle.HEART)
                    }
                    3 -> emit(facing * unit * 3f, -unit * (pose.height + 1f), facing * unit * 1.2f, -unit * 3f, 1.4f, Particle.Z)
                }
            }
            if (event >= 0) et += dt
            when (event) {
                0 -> {
                    pose = if (et < 0.35f) Sprites.BACK_CHEER else Sprites.BACK_SIT
                    tilt.target = if (et < 0.4f) sin(et * 45f) * 4f else 0f
                    if (et > 0.9f) endEvent()
                }
                1 -> {
                    // 옆 친구 쪽을 슬쩍(이때만 눈이 보여요)
                    pose = if (et < 1.4f) Sprites.THREE_Q else Sprites.BACK_SIT
                    eyes = Eyes.OPEN
                    if (et > 1.6f) endEvent()
                }
                2 -> {
                    pose = Sprites.BACK_SIT
                    if (et > 1.2f) endEvent()
                }
                3 -> {
                    // 꾸벅
                    pose = Sprites.BACK_SIT
                    val nod = sin(min(1f, et / 2.4f) * PI.toFloat())
                    sy.target = 0.97f - 0.08f * nod
                    tilt.target = 3f * nod * facing
                    if (et > 2.6f) endEvent()
                }
                else -> {
                    // 숨쉬기 들썩임도 없이 가만히(그림이 안 바뀌면 다시 안 그려서 영상이 안 버벅여요)
                    pose = Sprites.BACK_SIT
                    sy.target = 0.97f
                    sx.target = 1.01f
                }
            }
            return false
        }

        private fun endEvent() {
            event = -1
            tilt.target = 0f
            nextEvent = t + rnd.range(10f, 22f)
        }

        override fun end() {
            tilt.target = 0f
        }
    }

    /** 충전기 꽂으면 번쩍! 눈이 커지고 부르르 떨며 번개가 튀어요 */
    inner class PowerUp : Activity() {
        override fun start() {
            tiltPivot = 4f
            shadow = 1f
            lift = 0f
            pose = Sprites.ARMS_UP
            sy.value = 1.3f
            sx.value = 0.8f
            emit(0f, -unit * (pose.height + 3f), 0f, -unit * 3f, 0.9f, Particle.BOLT)
            repeat(5) {
                emit(
                    rnd.range(-4f, 4f) * unit, -unit * rnd.range(3f, 8f),
                    rnd.range(-12f, 12f) * unit, rnd.range(-22f, -10f) * unit,
                    0.45f, Particle.SPARK, lg = 120f * unit,
                )
            }
        }
        override fun step(dt: Float): Boolean {
            pose = if (t < 0.35f) Sprites.ARMS_UP else Sprites.FRONT
            eyes = Eyes.TALL
            tilt.target = if (t < 0.45f) sin(t * 40f) * 5f else 0f
            return t > 0.6f
        }
    }

    /** 기운이 없어서 털썩 앉아 한숨(땀 한 방울) */
    inner class Sigh : Activity() {
        override fun start() {
            tiltPivot = 4f
            shadow = 1f
            lift = 0f
            sx.value = 1.12f
            sy.value = 0.86f
            emit(facing * unit * 3.8f, -unit * (pose.height - 1f), facing * unit * 0.8f, unit * 0.5f, 1.3f, Particle.SWEAT, lg = 6f * unit)
        }
        override fun step(dt: Float): Boolean {
            val sitting = t < 2.2f
            pose = if (sitting) Sprites.FRONT_CROUCH else Sprites.FRONT
            eyes = Eyes.DROWSY
            bob = 0f
            sy.target = if (sitting) 0.9f + 0.02f * sin(t * 1.5f) else 1f
            sx.target = if (sitting) 1.06f else 1f
            return t > 2.5f
        }
    }

    /** 기지개(small이면 꾸벅 하품 정도): 웅크렸다가 팔 들고 쭉 늘어나며 좌우로 흔들, 그리고 털썩 */
    inner class Stretch(private val small: Boolean) : Activity() {
        private var shook = false
        override fun start() {
            tiltPivot = 4f
            shadow = 1f
            lift = 0f
        }
        override fun step(dt: Float): Boolean {
            val k = if (small) 0.55f else 1f
            bob = 0f
            when {
                t < 0.35f -> {
                    pose = Sprites.FRONT_CROUCH
                    eyes = Eyes.BLINK
                    sy.target = 0.9f
                    sx.target = 1.08f
                }
                t < 1.7f -> {
                    pose = if (small) Sprites.FRONT else Sprites.ARMS_UP
                    eyes = Eyes.BLINK
                    val p = min(1f, (t - 0.35f) / 0.5f)
                    sy.target = 1f + 0.2f * k * p
                    sx.target = 1f - 0.1f * k * p
                    tilt.target = sin((t - 0.35f) * 4.5f) * 6f * k
                }
                else -> {
                    if (!shook) {
                        shook = true
                        sy.value = 1f - 0.14f * k
                        sx.value = 1f + 0.12f * k
                    }
                    pose = Sprites.FRONT
                    eyes = if (small) Eyes.DROWSY else Eyes.OPEN
                    sy.target = 1f
                    sx.target = 1f
                    tilt.target = 0f
                }
            }
            return t > 2.3f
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
            // 떨어지기 시작한 첫 프레임에 바닥 그림자가 진하게 번쩍이지 않게 거리에 맞춰 바로 정해요
            shadow = (1f - (floorY - y) / (unit * 30f)).coerceIn(0f, 1f)
        }
        override fun step(dt: Float): Boolean {
            if (landed >= 0f) {
                landed += dt
                pose = if (landed < 0.1f) Sprites.FRONT_SPLAY else Sprites.FRONT
                eyes = if (landed < 0.3f) Eyes.TALL else Eyes.OPEN
                shadow = 1f
                if (landed > 0.45f) {
                    // 모서리 쪽에 내려앉았으면 한 발짝 걸어 들어와요
                    if (s < 0f || s > len(FLOOR)) queue.addFirst(Walk(s.coerceIn(0f, len(FLOOR)), run = false))
                    return true
                }
                return false
            }
            vy += 230f * unit * dt
            vx *= (1f - min(1f, dt * 0.8f))
            x += vx * dt
            y += vy * dt
            // 벽 쪽(모서리 반경 안)에 있으면 한 번에 옮기지 않고 떨어지는 동안 부드럽게 안쪽으로 밀어요
            if (x < margin) {
                x += (margin - x) * min(1f, dt * 8f)
                if (vx < 0f) vx = -vx * 0.5f
            }
            if (x > screenW - margin) {
                x -= (x - (screenW - margin)) * min(1f, dt * 8f)
                if (vx > 0f) vx = -vx * 0.5f
            }
            if (abs(vx) > unit * 3f) facing = if (vx > 0) 1 else -1
            pose = if (vy < 0f) Sprites.ARMS_UP else Sprites.ARMS_MID
            eyes = Eyes.TALL
            tilt.target = (vx / unit * 0.5f).coerceIn(-20f, 20f)
            shadow = (1f - (floorY - y) / (unit * 30f)).coerceIn(0f, 1f)
            if (y >= floorY) {
                surface = FLOOR
                s = x - margin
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

    /**
     * 공놀이: 공이 떨어질 바닥 자리로 달려가서 뻥 차거나(드리블), 머리에 이고 가져와서 툭 던져줘요.
     * 벽이나 천장에 있었으면 타고 내려와요. 사용자가 공을 잡고 있으면 눈 동그랗게 하고 쳐다봐요.
     */
    inner class PlayBall(private val ball: Ball, private val kickFirst: Boolean = false) : Activity() {
        private var phase = 0 // 0 알아채기, 1 쫓기, 2 차기, 3 가져오기, 4 던져주기, 5 뿌듯
        private var pt = 0f
        private val mover = Mover()
        private var kicks = 0
        private val maxKicks = 2 + rnd.nextInt(4)
        private var carryTo = 0f
        private var kicked = false
        private var watchT = 0f
        private var chaseT = 0f

        /** 차느라 살짝 뛰어올랐을 땐 끊지 않아요 */
        override val interruptible: Boolean get() = !mover.inCorner && !free && phase != 2

        private fun enter(p: Int) {
            phase = p
            pt = 0f
            kicked = false
        }

        override fun start() {
            tiltPivot = 4f
            shadow = 1f
            lift = 0f
            flashEyes(Eyes.TALL, 0.4f)
            sy.value = 1.15f
            sx.value = 0.9f
            if (kickFirst) enter(1)
        }

        /** 지금 면에서 공 쪽 방향 */
        private fun towardBall(): Int {
            val a = Math.toRadians(angle.value.toDouble())
            val p = (ball.x - centerX) * cos(a).toFloat() + (ball.y - centerY) * sin(a).toFloat()
            return if (p >= 0f) 1 else -1
        }

        override fun step(dt: Float): Boolean {
            pt += dt
            if (ball.gone) return true
            val holder = ball.held
            // 다른 애가 먼저 가져갔으면 아쉽지만 그만
            if (holder != null && holder !== this@PetEngine) return true
            if (mover.inCorner) {
                mover.step(0, 0f, dt, true)
                return false
            }
            if (ball.grabbed) {
                // 사용자가 공을 잡고 있으면 쳐다보면서 던져주길 기다려요
                watchT += dt
                val d = towardBall()
                if (d != facing) turn(d)
                pose = Sprites.THREE_Q
                eyes = if (watchT < 0.6f) Eyes.TALL else Eyes.OPEN
                bob = 0f
                lift = 0f
                return watchT > 10f
            }
            watchT = 0f
            when (phase) {
                0 -> {
                    val d = towardBall()
                    if (d != facing) turn(d)
                    pose = Sprites.FRONT_CROUCH
                    eyes = Eyes.TALL
                    if (pt > 0.3f) enter(1)
                }
                1 -> {
                    chaseT += dt
                    if (chaseT > 20f) return true
                    val onFloor = surface == FLOOR && !free
                    // 발밑이든 머리 높이든 닿는 데 오면 차요(머리 위에서 계속 튀기만 하지 않게)
                    val ballLow = ball.y > floorY - (pose.height + Ball.RADIUS + 1.5f) * unit
                    if (onFloor && ballLow && abs(ball.x - x) < 5f * unit) {
                        if (kicks >= maxKicks) {
                            flashEyes(Eyes.CLOSED, 0.6f)
                            sweat()
                            return true
                        }
                        if (kicks >= 1 && rnd.nextFloat() < 0.35f) enter(3) else enter(2)
                        return false
                    }
                    // 공이 떨어질 바닥 자리로 달려가요(벽이나 천장이면 타고 내려와요)
                    val tx = (ball.x - margin).coerceIn(0f, len(FLOOR))
                    val d = if (onFloor) tx - s else delta(ppos(), perimeterPos(FLOOR, tx))
                    if (abs(d) > unit * 0.6f) {
                        // 목표를 지나치지 않게(벽 끝을 넘으면 모서리를 타버려요) 남은 거리만큼만
                        mover.step(if (d > 0f) 1 else -1, min(22f * unit * pace, abs(d) / max(dt, 1e-3f)), dt, true)
                    } else {
                        // 공 바로 밑에서 공이 내려오길 기다려요
                        pose = Sprites.FRONT
                        bob = 0f
                    }
                    eyes = restEyes()
                    // 땀 삐질삐질 흘리며 쫓아가요
                    if (abs(d) > unit * 0.6f) dripSweat(0.4f)
                }
                2 -> {
                    // 뻥!
                    if (pt <= dt * 1.5f) {
                        val d = towardBall()
                        if (d != facing) turn(d)
                        sx.value = 1.15f
                        sy.value = 0.85f
                    }
                    pose = if (pt < 0.1f) Sprites.FRONT_CROUCH else Sprites.ARMS_UP
                    eyes = if (pt < 0.12f) Eyes.TALL else Eyes.CLOSED
                    val p = (pt / 0.3f).coerceIn(0f, 1f)
                    lift = 2.5f * unit * sin(PI.toFloat() * p)
                    if (!kicked && pt >= 0.12f) {
                        kicked = true
                        kicks++
                        ball.vx = facing * rnd.range(18f, 42f) * unit
                        ball.vy = -rnd.range(30f, 55f) * unit
                        ball.held = null
                        ball.kicks++
                        ball.lastKicker = this@PetEngine
                        particles.add(Particle(ball.x, ball.y, 0f, -unit * 3f, 0.5f, Particle.STAR))
                    }
                    if (pt > 0.32f) {
                        lift = 0f
                        sy.value = 0.85f
                        enter(1)
                    }
                }
                3 -> {
                    // 머리에 이고 가져오기
                    if (ball.held !== this@PetEngine) {
                        if (abs(ball.x - x) > 7f * unit || ball.y < floorY - 10f * unit) {
                            enter(1)
                            return false
                        }
                        ball.held = this@PetEngine
                        ball.vx = 0f
                        ball.vy = 0f
                        carryTo = len(FLOOR) * rnd.range(0.3f, 0.7f)
                        flashEyes(Eyes.TALL, 0.4f)
                        sy.value = 0.85f
                    }
                    val d = carryTo - s
                    if (abs(d) > unit && pt < 8f) {
                        mover.step(if (d > 0f) 1 else -1, min(12f * unit, abs(d) / max(dt, 1e-3f)), dt, false)
                    } else {
                        enter(4)
                    }
                    eyes = restEyes()
                    dripSweat(0.55f)
                }
                4 -> {
                    // 영차 던져주기
                    pose = Sprites.ARMS_UP
                    eyes = Eyes.CLOSED
                    bob = 0f
                    if (pt > 0.35f && ball.held === this@PetEngine) {
                        ball.held = null
                        ball.vx = rnd.range(-14f, 14f) * unit
                        ball.vy = -45f * unit
                        ball.kicks++
                        ball.lastKicker = this@PetEngine
                        sy.value = 1.2f
                        sx.value = 0.85f
                        spawnHeart()
                    }
                    if (pt > 0.7f) enter(5)
                }
                5 -> {
                    pose = Sprites.FRONT
                    eyes = Eyes.CLOSED
                    val d = towardBall()
                    if (d != facing) turn(d)
                    if (pt > 1.0f) return true
                }
            }
            return false
        }

        override fun end() {
            // 이고 있던 공은 그 자리에 톡 떨어뜨려요
            if (ball.held === this@PetEngine) {
                ball.held = null
                ball.vx = 0f
                ball.vy = -8f * unit
            }
            mover.finish()
            lift = 0f
            bob = 0f
        }
    }

    /** 바깥(세상)에 부탁 하나 하고 바로 끝 */
    inner class Request(private val f: () -> Unit) : Activity() {
        override fun step(dt: Float): Boolean {
            f()
            return true
        }
    }

    /** 친구 쪽으로 폴짝 뛰었다가(되돌아오거나 밀려나며) 착지 */
    inner class Leap(
        private val dir: Int,
        private val out: Float,
        private val height: Float,
        private val dur: Float,
        private val back: Boolean,
        private val look: Eyes = Eyes.TALL,
    ) : Activity() {
        private var s0 = 0f
        private var landed = -1f

        /** 공중에 떠 있을 땐 끊지 않아요 */
        override val interruptible: Boolean get() = !started || landed >= 0f

        override fun start() {
            s0 = s
            sx.value = 0.85f
            sy.value = 1.25f
            shadow = 1f
        }
        override fun step(dt: Float): Boolean {
            if (free) return true
            eyes = look
            if (landed >= 0f) {
                landed += dt
                pose = Sprites.FRONT
                return landed > 0.15f
            }
            val p = min(1f, t / dur)
            lift = 4f * height * unit * p * (1f - p)
            val off = if (back) sin(PI.toFloat() * p) else p
            s = (s0 + dir * out * unit * off).coerceIn(0f, len(surface))
            pose = if (p < 0.6f) Sprites.ARMS_UP else Sprites.ARMS_MID
            shadow = (1f - lift / (unit * 14f)).coerceIn(0.25f, 1f)
            if (p >= 1f) {
                lift = 0f
                landed = 0f
                sx.value = 1.25f
                sy.value = 0.78f
                shadow = 1f
                spawnDust()
            }
            return false
        }
        override fun end() {
            lift = 0f
        }
    }

    /**
     * 친구와 같이 하는 놀이 하나. 두 펫이 같은 Duet을 나눠 갖고, 세상(PetWorld)이 박자(clock)를 맞춰줘요.
     * 흐름: 만날 자리로 걸어가기 → 친구 기다리기 → 같이 하기
     */
    inner class SocialAct(val duet: Duet, val role: Int) : Activity() {
        private val partner: PetEngine get() = if (role == 0) duet.b else duet.a
        val partnerName get() = partner.name
        private val kind get() = duet.kind
        private var phase = 0 // 0 다가가기, 1 기다리기, 2 같이 하기
        private val mover = Mover()
        private var sub: Activity? = null
        private val fired = HashSet<Int>()
        private var waitT = 0f
        private var outro = -1f
        private var lastFrame = -1
        private var mark = 0f
        private var jumpX = 0f
        private var jumpY = 0f
        private var jumpAt = 0f
        private var landS = 0f
        private var carried = 0f
        /** 화면 가장자리에 숨어 있다 끌려왔으면 먼저 안쪽으로 걸어 나와요(모서리로 툭 튀지 않게) */
        private var walkIn: Walk? = null

        override val interruptible: Boolean get() = !mover.inCorner && !free && sub?.interruptible != false && walkIn?.interruptible != false

        private fun once(i: Int) = fired.add(i)

        private fun startSub(a: Activity): Activity {
            a.started = true
            a.start()
            return a
        }

        /** 진행 중인 작은 동작이 있으면 돌리고 true */
        private fun runSub(dt: Float): Boolean {
            val a = sub ?: return false
            if (a.update(dt)) {
                a.end()
                if (sub === a) sub = null
            }
            return true
        }

        private fun partnerStillIn(): Boolean {
            if (duet.finished[1 - role]) return true
            val pc = partner.current
            return pc is SocialAct && pc.duet === duet
        }

        private fun towardPartner(): Int {
            if (!free && !partner.free && partner.surface == surface) return if (partner.s - s >= 0f) 1 else -1
            val a = Math.toRadians(angle.value.toDouble())
            val p = (partner.centerX - centerX) * cos(a).toFloat() + (partner.centerY - centerY) * sin(a).toFloat()
            return if (p >= 0f) 1 else -1
        }

        private fun facePartner() = turn(towardPartner())

        private fun partnerHead(): Pair<Float, Float> {
            val p = partner
            val a = Math.toRadians(p.angle.value.toDouble())
            val ux = sin(a).toFloat()
            val uy = -cos(a).toFloat()
            val h = (-p.bob + 7.6f * p.sy.value) * unit
            return (p.x + ux * h) to (p.y + uy * h)
        }

        private fun upX() = sin(Math.toRadians(angle.value.toDouble())).toFloat()
        private fun upY() = -cos(Math.toRadians(angle.value.toDouble())).toFloat()

        override fun start() {
            tiltPivot = 4f
            shadow = 1f
            lift = 0f
            val noApproach = !kind.approach ||
                (kind == Social.SLEEP_TOGETHER && role == 1)
            if (noApproach) {
                phase = 1
                duet.ready[role] = true
            }
            if (kind == Social.SLEEP_TOGETHER && role == 1) {
                sub = startSub(Sleep(Float.MAX_VALUE))
            } else if (!free && (s < 0f || s > len(surface))) {
                walkIn = Walk(s.coerceIn(0f, len(surface)), run = false).also {
                    it.started = true
                    it.start()
                }
            }
        }

        override fun step(dt: Float): Boolean {
            if (!duet.aborted && kind.twoSided && !partnerStillIn()) duet.aborted = true
            if (duet.aborted) return abortStep(dt)
            val w = walkIn
            if (w != null) {
                if (w.update(dt)) walkIn = null
                return false
            }
            when (phase) {
                0 -> {
                    if (approach(dt)) {
                        phase = 1
                        duet.ready[role] = true
                        facePartner()
                    }
                    return false
                }
                1 -> {
                    if (duet.clock < 0f) {
                        waitT += dt
                        if (sub == null) {
                            pose = Sprites.THREE_Q
                            eyes = Eyes.OPEN
                            bob = 0f
                            sy.target = 1f + 0.018f * sin(t * 2.3f)
                        } else {
                            runSub(dt)
                        }
                        if (waitT > 10f) duet.aborted = true
                        return false
                    }
                    phase = 2
                }
            }
            val done = perform(duet.clock, dt)
            if (done) duet.finished[role] = true
            return done
        }

        private fun abortStep(dt: Float): Boolean {
            if (mover.inCorner) {
                mover.step(0, 0f, dt, false)
                return false
            }
            if (free) {
                // 뛰는 중이거나 친구 머리 위에 있었으면 그냥 떨어져요
                current = Fall(0f, 0f).also {
                    it.started = true
                    it.start()
                }
                return false
            }
            // 점프 중이었으면 착지까지는 마저 해요(중간에 끊으면 바닥으로 순간이동해요)
            if (sub?.interruptible == false) {
                runSub(dt)
                return false
            }
            if (outro < 0f) {
                outro = 0f
                (sub as? Sleep)?.wake()
                if (sub !is Sleep) {
                    sub?.end()
                    sub = null
                }
                emitQuestion()
            }
            outro += dt
            if (!runSub(dt)) {
                pose = Sprites.FRONT
                eyes = Eyes.OPEN
                bob = 0f
                lift = 0f
            }
            return outro > 0.7f && sub == null
        }

        private fun approach(dt: Float): Boolean {
            if (mover.inCorner) {
                mover.step(0, 0f, dt, false)
                return false
            }
            val tp = perimeterPos(duet.spotSf, duet.spotS[role])
            val d = delta(ppos(), tp)
            if (abs(d) < unit * 0.8f) {
                if (surface == duet.spotSf) s = duet.spotS[role].coerceIn(0f, len(surface))
                bob = 0f
                pose = Sprites.FRONT
                sx.value = 1.08f
                sy.value = 0.92f
                return true
            }
            val far = abs(d) > screenW * 0.5f
            val maxV = (if (far) 22f else 11f) * unit
            // 남은 거리보다 더 가지 않게(벽 끝 자리면 지나쳐서 모서리를 타버려요)
            val v = min(min(maxV, abs(d) * 5f + unit * 2f), abs(d) / max(dt, 1e-3f))
            mover.step(if (d > 0f) 1 else -1, v, dt, far)
            return false
        }

        override fun end() {
            if (!duet.finished[role]) duet.aborted = true
            sub?.end()
            sub = null
            mover.finish()
            bob = 0f
            lift = 0f
            tiltPivot = 4f
            sx.target = 1f
            sy.target = 1f
            tilt.target = 0f
        }

        // ── 놀이별 안무 ─────────────────────────────────────
        private fun perform(c: Float, dt: Float): Boolean = when (kind) {
            Social.GREET -> greet(c, dt)
            Social.HIGH_FIVE -> highFive(c, dt)
            Social.DANCE -> dance(c, dt)
            Social.HAMMER -> hammer(c)
            Social.NUZZLE -> nuzzle(c)
            Social.CHASE -> chase(c, dt)
            Social.FOLLOW -> follow(c, dt)
            Social.STACK -> stack(c, dt)
            Social.PRANK -> prank(c, dt)
            Social.SLEEP_TOGETHER -> sleepTogether(c, dt)
            Social.BUMP -> bump(c, dt)
            Social.WATCH -> watch(c)
        }

        /** 마주 보고 차례로 콩 */
        private fun greet(c: Float, dt: Float): Boolean {
            if (once(1)) facePartner()
            if (c >= (if (role == 0) 0.05f else 0.32f) && once(2)) sub = startSub(Hop(1, 5f, happy = true))
            if (role == 0 && c >= 0.6f && once(3)) emitNote()
            if (!runSub(dt)) {
                pose = Sprites.THREE_Q
                eyes = Eyes.CLOSED
            }
            return c >= 1.5f && sub == null
        }

        /** 동시에 뛰어올라 공중에서 짝! */
        private fun highFive(c: Float, dt: Float): Boolean {
            if (once(1)) facePartner()
            if (c >= 0.15f && once(2)) sub = startSub(Leap(towardPartner(), 2f, 6f, 0.55f, back = true))
            if (role == 0 && c >= 0.15f + 0.27f && once(3)) emitBetween(partner, Particle.STAR, 0.7f)
            if (!runSub(dt)) {
                pose = Sprites.FRONT
                eyes = if (c > 0.5f) Eyes.CLOSED else Eyes.OPEN
            }
            return c >= 1.3f && sub == null
        }

        /** 번갈아 콩콩 */
        private fun dance(c: Float, dt: Float): Boolean {
            val beat = 0.6f
            val off = if (role == 0) 0f else 0.3f
            for (i in 0 until 4) if (c >= off + i * beat && once(i + 1)) sub = startSub(Hop(1, 6f, dance = true))
            if (role == 1 && c >= 0.2f && once(10)) emitNote()
            if (!runSub(dt)) {
                pose = Sprites.FRONT
                eyes = Eyes.CLOSED
            }
            return c >= 4 * beat + 0.5f && sub == null
        }

        /** 마주 보고 번갈아 망치질(대장간 박자) */
        private fun hammer(c: Float): Boolean {
            if (once(1)) {
                facePartner()
                sx.value = 0.6f
            }
            eyes = Eyes.OPEN
            when {
                c < 0.35f -> pose = Sprites.THREE_Q
                c < 0.75f -> pose = Sprites.THREE_Q_HAMMER
                c < 4.8f -> {
                    val period = 0.64f
                    val k = ((c - 0.75f) + role * period / 2f) % period
                    val frame = if (k < 0.24f) 0 else if (k < 0.34f) 1 else 2
                    if (frame == 2 && lastFrame != 2) {
                        sy.value = 0.9f
                        sx.value = 1.06f
                        spawnSparks()
                    }
                    lastFrame = frame
                    pose = Sprites.SIDE_HAMMER[frame]
                    bob = if (frame == 0) -0.25f else 0f
                }
                else -> {
                    pose = Sprites.THREE_Q
                    bob = 0f
                    eyes = Eyes.CLOSED
                    // 일 끝나고 땀 한 방울
                    if (once(9)) sweat()
                }
            }
            return c >= 5.2f
        }

        /** 몸 비비기 */
        private fun nuzzle(c: Float): Boolean {
            if (once(1)) facePartner()
            pose = Sprites.FRONT_CROUCH
            eyes = Eyes.CLOSED
            tiltPivot = 1.5f
            tilt.target = if (c < 2.4f) towardPartner() * (7f + 4f * sin(c * 5f + role * PI.toFloat())) else 0f
            sy.target = 0.93f
            sx.target = 1.05f
            if (c >= 0.4f + role * 0.8f && once(2)) spawnHeart()
            if (role == 0 && c >= 2.0f && once(3)) spawnHeart()
            if (c >= 2.7f) {
                tiltPivot = 4f
                return true
            }
            return false
        }

        /** 술래잡기: role 0이 술래. 벽이고 천장이고 한 바퀴 빙빙 돌아요 */
        private fun chase(c: Float, dt: Float): Boolean {
            if (duet.flag == 0) {
                val d = delta(ppos(), partner.ppos())
                if (role == 0) {
                    when {
                        c < 0.9f -> {
                            // 하나, 둘, 셋… 눈 감고 숫자 세기
                            if (once(20)) facePartner()
                            pose = Sprites.FRONT
                            eyes = Eyes.BLINK
                            bob = 0f
                            return false
                        }
                        abs(d) < unit * 8f && !mover.inCorner -> { duet.flag = 1; duet.flagAt = c }
                        c > 10f -> { duet.flag = 2; duet.flagAt = c }
                        else -> {
                            mover.step(if (d > 0f) 1 else -1, 25f * unit, dt, true)
                            eyes = Eyes.OPEN
                            dripSweat(0.4f)
                            return false
                        }
                    }
                } else {
                    mover.step(if (d > 0f) -1 else 1, 18f * unit, dt, true)
                    eyes = if (abs(d) < unit * 20f) Eyes.TALL else Eyes.OPEN
                    dripSweat(0.4f)
                    return false
                }
            }
            if (mover.inCorner) {
                mover.step(0, 0f, dt, true)
                return false
            }
            bob = 0f
            val k = c - duet.flagAt
            if (duet.flag == 1) {
                if (once(1)) {
                    facePartner()
                    sub = startSub(if (role == 1) Surprised() else Hop(1, 6f, happy = true))
                }
                if (role == 1 && k >= 0.9f && once(2)) sub = startSub(Hop(1, 5f, happy = true))
            } else if (role == 1 && once(1)) {
                facePartner()
                sub = startSub(Hop(2, 5f, happy = true))
            }
            if (!runSub(dt)) {
                val tired = duet.flag == 2 && role == 0
                pose = if (tired) Sprites.FRONT_CROUCH else Sprites.FRONT
                eyes = if (tired) Eyes.BLINK else Eyes.CLOSED
                if (tired) dripSweat(0.5f)
            }
            return k >= 1.8f && sub == null
        }

        /** 졸졸 따라가기: role 0이 앞장 */
        private fun follow(c: Float, dt: Float): Boolean {
            if (duet.flag == 0) {
                if (role == 0) {
                    if (once(1)) {
                        val sign = if (rnd.nextFloat() < 0.5f) 1f else -1f
                        duet.target = ppos() + sign * perimeter * rnd.range(0.25f, 0.45f)
                        duet.dir = sign
                    }
                    val d = delta(ppos(), duet.target)
                    if ((abs(d) < unit && !mover.inCorner) || c > 14f) {
                        duet.flag = 1
                        duet.flagAt = c
                    } else {
                        mover.step(if (d > 0f) 1 else -1, min(10f * unit, abs(d) * 5f + unit * 2f), dt, false)
                        eyes = Eyes.OPEN
                        return false
                    }
                } else {
                    val lp = partner.ppos() - duet.dir * 10f * unit
                    val d = delta(ppos(), lp)
                    if (abs(d) > unit * 1.5f || mover.inCorner) {
                        mover.step(if (d > 0f) 1 else -1, min(16f * unit, abs(d) * 4f + unit * 2f), dt, false)
                    } else {
                        pose = Sprites.THREE_Q
                        facePartner()
                        bob = 0f
                    }
                    eyes = Eyes.OPEN
                    return false
                }
            }
            if (mover.inCorner) {
                mover.step(0, 0f, dt, false)
                return false
            }
            bob = 0f
            val k = c - duet.flagAt
            if (once(2)) facePartner()
            if (k >= 0.15f + role * 0.25f && once(3)) sub = startSub(Hop(1, 5f, happy = true))
            if (!runSub(dt)) {
                pose = Sprites.THREE_Q
                eyes = Eyes.CLOSED
            }
            return k >= 1.3f && sub == null
        }

        /** 탑 쌓기: role 1이 role 0 머리 위로 폴짝 올라타요 */
        private fun stack(c: Float, dt: Float): Boolean {
            if (role == 0) {
                if (once(1)) facePartner()
                if (duet.flag >= 1 && once(2)) {
                    sy.value = 0.72f
                    sx.value = 1.25f
                    flashEyes(Eyes.TALL, 0.3f)
                }
                if (duet.flag == 1 && c in 1.6f..3.3f) {
                    // 친구를 태우고 몇 걸음 걸어요
                    val dir = duet.dir.toInt()
                    val lim = unit * 9f
                    // 끝 쪽으론 더 못 나가게만 막고, 이미 끝 근처에 있어도 안쪽으로 확 끌어당기진 않아요
                    var ns = s + dir * 6f * unit * dt
                    if (dir < 0) ns = max(ns, min(s, lim))
                    if (dir > 0) ns = min(ns, max(s, len(surface) - lim))
                    carried += abs(ns - s)
                    s = ns
                    if (facing != dir) turn(dir)
                    val cycle = carried / (unit * 1.15f)
                    pose = Sprites.SIDE_WALK[floor(cycle).toInt().mod(4)]
                    eyes = Eyes.OPEN
                    // 친구를 태우면 무거워서 땀이 나요
                    dripSweat(0.6f)
                } else {
                    bob = 0f
                    pose = Sprites.FRONT
                    eyes = if (duet.flag >= 1) Eyes.CLOSED else Eyes.OPEN
                }
                if (duet.flag == 2 && once(3)) {
                    sy.value = 1.15f
                    sx.value = 0.9f
                }
                return duet.flag == 2 && c >= duet.flagAt + 0.8f
            }
            when {
                c < 0.25f -> {
                    if (once(1)) facePartner()
                    pose = Sprites.FRONT_CROUCH
                    sx.target = 1.15f
                    sy.target = 0.82f
                }
                duet.flag == 0 -> {
                    if (once(2)) {
                        jumpX = x
                        jumpY = y
                        free = true
                        sx.target = 1f
                        sy.target = 1f
                        sx.value = 0.8f
                        sy.value = 1.3f
                    }
                    val p = min(1f, (c - 0.25f) / 0.5f)
                    val (hx, hy) = partnerHead()
                    val arc = 5f * unit * sin(PI.toFloat() * p)
                    x = jumpX + (hx - jumpX) * p + upX() * arc
                    y = jumpY + (hy - jumpY) * p + upY() * arc
                    pose = if (p < 0.6f) Sprites.ARMS_UP else Sprites.ARMS_MID
                    eyes = Eyes.TALL
                    shadow = 0f
                    if (p >= 1f) {
                        duet.flag = 1
                        duet.flagAt = c
                        duet.dir = if (partner.s < len(partner.surface) / 2f) 1f else -1f
                        sx.value = 1.2f
                        sy.value = 0.8f
                    }
                }
                duet.flag == 1 && c < 3.7f -> {
                    val (hx, hy) = partnerHead()
                    x = hx
                    y = hy
                    facing = partner.facing
                    pose = Sprites.FRONT_CROUCH
                    eyes = Eyes.CLOSED
                    tilt.target = partner.tilt.value
                    shadow = 0f
                    if (c >= 2.0f && once(3)) spawnHeart()
                }
                duet.flag == 1 -> {
                    if (once(4)) {
                        jumpX = x
                        jumpY = y
                        jumpAt = c
                        val l = len(partner.surface)
                        val opts = listOf(partner.s - duet.dir * 11f * unit, partner.s + duet.dir * 11f * unit)
                        landS = opts.firstOrNull { it in 0f..l } ?: partner.s.coerceIn(0f, l)
                        sy.value = 1.2f
                        tilt.target = 0f
                    }
                    val p = min(1f, (c - jumpAt) / 0.5f)
                    val tx = baseX(partner.surface, landS)
                    val ty = baseY(partner.surface, landS)
                    val arc = 6f * unit * sin(PI.toFloat() * p)
                    x = jumpX + (tx - jumpX) * p + upX() * arc
                    y = jumpY + (ty - jumpY) * p + upY() * arc
                    pose = if (p < 0.6f) Sprites.ARMS_UP else Sprites.ARMS_MID
                    eyes = Eyes.TALL
                    if (p >= 1f) {
                        surface = partner.surface
                        s = landS
                        free = false
                        lift = 0f
                        sx.value = 1.3f
                        sy.value = 0.7f
                        shadow = 1f
                        sync()
                        spawnDust()
                        duet.flag = 2
                        duet.flagAt = c
                    }
                }
                else -> {
                    if (c >= duet.flagAt + 0.2f && once(5)) sub = startSub(Hop(1, 5f, happy = true))
                    if (!runSub(dt)) {
                        pose = Sprites.FRONT
                        eyes = Eyes.CLOSED
                    }
                    return c >= duet.flagAt + 0.9f && sub == null
                }
            }
            return false
        }

        /** 놀래키기: role 0이 살금살금 다가가서 왁! */
        private fun prank(c: Float, dt: Float): Boolean {
            if (role == 1) {
                if (duet.flag == 0) {
                    if (once(1)) {
                        turn(-towardPartner())
                        sub = startSub(Tinker(60f, keepFacing = true))
                    }
                    runSub(dt)
                    if (c > 14f) duet.flag = 3
                    return false
                }
                if (duet.flag == 3) return true
                val k = c - duet.flagAt
                if (once(2)) {
                    sub?.end()
                    sub = startSub(Surprised())
                }
                if (k >= 0.8f && once(3)) facePartner()
                if (k >= 1.0f && once(4)) sub = startSub(Hop(1, 5f, happy = true))
                if (!runSub(dt)) {
                    pose = Sprites.THREE_Q
                    eyes = if (k < 1f) Eyes.TALL else Eyes.OPEN
                    // 놀란 뒤 식은땀
                    if (k >= 1f && once(7)) sweat()
                }
                return k >= 1.9f && sub == null
            }
            if (duet.flag == 0) {
                val d = delta(ppos(), partner.ppos())
                when {
                    abs(d) <= unit * 7.5f && !mover.inCorner -> { duet.flag = 1; duet.flagAt = c }
                    c > 14f -> { duet.flag = 3; return true }
                    else -> {
                        val far = abs(d) > screenW * 0.35f
                        mover.step(if (d > 0f) 1 else -1, if (far) 12f * unit else 4.5f * unit, dt, false)
                        eyes = Eyes.OPEN
                        sy.target = if (far) 1f else 0.86f
                        return false
                    }
                }
            }
            if (mover.inCorner) {
                mover.step(0, 0f, dt, false)
                return false
            }
            bob = 0f
            val k = c - duet.flagAt
            if (once(1)) {
                facePartner()
                sy.target = 1f
                sub = startSub(Hop(1, 4f))
            }
            if (k >= 1.0f && once(2)) sub = startSub(Hop(1, 5f, happy = true))
            if (!runSub(dt)) {
                pose = Sprites.FRONT
                eyes = Eyes.CLOSED
            }
            return k >= 1.9f && sub == null
        }

        /** 같이 낮잠: role 1이 자고 있으면 role 0이 옆에 와서 기지개 켜고 같이 자요 */
        private fun sleepTogether(c: Float, dt: Float): Boolean {
            if (role == 1) {
                if (c >= duet.dur && once(1)) (sub as? Sleep)?.wake()
                if (!runSub(dt)) {
                    pose = Sprites.FRONT
                    eyes = Eyes.OPEN
                    return c >= duet.dur + 1.0f
                }
                return false
            }
            if (once(1)) facePartner()
            if (c < 0.6f) {
                pose = Sprites.ARMS_UP
                eyes = Eyes.BLINK
                sy.target = 1.1f
                return false
            }
            if (once(2)) {
                sy.target = 1f
                sub = startSub(Sleep(Float.MAX_VALUE))
            }
            if (c >= duet.dur - 0.4f && once(3)) (sub as? Sleep)?.wake()
            if (!runSub(dt)) {
                if (once(4)) {
                    sub = startSub(Hop(1, 5f, happy = true))
                    return false
                }
                return true
            }
            return false
        }

        /** 마주 보고 걷다가 쿵! 둘 다 뒤로 콩 튕겨요 */
        private fun bump(c: Float, dt: Float): Boolean {
            if (once(1)) {
                sx.value = 1.3f
                sy.value = 0.72f
                flashEyes(Eyes.TALL, 0.5f)
                if (role == 0) emitBetween(partner, Particle.BANG, 0.6f)
                sub = startSub(Leap(-towardPartner(), 3f, 3f, 0.35f, back = false, look = Eyes.TALL))
            }
            if (!runSub(dt)) {
                pose = Sprites.FRONT
                eyes = if (c < 1.0f) Eyes.BLINK else Eyes.OPEN
                tilt.target = if (c < 1.1f) sin(c * 18f) * 6f else 0f
            }
            return c >= 1.3f && sub == null
        }

        /** 친구가 집혀 가거나 떨어지면 눈 동그랗게 하고 쳐다봐요 */
        private fun watch(c: Float): Boolean {
            val dir = towardPartner()
            if (dir != facing) turn(dir)
            pose = Sprites.THREE_Q
            eyes = if (c < 0.7f) Eyes.TALL else Eyes.OPEN
            bob = 0f
            if (partner.isDragging || partner.free) mark = c
            return c - mark > 0.8f || c > 6f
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
        // 반쯤 감긴 눈(졸리거나 지쳤을 때)
        Eyes.DROWSY -> if (back) listOf(Cell(x, y + 0.5f, 1f, 0.22f, Cell.EYE)) else listOf(Cell(x, y + 0.45f, 1f, 0.55f, Cell.EYE))
        Eyes.TALL -> if (back) listOf(Cell(x, y, 1f, 1f, Cell.EYE)) else listOf(Cell(x, y, 1f, 2f, Cell.EYE))
        // 꼭 감은 눈(좋아서, 힘줄 때, 기분 좋게 부비부비할 때)
        Eyes.CLOSED -> if (back) listOf(Cell(x, y + 0.55f, 1f, 0.25f, Cell.EYE)) else listOf(Cell(x - 0.1f, y + 0.5f, 1.2f, 0.32f, Cell.EYE))
    }
}

enum class Eyes { OPEN, BLINK, TALL, CLOSED, DROWSY }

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
        const val STAR = 5
        const val NOTE = 6
        const val QUESTION = 7
        const val BOLT = 8
        const val SWEAT = 9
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
    val game: String? = null,
    val with: String? = null,
)

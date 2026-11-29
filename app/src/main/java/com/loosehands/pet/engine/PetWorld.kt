package com.loosehands.pet.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.random.Random

/** 펫끼리 하는 놀이 종류 */
enum class Social(
    val label: String,
    /** 만났을 때 둘 사이 거리(칸). 0이면 자리 잡기 없이 바로 시작 */
    val gap: Float,
    val approach: Boolean,
    /** 둘 다 같이 움직이는 놀이인지(아니면 한쪽만) */
    val twoSided: Boolean = true,
    /** 같은 짝이 다시 놀기까지 쉬는 시간(초) */
    val cooldown: Float = 25f,
) {
    GREET("인사", 13f, true),
    HIGH_FIVE("하이파이브", 12f, true),
    DANCE("같이 춤추기", 15f, true),
    HAMMER("같이 뚝딱뚝딱", 19f, true),
    NUZZLE("부비부비", 8.5f, true),
    CHASE("술래잡기", 0f, false),
    FOLLOW("졸졸 따라가기", 0f, false),
    STACK("탑 쌓기", 10f, true),
    PRANK("놀래키기", 0f, false),
    SLEEP_TOGETHER("같이 낮잠", 9f, true),
    BUMP("쿵 부딪히기", 0f, false, cooldown = 8f),
    WATCH("구경", 0f, false, twoSided = false, cooldown = 6f);

    companion object {
        fun fromGame(g: String?): Social? = when (g) {
            "greet" -> GREET
            "high_five" -> HIGH_FIVE
            "dance" -> DANCE
            "hammer" -> HAMMER
            "nuzzle" -> NUZZLE
            "chase" -> CHASE
            "follow" -> FOLLOW
            "stack" -> STACK
            "prank" -> PRANK
            "sleep_together" -> SLEEP_TOGETHER
            else -> null
        }

        /** 심심할 때 아무거나 골라서 하는 놀이들 */
        val PLAYABLE = listOf(GREET, HIGH_FIVE, DANCE, HAMMER, NUZZLE, CHASE, FOLLOW, STACK, PRANK)
    }
}

/** 두 펫이 같이 하는 놀이 하나. 둘이 이걸 나눠 갖고 박자를 맞춰요. a가 role 0, b가 role 1. */
class Duet(val kind: Social, val a: PetEngine, val b: PetEngine) {
    val ready = BooleanArray(2)
    val finished = BooleanArray(2)
    /** 둘 다 준비되면 0부터 흘러가는 공용 시계 */
    var clock = -1f
    var aborted = false
    var flag = 0
    var flagAt = 0f
    var dir = 1f
    var target = 0f
    var dur = 10f
    var spotSf = 0
    val spotS = FloatArray(2)

    internal val allReady get() = ready[0] && (!kind.twoSided || ready[1])
    internal val over: Boolean
        get() = (finished[0] || a.currentDuet !== this) && (!kind.twoSided || finished[1] || b.currentDuet !== this)
}

/**
 * 펫 여러 마리가 같이 사는 세상. 매 프레임 모두를 움직이고,
 * 누가 누구랑 무슨 놀이를 할지 정해요.
 */
class PetWorld(private val rnd: Random = Random.Default) {
    val pets = ArrayList<PetEngine>()
    private val duets = ArrayList<Duet>()
    private val cool = HashMap<Long, Float>()
    var time = 0f
        private set
    private var scanT = 0f
    private var sw = 0f
    private var stop = 0f
    private var sfloor = 0f

    /** 스프라이트 한 칸 크기(px). 공 크기/속도에 써요 */
    var unit = 12f
    /** 장난감 공(없으면 null) */
    var ball: Ball? = null
        private set
    private var seenKicks = 0
    private val bb = FloatArray(4)
    private val bonkedAt = HashMap<Int, Float>()

    // ── 폰 상태 ──
    /** 배터리(%) — 아직 모르면 -1 */
    private var battery = -1
    private var charging = false
    private var full = false
    private var hour = 12
    private var minute = 0
    private var lastSigh = -999f
    private class Pending(val at: Float, val pet: PetEngine, val f: (PetEngine) -> Unit)
    private val pending = ArrayList<Pending>()
    /** 펫이 움직이는 도중에 세상 전체를 바꾸는 부탁(영화관 켜기 등)은 다음 프레임 처음에 해요 */
    private val later = ArrayList<() -> Unit>()

    /** 영화관 모드: 다들 바닥 가운데 모여 앉아 화면을 봐요 */
    var cinema = false
        private set

    fun add(e: PetEngine) {
        pets.add(e)
        e.onPlay = { me, game, with -> requestPlay(me, game, with) }
        e.onGather = { me -> gather(me) }
        e.friendsNote = { friendsOf(e) }
        e.onBall = { me -> playBallWith(me) }
        e.toyNote = { ballNote() }
        e.phoneNote = { phoneNote() }
        e.onCinema = { on -> later.add { setCinema(on) } }
        applyMood(e)
        if (sw > 0f) e.setScreen(sw, stop, sfloor)
        if (cinema) assignSeats()
    }

    fun remove(e: PetEngine) {
        for (d in duets) if (d.a === e || d.b === e) d.aborted = true
        pets.remove(e)
        e.onPlay = null
        e.onGather = null
        e.friendsNote = null
        e.onBall = null
        e.toyNote = null
        e.phoneNote = null
        e.onCinema = null
        pending.removeAll { it.pet === e }
        if (cinema) assignSeats()
        ball?.let { if (it.held === e) it.held = null }
    }

    fun setScreen(width: Float, top: Float, floor: Float) {
        val widthChanged = abs(width - sw) > 0.5f
        sw = width
        stop = top
        sfloor = floor
        for (p in pets) p.setScreen(width, top, floor)
        // 화면이 돌아가면(가로로 영상 보기) 자리를 새 가운데로 다시 잡아요
        if (cinema && widthChanged) assignSeats()
    }

    fun update(dtIn: Float) {
        val dt = dtIn.coerceIn(0f, 0.05f)
        time += dt
        if (later.isNotEmpty()) {
            val todo = ArrayList(later)
            later.clear()
            for (f in todo) f()
        }
        if (pending.isNotEmpty()) {
            // 반응은 for 도중에 목록이 바뀌지 않게 먼저 골라내고 실행해요
            val due = pending.filter { it.at <= time }
            if (due.isNotEmpty()) {
                pending.removeAll(due)
                for (d in due) if (d.pet in pets) d.f(d.pet)
            }
        }
        for (p in pets) p.update(dt)
        ball?.let { updateBall(it, dt) }
        for (d in duets) if (!d.aborted && d.allReady) d.clock = if (d.clock < 0f) 0f else d.clock + dt
        duets.removeAll { it.over }
        scanT += dt
        if (scanT >= 0.25f) {
            scanT = 0f
            scan()
        }
    }

    /** 사용자가 "친구랑 놀아"라고 했을 때 */
    fun requestPlay(e: PetEngine, game: String?, with: String?): Boolean {
        val others = pets.filter { it !== e && !it.isDragging && !it.isFree }
        if (others.isEmpty() || e.isFree) {
            e.shrug()
            return false
        }
        val named = with?.trim()?.takeIf { it.isNotEmpty() }?.let { w ->
            others.firstOrNull { it.name == w } ?: others.firstOrNull { it.name.contains(w) || w.contains(it.name) }
        }
        val friend = named ?: others.minBy { dist(e, it) }
        val kind = Social.fromGame(game) ?: Social.PLAYABLE.random(rnd)
        // 놀자고 한 쪽이 술래/앞장/올라타는 쪽이에요
        val ok = if (kind == Social.STACK) tryStart(kind, friend, e, auto = false, force = true)
        else tryStart(kind, e, friend, auto = false, force = true)
        if (!ok) e.shrug()
        return ok
    }

    /** "다들 모여!" */
    fun gather(caller: PetEngine) {
        var k = 0
        for (o in pets) {
            if (o === caller || o.isDragging) continue
            k++
            val side = if (k % 2 == 1) 1f else -1f
            o.comeTo(caller, side * 11f * ((k + 1) / 2))
        }
        if (k == 0) caller.shrug()
    }

    // ─────────────────────────────────────────────────────
    // 영화관 모드
    // ─────────────────────────────────────────────────────

    fun setCinema(on: Boolean) {
        if (on == cinema) return
        cinema = on
        if (on) {
            // 놀던 건 그만하고 자리로
            for (d in duets) d.aborted = true
            assignSeats()
        } else {
            for (p in pets) p.leaveSeat()
        }
    }

    /** 바닥 가운데부터 나란히 자리를 줘요. 지금 왼쪽에 있는 애가 왼쪽 자리(서로 길을 안 건너게) */
    private fun assignSeats() {
        if (sw <= 0f || pets.isEmpty()) return
        val sorted = pets.sortedBy { it.centerX }
        val n = sorted.size
        val gap = min(13f * unit, (sw - 16f * unit) / max(1, n - 1))
        for ((i, p) in sorted.withIndex()) p.takeSeat(sw / 2f + (i - (n - 1) / 2f) * gap)
    }

    // ─────────────────────────────────────────────────────
    // 폰 상태(배터리, 시간, 화면 켜짐)
    // ─────────────────────────────────────────────────────

    /**
     * 배터리 상태가 바뀔 때마다 불러요. 처음 한 번은 기준만 잡고 반응하지 않아요.
     * react가 false면(화면이 꺼져 있거나 잠겨 있으면) 기운만 바뀌고 번쩍/한숨 같은 반응은 안 해요
     */
    fun setBattery(level: Int, charging: Boolean, full: Boolean, react: Boolean = true) {
        val first = battery < 0
        val oldTired = tirednessFor(battery, this.charging)
        val wasCharging = this.charging
        val wasFull = this.full
        battery = level.coerceIn(0, 100)
        this.charging = charging
        this.full = charging && (full || battery >= 100)
        for (p in pets) applyMood(p)
        if (first || !react) return
        when {
            charging && !wasCharging -> stagger { it.onPowerUp() }
            !charging && wasCharging -> stagger { if (rnd.nextFloat() < 0.6f) it.onUnplugged() }
            this.full && !wasFull -> stagger { it.onFullCharge() }
        }
        val newTired = tirednessFor(battery, charging)
        // 배터리가 간당간당해지면 한숨(배터리가 왔다 갔다 해도 5분에 한 번만)
        if (newTired > oldTired && time - lastSigh > 300f) {
            lastSigh = time
            stagger { it.onLowBattery() }
        }
    }

    /** 지금 시각(0~23시, 분). 밤이면 졸려해요 */
    fun setClock(hour: Int, minute: Int) {
        this.hour = hour
        this.minute = minute
        for (p in pets) applyMood(p)
    }

    /** 화면이 켜졌어요. 한참(10분 넘게) 꺼져 있었으면 다들 기지개를 켜요 */
    fun screenOn(offSeconds: Float) {
        if (offSeconds >= 600f) stagger(0.3f, 1.2f) { it.onWakeUp() }
    }

    val isNight get() = hour >= 23 || hour < 6

    private fun tirednessFor(level: Int, charging: Boolean) = when {
        level < 0 || charging -> 0
        level <= 5 -> 2
        level <= 15 -> 1
        else -> 0
    }

    private fun applyMood(p: PetEngine) {
        p.tiredness = tirednessFor(battery, charging)
        p.sleepy = isNight
    }

    /** 다 같이 똑같이 움직이면 어색하니까 마리마다 조금씩 늦게 */
    private fun stagger(from: Float = 0.05f, to: Float = 0.7f, f: (PetEngine) -> Unit) {
        for (p in pets) pending.add(Pending(time + from + (to - from) * rnd.nextFloat(), p, f))
    }

    private fun phoneNote(): String {
        val parts = ArrayList<String>()
        if (battery >= 0) {
            val mood = when (tirednessFor(battery, charging)) {
                2 -> " → 거의 방전이라 너는 녹초야. 아주 힘없이 말해"
                1 -> " → 배터리가 얼마 없어서 너는 기운이 없어. 힘없이 말해"
                else -> if (charging) " → 충전 중이라 기운이 나" else ""
            }
            parts.add("폰 배터리 %d%%%s%s".format(battery, if (charging) "(충전 중)" else "", mood))
        }
        parts.add("지금 시각 %02d:%02d%s".format(hour, minute, if (isNight) " → 밤이라 졸려" else ""))
        return parts.joinToString(" / ")
    }

    // ─────────────────────────────────────────────────────
    // 장난감 공
    // ─────────────────────────────────────────────────────

    /** 공을 꺼내요(이미 있으면 그대로). (x, y)는 공 가운데 */
    fun spawnBall(x: Float, y: Float): Ball {
        ball?.let { return it }
        val r = Ball.RADIUS * unit
        return Ball(x.coerceIn(r, sw - r), y.coerceIn(stop + r, sfloor - r)).also {
            ball = it
            seenKicks = 0
        }
    }

    /** 공을 치워요 */
    fun removeBall() {
        ball?.let {
            it.gone = true
            it.held = null
        }
        ball = null
    }

    /** 사용자가 공을 잡았어요: 다들 쳐다봐요 */
    fun grabBall() {
        val b = ball ?: return
        b.grabbed = true
        b.held = null
        b.vx = 0f
        b.vy = 0f
        exciteAll(b, 0.85f)
    }

    /** 사용자가 공을 움직이는 중 */
    fun moveBall(x: Float, y: Float) {
        val b = ball ?: return
        val r = Ball.RADIUS * unit
        b.x = x.coerceIn(r, sw - r)
        b.y = y.coerceIn(stop + r, sfloor - r)
    }

    /** 사용자가 공을 놓았어요(속도가 있으면 던진 거예요) */
    fun releaseBall(vx: Float, vy: Float) {
        val b = ball ?: return
        b.grabbed = false
        val max = 150f * unit
        b.vx = vx.coerceIn(-max, max)
        b.vy = vy.coerceIn(-max, max)
        b.lastKicker = null
        b.kicks++
        exciteAll(b, 0.85f)
    }

    /** 공을 톡 눌렀을 때: 통 튀어 올라요 */
    fun popBall() {
        val b = ball ?: return
        b.grabbed = false
        b.vx = (rnd.nextFloat() - 0.5f) * 16f * unit
        b.vy = -45f * unit
        b.kicks++
        exciteAll(b, 0.85f)
    }

    /** 공을 던져요(알림의 "공 던지기" 등). 없으면 위에서 던져 넣고, 이미 있으면 그 자리에서 크게 띄워요 */
    fun throwBallIn() {
        val r = Ball.RADIUS * unit
        val old = ball
        val b = old ?: spawnBall(sw * (0.2f + 0.6f * rnd.nextFloat()), stop + r * 4f)
        b.held = null
        b.grabbed = false
        if (old == null) {
            b.vx = (if (rnd.nextBoolean()) 1f else -1f) * (20f + 30f * rnd.nextFloat()) * unit
            b.vy = 0f
        } else {
            // 화면 가운데 쪽으로 높이 던져요
            val toward = if (b.x < sw / 2f) 1f else -1f
            b.vx = toward * (15f + 25f * rnd.nextFloat()) * unit
            b.vy = -(70f + 30f * rnd.nextFloat()) * unit
        }
        b.lastKicker = null
        b.kicks++
        exciteAll(b, 0.85f)
    }

    /** "공놀이 하자": 공을 꺼내서 그 펫이 먼저 차요 */
    private fun playBallWith(p: PetEngine) {
        val r = Ball.RADIUS * unit
        val b = ball ?: spawnBall(p.x + p.facing * 6f * unit, sfloor - r)
        if (b.grabbed) return
        p.startBall(b, kickFirst = true)
        exciteAll(b, 0.5f, except = p)
    }

    private fun exciteAll(b: Ball, chance: Float, except: PetEngine? = null) {
        if (cinema) return
        for (p in pets) if (p !== except && !p.isPlayingBall && p.canPlayBall() && rnd.nextFloat() < chance * p.playfulness) p.startBall(b)
    }

    private fun ballNote(): String {
        val b = ball ?: return ""
        val holder = b.held
        val where = when {
            holder != null -> "${holder.name}가 머리에 이고 있음"
            b.y > sfloor - Ball.RADIUS * unit * 1.5f -> "바닥"
            else -> "공중"
        }
        return "장난감 공: %s (x=%.2f)".format(where, b.x / sw)
    }

    private fun updateBall(b: Ball, dt: Float) {
        val u = unit
        val r = Ball.RADIUS * u
        b.squash += (1f - b.squash) * min(1f, dt * 14f)
        // 누가 찼으면 그 순간을 기록해요(찬 애한테는 바로 다시 안 부딪히게)
        if (b.kicks != seenKicks) {
            seenKicks = b.kicks
            b.lastKickAt = time
        }
        if (b.grabbed) {
            b.restTime = 0f
            return
        }
        val h = b.held
        if (h != null) {
            h.holdPoint(r, bb)
            // 집어 올리는 순간엔 원래 자리에서 머리 위로 스르륵(한 프레임에 확 붙지 않게)
            if (b.holdOf !== h) {
                b.holdOf = h
                b.holdOx = b.x - bb[0]
                b.holdOy = b.y - bb[1]
            }
            val k = exp(-dt * 12f)
            b.holdOx *= k
            b.holdOy *= k
            b.x = bb[0] + b.holdOx
            b.y = bb[1] + b.holdOy
            b.vx = 0f
            b.vy = 0f
            b.restTime = 0f
            return
        }
        b.holdOf = null
        b.vy += 200f * u * dt
        b.vx *= (1f - min(1f, dt * 0.3f))
        b.x += b.vx * dt
        b.y += b.vy * dt
        bonkPets(b, r)
        // 벽, 천장
        if (b.x < r) { b.x = r; b.vx = abs(b.vx) * 0.75f }
        if (b.x > sw - r) { b.x = sw - r; b.vx = -abs(b.vx) * 0.75f }
        if (b.y < stop + r) { b.y = stop + r; b.vy = abs(b.vy) * 0.6f }
        // 바닥: 통통 튀다가 굴러가요
        val fl = sfloor - r
        var onFloor = false
        if (b.y >= fl) {
            b.y = fl
            if (b.vy > 40f * u) {
                b.squash = 1f - min(0.3f, b.vy / (u * 400f))
                b.vy = -b.vy * 0.55f
            } else {
                b.vy = 0f
                onFloor = true
            }
            b.vx *= (1f - min(1f, dt * 1.2f))
            if (abs(b.vx) < 2f * u) b.vx = 0f
        }
        b.spin += b.vx * dt / r * 57.3f
        b.restTime = if (onFloor && b.vx == 0f) b.restTime + dt else 0f
    }

    /** 날아가다 펫한테 맞으면 통 튕기고 펫은 깜짝 */
    private fun bonkPets(b: Ball, r: Float) {
        val u = unit
        if (hypot(b.vx, b.vy) <= 30f * u) return
        for (p in pets) {
            if (p.isDragging || p.isFree) continue
            if (p === b.lastKicker && time - b.lastKickAt < 0.4f) continue
            if (time - (bonkedAt[p.uid] ?: -9f) < 0.5f) continue
            p.bounds(bb)
            val nx = b.x.coerceIn(bb[0], bb[2])
            val ny = b.y.coerceIn(bb[1], bb[3])
            var dx = b.x - nx
            var dy = b.y - ny
            val d = hypot(dx, dy)
            if (d > r) continue
            bonkedAt[p.uid] = time
            val cx = (bb[0] + bb[2]) / 2f
            if (d < 1e-3f) {
                // 공 가운데가 몸 안까지 들어왔으면 가까운 쪽(위/옆)으로 빼요
                val up = b.y - bb[1]
                val side = min(b.x - bb[0], bb[2] - b.x)
                if (up <= side) { dx = 0f; dy = -1f } else { dx = if (b.x < cx) -1f else 1f; dy = 0f }
            } else {
                dx /= d
                dy /= d
            }
            // 겹친 만큼 밀어내되, 한 프레임에 조금씩만(공이 툭 튀어 보이지 않게)
            val push = min(r - d, 1.2f * u)
            b.x += dx * push
            b.y += dy * push
            if (dy < -0.5f) {
                // 머리에 맞으면 위로, 그리고 옆으로도 튀어서 머리 위에 계속 머물지 않아요
                b.vy = -abs(b.vy) * 0.5f - 4f * u
                val side = if (b.x >= cx) 1f else -1f
                b.vx = side * (abs(b.vx) * 0.5f + (10f + 12f * rnd.nextFloat()) * u)
            } else {
                b.vx = (if (b.x < cx) -1f else 1f) * abs(b.vx) * 0.6f
                if (b.vy > 0f && dy > 0.5f) b.vy = abs(b.vy) * 0.5f
            }
            p.bonk()
            break
        }
    }

    private fun friendsOf(e: PetEngine): String = pets.filter { it !== e }.joinToString(", ") {
        val where = if (it.isFree) "공중" else PetEngine.SURFACE_NAMES[it.surface]
        "%s(%s, x=%.2f)".format(it.name, where, it.centerX / it.screenW)
    }

    private fun dist(a: PetEngine, b: PetEngine): Float {
        val dx = a.centerX - b.centerX
        val dy = a.centerY - b.centerY
        return dx * dx + dy * dy
    }

    private fun key(a: PetEngine, b: PetEngine): Long {
        val lo = minOf(a.uid, b.uid).toLong()
        val hi = maxOf(a.uid, b.uid).toLong()
        return lo * 100000L + hi
    }

    private fun ready(a: PetEngine, b: PetEngine) = time >= (cool[key(a, b)] ?: 0f)

    private fun scan() {
        // 영화관에선 다들 얌전히 봐요
        if (cinema) return
        // 공놀이: 누가 차면 근처 친구들도 끼어들고, 공이 오래 가만히 있으면 가끔 누가 와서 굴려요(혼자여도)
        val ball = this.ball
        if (ball != null && !ball.grabbed) {
            if (time - ball.lastKickAt < 0.3f) {
                for (p in pets) if (!p.isPlayingBall && p.canPlayBall() && rnd.nextFloat() < 0.12f * p.playfulness) p.startBall(ball)
            }
            if (ball.held == null && ball.restTime > 4f && rnd.nextFloat() < 0.015f) {
                pets.filter { !it.isPlayingBall && it.canPlayBall() && rnd.nextFloat() < it.playfulness }.randomOrNull(rnd)?.startBall(ball)
            }
        }

        if (pets.size < 2) return
        val u = pets[0].unit

        // 1) 누가 들려 다니면 다른 애들이 쳐다봐요
        for (p in pets) if (p.isDragging) {
            for (o in pets) if (o !== p && o.isSocialAvailable && ready(o, p)) start(Social.WATCH, o, p, auto = true)
        }

        // 2) 마주 보고 걷다가 부딪히면 쿵
        for (i in pets.indices) for (j in i + 1 until pets.size) {
            val a = pets[i]
            val b = pets[j]
            if (!a.isAutoWalking || !b.isAutoWalking || a.isFree || b.isFree || a.surface != b.surface) continue
            val d = b.pos - a.pos
            val sg = sign(d).toInt()
            if (abs(d) < u * 9f && a.facing == sg && b.facing == -sg && ready(a, b)) start(Social.BUMP, a, b, auto = true)
        }

        // 3) 혼자 자고 있으면 옆에 와서 같이 자요
        for (p in pets) if (p.autoSleepRemaining > 6f && rnd.nextFloat() < 0.04f) {
            val o = pets.filter { it !== p && it.isSocialAvailable && it.canMove() && ready(it, p) }.randomOrNull(rnd)
            if (o != null && p.currentDuet == null) start(Social.SLEEP_TOGETHER, o, p, auto = true)
        }

        // 4) 가까이 지나가다 마주치면 인사
        for (i in pets.indices) for (j in i + 1 until pets.size) {
            val a = pets[i]
            val b = pets[j]
            if (!a.isSocialAvailable || !b.isSocialAvailable || a.surface != b.surface) continue
            if (abs(b.pos - a.pos) < u * 16f && ready(a, b) && rnd.nextFloat() < 0.3f * min(a.playfulness, b.playfulness)) {
                val kind = listOf(Social.GREET, Social.GREET, Social.HIGH_FIVE, Social.NUZZLE).random(rnd)
                tryStart(kind, a, b, auto = true, force = false)
            }
        }

        // 5) 서로 겹쳐 서 있으면 한 발짝 비켜서요
        for (i in pets.indices) for (j in i + 1 until pets.size) {
            val a = pets[i]
            val b = pets[j]
            if (a.isFree || b.isFree || a.surface != b.surface) continue
            val d = b.pos - a.pos
            if (abs(d) < u * 7.5f) {
                val dir = if (d >= 0f) 1 else -1
                if (b.isIdle) b.nudge(dir) else if (a.isIdle) a.nudge(-dir)
            }
        }

        // 7) 심심하면 같이 놀자고 해요(평균 20초에 한 번쯤)
        if (rnd.nextFloat() < 0.0125f) {
            val avail = pets.filter { it.isSocialAvailable && rnd.nextFloat() < it.playfulness }
            if (avail.size >= 2) {
                val a = avail.random(rnd)
                val b = avail.filter { it !== a }.random(rnd)
                if (ready(a, b)) tryStart(Social.PLAYABLE.random(rnd), a, b, auto = true, force = false)
            }
        }
    }

    private fun tryStart(kind: Social, a: PetEngine, b: PetEngine, auto: Boolean, force: Boolean): Boolean {
        if (a.isFree || b.isFree || a.isDragging || b.isDragging) return false
        if (!a.canBeInterrupted || !b.canBeInterrupted) return false
        if (!force) when (kind) {
            Social.CHASE, Social.FOLLOW -> if (!a.canMove() || !b.canMove()) return false
            Social.PRANK -> if (!a.canMove()) return false
            else -> {}
        }
        return start(kind, a, b, auto, force)
    }

    private fun start(kind: Social, a: PetEngine, b: PetEngine, auto: Boolean, force: Boolean = false): Boolean {
        if (!a.canBeInterrupted || (kind.twoSided && !b.canBeInterrupted)) return false
        // 저절로 시작하는 놀이는 이미 다른 놀이 중인 애를 끌어오지 않아요(한 번에 두 놀이가 꼬이지 않게)
        if (!force && (a.currentDuet != null || (kind.twoSided && b.currentDuet != null))) return false
        val d = Duet(kind, a, b)
        d.dur = 9f + rnd.nextFloat() * 5f
        if (kind.approach && !a.planDuet(d, b, force)) return false
        a.startSocial(d, 0, auto)
        if (kind.twoSided) b.startSocial(d, 1, auto)
        duets.add(d)
        cool[key(a, b)] = time + kind.cooldown + (if (auto) 10f else 0f)
        return true
    }
}

package com.loosehands.pet.engine

import kotlin.math.abs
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
    JEALOUS("질투", 9f, true, twoSided = false, cooldown = 15f),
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

    fun add(e: PetEngine) {
        pets.add(e)
        e.onPlay = { me, game, with -> requestPlay(me, game, with) }
        e.onGather = { me -> gather(me) }
        e.friendsNote = { friendsOf(e) }
        if (sw > 0f) e.setScreen(sw, stop, sfloor)
    }

    fun remove(e: PetEngine) {
        for (d in duets) if (d.a === e || d.b === e) d.aborted = true
        pets.remove(e)
        e.onPlay = null
        e.onGather = null
        e.friendsNote = null
    }

    fun setScreen(width: Float, top: Float, floor: Float) {
        sw = width
        stop = top
        sfloor = floor
        for (p in pets) p.setScreen(width, top, floor)
    }

    fun update(dtIn: Float) {
        val dt = dtIn.coerceIn(0f, 0.05f)
        time += dt
        for (p in pets) p.update(dt)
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

        // 3) 누가 쓰다듬받으면 다른 애가 질투해서 달려와요
        for (p in pets) if (p.isBeingPetted && rnd.nextFloat() < 0.15f) {
            val o = pets.filter { it !== p && it.isSocialAvailable && it.canMove() && ready(it, p) }.randomOrNull(rnd)
            if (o != null) start(Social.JEALOUS, o, p, auto = true)
        }

        // 4) 혼자 자고 있으면 옆에 와서 같이 자요
        for (p in pets) if (p.autoSleepRemaining > 6f && rnd.nextFloat() < 0.04f) {
            val o = pets.filter { it !== p && it.isSocialAvailable && it.canMove() && ready(it, p) }.randomOrNull(rnd)
            if (o != null) start(Social.SLEEP_TOGETHER, o, p, auto = true)
        }

        // 5) 가까이 지나가다 마주치면 인사
        for (i in pets.indices) for (j in i + 1 until pets.size) {
            val a = pets[i]
            val b = pets[j]
            if (!a.isSocialAvailable || !b.isSocialAvailable || a.surface != b.surface) continue
            if (abs(b.pos - a.pos) < u * 16f && ready(a, b) && rnd.nextFloat() < 0.3f) {
                val kind = listOf(Social.GREET, Social.GREET, Social.HIGH_FIVE, Social.NUZZLE).random(rnd)
                tryStart(kind, a, b, auto = true, force = false)
            }
        }

        // 6) 서로 겹쳐 서 있으면 한 발짝 비켜서요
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
            val avail = pets.filter { it.isSocialAvailable }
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

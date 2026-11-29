import com.loosehands.pet.engine.PetCommand
import com.loosehands.pet.engine.PetEngine
import com.loosehands.pet.engine.PetWorld
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * 순간이동 탐지기. 펫 여러 마리를 오래 돌리면서(말로 시키기, 집어 던지기, 키보드 올리고 내리기 섞어서)
 * 한 프레임(60fps)에 말이 안 되게 크게 움직이거나 확 돌아가는 순간을 잡아요.
 */
fun main() {
    val seed = System.getenv("SEED")?.toIntOrNull() ?: 11
    val rnd = Random(seed)
    val world = PetWorld(Random(seed + 1))
    val names = listOf("a", "b", "c", "d", "e")
    val pets = names.mapIndexed { i, n -> PetEngine(Random(seed * 100 + i)).apply { unit = 12f; name = n } }
    pets.forEach { world.add(it) }
    world.unit = 12f
    val W = 1080f
    val top = 100f
    val normalFloor = 2200f
    var floor = normalFloor
    world.setScreen(W, top, floor)
    world.spawnBall(W / 2f, floor - 30f)
    world.setBattery(70, charging = false, full = false)
    world.setClock(15, 0)
    var level = 70
    var charging = false
    val u = 12f
    val dt = 1f / 60f
    val bb = FloatArray(4)
    val prev = Array(pets.size) { FloatArray(3) }
    val prevInfo = Array(pets.size) { "" }
    val hist = Array(pets.size) { ArrayDeque<String>() }
    val lastAct = Array(pets.size) { "" }
    val had = BooleanArray(pets.size)
    var jumps = 0
    val samples = ArrayList<String>()
    var dragPet: PetEngine? = null
    val replyAt = FloatArray(pets.size)
    var dragUntil = 0f
    var ballDragUntil = -1f
    val prevBall = FloatArray(2)
    var hadBall = false
    var ballJumps = 0
    var ballTeleportMax = 0f
    var t = 0f
    val total = 600f
    while (t < total) {
        // 1초마다 아무 펫한테 아무 말이나
        if ((t * 60).toInt() % 60 == 0) {
            val p = pets.random(rnd)
            val r = rnd.nextFloat()
            val cmd = when {
                r < 0.15f -> PetCommand("move_to", x = rnd.nextFloat(), y = rnd.nextFloat())
                r < 0.25f -> PetCommand("move_by", dx = rnd.nextFloat() - 0.5f, dy = 0f)
                r < 0.32f -> PetCommand("hide", side = if (rnd.nextBoolean()) "left" else "right")
                r < 0.40f -> PetCommand("drop")
                r < 0.60f -> PetCommand("play", game = listOf("greet", "high_five", "dance", "hammer", "nuzzle", "chase", "follow", "stack", "prank", "sleep_together").random(rnd), with = names.random(rnd))
                r < 0.62f -> PetCommand("gather")
                r < 0.65f -> PetCommand(if (rnd.nextBoolean()) "movie_on" else "movie_off")
                r < 0.70f -> PetCommand("stay")
                r < 0.80f -> PetCommand("roam")
                r < 0.85f -> PetCommand("sleep", seconds = 5f)
                else -> PetCommand(listOf("hop", "dance", "tinker", "look_around", "surprised", "greet").random(rnd), seconds = 2f)
            }
            p.command(listOf(cmd))
        }
        // 가끔 말을 걸어서 대답을 기다리게(1~4초 뒤 대답과 함께 행동 몇 개)
        if (rnd.nextFloat() < 0.01f) {
            val p = pets.random(rnd)
            if (!p.thinking) { p.thinking = true; replyAt[pets.indexOf(p)] = t + 1f + rnd.nextFloat() * 3f }
        }
        for ((i, p) in pets.withIndex()) if (p.thinking && t >= replyAt[i]) {
            p.thinking = false
            p.command(listOf(PetCommand("move_to", x = rnd.nextFloat(), y = rnd.nextFloat()), PetCommand("hop")))
        }
        // 가끔 집어서 휘두르다 던지기
        if (dragPet == null && rnd.nextFloat() < 0.004f) {
            val p = pets.random(rnd)
            if (!p.isDragging) {
                p.beginDrag(p.x, p.y - 30f)
                dragPet = p
                dragUntil = t + 1f + rnd.nextFloat() * 2f
            }
        }
        dragPet?.let { p ->
            if (t < dragUntil) p.dragTo(540f + 450f * kotlin.math.sin(t * 5f), 1100f + 700f * kotlin.math.cos(t * 3.3f))
            else {
                p.endDrag((rnd.nextFloat() - 0.5f) * 4000f, (rnd.nextFloat() - 0.7f) * 3000f)
                dragPet = null
            }
        }
        // 공: 가끔 잡아서 휘두르다 던지기, 톡 치기, 위에서 던져 넣기, 치웠다 다시 꺼내기, "공놀이 하자"
        var ballEvent = false
        if (ballDragUntil < 0f && rnd.nextFloat() < 0.006f) {
            val b = world.ball
            ballEvent = b == null
            val r = rnd.nextFloat()
            when {
                b == null -> if (r < 0.5f) world.throwBallIn() else world.spawnBall(rnd.nextFloat() * W, floor - 30f)
                r < 0.45f -> { world.grabBall(); ballDragUntil = t + 0.5f + rnd.nextFloat() * 1.5f }
                r < 0.65f -> world.popBall()
                r < 0.80f -> world.throwBallIn()
                r < 0.88f -> world.removeBall()
                else -> pets.random(rnd).command(listOf(PetCommand("ball")))
            }
        }
        if (ballDragUntil >= 0f) {
            if (t < ballDragUntil) world.moveBall(540f + 400f * kotlin.math.sin(t * 4f), 1100f + 600f * kotlin.math.cos(t * 2.7f))
            else {
                world.releaseBall((rnd.nextFloat() - 0.5f) * 3000f, (rnd.nextFloat() - 0.7f) * 2500f)
                ballDragUntil = -1f
            }
        }
        // 폰 상태: 배터리가 오르락내리락, 충전기 꽂았다 뺐다, 밤낮 바뀌기, 화면 껐다 켜기
        if (rnd.nextFloat() < 0.004f) {
            when (rnd.nextInt(4)) {
                0 -> {
                    charging = !charging
                    // 영화관 모드도 가끔 켰다 껐다(화면도 가로/세로로 돌려요)
                    if (rnd.nextFloat() < 0.5f) world.setCinema(!world.cinema)
                }
                1 -> level = rnd.nextInt(0, 101)
                2 -> world.setClock(rnd.nextInt(24), rnd.nextInt(60))
                else -> world.screenOn(if (rnd.nextBoolean()) 3600f else 30f)
            }
            world.setBattery(level, charging, charging && level >= 100)
        }
        // 20초마다 키보드 올렸다 내리기(앱처럼 바닥을 부드럽게 따라가요)
        val kb = (t % 20f) in 8f..14f
        val target = if (kb) 1300f else normalFloor
        val floorMoving = abs(target - floor) > 0.5f
        if (floorMoving) {
            floor += (target - floor) * minOf(1f, dt * 12f)
            if (abs(target - floor) <= 0.5f) floor = target
            world.setScreen(W, top, floor)
        }
        world.update(dt)
        // 공도 순간이동하면 안 돼요(사용자가 들고 있을 때, 바닥이 움직일 때 빼고)
        val b = world.ball
        if (b != null) {
            if (hadBall && !ballEvent && !b.grabbed && ballDragUntil < 0f && !floorMoving) {
                val mv = hypot(b.x - prevBall[0], b.y - prevBall[1]) / u
                // 실제 속도로 갈 수 있는 거리보다 1.5칸 넘게 더 가면 순간이동
                val extra = mv - hypot(b.vx, b.vy) * dt / u
                ballTeleportMax = maxOf(ballTeleportMax, extra)
                if (extra > 1.5f) {
                    ballJumps++
                    if (samples.size < 25) samples.add("t=%.2f 공 move=%.1f칸 held=${b.held?.name} (%.0f,%.0f)→(%.0f,%.0f)".format(t, mv, prevBall[0], prevBall[1], b.x, b.y))
                }
            }
            prevBall[0] = b.x; prevBall[1] = b.y
            hadBall = true
        } else hadBall = false
        for ((i, p) in pets.withIndex()) {
            if (p.activityName != lastAct[i]) {
                lastAct[i] = p.activityName
                hist[i].addLast("%.2f:%s(s=%.0f,surf=%d)".format(t, p.activityName, p.pos, p.surface))
                while (hist[i].size > 10) hist[i].removeFirst()
            }
            // 자세가 바뀌어 그림 크기가 달라지는 건 이동이 아니니까, 발 위치로 재요
            val cx = p.x
            val cy = p.y
            val ang = p.angle.value
            if (had[i] && !p.isDragging && !floorMoving) {
                val move = hypot(cx - prev[i][0], cy - prev[i][1]) / u
                val turn = abs(ang - prev[i][2])
                // 떨어질 땐 최대 낙하 속도(약 5칸/프레임)까지, 그 외엔 뛰기/점프 최고 속도(1칸/프레임 남짓)의 두 배까지만 정상으로 봐요
                val limit = if (p.isAirborne) 7f else 2.5f
                if (move > limit || turn > 30f) {
                    jumps++
                    if (samples.size < 25) samples.add("t=%.2f %s %s move=%.1f칸 turn=%.0f° 바닥=%.0f\n      전: %s\n      후: %s\n      기록: %s".format(t, p.name, p.activityName, move, turn, floor, prevInfo[i], "surf=${p.surface} pos=%.0f free=${p.isFree} x=%.0f y=%.0f".format(p.pos, p.x, p.y), hist[i].joinToString(" → ")))
                }
            }
            prev[i][0] = cx; prev[i][1] = cy; prev[i][2] = ang
            prevInfo[i] = "${p.activityName} surf=${p.surface} pos=%.0f free=${p.isFree} x=%.0f y=%.0f 바닥=%.0f".format(p.pos, p.x, p.y, floor)
            had[i] = true
        }
        t += dt
    }
    println("10분, 60fps, 펫 ${pets.size}마리: 순간이동/급회전 ${jumps}번, 공 순간이동 ${ballJumps}번(속도보다 더 간 최대 %.1f칸)".format(ballTeleportMax))
    samples.forEach { println("  $it") }
}

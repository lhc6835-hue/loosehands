import com.loosehands.pet.engine.PetCommand
import com.loosehands.pet.engine.PetEngine
import com.loosehands.pet.engine.PetWorld
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 앱(PetService)과 같은 규칙으로 펫 창을 놓아보고 확인해요.
 *  - 실행 중 창 크기 변경: 0번이어야 해요(크기를 바꾸면 창이 얼어요)
 *  - 펫이 창 밖으로 잘리는 프레임 수
 *  - 작은 창/큰 창 바꿔 쓰는 횟수
 */
fun main() {
    val world = PetWorld(Random(3))
    val pets = List(4) { PetEngine(Random(40 + it)).apply { unit = 12f; name = "p$it" } }
    pets.forEach { world.add(it) }
    val floor = 2200f
    world.setScreen(1080f, 100f, floor)
    pets[0].command(listOf(PetCommand("play", game = "chase", with = "p1")))
    val u = 12f
    val small = (15f * u).roundToInt()
    val big = (21f * u).roundToInt()
    val bb = FloatArray(4)
    class W { var useBig = false; var fitSince = -1f; var switches = 0; var clipped = 0; var clippedAir = 0; var x = 0; var y = 0; var moves = 0 }
    val ws = List(pets.size) { W() }
    var t = 0f
    var frames = 0
    while (t < 300f) {
        if ((t * 10).toInt() % 300 == 0) pets[(t / 30).toInt() % pets.size].command(listOf(PetCommand("roam")))
        // 폰 상태 반응(충전 번쩍, 한숨, 기지개)도 창 안에 들어가는지 봐요
        if (frames % 1200 == 600) {
            val k = frames / 1200
            world.setBattery(if (k % 3 == 1) 10 else 60, charging = k % 2 == 0, full = false)
            world.setClock(if (k % 4 == 3) 2 else 14, 0)
            world.screenOn(3600f)
            world.setCinema(k % 3 == 2)
        }
        val dragging = t % 40f in 20f..23f
        val d = pets[1]
        if (dragging && !d.isDragging) d.beginDrag(d.x, d.y)
        if (d.isDragging) {
            if (dragging) d.dragTo(540f + 400f * kotlin.math.sin(t * 9f), 1200f + 500f * kotlin.math.cos(t * 7f)) else d.endDrag(3000f, -2000f)
        }
        world.update(1f / 120f)
        for ((i, e) in pets.withIndex()) {
            val s = ws[i]
            e.bounds(bb)
            val pad = 0.6f * u
            val bw = bb[2] - bb[0] + 2 * pad
            val bh = bb[3] - bb[1] + 2 * pad
            val needBig = e.isAirborne || bw > small || bh > small
            if (needBig) { s.fitSince = -1f; if (!s.useBig) { s.useBig = true; s.switches++ } }
            else if (s.useBig) {
                if (s.fitSince < 0f) s.fitSince = world.time
                if (world.time - s.fitSince > 0.4f) { s.fitSince = -1f; s.useBig = false; s.switches++ }
            }
            val size = if (s.useBig) big else small
            val cx = (bb[0] + bb[2]) / 2f
            val cy = (bb[1] + bb[3]) / 2f
            val maxBottom = maxOf(floor + 1.2f * u, bb[3] + pad)
            val wx = (cx - size / 2f).roundToInt()
            val wy = minOf(cy - size / 2f, maxBottom - size).roundToInt()
            if (wx != s.x || wy != s.y) s.moves++
            s.x = wx; s.y = wy
            // 펫(그림자 포함)이 창 밖으로 나가는지
            val out = bb[0] < wx - 0.5f || bb[2] > wx + size + 0.5f || bb[1] < wy - 0.5f || bb[3] > wy + size + 0.5f
            if (out) {
                s.clipped++; if (e.isAirborne) s.clippedAir++
                if (System.getenv("DEBUG_CLIP") != null && s.clipped % 10 == 1) println("clip p$i t=%.2f big=${s.useBig} air=${e.isAirborne} bw=%.1f bh=%.1f size=%.1f fitSince=%.2f desc=${e.describe().take(40)} pose=${e.pose.height}".format(world.time, bw / u, bh / u, size / u, s.fitSince))
            }
        }
        frames++
        t += 1f / 120f
    }
    println("5분, 120fps, 펫 ${pets.size}마리, 실행 중 창 크기 변경: 0번(크기 고정 창)")
    for ((i, s) in ws.withIndex()) {
        println("펫$i: 창 바꿔 쓰기 ${s.switches}번(분당 %.1f), 잘린 프레임 ${s.clipped}/$frames (들려 있을 때 ${s.clippedAir}), 위치 이동 ${s.moves}번".format(s.switches / 5f))
    }
}

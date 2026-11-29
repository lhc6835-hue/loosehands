import com.loosehands.pet.engine.PetCommand
import com.loosehands.pet.engine.PetEngine
import com.loosehands.pet.engine.PetWorld
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 펫 창 크기를 몇 번이나 바꾸게 되는지 세어봐요(창 크기 변경이 잦으면 움직임이 끊겨요).
 * 예전 방식(매번 딱 맞게)과 지금 방식(여유 있게 키우고 천천히 줄이기, 공중에선 전체 화면)을 비교해요.
 */
fun main() {
    val world = PetWorld(Random(3))
    val pets = List(3) { PetEngine(Random(40 + it)).apply { unit = 12f; name = "p$it" } }
    pets.forEach { world.add(it) }
    world.setScreen(1080f, 100f, 2200f)
    pets[0].command(listOf(PetCommand("play", game = "chase", with = "p1")))
    val u = 12f
    val q = u
    val floor = 2200f
    val bb = FloatArray(4)
    class W { var w = 0; var h = 0; var since = -1f; var big = false; var old = 0; var new = 0; var newAir = 0; var oldW = 0; var oldH = 0 }
    val ws = List(3) { W() }
    var t = 0f
    val air = (19f * u).roundToInt()
    while (t < 180f) {
        if ((t * 10).toInt() % 300 == 0) pets[(t / 30).toInt() % 3].command(listOf(PetCommand("roam")))
        // 가끔 손가락을 대고(0.15초 뒤부터) 집어서 휙휙 흔들기
        val touching = t % 40f in 19.85f..23f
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
            val tw = (ceil((bb[2] - bb[0] + 2 * pad) / q) * q).roundToInt()
            val th = (ceil((minOf(bb[3] + pad, floor + 1.2f * u) - (bb[1] - pad)) / q) * q).roundToInt()
            // 예전: 매번 딱 맞게
            if (tw != s.oldW || th != s.oldH) { s.old++; s.oldW = tw; s.oldH = th }
            // 지금
            var w = s.w
            var h = s.h
            val pressed = i == 1 && touching
            if (w == 0) { w = tw; h = th } else if (e.isAirborne || pressed) {
                w = maxOf(w, air, tw); h = maxOf(h, air, th); s.big = true; s.since = -1f
            } else {
                if (s.big) { s.big = false; s.since = world.time }
                if (tw > w) w = tw + q.toInt()
                if (th > h) h = th + q.toInt()
                if (tw < w - 2.5f * q || th < h - 2.5f * q) {
                    if (s.since < 0f) s.since = world.time
                    if (world.time - s.since > 0.8f) { w = tw + q.toInt(); h = th + q.toInt(); s.since = -1f }
                } else s.since = -1f
            }
            if (w != s.w || h != s.h) {
                s.new++
                // 빠르게 움직이는 중(들려 있거나 떨어지는 중)에 크기가 바뀌면 끊겨 보여요
                if (e.isAirborne) s.newAir++
                s.w = w; s.h = h
            }
        }
        t += 1f / 120f
    }
    println("3분, 120fps, 펫 3마리")
    for ((i, s) in ws.withIndex()) println("펫$i: 예전 창 크기 변경 ${s.old}번 (초당 %.1f) → 지금 ${s.new}번 (초당 %.2f), 그중 들려 있거나 떨어지는 중 ${s.newAir}번".format(s.old / 180f, s.new / 180f))
}

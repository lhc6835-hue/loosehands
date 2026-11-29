import com.loosehands.pet.engine.PetCommand
import com.loosehands.pet.engine.PetEngine
import com.loosehands.pet.engine.PetWorld
import kotlin.random.Random

/** 펫이 그려지는 크기(칸)의 분포를 재서, 고정 창 크기를 정하는 데 써요. */
fun main() {
    val world = PetWorld(Random(9))
    val pets = List(4) { PetEngine(Random(70 + it)).apply { unit = 12f; name = "p$it" } }
    pets.forEach { world.add(it) }
    world.setScreen(1080f, 100f, 2200f)
    val bb = FloatArray(4)
    val u = 12f
    val ws = ArrayList<Float>()
    val hs = ArrayList<Float>()
    var t = 0f
    while (t < 600f) {
        world.update(1f / 60f)
        for (e in pets) {
            if (e.isAirborne) continue
            e.bounds(bb)
            ws.add((bb[2] - bb[0]) / u + 1.2f)
            hs.add((bb[3] - bb[1]) / u + 1.2f)
        }
        t += 1f / 60f
    }
    ws.sort(); hs.sort()
    fun p(l: List<Float>, q: Double) = l[((l.size - 1) * q).toInt()]
    println("width  p50=%.1f p90=%.1f p95=%.1f p99=%.1f max=%.1f".format(p(ws, .5), p(ws, .9), p(ws, .95), p(ws, .99), ws.last()))
    println("height p50=%.1f p90=%.1f p95=%.1f p99=%.1f max=%.1f".format(p(hs, .5), p(hs, .9), p(hs, .95), p(hs, .99), hs.last()))
    for (s in listOf(13f, 14f, 15f, 16f, 17f)) {
        val fit = ws.indices.count { ws[it] <= s && hs[it] <= s }
        println("정사각형 ${s.toInt()}칸에 들어가는 비율: %.1f%%".format(100.0 * fit / ws.size))
    }
}

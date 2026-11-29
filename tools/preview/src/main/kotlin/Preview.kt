import com.loosehands.pet.engine.Cell
import com.loosehands.pet.engine.Particle
import com.loosehands.pet.engine.PetCommand
import com.loosehands.pet.engine.PetEngine
import com.loosehands.pet.engine.PetPalette
import com.loosehands.pet.engine.PetWorld
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.random.Random

private val COLORS = arrayOf(Color(0xD97656), Color(0xBC664A), Color(0x8A8A8A), Color(0x5E5E5E), Color(0x131313))

private var showBounds = false

fun main(args: Array<String>) {
    if (args.getOrNull(1) == "keyboard") return keyboardDemo(File(args[0]).apply { mkdirs() })
    if (args.getOrNull(1) == "ball") return ballDemo(File(args[0]).apply { mkdirs() })
    if (args.getOrNull(1) == "phone") return phoneDemo(File(args[0]).apply { mkdirs() })
    if (args.getOrNull(1) == "cinema") return cinemaDemo(File(args[0]).apply { mkdirs() })
    showBounds = args.getOrNull(1) == "bounds"
    val out = File(args.getOrElse(0) { "preview-frames" }).apply { mkdirs() }
    val W = 540
    val H = 960
    val fps = 30
    val top = 40f
    val floor = H - 30f
    val world = PetWorld(Random(3))
    val names = listOf("클로드", "모모", "코코")
    val colors = listOf(PetPalette.ORIGINAL, 0xFF5AA9E6.toInt(), 0xFFE9C24A.toInt())
    val pets = names.mapIndexed { i, n -> PetEngine(Random(10 + i)).apply { unit = 11f; name = n } }
    val palettes = colors.map { PetPalette(it) }
    pets.forEach { world.add(it) }
    world.setScreen(W.toFloat(), top, floor)
    val (a, b, c) = pets
    fun say(p: PetEngine, vararg cmd: PetCommand) = p.command(cmd.toList())
    fun play(p: PetEngine, game: String, with: String) = say(p, PetCommand("play", game = game, with = with))

    var label = ""
    var dragFrom = -1f
    val script = listOf<Pair<Float, () -> Unit>>(
        0.0f to { pets.forEach { say(it, PetCommand("stay")) }; say(b, PetCommand("move_to", x = 0.2f, y = 1f)); say(c, PetCommand("move_to", x = 0.85f, y = 1f)); label = "펫 세 마리" },
        2.5f to { play(a, "greet", "모모"); label = "인사" },
        6.0f to { play(b, "high_five", "클로드"); label = "하이파이브" },
        9.5f to { play(a, "dance", "코코"); label = "같이 춤추기" },
        15.0f to { play(c, "hammer", "클로드"); label = "같이 뚝딱뚝딱" },
        22.5f to { play(b, "nuzzle", "클로드"); label = "부비부비" },
        27.0f to { play(a, "chase", "코코"); label = "술래잡기 (벽, 천장까지)" },
        40.0f to { say(c, PetCommand("move_to", x = 0.5f, y = 1f)); say(a, PetCommand("move_to", x = 0.3f, y = 1f)); label = "다시 바닥으로" },
        46.0f to { play(b, "stack", "클로드"); label = "탑 쌓기" },
        53.0f to { play(c, "follow", "모모"); label = "졸졸 따라가기" },
        68.0f to { play(b, "prank", "클로드"); label = "몰래 놀래키기" },
        80.0f to { say(c, PetCommand("sleep", seconds = 30f)); label = "같이 낮잠" },
        81.0f to { play(a, "sleep_together", "코코") },
        96.0f to { say(b, PetCommand("gather")); label = "\"다들 모여\"" },
        103.0f to { label = "다시 자유롭게"; pets.forEach { say(it, PetCommand("roam")) } },
        109.0f to { label = "집어 들면 다들 구경"; dragFrom = 109f; a.beginDrag(a.x, a.y - 40f) },
        111.5f to { a.endDrag(200f, -300f) },
        114.0f to { label = "자유롭게 놀기(마주치면 인사, 부딪히면 쿵)" },
    )
    val total = 135f
    var si = 0
    var frame = 0
    var t = 0f
    val dt = 1f / fps
    while (t < total) {
        while (si < script.size && script[si].first <= t) {
            script[si].second()
            si++
        }
        if (a.isDragging) {
            val k = ((t - dragFrom) / 2.5f).coerceIn(0f, 1f)
            a.dragTo(150f + 240f * k, 520f - 160f * kotlin.math.sin(k * 6.28f))
        }
        world.update(dt)
        val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0xFAF8F6)
        g.fillRect(0, 0, W, H)
        g.color = Color(0xE7E1DB)
        g.stroke = BasicStroke(2f)
        g.drawRect(0, top.toInt(), W - 1, (floor - top).toInt())
        for ((i, p) in pets.withIndex()) draw(g, p, palettes[i])
        if (showBounds) {
            // 오버레이 창(터치 영역)이 될 사각형
            g.color = Color(0, 150, 255)
            g.stroke = BasicStroke(1f)
            val bb = FloatArray(4)
            for (p in pets) {
                p.bounds(bb)
                val pad = 0.6f * p.unit
                g.drawRect((bb[0] - pad).toInt(), (bb[1] - pad).toInt(), (bb[2] - bb[0] + 2 * pad).toInt(), (bb[3] - bb[1] + 2 * pad).toInt())
            }
        }
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0x8A6F62)
        g.font = Font("SansSerif", Font.PLAIN, 18)
        g.drawString(label, 16, 28)
        g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(frame)))
        frame++
        t += dt
    }
    println("frames: $frame")
}

/** 공놀이: 던지면 쫓아가서 차고, 머리에 이고 가져오고, 맞으면 깜짝 */
private fun ballDemo(out: File) {
    val W = 540
    val H = 960
    val top = 40f
    val floor = H - 30f
    val world = PetWorld(Random(21))
    world.unit = 11f
    val pets = listOf("클로드", "모모", "코코").mapIndexed { i, n -> PetEngine(Random(30 + i)).apply { unit = 11f; name = n } }
    val pals = listOf(PetPalette.ORIGINAL, 0xFF5AA9E6.toInt(), 0xFFE9C24A.toInt()).map { PetPalette(it) }
    pets.forEach { world.add(it) }
    world.setScreen(W.toFloat(), top, floor)
    pets[2].command(listOf(PetCommand("move_to", x = 1f, y = 0.5f)))
    world.spawnBall(W * 0.5f, floor - 30f)
    var label = "공이 있어요"
    val dt = 1f / 30f
    var t = 0f
    var frame = 0
    var dragFrom = -1f
    while (t < 42f) {
        when {
            t in 3f..3.04f -> { label = "공을 잡으면 다들 쳐다보고…"; world.grabBall(); dragFrom = t }
            t in 3f..4.2f -> { val k = (t - dragFrom) / 1.2f; world.moveBall(270f - 120f * k, 700f - 380f * k) }
            t in 4.2f..4.24f -> { label = "휙 던지면 우르르 쫓아가요"; world.releaseBall(520f, -260f) }
            t in 20f..20.04f -> { label = "위에서 던져 넣기"; world.throwBallIn() }
            t in 31f..31.04f -> { label = "\"공놀이 하자\""; pets[0].command(listOf(PetCommand("ball"))) }
        }
        world.update(dt)
        val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0xFAF8F6)
        g.fillRect(0, 0, W, H)
        g.color = Color(0xE7E1DB)
        g.stroke = BasicStroke(2f)
        g.drawRect(0, top.toInt(), W - 1, (floor - top).toInt())
        for ((i, p) in pets.withIndex()) draw(g, p, pals[i])
        world.ball?.let { drawBall(g, it, 11f, floor) }
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0x8A6F62)
        g.font = Font("SansSerif", Font.PLAIN, 18)
        g.drawString(label, 16, 28)
        g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(frame)))
        frame++
        t += dt
    }
    println("frames: $frame")
}

/** 영화관 모드: 다들 바닥 가운데 모여 앉아 화면 보기. 중간에 화면을 가로로 돌려요 */
private fun cinemaDemo(out: File) {
    val C = 960
    val top = 40f
    val world = PetWorld(Random(13))
    world.unit = 11f
    val names = listOf("클로드", "모모", "코코", "보리")
    val pets = names.mapIndexed { i, n -> PetEngine(Random(70 + i)).apply { unit = 11f; name = n } }
    val pals = listOf(PetPalette.ORIGINAL, 0xFF5AA9E6.toInt(), 0xFFE9C24A.toInt(), 0xFF8FCB6B.toInt()).map { PetPalette(it) }
    pets.forEach { world.add(it) }
    var w = 540f
    var h = 960f
    world.setScreen(w, top, h - 30f)
    world.setClock(21, 0)
    pets[1].command(listOf(PetCommand("move_to", x = 1f, y = 0.3f), PetCommand("roam")))
    pets[2].command(listOf(PetCommand("move_to", x = 0.5f, y = 0f), PetCommand("roam")))
    var label = "평소"
    val dt = 1f / 30f
    var t = 0f
    var frame = 0
    fun at(x: Float) = t >= x && t - dt < x
    while (t < 52f) {
        when {
            at(4f) -> { label = "영화관 모드 켜기"; world.setCinema(true) }
            at(22f) -> { label = "화면을 가로로 돌리면 자리를 다시 잡아요"; w = 960f; h = 540f; world.setScreen(w, top, h - 30f) }
            at(34f) -> { label = "\"모모 좀 비켜줘\""; pets[1].command(listOf(PetCommand("move_by", dx = 0.3f, dy = 0f))) }
            at(44f) -> { label = "영화관 모드 끄기"; world.setCinema(false) }
        }
        world.update(dt)
        val img = BufferedImage(C, C, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0x2B2B30)
        g.fillRect(0, 0, C, C)
        g.color = if (world.cinema) Color(0x3A3F55) else Color(0xFAF8F6)
        g.fillRect(0, 0, w.toInt(), h.toInt())
        if (world.cinema) {
            // 영상이 나오는 느낌
            g.color = Color(0x6B7BB0)
            g.fillRect((w * 0.1f).toInt(), (h * 0.2f).toInt(), (w * 0.8f).toInt(), (h * 0.45f).toInt())
        }
        for ((i, p) in pets.withIndex()) draw(g, p, pals[i])
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = if (world.cinema) Color(0xD8D4E8) else Color(0x8A6F62)
        g.font = Font("SansSerif", Font.PLAIN, 18)
        g.drawString(label, 16, 28)
        g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(frame)))
        frame++
        t += dt
    }
    println("frames: $frame")
    File(out, "describe.txt").writeText(pets.joinToString("\n") { it.name + ": " + it.describe() })
}

/** 폰 상태(배터리, 충전, 밤, 화면 켜기)에 따라 달라지는 모습 */
private fun phoneDemo(out: File) {
    val W = 540
    val H = 960
    val top = 40f
    val floor = H - 30f
    val world = PetWorld(Random(8))
    world.unit = 11f
    val pets = listOf("클로드", "모모", "코코").mapIndexed { i, n -> PetEngine(Random(50 + i)).apply { unit = 11f; name = n } }
    val pals = listOf(PetPalette.ORIGINAL, 0xFF5AA9E6.toInt(), 0xFFE9C24A.toInt()).map { PetPalette(it) }
    pets.forEach { world.add(it) }
    world.setScreen(W.toFloat(), top, floor)
    world.setBattery(60, charging = false, full = false)
    world.setClock(14, 0)
    pets[2].command(listOf(PetCommand("move_to", x = 1f, y = 0.4f), PetCommand("roam")))
    var label = "배터리 60% · 오후 2시"
    val dt = 1f / 30f
    var t = 0f
    var frame = 0
    // 이번 프레임에 x초를 지나는지(부동소수 오차로 건너뛰지 않게 구간으로 봐요)
    fun at(x: Float) = t >= x && t - dt < x
    val lastAct = Array(pets.size) { "" }
    val log = StringBuilder()
    while (t < 56f) {
        when {
            at(4f) -> { label = "배터리 14%: 기운이 없어요"; world.setBattery(14, false, false) }
            at(16f) -> { label = "배터리 4%: 녹초"; world.setBattery(4, false, false) }
            at(24f) -> { label = "충전기 꽂으면 번쩍!"; world.setBattery(4, true, false) }
            at(31f) -> { label = "충전 다 됐어요"; world.setBattery(100, true, true) }
            at(35f) -> { label = "충전기 빼면 어?"; world.setBattery(100, false, false) }
            at(37f) -> { label = "새벽 1시: 졸려요"; world.setClock(1, 0) }
            at(50f) -> { label = "아침에 화면을 켜면 기지개"; world.setClock(8, 0); world.screenOn(3600f) }
        }
        world.update(dt)
        for ((i, p) in pets.withIndex()) if (p.activityName != lastAct[i]) {
            lastAct[i] = p.activityName
            log.append("f=%d t=%.1f %s %s\n".format(frame, t, p.name, p.activityName))
        }
        val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = if (world.isNight) Color(0xE9E6EE) else Color(0xFAF8F6)
        g.fillRect(0, 0, W, H)
        g.color = Color(0xE7E1DB)
        g.stroke = BasicStroke(2f)
        g.drawRect(0, top.toInt(), W - 1, (floor - top).toInt())
        for ((i, p) in pets.withIndex()) draw(g, p, pals[i])
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0x8A6F62)
        g.font = Font("SansSerif", Font.PLAIN, 18)
        g.drawString(label, 16, 28)
        g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(frame)))
        frame++
        t += dt
    }
    println("frames: $frame")
    File(out, "describe.txt").writeText(pets.joinToString("\n") { it.describe() })
    File(out, "activities.txt").writeText(log.toString())
}

private val BALL_ROWS = listOf("..RRRR..", ".RRRRRR.", "RWRRRRRR", "RWWRRRRR", "RRWWWRRR", "RRRRWWWR", ".RRRRRWD", "..DDDD..")

private fun drawBall(g: Graphics2D, b: com.loosehands.pet.engine.Ball, u: Float, floorY: Float) {
    val r = com.loosehands.pet.engine.Ball.RADIUS * u
    val base = g.transform
    val gap = floorY - (b.y + r)
    if (gap < u * 3f) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0, 0, 0, (40 * (1f - gap / (u * 3f)).coerceIn(0f, 1f)).toInt())
        g.fill(Ellipse2D.Float(b.x - r * 0.9f, floorY - u * 0.35f, r * 1.8f, u * 0.7f))
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
    }
    g.translate(b.x.toDouble(), (b.y + r).toDouble())
    g.scale((2f - b.squash).toDouble(), b.squash.toDouble())
    g.translate(0.0, (-r).toDouble())
    g.rotate(Math.toRadians(b.spin.toDouble()))
    val cell = r * 2f / 8f
    for ((row, line) in BALL_ROWS.withIndex()) for ((col, ch) in line.withIndex()) {
        g.color = when (ch) { 'R' -> Color(0xE5484D); 'W' -> Color(0xFFF3E6); 'D' -> Color(0xB8333A); else -> continue }
        g.fill(Rectangle2D.Float(-r + col * cell, -r + row * cell, cell + 0.6f, cell + 0.6f))
    }
    g.transform = base
}

/** 키보드가 올라왔다 내려갈 때 바닥이 따라 움직이는 모습 */
private fun keyboardDemo(out: File) {
    val W = 540
    val H = 960
    val top = 40f
    val normalFloor = H - 30f
    val kbTop = H - 380f
    val world = PetWorld(Random(5))
    val pets = listOf("클로드", "모모", "코코").mapIndexed { i, n -> PetEngine(Random(20 + i)).apply { unit = 11f; name = n } }
    val pals = listOf(PetPalette.ORIGINAL, 0xFF5AA9E6.toInt(), 0xFFE9C24A.toInt()).map { PetPalette(it) }
    pets.forEach { world.add(it) }
    var floor = normalFloor
    world.setScreen(W.toFloat(), top, floor)
    pets[1].command(listOf(PetCommand("move_to", x = 1f, y = 0.8f)))
    pets[2].command(listOf(PetCommand("move_to", x = 0.2f, y = 1f)))
    val dt = 1f / 30f
    var t = 0f
    var frame = 0
    while (t < 14f) {
        val kbVisible = t in 5f..10.5f
        val target = if (kbVisible) kbTop - 2f else normalFloor
        if (kotlin.math.abs(target - floor) > 0.5f) {
            floor += (target - floor) * kotlin.math.min(1f, dt * 12f)
            world.setScreen(W.toFloat(), top, floor)
        }
        world.update(dt)
        val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0xFAF8F6)
        g.fillRect(0, 0, W, H)
        // 키보드(위에서 아래로 슬라이드)
        val kbY = if (kbVisible) kbTop + (H - kbTop) * kotlin.math.max(0f, 1f - (t - 5f) * 5f) else kbTop + (H - kbTop) * kotlin.math.min(1f, (t - 10.5f).coerceAtLeast(0f) * 5f)
        if (t >= 5f) {
            g.color = Color(0xD7DCE2)
            g.fillRect(0, kbY.toInt(), W, H - kbY.toInt())
            g.color = Color(0xFFFFFF)
            for (r in 0 until 4) for (c in 0 until 10) g.fillRoundRect(8 + c * 53, kbY.toInt() + 20 + r * 82, 46, 68, 10, 10)
        }
        for ((i, p) in pets.withIndex()) draw(g, p, pals[i])
        g.color = Color(0x8A6F62)
        g.font = Font("SansSerif", Font.PLAIN, 18)
        g.drawString(if (kbVisible) "키보드가 올라오면 바닥도 같이 올라가요" else "키보드 없음", 16, 28)
        g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(frame)))
        frame++
        t += dt
    }
    println("frames: $frame")
}

private fun draw(g: Graphics2D, e: PetEngine, pal: PetPalette) {
    val u = e.unit
    val base = g.transform
    if (e.shadow > 0.02f) {
        val w = 4.2f * u * (0.55f + 0.45f * e.shadow) * abs(e.sx.value)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0, 0, 0, (38 * e.shadow).toInt())
        g.translate(e.shadowX.toDouble(), e.shadowY.toDouble())
        g.rotate(Math.toRadians(e.shadowAngle.toDouble()))
        g.fill(Ellipse2D.Float(-w, -0.45f * u, 2 * w, 0.9f * u))
        g.transform = base
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
    }
    g.translate(e.x.toDouble(), e.y.toDouble())
    g.rotate(Math.toRadians(e.angle.value.toDouble()))
    g.translate(0.0, (e.bob * u).toDouble())
    g.rotate(Math.toRadians(e.tilt.value.toDouble()), 0.0, (-e.tiltPivot * u).toDouble())
    g.scale((e.sx.value * e.facing).toDouble(), e.sy.value.toDouble())
    val seam = 0.7f / maxOf(0.3f, minOf(abs(e.sx.value), abs(e.sy.value)))
    for (c in e.cells()) {
        g.color = when (c.kind) {
            Cell.BODY -> Color(pal.body)
            Cell.SHADE -> Color(pal.shade)
            Cell.EYE -> Color(pal.eye)
            else -> COLORS[c.kind]
        }
        val extra = if (c.kind == Cell.EYE) 0f else seam
        g.fill(Rectangle2D.Float(c.x * u, c.y * u, c.w * u + extra, c.h * u + extra))
    }
    g.transform = base
    for (p in e.particles) {
        val a = (255 * (if (p.progress < 0.7f) 1f else 1f - (p.progress - 0.7f) / 0.3f)).toInt().coerceIn(0, 255)
        when (p.kind) {
            Particle.SPARK -> { g.color = Color(0xFF, 0xD3, 0x7A, a); g.fill(Rectangle2D.Float(p.x - 2.5f, p.y - 2.5f, 5f, 5f)) }
            Particle.DUST -> { g.color = Color(0xCD, 0xBF, 0xB3, a); g.fill(Rectangle2D.Float(p.x - 3f, p.y - 3f, 6f, 6f)) }
            Particle.Z -> glyph(g, listOf("OOOO", "..O.", ".O..", "OOOO"), p.x, p.y, u * (0.32f + 0.22f * p.progress), Color(0x8A, 0x8F, 0x9E, a))
            Particle.BANG -> glyph(g, listOf("O", "O", "O", ".", "O"), p.x, p.y, u * 0.55f, Color(0x13, 0x13, 0x13, a))
            Particle.HEART -> glyph(g, listOf(".O.O.", "OOOOO", "OOOOO", ".OOO.", "..O.."), p.x, p.y, u * 0.45f, Color(0xE5, 0x62, 0x7C, a))
            Particle.STAR -> glyph(g, listOf("..O..", ".OOO.", "OOOOO", ".OOO.", ".O.O."), p.x, p.y, u * 0.5f, Color(0xFF, 0xC9, 0x3C, a))
            Particle.NOTE -> glyph(g, listOf("..OO", "..O.", "..O.", "OOO.", "OO.."), p.x, p.y, u * 0.42f, Color(0x7A, 0x6C, 0xF0, a))
            Particle.QUESTION -> glyph(g, listOf("OOO", "..O", ".O.", "...", ".O."), p.x, p.y, u * 0.5f, Color(0x13, 0x13, 0x13, a))
            Particle.BOLT -> glyph(g, listOf("..OOO", ".OOO.", "OOOOO", "..OO.", ".OO..", ".O..."), p.x, p.y, u * 0.55f, Color(0xFF, 0xC9, 0x3C, a))
            Particle.SWEAT -> glyph(g, listOf(".O.", ".O.", "OOO", "OOO", ".O."), p.x, p.y, u * 0.45f, Color(0x7E, 0xC8, 0xF0, a))
        }
    }
}

private fun glyph(g: Graphics2D, rows: List<String>, cx: Float, cy: Float, cell: Float, color: Color) {
    g.color = color
    val w = rows.maxOf { it.length } * cell
    val h = rows.size * cell
    for ((r, row) in rows.withIndex()) for ((c, ch) in row.withIndex()) {
        if (ch == 'O') g.fill(Rectangle2D.Float(cx - w / 2 + c * cell, cy - h / 2 + r * cell, cell + 0.5f, cell + 0.5f))
    }
}

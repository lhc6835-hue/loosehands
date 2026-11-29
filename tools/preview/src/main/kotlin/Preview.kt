import com.loosehands.pet.engine.Cell
import com.loosehands.pet.engine.Particle
import com.loosehands.pet.engine.PetCommand
import com.loosehands.pet.engine.PetEngine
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

fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "preview-frames" }).apply { mkdirs() }
    val W = 540
    val H = 960
    val fps = 30
    val e = PetEngine(Random(7))
    e.unit = 11f
    val top = 40f
    val floor = H - 30f
    e.setScreen(W.toFloat(), top, floor)

    var label = "가만히"
    fun cmd(vararg c: PetCommand) = e.command(c.toList())
    var pettingFrom = -1f
    var pettingTo = -1f
    var dragFrom = -1f
    val script = listOf<Pair<Float, () -> Unit>>(
        0.0f to { cmd(PetCommand("stay")); label = "가만히 숨쉬기 + 깜빡" },
        1.5f to { cmd(PetCommand("hop")); label = "점프" },
        3.0f to { cmd(PetCommand("move_to", x = 1f, y = 0.45f)); label = "\"오른쪽 벽으로 가\" → 모서리에서 벽 타기" },
        9.0f to { cmd(PetCommand("tinker", seconds = 3f)); label = "벽에서 망치질" },
        13.0f to { cmd(PetCommand("move_to", x = 0.45f, y = 0f)); label = "\"천장으로 올라가\"" },
        19.0f to { label = "쓰다듬기"; pettingFrom = 19.2f; pettingTo = 21.6f },
        23.5f to { cmd(PetCommand("move_to", x = 0f, y = 0.6f)); label = "\"왼쪽 벽으로\"" },
        30.5f to { cmd(PetCommand("drop")); label = "\"내려와\" → 손 놓고 떨어지기" },
        33.0f to { label = "집어서 오른쪽 벽 가까이 놓기 → 착 붙기"; dragFrom = 33.0f; e.beginDrag(e.x, e.y - 40f) },
        35.0f to { e.endDrag(0f, 0f) },
        37.0f to { cmd(PetCommand("move_to", x = 0.5f, y = 1f)); label = "\"바닥으로 와\"" },
        44.0f to { cmd(PetCommand("dance")); label = "춤" },
    )
    val total = 48f
    var si = 0
    var frame = 0
    var t = 0f
    val dt = 1f / fps
    var lastStroke = 0f
    var strokeDir = 1
    while (t < total) {
        while (si < script.size && script[si].first <= t) {
            script[si].second()
            si++
        }
        if (t in pettingFrom..pettingTo && t - lastStroke > 0.18f) {
            lastStroke = t
            strokeDir = -strokeDir
            e.petStroke(strokeDir)
        }
        if (pettingTo > 0f && t > pettingTo && t < pettingTo + dt * 1.5f) e.endPetting()
        if (e.isDragging) {
            val k = ((t - dragFrom) / 2f).coerceIn(0f, 1f)
            e.dragTo(200f + (W - 200f) * k, 500f - 120f * kotlin.math.sin(k * 3.14f))
        }
        e.update(dt)
        val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0xFAF8F6)
        g.fillRect(0, 0, W, H)
        g.color = Color(0xE7E1DB)
        g.stroke = BasicStroke(2f)
        g.drawRect(0, top.toInt(), W - 1, (floor - top).toInt())
        draw(g, e)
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

private fun draw(g: Graphics2D, e: PetEngine) {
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
        g.color = COLORS[c.kind]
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

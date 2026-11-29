package com.loosehands.pet

import android.graphics.Canvas
import android.graphics.Paint
import com.loosehands.pet.engine.Ball
import com.loosehands.pet.engine.Cell
import com.loosehands.pet.engine.Particle
import com.loosehands.pet.engine.PetEngine
import com.loosehands.pet.engine.PetPalette
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 엔진 상태를 캔버스에 그려요. 오버레이 창과 설정 화면 미리보기가 같이 써요. */
object PetPainter {
    const val BODY = 0xFFD97656.toInt()
    const val SHADE = 0xFFBC664A.toInt()
    const val HANDLE = 0xFF8A8A8A.toInt()
    const val HEAD = 0xFF5E5E5E.toInt()
    const val EYE = 0xFF131313.toInt()

    private fun solid(color: Int) = Paint().apply {
        this.color = color
        style = Paint.Style.FILL
        isAntiAlias = false
    }

    private val cellPaints = arrayOf(solid(BODY), solid(SHADE), solid(HANDLE), solid(HEAD), solid(EYE))
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val particlePaint = solid(0xFFFFFFFF.toInt())

    private val GLYPH_Z = listOf("OOOO", "..O.", ".O..", "OOOO")
    private val GLYPH_BANG = listOf("O", "O", "O", ".", "O")
    private val GLYPH_HEART = listOf(".O.O.", "OOOOO", "OOOOO", ".OOO.", "..O..")
    private val GLYPH_STAR = listOf("..O..", ".OOO.", "OOOOO", ".OOO.", ".O.O.")
    private val GLYPH_NOTE = listOf("..OO", "..O.", "..O.", "OOO.", "OO..")
    private val GLYPH_QUESTION = listOf("OOO", "..O", ".O.", "...", ".O.")
    private val GLYPH_BOLT = listOf("..OOO", ".OOO.", "OOOOO", "..OO.", ".OO..", ".O...")
    private val GLYPH_SWEAT = listOf(".O.", ".O.", "OOO", "OOO", ".O.")

    private val defaultPalette = PetPalette(PetPalette.ORIGINAL)

    // 공: R 빨강, W 흰 줄무늬, D 그늘
    private val BALL = listOf(
        "..RRRR..",
        ".RRRRRR.",
        "RWRRRRRR",
        "RWWRRRRR",
        "RRWWWRRR",
        "RRRRWWWR",
        ".RRRRRWD",
        "..DDDD..",
    )
    private val ballRed = solid(0xFFE5484D.toInt())
    private val ballWhite = solid(0xFFFFF3E6.toInt())
    private val ballShade = solid(0xFFB8333A.toInt())
    private val ballShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }

    /** 장난감 공. floorY를 주면 바닥 가까이 있을 때 그림자도 그려요 */
    fun drawBall(c: Canvas, b: Ball, unit: Float, ox: Float, oy: Float, floorY: Float = Float.NaN) {
        val r = Ball.RADIUS * unit
        val x = b.x - ox
        val y = b.y - oy
        if (!floorY.isNaN()) {
            val gap = floorY - (b.y + r)
            if (gap < unit * 3f) {
                val k = (1f - gap / (unit * 3f)).coerceIn(0f, 1f)
                ballShadow.alpha = (40 * k).toInt()
                c.drawOval(x - r * 0.9f, floorY - oy - unit * 0.35f, x + r * 0.9f, floorY - oy + unit * 0.35f, ballShadow)
            }
        }
        c.save()
        // 튕길 때 바닥 쪽으로 납작해져요
        c.scale(2f - b.squash, b.squash, x, y + r)
        c.rotate(b.spin, x, y)
        val cell = r * 2f / 8f
        val left = x - r
        val top = y - r
        for (row in BALL.indices) {
            val line = BALL[row]
            for (col in line.indices) {
                val p = when (line[col]) {
                    'R' -> ballRed
                    'W' -> ballWhite
                    'D' -> ballShade
                    else -> continue
                }
                val l = left + col * cell
                val t = top + row * cell
                c.drawRect(l, t, l + cell + 0.6f, t + cell + 0.6f, p)
            }
        }
        c.restore()
    }

    /** 펫과 효과를 한 캔버스에 다 그려요(설정 화면 미리보기용). (ox, oy)는 캔버스 왼쪽 위의 화면 위치. */
    fun draw(c: Canvas, e: PetEngine, ox: Float, oy: Float, palette: PetPalette = defaultPalette) {
        drawPet(c, e, ox, oy, palette)
        drawParticles(c, e, ox, oy)
    }

    /** 펫 몸과 그림자만 */
    fun drawPet(c: Canvas, e: PetEngine, ox: Float, oy: Float, palette: PetPalette = defaultPalette) {
        cellPaints[Cell.BODY].color = palette.body
        cellPaints[Cell.SHADE].color = palette.shade
        cellPaints[Cell.EYE].color = palette.eye
        val u = e.unit
        val fx = e.x - ox
        val fy = e.y - oy

        if (e.shadow > 0.02f) {
            val w = 4.2f * u * (0.55f + 0.45f * e.shadow) * abs(e.sx.value)
            shadowPaint.alpha = (38 * e.shadow).toInt()
            c.save()
            c.translate(e.shadowX - ox, e.shadowY - oy)
            c.rotate(e.shadowAngle)
            c.drawOval(-w, -0.45f * u, w, 0.45f * u, shadowPaint)
            c.restore()
        }

        // 붙어 있는 면에 맞게 통째로 돌리고, 그 안에서 들썩임/기울기/찌그러짐을 줘요
        c.save()
        c.translate(fx, fy)
        c.rotate(e.angle.value)
        c.translate(0f, e.bob * u)
        c.rotate(e.tilt.value, 0f, -e.tiltPivot * u)
        c.scale(e.sx.value * e.facing, e.sy.value)
        // 칸 사이에 실금이 보이지 않도록 살짝 겹쳐 그려요
        val seam = 0.7f / max(0.3f, min(abs(e.sx.value), abs(e.sy.value)))
        val cs = e.cells()
        for (i in cs.indices) {
            val cell = cs[i]
            val l = cell.x * u
            val t = cell.y * u
            val extra = if (cell.kind == Cell.EYE) 0f else seam
            c.drawRect(l, t, l + cell.w * u + extra, t + cell.h * u + extra, cellPaints[cell.kind])
        }
        c.restore()
    }

    /** 하트, Z, 별 같은 효과만 */
    fun drawParticles(c: Canvas, e: PetEngine, ox: Float, oy: Float) {
        val ps = e.particles
        for (i in ps.indices) drawParticle(c, ps[i], e.unit, ox, oy)
    }

    private fun drawParticle(c: Canvas, p: Particle, u: Float, ox: Float, oy: Float) {
        val x = p.x - ox
        val y = p.y - oy
        val k = p.progress
        when (p.kind) {
            Particle.SPARK -> {
                particlePaint.color = 0xFFFFD37A.toInt()
                particlePaint.alpha = (255 * (1f - k)).toInt()
                val s = u * 0.45f
                c.drawRect(x - s / 2, y - s / 2, x + s / 2, y + s / 2, particlePaint)
            }
            Particle.DUST -> {
                particlePaint.color = 0xFFCDBFB3.toInt()
                particlePaint.alpha = (200 * (1f - k)).toInt()
                val s = u * (0.5f + 0.4f * k)
                c.drawRect(x - s / 2, y - s / 2, x + s / 2, y + s / 2, particlePaint)
            }
            Particle.Z -> {
                particlePaint.color = 0xFF8A8F9E.toInt()
                particlePaint.alpha = (255 * fade(k)).toInt()
                glyph(c, GLYPH_Z, x, y, u * (0.32f + 0.22f * k), particlePaint)
            }
            Particle.BANG -> {
                particlePaint.color = EYE
                particlePaint.alpha = (255 * fade(k)).toInt()
                val pop = if (k < 0.2f) 0.6f + 2f * k else 1f
                glyph(c, GLYPH_BANG, x, y, u * 0.55f * pop, particlePaint)
            }
            Particle.HEART -> {
                particlePaint.color = 0xFFE5627C.toInt()
                particlePaint.alpha = (255 * fade(k)).toInt()
                glyph(c, GLYPH_HEART, x, y, u * 0.45f, particlePaint)
            }
            Particle.STAR -> {
                particlePaint.color = 0xFFFFC93C.toInt()
                particlePaint.alpha = (255 * fade(k)).toInt()
                val pop = if (k < 0.2f) 0.5f + 2.5f * k else 1f
                glyph(c, GLYPH_STAR, x, y, u * 0.5f * pop, particlePaint)
            }
            Particle.NOTE -> {
                particlePaint.color = 0xFF7A6CF0.toInt()
                particlePaint.alpha = (255 * fade(k)).toInt()
                glyph(c, GLYPH_NOTE, x, y, u * 0.42f, particlePaint)
            }
            Particle.QUESTION -> {
                particlePaint.color = EYE
                particlePaint.alpha = (255 * fade(k)).toInt()
                glyph(c, GLYPH_QUESTION, x, y, u * 0.5f, particlePaint)
            }
            Particle.BOLT -> {
                particlePaint.color = 0xFFFFC93C.toInt()
                particlePaint.alpha = (255 * fade(k)).toInt()
                val pop = if (k < 0.15f) 0.5f + 3.3f * k else 1f
                glyph(c, GLYPH_BOLT, x, y, u * 0.55f * pop, particlePaint)
            }
            Particle.SWEAT -> {
                particlePaint.color = 0xFF7EC8F0.toInt()
                particlePaint.alpha = (255 * fade(k)).toInt()
                glyph(c, GLYPH_SWEAT, x, y, u * 0.45f, particlePaint)
            }
        }
    }

    private fun fade(k: Float) = if (k < 0.7f) 1f else (1f - (k - 0.7f) / 0.3f)

    private fun glyph(c: Canvas, rows: List<String>, cx: Float, cy: Float, cell: Float, paint: Paint) {
        val w = rows.maxOf { it.length } * cell
        val h = rows.size * cell
        val left = cx - w / 2
        val top = cy - h / 2
        for ((r, row) in rows.withIndex()) {
            for ((col, ch) in row.withIndex()) {
                if (ch != 'O') continue
                val l = left + col * cell
                val t = top + r * cell
                c.drawRect(l, t, l + cell + 0.5f, t + cell + 0.5f, paint)
            }
        }
    }
}

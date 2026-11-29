package com.loosehands.pet.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 펫 몸 색깔. 옆면 그늘색과 눈 색은 몸 색에서 알아서 만들어요. */
class PetPalette(val body: Int) {
    /** 옆면(그늘) 색: 같은 색을 조금 어둡게 */
    val shade: Int = scale(body, 0.86f)
    /** 아주 어두운 몸이면 눈을 밝게 */
    val eye: Int = if (luma(body) < 0.25f) 0xFFF4F1EC.toInt() else 0xFF131313.toInt()

    companion object {
        const val ORIGINAL = 0xFFD97656.toInt()

        /** 고를 수 있는 기본 색들 */
        val PRESETS: List<Pair<String, Int>> = listOf(
            "주황" to ORIGINAL,
            "딸기" to 0xFFE8657A.toInt(),
            "복숭아" to 0xFFF2A07B.toInt(),
            "레몬" to 0xFFE9C24A.toInt(),
            "민트" to 0xFF5DBB9A.toInt(),
            "하늘" to 0xFF5AA9E6.toInt(),
            "라벤더" to 0xFF9B83D6.toInt(),
            "포도" to 0xFF7353A8.toInt(),
            "초코" to 0xFF8B5A3C.toInt(),
            "회색" to 0xFF8E8E93.toInt(),
            "먹물" to 0xFF3A3A3C.toInt(),
            "눈사람" to 0xFFF1EEE9.toInt(),
        )

        fun nameOf(color: Int): String = PRESETS.firstOrNull { it.second == color }?.first ?: describeHue(color)

        /** 슬라이더(0~360)로 고른 색 */
        fun fromHue(hue: Float): Int = hsv(hue, 0.55f, 0.86f)

        fun hueOf(color: Int): Float {
            val r = (color shr 16 and 0xFF) / 255f
            val g = (color shr 8 and 0xFF) / 255f
            val b = (color and 0xFF) / 255f
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val d = mx - mn
            if (d < 1e-4f) return 0f
            val h = when (mx) {
                r -> ((g - b) / d) % 6f
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            } * 60f
            return if (h < 0f) h + 360f else h
        }

        private fun describeHue(color: Int): String {
            val h = hueOf(color)
            return when {
                h < 15f || h >= 345f -> "빨간색"
                h < 45f -> "주황색"
                h < 70f -> "노란색"
                h < 160f -> "초록색"
                h < 200f -> "청록색"
                h < 250f -> "파란색"
                h < 290f -> "보라색"
                else -> "분홍색"
            }
        }

        fun hsv(h: Float, s: Float, v: Float): Int {
            val c = v * s
            val hh = ((h % 360f) + 360f) % 360f / 60f
            val x = c * (1f - kotlin.math.abs(hh % 2f - 1f))
            val (r, g, b) = when (hh.toInt()) {
                0 -> Triple(c, x, 0f)
                1 -> Triple(x, c, 0f)
                2 -> Triple(0f, c, x)
                3 -> Triple(0f, x, c)
                4 -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            val m = v - c
            return argb((r + m), (g + m), (b + m))
        }

        private fun argb(r: Float, g: Float, b: Float): Int =
            (0xFF shl 24) or ((r * 255).roundToInt().coerceIn(0, 255) shl 16) or
                ((g * 255).roundToInt().coerceIn(0, 255) shl 8) or (b * 255).roundToInt().coerceIn(0, 255)

        private fun scale(c: Int, k: Float): Int = argb(
            (c shr 16 and 0xFF) / 255f * k,
            (c shr 8 and 0xFF) / 255f * k,
            (c and 0xFF) / 255f * k,
        )

        private fun luma(c: Int): Float =
            (0.299f * (c shr 16 and 0xFF) + 0.587f * (c shr 8 and 0xFF) + 0.114f * (c and 0xFF)) / 255f
    }
}

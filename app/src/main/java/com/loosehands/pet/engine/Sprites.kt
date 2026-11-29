package com.loosehands.pet.engine

/**
 * 펫 픽셀 그림.
 *
 * 글자 하나가 픽셀 한 칸이에요.
 *  O = 몸(주황)   D = 그늘진 옆면   E = 눈   S = 뒤쪽 눈(3/4 시점에서 가늘게 보이는 눈)
 *  g = 망치 손잡이(회색)   h = 망치 머리(진회색)   . = 빈칸
 *
 * 옆모습/3/4 모습은 모두 오른쪽을 보는 기준이고, 왼쪽을 볼 땐 렌더러가 좌우 반전해요.
 * 마지막 줄의 아래쪽이 발바닥(바닥선)이고, anchor는 몸통 가운데 x 좌표(칸 단위)예요.
 */
class Pose(val rows: List<String>, val anchor: Float) {
    val height: Int get() = rows.size
    /** 눈이 보이는 그림인지(뒷모습은 눈이 없어서 깜빡여도 그림이 그대로예요) */
    val hasEyes: Boolean = rows.any { 'E' in it || 'S' in it }
}

object Sprites {

    // ── 정면 ─────────────────────────────────────────────
    private val FRONT_BODY = listOf(
        "..OOOOOOOO..",
        "..OEOOOOEO..",
        "OOOOOOOOOOOO",
        "OOOOOOOOOOOO",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
    )
    private val FRONT_LEGS = listOf(
        "..O.O..O.O..",
        "..O.O..O.O..",
    )
    private val FRONT_LEGS_SHORT = listOf(
        "..O.O..O.O..",
    )
    private val FRONT_LEGS_SPLAY = listOf(
        ".OO.O..O.OO.",
    )

    // 점프할 때: 팔이 위로 올라가서 귀처럼 보여요
    private val ARMS_UP_BODY = listOf(
        "...OO..OO...",
        "...OO..OO...",
        "..OOOOOOOO..",
        "..OEOOOOEO..",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
    )
    // 떨어지면서 팔이 옆으로 내려오는 중간 동작
    private val ARMS_MID_BODY = listOf(
        ".OO......OO.",
        "..OOOOOOOO..",
        "..OEOOOOEO..",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
    )
    // 들려 있을 때 다리가 대롱대롱
    private val DANGLE_A = listOf(
        "..O.O..O.O..",
        "..O..O.O..O.",
    )
    private val DANGLE_B = listOf(
        "..O.O..O.O..",
        ".O..O.O..O..",
    )

    // ── 3/4 (몸을 살짝 돌린 모습) ─────────────────────────
    private val THREE_Q_BODY = listOf(
        "..OOOOOOOO..",
        "OOOSOOOOEO..",
        "OOOOOOOOOO..",
        "..OOOOOOOOO.",
        "..OOOOOOOOO.",
        "..OOOOOOOO..",
    )
    // 3/4 + 오른팔을 들어 망치를 치켜든 모습
    private val THREE_Q_ARM_UP_BODY = listOf(
        "..OOOOOOOOO.",
        "OOOSOOOOEOO.",
        "OOOOOOOOOO..",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
        "..OOOOOOOO..",
    )
    private val HAMMER_RAISED = listOf(
        Triple(-1, 10, 'g'), Triple(-2, 10, 'g'), Triple(-3, 10, 'g'),
        Triple(-4, 9, 'h'), Triple(-4, 10, 'h'), Triple(-4, 11, 'h'),
        Triple(-5, 9, 'h'), Triple(-5, 10, 'h'), Triple(-5, 11, 'h'),
    )

    // ── 옆모습 (오른쪽을 봐요) ────────────────────────────
    private val SIDE_BODY = listOf(
        "DDOOOOOOOO",
        "DDOOEOOOEO",
        "DDOOOOOOOO",
        "DDOOOOOOOO",
        "DDOOOOOOOO",
        "DDOOOOOOOO",
    )
    private val SIDE_ARM = listOf(Triple(3, 10, 'O'), Triple(4, 10, 'O'))
    private val SIDE_LEGS_STAND = listOf(
        ".D.O..O.O.",
        ".D.O..O.O.",
    )
    private val SIDE_LEGS_A = listOf(
        ".D.O..O.O.",
        ".D....O...",
    )
    private val SIDE_LEGS_B = listOf(
        ".D.O..O.O.",
        "...O....O.",
    )

    // 망치질 세 단계(들기 → 가로 → 내려찍기). 몸통 기준 행/열이에요.
    private val HAMMER_UP = listOf(
        Triple(2, 10, 'O'), Triple(3, 10, 'O'),
        Triple(2, 11, 'g'), Triple(1, 12, 'g'),
        Triple(-1, 12, 'h'), Triple(-1, 13, 'h'), Triple(0, 13, 'h'), Triple(0, 14, 'h'),
    )
    private val HAMMER_MID = listOf(
        Triple(3, 10, 'O'), Triple(4, 10, 'O'),
        Triple(4, 11, 'g'), Triple(4, 12, 'g'),
        Triple(3, 13, 'h'), Triple(4, 13, 'h'), Triple(5, 13, 'h'),
    )
    private val HAMMER_DOWN = listOf(
        Triple(4, 10, 'O'), Triple(5, 10, 'O'),
        Triple(6, 11, 'g'), Triple(6, 12, 'g'),
        Triple(7, 12, 'h'), Triple(7, 13, 'h'), Triple(6, 13, 'h'),
    )

    /** 몸통 + 다리 + 덧그림을 합쳐 포즈 하나로 만들어요. 덧그림 행은 음수(몸통 위)도 돼요. */
    fun compose(
        body: List<String>,
        legs: List<String>,
        anchor: Float,
        overlay: List<Triple<Int, Int, Char>> = emptyList(),
    ): Pose {
        val rows = (body + legs).map { StringBuilder(it) }.toMutableList()
        val minRow = overlay.minOfOrNull { it.first } ?: 0
        val shift = if (minRow < 0) -minRow else 0
        repeat(shift) { rows.add(0, StringBuilder()) }
        for ((r, c, ch) in overlay) {
            val sb = rows[r + shift]
            while (sb.length <= c) sb.append('.')
            sb.setCharAt(c, ch)
        }
        return Pose(rows.map { it.toString() }, anchor)
    }

    val FRONT = compose(FRONT_BODY, FRONT_LEGS, 6f)
    val FRONT_CROUCH = compose(FRONT_BODY, FRONT_LEGS_SHORT, 6f)
    val FRONT_SPLAY = compose(FRONT_BODY, FRONT_LEGS_SPLAY, 6f)
    val ARMS_UP = compose(ARMS_UP_BODY, FRONT_LEGS, 6f)
    val ARMS_UP_DANGLE = listOf(compose(ARMS_UP_BODY, DANGLE_A, 6f), compose(ARMS_UP_BODY, DANGLE_B, 6f))
    val ARMS_MID = compose(ARMS_MID_BODY, FRONT_LEGS, 6f)
    val THREE_Q = compose(THREE_Q_BODY, FRONT_LEGS, 6f)
    val THREE_Q_HAMMER = compose(THREE_Q_ARM_UP_BODY, FRONT_LEGS, 6f, HAMMER_RAISED)

    // ── 뒷모습(영화관에서 화면 볼 때): 정면 그림에서 눈만 빠져요 ──
    val BACK_SIT = compose(FRONT_BODY.map { it.replace('E', 'O') }, FRONT_LEGS_SHORT, 6f)
    val BACK_CHEER = compose(ARMS_UP_BODY.map { it.replace('E', 'O') }, FRONT_LEGS_SHORT, 6f)

    /** 걷기 4프레임: A → 섬 → B → 섬 */
    val SIDE_WALK = listOf(
        compose(SIDE_BODY, SIDE_LEGS_A, 5f, SIDE_ARM),
        compose(SIDE_BODY, SIDE_LEGS_STAND, 5f, SIDE_ARM),
        compose(SIDE_BODY, SIDE_LEGS_B, 5f, SIDE_ARM),
        compose(SIDE_BODY, SIDE_LEGS_STAND, 5f, SIDE_ARM),
    )
    val SIDE = SIDE_WALK[1]

    /** 망치질 3프레임: 들기, 가로, 내려찍기 */
    val SIDE_HAMMER = listOf(
        compose(SIDE_BODY, SIDE_LEGS_STAND, 5f, HAMMER_UP),
        compose(SIDE_BODY, SIDE_LEGS_STAND, 5f, HAMMER_MID),
        compose(SIDE_BODY, SIDE_LEGS_STAND, 5f, HAMMER_DOWN),
    )
}

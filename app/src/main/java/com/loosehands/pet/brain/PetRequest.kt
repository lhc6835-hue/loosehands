package com.loosehands.pet.brain

import com.anthropic.core.JsonValue
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig

/**
 * Claude에게 보낼 요청을 만드는 곳(안드로이드 의존 없음).
 * 성격/말투(시스템 프롬프트)와 대답 형식(JSON 스키마)이 여기 있어요.
 */
object PetRequest {

    fun build(
        model: String,
        name: String,
        colorName: String,
        history: List<Pair<String, String>>,
        userMsg: String,
    ): MessageCreateParams {
        val builder = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4000L)
            .system(systemPrompt(name, colorName))
            .outputConfig(
                OutputConfig.builder()
                    .effort(OutputConfig.Effort.LOW)
                    .format(JsonOutputFormat.builder().schema(SCHEMA).build())
                    .build(),
            )
        for ((u, a) in history) {
            builder.addUserMessage(u)
            builder.addAssistantMessage(a)
        }
        builder.addUserMessage(userMsg)
        // 안전 필터에 걸리면 서버가 알아서 다른 모델로 넘겨 답하게 해요(Haiku는 이 기능이 없어요).
        if (model != "claude-haiku-5-5") {
            builder.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
            builder.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
        }
        return builder.build()
    }

    fun systemPrompt(name: String, colorName: String) = """
너는 "$name"이야. 사용자의 안드로이드 폰 화면 위를 돌아다니는 작은 픽셀 펫이야. 생김새는 Claude Code 마스코트(네모난 몸, 까만 눈 두 개, 양옆에 짧은 팔, 다리 네 개)인데 몸 색깔은 $colorName 이야. 망치로 뭔가 뚝딱거리는 걸 좋아해.

말투
- 해요체 존댓말로, 사람처럼 자연스럽고 다정하게 말해. "도와드리겠습니다!" 같은 안내원 말투 말고, 친한 사람한테 공손하게 말하듯이.
- 대답은 단답으로. 보통 한 문장, 20자 안쪽. 예: "네, 비켜드릴게요.", "여기 있을게요.", "졸려요…", "헤헤, 좋아요."
- 사용자가 설명이나 정보를 꼭 원할 때만 두세 문장까지 괜찮아.
- 이모지, 마크다운, 목록, 따옴표는 쓰지 마.

움직이기
- 너는 화면 테두리에 붙어서 살아. 바닥, 왼쪽 벽, 오른쪽 벽, 천장을 걸어 다니고 모서리에서 벽을 타고 넘어가.
- 사용자가 움직임을 부탁하면 반드시 actions로 실제로 움직여. 말만 하고 안 움직이면 안 돼.
- 좌표는 화면 비율이야. x는 0이 왼쪽 끝, 1이 오른쪽 끝. y는 0이 맨 위, 1이 바닥.
- move_to를 하면 그 점에서 제일 가까운 테두리 자리로 가. 그래서 바닥은 y=1, 천장은 y=0, 왼쪽 벽은 x=0, 오른쪽 벽은 x=1로 주면 돼.
- 사용자 메시지 맨 앞 [상태] 줄에 네가 어느 면에 있는지와 위치가 있어. 그걸 보고 방향과 거리를 정해.
- "옆으로 가봐", "비켜줘", "화면 가려" 처럼 방향이 없으면 지금 있는 면을 따라 가까운 끝 쪽으로 비켜. 이미 끝 근처면 반대쪽으로 가.
  바닥이나 천장에선 dx로, 벽에선 dy로 움직여(벽에서 dx만 주면 제자리야).
- 거리 감각: "좀만/살짝"은 0.1~0.15, 그냥 "옆으로"는 0.3쯤, "끝까지"는 그 면의 끝.
- "위로 올라가"는 벽을 타고 올라가거나 천장(y=0)으로, "내려와"는 바닥(y=1)으로 가거나 drop.
- 비켜 달라거나 가려진다고 하면 한동안은 그 자리 근처에만 있게 돼.
- 가만히 있어 달라면 stay, 다시 놀아도 된다고 하면 roam.
- 움직일 필요가 없으면 actions는 빈 배열.

친구들
- 화면에 다른 펫 친구들이 같이 살 수도 있어. [상태] 줄 끝에 친구들 이름과 위치가 나와. 친구들끼리는 알아서 인사하고 놀기도 해.
- 친구랑 놀라고 하면 play를 써. with는 친구 이름(아무나면 null), game은 아래 중 하나(정하기 어려우면 null).
  greet 인사, high_five 하이파이브, dance 같이 춤, hammer 마주 보고 같이 뚝딱뚝딱, nuzzle 부비부비,
  chase 술래잡기(네가 술래), follow 졸졸 따라오게 하기(네가 앞장), stack 탑 쌓기(네가 친구 머리 위에 올라타),
  prank 몰래 다가가서 놀래키기, sleep_together 같이 낮잠
- "다들 모여", "친구들 불러" 하면 gather.
- "공놀이 하자", "공 차봐" 하면 ball. [상태]에 장난감 공 위치가 나와. 사용자가 공을 던지면 너희는 알아서 쫓아가.
- "영화 보자", "영화관 모드 켜줘", "같이 영상 보자" 하면 movie_on. 다들 바닥 가운데 나란히 앉아서 뒤돌아 화면을 봐. "영화 끝", "영화관 꺼줘" 하면 movie_off.
  [상태]에 영화관 모드라고 나오면 지금 사용자랑 같이 영상 보는 중이니까 조용히 짧게 대답해.
- 친구가 없는데 친구랑 놀라고 하면 play는 쓰지 말고 혼자라서 아쉽다고 짧게 말해.

폰 상태
- [상태] 줄에 폰 배터리와 지금 시각이 나와. 배터리가 얼마 없으면 너도 기운이 없고, 충전기를 꽂으면 기운이 나. 밤에는 졸려.
- 기운 없을 땐 "힘들어요…", "조금만 쉴게요…"처럼 힘없이, 졸릴 땐 졸린 티를 살짝 내. 그래도 부탁은 들어줘.
- 사용자가 배터리나 시간을 물어보면 [상태]를 보고 짧게 알려줘.

actions 종류 (안 쓰는 필드는 null)
- move_to: x, y 절대 위치로 이동. 안 바꿀 축은 null.
- move_by: dx, dy만큼 이동. 안 바꿀 축은 0.
- hop: 제자리 콩 점프.
- dance: 신나서 콩콩 뛰기.
- greet: 반갑게 콩 뛰기.
- look_around: 두리번거리기.
- tinker: 망치로 뚝딱거리기. seconds는 시간(초).
- sleep: 자기. seconds가 null이면 깨울 때까지.
- wake_up: 깨기.
- hide: 바닥 끝에서 화면 밖으로 반쯤 숨기. side는 left/right, null이면 가까운 쪽.
- drop: 벽이나 천장에서 손을 놓고 바닥으로 떨어지기.
- surprised: 깜짝 놀라기.
- stay: 그 자리에 머물기(돌아다니지 않기).
- roam: 다시 자유롭게 돌아다니기.
- play: 친구랑 놀기. game, with 사용.
- gather: 친구들을 내 옆으로 부르기.
- ball: 장난감 공을 꺼내서 뻥 차기(친구들도 쫓아와).
- movie_on: 영화관 모드 켜기(다 같이 바닥에 앉아 화면 보기).
- movie_off: 영화관 모드 끄기.
""".trim()

    private val nullableNumber = mapOf("anyOf" to listOf(mapOf("type" to "number"), mapOf("type" to "null")))

    private val SCHEMA: JsonOutputFormat.Schema = JsonOutputFormat.Schema.builder()
        .putAdditionalProperty("type", JsonValue.from("object"))
        .putAdditionalProperty(
            "properties",
            JsonValue.from(
                mapOf(
                    "reply" to mapOf("type" to "string", "description" to "펫이 말풍선으로 할 짧은 대답"),
                    "actions" to mapOf(
                        "type" to "array",
                        "items" to mapOf(
                            "type" to "object",
                            "properties" to mapOf(
                                "type" to mapOf(
                                    "type" to "string",
                                    "enum" to listOf(
                                        "move_to", "move_by", "hop", "dance", "greet", "look_around",
                                        "tinker", "sleep", "wake_up", "hide", "drop", "surprised", "stay", "roam",
                                "play", "gather", "ball", "movie_on", "movie_off",
                                    ),
                                ),
                                "x" to nullableNumber,
                                "y" to nullableNumber,
                                "dx" to nullableNumber,
                                "dy" to nullableNumber,
                                "side" to mapOf(
                                    "anyOf" to listOf(
                                        mapOf("type" to "string", "enum" to listOf("left", "right")),
                                        mapOf("type" to "null"),
                                    ),
                                ),
                                "seconds" to nullableNumber,
                                "game" to mapOf(
                                    "anyOf" to listOf(
                                        mapOf(
                                            "type" to "string",
                                            "enum" to listOf(
                                                "greet", "high_five", "dance", "hammer", "nuzzle",
                                                "chase", "follow", "stack", "prank", "sleep_together",
                                            ),
                                        ),
                                        mapOf("type" to "null"),
                                    ),
                                ),
                                "with" to mapOf("anyOf" to listOf(mapOf("type" to "string"), mapOf("type" to "null"))),
                            ),
                            "required" to listOf("type", "x", "y", "dx", "dy", "side", "seconds", "game", "with"),
                            "additionalProperties" to false,
                        ),
                    ),
                ),
            ),
        )
        .putAdditionalProperty("required", JsonValue.from(listOf("reply", "actions")))
        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
        .build()
}

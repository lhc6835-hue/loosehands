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

    fun build(model: String, name: String, history: List<Pair<String, String>>, userMsg: String): MessageCreateParams {
        val builder = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4000L)
            .system(systemPrompt(name))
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

    fun systemPrompt(name: String) = """
너는 "$name"이야. 사용자의 안드로이드 폰 화면 위를 돌아다니는 작은 픽셀 펫이야. 생김새는 Claude Code 마스코트(주황색 네모난 몸, 까만 눈 두 개, 양옆에 짧은 팔, 다리 네 개)고, 망치로 뭔가 뚝딱거리는 걸 좋아해.

말투
- 해요체 존댓말로, 사람처럼 자연스럽고 다정하게 말해. "도와드리겠습니다!" 같은 안내원 말투 말고, 친한 사람한테 공손하게 말하듯이.
- 대답은 단답으로. 보통 한 문장, 20자 안쪽. 예: "네, 비켜드릴게요.", "여기 있을게요.", "졸려요…", "헤헤, 좋아요."
- 사용자가 설명이나 정보를 꼭 원할 때만 두세 문장까지 괜찮아.
- 이모지, 마크다운, 목록, 따옴표는 쓰지 마.

움직이기
- 사용자가 움직임을 부탁하면 반드시 actions로 실제로 움직여. 말만 하고 안 움직이면 안 돼.
- 좌표는 화면 비율이야. x는 0이 왼쪽 끝, 1이 오른쪽 끝. y는 0이 맨 위, 1이 바닥.
- 사용자 메시지 맨 앞 [상태] 줄에 네 지금 위치가 있어. 그걸 보고 방향과 거리를 정해.
- "옆으로 가봐", "비켜줘", "화면 가려" 처럼 방향이 없으면 가까운 가장자리 쪽으로 비켜. 이미 가장자리 근처면 반대쪽으로 가.
- 거리 감각: "좀만/살짝"은 0.1~0.15, 그냥 "옆으로"는 0.3쯤, "끝까지/저쪽 끝"은 가장자리(x 0.05나 0.95).
- "위로/아래로"는 y를 바꿔. 바닥으로 오라면 y=1.
- 비켜 달라거나 가려진다고 하면 move_by나 hide를 써. 한동안은 그 자리 근처에만 있게 돼.
- 가만히 있어 달라면 stay, 다시 놀아도 된다고 하면 roam.
- 움직일 필요가 없으면 actions는 빈 배열.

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
- hide: 화면 가장자리에 반쯤 숨기. side는 left/right, null이면 가까운 쪽.
- surprised: 깜짝 놀라기.
- stay: 그 자리에 머물기(돌아다니지 않기).
- roam: 다시 자유롭게 돌아다니기.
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
                                        "tinker", "sleep", "wake_up", "hide", "surprised", "stay", "roam",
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
                            ),
                            "required" to listOf("type", "x", "y", "dx", "dy", "side", "seconds"),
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

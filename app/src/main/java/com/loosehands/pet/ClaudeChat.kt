package com.loosehands.pet

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.BadRequestException
import com.anthropic.errors.NotFoundException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.StopReason
import com.loosehands.pet.brain.PetRequest
import com.loosehands.pet.engine.PetCommand
import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 펫의 머리. 사용자의 말을 Claude에게 보내고, 짧은 대답과 움직임 목록을 받아와요.
 * 대답은 구조화된 JSON(reply + actions)으로 받아서 바로 펫 엔진에 넘겨요.
 */
class ClaudeChat(private val prefs: Prefs) {

    data class Reply(val text: String, val commands: List<PetCommand>)

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val history = ArrayDeque<Pair<String, String>>()
    private var client: AnthropicClient? = null
    private var clientKey = ""

    fun send(text: String, state: String, name: String, colorName: String, onReply: (Reply) -> Unit) {
        val key = prefs.apiKey
        if (key.isBlank()) {
            main.post { onReply(Reply("설정 화면에서 API 키를 먼저 넣어주세요.", emptyList())) }
            return
        }
        val model = prefs.model
        exec.execute {
            val reply = try {
                request(key, model, name, colorName, text, state)
            } catch (e: Throwable) {
                Log.w(TAG, "Claude 요청 실패", e)
                Reply(errorText(e), emptyList())
            }
            main.post { onReply(reply) }
        }
    }

    /** 펫을 빼거나 다시 만들 때 스레드와 연결을 정리해요 */
    fun close() {
        exec.execute {
            try { client?.close() } catch (_: Exception) {}
            client = null
        }
        exec.shutdown()
    }

    private fun clientFor(key: String): AnthropicClient {
        val c = client
        if (c != null && key == clientKey) return c
        return AnthropicOkHttpClient.builder()
            .apiKey(key)
            .timeout(Duration.ofSeconds(60))
            .maxRetries(1)
            .build()
            .also {
                client = it
                clientKey = key
            }
    }

    private fun request(key: String, model: String, name: String, colorName: String, text: String, state: String): Reply {
        val clock = SimpleDateFormat("HH:mm", Locale.KOREA).format(Date())
        val userMsg = "[상태] $state · 지금 시각 $clock\n$text"

        val params = PetRequest.build(model, name, colorName, history.toList(), userMsg)

        val msg = clientFor(key).messages().create(params)
        if (msg.stopReason().orElse(null) == StopReason.REFUSAL) {
            return Reply("음, 그건 제가 대답하기 어려워요.", emptyList())
        }
        val raw = msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
        val reply = parse(raw)
        history.addLast(userMsg to raw)
        while (history.size > MAX_TURNS) history.removeFirst()
        return reply
    }

    private fun parse(raw: String): Reply {
        val o = JSONObject(raw)
        val text = o.optString("reply").trim().ifEmpty { "…" }
        val list = ArrayList<PetCommand>()
        val arr = o.optJSONArray("actions")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                list.add(
                    PetCommand(
                        type = a.optString("type"),
                        x = a.num("x"),
                        y = a.num("y"),
                        dx = a.num("dx"),
                        dy = a.num("dy"),
                        side = a.str("side"),
                        seconds = a.num("seconds"),
                        game = a.str("game"),
                        with = a.str("with"),
                    ),
                )
            }
        }
        return Reply(text, list)
    }

    private fun JSONObject.str(k: String): String? = if (!has(k) || isNull(k)) null else optString(k).ifBlank { null }

    private fun JSONObject.num(k: String): Float? {
        if (!has(k) || isNull(k)) return null
        val d = optDouble(k)
        return if (d.isNaN()) null else d.toFloat()
    }

    private fun errorText(e: Throwable): String = when (e) {
        is UnauthorizedException -> "API 키가 맞지 않는 것 같아요."
        is PermissionDeniedException -> "이 키로는 이 모델을 못 쓰나 봐요."
        is NotFoundException -> "모델 이름을 다시 확인해 주세요."
        is RateLimitException -> "잠깐 숨 좀 돌릴게요. 이따 다시 말해줄래요?"
        is BadRequestException ->
            if (e.message?.contains("credit", ignoreCase = true) == true) "API 크레딧이 부족한 것 같아요."
            else "요청이 뭔가 이상하대요. 다시 말해줄래요?"
        is AnthropicServiceException -> "지금 좀 바빠요. 조금 있다 불러줘요."
        is AnthropicIoException -> "인터넷 연결을 확인해 주세요."
        is JSONException -> "앗, 말이 꼬였어요. 다시 말해줄래요?"
        else -> "앗, 뭔가 꼬였어요."
    }

    companion object {
        private const val TAG = "ClaudeChat"
        private const val MAX_TURNS = 8
    }
}

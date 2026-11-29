import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.loosehands.pet.brain.PetRequest
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress

/**
 * 가짜 서버를 띄워서 앱이 Claude에 보내는 요청(헤더, 본문)이 어떻게 생겼는지 찍어보고,
 * 정해진 모양의 응답을 SDK가 제대로 읽는지 확인해요. 실제 API 키나 네트워크는 필요 없어요.
 */
fun main() {
    var seenBody = ""
    var seenHeaders = ""
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { ex ->
        seenBody = ex.requestBody.readBytes().decodeToString()
        seenHeaders = ex.requestHeaders.entries
            .filter { it.key.lowercase() in setOf("anthropic-beta", "x-api-key", "authorization", "anthropic-version", "content-type") }
            .joinToString("\n") { "  ${it.key}: ${it.value.joinToString().take(14)}" }
        val reply = """{"reply":"네, 비켜드릴게요.","actions":[{"type":"move_by","x":null,"y":null,"dx":-0.3,"dy":0,"side":null,"seconds":null,"game":null,"with":null}]}"""
        val resp = """{"id":"msg_test","type":"message","role":"assistant","model":"claude-opus-5-5",
            "content":[{"type":"text","text":${quote(reply)}}],
            "stop_reason":"end_turn","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}"""
        val bytes = resp.toByteArray()
        ex.responseHeaders.add("content-type", "application/json")
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
    server.start()
    try {
        val client = AnthropicOkHttpClient.builder()
            .apiKey("sk-ant-test")
            .baseUrl("http://127.0.0.1:${server.address.port}")
            .build()
        val params = PetRequest.build(
            "claude-opus-5-5", "클로드", "주황",
            listOf("[상태] x=0.50 y=1.00 (가운데, 바닥), 자유롭게 돌아다니는 중 · 지금 시각 15:00\n안녕" to """{"reply":"안녕하세요!","actions":[]}"""),
            "[상태] x=0.50 y=1.00 (가운데, 바닥), 자유롭게 돌아다니는 중 · 지금 시각 15:01\n화면 안 보이니까 좀만 옆으로 가봐",
        )
        val msg = client.messages().create(params)
        println("== 보낸 헤더 ==\n$seenHeaders")
        println("== 보낸 본문 ==\n$seenBody")
        println("== 받은 응답 ==")
        println("stop_reason = ${msg.stopReason().orElse(null)}")
        println("text = " + msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString(""))
    } finally {
        server.stop(0)
    }
}

private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

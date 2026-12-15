package io.linguaspace.translation

import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransportTest {
    private fun endpoint(status: Int, content: String, inspect: (Request) -> Unit = {}): OnlineEngine {
        val intercepted = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            inspect(request)
            Response.Builder().protocol(Protocol.HTTP_1_1).request(request).code(status)
                .message("test").body(content.toResponseBody()).build()
        }.build()
        return OnlineEngine(intercepted)
    }

    @Test fun requestAndResponse() {
        val response = JSONObject().put("choices", JSONArray().put(
            JSONObject().put("message", JSONObject().put("content", """["设置","下一步"]"""))))
        val engine = endpoint(200, response.toString()) { request ->
            assertEquals("https://test.invalid/v1/chat/completions", request.url.toString())
            assertEquals("Bearer fake-key", request.header("Authorization"))
            val buffer = Buffer()
            request.body!!.writeTo(buffer)
            val payload = buffer.readUtf8()
            assertFalse(payload.contains("fake-key"))
            val messages = JSONObject(payload).getJSONArray("messages")
            assertEquals("""["Settings","Next"]""", messages.getJSONObject(1).getString("content"))
        }
        assertEquals(listOf("设置", "下一步"), engine.translate(
            listOf("Settings", "Next"), Source.EN, Endpoint(base = "https://test.invalid/v1"), "fake-key"))
    }

    @Test fun httpErrorDoesNotEchoBody() {
        val failure = assertThrows(ApiFailure::class.java) {
            endpoint(429, "private").translate(listOf("Test"), Source.EN, Endpoint(), "fake-key")
        }
        assertEquals(429, failure.status)
        assertFalse(failure.message.orEmpty().contains("private"))
    }

    @Test fun oversizedReplyRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            endpoint(200, "x".repeat(262145)).translate(listOf("Test"), Source.EN, Endpoint(), "fake-key")
        }
    }
}

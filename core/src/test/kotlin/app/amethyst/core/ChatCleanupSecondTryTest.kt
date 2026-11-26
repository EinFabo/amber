package app.amethyst.core

import app.amethyst.core.engine.Problem
import app.amethyst.core.engine.SttFailure
import app.amethyst.core.net.HttpRequest
import app.amethyst.core.net.HttpResponse
import app.amethyst.core.net.HttpTransport
import app.amethyst.core.net.SecureChannel
import app.amethyst.core.privacy.TrustLevel
import app.amethyst.core.text.ChatCleanup
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A streamed cleanup that has not begun to answer after a while gets a second request. */
class ChatCleanupSecondTryTest {

    /** The n-th request waits [delays]`[n]` ms (forever when missing), then begins and answers. */
    private class Slow(private val delays: List<Long>) : HttpTransport {
        val started = mutableListOf<Long>()
        var finished = 0

        override suspend fun execute(request: HttpRequest): HttpResponse {
            val n = started.size
            started += 0L
            delay(delays.getOrElse(n) { Long.MAX_VALUE / 2 })
            val body = ANSWER.encodeToByteArray()
            request.onReceive?.invoke(body)
            finished++
            return HttpResponse(200, body)
        }

        companion object {
            const val ANSWER = "data: {\"choices\":[{\"delta\":{\"content\":\"Ich komme morgen.\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
        }
    }

    private fun cleanup(transport: HttpTransport, stream: Boolean = true) = ChatCleanup(
        baseUrl = "https://inference.tinfoil.sh/v1",
        model = "deepseek-v4-1-flash",
        channel = SecureChannel("https://inference.tinfoil.sh/v1", "Tinfoil", transport, null, TrustLevel.CLOUD),
        apiKeyProvider = { "secret" },
        stream = stream,
    )

    @Test
    fun `an answer that begins in time is the only request`() = runTest {
        val transport = Slow(listOf(700))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertEquals("Ich komme morgen.", cleaned.text)
        assertFalse(cleaned.secondTry)
        assertEquals(1, transport.started.size)
    }

    @Test
    fun `a stuck first request gets a second one, and the second answer is kept`() = runTest {
        val transport = Slow(listOf(Long.MAX_VALUE / 2, 600))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertEquals("Ich komme morgen.", cleaned.text)
        assertTrue(cleaned.secondTry)
        assertEquals(2, transport.started.size)
        // The second went out after the first had had its time, and the whole took about that and the answer.
        assertEquals(ChatCleanup.FIRST_ANSWER_MS + 600, currentTime)
    }

    @Test
    fun `when neither begins, the dictation goes in as recognized after twice the wait, not the whole timeout`() = runTest {
        val transport = Slow(emptyList())
        val failure = cleanup(transport).clean("ich komme morgen").exceptionOrNull()
        assertIs<Problem.NoAnswerInTime>(assertIs<SttFailure>(failure).problem)
        assertEquals(2 * ChatCleanup.FIRST_ANSWER_MS, currentTime)
        assertEquals(2, transport.started.size)
        assertTrue(2 * ChatCleanup.FIRST_ANSWER_MS < ChatCleanup.TIMEOUT_MS)
    }

    @Test
    fun `the first answer still wins when it begins while the second is on its way`() = runTest {
        val transport = Slow(listOf(ChatCleanup.FIRST_ANSWER_MS + 300, Long.MAX_VALUE / 2))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertFalse(cleaned.secondTry)
        assertEquals(1, transport.finished)
    }

    @Test
    fun `a service that does not stream is never asked twice`() = runTest {
        val transport = object : HttpTransport {
            var calls = 0
            override suspend fun execute(request: HttpRequest): HttpResponse {
                calls++
                delay(9_000)
                return HttpResponse(200, """{"choices":[{"message":{"content":"Ich komme morgen."},"finish_reason":"stop"}]}""".encodeToByteArray())
            }
        }
        assertEquals("Ich komme morgen.", cleanup(transport, stream = false).clean("ich komme morgen").getOrThrow().text)
        assertEquals(1, transport.calls)
    }
}

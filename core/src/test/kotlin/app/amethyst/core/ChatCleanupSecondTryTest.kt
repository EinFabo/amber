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
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A streamed cleanup that has not begun to answer after a while gets a second request. */
class ChatCleanupSecondTryTest {

    /**
     * What the n-th request does: after [ms], answer with [code], or fail with no connection;
     * [keepAlive]: a 2xx answer that sends only a keep-alive and an empty first event, then stalls.
     */
    private class Turn(val ms: Long, val code: Int = 200, val noConnection: Boolean = false, val keepAlive: Boolean = false)

    private val never = Turn(Long.MAX_VALUE / 2)

    /** Each request takes its [turns] entry (stuck when there is none); a 2xx answer streams, as OkHttp passes it on. */
    private class Scripted(private val turns: List<Turn>) : HttpTransport {
        var started = 0
        val answered = mutableListOf<Int>()

        override suspend fun execute(request: HttpRequest): HttpResponse {
            val n = started++
            val turn = turns.getOrElse(n) { Turn(Long.MAX_VALUE / 2) }
            delay(turn.ms)
            if (turn.noConnection) throw IOException("connection reset")
            if (turn.keepAlive) {
                request.onReceive?.invoke(": keep-alive\n\ndata: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"\"}}]}\n\n".encodeToByteArray())
                delay(Long.MAX_VALUE / 2)
            }
            if (turn.code !in 200..299) return HttpResponse(turn.code, """{"error":"busy"}""".encodeToByteArray())
            val body = ANSWER.encodeToByteArray()
            request.onReceive?.invoke(body)
            answered += n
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

    private val wait = ChatCleanup.FIRST_ANSWER_MS

    @Test
    fun `an answer that begins in time is the only request`() = runTest {
        val transport = Scripted(listOf(Turn(700)))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertEquals("Ich komme morgen.", cleaned.text)
        assertFalse(cleaned.secondTry)
        assertEquals(1, transport.started)
    }

    @Test
    fun `a stuck first request gets a second one, and the second answer is kept`() = runTest {
        val transport = Scripted(listOf(never, Turn(600)))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertEquals("Ich komme morgen.", cleaned.text)
        assertTrue(cleaned.secondTry)
        assertEquals(2, transport.started)
        assertEquals(wait + 600, currentTime)
    }

    @Test
    fun `when neither begins, the dictation goes in as recognized after twice the wait, not the whole timeout`() = runTest {
        val transport = Scripted(emptyList())
        val failure = cleanup(transport).clean("ich komme morgen").exceptionOrNull()
        assertIs<Problem.NoAnswerInTime>(assertIs<SttFailure>(failure).problem)
        assertEquals(2 * wait, currentTime)
        assertEquals(2, transport.started)
        assertTrue(2 * wait < ChatCleanup.TIMEOUT_MS)
    }

    @Test
    fun `the first answer still wins when it begins while the second is on its way, and the second is cancelled`() = runTest {
        val transport = Scripted(listOf(Turn(wait + 300), never))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        // A second request went out: said, and its time is not learned.
        assertTrue(cleaned.secondTry)
        assertEquals(listOf(0), transport.answered)
        assertEquals(wait + 300, currentTime)
    }

    @Test
    fun `a quick server error on the second try does not beat a first one about to answer`() = runTest {
        val transport = Scripted(listOf(Turn(wait + 1_000), Turn(10, code = 503)))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertEquals("Ich komme morgen.", cleaned.text)
        assertEquals(listOf(0), transport.answered)
    }

    @Test
    fun `a gateway timeout of the first does not beat a second about to answer`() = runTest {
        val transport = Scripted(listOf(Turn(wait + 2_000, code = 504), Turn(2_500)))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertTrue(cleaned.secondTry)
        assertEquals(wait + 2_500, currentTime)
    }

    @Test
    fun `a first try that fails outright gets its second at once`() = runTest {
        val transport = Scripted(listOf(Turn(300, noConnection = true), Turn(500)))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertTrue(cleaned.secondTry)
        assertEquals(800, currentTime)
    }

    @Test
    fun `a keep-alive is no answer that has begun`() = runTest {
        val transport = Scripted(listOf(Turn(1_000, keepAlive = true), Turn(500)))
        val cleaned = cleanup(transport).clean("ich komme morgen").getOrThrow()
        assertTrue(cleaned.secondTry)
        assertEquals(listOf(1), transport.answered)
        assertEquals(wait + 500, currentTime)
    }

    @Test
    fun `a server error that was not followed by an answer is said as it was`() = runTest {
        val transport = Scripted(listOf(Turn(100, code = 503), never))
        val failure = cleanup(transport).clean("ich komme morgen").exceptionOrNull()
        // "Busy" in the history, not "no answer".
        assertEquals(Problem.CleanupFailed(503), assertIs<SttFailure>(failure).problem)
        assertEquals(100 + wait, currentTime)
    }

    @Test
    fun `a refused key is not asked again`() = runTest {
        val transport = Scripted(listOf(Turn(100, code = 401), Turn(100)))
        assertEquals(Problem.CleanupFailed(401), assertIs<SttFailure>(cleanup(transport).clean("ich komme morgen").exceptionOrNull()).problem)
        assertEquals(1, transport.started)
    }

    @Test
    fun `a rate limit is not asked again`() = runTest {
        val transport = Scripted(listOf(Turn(200, code = 429), Turn(100)))
        val failure = cleanup(transport).clean("ich komme morgen").exceptionOrNull()
        assertEquals(Problem.CleanupFailed(429), assertIs<SttFailure>(failure).problem)
        assertEquals(1, transport.started)
    }

    @Test
    fun `a second try that fails outright still ends the wait at twice the wait`() = runTest {
        val transport = Scripted(listOf(never, Turn(100, noConnection = true)))
        val failure = cleanup(transport).clean("ich komme morgen").exceptionOrNull()
        // The failure seen is said; the wait still ends on time.
        assertIs<Problem.NoConnection>(assertIs<SttFailure>(failure).problem)
        assertEquals(2 * wait, currentTime)
    }

    @Test
    fun `when both fail outright, the last failure is said`() = runTest {
        val transport = Scripted(listOf(Turn(100, code = 500), Turn(100, code = 502)))
        val failure = cleanup(transport).clean("ich komme morgen").exceptionOrNull()
        assertEquals(Problem.CleanupFailed(502), assertIs<SttFailure>(failure).problem)
        assertEquals(200, currentTime)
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

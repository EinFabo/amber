package app.amethyst.core

import app.amethyst.core.net.SharedFetch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SharedFetchTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** A fetch that blocks, as the enclave check's on a bad network. */
    private fun blocking(ms: Long, count: AtomicInteger, answer: String): suspend () -> String = {
        withContext(Dispatchers.IO) {
            count.incrementAndGet()
            Thread.sleep(ms)
            answer
        }
    }

    @Test
    fun `callers that come while a fetch runs share it`() = runBlocking {
        val fetches = AtomicInteger()
        val shared = SharedFetch<String, String>(scope)
        val answers = List(3) { async(Dispatchers.Default) { shared.get("host", blocking(300, fetches, "proof")) } }.awaitAll()
        assertEquals(listOf("proof", "proof", "proof"), answers)
        assertEquals(1, fetches.get())
    }

    @Test
    fun `a caller that gives up goes on at once, and the fetch's answer is there for the next`() = runBlocking {
        val fetches = AtomicInteger()
        val shared = SharedFetch<String, String>(scope)
        val first = launch(Dispatchers.Default) { shared.get("host", blocking(1_000, fetches, "proof")) }
        delay(100)
        val started = System.nanoTime()
        first.cancel()
        first.join()
        val leftMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(leftMs < 500, "the caller waited $leftMs ms for a fetch it gave up on")
        // Joined, not fetched again: the one under way answers.
        assertEquals("proof", shared.get("host", blocking(1_000, fetches, "another")))
        assertEquals(1, fetches.get())
    }

    @Test
    fun `once a fetch has ended, the next call fetches anew`() = runBlocking {
        val fetches = AtomicInteger()
        val shared = SharedFetch<String, String>(scope)
        assertEquals("unreachable", shared.get("host", blocking(10, fetches, "unreachable")))
        assertEquals("proof", shared.get("host", blocking(10, fetches, "proof")))
        assertEquals(2, fetches.get())
    }

    @Test
    fun `each key has its own fetch`() = runBlocking {
        val fetches = AtomicInteger()
        val shared = SharedFetch<String, String>(scope)
        val a = async(Dispatchers.Default) { shared.get("a", blocking(200, fetches, "A")) }
        val b = async(Dispatchers.Default) { shared.get("b", blocking(200, fetches, "B")) }
        assertEquals("A", a.await())
        assertEquals("B", b.await())
        assertEquals(2, fetches.get())
    }
}

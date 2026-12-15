package app.amethyst.core

import app.amethyst.core.dictation.CleanupRace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CleanupRaceTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** A cleanup stuck in a blocking call, as the enclave check's proof fetch on a bad network. */
    private suspend fun stuck(ms: Long): String = withContext(Dispatchers.IO) {
        Thread.sleep(ms)
        "cleaned"
    }

    @Test
    fun `the cleanup's answer is taken when it comes first`() = runBlocking {
        assertEquals("cleaned", CleanupRace.run(scope, 5_000, CompletableDeferred()) { "cleaned" })
    }

    @Test
    fun `as recognized ends the wait at once, even with the cleanup stuck in a blocking call`() = runBlocking {
        val skip = CompletableDeferred<Unit>()
        launch {
            delay(100)
            skip.complete(Unit)
        }
        val started = System.nanoTime()
        val result = CleanupRace.run(scope, 30_000, skip) { stuck(5_000) }
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertNull(result)
        assertTrue(tookMs < 1_500, "waited $tookMs ms for a cleanup that was skipped")
    }

    @Test
    fun `the time limit ends the wait at once, even with the cleanup stuck in a blocking call`() = runBlocking {
        val started = System.nanoTime()
        val result = CleanupRace.run(scope, 200, CompletableDeferred()) { stuck(5_000) }
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertNull(result)
        assertTrue(tookMs < 1_500, "waited $tookMs ms past a 200 ms limit")
    }

    @Test
    fun `a skip already given skips the cleanup`() = runBlocking {
        assertNull(CleanupRace.run(scope, 5_000, CompletableDeferred(Unit)) { awaitCancellation() })
    }

    @Test
    fun `the cleanup that lost is cancelled`() = runBlocking {
        val cancelled = CompletableDeferred<Unit>()
        CleanupRace.run(scope, 100, CompletableDeferred()) {
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        withContext(Dispatchers.Default) { kotlinx.coroutines.withTimeout(2_000) { cancelled.await() } }
    }

    @Test
    fun `a throw from the cleanup reaches the caller`() = runBlocking<Unit> {
        assertFailsWith<IllegalStateException> {
            CleanupRace.run<String>(scope, 5_000, CompletableDeferred()) { error("broken") }
        }
    }
}

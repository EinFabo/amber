package app.amethyst.core

import app.amethyst.core.engine.Problem
import app.amethyst.core.text.CleanupMiss
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CleanupMissTest {

    @Test
    fun `each failure has its reason`() {
        assertEquals(CleanupMiss.NO_ANSWER, CleanupMiss.of(Problem.NoAnswerInTime("Tinfoil")))
        assertEquals(CleanupMiss.BUSY, CleanupMiss.of(Problem.CleanupFailed(429)))
        assertEquals(CleanupMiss.BUSY, CleanupMiss.of(Problem.CleanupFailed(503)))
        assertEquals(CleanupMiss.BUSY, CleanupMiss.of(Problem.CleanupFailed(502)))
        assertEquals(CleanupMiss.NO_ANSWER, CleanupMiss.of(Problem.CleanupFailed(504)))
        assertEquals(CleanupMiss.BUSY, CleanupMiss.of(Problem.RateLimited))
        assertEquals(CleanupMiss.CHANGED_TOO_MUCH, CleanupMiss.of(Problem.CleanupChangedTooMuch("negation dropped")))
        assertEquals(CleanupMiss.DID_NOT_RUN, CleanupMiss.of(Problem.CleanupFailed(500)))
        assertEquals(CleanupMiss.DID_NOT_RUN, CleanupMiss.of(Problem.KeyRejected("Tinfoil")))
        assertEquals(CleanupMiss.DID_NOT_RUN, CleanupMiss.of(null))
    }

    @Test
    fun `a stored name comes back, an unknown one is none`() {
        CleanupMiss.entries.forEach { assertEquals(it, CleanupMiss.named(it.name)) }
        assertNull(CleanupMiss.named("SOMETHING_NEWER"))
        assertNull(CleanupMiss.named(null))
    }
}

package app.amethyst.core.dictation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The cleanup against the quick menu's "No cleanup" / "As recognized" and the time it may take:
 * whichever comes first wins, and the run goes on at that moment.
 *
 * The cleanup runs in [scope], not as a child of the caller: a child would be waited for once
 * cancelled, and a cleanup can be stuck in a call that does not end on a cancel - the enclave
 * check fetches its proof with blocking calls ([app.amethyst.core.privacy.AttestationVerifier]).
 * On a bad network that kept the words from going in for as long as the fetch took, after the
 * user had already said to send them as recognized. The loser is cancelled and left behind.
 */
object CleanupRace {

    /** [work]'s answer; null when [skip] came first or [timeoutMs] passed. A throw from [work] is passed on. */
    suspend fun <T : Any> run(scope: CoroutineScope, timeoutMs: Long, skip: Deferred<Unit>, work: suspend () -> T): T? {
        val job = scope.async { work() }
        return try {
            withTimeoutOrNull(timeoutMs) {
                select {
                    job.onAwait { it }
                    skip.onAwait { null }
                }
            }
        } finally {
            job.cancel()
        }
    }
}

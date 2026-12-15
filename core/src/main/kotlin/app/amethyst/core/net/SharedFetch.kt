package app.amethyst.core.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async

/**
 * One fetch per key at a time, shared by everyone who asks meanwhile, and run in [scope] - not
 * in the caller's. Made for the enclave check: its fetch blocks and does not end on a cancel.
 * Under a lock held for the whole fetch, a dictation that wanted to give up - the quick menu's
 * "As recognized", the run's time limit, a server answer prepared on the phone - waited for it
 * anyway, up to the fetch's own timeout; and the next caller, once in, fetched once more.
 *
 * Here a caller waits only as long as it wants: [get] ends at its cancel, while the fetch goes
 * on and its answer is there for whoever asks next. Every caller that came while it ran gets
 * that same answer - a failure included, so a dead network costs one timeout, not one per caller.
 */
class SharedFetch<K : Any, V>(private val scope: CoroutineScope) {

    private val running = HashMap<K, Deferred<V>>()

    /** The answer of the fetch for [key] under way, else of a new one by [fetch]. */
    suspend fun get(key: K, fetch: suspend () -> V): V {
        val flight = synchronized(running) {
            running[key]?.takeIf { it.isActive } ?: scope.async(start = CoroutineStart.LAZY) {
                try {
                    fetch()
                } finally {
                    synchronized(running) { if (running[key] === coroutineContext[Job]) running.remove(key) }
                }
            }.also {
                // Listed before it starts: one that ended at once must not stay listed.
                running[key] = it
                it.start()
            }
        }
        return flight.await()
    }
}

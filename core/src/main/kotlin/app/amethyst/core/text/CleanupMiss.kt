package app.amethyst.core.text

import app.amethyst.core.engine.Problem

/**
 * Why a dictation went in as recognized although a cleanup was to run - kept with it in the
 * history, so a text that was not cleaned up says so there and nowhere louder: no toast, the
 * bubble as always. The quick menu's "As recognized" is the user's own choice and no miss.
 */
enum class CleanupMiss {
    /** The service did not answer in time, or the run's own time limit came first. */
    NO_ANSWER,

    /** The service was busy: its rate limit (429), "unavailable" (503) or a gateway that got no server (502). */
    BUSY,

    /** Its answer would have changed too much ([CleanupGuard]): an answer, a translation, a lost "not". */
    CHANGED_TOO_MUCH,

    /** Anything else: a refused key, no credit, an unknown model, no connection, an answer cut off. */
    DID_NOT_RUN,
    ;

    companion object {
        fun of(problem: Problem?): CleanupMiss = when (problem) {
            is Problem.NoAnswerInTime -> NO_ANSWER
            is Problem.RateLimited -> BUSY
            is Problem.CleanupFailed -> when (problem.code) {
                429, 502, 503 -> BUSY
                504 -> NO_ANSWER
                else -> DID_NOT_RUN
            }
            is Problem.ServiceDown -> BUSY
            is Problem.CleanupChangedTooMuch -> CHANGED_TOO_MUCH
            else -> DID_NOT_RUN
        }

        /**
         * Whether a cleanup that failed with [problem] may have sent the dictation's text: every
         * failure but the refusals made before a byte goes out - an enclave that failed its
         * check, a pinned key that did not match (the pin fails the TLS handshake), plain http.
         * The text's trust label then counts the cleanup's server, whatever came back.
         */
        fun mayHaveSent(problem: Problem?): Boolean = when (problem) {
            is Problem.EnclaveNotVerified, is Problem.EnclaveKeyMismatch, is Problem.NotToVerifiedEnclave,
            Problem.EnclaveOtherAddress, Problem.EnclaveCannotBind, Problem.UnencryptedRefused,
            -> false
            else -> true
        }

        /** The stored name back, or null for none or one this version does not know. */
        fun named(name: String?): CleanupMiss? = entries.firstOrNull { it.name == name }
    }
}

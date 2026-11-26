package app.amethyst.core

import app.amethyst.core.engine.ServerProviders
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ServerProvidersRenameTest {

    @Test
    fun `a cleanup model Tinfoil replaced goes out under its new id`() {
        val tinfoil = ServerProviders.TINFOIL
        assertEquals("kimi-k3-1-pro", tinfoil.currentCleanupModel("kimi-k3"))
        assertNotNull(tinfoil.cleanupModel(tinfoil.currentCleanupModel("kimi-k3")), "the new id is in the list")
        // A saved old id shows as the model that answers, with its label and price.
        assertEquals("kimi-k3-1-pro", tinfoil.cleanupModel("kimi-k3")?.id)
        assertEquals("deepseek-v4-1-flash", tinfoil.currentCleanupModel("deepseek-v4-1-flash"))
        // Another server's model of that name is its own.
        assertEquals("kimi-k3", ServerProviders.GROQ.currentCleanupModel("kimi-k3"))
    }
}

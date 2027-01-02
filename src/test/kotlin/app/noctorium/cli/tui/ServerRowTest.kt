package app.noctorium.cli.tui

import app.noctorium.account.NoctoriumServer
import app.noctorium.account.OTHER_SERVER_ABOUT
import app.noctorium.account.ServerChoice
import app.noctorium.cli.BandcampStandIn
import app.noctorium.cli.CliParts
import app.noctorium.core.AppState
import app.noctorium.settings.InMemorySecretStore
import app.noctorium.settings.NoctoriumPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Settings' Server row: one that was found is only used after what it means has been read. */
class ServerRowTest {
    @Suppress("UNCHECKED_CAST")
    @Test
    fun `a server found says what using it means, and Enter uses it`() {
        val parts = CliParts()
        val state = BandcampStandIn.state(parts, preferences = NoctoriumPreferences(bandcampUsername = BandcampStandIn.FAN), credentials = InMemorySecretStore())
        try {
            val tui = Tui(state, parts, web = null).also { it.page = Page.SETTINGS }
            fun row() = Settings.rows(tui).filterIsInstance<Row.Action>().first { it.id == "account-server" }
            val choice = AppState::class.java.getDeclaredField("mutableServer").apply { isAccessible = true }.get(state) as MutableStateFlow<ServerChoice>
            assertTrue("Noctorium's own" in row().value.orEmpty(), row().value)

            val domain = "a-long-subdomain.of-music-people.example.com"
            val found = NoctoriumServer("Bo's place for everybody who loves music", domain, "https://$domain", "https://$domain", "https://$domain/together", "code")
            choice.value = ServerChoice(found = found)
            assertTrue("Enter to use it" in row().value.orEmpty())
            row().run()
            for ((w, h) in listOf(150 to 42, 80 to 24)) {
                val text = Frames.text(tui.frame(w, h))
                System.getProperty("noctorium.renderNew")?.let { java.io.File(it).apply { mkdirs() }.resolve("cli-server-$w.txt").writeText(text) }
                val words = text.replace(Regex("[^\\p{L}\\p{N}.,:']+"), " ")
                assertTrue("At $domain." in text, text)
                for (said in listOf(found.signupsLine, OTHER_SERVER_ABOUT)) assertTrue(said.split(' ').takeLast(3).joinToString(" ") in words, text)
            }
            assertEquals(null, state.server.value.current, "read, not used yet")
            tui.press(Input.Key(Keys.ENTER))
            val until = System.currentTimeMillis() + 10_000
            while (state.server.value.current == null && System.currentTimeMillis() < until) Thread.sleep(20)
            assertEquals(found, state.server.value.current)
            assertTrue(domain in row().value.orEmpty())
        } finally {
            state.close()
        }
    }
}
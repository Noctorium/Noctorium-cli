package app.noctorium.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What `noctorium web` makes of its options. */
class WebOptionsTest {
    private fun options(vararg given: String) = Commands.webOptions(given.toList())

    @Test
    fun `the sound starts in the browser unless --computer says otherwise`() {
        assertEquals(Commands.WebOptions(port = 7300, network = true, open = true, shell = false, computer = false), options())
        assertEquals(Commands.WebOptions(port = 7300, network = true, open = true, shell = false, computer = true), options("--computer"))
    }

    @Test
    fun `--computer goes with --shell and --port in any order`() {
        val wanted = Commands.WebOptions(port = 7311, network = false, open = false, shell = true, computer = true)
        assertEquals(wanted, options("--shell", "--computer", "--port", "7311"))
        assertEquals(wanted, options("--port", "7311", "--computer", "--shell"))
    }

    @Test
    fun `a port that is no number and an option nobody knows are refused`() {
        assertNull(options("--computer", "--port"))
        assertNull(options("--computers"))
    }
}

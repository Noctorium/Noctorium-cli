package app.noctorium.cli

import app.noctorium.cli.tui.WebSwitch
import app.noctorium.cli.update.CliUpdates
import app.noctorium.web.DesktopSessions
import app.noctorium.web.SwitchingEngine
import app.noctorium.web.WebHost
import app.noctorium.web.WebNotice
import app.noctorium.web.WebPlayer

/** The desktop app's sign-ins, which the terminal player offers to copy rather than have them made twice. */
val DesktopSignIn = DesktopSessions { CliHome.desktop }

/** What `noctorium web` gives the web player's server: this copy's backend, version, updater and bridge. */
class CliWebHost(private val parts: CliParts) : WebHost {
    override val backend get() = parts.backend
    override val version get() = cliVersion
    override val desktopSignIn get() = DesktopSignIn

    override fun watchNotices(listener: (WebNotice) -> Unit) {
        val previous = parts.bridge.notices
        parts.bridge.notices = { n ->
            previous(n)
            when (n) {
                // A browser here has it already; where there is none, as on Noctorium TV OS, the page opens it.
                is TerminalBridge.Notice.OpenLink -> if (!n.opened) listener(WebNotice.OpenLink(n.url))
                is TerminalBridge.Notice.Copied -> listener(WebNotice.Copied(n.text))
            }
        }
    }

    override suspend fun checkForUpdates(say: (String, Boolean) -> Unit) {
        say("Looking for a newer Noctorium CLI…", false)
        val result = parts.updates.run(install = true)
        parts.updates.headline(result, asked = true)?.let { say(it, result is CliUpdates.Result.Failed) }
    }
}

/** The web player as the terminal player's switch for it. */
fun WebPlayer.asSwitch(): WebSwitch = object : WebSwitch {
    override val address: String? get() = this@asSwitch.address
    override fun start(): String? = this@asSwitch.start()
    override fun stop() = this@asSwitch.stop()
}

/** The player `noctorium web` drives: this computer's, or the browser's. */
fun webEngine(parts: CliParts, preferBrowser: Boolean): SwitchingEngine =
    WebPlayer.engineFor(parts.computerEngine(), parts.backend, parts.downloads::localFile, preferBrowser)
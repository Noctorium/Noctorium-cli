package app.noctorium.cli.web

import app.noctorium.cli.BandcampStandIn
import app.noctorium.cli.BandcampStandIn.waitFor
import app.noctorium.cli.CliParts
import app.noctorium.web.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Base's `web/fixtures/`: one example of every part the wire sends, which the front-ends test their own readers
 * against. Each fixture must keep the fields the wire sends now, so a change to the wire fails here first.
 * `NOCTORIUM_WRITE_FIXTURES=1` writes them afresh from what the wire sends.
 */
class WireFixturesTest {
    private val parts = CliParts()
    private val engine = SwitchingEngine(BandcampStandIn.Silent(), BrowserEngine(parts.backend) { null }, Output.COMPUTER)
    private val state = BandcampStandIn.state(parts, engine)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = WebCommands(state, engine, scope) {}
    private val wire = Wire(state, engine, "0.0.0-fixture", desktopApp = true)
    private val pretty = Json { prettyPrint = true }

    @AfterTest
    fun close() {
        scope.cancel()
        state.close()
    }

    private val folder: File = listOf(File("../Noctorium-Base"), File("base"))
        .first { File(it, "web/build.gradle.kts").isFile }
        .resolve("web/fixtures")

    /** A library, an open playlist and a song in the queue, so the parts carry their songs and playlists. */
    private fun filled() {
        state.refreshLibrary(force = true)
        waitFor { state.library.value.playlists.isNotEmpty() }
        state.openPlaylist(BandcampStandIn.album)
        waitFor { state.library.value.openPlaylist?.tracks?.isNotEmpty() == true }
        val song: JsonElement = wireJson.encodeToJsonElement(BandcampStandIn.song.wire())
        commands.run(buildJsonObject { put("type", JsonPrimitive("play")); put("track", song) })
        waitFor { state.queue.state.value.tracks.isNotEmpty() }
        waitFor { state.ui.value.homeSections.isNotEmpty() }
    }

    @Test
    fun `every part has a fixture with the fields the wire sends`() {
        filled()
        val sent = wire.all().mapValues { (_, part) -> part() }
        if (System.getenv("NOCTORIUM_WRITE_FIXTURES") == "1") {
            folder.mkdirs()
            // Whoever writes them keeps their own folders out of the repository.
            val home = System.getProperty("user.home").replace("\\", "\\\\")
            sent.forEach { (name, json) -> File(folder, "$name.json").writeText(pretty.encodeToString(JsonElement.serializer(), json).replace(home, "~") + "\n") }
        }
        assertEquals(sent.keys, folder.listFiles { f -> f.extension == "json" }.orEmpty().map { it.nameWithoutExtension }.toSet())
        sent.forEach { (name, json) ->
            val fixture = Json.parseToJsonElement(File(folder, "$name.json").readText())
            val missing = (json as JsonObject).keys - (fixture as JsonObject).keys
            assertTrue(missing.isEmpty(), "fixtures/$name.json lacks $missing: write them again with NOCTORIUM_WRITE_FIXTURES=1")
        }
    }
}
